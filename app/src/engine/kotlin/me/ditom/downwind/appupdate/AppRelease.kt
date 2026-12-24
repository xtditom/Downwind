package me.ditom.downwind.appupdate

import java.time.DateTimeException
import java.time.LocalDate
import me.ditom.downwind.presentation.ReleaseStage
import me.ditom.downwind.presentation.ReleaseVersion

/*
 * What a Downwind release says about itself (its release-manifest.json) and the rules that decide whether it may be
 * offered and installed. No Android and no network, so every rule is tested with plain values. A manifest is untrusted:
 * it chooses what is offered, and the APK is then checked against the installed app.
 */

internal const val REPOSITORY = "https://github.com/xtditom/Downwind"
internal const val MANIFEST_NAME = "release-manifest.json"

/** The manifest format this build reads. A higher number needs the releases page. */
internal const val MANIFEST_SCHEMA = 2
internal const val MAX_MANIFEST_BYTES = 64L * 1024
internal const val MAX_APK_BYTES = 200L * 1024 * 1024
private const val MAX_NOTES = 20
private const val MAX_NOTE_CHARS = 300

private val sha256 = Regex("[0-9a-f]{64}")
private val abiName = Regex("[a-z0-9_-]{2,20}")

internal data class AppRelease(
    val versionName: String,
    val versionCode: Long,
    val releasedAt: LocalDate,
    val stage: ReleaseStage,
    val apkName: String,
    val apkBytes: Long,
    val apkSha256: String,
    val signerSha256: String,
    val formerSignerSha256: List<String>,
    val minSdk: Int,
    val abi: String,
    val notes: List<String>,
) {
    val tag get() = "v$versionName"

    /** Built from validated parts only, never from an address the manifest names. */
    val apkUrl get() = "$REPOSITORY/releases/download/$tag/$apkName"

    /** The manifest fields, for keeping what was found. [candidate] reads and checks them again. */
    fun toMap(): Map<String, Any?> = buildMap {
        put("schema", MANIFEST_SCHEMA)
        put("versionName", versionName)
        put("versionCode", versionCode)
        put("releasedAt", releasedAt.toString())
        put("stage", stage.label)
        put("apk", apkName)
        put("apkBytes", apkBytes)
        put("apkSha256", apkSha256)
        put("signerCertSha256", signerSha256)
        if (formerSignerSha256.isNotEmpty()) put("formerSignerCertSha256", formerSignerSha256)
        put("minSdk", minSdk)
        put("abi", abi)
        put("notes", notes)
    }
}

/** The installed app, as far as an update decision needs it. */
internal data class InstalledApp(
    val versionName: String,
    val versionCode: Long,
    val signerSha256: Set<String>,
    val sdk: Int,
    val abis: List<String>,
) {
    private val version get() = ReleaseVersion.parse(versionName)

    /** An unreadable name counts as Alpha, the stage that accepts everything. */
    val stage get() = version?.stage ?: ReleaseStage.ALPHA

    /** The tag of the installed release; a suffix such as `-internal` is not part of it. */
    val tag get() = version?.let { "v${it.name}" }
}

/** Why a newer release cannot be installed from inside the app. */
internal enum class PageReason { NEWER_FORMAT, NOT_FOR_DEVICE, OTHER_SIGNER }

/** What one release's manifest means for this installation. */
internal sealed interface Candidate {
    data class Installable(val release: AppRelease) : Candidate
    data object NotNewer : Candidate
    data class ForReleasesPage(val reason: PageReason, val versionCode: Long) : Candidate

    /** It says nothing usable, so nothing may be concluded about this release. */
    data object Unreadable : Candidate
}

private fun Map<String, Any?>.whole(key: String): Long? = when (val value = this[key]) {
    is Int -> value.toLong()
    is Long -> value
    else -> null
}

private fun Map<String, Any?>.text(key: String) = this[key] as? String

private fun strings(value: Any?, most: Int, longest: Int): List<String>? {
    val list = value as? List<*> ?: return null
    if (list.size > most) return null
    return list.map { item -> (item as? String)?.takeIf { it.length <= longest } ?: return null }
}

