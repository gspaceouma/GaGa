package app.gagachat.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Private contact remarks are normalised in exactly one place now, so these
 * tests pin the contract that both the RPC payload and the optimistic UI copy
 * depend on: trimming, length caps, blank-tag removal, de-duplication and
 * list-length capping.
 */
class ContactRemarkRulesTest {

    @Test fun aliasIsTrimmedAndCapped() {
        assertEquals("Mum", ContactRemarkRules.alias("   Mum   "))
        assertEquals(ContactRemarkRules.MAX_ALIAS, ContactRemarkRules.alias("a".repeat(200)).length)
    }

    @Test fun blankAliasStaysBlankSoARemarkCanBeCleared() {
        assertEquals("", ContactRemarkRules.alias("   "))
    }

    @Test fun mobileIsTrimmedAndCapped() {
        assertEquals("+249912345678", ContactRemarkRules.mobile("  +249912345678  "))
        assertEquals(ContactRemarkRules.MAX_MOBILE, ContactRemarkRules.mobile("9".repeat(100)).length)
    }

    @Test fun tagsAreTrimmedBlankDroppedAndDeduplicated() {
        assertEquals(
            listOf("family", "work"),
            ContactRemarkRules.tags(listOf("  family ", "work", "", "   ", "family")),
        )
    }

    @Test fun tagsKeepFirstSeenOrder() {
        assertEquals(
            listOf("b", "a", "c"),
            ContactRemarkRules.tags(listOf("b", "a", "b", "c")),
        )
    }

    @Test fun eachTagIsCappedIndependently() {
        val tags = ContactRemarkRules.tags(listOf("t".repeat(100)))
        assertEquals(1, tags.size)
        assertEquals(ContactRemarkRules.MAX_TAG, tags.single().length)
    }

    @Test fun tagListIsCappedAtTheMaximum() {
        val many = (1..(ContactRemarkRules.MAX_TAGS + 10)).map { "tag$it" }
        val tags = ContactRemarkRules.tags(many)
        assertEquals(ContactRemarkRules.MAX_TAGS, tags.size)
        assertEquals("tag1", tags.first())
        assertEquals("tag${ContactRemarkRules.MAX_TAGS}", tags.last())
    }

    @Test fun deduplicationHappensBeforeTheLengthCap() {
        // 20 copies of one tag must collapse to a single entry, not consume the
        // whole allowance and silently drop the distinct tags that follow.
        val input = List(20) { "family" } + listOf("work", "school")
        assertEquals(listOf("family", "work", "school"), ContactRemarkRules.tags(input))
    }

    @Test fun remarkIsTrimmedAndCapped() {
        assertEquals("met at uni", ContactRemarkRules.remark("  met at uni \n"))
        assertEquals(ContactRemarkRules.MAX_REMARK, ContactRemarkRules.remark("x".repeat(5000)).length)
    }

    @Test fun anEmptyTagListStaysEmpty() {
        assertTrue(ContactRemarkRules.tags(emptyList()).isEmpty())
        assertTrue(ContactRemarkRules.tags(listOf("  ", "")).isEmpty())
    }
}
