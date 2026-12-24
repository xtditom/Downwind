package me.ditom.downwind.presentation

import me.ditom.downwind.ExperienceProfile
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.media.MediaPostprocessFailure
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.transfer.TransferFailure

/*
 * The rules of Settings > Support & Diagnostics, with no Compose and no Android. The screen and the diagnostic report
 * both read from here. Nothing in this file holds a link, a title, a file name or any text a user or a site wrote: every
 * value is an enum or a number, which is what keeps the report free of personal content (see DiagnosticReport.kt).
 */

/** What Android answered to a yes-or-no question about this app, or why it did not. */
internal enum class Answer { YES, NO, UNKNOWN, UNAVAILABLE }

internal enum class SpaceBand { PLENTY, LOW, VERY_LOW, UNKNOWN }

private const val MIB = 1024L * 1024
internal const val VERY_LOW_SPACE_MIB = 500L
internal const val LOW_SPACE_MIB = 2048L

/** Free space in the bands the page shows. A band, not a figure: it is guidance, and a video can be larger than any. */
internal fun spaceBand(freeBytes: Long?): SpaceBand = when {
    freeBytes == null || freeBytes < 0 -> SpaceBand.UNKNOWN
    freeBytes < VERY_LOW_SPACE_MIB * MIB -> SpaceBand.VERY_LOW
    freeBytes < LOW_SPACE_MIB * MIB -> SpaceBand.LOW
    else -> SpaceBand.PLENTY
}

/** Android's standby bucket numbers, as `UsageStatsManager` reports them; they are fixed values of the platform. */
internal fun standbyBucket(value: Int?): StandbyBucket = when {
    value == null -> StandbyBucket.UNKNOWN
    value <= 5 -> StandbyBucket.EXEMPTED
    value <= 10 -> StandbyBucket.ACTIVE
    value <= 20 -> StandbyBucket.WORKING_SET
    value <= 30 -> StandbyBucket.FREQUENT
    value <= 40 -> StandbyBucket.RARE
    value <= 45 -> StandbyBucket.RESTRICTED
    else -> StandbyBucket.NEVER
}

internal enum class StandbyBucket { EXEMPTED, ACTIVE, WORKING_SET, FREQUENT, RARE, RESTRICTED, NEVER, UNKNOWN, UNAVAILABLE }

/** What Android reports about this app, read once on request. Everything is an answer, never an inference. */
internal data class SystemFacts(
    val notifications: Answer,
    /** YES: Android may limit the app in the background (the default). NO: the user exempted it. */
    val batteryOptimised: Answer,
    val backgroundRestricted: Answer,
    val standby: StandbyBucket,
    val space: SpaceBand,
) {
    companion object {
        val UNREAD = SystemFacts(Answer.UNKNOWN, Answer.UNKNOWN, Answer.UNKNOWN, StandbyBucket.UNKNOWN, SpaceBand.UNKNOWN)
    }
}

/** Verified: Android answered and nothing is wrong. Unchecked: nothing was tested, so nothing is claimed. */
internal enum class CheckState { VERIFIED, ATTENTION, PROBLEM, UNKNOWN, UNAVAILABLE, UNCHECKED }

internal enum class ReadinessItem { NETWORK, ENGINE, NOTIFICATIONS, STORAGE, BACKGROUND, YOUTUBE, APP }

internal enum class Finding {
    NETWORK_OK, NETWORK_LIMITED, NETWORK_NONE, NETWORK_UNKNOWN,
    ENGINE_OK, ENGINE_UPDATE, ENGINE_CHANGING, ENGINE_CHECK_FAILED, ENGINE_UNKNOWN,
    NOTIFICATIONS_ON, NOTIFICATIONS_OFF, NOTIFICATIONS_UNKNOWN,
    STORAGE_PLENTY, STORAGE_LOW, STORAGE_VERY_LOW, STORAGE_UNKNOWN,
    BACKGROUND_NONE_FOUND, BACKGROUND_RESTRICTED, BACKGROUND_LIMITED, BACKGROUND_UNKNOWN,
    YOUTUBE_NOT_TESTED, APP_NOT_CHECKED, APP_CHECKING, APP_NO_NEWER, APP_UPDATE, APP_CHECK_INCOMPLETE,
}

