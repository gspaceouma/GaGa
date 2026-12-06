package app.gagachat.feature.calls.call

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import app.gagachat.feature.calls.R
import io.livekit.android.room.track.screencapture.ScreenCaptureParams

/**
 * Builds the [ScreenCaptureParams] LiveKit needs to publish the screen.
 *
 * LiveKit runs screen capture inside its own `mediaProjection` foreground
 * service, so it requires a notification to display for the whole time the
 * screen is being shared. Android also insists that a `MediaProjection`
 * session be tied to a foreground service, which is exactly what the SDK does
 * with this notification.
 */
object ScreenShareController {

    const val CHANNEL_ID = "gaga_screen_share"
    const val NOTIFICATION_ID = 74_213

    /** Creates the low-importance, silent channel the share notification uses. */
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Screen sharing",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shown while you are sharing your screen on a GaGa call"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Wraps the `MediaProjection` consent [resultData] into LiveKit's params.
     * [onStop] fires when the system or the SDK ends the share, so the UI can
     * drop back to the camera view.
     */
    fun buildParams(
        context: Context,
        resultData: Intent,
        onStop: () -> Unit,
    ): ScreenCaptureParams {
        ensureChannel(context)
        return ScreenCaptureParams(
            mediaProjectionPermissionResultData = resultData,
            notificationId = NOTIFICATION_ID,
            notification = buildNotification(context),
            onStop = onStop,
        )
    }

    private fun buildNotification(context: Context): Notification {
        // Reference the drawable directly rather than by name. The resource lives
        // in this module, so a static R reference lets resource shrinking see it;
        // a getIdentifier("ic_call_status", ...) lookup is invisible to the
        // shrinker and would silently degrade to the generic system icon in
        // release builds.
        val smallIcon = R.drawable.ic_call_status
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(smallIcon)
            .setContentTitle("Sharing your screen")
            .setContentText("Your screen is visible to everyone in this call")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }
}
