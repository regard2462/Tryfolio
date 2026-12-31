package app.tryfolio.ui

import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.engine.Erscheinung
import app.tryfolio.engine.GlobusPalette

// Signal colors for price movements, independent of the Material scheme.
data class Signal(
    val up: Color,
    val down: Color,
    val neutral: Color,
    // The portfolio curve stays neutral, only numbers are colored.
    val line: Color,
    // Colors the curve by direction.
    val coloredLine: Boolean = false,
    // Blue only for tappable things like "Preisalarme >".
    val link: Color = Tr.linkDunkel,
    val dark: Boolean = true,
    // Sepia is a light theme (dark = false) with warm colors.
    val sepia: Boolean = false,
    // Yellow for warnings, alerts and notes (yellow traffic light, important notification, dividend), separate from gain and loss.
    val warn: Color = Tr.warnDunkel,
    // Border of input fields and inactive page dots, with at least 3:1 against the background.
    val rand: Color = Tr.randDunkel,
    // Colors of the globe and the map sections per appearance.
    val globus: GlobusPalette = GlobusPalette.DUNKEL,
) {
    fun lineFor(v: Double): Color = if (coloredLine && v != 0.0) forChange(v) else line

    fun forChange(v: Double): Color = when {
        v > 0 -> up
        v < 0 -> down
        else -> neutral
    }
}

// Green #02CA50, red #FF3D47, secondary text #BCC2CA, base surface pure black.
// Light theme: pure white, surfaces in the light gray shades of the same ladder. Green, red, link and yellow are darker
// there, so that text on white and on the card surfaces reaches at least 4.5:1 (WCAG).
private object Tr {
    val green = Color(0xFF02CA50)
    val red = Color(0xFFFF3D47)
    val greenHell = Color(Erscheinung.HELL_GRUEN)
    val redHell = Color(Erscheinung.HELL_ROT)
    val greenSepia = Color(Erscheinung.SEPIA_GRUEN)
    val redSepia = Color(Erscheinung.SEPIA_ROT)
    val linkSepia = Color(Erscheinung.SEPIA_LINK)
    val warnSepia = Color(Erscheinung.SEPIA_WARN)
    val randSepia = Color(Erscheinung.SEPIA_RAND)
    val sepiaText = Color(Erscheinung.SEPIA_TEXT)
    val sepiaText2 = Color(Erscheinung.SEPIA_TEXT2)
    val sepiaGrund = Color(Erscheinung.SEPIA_GRUND)
    val sepiaFlaeche = Color(Erscheinung.SEPIA_FLAECHE)
    val sepiaHoch = Color(Erscheinung.SEPIA_FLAECHE_HOCH)
    val sepiaHoechst = Color(Erscheinung.SEPIA_FLAECHE_HOECHST)
    val linkDunkel = Color(0xFF5B95FF)
    val linkHell = Color(0xFF1A5BE0)
    val warnDunkel = Color(0xFFF5C33B)
    val warnHell = Color(Erscheinung.HELL_WARN)
    val randDunkel = Color(0xFF6B6F74)
    val randHell = Color(0xFF8A8D91)
    val secondary = Color(0xFFBCC2CA)
    val gray1 = Color(0xFFF2F3F4)
    val gray2 = Color(0xFFE6E7E9)
    val gray3 = Color(0xFFB5B7BA)
    val gray4 = Color(0xFF93969A)
    val gray5 = Color(0xFF5F6368)
    val gray6 = Color(0xFF4A4C4F)
    val gray8 = Color(0xFF2E2F30)
    val gray9 = Color(0xFF202020)
    val elevated = Color(0xFF151515)
}

// Colors of the three themes for the preview cards under appearance, from the same values as the theme.
internal class DesignFarben(val grund: Color, val flaeche: Color, val text: Color, val text2: Color, val up: Color, val down: Color)

internal val DESIGN_DUNKEL = DesignFarben(Color(0xFF000000), Tr.elevated, Color(0xFFFFFFFF), Tr.secondary, Tr.green, Tr.red)
internal val DESIGN_HELL = DesignFarben(Color(Erscheinung.HELL_GRUND), Color(Erscheinung.HELL_FLAECHE), Color(Erscheinung.HELL_TEXT), Color(Erscheinung.HELL_TEXT2), Tr.greenHell, Tr.redHell)
internal val DESIGN_SEPIA = DesignFarben(Tr.sepiaGrund, Tr.sepiaFlaeche, Tr.sepiaText, Tr.sepiaText2, Tr.greenSepia, Tr.redSepia)

val LocalSignal = staticCompositionLocalOf {
    Signal(Tr.green, Tr.red, Tr.secondary, Color(0xFFFFFFFF))
}