/** Where a row's action leads. Android's own screens are opened, never changed. */
internal enum class SupportAction { NONE, CONNECTIVITY, ENGINE_PAGE, APP_NOTIFICATIONS, FILES_PAGE, APP_INFO, UPDATE_PAGE }

internal data class Check(
    val item: ReadinessItem,
    val state: CheckState,
    val finding: Finding,
    val action: SupportAction = SupportAction.NONE,
    /** The network row is named for what the connection is. */
    val network: NetworkKind = NetworkKind.UNKNOWN,
)

private fun StatusLevel.asState() = when (this) {
    StatusLevel.READY -> CheckState.VERIFIED
    StatusLevel.ATTENTION -> CheckState.ATTENTION
    StatusLevel.PROBLEM -> CheckState.PROBLEM
    StatusLevel.UNKNOWN, StatusLevel.CHECKING -> CheckState.UNKNOWN
}

/**
 * The readiness rows. Network and engine come from the Status Center's own report, so the two never disagree; the rest
 * are Android's answers about this app. The last two rows say what has not been tested. No row says downloads will work.
 */
internal fun readiness(status: StatusReport, system: SystemFacts): List<Check> {
    val net = status.rows.first { it.component == StatusComponent.NETWORK }
    val engine = status.rows.first { it.component == StatusComponent.ENGINE }
    val network = Check(
        ReadinessItem.NETWORK, net.level.asState(),
        when (net.detail) {
            StatusDetail.WORKING -> Finding.NETWORK_OK
            StatusDetail.LIMITED_INTERNET -> Finding.NETWORK_LIMITED
            StatusDetail.NO_CONNECTION -> Finding.NETWORK_NONE
            else -> Finding.NETWORK_UNKNOWN
        },
        if (net.level == StatusLevel.READY) SupportAction.NONE else SupportAction.CONNECTIVITY, net.kind,
    )
    val engineCheck = Check(
        ReadinessItem.ENGINE, engine.level.asState(),
        when (engine.detail) {
            StatusDetail.WORKING -> Finding.ENGINE_OK
            StatusDetail.UPDATE_AVAILABLE -> Finding.ENGINE_UPDATE
            StatusDetail.ENGINE_CHANGING -> Finding.ENGINE_CHANGING
            StatusDetail.UPDATE_CHECK_FAILED -> Finding.ENGINE_CHECK_FAILED
            else -> Finding.ENGINE_UNKNOWN
        },
        if (engine.level == StatusLevel.READY) SupportAction.NONE else SupportAction.ENGINE_PAGE,
    )
    val notifications = when (system.notifications) {
        Answer.YES -> Check(ReadinessItem.NOTIFICATIONS, CheckState.VERIFIED, Finding.NOTIFICATIONS_ON)
        Answer.NO -> Check(
            ReadinessItem.NOTIFICATIONS, CheckState.ATTENTION, Finding.NOTIFICATIONS_OFF, SupportAction.APP_NOTIFICATIONS,
        )
        else -> Check(ReadinessItem.NOTIFICATIONS, CheckState.UNKNOWN, Finding.NOTIFICATIONS_UNKNOWN)
    }
    val storage = when (system.space) {
        SpaceBand.PLENTY -> Check(ReadinessItem.STORAGE, CheckState.VERIFIED, Finding.STORAGE_PLENTY)
        SpaceBand.LOW -> Check(ReadinessItem.STORAGE, CheckState.ATTENTION, Finding.STORAGE_LOW, SupportAction.FILES_PAGE)
        SpaceBand.VERY_LOW ->
            Check(ReadinessItem.STORAGE, CheckState.PROBLEM, Finding.STORAGE_VERY_LOW, SupportAction.FILES_PAGE)
        SpaceBand.UNKNOWN -> Check(ReadinessItem.STORAGE, CheckState.UNKNOWN, Finding.STORAGE_UNKNOWN)
    }
    val limitedBucket = system.standby == StandbyBucket.RESTRICTED || system.standby == StandbyBucket.RARE ||
        system.standby == StandbyBucket.NEVER
    val background = when {
        system.backgroundRestricted == Answer.YES ->
            Check(ReadinessItem.BACKGROUND, CheckState.PROBLEM, Finding.BACKGROUND_RESTRICTED, SupportAction.APP_INFO)
        limitedBucket ->
            Check(ReadinessItem.BACKGROUND, CheckState.ATTENTION, Finding.BACKGROUND_LIMITED, SupportAction.APP_INFO)
        system.backgroundRestricted == Answer.UNAVAILABLE && system.standby == StandbyBucket.UNAVAILABLE ->
            Check(ReadinessItem.BACKGROUND, CheckState.UNAVAILABLE, Finding.BACKGROUND_UNKNOWN)
        system.backgroundRestricted == Answer.NO ->
            Check(ReadinessItem.BACKGROUND, CheckState.VERIFIED, Finding.BACKGROUND_NONE_FOUND)
        else -> Check(ReadinessItem.BACKGROUND, CheckState.UNKNOWN, Finding.BACKGROUND_UNKNOWN)
    }
    val app = status.rows.first { it.component == StatusComponent.APP }
    val appCheck = when (app.detail) {
        StatusDetail.UPDATE_AVAILABLE ->
            Check(ReadinessItem.APP, CheckState.ATTENTION, Finding.APP_UPDATE, SupportAction.UPDATE_PAGE)
        StatusDetail.NO_NEWER_APP -> Check(ReadinessItem.APP, CheckState.VERIFIED, Finding.APP_NO_NEWER)
        StatusDetail.UPDATE_CHECK_FAILED ->
            Check(ReadinessItem.APP, CheckState.UNKNOWN, Finding.APP_CHECK_INCOMPLETE, SupportAction.UPDATE_PAGE)
        StatusDetail.CHECKING -> Check(ReadinessItem.APP, CheckState.UNKNOWN, Finding.APP_CHECKING)
        else -> Check(ReadinessItem.APP, CheckState.UNCHECKED, Finding.APP_NOT_CHECKED, SupportAction.UPDATE_PAGE)
    }
    return listOf(
        network, engineCheck, notifications, storage, background,
        Check(ReadinessItem.YOUTUBE, CheckState.UNCHECKED, Finding.YOUTUBE_NOT_TESTED),
        appCheck,
    )
}

