package app.gagachat.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * User-selectable colour identities (design system v4 — "Aurora Noir").
 *
 * The palette only changes colour — never layout, spacing or component
 * structure — so every screen keeps its existing composition while the whole
 * app re-tints. [AURORA] is the default and the identity the app ships with.
 *
 * v4 removed the deep-emerald identity: [GRAPHITE] replaces it with a premium
 * monochrome + champagne language, so no selectable palette is green-led.
 */
enum class GagaPalette(
    val id: String,
    val label: String,
    val description: String,
) {
    AURORA(
        id = "aurora",
        label = "Aurora",
        description = "Royal indigo with champagne gold — the GaGa signature",
    ),
    GRAPHITE(
        id = "graphite",
        label = "Graphite",
        description = "Monochrome graphite with champagne — quiet and premium",
    ),
    MIDNIGHT(
        id = "midnight",
        label = "Midnight",
        description = "Deep ocean blue with electric cyan",
    ),
    SUNSET(
        id = "sunset",
        label = "Sunset",
        description = "Terracotta and rose — warm and expressive",
    ),
    ;

    companion object {
        fun fromId(id: String?): GagaPalette =
            entries.firstOrNull { it.id == id } ?: AURORA
    }
}

/** The three colours shown in the Appearance picker swatch. */
val GagaPalette.previewSwatches: List<Color>
    get() = when (this) {
        GagaPalette.AURORA -> listOf(Color(0xFF4338CA), Color(0xFF8A6100), Color(0xFF0B6E6E))
        GagaPalette.GRAPHITE -> listOf(Color(0xFF2E2E38), Color(0xFF8A6100), Color(0xFF3F5A78))
        GagaPalette.MIDNIGHT -> listOf(Color(0xFF1D4ED8), Color(0xFF00696E), Color(0xFF7A3FA8))
        GagaPalette.SUNSET -> listOf(Color(0xFFB23A0F), Color(0xFF8A5A00), Color(0xFF7A3F8F))
    }

/**
 * A complete, contrast-verified palette for one theme. Kept internal: callers
 * consume a Material [ColorScheme] plus [GagaExtraColors].
 */
internal data class PaletteSpec(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val onTertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
    val background: Color,
    val onBackground: Color,
    val surface: Color,
    val onSurface: Color,
    val surfaceVariant: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val outlineVariant: Color,
    val surfaceContainerLowest: Color,
    val surfaceContainerLow: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceContainerHighest: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
    val inverseSurface: Color,
    val inverseOnSurface: Color,
    val inversePrimary: Color,
    val outgoingBubble: Color,
    val onOutgoingBubble: Color,
    val incomingBubble: Color,
    val onIncomingBubble: Color,
    val statusOnline: Color,
    val statusAway: Color,
    val statusBusy: Color,
    val statusOffline: Color,
    val success: Color,
    val warning: Color,
    val accents: GagaAccents,
    val brandGradientStart: Color,
    val brandGradientEnd: Color,
    val auroraGradient: List<Color>,
)

private fun hex(value: Long) = Color(value)

