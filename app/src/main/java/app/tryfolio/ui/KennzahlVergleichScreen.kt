package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalMouseScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.accountingStandard
import app.tryfolio.data.AssetType
import app.tryfolio.data.Quote
import app.tryfolio.LangeGesamtreihe
import app.tryfolio.Gesamtreihen
import app.tryfolio.engine.Gesamtrendite
import app.tryfolio.engine.HeatmapBeschriftung
import app.tryfolio.engine.Kaufkraft
import app.tryfolio.i18n.Historie0112Texte
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.tryfolio.engine.Kapitalkennzahlen
import app.tryfolio.engine.Kennzahlvergleich
import app.tryfolio.engine.Kennzahlvergleich.Zeile
import app.tryfolio.engine.Paare
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Rechnungslegung
import app.tryfolio.engine.Risikokennzahlen
import app.tryfolio.i18n.Quelle086Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Symbols
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// At most this many stocks side by side.
private const val KV_MAX = 5

// Metrics of a stock from profile and price; Yahoo's percentage values are already in percent (MarketApi).
private fun comparisonValues(p: MarketApi.Profile, q: Quote?, k: Kapitalkennzahlen.Ergebnis?, r: Risikokennzahlen.Ergebnis?): Kennzahlvergleich.Werte {
    val o = Kennzahlvergleich::positiveOrNull
    return Kennzahlvergleich.Werte(
        kgv = o(p.trailingPe) ?: q?.peRatio?.let(o),
        kgvErwartet = o(p.forwardPe) ?: KgvSchaetzungAnzeige.forItem(p, q)?.kgv?.takeIf { it > 0 },
        kgvErwartetGeschaetzt = o(p.forwardPe) == null && KgvSchaetzungAnzeige.forItem(p, q) != null,
        kuv = o(p.priceToSales),
        kbv = o(p.priceToBook),
        evEbitda = o(p.evToEbitda),
        bruttomarge = o(p.grossMargin),
        operativeMarge = o(p.operatingMargin),
        umsatzwachstum = o(p.revenueGrowth),
        verschuldung = o(p.debtToEquity),
        // No dividend is a real value
        dividende = p.dividendYield,
        kursziel = Kennzahlvergleich.distanceToTarget(q?.nativePrice?.takeIf { it > 0 } ?: p.currentPrice, p.targetPrice),
        kursCashflow = k?.kursCashflow,
        roic = k?.roic,
        ownerEarnings = k?.ownerRendite,
        zinsdeckung = k?.zinsdeckung,
        beta = o(p.beta),
        volatilitaet = r?.volatilitaet,
        maxRueckgang = r?.maxRueckgang,
    )
}

private fun comparisonValueText(z: Zeile, v: Double): String = when (z) {
    Zeile.KGV, Zeile.KGV_ERWARTET -> Fmt.num(v, 2) + "×"
    Zeile.KUV, Zeile.KBV, Zeile.EV_EBITDA, Zeile.KURS_CASHFLOW, Zeile.ZINSDECKUNG -> Fmt.num(v, 1) + "×"
    Zeile.VERSCHULDUNG -> Fmt.num(v, 2)
    Zeile.BETA -> Fmt.num(v, 2)
    Zeile.KURSZIEL, Zeile.UMSATZWACHSTUM, Zeile.OWNER_EARNINGS, Zeile.MAX_RUECKGANG -> Fmt.signedPct(v, 1)
    else -> Fmt.pct(v, 1)
}

// Label of a row: the existing names for P/E, forward P/E and dividend yield, so that their
// explanation (S.metricExplanation) is the same as for the metrics of the security page.
// Height of a table row, also for two-line terms.
private val KV_ZEILE = 36.dp

// Rows from the annual statements; they only have a value once the statements are loaded
private val KV_BILANZ = setOf(Zeile.KURS_CASHFLOW, Zeile.ROIC, Zeile.OWNER_EARNINGS, Zeile.ZINSDECKUNG)

