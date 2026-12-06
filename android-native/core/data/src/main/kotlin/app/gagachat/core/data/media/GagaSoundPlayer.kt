package app.gagachat.core.data.media

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.AudioManager
import android.app.NotificationManager
import android.os.SystemClock
import app.gagachat.core.data.preferences.SettingsPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Plays the short in-app message tone while GaGa is foregrounded (Master Spec
 * §C — message sounds).
 *
 * This is intentionally separate from the FCM notification sound: when the app
 * is open there is no notification, so the tone must be played by the app itself.
 * The user's "Message sounds" preference is honoured on every call, and the tone
 * is played on the notification audio stream so it respects the device's silent /
 * vibrate / DND state.
 *
 * The tone is GaGa's own bundled chime (`res/raw/gaga_message.ogg`) rather than
 * the device's generic system notification sound, so the brand is recognisable
 * and consistent across every phone. If the resource is somehow missing the
 * player degrades gracefully to the system notification tone instead of
 * throwing or playing nothing.
 */
@Singleton
class GagaSoundPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsPreferences: SettingsPreferences,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var current: MediaPlayer? = null
    private var currentRingtone: Ringtone? = null
    private var lastToneAt = 0L

    fun playMessageSound() = playTone(forcePreview = false)

    /** User-initiated settings preview. Never bypasses Android Silent / DND. */
    fun previewMessageSound() = playTone(forcePreview = true)

    private fun playTone(forcePreview: Boolean) {
        scope.launch {
            if (!forcePreview && !settingsPreferences.messageSoundsEnabled.first()) return@launch
            runCatching {
                val audio = context.getSystemService(AudioManager::class.java) ?: return@runCatching
                val notifications = context.getSystemService(NotificationManager::class.java)
                if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL ||
                    (notifications != null && notifications.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL)) return@runCatching
                val now = SystemClock.elapsedRealtime()
                if (lastToneAt != 0L && now - lastToneAt < 800L) return@runCatching
                lastToneAt = now
                stopCurrent()
                if (!playBundledChime()) playSystemFallback()
            }
        }
    }

    /** Returns true when GaGa's own chime started playing. */
    private fun playBundledChime(): Boolean {
        val resId = context.resources.getIdentifier("gaga_message", "raw", context.packageName)
        if (resId == 0) return false
        return runCatching {
            val player = MediaPlayer()
            context.resources.openRawResourceFd(resId).use { afd ->
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            player.setOnCompletionListener { it.release() }
            player.setOnErrorListener { mp, _, _ -> mp.release(); true }
            player.prepare()
            player.start()
            current = player
            true
        }.getOrDefault(false)
    }

    private fun playSystemFallback() {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val ringtone = RingtoneManager.getRingtone(context, uri) ?: return@runCatching
            ringtone.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            currentRingtone = ringtone
            ringtone.play()
        }
    }

    private fun stopCurrent() {
        current?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
        current = null
        currentRingtone?.let { runCatching { it.stop() } }
        currentRingtone = null
    }
}
