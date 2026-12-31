package app.tryfolio.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import app.tryfolio.engine.Verlaufsdarstellung
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.macroRegimeSituation
import app.tryfolio.engine.Fruehwarnung
import app.tryfolio.engine.WarnRueckblick
import app.tryfolio.engine.Gesamtstimmung
import app.tryfolio.engine.Stimmungsbarometer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import app.tryfolio.engine.Stimmungsbarometer.Barometer
import app.tryfolio.engine.Stimmungsbarometer.Stufe
import app.tryfolio.i18n.S
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity

// Market situation in the „Stimmung“ tab of the Markets page. At the very top the overall sentiment (5.95) as an overview, below it sentiment:
// Fear & Greed from CNN, alternative.me, AAII survey, Cboe put/call, Tradestie for
// r/wallstreetbets, worries on Wikipedia, VIX (Yahoo Finance) and safe havens (stocks against government bonds). Early warning signals as traffic lights.
// A tap shows history and details. The source is stated directly next to the data in each case.
internal class StimmungsStand(
    val st: AppState.Stimmungen?,
    val stimmung: AppState.Stimmungen?,
    val fw: List<Fruehwarnung.Zeichen>?,
    val pos: List<app.tryfolio.engine.Positionierung.Lage>?,
    val phasen: List<app.tryfolio.engine.Marktphase.Phase>?,
    val putCall: app.tryfolio.engine.WeitereQuellen.PutCall?,
    val gesamt: Gesamtstimmung.Ergebnis?,
    val gesamtLaedt: Boolean,
    val fehlend: Set<String>,
)

@Composable
internal fun rememberSentimentState(state: AppState): StimmungsStand {
    var st by remember { mutableStateOf<AppState.Stimmungen?>(null) }
    var fw by remember { mutableStateOf<List<Fruehwarnung.Zeichen>?>(null) }
    // CNN Fear & Greed needs consent; if it is given here, the page fetches the sentiment again immediately
    val zugestimmt by app.tryfolio.engine.Quellenwahl.zugestimmtFlow.collectAsStateWithLifecycle()
    val cnnAn = app.tryfolio.engine.Quellenrang.Q.CNNFG in zugestimmt
    LaunchedEffect(cnnAn) {
        val neu = cnnAn && st != null && st?.cnn == null
        st = runCatching { state.marketMoods(neu = neu) }.getOrNull() ?: st ?: AppState.Stimmungen(null, null, null, null)
    }
    LaunchedEffect(Unit) { fw = runCatching { state.earlyWarning() }.getOrNull().orEmpty() }
    // Worries on Wikipedia arrive more slowly (Wikimedia limits the requests) and are delivered later
    var sorgen by remember { mutableStateOf<Stimmungsbarometer.Barometer?>(null) }
    // Merker: source finished loading (the response may also be null); for the loading indicator of the overall sentiment
    var sorgenFertig by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { sorgen = runCatching { state.worryBarometer() }.getOrNull(); sorgenFertig = true }
    var pos by remember { mutableStateOf<List<app.tryfolio.engine.Positionierung.Lage>?>(null) }
    LaunchedEffect(Unit) { pos = runCatching { state.positioningData() }.getOrNull().orEmpty() }
    var phasen by remember { mutableStateOf<List<app.tryfolio.engine.Marktphase.Phase>?>(null) }
    LaunchedEffect(Unit) { phasen = runCatching { state.marketPhase() }.getOrNull().orEmpty() }
    // Cboe put/call ratio as the eighth barometer
    var putCall by remember { mutableStateOf<app.tryfolio.engine.WeitereQuellen.PutCall?>(null) }
    var putCallFertig by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { putCall = state.putCall(); putCallFertig = true }
    // Additional components of the overall sentiment: VVIX, MOVE, market breadth, survey, margin
    var zusatz by remember { mutableStateOf<Map<String, Gesamtstimmung.Wert>?>(null) }
    LaunchedEffect(Unit) { zusatz = runCatching { state.sentimentExtras() }.getOrNull().orEmpty() }
    val stimmung = remember(st, sorgen) { st?.let { s -> sorgen?.let { s.copy(sorgen = it) } ?: s } }
    val gesamt = remember(stimmung, fw, pos, zusatz) { stimmung?.let { state.overallSentimentFrom(it, fw.orEmpty(), pos.orEmpty(), zusatz.orEmpty()) } }
    val gesamtLaedt = stimmung == null || fw == null || pos == null || zusatz == null || !sorgenFertig
    // Barometers whose source has finished loading and has not answered: they stay as a tile „Keine Daten“
    val fehlend = remember(stimmung, sorgenFertig, putCallFertig, putCall) {
        buildSet {
            if (stimmung != null) {
                if (stimmung.cnn == null && stimmung.aktien == null) add("cnn")
                if (stimmung.krypto == null) add("krypto")
                if (stimmung.aaii == null) add("aaii")
                if (stimmung.wsb == null) add("wsb")
                if (stimmung.vix == null) add("vix")
                if (stimmung.sicher == null) add("sicher")
                if (sorgenFertig && stimmung.sorgen == null) add("sorgen")
                if (putCallFertig && putCall?.let { Stimmungsbarometer.putCallBarometer(it) } == null) add("putcall")
            }
        }
    }
    return remember(st, stimmung, fw, pos, phasen, putCall, gesamt, gesamtLaedt, fehlend) {
        StimmungsStand(st, stimmung, fw, pos, phasen, putCall, gesamt, gesamtLaedt, fehlend)
    }
}

// Individual entries for the LazyColumn, so that only the visible sections are built and measured.
internal fun LazyListScope.sentimentSections(
    state: AppState,
    daten: StimmungsStand,
    onOpen: (String) -> Unit,
    oeffnen: ((String) -> Unit)? = null,
    onKurven: () -> Unit,
) {
    item(key = "stimmung-inhalt", contentType = "stimmung") {
        SentimentContent(
            daten.stimmung, onOpen, daten.putCall, daten.gesamt, daten.gesamtLaedt,
            fehlend = daten.fehlend, zuTrends = oeffnen?.let { o -> { o("maerkte/trends/reddit") } }, state = state,
            oeffnen = oeffnen,
        )
    }
    item(key = "stimmung-marktphase", contentType = "marktphase") { MarketPhaseContent(daten.phasen, state, oeffnen) }
    item(key = "stimmung-kursumsatz", contentType = "kursumsatz") { PriceRevenueContent(state) }
    item(key = "stimmung-fruehwarn", contentType = "fruehwarn") { EarlyWarningContent(daten.fw, state, zuKurven = onKurven) }
    item(key = "stimmung-warnrueckblick", contentType = "warnrueckblick") { WarningReviewEntry(state) }
    item(key = "stimmung-kurven-nav", contentType = "nav") { NavRow(S.mkTitel, S.mkUntertitel, onClick = onKurven) }
    item(key = "stimmung-positionierung", contentType = "positionierung") { PositioningContent(daten.pos) }
    item(key = "stimmung-waehrung", contentType = "waehrung") { CurrencyStrengthCard(state) }
    item(key = "stimmung-quellen", contentType = "quellen") {
        SourcesAppendix(sentimentSources(daten.st, daten.fw.orEmpty(), daten.putCall, daten.gesamt, cot = !daten.pos.isNullOrEmpty()))
    }
}

@Composable
// oeffnen: the app's routes for the references (trends); without it the reference row is omitted.
internal fun SentimentSection(state: AppState, onOpen: (String) -> Unit, oeffnen: ((String) -> Unit)? = null) {
    val daten = rememberSentimentState(state)
    var kurven by rememberSheetOpen("Stimmung:kurven#1")
    SentimentContent(
        daten.stimmung, onOpen, daten.putCall, daten.gesamt, daten.gesamtLaedt, fehlend = daten.fehlend, zuTrends = oeffnen?.let { o -> { o("maerkte/trends/reddit") } }, state = state,
        oeffnen = oeffnen,
    )
    MarketPhaseContent(daten.phasen, state, oeffnen)
    PriceRevenueContent(state) // [0.78] price and trading volume
    // Yield curves and VIX curve in their own sheet (since 5.91); also the target of the reference row below the yield curve
    EarlyWarningContent(daten.fw, state, zuKurven = { kurven = true })
    WarningReviewEntry(state)
    NavRow(S.mkTitel, S.mkUntertitel) { kurven = true }
    if (kurven) YieldCurvesSheet(state) { kurven = false }
    PositioningContent(daten.pos)
    // [0.84] currency strength (8 majors) and 2Y rate differential against 3M FX spot
    CurrencyStrengthCard(state)
    SourcesAppendix(sentimentSources(daten.st, daten.fw.orEmpty(), daten.putCall, daten.gesamt, cot = !daten.pos.isNullOrEmpty()))
}

