package app.tryfolio.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.gdpNow
import app.tryfolio.data.Lang
import app.tryfolio.engine.Ausblickdeutung
import app.tryfolio.engine.Ausblickgesamt
import app.tryfolio.engine.AusblickStaerke
import app.tryfolio.engine.Blasen
import app.tryfolio.engine.Branchentrends
import app.tryfolio.engine.Ersatzquellen
import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.engine.Fruehwarnung
import app.tryfolio.engine.Tendenz
import app.tryfolio.engine.Zinserwartung
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.Markterwartung
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.heightIn

// Tab „Ausblick“ of the Maerkte page (since 5.92): what the market expects (US policy rate from the Fed funds futures,
// probabilities from Polymarket on rates, recession, inflation, oil, Middle East and elections), economic calendar of
// Nasdaq (5.95), inventories and economic data from public sources and the bubble detector. Shows and explains,
// without recommending.
@Composable
// onEngpass: a tap on a chokepoint of the overview (identifier of the chokepoint); the caller opens the chokepoint sheet.
internal fun OutlookTab(state: AppState, liste: LazyListState, oeffnen: (String) -> Unit, onEngpass: (String) -> Unit = {}, startAbschnitt: String? = null) {
    // null: still loading
    var zins by remember { mutableStateOf<Zinserwartung.Erwartung?>(null) }
    var zinsGeladen by remember { mutableStateOf(false) }
    var erwartet by remember { mutableStateOf<List<AppState.Erwartet>?>(null) }
    var blasen by remember { mutableStateOf<AppState.BlasenLage?>(null) }
    // [Outlook 0.70] Data of the further sections for the overall statement (the fetches are cached)
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var fruehe by remember { mutableStateOf<Map<String, Fruehindikatoren.Signal>?>(null) }
    var ersatz by remember { mutableStateOf<Map<String, Ersatzquellen.Signal>?>(null) }
    var weitere by remember { mutableStateOf<AppState.WeitereSignale?>(null) }
    var weitereGeladen by remember { mutableStateOf(false) }
    LaunchedEffect(settings.keyAgsi) { fruehe = runCatching { state.earlySignals(Fruehindikatoren.AUSBLICK) }.getOrNull().orEmpty() }
    LaunchedEffect(Unit) {
        coroutineScope {
            launch { ersatz = runCatching { state.fallbackSignals() }.getOrNull().orEmpty() }
            launch { weitere = runCatching { state.moreSignals() }.getOrNull(); weitereGeladen = true }
        }
    }
    LaunchedEffect(Unit) {
        coroutineScope {
            launch { zins = runCatching { state.rateExpectation() }.getOrNull(); zinsGeladen = true }
            launch { erwartet = runCatching { state.marketExpectations() }.getOrNull().orEmpty() }
            launch { blasen = runCatching { state.bubbleSituation() }.getOrNull() ?: AppState.BlasenLage(emptyList(), emptyList(), null, 0L) }
        }
    }
    // Market signs (0.78): four-part indicator and bottom signs, ui/Marktzeichen.kt; without data they are missing
    var vierer by remember { mutableStateOf<app.tryfolio.engine.Vierer.Ergebnis?>(null) }
    var boden by remember { mutableStateOf<List<app.tryfolio.engine.Boden.Zeichen>>(emptyList()) }
    LaunchedEffect(Unit) { vierer = runCatching { state.quartetSignal() }.getOrNull() }
    // GDPNow (ui/GdpNowZeile.kt): the source is in the appendix as soon as the row shows data
    var gdpNowStand by remember { mutableStateOf<app.tryfolio.engine.GdpNow.Stand?>(null) }
    LaunchedEffect(Unit) { gdpNowStand = runCatching { state.gdpNow() }.getOrNull() }
    // Review for bubble detector and bottom signs, ui/ZeichenRueckblickTeil.kt
    val rueckblick = rememberSignalReview()
    LaunchedEffect(blasen) { blasen?.takeIf { it.indikatoren.isNotEmpty() }?.let { b -> boden = runCatching { state.bottomSigns(b) }.getOrDefault(emptyList()) } }
    val uri = appLinks()
    val beitraege = remember(zins, erwartet, fruehe, ersatz, weitere) {
        outlookContributions(zins, erwartet, fruehe, ersatz, weitere, java.time.LocalDate.now().toEpochDay())
    }
    val alleGeladen = zinsGeladen && erwartet != null && blasen != null && fruehe != null && ersatz != null && weitereGeladen
    // The card is there as soon as there are enough signals for stocks (weeks or months); otherwise after the last fetch
    val genug = remember(beitraege) {
        val einheiten = Ausblickgesamt.groupUnits(beitraege)
        Ausblickgesamt.Horizont.entries.any { Ausblickgesamt.evaluate(einheiten, Ausblickgesamt.Markt.AKTIEN, it).urteil != Ausblickgesamt.Urteil.ZU_WENIG }
    }
    // Position of the sections in the list, so that a tap on a driver jumps there
    val positionen = remember { HashMap<String, Int>() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val springen: (String) -> Unit = { k -> positionen[k]?.let { i -> scope.launch { liste.animateScrollToItem(i) } } }
    // Target of a widget: right to the bubble indications as soon as the list is there
    var startErledigt by remember { mutableStateOf(startAbschnitt == null) }
    LaunchedEffect(blasen != null) {
        if (!startErledigt && startAbschnitt == "blasen" && blasen != null) { startErledigt = true; springen("blasen-kopf") }
    }
    // Target of the situation: right to the rate expectation
    LaunchedEffect(zinsGeladen) {
        if (!startErledigt && startAbschnitt == "zins" && zinsGeladen) { startErledigt = true; liste.scrollToKey("zins") }
    }
    // Targets of the links from Globe (recession in twelve months, first row of the early signals) and movements
    // (economic calendar): sections that are in the list from the start
    LaunchedEffect(Unit) {
        val ziel = when (startAbschnitt) { "rezession" -> "fruehsignale"; "wirtschaft" -> "wirtschaft"; else -> null }
        if (!startErledigt && ziel != null) {
            startErledigt = true
            androidx.compose.runtime.snapshotFlow { liste.layoutInfo.totalItemsCount }.first { it > 0 }
            liste.scrollToKey(ziel)
        }
    }
    // Tap on the season line of the phase counter: expand the season of the S&P 500 in the patterns and jump there
    var saisonSprung by remember { androidx.compose.runtime.mutableIntStateOf(0) }

    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        positionen.clear()
        var pos = 0
        fun markOf(k: String, n: Int = 1) { positionen[k] = pos; pos += n }
        // [Outlook 0.70] Overall statement and balance
        markOf("gesamt-kopf")
        item(key = "gesamt-kopf") { MarketInfoHeader(S.agTitel, remember { outlookInfoText() }) }
        markOf("gesamt")
        if (alleGeladen || genug) {
            item(key = "gesamt") { OverallOutlookCard(beitraege, blasen) { springen("blasen-kopf") } }
            markOf("waage")
            item(key = "waage") { BalanceScaleCard(beitraege, springen) }
        } else item(key = "gesamt") { EmptyHint(S.trLaedt) }
        markOf("phasen"); item(key = "phasen") { PhaseCounterCard(state) { saisonSprung++; springen("muster") } } // [0.78] Phase counter
        // Four-part indicator directly below the phase counter: both counting rules stand together
        vierer?.let { v -> markOf("vierer"); item(key = "vierer") { FourSignalRow(v) } }
        markOf("einzel-kopf")
        item(key = "einzel-kopf") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 24.dp, bottom = 4.dp)) {
                Text(S.agEinzelTitel, style = MaterialTheme.typography.titleLarge)
            }
        }
        // Short statement from rate expectation and recession probability of Polymarket
        val rezChance = erwartet?.firstOrNull { it.thema.schluessel == "rezession" }
            ?.let { Markterwartung.topOutcomes(it.ereignis).singleOrNull()?.second }
        val kern = if (zinsGeladen && erwartet != null)
            S.meCore(Ausblickdeutung.rateDirection(zins?.schritte), Ausblickdeutung.recessionLevel(rezChance)) else ""
        if (kern.isNotEmpty()) { markOf("kern"); item(key = "kern") { KeyMessageCard(kern) } }
        // What the numbers mean (chain of effects), ui/WirkungsKarten.kt
        markOf("wirkung")
        item(key = "wirkung") { ImpactSection(state) }
        markOf("wirkung-netz")
        item(key = "wirkung-netz") { NavRow(S.wnTitel, S.abhWirkungUnter) { oeffnen("wirkung") } }
        // Interconnections: supply chains, holdings and cycles, starting with the AI cycles
        markOf("netz-einstieg")
        item(key = "netz-einstieg") { NavRow(app.tryfolio.i18n.NetzTexte.t("titel"), app.tryfolio.i18n.NetzTexte.t("einstieg.unter")) { oeffnen("netz") } }
        markOf("erwartet-kopf")
        item(key = "erwartet-kopf") { MarketInfoHeader(S.meTitel, S.meInfo) }
        markOf("zins")
        item(key = "zins") {
            when {
                !zinsGeladen -> EmptyHint(S.trLaedt)
                zins != null -> RateExpectationCard(zins!!)
            }
        }
        // Projections of the Fed members (dot plot) next to the market's expectation
        markOf("fed-punkte")
        item(key = "fed-punkte") { FedDotsCard(state, zins) }
        // US dollar liquidity, US government bond auctions and foreign creditors (F9-1)
        markOf("us-liquiditaet")
        item(key = "us-liquiditaet") { UsLiquidityCard(state) }
        if (zins != null) { markOf("zins-netz"); item(key = "zins-netz") { NavRow(S.wnTitel, S.abhWirkungUnter) { oeffnen("wirkung/zins") } } }
        val e = erwartet
        when {
            e == null -> item(key = "erwartet-laedt") { EmptyHint(S.trLaedt) }
            e.isEmpty() -> item(key = "erwartet-leer") { EmptyHint(S.heatmapLeer) }
            else -> {
                e.forEachIndexed { i, x -> positionen["e-" + x.thema.schluessel] = pos + i }
                pos += e.size
                items(e, key = { "e-" + it.thema.schluessel }, contentType = { "erwartung" }) { x ->
                    ExpectationRow(
                        x, zins?.schritte,
                        // The Hormuz card opens the chokepoint (shipping traffic, securities, sanctions); the bet is below it as a link
                        onEngpass = if (x.thema.schluessel == "hormus") ({ onEngpass("chokepoint6") }) else null,
                    ) { oeffnen(PmRouten.eventOf(x.ereignis.quelle, x.ereignis.id)) }
                }
            }
        }

        // Economic calendar of the next trading day from the Nasdaq calendar (5.95), ui/NasdaqSeiten.kt
        markOf("wirtschaft")
        item(key = "wirtschaft") { EconomySection(state, oeffnen) }
        // Early signals from public data (inventories, initial claims, air passengers, drought), ui/FruehSignale.kt
        markOf("fruehsignale")
        item(key = "fruehsignale") { EarlySignalsSection(state, oeffnen) }
        // Freight, supply chains and semiconductors from open substitute sources, ui/ErsatzSignale.kt
        markOf("ersatzsignale")
        item(key = "ersatzsignale") { FallbackSignalsSection(state, oeffnen, onEngpass) }
        // Patterns of the past (presidential cycle, season, bear markets), ui/MusterVergangenheit.kt
        markOf("muster")
        item(key = "muster") { PatternSection(state, oeffnen, saisonSprung) }

        markOf("blasen-kopf")
        item(key = "blasen-kopf") { MarketInfoHeader(state, "blasen", S.blTitel, S.blInfo + (if (rueckblick.hochs.isEmpty()) "" else "\n\n" + S.mz("zr.h.info"))) }
        val b = blasen
        when {
            b == null -> item(key = "blasen-laedt") { EmptyHint(S.trLaedt) }
            b.indikatoren.isEmpty() -> item(key = "blasen-leer") { EmptyHint(S.heatmapLeer) }
            else -> {
                item(key = "blasen") { BubbleContent(state, b, oeffnen) }
                markOf("blasen-rueck", bubbleReview(rueckblick))
            }
        }
        // [Long situation] Equity risk premium (Damodaran), only with data
        item(key = "praemie") { RiskPremiumSection() }
        if (boden.size >= app.tryfolio.engine.Boden.MINDESTENS) {
            markOf("boden-kopf")
            item(key = "boden-kopf") { MarketInfoHeader(S.mz("b.titel"), S.mz("b.info") + (if (rueckblick.boeden.isEmpty()) "" else "\n\n" + S.mz("zr.b.info"))) }
            markOf("boden")
            item(key = "boden") { BottomContent(boden) }
            markOf("boden-rueck", bottomReview(rueckblick))
        }
        // Sources collected at the end of the page
        item(key = "quellen") { SourcesAppendix(outlookSources(fruehe.orEmpty(), ersatz.orEmpty(), weitere, blasen, vierer != null, gdpNowStand)) }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

