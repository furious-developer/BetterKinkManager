package com.privatno.trezor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class VaultV5FeaturesTest {

    @Test
    fun sextingVariablesReplacePartnerNameOrFallbackCleanly() {
        val tpl = "Hej {ime}, jedva čekam da te vidim {IME}!"
        assertEquals("Hej Ana, jedva čekam da te vidim Ana!", VaultV5Helpers.resolveSextingVariables(tpl, " Ana "))
        assertEquals("Hej ljubavi, jedva čekam da te vidim ljubavi!", VaultV5Helpers.resolveSextingVariables(tpl, null))
        assertEquals("Hej ljubavi, jedva čekam da te vidim ljubavi!", VaultV5Helpers.resolveSextingVariables(tpl, "   "))
    }

    @Test
    fun trashExpirationAndDaysLeftCalculationsAreAccurate() {
        val dayMs = 24L * 60L * 60L * 1000L
        val deletedAt = 1_700_000_000_000L
        assertFalse(VaultV5Helpers.isTrashExpired(deletedAt, deletedAt + 29 * dayMs, retentionDays = 30))
        assertTrue(VaultV5Helpers.isTrashExpired(deletedAt, deletedAt + 30 * dayMs, retentionDays = 30))
        assertEquals(5, VaultV5Helpers.daysLeftInTrash(deletedAt, deletedAt + 25 * dayMs, retentionDays = 30))
        assertEquals(0, VaultV5Helpers.daysLeftInTrash(deletedAt, deletedAt + 35 * dayMs, retentionDays = 30))
    }

    @Test
    fun backupReminderTriggersOnlyWhenAppropriate() {
        val dayMs = 24L * 60L * 60L * 1000L
        val now = 1_800_000_000_000L
        assertFalse(VaultV5Helpers.shouldShowBackupReminder(0L, mediaCount = 2, nowMs = now))
        assertTrue(VaultV5Helpers.shouldShowBackupReminder(0L, mediaCount = 10, nowMs = now))
        assertFalse(VaultV5Helpers.shouldShowBackupReminder(now - 10 * dayMs, mediaCount = 50, nowMs = now))
        assertTrue(VaultV5Helpers.shouldShowBackupReminder(now - 31 * dayMs, mediaCount = 50, nowMs = now))
    }

    @Test
    fun privacyPresetSquareCropCentersLandscapeAndPortrait() {
        val land = PrivacyPreset.REDDIT.cropFor(2000, 1000)
        assertEquals(0.25f, land.left, 0.001f)
        assertEquals(0.75f, land.right, 0.001f)
        assertEquals(0f, land.top, 0.001f)
        assertEquals(1f, land.bottom, 0.001f)

        val full = PrivacyPreset.TELEGRAM.cropFor(2000, 1000)
        assertTrue(full.isFull())
    }

    @Test
    fun backupVerifyValidatesIntegrityAndRejectsWrongPassword() {
        val manifest = VaultBackupSerializer.buildManifestJson(
            albums = listOf(AlbumEntity("a1", "Step_Taboo", 1L, isLocked = false, isHidden = false, coverMediaId = "m1")),
            media = listOf(
                MediaItemEntity("m1", MediaTypes.VIDEO, "Test", "video/mp4", 4, encryptedFileName = "m1.enc", createdAt = 1L)
            ),
            videoBookmarks = emptyList(),
            sextingNotes = emptyList(),
            partners = emptyList(),
            shareLogs = emptyList(),
            bookmarks = emptyList()
        ).toByteArray(Charsets.UTF_8)

        val payload = byteArrayOf(1, 2, 3, 4)
        val entries = listOf(
            BackupCryptoCodec.ArchiveEntry("manifest.json", manifest.size.toLong()) { ByteArrayInputStream(manifest) },
            BackupCryptoCodec.ArchiveEntry("file/m1.enc", payload.size.toLong()) { ByteArrayInputStream(payload) }
        )

        val out = ByteArrayOutputStream()
        BackupCryptoCodec.writeEncryptedBackup("Tajna123!".toCharArray(), entries, out, iterations = 10_000)
        val archiveBytes = out.toByteArray()

        val summary = BackupCryptoCodec.verifyEncryptedBackup("Tajna123!".toCharArray(), ByteArrayInputStream(archiveBytes))
        assertEquals(5, summary.manifestVersion)
        assertEquals(1, summary.mediaCount)
        assertEquals(1, summary.fileEntryCount)

        var wrongFailed = false
        try {
            BackupCryptoCodec.verifyEncryptedBackup("KrivaLozinka".toCharArray(), ByteArrayInputStream(archiveBytes))
        } catch (_: Exception) {
            wrongFailed = true
        }
        assertTrue("Pogrešna lozinka mora pasti verifikaciju", wrongFailed)
    }
}
