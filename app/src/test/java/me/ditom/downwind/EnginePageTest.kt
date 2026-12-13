package me.ditom.downwind

import me.ditom.downwind.presentation.CheckOutcome
import me.ditom.downwind.presentation.EngineKind
import me.ditom.downwind.presentation.Notices
import me.ditom.downwind.presentation.RecoveryState
import me.ditom.downwind.presentation.UpdateCheckRecord
import me.ditom.downwind.presentation.UpdateState
import me.ditom.downwind.presentation.engineActions
import me.ditom.downwind.presentation.engineSnapshot
import me.ditom.downwind.presentation.recoveryState
import me.ditom.downwind.presentation.showsCheckDetails
import me.ditom.downwind.presentation.showsRecoveryPanel
import me.ditom.downwind.presentation.showsSafeguards
import me.ditom.downwind.presentation.showsVersionRail
import me.ditom.downwind.presentation.updateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Download Engine page's states and rules, decided from plain values; no file, device or network is involved. */
class EnginePageTest {
    private val found = UpdateCheckRecord(1_000, CheckOutcome.NEWER_AVAILABLE, "2026.12.06")
    private val none = UpdateCheckRecord(1_000, CheckOutcome.NO_NEWER, null)
    private val failed = UpdateCheckRecord(1_000, CheckOutcome.FAILED, null)

    @Test
    fun snapshotShowsABundledEngineOnceAndAnUpdateWithItsFallback() {
        assertEquals(EngineKind.READING, engineSnapshot(null, true, "2026.11.23").kind)
        assertNull(engineSnapshot(null, true, "2026.11.23").version)
        val bundled = engineSnapshot("2026.11.23", true, "2026.11.23")
        assertEquals(EngineKind.BUNDLED, bundled.kind)
        assertNull(bundled.fallbackVersion)
        val updated = engineSnapshot("2026.12.06", false, "2026.11.23")
        assertEquals(EngineKind.UPDATED, updated.kind)
        assertEquals("2026.11.23", updated.fallbackVersion)
        // The same version twice is never shown as two stops.
        assertNull(engineSnapshot("2026.11.23", false, "2026.11.23").fallbackVersion)
    }

    @Test
    fun updateStateNeverCallsAnUnknownOrOldResultUpToDate() {
        assertEquals(UpdateState.NOT_CHECKED, updateState(false, null, "2026.11.23", null))
        assertEquals(UpdateState.CHECKING, updateState(true, none, "2026.11.23", null))
        assertEquals(UpdateState.NO_NEWER, updateState(false, none, "2026.11.23", null))
        assertEquals(UpdateState.FAILED, updateState(false, failed, "2026.11.23", null))
        assertEquals(UpdateState.AVAILABLE, updateState(false, found, "2026.11.23", "2026.12.06"))
        // A found version that this session cannot install is reported as found earlier, not as installable.
        assertEquals(UpdateState.FOUND_EARLIER, updateState(false, found, "2026.11.23", null))
        // A record about a version that is no longer newer says nothing now.
        assertEquals(UpdateState.NOT_CHECKED, updateState(false, found, "2026.12.06", null))
        assertEquals(UpdateState.NOT_CHECKED, updateState(false, found.copy(version = null), "2026.11.23", null))
    }

    @Test
    fun actionsKeepTheirSafeguards() {
        // Idle, bundled engine, nothing found: only Check.
        engineActions(busy = false, downloading = false, installedBundled = true, installable = null).let {
            assertTrue(it.canCheck); assertFalse(it.showInstall); assertFalse(it.showRecovery); assertFalse(it.showBusyHint)
        }
        // An installed update in use offers recovery; a found version offers Install.
        engineActions(false, false, installedBundled = false, installable = "2026.12.06").let {
            assertTrue(it.showInstall && it.canInstall && it.showRecovery && it.canRecover)
        }
        // A download blocks Install and recovery, not Check, and says why.
        engineActions(false, true, false, "2026.12.06").let {
            assertTrue(it.canCheck); assertFalse(it.canInstall); assertFalse(it.canRecover); assertTrue(it.showBusyHint)
        }
        // Another engine operation blocks everything.
        engineActions(true, false, false, "2026.12.06").let {
            assertFalse(it.canCheck); assertFalse(it.canInstall); assertFalse(it.canRecover)
        }
        // Before the engine is read, recovery is not offered.
        assertFalse(engineActions(false, false, null, null).showRecovery)
    }

    @Test
    fun recoveryStatesFollowTheEngineInUse() {
        assertEquals(RecoveryState.UNKNOWN, recoveryState(null, false, false))
        assertEquals(RecoveryState.NOT_NEEDED, recoveryState(true, false, false))
        assertEquals(RecoveryState.AVAILABLE, recoveryState(false, false, false))
        assertEquals(RecoveryState.WAITING, recoveryState(false, true, false))
        assertEquals(RecoveryState.WAITING, recoveryState(false, false, true))
    }

    @Test
    fun detailGrowsWithTheProfile() {
        assertFalse(showsVersionRail(ExperienceProfile.SIMPLE))
        assertFalse(showsCheckDetails(ExperienceProfile.SIMPLE))
        assertFalse(showsSafeguards(ExperienceProfile.SIMPLE))
        assertTrue(showsVersionRail(ExperienceProfile.ADVANCED) && showsCheckDetails(ExperienceProfile.ADVANCED))
        assertFalse(showsSafeguards(ExperienceProfile.ADVANCED))
        assertTrue(showsVersionRail(ExperienceProfile.FULL) && showsCheckDetails(ExperienceProfile.FULL))
        assertTrue(showsSafeguards(ExperienceProfile.FULL))
    }

    @Test
    fun simpleHidesRecoveryOnlyWhenThereIsNothingToGoBackFrom() {
        for (state in RecoveryState.entries) {
            assertEquals(state.name, state != RecoveryState.NOT_NEEDED, showsRecoveryPanel(ExperienceProfile.SIMPLE, state))
            assertTrue(showsRecoveryPanel(ExperienceProfile.ADVANCED, state))
            assertTrue(showsRecoveryPanel(ExperienceProfile.FULL, state))
        }
    }

    @Test
    fun everyNoticeNamesItsLicenseIdentifier() {
        assertTrue(Notices.bundled.all { it.identifier.isNotBlank() })
    }
}
