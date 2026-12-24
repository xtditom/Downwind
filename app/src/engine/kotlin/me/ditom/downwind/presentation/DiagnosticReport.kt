package me.ditom.downwind.presentation

import java.time.LocalDate
import me.ditom.downwind.DownloadPreferences
import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.MAX_CONCURRENT_JOBS

/*
 * The diagnostic report. Privacy rests on where its data comes from, not on cleaning it afterwards:
 *
 *  1. Every field is read from a source that cannot hold personal content: Android's build constants, the app's own
 *     version and pinned component versions, Android's yes/no answers, preference enums, and enums or counts derived from
 *     the download queue by [recentProblems], which receives only a phase, a stored failure code and a time. The last
 *     failed link check adds a category, a code from [FailureCodes], a time and one yes/no.
 *  2. [DiagnosticFacts] is a closed list of enums, booleans, bounded numbers and a few version strings. There is no map of
 *     text and no field a link, title, file name, path or exception message could be put in. This file imports nothing
 *     from the history, the journal's records or the storage code, and a test keeps it so.
 *  3. As a last line of defence the few strings are filtered to a safe alphabet and the whole text has a size cap.
 *
 * The report is the same for every experience profile. It is built only when the user asks, and it goes nowhere unless
 * the user copies or shares it.
 */

internal enum class BuildKind { RELEASE, INTERNAL, DEBUG, OTHER }

internal enum class EngineSource { BUNDLED, UPDATED, UNKNOWN }

/** The pinned components the report names. A closed list, so no component name can carry text from anywhere else. */
internal enum class ReportPart(val label: String) {
    PYTHON("Python"), FFMPEG("FFmpeg"), OPENSSL("OpenSSL"), EJS("EJS"), CERTIFI("certifi"),
}

internal class ReportComponent(val part: ReportPart, val version: String)

internal class DiagnosticFacts(
    val epochDay: Long,
    val appVersion: String,
    val appBuild: Int,
    val buildKind: BuildKind,
    val androidRelease: String,
    val sdk: Int,
    val abi: String,
    val manufacturer: String,
    val model: String,
    val webView: String?,
    val engineVersion: String?,
    val engineSource: EngineSource,
    val bundledEngine: String?,
    val components: List<ReportComponent>,
    val updateCheck: CheckOutcome?,
    val updateCheckAge: AgeBand?,
    val profile: ExperienceProfile,
    val downloads: DownloadPreferences,
    val notifyCompleted: Boolean,
    val network: NetworkSnapshot,
    val system: SystemFacts,
    /** Jobs in the queue by phase, counts only. */
    val queue: Map<JobPhase, Int>,
    val problems: List<ProblemEntry>,
    val lookup: LookupProblem?,
    /** The preference, a small number: how many downloads may run at once. */
    val concurrentDownloads: Int = 1,
)

/** The most problem lines a report carries, in every profile. */
internal const val REPORT_PROBLEMS = 8

private const val MAX_REPORT_CHARS = 3000
private val VERSION = Regex("[0-9A-Za-z.+_-]{1,40}")

private fun version(value: String?) = value?.takeIf { VERSION.matches(it) } ?: "unknown"

private val PLAIN = Regex("[A-Za-z0-9 ._+-]{1,30}")

/** The maker, model and ABI Android reports. Anything that is not a short plain name is replaced, not cleaned. */
private fun plain(value: String) = value.trim().takeIf { PLAIN.matches(it) } ?: "unknown"

private fun word(value: Enum<*>) = value.name.lowercase().replace('_', ' ')

private fun age(band: AgeBand?) = when (band) {
    AgeBand.HOUR -> "within the last hour"
    AgeBand.DAY -> "within the last day"
    AgeBand.WEEK -> "within the last week"
    AgeBand.OLDER -> "more than a week ago"
    null -> "unknown"
}

private fun yesNo(answer: Answer, yes: String, no: String) = when (answer) {
    Answer.YES -> yes
    Answer.NO -> no
    Answer.UNKNOWN -> "unknown"
    Answer.UNAVAILABLE -> "not available on this Android version"
}

/** The exact text the user sees in the preview and then copies or shares. Fixed fields, in a fixed order. */
internal fun renderReport(facts: DiagnosticFacts): String = buildString {
    fun line(text: String = "") = append(text).append('\n')
    line("Downwind diagnostic report")
    line("Made on this phone on request. Nothing was sent.")
    line("Date: ${LocalDate.ofEpochDay(facts.epochDay.coerceIn(0, 100_000))}")
    line()
    line("App")
    line("  Version: ${version(facts.appVersion)} (${facts.appBuild.coerceIn(0, 999_999)})")
    line("  Build: ${word(facts.buildKind)}")
    line("Android")
    line("  Version: ${version(facts.androidRelease)} (API ${facts.sdk.coerceIn(0, 99)})")
    line("  ABI: ${plain(facts.abi)}")
    val maker = plain(facts.manufacturer)
    val model = plain(facts.model)
    // Many phones repeat the maker at the start of the model.
    line("  Device: " + if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model")
    line("  WebView: ${version(facts.webView)}")
    line("Engine")
    line(
        "  yt-dlp: ${version(facts.engineVersion)} (${word(facts.engineSource)}; bundled ${version(facts.bundledEngine)})",
    )
    facts.components.take(ReportPart.entries.size).forEach { line("  ${it.part.label}: ${version(it.version)}") }
    line(
        "  Update check: " + (facts.updateCheck?.let { "${word(it)}, ${age(facts.updateCheckAge)}" } ?: "not made"),
    )
    line("Settings")
    line("  Profile: ${word(facts.profile)}")
    val d = facts.downloads
    line("  Media: ${word(d.kind)}, quality ${word(d.quality)}, frame rate ${word(d.frameRate)}")
    line("  Files: video ${word(d.videoFile)}, audio ${word(d.audioFile)}")
    line("  Avoid unplayable presets: ${if (d.avoidUnplayable) "on" else "off"}")
    line("  Completion notifications: ${if (facts.notifyCompleted) "on" else "off"}")
    line("  Downloads at the same time: ${facts.concurrentDownloads.coerceIn(1, MAX_CONCURRENT_JOBS)}")
    line("State")
    line("  Network: ${word(facts.network.state)}, ${word(facts.network.kind)}")
    line("  Notifications: ${yesNo(facts.system.notifications, "allowed", "blocked")}")
    line("  Battery optimisation: ${yesNo(facts.system.batteryOptimised, "on", "off")}")
    line("  Background restriction: ${yesNo(facts.system.backgroundRestricted, "on", "off")}")
    line("  Standby bucket: ${word(facts.system.standby)}")
    line("  Free space: ${word(facts.system.space)}")
    val queue = JobPhase.entries.filter { (facts.queue[it] ?: 0) > 0 }
        .joinToString(", ") { "${word(it)} ${(facts.queue[it] ?: 0).coerceIn(0, 999)}" }
    line("  Queue: ${queue.ifEmpty { "empty" }}")
    line("Recent problems")
    if (facts.problems.isEmpty() && facts.lookup == null) line("  none in the queue")
    facts.problems.take(REPORT_PROBLEMS).forEach {
        line("  ${word(it.phase)}: ${it.code}, ${age(it.age)}")
    }
    facts.lookup?.let {
        val code = it.code?.takeIf(FailureCodes::accepts)?.let { known -> " ($known)" }.orEmpty()
        val later = if (it.laterSuccess) "; a later check worked" else ""
        line("  Last link check: ${it.failure.name}$code, ${age(it.age)}$later")
    }
}.take(MAX_REPORT_CHARS)
