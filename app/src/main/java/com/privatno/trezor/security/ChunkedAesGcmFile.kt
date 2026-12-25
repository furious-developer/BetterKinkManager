package com.privatno.trezor.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Chunked AES-256-GCM enkriptirani format datoteka (`MYKV` v1).
 *
 * Zaglavlje (32 bajta):
 * - magic: "MYKV" (4 B)
 * - version: 0x01 (1 B)
 * - flags: 0x00 (1 B)
 * - chunkSize: int32 (4 B, zadano 65536 B)
 * - baseNonce: 8 nasumičnih bajtova (8 B)
 * - plaintextLength: int64 (8 B)
 * - reserved: 6 bajtova (6 B)
 *
 * Svaki blok i enkriptiran je s AES-256-GCM koristeći:
 * - nonce = baseNonce (8 B) || chunkIndex (4 B big-endian)
 * - AAD   = magic (4 B) || version (1 B) || chunkIndex (4 B) || plaintextLength (8 B)
 *
 * Omogućuje O(1) random-access seekanje u višemegabajtnim/gigabajtnim videima bez raspakiravanja na disk
 * te izračun SHA-256 hasha u jednom prolazu pri uvozu za detekciju duplikata.
 */
object ChunkedAesGcmFile {
    private val MAGIC = byteArrayOf('M'.code.toByte(), 'Y'.code.toByte(), 'K'.code.toByte(), 'V'.code.toByte())
    private const val VERSION: Byte = 1
    const val HEADER_SIZE = 32
    const val DEFAULT_CHUNK_SIZE = 65_536
    const val GCM_TAG_BYTES = 16

    data class Header(
        val chunkSize: Int,
        val baseNonce: ByteArray,
        val plaintextLength: Long
    )

    data class EncryptResult(
        val plaintextLength: Long,
        val sha256Hex: String
    )

    fun deriveFileKey(masterFilesKey: ByteArray, fileId: String): ByteArray {
        return VaultCrypto.hkdfSha256(masterFilesKey, "file:$fileId")
    }

    fun encryptBytes(
        data: ByteArray,
        outputFile: File,
        fileKey: ByteArray,
        chunkSize: Int = DEFAULT_CHUNK_SIZE
    ): EncryptResult = encryptStream(ByteArrayInputStream(data), outputFile, fileKey, chunkSize)