private val AuroraLightSpec = PaletteSpec(
    primary = hex(0xFF4338CA), onPrimary = hex(0xFFFFFFFF),
    primaryContainer = hex(0xFFE5E2FF), onPrimaryContainer = hex(0xFF17114D),
    secondary = hex(0xFF8A6100), onSecondary = hex(0xFFFFFFFF),
    secondaryContainer = hex(0xFFFFEFC4), onSecondaryContainer = hex(0xFF2A1E00),
    tertiary = hex(0xFF0B6E6E), onTertiary = hex(0xFFFFFFFF),
    tertiaryContainer = hex(0xFFCFF3F3), onTertiaryContainer = hex(0xFF00201F),
    background = hex(0xFFFAFAFC), onBackground = hex(0xFF12121A),
    surface = hex(0xFFFFFFFF), onSurface = hex(0xFF12121A),
    surfaceVariant = hex(0xFFF1F0F8), onSurfaceVariant = hex(0xFF45435A),
    outline = hex(0xFF6B6885), outlineVariant = hex(0xFFDAD7E8),
    surfaceContainerLowest = hex(0xFFFFFFFF), surfaceContainerLow = hex(0xFFF7F6FC),
    surfaceContainer = hex(0xFFF3F1FA), surfaceContainerHigh = hex(0xFFEFEDF7),
    surfaceContainerHighest = hex(0xFFE9E6F2),
    error = hex(0xFFB3261E), onError = hex(0xFFFFFFFF),
    errorContainer = hex(0xFFF9DEDC), onErrorContainer = hex(0xFF410E0B),
    inverseSurface = hex(0xFF232232), inverseOnSurface = hex(0xFFF2F0FA),
    inversePrimary = hex(0xFFC3BCFF),
    outgoingBubble = hex(0xFFE3DEFF), onOutgoingBubble = hex(0xFF1A1440),
    incomingBubble = hex(0xFFFFFFFF), onIncomingBubble = hex(0xFF12121A),
    statusOnline = hex(0xFF0B6B45), statusAway = hex(0xFF8A5A00),
    statusBusy = hex(0xFFB3261E), statusOffline = hex(0xFF6B6885),
    success = hex(0xFF05603A), warning = hex(0xFF8C5000),
    accents = LightAccents,
    brandGradientStart = BrandGradientStartLight, brandGradientEnd = BrandGradientEndLight,
    auroraGradient = listOf(AuroraGradientStartLight, AuroraGradientMidLight, AuroraGradientEndLight),
)

private val AuroraDarkSpec = PaletteSpec(
    primary = hex(0xFFBCB4FF), onPrimary = hex(0xFF241C7A),
    primaryContainer = hex(0xFF3B31A8), onPrimaryContainer = hex(0xFFE5E2FF),
    secondary = hex(0xFFE8C56A), onSecondary = hex(0xFF3B2A00),
    secondaryContainer = hex(0xFF5A4400), onSecondaryContainer = hex(0xFFFFE9A8),
    tertiary = hex(0xFF6FDCDC), onTertiary = hex(0xFF00302F),
    tertiaryContainer = hex(0xFF0B4F4F), onTertiaryContainer = hex(0xFFB8F5F4),
    background = hex(0xFF08080F), onBackground = hex(0xFFE6E4F0),
    surface = hex(0xFF0E0E17), onSurface = hex(0xFFE6E4F0),
    surfaceVariant = hex(0xFF232232), onSurfaceVariant = hex(0xFFC7C3DA),
    outline = hex(0xFF8F8AA6), outlineVariant = hex(0xFF35334A),
    surfaceContainerLowest = hex(0xFF05050B), surfaceContainerLow = hex(0xFF12111C),
    surfaceContainer = hex(0xFF171624), surfaceContainerHigh = hex(0xFF1E1C2C),
    surfaceContainerHighest = hex(0xFF262437),
    error = hex(0xFFFFB4AB), onError = hex(0xFF690005),
    errorContainer = hex(0xFF93000A), onErrorContainer = hex(0xFFFFDAD6),
    inverseSurface = hex(0xFFE6E4F0), inverseOnSurface = hex(0xFF232232),
    inversePrimary = hex(0xFF4338CA),
    outgoingBubble = hex(0xFF352C7E), onOutgoingBubble = hex(0xFFE6E4F0),
    incomingBubble = hex(0xFF1B1A28), onIncomingBubble = hex(0xFFE6E4F0),
    statusOnline = hex(0xFF7BE0AF), statusAway = hex(0xFFFFCE84),
    statusBusy = hex(0xFFFFB4AB), statusOffline = hex(0xFFC7C3DA),
    success = hex(0xFF7BE0AF), warning = hex(0xFFFFCE84),
    accents = DarkAccents,
    brandGradientStart = BrandGradientStartDark, brandGradientEnd = BrandGradientEndDark,
    auroraGradient = listOf(AuroraGradientStartDark, AuroraGradientMidDark, AuroraGradientEndDark),
)

