package com.privatno.trezor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultV3HelpersTest {

    @Test
    fun smartPlaylistMatchesRatingDurationTagAndNeverShared() {
        val video = MediaItemEntity(
            id = "v1",
            type = MediaTypes.VIDEO,
            title = "Moj POV film",
            mimeType = "video/mp4",
            sizeBytes = 100_000_000L,
            durationMs = 25 * 60_000L,
            playCount = 0,
            isFavorite = true,
            tagsCsv = "pov, solo",
            encryptedFileName = "m_v1.enc",
            createdAt = 1L,
            rating = 5
        )
        val playlist = SmartPlaylistEntity(
            id = "sp1",
            name = "Dugi 5* POV",
            mediaTypeFilter = MediaTypes.VIDEO,
            requiredTag = "#pov",
            minDurationMin = 20,
            minRating = 4,
            onlyUnwatched = true,
            onlyNeverShared = true,
            onlyFavorites = true,
            createdAt = 1L
        )

        assertTrue(VaultV3Helpers.matchesSmartPlaylist(video, playlist, emptySet()))
        assertFalse(VaultV3Helpers.matchesSmartPlaylist(video, playlist, setOf("v1")))
        assertFalse(VaultV3Helpers.matchesSmartPlaylist(video.copy(rating = 3), playlist, emptySet()))
    }

    @Test
    fun microWatermarkStampUsesPartnerCodeOrNamePrefix() {
        val p1 = PartnerEntity("1", "Ana", microCode = "P04", createdAt = 1L)
        val stamp1 = VaultV3Helpers.buildMicroWatermarkStamp(p1, 1735084800000L) // 25.12.
        assertTrue(stamp1.startsWith("#P04-"))

        val p2 = PartnerEntity("2", "Marko", microCode = "", createdAt = 1L)
        val stamp2 = VaultV3Helpers.buildMicroWatermarkStamp(p2, 1735084800000L)
        assertTrue(stamp2.startsWith("#MAR-"))
    }

    @Test
    fun boundaryCardRespectsIncludeMaybeFlag() {
        val entries = listOf(
            KinkEntryEntity("1", KinkOwners.SELF, "Sexting", "Sexting", KinkStatuses.YES, "", 1L),
            KinkEntryEntity("2", KinkOwners.SELF, "Bondage", "BDSM", KinkStatuses.MAYBE, "", 1L),
            KinkEntryEntity("3", KinkOwners.SELF, "Javno", "Rizik", KinkStatuses.NO, "", 1L)
        )
        val full = VaultV3Helpers.generateBoundaryCard(entries, includeMaybe = true)
        assertTrue(full.contains("Sexting"))
        assertTrue(full.contains("Bondage"))
        assertTrue(full.contains("Javno"))

        val strict = VaultV3Helpers.generateBoundaryCard(entries, includeMaybe = false)
        assertTrue(strict.contains("Sexting"))
        assertFalse(strict.contains("Bondage"))
        assertTrue(strict.contains("Javno"))
    }

    @Test
    fun strongPasswordGeneratorCreatesRequestedLength() {
        val pwd = VaultV3Helpers.generateStrongPassword(20)
        assertEquals(20, pwd.length)
    }
}
