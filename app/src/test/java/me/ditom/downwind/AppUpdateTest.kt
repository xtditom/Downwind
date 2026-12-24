package me.ditom.downwind

import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.Executor
import me.ditom.downwind.appupdate.ApkFacts
import me.ditom.downwind.appupdate.ApkProblem
import me.ditom.downwind.appupdate.AppRelease
import me.ditom.downwind.appupdate.AppUpdateStatus
import me.ditom.downwind.appupdate.Candidate
import me.ditom.downwind.appupdate.CheckResult
import me.ditom.downwind.appupdate.Discovery
import me.ditom.downwind.appupdate.InstallSession
import me.ditom.downwind.appupdate.InstalledApp
import me.ditom.downwind.appupdate.MAX_FEED_BYTES
import me.ditom.downwind.appupdate.PageReason
import me.ditom.downwind.appupdate.ReleaseFeed
import me.ditom.downwind.appupdate.SessionRecovery
import me.ditom.downwind.appupdate.UpdateKnowledge
import me.ditom.downwind.appupdate.apkProblem
import me.ditom.downwind.appupdate.appUpdateStatus
import me.ditom.downwind.appupdate.candidate
import me.ditom.downwind.appupdate.discover
import me.ditom.downwind.appupdate.recoverSession
import me.ditom.downwind.appupdate.signerAccepted
import me.ditom.downwind.download.DownloadHistory
import me.ditom.downwind.download.DownloadJournal
import me.ditom.downwind.download.DownloadManager
import me.ditom.downwind.download.DownloadQueue
import me.ditom.downwind.download.DownloadRecord
import me.ditom.downwind.download.JobControl
import me.ditom.downwind.download.JobEnd
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.JobRunner
import me.ditom.downwind.download.PublicationCheck
import me.ditom.downwind.download.StreamRecord
import me.ditom.downwind.presentation.QueueSummary
import me.ditom.downwind.presentation.dailyCheckDue
import me.ditom.downwind.presentation.queueSummary
import me.ditom.downwind.transfer.TransferRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The app updater's rules: the feed, manifests, what a check may claim, the APK checks and the install hold. */
class AppUpdateTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val signer = "a".repeat(64)
    private val other = "b".repeat(64)
    private val installed = InstalledApp("26.0c.12-alpha.1", 2, setOf(signer), 33, listOf("arm64-v8a"))
    private val here = "v26.0c.12-alpha.1"

    private fun manifest(name: String, code: Int, vararg changes: Pair<String, Any?>): Map<String, Any?> = buildMap {
        put("schema", 2)
        put("versionName", name)
        put("versionCode", code)
        put("releasedAt", "2027-01-05")
        put("stage", name.substringAfter('-').substringBefore('.'))
        put("apk", "Downwind-$name-arm64-v8a.apk")
        put("apkBytes", 19_000_000)
        put("apkSha256", "c".repeat(64))
        put("signerCertSha256", signer)
        put("minSdk", 29)
        put("abi", "arm64-v8a")
        put("notes", listOf("Fixes."))
        put("rehearsal", false)
        putAll(changes)
    }

    // ----- Feed -----

    private fun entry(tag: String, link: String = "https://github.com/xtditom/Downwind/releases/tag/$tag") =
        """<entry><id>tag:github.com,2008:Repository/1/$tag</id>
           <link rel="alternate" type="text/html" href="$link"/><title>$tag</title>
           <content type="html">&lt;!DOCTYPE html&gt;&lt;p&gt;Notes&lt;/p&gt;</content></entry>"""

    private fun feed(vararg entries: String, head: String = "") =
        """<?xml version="1.0" encoding="UTF-8"?>$head
           <feed xmlns="http://www.w3.org/2005/Atom" xml:lang="en-US"><title>Release notes</title>
           ${entries.joinToString("\n")}</feed>""".encodeToByteArray()

    @Test
    fun theFeedGivesThisRepositorysVersionTagsOnly() {
        val read = ReleaseFeed.parse(
            feed(
                entry("v26.0c.14-alpha.1"),
                entry("engine-1"),
                entry("v26.0c.13-alpha.1", "https://github.com/someone/Downwind/releases/tag/v26.0c.13-alpha.1"),
                entry("v26.0c.15-alpha.1", "https://github.com/xtditom/Downwind/releases/tag/v26.0c.15-alpha.1/x"),
                entry("v26.0c.12-alpha.1-internal"),
                entry(here),
            ),
        )
        assertEquals(listOf("v26.0c.14-alpha.1", here), read?.tags)
        assertEquals(6, read?.entries)
    }

    @Test
    fun aFeedThatDeclaresADocumentTypeOrAnEntityIsRefused() {
        val secret = folder.newFile("secret.txt").apply { writeText("secret") }.toURI()
        val external = """<!DOCTYPE feed [<!ENTITY x SYSTEM "$secret">]>"""
        val expanding = """<!DOCTYPE feed [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;&a;&a;&a;">]>"""
        assertNull(ReleaseFeed.parse(feed(entry(here), "<entry><title>&x;</title></entry>", head = external)))
        assertNull(ReleaseFeed.parse(feed(entry(here), "<entry><title>&b;</title></entry>", head = expanding)))
        assertNull(ReleaseFeed.parse(feed(entry(here), head = "<!DOCTYPE feed SYSTEM \"http://example.invalid/x.dtd\">")))
        assertNull(ReleaseFeed.parse(feed(entry(here), head = "<!doctype feed>")))
        // An entity nothing declared is an error, not an empty string.
        assertNull(ReleaseFeed.parse(feed(entry(here), "<entry><title>&x;</title></entry>")))
    }

    @Test
    fun anOversizedBrokenOrForeignDocumentIsRefused() {
        val good = feed(entry(here))
        assertNotNull(ReleaseFeed.parse(good))
        assertNull(ReleaseFeed.parse(good + ByteArray(MAX_FEED_BYTES.toInt()) { ' '.code.toByte() }))
        assertNull(ReleaseFeed.parse(good.copyOf(good.size / 2)))
        assertNull(ReleaseFeed.parse(ByteArray(0)))
        assertNull(ReleaseFeed.parse("<html><body>Sign in</body></html>".encodeToByteArray()))
        assertNull(ReleaseFeed.parse("<feed><entry/></feed>".encodeToByteArray()))
        assertNull(ReleaseFeed.parse(good.decodeToString().toByteArray(Charsets.UTF_16)))
        assertNull(ReleaseFeed.parse(byteArrayOf(0xC3.toByte(), 0x28) + good))
    }

    // ----- Manifest -----

    private fun release(result: Candidate) = (result as Candidate.Installable).release

    @Test
    fun aNewerCompleteManifestIsInstallableAndReadsBackFromItsOwnFields() {
        val name = "26.0c.14-alpha.1"
        val found = release(candidate("v$name", manifest(name, 3), installed))
        assertEquals(LocalDate.of(2027, 1, 5), found.releasedAt)
        assertEquals("https://github.com/xtditom/Downwind/releases/download/v$name/Downwind-$name-arm64-v8a.apk", found.apkUrl)
        assertEquals(found, release(candidate(found.tag, found.toMap(), installed)))
    }

    @Test
    fun anythingWrongInANewerManifestMakesItUnreadable() {
        val name = "26.0c.14-alpha.1"
        fun read(vararg changes: Pair<String, Any?>) = candidate("v$name", manifest(name, 3, *changes), installed)
        listOf(
            "versionName" to "26.0c.15-alpha.1", "stage" to "beta", "releasedAt" to "soon", "apk" to "../evil.apk",
            "apk" to "Downwind-$name-x86.apk", "apkBytes" to 0, "apkBytes" to 3_000_000_000L, "apkSha256" to "abc",
            "signerCertSha256" to "A".repeat(64), "minSdk" to "29", "abi" to "../x", "notes" to "text",
            "notes" to List(21) { "x" }, "notes" to listOf("x".repeat(301)), "versionCode" to 3.5, "versionCode" to null,
            "schema" to "2", "schema" to 1,
        ).forEach { assertEquals(it.toString(), Candidate.Unreadable, read(it)) }
    }

    @Test
    fun theCodeAloneDecidesWhatIsNewer() {
        val old = mapOf("versionName" to "26.0c.12-alpha.1", "versionCode" to 2)
        assertEquals(Candidate.NotNewer, candidate("v26.0c.12-alpha.1", old, installed))
        // A later date in the name changes nothing.
        assertEquals(Candidate.NotNewer, candidate("v27.01.01-alpha.1", manifest("27.01.01-alpha.1", 2), installed))
        assertEquals(Candidate.NotNewer, candidate("v26.0c.14-alpha.1", manifest("26.0c.14-alpha.1", 3, "rehearsal" to true), installed))
    }

    @Test
    fun aReleaseThisBuildCannotInstallPointsToTheReleasesPage() {
        val name = "26.0c.14-alpha.1"
        fun reason(fields: Map<String, Any?>) = (candidate("v$name", fields, installed) as Candidate.ForReleasesPage).reason
        assertEquals(PageReason.NEWER_FORMAT, reason(manifest(name, 3, "schema" to 3)))
        assertEquals(PageReason.NEWER_FORMAT, reason(mapOf("versionName" to name, "versionCode" to 3)))
        assertEquals(PageReason.NOT_FOR_DEVICE, reason(manifest(name, 3, "minSdk" to 34)))
        assertEquals(PageReason.NOT_FOR_DEVICE, reason(manifest(name, 3, "abi" to "x86_64", "apk" to "Downwind-$name-x86_64.apk")))
        assertEquals(PageReason.OTHER_SIGNER, reason(manifest(name, 3, "signerCertSha256" to other)))
        // A rotated key lists the certificate the installed app has.
        assertTrue(
            candidate("v$name", manifest(name, 3, "signerCertSha256" to other, "formerSignerCertSha256" to listOf(signer)), installed)
                is Candidate.Installable,
        )
    }

    // ----- Discovery -----

    private fun check(
        app: InstalledApp = installed,
        listed: ByteArray?,
        manifests: Map<String, Map<String, Any?>?> = emptyMap(),
        expired: () -> Boolean = { false },
        read: MutableList<String> = ArrayList(),
    ) = discover(app, { listed }, { read += it; manifests[it] }, expired)

    private fun published(vararg releases: Pair<String, Int>) =
        releases.associate { (name, code) -> "v$name" to manifest(name, code) }

    @Test
    fun theHighestCodeAmongTheAcceptedStagesIsOffered() {
        val manifests = published("26.0c.14-alpha.1" to 5, "26.0c.15-beta.1" to 4, "26.0c.16-alpha.1" to 3)
        val listed = feed(*(manifests.keys + here).map { entry(it) }.toTypedArray())
        val found = check(listed = listed, manifests = manifests) as Discovery.Found
        assertEquals(5L, found.release.versionCode)
        assertTrue(found.complete)

        // A beta installation never reads an alpha release, and takes a more mature one.
        val read = ArrayList<String>()
        val beta = installed.copy(versionName = "26.0c.13-beta.1")
        assertEquals(4L, (check(beta, listed, manifests, read = read) as Discovery.Found).release.versionCode)
        assertEquals(listOf("v26.0c.15-beta.1"), read)
    }

    @Test
    fun theInstalledReleaseAloneMeansNoNewerVersionAndIsNotEvenRead() {
        val read = ArrayList<String>()
        assertEquals(Discovery.NoNewer, check(listed = feed(entry(here)), read = read))
        assertTrue(read.isEmpty())
    }

    @Test
    fun anUnreachableRefusedOrUnreadableFeedIsAFailureNeverNoNewerVersion() {
        assertEquals(Discovery.Failed, check(listed = null))
        assertEquals(Discovery.Failed, check(listed = "rate limited".encodeToByteArray()))
        assertEquals(Discovery.Failed, check(listed = feed()))
        assertEquals(Discovery.Failed, check(listed = feed(entry("engine-1"))))
    }

    @Test
    fun aReleaseThatCannotBeReadMakesTheCheckIncomplete() {
        val listed = feed(entry("v26.0c.14-alpha.1"), entry(here))
        assertEquals(Discovery.Incomplete, check(listed = listed))
        val broken = mapOf("v26.0c.14-alpha.1" to manifest("26.0c.14-alpha.1", 3, "apk" to "x"))
        assertEquals(Discovery.Incomplete, check(listed = listed, manifests = broken))
        assertEquals(
            Discovery.Incomplete,
            check(listed = listed, manifests = published("26.0c.14-alpha.1" to 3), expired = { true }),
        )
    }

    @Test
    fun aNewerReleaseIsStillOfferedWhenAnotherCannotBeReadButTheCheckSaysSo() {
        val listed = feed(entry("v26.0c.15-alpha.1"), entry("v26.0c.14-alpha.1"), entry(here))
        val found = check(listed = listed, manifests = published("26.0c.14-alpha.1" to 3)) as Discovery.Found
        assertFalse(found.complete)
    }

    @Test
    fun aFullFeedThatNoLongerReachesTheInstalledReleaseIsIncomplete() {
        // A stable installation behind ten newer alphas: a newer stable release may have left the feed.
        val tags = (1..10).map { "v26.0c.14-alpha.$it" }
        val stable = installed.copy(versionName = "26.0c.12-stable.1")
        assertEquals(Discovery.Incomplete, check(stable, feed(*tags.map { entry(it) }.toTypedArray())))
        val reaching = tags.take(9) + "v26.0c.12-stable.1"
        assertEquals(Discovery.NoNewer, check(stable, feed(*reaching.map { entry(it) }.toTypedArray())))
    }

    @Test
    fun aCheckThatReadLessNeverTakesAwayWhatWasFound() {
        val release = release(candidate("v26.0c.14-alpha.1", manifest("26.0c.14-alpha.1", 3), installed))
        val found = UpdateKnowledge().after(Discovery.Found(release, true), 1)
        for (worse in listOf(Discovery.Incomplete, Discovery.Failed, Discovery.ReleasesPage(PageReason.NEWER_FORMAT, false))) {
            assertEquals(worse.toString(), release, found.after(worse, 2).release)
        }
        assertNull(found.after(Discovery.NoNewer, 2).release)
        assertNull(found.after(Discovery.ReleasesPage(PageReason.NEWER_FORMAT, true), 2).release)
        // Installed by now: nothing of it applies.
        assertEquals(UpdateKnowledge(), found.forInstalled(3))
        assertEquals(found, found.forInstalled(2))
    }

    @Test
    fun onlyACompleteCheckReadsAsNoNewerVersion() {
        val nothing = UpdateKnowledge()
        assertEquals(AppUpdateStatus.NOT_CHECKED, appUpdateStatus(nothing, false))
        assertEquals(AppUpdateStatus.CHECKING, appUpdateStatus(nothing, true))
        assertEquals(AppUpdateStatus.NO_NEWER, appUpdateStatus(nothing.after(Discovery.NoNewer, 1), false))
        assertEquals(AppUpdateStatus.INCOMPLETE, appUpdateStatus(nothing.after(Discovery.Incomplete, 1), false))
        assertEquals(AppUpdateStatus.INCOMPLETE, appUpdateStatus(nothing.after(Discovery.Failed, 1), false))
        val page = nothing.after(Discovery.ReleasesPage(PageReason.NOT_FOR_DEVICE, true), 1)
        assertEquals(CheckResult.RELEASES_PAGE, page.result)
        assertEquals(AppUpdateStatus.AVAILABLE, appUpdateStatus(page, false))
    }

    @Test
    fun theAutomaticCheckRunsAtMostOnceADay() {
        val day = 24 * 60 * 60 * 1000L
        assertTrue(dailyCheckDue(null, 5))
        assertFalse(dailyCheckDue(1_000, 1_000 + day - 1))
        assertTrue(dailyCheckDue(1_000, 1_000 + day))
        assertTrue(dailyCheckDue(day, 5))
    }

    // ----- The downloaded file -----

    private val found: AppRelease
        get() = release(candidate("v26.0c.14-alpha.1", manifest("26.0c.14-alpha.1", 3), installed))

    private val facts = ApkFacts("me.ditom.downwind", 3, setOf(signer), setOf(signer), 29, setOf("arm64-v8a"))

    private fun problem(value: ApkFacts?) = apkProblem(value, found, installed, "me.ditom.downwind")

    @Test
    fun theFileMustBeThisAppNewerSignedAlikeAndForThisDevice() {
        assertNull(problem(facts))
        assertNull(problem(facts.copy(abis = emptySet())))
        assertEquals(ApkProblem.UNREADABLE, problem(null))
        assertEquals(ApkProblem.PACKAGE, problem(facts.copy(packageName = "me.ditom.downwind.other")))
        assertEquals(ApkProblem.VERSION, problem(facts.copy(versionCode = 2)))
        assertEquals(ApkProblem.VERSION, problem(facts.copy(versionCode = 4)))
        assertEquals(ApkProblem.SIGNER, problem(facts.copy(signerSha256 = setOf(other), signerHistorySha256 = setOf(other))))
        assertEquals(ApkProblem.SIGNER, problem(facts.copy(signerSha256 = emptySet())))
        assertEquals(ApkProblem.DEVICE, problem(facts.copy(minSdk = 34)))
        assertEquals(ApkProblem.DEVICE, problem(facts.copy(abis = setOf("x86_64"))))
    }

    @Test
    fun aRotatedKeyIsAcceptedOnlyWithTheInstalledCertificateInItsHistory() {
        assertTrue(signerAccepted(setOf(signer), setOf(other), setOf(signer, other)))
        assertFalse(signerAccepted(setOf(signer), setOf(other), setOf(other)))
        assertFalse(signerAccepted(setOf(signer), setOf(signer, other), emptySet()))
        assertFalse(signerAccepted(emptySet(), emptySet(), emptySet()))
    }

    // ----- The install session and the download hold -----

    @Test
    fun aListedCommittedSessionKeepsTheHoldAndOnlyEvidenceEndsIt() {
        val committed = InstallSession(7, 3, committed = true)
        assertEquals(SessionRecovery.NONE, recoverSession(null, true, 2))
        assertEquals(SessionRecovery.HOLD, recoverSession(committed, true, 2))
        assertEquals(SessionRecovery.ABANDON, recoverSession(committed.copy(committed = false), true, 2))
        assertEquals(SessionRecovery.OVER, recoverSession(committed, false, 2))
        assertEquals(SessionRecovery.INSTALLED, recoverSession(committed, true, 3))
    }

    private val journal by lazy { DownloadJournal(File(folder.root, "jobs")) }
    private var clock = 1_800_000_000_000L
    private val check = object : PublicationCheck {
        override fun state(uri: String, bytes: Long?, sha256: String?) = PublicationCheck.State.Missing
        override fun removePending(uri: String) = true
        override fun removeOrphans(displayName: String, sinceSeconds: Long, others: Collection<DownloadRecord>) = true
    }
    private val started = ArrayList<String>()
    private val ends = HashMap<String, (JobEnd) -> Unit>()
    private val runner = JobRunner { record, _, onEnd ->
        started += record.id
        ends[record.id] = onEnd
        JobControl {}
    }

    private fun manager(held: Boolean = false): DownloadManager {
        val created = DownloadManager(
            DownloadQueue(journal, check) { clock++ }, DownloadHistory(File(folder.root, "history")), runner,
            post = { it() }, limit = 2, installingUpdate = held,
        )
        created.load(Executor { it.run() }) {}
        return created
    }

    private fun record(source: String) = DownloadRecord(
        id = UUID.randomUUID().toString(), createdAtMillis = clock++, source = source, format = "aac-lc.m4a",
        title = source, displayName = "Downwind-$source.m4a", mimeType = "audio/mp4",
        streams = listOf(StreamRecord(TransferRole.AUDIO_ONLY, "140", 1_000, "1")),
    )

    @Test
    fun installingWaitsForRunningJobsAndThenNothingStarts() {
        val manager = manager()
        val (a, b) = listOf("a", "b").map(::record)
        manager.add(a)
        assertFalse(manager.holdForUpdate())
        ends.getValue(a.id)(JobEnd.Finished(continueQueue = true, message = "Saved"))
        journal.delete(a.id)
        assertTrue(manager.holdForUpdate())
        assertFalse(manager.holdForUpdate())
        assertFalse(manager.beginEngineChange())

        manager.add(b)
        manager.startQueue()
        manager.setLimit(1)
        manager.resume(b.id)
        assertEquals(listOf(a.id), started)
        assertEquals(JobPhase.QUEUED, journal.load(b.id)?.phase)
        assertEquals(QueueSummary.APP_UPDATING, queueSummary(manager.state))

        // The end of the session starts nothing by itself.
        manager.releaseUpdateHold()
        manager.setLimit(2)
        assertEquals(listOf(a.id), started)
        assertFalse(manager.state.running)
        manager.startQueue()
        assertEquals(listOf(a.id, b.id), started)
    }

    @Test
    fun aHoldRestoredAfterARestartAppliesBeforeAnythingCanStart() {
        val manager = manager(held = true)
        val a = record("a")
        manager.add(a)
        manager.startQueue()
        assertTrue(started.isEmpty())
        assertTrue(manager.state.installingUpdate)
    }

    @Test
    fun anEngineChangeAlsoBlocksAnInstall() {
        val manager = manager()
        assertTrue(manager.beginEngineChange())
        assertFalse(manager.holdForUpdate())
        manager.endEngineChange()
        assertTrue(manager.holdForUpdate())
    }
}
