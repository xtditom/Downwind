package me.ditom.downwind

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import me.ditom.downwind.download.ActiveDownload
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.download.Rate
import me.ditom.downwind.engine.AudioCodec
import me.ditom.downwind.engine.LookupGate
import me.ditom.downwind.engine.VideoCodec
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.presentation.CardFact
import me.ditom.downwind.presentation.CardLine
import me.ditom.downwind.presentation.HistoryPrimary
import me.ditom.downwind.presentation.detailProgressParts
import me.ditom.downwind.presentation.historyLines
import me.ditom.downwind.presentation.knownFrameRate
import me.ditom.downwind.presentation.queueLines
import me.ditom.downwind.presentation.redownloadChoice
import me.ditom.downwind.presentation.HistoryGroup
import me.ditom.downwind.presentation.HistoryStamp
import me.ditom.downwind.presentation.HomeStage
import me.ditom.downwind.presentation.MediaKind
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.NoticeKind
import me.ditom.downwind.presentation.ORDINARY_NOTICE_MILLIS
import me.ditom.downwind.presentation.ProgressPart
import me.ditom.downwind.presentation.QualityTier
import me.ditom.downwind.presentation.QueueBadge
import me.ditom.downwind.presentation.StreamNote
import me.ditom.downwind.presentation.cardFacts
import me.ditom.downwind.presentation.historyActions
import me.ditom.downwind.presentation.historyStamp
import me.ditom.downwind.presentation.homeStage
import me.ditom.downwind.presentation.homeTopSpace
import me.ditom.downwind.presentation.noticeMillis
import me.ditom.downwind.presentation.progressFacts
import me.ditom.downwind.presentation.progressParts
import me.ditom.downwind.presentation.queueBadge
import me.ditom.downwind.presentation.showsCountdown
import me.ditom.downwind.presentation.showsQualityBadge
import me.ditom.downwind.presentation.sourceLink
import me.ditom.downwind.presentation.storedFormat
import me.ditom.downwind.presentation.streamNote
import me.ditom.downwind.download.DownloadHistory
import me.ditom.downwind.download.HistoryEntry
import me.ditom.downwind.storage.Finding
import me.ditom.downwind.storage.HistoryChange
import me.ditom.downwind.storage.historyAfter
import me.ditom.downwind.storage.FoundFile
import me.ditom.downwind.storage.Removal
import me.ditom.downwind.storage.SavedFiles
import me.ditom.downwind.storage.afterConsent
import me.ditom.downwind.storage.removeSavedFile
import me.ditom.downwind.transfer.TransferProgress
import me.ditom.downwind.transfer.TransferRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Home and Downloads refinement: presentation rules, profile differences, link copying and file removal. */
class HomeDownloadsRefinementTest {
    private fun resource(path: String): Map<String, String> {
        val file = listOf(File(path), File("app/$path")).first { it.exists() }
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
        return (0 until nodes.length).associate { i ->
            nodes.item(i).attributes.getNamedItem("name").nodeValue to nodes.item(i).textContent
        }
    }

    // ---- profiles ----

    private fun reachable(profile: ExperienceProfile) = cardFacts(profile).let { it.shown + it.disclosed }

