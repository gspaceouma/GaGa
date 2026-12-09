package app.gagachat.feature.wallet

import app.gagachat.core.model.CoinActivity
import app.gagachat.core.model.CoinActivityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The activity filter is shared by the wallet home and the full activity
 * screen, so its meaning is pinned here once. Both screens used to carry their
 * own copy of these predicates as raw strings, which is exactly how the two
 * lists drift apart.
 */
class WalletActivityFilterTest {

    private fun entry(
        id: String,
        type: CoinActivityType,
        amount: Long = 10L,
        counterpartyId: String? = null,
        counterpartyName: String? = null,
        note: String? = null,
        createdAt: Long = 0L,
    ) = CoinActivity(
        id = id,
        type = type,
        amount = amount,
        counterpartyId = counterpartyId,
        counterpartyName = counterpartyName,
        note = note,
        createdAt = createdAt,
    )

    private val ledger = listOf(
        entry("1", CoinActivityType.SENT, 10, "u1", "Ada", "coffee"),
        entry("2", CoinActivityType.RECEIVED, 20, "u2", "Grace", "rent share"),
        entry("3", CoinActivityType.SPEND, 5, note = "sticker pack"),
        entry("4", CoinActivityType.TOPUP, 100),
        entry("5", CoinActivityType.REWARD, 3, note = "daily streak"),
        entry("6", CoinActivityType.REFUND, 7),
        entry("7", CoinActivityType.CONVERT, 4),
        entry("7b", CoinActivityType.ADJUST, 1),
    )

    @Test
    fun `chip labels are the three the UI renders, in order`() {
        assertEquals(listOf("All", "Sent", "Received"), WalletActivityFilter.options.map { it.label })
        assertEquals(WalletActivityFilter.ALL, WalletActivityFilter.options.first())
    }

    @Test
    fun `fromLabel round-trips every label and is case insensitive`() {
        for (option in WalletActivityFilter.options) {
            assertEquals(option, WalletActivityFilter.fromLabel(option.label))
            assertEquals(option, WalletActivityFilter.fromLabel(option.label.lowercase()))
            assertEquals(option, WalletActivityFilter.fromLabel("  ${option.label.uppercase()}  "))
        }
    }

    @Test
    fun `fromLabel falls back to ALL for null, blank and unknown labels`() {
        // A saved label from an older build, or a corrupted restore, must never
        // hide the user's activity behind an empty filter.
        assertEquals(WalletActivityFilter.ALL, WalletActivityFilter.fromLabel(null))
        assertEquals(WalletActivityFilter.ALL, WalletActivityFilter.fromLabel(""))
        assertEquals(WalletActivityFilter.ALL, WalletActivityFilter.fromLabel("   "))
        assertEquals(WalletActivityFilter.ALL, WalletActivityFilter.fromLabel("Cancelled"))
    }

    @Test
    fun `ALL matches every ledger type`() {
        for (type in CoinActivityType.entries) {
            assertTrue(
                "ALL should match $type",
                WalletActivityFilter.ALL.matches(entry("x", type)),
            )
        }
    }

    @Test
    fun `SENT matches money leaving the wallet only`() {
        assertTrue(WalletActivityFilter.SENT.matches(entry("a", CoinActivityType.SENT)))
        assertTrue(WalletActivityFilter.SENT.matches(entry("b", CoinActivityType.SPEND)))
        assertFalse(WalletActivityFilter.SENT.matches(entry("c", CoinActivityType.RECEIVED)))
        assertFalse(WalletActivityFilter.SENT.matches(entry("d", CoinActivityType.TOPUP)))
        assertFalse(WalletActivityFilter.SENT.matches(entry("e", CoinActivityType.REWARD)))
        assertFalse(WalletActivityFilter.SENT.matches(entry("f", CoinActivityType.REFUND)))
        assertFalse(WalletActivityFilter.SENT.matches(entry("g", CoinActivityType.CONVERT)))
        assertFalse(WalletActivityFilter.SENT.matches(entry("h", CoinActivityType.ADJUST)))
    }

    @Test
    fun `RECEIVED matches money arriving, including rewards and refunds`() {
        assertTrue(WalletActivityFilter.RECEIVED.matches(entry("a", CoinActivityType.RECEIVED)))
        assertTrue(WalletActivityFilter.RECEIVED.matches(entry("b", CoinActivityType.TOPUP)))
        assertTrue(WalletActivityFilter.RECEIVED.matches(entry("c", CoinActivityType.REWARD)))
        assertTrue(WalletActivityFilter.RECEIVED.matches(entry("d", CoinActivityType.REFUND)))
        assertFalse(WalletActivityFilter.RECEIVED.matches(entry("e", CoinActivityType.SENT)))
        assertFalse(WalletActivityFilter.RECEIVED.matches(entry("f", CoinActivityType.SPEND)))
        assertFalse(WalletActivityFilter.RECEIVED.matches(entry("g", CoinActivityType.CONVERT)))
        assertFalse(WalletActivityFilter.RECEIVED.matches(entry("h", CoinActivityType.ADJUST)))
    }

