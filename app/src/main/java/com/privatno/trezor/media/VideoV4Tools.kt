package com.privatno.trezor.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import com.privatno.trezor.data.AnimatedGifEncoder
import com.privatno.trezor.data.ImportResult
import com.privatno.trezor.data.MediaItemEntity
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.security.SafeShareCleaner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID

/**
 * Video v4 alati (100% offline izravno nad enkriptiranim streamom):
 * - #1 Live Seek Preview kadar
 * - #2 3×3 Contact Sheet (9 ravnomjernih kadrova s vremenima)
 * - #5 Video -> Animirani GIF89a konverter (sprema u 'Uređene slike')
 * - #26 Audio-ekstraktor iz videa (sprema u enkriptirani Audio)
 */
object VideoV4Tools {

    data class FrameStamp(
        val positionMs: Long,
        val bitmap: Bitmap
    )

    suspend fun extractContactSheetFrames(
        repository: VaultRepository,
        item: MediaItemEntity,
        count: Int = 9
    ): List<FrameStamp> = withContext(Dispatchers.IO) {
        val reader = runCatching { repository.openRandomAccessReaderForItem(item) }.getOrNull() ?: return@withContext emptyList()
        val retriever = MediaMetadataRetriever()
        val results = mutableListOf<FrameStamp>()
        try {
            retriever.setDataSource(EncryptedAndroidMediaDataSource(reader))
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: item.durationMs
            if (dur <= 0L) return@withContext emptyList()

            for (i in 0 until count) {
                val frac = (i + 0.5) / count.toDouble()
                val posMs = (dur * frac).toLong().coerceIn(0L, dur)
                val raw = retriever.getFrameAtTime(posMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                val small = scaleDown(raw, 300)
                if (small !== raw) raw.recycle()
                results.add(FrameStamp(posMs, small))
            }
        } catch (_: Exception) {
            // vrati što je dosad izvučeno
        } finally {
            runCatching { retriever.release() }
            runCatching { reader.close() }
        }
        results
    }

    suspend fun extractSeekPreviewFrame(
        repository: VaultRepository,
        item: MediaItemEntity,
        positionMs: Long
    ): Bitmap? = withContext(Dispatchers.IO) {
        val reader = runCatching { repository.openRandomAccessReaderForItem(item) }.getOrNull() ?: return@withContext null
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(EncryptedAndroidMediaDataSource(reader))
            val raw = retriever.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@withContext null
            val small = scaleDown(raw, 240)
            if (small !== raw) raw.recycle()
            small
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
            runCatching { reader.close() }
        }
    }

