package app.gagachat.core.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * GaGa Chat design tokens (design system v4 — "Aurora Noir").
 *
 * v4 retires the deep-emerald identity entirely. The shipped look is now a
 * premium, low-saturation language: a royal-indigo primary, a champagne-gold
 * secondary and a muted teal tertiary over cool platinum neutrals. Nothing in
 * the brand ramp is green; green survives only as a *semantic* colour for
 * presence ("online") and success, where users expect it.
 *
 * The four user-selectable identities are Aurora (indigo — default), Graphite
 * (monochrome + champagne), Midnight (cobalt) and Sunset (terracotta). Every
 * value below is the *Aurora* baseline; the other palettes resolve through
 * [colorSchemeFor] / [extraColorsFor] in `Palette.kt`, so a screen that reads
 * `MaterialTheme.colorScheme` or `GagaTheme.accents` re-tints automatically.
 *
 * Every foreground/background pair is verified at >= 4.5:1 by
 * `ColorContrastTest` (all four palettes, light and dark); accents are
 * additionally passed through [readableAccent] on their real 12% container.
 */

// ---------------------------------------------------------------------------
// Brand — Aurora (royal indigo + champagne)
// ---------------------------------------------------------------------------
val GagaBrand = Color(0xFF4338CA)
val GagaBrandDeep = Color(0xFF2E2596)
val GagaBrandDark = Color(0xFF3B31A8)
val GagaBrandLight = Color(0xFFBCB4FF)
val GagaBrandContainer = Color(0xFFE5E2FF)

/** Canonical v4 brand name. Prefer this over the legacy aliases below. */
val GagaIris = GagaBrand

/**
 * Deprecated v3 names. They used to resolve to a deep emerald; they now point at
 * the v4 indigo brand so any straggling call site re-tints instead of
 * reintroducing green. Migrate to [GagaBrand].
 */
@Deprecated("v4 retired the emerald identity; use GagaBrand", ReplaceWith("GagaBrand"))
val GagaGreen = GagaBrand
@Deprecated("v4 retired the emerald identity; use GagaBrandDark", ReplaceWith("GagaBrandDark"))
val GagaGreenDark = GagaBrandDark
@Deprecated("v4 retired the emerald identity; use GagaBrandDeep", ReplaceWith("GagaBrandDeep"))
val GagaGreenDeep = GagaBrandDeep
@Deprecated("v4 retired the emerald identity; use GagaBrandLight", ReplaceWith("GagaBrandLight"))
val GagaGreenLight = GagaBrandLight
@Deprecated("v4 retired the emerald identity; use GagaBrandContainer", ReplaceWith("GagaBrandContainer"))
val GagaGreenContainer = GagaBrandContainer

@Deprecated("v4 retired the emerald identity; use GagaBrand", ReplaceWith("GagaBrand"))
val GagaEmerald = GagaBrand
@Deprecated("v4 retired the emerald identity; use GagaBrandDark", ReplaceWith("GagaBrandDark"))
val GagaEmeraldDark = GagaBrandDark
@Deprecated("v4 retired the emerald identity; use GagaBrandDeep", ReplaceWith("GagaBrandDeep"))
val GagaEmeraldDeep = GagaBrandDeep
@Deprecated("v4 retired the emerald identity; use GagaBrandLight", ReplaceWith("GagaBrandLight"))
val GagaEmeraldLight = GagaBrandLight
@Deprecated("v4 retired the emerald identity; use GagaBrandContainer", ReplaceWith("GagaBrandContainer"))
val GagaEmeraldContainer = GagaBrandContainer

val GagaTeal = Color(0xFF0B6E6E)
val GagaTealDark = Color(0xFF075454)

/** Champagne gold — the premium secondary. */
val GagaChampagne = Color(0xFF8A6100)
val GagaChampagneLight = Color(0xFFE8C56A)

// ---------------------------------------------------------------------------
// Light neutrals — cool platinum, never green-tinted
// ---------------------------------------------------------------------------
val LightBackground = Color(0xFFFAFAFC)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFF1F0F8)
val LightOutline = Color(0xFFDAD7E8)
val LightOutlineStrong = Color(0xFF6B6885)
val LightOnSurface = Color(0xFF12121A)
val LightOnSurfaceVariant = Color(0xFF45435A)

// Light elevation ramp: one monotonic step per surface tier so nested cards
// stay visually distinct instead of collapsing into a single flat tone.
val LightSurfaceLowest = Color(0xFFFFFFFF)
val LightSurfaceLow = Color(0xFFF7F6FC)
val LightSurfaceContainer = Color(0xFFF3F1FA)
val LightSurfaceHigh = Color(0xFFEFEDF7)
val LightSurfaceHighest = Color(0xFFE9E6F2)

// ---------------------------------------------------------------------------
// Dark neutrals — deep ink, not forest
// ---------------------------------------------------------------------------
val DarkBackground = Color(0xFF08080F)
val DarkSurface = Color(0xFF0E0E17)
val DarkSurfaceVariant = Color(0xFF232232)
val DarkOutline = Color(0xFF35334A)
val DarkOutlineStrong = Color(0xFF8F8AA6)
val DarkOnSurface = Color(0xFFE6E4F0)
val DarkOnSurfaceVariant = Color(0xFFC7C3DA)

