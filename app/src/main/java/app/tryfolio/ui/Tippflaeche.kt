package app.tryfolio.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.MenuItemColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Tippmass
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

// Central reset signal for all active tap feedbacks in the app (0.84 B27):
// On page changes (opening/closing) pages below the stack stay composed; without a reset
// a pressed or focused tap area can remain visible until one returns.
internal object TippRuecksetzer {
    private val ereignis = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val signale: SharedFlow<Unit> = ereignis

    fun trigger() {
        ereignis.tryEmit(Unit)
    }
}

// Tap feedback of the whole app: an even, semi-transparent surface within the element's bounds that
// briefly fades in and out. No travelling ripple. The theme sets it as LocalIndication, so every
// clickable, selectable and toggleable follows it; whoever sets clip(Form) before them gets the surface in that shape.

// Color and opacity, set by the theme (light: dark surface, dark: light surface).
data class TippFarbe(val farbe: Color, val gedrueckt: Float, val fokus: Float, val schwebend: Float)

val LocalTippFarbe = staticCompositionLocalOf { TippFarbe(Color.White, 0.14f, 0.06f, 0.06f) }

enum class TippForm {
    // The element's whole area
    RECHTECK,
    // Text button without its own surface: rounded field closely around the text
    TEXT,
    // Icon button: circle around the center
    KREIS,
}

// links, rechts and voll apply only to TEXT: links and rechts are the distance the button itself already has between
// edge and text; voll covers the whole height (large font, two lines). ueber applies only to RECHTECK: that far
// the surface extends sideways beyond the element.
data class Tippflaeche(
    val form: TippForm = TippForm.RECHTECK, val links: Dp = TIPP_TEXT_RAND, val rechts: Dp = links, val voll: Boolean = false,
    val ueber: Dp = 0.dp,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = TippKnoten(interactionSource, form, links, rechts, voll, ueber)
}

// That far the surface of a text button extends sideways beyond the text.
val TIPP_TEXT_RAND = 10.dp
private val TIPP_TEXT_ECKE = 10.dp
private val TIPP_TEXT_MIN = 28.dp
private val TIPP_TEXT_MAX = 36.dp
private val TIPP_TEXT_EINZEILIG = 56.dp
private val TIPP_KREIS = 20.dp
private const val TIPP_EIN = 60
private const val TIPP_HALT = 70L
private const val TIPP_AUS = 160
// Safety timeout against stuck press states (e.g. when an external sheet or link intercepts the finger).
private const val TIPP_SICHER_MS = 900L

