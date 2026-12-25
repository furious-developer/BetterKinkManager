package com.privatno.trezor.media

import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.core.content.FileProvider
import com.privatno.trezor.data.ImportResult
import com.privatno.trezor.data.MediaItemEntity
import com.privatno.trezor.data.MediaTypes
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.security.SafeShareCleaner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure-Kotlin DSP za promjenu visine glasa (Pitch Shift, #36).
 * Koristi overlap-add Hann prozore (time-scale + resampling) kako bi promijenio visinu glasa
 * za zadani broj polutonova (-6 do +6) uz očuvanje prirodnog trajanja govora.
 */
object AudioPitchDsp {

    fun pitchShiftPcm16(
        input: ShortArray,
        channels: Int,
        semitones: Float
    ): ShortArray {
        if (input.isEmpty() || kotlin.math.abs(semitones) < 0.05f) return input.copyOf()
        val ch = channels.coerceAtLeast(1)
        val totalFrames = input.size / ch
        if (totalFrames < 64) return input.copyOf()

        val pitchFactor = 2.0.pow(semitones / 12.0) // >1 viši glas, <1 dublji glas
        val windowSize = 1024
        val hopOut = windowSize / 4
        val hopIn = (hopOut / pitchFactor).roundToInt().coerceAtLeast(16)

        // 1. Time-stretch (Hann overlap-add) da očuvamo ukupno trajanje nakon resamplinga
        val stretchedLen = (totalFrames * pitchFactor).roundToInt().coerceAtLeast(windowSize)
        val stretched = FloatArray(stretchedLen * ch)
        val normWeights = FloatArray(stretchedLen)
        val hann = FloatArray(windowSize) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (windowSize - 1)))).toFloat()
        }

        var inPos = 0
        var outPos = 0
        while (inPos + windowSize <= totalFrames && outPos + windowSize <= stretchedLen) {
            for (i in 0 until windowSize) {
                val w = hann[i]
                normWeights[outPos + i] += w * w
                val srcBase = (inPos + i) * ch
                val dstBase = (outPos + i) * ch
                for (c in 0 until ch) {
                    stretched[dstBase + c] += input[srcBase + c] * w * w
                }
            }
            inPos += hopIn
            outPos += hopOut
        }

        for (i in 0 until stretchedLen) {
            val w = normWeights[i]
            if (w > 1e-4f) {
                val base = i * ch
                for (c in 0 until ch) stretched[base + c] /= w
            }
        }

        // 2. Linearna interpolacija (resampling na izvornu duljinu -> čist pitch shift!)
        val output = ShortArray(totalFrames * ch)
        for (i in 0 until totalFrames) {
            val srcPos = i * pitchFactor
            val idx0 = srcPos.toInt().coerceIn(0, stretchedLen - 1)
            val idx1 = (idx0 + 1).coerceAtMost(stretchedLen - 1)
            val frac = (srcPos - idx0).toFloat()
            val outBase = i * ch
            for (c in 0 until ch) {
                val s0 = stretched[idx0 * ch + c]
                val s1 = stretched[idx1 * ch + c]
                val sample = (s0 + (s1 - s0) * frac).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                output[outBase + c] = sample.toShort()
            }
        }
        return output
    }

    /**
     * #56 ASMR / Intimate Voice filter:
     * Blagi noise-gate za pozadinski šum + niskopropusni topli EQ (smanjuje oštre sibilante)
     * + blaga kompresija za topao, intiman glas pri šaptu.
     */
    fun applyIntimateAsmrFilter(
        input: ShortArray,
        sampleRate: Int = 44100,
        channels: Int = 1
    ): ShortArray {
        if (input.isEmpty()) return input.copyOf()
        val ch = channels.coerceAtLeast(1)
        val out = ShortArray(input.size)
        // Jednopolni RC low-pass ~4.2 kHz za mekoću + lagani bass boost
        val rc = 1.0 / (2.0 * PI * 4200.0)
        val dt = 1.0 / sampleRate.coerceAtLeast(8000)
        val alpha = (dt / (rc + dt)).toFloat()
        val prev = FloatArray(ch)
        val gateThreshold = 340f

        for (i in input.indices step ch) {
            for (c in 0 until ch) {
                if (i + c >= input.size) break
                val raw = input[i + c].toFloat()
                // Soft noise gate
                val absVal = kotlin.math.abs(raw)
                val gated = if (absVal < gateThreshold) raw * (absVal / gateThreshold) * 0.45f else raw
                // Warm low-pass blend
                val lp = prev[c] + alpha * (gated - prev[c])
                prev[c] = lp
                val warm = lp * 0.72f + gated * 0.35f
                // Soft limiter / warm boost
                val norm = (warm / 32768f) * 1.18f
                val compressed = kotlin.math.tanh(norm.toDouble()).toFloat() * 31500f
                out[i + c] = compressed.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
        return out
    }
}

/**
 * Offline glasovni modulator (#36) + Safe Share za audio.
 */
object AudioPitchShifter {

    private val random = SecureRandom()

    suspend fun createModulatedAudioInVault(
        context: Context,
        repository: VaultRepository,
        sourceItem: MediaItemEntity,
        semitones: Float,
        title: String,
        applyAsmrWarmth: Boolean = false
    ): ImportResult = withContext(Dispatchers.IO) {
        val decoded = decodeEncryptedAudioToPcm(repository, sourceItem)
            ?: return@withContext ImportResult.Failed("Nije moguće dekodirati ovaj audio format.")

        var processed = AudioPitchDsp.pitchShiftPcm16(decoded.samples, decoded.channels, semitones)
        if (applyAsmrWarmth) {
            processed = AudioPitchDsp.applyIntimateAsmrFilter(processed, decoded.sampleRate, decoded.channels)
        }
        val tmpWav = File(SafeShareCleaner.audioTempDir(context), "mod_${UUID.randomUUID()}.wav")
        writeWavFile(tmpWav, processed, decoded.sampleRate, decoded.channels)

        repository.importTempFileAndDelete(
            tempFile = tmpWav,
            type = MediaTypes.AUDIO,
            mimeType = "audio/wav",
            title = title.ifBlank { "${sourceItem.title}_mod" }
        )
    }

    suspend fun createSafeShareAudioIntent(
        context: Context,
        repository: VaultRepository,
        sourceItem: MediaItemEntity
    ): Intent? = withContext(Dispatchers.IO) {
        runCatching {
            SafeShareCleaner.cleanOldSafeShareFiles(context, maxAgeMs = 120_000L)
            val ext = when {
                sourceItem.mimeType.contains("wav") -> "wav"
                sourceItem.mimeType.contains("mpeg") || sourceItem.mimeType.contains("mp3") -> "mp3"
                sourceItem.mimeType.contains("ogg") -> "ogg"
                else -> "m4a"
            }
            val randNum = 100_000 + random.nextInt(899_999)
            val outFile = File(SafeShareCleaner.safeShareDir(context), "AUD_$randNum.$ext")
            outFile.writeBytes(repository.decryptMediaToBytes(sourceItem))

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.safeshare", outFile)
            repository.sessionManager.markShareGraceWindow(120_000L)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "audio/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Intent.createChooser(send, "Podijeli audio")
        }.getOrNull()
    }

    private data class DecodedPcm(
        val samples: ShortArray,
        val sampleRate: Int,
        val channels: Int
    )

    private fun decodeEncryptedAudioToPcm(repository: VaultRepository, item: MediaItemEntity): DecodedPcm? {
        val reader = repository.openRandomAccessReaderForItem(item)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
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
            if (audioTrack < 0 || format == null) return null

            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val pcmOut = ByteArrayOutputStream()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            // Limit do ~15 MB PCM (~85 sek stereo 44.1kHz) da ne preoptereti RAM
            val maxPcmBytes = 15 * 1024 * 1024

            while (!outputDone && pcmOut.size() < maxPcmBytes) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)!!
                        if (info.size > 0) {
                            val chunk = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.get(chunk)
                            pcmOut.write(chunk)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val newFmt = codec.outputFormat
                        if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                }
            }

            val rawBytes = pcmOut.toByteArray()
            val shortCount = rawBytes.size / 2
            val shorts = ShortArray(shortCount)
            ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
            DecodedPcm(shorts, sampleRate, channels)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            runCatching { reader.close() }
        }
    }

    private fun writeWavFile(file: File, samples: ShortArray, sampleRate: Int, channels: Int) {
        val dataSize = samples.size * 2
        val byteRate = sampleRate * channels * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM
            putShort(1) // AudioFormat = PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * 2).toShort())
            putShort(16) // BitsPerSample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        val pcmBytes = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        pcmBytes.asShortBuffer().put(samples)

        FileOutputStream(file).use { fos ->
            fos.write(header)
            fos.write(pcmBytes.array())
        }
    }
}
