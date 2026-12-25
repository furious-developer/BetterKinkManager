package com.privatno.trezor.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import com.privatno.trezor.security.SafeShareCleaner
import java.io.File
import java.util.UUID

class EncryptedVoiceRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null

    fun isRecording(): Boolean = recorder != null

    fun startRecording(): Boolean {
        stopAndDiscard()
        val outFile = File(SafeShareCleaner.audioTempDir(context), "rec_${UUID.randomUUID()}.m4a")
        return try {
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioSamplingRate(44100)
            mr.setAudioEncodingBitRate(128000)
            mr.setOutputFile(outFile.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            currentFile = outFile
            true
        } catch (_: Exception) {
            outFile.delete()
            stopAndDiscard()
            false
        }
    }

    fun stopAndGetFile(): File? {
        val file = currentFile
        try {
            recorder?.stop()
        } catch (_: Exception) {
            file?.delete()
            releaseInternal()
            return null
        }
        releaseInternal()
        return file?.takeIf { it.exists() && it.length() > 0L }
    }

    fun stopAndDiscard() {
        val file = currentFile
        runCatching { recorder?.stop() }
        releaseInternal()
        file?.delete()
    }

    private fun releaseInternal() {
        runCatching { recorder?.reset() }
        runCatching { recorder?.release() }
        recorder = null
        currentFile = null
    }
}