private val GraphiteLightSpec = PaletteSpec(
    primary = hex(0xFF2E2E38), onPrimary = hex(0xFFFFFFFF),
    primaryContainer = hex(0xFFE4E3EC), onPrimaryContainer = hex(0xFF1A1A22),
    secondary = hex(0xFF8A6100), onSecondary = hex(0xFFFFFFFF),
    secondaryContainer = hex(0xFFFFEFC4), onSecondaryContainer = hex(0xFF2A1E00),
    tertiary = hex(0xFF3F5A78), onTertiary = hex(0xFFFFFFFF),
    tertiaryContainer = hex(0xFFD8E4F2), onTertiaryContainer = hex(0xFF0E2237),
    background = hex(0xFFFAFAFB), onBackground = hex(0xFF14141A),
    surface = hex(0xFFFFFFFF), onSurface = hex(0xFF14141A),
    surfaceVariant = hex(0xFFF0F0F4), onSurfaceVariant = hex(0xFF4A4A57),
    outline = hex(0xFF6E6E7C), outlineVariant = hex(0xFFDCDCE4),
    surfaceContainerLowest = hex(0xFFFFFFFF), surfaceContainerLow = hex(0xFFF7F7F9),
    surfaceContainer = hex(0xFFF3F3F6), surfaceContainerHigh = hex(0xFFEFEFF3),
    surfaceContainerHighest = hex(0xFFE9E9EE),
    error = hex(0xFFB3261E), onError = hex(0xFFFFFFFF),
    errorContainer = hex(0xFFF9DEDC), onErrorContainer = hex(0xFF410E0B),
    inverseSurface = hex(0xFF26262E), inverseOnSurface = hex(0xFFF2F2F6),
    inversePrimary = hex(0xFFC9C8D8),
    outgoingBubble = hex(0xFFE6E5EE), onOutgoingBubble = hex(0xFF1C1C24),
    incomingBubble = hex(0xFFFFFFFF), onIncomingBubble = hex(0xFF14141A),
    statusOnline = hex(0xFF0B6B45), statusAway = hex(0xFF8A5A00),
    statusBusy = hex(0xFFB3261E), statusOffline = hex(0xFF6E6E7C),
    success = hex(0xFF05603A), warning = hex(0xFF8C5000),
    accents = GagaAccents(
        brand = hex(0xFF2E2E38), ocean = hex(0xFF1B5FA8), sky = hex(0xFF0B6E6E),
        violet = hex(0xFF6B3FD4), plum = hex(0xFFA63A87), amber = hex(0xFF8A6100),
        tangerine = hex(0xFFB45309), rose = hex(0xFFB3261E), slate = hex(0xFF3E4A6B),
        gold = hex(0xFF8A6A00),
    ),
    brandGradientStart = hex(0xFF3A3A46), brandGradientEnd = hex(0xFF1E1E26),
    auroraGradient = listOf(hex(0xFF2E2E38), hex(0xFF3F5A78), hex(0xFF8A6100)),
)

private val GraphiteDarkSpec = PaletteSpec(
    primary = hex(0xFFD6D5E2), onPrimary = hex(0xFF2A2A33),
    primaryContainer = hex(0xFF3C3C48), onPrimaryContainer = hex(0xFFE6E5EE),
    secondary = hex(0xFFE8C56A), onSecondary = hex(0xFF3B2A00),
    secondaryContainer = hex(0xFF5A4400), onSecondaryContainer = hex(0xFFFFE9A8),
    tertiary = hex(0xFFA9C4E8), onTertiary = hex(0xFF0E2237),
    tertiaryContainer = hex(0xFF2A3F58), onTertiaryContainer = hex(0xFFD8E4F2),
    background = hex(0xFF08080A), onBackground = hex(0xFFE7E6EC),
    surface = hex(0xFF0E0E11), onSurface = hex(0xFFE7E6EC),
    surfaceVariant = hex(0xFF232328), onSurfaceVariant = hex(0xFFC8C7D2),
    outline = hex(0xFF8F8F9C), outlineVariant = hex(0xFF34343C),
    surfaceContainerLowest = hex(0xFF050506), surfaceContainerLow = hex(0xFF121215),
    surfaceContainer = hex(0xFF17171B), surfaceContainerHigh = hex(0xFF1E1E23),
    surfaceContainerHighest = hex(0xFF26262C),
    error = hex(0xFFFFB4AB), onError = hex(0xFF690005),
    errorContainer = hex(0xFF93000A), onErrorContainer = hex(0xFFFFDAD6),
    inverseSurface = hex(0xFFE7E6EC), inverseOnSurface = hex(0xFF26262E),
    inversePrimary = hex(0xFF2E2E38),
    outgoingBubble = hex(0xFF34343F), onOutgoingBubble = hex(0xFFE7E6EC),
    incomingBubble = hex(0xFF1B1B20), onIncomingBubble = hex(0xFFE7E6EC),
    statusOnline = hex(0xFF7BE0AF), statusAway = hex(0xFFFFCE84),
    statusBusy = hex(0xFFFFB4AB), statusOffline = hex(0xFFC8C7D2),
    success = hex(0xFF7BE0AF), warning = hex(0xFFFFCE84),
    accents = GagaAccents(
        brand = hex(0xFFD6D5E2), ocean = hex(0xFF9CCBFF), sky = hex(0xFF6FDCDC),
        violet = hex(0xFFC9B6FF), plum = hex(0xFFF2A6D8), amber = hex(0xFFFFCE84),
        tangerine = hex(0xFFFFB27A), rose = hex(0xFFFFB4AB), slate = hex(0xFFA9B8D2),
        gold = hex(0xFFF5D27A),
    ),
    brandGradientStart = hex(0xFFE8E7F0), brandGradientEnd = hex(0xFFA8A7B8),
    auroraGradient = listOf(hex(0xFFD6D5E2), hex(0xFFA9C4E8), hex(0xFFE8C56A)),
)

