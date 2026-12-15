package me.ditom.downwind.ui

/**
 * Where the project's authoritative documents live. A null link means the document does not exist yet, and the page
 * then says so instead of pointing nowhere. Only the repository exists today; a published privacy policy, a license
 * notice page or a project site are set here when they do.
 */
internal object DocumentLinks {
    const val REPOSITORY = "https://github.com/xtditom/Downwind"
    /** The Privacy Policy in the repository (`PRIVACY.md`); it exists from the first public Alpha. */
    val privacyPolicy: String? = "$REPOSITORY/blob/main/PRIVACY.md"
    val licenses: String? = null
}