// Dark elevation ramp: each tier lifts a few percent in luminance so stacked
// surfaces read as depth rather than as one flat block.
val DarkSurfaceLowest = Color(0xFF05050B)
val DarkSurfaceLow = Color(0xFF12111C)
val DarkSurfaceContainer = Color(0xFF171624)
val DarkSurfaceHigh = Color(0xFF1E1C2C)
val DarkSurfaceHighest = Color(0xFF262437)

// ---------------------------------------------------------------------------
// Chat bubbles
// ---------------------------------------------------------------------------
// Outgoing bubbles carry a soft indigo wash so the brand hue is present in the
// busiest surface in the app; incoming bubbles stay neutral for readability.
// Text pairs are checked against the actual background in ColorContrastTest.
val OutgoingBubbleLight = Color(0xFFE3DEFF)
val OutgoingBubbleDark = Color(0xFF352C7E)
val IncomingBubbleLight = Color(0xFFFFFFFF)
val IncomingBubbleDark = Color(0xFF1B1A28)

// ---------------------------------------------------------------------------
// Status / semantic
// ---------------------------------------------------------------------------
// Green here is *semantic only* (presence + success), which is the one place a
// green is still the right answer. It never appears as a brand surface.
val StatusOnline = Color(0xFF0B6B45)
val StatusAway = Color(0xFF8A5A00)
val StatusBusy = Color(0xFFB3261E)
val StatusOffline = Color(0xFF6B6885)
val ErrorRed = Color(0xFFB3261E)
val WarningAmber = Color(0xFFF5A623)
val SuccessGreen = Color(0xFF05603A)

// ---------------------------------------------------------------------------
// Supporting accent ramp (light theme values)
// ---------------------------------------------------------------------------
// Ten hues, one per semantic job. Dark-theme counterparts live below and are
// deliberately *lighter* tints: on a dark surface a dark accent would be
// auto-corrected to near-white by readableAccent and lose its hue.
val AccentBrandLight = Color(0xFF4338CA)      // chats, security, support
val AccentOceanLight = Color(0xFF1B5FA8)      // calls, search, profile
val AccentSkyLight = Color(0xFF0B6E6E)        // add friends, sent requests
val AccentVioletLight = Color(0xFF6B3FD4)     // GaGa AI, QR, accessibility
val AccentPlumLight = Color(0xFFA63A87)       // contacts, broadcast lists
val AccentAmberLight = Color(0xFF8A6100)      // notifications, premium
val AccentTangerineLight = Color(0xFFB45309)  // rewards, terms
val AccentRoseLight = Color(0xFFB3261E)       // blocked users, danger rows
val AccentSlateLight = Color(0xFF3E4A6B)      // settings, neutral utility
val AccentGoldLight = Color(0xFF8A6A00)       // staking, wallet earnings

// Supporting accent ramp (dark theme values)
val AccentBrandDark = Color(0xFFBCB4FF)
val AccentOceanDark = Color(0xFF9CCBFF)
val AccentSkyDark = Color(0xFF6FDCDC)
val AccentVioletDark = Color(0xFFC9B6FF)
val AccentPlumDark = Color(0xFFF2A6D8)
val AccentAmberDark = Color(0xFFFFCE84)
val AccentTangerineDark = Color(0xFFFFB27A)
val AccentRoseDark = Color(0xFFFFB4AB)
val AccentSlateDark = Color(0xFFA9B8D2)
val AccentGoldDark = Color(0xFFF5D27A)

// ---------------------------------------------------------------------------
// Gold "PRO" badge
// ---------------------------------------------------------------------------
// A warm *fill* gold (not a text gold) that carries dark brown text in both
// themes; contrast is 7.0:1, well above the 4.5:1 gate.
val GagaGoldFill = Color(0xFFF5A623)
val GagaOnGold = Color(0xFF4A2B00)

// ---------------------------------------------------------------------------
// Gradients — the v4 signature
// ---------------------------------------------------------------------------
// A single diagonal indigo ramp is used for primary actions, the selected
// navigation pill and brand headers. The aurora ramp is reserved for hero
// surfaces so it stays special instead of decorating every card.
val BrandGradientStartLight = Color(0xFF5B4BE8)
val BrandGradientEndLight = Color(0xFF3A2FB0)
val BrandGradientStartDark = Color(0xFFC0B8FF)
val BrandGradientEndDark = Color(0xFF7C6BF0)

val AuroraGradientStartLight = Color(0xFF5B4BE8)
val AuroraGradientMidLight = Color(0xFF0B6E6E)
val AuroraGradientEndLight = Color(0xFF8A6100)
val AuroraGradientStartDark = Color(0xFFBCB4FF)
val AuroraGradientMidDark = Color(0xFF6FDCDC)
val AuroraGradientEndDark = Color(0xFFE8C56A)

// ---------------------------------------------------------------------------
// Overlays
// ---------------------------------------------------------------------------
// Protect white labels and controls even over the brightest photo.
val MediaLabelScrim = Color.Black.copy(alpha = 0.68f)

// A stable charcoal menu in both themes; white labels stay readable over chat media.
val ContextMenuSurface = Color(0xFF22222C)
val ContextMenuContent = Color(0xFFFFFFFF)
val ContextMenuSecondary = Color(0xFFD9D8E4)
val ContextMenuDanger = Color(0xFFFFB4AB)