    private val sixty = checkNotNull(storedFormat(YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.H264, 1080, 60).filenameSuffix))
    private val thirty = checkNotNull(storedFormat(YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.H264, 720, 30).filenameSuffix))
    private val song = checkNotNull(storedFormat(YouTubeFormat(AudioCodec.AAC_LC).filenameSuffix))

    @Test
    fun simpleHasNoTechnicalLinesAndNoDisclosure() {
        val simple = cardFacts(ExperienceProfile.SIMPLE)
        assertTrue(simple.shown.isEmpty())
        assertTrue(simple.disclosed.isEmpty())
        assertTrue(historyLines(simple.shown + simple.disclosed, sixty).isEmpty())
        assertTrue(queueLines(simple.shown + simple.disclosed, sixty, true).isEmpty())
    }

    @Test
    fun advancedPutsCompactFactsInlineWithoutADisclosureOrTheLongIdentifiers() {
        val advanced = cardFacts(ExperienceProfile.ADVANCED)
        assertTrue(advanced.disclosed.isEmpty())
        assertEquals(listOf(CardLine.CODECS), historyLines(advanced.shown, sixty))
        assertEquals(listOf(CardLine.CODECS, CardLine.STREAMS), queueLines(advanced.shown, sixty, true))
        for (fact in listOf(CardFact.FILE, CardFact.IDS, CardFact.MEDIA_TYPE, CardFact.EXACT_SIZE, CardFact.FRAME_RATE)) {
            assertFalse("Advanced must not show $fact", fact in advanced.shown)
        }
    }

    @Test
    fun fullKeepsTheCardCleanAndEverythingTechnicalBehindDetailsOnce() {
        val full = cardFacts(ExperienceProfile.FULL)
        assertTrue(full.shown.isEmpty())
        assertEquals(
            listOf(CardLine.CODECS, CardLine.FRAME_RATE, CardLine.MEDIA_TYPE, CardLine.EXACT_SIZE, CardLine.FILE, CardLine.VIDEO_ID),
            historyLines(full.disclosed, sixty),
        )
        assertEquals(
            listOf(
                CardLine.CODECS, CardLine.FRAME_RATE, CardLine.STREAMS, CardLine.MEDIA_TYPE, CardLine.EXACT_SIZE, CardLine.FILE,
                CardLine.VIDEO_ID, CardLine.STREAM_IDS,
            ),
            queueLines(full.disclosed, sixty, true),
        )
        // Nothing is stated both on the card and in its details.
        assertTrue((full.shown intersect full.disclosed).isEmpty())
        assertTrue((cardFacts(ExperienceProfile.ADVANCED).shown intersect full.disclosed).size < full.disclosed.size)
    }

    @Test
    fun theFrameRateIsNeverRepeatedOrInvented() {
        // 1080p60 already says 60; Advanced's codec line leaves it out, and Full's details give it once.
        assertEquals("1080p60", sixty.resolution)
        assertEquals(60, knownFrameRate(sixty))
        // A lower rate is not recorded in the saved name, so none is stated.
        assertNull(knownFrameRate(thirty))
        assertNull(knownFrameRate(song))
        val full = cardFacts(ExperienceProfile.FULL).disclosed
        assertFalse(CardLine.FRAME_RATE in historyLines(full, thirty))
        assertFalse(CardLine.FRAME_RATE in historyLines(full, song))
        assertFalse(CardLine.FRAME_RATE in historyLines(cardFacts(ExperienceProfile.ADVANCED).shown, sixty))
    }

    @Test
    fun linesThatDoNotApplyAreLeftOut() {
        val all = reachable(ExperienceProfile.FULL)
        // A name this app did not write has no codecs; a job with no total has no exact size; History never has streams.
        assertFalse(CardLine.CODECS in historyLines(all, null))
        assertFalse(CardLine.EXACT_SIZE in queueLines(all, sixty, exactSizeKnown = false))
        assertFalse(CardLine.STREAMS in historyLines(all, sixty))
        assertFalse(CardLine.STREAM_IDS in historyLines(all, sixty))
        assertEquals(listOf(CardLine.CODECS), historyLines(cardFacts(ExperienceProfile.ADVANCED).shown, song))
    }

    @Test
    fun theProfilesDifferInDepthNotInEssentials() {
        // The progress line keeps the share done and the time left in every profile.
        val facts = progressFacts(transferring(250, 1000, Rate(50, 15)))
        for (profile in ExperienceProfile.entries) {
            val parts = progressParts(facts, cardFacts(profile))
            assertEquals(listOf(ProgressPart.PERCENT, ProgressPart.REMAINING), parts.take(2))
        }
    }

    // ---- format, badges, indicators ----

    @Test
    fun aVideoNamesItsResolutionAndTierAndAnAudioNeverDoes() {
        val video = checkNotNull(storedFormat(YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.H264, 1080, 60).filenameSuffix))
        assertEquals(MediaKind.VIDEO, video.kind)
        assertEquals("1080p60", video.resolution)
        assertEquals(QualityTier.FHD, video.tier)
        assertEquals("MP4", video.container)
        val thirty = checkNotNull(storedFormat(YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.H264, 720, 30).filenameSuffix))
        assertEquals("720p", thirty.resolution)
        assertEquals(QualityTier.HD, thirty.tier)
        val audio = checkNotNull(storedFormat(YouTubeFormat(AudioCodec.AAC_LC).filenameSuffix))
        assertEquals(MediaKind.AUDIO, audio.kind)
        assertNull(audio.resolution)
        assertNull(audio.tier)
        assertNull(audio.height)
        assertEquals("M4A", audio.container)
        assertEquals("OGG", checkNotNull(storedFormat(YouTubeFormat(AudioCodec.OPUS).filenameSuffix)).container)
        assertNull(storedFormat("not-a-format"))
    }

    @Test
    fun theQualityBadgeFollowsTheNamingPreference() {
        val video = checkNotNull(storedFormat(YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.H264, 2160, 30).filenameSuffix))
        val audio = checkNotNull(storedFormat(YouTubeFormat(AudioCodec.AAC_LC).filenameSuffix))
        assertEquals(QualityTier.UHD, video.tier)
        assertTrue(showsQualityBadge(Terminology.FRIENDLY, video))
        assertFalse(showsQualityBadge(Terminology.TECHNICAL, video))
        assertFalse(showsQualityBadge(Terminology.FRIENDLY, audio))
    }

    @Test
    fun theStreamNoteFollowsTheStreamCount() {
        assertEquals(StreamNote.ONE, streamNote(1))
        assertEquals(StreamNote.MERGED, streamNote(2))
    }

    // ---- queue status and progress ----

    @Test
    fun aRunningJobIsNamedForWhatItIsDoing() {
        fun badge(stage: DownloadStage?, merging: Boolean = true) = queueBadge(JobPhase.RUNNING, true, false, stage, merging)
        assertEquals(QueueBadge.DOWNLOADING, badge(null))
        assertEquals(QueueBadge.DOWNLOADING, badge(DownloadStage.TRANSFERRING))
        assertEquals(QueueBadge.PREPARING, badge(DownloadStage.PREPARING))
        assertEquals(QueueBadge.CHECKING, badge(DownloadStage.VALIDATING))
        assertEquals(QueueBadge.MERGING, badge(DownloadStage.PROCESSING))
        assertEquals(QueueBadge.PROCESSING, badge(DownloadStage.PROCESSING, merging = false))
        assertEquals(QueueBadge.SAVING, badge(DownloadStage.PUBLISHING))
        assertEquals(QueueBadge.STOPPING, queueBadge(JobPhase.RUNNING, true, true, DownloadStage.TRANSFERRING))
        // The other states keep their earlier meaning.
        assertEquals(QueueBadge.WAITING, queueBadge(JobPhase.QUEUED, false, false))
        assertEquals(QueueBadge.PAUSED, queueBadge(JobPhase.PAUSED, false, false))
        assertEquals(QueueBadge.INTERRUPTED, queueBadge(JobPhase.INTERRUPTED, false, false))
        assertEquals(QueueBadge.FAILED, queueBadge(JobPhase.FAILED, false, false))
        assertEquals(QueueBadge.SAVING, queueBadge(JobPhase.PUBLISHING, false, false))
    }

    private fun transferring(downloaded: Long, total: Long?, rate: Rate?, role: TransferRole = TransferRole.VIDEO_ONLY) = ActiveDownload(
        "job", "title",
        DownloadUpdate(DownloadStage.TRANSFERRING, TransferProgress(downloaded, total), stream = role),
        rate,
    )

    @Test
    fun progressStatesOnlyWhatIsKnown() {
        val full = progressFacts(transferring(250, 1000, Rate(50, 15)))
        assertEquals(0.25f, checkNotNull(full.fraction), 0.0001f)
        assertEquals(15L, full.remainingSeconds)
        val simple = progressParts(full, cardFacts(ExperienceProfile.SIMPLE))
        assertEquals(listOf(ProgressPart.PERCENT, ProgressPart.REMAINING), simple)
        val advanced = progressParts(full, cardFacts(ExperienceProfile.ADVANCED))
        assertEquals(
            listOf(ProgressPart.PERCENT, ProgressPart.REMAINING, ProgressPart.TRANSFERRED, ProgressPart.SPEED, ProgressPart.STREAM),
            advanced,
        )
        // Full keeps the transfer figures behind Details instead of repeating them on the card.
        assertEquals(simple, progressParts(full, cardFacts(ExperienceProfile.FULL)))
        assertEquals(
            listOf(ProgressPart.TRANSFERRED, ProgressPart.SPEED, ProgressPart.STREAM),
            detailProgressParts(full, cardFacts(ExperienceProfile.FULL)),
        )
        assertTrue(detailProgressParts(full, cardFacts(ExperienceProfile.ADVANCED)).isEmpty())
        assertTrue(detailProgressParts(full, cardFacts(ExperienceProfile.SIMPLE)).isEmpty())
        // No part is on both the card and in the details.
        assertTrue((progressParts(full, cardFacts(ExperienceProfile.FULL)) intersect detailProgressParts(full, cardFacts(ExperienceProfile.FULL)).toSet()).isEmpty())
    }

    @Test
    fun progressNeverInventsAPercentageOrATime() {
        val unknownTotal = progressFacts(transferring(250, null, Rate(null, null)))
        assertNull(unknownTotal.fraction)
        assertNull(unknownTotal.remainingSeconds)
        assertNull(unknownTotal.bytesPerSecond)
        assertEquals(listOf(ProgressPart.TRANSFERRED, ProgressPart.STREAM), progressParts(unknownTotal, cardFacts(ExperienceProfile.ADVANCED)))
        assertTrue(progressParts(unknownTotal, cardFacts(ExperienceProfile.SIMPLE)).isEmpty())
        assertNull(progressFacts(ActiveDownload("job", "title")).stage)
        assertTrue(progressParts(progressFacts(ActiveDownload("job", "title")), cardFacts(ExperienceProfile.FULL)).isEmpty())
        assertEquals(listOf(ProgressPart.TRANSFERRED, ProgressPart.STREAM), detailProgressParts(unknownTotal, cardFacts(ExperienceProfile.FULL)))
        // Speed and time left belong to the transfer: while merging there is only the share done, if the length is known.
        val merging = ActiveDownload("job", "title", DownloadUpdate(DownloadStage.PROCESSING), Rate(99, 9))
        val facts = progressFacts(merging)
        assertNull(facts.bytesPerSecond)
        assertNull(facts.remainingSeconds)
        assertTrue(progressParts(facts, cardFacts(ExperienceProfile.FULL)).isEmpty())
        assertTrue(detailProgressParts(facts, cardFacts(ExperienceProfile.FULL)).isEmpty())
    }

    // ---- history ----

    @Test
    fun theCompletionTimeAddsOnlyWhatTheGroupHeadingLeavesOut() {
        assertEquals(HistoryStamp.TIME, historyStamp(HistoryGroup.TODAY))
        assertEquals(HistoryStamp.TIME, historyStamp(HistoryGroup.YESTERDAY))
        assertEquals(HistoryStamp.WEEKDAY_AND_TIME, historyStamp(HistoryGroup.THIS_WEEK))
        assertEquals(HistoryStamp.DATE_AND_TIME, historyStamp(HistoryGroup.EARLIER))
    }

    @Test
    fun aMissingFileDisablesOpenShareAndDeleteButNotRemoveOrTheLink() {
        val present = historyActions(fileMissing = false, deleted = false, source = "dQw4w9WgXcQ")
        assertEquals(HistoryPrimary.OPEN, present.primary)
        assertTrue(present.primaryEnabled && present.share && present.copyLink && present.delete)
        val gone = historyActions(fileMissing = true, deleted = false, source = "dQw4w9WgXcQ")
        assertEquals(HistoryPrimary.OPEN, gone.primary)
        assertFalse(gone.primaryEnabled || gone.share || gone.delete)
        assertTrue(gone.copyLink)
        assertFalse(historyActions(fileMissing = false, deleted = false, source = "broken").copyLink)
    }

    @Test
    fun anEntryKeptAfterDeletionOffersRedownloadInPlaceOfOpen() {
        val kept = historyActions(fileMissing = false, deleted = true, source = "dQw4w9WgXcQ")
        assertEquals(HistoryPrimary.REDOWNLOAD, kept.primary)
        assertTrue(kept.primaryEnabled && kept.copyLink)
        assertFalse(kept.share || kept.delete)
        // No trustworthy video ID, no redownload.
        assertFalse(historyActions(fileMissing = false, deleted = true, source = "broken").primaryEnabled)
        // A file that is merely missing is never treated as deleted: it offers no Redownload.
        assertEquals(HistoryPrimary.OPEN, historyActions(fileMissing = true, deleted = false, source = "dQw4w9WgXcQ").primary)
    }

    @Test
    fun copiedLinksAreTheVideoPageNeverAMediaAddress() {
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", sourceLink("dQw4w9WgXcQ"))
        assertNull(sourceLink(""))
        assertNull(sourceLink("short"))
        assertNull(sourceLink("dQw4w9WgXcQ&extra"))
        assertNull(sourceLink("https://rr1---sn-abc.googlevideo.com/videoplayback?sig=secret"))
        assertNull(sourceLink("dQw4w9WgXc/"))
    }

    // ---- removing the file ----

    private val saved = Finding.Present(FoundFile("Downwind-x.mp4", "Download/Downwind/"))

    /** [finds] are the answers to successive look-ups (the last repeats); a Throwable is thrown instead of returned. */
    private class Fake(
        vararg val finds: Any,
        val deleted: Int = 1,
        val deleteThrows: Throwable? = null,
        val consent: String? = "consent",
    ) : SavedFiles<String> {
        var deletes = 0
        var lookups = 0
        override fun find(uri: String): Finding {
            val next = finds[minOf(lookups++, finds.size - 1)]
            if (next is Throwable) throw next
            return next as Finding
        }
        override fun delete(uri: String): Int {
            deletes++
            deleteThrows?.let { throw it }
            return deleted
        }
        override fun consentFor(uri: String, denied: SecurityException) = consent
    }

    private val uri = "content://media/external_primary/downloads/7"

    private fun remove(files: SavedFiles<String>) = removeSavedFile(files, uri, "Downwind-x.mp4", "Download/Downwind/")

    @Test
    fun theSavedFileIsDeletedByItsRecordedIdentity() {
        val files = Fake(saved)
        assertEquals(Removal.Removed, remove(files))
        assertEquals(1, files.deletes)
    }

    @Test
    fun aFileThatCannotBeSeenIsNeverReportedAsDeletedOrGone() {
        val files = Fake(Finding.NotVisible)
        val result = remove(files)
        assertEquals(Removal.NotVisible, result)
        assertTrue(result != Removal.Removed && result != Removal.AlreadyGone)
        assertEquals("nothing may be deleted blind", 0, files.deletes)
    }

    @Test
    fun aFileSeenAndThenFoundGoneIsAlreadyGone() {
        val files = Fake(saved, Finding.NotVisible, deleted = 0)
        assertEquals(Removal.AlreadyGone, remove(files))
        assertEquals(1, files.deletes)
    }

    @Test
    fun anEmptyDeleteThatLeavesTheFileIsAFailureAndAnUnansweredRecheckIsUnavailable() {
        assertEquals(Removal.Failed, remove(Fake(saved, saved, deleted = 0)))
        assertEquals(Removal.AccessUnavailable, remove(Fake(saved, Finding.Unreachable, deleted = 0)))
        assertEquals(Removal.Denied, remove(Fake(saved, SecurityException("no"), deleted = 0)))
    }

    @Test
    fun noAnswerFromMediaStoreIsUnavailableNotAbsent() {
        val files = Fake(Finding.Unreachable)
        assertEquals(Removal.AccessUnavailable, remove(files))
        assertEquals(0, files.deletes)
    }

    @Test
    fun aRefusedLookupIsPermissionDeniedAndDeletesNothing() {
        val files = Fake(SecurityException("no"))
        assertEquals(Removal.Denied, remove(files))
        assertEquals(0, files.deletes)
    }

    @Test
    fun aRenamedMovedOrReplacedFileIsNeverDeleted() {
        listOf(FoundFile("holiday.mp4", "Download/Downwind/"), FoundFile("Downwind-x.mp4", "Download/"), FoundFile(null, null)).forEach {
            val files = Fake(Finding.Present(it))
            assertEquals(Removal.NotSavedFile, remove(files))
            assertEquals(0, files.deletes)
        }
    }

    @Test
    fun aRefusalAsksForConsentWhereAndroidOffersItAndIsDeniedWhereItDoesNot() {
        val result = remove(Fake(saved, deleteThrows = SecurityException("not owner")))
        assertTrue(result is Removal.NeedsConsent)
        assertEquals("consent", (result as Removal.NeedsConsent).consent)
        assertEquals(Removal.Denied, remove(Fake(saved, deleteThrows = SecurityException("not owner"), consent = null)))
    }

    @Test
    fun storageFailuresChangeNothingAndAreReported() {
        assertEquals(Removal.Failed, remove(Fake(IllegalStateException("query"))))
        assertEquals(Removal.Failed, remove(Fake(saved, deleteThrows = IllegalStateException("db"))))
    }

    @Test
    fun anApprovedConsentIsCheckedNotAssumed() {
        assertEquals(Removal.Removed, afterConsent(Fake(Finding.NotVisible), uri))
        assertEquals(Removal.Failed, afterConsent(Fake(saved), uri))
        assertEquals(Removal.AccessUnavailable, afterConsent(Fake(Finding.Unreachable), uri))
        assertEquals(Removal.Denied, afterConsent(Fake(SecurityException("no")), uri))
        assertEquals(Removal.Failed, afterConsent(Fake(IllegalStateException("query")), uri))
    }

    // ---- what deletion does to the History entry ----

    @Test
    fun onlyAConfirmedInAppDeletionChangesTheEntry() {
        assertEquals(HistoryChange.REMOVE_ENTRY, historyAfter(Removal.Removed, keepForRedownload = false))
        assertEquals(HistoryChange.MARK_DELETED, historyAfter(Removal.Removed, keepForRedownload = true))
        // Every other outcome leaves the entry alone, whichever box was ticked.
        val others = listOf<Removal<String>>(
            Removal.AlreadyGone, Removal.NotVisible, Removal.NotSavedFile, Removal.Denied, Removal.AccessUnavailable,
            Removal.Failed, Removal.NeedsConsent("consent"),
        )
        for (keep in listOf(false, true)) for (outcome in others) {
            assertEquals("$outcome keep=$keep", HistoryChange.KEEP_AS_IS, historyAfter(outcome, keep))
        }
    }

    @Test
    fun aRefusedOrCancelledOrFailedDeletionReachesNoRemovalOutcome() {
        // End to end through the rules: denial, a failed delete and an unseen file never produce Removed.
        for (files in listOf(
            Fake(saved, deleteThrows = SecurityException("no"), consent = null),
            Fake(saved, deleteThrows = IllegalStateException("db")),
            Fake(Finding.NotVisible),
            Fake(Finding.Unreachable),
            Fake(saved, saved, deleted = 0),
        )) {
            assertEquals(HistoryChange.KEEP_AS_IS, historyAfter(remove(files), keepForRedownload = false))
        }
        // An approval that the file is still there is not a deletion either.
        assertEquals(HistoryChange.KEEP_AS_IS, historyAfter(afterConsent(Fake(saved), uri), keepForRedownload = true))
        assertEquals(HistoryChange.REMOVE_ENTRY, historyAfter(afterConsent(Fake(Finding.NotVisible), uri), keepForRedownload = false))
    }

    // ---- persistence of the deleted marker ----

    private fun entry(id: String = "11111111-2222-3333-4444-555555555555", deleted: Boolean = false) = HistoryEntry(
        id, "dQw4w9WgXcQ", "1080p60-vp9-aac.webm", "A video", "video/webm", "Downwind-x.webm", 1000, 1_700_000_000_000,
        "content://media/external_primary/downloads/7", verified = true, deleted = deleted,
    )

    private fun historyFolder() = java.nio.file.Files.createTempDirectory("history").toFile().also { it.deleteOnExit() }

    @Test
    fun theDeletedMarkerPersistsAndAnOrdinaryEntryIsNotDeleted() {
        val root = historyFolder()
        val history = DownloadHistory(root)
        history.add(entry())
        assertFalse(checkNotNull(history.load(entry().id)).deleted)
        assertTrue(history.markDeleted(entry().id))
        // A new instance reads it back from disk.
        val reread = checkNotNull(DownloadHistory(root).load(entry().id))
        assertTrue(reread.deleted)
        assertEquals(entry().copy(deleted = true), reread)
        assertTrue(DownloadHistory(root).list().single().deleted)
        assertFalse(history.markDeleted("99999999-2222-3333-4444-555555555555"))
    }

    @Test
    fun anEntryWrittenBeforeTheMarkerExistedReadsAsNotDeleted() {
        val root = historyFolder()
        val id = entry().id
        File(root, "$id.properties").writeText(
            """
            version=1
            id=$id
            source=dQw4w9WgXcQ
            format=1080p60-vp9-aac.webm
            title=A video
            mime=video/webm
            name=Downwind-x.webm
            bytes=1000
            completed=1700000000000
            uri=content\://media/external_primary/downloads/7
            verified=true
            """.trimIndent(),
        )
        val loaded = checkNotNull(DownloadHistory(root).load(id))
        assertFalse(loaded.deleted)
        assertEquals("A video", loaded.title)
    }

    @Test
    fun removingAnEntryTouchesNoFileAndAKeptEntryCanStillBeRemoved() {
        val root = historyFolder()
        val history = DownloadHistory(root)
        history.add(entry(deleted = true))
        assertTrue(history.remove(entry().id))
        assertNull(history.load(entry().id))
    }

    // ---- redownload ----

    @Test
    fun redownloadRestoresTheSavedFormatOnlyWhenTheListingStillOffersIt() {
        val saved = YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.H264, 1080, 60)
        val others = listOf(
            YouTubeFormat(AudioCodec.AAC_LC, VideoCodec.H264, 720, 30),
            saved.copy(bytes = 99, recommended = false),
            YouTubeFormat(AudioCodec.OPUS),
        )
        // Size and flags differ between listings; the saved name identifies the choice.
        assertEquals(saved.copy(bytes = 99, recommended = false), redownloadChoice(others, saved.filenameSuffix))
        // Not offered now: no substitute is chosen here, so the screen can say so.
        assertNull(redownloadChoice(others.take(1), saved.filenameSuffix))
        assertNull(redownloadChoice(others, "1440p60-vp9-aac.webm"))
    }

    // ---- Home ----

    @Test
    fun aCancelledCheckCanNeverRestoreAStaleResult() {
        val gate = LookupGate()
        var cancelled = 0
        val first = gate.start { cancelled++ }
        gate.supersede() // the user pressed Cancel
        assertEquals(1, cancelled)
        assertFalse("a late result of the cancelled check", gate.admits(first))
        // A new check works, and the cancelled one still cannot get in afterwards.
        val second = gate.start { cancelled++ }
        assertFalse(gate.admits(first))
        assertTrue(gate.admits(second))
        assertFalse(gate.admits(second))
        // Cancelling again with nothing running is harmless.
        gate.supersede()
        assertEquals(1, cancelled)
    }

    @Test
    fun homeRestsAtTheUpperQuarterOnlyWhileIdle() {
        val available = 1000f
        val group = 240f
        val idle = homeTopSpace(HomeStage.IDLE, available, group, keyboard = false)
        assertEquals(1000f * 0.25f - 120f, idle, 0.001f)
        assertEquals(0f, homeTopSpace(HomeStage.CHECKING, available, group, false), 0f)
        assertEquals(0f, homeTopSpace(HomeStage.RESULT, available, group, false), 0f)
        assertEquals(0f, homeTopSpace(HomeStage.IDLE, available, group, keyboard = true), 0f)
    }

    @Test
    fun homeNeverPushesTheGroupOffASmallOrLargeWindow() {
        // Landscape, or a big font: the group is as tall as the quarter point allows nothing.
        assertEquals(0f, homeTopSpace(HomeStage.IDLE, 300f, 280f, false), 0f)
        assertEquals(0f, homeTopSpace(HomeStage.IDLE, 0f, 100f, false), 0f)
        assertEquals(0f, homeTopSpace(HomeStage.IDLE, 800f, 2000f, false), 0f)
        val space = homeTopSpace(HomeStage.IDLE, 640f, 100f, false)
        assertTrue(space >= 0f && space + 100f <= 640f)
    }

    @Test
    fun homeStageFollowsTheLookup() {
        assertEquals(HomeStage.IDLE, homeStage(checking = false, showingOutcome = false))
        assertEquals(HomeStage.CHECKING, homeStage(checking = true, showingOutcome = false))
        assertEquals(HomeStage.RESULT, homeStage(checking = false, showingOutcome = true))
    }

    // ---- notices ----

    @Test
    fun anOrdinaryNoticeLastsFiveSecondsOrTheAccessibilityTimeout() {
        assertEquals(5_000L, ORDINARY_NOTICE_MILLIS)
        assertEquals(5_000L, noticeMillis(NoticeKind.ORDINARY, null))
        assertEquals(5_000L, noticeMillis(NoticeKind.ORDINARY, 2_000L))
        assertEquals(12_000L, noticeMillis(NoticeKind.ORDINARY, 12_000L))
    }

    @Test
    fun anImportantNoticeNeverGoesByItself() {
        assertNull(noticeMillis(NoticeKind.IMPORTANT, null))
        assertNull(noticeMillis(NoticeKind.IMPORTANT, 30_000L))
    }

    @Test
    fun theCountdownIsDrawnOnlyWhenMotionAllowsIt() {
        assertTrue(showsCountdown(MotionLevel.FULL))
        assertTrue(showsCountdown(MotionLevel.REDUCED))
        assertFalse(showsCountdown(MotionLevel.NONE))
    }

    // ---- wording ----

    @Test
    fun theHomeAndHistoryWordingIsAsApproved() {
        val strings = resource("src/release/res/values/strings.xml")
        assertEquals("Type or paste a YouTube link", strings["home_link_label"])
        assertEquals("Link check cancelled.", strings["home_check_cancelled"])
        assertEquals("Checking…", strings["home_checking_button"])
        assertEquals("Delete from device", strings["history_delete"])
        assertEquals("Copy link", strings["history_copy_link"])
        // The explanatory paragraph and the separate checking message are gone; the guidance stays in the review and About.
        assertNull(strings["home_hint"])
        assertNull(strings["home_checking"])
        assertNull(strings["history_completed"])
        assertNotNull(strings["home_allowed_note"])
        assertTrue(strings.getValue("about_summary").contains("allowed"))
        // Removing a record and deleting a file are worded apart.
        assertTrue(strings.getValue("history_remove_text").contains("The file stays"))
        assertTrue(strings.getValue("history_delete_text").contains("cannot be undone"))
        assertTrue(strings.getValue("history_delete_text").contains("removed with it unless you keep it"))
        assertEquals("Keep in history for redownload", strings["history_delete_keep_entry"])
        assertEquals("Redownload", strings["history_redownload"])
        assertEquals("File deleted", strings["history_deleted_chip"])
        // A file that cannot be found is never called deleted.
        assertFalse(strings.getValue("history_missing").contains("deleted", ignoreCase = true))
        assertTrue(strings.getValue("history_missing_detail").contains("may have been deleted"))
    }
}
