package com.privatno.trezor.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class BackupCryptoTest {

    @Test
    fun encryptedBackupRoundTripAndWrongPasswordRejection() {
        val manifest = """{"version":1,"media":[{"id":"1"}]}""".toByteArray(Charsets.UTF_8)
        val mediaData = ByteArray(150_000) { i -> ((i * 13 + 5) and 0xFF).toByte() }

        val entries = listOf(
            BackupCryptoCodec.ArchiveEntry("manifest.json", manifest.size.toLong()) { ByteArrayInputStream(manifest) },
            BackupCryptoCodec.ArchiveEntry("file/edited_images/m_1.enc", mediaData.size.toLong()) { ByteArrayInputStream(mediaData) }
        )

        val out = ByteArrayOutputStream()
        BackupCryptoCodec.writeEncryptedBackup(
            password = "MojaJakaLozinka123".toCharArray(),
            entries = entries,
            output = out,
            iterations = 10_000
        )
        val backupBytes = out.toByteArray()

        // Čitanje s točnom lozinkom
        val restored = mutableMapOf<String, ByteArray>()
        BackupCryptoCodec.readEncryptedBackup(
            password = "MojaJakaLozinka123".toCharArray(),
            input = ByteArrayInputStream(backupBytes)
        ) { name, _, stream ->
            restored[name] = stream.readBytes()
        }

        assertEquals(2, restored.size)
        assertArrayEquals(manifest, restored["manifest.json"])
        assertArrayEquals(mediaData, restored["file/edited_images/m_1.enc"])

        // Čitanje s pogrešnom lozinkom mora pasti
        var rejected = false
        try {
            BackupCryptoCodec.readEncryptedBackup(
                password = "KrivaLozinka".toCharArray(),
                input = ByteArrayInputStream(backupBytes)
            ) { _, _, stream -> stream.readBytes() }
        } catch (_: Exception) {
            rejected = true
        }
        assertTrue("Pogrešna backup lozinka mora biti odbijena", rejected)
    }
}
