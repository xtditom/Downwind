package me.ditom.downwind.transfer

import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/*
 * GitHub release files over HTTPS, for the engine updater and the app updater. Nothing here decides what is trusted:
 * each caller authenticates whatever arrives. No cookies or identifiers are sent.
 */

private val releaseHosts = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

/** Opens one release address. Anything but HTTPS to a GitHub release host is refused, redirects included. */
internal fun openReleaseConnection(url: URL): HttpURLConnection {
    if (url.protocol != "https" || url.host !in releaseHosts || url.port !in listOf(-1, 443) || url.userInfo != null) {
        throw IOException("Release destination denied")
    }
    return (url.openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        useCaches = false
        connectTimeout = 10_000
        readTimeout = 15_000
        setRequestProperty("User-Agent", "Downwind")
        setRequestProperty("Accept-Encoding", "identity")
    }
}

/**
 * Reads [start] into the stream [sink] opens, following at most three redirects, each through [connect]. It fails past
 * [limit] bytes, past [nanoDeadline] or once [cancelled]. [sink] is opened only for a successful answer, and
 * [progress] gets the bytes written so far.
 */
internal fun fetchRelease(
    start: URL,
    limit: Long,
    nanoDeadline: Long,
    cancelled: () -> Boolean,
    connect: (URL) -> HttpURLConnection = ::openReleaseConnection,
    progress: (Long) -> Unit = {},
    sink: () -> OutputStream,
) {
    fun check() {
        if (cancelled()) throw IOException("Cancelled")
        if (System.nanoTime() - nanoDeadline >= 0) throw IOException("Update download timed out")
    }
    var url = start
    repeat(4) {
        check()
        val connection = connect(url)
        try {
            val status = connection.responseCode
            if (status in 300..399) {
                url = URL(url, connection.getHeaderField("Location") ?: throw IOException("Missing redirect"))
                return@repeat
            }
            if (status != HttpURLConnection.HTTP_OK) throw IOException("Release file unavailable: $status")
            connection.inputStream.use { input ->
                sink().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        check()
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > limit) throw IOException("Release file exceeds its limit")
                        output.write(buffer, 0, count)
                        progress(total)
                    }
                }
            }
            return
        } finally {
            connection.disconnect()
        }
    }
    throw IOException("Too many redirects")
}
