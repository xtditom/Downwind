package me.ditom.downwind.thumbnails

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import javax.net.ssl.HttpsURLConnection

/** Fetches one thumbnail over HTTPS from the source's own host. It sends no cookies, follows no redirect and keeps nothing. */
internal class HttpsThumbnailFetcher : ThumbnailFetcher {
    override suspend fun fetch(source: ThumbnailSource): FetchResult = withContext(Dispatchers.IO) {
        if (!ThumbnailPolicy.allows(source)) return@withContext FetchResult.Failed(Failure.PERMANENT)
        val connection = try {
            URL(source.url).openConnection() as HttpsURLConnection
        } catch (_: IOException) {
            return@withContext FetchResult.Failed(Failure.TEMPORARY)
        }
        coroutineScope {
            // A blocked read cannot be interrupted, so cancelling closes the connection under it.
            val closer = launch {
                try {
                    awaitCancellation()
                } finally {
                    connection.disconnect()
                }
            }
            val result = read(connection)
            closer.cancel()
            result
        }
    }

    private fun read(connection: HttpsURLConnection): FetchResult = try {
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = ThumbnailPolicy.CONNECT_TIMEOUT_MS
        connection.readTimeout = ThumbnailPolicy.READ_TIMEOUT_MS
        connection.setRequestProperty("User-Agent", "Downwind")
        connection.setRequestProperty("Accept", "image/jpeg,image/webp")
        when (val code = connection.responseCode) {
            HttpURLConnection.HTTP_OK -> readBody(connection)
            408, 429 -> FetchResult.Failed(Failure.TEMPORARY)
            in 500..599 -> FetchResult.Failed(Failure.TEMPORARY)
            else -> FetchResult.Failed(if (code in 400..499 || code in 300..399) Failure.PERMANENT else Failure.TEMPORARY)
        }
    } catch (_: IOException) {
        FetchResult.Failed(Failure.TEMPORARY)
    } finally {
        connection.disconnect()
    }

    private fun readBody(connection: HttpsURLConnection): FetchResult {
        if (!ThumbnailPolicy.acceptsContentType(connection.contentType) ||
            !ThumbnailPolicy.acceptsLength(connection.contentLengthLong)
        ) {
            return FetchResult.Failed(Failure.PERMANENT)
        }
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        connection.inputStream.use { input ->
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > ThumbnailPolicy.MAX_BYTES) return FetchResult.Failed(Failure.PERMANENT)
            }
        }
        return FetchResult.Bytes(out.toByteArray())
    }
}

/** Decodes at the display size and refuses oversized sources from their header, before any pixel is allocated. */
internal fun decodeThumbnail(bytes: ByteArray): Bitmap? = try {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
        val size = info.size
        if (!ThumbnailPolicy.sourceSizeAllowed(size.width, size.height)) throw IOException("thumbnail too large")
        val (width, height) = ThumbnailPolicy.targetSize(size.width, size.height)
        decoder.setTargetSize(width, height)
    }
} catch (_: Exception) {
    null
}

/** The app's one thumbnail store. Nothing creates it until a screen asks for an image. */
internal object Thumbnails {
    private var store: ThumbnailStore<Bitmap>? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized
    fun get(context: Context): ThumbnailStore<Bitmap> = store ?: run {
        val memory = minOf(6L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 16)
        ThumbnailStore(
            fetcher = HttpsThumbnailFetcher(),
            disk = ThumbnailDiskCache(File(context.applicationContext.cacheDir, "thumbnails")),
            decode = ::decodeThumbnail,
            weigh = { it.allocationByteCount },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(2)),
            memoryBytes = memory,
        ).also { store = it }
    }
}
