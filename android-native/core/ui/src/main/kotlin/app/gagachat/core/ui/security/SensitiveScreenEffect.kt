package app.gagachat.core.ui.security

import android.app.Activity
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

/**
 * Blocks screenshots and screen recording while the calling screen is composed
 * (FLAG_SECURE), then restores the previous window flags on dispose.
 *
 * App Lock protects the app when it is *not* in the foreground. FLAG_SECURE
 * covers the other half of the threat: a screenshot, a screen recorder, or a
 * malicious accessibility overlay capturing secrets while the user is looking at
 * them. It is applied per-screen rather than app-wide because a global flag
 * would also break legitimate screenshot sharing of ordinary chats.
 *
 * Use it on surfaces that display credentials or one-time secrets: QR identity
 * codes, backup/recovery codes, and wallet card details.
 */
@Composable
fun SensitiveScreenEffect() {
    val context = LocalContext.current
    DisposableEffect(context) {
        val window = (context as? Activity)?.window
        if (window == null) return@DisposableEffect onDispose { }
        val previous = window.attributes.flags
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            // Never clear a flag the account-wide setting owns: the screen only
            // borrowed FLAG_SECURE for its own lifetime.
            if (previous and WindowManager.LayoutParams.FLAG_SECURE == 0 &&
                !ScreenshotProtection.enabled
            ) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
}

/**
 * Suppresses the Android Recents (task switcher) thumbnail for the whole task.
 *
 * `Activity.setRecentsScreenshotEnabled(false)` exists from API 33. On older
 * releases the platform gives no supported way to hide the thumbnail without
 * FLAG_SECURE, so we deliberately do nothing there rather than apply a flag that
 * would break screenshots everywhere. The Settings UI states this limitation
 * instead of implying protection that does not exist.
 */
fun Activity.applyRecentsProtection(hidePreview: Boolean) {
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        setRecentsScreenshotEnabled(!hidePreview)
    }
}

/**
 * Account-wide screenshot/recording protection.
 *
 * This is the opt-in, always-on counterpart to [SensitiveScreenEffect]: when the
 * user turns on "Block screenshots" in Privacy settings, every screen of the app
 * carries FLAG_SECURE instead of only the secret-bearing ones. It is applied
 * from the Activity so it also survives navigation and keeps the Recents
 * thumbnail blank on releases that ignore `setRecentsScreenshotEnabled`.
 *
 * Turning the setting back off clears the flag, which is why the flag is
 * cleared unconditionally rather than restored from a snapshot: the Activity
 * owns the baseline, and a screen-level effect that ran earlier may have left
 * the flag set.
 */
fun Activity.applyScreenshotProtection(enabled: Boolean) {
    ScreenshotProtection.set(enabled)
    if (enabled) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    } else {
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}

/**
 * Process-wide record of the account-wide screenshot setting.
 *
 * [SensitiveScreenEffect] needs to know whether FLAG_SECURE is owned by the
 * account setting before it restores a snapshot taken before that setting was
 * switched on; without this the two could clear each other's flag.
 */
object ScreenshotProtection {
    @Volatile
    var enabled: Boolean = false
        private set

    fun set(value: Boolean) {
        enabled = value
    }
}