// Sources of the page, as far as their terms require attribution or are unclear; only when their data is shown.
private fun sentimentSources(
    st: AppState.Stimmungen?, fw: List<Fruehwarnung.Zeichen>, putCall: app.tryfolio.engine.WeitereQuellen.PutCall?, gesamt: Gesamtstimmung.Ergebnis?,
    cot: Boolean = false,
): List<QuelleLink> {
    val teile = gesamt?.teile?.map { it.schluessel }.orEmpty()
    val zeichen = fw.map { it.schluessel }
    return listOfNotNull(
        QuelleLink("CNN", Stimmungsbarometer.CNN_SEITE).takeIf { st?.cnn != null },
        QuelleLink("AAII", Fruehwarnung.AAII_SEITE).takeIf { st?.aaii != null },
        QuelleLink("alternative.me", Stimmungsbarometer.KRYPTO_SEITE).takeIf { st?.krypto != null },
        QuelleLink("Tradestie", Stimmungsbarometer.WSB_SEITE).takeIf { st?.wsb != null },
        QuelleLink(S.quelleCboe, app.tryfolio.engine.WeitereQuellen.CBOE_SEITE).takeIf {
            st?.vix != null || putCall != null || "vix" in zeichen || "vix" in teile
        },
        // The BLS requires its notice for fetched data; it is in the appendix like the other attributions
        fw.firstOrNull { it.schluessel == Fruehwarnung.SAHM && it.abgerufen > 0 }?.let { QuelleLink(S.blsNote(Fmt.date(it.abgerufen)), "https://www.bls.gov", BLS_PFLICHTSATZ) },
        QuelleLink("ICE Data Indices, LLC", "https://www.ice.com/indices").takeIf { "hochzins" in zeichen || "hochzins" in teile },
        QuelleLink("University of Michigan", Gesamtstimmung.UMICH_SEITE).takeIf { "umich" in teile },
        fredSourceLink("STLFSI4").takeIf { "stress" in zeichen || "stress" in teile },
        fredSourceLink("BAMLH0A0HYM2").takeIf { "hochzins" in zeichen || "hochzins" in teile },
        // The spreads per rating class are in the high-yield signal if it has loaded them
        *app.tryfolio.engine.KreditSpreads.ZUSATZ.map { (_, id) -> fredSourceLink(id).takeIf { fw.any { z -> z.schluessel == "hochzins" && z.zeilen.isNotEmpty() } } }.toTypedArray(),
        fredSourceLink(app.tryfolio.engine.Ersatzquellen.MARGIN_REIHE).takeIf { "margin" in zeichen || "margin" in teile },
        fredSourceLink("UMCSENT").takeIf { "umich" in zeichen || "umich" in teile },
        // The CFTC asks for attribution
        QuelleLink("CFTC", app.tryfolio.engine.Positionierung.SEITE).takeIf { cot },
    )
}

// Bull or bear market (since 5.9, concise since 5.92): per index a row with traffic light, phase since when and distance to the
// high. A tap shows two years of price history with the threshold at which the phase would flip, the 200-day line and
// the last golden or death cross. The explanation is behind the info icon.
@Composable
// oeffnen: routes of the app; without it the "Nachrichten" row is missing for the sectors.
internal fun MarketPhaseContent(phasen: List<app.tryfolio.engine.Marktphase.Phase>?, state: AppState? = null, oeffnen: ((String) -> Unit)? = null) {
    val signal = LocalSignal.current
    Column(Modifier.fillMaxWidth()) {
        if (state != null) MarketInfoHeader(state, "marktphase", S.mpTitel, S.mpHinweis) else MarketInfoHeader(S.mpTitel, S.mpHinweis)
        when {
            phasen == null -> EmptyHint(S.trLaedt)
            // [0.84] Without Yahoo Finance there are no index prices: say that instead of "keine Kurse erreichbar" (no prices reachable)
            phasen.isEmpty() && app.tryfolio.engine.Quellenwahl.isDisabledByUser(app.tryfolio.engine.Quellenrang.Q.YAHOO) ->
                EmptyHint(app.tryfolio.i18n.QuellenrangTexte.t("haupt.aus.titel"))
            phasen.isEmpty() -> EmptyHint(S.heatmapLeer)
            else -> {
                val bullen = phasen.count { it.art == app.tryfolio.engine.Marktphase.Art.BULLE && !it.korrektur }
                Text(S.mpGesamt(bullen, phasen.size), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp))
                var offen by remember { mutableStateOf<String?>(null) }
                for (p in phasen) {
                    MarketPhaseRow(p, S.mpIndex(p.schluessel), offen == p.schluessel) { offen = if (offen == p.schluessel) null else p.schluessel }
                }
            }
        }
        if (state != null) IndustryPhases(state, oeffnen)
        Spacer(Modifier.height(10.dp))
    }
}

