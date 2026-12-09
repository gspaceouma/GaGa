package app.gagachat.core.model

/**
 * Limits and normalisation for a *private contact remark* — the owner-scoped
 * alias / mobile / tags / note that one account attaches to another user
 * (`contact_remarks` table). Nothing here is visible to the contact.
 *
 * These rules live in `:core:model` rather than inside the contacts feature
 * because the same values have to be produced in two places that must agree:
 *
 *  1. the payload sent to the `saveContactRemark` RPC, and
 *  2. the optimistic copy written into `ContactsUiState.remarks` so the list
 *     re-renders without waiting for a refetch.
 *
 * When those two drifted apart the UI briefly showed an untruncated alias that
 * the server had already rejected. Keeping one implementation removes that
 * class of bug, and makes the limits assertable without an Android runtime.
 */
object ContactRemarkRules {
    /** Longest alias a user may give a contact. */
    const val MAX_ALIAS = 64

    /** Longest mobile number string kept for a contact. */
    const val MAX_MOBILE = 40

    /** Longest single tag. */
    const val MAX_TAG = 32

    /** Most tags kept for one contact. */
    const val MAX_TAGS = 16

    /** Longest free-text note. */
    const val MAX_REMARK = 1200

    /** Trims and caps an alias. Blank stays blank — clearing a remark is legal. */
    fun alias(value: String): String = value.trim().take(MAX_ALIAS)

    /** Trims and caps a mobile number. */
    fun mobile(value: String): String = value.trim().take(MAX_MOBILE)

    /**
     * Trims each tag, drops the ones that are empty once trimmed, removes
     * duplicates (keeping first-seen order) and caps the list length.
     */
    fun tags(values: List<String>): List<String> =
        values.map { it.trim().take(MAX_TAG) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_TAGS)

    /** Trims and caps the note body. */
    fun remark(value: String): String = value.trim().take(MAX_REMARK)
}