/** How much of the support page each profile shows. The report itself is the same for all three. */
internal data class SupportDepth(
    /** How many recent problems are listed. */
    val problems: Int,
    /** A supporting fact under a readiness row (connection kind, space band, battery state). */
    val facts: Boolean,
    /** Precise terms: reason codes and exact wording. */
    val technical: Boolean,
    /** The likely cause in a troubleshooting entry. */
    val cause: Boolean,
    /** Entries that match a finding start open. */
    val expandMatching: Boolean,
    /** What the report contains is open when the page opens. */
    val includedOpen: Boolean,
)

internal fun supportDepth(profile: ExperienceProfile) = forProfile(
    profile,
    SupportDepth(problems = 3, facts = false, technical = false, cause = false, expandMatching = false, includedOpen = false),
    SupportDepth(problems = 5, facts = true, technical = false, cause = true, expandMatching = false, includedOpen = false),
    SupportDepth(problems = 8, facts = true, technical = true, cause = true, expandMatching = true, includedOpen = true),
)

/** How long ago, in coarse bands, so a problem is placed in time without a timestamp. */
internal enum class AgeBand { HOUR, DAY, WEEK, OLDER }

internal fun ageBand(thenMillis: Long, nowMillis: Long): AgeBand {
    val age = (nowMillis - thenMillis).coerceAtLeast(0)
    return when {
        age < HOUR_MILLIS -> AgeBand.HOUR
        age < 24 * HOUR_MILLIS -> AgeBand.DAY
        age < 7 * 24 * HOUR_MILLIS -> AgeBand.WEEK
        else -> AgeBand.OLDER
    }
}

private const val HOUR_MILLIS = 60 * 60 * 1000L

/** Why something stopped, in terms a person can act on. */
internal enum class ProblemCause {
    STORAGE, CONNECTION, SECURE_CONNECTION, SERVER_REPLY, TOO_LARGE, FORMAT_UNAVAILABLE, BAD_MEDIA, PROCESSING, SAVING,
    ENGINE, YOUTUBE_CHANGED, REFUSED, VIDEO_ACCESS, LINK, WEBVIEW, STOPPED, APP_STOPPED, EXPIRED, OTHER,
}

