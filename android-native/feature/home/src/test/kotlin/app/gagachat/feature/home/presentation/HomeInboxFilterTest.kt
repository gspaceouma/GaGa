package app.gagachat.feature.home.presentation

import app.gagachat.core.model.Conversation
import app.gagachat.core.model.ConversationType
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeInboxFilterTest {
    private val conversations = listOf(
        Conversation(id = "direct-unread", unreadCount = 3, type = ConversationType.DIRECT),
        Conversation(id = "pinned", isPinned = true, type = ConversationType.DIRECT),
        Conversation(id = "group", type = ConversationType.GROUP),
        Conversation(id = "archived", isArchived = true, unreadCount = 2, isPinned = true),
    )

    @Test fun allOmitsArchivedThreads() {
        assertEquals(
            listOf("direct-unread", "pinned", "group"),
            filterInboxConversations(conversations, ChatInboxFilter.ALL).map { it.id },
        )
    }

    @Test fun unreadDoesNotLeakArchivedConversationIntoRegularInbox() {
        assertEquals(
            listOf("direct-unread"),
            filterInboxConversations(conversations, ChatInboxFilter.UNREAD).map { it.id },
        )
    }

    @Test fun pinnedAndGroupFiltersIgnoreArchivedThreads() {
        assertEquals(
            listOf("pinned"),
            filterInboxConversations(conversations, ChatInboxFilter.PINNED).map { it.id },
        )
        assertEquals(
            listOf("group"),
            filterInboxConversations(conversations, ChatInboxFilter.GROUPS).map { it.id },
        )
    }

    @Test fun archivedThreadsAppearOnlyInArchivedFilter() {
        assertEquals(
            listOf("archived"),
            filterInboxConversations(conversations, ChatInboxFilter.ARCHIVED).map { it.id },
        )
    }
}
