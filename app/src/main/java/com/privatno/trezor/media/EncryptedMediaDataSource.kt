package com.privatno.trezor.media

import android.media.MediaDataSource
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.privatno.trezor.data.VaultRepository
import com.privatno.trezor.security.ChunkedAesGcmFile
import java.io.IOException

/**
 * Android MediaDataSource za MediaMetadataRetriever — izvlači trajanje i kadrove iz enkriptiranih
 * videa izravno u RAM-u bez ijednog bajta na disku.
 */
class EncryptedAndroidMediaDataSource(
    private val reader: ChunkedAesGcmFile.RandomAccessReader
) : MediaDataSource() {

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= reader.plaintextLength) return -1
        val read = reader.read(position, buffer, offset, size)
        return if (read < 0) -1 else read
    }

    override fun getSize(): Long = reader.plaintextLength

    override fun close() {
        reader.close()
    }
}

/**
 * Media3 ExoPlayer DataSource za O(1) random-access streaming velikih enkriptiranih filmova i audija.
 * URI format: `vault://file/<encryptedFileName>`
 */
@OptIn(UnstableApi::class)
class EncryptedExoDataSource(
    private val repository: VaultRepository
) : BaseDataSource(/* isNetwork = */ false) {

    companion object {
        fun buildUri(encryptedFileName: String): Uri = Uri.parse("vault://file/$encryptedFileName")
    }

    private var uri: Uri? = null
    private var reader: ChunkedAesGcmFile.RandomAccessReader? = null
    private var currentPosition: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val fileName = dataSpec.uri.path?.removePrefix("/")
            ?.takeIf { it.isNotBlank() }
            ?: throw IOException("Neispravan vault URI: ${dataSpec.uri}")

        val r = try {
            repository.openRandomAccessReader(fileName)
        } catch (e: Exception) {
            throw IOException("Nije moguće otvoriti enkriptiranu datoteku", e)
        }
        reader = r

        val totalLen = r.plaintextLength
        if (dataSpec.position > totalLen) {
            r.close()
            reader = null
            throw IOException("Pozicija izvan granica datoteke")
        }

        currentPosition = dataSpec.position
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            minOf(dataSpec.length, totalLen - currentPosition)
        } else {
            totalLen - currentPosition
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining <= 0L) return C.RESULT_END_OF_INPUT

        val r = reader ?: return C.RESULT_END_OF_INPUT
        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val readBytes = try {
            r.read(currentPosition, buffer, offset, toRead)
        } catch (e: Exception) {
            throw IOException("Greška pri dekripciji video/audio bloka", e)
        }
        if (readBytes <= 0) return C.RESULT_END_OF_INPUT

        currentPosition += readBytes
        bytesRemaining -= readBytes
        bytesTransferred(readBytes)
        return readBytes
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        try {
            reader?.close()
        } finally {
            reader = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}

@OptIn(UnstableApi::class)
class EncryptedExoDataSourceFactory(
    private val repository: VaultRepository
) : DataSource.Factory {
    override fun createDataSource(): DataSource = EncryptedExoDataSource(repository)
}
