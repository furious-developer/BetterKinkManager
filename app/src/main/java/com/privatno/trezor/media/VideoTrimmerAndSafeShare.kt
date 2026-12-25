package com.privatno.trezor.media

import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import androidx.core.content.FileProvider
import com.privatno.trezor.data.ImportResult
import com.privatno.trezor.data.MediaItemEntity
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.security.SafeShareCleaner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.UUID

/**
 * Lossless Video Trimmer, PMV spajanje klipova (#25) i Safe Share za videozapise.
 * Čita izravno iz enkriptiranog streama (interna ili SD/USB-C OTG pohrana!).
 */
object VideoTrimmerAndSafeShare {

    private val random = SecureRandom()

    suspend fun trimEncryptedVideoToVault(
        context: Context,
        repository: VaultRepository,
        sourceItem: MediaItemEntity,
        startMs: Long,
        endMs: Long,
        clipTitle: String
    ): ImportResult = withContext(Dispatchers.IO) {
        if (endMs <= startMs + 500L) {
            return@withContext ImportResult.Failed("Klip mora trajati barem 0.5 sekundi.")
        }
        val tmpOut = File(SafeShareCleaner.camTempDir(context), "trim_${UUID.randomUUID()}.mp4")
        val ok = remuxRangeFromEncrypted(repository, sourceItem, tmpOut, startMs, endMs)
        if (!ok || !tmpOut.exists() || tmpOut.length() == 0L) {
            tmpOut.delete()
            return@withContext ImportResult.Failed("Format videa ne podržava izravno izrezivanje (preporučen MP4/H264).")
        }
        val editedVideosAlbumId = repository.getOrCreateAlbumId("Uređeni videi")
        repository.importTempFileAndDelete(
            tempFile = tmpOut,
            type = MediaTypes.VIDEO,
            mimeType = "video/mp4",
            title = clipTitle.ifBlank { "${sourceItem.title}_klip" },
            tagsCsv = sourceItem.tagsCsv,
            albumId = editedVideosAlbumId,
            subFolder = "edited_videos"
        )
    }

