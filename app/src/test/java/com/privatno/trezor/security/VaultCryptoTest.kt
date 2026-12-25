package com.privatno.trezor.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException

class VaultCryptoTest {

    @Test
    fun pbkdf2AndAesGcmWrapUnwrapRoundTrip() {
        val salt = VaultCrypto.generateRandomBytes(32)
        val dek = VaultCrypto.generateRandomBytes(32)
        val kek = VaultCrypto.deriveKekFromPin("2580".toCharArray(), salt, iterations = 10_000)

        val wrapped = VaultCrypto.aesGcmEncrypt(kek, dek)
        val unwrapped = VaultCrypto.aesGcmDecrypt(kek, wrapped)
        assertArrayEquals(dek, unwrapped)

        // Pogrešan PIN mora pasti s AEADBadTagException
        val wrongKek = VaultCrypto.deriveKekFromPin("9999".toCharArray(), salt, iterations = 10_000)
        var failed = false
        try {
            VaultCrypto.aesGcmDecrypt(wrongKek, wrapped)
        } catch (_: AEADBadTagException) {
            failed = true
        }
        assertTrue("Pogrešan PIN mora odbiti dekripciju", failed)
    }

    @Test
    fun hkdfProducesDistinctSubkeys() {
        val dek = VaultCrypto.generateRandomBytes(32)
        val dbKey = VaultCrypto.hkdfSha256(dek, "db-key")
        val fileKey = VaultCrypto.hkdfSha256(dek, "file-key")
        val fileA = VaultCrypto.hkdfSha256(fileKey, "file:a.enc")
        val fileB = VaultCrypto.hkdfSha256(fileKey, "file:b.enc")

        assertFalse(dbKey.contentEquals(fileKey))
        assertFalse(fileA.contentEquals(fileB))
        assertNotEquals(dbKey.toList(), fileA.toList())
    }

    @Test
    fun hybridRsaSealUnsealForIntruderDropbox() {
        val kp = VaultCrypto.generateRsaKeyPair()
        val secretPayload = """{"attemptedPin":"1234","timestamp":1735000000}""".toByteArray()

        val sealed = VaultCrypto.hybridSeal(kp.public.encoded, secretPayload)
        assertFalse(sealed.contentEquals(secretPayload))

        val unsealed = VaultCrypto.hybridUnseal(kp.private.encoded, sealed)
        assertArrayEquals(secretPayload, unsealed)
    }
}
