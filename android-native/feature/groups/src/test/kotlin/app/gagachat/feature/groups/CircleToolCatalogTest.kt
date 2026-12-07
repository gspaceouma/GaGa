package app.gagachat.feature.groups

import app.gagachat.core.model.CircleTool
import app.gagachat.core.model.CircleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tray must mirror [CircleType.tools] exactly and must never claim a tool is
 * ready unless it has a destination. These tests pin both properties so a future
 * screen cannot silently leave a dead chip behind.
 */
class CircleToolCatalogTest {

    @Test
    fun `every circle type keeps its declared tool order`() {
        CircleType.entries.forEach { type ->
            assertEquals(
                "Tray order drifted for $type",
                type.tools,
                CircleToolCatalog.entries(type).map { it.tool },
            )
        }
    }

    @Test
    fun `events is ready because the events screen ships in this build`() {
        assertTrue(CircleToolCatalog.isReady(CircleTool.EVENTS))
        CircleType.entries.forEach { type ->
            if (CircleTool.EVENTS in type.tools) {
                val entry = CircleToolCatalog.entries(type).first { it.tool == CircleTool.EVENTS }
                assertEquals(CircleToolAvailability.READY, entry.availability)
            }
        }
    }

    @Test
    fun `unshipped tools are labelled soon`() {
        val soon = CircleTool.entries.filterNot { CircleToolCatalog.isReady(it) }
        assertTrue("Expected at least one unshipped tool", soon.isNotEmpty())
        CircleType.entries.forEach { type ->
            CircleToolCatalog.entries(type)
                .filter { it.tool in soon }
                .forEach { assertEquals(CircleToolAvailability.SOON, it.availability) }
        }
    }

    @Test
    fun `family circle has no events and class circle has assignments`() {
        val family = CircleToolCatalog.entries(CircleType.FAMILY).map { it.tool }
        assertFalse(CircleTool.EVENTS in family)
        assertTrue(CircleTool.SAFE_CHECK_IN in family)

        val classroom = CircleToolCatalog.entries(CircleType.CLASS).map { it.tool }
        assertTrue(CircleTool.ASSIGNMENTS in classroom)
        assertTrue(CircleTool.EVENTS in classroom)
    }

    @Test
    fun `soon message names the tool`() {
        assertEquals(
            "Tasks is coming soon in this build.",
            CircleToolCatalog.soonMessage(CircleTool.TASKS),
        )
    }
}