private val MidnightLightSpec = PaletteSpec(
    primary = hex(0xFF1D4ED8), onPrimary = hex(0xFFFFFFFF),
    primaryContainer = hex(0xFFDCE4FF), onPrimaryContainer = hex(0xFF00164E),
    secondary = hex(0xFF00696E), onSecondary = hex(0xFFFFFFFF),
    secondaryContainer = hex(0xFFCDEDEF), onSecondaryContainer = hex(0xFF002022),
    tertiary = hex(0xFF7A3FA8), onTertiary = hex(0xFFFFFFFF),
    tertiaryContainer = hex(0xFFF0DBFF), onTertiaryContainer = hex(0xFF2B0A45),
    background = hex(0xFFF8FAFF), onBackground = hex(0xFF10131C),
    surface = hex(0xFFFFFFFF), onSurface = hex(0xFF10131C),
    surfaceVariant = hex(0xFFEDF1FA), onSurfaceVariant = hex(0xFF414A5C),
    outline = hex(0xFF5F6B80), outlineVariant = hex(0xFFD5DDEB),
    surfaceContainerLowest = hex(0xFFFFFFFF), surfaceContainerLow = hex(0xFFF6F9FF),
    surfaceContainer = hex(0xFFF2F6FE), surfaceContainerHigh = hex(0xFFEDF2FB),
    surfaceContainerHighest = hex(0xFFE8EDF8),
    error = hex(0xFFB3261E), onError = hex(0xFFFFFFFF),
    errorContainer = hex(0xFFF9DEDC), onErrorContainer = hex(0xFF410E0B),
    inverseSurface = hex(0xFF1B2233), inverseOnSurface = hex(0xFFEDF2FB),
    inversePrimary = hex(0xFFA9C4FF),
    outgoingBubble = hex(0xFFDDE6FF), onOutgoingBubble = hex(0xFF0A1B45),
    incomingBubble = hex(0xFFFFFFFF), onIncomingBubble = hex(0xFF10131C),
    statusOnline = hex(0xFF0B6B45), statusAway = hex(0xFF8A5A00),
    statusBusy = hex(0xFFB3261E), statusOffline = hex(0xFF5F6B80),
    success = hex(0xFF05603A), warning = hex(0xFF8C5000),
    accents = GagaAccents(
        brand = hex(0xFF1D4ED8), ocean = hex(0xFF0B5FA8), sky = hex(0xFF0E7C8C),
        violet = hex(0xFF7A3FA8), plum = hex(0xFFA63A87), amber = hex(0xFF8A6200),
        tangerine = hex(0xFFB45309), rose = hex(0xFFB3261E), slate = hex(0xFF3E5A6B),
        gold = hex(0xFF8A6A00),
    ),
    brandGradientStart = hex(0xFF2F6BF0), brandGradientEnd = hex(0xFF1339A8),
    auroraGradient = listOf(hex(0xFF1D4ED8), hex(0xFF00696E), hex(0xFF7A3FA8)),
)

