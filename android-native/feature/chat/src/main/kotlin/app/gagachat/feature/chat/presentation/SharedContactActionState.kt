package app.gagachat.feature.chat.presentation

data class SharedContactActionState(
    val accountId: String? = null,
    val isBusy: Boolean = false,
    val isFriend: Boolean = false,
    val requestSent: Boolean = false,
    val message: String? = null,
)
