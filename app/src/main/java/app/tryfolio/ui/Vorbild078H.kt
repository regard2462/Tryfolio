package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import app.tryfolio.market.Catalog
import app.tryfolio.i18n.Runde4Texte
import app.tryfolio.i18n.Runde7Texte
import app.tryfolio.i18n.Runde7bTexte
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.items
import kotlinx.coroutines.launch
import app.tryfolio.engine.NportBestand
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.BoxWithConstraints
import app.tryfolio.AppState
import app.tryfolio.engine.Beitraege
import app.tryfolio.engine.Durchschau
import app.tryfolio.engine.HeatmapBeschriftung
import app.tryfolio.engine.Komponenten
import app.tryfolio.i18n.EtfAnbieterTexte
import app.tryfolio.i18n.EtfTexte
import app.tryfolio.market.Symbols
import app.tryfolio.engine.KurszielLage
import app.tryfolio.engine.WatchBreite
import app.tryfolio.i18n.S
import kotlin.math.abs

// Building blocks (0.76): contributions to the day's movement for ETFs and indices, price target range of the analysts and
// breadth of the watchlist.

@Composable
private fun successRateColor(v: Double): androidx.compose.ui.graphics.Color {
    val signal = LocalSignal.current
    return when {
        v > 0.0005 -> signal.up
        v < -0.0005 -> signal.down
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

// Widths of the two number columns of the component list (weight and change today), the same in header and row.
// Minimum width plus measured width of header text and sample value, so that nothing is cut off with large fonts.
internal val GEWICHT_SPALTE = 60.dp
internal val AENDERUNG_SPALTE = 72.dp

@Composable
internal fun numberColumnWidths(): Pair<androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp> {
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val d = androidx.compose.ui.platform.LocalDensity.current
    val kopf = MaterialTheme.typography.labelMedium
    val wert = MaterialTheme.typography.bodyMedium
    val g = app.tryfolio.i18n.Runde15Texte.t("etf.gewicht")
    val a = app.tryfolio.i18n.Runde15Texte.t("etf.aenderung")
    return remember(d.density, d.fontScale, g, a, kopf, wert) {
        fun px(t: String, s: androidx.compose.ui.text.TextStyle) = messer.measure(t, s, softWrap = false).size.width
        with(d) {
            val gb = maxOf(px(g, kopf), px("00,00 %", wert)).toDp() + 2.dp
            val ab = maxOf(px(a, kopf).toDp(), px("0,00 %", wert).toDp() + 20.dp) + 2.dp
            maxOf(GEWICHT_SPALTE, gb) to maxOf(AENDERUNG_SPALTE, ab)
        }
    }
}

// One row per component: logo, name (wraps at word boundaries, never cut off), on the right the day's change with a
// drawn triangle. Weight and contribution are shown by the heatmap above (area and color). trenner: fine line at the top.
@Composable
internal fun ComponentRow(state: AppState, e: Komponenten.Komponente, trenner: Boolean, mitGewicht: Boolean = false, onClick: (() -> Unit)? = null) {
    val (gewichtBreite, aenderungBreite) = numberColumnWidths()
    Column(Modifier.fillMaxWidth()) {
        if (trenner) SeparatorLine(
            Modifier.padding(horizontal = 20.dp), thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        )
        Row(
            Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InstrumentLogo(state, e.symbol.ifBlank { e.name }, e.name, size = 28)
            Spacer(Modifier.width(12.dp))
            NameText(e.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            // Weight in the fund in a fixed column before today's change (the header row names both columns)
            if (mitGewicht) {
                Text(
                    Fmt.pct(e.anteil * 100.0, 2), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(gewichtBreite),
                )
                Spacer(Modifier.width(12.dp))
            }
            val a = e.aenderung
            androidx.compose.foundation.layout.Box(if (mitGewicht) Modifier.width(aenderungBreite) else Modifier, contentAlignment = Alignment.CenterEnd) {
                if (a != null) MetricValue(a, Fmt.pct(abs(a), 2), style = MaterialTheme.typography.bodyMedium)
                else Text("–", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
    }
}

// Members of an index with weight by market value and day's change, sorted by weight. In the page's Merker:
// nothing is fetched and computed again when scrolling back. Without members in the catalog the list stays empty.
@Composable
internal fun loadIndexComponents(state: AppState, symbol: String, merker: SeitenMerker): List<Komponenten.Komponente> {
    val schluessel = Beitraege.indexKey(symbol)
    var liste by remembered<List<Komponenten.Komponente>>(merker, "index/komponenten") { emptyList() }
    LaunchedEffect(symbol) {
        if (schluessel == null || liste.isNotEmpty()) return@LaunchedEffect
        val w = runCatching { state.heatmapFor(schluessel) }.getOrDefault(emptyList()).filter { it.aenderung != null && it.gewicht > 0 }
        val anteile = Beitraege.normalizedWeights(w.map { it.gewicht })
        liste = Komponenten.sortiert(w.mapIndexed { i, h -> Komponenten.Komponente(h.symbol, h.name, anteile[i], h.aenderung) })
    }
    return liste
}

// Holdings of an ETF (positions, industries, asset classes); null as long as they are not there or there are none.
@Composable
internal fun loadEtfHoldings(state: AppState, symbol: String, merker: SeitenMerker): Durchschau.Bestand? {
    var bestand by remembered<Durchschau.Bestand?>(merker, "etf/bestand") { null }
    var geholt by remembered(merker, "etf/geholt") { false }
    LaunchedEffect(symbol) {
        if (geholt) return@LaunchedEffect
        bestand = state.etfHoldings(symbol)
        geholt = true
    }
    return bestand
}

// Positions of an ETF with the day's change of their holdings, sorted by share; without a price the change stays empty.
@Composable
internal fun loadEtfComponents(state: AppState, symbol: String, merker: SeitenMerker, bestand: Durchschau.Bestand?): List<Komponenten.Komponente> {
    var liste by remembered<List<Komponenten.Komponente>>(merker, "etf/komponenten") { emptyList() }
    LaunchedEffect(bestand) {
        val pos = bestand?.positionen.orEmpty().filter { it.anteil.isFinite() && it.anteil > 0 }
        if (pos.isEmpty() || liste.isNotEmpty()) return@LaunchedEffect
        val kurse = state.breakthroughQuotes(pos.map { it.symbol }.filter { it.isNotBlank() })
        liste = Komponenten.sortiert(
            pos.map { p -> Komponenten.Komponente(p.symbol, NportBestand.shortSecurityName(p.name), p.anteil, app.tryfolio.engine.Runde10a.heatmapChange(kurse[p.symbol])) },
        )
    }
    return liste
}

// Complete holdings of a US ETF from the SEC's N-PORT filing (null for other funds or without a response); in the page's Merker.
// fertig: the query is finished (with or without holdings). After that the largest positions without a ticker are resolved via the ISIN.
internal class NportLage(val anzeige: NportBestand.Anzeige?, val fertig: Boolean)

@Composable
internal fun loadEtfNport(state: AppState, symbol: String, merker: SeitenMerker): NportLage {
    var anzeige by remembered<NportBestand.Anzeige?>(merker, "etf/nport") { null }
    var geholt by remembered(merker, "etf/nport/geholt") { false }
    var aufgeloest by remembered(merker, "etf/nport/aufgeloest") { false }
    LaunchedEffect(symbol) {
        if (!geholt) {
            anzeige = try { state.etfNport(symbol) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            geholt = true
        }
        val a = anzeige
        if (a != null && !aufgeloest) {
            anzeige = try { state.resolveEtfNport(a) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { a }
            aufgeloest = true
        }
    }
    return NportLage(anzeige, geholt)
}

// That many components are shown individually in the small card, that many in the large view (the rest as "Sonstige", others)
private const val KLEIN_EINZELN = 30
private const val GROSS_EINZELN = 300

private fun asOfDay(iso: String): String = runCatching {
    Fmt.date(java.time.LocalDate.parse(iso.take(10)).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli())
}.getOrDefault(iso)

// What is shown below the card: the last tapped tile without a known ticker. art: INFO with price or without, SUCHE while the
// search for the security is running, KEIN_WERT if neither ISIN nor name yielded a tradable security.
private enum class KachelArt { INFO, SUCHE, KEIN_WERT }

private class KachelMeldung(val kachel: Komponenten.Kachel, val art: KachelArt)

// Heatmap below the chart of an index or ETF: area by weight, color by day's change, like the heatmap of the
// Markets page. The small card has a button to enlarge; the large view shows as many components individually as the source
// names. Every tile of a component is tappable: with a known ticker it opens the security page, otherwise it searches for the security
// via ISIN or name and opens it, or says below the card that no tradable security was found. "Sonstige" opens the
// list of the remaining positions where the source names them, otherwise the reason. For US ETFs the holdings come completely from the
// N-PORT filing (fund list or search by the name of the series), otherwise the source only names the ten largest positions. Source
// and date are shown on the small as on the large card.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComponentHeatmap(state: AppState, symbol: String, merker: SeitenMerker, etf: Boolean, onFinder: (() -> Unit)? = null, onRoute: (String) -> Unit = {}, onOpen: (String) -> Unit) {
    val yahooListe = if (etf) loadEtfComponents(state, symbol, merker, loadEtfHoldings(state, symbol, merker)) else loadIndexComponents(state, symbol, merker)
    val lage = if (etf) loadEtfNport(state, symbol, merker) else null
    val nport = lage?.anzeige
    val voll = nport != null && nport.komponenten.size >= 2
    val liste = if (nport != null && voll) nport.komponenten else yahooListe
    // Until the list is there, a placeholder keeps the card's height free; it is removed smoothly if there is none after the load deadline
    // Finished: the queries are done; only then (after a short deadline for the prices) is the placeholder removed without a list
    val bestandFertig by remembered(merker, "etf/geholt") { false }
    val abfrageFertig = if (etf) bestandFertig && lage?.fertig == true else false
    if (liste.size < 2) { HeatmapPlaceholder(symbol, etf, abfrageFertig, onRoute); return }
    // A bond ETF has bonds as positions, without prices and without company names: no heatmap of gray area
    if (etf && NportBestand.isBondList(liste.map { it.name })) return
    var gross by remember { mutableStateOf(false) }
    var bildOffen by remember { mutableStateOf(false) }
    var meldung by remember { mutableStateOf<KachelMeldung?>(null) }
    var sonstigeAb by remember { mutableStateOf<Int?>(null) }
    val oeffnen by androidx.compose.runtime.rememberUpdatedState(onOpen)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Position without a ticker: search by ISIN or name; a hit opens the stock, otherwise it is stated below the card
    fun handleGlobeTap(k: Komponenten.Kachel, zumOeffnen: (String) -> Unit) {
        meldung = KachelMeldung(k, KachelArt.SUCHE)
        scope.launch {
            val s = try { state.symbolForPosition(k.isin, k.name) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            if (s != null) { meldung = null; zumOeffnen(s) } else meldung = KachelMeldung(k, KachelArt.KEIN_WERT)
        }
    }
    fun tilesOf(hoechstens: Int, zumOeffnen: (String) -> Unit): List<FirmaKachel> {
        // The remainder tile names no number: card (from rank 31) and full screen (from rank 301) combine different numbers
        // of securities, two numbers would look like a contradiction. The number and the rank at which the list starts are in the sheet.
        val rest = Runde4Texte.t("hm.sonstige")
        return Komponenten.tilesOf(liste, etf, rest, hoechstens).map { k ->
            val ziel = k.symbol?.takeIf { it.isNotBlank() }
            val tipp: () -> Unit = when {
                k.rest -> { { sonstigeAb = hoechstens } }
                ziel != null -> { { zumOeffnen(ziel) } }
                else -> { { handleGlobeTap(k, zumOeffnen) } }
            }
            FirmaKachel(ziel?.let { HeatmapBeschriftung.companyTicker(it) }, k.name, k.gewicht, k.aenderung, null, tipp)
        }
    }
    val klein = remember(liste, etf) { tilesOf(KLEIN_EINZELN) { oeffnen(it) } }
    val nurZehn = etf && lage?.fertig == true && !voll
    // For US funds the complete holdings only arrive after the query at the SEC: until then the card of the ten largest
    // positions is shown and says so, so that the later rebuild is not a silent change of source
    val untertext = when {
        nurZehn -> Runde7Texte.t(if (NportBestand.usTicker(symbol)) "hm.nurZehnUs" else "hm.nurZehnWelt")
        etf && lage?.fertig != true && NportBestand.usTicker(symbol) -> Runde7bTexte.t("hm.laedt")
        else -> null
    }
    val stand = if (nport != null && voll) asOfDay(nport.stand) else null
    // List from the provider (name and author in the source appendix) or, as an approximation, from a US twin (SEC N-PORT)
    val anbieter = nport?.herkunft?.anbieter
    val zwilling = nport?.herkunft?.zwilling
    if (stand != null) {
        if (anbieter != null) ReportSources(QuelleLink(anbieter.quelle, anbieter.seite))
        else ReportSources(QuelleLink(NportBestand.QUELLE_NAME, NportBestand.QUELLE_SEITE))
    }
    val indexArt = zwilling?.let { EtfAnbieterTexte.t(if (it.gleicherIndex) "hm.indexGleich" else "hm.indexAehnlich") }.orEmpty()
    val naeherungOhne = zwilling?.let { EtfAnbieterTexte.t("hm.naeherung", it.ticker, indexArt) }
    // [0.88 wave 1] Securities lending of the US fund (N-PORT): a line below the card, only with information
    val leihe = nport?.verliehen?.takeIf { voll && it >= 0.0005 }?.let { app.tryfolio.i18n.Welle1SecTexte.t("nport.verliehen", Fmt.pct(it * 100, 1)) }
    val naeherung = listOfNotNull(naeherungOhne, leihe).joinToString("\n").ifEmpty { null }
    // Source and date: N-PORT with the report date of the filing, otherwise Yahoo Finance (ETF) or the catalog (index) with the day of the prices
    // The day of the prices is the day of the quote of the index or fund, not today's: before trading starts the card shows
    // the last session, the lists with pre-market price then differ (864)
    val heute = Fmt.date(state.quotes.value[symbol]?.marketTime?.takeIf { it > 0 } ?: System.currentTimeMillis())
    val kopfText = when {
        stand != null && anbieter != null -> EtfAnbieterTexte.t("hm.standAnbieter", anbieter.anzeige, stand)
        stand != null && zwilling != null -> EtfAnbieterTexte.t("hm.standNaeherung", zwilling.ticker, stand, indexArt)
        stand != null -> Runde4Texte.t("hm.standNport", stand)
        // Yahoo switched off: the tiles carry no prices, the subline claims no source from today
        etf && app.tryfolio.engine.Quellenwahl.isMainSourceOff() -> app.tryfolio.i18n.Runde15Texte.t("hm.quelleAus", app.tryfolio.i18n.Runde12Texte.sourceNameOf(app.tryfolio.engine.Quellenrang.Q.YAHOO))
        etf -> Runde7Texte.t("hm.quelleYahoo", heute)
        else -> Runde7Texte.t("hm.quelleIndex", heute)
    }
    val flaeche = Runde7Texte.t(if (etf) "hm.flaecheFonds" else "hm.flaecheIndex")
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // [0.84] Without a source line above the card (request of 29.11.)
            Spacer(Modifier.weight(1f))
            // The heatmap of a fund or index as an image: preview, save, share
            ImageExportButton(app.tryfolio.i18n.BildVorschauTexte.t("heat.knopf")) { bildOffen = true }
            IconButton(onClick = { gross = true }) { Icon(Icons.Filled.OpenInFull, Runde4Texte.t("hm.gross")) }
        }
        CompanyTreemap(klein, 220.dp, flaeche)
        // [0.84] Without the sentence on the ten largest positions (request of 29.11.)
        HeatmapSubline(meldung, naeherung)
        // A line to the stock finder with this ETF as the universe
        if (etf && onFinder != null) ActionLineWide(app.tryfolio.i18n.FinderEtfTexte.t("eintritt")) { onFinder() }
    }
    if (bildOffen) ImageExportDialog(
        schluessel = null, onZu = { bildOffen = false }, onFehler = { state.showToast(S.exportFailed) },
        createExport = {
            componentHeatmapExportPage(
                abbreviatedName(symbol, state.quotes.value[symbol]?.name.orEmpty()), symbol, liste, etf, Runde4Texte.t("hm.sonstige"), kopfText,
            )
        },
    )
    if (gross) {
        val gk = remember(liste, etf) { tilesOf(GROSS_EINZELN) { gross = false; oeffnen(it) } }
        ModalBottomSheet(
            onDismissRequest = { gross = false; meldung = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Almost the whole screen: the height of the sheet minus header and the line below
                val hoehe = (if (maxHeight.value.isFinite()) maxHeight else 640.dp).minus(170.dp).coerceAtLeast(320.dp)
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Runde4Texte.t("hm.titelGross"), style = MaterialTheme.typography.titleSmall)
                        }
                        IconButton(onClick = { gross = false; meldung = null }) { Icon(Icons.Filled.Close, S.close) }
                    }
                    CompanyTreemap(gk, hoehe, flaeche)
                    HeatmapSubline(meldung, naeherung)
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
    sonstigeAb?.let { ab ->
        val alle = remember(liste) { Komponenten.sortiert(liste) }
        val uebrige = alle.drop(ab)
        // Share that is in no position (cash, bonds, derivatives, rounding); only for funds
        val unbekannt = if (etf) Komponenten.remainingShare(alle.sumOf { it.anteil }) else 0.0
        val grund = when {
            !etf || voll -> null
            NportBestand.usTicker(symbol) -> Runde7Texte.t("hm.nurZehnUs")
            else -> Runde7Texte.t("hm.nurZehnWelt")
        }
        ModalBottomSheet(
            onDismissRequest = { sonstigeAb = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            OtherComponentsSheet(
                state = state, uebrige = uebrige, ab = ab, unbekannt = unbekannt, grund = grund, quelle = kopfText,
                onZu = { sonstigeAb = null },
                onTipp = { k ->
                    val kachel = Komponenten.Kachel(k.symbol, k.name, k.anteil, k.aenderung, false, k.isin)
                    val ziel = k.symbol.takeIf { it.isNotBlank() }
                    val zumOeffnen: (String) -> Unit = { sonstigeAb = null; gross = false; oeffnen(it) }
                    if (ziel != null) zumOeffnen(ziel) else handleGlobeTap(kachel, zumOeffnen)
                },
                meldung = meldung,
            )
        }
    }
}

// Sheet "Sonstige": the positions that the card does not show individually, by weight, with share and day's change. If the list is missing
// (the source only names the largest positions), the reason is shown. A tap on a row opens the stock or searches for it.
@Composable
private fun OtherComponentsSheet(
    state: AppState, uebrige: List<Komponenten.Komponente>, ab: Int, unbekannt: Double, grund: String?, quelle: String,
    onZu: () -> Unit, onTipp: (Komponenten.Komponente) -> Unit, meldung: KachelMeldung?,
) {
    // Day's change of the positions without a price (beyond rank 300 the card fetches no prices): bulk queries when the sheet opens
    var nachgeladen by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    LaunchedEffect(uebrige) {
        val symbole = uebrige.filter { it.aenderung == null && it.symbol.isNotBlank() }.map { it.symbol }.distinct().take(200)
        for (stapel in symbole.chunked(40)) {
            val kurse = state.breakthroughQuotes(stapel, nurSammel = true)
            nachgeladen = nachgeladen + kurse.mapNotNull { (s, q) -> q.takeIf { it.prevClose > 0 }?.sitzungPct?.let { s to it } }
        }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Runde4Texte.t("hm.sonstige"), style = MaterialTheme.typography.titleSmall)
                Text(quelle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onZu) { Icon(Icons.Filled.Close, S.close) }
        }
        if (uebrige.isNotEmpty()) Text(
            Runde7bTexte.t("hm.sonstigeAb", uebrige.size.toString(), (ab + 1).toString(), Fmt.pct(uebrige.sumOf { it.anteil } * 100, 2)),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
        if (unbekannt >= Komponenten.REST_AB) Text(
            Runde7Texte.t("hm.sonstigeRest", Fmt.pct(unbekannt * 100, 2)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
        if (grund != null) Text(
            grund, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
        meldung?.let { Box(Modifier.padding(top = 4.dp)) { HeatmapSubline(it, null) } }
        if (uebrige.isNotEmpty()) androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
            items(uebrige.size, key = { i -> "s-" + i + uebrige[i].isin + uebrige[i].name }) { i ->
                val e = uebrige[i]
                Column(Modifier.fillMaxWidth()) {
                    if (i > 0) SeparatorLine(
                        Modifier.padding(horizontal = 20.dp), thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    )
                    Row(
                        Modifier.fillMaxWidth().clickable { onTipp(e) }.padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        InstrumentLogo(state, e.symbol.ifBlank { e.name }, e.name, size = 28)
                        Spacer(Modifier.width(12.dp))
                        NameText(e.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        Text(Fmt.pct(e.anteil * 100, 2), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
                        val a = e.aenderung ?: nachgeladen[e.symbol]
                        Spacer(Modifier.width(10.dp))
                        if (a != null) MetricValue(a, Fmt.pct(abs(a), 2), style = MaterialTheme.typography.bodyMedium)
                        else Text("–", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

// Below the card: name, weight and change of the last tapped tile without a known ticker (this way the name is also shown where
// the tile is too small for text), the search for the security or that none was found; plus, for sources with only ten positions,
// the sentence on why the rest is not broken down
@Composable
private fun HeatmapSubline(meldung: KachelMeldung?, nurZehnText: String?) {
    if (meldung == null && nurZehnText == null) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 6.dp)) {
        meldung?.let { m ->
            val k = m.kachel
            val a = k.aenderung
            val gewicht = Fmt.pct(k.gewicht * 100, 2)
            Text(
                when {
                    m.art == KachelArt.SUCHE -> Runde7Texte.t("hm.sucht", k.name)
                    m.art == KachelArt.KEIN_WERT -> Runde7Texte.t("hm.keinWert", k.name, gewicht)
                    a != null -> Runde4Texte.t("hm.info", k.name, gewicht, Fmt.signedPct(a, 2))
                    else -> Runde4Texte.t("hm.infoOhne", k.name, gewicht)
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (nurZehnText != null) Text(nurZehnText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
    }
}

// Components of an index: the ten largest, a tap shows up to fifty. Without members in the catalog the
// card stays away.
@Composable
internal fun IndexComponentsCard(state: AppState, symbol: String, merker: SeitenMerker, onOpen: (String) -> Unit) {
    if (Beitraege.indexKey(symbol) == null) {
        ReportModel(merker, "index", null)
        return
    }
    val liste = loadIndexComponents(state, symbol, merker)
    val alleZustand = merker.zustand("index/alle") { false }
    if (liste.isEmpty()) {
        ReportModel(merker, "index", null)
        return
    }
    val alle = alleZustand.value
    val weg = androidx.compose.runtime.rememberUpdatedState(onOpen)
    val modell = remember(liste, alle) {
        val gezeigt = if (alle) liste.take(50) else liste.take(10)
        val rows = ArrayList<ZeilenDaten>()
        gezeigt.forEachIndexed { i, e -> rows.add(ZeilenDaten("k-${e.symbol}") { ComponentRow(state, e, trenner = i > 0) { weg.value(e.symbol) } }) }
        if (liste.size > 10) {
            rows.add(ZeilenDaten("mehr") {
                Text(
                    if (alleZustand.value) S.less else S.bbAll(minOf(50, liste.size)), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
                    modifier = Modifier.textClick(20.dp) { alleZustand.value = !alleZustand.value }.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            })
        }
        ListenModell(titel = "", gross = true, kern = null, zeilen = rows, immerOffen = true, kopf = { SectionHeader(S.vbKomponenten) })
    }
    ReportModel(merker, "index", modell)
}

internal fun LazyListScope.indexComponentsSection(merker: SeitenMerker) {
    listSection(merker, "index")
}

// Price target range of the analysts: bar from the lowest to the highest target, on it median and current price.
@Composable
internal fun PriceTargetRange(lage: KurszielLage.Lage, tiefText: String, medianText: String?, hochText: String, kursText: String) {
    val spur = MaterialTheme.colorScheme.surfaceContainerHigh
    val voll = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    val signal = LocalSignal.current
    val hell = MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(22.dp)) {
            val mitte = size.height / 2
            val h = 8.dp.toPx()
            drawRoundRect(spur, Offset(0f, mitte - h / 2), Size(size.width, h), CornerRadius(h / 2, h / 2))
            val x0 = size.width * lage.tiefPos
            val x1 = size.width * lage.hochPos
            drawRoundRect(voll, Offset(x0, mitte - h / 2), Size((x1 - x0).coerceAtLeast(h), h), CornerRadius(h / 2, h / 2))
            lage.medianPos?.let { p ->
                drawRect(hell, Offset(size.width * p - 1.5.dp.toPx(), mitte - 9.dp.toPx()), Size(3.dp.toPx(), 18.dp.toPx()))
            }
            drawCircle(signal.link, 6.dp.toPx(), Offset(size.width * lage.kursPos, mitte))
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(S.vbTief + " " + tiefText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            if (medianText != null) Text(S.vbMedian + " " + medianText, style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
            Text(S.vbHoch + " " + hochText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
        Text(S.vbKurs + " " + kursText, style = MaterialTheme.typography.bodySmall, color = signal.link, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp))
        // If the price is below the median of the targets, there is room upwards (green), above it it is already further (red)
        lage.abweichung?.let { a ->
            val richtung = if (kotlin.math.abs(a) < 0.5) 0 else if (a < 0) -1 else 1
            Text(
                S.vbPriceMedian(Fmt.pct(kotlin.math.abs(a), 0), richtung), style = MaterialTheme.typography.bodySmall,
                color = signal.forChange(-richtung.toDouble()), maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

// Breadth of the list: how many securities are up and down today, as a two-color bar, plus the mean.
@Composable
internal fun WatchBreadthRow(aenderungen: List<Double?>) {
    val b = WatchBreite.computeFrom(aenderungen)
    val gesamt = b.steigen + b.fallen + b.gleich
    if (gesamt == 0) return
    val signal = LocalSignal.current
    val spur = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            val r = CornerRadius(size.height / 2, size.height / 2)
            val wUp = size.width * b.steigen / gesamt
            val wDown = size.width * b.fallen / gesamt
            // The gray between green and red is lighter and a section of its own, rounded, with a small gap
            val luecke = 3.dp.toPx()
            val vonX = if (wUp > 0f) wUp.coerceAtLeast(size.height) + luecke else 0f
            val bisX = if (wDown > 0f) size.width - wDown.coerceAtLeast(size.height) - luecke else size.width
            if (bisX - vonX > 1f) drawRoundRect(spur, Offset(vonX, 0f), Size(bisX - vonX, size.height), r)
            if (wUp > 0f) drawRoundRect(signal.up, size = Size(wUp.coerceAtLeast(size.height), size.height), cornerRadius = r)
            if (wDown > 0f) drawRoundRect(signal.down, Offset(size.width - wDown.coerceAtLeast(size.height), 0f), Size(wDown.coerceAtLeast(size.height), size.height), r)
        }
        Row(Modifier.padding(top = 4.dp)) {
            Text(S.vbPositive(b.steigen), style = MaterialTheme.typography.bodySmall, color = signal.up, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(12.dp))
            Text(S.vbNegative(b.fallen), style = MaterialTheme.typography.bodySmall, color = signal.down, maxLines = 1, softWrap = false)
            Spacer(Modifier.weight(1f))
            b.mittel?.let { Text("Ø " + Fmt.signedPct(it, 2), style = MaterialTheme.typography.bodySmall, color = successRateColor(it), maxLines = 1, softWrap = false) }
        }
    }
}

// Placeholder of the heatmap (card: 8 dp at the top, header row 48 dp, treemap 220 dp, for ETFs the line to the stock finder, 4 dp at the bottom)
@androidx.compose.runtime.Composable
private fun HeatmapPlaceholder(symbol: String, etf: Boolean, fertig: Boolean, onRoute: (String) -> Unit) {
    // If Yahoo is switched off, the source is missing: the same short note as in Maerkte with the switch that opens the consent dialog
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahl.size
    val quelleAus = app.tryfolio.engine.Quellenwahl.isMainSourceOff()
    var weg by remember(symbol) { mutableStateOf(false) }
    // The space stays while loading (at most 40 s), so that nothing below slides down
    androidx.compose.runtime.LaunchedEffect(symbol, fertig, quelleAus) { if (quelleAus) return@LaunchedEffect; kotlinx.coroutines.delay(if (fertig) 4_000L else 40_000L); weg = true }
    androidx.compose.animation.AnimatedVisibility(
        visible = !weg,
        exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(250)) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(250)),
    ) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
            Spacer(Modifier.height(48.dp))
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(220.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) {
                if (quelleAus) DisabledSourcesNote(listOf(app.tryfolio.engine.Quellenrang.Q.YAHOO), onRoute)
                else androidx.compose.material3.CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
            }
            if (etf) Spacer(Modifier.height(56.dp))
        }
    }
}
