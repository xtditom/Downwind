package me.ditom.downwind.engine

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import me.ditom.downwind.transfer.fetchRelease
import me.ditom.downwind.transfer.openReleaseConnection

/**
 * Official yt-dlp release files over HTTPS. Nothing here decides what is trusted:
 * [EngineStore] authenticates whatever arrives. Sends no cookies or identifiers.
 */
internal object EngineReleases {
    private const val REPOSITORY = "https://github.com/yt-dlp/yt-dlp/releases"
    private const val TAG_PREFIX = "$REPOSITORY/tag/"

    /** The latest stable release tag, from the redirect of the public release page. */
    fun latestVersion(): String {
        val connection = openReleaseConnection(URL("$REPOSITORY/latest"))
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
        connect: (URL) -> HttpURLConnection = ::openReleaseConnection,
    ) {
        require(EngineVersion.isValid(version))
        val files = listOf(
            EngineStore.SUMS to EngineStore.MAX_SUMS,
            EngineStore.SIGNATURE to EngineStore.MAX_SIGNATURE,
            EngineStore.ENGINE to EngineStore.MAX_ENGINE,
        )
        for ((name, limit) in files) {
            fetchRelease(URL("$REPOSITORY/download/$version/$name"), limit.toLong(), nanoDeadline, cancelled, connect) {
                File(directory, name).outputStream()
            }
        }
    }
}