/** Reads the manifest published under [tag]. */
internal fun candidate(tag: String, manifest: Map<String, Any?>, installed: InstalledApp): Candidate {
    val code = manifest.whole("versionCode")?.takeIf { it > 0 } ?: return Candidate.Unreadable
    if (manifest["rehearsal"] == true) return Candidate.NotNewer
    // Android compares codes and nothing else. An older manifest format is enough to know that much.
    if (code <= installed.versionCode) return Candidate.NotNewer
    if (!manifest.containsKey("schema")) return Candidate.ForReleasesPage(PageReason.NEWER_FORMAT, code)
    val schema = manifest.whole("schema") ?: return Candidate.Unreadable
    if (schema > MANIFEST_SCHEMA) return Candidate.ForReleasesPage(PageReason.NEWER_FORMAT, code)
    if (schema != MANIFEST_SCHEMA.toLong()) return Candidate.Unreadable

    val release = read(tag, code, manifest) ?: return Candidate.Unreadable
    return when {
        release.abi !in installed.abis || release.minSdk > installed.sdk ->
            Candidate.ForReleasesPage(PageReason.NOT_FOR_DEVICE, code)
        // Android would refuse the file, so it is not downloaded. After a key rotation the older certificates are listed.
        installed.signerSha256.none { it == release.signerSha256 || it in release.formerSignerSha256 } ->
            Candidate.ForReleasesPage(PageReason.OTHER_SIGNER, code)
        else -> Candidate.Installable(release)
    }
}

private fun read(tag: String, code: Long, manifest: Map<String, Any?>): AppRelease? {
    val name = manifest.text("versionName") ?: return null
    val version = ReleaseVersion.parse(name)?.takeIf { it.name == name && "v$name" == tag } ?: return null
    if (manifest.text("stage") != version.stage.label) return null
    val released = try {
        LocalDate.parse(manifest.text("releasedAt") ?: return null)
    } catch (_: DateTimeException) {
        return null
    }
    val abi = manifest.text("abi")?.takeIf(abiName::matches) ?: return null
    val apk = manifest.text("apk")?.takeIf { it == "Downwind-$name-$abi.apk" } ?: return null
    val bytes = manifest.whole("apkBytes")?.takeIf { it in 1..MAX_APK_BYTES } ?: return null
    val digest = manifest.text("apkSha256")?.takeIf(sha256::matches) ?: return null
    val signer = manifest.text("signerCertSha256")?.takeIf(sha256::matches) ?: return null
    val former = if (!manifest.containsKey("formerSignerCertSha256")) emptyList()
    else strings(manifest["formerSignerCertSha256"], 8, 64)?.takeIf { it.all(sha256::matches) } ?: return null
    val minSdk = manifest.whole("minSdk")?.takeIf { it in 1..10_000 }?.toInt() ?: return null
    val notes = strings(manifest["notes"], MAX_NOTES, MAX_NOTE_CHARS) ?: return null
    return AppRelease(name, code, released, version.stage, apk, bytes, digest, signer, former, minSdk, abi, notes)
}

/** What Android reads from a downloaded APK file. [abis] are its native library folders; empty means it has none. */
internal data class ApkFacts(
    val packageName: String,
    val versionCode: Long,
    val signerSha256: Set<String>,
    val signerHistorySha256: Set<String>,
    val minSdk: Int,
    val abis: Set<String>,
)

internal enum class ApkProblem { SIZE, DIGEST, UNREADABLE, PACKAGE, VERSION, SIGNER, DEVICE }

/** The signer must be the installed app's, or a certificate that records it in its rotation history. */
internal fun signerAccepted(installed: Set<String>, apk: Set<String>, history: Set<String>): Boolean =
    installed.isNotEmpty() && apk.isNotEmpty() &&
        (installed == apk || installed.size == 1 && apk.size == 1 && installed.first() in history)

/**
 * Whether a downloaded file, whose size and digest already matched the manifest, may be installed over the app. The
 * installed app is the reference for the package and the signer, never the manifest.
 */
internal fun apkProblem(
    facts: ApkFacts?, release: AppRelease, installed: InstalledApp, packageName: String,
): ApkProblem? = when {
    facts == null -> ApkProblem.UNREADABLE
    facts.packageName != packageName -> ApkProblem.PACKAGE
    facts.versionCode != release.versionCode || facts.versionCode <= installed.versionCode -> ApkProblem.VERSION
    !signerAccepted(installed.signerSha256, facts.signerSha256, facts.signerHistorySha256) -> ApkProblem.SIGNER
    facts.minSdk > installed.sdk || facts.abis.isNotEmpty() && facts.abis.none { it in installed.abis } ->
        ApkProblem.DEVICE
    else -> null
}