    /**
     * Lossless spajanje više enkriptiranih video klipova u jedan kompilacijski MP4 (PMV, #25).
     * Automatski sprema rezultat u album 'Uređeni videi' (`edited_videos/`).
     */
    suspend fun mergeEncryptedVideosToVault(
        context: Context,
        repository: VaultRepository,
        clips: List<MediaItemEntity>,
        title: String
    ): ImportResult = withContext(Dispatchers.IO) {
        if (clips.size < 2) {
            return@withContext ImportResult.Failed("Odaberi barem 2 videa za spajanje.")
        }
        val tmpOut = File(SafeShareCleaner.camTempDir(context), "pmv_${UUID.randomUUID()}.mp4")
        var muxer: MediaMuxer? = null
        try {
            val firstReader = repository.openRandomAccessReaderForItem(clips.first())
            val probeExtractor = MediaExtractor()
            var baseVideoMime: String? = null
            var baseAudioMime: String? = null
            var videoTrackOut = -1
            var audioTrackOut = -1
            var maxBuf = 1 * 1024 * 1024

            try {
                probeExtractor.setDataSource(EncryptedAndroidMediaDataSource(firstReader))
                muxer = MediaMuxer(tmpOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val rot = readVideoRotation(repository, clips.first())
                if (rot in listOf(0, 90, 180, 270)) muxer.setOrientationHint(rot)

                for (i in 0 until probeExtractor.trackCount) {
                    val fmt = probeExtractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/") && videoTrackOut < 0) {
                        baseVideoMime = mime
                        videoTrackOut = muxer.addTrack(fmt)
                        if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                            maxBuf = maxOf(maxBuf, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                        }
                    } else if (mime.startsWith("audio/") && audioTrackOut < 0) {
                        baseAudioMime = mime
                        audioTrackOut = muxer.addTrack(fmt)
                    }
                }
            } finally {
                runCatching { probeExtractor.release() }
                runCatching { firstReader.close() }
            }

            if (videoTrackOut < 0 || muxer == null) {
                tmpOut.delete()
                return@withContext ImportResult.Failed("Prvi video nema podržanu video traku.")
            }

            val buffer = ByteBuffer.allocate(maxBuf)
            val info = MediaCodec.BufferInfo()
            var globalVideoOffsetUs = 0L
            var globalAudioOffsetUs = 0L

            muxer.start()

            for (clip in clips) {
                val reader = repository.openRandomAccessReaderForItem(clip)
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(EncryptedAndroidMediaDataSource(reader))
                    var srcVideo = -1
                    var srcAudio = -1
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                        if (mime == baseVideoMime && srcVideo < 0) {
                            srcVideo = i
                            extractor.selectTrack(i)
                        } else if (baseAudioMime != null && mime == baseAudioMime && srcAudio < 0) {
                            srcAudio = i
                            extractor.selectTrack(i)
                        }
                    }
                    if (srcVideo < 0) {
                        return@withContext ImportResult.Failed("Klip '${clip.title}' ima drugačiji video kodek — za spajanje koristi klipove istog formata.")
                    }

                    var clipBaseVideoPts = -1L
                    var clipBaseAudioPts = -1L
                    var lastVideoPts = globalVideoOffsetUs
                    var lastAudioPts = globalAudioOffsetUs

                    while (true) {
                        info.offset = 0
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) break
                        val trackIdx = extractor.sampleTrackIndex
                        val sampleUs = extractor.sampleTime
                        @Suppress("DEPRECATION")
                        val flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else 0

                        if (trackIdx == srcVideo) {
                            if (clipBaseVideoPts < 0L) clipBaseVideoPts = sampleUs
                            val pts = globalVideoOffsetUs + (sampleUs - clipBaseVideoPts).coerceAtLeast(0L)
                            info.size = size
                            info.presentationTimeUs = pts
                            info.flags = flags
                            muxer.writeSampleData(videoTrackOut, buffer, info)
                            lastVideoPts = maxOf(lastVideoPts, pts)
                        } else if (trackIdx == srcAudio && audioTrackOut >= 0) {
                            if (clipBaseAudioPts < 0L) clipBaseAudioPts = sampleUs
                            val pts = globalAudioOffsetUs + (sampleUs - clipBaseAudioPts).coerceAtLeast(0L)
                            info.size = size
                            info.presentationTimeUs = pts
                            info.flags = flags
                            muxer.writeSampleData(audioTrackOut, buffer, info)
                            lastAudioPts = maxOf(lastAudioPts, pts)
                        }
                        extractor.advance()
                    }

                    val nextTimeline = maxOf(lastVideoPts, lastAudioPts) + 33_333L
                    globalVideoOffsetUs = nextTimeline
                    globalAudioOffsetUs = nextTimeline
                } finally {
                    runCatching { extractor.release() }
                    runCatching { reader.close() }
                }
            }

            muxer.stop()
            muxer.release()
            muxer = null

            val editedVideosAlbumId = repository.getOrCreateAlbumId("Uređeni videi")
            val mergedTags = clips.flatMap { it.tagList() }.distinctBy { it.lowercase() }.joinToString(", ")
            repository.importTempFileAndDelete(
                tempFile = tmpOut,
                type = MediaTypes.VIDEO,
                mimeType = "video/mp4",
                title = title.ifBlank { "Kompilacija" },
                tagsCsv = mergedTags,
                albumId = editedVideosAlbumId,
                subFolder = "edited_videos"
            )
        } catch (e: Exception) {
            runCatching { muxer?.release() }
            tmpOut.delete()
            ImportResult.Failed("Spajanje nije uspjelo (različit kodek/rezolucija klipova): ${e.message ?: ""}")
        }
    }

    suspend fun createSafeShareVideoIntent(
        context: Context,
        repository: VaultRepository,
        sourceItem: MediaItemEntity,
        startMs: Long = 0L,
        endMs: Long = Long.MAX_VALUE
    ): Intent? = withContext(Dispatchers.IO) {
        SafeShareCleaner.cleanOldSafeShareFiles(context, maxAgeMs = 120_000L)
        val randNum = 100_000 + random.nextInt(899_999)
        val outFile = File(SafeShareCleaner.safeShareDir(context), "VID_$randNum.mp4")

        val ok = remuxRangeFromEncrypted(repository, sourceItem, outFile, startMs, endMs)
        if (!ok || !outFile.exists() || outFile.length() == 0L) {
            outFile.delete()
            return@withContext null
        }

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.safeshare", outFile)
        repository.sessionManager.markShareGraceWindow(180_000L)

        val send = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Intent.createChooser(send, "Safe Share video (bez metapodataka)")
    }

    private fun remuxRangeFromEncrypted(
        repository: VaultRepository,
        sourceItem: MediaItemEntity,
        outputMp4: File,
        startMs: Long,
        endMs: Long
    ): Boolean {
        val reader = repository.openRandomAccessReaderForItem(sourceItem)
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            val rotation = readVideoRotation(repository, sourceItem)
            extractor.setDataSource(EncryptedAndroidMediaDataSource(reader))
            muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation in listOf(0, 90, 180, 270)) muxer.setOrientationHint(rotation)

            val trackIndexMap = HashMap<Int, Int>()
            var maxBufferSize = 1 * 1024 * 1024

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    val dstIndex = muxer.addTrack(format)
                    trackIndexMap[i] = dstIndex
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }
            if (trackIndexMap.isEmpty()) return false

            val startUs = startMs.coerceAtLeast(0L) * 1000L
            val endUs = if (endMs == Long.MAX_VALUE) Long.MAX_VALUE else endMs * 1000L
            if (startUs > 0L) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val buffer = ByteBuffer.allocate(maxBufferSize)
            val bufferInfo = MediaCodec.BufferInfo()
            var basePtsUs = -1L
            var wroteAnySample = false

            muxer.start()
            while (true) {
                bufferInfo.offset = 0
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break

                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > endUs) break

                val srcTrack = extractor.sampleTrackIndex
                val dstTrack = trackIndexMap[srcTrack]
                if (dstTrack != null) {
                    if (basePtsUs < 0L) basePtsUs = sampleTimeUs
                    bufferInfo.size = sampleSize
                    bufferInfo.presentationTimeUs = (sampleTimeUs - basePtsUs).coerceAtLeast(0L)
                    @Suppress("DEPRECATION")
                    val extractorFlags = extractor.sampleFlags
                    bufferInfo.flags = if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else 0
                    muxer.writeSampleData(dstTrack, buffer, bufferInfo)
                    wroteAnySample = true
                }
                extractor.advance()
            }

            muxer.stop()
            wroteAnySample
        } catch (_: Exception) {
            false
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            runCatching { reader.close() }
        }
    }

    private fun readVideoRotation(repository: VaultRepository, sourceItem: MediaItemEntity): Int {
        val reader = repository.openRandomAccessReaderForItem(sourceItem)
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(EncryptedAndroidMediaDataSource(reader))
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        } catch (_: Exception) {
            0
        } finally {
            runCatching { retriever.release() }
            runCatching { reader.close() }
        }
    }
}
