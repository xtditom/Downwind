package me.ditom.downwind

import me.ditom.downwind.appupdate.AppUpdateStatus
import me.ditom.downwind.presentation.CheckOutcome
import me.ditom.downwind.presentation.IssueKind
import me.ditom.downwind.presentation.NetworkKind
import me.ditom.downwind.presentation.NetworkSnapshot
import me.ditom.downwind.presentation.NetworkState
import me.ditom.downwind.presentation.StatusComponent
import me.ditom.downwind.presentation.StatusDestination
import me.ditom.downwind.presentation.StatusDetail
import me.ditom.downwind.presentation.StatusLevel
import me.ditom.downwind.presentation.UpdateCheckRecord
import me.ditom.downwind.presentation.classifyNetwork
import me.ditom.downwind.presentation.destination
import me.ditom.downwind.presentation.StatusRow
import me.ditom.downwind.presentation.showsStatusWord
import me.ditom.downwind.presentation.statusReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusReportTest {
    private val wifi = NetworkSnapshot(NetworkState.VALIDATED, NetworkKind.WIFI)

    private fun report(
        network: NetworkSnapshot = wifi, checking: Boolean = false, changing: Boolean = false,
        installed: String? = "2026.11.23", last: UpdateCheckRecord? = null,
    ) = statusReport(network, checking, changing, installed, last)

    private fun row(report: me.ditom.downwind.presentation.StatusReport, component: StatusComponent) =
        report.rows.single { it.component == component }

    @Test
    fun networkKindsAreNamedForWhatCarriesTheTraffic() {
        fun kind(vpn: Boolean = false, wifi: Boolean = false, cellular: Boolean = false, ethernet: Boolean = false) =
            classifyNetwork(true, true, vpn, wifi, cellular, ethernet).kind
        assertEquals(NetworkKind.WIFI, kind(wifi = true))
        assertEquals(NetworkKind.MOBILE, kind(cellular = true))
        assertEquals(NetworkKind.ETHERNET, kind(ethernet = true))
        // A VPN over Wi-Fi is a VPN: Android does not say which link lies beneath, and the app's traffic uses the tunnel.
        assertEquals(NetworkKind.VPN, kind(vpn = true, wifi = true))
        assertEquals(NetworkKind.VPN, kind(vpn = true))
        assertEquals(NetworkKind.OTHER, kind())
    }

    @Test
    fun aNetworkWithoutInternetIsNoConnectionAndAnUnconfirmedOneIsLimited() {
        assertEquals(NetworkSnapshot.NONE, classifyNetwork(false, false, false, true, false, false))
        assertEquals(
            NetworkSnapshot(NetworkState.UNVALIDATED, NetworkKind.MOBILE),
            classifyNetwork(true, false, false, false, true, false),
        )
        assertEquals(
            NetworkSnapshot(NetworkState.VALIDATED, NetworkKind.WIFI),
            classifyNetwork(true, true, false, true, false, false),
        )
    }

    @Test
    fun theThreeRowsAreAlwaysNetworkEngineAndApp() {
        assertEquals(
            listOf(StatusComponent.NETWORK, StatusComponent.ENGINE, StatusComponent.APP),
            report().rows.map { it.component },
        )
        val ready = report()
        assertEquals(StatusLevel.READY, row(ready, StatusComponent.NETWORK).level)
        assertEquals(StatusDetail.WORKING, row(ready, StatusComponent.ENGINE).detail)
        assertEquals(StatusLevel.READY, ready.level)
    }

    @Test
    fun networkRowsCoverEveryState() {
        val limited = row(report(NetworkSnapshot(NetworkState.UNVALIDATED, NetworkKind.WIFI)), StatusComponent.NETWORK)
        assertEquals(StatusLevel.ATTENTION to StatusDetail.LIMITED_INTERNET, limited.level to limited.detail)
        val none = row(report(NetworkSnapshot.NONE), StatusComponent.NETWORK)
        assertEquals(StatusLevel.PROBLEM to StatusDetail.NO_CONNECTION, none.level to none.detail)
        assertEquals(NetworkKind.NONE, none.kind)
        val unknown = row(report(NetworkSnapshot.UNKNOWN), StatusComponent.NETWORK)
        assertEquals(StatusLevel.UNKNOWN to StatusDetail.NOT_KNOWN, unknown.level to unknown.detail)
    }

    @Test
    fun engineRowsFollowTheEngineFacts() {
        fun engine(r: me.ditom.downwind.presentation.StatusReport) = row(r, StatusComponent.ENGINE).let { it.level to it.detail }
        assertEquals(StatusLevel.CHECKING to StatusDetail.CHECKING, engine(report(checking = true)))
        assertEquals(StatusLevel.ATTENTION to StatusDetail.ENGINE_CHANGING, engine(report(changing = true)))
        assertEquals(
            StatusLevel.ATTENTION to StatusDetail.UPDATE_AVAILABLE,
            engine(report(last = UpdateCheckRecord(1, CheckOutcome.NEWER_AVAILABLE, "2026.12.01"))),
        )
        assertEquals(
            StatusLevel.ATTENTION to StatusDetail.UPDATE_CHECK_FAILED,
            engine(report(last = UpdateCheckRecord(1, CheckOutcome.FAILED, null))),
        )
        assertEquals(StatusLevel.UNKNOWN to StatusDetail.NOT_KNOWN, engine(report(installed = null)))
        // A found version that is no longer newer than the engine in use is not an update.
        assertEquals(
            StatusLevel.READY to StatusDetail.WORKING,
            engine(report(last = UpdateCheckRecord(1, CheckOutcome.NEWER_AVAILABLE, "2026.11.23"))),
        )
    }

    @Test
    fun theAppRowNeverClaimsToBeUpToDateAndIsNeverAnIssue() {
        val app = row(report(), StatusComponent.APP)
        assertEquals(StatusLevel.UNKNOWN to StatusDetail.NOT_CHECKED, app.level to app.detail)
        assertTrue(report().issues.isEmpty())
        // It stays neutral however bad the rest is, and does not raise the overall level on its own.
        assertEquals(StatusLevel.UNKNOWN, row(report(NetworkSnapshot.NONE, changing = true), StatusComponent.APP).level)
        assertEquals(StatusLevel.READY, report().level)
        assertEquals(StatusDestination.ABOUT, StatusComponent.APP.destination)
    }

    @Test
    fun rowsLeadToTheirDestinations() {
        assertEquals(StatusDestination.CONNECTIVITY, StatusComponent.NETWORK.destination)
        assertEquals(StatusDestination.ENGINE_SETTINGS, StatusComponent.ENGINE.destination)
    }

    @Test
    fun onlyActionableWarningsAndProblemsAreIssues() {
        assertTrue(report(NetworkSnapshot.UNKNOWN).issues.isEmpty())
        assertTrue(report(installed = null).issues.isEmpty())
        assertTrue(report(checking = true).issues.isEmpty())
        assertEquals(listOf(IssueKind.NO_CONNECTION), report(NetworkSnapshot.NONE).issues.map { it.kind })
        assertEquals(
            listOf(IssueKind.LIMITED_INTERNET),
            report(NetworkSnapshot(NetworkState.UNVALIDATED, NetworkKind.MOBILE)).issues.map { it.kind },
        )
        val update = report(last = UpdateCheckRecord(1, CheckOutcome.NEWER_AVAILABLE, "2026.12.01")).issues.single()
        assertEquals(IssueKind.ENGINE_UPDATE, update.kind)
        assertEquals("2026.12.01", update.version)
        assertEquals(StatusDestination.ENGINE_SETTINGS, update.destination)
        assertEquals(listOf(IssueKind.ENGINE_CHECK_FAILED), report(last = UpdateCheckRecord(1, CheckOutcome.FAILED, null)).issues.map { it.kind })
        assertEquals(listOf(IssueKind.ENGINE_CHANGING), report(changing = true).issues.map { it.kind })
        // Both components at once.
        assertEquals(
            listOf(IssueKind.NO_CONNECTION, IssueKind.ENGINE_CHANGING),
            report(NetworkSnapshot.NONE, changing = true).issues.map { it.kind },
        )
    }

    @Test
    fun aRecoveredConnectionRemovesItsIssueAndRaisesTheLevelBack() {
        assertEquals(StatusLevel.PROBLEM, report(NetworkSnapshot.NONE).level)
        val back = report(wifi)
        assertTrue(back.issues.isEmpty())
        assertEquals(StatusLevel.READY, back.level)
        assertNull(back.issues.firstOrNull())
    }

    @Test
    fun theOverallLevelMatchesTheWorstKnownRow() {
        assertEquals(StatusLevel.UNKNOWN, report(installed = null).level)
        assertEquals(StatusLevel.CHECKING, report(NetworkSnapshot.NONE, checking = true).level)
        assertEquals(StatusLevel.PROBLEM, report(NetworkSnapshot.NONE, changing = true).level)
    }

    @Test
    fun advancedAndFullShowEveryStatusWord() {
        for (profile in listOf(ExperienceProfile.ADVANCED, ExperienceProfile.FULL)) {
            for (component in StatusComponent.entries) for (level in StatusLevel.entries) {
                assertTrue(showsStatusWord(profile, StatusRow(component, level, StatusDetail.WORKING)))
            }
        }
    }

    @Test
    fun simpleShowsAWordOnlyWhereARowNeedsALook() {
        val needsALook = setOf(StatusLevel.ATTENTION, StatusLevel.PROBLEM, StatusLevel.UNKNOWN)
        for (component in StatusComponent.entries) for (level in StatusLevel.entries) {
            // An app row that only says nothing is known stays an icon; an available update is a warning like any other.
            val word = level in needsALook && (component != StatusComponent.APP || level != StatusLevel.UNKNOWN)
            assertEquals(
                "$component $level", word,
                showsStatusWord(ExperienceProfile.SIMPLE, StatusRow(component, level, StatusDetail.WORKING)),
            )
        }
    }

    @Test
    fun aFoundAppUpdateNeedsALookAndAnUnfinishedCheckNeverReadsAsReady() {
        fun with(app: AppUpdateStatus) = statusReport(wifi, false, false, "2026.11.23", null, app)
        val found = with(AppUpdateStatus.AVAILABLE)
        assertEquals(StatusLevel.ATTENTION, found.level)
        assertEquals(StatusLevel.ATTENTION, row(found, StatusComponent.APP).level)
        assertEquals(listOf(IssueKind.APP_UPDATE), found.issues.map { it.kind })
        assertEquals(StatusDestination.ABOUT, found.issues.single().destination)
        val unfinished = with(AppUpdateStatus.INCOMPLETE)
        assertEquals(StatusLevel.UNKNOWN, row(unfinished, StatusComponent.APP).level)
        assertTrue(unfinished.issues.isEmpty())
        assertEquals(StatusDetail.NO_NEWER_APP, row(with(AppUpdateStatus.NO_NEWER), StatusComponent.APP).detail)
    }
}
