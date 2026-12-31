package app.tryfolio.ui

import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.data.WidgetVorgabe
import app.tryfolio.engine.Branchentrends
import app.tryfolio.engine.Durchbrueche
import app.tryfolio.engine.Sektortabelle
import app.tryfolio.engine.Themenkoerbe
import app.tryfolio.engine.TrendListe
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Symbols
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

// List „Branchen und Themen“ in the Trends tab: industries, theme baskets and themes of the breakthroughs in one list
// (assignment in engine/TrendListe.kt). The collapsed row looks like a security row: round symbol, name, a
// muted subline, on the right the price development. Expanded, further entries of the list follow: the industry's
// history, the stocks of the basket with width and median and the table of breakthroughs; with several parts, stocks
// and breakthroughs are behind an intermediate row.

// Data of the list for the selected period
internal class TrendListeDaten(
    val zeilen: List<TrendListe.Zeile>,
    // Prices of the industries are there
    val geladen: Boolean,
    val kurse: Map<String, List<Candle>>,
    val zahlen: Map<String, Map<String, Double>>,
    val quotes: Map<String, Quote>,
    val tage: Int,
    val inhalt: Durchbrueche.Inhalt?,
    val neuStand: NeuStand,
    val jetzt: Long,
    val deutsch: Boolean,
    val links: UriHandler,
    // Number of headlines per industry or theme ("Nachrichten" row); null while the news is not there
    val nachrichten: Map<String, Int>? = null,
    // P/E per stock of the baskets without a fund; null while loading
    val korbKgv: Map<String, Double>? = null,
)

// What is open: the row, within it the intermediate row (aktien or db:<thema>) and the subsection of the breakthrough table
@Stable
internal class TrendListeZustand {
    var offen by mutableStateOf<String?>(null)
    var teil by mutableStateOf<String?>(null)
    var unter by mutableStateOf<String?>(null)
    var info by mutableStateOf(false)
    var artikel by mutableStateOf<MarketApi.NewsItem?>(null)

    fun zeile(id: String) {
        offen = if (offen == id) null else id
        teil = null
        unter = null
    }

    fun partOf(k: String) {
        teil = if (teil == k) null else k
        unter = null
    }

    // Opens the row of a breakthrough theme with its table; returns the key of the row in the list
    fun themeForTrend(thema: String): String? {
        val e = TrendListe.entryForBreakthrough(thema) ?: return null
        offen = e.id
        teil = DB + thema
        unter = null
        return ZEILE + e.id
    }
}

private const val ZEILE = "t-"
private const val DB = "db:"
private const val AKTIEN = "aktien"
internal const val TREND_KOPF = "trend-kopf"

