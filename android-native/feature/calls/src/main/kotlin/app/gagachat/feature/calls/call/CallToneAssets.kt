package app.gagachat.feature.calls.call

import android.content.ContentResolver
import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import app.gagachat.core.data.preferences.CallToneStyle
import app.gagachat.feature.calls.R

/**
 * Single source of truth for the audible call tones.
 *
 * Both the in-app [CallSoundPlayer] and the background-call notification
 * channels resolve their sound through here, so a call rings with exactly the
 * same tone whether GaGa is open, backgrounded, or the screen is locked.
 *
 * Assets:
 *  - `gaga_ringtone_gta.ogg`   — 30.8 s San Andreas-inspired theme (loop-safe)
 *  - `gaga_ringback_gta.ogg`   — 9.2 s excerpt with a trailing gap (loop-safe)
 *  - `gaga_ringtone_classic.wav` / `gaga_ringback_classic.wav` — original GaGa
 */
object CallToneAssets {

    /** Raw resource for the incoming ringtone, or `null` when the device tone is used. */
    fun ringtoneRes(style: CallToneStyle): Int? = when (style) {
        CallToneStyle.GTA -> R.raw.gaga_ringtone_gta
        CallToneStyle.CLASSIC -> R.raw.gaga_ringtone_classic
        CallToneStyle.SYSTEM -> null
    }

    /**
     * Raw resource for the outgoing ringback. Android exposes no system
     * "ringback" tone, so [CallToneStyle.SYSTEM] falls back to the classic
     * GaGa ringback rather than playing silence.
     */
    fun ringbackRes(style: CallToneStyle): Int = when (style) {
        CallToneStyle.GTA -> R.raw.gaga_ringback_gta
        CallToneStyle.CLASSIC, CallToneStyle.SYSTEM -> R.raw.gaga_ringback_classic
    }

    /** `android.resource://` URI for a raw resource owned by this app. */
    fun resourceUri(context: Context, resId: Int): Uri =
        Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/$resId")

    /**
     * URI suitable for a notification channel's `setSound`. Notification
     * channels must reference a URI the system can open; a bundled
     * `android.resource://` URI is readable by SystemUI for this package.
     */
    fun incomingSoundUri(context: Context, style: CallToneStyle): Uri =
        ringtoneRes(style)?.let { resourceUri(context, it) }
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
}
