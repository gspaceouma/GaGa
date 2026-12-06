package app.gagachat.core.model

import org.junit.Assert.*
import org.junit.Test

class GroupDraftRulesTest {
    @Test fun acceptsOwnerOnlyAndBackendMemberLimit() {
        assertNull(GroupDraftRules.error("Family", "", 0))
        assertNull(GroupDraftRules.error("Family", "Description", 99))
        assertNotNull(GroupDraftRules.error("Family", "", 100))
    }
    @Test fun rejectsBlankAndOversizedDrafts() {
        assertNotNull(GroupDraftRules.error("  ", "", 1))
        assertNotNull(GroupDraftRules.error("x".repeat(65), "", 1))
        assertNotNull(GroupDraftRules.error("Family", "x".repeat(501), 1))
    }
}