// Loads prices of the industries, changes of the basket securities and the breakthroughs and builds the rows from them. zeitraum: position
// in Branchentrends.ZEITRAEUME.
@Composable
internal fun rememberTrendList(state: AppState, zeitraum: Int): TrendListeDaten {
    val deutsch = I18n.lang == Lang.DE
    val links = appLinks()
    var kurse by remember { mutableStateOf<Map<String, List<Candle>>?>(null) }
    var themenKurse by remember { mutableStateOf<Map<String, List<Candle>>>(emptyMap()) }
    // P/E, dividend yield and fund size per ETF (one query for all)
    var zahlen by remember { mutableStateOf<Map<String, Map<String, Double>>>(emptyMap()) }
    val symbole = remember { Themenkoerbe.ALLE_SYMBOLE }
    var quotes by remember { mutableStateOf<Map<String, Quote>>(emptyMap()) }
    var korbKgv by remember { mutableStateOf<Map<String, Double>?>(null) }
    var inhalt by remember { mutableStateOf(state.knownBreakthroughContent()) }
    val nachrichten = rememberNewsIndustryCounts(state)
    var meldungen by remember { mutableStateOf(state.breakthroughState()) }
    var fertig by remember { mutableStateOf(meldungen != null) }
    LaunchedEffect(Unit) {
        coroutineScope {
            launch { kurse = state.sectorPrices() }
            // Theme ETFs of the rows without an industry: prices like the industry ETFs, one fetch
            launch { themenKurse = runCatching { state.closingPrices(TrendListe.THEMEN_ETFS, "1y") }.getOrDefault(emptyMap()) }
            launch { zahlen = runCatching { state.metricsFor(Branchentrends.BRANCHEN.map { it.symbol } + TrendListe.THEMEN_ETFS, Sektortabelle.FELDER) }.getOrDefault(emptyMap()) }
            launch { quotes = runCatching { state.market.snapshot(symbole) }.getOrDefault(emptyMap()) }
            launch { inhalt = state.breakthroughContent() }
            // Baskets without a fund (weight loss, hydrogen): P/E of the stocks, as with the ETF forwardPE before trailingPE
            launch {
                val s = TrendListe.KORB_OHNE_FONDS.flatMap { it.symbole }.distinct()
                val k = runCatching { state.metricsFor(s, Sektortabelle.FELDER) }.getOrDefault(emptyMap())
                korbKgv = s.mapNotNull { x -> Sektortabelle.zeile(x, null, k[x]).kgv?.let { x to it } }.toMap()
            }
        }
    }
    // If an ETF's yield is missing in the price response, it comes from the payments of the last twelve months
    LaunchedEffect(zahlen.isNotEmpty()) {
        if (zahlen.isEmpty()) return@LaunchedEffect
        val fehlt = (Branchentrends.BRANCHEN.map { it.symbol } + TrendListe.THEMEN_ETFS).distinct().filter { !app.tryfolio.engine.Runde10c.hasDividendYield(zahlen[it]) }
        if (fehlt.isEmpty()) return@LaunchedEffect
        val preise = runCatching { state.market.snapshot(fehlt) }.getOrDefault(emptyMap())
        val ergaenzt = HashMap<String, Map<String, Double>>()
        for (s in fehlt) {
            val summe = runCatching { app.tryfolio.engine.Analysis.dividends(state.dividendPastPayments(s)).trailing }.getOrNull() ?: continue
            val r = app.tryfolio.engine.Runde10c.yieldFromPayments(summe, preise[s]?.nativePrice ?: 0.0) ?: continue
            ergaenzt[s] = (zahlen[s] ?: emptyMap()) + ("yield" to r)
        }
        if (ergaenzt.isNotEmpty()) zahlen = zahlen + ergaenzt
    }
    // If the user consents to Google News, the breakthroughs reload right away
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsState()
    val googleAus = app.tryfolio.engine.QuelleLeer.isGoogleNewsOff().also { ausWahl.size }
    LaunchedEffect(deutsch, googleAus) {
        rethrowCancellation { state.breakthroughsOf() }.getOrNull()?.let { meldungen = it }
        fertig = true
    }
    val tage = Branchentrends.ZEITRAEUME.getOrElse(zeitraum) { 7 }
    // Basket securities: for one day from today's prices, otherwise from closing prices over the period
    var lang by remember(tage) { mutableStateOf<Map<String, Double>?>(null) }
    LaunchedEffect(tage) { if (tage > 1) lang = runCatching { ZeitraumKurse.changesOf(state, symbole, tage) }.getOrDefault(emptyMap()) }
    val koerbe = remember(quotes, lang, tage) {
        val aenderung = if (tage <= 1) quotes.mapNotNull { (s, q) -> q.takeIf { it.prevClose > 0 && it.price > 0 }?.let { s to it.sitzungPct } }.toMap() else lang.orEmpty()
        Themenkoerbe.KOERBE.associate { it.schluessel to Themenkoerbe.evaluate(it, aenderung) }
    }
    val alleKurse = remember(kurse, themenKurse) { themenKurse + kurse.orEmpty() }
    val kursJe = remember(alleKurse, tage) {
        (Branchentrends.BRANCHEN.map { it.symbol } + TrendListe.THEMEN_ETFS).mapNotNull { s -> alleKurse[s]?.let { Branchentrends.changeBetween(it, tage) }?.let { s to it } }.toMap()
    }
    // Time of the build so that the ages do not jump when scrolling
    val jetzt = remember(meldungen) { System.currentTimeMillis() }
    val bloecke = remember(inhalt, meldungen, jetzt) { Durchbrueche.trendBlocks(inhalt, meldungen.orEmpty(), jetzt) }
    val zeilen = remember(kursJe, koerbe, bloecke) { TrendListe.linesFor(kursJe, koerbe, bloecke) }
    // Without a fetch and without a stored state it says „Nicht geladen“, not „Keine neuen Durchbrüche“
    val neuStand = if (meldungen != null) NeuStand.GELADEN else if (fertig) NeuStand.FEHLT else NeuStand.LAEDT
    return remember(zeilen, kurse, alleKurse, zahlen, quotes, tage, inhalt, neuStand, jetzt, deutsch, links, nachrichten, korbKgv) {
        TrendListeDaten(zeilen, kurse != null, alleKurse, zahlen, quotes, tage, inhalt, neuStand, jetzt, deutsch, links, nachrichten, korbKgv)
    }
}

