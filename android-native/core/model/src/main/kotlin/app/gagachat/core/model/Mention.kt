package app.gagachat.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One `@name` reference carried by a message.
 *
 * The display name is stored alongside the id because a mention is rendered as
 * plain text in the message body: if the mentioned member later renames
 * themselves, the historical bubble must keep showing what the sender actually
 * typed. The id is what drives notification routing, so it is the field the
 * server trusts.
 */
@Serializable
data class Mention(
    @SerialName("user_id") val userId: String,
    @SerialName("name") val displayName: String,
)

/**
 * The half-typed `@token` sitting immediately before the caret.
 *
 * [start] is the index of the `@`, [end] is the caret. Both are character
 * offsets into the draft, so [applyMention] can splice without re-parsing.
 */
data class MentionQuery(
    val start: Int,
    val end: Int,
    val query: String,
) {
    val length: Int get() = end - start
}

/**
 * Finds the mention token the caret is currently inside, or `null`.
 *
 * A `@` only starts a mention at the beginning of the draft or after
 * whitespace, so `mail@example.com` and `user@host` never open the picker. The
 * token stops at whitespace or a newline.
 */
fun activeMentionQuery(text: String, cursor: Int = text.length): MentionQuery? {
    if (cursor <= 0 || cursor > text.length) return null
    var at = -1
    var i = cursor - 1
    while (i >= 0) {
        val ch = text[i]
        if (ch == '@') {
            at = i
            break
        }
        // Any whitespace between the caret and the nearest '@' means the caret
        // has already left that token.
        if (ch.isWhitespace()) return null
        i--
    }
    if (at < 0) return null
    if (at > 0 && !text[at - 1].isWhitespace()) return null
    val raw = text.substring(at + 1, cursor)
    // A mention token is a name, not free text: cap it so a pasted paragraph
    // cannot be treated as one enormous query.
    if (raw.length > MAX_MENTION_QUERY) return null
    if (raw.any { it.isWhitespace() }) return null
    return MentionQuery(start = at, end = cursor, query = raw)
}

/**
 * Replaces the in-progress token with the chosen mention and returns the new
 * draft plus the caret position after the inserted name.
 *
 * A trailing space is inserted so the user can keep typing immediately; without
 * it the next keystroke would extend the name and break the match.
 */
fun applyMention(text: String, query: MentionQuery, mention: Mention): Pair<String, Int> {
    val start = query.start.coerceIn(0, text.length)
    val end = query.end.coerceIn(start, text.length)
    val inserted = "@${mention.displayName} "
    val next = text.substring(0, start) + inserted + text.substring(end)
    return next to (start + inserted.length)
}

/**
 * Resolves every `@Name` present in [text] against the conversation's members.
 *
 * Matching is case-insensitive and longest-name-first so `@Ada Lovelace` wins
 * over `@Ada` when both exist. A name that matches nobody is left alone: it
 * stays visible text and simply produces no mention entry, which is the same
 * thing every other messenger does with a typo.
 */
fun extractMentions(text: String, members: List<Mention>): List<Mention> {
    if (text.isBlank() || members.isEmpty()) return emptyList()
    val ordered = members
        .filter { it.displayName.isNotBlank() && it.userId.isNotBlank() }
        .sortedByDescending { it.displayName.length }
    val found = LinkedHashMap<String, Mention>()
    for (member in ordered) {
        val needle = "@${member.displayName}"
        var from = 0
        while (true) {
            val idx = text.indexOf(needle, from, ignoreCase = true)
            if (idx < 0) break
            val after = idx + needle.length
            // Only a whole-name hit counts: `@Ada` must not match inside
            // `@Adam`.
            val boundary = after >= text.length || !text[after].isLetterOrDigit()
            if (boundary && !found.containsKey(member.userId)) found[member.userId] = member
            from = idx + 1
        }
    }
    return found.values.toList()
}

/** Members of a chat that can be mentioned, in display order. */
fun mentionableMembers(members: List<Mention>, currentUserId: String?): List<Mention> =
    members
        .filter { it.userId.isNotBlank() && it.userId != currentUserId && it.displayName.isNotBlank() }
        .distinctBy { it.userId }

/** The ids to notify for this message. */
val Message.mentionedUserIds: List<String>
    get() = mentions.map { it.userId }.filter { it.isNotBlank() }.distinct()

/** True when [userId] was mentioned in this message. */
fun Message.mentions(userId: String?): Boolean =
    !userId.isNullOrBlank() && mentions.any { it.userId == userId }

private const val MAX_MENTION_QUERY = 64

/**
 * Character ranges of every `@name` token in [text] that corresponds to one of
 * [mentions], for highlighting in the bubble.
 *
 * The matching rules are deliberately the same as [extractMentions] — longest
 * name first, case-insensitive, right boundary must not be a letter or digit —
 * so the bubble highlights exactly the tokens that were resolved into mentions
 * at send time. Ranges never overlap, which is what `AnnotatedString.addStyle`
 * requires.
 */
fun mentionRanges(text: String, mentions: List<Mention>): List<IntRange> {
    if (text.isEmpty() || mentions.isEmpty()) return emptyList()
    val taken = BooleanArray(text.length)
    val ranges = mutableListOf<IntRange>()
    mentions.sortedByDescending { it.displayName.length }.forEach { mention ->
        val name = mention.displayName.trim()
        if (name.isEmpty()) return@forEach
        val token = "@$name"
        var from = 0
        while (true) {
            val index = text.indexOf(token, from, ignoreCase = true)
            if (index < 0) break
            val end = index + token.length
            val boundaryOk = end >= text.length || !text[end].isLetterOrDigit()
            val free = (index until end).none { taken[it] }
            if (boundaryOk && free) {
                for (i in index until end) taken[i] = true
                ranges += index until end
            }
            from = index + 1
        }
    }
    return ranges.sortedBy { it.first }
}
