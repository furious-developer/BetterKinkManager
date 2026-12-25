package com.privatno.trezor.data

import com.privatno.trezor.media.AudioPitchDsp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class VaultV4CodecsTest {

    @Test
    fun perceptualHashIdenticalAndSimilarGridsClusterCorrectly() {
        val patternA = IntArray(72) { idx ->
            val x = idx % 9
            val y = idx / 9
            if ((x + y) % 3 == 0) 220 else (240 - x * 25)
        }
        val slightlyModified = patternA.copyOf().also { it[0] = 10 }
        val differentPattern = IntArray(72) { idx -> 255 - patternA[idx] }

        val h1 = PerceptualHash.computeDHash64FromGrid(patternA)
        val h2 = PerceptualHash.computeDHash64FromGrid(slightlyModified)
        val h3 = PerceptualHash.computeDHash64FromGrid(differentPattern)

        assertTrue(h1 != 0L && h2 != 0L && h3 != 0L)
        assertEquals(0, PerceptualHash.hammingDistance(h1, h1))
        assertTrue(PerceptualHash.hammingDistance(h1, h2) <= 2)
        assertTrue(PerceptualHash.hammingDistance(h1, h3) > 30)

        val items = listOf(
            MediaItemEntity("a", MediaTypes.IMAGE, "A", "image/jpeg", 100, encryptedFileName = "a.enc", createdAt = 1L, dHash = h1),
            MediaItemEntity("b", MediaTypes.IMAGE, "B", "image/jpeg", 100, encryptedFileName = "b.enc", createdAt = 2L, dHash = h2),
            MediaItemEntity("c", MediaTypes.IMAGE, "C", "image/jpeg", 100, encryptedFileName = "c.enc", createdAt = 3L, dHash = h3)
        )
        val groups = PerceptualHash.findSimilarGroups(items, maxDistance = 8)
        assertEquals(1, groups.size)
        assertEquals(listOf("a", "b"), groups.first().map { it.id })
    }

    @Test
    fun zeroLeakKinkMatchRevealsOnlyMutualYes() {
        val myEntries = listOf(
            KinkEntryEntity("1", KinkOwners.SELF, "Roleplay scenariji", "Roleplay", KinkStatuses.YES, "", 1L),
            KinkEntryEntity("2", KinkOwners.SELF, "Povez za oči", "BDSM", KinkStatuses.YES, "", 1L),
            KinkEntryEntity("3", KinkOwners.SELF, "Tajni solo kink", "Ostalo", KinkStatuses.YES, "", 1L),
            KinkEntryEntity("4", KinkOwners.SELF, "Spanking", "BDSM", KinkStatuses.MAYBE, "", 1L)
        )
        val partnerEntries = listOf(
            KinkEntryEntity("p1", "p", "  roleplay   SCENARIJI ", "Roleplay", KinkStatuses.YES, "", 1L),
            KinkEntryEntity("p2", "p", "Spanking", "BDSM", KinkStatuses.YES, "", 1L),
            KinkEntryEntity("p3", "p", "Partnerov tajni kink", "Ostalo", KinkStatuses.YES, "", 1L)
        )

        val partnerCode = KinkMatchCodec.exportYesCode(partnerEntries)
        assertTrue(partnerCode.startsWith("BKM-MATCH1:"))
        assertTrue(!partnerCode.contains("Partnerov tajni kink", ignoreCase = true))

        val matches = KinkMatchCodec.findMutualMatches(myEntries, partnerCode)
        assertNotNull(matches)
        assertEquals(listOf("Roleplay scenariji"), matches)

        assertNull(KinkMatchCodec.findMutualMatches(myEntries, "NEISPRAVAN_KOD"))
    }

    @Test
    fun chatArchiveParserSupportsWhatsappDashBracketAndMultiline() {
        val sample = """
            24.12.2026., 22:15 - Ana: Hej, jesi budan?
            Imam iznenađenje večeras
            [24/12/2026, 22:16:05] Marko: Naravno, reci!
        """.trimIndent()

        val parsed = ChatArchiveParser.parseText(sample)
        assertEquals(2, parsed.size)
        assertEquals("Ana", parsed[0].sender)
        assertTrue(parsed[0].text.contains("Imam iznenađenje večeras"))
        assertEquals("Marko", parsed[1].sender)
        assertEquals("Naravno, reci!", parsed[1].text)

        val json = ChatArchiveParser.toJson(parsed)
        val restored = ChatArchiveParser.fromJson(json)
        assertEquals(parsed, restored)
    }

    @Test
    fun animatedGifEncoderProducesValidGif89aMultiFrameBytes() {
        val w = 16
        val h = 12
        val frame1 = IntArray(w * h) { 0xFFFF0000.toInt() }
        val frame2 = IntArray(w * h) { 0xFF0000FF.toInt() }

        val gif = AnimatedGifEncoder.encodeRgbFramesToGif(w, h, listOf(frame1, frame2), delayMs = 150)
        assertTrue(gif.size > 800)
        assertEquals("GIF89a", String(gif.copyOfRange(0, 6), Charsets.US_ASCII))
        assertEquals(0x3B.toByte(), gif.last())
    }

    @Test
    fun intimateAsmrDspPreservesLengthAndOutputsCleanAudio() {
        val sampleRate = 44100
        val input = ShortArray(4096) { i ->
            (sin(2.0 * PI * 440.0 * i / sampleRate) * 14000.0).toInt().toShort()
        }
        val filtered = AudioPitchDsp.applyIntimateAsmrFilter(input, sampleRate = sampleRate, channels = 1)
        assertEquals(input.size, filtered.size)
        val peak = filtered.maxOf { abs(it.toInt()) }
        assertTrue("ASMR izlaz ne smije biti tih", peak > 1000)
    }
}
