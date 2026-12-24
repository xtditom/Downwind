package me.ditom.downwind.appupdate

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipFile
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/*
 * The Android side of the update rules: what the installed app is, what a downloaded file is, and the JSON of a
 * manifest. The decisions themselves are in AppRelease.kt.
 */

private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

private fun Array<Signature>?.digests(): Set<String> =
    orEmpty().map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).hex() }.toSet()

internal fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().hex()
}

internal fun installedApp(context: Context): InstalledApp {
    val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    return InstalledApp(
        info.versionName.orEmpty(), info.longVersionCode, info.signingInfo?.apkContentsSigners.digests(),
        Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS.toList(),
    )
}

private fun readApk(context: Context, file: File): ApkFacts? {
    // Android 10 collects a file's certificates only when the older flag is asked for too.
    @Suppress("DEPRECATION")
    val flags = PackageManager.GET_SIGNING_CERTIFICATES or
        if (Build.VERSION.SDK_INT < 30) PackageManager.GET_SIGNATURES else 0
    val info = context.packageManager.getPackageArchiveInfo(file.path, flags) ?: return null
    val signing = info.signingInfo
    val history = if (signing == null || signing.hasMultipleSigners()) null else signing.signingCertificateHistory
    val abis = ZipFile(file).use { zip ->
        zip.entries().asSequence().filter { it.name.startsWith("lib/") }
            .mapNotNull { it.name.split('/').getOrNull(1) }.toSet()
    }
    return ApkFacts(
        info.packageName, info.longVersionCode, signing?.apkContentsSigners.digests(), history.digests(),
        info.applicationInfo?.minSdkVersion ?: return null, abis,
    )
}

/** Size and digest first, then what Android reads from the file against the installed app. Null means it may install. */
internal fun verifyApk(context: Context, file: File, release: AppRelease, installed: InstalledApp): ApkProblem? = try {
    when {
        file.length() != release.apkBytes -> ApkProblem.SIZE
        sha256Of(file) != release.apkSha256 -> ApkProblem.DIGEST
        else -> apkProblem(readApk(context, file), release, installed, context.packageName)
    }
} catch (_: IOException) {
    ApkProblem.UNREADABLE
} catch (_: RuntimeException) {
    ApkProblem.UNREADABLE
}

private fun plain(value: Any?): Any? = when (value) {
    JSONObject.NULL -> null
    is JSONArray -> List(value.length()) { plain(value.get(it)) }
    else -> value
}

/** The top-level fields of a manifest, or null when it is not a JSON object. */
internal fun jsonFields(text: String): Map<String, Any?>? = try {
    val json = JSONObject(text.removePrefix("\uFEFF"))
    json.keys().asSequence().associateWith { plain(json.get(it)) }
} catch (_: JSONException) {
    null
}

internal fun jsonText(fields: Map<String, Any?>): String = JSONObject().apply {
    fields.forEach { (key, value) -> put(key, if (value is List<*>) JSONArray(value) else value) }
}.toString()