// Rows from the daily prices of the last year
private val KV_KURSE = setOf(Zeile.VOLATILITAET, Zeile.MAX_RUECKGANG)

private fun comparisonLabel(z: Zeile): String = when (z) {
    Zeile.KGV_ERWARTET -> S.forwardPe
    Zeile.DIVIDENDE -> S.dividendYield
    else -> S.kvLine(z.name)
}

// Name under which S.metricExplanation explains the row; the same source as on the security page.
private fun comparisonExplainerLabel(z: Zeile): String = when (z) {
    Zeile.KGV -> S.peRatio
    Zeile.KUV -> S.bkKuv
    Zeile.KBV -> S.priceToBook
    Zeile.EV_EBITDA -> S.bkEvEbitda
    Zeile.BRUTTOMARGE -> S.grossMargin
    Zeile.OPERATIVE_MARGE -> S.operatingMargin
    Zeile.UMSATZWACHSTUM -> S.revenueGrowth
    Zeile.VERSCHULDUNG -> S.bkVerschuldung
    Zeile.KURS_CASHFLOW -> S.bkKursCashflow
    Zeile.ROIC -> S.bkRoic
    Zeile.OWNER_EARNINGS -> S.bkOwnerEarnings
    Zeile.ZINSDECKUNG -> S.bkZinsdeckung
    else -> comparisonLabel(z)
}