// Colors for categories (positions, lines, shares), without green and red so that nothing looks like gain or
// loss. Every color has at least 3:1 on white and on black.
object Kategorie {
    // In sepia mode warm, muted shades of the same order; the theme sets the switch.
    var sepia by androidx.compose.runtime.mutableStateOf(false)

    private val farbenNormal = listOf(
        Color(0xFF2F7DE1), Color(0xFFB7791F), Color(0xFF9F57E8), Color(0xFF0E8A8A),
        Color(0xFFD9468F), Color(0xFF7C8A00), Color(0xFF6B7280),
    )
    private val farbenSepia = listOf(
        Color(0xFF4A6A8F), Color(0xFF9A6418), Color(0xFF7E5A8C), Color(0xFF3F7A72),
        Color(0xFFA84E6A), Color(0xFF6B7020), Color(0xFF7A6E5E),
    )
    val farben: List<Color> get() = if (sepia) farbenSepia else farbenNormal

    fun colorFor(i: Int): Color = farben[Math.floorMod(i, farben.size)]

    // Two-sided scale without gain/loss meaning, for instance for correlation: blue and ocher.
    val blau = Color(0xFF2F7DE1)
    val ocker = Color(0xFFB7791F)

    // Lighter, cheerier shades for Analytics (since 5.92): sky blue, orange, lavender, turquoise, pink, gold, indigo,
    // slate. Same rule: no green and red, at least 3:1 on white and on black.
    private val frohNormal = listOf(
        Color(0xFF3D8BF0), Color(0xFFDB7432), Color(0xFF9B6DE8), Color(0xFF1E9E9E),
        Color(0xFFE4588F), Color(0xFFB8860B), Color(0xFF5B7CF0), Color(0xFF7F8BA0),
    )
    private val frohSepia = listOf(
        Color(0xFF4F75A0), Color(0xFFB3622A), Color(0xFF86609A), Color(0xFF3E827A),
        Color(0xFFB0566F), Color(0xFF9A7414), Color(0xFF5A6698), Color(0xFF857868),
    )
    val froh: List<Color> get() = if (sepia) frohSepia else frohNormal
}

// Text on a color surface: black or white, whichever has more contrast. The limit 0.18 is the
// relative luminance at which both are equally readable.
fun contentColorOn(flaeche: Color): Color = if (flaeche.luminance() > 0.18f) Color.Black else Color.White

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFFFFF),
    onPrimary = Color(0xFF000000),
    secondary = Tr.gray9,
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Tr.elevated,
    onSurfaceVariant = Tr.secondary,
    outline = Tr.gray8,
    outlineVariant = Tr.gray9,
    error = Tr.red,
    surfaceContainer = Tr.elevated,
    surfaceContainerHigh = Tr.gray9,
    surfaceContainerHighest = Tr.gray8,
    surfaceContainerLow = Color(0xFF0D0D0D),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF000000),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Tr.gray1,
    onSecondary = Color(0xFF000000),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF000000),
    surfaceVariant = Tr.gray1,
    onSurfaceVariant = Tr.gray5,
    outline = Tr.gray2,
    outlineVariant = Tr.gray1,
    error = Tr.redHell,
    surfaceContainer = Tr.gray1,
    surfaceContainerHigh = Tr.gray2,
    surfaceContainerHighest = Tr.gray3,
    surfaceContainerLow = Color(0xFFF8F8F9),
)

// Sepia: paper tone, brown text, lines and surfaces in muted brown. Light like Hell (the light theme), just warm.
private val SepiaColors = lightColorScheme(
    primary = Color(Erscheinung.SEPIA_AKZENT),
    onPrimary = Tr.sepiaGrund,
    secondary = Tr.sepiaFlaeche,
    onSecondary = Tr.sepiaText,
    background = Tr.sepiaGrund,
    onBackground = Tr.sepiaText,
    surface = Tr.sepiaGrund,
    onSurface = Tr.sepiaText,
    surfaceVariant = Tr.sepiaFlaeche,
    onSurfaceVariant = Tr.sepiaText2,
    outline = Tr.sepiaHoch,
    outlineVariant = Tr.sepiaFlaeche,
    error = Tr.redSepia,
    surfaceContainer = Tr.sepiaFlaeche,
    surfaceContainerHigh = Tr.sepiaHoch,
    surfaceContainerHighest = Tr.sepiaHoechst,
    surfaceContainerLow = Color(Erscheinung.SEPIA_FLAECHE_NIEDRIG),
)