private fun TransferFailure.cause() = when (this) {
    TransferFailure.STORAGE -> ProblemCause.STORAGE
    TransferFailure.DEADLINE -> ProblemCause.CONNECTION
    TransferFailure.TLS -> ProblemCause.SECURE_CONNECTION
    TransferFailure.UNEXPECTED_RESPONSE, TransferFailure.ARTIFACT_MISMATCH, TransferFailure.POLICY_DENIED ->
        ProblemCause.SERVER_REPLY
    TransferFailure.SIZE_LIMIT -> ProblemCause.TOO_LARGE
    TransferFailure.INVALID_MEDIA -> ProblemCause.BAD_MEDIA
    TransferFailure.ENGINE -> ProblemCause.ENGINE
    TransferFailure.INTERRUPTED, TransferFailure.CANCELLED -> ProblemCause.STOPPED
    TransferFailure.INVALID_INPUT, TransferFailure.BUSY, TransferFailure.CLEANUP -> ProblemCause.OTHER
}

private fun MediaPostprocessFailure.cause() = when (this) {
    MediaPostprocessFailure.STORAGE -> ProblemCause.STORAGE
    MediaPostprocessFailure.INVALID_MEDIA, MediaPostprocessFailure.INCOMPATIBLE_INPUT,
    MediaPostprocessFailure.INVALID_OUTPUT, MediaPostprocessFailure.MISSING_INPUT -> ProblemCause.BAD_MEDIA
    MediaPostprocessFailure.CANCELLED -> ProblemCause.STOPPED
    MediaPostprocessFailure.BUSY, MediaPostprocessFailure.DEADLINE, MediaPostprocessFailure.FFMPEG,
    MediaPostprocessFailure.CLEANUP -> ProblemCause.PROCESSING
}

private fun PublicationFailure.cause() =
    if (this == PublicationFailure.CANCELLED) ProblemCause.STOPPED else ProblemCause.SAVING

internal fun ListingFailure.cause() = when (this) {
    ListingFailure.UNSUPPORTED_URL -> ProblemCause.LINK
    ListingFailure.NETWORK, ListingFailure.TIMEOUT -> ProblemCause.CONNECTION
    ListingFailure.UNREVIEWED_PLAYER, ListingFailure.EXTRACTION -> ProblemCause.YOUTUBE_CHANGED
    ListingFailure.REFUSED -> ProblemCause.REFUSED
    ListingFailure.ACCESS -> ProblemCause.VIDEO_ACCESS
    ListingFailure.WEBVIEW -> ProblemCause.WEBVIEW
    ListingFailure.RUNTIME -> ProblemCause.ENGINE
}

/** A cause and the code behind it. The code is built from an enum's name here, never copied from the stored text. */
internal data class Parsed(val cause: ProblemCause, val code: String)

private val OTHER = Parsed(ProblemCause.OTHER, "OTHER")

/**
 * Reads the code a stopped job stored. Only a known code is recognised, by looking it up in the enums that produce it;
 * anything else is [OTHER], so stored text never travels further than this function.
 */
internal fun parseReason(reason: String?): Parsed {
    if (reason == null) return OTHER
    TransferFailure.entries.firstOrNull { "TRANSFER_${it.name}" == reason }?.let { return Parsed(it.cause(), reason) }
    MediaPostprocessFailure.entries.firstOrNull { "PROCESSING_${it.name}" == reason }?.let { return Parsed(it.cause(), reason) }
    PublicationFailure.entries.firstOrNull { "PUBLICATION_${it.name}" == reason }?.let { return Parsed(it.cause(), reason) }
    ListingFailure.entries.firstOrNull { "LISTING_${it.name}" == reason }?.let { return Parsed(it.cause(), reason) }
    return when (reason) {
        "STOPPED" -> Parsed(ProblemCause.STOPPED, reason)
        "PROCESS_STOPPED" -> Parsed(ProblemCause.APP_STOPPED, reason)
        "EXPIRED" -> Parsed(ProblemCause.EXPIRED, reason)
        "FORMAT_UNAVAILABLE" -> Parsed(ProblemCause.FORMAT_UNAVAILABLE, reason)
        "ENGINE_UNAVAILABLE" -> Parsed(ProblemCause.ENGINE, reason)
        else -> OTHER
    }
}