// The entries of the list. Each row and each expanded part is its own entry so that scrolling stays smooth.
internal fun LazyListScope.trendListSection(
    state: AppState, d: TrendListeDaten, z: TrendListeZustand, zeitraum: Int, onZeitraum: (Int) -> Unit, onOpen: (String) -> Unit,
    // News of an industry or a theme (identifier as TrendListe.Eintrag.id)
    onNews: (String) -> Unit = {},
) {
    item(key = TREND_KOPF, contentType = "kopf") {
        WidgetLongPress(state, WidgetVorgabe.sectorsCard(), Modifier.fillMaxWidth()) { InfoHeading(S.tlTitel) { z.info = true } }
        RangeSelector(
            HEATMAP_ZEITRAEUME, selected = HEATMAP_ZEITRAEUME.getOrNull(zeitraum),
            onSelect = { r -> onZeitraum(HEATMAP_ZEITRAEUME.indexOf(r).coerceAtLeast(0)) },
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
    if (!d.geladen) { item(key = "trend-laedt") { EmptyHint(S.trLaedt) }; return }
    if (d.zeilen.isEmpty()) { item(key = "trend-leer") { EmptyHint(S.heatmapLeer) }; return }
    // Identical initial letters (Versorger, Versicherungen) get different symbols
    val kuerzel = uniqueInitials(d.zeilen.map { trendRowName(it.eintrag, d.deutsch) })
    d.zeilen.forEachIndexed { zi, zeile ->
        val e = zeile.eintrag
        val auf = z.offen == e.id
        val schluessel = ZEILE + e.id
        item(key = schluessel, contentType = "zeile") {
            // Long press creates the widget of the kind: sectors, theme baskets or breakthroughs
            val vorgabe = when {
                zeile.branche != null -> WidgetVorgabe.sectorsCard()
                zeile.korb != null -> WidgetVorgabe.topicsOf()
                else -> WidgetVorgabe.sectionOf("durchbrueche")
            }
            WithDivider(zi > 0) {
                WidgetLongPress(state, vorgabe, Modifier.fillMaxWidth()) {
                    TrendRow(zeile, trendRowName(e, d.deutsch), d.zahlen, kuerzel[trendRowName(e, d.deutsch)], korbKgv = d.korbKgv) { z.zeile(e.id) }
                }
            }
        }
        if (!auf) return@forEachIndexed
        zeile.fonds?.let { f ->
            item(key = "$schluessel-verlauf", contentType = "verlauf") {
                val marktwert = remember(d.zahlen, f) { Sektortabelle.zeile(f, null, d.zahlen[f]).marktwert }
                IndustryPortfolio(state, f, d.kurse[f].orEmpty(), d.tage, marktwert) { onOpen(f) }
            }
        }
        zeile.korb?.let { k ->
            val aktienAuf = zeile.einTeil || z.teil == AKTIEN
            item(key = "$schluessel-aktien", contentType = "teil") {
                WidgetLongPress(state, WidgetVorgabe.topicsOf(), Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        if (!zeile.einTeil) PartRow(S.stocks, null, k.anzahl.toString(), MaterialTheme.colorScheme.onSurfaceVariant, aktienAuf) { z.partOf(AKTIEN) }
                        BasketMetrics(k, zeile.korbMedian, if (zeile.fonds == null) d.korbKgv?.let { TrendListe.basketPe(k.korb, it)?.first } else null)
                    }
                }
            }
            if (aktienAuf) items(k.werte, key = { "$schluessel-a-" + it.first }, contentType = { "aktie" }) { (s, v) ->
                val q = d.quotes[s]
                // Stocks of the basket indented and smaller, separated by fine lines (0.79)
                Column(Modifier.fillMaxWidth()) {
                    SeparatorLine(
                        Modifier.padding(start = 70.dp, end = 20.dp), thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    )
                    AssetRow(
                        state = state, symbol = s,
                        name = Symbols.find(s)?.name ?: q?.name?.ifBlank { null } ?: s,
                        subtitle = listOfNotNull(
                            q?.takeIf { it.price > 0 }?.let { Fmt.quotePriceText(it) },
                            // Baskets without a fund: P/E per stock, k. A. (n/a) for a loss or without a value
                            if (zeile.fonds == null && d.korbKgv != null) S.stKgv + " " + (d.korbKgv[s]?.takeIf { it > 0 }?.let { Fmt.num(it, 1) } ?: app.tryfolio.i18n.Runde7eTexte.t("tl.keine")) else null,
                        ).joinToString("  ").ifBlank { null },
                        change = v, changeText = Fmt.pct(abs(v)), eingerueckt = true, onClick = { onOpen(s) },
                    )
                }
            }
        }
        zeile.bloecke.forEach { b ->
            val id = b.thema.id
            val dbAuf = zeile.einTeil || z.teil == DB + id
            if (!zeile.einTeil) item(key = "$schluessel-db-$id", contentType = "teil") {
                WidgetLongPress(state, WidgetVorgabe.sectionOf("durchbrueche"), Modifier.fillMaxWidth()) {
                    PartRow(
                        S.dbTitel, if (zeile.bloecke.size > 1) b.thema.name(d.deutsch) else null,
                        b.neu.takeIf { it.isNotEmpty() }?.let { S.dbNewCount(it.size) }, MaterialTheme.colorScheme.primary, dbAuf,
                    ) { z.partOf(DB + id) }
                }
            }
            if (dbAuf) item(key = "$schluessel-tabelle-$id", contentType = "tabelle") {
                BreakthroughTable(
                    state, b, d.jetzt, d.deutsch, d.neuStand, z.unter, { k -> z.unter = if (z.unter == k) null else k },
                    onOpen, { z.artikel = it }, { d.links.openUri(it) },
                    // Tile starts at 70 dp, left-aligned with the text of the intermediate row above (PartRow)
                    einzug = PaddingValues(start = 70.dp, end = 20.dp),
                )
            }
        }
        // News on this industry or theme: the news page with the selection
        val anzahl = d.nachrichten?.get(e.id) ?: 0
        item(key = "$schluessel-nachrichten", contentType = "teil") {
            PartRow(app.tryfolio.i18n.NewsBranchenTexte.t(d.deutsch, "bn.zeile"), null, anzahl.takeIf { it > 0 }?.toString(), MaterialTheme.colorScheme.onSurfaceVariant, false) { onNews(e.id) }
        }
    }
}

// Sheets of the list: explanation behind the heading and the tapped news item. Sits outside the list.
@Composable
internal fun TrendListSheets(d: TrendListeDaten, z: TrendListeZustand) {
    if (z.info) {
        // Date of the curated part („JJJJ-MM-TT“ in the file)
        val stand = d.inhalt?.stand?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size >= 2 }?.let { S.dbAsOf(it[0], it[1]) }
        val text = listOfNotNull(S.trBranchenHinweis, S.dbTitel + ": " + S.dbInfo, stand).joinToString("\n\n")
        MarketInfoSheet(S.tlTitel, text) { z.info = false }
    }
    z.artikel?.let { NewsSheet(it, onDismiss = { z.artikel = null }) }
}