private val MidnightDarkSpec = PaletteSpec(
    primary = hex(0xFFA9C4FF), onPrimary = hex(0xFF002B75),
    primaryContainer = hex(0xFF163A9E), onPrimaryContainer = hex(0xFFDCE4FF),
    secondary = hex(0xFF6FD4D9), onSecondary = hex(0xFF00373A),
    secondaryContainer = hex(0xFF005055), onSecondaryContainer = hex(0xFFB8ECEF),
    tertiary = hex(0xFFD9B8FF), onTertiary = hex(0xFF431C63),
    tertiaryContainer = hex(0xFF5A2D7E), onTertiaryContainer = hex(0xFFF0DBFF),
    background = hex(0xFF070B14), onBackground = hex(0xFFDEE4F2),
    surface = hex(0xFF0C111C), onSurface = hex(0xFFDEE4F2),
    surfaceVariant = hex(0xFF1E2637), onSurfaceVariant = hex(0xFFBCC6DA),
    outline = hex(0xFF8792A8), outlineVariant = hex(0xFF2E394D),
    surfaceContainerLowest = hex(0xFF050810), surfaceContainerLow = hex(0xFF0F1521),
    surfaceContainer = hex(0xFF151C2B), surfaceContainerHigh = hex(0xFF1C2434),
    surfaceContainerHighest = hex(0xFF242D40),
    error = hex(0xFFFFB4AB), onError = hex(0xFF690005),
    errorContainer = hex(0xFF93000A), onErrorContainer = hex(0xFFFFDAD6),
    inverseSurface = hex(0xFFDEE4F2), inverseOnSurface = hex(0xFF1B2233),
    inversePrimary = hex(0xFF1D4ED8),
    outgoingBubble = hex(0xFF243A6E), onOutgoingBubble = hex(0xFFDEE4F2),
    incomingBubble = hex(0xFF19202E), onIncomingBubble = hex(0xFFDEE4F2),
    statusOnline = hex(0xFF7BE0AF), statusAway = hex(0xFFFFCE84),
    statusBusy = hex(0xFFFFB4AB), statusOffline = hex(0xFFBCC6DA),
    success = hex(0xFF7BE0AF), warning = hex(0xFFFFCE84),
    accents = GagaAccents(
        brand = hex(0xFFA9C4FF), ocean = hex(0xFF8CC4FF), sky = hex(0xFF7FD8E6),
        violet = hex(0xFFD9B8FF), plum = hex(0xFFF2A6D8), amber = hex(0xFFFFCE84),
        tangerine = hex(0xFFFFB27A), rose = hex(0xFFFFB4AB), slate = hex(0xFFA9C3D2),
        gold = hex(0xFFF5D27A),
    ),
    brandGradientStart = hex(0xFFC0D4FF), brandGradientEnd = hex(0xFF5B8AF0),
    auroraGradient = listOf(hex(0xFFA9C4FF), hex(0xFF6FD4D9), hex(0xFFD9B8FF)),
)

