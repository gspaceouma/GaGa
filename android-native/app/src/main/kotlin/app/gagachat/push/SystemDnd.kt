package app.gagachat.push

import android.app.NotificationManager
import android.content.Context
import android.os.Build

/**
 * Reads Android's own Do Not Disturb state.
 *
 * GaGa's quiet hours are an app-level schedule; the platform's DND is a
 * device-level one. Both must be respected, and the app must never try to
 * override the platform: a phone in "Total silence" stays silent even if the
 * user allowed GaGa's calls to ring.
 *
 * `currentInterruptionFilter` is used rather than `NotificationManager.isNotificationPolicyAccessGranted`
 * because the latter only tells us whether we *could* read the policy. The
 * filter value is available without special access and is exactly the "is DND
 * on right now" answer we need.
 */
object SystemDnd {

    fun isActive(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    }
}
