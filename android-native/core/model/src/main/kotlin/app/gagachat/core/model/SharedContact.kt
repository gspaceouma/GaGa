package app.gagachat.core.model

private val accountIdPattern = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

/** Contact payloads are untrusted; only canonical account IDs may open profiles. */
val Message.sharedContactAccountId: String?
    get() = contactUserId?.takeIf { type == MessageType.CONTACT && !isDeleted && accountIdPattern.matches(it) }?.lowercase()