// Fundamental comparison of 2 to 5 stocks as a table: rows are the metrics, columns the stocks. The best value
// of each row is highlighted, a tap on a metric explains it. Suggestions from Yahoo (similar securities) and
// from the same industry of the catalogue, plus free choice via search.
@Composable
fun MetricComparisonScreen(state: AppState, symbol: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var gewaehltText by rememberSaveable(symbol) { mutableStateOf(symbol) }
    val gewaehlt = gewaehltText.split(',').filter { it.isNotBlank() }
    fun toggleIt(s: String) {
        gewaehltText = (if (s in gewaehlt) gewaehlt - s else if (gewaehlt.size >= KV_MAX) gewaehlt else gewaehlt + s).joinToString(",")
    }
    // Names of suggestions that are neither in the catalogue nor among the prices (price fetch of the suggestion)
    val fremdNamen = remember { mutableStateMapOf<String, String>() }
    fun name(s: String) = Symbols.find(s)?.name ?: quotes[s]?.name?.ifBlank { null } ?: Catalog.get().aktien.firstOrNull { it.s == s }?.n ?: fremdNamen[s] ?: s

    // Profiles per stock (cached in AppState), prices for P/E and price target; annual statements per symbol for
    // the balance sheet metrics (stored by symbol, hence concurrency-safe)
    val profile = remember { mutableStateMapOf<String, MarketApi.Profile?>() }
    val abschluss = remember { mutableStateMapOf<String, List<Qualitaet.Jahr>>() }
    val risiko = remember { mutableStateMapOf<String, Risikokennzahlen.Ergebnis?>() }
    val risikoFertig = remember { mutableStateMapOf<String, Boolean>() }
    // Accounting standard per stock by the SEC data (US securities with a contact at the SEC); unknown without data
    val standards = remember { mutableStateMapOf<String, Rechnungslegung.Standard>() }
    val fx by state.market.fxKurse.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // [0.86] Drawdown and rolling 10-year return from the long total return, nominal or real. The consumer prices
    // (FRED must not be stored) stay only in the memory of the open view.
    var real by rememberSaveable { mutableStateOf(false) }
    val lang = remember { mutableStateMapOf<String, LangeGesamtreihe>() }
    var preiseUsa by remember { mutableStateOf<Kaufkraft.Index?>(null) }
    var preiseEuro by remember { mutableStateOf<Kaufkraft.Index?>(null) }
    var preiseFertig by remember { mutableStateOf(false) }
    LaunchedEffect(real) {
        if (!real || preiseFertig) return@LaunchedEffect
        val us = try { Gesamtreihen.preiseUsa(state) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        val eu = try { Gesamtreihen.preiseEuro(state) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        preiseUsa = us.takeIf { it.size >= 36 }?.let { Kaufkraft.Index(it) }
        preiseEuro = eu.takeIf { it.size >= 36 }?.let { Kaufkraft.Index(it) }
        preiseFertig = true
    }
    LaunchedEffect(gewaehltText) {
        state.market.track(gewaehlt)
        gewaehlt.filter { it !in profile }.forEach { s -> scope.launch { profile[s] = state.profileFor(s) } }
        gewaehlt.filter { it !in lang }.forEach { s ->
            scope.launch {
                lang[s] = try { Gesamtreihen.reihe(state, s) } catch (e: CancellationException) { throw e } catch (_: Exception) { LangeGesamtreihe(emptyList(), null) }
            }
        }
        gewaehlt.filter { it !in risikoFertig }.forEach { s ->
            scope.launch {
                risiko[s] = try { Risikokennzahlen.computeFrom(state.dailyTotalReturn(s).map { it.close }) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                risikoFertig[s] = true
            }
        }
        gewaehlt.filter { it !in standards }.forEach { s ->
            scope.launch {
                standards[s] = try { state.accountingStandard(s) ?: Rechnungslegung.Standard.UNBEKANNT } catch (e: CancellationException) { throw e } catch (_: Exception) { Rechnungslegung.Standard.UNBEKANNT }
            }
        }
        // A fetch error counts as „keine Daten“ (no data), a cancellation stays a cancellation
        gewaehlt.filter { it !in abschluss }.forEach { s ->
            scope.launch { abschluss[s] = try { state.annualStatements(s) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() } }
        }
    }

    // Suggestions: similar per Yahoo, plus the largest securities of the same industry in the catalogue
    var aehnlich by remember(symbol) { mutableStateOf<List<String>>(emptyList()) }
    var branche by remember(symbol) { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(symbol) {
        val katalog = Catalog.get()
        val ind = katalog.aktien.firstOrNull { it.s == symbol }?.i?.takeIf { it.isNotBlank() }
        // The source's list also suggests securities of other sectors (an insurer for an industrial group): only securities
        // of the same sector remain; if a security's sector cannot be determined, it remains
        fun sectorFromCatalog(s: String): String = app.tryfolio.engine.Faktornoten.sectorFor(katalog.aktien.firstOrNull { it.s == s }?.i.orEmpty(), "")
        val eigenSektor = sectorFromCatalog(symbol).ifBlank {
            app.tryfolio.engine.Faktornoten.sectorFor("", runCatching { state.profileFor(symbol)?.sector }.getOrNull().orEmpty())
        }
        val roh = state.similarStocks(symbol).filter { it != symbol && Symbols.typeOf(it) == AssetType.STOCK }.take(10)
        aehnlich = roh.filter { s ->
            if (eigenSektor.isBlank()) return@filter true
            val fremd = sectorFromCatalog(s).ifBlank {
                app.tryfolio.engine.Faktornoten.sectorFor("", runCatching { state.profileFor(s)?.sector }.getOrNull().orEmpty())
            }
            fremd.isBlank() || fremd == eigenSektor
        }.take(6)
        // Name instead of ticker (BAS.F): if it is missing from the catalogue, it comes with the price
        val ohneName = aehnlich.filter { s -> name(s) == s }
        if (ohneName.isNotEmpty()) runCatching { state.market.snapshot(ohneName) }.getOrDefault(emptyMap()).forEach { (s, q) ->
            q.name.takeIf { it.isNotBlank() }?.let { fremdNamen[s] = it }
        }
        if (ind != null) {
            val kandidaten = katalog.aktien.filter { it.i == ind && it.s != symbol }.map { it.s }.take(80)
            val kurse = runCatching { state.market.snapshot(kandidaten) }.getOrDefault(emptyMap())
            branche = kandidaten.sortedByDescending { kurse[it]?.marketCap ?: 0.0 }.filter { it !in aehnlich }.take(6)
        }
        // On first opening, preselect two suggestions, those from the same industry first
        if (gewaehltText == symbol) {
            // Competitors per Yahoo first, then the largest securities of the industry
            val vorschlag = (aehnlich + branche).distinct().take(2)
            if (vorschlag.isNotEmpty()) gewaehltText = (listOf(symbol) + vorschlag).joinToString(",")
        }
    }

    // Search for further stocks
    var suche by rememberSaveable { mutableStateOf("") }
    var treffer by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(suche) {
        val q = suche.trim()
        val lokal = if (q.length >= 2) Symbols.search(q).filter { it.type == AssetType.STOCK }.map { it.symbol to it.name } else emptyList()
        treffer = lokal.take(8)
        if (q.length < 2) return@LaunchedEffect
        try {
            delay(350)
            val bekannt = lokal.map { it.first }.toSet()
            val fern = state.market.search(q).filter { it.type == "EQUITY" && it.symbol !in bekannt }.map { it.symbol to it.name }
            treffer = (lokal + fern).distinctBy { it.first }.take(10)
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }

    val werte = gewaehlt.map { s -> profile[s]?.let { p -> comparisonValues(p, quotes[s], abschluss[s]?.let { capitalMetricsFrom(it, p, quotes[s], fx) }, risiko[s]) } }
    var erklaert by remember { mutableStateOf<Zeile?>(null) }
    var erklaertExtra by remember { mutableStateOf<String?>(null) }
    var medianErklaert by remember { mutableStateOf(false) }
    val kennwerte by produceState<Map<String, Gesamtrendite.Kennwerte?>>(emptyMap(), gewaehltText, lang.size, real, preiseUsa, preiseEuro) {
        val stand = lang.toMap()
        value = withContext(Dispatchers.Default) {
            stand.mapValues { (_, l) -> Gesamtrendite.returnKeyFigures(l.kerzen, real, l.waehrung, preiseUsa, preiseEuro) }
        }
    }
    val extras = listOf<Pair<String, (Gesamtrendite.Kennwerte) -> Double?>>(
        "kv.rueckgang" to { k -> k.maxRueckgang },
        "kv.roll.med" to { k -> k.rendite10Median },
        "kv.roll.min" to { k -> k.rendite10Schlecht },
    )
    // If US GAAP and IFRS stand side by side, leasing shifts EBITDA and operating cash flow: marker per column and a sentence
    val gemischt = Rechnungslegung.isMixedStandards(gewaehlt.mapNotNull { standards[it] })
    // Pairs of the chosen stock with the largest securities of the same industry: a tap replaces the selection with exactly these two
    // Each pair contains the chosen stock itself
    val paare = (branche + aehnlich.filter { it !in branche }).distinct().take(3).map { symbol to it }
    // Position of the search in the list: header, chosen stocks, table, pairs and one row each of suggestions before it (round 8b, 979)
    val sucheIndex = 2 + (if (gewaehlt.size >= 2) 1 else 0) + (if (paare.isNotEmpty()) 1 else 0) + listOf(aehnlich, branche).count { it.isNotEmpty() }

    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding().sheetDismiss(dismiss) { !liste.canScrollBackward },
        state = liste,
    ) {
        item { ScreenHeader(S.kvTitel, name(symbol), onBack) }

        // Chosen stocks for removal
        item {
            Row(
                Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                gewaehlt.forEach { s -> Chip(name(s) + if (s != symbol) "  ×" else "", active = true) { if (s != symbol) toggleIt(s) } }
                // Add: the button jumps to the search and the suggestions below it
                if (gewaehlt.size < KV_MAX) Chip(app.tryfolio.i18n.Runde8bTexte.t("kv.plus"), active = false) { scope.launch { liste.animateScrollToItem(sucheIndex) } }
            }
        }

        // Table
        if (gewaehlt.size >= 2) item {
            val spalte = 100.dp
            val laedtText = "…"
            // Name column as wide as the longest single word of the row names: none breaks in the middle of a word,
            // not even with a large system font or font scaling; never narrower than 140 dp below that (5.93)
            val begriffStil = MaterialTheme.typography.bodySmall
            val messer = rememberTextMeasurer()
            val dichte = LocalDensity.current
            val namenBreite = remember(begriffStil, dichte) {
                val wort = Zeile.entries.maxOf { z -> comparisonLabel(z).split(' ').maxOf { w -> messer.measure(w, begriffStil).size.width } }
                (with(dichte) { wort.toDp() } + 6.dp).coerceAtLeast(140.dp)
            }
            // Height per row for names and values: as high as the wrapped term, so both sides stay aligned (never cut off)
            val zeilenHoehen = remember(namenBreite, begriffStil, dichte) {
                val breite = with(dichte) { (namenBreite - 6.dp).roundToPx() }
                val stil = begriffStil.copy(lineHeight = 15.sp)
                (Zeile.entries.map { comparisonLabel(it) } + extras.map { Historie0112Texte.t(it.first) }).map { t ->
                    maxOf(KV_ZEILE, with(dichte) { messer.measure(t, stil, constraints = androidx.compose.ui.unit.Constraints(maxWidth = breite)).size.height.toDp() } + 4.dp)
                }
            }
            // Header height: at least 44 dp, grows with the longest name (names wrap, never cut off)
            var kopfHoehe by remember(gewaehlt.size) { mutableStateOf(44.dp) }
            ToolChoice(null, listOf(Historie0112Texte.t("kv.nominal") to false, Historie0112Texte.t("kv.real") to true), real) { real = it }
            // The value area scrolls to the screen edge; the name column stays fixed
            Row(Modifier.fillMaxWidth().padding(start = 20.dp).padding(top = 12.dp)) {
                // Terms wrap only at spaces; each row is equally high left and right (5.92)
                Column(Modifier.width(namenBreite)) {
                    Spacer(Modifier.height(kopfHoehe))
                    Zeile.entries.forEachIndexed { zi, z ->
                        Text(
                            comparisonLabel(z), style = MaterialTheme.typography.bodySmall, lineHeight = 15.sp,
                            color = if (erklaert == z) MaterialTheme.colorScheme.onSurface else grau,
                            modifier = Modifier.height(zeilenHoehen[zi]).textClick(0.dp, 6.dp) { erklaert = if (erklaert == z) null else z }
                                .wrapContentHeight(Alignment.CenterVertically).padding(end = 6.dp),
                        )
                    }
                    extras.forEachIndexed { ei, (schluessel, _) ->
                        Text(
                            Historie0112Texte.t(schluessel), style = MaterialTheme.typography.bodySmall, lineHeight = 15.sp,
                            color = if (erklaertExtra == schluessel) MaterialTheme.colorScheme.onSurface else grau,
                            modifier = Modifier.height(zeilenHoehen[Zeile.entries.size + ei]).textClick(0.dp, 6.dp) { erklaertExtra = if (erklaertExtra == schluessel) null else schluessel }
                                .wrapContentHeight(Alignment.CenterVertically).padding(end = 6.dp),
                        )
                    }
                }
                // If the width is not enough, a gradient with an arrow at the right edge hints at further columns
                val rollen = rememberScrollState()
                Box(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth().horizontalMouseScroll(rollen)) {
                    Row(Modifier.padding(end = 20.dp)) {
                        gewaehlt.forEachIndexed { i, s ->
                            Column(Modifier.width(spalte), horizontalAlignment = Alignment.End) {
                                Column(
                                    Modifier.heightIn(min = kopfHoehe).onSizeChanged { h -> val d = with(dichte) { h.height.toDp() }; if (d > kopfHoehe) kopfHoehe = d }
                                        .textClick(6.dp, 0.dp) { onOpen(s) }.padding(start = 6.dp, top = 2.dp),
                                    horizontalAlignment = Alignment.End,
                                ) {
                                    // For a numeric ticker only the name is shown below, never the number
                                    if (!HeatmapBeschriftung.isDigitsOnly(s)) Text(s.substringBefore('.'), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
                                        NameText(name(s), modifier = Modifier.wrapContentWidth(), style = MaterialTheme.typography.labelSmall, color = grau)
                                    }
                                    if (gemischt) standards[s]?.takeIf { it != Rechnungslegung.Standard.UNBEKANNT }?.let { st ->
                                        Text(
                                            Quelle086Texte.standardSelection(isGermanUi(), st), style = MaterialTheme.typography.labelSmall, color = grau,
                                        )
                                    }
                                }
                                Zeile.entries.forEachIndexed { zi, z ->
                                    val v = werte[i]?.valueFor(z)
                                    val best = z.hervorheben && Kennzahlvergleich.bestOf(werte.map { it?.valueFor(z) }, z.richtung) == i
                                    val geschaetzt = z == Zeile.KGV_ERWARTET && v != null && werte[i]?.kgvErwartetGeschaetzt == true
                                    Column(Modifier.height(zeilenHoehen[zi]), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.End) {
                                        Text(
                                            when {
                                                s !in profile || (z in KV_BILANZ && s !in abschluss) || (z in KV_KURSE && risikoFertig[s] != true) -> laedtText
                                                v == null -> "–"
                                                else -> comparisonValueText(z, v)
                                            },
                                            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End,
                                            fontWeight = if (best) FontWeight.SemiBold else null,
                                            color = if (best) signal.up else MaterialTheme.colorScheme.onSurface,
                                        )
                                        // The app's estimate, not the provider's value
                                        if (geschaetzt) Text(
                                            app.tryfolio.i18n.Bewertung086Texte.t("kz.forwardPe.hint"), style = MaterialTheme.typography.labelSmall, color = grau,
                                            textAlign = TextAlign.End,
                                        )
                                    }
                                }
                                extras.forEachIndexed { ei, (_, wert) ->
                                    val laedt = s !in lang || (real && !preiseFertig) || (s !in kennwerte)
                                    val v = kennwerte[s]?.let(wert)
                                    Text(
                                        when { laedt -> laedtText; v == null -> "–"; else -> Fmt.signedPct(v, 1) },
                                        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.height(zeilenHoehen[Zeile.entries.size + ei]).wrapContentHeight(Alignment.CenterVertically),
                                    )
                                }
                            }
                        }
                        // Median of the compared securities per row, from three stocks and three values
                        if (gewaehlt.size >= 3) Column(Modifier.width(spalte), horizontalAlignment = Alignment.End) {
                            Column(Modifier.heightIn(min = kopfHoehe).textClick(6.dp, 0.dp) { medianErklaert = !medianErklaert }.padding(start = 6.dp, top = 2.dp), horizontalAlignment = Alignment.End) {
                                Text(app.tryfolio.i18n.BranchenPeerTexte.t("med.kopf"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Zeile.entries.forEachIndexed { zi, z ->
                                val m = app.tryfolio.engine.BranchenPeer.median(werte.map { it?.valueFor(z) }, mindest = 3)
                                Column(Modifier.height(zeilenHoehen[zi]), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.End) {
                                    Text(m?.let { comparisonValueText(z, it) } ?: "–", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, color = grau)
                                }
                            }
                            extras.forEachIndexed { ei, (_, wert) ->
                                val m = app.tryfolio.engine.BranchenPeer.median(gewaehlt.map { s -> kennwerte[s]?.let(wert) }, mindest = 3)
                                Text(
                                    m?.let { Fmt.signedPct(it, 1) } ?: "–", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, color = grau,
                                    modifier = Modifier.height(zeilenHoehen[Zeile.entries.size + ei]).wrapContentHeight(Alignment.CenterVertically),
                                )
                            }
                        }
                    }
                }
                if (rollen.canScrollForward) Box(
                    Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(36.dp)
                        .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, MaterialTheme.colorScheme.background))),
                    contentAlignment = Alignment.CenterEnd,
                ) { ChevronRight() }
                }
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                erklaert?.let { z ->
                    val label = comparisonLabel(z)
                    Text(label, style = MaterialTheme.typography.labelLarge)
                    BulletText(S.metricExplanation(comparisonExplainerLabel(z)).orEmpty(), style = MaterialTheme.typography.bodySmall, color = grau)
                }
                erklaertExtra?.let { k ->
                    Text(Historie0112Texte.t(k), style = MaterialTheme.typography.labelLarge)
                    BulletText(Historie0112Texte.t(if (k == "kv.rueckgang") "kv.erkl.rueckgang" else "kv.erkl.roll"), style = MaterialTheme.typography.bodySmall, color = grau)
                }
                if (real) Text(Historie0112Texte.t("kv.real.hinweis"), style = MaterialTheme.typography.labelSmall, color = grau)
                if (gewaehlt.size >= 3 && medianErklaert) {
                    Text(app.tryfolio.i18n.BranchenPeerTexte.t("med.kopf"), style = MaterialTheme.typography.labelLarge)
                    BulletText(app.tryfolio.i18n.BranchenPeerTexte.t("med.erkl"), style = MaterialTheme.typography.bodySmall, color = grau)
                }
                if (gemischt) Text(Quelle086Texte.t("ifrs.hinweis"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
                if (gewaehlt.any { it !in profile }) Text(S.kvLaden, style = MaterialTheme.typography.labelSmall, color = grau)
            }
        }

        if (paare.isNotEmpty()) item(key = "paare") {
            SectionHeader(S.vbPaare)
            Row(
                Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                paare.forEach { (a, b) ->
                    Chip(HeatmapBeschriftung.displayLabel(a, name(a)).orEmpty() + " / " + HeatmapBeschriftung.displayLabel(b, name(b)).orEmpty(), active = gewaehlt.size == 2 && a in gewaehlt && b in gewaehlt) { gewaehltText = "$a,$b" }
                }
            }
        }

        // Suggestions
        listOf(S.kvAehnlich to aehnlich, S.kvBranche to branche).filter { it.second.isNotEmpty() }.forEach { (titel, l) ->
            item(key = "v-$titel") {
                SectionHeader(titel)
                Row(
                    Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    l.forEach { s -> Chip(name(s), active = s in gewaehlt) { toggleIt(s) } }
                }
            }
        }

        // Search
        item {
            SectionHeader(S.kvSuche)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(RoundedCornerShape(Radius.field))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (suche.isEmpty()) Text(S.kvSucheHinweis, style = MaterialTheme.typography.bodyLarge, color = grau)
                    BasicTextField(
                        value = suche, onValueChange = { suche = it }, singleLine = true,
                        textStyle = LocalTextStyle.current.merge(MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        itemsIndexed(treffer, key = { _, it -> "t-" + it.first }) { zi, (s, n) ->
            WithDivider(zi > 0) { Row(
                Modifier.fillMaxWidth().clickable { toggleIt(s) }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InstrumentLogo(state, s, n, size = 28)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    NameText(n, style = MaterialTheme.typography.bodyMedium)
                    Text(s, style = MaterialTheme.typography.bodySmall, color = grau)
                }
                if (s in gewaehlt) CheckMark(size = 14.dp)
            } }
        }

        item { ExpandableText(S.kvHinweis, Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) }
        if (real) item(key = "fred-quelle") { SourcesAppendix(listOf(fredSourceLink("CPIAUCSL"))) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