private val SunsetLightSpec = PaletteSpec(
    primary = hex(0xFFB23A0F), onPrimary = hex(0xFFFFFFFF),
    primaryContainer = hex(0xFFFFDBCC), onPrimaryContainer = hex(0xFF3A0C00),
    secondary = hex(0xFF8A5A00), onSecondary = hex(0xFFFFFFFF),
    secondaryContainer = hex(0xFFFFEBC2), onSecondaryContainer = hex(0xFF2C1A00),
    tertiary = hex(0xFF7A3F8F), onTertiary = hex(0xFFFFFFFF),
    tertiaryContainer = hex(0xFFF4DBFF), onTertiaryContainer = hex(0xFF2E0A3A),
    background = hex(0xFFFFFBF8), onBackground = hex(0xFF1F120D),
    surface = hex(0xFFFFFFFF), onSurface = hex(0xFF1F120D),
    surfaceVariant = hex(0xFFF7EEE9), onSurfaceVariant = hex(0xFF55433A),
    outline = hex(0xFF7A665B), outlineVariant = hex(0xFFE4D5CC),
    surfaceContainerLowest = hex(0xFFFFFFFF), surfaceContainerLow = hex(0xFFFDF7F3),
    surfaceContainer = hex(0xFFFAF3EE), surfaceContainerHigh = hex(0xFFF6EDE7),
    surfaceContainerHighest = hex(0xFFF2E8E2),
    error = hex(0xFFB3261E), onError = hex(0xFFFFFFFF),
    errorContainer = hex(0xFFF9DEDC), onErrorContainer = hex(0xFF410E0B),
    inverseSurface = hex(0xFF2E1D16), inverseOnSurface = hex(0xFFFBEFE9),
    inversePrimary = hex(0xFFFFB59B),
    outgoingBubble = hex(0xFFFFDFD2), onOutgoingBubble = hex(0xFF3D1405),
    incomingBubble = hex(0xFFFFFFFF), onIncomingBubble = hex(0xFF1F120D),
    statusOnline = hex(0xFF0B6B45), statusAway = hex(0xFF8A5A00),
    statusBusy = hex(0xFFB3261E), statusOffline = hex(0xFF7A665B),
    success = hex(0xFF05603A), warning = hex(0xFF8C5000),
    accents = GagaAccents(
        brand = hex(0xFFB23A0F), ocean = hex(0xFF1B5FA8), sky = hex(0xFF0E7C8C),
        violet = hex(0xFF7A3F8F), plum = hex(0xFFA63A87), amber = hex(0xFF8A6200),
        tangerine = hex(0xFFB45309), rose = hex(0xFFB3261E), slate = hex(0xFF3E5A6B),
        gold = hex(0xFF8A6A00),
    ),
    brandGradientStart = hex(0xFFD4551F), brandGradientEnd = hex(0xFF8E2A08),
    auroraGradient = listOf(hex(0xFFB23A0F), hex(0xFF8A5A00), hex(0xFF7A3F8F)),
)

private val SunsetDarkSpec = PaletteSpec(
    primary = hex(0xFFFFB59B), onPrimary = hex(0xFF5A1A00),
    primaryContainer = hex(0xFF7E2B0A), onPrimaryContainer = hex(0xFFFFDBCC),
    secondary = hex(0xFFF0C24E), onSecondary = hex(0xFF3F2E00),
    secondaryContainer = hex(0xFF5A4400), onSecondaryContainer = hex(0xFFFFE08A),
    tertiary = hex(0xFFE3B8F5), onTertiary = hex(0xFF4A1C5E),
    tertiaryContainer = hex(0xFF63307A), onTertiaryContainer = hex(0xFFF4DBFF),
    background = hex(0xFF140B08), onBackground = hex(0xFFF0E2DB),
    surface = hex(0xFF1A100C), onSurface = hex(0xFFF0E2DB),
    surfaceVariant = hex(0xFF32231D), onSurfaceVariant = hex(0xFFD6C3B9),
    outline = hex(0xFFA08A7E), outlineVariant = hex(0xFF4A382F),
    surfaceContainerLowest = hex(0xFF100805), surfaceContainerLow = hex(0xFF1A100C),
    surfaceContainer = hex(0xFF21150F), surfaceContainerHigh = hex(0xFF2B1D16),
    surfaceContainerHighest = hex(0xFF3A2A22),
    error = hex(0xFFFFB4AB), onError = hex(0xFF690005),
    errorContainer = hex(0xFF93000A), onErrorContainer = hex(0xFFFFDAD6),
    inverseSurface = hex(0xFFF0E2DB), inverseOnSurface = hex(0xFF2E1D16),
    inversePrimary = hex(0xFFB23A0F),
    outgoingBubble = hex(0xFF5A2A18), onOutgoingBubble = hex(0xFFF0E2DB),
    incomingBubble = hex(0xFF2A1B15), onIncomingBubble = hex(0xFFF0E2DB),
    statusOnline = hex(0xFF7BE0AF), statusAway = hex(0xFFFFCE84),
    statusBusy = hex(0xFFFFB4AB), statusOffline = hex(0xFFD6C3B9),
    success = hex(0xFF7BE0AF), warning = hex(0xFFFFCE84),
    accents = GagaAccents(
        brand = hex(0xFFFFB59B), ocean = hex(0xFF9CCBFF), sky = hex(0xFF7FD8E6),
        violet = hex(0xFFE3B8F5), plum = hex(0xFFF2A6D8), amber = hex(0xFFFFCE84),
        tangerine = hex(0xFFFFB27A), rose = hex(0xFFFFB4AB), slate = hex(0xFFA9C3D2),
        gold = hex(0xFFF5D27A),
    ),
    brandGradientStart = hex(0xFFFFC7B3), brandGradientEnd = hex(0xFFD4682F),
    auroraGradient = listOf(hex(0xFFFFB59B), hex(0xFFF0C24E), hex(0xFFE3B8F5)),
)

