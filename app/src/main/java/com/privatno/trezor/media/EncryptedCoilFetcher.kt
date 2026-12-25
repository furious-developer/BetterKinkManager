package com.privatno.trezor.media

import android.content.Context
import android.os.Build
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.Options
import com.privatno.trezor.data.VaultRepository
import okio.Buffer

data class EncryptedMediaKey(
    val fileName: String,
    val isGif: Boolean = false
)

class EncryptedCoilFetcher(
    private val data: EncryptedMediaKey,
    private val options: Options,
    private val repository: VaultRepository
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val bytes = repository.decryptFileToBytes(data.fileName)
        val buffer = Buffer().write(bytes)
        val mime = if (data.isGif) "image/gif" else null
        return SourceResult(
            source = ImageSource(source = buffer, context = options.context),
            mimeType = mime,
            dataSource = DataSource.MEMORY
        )
    }

    class Factory(private val repository: VaultRepository) : Fetcher.Factory<EncryptedMediaKey> {
        override fun create(data: EncryptedMediaKey, options: Options, imageLoader: ImageLoader): Fetcher {
            return EncryptedCoilFetcher(data, options, repository)
        }
    }
}

fun createSecureImageLoader(context: Context, repository: VaultRepository): ImageLoader {
    return ImageLoader.Builder(context)
        .diskCache(null)
        .diskCachePolicy(CachePolicy.DISABLED)
        .networkCachePolicy(CachePolicy.DISABLED)
        .memoryCache {
            MemoryCache.Builder(context)
                .maxSizePercent(0.20)
                .build()
        }
        .components {
            add(EncryptedCoilFetcher.Factory(repository))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                add(ImageDecoderDecoder.Factory())
            } else {
                add(GifDecoder.Factory())
            }
        }
        .crossfade(false)
        .build()
}
