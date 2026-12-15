package me.ditom.downwind

import java.io.File
import java.util.Locale
import java.util.UnknownFormatConversionException
import javax.xml.parsers.DocumentBuilderFactory
import me.ditom.downwind.presentation.Tip
import me.ditom.downwind.presentation.filledText
import me.ditom.downwind.presentation.tipAt
import me.ditom.downwind.presentation.tipsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Two crashes found on December 13, 2026. The screens are in the release source set, which these tests do not compile,
 * so they exercise the rules the screens call and read the screens' text and calls from disk.
 */
class CrashRegressionTest {
    private val release = File("src/release")

    private val strings: Map<String, String> by lazy {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(release, "res/values/strings.xml")).getElementsByTagName("string")
        (0 until nodes.length).map { nodes.item(it) as Element }.associate {
            it.getAttribute("name") to it.textContent.replace("\\'", "'").replace("\\\"", "\"")
        }
    }

    private fun filled(name: String, vararg args: Any) = filledText(strings.getValue(name), Locale.US, args)

    /** Opening Appearance in Advanced or Full threw on "15% or 30%, up to". */
    @Test
    fun textWithNothingToFillInIsShownAsWritten() {
        val hint = strings.getValue("settings_text_size_hint")
        assertTrue("15% or 30%," in hint)
        assertThrows(UnknownFormatConversionException::class.java) { String.format(Locale.US, hint) }
        assertEquals(hint, filled("settings_text_size_hint"))
        assertEquals("100%", filledText("100%", Locale.US, emptyArray()))
    }

    @Test
    fun placeholdersAreStillFilled() {
        for (name in listOf("settings_accent_dynamic_note", "settings_accent_dynamic_note_simple")) {
            val shown = filled(name, "Lime")
            assertTrue(shown, "Lime" in shown && '%' !in shown)
        }
        assertEquals("42%", filled("card_percent", 42))
        assertEquals("2 of 3 at 50%", filledText("%1\$d of %2\$d at 50%%", Locale.US, arrayOf(2, 3)))
    }

    /** A sentence with a bare percent sign may only be read by a call that fills nothing into it. */
    @Test
    fun aBarePercentSignIsNeverFormatted() {
        val specifier = Regex("""%%|%(\d+\$)?[-#+0,(]*\d*(\.\d+)?[sdfxX]""")
        val bare = strings.filterValues { '%' in specifier.replace(it, "") }.keys
        val lines = File(release, "kotlin").walk().filter { it.extension == "kt" }.flatMap { it.readLines() }.toList()
        val unfilled = Regex("""profileText\((\s*R\.string\.\w+\s*,?){1,3}\)|stringResource\(R\.string\.\w+\)""")
        for (name in bare) {
            val uses = lines.filter { Regex("""R\.string\.$name\b""").containsMatchIn(it) }
            assertTrue("$name is not used where this test can see it", uses.isNotEmpty())
            for (line in uses) {
                assertTrue("$name may be formatted here: ${line.trim()}", unfilled.findAll(line).any { name in it.value })
            }
        }
    }

    /** The Home tip kept position 9 of a longer list and read it from a list of 9. */
    @Test
    fun aTipPositionFromAnyListIsValidInAnyOther() {
        // The list lengths of the build that crashed (9, 10, 11), today's, and the extremes.
        val lists = listOf(1, 5, 9, 10, 11).map(Tip.entries::take) + ExperienceProfile.entries.map(::tipsFor)
        for (tips in lists) {
            for (index in -1..3 * Tip.entries.size) assertTrue(tipAt(tips, index) in tips)
        }
        val nine = Tip.entries.take(9)
        assertEquals(nine[0], tipAt(nine, 9))
        assertEquals(nine[1], tipAt(nine, 10))
    }

    @Test
    fun rotatingThroughRepeatedProfileChangesStaysInRange() {
        var index = 0
        repeat(600) { step ->
            val tips = tipsFor(ExperienceProfile.entries[step * 7 % 3])
            val shown = tipAt(tips, index)
            assertTrue(shown in tips)
            // Every few steps the profile changes without the tip having moved.
            if (step % 4 != 0) index = (index + 1).mod(tips.size)
        }
    }
}
