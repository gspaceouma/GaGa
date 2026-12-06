package app.gagachat.core.model

/**
 * The one canonical, shareable form of a GaGa profile link.
 *
 * Keeping this in `core:model` means every feature (QR, wallet, sharing,
 * deep-link routing) produces the identical URL, so a code generated in one
 * place always resolves in another.
 */
object ProfileLink {
    const val WEB_PREFIX = "https://gagachat.app/profile/"

    fun forUser(userId: String): String = "$WEB_PREFIX$userId"
}
