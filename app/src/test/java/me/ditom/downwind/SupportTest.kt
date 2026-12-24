package me.ditom.downwind

import java.io.File
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.media.MediaPostprocessFailure
import me.ditom.downwind.presentation.AgeBand
import me.ditom.downwind.presentation.Answer
import me.ditom.downwind.presentation.BuildKind
import me.ditom.downwind.presentation.Check
import me.ditom.downwind.presentation.CheckOutcome
import me.ditom.downwind.presentation.CheckState
import me.ditom.downwind.presentation.DiagnosticFacts
import me.ditom.downwind.presentation.EngineSource
import me.ditom.downwind.presentation.Finding
import me.ditom.downwind.presentation.JournalFact
import me.ditom.downwind.presentation.LookupProblem
import me.ditom.downwind.presentation.NetworkKind
import me.ditom.downwind.presentation.NetworkSnapshot
import me.ditom.downwind.presentation.NetworkState
import me.ditom.downwind.presentation.NextStep
import me.ditom.downwind.presentation.ProblemCause
import me.ditom.downwind.presentation.ReadinessItem
import me.ditom.downwind.presentation.ReportComponent
import me.ditom.downwind.presentation.ReportPart
import me.ditom.downwind.presentation.SpaceBand
import me.ditom.downwind.presentation.StandbyBucket
import me.ditom.downwind.presentation.SystemFacts
import me.ditom.downwind.presentation.Topic
import me.ditom.downwind.presentation.ageBand
import me.ditom.downwind.presentation.parseReason
import me.ditom.downwind.presentation.readiness
import me.ditom.downwind.presentation.recentProblems
import me.ditom.downwind.presentation.renderReport
import me.ditom.downwind.presentation.statusReport
import me.ditom.downwind.presentation.supportDepth
import me.ditom.downwind.presentation.topics
import me.ditom.downwind.storage.PublicationFailure
import me.ditom.downwind.transfer.TransferFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportTest {
    private val wifi = NetworkSnapshot(NetworkState.VALIDATED, NetworkKind.WIFI)
    private val calm = SystemFacts(Answer.YES, Answer.YES, Answer.NO, StandbyBucket.ACTIVE, SpaceBand.PLENTY)

    private fun checks(network: NetworkSnapshot = wifi, system: SystemFacts = calm, installed: String? = "2026.11.23") =
        readiness(statusReport(network, false, false, installed, null), system)

    private fun Collection<Check>.of(item: ReadinessItem) = first { it.item == item }

    // ----- Readiness -----

    @Test
    fun theLastTwoRowsNeverClaimAnything() {
        val all = checks()
        assertEquals(CheckState.UNCHECKED, all.of(ReadinessItem.YOUTUBE).state)
        assertEquals(CheckState.UNCHECKED, all.of(ReadinessItem.APP).state)
        assertEquals(Finding.YOUTUBE_NOT_TESTED, all.of(ReadinessItem.YOUTUBE).finding)
        // Even with everything verified, nothing turns the unchecked rows into a pass.
        assertEquals(5, all.count { it.state == CheckState.VERIFIED })
    }

    @Test
    fun anUnreadAnswerIsUnknownNeverVerified() {
        val all = checks(system = SystemFacts.UNREAD)
        listOf(ReadinessItem.NOTIFICATIONS, ReadinessItem.STORAGE, ReadinessItem.BACKGROUND).forEach {
            assertEquals(it.name, CheckState.UNKNOWN, all.of(it).state)
        }
    }

    @Test
    fun anOldAndroidWithNoBackgroundAnswersIsUnavailable() {
        val old = SystemFacts(Answer.YES, Answer.YES, Answer.UNAVAILABLE, StandbyBucket.UNAVAILABLE, SpaceBand.PLENTY)
        assertEquals(CheckState.UNAVAILABLE, checks(system = old).of(ReadinessItem.BACKGROUND).state)
    }

    @Test
    fun blockedNotificationsAreAttentionWithAnAndroidSettingsAction() {
        val row = checks(system = calm.copy(notifications = Answer.NO)).of(ReadinessItem.NOTIFICATIONS)
        assertEquals(CheckState.ATTENTION, row.state)
        assertEquals(Finding.NOTIFICATIONS_OFF, row.finding)
        assertEquals(me.ditom.downwind.presentation.SupportAction.APP_NOTIFICATIONS, row.action)
    }

    @Test
    fun backgroundRestrictionIsAProblemAndALimitedBucketIsAttention() {
        assertEquals(
            CheckState.PROBLEM,
            checks(system = calm.copy(backgroundRestricted = Answer.YES)).of(ReadinessItem.BACKGROUND).state,
        )
        assertEquals(
            CheckState.ATTENTION,
            checks(system = calm.copy(standby = StandbyBucket.RESTRICTED)).of(ReadinessItem.BACKGROUND).state,
        )
        assertEquals(
            CheckState.VERIFIED,
            checks(system = calm.copy(standby = StandbyBucket.FREQUENT)).of(ReadinessItem.BACKGROUND).state,
        )
    }

    @Test
    fun storageBandsMapToStates() {
        assertEquals(CheckState.ATTENTION, checks(system = calm.copy(space = SpaceBand.LOW)).of(ReadinessItem.STORAGE).state)
        assertEquals(CheckState.PROBLEM, checks(system = calm.copy(space = SpaceBand.VERY_LOW)).of(ReadinessItem.STORAGE).state)
    }

    @Test
    fun networkAndEngineAgreeWithTheStatusCenter() {
        val none = checks(network = NetworkSnapshot.NONE)
        assertEquals(CheckState.PROBLEM, none.of(ReadinessItem.NETWORK).state)
        assertEquals(Finding.NETWORK_NONE, none.of(ReadinessItem.NETWORK).finding)
        assertEquals(CheckState.UNKNOWN, checks(installed = null).of(ReadinessItem.ENGINE).state)
        assertEquals(CheckState.VERIFIED, checks().of(ReadinessItem.NETWORK).state)
    }

    // ----- Problem causes -----

    @Test
    fun everyReasonCodeTheAppWritesIsRecognised() {
        TransferFailure.entries.forEach {
            val parsed = parseReason("TRANSFER_${it.name}")
            assertEquals("TRANSFER_${it.name}", parsed.code)
        }
        MediaPostprocessFailure.entries.forEach { assertEquals("PROCESSING_${it.name}", parseReason("PROCESSING_${it.name}").code) }
        PublicationFailure.entries.forEach { assertEquals("PUBLICATION_${it.name}", parseReason("PUBLICATION_${it.name}").code) }
        ListingFailure.entries.forEach { assertEquals("LISTING_${it.name}", parseReason("LISTING_${it.name}").code) }
        listOf("STOPPED", "PROCESS_STOPPED", "EXPIRED", "FORMAT_UNAVAILABLE", "ENGINE_UNAVAILABLE").forEach {
            assertEquals(it, parseReason(it).code)
            assertNotEquals(ProblemCause.OTHER, parseReason(it).cause)
        }
    }

    @Test
    fun unknownOrHostileReasonsBecomeOther() {
        listOf(null, "", "https://example.com/watch?v=abc", "TRANSFER_", "TRANSFER_TLS ", "transfer_tls", "C:\\Users\\a\\b.mp4").forEach {
            val parsed = parseReason(it)
            assertEquals(ProblemCause.OTHER, parsed.cause)
            assertEquals("OTHER", parsed.code)
        }
    }

    @Test
    fun onlyFailedAndInterruptedJobsAreProblemsNewestFirstAndCapped() {
        val now = 10_000_000_000L
        val facts = listOf(
            JournalFact(JobPhase.PAUSED, null, now),
            JournalFact(JobPhase.CANCELLED, "STOPPED", now),
            JournalFact(JobPhase.QUEUED, null, now),
            JournalFact(JobPhase.FAILED, "TRANSFER_TLS", now - 3 * 3_600_000L),
            JournalFact(JobPhase.INTERRUPTED, "PROCESS_STOPPED", now - 1_000L),
            JournalFact(JobPhase.FAILED, "TRANSFER_STORAGE", now - 9 * 86_400_000L),
        )
        val all = recentProblems(facts, now, 8)
        assertEquals(listOf("PROCESS_STOPPED", "TRANSFER_TLS", "TRANSFER_STORAGE"), all.map { it.code })
        assertEquals(listOf(AgeBand.HOUR, AgeBand.DAY, AgeBand.OLDER), all.map { it.age })
        assertEquals(NextStep.FREE_SPACE_RETRY, all.last().next)
        assertEquals(1, recentProblems(facts, now, 1).size)
    }

    @Test
    fun ageBandsAreCoarseAndNeverNegative() {
        assertEquals(AgeBand.HOUR, ageBand(100, 50))
        assertEquals(AgeBand.WEEK, ageBand(0, 3 * 86_400_000L))
    }

    // ----- Troubleshooting -----

    @Test
    fun matchingTopicsComeFirstAndAllSevenAlwaysAppear() {
        val problems = recentProblems(listOf(JournalFact(JobPhase.FAILED, "TRANSFER_STORAGE", 1)), 2, 3)
        val list = topics(checks(system = calm.copy(notifications = Answer.NO)), problems, null)
        assertEquals(Topic.entries.toSet(), list.map { it.topic }.toSet())
        assertEquals(setOf(Topic.SPACE, Topic.NOTIFICATIONS), list.filter { it.appliesNow }.map { it.topic }.toSet())
        assertTrue(list.take(2).all { it.appliesNow })
    }

    @Test
    fun aLookupFailureMakesTheCheckTopicApply() {
        val list = topics(checks(), emptyList(), LookupProblem(ListingFailure.EXTRACTION, AgeBand.HOUR))
        assertTrue(list.first { it.topic == Topic.CHECK_FAILS }.appliesNow)
        assertTrue(list.first { it.topic == Topic.ENGINE }.appliesNow)
        assertFalse(list.first { it.topic == Topic.SPACE }.appliesNow)
    }

    @Test
    fun aFailureThatALaterCheckGotPastIsStillShownButPointsAtNothing() {
        val past = LookupProblem(ListingFailure.EXTRACTION, AgeBand.HOUR, "watch.redirect_other", laterSuccess = true)
        val list = topics(checks(), emptyList(), past)
        assertFalse(list.any { it.appliesNow && (it.topic == Topic.CHECK_FAILS || it.topic == Topic.ENGINE) })
        val text = renderReport(sample.copyWith(ExperienceProfile.SIMPLE, past))
        assertTrue(text.contains("Last link check: EXTRACTION (watch.redirect_other), within the last hour; a later check worked"))
    }

    @Test
    fun theReportNamesARefusalAndDropsACodeItDoesNotKnow() {
        val refused = LookupProblem(ListingFailure.REFUSED, AgeBand.DAY, "tv_samsung.login_required")
        assertTrue(renderReport(sample.copyWith(ExperienceProfile.FULL, refused))
            .contains("Last link check: REFUSED (tv_samsung.login_required), within the last day\n"))
        val hostile = refused.copy(code = "https://media.invalid/watch?v=abc")
        val text = renderReport(sample.copyWith(ExperienceProfile.FULL, hostile))
        assertTrue(text.contains("Last link check: REFUSED, within the last day"))
        assertFalse(text.contains("media.invalid"))
    }

    @Test
    fun profilesAddDepthAndNeverRemoveAnything() {
        val s = supportDepth(ExperienceProfile.SIMPLE)
        val a = supportDepth(ExperienceProfile.ADVANCED)
        val f = supportDepth(ExperienceProfile.FULL)
        assertTrue(s.problems < a.problems && a.problems < f.problems)
        assertEquals(listOf(3, 5, 8), listOf(s.problems, a.problems, f.problems))
        assertFalse(s.technical)
        assertTrue(f.technical && f.includedOpen && f.expandMatching)
    }

    // ----- Diagnostic report -----

    private val sample = DiagnosticFacts(
        epochDay = 20802, appVersion = "1.0", appBuild = 1, buildKind = BuildKind.INTERNAL,
        androidRelease = "13", sdk = 33, abi = "arm64-v8a", manufacturer = "Infinix", model = "X6837", webView = "120.0.6099.230",
        engineVersion = "2026.11.23", engineSource = EngineSource.BUNDLED, bundledEngine = "2026.11.23",
        components = listOf(ReportComponent(ReportPart.PYTHON, "3.14.10"), ReportComponent(ReportPart.FFMPEG, "8.1.4")),
        updateCheck = CheckOutcome.NO_NEWER, updateCheckAge = AgeBand.DAY,
        profile = ExperienceProfile.ADVANCED, downloads = DownloadPreferences(), notifyCompleted = true,
        network = wifi, system = calm,
        queue = mapOf(JobPhase.FAILED to 1, JobPhase.QUEUED to 2),
        problems = recentProblems(listOf(JournalFact(JobPhase.FAILED, "TRANSFER_TLS", 1)), 2, 8),
        lookup = LookupProblem(ListingFailure.NETWORK, AgeBand.HOUR),
    )

    @Test
    fun theReportListsExactlyTheAllowedFieldsInOrder() {
        val keys = renderReport(sample).lines().filter { it.isNotBlank() }.map { it.trim().substringBefore(':') }
        assertEquals(
            listOf(
                "Downwind diagnostic report", "Made on this phone on request. Nothing was sent.", "Date", "App", "Version", "Build",
                "Android", "Version", "ABI", "Device", "WebView", "Engine", "yt-dlp", "Python", "FFmpeg", "Update check",
                "Settings", "Profile", "Media", "Files", "Avoid unplayable presets", "Completion notifications", "Downloads at the same time",
                "State",
                "Network", "Notifications", "Battery optimisation", "Background restriction", "Standby bucket", "Free space",
                "Queue", "Recent problems", "failed", "Last link check",
            ),
            keys,
        )
    }

    @Test
    fun theReportIsSmallAndGolden() {
        val text = renderReport(sample)
        assertTrue(text.length < 2000)
        assertTrue(text.contains("Date: 2026-12-15"))
        assertTrue(text.contains("yt-dlp: 2026.11.23 (bundled; bundled 2026.11.23)"))
        assertTrue(text.contains("failed: TRANSFER_TLS, within the last day") || text.contains("failed: TRANSFER_TLS"))
        assertTrue(text.contains("Last link check: NETWORK, within the last hour"))
        assertTrue(text.contains("Queue: queued 2, failed 1"))
    }

    @Test
    fun theReportIsTheSameForEveryProfileExceptTheProfileLine() {
        val a = renderReport(sample.copyWith(ExperienceProfile.SIMPLE)).replace("simple", "x")
        val b = renderReport(sample.copyWith(ExperienceProfile.FULL)).replace("full", "x")
        assertEquals(a, b)
    }

    @Test
    fun hostileTextInTheJournalAndTheSystemNeverReachesTheReport() {
        val hostile = listOf(
            "https://www.youtube.com/watch?v=SECRETID", "My Private Holiday Video", "holiday.mp4",
            "/storage/emulated/0/Download/Downwind/holiday.mp4", "content://media/external/downloads/42",
        )
        val facts = hostile.map { JournalFact(JobPhase.FAILED, it, 1) } +
            hostile.map { JournalFact(JobPhase.INTERRUPTED, "TRANSFER_TLS $it", 1) }
        val text = renderReport(
            sample.copy(
                problems = recentProblems(facts, 2, 8),
                // Version-like fields filter to a safe alphabet; free text there becomes "unknown".
                engineVersion = hostile[0], webView = hostile[1], appVersion = hostile[3], bundledEngine = hostile[4],
                components = listOf(ReportComponent(ReportPart.PYTHON, hostile[1]), ReportComponent(ReportPart.FFMPEG, hostile[0])),
                manufacturer = hostile[0], model = hostile[3],
            ),
        )
        hostile.forEach { assertFalse("leaked $it", text.contains(it)) }
        listOf("SECRETID", "holiday", "Holiday", "Downwind/", "content:", "https", "youtube").forEach {
            assertFalse("leaked $it", text.contains(it))
        }
        assertTrue(text.contains("OTHER"))
    }

    @Test
    fun theReportIsCappedEvenForExtremeInput() {
        val many = List(500) { JournalFact(JobPhase.FAILED, "TRANSFER_TLS", it.toLong()) }
        val text = renderReport(
            sample.copy(
                problems = recentProblems(many, 1000, 500),
                components = List(500) { ReportComponent(ReportPart.EJS, "1.0") },
            ),
        )
        assertTrue(text.length <= 3000)
    }

    @Test
    fun theReportCodeImportsNothingThatCouldCarryPersonalContent() {
        val dir = File(findSource(), "engine/kotlin/me/ditom/downwind/presentation")
        listOf("DiagnosticReport.kt", "SupportRules.kt").forEach { name ->
            val imports = File(dir, name).readLines().filter { it.startsWith("import ") }
            val forbidden = listOf(
                "DownloadRecord", "HistoryEntry", "DownloadJournal", "DownloadHistory", "RetainedJob", "android.", "java.io",
                "java.net", "Uri", "MediaStaging", "MediaPublisher", "PublicationName", "QueueItem", "QueueState",
            )
            imports.forEach { line -> forbidden.forEach { assertFalse("$name imports $line", line.contains(it)) } }
        }
    }

    private fun DiagnosticFacts.copyWith(profile: ExperienceProfile, lookup: LookupProblem? = this.lookup) = DiagnosticFacts(
        epochDay, appVersion, appBuild, buildKind, androidRelease, sdk, abi, manufacturer, model, webView, engineVersion,
        engineSource, bundledEngine, components, updateCheck, updateCheckAge, profile, downloads, notifyCompleted, network,
        system, queue, problems, lookup,
    )

    private fun DiagnosticFacts.copy(
        problems: List<me.ditom.downwind.presentation.ProblemEntry> = this.problems,
        engineVersion: String? = this.engineVersion, webView: String? = this.webView, appVersion: String = this.appVersion,
        bundledEngine: String? = this.bundledEngine, components: List<ReportComponent> = this.components,
        manufacturer: String = this.manufacturer, model: String = this.model,
    ) = DiagnosticFacts(
        epochDay, appVersion, appBuild, buildKind, androidRelease, sdk, abi, manufacturer, model, webView, engineVersion,
        engineSource, bundledEngine, components, updateCheck, updateCheckAge, profile, downloads, notifyCompleted, network,
        system, queue, problems, lookup,
    )

    private fun findSource(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "app/src")
            if (File(candidate, "engine").isDirectory) return candidate
            if (File(dir, "engine").isDirectory && dir.name == "src") return dir
            if (File(dir, "src/engine").isDirectory) return File(dir, "src")
            dir = dir.parentFile
        }
        error("source root not found")
    }
}