// Corner radii in one place so that cards, sheets and buttons do not diverge.
object Radius {
    val chip = 100.dp        // Filter pills, action buttons, avatars, fully rounded
    val tile = 16.dp         // Quick access tiles
    val card = 16.dp         // Metric cards, insights
    val sheet = 24.dp
    val logo = 100.dp        // Company logos sit in a round field
    val field = 16.dp        // Input fields, selectors
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

private val Sans = FontFamily.SansSerif

// Wrapping only between whole words, without hyphenation: body text as a paragraph, headings as a title line.
private fun TextStyle.bodyStyle() = copy(hyphens = Hyphens.None, lineBreak = LineBreak.Paragraph)
private fun TextStyle.headerOf() = copy(hyphens = Hyphens.None, lineBreak = LineBreak.Heading)
// Headlines in lists: wrapping only at word boundaries, without hyphenation and without balancing title lines.
internal fun TextStyle.priceHeadline() = copy(hyphens = Hyphens.None, lineBreak = LineBreak.Paragraph)

// Headings large, values bold, additional details small and gray.
private val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = Sans, fontSize = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.4).sp).headerOf(),
    displayMedium = TextStyle(fontFamily = Sans, fontSize = 33.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp).headerOf(),
    displaySmall = TextStyle(fontFamily = Sans, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp).headerOf(),
    headlineLarge = TextStyle(fontFamily = Sans, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp).headerOf(),
    headlineMedium = TextStyle(fontFamily = Sans, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp).headerOf(),
    headlineSmall = TextStyle(fontFamily = Sans, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp).headerOf(),
    titleLarge = TextStyle(fontFamily = Sans, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp).headerOf(),
    titleMedium = TextStyle(fontFamily = Sans, fontSize = 18.sp, fontWeight = FontWeight.SemiBold).headerOf(),
    titleSmall = TextStyle(fontFamily = Sans, fontSize = 16.sp, fontWeight = FontWeight.SemiBold).headerOf(),
    bodyLarge = TextStyle(fontFamily = Sans, fontSize = 17.sp).bodyStyle(),
    bodyMedium = TextStyle(fontFamily = Sans, fontSize = 15.sp).bodyStyle(),
    bodySmall = TextStyle(fontFamily = Sans, fontSize = 14.sp).bodyStyle(),
    labelLarge = TextStyle(fontFamily = Sans, fontSize = 15.sp, fontWeight = FontWeight.SemiBold).bodyStyle(),
    labelMedium = TextStyle(fontFamily = Sans, fontSize = 15.sp, fontWeight = FontWeight.Bold).bodyStyle(),
    labelSmall = TextStyle(fontFamily = Sans, fontSize = 13.sp, fontWeight = FontWeight.Medium).bodyStyle(),
)

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TryfolioTheme(dark: Boolean = true, coloredChart: Boolean = false, sepia: Boolean = false, content: @Composable () -> Unit) {
    // In the light theme green, red, link, yellow and border are darker so that they stay readable on white.
    // Sepia only applies if dark is not selected.
    val papier = sepia && !dark
    androidx.compose.runtime.SideEffect { Kategorie.sepia = papier }
    val base = if (dark)
        Signal(Tr.green, Tr.red, Tr.secondary, Color(0xFFFFFFFF), dark = true, globus = GlobusPalette.DUNKEL)
    else if (papier)
        Signal(
            Tr.greenSepia, Tr.redSepia, Tr.sepiaText2, Tr.sepiaText,
            link = Tr.linkSepia, dark = false, sepia = true, warn = Tr.warnSepia, rand = Tr.randSepia, globus = GlobusPalette.SEPIA,
        )
    else
        Signal(
            Tr.greenHell, Tr.redHell, Tr.gray5, Color(0xFF000000),
            link = Tr.linkHell, dark = false, warn = Tr.warnHell, rand = Tr.randHell, globus = GlobusPalette.HELL,
        )
    // View mode: curve neutral or in green and red.
    val signal = base.copy(coloredLine = coloredChart)

    MaterialTheme(
        colorScheme = if (dark) DarkColors else if (papier) SepiaColors else LightColors,
        typography = AppTypography,
        shapes = AppShapes,
    ) {
        // Everything tappable briefly and evenly lightens when pressed, in the light theme it darkens
        // (Tippflaeche.kt). Whatever in Material components still draws its own ripple gets the same color and strength.
        val tipp = if (dark) TippFarbe(Color.White, gedrueckt = 0.14f, fokus = 0.06f, schwebend = 0.06f)
        else TippFarbe(if (papier) Tr.sepiaText else Color.Black, gedrueckt = 0.10f, fokus = 0.05f, schwebend = 0.05f)
        val ripple = RippleConfiguration(
            color = tipp.farbe,
            rippleAlpha = RippleAlpha(draggedAlpha = tipp.gedrueckt, focusedAlpha = tipp.fokus, hoveredAlpha = tipp.schwebend, pressedAlpha = tipp.gedrueckt),
        )
        CompositionLocalProvider(
            LocalSignal provides signal, LocalRippleConfiguration provides ripple,
            LocalTippFarbe provides tipp, LocalIndication provides TIPP_STANDARD, content = content,
        )
    }
}

private val TIPP_STANDARD = Tippflaeche()
