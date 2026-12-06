package app.gagachat.core.model

/**
 * Rejects inbound FCM events for another account on a shared Android device.
 *
 * A former signed-in user can still have a stale FCM token registered until
 * the server detects it is unregistered or the app removes that device row.
 * Never show the push for the wrong currently active account.
 *
 * All recipient claims present in the payload must agree; checking only the
 * first key lets conflicting old/new payload fields bypass the boundary.
 */
object PushRecipientPolicy {
    private val recipientKeys = listOf(
        "recipient_user_id",
        "user_id",
        "recipient_id",
        "callee_id",
    )

    // Only a registry-validated app update is genuinely account-neutral.
    // All personal events, including security alerts and future event types,
    // must carry an explicit recipient identity before they can be displayed.
    // This prevents stale FCM tokens from showing another account's data.
    private const val ACCOUNT_NEUTRAL_TYPE = "app_update"

    fun canDisplay(activeUserId: String?, data: Map<String, String>): Boolean {
        val owner = activeUserId?.takeIf { it.isNotBlank() } ?: return false
        val recipientValues = recipientKeys.mapNotNull { key ->
            data[key]?.trim()?.takeIf(String::isNotBlank)
        }
        if (recipientValues.any { it != owner }) return false
        return recipientValues.isNotEmpty() || data["type"] == ACCOUNT_NEUTRAL_TYPE
    }
}
