package me.ditom.downwind.ui

import me.ditom.downwind.appupdate.REPOSITORY as PROJECT_REPOSITORY

/**
 * Where the project's authoritative documents live. A null link means the document does not exist yet, and the page
 * then offers no link instead of pointing nowhere. A license notice page or a project site are set here when they exist.
 */
internal object DocumentLinks {
    const val REPOSITORY = PROJECT_REPOSITORY
    /** The Privacy Policy in the repository (`PRIVACY.md`); it exists from the first public Alpha. */
    const val PRIVACY_POLICY = "$REPOSITORY/blob/main/PRIVACY.md"
    const val RELEASES = "$REPOSITORY/releases"
    val licenses: String? = null
}
