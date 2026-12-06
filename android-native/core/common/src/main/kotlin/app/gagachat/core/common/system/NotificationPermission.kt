package app.gagachat.core.common.system

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * Helper for the Android 13+ `POST_NOTIFICATIONS` runtime permission (Master
 * Spec \u00a78 \u2014 notifications).
 *
 * GaGa's whole value proposition depends on reaching the user when the app is
 * not open \u2014 a new message, an incoming call, a security alert. From Android 13
 * (API 33) the platform will silently drop every notification unless the user
 * has explicitly granted `POST_NOTIFICATIONS`. The permission is *not* granted
 * automatically at install time, so the app has to ask.
 *
 * This object centralises the three questions the UI needs to answer:
 *  - does this device even require the permission? ([isRequired])
 *  - is it granted right now? ([isGranted])
 *  - if it was denied, can we still show the system dialog, or has the user
 *    permanently dismissed it (in which case only Settings can help)? ([canAskAgain])
 *
 * It also knows how to deep-link to the app's own notification settings page,
 * which is the only recovery path after a permanent denial.
 */
object NotificationPermission {

    /** The permission only exists from Android 13 (API 33) onwards. */
    fun isRequired(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /**
     * True when the app may post notifications. On Android 12 and below there is
     * no runtime permission, so this is always `true` (the user can still mute
     * the app from Settings, which [areNotificationsEnabled] reports).
     */
    fun isGranted(context: Context): Boolean {
        if (!isRequired()) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * True when the platform will still show the permission dialog. Returns
     * `false` after the user has denied twice ("Don't allow" pressed twice), at
     * which point the request is a no-op and the UI must send them to Settings.
     *
     * Note: `shouldShowRequestPermissionRationale` also returns `false` *before*
     * the very first request, so callers must only trust this after they know a
     * prompt has already been shown (see `NotificationPromptPreferences`).
     */
    fun canAskAgain(context: Context): Boolean {
        if (!isRequired()) return false
        val activity = context.findActivity() ?: return true
        return ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.POST_NOTIFICATIONS,
        )
    }

    /**
     * True when notifications are enabled at the OS level. This is broader than
     * [isGranted]: on Android 12 and below it reflects the master toggle in
     * Settings, and on 13+ it also returns false when the user has muted the app.
     */
    fun areNotificationsEnabled(context: Context): Boolean =
        androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()

    /**
     * Opens the system notification settings for this app so the user can turn
     * notifications back on after a permanent denial. Falls back to the app's
     * detail page, then to the global settings list, on OEMs that do not expose
     * the per-app notification screen.
     */
    fun openSettings(context: Context) {
        val appNotificationSettings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val globalSettings = Intent(Settings.ACTION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(appNotificationSettings) }
            .onFailure { runCatching { context.startActivity(appDetails) } }
            .onFailure { runCatching { context.startActivity(globalSettings) } }
    }

    /** Unwraps the hosting [Activity] from a Compose [Context]. */
    private fun Context.findActivity(): Activity? {
        var current: Context? = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }
}
