package app.gagachat.feature.chat.presentation.components

/**
 * What a media renderer should do with a stored reference.
 *
 * Kept as a pure decision so it can be unit-tested without a Compose runtime,
 * and so the composables in `SignedMedia.kt` can call `remember` unconditionally
 * and then simply branch on the result.
 */
internal enum class MediaUrlAction {
    /** Render the reference as-is: a local path, `content://` URI or public URL. */
    PASS_THROUGH,

    /** Exchange the reference for a short-lived signed URL before rendering. */
    SIGN,

    /** Render a placeholder and do not touch the network. */
    WITHHOLD,
}

/**
 * True for references that are already fetchable without a signed URL.
 *
 * `content://` and `file://` are local providers, an absolute path is a cache
 * copy, and anything that is not an `http(s)` URL is assumed to be local.
 */
internal fun isLocalMediaReference(value: String): Boolean =
    value.startsWith("content://") ||
        value.startsWith("file://") ||
        value.startsWith("/") ||
        !value.startsWith("http")

/**
 * Decides how to render [url].
 *
 * Order matters and encodes the product rules:
 *
 *  1. A blank reference has nothing to render.
 *  2. Local references always pass through — they cost no network, so the
 *     "auto-download" policy must not hide the sender's own optimistic bubble.
 *  3. With auto-download disabled nothing remote is fetched, because minting a
 *     signed URL *is* the network step that would leak the request.
 *  4. A private-bucket URL needs signing; a public URL is already fetchable.
 *
 * @param isPrivateStorageUrl predicate supplied by [app.gagachat.core.network.storage.MediaUrlResolver].
 */
internal fun mediaUrlAction(
    url: String?,
    autoDownload: Boolean,
    isPrivateStorageUrl: (String) -> Boolean,
): MediaUrlAction = when {
    url.isNullOrBlank() -> MediaUrlAction.WITHHOLD
    isLocalMediaReference(url) -> MediaUrlAction.PASS_THROUGH
    !autoDownload -> MediaUrlAction.WITHHOLD
    isPrivateStorageUrl(url) -> MediaUrlAction.SIGN
    else -> MediaUrlAction.PASS_THROUGH
}
