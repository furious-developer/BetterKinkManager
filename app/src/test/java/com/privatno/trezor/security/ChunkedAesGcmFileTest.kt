package com.privatno.trezor.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import javax.crypto.AEADBadTagException

class ChunkedAesGcmFileTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun multiChunkEncryptRandomAccessSeekAndSha256() {
        val fileKey = VaultCrypto.generateRandomBytes(32)
        // 300 KB -> više od 4 bloka po 64 KB (uključujući djelomični zadnji blok)
        val plain = ByteArray(300_123) { i -> ((i * 31 + 7) and 0xFF).toByte() }
        val expectedSha = VaultCrypto.sha256Hex(plain)

        val encFile = File(tempFolder.root, "video_test.enc")
        val res = ChunkedAesGcmFile.encryptStream(
            input = ByteArrayInputStream(plain),
            outputFile = encFile,
            fileKey = fileKey,
            chunkSize = 65_536
        )

        assertEquals(plain.size.toLong(), res.plaintextLength)
        assertEquals(expectedSha, res.sha256Hex)

        // Potpuna dekripcija mora biti identična
        val fullDecrypted = ChunkedAesGcmFile.decryptToBytes(encFile, fileKey)
        assertArrayEquals(plain, fullDecrypted)

        // O(1) random-access seek preko granica blokova
        ChunkedAesGcmFile.openRandomAccessReader(encFile, fileKey).use { reader ->
            assertEquals(plain.size.toLong(), reader.plaintextLength)

            // Čitanje preko granice 1. i 2. bloka (65536)
            val crossPos = 65_500L
            val crossBuf = ByteArray(100)
            val n1 = reader.read(crossPos, crossBuf, 0, crossBuf.size)
            assertEquals(100, n1)
            assertArrayEquals(plain.copyOfRange(65_500, 65_600), crossBuf)

            // Skok na sam kraj datoteke (zadnjih 50 bajtova)
            val tailPos = plain.size - 50L
            val tailBuf = ByteArray(80)
            val n2 = reader.read(tailPos, tailBuf, 0, tailBuf.size)
            assertEquals(50, n2)
            assertArrayEquals(plain.copyOfRange(plain.size - 50, plain.size), tailBuf.copyOf(50))
        }
    }

    @Test
    fun tamperingWithEncryptedChunkFailsAuthentication() {
        val fileKey = VaultCrypto.generateRandomBytes(32)
        val plain = ByteArray(140_000) { it.toByte() }
        val encFile = File(tempFolder.root, "tamper.enc")
        ChunkedAesGcmFile.encryptBytes(plain, encFile, fileKey)

        // Pokvari 1 bajt unutar 2. enkriptiranog bloka
        RandomAccessFile(encFile, "rw").use { raf ->
            raf.seek(70_000)
            val b = raf.read()
            raf.seek(70_000)
            raf.write(b xor 0xFF)
        }

        var authFailed = false
        try {
            ChunkedAesGcmFile.decryptToBytes(encFile, fileKey)
        } catch (_: AEADBadTagException) {
            authFailed = true
        }
        assertTrue("Izmijenjeni enkriptirani blok mora pasti AEAD provjeru", authFailed)
    }
}
