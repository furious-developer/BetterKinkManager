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
 * Lossless Video Trimmer & Safe Share za videozapise:
 * Čita izravno iz enkriptiranog EncryptedAndroidMediaDataSource-a (bez dekriptiranja izvora na disk),
 * remuxira samo video i audio trake putem MediaExtractor + MediaMuxer (čime uklanja GPS, kamera i
 * uređaj metapodatke!) te sprema izrezani klip nazad u trezor ili u privremeni Safe Share.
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
        val ok = remuxRangeFromEncrypted(repository, sourceItem.encryptedFileName, tmpOut, startMs, endMs)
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
     * Remuxira video (ili njegov izrezani dio) bez GPS/uređaj metapodataka u privremeni Safe Share MP4.
     */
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

        val ok = remuxRangeFromEncrypted(repository, sourceItem.encryptedFileName, outFile, startMs, endMs)
        if (!ok || !outFile.exists() || outFile.length() == 0L) {
            outFile.delete()
            return@withContext null
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.safeshare",
            outFile
        )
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
        encryptedFileName: String,
        outputMp4: File,
        startMs: Long,
        endMs: Long
    ): Boolean {
        val reader = repository.openRandomAccessReader(encryptedFileName)
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            // Pročitaj orijentaciju iz izvora da se sačuva ispravan prikaz videa
            val rotation = readVideoRotation(repository, encryptedFileName)

            extractor.setDataSource(EncryptedAndroidMediaDataSource(reader))
            muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation in listOf(0, 90, 180, 270)) {
                muxer.setOrientationHint(rotation)
            }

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
                        val sz = format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                        if (sz > maxBufferSize) maxBufferSize = sz
                    }
                }
            }

            if (trackIndexMap.isEmpty()) return false

            val startUs = startMs.coerceAtLeast(0L) * 1000L
            val endUs = if (endMs == Long.MAX_VALUE) Long.MAX_VALUE else endMs * 1000L
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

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

    private fun readVideoRotation(repository: VaultRepository, encryptedFileName: String): Int {
        val reader = repository.openRandomAccessReader(encryptedFileName)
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
