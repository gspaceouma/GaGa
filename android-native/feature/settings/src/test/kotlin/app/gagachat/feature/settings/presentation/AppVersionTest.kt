package app.gagachat.feature.settings.presentation

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The version row must never render as an empty string. `PackageManager` can
 * legitimately hand back a null or blank `versionName` (and throws outright for
 * a package that is somehow not installed), so every one of those paths has to
 * land on the same visible placeholder.
 */
class AppVersionTest {

    @Test fun aRealVersionNameIsShownVerbatim() {
        assertEquals("2.12.0", formatVersionLabel("2.12.0"))
    }

    @Test fun surroundingWhitespaceIsPreservedFromTheBuild() {
        // The build's versionName is authoritative; we do not reformat it.
        assertEquals("2.12.0 (92)", formatVersionLabel("2.12.0 (92)"))
    }

    @Test fun aNullVersionNameFallsBackToAPlaceholder() {
        assertEquals("\u2014", formatVersionLabel(null))
    }

    @Test fun aBlankVersionNameFallsBackToAPlaceholder() {
        assertEquals("\u2014", formatVersionLabel(""))
        assertEquals("\u2014", formatVersionLabel("   "))
    }

    @Test fun thePlaceholderIsNeverEmpty() {
        listOf(null, "", "  ", "\t\n").forEach { raw ->
            assertEquals(false, formatVersionLabel(raw).isEmpty())
        }
    }
}
