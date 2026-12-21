package app.tryfolio.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.plattform.Plattform
import app.tryfolio.plattform.mouseSwipe
import app.tryfolio.plattform.BackButtonHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.data.PlanInterval
import app.tryfolio.data.TxType
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.QuellenZustimmungTexte
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.unit.lerp as lerpDp

// Quick guide: first an overview, then images in which a drawn finger demonstrates the operation.
// Appears once after setup and can be opened again in the profile.
// systemInsets: the page lies outside the Scaffold and keeps clear of the system bars itself.
@Composable
fun GuideScreen(
    initial: String,
    systemInsets: Boolean = false,
    // For the button that loads all filings in advance; without it the button is missing.
    state: app.tryfolio.AppState? = null,
    onDone: () -> Unit,
) {
    val pages = if (Plattform.desktop) S.guidePagesDesktop else S.guidePages
    // Page 0 is the overview, then the images
    // Page 0 is the overview, then the images, at the end the page on the data sources (consent, B29)
    val pager = rememberPagerState(initialPage = 0) { pages.size + 2 }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == pages.size + 1
    val letter = initial.take(1).ifBlank { "T" }.uppercase()

    BackButtonHandler {
        if (pager.currentPage > 0) scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } else onDone()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .then(if (systemInsets) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 24.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(S.guideTitle, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (!last) {
                Text(
                    S.guideSkip,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.textClick(12.dp, onClick = onDone).padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
        HorizontalPager(state = pager, beyondViewportPageCount = 1, modifier = Modifier.weight(1f).fillMaxWidth().mouseSwipe(pager), verticalAlignment = Alignment.Top) { seite ->
            if (seite == 0) {
                Ueberblick(state)
                return@HorizontalPager
            }
            if (seite == pages.size + 1) {
                SourcesGuidePage(state, aktiv = pager.currentPage == seite)
                return@HorizontalPager
            }
            val page = seite - 1
            val rollen = rememberScrollState()
            Column(Modifier.fillMaxSize().fadeBottom(rollen).verticalScroll(rollen).padding(horizontal = 24.dp)) {
                // Real screenshot of the app, otherwise the drawn operation
                // The profile photo shows a sample name, date and euro amounts of another device: there the drawn operation is shown
                // with the user's own initial (round 9a, E1 2000)
                GuidePhoto(GUIDE_FOTOS.getOrNull(page)?.takeIf { it != "profil" }, Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(0.66f)) {
                    if (hasDrawing(page)) GuideFrame { Illustration(page, active = pager.currentPage == seite, letter = letter) }
                }
                Text(pages[page].first, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 26.dp))
                Text(
                    pages[page].second,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp, bottom = 16.dp),
                )
                // Preloading the filings: only on the last page, not right at start
                if (page == pages.size - 1 && state != null && state.copy != null) NotificationsUpfront(state)
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center) {
            repeat(pages.size + 2) { i ->
                val on = i == pager.currentPage
                Box(
                    Modifier
                        .padding(horizontal = 3.dp)
                        .size(width = if (on) 18.dp else 6.dp, height = 6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)),
                )
            }
        }
        FloatingPill(
            label = if (last) S.letsGo else S.next,
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
        ) {
            if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
        }
    }
}

// First page: everything the app can do, by area.
@Composable
private fun Ueberblick(state: app.tryfolio.AppState?) {
    val rollen = rememberScrollState()
    Column(Modifier.fillMaxSize().fadeBottom(rollen).verticalScroll(rollen).padding(horizontal = 24.dp)) {
        Text(S.guideAllesTitel, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 8.dp))
        if (S.guideAllesText.isNotBlank()) Text(
            S.guideAllesText,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
        ) else Spacer(Modifier.height(8.dp))
        S.guideFeatures(widgets = app.tryfolio.plattform.Widgets.verfuegbar, bildschutz = app.tryfolio.plattform.bildschutzMoeglich).forEachIndexed { i, (titel, text) ->
            // The text is there; a tap shows the long photo
            var offen by remember { mutableStateOf(false) }
            // If the image cannot be loaded, the arrow disappears instead of staying without effect
            var bildFehlt by remember { mutableStateOf(false) }
            val bringer = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
            val foto = UEBERBLICK_FOTOS.getOrNull(i)?.takeIf { Plattform.webAnsicht && !Plattform.desktop && !bildFehlt }
            androidx.compose.runtime.LaunchedEffect(offen) {
                if (offen) { kotlinx.coroutines.delay(250); runCatching { bringer.bringIntoView() } }
            }
            Row(Modifier.fillMaxWidth().then(if (foto != null) Modifier.clickable { offen = !offen } else Modifier).padding(vertical = 10.dp)) {
                Box(
                    Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) { Text("${i + 1}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(titel, style = MaterialTheme.typography.titleSmall)
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                    if (offen && foto != null) GuidePhoto(foto, Modifier.padding(top = 10.dp).fillMaxWidth(0.72f).then(Modifier.bringIntoViewRequester(bringer))) { androidx.compose.runtime.LaunchedEffect(Unit) { bildFehlt = true; offen = false } }
                }
                if (foto != null) {
                    Spacer(Modifier.width(8.dp))
                    ExpandArrow(offen)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

// Last page: data sources requiring consent, one switch per source; turning it on shows the notice to confirm.
@Composable
private fun SourcesGuidePage(state: app.tryfolio.AppState?, aktiv: Boolean) {
    val rollen = rememberScrollState()
    androidx.compose.runtime.LaunchedEffect(aktiv) { if (aktiv) state?.markSourceNoteSeen() }
    val yahoo = app.tryfolio.engine.Quellenrang.quelle(app.tryfolio.engine.Quellenrang.Q.YAHOO)
    Column(Modifier.fillMaxSize().fadeBottom(rollen).verticalScroll(rollen).padding(horizontal = 24.dp)) {
        Text(QuellenZustimmungTexte.t("guide.titel"), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 26.dp))
        Text(
            QuellenZustimmungTexte.t("guide.text"), style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp, bottom = 16.dp),
        )
        if (yahoo != null) ConsentRow(yahoo)
        // Transcript package: only with a button, never by itself
        if (state != null) TranscriptPackCard(state, Modifier.padding(top = 12.dp, bottom = 4.dp))
        Text(QuellenZustimmungTexte.t("guide.weitere"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
        app.tryfolio.engine.Quellenwahl.consentSources().filter { it.schluessel != app.tryfolio.engine.Quellenrang.Q.YAHOO }.forEach { ConsentRow(it) }
        Spacer(Modifier.height(16.dp))
    }
}

// Card for preloading all filings of the House of Representatives, with progress.
@Composable
private fun NotificationsUpfront(state: app.tryfolio.AppState) {
    val stand by state.meldungenStand.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        Text(S.guideMeldungenTitel, style = MaterialTheme.typography.titleSmall)
        Text(S.guideMeldungenText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
        val s = stand
        when {
            s == null -> FloatingPill(S.guideMeldungenLaden, modifier = Modifier.fillMaxWidth()) { state.startReadingAllFilings() }
            s.fertig -> Text(S.guideFilingsDone(s.gesamt), style = MaterialTheme.typography.bodyMedium)
            else -> Text(S.guideFilingsLoading(s.gelesen, s.gesamt), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// Real screenshots

// Photos for the image pages of the quick guide, in the order of Strings.guidePages. They are the four pages with
// drawn operation; everything else is in the overview.
internal val GUIDE_FOTOS = listOf<String?>("start_raster", "suche", "kaufen", "profil")

// Photos for the sections of the overview, in the order of app.tryfolio.i18n.Strings.guideFeatures; widgets without photo.
internal val UEBERBLICK_FOTOS = listOf<String?>(
    "start_raster", "sparplaene", "entdecken", "aktie", "indikatoren", "aktie_werkzeuge", "behoerden", "heatmap", "trends", null, null, null, null,
    "analytics", "aktienfinder", "copytrading", "rangliste", "prognose", null, "wissen", "rueckblick", "zugaenge", null, null, null, "sicherheit",
)

// Aspect ratio of the photos (phone with 1080 x 2400 pixels).
private const val FOTO_SEITE = 0.45f

// Screenshot of the Android app from the bundled files (assets/anleitung/<sprache>/<name>.webp, generated by the
// „Anleitungsbilder“ (Guide images) workflow in the emulator). On desktop and in the browser, without name or if the file is missing,
// ersatz is shown instead.
@Composable
private fun GuidePhoto(name: String?, modifier: Modifier = Modifier, ersatz: @Composable () -> Unit) {
    var fehlt by remember(name) { mutableStateOf(name == null || !Plattform.webAnsicht || Plattform.desktop) }
    if (fehlt || name == null) { ersatz(); return }
    val sprache = if (I18n.lang == app.tryfolio.data.Lang.EN) "en" else "de"
    val form = RoundedCornerShape(18.dp)
    Box(
        modifier.aspectRatio(FOTO_SEITE).clip(form).background(MaterialTheme.colorScheme.background)
            .border(1.dp, MaterialTheme.colorScheme.outline, form).clearAndSetSemantics { },
    ) {
        app.tryfolio.plattform.LogoImage(
            "asset:anleitung/$sprache/$name.webp", null, Modifier.fillMaxSize(), androidx.compose.ui.layout.ContentScale.Crop,
            onSuccess = {}, onError = { fehlt = true },
        )
    }
}

// Frame and time

// The „screen“ in the image: black like the app, with a fine border.
@Composable
private fun GuideFrame(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(330.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.background)
            .border(1.5.dp, MaterialTheme.colorScheme.outline, shape)
            // Image only: title and text below say the same, screen readers skip it
            .clearAndSetSemantics { },
    ) { content() }
}

@Composable
private fun Illustration(page: Int, active: Boolean, letter: String) {
    when (GUIDE_FOTOS.getOrNull(page)) {
        "start_raster" -> PortfolioIllustration(active, letter)
        "suche" -> SearchIllustration(active)
        "kaufen" -> BuyIllustration(active)
        "profil" -> ProfileIllustration(active, letter)
    }
}

// Pages with a drawn substitute image when there is no photo.
private fun hasDrawing(page: Int) = GUIDE_FOTOS.getOrNull(page) in setOf("start_raster", "suche", "kaufen", "profil")

// Running time from 0 to 1 in a loop; stands still while the image is not visible.
@Composable
private fun loop(active: Boolean, ms: Int): Float {
    val transition = rememberInfiniteTransition(label = "anleitung")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(ms, easing = LinearEasing), RepeatMode.Restart),
        label = "zeit",
    )
    return if (active) t else 0f
}

// Share from 0 to 1 between a and b.
private fun segmentProgress(t: Float, a: Float, b: Float): Float = ((t - a) / (b - a)).coerceIn(0f, 1f)

private fun ease(x: Float): Float = FastOutSlowInEasing.transform(x)

// 1 between a and b, briefly faded in and out at the edges.
private fun isShown(t: Float, a: Float, b: Float): Float = minOf(segmentProgress(t, a, a + 0.04f), 1f - segmentProgress(t, b - 0.04f, b))

// Pressure when tapping: rises between a and b and falls again.
private fun assignmentPressure(t: Float, a: Float, b: Float): Float {
    val x = segmentProgress(t, a, b)
    return if (x <= 0f || x >= 1f) 0f else 1f - kotlin.math.abs(2f * x - 1f)
}

// Building blocks

@Composable
private fun Mini(text: String, size: Int, weight: FontWeight = FontWeight.Normal, color: Color = Color.Unspecified, modifier: Modifier = Modifier) {
    ShrinkingText(
        text,
        style = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = size.sp, fontWeight = weight),
        color = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else color,
        modifier = modifier,
    )
}

@Composable
private fun FingerDot(alpha: Float, modifier: Modifier = Modifier, press: Float = 0f) {
    if (alpha <= 0f) return
    val c = MaterialTheme.colorScheme.onSurface
    Box(
        modifier
            .size(34.dp)
            .graphicsLayer {
                this.alpha = alpha
                val s = 1f - 0.2f * press
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(c.copy(alpha = 0.25f))
            .border(2.dp, c.copy(alpha = 0.85f), CircleShape),
    )
}

// Places the fingertip centered on an element.
@Composable
private fun TapAnimation(alpha: Float, press: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier, contentAlignment = Alignment.Center) {
        content()
        FingerDot(alpha, press = press)
    }
}

@Composable
private fun MiniAvatar(letter: String, size: Dp = 30.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) { Mini(letter, (size.value * 0.4f).toInt(), FontWeight.Bold, MaterialTheme.colorScheme.onSurface) }
}

@Composable
private fun MiniLogo(letter: String, bg: Color, fg: Color, size: Dp = 30.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Mini(letter, (size.value * 0.42f).toInt(), FontWeight.Bold, fg)
    }
}

@Composable
private fun MiniPill(label: String, modifier: Modifier = Modifier, filled: Boolean = true, icon: ImageVector? = null) {
    val bg = if (filled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerHigh
    val fg = if (filled) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface
    Row(
        modifier.height(36.dp).clip(RoundedCornerShape(Radius.chip)).background(bg).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Mini(label, 12, FontWeight.SemiBold, fg, Modifier.weight(1f))
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun MiniTile(title: String, value: String?, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        Mini(title, 11, FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        if (value != null) {
            Mini(value, 14, FontWeight.Bold, MaterialTheme.colorScheme.onSurface)
        } else {
            Box(Modifier.size(18.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                PlusGlyph(size = 8.dp, color = MaterialTheme.colorScheme.onSurface, stroke = 1.6.dp)
            }
        }
    }
}

@Composable
private fun MiniRow(label: String, value: String, valueColor: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Mini(label, 13, FontWeight.Medium, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
        Mini(value, 13, FontWeight.SemiBold, valueColor)
    }
}

// Reference „Analytics“ with a drawn arrow instead of a text character.
@Composable
private fun MiniAnalytics(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Mini(S.analytics, 12)
        Spacer(Modifier.width(4.dp))
        ChevronRight()
    }
}

@Composable
private fun MiniSegment(items: List<String>, selected: Int) {
    Row(Modifier.clip(RoundedCornerShape(Radius.chip)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(3.dp)) {
        items.forEachIndexed { i, s ->
            val on = i == selected
            Box(
                Modifier.clip(RoundedCornerShape(Radius.chip))
                    .background(if (on) MaterialTheme.colorScheme.onSurface else Color.Transparent)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) { Mini(s, 11, FontWeight.SemiBold, if (on) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

private val KURVE = listOf(0.70f, 0.64f, 0.68f, 0.57f, 0.61f, 0.50f, 0.54f, 0.42f, 0.47f, 0.36f, 0.39f, 0.27f, 0.31f, 0.20f)

// Price history that builds up from left to right with progress.
@Composable
private fun MiniChart(modifier: Modifier, progress: Float = 1f) {
    val color = LocalSignal.current.line
    Canvas(modifier) {
        val path = Path()
        KURVE.forEachIndexed { i, v ->
            val x = size.width * i / (KURVE.size - 1)
            val y = size.height * v
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        clipRect(right = size.width * progress) {
            drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

// Header of a security page with price and chart (images „Kaufen“ and „Wischen“, Buying and Swiping).
@Composable
private fun MiniInstrument(chart: Float) {
    val signal = LocalSignal.current
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MiniLogo("A", MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.surface)
            Spacer(Modifier.width(10.dp))
            Column {
                Mini("Apple Inc.", 14, FontWeight.SemiBold, MaterialTheme.colorScheme.onSurface)
                Mini("AAPL", 11)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Mini(Fmt.parseEuroAmount(214.32), 22, FontWeight.Bold, MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(8.dp))
            Mini(Fmt.signedPct(1.24), 12, FontWeight.SemiBold, signal.up, Modifier.padding(bottom = 4.dp))
        }
        MiniChart(Modifier.fillMaxWidth().height(88.dp).padding(vertical = 10.dp), chart)
    }
}

// The images

// Tiles one below the other: two per row, compact with the value on the right.
@Composable
private fun MiniTileGrid() {
    @Composable
    fun Kachel(titel: String, wert: String?, m: Modifier) {
        Row(
            m.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Mini(titel, 11, FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (wert != null) { if (wert.isNotEmpty()) Mini(wert, 12, FontWeight.Bold, MaterialTheme.colorScheme.onSurface) }
            else PlusGlyph(size = 8.dp, color = MaterialTheme.colorScheme.onSurface, stroke = 1.6.dp)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Kachel(S.watchlist, "3", Modifier.weight(1f)); Kachel(S.news, "4", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Kachel(S.maerkteTitel, "", Modifier.weight(1f)); Kachel(S.orders, null, Modifier.weight(1f))
        }
    }
}

// 1: Portfolio and Cash lie side by side, one swipe switches. Below the chart the positions, then the tiles.
@Composable
private fun PortfolioIllustration(active: Boolean, letter: String) {
    val t = loop(active, 4400)
    val hin = ease(segmentProgress(t, 0.14f, 0.38f))
    val zurueck = ease(segmentProgress(t, 0.62f, 0.86f))
    val pos = hin - zurueck
    val on = MaterialTheme.colorScheme.onSurface
    val off = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mini(S.portfolio, 19, FontWeight.Bold, lerpColor(on, off, pos))
                Spacer(Modifier.width(10.dp))
                Mini(S.cash, 19, FontWeight.Bold, lerpColor(off, on, pos))
                Spacer(Modifier.weight(1f))
                MiniAvatar(letter)
            }
            Spacer(Modifier.height(12.dp))
            val panel = w - 36.dp
            Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                Column(Modifier.width(panel).fillMaxHeight().offset(x = -panel * pos)) {
                    MiniAnalytics(Modifier.align(Alignment.End))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Mini(Fmt.parseEuroAmount(10_482.17), 24, FontWeight.Bold, on)
                        Spacer(Modifier.width(8.dp))
                        Mini(Fmt.signedPct(4.82), 12, FontWeight.SemiBold, signal.up, Modifier.padding(bottom = 4.dp))
                    }
                    MiniChart(Modifier.fillMaxWidth().height(56.dp).padding(vertical = 10.dp))
                    MiniTileGrid()
                }
                Column(Modifier.width(panel).fillMaxHeight().offset(x = panel * (1f - pos))) {
                    Mini(S.available, 12)
                    Mini(Fmt.parseEuroAmount(40_063.20), 24, FontWeight.Bold, on)
                    Spacer(Modifier.height(12.dp))
                    MiniRow(S.txLabel(TxType.INTEREST), Fmt.signedEuro(64.20), signal.up)
                    MiniRow(S.txLabel(TxType.BUY) + "  Apple", Fmt.parseEuroAmount(-10_001.00), on)
                    MiniRow(S.txLabel(TxType.DEPOSIT), Fmt.signedEuro(50_000.0), signal.up)
                }
            }
            Row(Modifier.padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // As in the app: on Portfolio „Handeln“ (Trade), on Cash „Investieren“ (Invest) and „Ueberweisung“ (Transfer)
                MiniPill(if (pos < 0.5f) S.handeln else S.invest, Modifier.weight(1f), icon = Icons.Filled.Search)
                if (pos >= 0.5f) MiniPill(S.transfer, Modifier.weight(1f), icon = Icons.Filled.SwapVert)
            }
        }
        // Finger: swipe to the left, later back again
        val x = if (t < 0.5f) lerpDp(w * 0.78f, w * 0.22f, hin) else lerpDp(w * 0.22f, w * 0.78f, zurueck)
        val alpha = maxOf(isShown(t, 0.10f, 0.42f), isShown(t, 0.58f, 0.90f))
        FingerDot(alpha, modifier = Modifier.offset(x - 17.dp, h * 0.56f - 17.dp))
    }
}

// 2: The search shows hits for „App“, one is tapped; then from the start: open search, type, hits.
@Composable
private fun SearchIllustration(active: Boolean) {
    // The loop starts at the hits so that sample stocks are visible immediately; without motion
    // (page not visible) the hits are shown as well
    val roh = loop(active, 5200)
    val t = if (active) (roh + 0.62f) % 1f else 0.62f
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h = maxHeight
        Column(Modifier.fillMaxSize().padding(18.dp)) {
            Mini(S.portfolio, 19, FontWeight.Bold, MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(12.dp))
            MiniAnalytics(Modifier.align(Alignment.End))
            Mini(Fmt.parseEuroAmount(0.0), 24, FontWeight.Bold, MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f))
            TapAnimation(isShown(t, 0.08f, 0.24f), assignmentPressure(t, 0.13f, 0.21f), Modifier.fillMaxWidth()) {
                MiniPill(S.handeln, Modifier.fillMaxWidth(), icon = Icons.Filled.Search)
            }
        }
        val rein = ease(segmentProgress(t, 0.22f, 0.34f))
        val weg = segmentProgress(t, 0.94f, 1f)
        if (rein > 0f) {
            Column(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = (1f - rein) * h.toPx()
                        alpha = 1f - weg
                    }
                    .background(MaterialTheme.colorScheme.background)
                    .padding(18.dp),
            ) {
                val zeichen = (segmentProgress(t, 0.36f, 0.52f) * 3.99f).toInt()
                val cursor = if ((t * 12f).toInt() % 2 == 0) 1f else 0f
                Row(
                    Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(Radius.chip))
                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Mini("App".take(zeichen), 14, FontWeight.Medium, MaterialTheme.colorScheme.onSurface)
                    Box(Modifier.padding(start = 1.dp).size(1.5.dp, 16.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = cursor)))
                }
                Column(Modifier.padding(top = 10.dp).graphicsLayer { alpha = segmentProgress(t, 0.48f, 0.54f) }) {
                    TapAnimation(isShown(t, 0.62f, 0.80f), assignmentPressure(t, 0.66f, 0.74f), Modifier.fillMaxWidth()) {
                        Treffer("A", MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.surface, "Apple Inc.", "AAPL", Fmt.parseEuroAmount(214.32))
                    }
                    Treffer("A", Color(0xFF2B6CB0), Color.White, "Applied Materials", "AMAT", Fmt.parseEuroAmount(168.10))
                    Treffer("A", Color(0xFF6B46C1), Color.White, "AppLovin", "APP", Fmt.parseEuroAmount(312.45))
                }
            }
        }
    }
}

@Composable
private fun Treffer(letter: String, bg: Color, fg: Color, name: String, sub: String, price: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        MiniLogo(letter, bg, fg)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Mini(name, 13, FontWeight.SemiBold, MaterialTheme.colorScheme.onSurface)
            Mini(sub, 11)
        }
        Mini(price, 13, FontWeight.Medium, MaterialTheme.colorScheme.onSurface)
    }
}

// 3: Buy opens the order, an amount is entered.
@Composable
private fun BuyIllustration(active: Boolean) {
    val t = loop(active, 5400)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h = maxHeight
        Column(Modifier.fillMaxSize().padding(18.dp)) {
            MiniInstrument(chart = segmentProgress(t, 0.0f, 0.2f).let { if (active) it else 1f })
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniPill(S.sell, Modifier.weight(1f), filled = false)
                TapAnimation(isShown(t, 0.14f, 0.30f), assignmentPressure(t, 0.19f, 0.27f), Modifier.weight(1f)) {
                    MiniPill(S.buy, Modifier.fillMaxWidth())
                }
            }
        }
        val rein = ease(segmentProgress(t, 0.30f, 0.42f)) * (1f - ease(segmentProgress(t, 0.92f, 1f)))
        if (rein > 0f) {
            val betrag = listOf(0.0, 5.0, 50.0, 500.0)[(segmentProgress(t, 0.46f, 0.62f) * 3.99f).toInt()]
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(h * 0.68f)
                    .graphicsLayer { translationY = (1f - rein) * size.height }
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Box(
                    Modifier.align(Alignment.CenterHorizontally).size(32.dp, 4.dp).clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)),
                )
                Spacer(Modifier.height(10.dp))
                Mini(S.buy + "  Apple", 15, FontWeight.Bold, MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(10.dp))
                MiniSegment(listOf(S.amount, S.piecesLabel), 0)
                Mini(Fmt.parseEuroAmount(betrag, 0), 30, FontWeight.Bold, MaterialTheme.colorScheme.onSurface, Modifier.padding(vertical = 8.dp))
                MiniSegment(listOf(S.market, S.limit, S.stop), 0)
                Spacer(Modifier.weight(1f))
                TapAnimation(isShown(t, 0.70f, 0.86f), assignmentPressure(t, 0.75f, 0.83f), Modifier.fillMaxWidth()) {
                    MiniPill(S.next, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

private fun monthOf(i: Int): String =
    java.time.Month.of(i + 1).getDisplayName(java.time.format.TextStyle.SHORT, I18n.locale).trimEnd('.')

// 6: The initial at the top right opens the profile with everything else; the circle grows to its place in the profile.
@Composable
private fun ProfileIllustration(active: Boolean, letter: String) {
    val t = loop(active, 5000)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val rein = ease(segmentProgress(t, 0.26f, 0.38f)) * (1f - segmentProgress(t, 0.92f, 1f))
        Column(Modifier.fillMaxSize().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mini(S.portfolio, 19, FontWeight.Bold, MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.width(10.dp))
                Mini(S.cash, 19, FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                TapAnimation(isShown(t, 0.08f, 0.26f), assignmentPressure(t, 0.14f, 0.22f)) {
                    // While the circle moves, only the layer above draws it
                    Box(Modifier.graphicsLayer { alpha = if (rein > 0f) 0f else 1f }) { MiniAvatar(letter) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Mini(S.brokerage, 12)
            Mini(Fmt.parseEuroAmount(10_482.17), 24, FontWeight.Bold, MaterialTheme.colorScheme.onSurface)
        }
        if (rein > 0f) {
            Column(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = (1f - rein) * w.toPx()
                        alpha = rein
                    }
                    .background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.size(40.dp))
                    Spacer(Modifier.width(10.dp))
                    Mini(S.yourProfile, 16, FontWeight.Bold, MaterialTheme.colorScheme.onSurface)
                }
                Spacer(Modifier.height(8.dp))
                listOf(S.activity, S.documents, S.taxes, S.importPosition, S.profilEinstellungen).forEachIndexed { i, titel ->
                    val hervor = if (i == 3) assignmentPressure(t, 0.58f, 0.74f) else 0f
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = hervor))
                            .padding(horizontal = 4.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Mini(titel, 13, FontWeight.Medium, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                        ChevronRight()
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    S.aboutTitle,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            // The circle grows from the header to its place in the profile (30 dp top right, 40 dp top left)
            val s = 0.75f + 0.25f * rein
            Box(
                Modifier
                    .offset(lerpDp(w - 18.dp - 30.dp, 18.dp, rein), lerpDp(18.dp, 16.dp, rein))
                    .graphicsLayer { transformOrigin = TransformOrigin(0f, 0f); scaleX = s; scaleY = s },
            ) { MiniAvatar(letter, 40.dp) }
        }
    }
}
