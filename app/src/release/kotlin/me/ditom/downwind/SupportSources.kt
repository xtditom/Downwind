package me.ditom.downwind

import android.app.ActivityManager
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.webkit.WebView
import java.time.LocalDate
import me.ditom.downwind.download.QueueState
import me.ditom.downwind.engine.InstalledEngine
import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.presentation.Answer
import me.ditom.downwind.presentation.BuildKind
import me.ditom.downwind.presentation.DiagnosticFacts
import me.ditom.downwind.presentation.EngineSource
import me.ditom.downwind.presentation.JournalFact
import me.ditom.downwind.presentation.LookupProblem
import me.ditom.downwind.presentation.NetworkSnapshot
import me.ditom.downwind.presentation.ReportComponent
import me.ditom.downwind.presentation.ReportPart
import me.ditom.downwind.presentation.SystemFacts
import me.ditom.downwind.presentation.UpdateCheckRecord
import me.ditom.downwind.presentation.ageBand
import me.ditom.downwind.presentation.engineComponents
import me.ditom.downwind.presentation.recentProblems
import me.ditom.downwind.presentation.REPORT_PROBLEMS
import me.ditom.downwind.presentation.spaceBand
import me.ditom.downwind.presentation.standbyBucket

/*
 * The Android side of Support & Diagnostics: the few questions it asks the system, and the one place where the queue is
 * reduced to what the support page may use. Everything here reads local state. Nothing opens a connection, writes a file
 * or asks for a permission. The report itself is built by presentation/DiagnosticReport.kt from the closed facts below.
 */

/**
 * The last link check that failed in this session: the category and the time, never the link or a message. It lives in
 * memory only, so it is gone when the app's process ends, and a later check that works clears it.
 */
internal object LastLookup {
    @Volatile
    private var last: Pair<ListingFailure, Long>? = null

    fun failed(failure: ListingFailure) {
        last = failure to System.currentTimeMillis()
    }

    fun succeeded() {
        last = null
    }

    fun read(): Pair<ListingFailure, Long>? = last
}

/** What Android answers about this app. A question that throws, as a few vendor builds do, is answered "unknown". */
internal fun readSystemFacts(context: Context): SystemFacts {
    fun answer(read: () -> Boolean): Answer = try {
        if (read()) Answer.YES else Answer.NO
    } catch (_: RuntimeException) {
        Answer.UNKNOWN
    }
    val power = context.getSystemService(PowerManager::class.java)
    val activities = context.getSystemService(ActivityManager::class.java)
    val usage = context.getSystemService(UsageStatsManager::class.java)
    val notifications = context.getSystemService(NotificationManager::class.java)
    val free = try {
        StatFs(Environment.getExternalStorageDirectory().path).availableBytes
    } catch (_: RuntimeException) {
        null
    }
    return SystemFacts(
        notifications = answer { notifications.areNotificationsEnabled() },
        // Ignoring the optimisation is the exemption; "optimised" is the default and the one that may limit the app.
        batteryOptimised = answer { !power.isIgnoringBatteryOptimizations(context.packageName) },
        backgroundRestricted = answer { activities.isBackgroundRestricted },
        standby = standbyBucket(try { usage.appStandbyBucket } catch (_: RuntimeException) { null }),
        space = spaceBand(free),
    )
}

/**
 * The only place a stored job is read for support: its phase, the code of why it stopped and when. The title, the link,
 * the file name and the identifier are not read, so they cannot reach anything built from these facts.
 */
internal fun journalFacts(queue: QueueState): List<JournalFact> =
    queue.items.map { JournalFact(it.record.phase, it.record.reason, it.record.updatedAtMillis) }

/** What the report is built from, as the app holds it. */
internal class ReportSource(
    val profile: ExperienceProfile,
    val downloads: DownloadPreferences,
    val notifyCompleted: Boolean,
    val network: NetworkSnapshot,
    val system: SystemFacts,
    val queue: QueueState,
    val installed: InstalledEngine?,
    val bundledEngine: String?,
    val lastCheck: UpdateCheckRecord?,
    val lookup: Pair<ListingFailure, Long>?,
    val concurrentDownloads: Int = 1,
)

private fun part(name: String) = when (name) {
    "Python (CPython)" -> ReportPart.PYTHON
    "FFmpeg and FFprobe" -> ReportPart.FFMPEG
    "OpenSSL" -> ReportPart.OPENSSL
    "yt-dlp-ejs" -> ReportPart.EJS
    "certifi" -> ReportPart.CERTIFI
    else -> null
}

/** Reads the build and the app's own versions, then fills the closed list of report facts. Call it off the main thread. */
internal fun diagnosticFacts(context: Context, source: ReportSource): DiagnosticFacts {
    val now = System.currentTimeMillis()
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    val version = info.versionName.orEmpty()
    val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    val engine = source.installed
    val updated = engine != null && !engine.bundled
    return DiagnosticFacts(
        epochDay = LocalDate.now().toEpochDay(),
        appVersion = version,
        appBuild = info.longVersionCode.toInt(),
        buildKind = when {
            debuggable -> BuildKind.DEBUG
            version.endsWith("-internal") -> BuildKind.INTERNAL
            else -> BuildKind.RELEASE
        },
        androidRelease = Build.VERSION.RELEASE.orEmpty(),
        sdk = Build.VERSION.SDK_INT,
        abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
        manufacturer = Build.MANUFACTURER.orEmpty(),
        model = Build.MODEL.orEmpty(),
        webView = try { WebView.getCurrentWebViewPackage()?.versionName } catch (_: RuntimeException) { null },
        engineVersion = engine?.version,
        engineSource = when {
            engine == null -> EngineSource.UNKNOWN
            updated -> EngineSource.UPDATED
            else -> EngineSource.BUNDLED
        },
        bundledEngine = source.bundledEngine,
        components = engineComponents(engine?.version, updated).mapNotNull { c ->
            part(c.name)?.let { ReportComponent(it, c.version.orEmpty()) }
        },
        updateCheck = source.lastCheck?.outcome,
        updateCheckAge = source.lastCheck?.let { ageBand(it.atMillis, now) },
        profile = source.profile,
        downloads = source.downloads,
        notifyCompleted = source.notifyCompleted,
        network = source.network,
        system = source.system,
        queue = source.queue.items.groupingBy { it.record.phase }.eachCount(),
        problems = recentProblems(journalFacts(source.queue), now, REPORT_PROBLEMS),
        lookup = source.lookup?.let { LookupProblem(it.first, ageBand(it.second, now)) },
        concurrentDownloads = source.concurrentDownloads,
    )
}