/** The only fields of a stopped download that leave the queue's own data: the phase, a known cause and a coarse age. */
internal data class ProblemEntry(
    val phase: JobPhase,
    val cause: ProblemCause,
    val code: String,
    val next: NextStep?,
    val age: AgeBand,
)

/** What the adapter hands over for one job: no title, no id, no address. */
internal class JournalFact(val phase: JobPhase, val reason: String?, val updatedAtMillis: Long)

/** Failed and interrupted jobs, newest first. Paused and cancelled jobs are the user's own choices, not problems. */
internal fun recentProblems(facts: List<JournalFact>, nowMillis: Long, limit: Int): List<ProblemEntry> =
    facts.filter { it.phase == JobPhase.FAILED || it.phase == JobPhase.INTERRUPTED }
        .sortedByDescending { it.updatedAtMillis }
        .take(limit)
        .map {
            val parsed = parseReason(it.reason)
            ProblemEntry(it.phase, parsed.cause, parsed.code, nextStep(it.phase, it.reason), ageBand(it.updatedAtMillis, nowMillis))
        }

/** The last link check that failed: its category, its short code and whether a later check worked. */
internal data class LookupProblem(
    val failure: ListingFailure,
    val age: AgeBand,
    val code: String? = null,
    val laterSuccess: Boolean = false,
)

internal enum class Topic { CHECK_FAILS, BACKGROUND, SLOW, SPACE, FILE, ENGINE, NOTIFICATIONS }

internal data class TopicEntry(val topic: Topic, val appliesNow: Boolean)

/** The troubleshooting entries, those that match something found right now first, the rest in a fixed order. */
internal fun topics(checks: List<Check>, problems: List<ProblemEntry>, lookup: LookupProblem?): List<TopicEntry> {
    fun check(item: ReadinessItem) = checks.first { it.item == item }
    fun bad(item: ReadinessItem) = check(item).state.let { it == CheckState.ATTENTION || it == CheckState.PROBLEM }
    fun cause(vararg causes: ProblemCause) = problems.any { it.cause in causes }
    // A failure that a later check got past is still shown, but no longer points at anything to fix.
    val current = lookup?.takeUnless { it.laterSuccess }
    val lookupCause = current?.failure?.cause()
    val applies = mapOf(
        Topic.CHECK_FAILS to (current != null),
        Topic.BACKGROUND to (bad(ReadinessItem.BACKGROUND) || problems.any { it.code == "PROCESS_STOPPED" }),
        Topic.SLOW to (bad(ReadinessItem.NETWORK) || cause(ProblemCause.CONNECTION, ProblemCause.SECURE_CONNECTION)),
        Topic.SPACE to (bad(ReadinessItem.STORAGE) || cause(ProblemCause.STORAGE)),
        Topic.FILE to cause(ProblemCause.BAD_MEDIA, ProblemCause.SAVING, ProblemCause.FORMAT_UNAVAILABLE),
        Topic.ENGINE to (bad(ReadinessItem.ENGINE) || cause(ProblemCause.ENGINE, ProblemCause.YOUTUBE_CHANGED) ||
            lookupCause == ProblemCause.ENGINE || lookupCause == ProblemCause.YOUTUBE_CHANGED ||
            lookupCause == ProblemCause.WEBVIEW),
        Topic.NOTIFICATIONS to bad(ReadinessItem.NOTIFICATIONS),
    )
    return Topic.entries.map { TopicEntry(it, applies.getValue(it)) }.sortedByDescending { it.appliesNow }
}

/**
 * What is limited in this alpha, in the order shown. The register in the design system lists the source of each and is
 * reviewed at every release; a limitation that is no longer true is removed here and there.
 */
internal enum class Limitation { ALPHA, YOUTUBE_ONLY, ONE_AT_A_TIME, ENGINE_UPDATES, BACKGROUND, PLAYBACK }