    @Test
    fun `SENT and RECEIVED never both match the same entry`() {
        for (type in CoinActivityType.entries) {
            val e = entry("x", type)
            assertFalse(
                "$type matched both filters",
                WalletActivityFilter.SENT.matches(e) && WalletActivityFilter.RECEIVED.matches(e),
            )
        }
    }

    @Test
    fun `isIncoming and isOutgoing agree with the filters`() {
        for (type in CoinActivityType.entries) {
            val e = entry("x", type)
            assertEquals(WalletActivityFilter.RECEIVED.matches(e), e.isIncoming())
            assertEquals(WalletActivityFilter.SENT.matches(e), e.isOutgoing())
            assertFalse("$type is both incoming and outgoing", e.isIncoming() && e.isOutgoing())
        }
    }

    @Test
    fun `filterActivities with no arguments returns the whole ledger in order`() {
        assertEquals(ledger, filterActivities(ledger))
        assertEquals(ledger, filterActivities(ledger, WalletActivityFilter.ALL, ""))
        assertEquals(ledger, filterActivities(ledger, WalletActivityFilter.ALL, "   "))
    }

    @Test
    fun `filterActivities applies the type filter`() {
        assertEquals(
            listOf("1", "3"),
            filterActivities(ledger, WalletActivityFilter.SENT).map { it.id },
        )
        assertEquals(
            listOf("2", "4", "5", "6"),
            filterActivities(ledger, WalletActivityFilter.RECEIVED).map { it.id },
        )
    }

    @Test
    fun `search matches counterparty name, note, amount and id`() {
        assertEquals(listOf("1"), filterActivities(ledger, query = "ada").map { it.id })
        assertEquals(listOf("2"), filterActivities(ledger, query = "RENT").map { it.id })
        assertEquals(listOf("3"), filterActivities(ledger, query = "sticker").map { it.id })
        assertEquals(listOf("4"), filterActivities(ledger, query = "100").map { it.id })
        assertEquals(listOf("7b"), filterActivities(ledger, query = "7b").map { it.id })
    }

    @Test
    fun `search also matches the rendered title so it agrees with what is on screen`() {
        // The row for a top-up reads "Coin top-up"; searching that phrase must
        // find it, otherwise search and the visible list disagree.
        assertEquals(listOf("4"), filterActivities(ledger, query = "coin top-up").map { it.id })
        assertEquals(listOf("1"), filterActivities(ledger, query = "sent to ada").map { it.id })
        assertEquals(listOf("2"), filterActivities(ledger, query = "received from grace").map { it.id })
    }

    @Test
    fun `filter and query compose`() {
        assertEquals(
            listOf("1"),
            filterActivities(ledger, WalletActivityFilter.SENT, "ada").map { it.id },
        )
        // "rent share" belongs to a RECEIVED entry, so a SENT filter must drop it.
        assertEquals(emptyList<String>(), filterActivities(ledger, WalletActivityFilter.SENT, "rent").map { it.id })
    }

    @Test
    fun `query is trimmed and blank queries are not filters`() {
        assertEquals(listOf("1"), filterActivities(ledger, query = "  ada  ").map { it.id })
        assertEquals(ledger.size, filterActivities(ledger, query = "  ").size)
    }

    @Test
    fun `an empty ledger yields an empty result for every filter`() {
        for (option in WalletActivityFilter.options) {
            assertTrue(filterActivities(emptyList(), option, "anything").isEmpty())
        }
    }

    @Test
    fun `activityTitle never invents a counterparty`() {
        // The ledger only carries a counterparty id. When the profile lookup did
        // not resolve a name we must keep the neutral label rather than showing
        // a raw uuid or a made-up person.
        assertEquals("Sent coins", activityTitle(entry("1", CoinActivityType.SENT)))
        assertEquals("Received coins", activityTitle(entry("2", CoinActivityType.RECEIVED)))
        assertEquals("Sent coins", activityTitle(entry("3", CoinActivityType.SENT, counterpartyName = "   ")))
        assertEquals("Sent to Ada", activityTitle(entry("4", CoinActivityType.SENT, counterpartyName = "Ada")))
        assertEquals("Received from Grace", activityTitle(entry("5", CoinActivityType.RECEIVED, counterpartyName = "Grace")))
    }

    @Test
    fun `activityTitle covers every ledger type`() {
        val titles = CoinActivityType.entries.map { activityTitle(entry("x", it)) }
        assertEquals(CoinActivityType.entries.size, titles.size)
        assertTrue(titles.none { it.isBlank() })
        assertEquals(titles.size, titles.toSet().size)
    }

    @Test
    fun `searchableText includes the title so every row is findable by its label`() {
        for (type in CoinActivityType.entries) {
            val e = entry("id-$type", type, amount = 42L)
            val haystack = e.searchableText()
            assertTrue(haystack.contains(activityTitle(e)))
            assertTrue(haystack.contains("42"))
            assertTrue(haystack.contains("id-$type"))
        }
    }
}
