package app.gagachat.core.model

/**
 * The one canonical, shareable form of a GaGa profile link.
 *
 * Keeping this in `core:model` means every feature (QR, wallet, sharing,
 * deep-link routing) produces the identical URL, so a code generated in one
 * place always resolves in another.
 */
object ProfileLink {
    /**
     * Canonical public host for shareable links.
     *
     * `gagachat.app` is currently suspended (registrar contact verification), so
     * the Firebase Hosting default domain — which serves the same site tree — is
     * canonical. The legacy prefix is still recognised when parsing so links
     * shared before the switch keep resolving.
     */
    const val WEB_PREFIX = "https://oumaga-chat-app.web.app/profile/"

    /** Prefixes recognised as a GaGa profile link, canonical first. */
    val RECOGNISED_PREFIXES: List<String> = listOf(
        WEB_PREFIX,
        "https://gagachat.app/profile/",
        "https://www.gagachat.app/profile/",
    )

    fun forUser(userId: String): String = "$WEB_PREFIX$userId"
}