internal fun specFor(palette: GagaPalette, dark: Boolean): PaletteSpec = when (palette) {
    GagaPalette.AURORA -> if (dark) AuroraDarkSpec else AuroraLightSpec
    GagaPalette.GRAPHITE -> if (dark) GraphiteDarkSpec else GraphiteLightSpec
    GagaPalette.MIDNIGHT -> if (dark) MidnightDarkSpec else MidnightLightSpec
    GagaPalette.SUNSET -> if (dark) SunsetDarkSpec else SunsetLightSpec
}

internal fun colorSchemeFor(palette: GagaPalette, dark: Boolean): ColorScheme {
    val s = specFor(palette, dark)
    val scheme = if (dark) {
        darkColorScheme(
            primary = s.primary, onPrimary = s.onPrimary,
            primaryContainer = s.primaryContainer, onPrimaryContainer = s.onPrimaryContainer,
            secondary = s.secondary, onSecondary = s.onSecondary,
            secondaryContainer = s.secondaryContainer, onSecondaryContainer = s.onSecondaryContainer,
            tertiary = s.tertiary, onTertiary = s.onTertiary,
            tertiaryContainer = s.tertiaryContainer, onTertiaryContainer = s.onTertiaryContainer,
            background = s.background, onBackground = s.onBackground,
            surface = s.surface, onSurface = s.onSurface,
            surfaceVariant = s.surfaceVariant, onSurfaceVariant = s.onSurfaceVariant,
            outline = s.outline, outlineVariant = s.outlineVariant,
            surfaceTint = s.primary,
            inverseSurface = s.inverseSurface, inverseOnSurface = s.inverseOnSurface,
            inversePrimary = s.inversePrimary,
            error = s.error, onError = s.onError,
            errorContainer = s.errorContainer, onErrorContainer = s.onErrorContainer,
        )
    } else {
        lightColorScheme(
            primary = s.primary, onPrimary = s.onPrimary,
            primaryContainer = s.primaryContainer, onPrimaryContainer = s.onPrimaryContainer,
            secondary = s.secondary, onSecondary = s.onSecondary,
            secondaryContainer = s.secondaryContainer, onSecondaryContainer = s.onSecondaryContainer,
            tertiary = s.tertiary, onTertiary = s.onTertiary,
            tertiaryContainer = s.tertiaryContainer, onTertiaryContainer = s.onTertiaryContainer,
            background = s.background, onBackground = s.onBackground,
            surface = s.surface, onSurface = s.onSurface,
            surfaceVariant = s.surfaceVariant, onSurfaceVariant = s.onSurfaceVariant,
            outline = s.outline, outlineVariant = s.outlineVariant,
            surfaceTint = s.primary,
            inverseSurface = s.inverseSurface, inverseOnSurface = s.inverseOnSurface,
            inversePrimary = s.inversePrimary,
            error = s.error, onError = s.onError,
            errorContainer = s.errorContainer, onErrorContainer = s.onErrorContainer,
        )
    }
    return scheme.copy(
        surfaceContainerLowest = s.surfaceContainerLowest,
        surfaceContainerLow = s.surfaceContainerLow,
        surfaceContainer = s.surfaceContainer,
        surfaceContainerHigh = s.surfaceContainerHigh,
        surfaceContainerHighest = s.surfaceContainerHighest,
    )
}

internal fun extraColorsFor(palette: GagaPalette, dark: Boolean): GagaExtraColors {
    val s = specFor(palette, dark)
    return GagaExtraColors(
        outgoingBubble = s.outgoingBubble,
        incomingBubble = s.incomingBubble,
        onOutgoingBubble = s.onOutgoingBubble,
        onIncomingBubble = s.onIncomingBubble,
        statusOnline = s.statusOnline,
        statusAway = s.statusAway,
        statusBusy = s.statusBusy,
        statusOffline = s.statusOffline,
        success = s.success,
        warning = s.warning,
        accents = s.accents,
        brandGradientStart = s.brandGradientStart,
        brandGradientEnd = s.brandGradientEnd,
        auroraGradient = s.auroraGradient,
    )
}