// Sources of the tab, insofar as their terms require attribution or are unclear; only if their data is shown.
private fun outlookSources(
    fruehe: Map<String, Fruehindikatoren.Signal>, ersatz: Map<String, Ersatzquellen.Signal>, weitere: AppState.WeitereSignale?, blasen: AppState.BlasenLage?, vierer: Boolean = false, gdpNow: app.tryfolio.engine.GdpNow.Stand? = null,
): List<QuelleLink> {
    val bl = blasen?.indikatoren?.map { it.schluessel }.orEmpty()
    val fredIds = listOfNotNull("ICSA".takeIf { Fruehindikatoren.ERSTANTRAEGE in fruehe }) +
        Ersatzquellen.FRED_SIGNALE.filterKeys { it in ersatz }.values +
        listOfNotNull(Ersatzquellen.MARGIN_REIHE.takeIf { Blasen.MARGIN in bl })
    return listOfNotNull(
        QuelleLink("GIE AGSI+", "https://agsi.gie.eu").takeIf { Fruehindikatoren.GAS_EU in fruehe },
        QuelleLink("U.S. Drought Monitor", "https://droughtmonitor.unl.edu").takeIf { Fruehindikatoren.DUERRE in fruehe },
        ersatz[Ersatzquellen.LIEFERKETTEN]?.let { QuelleLink("© " + java.time.LocalDate.ofEpochDay(it.stand).year + " Federal Reserve Bank of New York", Ersatzquellen.GSCPI_SEITE) },
        // Recession probability from the yield curve (early signals), ui/RezessionsSignal.kt
        nyFedSourceLink().takeIf { app.tryfolio.knownNyFedRecession() != null },
        gdpNow?.let(::gdpNowSource),
        QuelleLink("Drewry", "https://www.drewry.co.uk").takeIf { weitere?.wci != null },
        QuelleLink("Association of American Railroads", app.tryfolio.engine.WeitereQuellen.AAR_SEITE).takeIf { weitere?.bahn != null },
        QuelleLink("WSTS", app.tryfolio.engine.WeitereQuellen.WSTS_SEITE).takeIf { weitere?.halbleiter != null },
        QuelleLink("Robert Shiller", Ersatzquellen.SHILLER_SEITE).takeIf { Blasen.CAPE in bl || (bl.isNotEmpty() && app.tryfolio.engine.ZeichenRueckblick.datei != null) },
        QuelleLink(S.quelleWeltbank, "https://data.worldbank.org").takeIf { Blasen.BUFFETT in bl && blasen?.bipJahr != null },
        QuelleLink(S.ecbAbbrev, app.tryfolio.engine.Vierer.EZB_SEITE).takeIf { vierer },
    ) + fredSourceLinks(fredIds)
}

