package me.ditom.downwind.presentation

import java.time.DateTimeException
import java.time.LocalDate

/** The stages of a release, in the order a version moves through them. */
internal enum class ReleaseStage(val label: String) {
    ALPHA("alpha"),
    BETA("beta"),
    RC("rc"),
    STABLE("stable");

    companion object {
        fun parse(label: String): ReleaseStage? = entries.firstOrNull { it.label == label }
    }
}

/**
 * A version name of the form `YY.MM.DD-stage.revision` (for example `26.0c.0f-alpha.1`): the year in decimal, the month
 * and the day as two lowercase hexadecimal digits, then the stage and a decimal revision that starts at 1 for each date
 * and stage. A suffix such as `-internal` after the revision is allowed and ignored.
 *
 * The name is for people. Android compares the version code and nothing else, so nothing here orders versions: never
 * sort or compare releases by name. The year is read as 2000 plus `YY`.
 */
internal data class ReleaseVersion(
    val date: LocalDate,
    val stage: ReleaseStage,
    val revision: Int,
) {
    /** The name this version was written as. */
    val name: String get() = format(date, stage, revision)

    companion object {
        private val pattern = Regex("""^(\d{2})\.([0-9a-f]{2})\.([0-9a-f]{2})-(alpha|beta|rc|stable)\.(\d+)(-[A-Za-z0-9.]+)?$""")

        /** Writes the name for a date, a stage and a revision. */
        fun format(date: LocalDate, stage: ReleaseStage, revision: Int): String {
            require(date.year in 2000..2099) { "The year must be 2000 to 2099." }
            require(revision >= 1) { "A revision starts at 1." }
            return "%02d.%02x.%02x-%s.%d".format(date.year - 2000, date.monthValue, date.dayOfMonth, stage.label, revision)
        }

        /** Reads a name; null for anything that is not in the form (a date that does not exist counts). */
        fun parse(name: String?): ReleaseVersion? {
            val match = pattern.matchEntire(name ?: return null) ?: return null
            val (year, month, day, stage, revision) = match.destructured
            val parsedRevision = revision.toIntOrNull()?.takeIf { it >= 1 } ?: return null
            val date = try {
                LocalDate.of(2000 + year.toInt(), month.toInt(16), day.toInt(16))
            } catch (_: DateTimeException) {
                return null
            }
            return ReleaseVersion(date, ReleaseStage.parse(stage) ?: return null, parsedRevision)
        }
    }
}
