package app.tryfolio.ui

import androidx.compose.foundation.combinedClickable
import app.tryfolio.plattform.horizontalMouseScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.roundToInt

// Tab bar above a pager. The white pill moves proportionally to the new tab while swiping
// and adjusts its width. The text lies in two layers, light on the gray pills and dark
// in the white pill, clipped to its shape. So every letter stays readable, even when the
// pill is halfway over a tab. The bar scrolls along so that the tab with its left
// neighbor is in view.
@Composable
fun TrackingTabs(
    anzahl: Int,
    pager: PagerState,
    titel: (Int) -> String,
    modifier: Modifier = Modifier,
    zusatz: (Int) -> String? = { null },
    langDruecken: ((Int) -> Unit)? = null,
    menue: (@Composable (Int) -> Unit)? = null,
    onClick: (Int) -> Unit,
) = TrackingTabs(anzahl, { pager.currentPage + pager.currentPageOffsetFraction }, titel, modifier, zusatz, langDruecken = langDruecken, menue = menue, onClick = onClick)

// For every stand with a fraction.
// klein: smaller pills for a second bar below a heading.
// langDruecken: long press on a tab, menue: its menu, anchored in the pill.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TrackingTabs(
    anzahl: Int,
    stand: () -> Float,
    titel: (Int) -> String,
    modifier: Modifier = Modifier,
    zusatz: (Int) -> String? = { null },
    klein: Boolean = false,
    langDruecken: ((Int) -> Unit)? = null,
    menue: (@Composable (Int) -> Unit)? = null,
    // Lies inside before the bar's scrolling and gets swipe gestures first (swiping over the tabs pages the pager).
    wischen: Modifier = Modifier,
    onClick: (Int) -> Unit,
) {
    val aktuell = rememberUpdatedState(stand)
    val scroll = rememberScrollState()
    // Position and width of each pill in pixels, relative to the bar's content
    val lagen = remember { mutableStateMapOf<Int, Triple<Float, Float, Float>>() }
    val grau = MaterialTheme.colorScheme.surfaceContainerHigh
    val weiss = MaterialTheme.colorScheme.onSurface
    val schriftAus = MaterialTheme.colorScheme.onSurface
    val schriftAn = MaterialTheme.colorScheme.surface
    val radius = with(LocalDensity.current) { Radius.chip.toPx() }

    fun stateOf(): Float = aktuell.value().coerceIn(0f, (anzahl - 1).coerceAtLeast(0).toFloat())
    val schrift = if (klein) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleSmall
    val innen = if (klein) Modifier.padding(horizontal = 14.dp, vertical = 8.dp) else Modifier.padding(horizontal = 18.dp, vertical = 11.dp)

    // Read only in draw lambdas.
    fun pillBounds(): Rect? {
        if (lagen.isEmpty()) return null
        val f = stateOf()
        val i = floor(f).toInt().coerceIn(0, anzahl - 1)
        val j = (i + 1).coerceAtMost(anzahl - 1)
        val t = f - i
        val a = lagen[i] ?: return null
        val b = lagen[j] ?: a
        val x = a.first + (b.first - a.first) * t
        val w = a.second + (b.second - a.second) * t
        return Rect(Offset(x, 0f), Size(w, a.third))
    }

    // Width of the visible area: the selected tab is always fully in view, even if it does not fit together with its left
    // neighbor (two wide tabs like "Portfolio Performance" and "Dividendenkalender").
    val sichtbar = remember { mutableIntStateOf(0) }
    val rand = with(LocalDensity.current) { 20.dp.toPx() }
    LaunchedEffect(anzahl) {
        snapshotFlow { Triple(stateOf(), lagen.toMap(), sichtbar.intValue) }.collect { (f, l, breite) ->
            if (l.isEmpty()) return@collect
            val i = floor(f).toInt().coerceIn(0, anzahl - 1)
            val j = (i + 1).coerceAtMost(anzahl - 1)
            val t = f - i
            fun targetOf(k: Int): Float {
                val links = l[(k - 1).coerceAtLeast(0)]?.first ?: 0f
                val a = l[k] ?: return links
                if (breite <= 0) return links
                // right end of the pill plus margin must be in view, the left end takes priority
                val rechts = a.first + a.second + 2 * rand - breite
                return minOf(maxOf(links, rechts), a.first)
            }
            val z = targetOf(i) + (targetOf(j) - targetOf(i)) * t
            scroll.scrollTo(z.roundToInt().coerceIn(0, scroll.maxValue))
        }
    }

    val texte = List(anzahl) { k -> zusatz(k)?.let { "${titel(k)}  $it" } ?: titel(k) }
    Box(
        modifier
            .fillMaxWidth()
            .onSizeChanged { sichtbar.intValue = it.width }
            // Subtle edge fade as a scroll hint while further pills lie to the left or right
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                val fadeW = 28.dp.toPx().coerceAtMost(size.width * 0.25f)
                if (fadeW > 0f && scroll.canScrollForward) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Black, Color.Transparent),
                            startX = size.width - fadeW,
                            endX = size.width,
                        ),
                        topLeft = Offset(size.width - fadeW, 0f),
                        size = Size(fadeW, size.height),
                        blendMode = BlendMode.DstIn,
                    )
                }
                if (fadeW > 0f && scroll.canScrollBackward) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, Color.Black),
                            startX = 0f,
                            endX = fadeW,
                        ),
                        topLeft = Offset.Zero,
                        size = Size(fadeW, size.height),
                        blendMode = BlendMode.DstIn,
                    )
                }
            }
            .horizontalMouseScroll(scroll)
            .then(wischen),
    ) {
        // Layer 1: gray pills with light text, tappable
        Row(
            Modifier
                .padding(horizontal = 20.dp)
                .drawBehind { lagen.forEach { (_, l) -> drawRoundRect(grau, Offset(l.first, 0f), Size(l.second, l.third), CornerRadius(radius, radius)) } },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            texte.forEachIndexed { k, text ->
                Box(
                    Modifier
                        .onPlaced { c ->
                            val neu = Triple(c.positionInParent().x, c.size.width.toFloat(), c.size.height.toFloat())
                            if (lagen[k] != neu) lagen[k] = neu
                        }
                        .clip(RoundedCornerShape(Radius.chip))
                        .combinedClickable(role = Role.Tab, onLongClick = langDruecken?.let { f -> { f(k) } }, onClick = { onClick(k) })
                        .then(innen),
                ) {
                    Text(text, style = schrift, color = schriftAus)
                    menue?.invoke(k)
                }
            }
        }
        // Layer 2: white pill with dark text, clipped to the pill, same arrangement as layer 1
        Row(
            Modifier
                .clearAndSetSemantics { }
                .padding(horizontal = 20.dp)
                .drawWithContent {
                    val p = pillBounds() ?: return@drawWithContent
                    val form = Path().apply { addRoundRect(RoundRect(p, CornerRadius(radius, radius))) }
                    clipPath(form) {
                        drawRect(weiss, p.topLeft, p.size)
                        this@drawWithContent.drawContent()
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            texte.forEach { text ->
                Box(innen) {
                    Text(text, style = schrift, color = schriftAn)
                }
            }
        }
    }
}
