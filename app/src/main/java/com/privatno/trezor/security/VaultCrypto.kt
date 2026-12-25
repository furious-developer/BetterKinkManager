package com.privatno.trezor.security

import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

object VaultCrypto {
    const val PBKDF2_ITERATIONS = 210_000
    const val KEY_SIZE_BYTES = 32
    const val SALT_SIZE_BYTES = 32
    const val GCM_IV_BYTES = 12
    const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    fun generateRandomBytes(size: Int): ByteArray = ByteArray(size).also { secureRandom.nextBytes(it) }

    fun deriveKekFromPin(
        pin: CharArray,
        salt: ByteArray,
        iterations: Int = PBKDF2_ITERATIONS
    ): ByteArray {
        val spec = PBEKeySpec(pin, salt, iterations, KEY_SIZE_BYTES * 8)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /**
     * RFC 5869 HKDF-SHA256 (Extract + Expand) za determinističku derivaciju subključeva (DB, file, per-file).
     */
    fun hkdfSha256(
        ikm: ByteArray,
        info: String,
        salt: ByteArray = ByteArray(32),
        length: Int = KEY_SIZE_BYTES
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        return try {
            val infoBytes = info.toByteArray(Charsets.UTF_8)
            val result = ByteArray(length)
            var t = ByteArray(0)
            var offset = 0
            var counter = 1
            while (offset < length) {
                mac.init(SecretKeySpec(prk, "HmacSHA256"))
                mac.update(t)
                mac.update(infoBytes)
                mac.update(counter.toByte())
                t = mac.doFinal()
                val copyLen = minOf(t.size, length - offset)
                System.arraycopy(t, 0, result, offset, copyLen)
                offset += copyLen
                counter++
            }
            result
        } finally {
            wipe(prk)
        }
    }

    fun aesGcmEncrypt(
        key: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray? = null
    ): ByteArray {
        val iv = generateRandomBytes(GCM_IV_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad != null) cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        return ByteBuffer.allocate(GCM_IV_BYTES + ciphertext.size)
            .put(iv)
            .put(ciphertext)
            .array()
    }

    fun aesGcmDecrypt(
        key: ByteArray,
        ivAndCiphertext: ByteArray,
        aad: ByteArray? = null
    ): ByteArray {
        require(ivAndCiphertext.size > GCM_IV_BYTES + 16) { "Neispravan enkriptirani blok" }
        val iv = ivAndCiphertext.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = ivAndCiphertext.copyOfRange(GCM_IV_BYTES, ivAndCiphertext.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad != null) cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    fun generateRsaKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048, secureRandom)
        return generator.generateKeyPair()
    }

    /**
     * Hibridna enkripcija (RSA-2048 OAEP-SHA256 + efemerni AES-256-GCM ključ)
     * za Intruder Dropbox dok je trezor zaključan.
     */
    fun hybridSeal(publicKeyBytes: ByteArray, plaintext: ByteArray): ByteArray {
        val ephKey = generateRandomBytes(KEY_SIZE_BYTES)
        return try {
            val publicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(publicKeyBytes))
            val rsaCipher = Cipher.getInstance("RSA/ECB/OAEPPadding")
            val oaepParams = OAEPParameterSpec(
                "SHA-256",
                "MGF1",
                MGF1ParameterSpec.SHA256,
                PSource.PSpecified.DEFAULT
            )
            rsaCipher.init(Cipher.ENCRYPT_MODE, publicKey, oaepParams)
            val wrappedKey = rsaCipher.doFinal(ephKey)
            val sealedBody = aesGcmEncrypt(ephKey, plaintext)
            ByteBuffer.allocate(4 + wrappedKey.size + sealedBody.size)
                .putInt(wrappedKey.size)
                .put(wrappedKey)
                .put(sealedBody)
                .array()
        } finally {
            wipe(ephKey)
        }
    }

    fun hybridUnseal(privateKeyBytes: ByteArray, sealed: ByteArray): ByteArray {
        val buf = ByteBuffer.wrap(sealed)
        val wrappedLen = buf.int
        require(wrappedLen in 64..1024 && sealed.size > 4 + wrappedLen) { "Neispravan Intruder zapis" }
        val wrappedKey = ByteArray(wrappedLen).also { buf.get(it) }
        val sealedBody = ByteArray(buf.remaining()).also { buf.get(it) }

        val privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(privateKeyBytes))
        val rsaCipher = Cipher.getInstance("RSA/ECB/OAEPPadding")
        val oaepParams = OAEPParameterSpec(
            "SHA-256",
            "MGF1",
            MGF1ParameterSpec.SHA256,
            PSource.PSpecified.DEFAULT
        )
        rsaCipher.init(Cipher.DECRYPT_MODE, privateKey, oaepParams)
        val ephKey = rsaCipher.doFinal(wrappedKey)
        return try {
            aesGcmDecrypt(ephKey, sealedBody)
        } finally {
            wipe(ephKey)
        }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun wipe(vararg arrays: ByteArray?) {
        arrays.forEach { if (it != null) Arrays.fill(it, 0.toByte()) }
    }
}
