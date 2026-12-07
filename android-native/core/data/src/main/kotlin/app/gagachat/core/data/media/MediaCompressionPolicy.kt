package app.gagachat.core.data.media

/**
 * How aggressively a picked photo is re-encoded before it enters the upload
 * queue.
 *
 * This used to be an ad-hoc rule inside `ChatViewModel.compressLargeImage`
 * (a private presentation-layer function that only the single-image path
 * called), which meant the album path, the camera path and any future media
 * entry point could silently disagree about quality. The policy now lives in
 * the data layer, next to the upload pipeline that actually consumes it, so
 * every entry point resolves the *same* enum instead of re-implementing the
 * threshold.
 *
 * [skipBelowBytes] is the size under which a photo is passed through untouched:
 * re-encoding a 300 KB photo costs CPU and battery and can even make it larger,
 * so small photos are always uploaded as-is.
 */
enum class MediaCompressionPolicy(
    /** Longest edge in pixels after scaling. Ignored when [compresses] is false. */
    val maxLongEdgePx: Int,
    /** JPEG quality used when the photo is re-encoded (1..100). */
    val jpegQuality: Int,
    /** Photos at or below this many bytes are never re-encoded. */
    val skipBelowBytes: Long,
) {
    /** Upload the file exactly as picked. The user explicitly asked for it. */
    ORIGINAL(maxLongEdgePx = 0, jpegQuality = 100, skipBelowBytes = Long.MAX_VALUE),

    /**
     * The default. Matches the behaviour that shipped before this refactor
     * (2048 px longest edge, JPEG q88) so existing sends look identical.
     */
    HIGH(maxLongEdgePx = 2048, jpegQuality = 88, skipBelowBytes = 4L * 1024 * 1024),

    /**
     * For constrained networks: still sharp on a phone screen, roughly half the
     * bytes of [HIGH]. Chosen automatically when the user has asked the app to
     * conserve mobile data.
     */
    BALANCED(maxLongEdgePx = 1600, jpegQuality = 80, skipBelowBytes = 1L * 1024 * 1024),
    ;

    /** True when this policy actually re-encodes anything. */
    val compresses: Boolean get() = this != ORIGINAL
}
