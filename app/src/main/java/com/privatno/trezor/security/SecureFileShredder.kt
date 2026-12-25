package com.privatno.trezor.security

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * Sigurno prepisivanje datoteka nasumičnim bajtovima prije brisanja (#44).
 * - Datoteke <= 50 MB: potpuni 1-pass random overwrite cijelog sadržaja.
 * - Veliki filmovi > 50 MB: kriptografsko uništavanje zaglavlja (MYKV + baseNonce), prvog i zadnjeg
 *   1 MB te 16 ravnomjerno raspoređenih blokova (trenutno bez zamrzavanja sučelja).
 */
object SecureFileShredder {
    private const val FULL_SHRED_THRESHOLD_BYTES = 50L * 1024L * 1024L
    private const val CHUNK_SIZE = 65_536
    private val random = SecureRandom()

    fun shredAndDelete(file: File, secureEnabled: Boolean = true): Boolean {
        if (!file.exists()) return true
        if (secureEnabled && file.isFile) {
            runCatching { overwriteFile(file) }
        }
        return file.delete()
    }

    fun shredAndDeleteSafUri(context: Context, docUri: Uri, secureEnabled: Boolean = true): Boolean {
        if (secureEnabled) {
            runCatching {
                context.contentResolver.openFileDescriptor(docUri, "rw")?.use { pfd ->
                    FileOutputStream(pfd.fileDescriptor).channel.use { ch ->
                        val size = ch.size()
                        if (size > 0L) {
                            val headLen = minOf(size, 262_144L).toInt()
                            val noise = ByteArray(headLen).also { random.nextBytes(it) }
                            ch.write(ByteBuffer.wrap(noise), 0L)
                            ch.force(true)
                        }
                    }
                }
            }
        }
        return runCatching {
            DocumentsContract.deleteDocument(context.contentResolver, docUri)
        }.getOrDefault(false)
    }

    private fun overwriteFile(file: File) {
        val len = file.length()
        if (len <= 0L) return
        val noise = ByteArray(CHUNK_SIZE)
        RandomAccessFile(file, "rw").use { raf ->
            if (len <= FULL_SHRED_THRESHOLD_BYTES) {
                var pos = 0L
                raf.seek(0L)
                while (pos < len) {
                    random.nextBytes(noise)
                    val toWrite = minOf(noise.size.toLong(), len - pos).toInt()
                    raf.write(noise, 0, toWrite)
                    pos += toWrite
                }
            } else {
                // Prepiši prvi 1 MB (zaglavlje + baseNonce + početni blokovi)
                writeRandomRange(raf, 0L, minOf(len, 1024L * 1024L), noise)
                // Prepiši zadnji 1 MB
                val tailStart = (len - 1024L * 1024L).coerceAtLeast(0L)
                writeRandomRange(raf, tailStart, len - tailStart, noise)
                // 16 ravnomjernih uzoraka kroz datoteku
                val step = len / 17L
                for (i in 1..16) {
                    val off = i * step
                    if (off < len) {
                        writeRandomRange(raf, off, minOf(CHUNK_SIZE.toLong(), len - off), noise)
                    }
                }
            }
            raf.fd.sync()
        }
    }

    private fun writeRandomRange(raf: RandomAccessFile, start: Long, length: Long, buf: ByteArray) {
        var remaining = length
        raf.seek(start)
        while (remaining > 0L) {
            random.nextBytes(buf)
            val n = minOf(buf.size.toLong(), remaining).toInt()
            raf.write(buf, 0, n)
            remaining -= n
        }
    }
}
