package app.gagachat.core.model

object GroupDraftRules {
    const val MAX_NAME = 64
    const val MAX_DESCRIPTION = 500
    const val MAX_INVITEES = 99
    fun error(name: String, description: String, invitees: Int): String? = when {
        name.isBlank() -> "Enter a group name"
        name.trim().length > MAX_NAME -> "Group names can have up to $MAX_NAME characters"
        description.length > MAX_DESCRIPTION -> "Descriptions can have up to $MAX_DESCRIPTION characters"
        invitees !in 0..MAX_INVITEES -> "Choose up to $MAX_INVITEES people"
        else -> null
    }
}
