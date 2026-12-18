package me.ditom.downwind

import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import me.ditom.downwind.download.JobPhase
import me.ditom.downwind.presentation.HistoryGroup
import me.ditom.downwind.presentation.NextStep
import me.ditom.downwind.presentation.NoticeSource
import me.ditom.downwind.presentation.Notices
import me.ditom.downwind.presentation.QueueAction
import me.ditom.downwind.presentation.QueueBadge
import me.ditom.downwind.presentation.groupHistory
import me.ditom.downwind.presentation.historyGroup
import me.ditom.downwind.presentation.nextStep
import me.ditom.downwind.presentation.queueActions
import me.ditom.downwind.presentation.queueBadge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StageFourTest {
    private fun actions(phase: JobPhase, running: Boolean = false, stopping: Boolean = false, movable: Boolean = false, first: Boolean = false, last: Boolean = false) =
        queueActions(phase, running, stopping, movable, first, last).map { it.action }

    @Test
    fun everyQueueActionOfTheEarlierScreenIsStillOffered() {
        assertEquals(listOf(QueueAction.PAUSE, QueueAction.CANCEL), actions(JobPhase.RUNNING, running = true))
        assertEquals(listOf(QueueAction.PAUSE, QueueAction.REMOVE), actions(JobPhase.QUEUED))
        assertEquals(listOf(QueueAction.RESUME, QueueAction.CANCEL), actions(JobPhase.PAUSED))
        assertEquals(listOf(QueueAction.RESUME, QueueAction.CANCEL), actions(JobPhase.INTERRUPTED))
        assertEquals(listOf(QueueAction.RETRY, QueueAction.REMOVE), actions(JobPhase.FAILED))
        assertEquals(listOf(QueueAction.RETRY, QueueAction.REMOVE), actions(JobPhase.CANCELLED))
        assertEquals(emptyList<QueueAction>(), actions(JobPhase.CANCELLING))
        assertEquals(emptyList<QueueAction>(), actions(JobPhase.PUBLISHING))
    }

    @Test
    fun reorderingIsOfferedOnlyToJobsThatAreNotRunning() {
        val queued = queueActions(JobPhase.QUEUED, false, false, movable = true, first = true, last = false)
        assertEquals(listOf(QueueAction.PAUSE, QueueAction.REMOVE, QueueAction.UP, QueueAction.DOWN), queued.map { it.action })
        assertFalse(queued.first { it.action == QueueAction.UP }.enabled)
        assertTrue(queued.first { it.action == QueueAction.DOWN }.enabled)
        val running = queueActions(JobPhase.RUNNING, true, false, movable = true, first = true, last = true)
        assertEquals(listOf(QueueAction.PAUSE, QueueAction.CANCEL), running.map { it.action })
        assertEquals(emptyList<QueueAction>(), actions(JobPhase.CANCELLING, movable = false))
        assertEquals(listOf(QueueAction.UP, QueueAction.DOWN), actions(JobPhase.CANCELLING, movable = true))
    }

    @Test
    fun aStoppingJobCanNotBeStoppedAgain() {
        assertTrue(queueActions(JobPhase.RUNNING, true, true, false, false, false).none { it.enabled })
        assertTrue(queueActions(JobPhase.RUNNING, true, false, false, false, false).all { it.enabled })
    }

    @Test
    fun badgesFollowThePhase() {
        assertEquals(QueueBadge.DOWNLOADING, queueBadge(JobPhase.RUNNING, true, false))
        assertEquals(QueueBadge.STOPPING, queueBadge(JobPhase.RUNNING, true, true))
        assertEquals(QueueBadge.WAITING, queueBadge(JobPhase.QUEUED, false, false))
        assertEquals(QueueBadge.PAUSED, queueBadge(JobPhase.PAUSED, false, false))
        assertEquals(QueueBadge.INTERRUPTED, queueBadge(JobPhase.INTERRUPTED, false, false))
        assertEquals(QueueBadge.FAILED, queueBadge(JobPhase.FAILED, false, false))
        assertEquals(QueueBadge.CANCELLED, queueBadge(JobPhase.CANCELLED, false, false))
        assertEquals(QueueBadge.STOPPING, queueBadge(JobPhase.CANCELLING, false, false))
    }

    @Test
    fun nextStepsKeepTheEarlierAdvice() {
        assertEquals(NextStep.RESUME, nextStep(JobPhase.PAUSED, null))
        assertEquals(NextStep.FREE_SPACE_RESUME, nextStep(JobPhase.INTERRUPTED, "TRANSFER_STORAGE"))
        assertEquals(NextStep.RESUME, nextStep(JobPhase.INTERRUPTED, "STOPPED"))
        assertEquals(NextStep.READD_WITH_ANOTHER_FORMAT, nextStep(JobPhase.FAILED, "FORMAT_UNAVAILABLE"))
        assertEquals(NextStep.FREE_SPACE_RETRY, nextStep(JobPhase.FAILED, "PROCESSING_STORAGE"))
        assertEquals(NextStep.RETRY_OR_REMOVE, nextStep(JobPhase.FAILED, null))
        assertEquals(NextStep.RETRY_STARTS_AGAIN, nextStep(JobPhase.CANCELLED, null))
        assertEquals(null, nextStep(JobPhase.QUEUED, null))
    }

    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) = ZonedDateTime.of(y, m, d, h, min, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun historyGroupsFollowCalendarDays() {
        val now = at(2026, 12, 12, 0, 5)
        assertEquals(HistoryGroup.TODAY, historyGroup(at(2026, 12, 12, 0, 1), now, zone))
        assertEquals(HistoryGroup.YESTERDAY, historyGroup(at(2026, 12, 11, 23, 59), now, zone))
        assertEquals(HistoryGroup.THIS_WEEK, historyGroup(at(2026, 12, 10, 12, 0), now, zone))
        assertEquals(HistoryGroup.THIS_WEEK, historyGroup(at(2026, 12, 6, 12, 0), now, zone))
        assertEquals(HistoryGroup.EARLIER, historyGroup(at(2026, 12, 5, 12, 0), now, zone))
        assertEquals(HistoryGroup.TODAY, historyGroup(at(2026, 12, 13, 12, 0), now, zone))
    }

    @Test
    fun historyGroupsRespectTheZoneAndDaylightSavingChange() {
        // 29 March 2026 is a 23-hour day in Berlin (clocks go forward); the days are still counted by date.
        val now = at(2026, 3, 29, 12, 0)
        assertEquals(HistoryGroup.YESTERDAY, historyGroup(at(2026, 3, 28, 0, 30), now, zone))
        val utcNow = ZonedDateTime.of(2026, 12, 12, 23, 30, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        assertEquals(HistoryGroup.TODAY, historyGroup(utcNow, utcNow, ZoneId.of("UTC")))
        assertEquals(HistoryGroup.YESTERDAY, historyGroup(utcNow - 24 * 3600_000L, utcNow, ZoneId.of("UTC")))
    }

    @Test
    fun groupingKeepsNewestFirstAndOmitsEmptyGroups() {
        val now = at(2026, 12, 12, 12, 0)
        val items = listOf(at(2026, 11, 1, 9, 0), at(2026, 12, 12, 8, 0), at(2026, 12, 12, 10, 0), at(2026, 10, 1, 9, 0))
        val grouped = groupHistory(items, { it }, now, zone)
        assertEquals(listOf(HistoryGroup.TODAY, HistoryGroup.EARLIER), grouped.map { it.first })
        assertEquals(listOf(at(2026, 12, 12, 10, 0), at(2026, 12, 12, 8, 0)), grouped[0].second)
        assertEquals(listOf(at(2026, 11, 1, 9, 0), at(2026, 10, 1, 9, 0)), grouped[1].second)
        assertEquals(emptyList<Pair<HistoryGroup, List<Long>>>(), groupHistory(emptyList<Long>(), { it }, now, zone))
    }

    @Test
    fun noticeVersionsMatchTheBuildPins() {
        val build = File("build.gradle.kts").readText()
        listOf("3.14.10", "8.1.4", "3.5.10", "2026.11.23", "0.8.0", "2026.11.20").forEach { version ->
            assertTrue("$version is not pinned in build.gradle.kts", build.contains(version))
        }
        val versions = Notices.bundled.mapNotNull { it.version }.toSet()
        assertEquals(setOf("3.14.10", "8.1.4", "3.5.10", "2026.11.23", "0.8.0", "2026.11.20"), versions)
    }

    /** The other asset texts are staged from the engine archives at build time, so only these are in the tree. */
    @Test
    fun everyLicenseTextKeptInTheRepositoryExists() {
        val paths = (Notices.bundled + Notices.project).flatMap { it.texts }.mapNotNull { (it.source as? NoticeSource.Asset)?.path }
            .filter { it.startsWith("licenses/") }
        assertTrue(paths.size >= 10)
        paths.forEach { assertTrue("$it is missing", File("src/main/assets/$it").length() > 0) }
    }

    /** Recipients of the APK get the whole GPL, the same text as the repository's LICENSE. */
    @Test
    fun theAppCarriesTheWholeProjectLicense() {
        val source = Notices.project.texts.single().source as NoticeSource.Asset
        val bundled = File("src/main/assets/${source.path}").readText()
        assertEquals(File("../LICENSE").readText(), bundled)
        assertTrue("END OF TERMS AND CONDITIONS" in bundled)
    }

    @Test
    fun everyNoticeNamesAWhereAndALicense() {
        assertTrue(Notices.bundled.all { it.name.isNotBlank() && it.license.isNotBlank() })
        assertEquals(Notices.bundled.size, Notices.bundled.map { it.name }.toSet().size)
    }
}
