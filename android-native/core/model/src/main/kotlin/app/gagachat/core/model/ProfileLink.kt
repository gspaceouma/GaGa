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
     * The Firebase Hosting default domain is canonical. The former custom
     * domain has been removed from the product entirely, so it is no longer
     * recognised when parsing either: it never resolved, so no link carrying it
     * could have worked.
     */
    const val WEB_PREFIX = "https://oumaga-chat-app.web.app/profile/"

    /** Prefixes recognised as a GaGa profile link, canonical first. */
    val RECOGNISED_PREFIXES: List<String> = listOf(
        WEB_PREFIX,
    )

    fun forUser(userId: String): String = "$WEB_PREFIX$userId"
}
