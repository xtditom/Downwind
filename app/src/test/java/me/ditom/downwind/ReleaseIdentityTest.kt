package me.ditom.downwind

import java.io.File
import java.time.LocalDate
import me.ditom.downwind.presentation.AlphaNotice
import me.ditom.downwind.presentation.ReleaseStage
import me.ditom.downwind.presentation.ReleaseVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The release version name (decimal year, hexadecimal month and day), the Alpha notice rule and the build's own values. */
class ReleaseIdentityTest {
    @Test
    fun theApprovedExampleIsWrittenAndReadBack() {
        val date = LocalDate.of(2026, 12, 15)
        assertEquals("26.0c.0f-alpha.1", ReleaseVersion.format(date, ReleaseStage.ALPHA, 1))
        val read = ReleaseVersion.parse("26.0c.0f-alpha.1")!!
        assertEquals(date, read.date)
        assertEquals(ReleaseStage.ALPHA, read.stage)
        assertEquals(1, read.revision)
        assertEquals("26.0c.0f-alpha.1", read.name)
    }

    @Test
    fun monthsAndDaysUseLowercaseHexadecimalAndEveryDayRoundTrips() {
        assertEquals("27.01.01-beta.2", ReleaseVersion.format(LocalDate.of(2027, 1, 1), ReleaseStage.BETA, 2))
        assertEquals("27.0a.1f-rc.10", ReleaseVersion.format(LocalDate.of(2027, 10, 31), ReleaseStage.RC, 10))
        var day = LocalDate.of(2026, 1, 1)
        while (day.year == 2026) {
            val name = ReleaseVersion.format(day, ReleaseStage.STABLE, 3)
            assertEquals(name, day, ReleaseVersion.parse(name)!!.date)
            day = day.plusDays(1)
        }
    }

    @Test
    fun aBuildSuffixIsAllowedAndIgnored() {
        assertEquals(LocalDate.of(2026, 12, 15), ReleaseVersion.parse("26.0c.0f-alpha.1-internal")!!.date)
    }

    @Test
    fun namesOutsideTheFormOrWithImpossibleDatesAreRejected() {
        listOf(
            null, "", "1.0", "26.12.15-alpha.1", "26.0C.0F-alpha.1", "26.0c.0f-gamma.1", "26.0c.0f-alpha.0",
            "26.0c.0f-alpha", "26.0d.01-alpha.1", "26.02.1d-alpha.1", "26.0c.20-alpha.1", "v26.0c.0f-alpha.1",
        ).forEach { assertNull(it, ReleaseVersion.parse(it)) }
    }

    @Test
    fun theNoticeIsDueOnceAndNotAgainForTheSameWording() {
        assertTrue(AlphaNotice.due(0))
        assertFalse(AlphaNotice.due(AlphaNotice.CURRENT))
        assertFalse(AlphaNotice.due(AlphaNotice.CURRENT + 1))
    }

    @Test
    fun theBuildsOwnVersionIsInTheFormAndTheCodeIsAPlainIncreasingInteger() {
        val properties = listOf("../gradle.properties", "gradle.properties").map(::File).first { it.isFile }.readLines()
            .filter { '=' in it && !it.trimStart().startsWith("#") }.associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
        val name = properties.getValue("downwindVersionName")
        val code = properties.getValue("downwindVersionCode").toInt()
        assertTrue("The version name is not in the approved form: $name", ReleaseVersion.parse(name) != null)
        // The owner's earlier internal builds had code 1; a public build must be above every earlier one.
        assertTrue(code >= 2)
    }
}