    fun encryptStream(
        input: InputStream,
        outputFile: File,
        fileKey: ByteArray,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
        onProgress: ((Long) -> Unit)? = null
    ): EncryptResult {
        outputFile.parentFile?.mkdirs()
        val tempFile = File(outputFile.parentFile, "${outputFile.name}.tmp")
        val baseNonce = VaultCrypto.generateRandomBytes(8)
        val digest = MessageDigest.getInstance("SHA-256")
        val keySpec = SecretKeySpec(fileKey, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")

        // Prvi prolaz: zapiši privremeni header (plaintextLength = 0) pa ažuriraj nakon završetka?
        // Budući da AAD veže chunkIndex (ne i nepoznati plaintextLength u streamu), AAD je:
        // magic (4B) || version (1B) || chunkIndex (4B) || chunkPlainLen (4B) || isFinalChunk (1B)
        // čime štitimo i redoslijed blokova i truncation napad (zadnji blok mora imati isFinalChunk = 1)!
        var totalPlaintext = 0L
        var chunkIndex = 0
        val buffer = ByteArray(chunkSize)

        try {
            FileOutputStream(tempFile).use { fos ->
                // Placeholder zaglavlje
                fos.write(ByteArray(HEADER_SIZE))

                var pendingLen = readFullChunk(input, buffer)
                if (pendingLen <= 0) {
                    // Prazna datoteka: 0 blokova
                    totalPlaintext = 0L
                } else {
                    while (pendingLen > 0) {
                        val nextBuffer = ByteArray(chunkSize)
                        val nextLen = readFullChunk(input, nextBuffer)
                        val isFinal = nextLen <= 0

                        digest.update(buffer, 0, pendingLen)
                        totalPlaintext += pendingLen

                        val nonce = buildChunkNonce(baseNonce, chunkIndex)
                        val aad = buildChunkAad(chunkIndex, pendingLen, isFinal)
                        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BYTES * 8, nonce))
                        cipher.updateAAD(aad)
                        val encrypted = cipher.doFinal(buffer, 0, pendingLen)
                        fos.write(encrypted)

                        chunkIndex++
                        onProgress?.invoke(totalPlaintext)

                        if (isFinal) break
                        System.arraycopy(nextBuffer, 0, buffer, 0, nextLen)
                        pendingLen = nextLen
                    }
                }
                fos.flush()
            }

            // Zapiši konačno zaglavlje na početak datoteke
            val headerBytes = ByteBuffer.allocate(HEADER_SIZE)
                .put(MAGIC)
                .put(VERSION)
                .put(0.toByte())
                .putInt(chunkSize)
                .put(baseNonce)
                .putLong(totalPlaintext)
                .put(ByteArray(6))
                .array()

            RandomAccessFile(tempFile, "rw").use { raf ->
                raf.seek(0)
                raf.write(headerBytes)
            }

            if (outputFile.exists()) outputFile.delete()
            if (!tempFile.renameTo(outputFile)) {
                tempFile.copyTo(outputFile, overwrite = true)
                tempFile.delete()
            }

            val shaHex = digest.digest().joinToString("") { "%02x".format(it) }
            return EncryptResult(totalPlaintext, shaHex)
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    fun readHeader(encryptedFile: File): Header {
        RandomAccessFile(encryptedFile, "r").use { raf ->
            return readHeaderFromRaf(raf)
        }
    }

    fun decryptToBytes(encryptedFile: File, fileKey: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        decryptToStream(encryptedFile, fileKey, out)
        return out.toByteArray()
    }

    fun decryptToStream(encryptedFile: File, fileKey: ByteArray, output: OutputStream) {
        openRandomAccessReader(encryptedFile, fileKey).use { reader ->
            val buf = ByteArray(reader.chunkSize)
            var pos = 0L
            while (pos < reader.plaintextLength) {
                val read = reader.read(pos, buf, 0, buf.size)
                if (read <= 0) break
                output.write(buf, 0, read)
                pos += read
            }
        }
    }

    fun openRandomAccessReader(encryptedFile: File, fileKey: ByteArray): RandomAccessReader {
        return RandomAccessReader(encryptedFile, fileKey)
    }

    class RandomAccessReader(
        encryptedFile: File,
        fileKey: ByteArray
    ) : Closeable {
        private val raf = RandomAccessFile(encryptedFile, "r")
        private val header: Header = readHeaderFromRaf(raf)
        private val keySpec = SecretKeySpec(fileKey.copyOf(), "AES")
        private val totalChunks: Int =
            if (header.plaintextLength == 0L) 0
            else ((header.plaintextLength + header.chunkSize - 1) / header.chunkSize).toInt()
        private val encryptedChunkStride: Long = header.chunkSize.toLong() + GCM_TAG_BYTES

        private var cachedChunkIndex: Int = -1
        private var cachedPlaintext: ByteArray = ByteArray(0)

        val plaintextLength: Long get() = header.plaintextLength
        val chunkSize: Int get() = header.chunkSize

        @Synchronized
        fun read(position: Long, dest: ByteArray, destOffset: Int, length: Int): Int {
            if (length <= 0) return 0
            if (position < 0 || position >= header.plaintextLength) return -1

            val maxToRead = minOf(length.toLong(), header.plaintextLength - position).toInt()
            var totalCopied = 0
            var currentPos = position

            while (totalCopied < maxToRead) {
                val chunkIdx = (currentPos / header.chunkSize).toInt()
                val offsetInChunk = (currentPos % header.chunkSize).toInt()
                val plainChunk = loadChunk(chunkIdx)
                val available = plainChunk.size - offsetInChunk
                if (available <= 0) break
                val copyNow = minOf(available, maxToRead - totalCopied)
                System.arraycopy(plainChunk, offsetInChunk, dest, destOffset + totalCopied, copyNow)
                totalCopied += copyNow
                currentPos += copyNow
            }
            return totalCopied
        }

        private fun loadChunk(chunkIndex: Int): ByteArray {
            if (chunkIndex == cachedChunkIndex) return cachedPlaintext
            require(chunkIndex in 0 until totalChunks) { "Chunk indeks izvan raspona: $chunkIndex" }

            val isFinal = chunkIndex == totalChunks - 1
            val expectedPlainLen = if (isFinal) {
                val rem = (header.plaintextLength % header.chunkSize).toInt()
                if (rem == 0) header.chunkSize else rem
            } else {
                header.chunkSize
            }
            val expectedEncLen = expectedPlainLen + GCM_TAG_BYTES
            val fileOffset = HEADER_SIZE.toLong() + chunkIndex.toLong() * encryptedChunkStride

            val encBytes = ByteArray(expectedEncLen)
            raf.seek(fileOffset)
            raf.readFully(encBytes)

            val nonce = buildChunkNonce(header.baseNonce, chunkIndex)
            val aad = buildChunkAad(chunkIndex, expectedPlainLen, isFinal)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BYTES * 8, nonce))
            cipher.updateAAD(aad)
            val decrypted = cipher.doFinal(encBytes)

            cachedChunkIndex = chunkIndex
            cachedPlaintext = decrypted
            return decrypted
        }

        @Synchronized
        override fun close() {
            VaultCrypto.wipe(cachedPlaintext)
            cachedPlaintext = ByteArray(0)
            cachedChunkIndex = -1
            raf.close()
        }
    }

    private fun readHeaderFromRaf(raf: RandomAccessFile): Header {
        require(raf.length() >= HEADER_SIZE) { "Datoteka je premala ili oštećena" }
        val hdr = ByteArray(HEADER_SIZE)
        raf.seek(0)
        raf.readFully(hdr)
        val buf = ByteBuffer.wrap(hdr)
        val magic = ByteArray(4).also { buf.get(it) }
        require(magic.contentEquals(MAGIC)) { "Nepoznat format enkriptirane datoteke" }
        val version = buf.get()
        require(version == VERSION) { "Nepodržana verzija formata: $version" }
        buf.get() // flags
        val chunkSize = buf.int
        require(chunkSize in 4096..1_048_576) { "Neispravna veličina bloka: $chunkSize" }
        val baseNonce = ByteArray(8).also { buf.get(it) }
        val plaintextLength = buf.long
        require(plaintextLength >= 0) { "Neispravna duljina datoteke" }
        return Header(chunkSize, baseNonce, plaintextLength)
    }

    private fun buildChunkNonce(baseNonce: ByteArray, chunkIndex: Int): ByteArray {
        return ByteBuffer.allocate(12)
            .put(baseNonce)
            .putInt(chunkIndex)
            .array()
    }

    private fun buildChunkAad(chunkIndex: Int, chunkPlainLen: Int, isFinal: Boolean): ByteArray {
        return ByteBuffer.allocate(4 + 1 + 4 + 4 + 1)
            .put(MAGIC)
            .put(VERSION)
            .putInt(chunkIndex)
            .putInt(chunkPlainLen)
            .put(if (isFinal) 1.toByte() else 0.toByte())
            .array()
    }

    private fun readFullChunk(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val r = input.read(buffer, total, buffer.size - total)
            if (r == -1) break
            total += r
        }
        return total
    }
}
