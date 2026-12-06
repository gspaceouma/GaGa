package app.gagachat.core.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.notificationPromptDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "gaga_notification_prompt",
)

/**
 * Persists whether GaGa has already asked for the Android 13+ notification
 * permission (Master Spec \u00a78 \u2014 notifications).
 *
 * The OS only shows the permission dialog once or twice before treating a
 * denial as permanent, so the app must remember that it has already asked. This
 * flag is **install-wide** (not per account): the permission belongs to the app
 * on the device, not to a signed-in user, so a returning user who signs into a
 * second account must not be re-prompted.
 *
 * Kept in a dedicated, non-sensitive DataStore so it survives process death and
 * can be read without blocking the first frame.
 */
@Singleton
class NotificationPromptPreferences @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val promptShownKey = booleanPreferencesKey("notification_prompt_shown")

    /** Emits whether the first-launch notification prompt has already been shown. */
    val promptShown: Flow<Boolean> = context.notificationPromptDataStore.data.map { prefs ->
        prefs[promptShownKey] ?: false
    }

    /** Records that the prompt has been shown so it never reappears on launch. */
    suspend fun markPromptShown() {
        context.notificationPromptDataStore.edit { prefs -> prefs[promptShownKey] = true }
    }

    /** Forgets the prompt state (used by a full "reset onboarding" debug action). */
    suspend fun clear() {
        context.notificationPromptDataStore.edit { prefs -> prefs.remove(promptShownKey) }
    }
}
