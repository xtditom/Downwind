package me.ditom.downwind.engine

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Official yt-dlp release files over HTTPS. Nothing here decides what is trusted:
 * [EngineStore] authenticates whatever arrives. Sends no cookies or identifiers.
 */
internal object EngineReleases {
    private const val REPOSITORY = "https://github.com/yt-dlp/yt-dlp/releases"
    private const val TAG_PREFIX = "$REPOSITORY/tag/"
    private val hosts = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

    /** The latest stable release tag, from the redirect of the public release page. */
    fun latestVersion(): String {
        val connection = open(URL("$REPOSITORY/latest"))
        try {
            val location = connection.getHeaderField("Location").orEmpty()
            if (connection.responseCode !in 300..399 || !location.startsWith(TAG_PREFIX)) {
                throw IOException("Unexpected release response")
            }
            return location.removePrefix(TAG_PREFIX).takeIf(EngineVersion::isValid)
                ?: throw IOException("Unexpected release tag")
        } finally {
            connection.disconnect()
        }
    }

    fun download(
        version: String,
        directory: File,
        nanoDeadline: Long,
        cancelled: () -> Boolean,
        connect: (URL) -> HttpURLConnection = ::open,
    ) {
        require(EngineVersion.isValid(version))
        val files = listOf(
            EngineStore.SUMS to EngineStore.MAX_SUMS,
            EngineStore.SIGNATURE to EngineStore.MAX_SIGNATURE,
            EngineStore.ENGINE to EngineStore.MAX_ENGINE,
        )
        for ((name, limit) in files) {
            fetch(URL("$REPOSITORY/download/$version/$name"), File(directory, name), limit, nanoDeadline, cancelled, connect)
        }
    }

    private fun fetch(
        start: URL, target: File, limit: Int, nanoDeadline: Long, cancelled: () -> Boolean,
        connect: (URL) -> HttpURLConnection,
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
                    target.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        var total = 0
                        while (true) {
                            check()
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > limit) throw IOException("Release file exceeds its limit")
                            output.write(buffer, 0, count)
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

    private fun open(url: URL): HttpURLConnection {
        if (url.protocol != "https" || url.host !in hosts || url.port !in listOf(-1, 443) || url.userInfo != null) {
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
}