private fun trendRowName(e: TrendListe.Eintrag, deutsch: Boolean): String =
    TrendListe.name(e, deutsch) ?: Themenkoerbe.KOERBE.indexOfFirst { it.schluessel == e.korb }.takeIf { it >= 0 }?.let { S.basketName(it) } ?: e.id

// Collapsed row built like the security rows: round symbol (logo of the ETF, otherwise initial letter), name, a
// muted subline and on the right the price development (ETF, otherwise median of the basket). Subline: P/E and dividend
// of the ETF, without an ETF the number of stocks in the basket, without a basket the number of new breakthroughs.
@Composable
internal fun TrendRow(z: TrendListe.Zeile, name: String, zahlen: Map<String, Map<String, Double>>, kuerzel: String?, korbKgv: Map<String, Double>? = null, onKlick: () -> Unit) {
    val f = z.fonds
    val unter = remember(z, zahlen, korbKgv) {
        when {
            f != null -> {
                val k = Sektortabelle.zeile(f, null, zahlen[f])
                // Always the same form "KGV x · Dividende y"; if a number is missing for the ETF, k. A. is in its place
                // While the metrics are loading, a dash is in their place; afterwards "k. A." (biotechnology: no earnings, no dividend)
                val keine = if (zahlen.isEmpty()) "–" else app.tryfolio.i18n.Runde7eTexte.t("tl.keine")
                listOf(S.stKgv + " " + (k.kgv?.let { Fmt.num(it, 1) } ?: keine), S.stRendite + " " + (k.rendite?.let { Fmt.pct(it, 2) } ?: keine)).joinToString("  ")
            }
            // Without a fund: number of stocks and their average P/E (median), a dash while loading
            z.korb != null -> S.tlStocks(z.korb.anzahl) + "  " + S.stKgv + " " + (
                if (korbKgv == null) "–" else TrendListe.basketPe(z.korb.korb, korbKgv)?.let { Fmt.num(it.first, 1) } ?: app.tryfolio.i18n.Runde7eTexte.t("tl.keine")
            )
            z.neu > 0 -> S.tlNew(z.neu)
            else -> S.dbTitel
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onKlick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // [0.81] Always the symbol of the industry or theme: the logo of the fund provider does not suit "Spiele" or "Medien".
        // Every row has an icon (trendIcon); a new row without an icon shows the letter circle.
        InstrumentAvatar(z.eintrag.id, name, beschriftung = kuerzel, bild = trendIcon(z.eintrag.id))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            DotSeparatedText(unter, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        z.wert?.let {
            Spacer(Modifier.width(10.dp))
            MetricValue(it, Fmt.pct(abs(it)))
        }
    }
}

// Metrics of the basket in the expanded part: width as a bar with „n von m steigen“ and, next to an industry, the
// median of the stocks. Label left, value right.
@Composable
private fun BasketMetrics(k: Themenkoerbe.Ergebnis, median: Double?, kgv: Double? = null) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(start = 70.dp, end = 20.dp).padding(bottom = 8.dp)) {
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val anteil = (k.steigend ?: 0.0).toFloat().coerceIn(0f, 1f)
            Row(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(signal.down.copy(alpha = 0.35f))) {
                if (anteil > 0f) Box(Modifier.weight(anteil).height(6.dp).background(signal.up))
                if (anteil < 1f) Spacer(Modifier.weight(1f - anteil))
            }
            Spacer(Modifier.width(12.dp))
            Text(S.basketRising(k.anzahlSteigend, k.anzahl), style = MaterialTheme.typography.labelMedium, color = grau, maxLines = 1, softWrap = false)
        }
        if (median != null) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(S.tlMedian, style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            MetricValue(median, Fmt.pct(abs(median)), style = MaterialTheme.typography.bodySmall)
        }
        // Basket without a fund: average P/E as the median of the stocks with earnings
        if (kgv != null) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(app.tryfolio.i18n.Runde7eTexte.t("tl.kgvschnitt"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            Text(Fmt.num(kgv, 1), style = MaterialTheme.typography.bodySmall)
        }
    }
}

// Intermediate row in an expanded row with several parts: title, an addition small below it, a number on the right
@Composable
internal fun PartRow(titel: String, zusatz: String?, rechts: String?, rechtsFarbe: Color, offen: Boolean, onKlick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onKlick).padding(start = 70.dp, end = 20.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.labelLarge)
            if (zusatz != null) NameText(zusatz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (rechts != null) {
            Spacer(Modifier.width(12.dp))
            Text(rechts, style = MaterialTheme.typography.bodySmall, color = rechtsFarbe, softWrap = false)
        }
        Spacer(Modifier.width(8.dp))
        ExpandArrow(offen)
    }
}

// Tappable heading with an info icon on the right: the tap opens the explanation.
@Composable
private fun InfoHeading(titel: String, onInfo: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onInfo).padding(start = 20.dp, end = 8.dp)
            .padding(top = LocalAbschnittOben.current - 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(titel, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
    }
}
