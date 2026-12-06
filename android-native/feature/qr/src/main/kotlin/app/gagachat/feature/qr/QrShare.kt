package app.gagachat.feature.qr

/**
 * Pure helpers for the share/save flows. Kept separate from the Compose screens
 * so the text we hand to other apps and the filename we suggest can be unit
 * tested without an Android runtime.
 */
object QrShare {

    /** Invitation text shared alongside the profile link. */
    fun profileMessage(name: String, link: String): String {
        val who = name.trim().takeIf { it.isNotEmpty() } ?: "me"
        return "Connect with $who on GaGa Chat: $link"
    }

    /**
     * Suggested PNG filename, e.g. `GaGa-QR-omar.png`. Strips anything that is
     * not a letter, digit, dash or underscore so the value is safe on every
     * document provider, and falls back to a stable name.
     */
    fun fileName(handle: String?): String {
        val safe = handle
            ?.trim()
            ?.removePrefix("@")
            ?.replace(Regex("[^A-Za-z0-9_-]"), "")
            ?.take(32)
            ?.takeIf { it.isNotEmpty() }
        return if (safe == null) "GaGa-profile-QR.png" else "GaGa-QR-$safe.png"
    }

    /** Share-sheet title, personalised when we know the account name. */
    fun shareTitle(name: String?): String =
        name?.trim()?.takeIf { it.isNotEmpty() }?.let { "Share $it's GaGa QR" }
            ?: "Share GaGa QR code"
}
