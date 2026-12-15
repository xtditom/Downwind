package me.ditom.downwind

import me.ditom.downwind.download.DownloadRecord
import me.ditom.downwind.download.StreamRecord
import me.ditom.downwind.engine.ListingFailure
import me.ditom.downwind.presentation.Tip
import me.ditom.downwind.presentation.canRetryLookup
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
import me.ditom.downwind.media.MediaProcessingProgress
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
import me.ditom.downwind.download.HistoryAudit
import me.ditom.downwind.download.HistoryEvent
import me.ditom.downwind.storage.FileState
import me.ditom.downwind.storage.SavedFile
import me.ditom.downwind.storage.savedFileState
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
        // The progress line keeps the same essentials, in the same order, in every profile.
        val facts = progressFacts(transferring(250, 1000, Rate(50, 15)))
        for (profile in ExperienceProfile.entries) {
            val parts = progressParts(facts, profile)
            assertEquals(
                listOf(ProgressPart.PERCENT, ProgressPart.REMAINING, ProgressPart.TRANSFERRED, ProgressPart.SPEED),
                parts.take(4),
            )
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
    fun progressStatesOnlyWhatIsKnownAndAdvancedAndFullAreEquallyDeep() {
        val full = progressFacts(transferring(250, 1000, Rate(50, 15)))
        assertEquals(0.25f, checkNotNull(full.fraction), 0.0001f)
        assertEquals(15L, full.remainingSeconds)
        val essentials = listOf(ProgressPart.PERCENT, ProgressPart.REMAINING, ProgressPart.TRANSFERRED, ProgressPart.SPEED)
        // Simple has the four essentials directly on the card, and nothing more.
        assertEquals(essentials, progressParts(full, ExperienceProfile.SIMPLE))
        // Advanced and Full have exactly the same live depth: the essentials and the stream being fetched.
        val advanced = progressParts(full, ExperienceProfile.ADVANCED)
        assertEquals(essentials + ProgressPart.STREAM, advanced)
        assertEquals(advanced, progressParts(full, ExperienceProfile.FULL))
        // Full's Details hold no live figure: none of the card facts is a progress figure any more.
        assertTrue(cardFacts(ExperienceProfile.FULL).disclosed.none { it.name in setOf("TRANSFERRED", "SPEED") })
    }

    @Test
    fun everyStageOfAJobIsDescribedAndOnlyWhatTheEngineReported() {
        for (profile in ExperienceProfile.entries) {
            // Merging: the share done if the length is known, never a speed or a time left (they belong to the transfer).
            val merging = ActiveDownload("job", "title", DownloadUpdate(DownloadStage.PROCESSING), Rate(99, 9))
            val facts = progressFacts(merging)
            assertNull(facts.bytesPerSecond)
            assertNull(facts.remainingSeconds)
            val parts = progressParts(facts, profile)
            assertEquals(if (profile == ExperienceProfile.SIMPLE) emptyList() else listOf(ProgressPart.STAGE), parts)
            // Before anything is reported there is nothing to say.
            assertTrue(progressParts(progressFacts(ActiveDownload("job", "title")), profile).isEmpty())
        }
        val processing = ActiveDownload(
            "job", "title",
            DownloadUpdate(DownloadStage.PROCESSING, processing = MediaProcessingProgress(processedMs = 5_000, expectedMs = 20_000)),
        )
        assertEquals(0.25f, checkNotNull(progressFacts(processing).fraction), 0.0001f)
        assertEquals(
            listOf(ProgressPart.PERCENT, ProgressPart.STAGE), progressParts(progressFacts(processing), ExperienceProfile.FULL),
        )
        assertEquals(listOf(ProgressPart.PERCENT), progressParts(progressFacts(processing), ExperienceProfile.SIMPLE))
    }

    @Test
    fun progressNeverInventsAPercentageATimeOrASpeedAndSaysWhatIsNotKnownYet() {
        // The total is known and the transfer has just begun: the time left and speed are not measured yet.
        val starting = progressFacts(transferring(250, 1000, Rate(null, null)))
        assertEquals(0.25f, checkNotNull(starting.fraction), 0.0001f)
        assertEquals(
            listOf(ProgressPart.PERCENT, ProgressPart.ESTIMATING, ProgressPart.TRANSFERRED),
            progressParts(starting, ExperienceProfile.SIMPLE),
        )
        // No total: no percentage, no time left, and the speed that is known is still stated.
        val unknownTotal = progressFacts(transferring(250, null, Rate(null, null)))
        assertNull(unknownTotal.fraction)
        assertNull(unknownTotal.remainingSeconds)
        assertNull(unknownTotal.bytesPerSecond)
        assertEquals(listOf(ProgressPart.ESTIMATING, ProgressPart.TRANSFERRED), progressParts(unknownTotal, ExperienceProfile.SIMPLE))
        assertEquals(
            listOf(ProgressPart.ESTIMATING, ProgressPart.TRANSFERRED, ProgressPart.STREAM),
            progressParts(unknownTotal, ExperienceProfile.FULL),
        )
        val unknownTotalMeasured = progressFacts(transferring(250, null, Rate(50, null)))
        assertEquals(
            listOf(ProgressPart.UNKNOWN_REMAINING, ProgressPart.TRANSFERRED, ProgressPart.SPEED),
            progressParts(unknownTotalMeasured, ExperienceProfile.SIMPLE),
        )
        // The audio stream of a merged job is named as such.
        val audio = progressFacts(transferring(10, 100, Rate(5, 18), TransferRole.AUDIO_ONLY))
        assertEquals(TransferRole.AUDIO_ONLY, audio.stream)
        assertTrue(ProgressPart.STREAM in progressParts(audio, ExperienceProfile.ADVANCED))
        // A job that is not a merge has no stream to name.
        val whole = progressFacts(transferring(10, 100, Rate(5, 18), TransferRole.AUDIO_ONLY).let {
            it.copy(update = it.update?.copy(stream = TransferRole.PROGRESSIVE))
        })
        assertFalse(ProgressPart.STREAM in progressParts(whole, ExperienceProfile.FULL))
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
        val changed = historyActions(fileMissing = false, deleted = false, source = "dQw4w9WgXcQ", fileChanged = true)
        assertTrue(changed.primaryEnabled && changed.share && changed.copyLink)
        assertFalse("a changed file is not deleted from here", changed.delete)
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
        /** The size read by opening the file, or null when it cannot be opened. */
        val size: Long? = 1000,
        /** The SHA-256 read from the file, or null when it cannot be read or changes while it is read. */
        val content: String? = "a".repeat(64),
    ) : SavedFiles<String> {
        var deletes = 0
        var lookups = 0
        var reads = 0
        override fun sha256(uri: String): String? {
            reads++
            return content
        }
        override fun find(uri: String): Finding {
            val next = finds[minOf(lookups++, finds.size - 1)]
            if (next is Throwable) throw next
            return next as Finding
        }
        override fun openedSize(uri: String) = size
        override fun delete(uri: String): Int {
            deletes++
            deleteThrows?.let { throw it }
            return deleted
        }
        override fun consentFor(uri: String, denied: SecurityException) = consent
    }

    private val uri = "content://media/external_primary/downloads/7"

    private val sha = "a".repeat(64)

    private val record = SavedFile(uri, "Downwind-x.mp4", "Download/Downwind/", bytes = 1000, sha256 = sha)

    private fun remove(files: SavedFiles<String>) = removeSavedFile(files, record)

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
        // Seen before and after the content is read, then gone when the delete runs.
        val files = Fake(saved, saved, Finding.NotVisible, deleted = 0)
        assertEquals(Removal.AlreadyGone, remove(files))
        assertEquals(1, files.deletes)
    }

    @Test
    fun anEmptyDeleteThatLeavesTheFileIsAFailureAndAnUnansweredRecheckIsUnavailable() {
        assertEquals(Removal.Failed, remove(Fake(saved, saved, deleted = 0)))
        assertEquals(Removal.AccessUnavailable, remove(Fake(saved, saved, Finding.Unreachable, deleted = 0)))
        assertEquals(Removal.Denied, remove(Fake(saved, saved, SecurityException("no"), deleted = 0)))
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

    @Test
    fun aFileRenamedOverOrRewrittenUnderTheSavedIdentityIsNeverDeleted() {
        // Android keeps the identity, name and folder when another file is moved onto the saved one; only the size tells.
        val files = Fake(saved, size = 2500)
        assertEquals(Removal.NotSavedFile, remove(files))
        assertEquals(0, files.deletes)
    }

    @Test
    fun aFileThatCannotBeOpenedIsNotDeletedBlind() {
        val files = Fake(saved, size = null)
        assertEquals(Removal.NotVisible, remove(files))
        assertEquals(0, files.deletes)
    }

    @Test
    fun anEntryThatCouldNotBeVerifiedIsNotHeldToItsRecordedSize() {
        val files = Fake(saved, size = 2500)
        assertEquals(Removal.Removed, removeSavedFile(files, record.copy(bytes = null)))
    }

    // ---- the content check ----

    @Test
    fun aReplacementWithTheSameNameAndSizeButOtherContentIsNeverDeleted() {
        val files = Fake(saved, content = "b".repeat(64))
        assertEquals(Removal.NotSavedFile, remove(files))
        assertEquals(0, files.deletes)
    }

    @Test
    fun withoutASavedFingerprintNothingIsDeletedAndNoneIsMadeFromTheCurrentFile() {
        val files = Fake(saved)
        assertEquals(Removal.NoFingerprint, removeSavedFile(files, record.copy(sha256 = null)))
        assertEquals(0 to 0, files.deletes to files.reads)
    }

    @Test
    fun contentThatCannotBeReadOrChangesWhileReadIsNotDeleted() {
        val files = Fake(saved, content = null)
        assertEquals(Removal.Unverified, remove(files))
        assertEquals(0, files.deletes)
    }

    @Test
    fun aFileRenamedWhileItsContentWasReadIsNotDeleted() {
        val files = Fake(saved, Finding.Present(saved.file.copy(displayName = "holiday.mp4")))
        assertEquals(Removal.NotSavedFile, remove(files))
        assertEquals(1 to 0, files.reads to files.deletes)
    }

    @Test
    fun drawingTheListNeverReadsContent() {
        val files = Fake(saved)
        assertEquals(FileState.AVAILABLE, savedFileState(files, record))
        assertEquals(0, files.reads)
    }

    // ---- redownload replaces the retained entry ----

    private fun published(n: Int, content: String? = sha) = entry(id(n)).copy(completedAtMillis = 1_000L * n, sha256 = content)

    private fun job(entry: HistoryEntry, source: String = entry.source, format: String = entry.format) = DownloadRecord(
        id = entry.id, createdAtMillis = 1, source = source, format = format, title = entry.title,
        displayName = entry.displayName, mimeType = entry.mimeType,
        streams = listOf(StreamRecord(TransferRole.AUDIO_ONLY, "140", 1_000, "1")),
    )

    /** History with entry 1 retained after deletion and, when [link], the Redownload job 2 linked to it. */
    private fun retained(content: String? = sha, link: Boolean = true): DownloadHistory {
        val history = DownloadHistory(historyFolder())
        history.add(published(1, content))
        history.markDeleted(id(1))
        if (link) assertTrue(history.markRedownload(id(1), job(published(2))))
        return history
    }

    private fun DownloadHistory.ids() = list().map { it.id }.toSet()

    @Test
    fun anIdenticalRedownloadTakesTheRetainedEntrysPlace() {
        val history = retained()
        history.add(published(2))
        assertEquals(setOf(id(2)), history.ids())
        assertTrue(history.recentEvents(10).last().endsWith("REPLACED ${id(1)}"))
        assertEquals(HistoryAudit(entries = 1, unreadable = 0, unexplained = 0), history.audit())
    }

    @Test
    fun theLinkAndTheFingerprintSurviveARestartAndAWriteCutShort() {
        val root = historyFolder()
        DownloadHistory(root).apply {
            add(published(1))
            markDeleted(id(1))
            markRedownload(id(1), job(published(2)))
        }
        val history = DownloadHistory(root)
        assertEquals(id(2) to sha, checkNotNull(history.load(id(1))).let { it.redownloadJob to it.sha256 })
        // The process died between writing the new entry and removing the old one: both stay until it is written again.
        File(root, "${id(1)}.properties").copyTo(File(root, "old"))
        history.add(published(2))
        File(root, "old").renameTo(File(root, "${id(1)}.properties"))
        assertEquals(setOf(id(1), id(2)), history.ids())
        DownloadHistory(root).add(published(2))
        assertEquals(setOf(id(2)), history.ids())
    }

    @Test
    fun theRetainedEntryStaysWhenTheRedownloadIsNotProvablyTheSame() {
        fun after(history: DownloadHistory, new: HistoryEntry) {
            history.add(new)
            assertEquals("$new", setOf(id(1), id(2)), history.ids())
        }
        after(retained(), published(2, "b".repeat(64)))
        after(retained(), published(2, null))
        // An entry from before fingerprints were kept matches nothing.
        after(retained(content = null), published(2))
        after(retained(), published(2).copy(format = "720p-vp9-aac.webm"))
        after(retained(), published(2).copy(source = "aqz-KE-bpKQ"))
        // The same video added from Home is not a Redownload of the entry.
        after(retained(link = false), published(2))
    }

    @Test
    fun onlyARetainedEntryOfTheSameSourceAndFormatIsLinked() {
        val history = DownloadHistory(historyFolder())
        history.add(published(1))
        // Not deleted by the user: nothing to replace.
        assertFalse(history.markRedownload(id(1), job(published(2))))
        history.markDeleted(id(1))
        assertFalse(history.markRedownload(id(1), job(published(2), format = "720p-vp9-aac.webm")))
        assertFalse(history.markRedownload(id(1), job(published(2), source = "aqz-KE-bpKQ")))
        assertFalse(history.markRedownload(id(9), job(published(2))))
        assertNull(checkNotNull(history.load(id(1))).redownloadJob)
        // A redownload that fails or is cancelled writes no entry, so the retained one is untouched.
        assertTrue(history.markRedownload(id(1), job(published(2))))
        assertEquals(setOf(id(1)), history.ids())
        assertTrue(checkNotNull(history.load(id(1))).deleted)
    }

    @Test
    fun aDamagedFingerprintCostsTheFingerprintNotTheEntry() {
        val root = historyFolder()
        DownloadHistory(root).add(published(1))
        val file = File(root, "${id(1)}.properties")
        file.writeText(file.readText().replace("sha256=$sha", "sha256=nonsense"))
        assertNull(checkNotNull(DownloadHistory(root).load(id(1))).sha256)
    }

    @Test
    fun aRetryIsOfferedOnlyWhenTheSameLinkCouldSucceed() {
        assertEquals(
            setOf(ListingFailure.UNSUPPORTED_URL),
            ListingFailure.entries.filterNot(::canRetryLookup).toSet(),
        )
    }

    @Test
    fun theFileStateSeparatesPresentChangedUnavailableAndUnknown() {
        fun state(files: SavedFiles<String>) = savedFileState(files, record)
        assertEquals(FileState.AVAILABLE, state(Fake(saved)))
        listOf(
            Fake(saved, size = 2500),
            Fake(Finding.Present(FoundFile("renamed.mp4", "Download/Downwind/"))),
            Fake(Finding.Present(FoundFile("Downwind-x.mp4", "Movies/"))),
        ).forEach { assertEquals(FileState.CHANGED, state(it)) }
        listOf(
            Fake(Finding.NotVisible),
            Fake(SecurityException("no")),
            Fake(saved, size = null),
            // In Android's bin it still opens, but the user has thrown it away.
            Fake(Finding.Present(saved.file.copy(trashed = true))),
        ).forEach { assertEquals(FileState.UNAVAILABLE, state(it)) }
        // No answer, or a failed query, says nothing about the file.
        assertEquals(FileState.UNKNOWN, state(Fake(Finding.Unreachable)))
        assertEquals(FileState.UNKNOWN, state(Fake(IllegalStateException("query"))))
    }

    // ---- what deletion does to the History entry ----

    @Test
    fun onlyAConfirmedInAppDeletionChangesTheEntry() {
        assertEquals(HistoryChange.REMOVE_ENTRY, historyAfter(Removal.Removed, keepForRedownload = false))
        assertEquals(HistoryChange.MARK_DELETED, historyAfter(Removal.Removed, keepForRedownload = true))
        // Every other outcome leaves the entry alone, whichever box was ticked.
        val others = listOf<Removal<String>>(
            Removal.AlreadyGone, Removal.NotVisible, Removal.NotSavedFile, Removal.Denied, Removal.AccessUnavailable,
            Removal.Failed, Removal.NoFingerprint, Removal.Unverified, Removal.NeedsConsent("consent"),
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

    // ---- History persistence ----

    private fun id(n: Int) = "00000000-0000-0000-0000-%012d".format(n)

    @Test
    fun theLimitNeverDropsTheEntryBeingWrittenEvenAfterTheClockWentBack() {
        val history = DownloadHistory(historyFolder(), limit = 2)
        history.add(entry(id(1)).copy(completedAtMillis = 5_000))
        history.add(entry(id(2)).copy(completedAtMillis = 6_000))
        history.add(entry(id(3)).copy(completedAtMillis = 1_000))
        assertEquals(listOf(id(2), id(3)), history.list().map { it.id })
        assertTrue(history.recentEvents(10).any { it.endsWith("LIMIT ${id(1)}") })
    }

    @Test
    fun historyEventsSayWhyEntriesLeftAndShowAnUnexplainedLoss() {
        val root = historyFolder()
        val history = DownloadHistory(root, nowMillis = { 42 })
        (1..3).forEach { history.add(entry(id(it))) }
        // Marking and writing again is not a new entry.
        history.markDeleted(id(1))
        history.remove(id(1))
        history.remove(id(2), HistoryEvent.FILE_DELETED)
        assertEquals(
            listOf("42 ADDED ${id(1)}", "42 ADDED ${id(2)}", "42 ADDED ${id(3)}", "42 REMOVED ${id(1)}",
                "42 FILE_DELETED ${id(2)}"),
            history.recentEvents(10),
        )
        assertEquals(HistoryAudit(entries = 1, unreadable = 0, unexplained = 0), history.audit())
        // A file that disappears without the app removing it is what the log is for.
        assertTrue(File(root, "${id(3)}.properties").delete())
        assertEquals(HistoryAudit(entries = 0, unreadable = 0, unexplained = 1), history.audit())
        // No title, link, name or location is ever written to the log.
        assertTrue(File(root, "events.log").readLines().all { Regex("[0-9]+ [A-Z_]+ [0-9a-f-]{36}").matches(it) })
    }

    @Test
    fun anUnreadableEntryIsHiddenButKeptAndCounted() {
        val root = historyFolder()
        val history = DownloadHistory(root)
        history.add(entry(id(1)))
        File(root, "${id(2)}.properties").writeText("version=1\nid=${id(2)}\n")
        history.add(entry(id(3)))
        assertEquals(setOf(id(1), id(3)), history.list().map { it.id }.toSet())
        assertEquals(HistoryAudit(entries = 2, unreadable = 1, unexplained = 0), history.audit())
        assertTrue(File(root, "${id(2)}.properties").exists())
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
    fun homeRestsAtTheUpperQuarterUntilThereIsAResult() {
        val group = 240f
        val idle = homeTopSpace(HomeStage.IDLE, 1000f, 1000f, group)
        assertEquals(1000f * 0.25f - 120f, idle, 0.001f)
        // A check does not move the group; only a found video takes it to the top.
        assertEquals(idle, homeTopSpace(HomeStage.CHECKING, 1000f, 1000f, group), 0f)
        assertEquals(0f, homeTopSpace(HomeStage.RESULT, 1000f, 1000f, group), 0f)
    }

    @Test
    fun theKeyboardMovesTheGroupOnlyAsFarAsNeeded() {
        val group = 240f
        val idle = homeTopSpace(HomeStage.IDLE, 1000f, 1000f, group)
        // Room enough above the keyboard: nothing moves.
        assertEquals(idle, homeTopSpace(HomeStage.IDLE, 1000f, 600f, group), 0f)
        // Less room: up just so far that the group ends where the keyboard begins.
        assertEquals(60f, homeTopSpace(HomeStage.IDLE, 1000f, 300f, group), 0f)
        assertEquals(0f, homeTopSpace(HomeStage.IDLE, 1000f, 200f, group), 0f)
    }

    @Test
    fun homeNeverPushesTheGroupOffASmallOrLargeWindow() {
        // Landscape, or a big font: the group is as tall as the quarter point allows nothing.
        assertEquals(0f, homeTopSpace(HomeStage.IDLE, 300f, 300f, 280f), 0f)
        assertEquals(0f, homeTopSpace(HomeStage.IDLE, 0f, 0f, 100f), 0f)
        assertEquals(0f, homeTopSpace(HomeStage.IDLE, 800f, 800f, 2000f), 0f)
        val space = homeTopSpace(HomeStage.IDLE, 640f, 640f, 100f)
        assertTrue(space >= 0f && space + 100f <= 640f)
    }

    @Test
    fun homeStageFollowsTheLookup() {
        assertEquals(HomeStage.IDLE, homeStage(checking = false, found = false))
        assertEquals(HomeStage.CHECKING, homeStage(checking = true, found = false))
        assertEquals(HomeStage.RESULT, homeStage(checking = false, found = true))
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
    fun everyHomeTipIsShortEnoughForOneLineOnAPhone() {
        // The tip area keeps the height of the longest tip of the profile, so one long tip leaves a gap under all others.
        val tips = Regex("""<string name="tip_[a-z_]+">([^<]+)</string>""")
            .findAll(java.io.File("src/release/res/values/strings.xml").readText())
            // The one placeholder is the folder downloads are saved in; measure it as shown.
            .map { it.groupValues[1].replace("%1\$s", "Download/Downwind") }.toList()
        assertEquals(Tip.entries.size, tips.size)
        tips.forEach { assertTrue("${it.length}: $it", it.length <= 90) }
    }

    @Test
    fun theSaveFolderIsNamedOnlyByThePublisher() {
        // The path is Android's, so it is not spelled out anywhere text is written: strings take it as a placeholder.
        val spelled = Regex("""Downloads?/Downwind""")
        val written = listOf("main", "engine", "release").flatMap { set ->
            java.io.File("src/$set").walk().filter { it.isFile && it.extension in setOf("kt", "xml") }.toList()
        }
        assertTrue(written.any { it.name == "MediaPublisher.kt" } && written.any { it.name == "strings.xml" })
        assertEquals(emptyList<String>(), written.filter { spelled.containsMatchIn(it.readText()) }.map { it.name })
        val strings = resource("src/release/res/values/strings.xml")
        for ((name, placeholder) in listOf(
            "tip_saved" to "%1\$s", "privacy_stored_files" to "%1\$s",
            "history_delete_unchecked_text" to "%2\$s", "history_delete_text" to "%4\$s",
        )) assertTrue(name, placeholder in strings.getValue(name))
    }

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