// A phase row (index or sector): traffic light, name, phase since when, distance to the high; expanded history, 200-day line, cross.
@Composable
internal fun MarketPhaseRow(
    p: app.tryfolio.engine.Marktphase.Phase, name: String, auf: Boolean, nachrichten: (@Composable () -> Unit)? = null, onClick: () -> Unit,
) {
    val signal = LocalSignal.current
    val ampel = when {
        p.art == app.tryfolio.engine.Marktphase.Art.BAER -> Fruehwarnung.Ampel.ROT
        p.korrektur -> Fruehwarnung.Ampel.GELB
        else -> Fruehwarnung.Ampel.GRUEN
    }
    val seit = java.time.Instant.ofEpochMilli(p.seit).atZone(java.time.ZoneOffset.UTC).let { java.time.YearMonth.of(it.year, it.monthValue) }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).animateContentSize()
        .padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TrafficLightDot(earlyWarningLightSymbol(ampel), earlyWarningLightColor(ampel))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                Text(S.mpPhase(p.art.name, p.korrektur, Fmt.monthYear(seit)), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                // [0.84] Apparent contradiction (bull far below the record, bear close to it): the distance to the low explains the classification
                val bulle = p.art == app.tryfolio.engine.Marktphase.Art.BULLE
                if ((bulle && p.vomHoch <= -20.0) || (!bulle && p.vomHoch > -20.0)) Text(S.mpAboveLow(Fmt.signedPct(p.vomTief, 1)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.signedPct(p.vomHoch, 1), style = MaterialTheme.typography.titleSmall)
                Text(S.mpVomHochKurz, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        SinceLevelRow(p.standSeit, Modifier.padding(start = 30.dp))
        if (auf) {
            Spacer(Modifier.height(6.dp))
            FreeHistoryChart(p.verlauf, p.schwelle)
            p.zur200?.let {
                Text(S.mp200(Fmt.signedPct(it, 1)), style = MaterialTheme.typography.bodySmall,
                    color = if (it >= 0) signal.up else signal.down)
            }
            Text(S.mpDetail(p.art.name, Fmt.signedPct(p.vomTief, 1), p.golden, p.kreuzSeit?.let { Fmt.date(it) }),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            nachrichten?.invoke()
        }
    }
}

// Sectors (since 0.84): per region an expandable row below the indices (Branchenphase.REGIONEN: USA, Europe, Global,
// Japan, Canada); loading happens only here, not with the page.
@Composable
private fun IndustryPhases(state: AppState, oeffnen: ((String) -> Unit)? = null) {
    var daten by remember { mutableStateOf<Map<String, List<app.tryfolio.engine.Marktphase.Phase>>?>(null) }
    LaunchedEffect(Unit) { daten = runCatching { state.sectorPhase() }.getOrNull() ?: emptyMap() }
    var regime by remember { mutableStateOf<Map<String, app.tryfolio.engine.Makroregime.Lage>>(emptyMap()) }
    LaunchedEffect(Unit) { regime = runCatching { state.macroRegimeSituation() }.getOrNull().orEmpty() }
    val d = daten
    // Number of headlines per sector for the "Nachrichten" row (only with a reference)
    val zahlen = if (oeffnen != null) rememberNewsIndustryCounts(state) else null
    if (d == null) { EmptyHint(S.trLaedt); return }
    val bp = app.tryfolio.engine.Branchenphase
    val englisch = app.tryfolio.i18n.I18n.lang != app.tryfolio.data.Lang.DE
    var offen by remember { mutableStateOf<String?>(null) }
    for (r in bp.REGIONEN) {
        val phasen = d[r.schluessel].orEmpty()
        if (phasen.isEmpty()) continue
        val liste = r.liste
        val titel = when (r.schluessel) {
            "usa" -> S.mpBranchenUsa
            "europa" -> S.mpBranchenEuropa
            "global" -> S.mpBranchenGlobal
            "japan" -> S.mpBranchenJapan
            else -> S.mpBranchenKanada
        }
        var auf by androidx.compose.runtime.saveable.rememberSaveable(titel) { mutableStateOf(false) }
        val baer = phasen.count { it.art == app.tryfolio.engine.Marktphase.Art.BAER }
        val korr = phasen.count { it.korrektur }
        ExpandRow(titel, S.mpSectorsBelow(baer, korr, phasen.size), auf) { auf = !auf }
        if (auf) for (p in phasen) {
            val thema = if (oeffnen != null) app.tryfolio.engine.NewsBranchen.topicForSector(p.schluessel) else null
            val nachrichten: (@Composable () -> Unit)? = thema?.let { id ->
                {
                    PartRow(
                        app.tryfolio.i18n.NewsBranchenTexte.t(englisch.not(), "bn.zeile"), null, zahlen?.get(id)?.takeIf { it > 0 }?.toString(),
                        MaterialTheme.colorScheme.onSurfaceVariant, false,
                    ) { oeffnen?.invoke("news/branche/$id") }
                }
            }
            MarketPhaseRow(p, bp.name(liste, p.schluessel, englisch), offen == p.schluessel, nachrichten) { offen = if (offen == p.schluessel) null else p.schluessel }
        }
        regime[r.schluessel]?.let { RegimeRow(state, r.schluessel, liste, it, englisch) }
    }
}

// Positioning on the futures markets (since 5.8, as bars since 5.92): at the top the key statement, per market one sentence and
// one bar showing where the net position of large speculators stands compared with three years. A tap shows history and numbers.
@Composable
internal fun PositioningContent(lagen: List<app.tryfolio.engine.Positionierung.Lage>?) {
    val signal = LocalSignal.current
    Column(Modifier.fillMaxWidth()) {
        MarketInfoHeader(S.cotTitel, S.cotInfo)
        when {
            lagen == null -> EmptyHint(S.trLaedt)
            lagen.isEmpty() -> EmptyHint(S.heatmapLeer)
            else -> {
                val extrem = lagen.filter { it.index >= 80 || it.index <= 20 }.maxByOrNull { kotlin.math.abs(it.index - 50) }
                Text(S.cotCore(extrem?.let { S.cotMarket(it.schluessel) }, extrem?.index), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp))
                var offen by remember { mutableStateOf<String?>(null) }
                val vorn = lagen.take(app.tryfolio.engine.Positionierung.OFFEN)
                val weitere = lagen.drop(app.tryfolio.engine.Positionierung.OFFEN)
                vorn.forEachIndexed { zi, l -> WithDivider(zi > 0) { CotRow(l, offen == l.schluessel) { offen = if (offen == l.schluessel) null else l.schluessel } } }
                if (weitere.isNotEmpty()) {
                    var mehr by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                    ExpandRow(S.cotMore(weitere.size), S.cotMoreSubtitle(weitere.count { it.index >= 80 || it.index <= 20 }), mehr) { mehr = !mehr }
                    if (mehr) weitere.forEachIndexed { zi, l -> WithDivider(zi > 0) { CotRow(l, offen == l.schluessel) { offen = if (offen == l.schluessel) null else l.schluessel } } }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

// One market: name, sentence on the comparison with three years and a bar; below it, muted, the classification against the whole archive
// („so stark netto long wie seit … nicht“). Expanded: the history over the whole period, numbers and rank.
@Composable
private fun CotRow(l: app.tryfolio.engine.Positionierung.Lage, auf: Boolean, onClick: () -> Unit) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).animateContentSize().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(S.cotMarket(l.schluessel), style = MaterialTheme.typography.titleSmall)
                Text(S.cotSentence(l.index), style = MaterialTheme.typography.bodySmall,
                    color = when { l.index >= 80 -> signal.up; l.index <= 20 -> signal.down; else -> grau })
            }
            Spacer(Modifier.width(10.dp))
            PercentileBar(l.index, Modifier.width(COT_BALKEN).height(16.dp))
        }
        l.seit?.let { e ->
            Text(
                S.cotSince(e.art == app.tryfolio.engine.StandSeit.Art.HOCH, l.anteil >= 0, if (e.rekord) yearOfMonthIndex(e.seit).toString() else Fmt.date(e.seit), e.rekord),
                style = MaterialTheme.typography.labelSmall, color = grau,
            )
        }
        if (auf) {
            Spacer(Modifier.height(6.dp))
            if (l.lang.size > l.verlauf.size) FreeHistoryChart(l.lang, 0.0, wertText = { Fmt.signedPct(it, 1) })
            else FreeHistoryChart(l.verlauf, 0.0)
            val d = l.anteil - l.vorwoche
            Text(
                S.cotDetail(Fmt.signedPct(l.anteil, 1), (if (d >= 0.05) "+" else if (d <= -0.05) "−" else "±") + Fmt.num(kotlin.math.abs(d), 1), l.index),
                style = MaterialTheme.typography.bodySmall, color = grau,
            )
            l.rang?.let { Text(S.cotRank(it, yearOfMonthIndex(l.ab)), style = MaterialTheme.typography.bodySmall, color = grau) }
        }
    }
}

private fun yearOfMonthIndex(ms: Long): Int = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).year

private val COT_BALKEN = 112.dp

// Where a value from 0 to 100 lies: track with the edge ranges (under 20 and above 80) colored, a dot on it.
@Composable
private fun PercentileBar(index: Int, modifier: Modifier) {
    val signal = LocalSignal.current
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val punkt = MaterialTheme.colorScheme.onSurface
    val rand = MaterialTheme.colorScheme.background
    Canvas(modifier) {
        val h = 6.dp.toPx()
        val y = size.height / 2
        val r = androidx.compose.ui.geometry.CornerRadius(h / 2)
        drawRoundRect(bahn, Offset(0f, y - h / 2), Size(size.width, h), r)
        drawRoundRect(signal.down.copy(alpha = 0.55f), Offset(0f, y - h / 2), Size(size.width * 0.2f, h), r)
        drawRoundRect(signal.up.copy(alpha = 0.55f), Offset(size.width * 0.8f, y - h / 2), Size(size.width * 0.2f, h), r)
        val x = (size.width * index.coerceIn(0, 100) / 100f).coerceIn(h, size.width - h)
        drawCircle(rand, radius = 7.dp.toPx(), center = Offset(x, y))
        drawCircle(punkt, radius = 5.dp.toPx(), center = Offset(x, y))
    }
}

// A sentiment tile: title, barometer, row below the scale, details on expanding.
private class StimmungsKachel(
    val schluessel: String, val name: String, val b: Barometer, val zeile: String,
    // Number of the tile in its own column on the right instead of after a dot
    val zahl: String? = null,
    // Title and provider if they do not come from the barometer texts
    val titel: String? = null, val anbieter: String? = null,
    // Source without data: scale without pointer, row „Keine Daten“
    val leer: Boolean = false,
    val mehr: @Composable () -> Unit,
)

