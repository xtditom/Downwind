package me.ditom.downwind

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import me.ditom.downwind.storage.SpaceDemand
import me.ditom.downwind.storage.SpaceLedger
import me.ditom.downwind.storage.SpaceReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceLedgerTest {
    private var reading: SpaceReading? = SpaceReading(cacheFree = 1_000, externalFree = 1_000, sameVolume = true)
    private val ledger = SpaceLedger { reading }

    private fun demand(cache: Long, external: Long = cache / 2) = SpaceDemand(cache, external)

    @Test
    fun aSingleJobFitsExactlyAsBefore() {
        assertTrue(ledger.reserve("a", demand(1_000)))
        ledger.release("a")
        assertFalse(ledger.reserve("a", demand(1_001)))
        assertEquals(0, ledger.reservations())
    }

    @Test
    fun theSecondJobSeesWhatTheFirstOneHasPromised() {
        assertTrue(ledger.reserve("a", demand(600)))
        assertFalse(ledger.reserve("b", demand(401)))
        assertTrue(ledger.reserve("b", demand(400)))
        assertFalse(ledger.reserve("c", demand(1)))
    }

    @Test
    fun aRefusedJobReservesNothing() {
        assertTrue(ledger.reserve("a", demand(600)))
        assertFalse(ledger.reserve("b", demand(500)))
        assertEquals(1, ledger.reservations())
        ledger.release("a")
        assertTrue(ledger.reserve("b", demand(500)))
    }

    @Test
    fun askingAgainForTheSameJobReplacesItsReservation() {
        assertTrue(ledger.reserve("a", demand(900)))
        assertTrue(ledger.reserve("a", demand(950)))
        assertEquals(1, ledger.reservations())
        assertFalse(ledger.reserve("b", demand(100)))
    }

    @Test
    fun releaseFreesTheSpaceOnEveryOutcomeAndIgnoresUnknownJobs() {
        assertTrue(ledger.reserve("a", demand(1_000)))
        ledger.release("never-reserved")
        assertFalse(ledger.reserve("b", demand(1)))
        ledger.release("a")
        ledger.release("a")
        assertTrue(ledger.reserve("b", demand(1_000)))
    }

    @Test
    fun oneVolumeIsCheckedAgainstTheStricterOfTheTwoReadings() {
        reading = SpaceReading(cacheFree = 1_000, externalFree = 700, sameVolume = true)
        assertFalse(ledger.reserve("a", demand(800)))
        assertTrue(ledger.reserve("a", demand(700)))
        // The other job's whole demand counts against the same figure.
        assertFalse(ledger.reserve("b", demand(1)))
    }

    @Test
    fun twoVolumesAreEachCheckedOnTheirOwn() {
        reading = SpaceReading(cacheFree = 1_000, externalFree = 300, sameVolume = false)
        assertTrue(ledger.reserve("a", SpaceDemand(cache = 400, external = 200)))
        // The cache has room for this one, the public storage does not.
        assertFalse(ledger.reserve("b", SpaceDemand(cache = 400, external = 101)))
        assertTrue(ledger.reserve("b", SpaceDemand(cache = 400, external = 100)))
        // Neither volume has room for a third.
        assertFalse(ledger.reserve("c", SpaceDemand(cache = 201, external = 1)))
        assertFalse(ledger.reserve("c", SpaceDemand(cache = 1, external = 1)))
    }

    @Test
    fun anUnknownVolumeChecksBothReadings() {
        reading = SpaceReading(cacheFree = 1_000, externalFree = 100, sameVolume = null)
        assertFalse(ledger.reserve("a", SpaceDemand(cache = 500, external = 101)))
        assertTrue(ledger.reserve("a", SpaceDemand(cache = 500, external = 100)))
    }

    @Test
    fun withoutAnAnswerFromAndroidNothingIsAdmitted() {
        reading = null
        assertFalse(ledger.reserve("a", demand(1)))
        assertEquals(0, ledger.reservations())
    }

    @Test
    fun anImpossibleDemandIsRefused() {
        assertFalse(ledger.reserve("a", SpaceDemand(cache = -1, external = 0)))
    }

    @Test
    fun concurrentRequestsForJustEnoughSpaceAdmitExactlyOne() {
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val admitted = AtomicInteger()
        repeat(threads) { index ->
            pool.execute {
                start.await()
                if (ledger.reserve("job-$index", demand(600))) admitted.incrementAndGet()
            }
        }
        start.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        assertEquals(1, admitted.get())
        assertEquals(1, ledger.reservations())
    }
}
