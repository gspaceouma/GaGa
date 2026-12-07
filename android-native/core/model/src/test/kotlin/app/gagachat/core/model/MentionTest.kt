package app.gagachat.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The `@` token is parsed out of the draft on every keystroke, so these tests
 * pin the cases that would otherwise make the picker open at the wrong time or
 * splice the wrong characters.
 */
class MentionTest {

    private val ada = Mention("u-ada", "Ada Lovelace")
    private val bob = Mention("u-bob", "Bob")
    private val adam = Mention("u-adam", "Adam")

    @Test
    fun caretInsideTokenOpensThePicker() {
        val query = activeMentionQuery("hello @ad")
        assertEquals(MentionQuery(start = 6, end = 9, query = "ad"), query)
    }

    @Test
    fun bareAtSignOpensThePickerWithAnEmptyQuery() {
        val query = activeMentionQuery("hi @")
        assertEquals(0, query?.query?.length)
        assertEquals(3, query?.start)
    }

    @Test
    fun anEmailAddressNeverOpensThePicker() {
        // The '@' is not preceded by whitespace, so this is prose, not a token.
        assertNull(activeMentionQuery("mail me at ada@example.com"))
    }

    @Test
    fun caretAfterWhitespaceLeavesTheToken() {
        assertNull(activeMentionQuery("hello @ada "))
        assertNull(activeMentionQuery("hello @ada\nnext"))
    }

    @Test
    fun caretInTheMiddleOfTheDraftOnlyLooksBackwards() {
        val text = "hi @ad and more"
        val query = activeMentionQuery(text, cursor = 6)
        assertEquals(MentionQuery(start = 3, end = 6, query = "ad"), query)
    }

    @Test
    fun aPastedParagraphIsNotTreatedAsOneEnormousQuery() {
        assertNull(activeMentionQuery("@" + "a".repeat(200)))
    }

    @Test
    fun pickingAMentionReplacesOnlyTheTokenAndAddsATrailingSpace() {
        val text = "hi @ad"
        val query = activeMentionQuery(text)!!
        val (next, caret) = applyMention(text, query, ada)
        assertEquals("hi @Ada Lovelace ", next)
        assertEquals(next.length, caret)
    }

    @Test
    fun pickingAMentionKeepsTextOnBothSidesOfTheToken() {
        val text = "hi @ad how are you"
        // Simulate a caret sitting right after "@ad" rather than at the end.
        val query = MentionQuery(start = 3, end = 6, query = "ad")
        val (next, _) = applyMention(text, query, bob)
        assertEquals("hi @Bob  how are you", next)
    }

    @Test
    fun outOfRangeOffsetsAreClampedInsteadOfCrashing() {
        val (next, _) = applyMention("abc", MentionQuery(start = 99, end = 120, query = "x"), bob)
        assertEquals("abc@Bob ", next)
    }

    @Test
    fun extractionIsCaseInsensitiveAndWholeNameOnly() {
        val found = extractMentions("@ada lovelace and @ADA LOVELACE", listOf(ada))
        assertEquals(listOf(ada), found)
    }

    @Test
    fun aShorterNameDoesNotMatchInsideALongerOne() {
        // "@Adam" must not register a mention of "@Ada".
        assertTrue(extractMentions("hey @Adam", listOf(ada)).isEmpty())
        assertEquals(listOf(adam), extractMentions("hey @Adam", listOf(ada, adam)))
    }

    @Test
    fun longestNameWinsWhenTwoMembersShareAPrefix() {
        val found = extractMentions("@Ada Lovelace hi", listOf(ada, adam))
        assertEquals(listOf(ada), found)
    }

    @Test
    fun aNameThatMatchesNobodyProducesNoMention() {
        assertTrue(extractMentions("@nobody here", listOf(ada, bob)).isEmpty())
    }

    @Test
    fun extractionDeduplicatesRepeatedMentions() {
        val found = extractMentions("@Bob @Bob @Bob", listOf(bob))
        assertEquals(1, found.size)
    }

    @Test
    fun theAuthorIsNeverSuggestedAsAMentionCandidate() {
        val candidates = mentionableMembers(listOf(ada, bob), currentUserId = "u-ada")
        assertEquals(listOf(bob), candidates)
    }

    @Test
    fun candidatesAreDeduplicatedAndSkipBlankProfiles() {
        val candidates = mentionableMembers(
            listOf(bob, bob, Mention("u-x", ""), Mention("", "Ghost")),
            currentUserId = null,
        )
        assertEquals(listOf(bob), candidates)
    }

    @Test
    fun aMessageKnowsWhoItMentioned() {
        val message = Message(
            localId = "l",
            clientMessageId = "c",
            conversationId = "chat",
            senderId = "u-ada",
            text = "@Bob ping",
            mentions = listOf(bob),
        )
        assertEquals(listOf("u-bob"), message.mentionedUserIds)
        assertTrue(message.mentions("u-bob"))
        assertFalse(message.mentions("u-ada"))
        assertFalse(message.mentions(null))
    }

    @Test
    fun messagesWithoutMentionsReportNone() {
        val message = Message(
            localId = "l",
            clientMessageId = "c",
            conversationId = "chat",
            senderId = "u-ada",
            text = "plain",
        )
        assertTrue(message.mentionedUserIds.isEmpty())
        assertFalse(message.mentions("u-bob"))
    }

    // ---- mentionRanges: what the bubble highlights ----

    @Test
    fun rangesCoverTheWholeToken() {
        val text = "hey @Ada look"
        val ranges = mentionRanges(text, listOf(Mention("u-ada", "Ada")))
        assertEquals(1, ranges.size)
        assertEquals("@Ada", text.substring(ranges[0].first, ranges[0].last + 1))
    }

    @Test
    fun rangesAreCaseInsensitive() {
        val text = "hey @ada"
        val ranges = mentionRanges(text, listOf(Mention("u-ada", "Ada")))
        assertEquals(1, ranges.size)
    }

    @Test
    fun rangesIgnoreNamesThatAreNotPresent() {
        assertTrue(mentionRanges("no mentions here", listOf(Mention("u-ada", "Ada"))).isEmpty())
    }

    @Test
    fun rangesDoNotOverlapForNestedNames() {
        val text = "@Adam and @Ada"
        val ranges = mentionRanges(
            text,
            listOf(Mention("u-adam", "Adam"), Mention("u-ada", "Ada")),
        )
        assertEquals(2, ranges.size)
        // Sorted by position, and the long name claims its characters first.
        assertEquals("@Adam", text.substring(ranges[0].first, ranges[0].last + 1))
        assertEquals("@Ada", text.substring(ranges[1].first, ranges[1].last + 1))
    }

    @Test
    fun rangesAreEmptyWithoutMentions() {
        assertTrue(mentionRanges("@Ada", emptyList()).isEmpty())
        assertTrue(mentionRanges("", listOf(Mention("u-ada", "Ada"))).isEmpty())
    }

    @Test
    fun rangesSkipBlankDisplayNames() {
        assertTrue(mentionRanges("@Ada", listOf(Mention("u-ada", "   "))).isEmpty())
    }
}