// null: still being loaded.
@Composable
internal fun SentimentContent(
    s: AppState.Stimmungen?, onOpen: (String) -> Unit, putCall: app.tryfolio.engine.WeitereQuellen.PutCall? = null, gesamt: Gesamtstimmung.Ergebnis? = null, gesamtLaedt: Boolean = false,
    // Reference below the r/wallstreetbets value lists to the most discussed securities in the trends
    zuTrends: (() -> Unit)? = null,
    // For the review in the put/call tile (fetch of the archive); without it the review is omitted
    state: AppState? = null,
    oeffnen: ((String) -> Unit)? = null,
    // Keys of the barometers without data (cnn, krypto, aaii, wsb, vix, sicher, sorgen, putcall): a tile „Keine Daten“ in its place
    fehlend: Set<String> = emptySet(),
) {
    Column(Modifier.fillMaxWidth()) {
        // The explanation of the barometers is in the expanded part of the overall tile
        MarketInfoHeader(S.sbTitel, null)
        // Without an overall tile the explanation is directly below the header
        if (gesamt == null && !gesamtLaedt) ExpandableText(S.sbHinweis, Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp), nachZeile = true)
        // Overall sentiment (5.95) as a full-width tile, fixed place directly below the header
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
            when {
                gesamt != null -> TotalSentimentTile(gesamt, gesamtLaedt)
                gesamtLaedt -> TotalSentimentPlaceholder(state, oeffnen ?: {})
            }
        }
        // Without consent to CNN, the own index takes its place: sentence and switch to turn it on
        // The other sources of the barometers (AAII, Cboe, Yahoo) also get their switch here if they are off
        if (s != null && oeffnen != null) {
            val q = app.tryfolio.engine.Quellenrang.Q
            DisabledSourcesNote(listOfNotNull(q.CNNFG.takeIf { s.cnn == null }, q.AAII, q.CBOE, q.YAHOO), oeffnen, Modifier.padding(bottom = 6.dp))
        }
        val kacheln = if (s == null) emptyList() else listOfNotNull(
            s.cnn?.let { b ->
                StimmungsKachel("cnn", S.sbCnn, b, S.sbLevel(b.stufe.ordinal), zahl = Fmt.num(b.wert, 0)) {
                    HistorySparkline(b.verlauf)
                    for (t in b.teile) DotSeparatedText(
                        S.sbPart(t.schluessel) + ": " + Fmt.num(t.wert, 0) + "  " + S.sbLevel(t.stufe.ordinal),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } ?: s.aktien?.let { b ->
                // CNN does not answer: the own index (Yahoo and FRED) is in the same place
                StimmungsKachel("aktien", S.sbTile("aktien"), b, S.sbLevel(b.stufe.ordinal), zahl = Fmt.num(b.wert, 0)) {
                    HistorySparkline(b.verlauf)
                    Text(app.tryfolio.i18n.Rest081Texte.t("st.index"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    for (t in b.teile) DotSeparatedText(
                        S.sbPart(t.schluessel) + ": " + Fmt.num(t.wert, 0) + "  " + S.sbLevel(t.stufe.ordinal),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } ?: emptySentimentTile("cnn", fehlend),
            s.aaii?.let { a ->
                StimmungsKachel("aaii", S.sbAaii, a.barometer, S.sbLevel(a.barometer.stufe.ordinal), zahl = Fmt.num(a.barometer.wert, 0)) {
                    HistorySparkline(a.barometer.verlauf)
                    Text(S.sbAaiiMore(Fmt.num(a.woche.bullisch, 1), Fmt.num(a.woche.neutral, 1), Fmt.num(a.woche.baerisch, 1), Fmt.date(a.woche.zeit)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } ?: emptySentimentTile("aaii", fehlend),
            s.krypto?.let { b ->
                StimmungsKachel("krypto", S.sbKrypto, b, S.sbLevel(b.stufe.ordinal), zahl = Fmt.num(b.wert, 0)) {
                    // Whole archive from 2018 with classification; without a connection to the archive only the loaded days
                    val lang = remember(b) { app.tryfolio.engine.KryptoArchiv.seriesOf(app.tryfolio.engine.KryptoArchiv.datei, b.verlauf) }
                    if (lang == null) HistorySparkline(b.verlauf) else {
                        SinceLevelRow(remember(lang) { app.tryfolio.engine.KryptoArchiv.seit(lang) })
                        FreeHistoryChart(lang, 50.0, wertText = { Fmt.num(it, 0) }, schwelleGrund = MaterialTheme.colorScheme.surfaceContainer)
                    }
                }
            } ?: emptySentimentTile("krypto", fehlend),
            s.wsb?.let { r ->
                val lage = r.lage
                val anlass = lage?.anlass
                val zuWenig = lage?.unklar == true
                val T = app.tryfolio.i18n.Runde7eTexte
                val grau = MaterialTheme.colorScheme.onSurfaceVariant
                // Too few comments (0.84): a short row without a number and without a pointer, never a guessed value
                StimmungsKachel(
                    "wsb", S.sbWsb, r.barometer, if (zuWenig) T.t("wsb.zuwenig") else S.sbLevel(r.barometer.stufe.ordinal),
                    zahl = if (zuWenig) null else Fmt.num(r.barometer.wert, 0), leer = zuWenig,
                ) {
                    anlass?.let { a ->
                        Text(S.sbWsbTrigger(a.ticker, Fmt.signedPct(a.aenderung, 0)), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    val n = lage?.stichprobe ?: 0
                    val tage = (lage?.tage ?: 1).toString()
                    if (zuWenig) Text(T.t("wsb.zuwenig.mehr", n.toString(), Stimmungsbarometer.WSB_MIN_STICHPROBE.toString(), tage), style = MaterialTheme.typography.bodySmall, color = grau)
                    else {
                        Text(T.t("wsb.methode"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(bottom = 6.dp))
                        Text(T.t("wsb.basis", n.toString(), r.werte.size.toString(), tage), style = MaterialTheme.typography.bodySmall, color = grau)
                    }
                    val steigend = r.werte.filter(Stimmungsbarometer::isWsbTonePositive)
                    val fallend = r.werte.filter(Stimmungsbarometer::isWsbToneNegative)
                    val offen = r.werte.filter { !Stimmungsbarometer.isWsbTonePositive(it) && !Stimmungsbarometer.isWsbToneNegative(it) }
                    if (steigend.isNotEmpty()) WsbList(S.sbWsbSteigend, steigend, r.aenderungen, onOpen)
                    if (fallend.isNotEmpty()) WsbList(S.sbWsbFallend, fallend, r.aenderungen, onOpen)
                    if (offen.isNotEmpty()) WsbList(S.sbWsbOffen, offen, r.aenderungen, onOpen)
                    if (zuTrends != null && (steigend.isNotEmpty() || fallend.isNotEmpty() || offen.isNotEmpty())) LinkText(S.trendsTitel, Modifier.padding(top = 4.dp), zuTrends)
                }
            } ?: emptySentimentTile("wsb", fehlend),
            s.sorgen?.let { b ->
                StimmungsKachel("sorgen", S.sbSorgen, b, S.sbLevel(b.stufe.ordinal), zahl = Fmt.num(b.wert, 0)) {
                    HistorySparkline(b.verlauf)
                    Text(S.sbSorgenMehr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } ?: emptySentimentTile("sorgen", fehlend),
            s.vix?.let { b ->
                // In the row the VIX level (closing price as in the early warning signal), the rank within the last year is shown expanded
                val vixStand = b.teile.firstOrNull()?.wert
                StimmungsKachel("vix", S.sbVix, b, S.sbLevel(b.stufe.ordinal), zahl = vixStand?.let { "VIX " + Fmt.num(it, 1) } ?: Fmt.num(b.wert, 0)) {
                    HistorySparkline(b.verlauf)
                    Text(S.ml("vw.vix.rang", listOf(Fmt.num(b.wert, 0))), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(sourcesText(S.quelleVixYahoo), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } ?: emptySentimentTile("vix", fehlend),
            s.sicher?.let { b ->
                StimmungsKachel("sicher", S.sbSicher, b, S.sbLevel(b.stufe.ordinal), zahl = Fmt.num(b.wert, 0)) {
                    HistorySparkline(b.verlauf)
                    Text(S.sbSafeMore(Fmt.signedPct(b.teile.firstOrNull()?.wert ?: 0.0, 1)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } ?: emptySentimentTile("sicher", fehlend),
            putCall?.let { p -> Stimmungsbarometer.putCallBarometer(p)?.let { b -> p to b } }?.let { (p, b) ->
                val r = Fmt.num(b.teile.first().wert, 2)
                StimmungsKachel("putcall", S.sbPutCall, b, S.sbLevel(b.stufe.ordinal), zahl = r) {
                    Text(S.sbPutCallMore(r), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        S.wqPcLine(p.gesamt?.takeIf { p.aktien != null }?.let { Fmt.num(it, 2) }, p.index?.let { Fmt.num(it, 2) }, Fmt.date(p.tag * 86_400_000L)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state != null) PutCallReviewPart(state, b.teile.first().wert)
                }
            } ?: emptySentimentTile("putcall", fehlend),
        )
        when {
            s == null -> EmptyHint(S.trLaedt)
            kacheln.isEmpty() -> { if (gesamt == null && !gesamtLaedt) EmptyHint(S.heatmapLeer) }
            else -> {
                var offen by remember { mutableStateOf(-1) }
                // All tiles as tall as the tallest, in each line and across all lines
                var kachelHoehe by remember { mutableStateOf(0) }
                val dichte = LocalDensity.current
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    kacheln.chunked(2).forEachIndexed { reihe, paar ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            paar.forEachIndexed { j, k ->
                                val i = reihe * 2 + j
                                TileBarometer(
                                    k, i == offen,
                                    Modifier.weight(1f).heightIn(min = with(dichte) { kachelHoehe.toDp() }).onSizeChanged { if (it.height > kachelHoehe) kachelHoehe = it.height },
                                ) { offen = if (offen == i) -1 else i }
                            }
                            if (paar.size == 1) Spacer(Modifier.weight(1f))
                        }
                        // Details of the selected tile directly below its line
                        val k = kacheln.getOrNull(offen)
                        if (k != null && offen / 2 == reihe) {
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainer)
                                    .animateContentSize().padding(16.dp),
                            ) {
                                NameText(k.name, style = MaterialTheme.typography.titleSmall)
                                comparisonOf(k.b)?.let { DotSeparatedText(it) }
                                // Crypto classifies itself against the whole archive
                                if (k.schluessel != "krypto" && k.b.verlauf.lastOrNull()?.second == k.b.wert) SinceLevelRow(k.b.verlauf)
                                Spacer(Modifier.height(6.dp))
                                k.mehr()
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

// Tile „Keine Daten“ for a barometer whose source has not answered; null as long as the source is not missing.
// [0.84] Source per barometer with consent requirement: if it is off under data sources, the empty tile says so
internal val KACHEL_QUELLE = mapOf(
    "putcall" to app.tryfolio.engine.Quellenrang.Q.CBOE,
    "cnn" to app.tryfolio.engine.Quellenrang.Q.CNNFG,
    "aaii" to app.tryfolio.engine.Quellenrang.Q.AAII,
    "vix" to app.tryfolio.engine.Quellenrang.Q.YAHOO,
    "sicher" to app.tryfolio.engine.Quellenrang.Q.YAHOO,
)

private fun emptySentimentTile(schluessel: String, fehlend: Set<String>): StimmungsKachel? {
    if (schluessel !in fehlend) return null
    val t = app.tryfolio.i18n.Rest081Texte
    val aus = KACHEL_QUELLE[schluessel]?.takeIf { app.tryfolio.engine.Quellenwahl.isDisabledByUser(it) }
    val zeile = if (aus != null) t.t("st.aus") else t.t("st.leer")
    val mehr = aus?.let { t.t("st.aus.mehr", app.tryfolio.engine.Quellenrang.name(it, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE)) } ?: t.t("st.leer.mehr")
    return StimmungsKachel(schluessel, S.sbTile(schluessel), Barometer(50.0, Stufe.NEUTRAL), zeile, leer = true) {
        Text(mehr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Line 2 of the tile: level and number on one line („Extreme Angst 25“). If the width is not enough, the level is shortened
// („Extr. Angst 25“, then „Angst 25“), the number stays on the line and the font the same size. Number and level are joined by
// a non-breaking space.
private fun tileLines(zeile: String, zahl: String?): List<String> {
    if (zahl == null) return listOf(zeile)
    val extrem = Regex("^Extreme\\s+", RegexOption.IGNORE_CASE)
    return listOf(zeile, zeile.replace(extrem, "Extr. "), zeile.replace(extrem, "")).distinct().map { it + "\u00A0" + zahl }
}

// Exactly three lines: name, level with number, source. Scale in the size of 0.80 (72 by 44, plus the line for 0 and 100).
@Composable
private fun TileBarometer(k: StimmungsKachel, gewaehlt: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(Radius.card))
            .background(if (gewaehlt) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick).padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 10.dp),
        // [0.84] Text centered below the gauge, less margin at the top, more space between scale and text
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Skala(k.b.wert, Modifier.size(width = 72.dp, height = 60.dp), leer = k.leer)
        }
        Spacer(Modifier.height(8.dp))
        val mitte = TextAlign.Center
        NameText(k.titel ?: S.sbTile(k.schluessel), style = MaterialTheme.typography.labelLarge.copy(textAlign = mitte))
        FittingText(
            tileLines(k.zeile, k.zahl), style = MaterialTheme.typography.bodySmall.copy(textAlign = mitte),
            color = if (k.leer) MaterialTheme.colorScheme.onSurfaceVariant else bucketColor(k.b.stufe),
        )
        NameText(k.anbieter ?: S.sbProvider(k.schluessel), style = MaterialTheme.typography.labelSmall.copy(textAlign = mitte), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Placeholder of the overall tile with the same structure as the collapsed tile, so that nothing jumps when it appears
@Composable
private fun TotalSentimentPlaceholder(state: AppState?, oeffnen: (String) -> Unit) {
    // After the load deadline the reason is shown, no endless loading indicator
    val frist = rememberLoadDeadline(true)
    if (frist && state != null) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)) {
            Text(S.sgTitel, style = MaterialTheme.typography.labelLarge)
            NoPricesNote(state, oeffnen, app.tryfolio.i18n.Runde12Texte.t("leer.kurse"), Modifier.padding(top = 8.dp))
        }
        return
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(S.sgTitel, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            Box(Modifier.padding(top = 10.dp).size(width = 112.dp, height = 68.dp))
            Text(S.trLaedt, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 6.dp))
            Text(S.sgLaedtNoch, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

// Weights as an aligned list, name left, value right-aligned; two columns only if every entry fits into half the width
@Composable
private fun WeightList(eintraege: List<Pair<String, String>>) {
    val stil = MaterialTheme.typography.bodySmall
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val breite = maxWidth
        // Re-measure only when entries or width change
        val zweiSpalten = remember(eintraege, breite) {
            val halb = (breite - 16.dp) / 2
            eintraege.isNotEmpty() && eintraege.all { (name, wert) ->
                val bName = with(dichte) { messer.measure(name, stil, maxLines = 1, softWrap = false).size.width.toDp() }
                val bWert = with(dichte) { messer.measure(wert, stil, maxLines = 1, softWrap = false).size.width.toDp() }
                bName + 8.dp + bWert <= halb
            }
        }
        if (zweiSpalten) {
            // Fill column by column so that the list is read descending from top to bottom
            val teil = (eintraege.size + 1) / 2
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    for ((name, wert) in eintraege.take(teil)) WeightRow(name, wert)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    for ((name, wert) in eintraege.drop(teil)) WeightRow(name, wert)
                }
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                for ((name, wert) in eintraege) WeightRow(name, wert)
            }
        }
    }
}

// One row of the weight list, the name may wrap, the value stays on one line at the right edge
@Composable
private fun WeightRow(name: String, wert: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(wert, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
    }
}

// Quiet row for expanding and collapsing a section in the tile
@Composable
private fun ExpandTile(titel: String, inhalt: @Composable () -> Unit) {
    var offen by remember(titel) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (offen) S.less else S.more) { offen = !offen }.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(titel, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        ExpandArrow(offen)
    }
    if (offen) inhalt()
}

// Overall sentiment (5.95) as a full-width tile, centered title, barometer and level.
// A tap on the barometer shows composition and weights as a list, short bullet points and, expandable, the calculation, the barometers and all components; another tap collapses it.
@Composable
private fun TotalSentimentTile(g: Gesamtstimmung.Ergebnis, laedt: Boolean) {
    var offen by remember { mutableStateOf(false) }
    // Whole percentages that add up to 100 (otherwise rounding would leave 99)
    val ganz = remember(g) { app.tryfolio.engine.Runde7eLogik.wholePercents(g.gruppen.map { it.second }) }
    fun percentOf(schluessel: String, anteil: Double) = Fmt.pct(ganz.getOrNull(g.gruppen.indexOfFirst { it.first == schluessel })?.toDouble() ?: (anteil * 100), 0)
    // The tap feedback (brief flash) applies to the whole tile, even if only the header expands and collapses (0.84)
    val tippQuelle = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card))
            .background(if (offen) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer)
            .indication(tippQuelle, androidx.compose.foundation.LocalIndication.current)
            .padding(16.dp),
    ) {
        // Header centered, a tap on barometer or title expands the composition and collapses it again
        Column(
            Modifier.fillMaxWidth().clickable(interactionSource = tippQuelle, indication = null, role = Role.Button, onClickLabel = if (offen) S.less else S.more) { offen = !offen },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(S.sgTitel, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            Skala(g.wert, Modifier.padding(top = 10.dp).size(width = 112.dp, height = 80.dp))
            // Value and level on their own line across the full tile width, without wrapping or truncation
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.sbLevel(g.stufe.ordinal), style = MaterialTheme.typography.titleMedium, color = bucketColor(g.stufe), maxLines = 1, softWrap = false)
                Text(Fmt.num(g.wert, 0), style = MaterialTheme.typography.titleMedium, color = bucketColor(g.stufe), maxLines = 1, softWrap = false)
            }
            if (laedt) Text(S.sgLaedtNoch, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        // Content and height expand and collapse together (AnimatedVisibility instead of if and animateContentSize): the tile does not stay empty and large when collapsing
        AnimatedVisibility(visible = offen, enter = expandVertically(), exit = shrinkVertically()) {
          Column {
            Spacer(Modifier.height(12.dp))
            DotSeparatedText(S.sgCount(g.vorhanden, g.moeglich))
            Spacer(Modifier.height(10.dp))
            Text(S.sgGewichte, style = MaterialTheme.typography.labelMedium)
            // Weights of the groups descending as an aligned list
            WeightList(g.gruppen.sortedByDescending { it.second }.map { S.sgGroup(it.first) to percentOf(it.first, it.second) })
            Spacer(Modifier.height(10.dp))
            // Short bullet points visible, details expandable
            BulletText(S.sgKurz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ExpandTile(S.sgRechnungTitel) {
                BulletText(S.sgRechnung, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ExpandTile(S.sgBarometerTitel) {
                // The first paragraph of sbHinweis repeats the scale from sgKurz, hence only the rest
                BulletText(S.sbHinweis.substringAfter("\n\n"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ExpandTile(S.sgTeileTitel) {
                Column {
                    // Per group weight and reasoning, below it its components in the order of the result
                    for ((k, anteil) in g.gruppen) {
                        Row(Modifier.padding(top = 12.dp)) {
                            NameText(S.sgGroup(k), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Text(percentOf(k, anteil), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                        }
                        Text(S.sgGroupWhy(k), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        for (t in g.teile.filter { it.gruppe == k }) {
                            // Name on its own line, it may wrap at word boundaries and contains no value
                            Text(S.sgPart(t.schluessel), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(Fmt.num(t.wert, 0), style = MaterialTheme.typography.bodyMedium, color = bucketColor(Stimmungsbarometer.levelOf(t.wert)), maxLines = 1, softWrap = false)
                                Text(S.sbLevel(Stimmungsbarometer.levelOf(t.wert).ordinal), style = MaterialTheme.typography.bodyMedium, color = bucketColor(Stimmungsbarometer.levelOf(t.wert)), maxLines = 1, softWrap = false)
                            }
                            DotSeparatedText(listOfNotNull(sentimentRawText(t), S.sgWeight(Fmt.pct(t.anteil * 100, 1)), t.stand.takeIf { it > 0 }?.let { S.sgAsOf(Fmt.date(it)) }).joinToString("  "))
                            Text(S.sgMethod(t.schluessel), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (g.fehlen.isNotEmpty()) Text(S.sgMissing(g.fehlen.joinToString(", ") { S.sgPart(it) }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
          }
        }
    }
}

// Raw value of a component with unit; null if there is none or the value itself is already the number
private fun sentimentRawText(t: Gesamtstimmung.Bestandteil): String? {
    val roh = t.roh ?: return null
    return when (t.schluessel) {
        "vix", "vvix", "move", "umich" -> S.sgRaw(t.schluessel, Fmt.num(roh, 1))
        "vix_struktur", "stress", "hochzins" -> S.sgRaw(t.schluessel, Fmt.num(roh, 2))
        "trend_sp500", "trend_dax", "sicher", "cot_sp500", "cot_nasdaq", "margin" -> S.sgRaw(t.schluessel, Fmt.signedPct(roh, 1))
        "breite200" -> S.sgRaw(t.schluessel, Fmt.pct(roh, 0))
        "hochtief" -> S.sgHighLow(roh.toInt(), (t.roh2 ?: 0.0).toInt())
        "zinskurve", "sahm" -> S.sgRaw(t.schluessel, (if (roh >= 0) "+" else "−") + Fmt.num(kotlin.math.abs(roh), 2))
        else -> null
    }
}

// null: still being loaded.
@Composable
// zuKurven: reference row below the expanded yield curve to the market curves.
internal fun EarlyWarningContent(zeichen: List<Fruehwarnung.Zeichen>?, state: AppState? = null, zuKurven: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth()) {
        if (state != null) MarketInfoHeader(state, "fruehwarnung", S.fwTitel, S.fwHinweis) else MarketInfoHeader(S.fwTitel, S.fwHinweis)
        when {
            zeichen == null -> EmptyHint(S.trLaedt)
            zeichen.isEmpty() -> EmptyHint(S.heatmapLeer)
            else -> {
                val rot = zeichen.count { it.ampel == Fruehwarnung.Ampel.ROT }
                val gelb = zeichen.count { it.ampel == Fruehwarnung.Ampel.GELB }
                // Points on their own line, the summary below across the full width so that nothing wraps
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        for (z in zeichen) {
                            TrafficLightDot(earlyWarningLightSymbol(z.ampel), earlyWarningLightColor(z.ampel), Modifier.padding(end = 6.dp))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(S.fwSummary(rot, gelb, zeichen.size), style = MaterialTheme.typography.titleSmall)
                }
                var offen by remember { mutableStateOf<String?>(null) }
                for (z in zeichen) {
                    val auf = offen == z.schluessel
                    Column(Modifier.fillMaxWidth().clickable { offen = if (auf) null else z.schluessel }.animateContentSize()
                        .padding(horizontal = 20.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TrafficLightDot(earlyWarningLightSymbol(z.ampel), earlyWarningLightColor(z.ampel))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(S.fwName(z.schluessel), style = MaterialTheme.typography.titleSmall)
                                Text(S.fwSituation(z.schluessel, z.ampel.ordinal), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(earlyWarningValue(z), style = MaterialTheme.typography.titleSmall, softWrap = false)
                        }
                        // Review across the full width below title and value
                        when (z.schluessel) {
                            Fruehwarnung.TREND_DAX -> WarningShortRow(WarnRueckblick.TREND, "dax", Modifier.padding(start = 30.dp))
                            Fruehwarnung.TREND_SP500 -> WarningShortRow(WarnRueckblick.TREND, modifier = Modifier.padding(start = 30.dp))
                            else -> WarningShortRow(z.schluessel, modifier = Modifier.padding(start = 30.dp))
                        }
                        // VIX and VIX against VIX3M come via Yahoo Finance
                        if (z.schluessel == Fruehwarnung.VIX || z.schluessel == Fruehwarnung.VIX_STRUKTUR) {
                            Text(sourcesText(S.quelleVixYahoo), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 30.dp, top = 2.dp))
                        }
                        // Only if the series ends with the value shown
                        if (z.verlauf.lastOrNull()?.second == z.wert) SinceLevelRow(z.verlauf, Modifier.padding(start = 30.dp))
                        if (auf) {
                            // [0.83] Profile of the yield curve and the Sahm rule before the history, the explanation shortens to the calculation
                            val steckbrief = when (z.schluessel) { Fruehwarnung.ZINSKURVE -> "zinskurve"; Fruehwarnung.SAHM -> "sahm"; else -> null }
                            if (steckbrief != null) AnalysisProfileSheet(steckbrief, Modifier.padding(top = 8.dp), mitName = false, rand = 0.dp)
                            Spacer(Modifier.height(6.dp))
                            FreeHistoryChart(z.verlauf, if (z.schluessel == Fruehwarnung.VIX_STRUKTUR) 1.0 else if (z.schluessel == Fruehwarnung.VIX) 20.0 else if (z.schluessel == Fruehwarnung.VIX_ABSTAND) Fruehwarnung.ABSTAND_SCHWELLE else 0.0)
                            if (z.zeilen.isNotEmpty()) CreditRows(z.zeilen)
                            BulletText(
                                S.fwExplanation(z.schluessel).let { if (steckbrief != null) it.substringBefore("\n\n") else it },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (z.schluessel == Fruehwarnung.ZINSKURVE && zuKurven != null) LinkText(S.mkTitel, Modifier.padding(top = 6.dp), zuKurven)
                        }
                    }
                }
                // Notice of the BLS on the fetched data has been in the page's source appendix since 0.84 (sentimentSources)
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

// Value of a signal in the matching unit.
private fun earlyWarningValue(z: Fruehwarnung.Zeichen): String = when (z.schluessel) {
    Fruehwarnung.ZINSKURVE, Fruehwarnung.SAHM -> (if (z.wert >= 0) "+" else "−") + Fmt.num(kotlin.math.abs(z.wert), 2) + " " + S.fwPunkte
    Fruehwarnung.VIX -> Fmt.num(z.wert, 1)
    Fruehwarnung.VIX_STRUKTUR -> Fmt.num(z.wert, 2)
    Fruehwarnung.STRESS -> (if (z.wert >= 0) "+" else "−") + Fmt.num(kotlin.math.abs(z.wert), 2)
    Fruehwarnung.HOCHZINS -> Fmt.num(z.wert, 2) + " " + S.fwPunkte
    else -> (if (z.wert >= 0) "+" else "−") + Fmt.pct(kotlin.math.abs(z.wert), 1)
}

internal fun earlyWarningLightSymbol(a: Fruehwarnung.Ampel): String = when (a) {
    Fruehwarnung.Ampel.GRUEN -> AmpelZeichen.GUT
    Fruehwarnung.Ampel.GELB -> AmpelZeichen.ACHTUNG
    Fruehwarnung.Ampel.ROT -> AmpelZeichen.KRITISCH
}

@Composable
internal fun earlyWarningLightColor(a: Fruehwarnung.Ampel): Color = when (a) {
    Fruehwarnung.Ampel.GRUEN -> LocalSignal.current.up
    Fruehwarnung.Ampel.GELB -> LocalSignal.current.warn
    Fruehwarnung.Ampel.ROT -> LocalSignal.current.down
}

// History with its own scale and a line at schwelle. From ten points on a line, below that one bar per point (see
// history rendering). The finger reads: tapping or dragging shows time and value of the nearest point in the chart.
// Without tapping (since 0.81) it shows: last value at the end of the line, value of the threshold at the left edge of its line, below
// the chart first and last date (for recessions in between their start years) and the legend of the bands.
@Composable
internal fun FreeHistoryChart(
    punkte: List<Pair<Long, Double>>,
    schwelle: Double,
    wertText: (Double) -> String = { Fmt.num(it, 1) },
    zeitText: (Long) -> String = { Fmt.date(it) },
    // ohneLuecken: points evenly spaced instead of by time of day, so that nights and weekends do not produce long straight lines
    ohneLuecken: Boolean = false,
    // Fixed scale (for example 0 to 100), otherwise according to the values
    skala: ClosedFloatingPointRange<Double>? = null,
    // Background of the card: with it the threshold value sits on a backing and stays readable where the curve crosses it
    schwelleGrund: Color? = null,
) {
    if (punkte.size < 2) return
    val art = Verlaufsdarstellung.kindFor(punkte.size)
    val farbe = MaterialTheme.colorScheme.onSurface
    val linie = MaterialTheme.colorScheme.outlineVariant
    val schrift = MaterialTheme.colorScheme.onSurfaceVariant
    val klein = MaterialTheme.typography.labelSmall
    val messer = rememberTextMeasurer()
    // Band at the top above the line for the last value (and the selection): at least 16 dp, with a large font as tall as the line plus room for the dot at the line end,
    // so that the label never touches the line
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    val bandH = remember(klein, dichte) { with(dichte) { maxOf(16.dp.toPx(), messer.measure("0", klein).size.height.toFloat() + 3.dp.toPx()).toDp() } }
    var gewaehlt by remember(punkte) { mutableStateOf<Int?>(null) }
    val lo = skala?.start ?: minOf(punkte.minOf { it.second }, schwelle)
    val hi = (skala?.endInclusive ?: maxOf(punkte.maxOf { it.second }, schwelle)).let { if (it - lo < 1e-9) lo + 1 else it }
    val t0 = punkte.first().first
    val t1 = punkte.last().first.coerceAtLeast(t0 + 1L)
    // Nearest point to a position x of width breite: for a line by time, for bars by column
    fun nextOne(x: Float, breite: Float): Int =
        if (art == Verlaufsdarstellung.Art.LINIE && ohneLuecken) {
            ((x / breite).coerceIn(0f, 1f) * (punkte.size - 1)).roundToInt()
        } else if (art == Verlaufsdarstellung.Art.LINIE) {
            val ziel = t0 + ((x / breite).coerceIn(0f, 1f) * (t1 - t0)).toLong()
            punkte.indices.minByOrNull { kotlin.math.abs(punkte[it].first - ziel) } ?: 0
        } else (x / (breite / punkte.size)).toInt().coerceIn(0, punkte.size - 1)
    // A time maps to a place of width breite; without gaps the points are placed by position, so a time is located via
    // the position between its neighbors
    fun xForTime(t: Long, breite: Float): Float = if (!ohneLuecken) (t - t0).toFloat() / (t1 - t0) * breite else {
        var lo2 = 0
        var hi2 = punkte.size - 1
        while (hi2 - lo2 > 1) { val m = (lo2 + hi2) / 2; if (punkte[m].first <= t) lo2 = m else hi2 = m }
        val a = punkte[lo2].first; val b = punkte[hi2].first
        val f = if (b > a) ((t - a).toFloat() / (b - a)).coerceIn(0f, 1f) else 0f
        (lo2 + f) / (punkte.size - 1) * breite
    }
    Column {
    Canvas(
        Modifier.fillMaxWidth().height(bandH + 52.dp).padding(vertical = 4.dp).fingerScrub(punkte) { p, groesse ->
            gewaehlt = p?.let { nextOne(it.x, groesse.width.toFloat()) }
        },
    ) {
        val oben = bandH.toPx()
        fun x(t: Long) = xForTime(t, size.width)
        fun xi(i: Int) = if (ohneLuecken) i.toFloat() / (punkte.size - 1) * size.width else x(punkte[i].first)
        fun y(v: Double) = oben + (size.height - oben) * (1f - ((v.coerceIn(lo, hi) - lo) / (hi - lo)).toFloat())
        drawLine(linie, Offset(0f, y(schwelle)), Offset(size.width, y(schwelle)), strokeWidth = 1.5f)
        val spalte = size.width / punkte.size
        if (art == Verlaufsdarstellung.Art.LINIE) {
            val p = Path()
            punkte.forEachIndexed { i, (_, v) -> if (i == 0) p.moveTo(xi(i), y(v)) else p.lineTo(xi(i), y(v)) }
            drawPath(p, farbe, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            // Last value in the color of the line, top right above the chart; when dragging the selection is shown there
            if (gewaehlt == null) {
                val e = messer.measure(wertText(punkte.last().second), klein.copy(color = farbe))
                drawCircle(farbe, 3.dp.toPx(), Offset(xi(punkte.size - 1).coerceAtMost(size.width - 3.dp.toPx()), y(punkte.last().second)))
                drawText(e, topLeft = Offset((size.width - e.size.width).coerceAtLeast(0f), 0f))
            }
        } else {
            val breite = (spalte * 0.6f).coerceAtMost(24.dp.toPx())
            punkte.forEachIndexed { i, (_, v) ->
                val mitte = spalte * i + spalte / 2
                val yv = y(v)
                val yb = y(lo)
                drawRoundRect(farbe.copy(alpha = if (gewaehlt == i) 1f else 0.7f), Offset(mitte - breite / 2, minOf(yv, yb - 2.dp.toPx())), Size(breite, maxOf(yb - yv, 2.dp.toPx())), CornerRadius(2.dp.toPx(), 2.dp.toPx()))
            }
        }
        // Value of the threshold small at the left edge of its line. It is placed where its area touches neither line nor bar nor
        // the last value: preferably left, above or below the threshold, otherwise further right along the threshold,
        // finally left in the free band at the top (the line never runs there). Drawn after the curve, with a backing.
        run {
            val m = messer.measure(wertText(schwelle), klein.copy(color = schrift))
            val ys = y(schwelle)
            val huelle = VerlaufHuelle(size.width.toInt().coerceAtLeast(1))
            if (art == Verlaufsdarstellung.Art.LINIE) {
                huelle.lineFor(FloatArray(punkte.size) { xi(it) }, FloatArray(punkte.size) { y(punkte[it].second) })
                val e = messer.measure(wertText(punkte.last().second), klein)
                val r = 3.dp.toPx()
                val ex = xi(punkte.size - 1).coerceAtMost(size.width - r)
                val ey = y(punkte.last().second)
                huelle.drawBox(ex - r, ey - r, ex + r, ey + r)
                if (gewaehlt == null) huelle.drawBox((size.width - e.size.width).coerceAtLeast(0f), 0f, size.width, e.size.height.toFloat())
            } else {
                val breite = (spalte * 0.6f).coerceAtMost(24.dp.toPx())
                punkte.forEachIndexed { i, (_, v) ->
                    val mitte = spalte * i + spalte / 2
                    huelle.drawBox(mitte - breite / 2, minOf(y(v), y(lo) - 2.dp.toPx()), mitte + breite / 2, y(lo))
                }
            }
            val davor = (0 until punkte.size).filter { xi(it) <= m.size.width + 6.dp.toPx() }.map { punkte[it].second }
            val kurveDarueber = davor.isNotEmpty() && davor.average() >= schwelle
            val flaecheB = m.size.width.toFloat() + 4.dp.toPx()
            val st = VerlaufPlatz.placeOf(
                huelle, size.width, flaecheB, m.size.height.toFloat(), ys, 1.dp.toPx(),
                untenBevorzugt = art != Verlaufsdarstellung.Art.LINIE || kurveDarueber, maxY = size.height + 2.dp.toPx(),
                rand = 2.dp.toPx(), schritt = 4.dp.toPx(),
            )
            if (schwelleGrund != null) drawRoundRect(schwelleGrund.copy(alpha = 0.9f), Offset(st.x, st.y), Size(flaecheB, m.size.height.toFloat()), CornerRadius(2.dp.toPx(), 2.dp.toPx()))
            drawText(m, topLeft = Offset(st.x + if (schwelleGrund != null) 2.dp.toPx() else 0f, st.y))
        }
        gewaehlt?.let { i ->
            val (t, v) = punkte[i]
            val px = if (art == Verlaufsdarstellung.Art.LINIE) xi(i) else spalte * i + spalte / 2
            drawLine(schrift, Offset(px, oben), Offset(px, size.height), strokeWidth = 1f)
            drawCircle(farbe, 3.dp.toPx(), Offset(px, y(v)))
            val m = messer.measure(zeitText(t) + "  " + wertText(v), klein.copy(color = schrift))
            drawText(m, topLeft = Offset((px - m.size.width / 2).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f)), 0f))
        }
    }
    // Time range: bars are one per column, their time range is the times of the first and last column
    val (rl, rr) = timeEdgeLabels(t0, t1, false, zeitText, zeitText)
    TimeEdgeRow(t0, t1, rl, rr, xZeit = ::xForTime)
    }
}

private fun comparisonOf(b: Barometer): String? = listOfNotNull(
    b.vortag?.let { S.sbVortag + " " + Fmt.num(it, 0) },
    b.woche?.let { S.sbWoche + " " + Fmt.num(it, 0) },
    b.monat?.let { S.sbMonat + " " + Fmt.num(it, 0) },
    b.jahr?.let { S.year + " " + Fmt.num(it, 0) },
).takeIf { it.isNotEmpty() }?.joinToString("  ")

@Composable
private fun bucketColor(s: Stufe): Color {
    val sig = LocalSignal.current
    return when (s) {
        Stufe.EXTREME_ANGST, Stufe.ANGST -> sig.down
        Stufe.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
        Stufe.GIER, Stufe.EXTREME_GIER -> sig.up
    }
}

// Semicircular scale from 0 (left, fear) to 100 (right, greed) with pointer.
@Composable
private fun Skala(wert: Double, modifier: Modifier, leer: Boolean = false) {
    val sig = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val zeiger = MaterialTheme.colorScheme.onSurface
    val farben = listOf(sig.down, sig.down.copy(alpha = 0.55f), grau.copy(alpha = 0.6f), sig.up.copy(alpha = 0.55f), sig.up)
    // Level boundaries as at CNN
    val grenzen = listOf(0.0, 25.0, 45.0, 55.0, 75.0, 100.0)
    val messer = rememberTextMeasurer()
    val enden = MaterialTheme.typography.labelSmall.copy(color = grau)
    Box(modifier) {
        Canvas(Modifier.matchParentSize()) {
            // Below the ends of the arc are „0“ and „100“; one text line stays free for that
            val ende = messer.measure("100", enden)
            val randH = ende.size.height.toFloat()
            val dicke = (size.height - randH) * 0.16f
            val r = minOf(size.width / 2f, size.height - randH) - dicke / 2f
            val mitte = Offset(size.width / 2f, size.height - randH - dicke / 4f)
            val ecke = Offset(mitte.x - r, mitte.y - r)
            for (i in 0 until 5) {
                val von = 180f + (grenzen[i] / 100.0 * 180.0).toFloat() + 1.5f
                val weite = ((grenzen[i + 1] - grenzen[i]) / 100.0 * 180.0).toFloat() - 3f
                drawArc(farben[i], von, weite, useCenter = false, topLeft = ecke, size = Size(2 * r, 2 * r), style = Stroke(dicke, cap = StrokeCap.Butt))
            }
            // Without data there is no pointer, only the arc
            if (!leer) {
                val w = (PI * (1.0 - wert.coerceIn(0.0, 100.0) / 100.0)).toFloat()
                val spitze = Offset(mitte.x + cos(w) * r * 0.82f, mitte.y - sin(w) * r * 0.82f)
                drawLine(zeiger, mitte, spitze, strokeWidth = dicke * 0.45f, cap = StrokeCap.Round)
                drawCircle(zeiger, radius = dicke * 0.45f, center = mitte)
            }
            for ((text, mx) in listOf("0" to mitte.x - r, "100" to mitte.x + r)) {
                val m = messer.measure(text, enden)
                drawText(m, topLeft = Offset((mx - m.size.width / 2f).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f)), mitte.y + dicke / 4f + 1.dp.toPx()))
            }
        }
    }
}

// History of the sentiment values on the fixed scale from 0 to 100 with the middle at 50: time range, last value and middle
// labelled as with every history (FreeHistoryChart).
@Composable
private fun HistorySparkline(punkte: List<Pair<Long, Double>>) {
    FreeHistoryChart(punkte, 50.0, wertText = { Fmt.num(it, 0) }, skala = 0.0..100.0, schwelleGrund = MaterialTheme.colorScheme.surfaceContainer)
}

@Composable
private fun WsbList(titel: String, werte: List<Stimmungsbarometer.WsbWert>, aenderungen: Map<String, Double>, onOpen: (String) -> Unit) {
    Text(titel, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
    // The first five, the rest on tap
    var alle by remember(werte) { mutableStateOf(false) }
    // Per security ticker and price change over five trading days (5.94), so that tone and price stand side by side;
    // entries wrap to the next line as a whole
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth()) {
        for (w in if (alle) werte else werte.take(5)) Row(
            Modifier.textClick(0.dp, 14.dp) { onOpen(w.ticker) }.padding(end = 14.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(w.ticker, style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link, maxLines = 1, softWrap = false)
            aenderungen[w.ticker.uppercase()]?.let { c ->
                Text(
                    "\u00A0" + Fmt.signedPct(c, 0), style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false,
                    color = if (c >= 0) LocalSignal.current.up else LocalSignal.current.down,
                )
            }
        }
    }
    if (werte.size > 5) Text(
        if (alle) S.less else S.bbAll(werte.size), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
        modifier = Modifier.textClick(0.dp) { alle = !alle }.padding(vertical = 6.dp),
    )
}