    /**
     * #10 1-tap Spremi trenutni kadar videa kao punu enkriptiranu JPEG sliku u album 'Uređene slike'.
     */
    suspend fun saveVideoFrameToVault(
        repository: VaultRepository,
        sourceItem: MediaItemEntity,
        positionMs: Long
    ): ImportResult = withContext(Dispatchers.IO) {
        val reader = runCatching { repository.openRandomAccessReaderForItem(sourceItem) }.getOrNull()
            ?: return@withContext ImportResult.Failed("Nije moguće otvoriti video.")
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(EncryptedAndroidMediaDataSource(reader))
            val raw = retriever.getFrameAtTime(positionMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(positionMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@withContext ImportResult.Failed("Nije moguće izvući kadar na ovoj sekundi.")
            val jpegBytes = try {
                PrivacyImageProcessor.encodeCleanJpeg(raw, quality = 93)
            } finally {
                raw.recycle()
            }
            val editedImagesAlbumId = repository.getOrCreateAlbumId("Uređene slike")
            val sec = (positionMs / 1000L).coerceAtLeast(0L)
            repository.importBytes(
                bytes = jpegBytes,
                title = "${sourceItem.title}_kadar_${sec}s",
                mimeType = "image/jpeg",
                type = MediaTypes.IMAGE,
                albumId = editedImagesAlbumId,
                subFolder = "edited_images",
                skipDuplicates = false
            )
        } catch (e: Exception) {
            ImportResult.Failed(e.message ?: "Greška pri spremanju kadra.")
        } finally {
            runCatching { retriever.release() }
            runCatching { reader.close() }
        }
    }

    /**
     * #5 Pretvara kratki odsječak videa (2–7s) u tihi animirani GIF89a i sprema u 'Uređene slike'.
     */
    suspend fun convertVideoClipToAnimatedGif(
        repository: VaultRepository,
        sourceItem: MediaItemEntity,
        startMs: Long,
        durationSec: Int = 4,
        title: String
    ): ImportResult = withContext(Dispatchers.IO) {
        val clampedDurMs = (durationSec.coerceIn(2, 7)) * 1000L
        val fps = 7
        val totalFrames = (clampedDurMs / (1000 / fps)).toInt().coerceIn(8, 45)
        val stepMs = clampedDurMs / totalFrames

        val reader = runCatching { repository.openRandomAccessReaderForItem(sourceItem) }.getOrNull()
            ?: return@withContext ImportResult.Failed("Nije moguće otvoriti enkriptirani video.")
        val retriever = MediaMetadataRetriever()
        val framesPixels = mutableListOf<IntArray>()
        var targetW = 0
        var targetH = 0

        try {
            retriever.setDataSource(EncryptedAndroidMediaDataSource(reader))
            val totalDur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: sourceItem.durationMs
            val safeStart = startMs.coerceIn(0L, (totalDur - 1000L).coerceAtLeast(0L))

            for (i in 0 until totalFrames) {
                val tMs = (safeStart + i * stepMs).coerceAtMost(totalDur)
                val raw = retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                if (targetW == 0) {
                    val scale = minOf(1f, 280f / maxOf(raw.width, raw.height).coerceAtLeast(1).toFloat())
                    targetW = (raw.width * scale).toInt().coerceAtLeast(32)
                    targetH = (raw.height * scale).toInt().coerceAtLeast(32)
                }
                val resized = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
                if (resized !== raw) raw.recycle()
                val argb = IntArray(targetW * targetH)
                resized.getPixels(argb, 0, targetW, 0, 0, targetW, targetH)
                resized.recycle()
                framesPixels.add(argb)
            }
        } catch (e: Exception) {
            return@withContext ImportResult.Failed("Greška pri čitanju kadrova: ${e.message}")
        } finally {
            runCatching { retriever.release() }
            runCatching { reader.close() }
        }

        if (framesPixels.size < 2 || targetW <= 0 || targetH <= 0) {
            return@withContext ImportResult.Failed("Nije pronađeno dovoljno kadrova za GIF.")
        }

        val gifBytes = AnimatedGifEncoder.encodeRgbFramesToGif(
            width = targetW,
            height = targetH,
            framesArgb = framesPixels,
            delayMs = (1000 / fps)
        )
        val editedImagesAlbumId = repository.getOrCreateAlbumId("Uređene slike")
        repository.importBytes(
            bytes = gifBytes,
            title = title.ifBlank { "${sourceItem.title}_gif" },
            mimeType = "image/gif",
            type = MediaTypes.GIF,
            albumId = editedImagesAlbumId,
            subFolder = "edited_images"
        )
    }

    /**
     * #26 Izvlači samo audio traku iz enkriptiranog videa u zasebnu enkriptiranu Audio datoteku (.m4a).
     */
    suspend fun extractAudioFromEncryptedVideo(
        context: Context,
        repository: VaultRepository,
        sourceItem: MediaItemEntity,
        title: String
    ): ImportResult = withContext(Dispatchers.IO) {
        val tmpOut = File(SafeShareCleaner.audioTempDir(context), "ext_aud_${UUID.randomUUID()}.m4a")
        val reader = runCatching { repository.openRandomAccessReaderForItem(sourceItem) }.getOrNull()
            ?: return@withContext ImportResult.Failed("Nije moguće otvoriti video.")
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(EncryptedAndroidMediaDataSource(reader))
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = fmt
                    break
                }
            }
            if (audioTrack < 0 || format == null) {
                return@withContext ImportResult.Failed("Ovaj video nema zvučni zapis.")
            }

            extractor.selectTrack(audioTrack)
            muxer = MediaMuxer(tmpOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dstTrack = muxer.addTrack(format)
            val maxSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(262_144)
            } else 524_288

            val buf = ByteBuffer.allocate(maxSize)
            val info = MediaCodec.BufferInfo()
            var basePts = -1L

            muxer.start()
            while (true) {
                info.offset = 0
                val size = extractor.readSampleData(buf, 0)
                if (size < 0) break
                val pts = extractor.sampleTime
                if (basePts < 0L) basePts = pts
                info.size = size
                info.presentationTimeUs = (pts - basePts).coerceAtLeast(0L)
                info.flags = 0
                muxer.writeSampleData(dstTrack, buf, info)
                extractor.advance()
            }
            muxer.stop()
            muxer.release()
            muxer = null

            repository.importTempFileAndDelete(
                tempFile = tmpOut,
                type = MediaTypes.AUDIO,
                mimeType = "audio/mp4",
                title = title.ifBlank { "${sourceItem.title}_audio" }
            )
        } catch (e: Exception) {
            runCatching { muxer?.release() }
            tmpOut.delete()
            ImportResult.Failed("Ekstrakcija zvuka nije uspjela: ${e.message ?: ""}")
        } finally {
            runCatching { extractor.release() }
            runCatching { reader.close() }
        }
    }

    private fun scaleDown(src: Bitmap, maxDim: Int): Bitmap {
        val scale = minOf(1f, maxDim.toFloat() / maxOf(src.width, src.height).coerceAtLeast(1).toFloat())
        return if (scale < 1f) {
            Bitmap.createScaledBitmap(src, (src.width * scale).toInt().coerceAtLeast(1), (src.height * scale).toInt().coerceAtLeast(1), true)
        } else src
    }
}
