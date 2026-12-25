package com.privatno.trezor.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class AudioPitchDspTest {

    @Test
    fun pitchShiftPreservesLengthAndProducesNonSilentAudio() {
        val sampleRate = 44100
        val frames = 16_384
        val sine = ShortArray(frames) { i ->
            (sin(2.0 * PI * 440.0 * i / sampleRate) * 16000.0).toInt().toShort()
        }

        val deeper = AudioPitchDsp.pitchShiftPcm16(sine, channels = 1, semitones = -4f)
        assertEquals(sine.size, deeper.size)
        assertTrue("Dublji signal ne smije biti tih", deeper.any { abs(it.toInt()) > 500 })

        val higher = AudioPitchDsp.pitchShiftPcm16(sine, channels = 1, semitones = 4f)
        assertEquals(sine.size, higher.size)
        assertTrue("Viši signal ne smije biti tih", higher.any { abs(it.toInt()) > 500 })
    }
}
