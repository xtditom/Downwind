package me.ditom.downwind.presentation

/**
 * The one-time Alpha acknowledgement. The app stores the number of the wording the person last accepted. The notice is
 * shown while that number is below [CURRENT], so it appears once, never again for the same wording, and only comes back
 * if the project raises [CURRENT] on purpose because the Alpha terms changed in a way that matters.
 */
internal object AlphaNotice {
    const val CURRENT = 1

    fun due(accepted: Int): Boolean = accepted < CURRENT
}