private class TippKnoten(
    private val quelle: InteractionSource, private val form: TippForm, private val links: Dp, private val rechts: Dp, private val voll: Boolean,
    private val ueber: Dp,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode, PointerInputModifierNode {
    private val deckkraft = Animatable(0f)
    private var druecke = 0
    private var schwebt = false
    private var fokus = false
    private var fingerAktiv = false
    private var ziel = 0f
    private var lauf: Job? = null

    override fun onAttach() {
        druecke = 0; schwebt = false; fokus = false; fingerAktiv = false; ziel = 0f
        coroutineScope.launch {
            deckkraft.snapTo(0f)
            quelle.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> druecke++
                    is PressInteraction.Release, is PressInteraction.Cancel -> druecke = (druecke - 1).coerceAtLeast(0)
                    is HoverInteraction.Enter -> schwebt = true
                    is HoverInteraction.Exit -> schwebt = false
                    is FocusInteraction.Focus -> fokus = true
                    is FocusInteraction.Unfocus -> fokus = false
                    else -> return@collect
                }
                switchTo()
            }
        }
        coroutineScope.launch {
            TippRuecksetzer.signale.collect { switchOffImmediately() }
        }
    }

    override fun onDetach() {
        lauf?.cancel()
        lauf = null
        druecke = 0; schwebt = false; fokus = false; fingerAktiv = false; ziel = 0f
    }

    override fun onReset() {
        lauf?.cancel()
        lauf = null
        druecke = 0; schwebt = false; fokus = false; fingerAktiv = false; ziel = 0f
    }

    // Otherwise the pressed state sticks if the release is never reported (a tap opens a sheet or another
    // page, the press is taken over by a window or a swipe gesture). The pointer itself is the truth:
    // If all fingers are up or the input was cancelled, nothing is pressed any more. Only observes, consumes nothing.
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Final) return
        val aktiv = pointerEvent.changes.any { it.pressed }
        fingerAktiv = aktiv
        if (druecke > 0 && !aktiv) letGo()
    }

    override fun onCancelPointerInput() {
        fingerAktiv = false
        letGo()
    }

    private suspend fun switchOffImmediately() {
        lauf?.cancel()
        lauf = null
        druecke = 0; schwebt = false; fokus = false; fingerAktiv = false; ziel = 0f
        if (deckkraft.value != 0f) deckkraft.snapTo(0f)
    }

    private fun letGo() {
        if (druecke == 0 && !schwebt) return
        druecke = 0
        schwebt = false
        switchTo()
    }

    private fun switchTo() {
        val f = currentValueOf(LocalTippFarbe)
        val vorher = ziel
        val neu = Tippmass.pressOpacity(druecke > 0, fokus, schwebt, f.gedrueckt, f.fokus, f.schwebend)
        if (neu == vorher) return
        ziel = neu
        lauf?.cancel()
        lauf = coroutineScope.launch {
            if (neu < vorher) {
                // A short tap reports press and release almost at the same time: first fade in fully and keep it
                // briefly, otherwise nothing would be seen.
                if (deckkraft.value < vorher) {
                    deckkraft.animateTo(vorher, tween(TIPP_EIN))
                    delay(TIPP_HALT)
                }
                deckkraft.animateTo(neu, tween(TIPP_AUS))
            } else {
                deckkraft.animateTo(neu, tween(TIPP_EIN))
                if (druecke > 0) {
                    delay(TIPP_SICHER_MS)
                    if (druecke > 0 && !fingerAktiv) letGo()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val a = deckkraft.value
        if (a <= 0f) return
        val farbe = currentValueOf(LocalTippFarbe).farbe
        when (form) {
            TippForm.RECHTECK -> {
                val u = ueber.toPx()
                if (u == 0f) drawRect(farbe, alpha = a) else drawRect(farbe, Offset(-u, 0f), Size(size.width + 2 * u, size.height), alpha = a)
            }
            TippForm.TEXT -> {
                val r = Tippmass.textArea(
                    size.width, size.height, links.toPx(), rechts.toPx(),
                    TIPP_TEXT_RAND.toPx(), TIPP_TEXT_MIN.toPx(), TIPP_TEXT_MAX.toPx(), if (voll) 0f else TIPP_TEXT_EINZEILIG.toPx(),
                )
                val ecke = TIPP_TEXT_ECKE.toPx()
                drawRoundRect(farbe, Offset(r[0], r[1]), Size(r[2] - r[0], r[3] - r[1]), CornerRadius(ecke, ecke), alpha = a)
            }
            TippForm.KREIS -> drawCircle(farbe, Tippmass.circleRadius(size.width, size.height, TIPP_KREIS.toPx()), alpha = a)
        }
    }
}

// Tappable text without its own surface (link, text button): the feedback is a rounded field closely around the
// text, even if the tap area itself is larger. links and rechts: distance that the following padding call
// puts between edge and text (0.dp if the text is at the edge of the tap area).
fun Modifier.textClick(
    links: Dp = TIPP_TEXT_RAND, rechts: Dp = links, voll: Boolean = false,
    enabled: Boolean = true, role: Role? = null, onClickLabel: String? = null, onClick: () -> Unit,
): Modifier = clickable(
    interactionSource = null, indication = Tippflaeche(TippForm.TEXT, links, rechts, voll),
    enabled = enabled, onClickLabel = onClickLabel, role = role, onClick = onClick,
)

// Row in a horizontally indented area (column with margin, card, tinted field): the feedback extends
// sideways beyond the row up to the screen edge or up to the clipped shape of the card, instead of standing as
// a box between the margins. ueber is the margin of the area; in clipped cards it may be larger.
fun Modifier.rowClick(
    ueber: Dp = 20.dp, enabled: Boolean = true, role: Role? = null, onClickLabel: String? = null, onClick: () -> Unit,
): Modifier = clickable(
    interactionSource = null, indication = Tippflaeche(ueber = ueber),
    enabled = enabled, onClickLabel = onClickLabel, role = role, onClick = onClick,
)

// The three Material buttons of the app with the same feedback. They carry the names of the Material components and
// apply in the package ui without import; files outside import them from here. Material's ripple is switched off
// in them, size and tap area stay those of Material.

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(), content: @Composable () -> Unit,
) {
    val quelle = remember { MutableInteractionSource() }
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        androidx.compose.material3.IconButton(
            onClick = onClick, modifier = modifier.indication(quelle, TIPP_SYMBOL), enabled = enabled,
            colors = colors, interactionSource = quelle, content = content,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape = ButtonDefaults.textShape, colors: ButtonColors = ButtonDefaults.textButtonColors(),
    elevation: ButtonElevation? = null, border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding, content: @Composable RowScope.() -> Unit,
) {
    val quelle = remember { MutableInteractionSource() }
    val anzeige = remember(contentPadding) {
        Tippflaeche(TippForm.TEXT, contentPadding.calculateLeftPadding(LayoutDirection.Ltr), contentPadding.calculateRightPadding(LayoutDirection.Ltr))
    }
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        androidx.compose.material3.TextButton(
            onClick = onClick, modifier = modifier.indication(quelle, anzeige), enabled = enabled, shape = shape, colors = colors,
            elevation = elevation, border = border, contentPadding = contentPadding, interactionSource = quelle, content = content,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DropdownMenuItem(
    text: @Composable () -> Unit, onClick: () -> Unit, modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null, trailingIcon: @Composable (() -> Unit)? = null, enabled: Boolean = true,
    colors: MenuItemColors = MenuDefaults.itemColors(), contentPadding: PaddingValues = MenuDefaults.DropdownMenuItemContentPadding,
) {
    val quelle = remember { MutableInteractionSource() }
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        androidx.compose.material3.DropdownMenuItem(
            text = text, onClick = onClick, modifier = modifier.indication(quelle, TIPP_ZEILE), leadingIcon = leadingIcon,
            trailingIcon = trailingIcon, enabled = enabled, colors = colors, contentPadding = contentPadding, interactionSource = quelle,
        )
    }
}

private val TIPP_SYMBOL = Tippflaeche(TippForm.KREIS)
private val TIPP_ZEILE = Tippflaeche(TippForm.RECHTECK)