// Short statement at the very top of the outlook: one sentence on what rate expectation and recession probability mean together.
@Composable
private fun KeyMessageCard(text: String) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        Text(S.meKernTitel, style = MaterialTheme.typography.titleSmall)
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
    }
}

// Heading of a section with info icon if there is an explanation; a tap on it shows the explanation in a sheet.
@Composable
internal fun MarketInfoHeader(state: AppState, abschnitt: String, titel: String, info: String?) {
    // A long press on the heading creates the widget for the section (Android only)
    WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.sectionOf(abschnitt), Modifier.fillMaxWidth()) { MarketInfoHeader(titel, info) }
}

@Composable
internal fun MarketInfoHeader(titel: String, info: String?) {
    var offen by remember { mutableStateOf(false) }
    Row(
        // Minimum height stays, otherwise the heading jumps; tapping the heading explains
        Modifier.fillMaxWidth()
            .then(if (info != null) Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { offen = true } else Modifier)
            .padding(start = 20.dp, end = 8.dp).padding(top = 20.dp, bottom = 4.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(titel, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
    }
    if (offen && info != null) MarketInfoSheet(titel, info) { offen = false }
}

// Explanation as a sheet: paragraphs and bullet points as in the text.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MarketInfoSheet(titel: String, text: String, steckbrief: String? = null, steckbriefName: Boolean = false, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text(titel, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp))
            // [0.83] Profile of the system before the explanation text
            if (steckbrief != null) AnalysisProfileSheet(steckbrief, Modifier.padding(top = 4.dp), mitName = steckbriefName)
            if (text.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                BulletText(text, modifier = Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

// US policy rate: today and expected in three, six and twelve months, one sentence and the course as steps.
@Composable
private fun RateExpectationCard(z: Zinserwartung.Erwartung) {
    val signal = LocalSignal.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        Text(S.zeTitel, style = MaterialTheme.typography.titleSmall)
        Text(S.zeSentence(z.schritte), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            RateColumn(S.zeHeute, z.heute.zins, null)
            z.in3?.let { RateColumn(S.zeIn(3), it.zins, it.zins - z.heute.zins) }
            z.in6?.let { RateColumn(S.zeIn(6), it.zins, it.zins - z.heute.zins) }
            z.in12?.let { RateColumn(S.zeIn(12), it.zins, it.zins - z.heute.zins) }
        }
        Spacer(Modifier.height(8.dp))
        RateSteps(z.pfad, signal.up, signal.down)
        TendencyRow(Tendenz.stanceFromRates(Ausblickdeutung.rateDirection(z.schritte)), Modifier.padding(top = 10.dp), outlookStrength("zins"))
    }
}

@Composable
private fun RateColumn(titel: String, zins: Double, aenderung: Double?) {
    Column {
        Text(titel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(Fmt.num(zins, 2) + " %", style = MaterialTheme.typography.titleSmall)
        aenderung?.let {
            Text(
                (if (it >= 0.005) "+" else if (it <= -0.005) "−" else "±") + Fmt.num(kotlin.math.abs(it), 2),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// Expected rate per month as bars, labelled with the month; first column today.
@Composable
private fun RateSteps(pfad: List<Zinserwartung.Monat>, hoch: androidx.compose.ui.graphics.Color, runter: androidx.compose.ui.graphics.Color) {
    if (pfad.size < 2) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val schrift = MaterialTheme.colorScheme.onSurfaceVariant
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val klein = MaterialTheme.typography.labelSmall
    val lo = pfad.minOf { it.zins } - 0.25
    // Room above the highest bar for the number; the number at the end is already in the columns (in 12 months) above
    val hi = pfad.maxOf { it.zins } + 0.05 + (pfad.maxOf { it.zins } - lo) * 0.3
    Canvas(Modifier.fillMaxWidth().height(92.dp)) {
        val unten = 14.dp.toPx()
        val flaeche = size.height - unten
        val platz = size.width / pfad.size
        val breite = (platz * 0.6f).coerceAtMost(14.dp.toPx())
        pfad.forEachIndexed { i, m ->
            val h = (flaeche * ((m.zins - lo) / (hi - lo))).toFloat().coerceAtLeast(2.dp.toPx())
            val farbe = when {
                i == 0 -> grau
                m.zins > pfad[0].zins + 0.05 -> hoch
                m.zins < pfad[0].zins - 0.05 -> runter
                else -> grau
            }
            val mitte = platz * i + platz / 2
            drawRoundRect(farbe, Offset(mitte - breite / 2, flaeche - h), Size(breite, h), CornerRadius(2.dp.toPx()))
            // Label every third month
            if (i % 3 == 0) {
                // The year is at the first column and at every January
                val muster = if (i == 0 || m.monat == 1) "MMM yy" else "MMM"
                val t = java.time.YearMonth.of(m.jahr, m.monat).format(java.time.format.DateTimeFormatter.ofPattern(muster, I18n.locale)).removeSuffix(".")
                val g = messer.measure(t, klein.copy(color = schrift))
                drawText(g, topLeft = Offset((mitte - g.size.width / 2).coerceIn(0f, size.width - g.size.width), flaeche + 1.dp.toPx()))
            }
        }
        // Today's and last rate as a number (the scale does not start at zero), the last one only if it does not touch the first
        val zahlen = listOf(0, pfad.size - 1).map { i ->
            val t = messer.measure(Fmt.pct(pfad[i].zins, 2), klein.copy(color = schrift))
            val h = (flaeche * ((pfad[i].zins - lo) / (hi - lo))).toFloat().coerceAtLeast(2.dp.toPx())
            val links = markerLeftEdge(platz * i + platz / 2, t.size.width.toFloat(), size.width)
            // The number is wider than its column: it stands above the highest bar that it covers
            val von = (links / platz).toInt().coerceIn(0, pfad.size - 1)
            val bis = ((links + t.size.width) / platz).toInt().coerceIn(0, pfad.size - 1)
            val hoechster = (von..bis).maxOf { j -> (flaeche * ((pfad[j].zins - lo) / (hi - lo))).toFloat().coerceAtLeast(2.dp.toPx()) }
            Triple(t, links, (flaeche - maxOf(h, hoechster) - t.size.height - 1.dp.toPx()).coerceAtLeast(0f))
        }
        drawText(zahlen[0].first, topLeft = Offset(zahlen[0].second, zahlen[0].third))
    }
}

// A topic as a delimited card: heading, question at Polymarket, up to three outcomes with bars and one
// line on what an occurrence would mean for the markets. A tap opens the event.
@Composable
private fun ExpectationRow(x: AppState.Erwartet, zinsSchritte: Double?, onEngpass: (() -> Unit)? = null, onClick: () -> Unit) {
    val ausgaenge = remember(x.ereignis) { Markterwartung.topOutcomes(x.ereignis) }
    val tendenz = remember(x.ereignis, zinsSchritte) { Tendenz.expectationOf(x.thema.schluessel, Markterwartung.topOutcomes(x.ereignis, 50), zinsSchritte) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onEngpass ?: onClick).padding(16.dp)) {
        // What an occurrence would mean for the markets is explained by tapping the topic
        val falls = S.meIf(x.thema.schluessel)
        var fallsOffen by rememberSheetOpen("Ausblick:fallsOffen#1")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                S.meTopic(x.thema.schluessel), style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f).then(if (falls.isNotEmpty()) Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { fallsOffen = true } else Modifier),
            )
            Spacer(Modifier.width(12.dp))
            ChevronRight()
        }
        if (fallsOffen) MarketInfoSheet(S.meTopic(x.thema.schluessel), falls) { fallsOffen = false }
        Text(pmText(x.ereignis.titel), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for ((name, p) in ausgaenge) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(pmText(name), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                MarketShareBar(p, Modifier.width(72.dp).height(6.dp))
                Spacer(Modifier.width(8.dp))
                Text(Fmt.num(p * 100, 0) + " %", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(44.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
        }
        // Thresholds that have already occurred are no longer among the open outcomes
        if (x.ereignis.erreicht.isNotEmpty()) Text(
            S.meReached(x.ereignis.erreicht.map { pmText(it.titel) }.distinct().sorted().joinToString(", ")), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
        )
        TendencyRow(tendenz, Modifier.padding(top = 10.dp), outlookStrength(x.thema.schluessel))
        if (onEngpass != null) LinkText(app.tryfolio.i18n.Runde7eTexte.t("erw.wette"), Modifier.padding(top = 4.dp), onClick)
    }
}

// Tendency of an entry (5.93): „Bullish fuer Aktien“ in green, „Bearish …“ in red, „Neutral …“ in grey.
@Composable
internal fun TendencyRow(t: Tendenz.Lage, modifier: Modifier = Modifier, staerke: AusblickStaerke.Staerke? = null) {
    val signal = LocalSignal.current
    val farbe = when (t.richtung) {
        Tendenz.Richtung.BULLISH -> signal.up
        Tendenz.Richtung.BEARISH -> signal.down
        Tendenz.Richtung.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    if (staerke == null) Text(S.tdText(t.richtung.ordinal, t.ziel), style = MaterialTheme.typography.labelMedium, color = farbe, modifier = modifier)
    else Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(S.tdText(t.richtung.ordinal, t.ziel), style = MaterialTheme.typography.labelMedium, color = farbe, softWrap = false)
        Spacer(Modifier.width(8.dp))
        StrengthBar(staerke)
    }
}

// Thin bar from 0 to 1.
@Composable
internal fun MarketShareBar(anteil: Double, modifier: Modifier, farbe: androidx.compose.ui.graphics.Color? = null) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val voll = farbe ?: AnteilsFarben.sequenceOf(0)
    Canvas(modifier) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(bahn, cornerRadius = r)
        val w = (size.width * anteil.coerceIn(0.0, 1.0)).toFloat()
        if (w > 0) drawRoundRect(voll, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
    }
}

// Bubble detector: overall picture, then what speaks for and what against it, then the hottest industries. A tap on a
// measure opens its card (ui/BlasenKarte.kt).
@Composable
private fun BubbleContent(state: AppState, b: AppState.BlasenLage, oeffnen: (String) -> Unit) {
    val stufe = remember(b) { Blasen.overallOf(b.indikatoren) }
    val deutsch = I18n.lang == Lang.DE
    val heiss = b.sektoren.firstOrNull { it.ampel != Fruehwarnung.Ampel.GRUEN }
        ?.let { s -> Branchentrends.BRANCHEN.firstOrNull { it.symbol == s.symbol }?.let { if (deutsch) it.de else it.en } }
    val z = remember(b) { Blasen.tallyOf(b.indikatoren) }
    var kopfOffen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        if (stufe != null) {
            val ampel = when (stufe) { Blasen.Stufe.GERING -> Fruehwarnung.Ampel.GRUEN; Blasen.Stufe.ERHOEHT -> Fruehwarnung.Ampel.GELB; Blasen.Stufe.HOCH -> Fruehwarnung.Ampel.ROT }
            BubbleHeader(
                stufe, ampel, S.blSentence(z.rot, z.gesamt, heiss), z, Blasen.overviewOf(b.indikatoren), kopfOffen,
            ) { kopfOffen = !kopfOffen }
        }
        val dafuer = Blasen.DAFUER.mapNotNull { k -> b.indikatoren.firstOrNull { it.schluessel == k } }
        val dagegen = Blasen.DAGEGEN.mapNotNull { k -> b.indikatoren.firstOrNull { it.schluessel == k } }
        var gewaehlt by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
        if (dafuer.isNotEmpty()) IntermediateHeading(S.blGroup(S.blDafuer, z.dafuerRot, z.dafuerGesamt))
        for (i in dafuer) BubbleIndicatorRow(i) { gewaehlt = i.schluessel }
        if (dagegen.isNotEmpty()) IntermediateHeading(S.blGroup(S.blDagegen, z.dagegenRot, z.dagegenGesamt))
        for (i in dagegen) BubbleIndicatorRow(i) { gewaehlt = i.schluessel }
        gewaehlt?.let { k ->
            b.indikatoren.firstOrNull { it.schluessel == k }?.let { i -> ReturnableSheet("blase-$k") { w -> BubbleIndicatorSheet(state, i, b, { r -> w.leave(); oeffnen(r) }, zumDetektor = null) { gewaehlt = null } } }
        }
        if (b.sektoren.isNotEmpty()) {
            IntermediateHeading(S.blBranchen)
            var alleSektoren by remember { mutableStateOf(false) }
            (if (alleSektoren) b.sektoren else b.sektoren.take(5)).forEachIndexed { si, s ->
                val name = Branchentrends.BRANCHEN.firstOrNull { it.symbol == s.symbol }?.let { if (deutsch) it.de else it.en } ?: s.symbol
                // A tap leads to sectors and topics in the Trends tab
                WithDivider(si > 0) {
                Row(
                    Modifier.fillMaxWidth().clickable { oeffnen("$MAERKTE_ROUTE/trends") }.heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrafficLightDot(earlyWarningLightSymbol(s.ampel), earlyWarningLightColor(s.ampel))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.titleSmall)
                        Text(S.blSector(Fmt.signedPct(s.jahr, 0), Fmt.signedPct(s.zu200, 0)), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    ChevronRight()
                }
                }
            }
            if (b.sektoren.size > 5) ListArrow(alleSektoren, label = if (alleSektoren) S.less else S.bbAll(b.sektoren.size)) { alleSektoren = !alleSektoren }
        }
    }
}

// Header of the bubble detector: level and sentence, below it one dot per counted measure (red first) with a count by
// colours. A tap expands the names of all counted measures and names what does not count.
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BubbleHeader(
    stufe: Blasen.Stufe, ampel: Fruehwarnung.Ampel, satz: String, z: Blasen.Zaehlung, punkte: List<Blasen.Indikator>,
    offen: Boolean, onClick: () -> Unit,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).animateContentSize().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TrafficLightDot(earlyWarningLightSymbol(ampel), earlyWarningLightColor(ampel))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(S.blLevel(stufe.ordinal), style = MaterialTheme.typography.titleMedium)
                Text(satz, style = MaterialTheme.typography.bodySmall, color = grau)
            }
            ExpandArrow(offen)
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (i in punkte) TrafficLightDot(earlyWarningLightSymbol(i.ampel), earlyWarningLightColor(i.ampel))
        }
        Text(S.blColors(z.rot, z.gelb, z.gruen), style = MaterialTheme.typography.labelMedium, color = grau, modifier = Modifier.padding(top = 4.dp))
        if (offen) {
            androidx.compose.foundation.layout.FlowRow(
                Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (i in punkte) {
                    val tint = if (i.ampel == Fruehwarnung.Ampel.ROT) earlyWarningLightColor(i.ampel).copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHighest
                    Row(Modifier.clip(RoundedCornerShape(50)).background(tint).padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        TrafficLightDot(earlyWarningLightSymbol(i.ampel), earlyWarningLightColor(i.ampel))
                        Spacer(Modifier.width(6.dp))
                        Text(bubbleNameAll(i.schluessel), style = MaterialTheme.typography.labelMedium, softWrap = false)
                    }
                }
            }
            Text(S.blCounted(z.gesamt), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

// A measure: traffic light, name, classification in one sentence, value; a tap opens its card.
@Composable
private fun BubbleIndicatorRow(i: Blasen.Indikator, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TrafficLightDot(earlyWarningLightSymbol(i.ampel), earlyWarningLightColor(i.ampel))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(bubbleNameAll(i.schluessel), style = MaterialTheme.typography.titleSmall)
                Text(bubbleSituationAll(i.schluessel, i.ampel.ordinal), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Signs of a bubble speak against stocks
                TendencyRow(Tendenz.bubbleStance(i.ampel), staerke = bubbleStrength(i.schluessel))
            }
            Spacer(Modifier.width(10.dp))
            Text(bubbleValueText(i), style = MaterialTheme.typography.titleSmall, softWrap = false)
            Spacer(Modifier.width(8.dp))
            ChevronRight()
        }
        // Review over the full width below title and value, indented to the text
        when (i.schluessel) {
            Blasen.CAPE, Blasen.KGV, Blasen.PRAEMIE, Blasen.MARGIN, Blasen.BUFFETT -> WarningShortRow(i.schluessel, modifier = Modifier.padding(start = 30.dp))
            Blasen.TREND -> WarningShortRow(app.tryfolio.engine.WarnRueckblick.HITZE, modifier = Modifier.padding(start = 30.dp))
            else -> {}
        }
    }
}

// Value in the fitting unit.
internal fun bubbleValueText(i: Blasen.Indikator): String = when (i.schluessel) {
    Blasen.KGV, Blasen.CAPE -> Fmt.num(i.wert, 1)
    Blasen.STIMMUNG, Blasen.ERWAEHNUNG -> Fmt.num(i.wert, 0)
    Blasen.BUFFETT, Blasen.KONZENTRATION -> Fmt.pct(i.wert, 0)
    Blasen.PRAEMIE, Blasen.BREITE -> (if (i.wert >= 0) "+" else "−") + Fmt.num(kotlin.math.abs(i.wert), 1) + " " + S.fwPunkte
    else -> Fmt.signedPct(i.wert, 0)
}
