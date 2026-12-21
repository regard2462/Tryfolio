package app.tryfolio.ui

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.style.TextAlign
import app.tryfolio.data.Candle
import kotlinx.coroutines.launch
import app.tryfolio.plattform.mausWischen
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalScrollMaus
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.Biotech
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.CurrencyBitcoin
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Domain
import androidx.compose.material.icons.filled.ElectricalServices
import androidx.compose.material.icons.filled.Euro
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.HomeRepairService
import androidx.compose.material.icons.filled.Hotel
import androidx.compose.material.icons.filled.LocalBar
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.OilBarrel
import androidx.compose.material.icons.filled.Park
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.PrecisionManufacturing
import androidx.compose.material.icons.filled.Recycling
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Store
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Umbrella
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableIntStateOf
import app.tryfolio.engine.MoverGrund
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.r2
import app.tryfolio.data.Lang
import app.tryfolio.market.Catalog
import app.tryfolio.market.Region
import app.tryfolio.market.Rss
import app.tryfolio.market.SecInsider
import app.tryfolio.ipoSperrfristen
import app.tryfolio.market.SecIpo
import app.tryfolio.market.IpoKalender
import app.tryfolio.market.NasdaqKalender
import app.tryfolio.market.ohneAbbruch
import app.tryfolio.engine.GleicheFirma
import app.tryfolio.engine.IpoBewertung
import app.tryfolio.engine.IpoBlatt
import app.tryfolio.engine.IpoForschung
import app.tryfolio.engine.IpoProspekt
import app.tryfolio.engine.IpoUebersicht
import app.tryfolio.engine.LaenderZusatz
import app.tryfolio.engine.TrendsErklaerung
import app.tryfolio.market.Symbols
import app.tryfolio.data.WidgetVorgabe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.tryfolio.engine.Suchgruppen
import java.text.Collator
import kotlin.math.abs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

// Navigation

// Discover pages of the search: top movers, IPOs and the filter pages for stocks, ETFs and derivatives.
@Composable
fun DiscoverSeite(route: String, state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit = {}) {
    when {
        route == "discover/movers" -> MoversPage(state, onBack = onBack, onOpen = onOpen, oeffnen = oeffnen)
        route == "discover/ipos" -> IposPage(state, onBack = onBack, onOpen = onOpen)
        route == "discover/earnings" -> QuartalszahlenPage(state, onBack = onBack, onOpen = onOpen, oeffnen = oeffnen)
        route == "discover/dividends" -> DividendenPage(state, onBack = onBack, onOpen = onOpen, oeffnen = oeffnen)
        route == "discover/economy" -> WirtschaftPage(state, onBack = onBack, oeffnen = oeffnen)
        route == KRYPTO_ROUTE -> KryptoEntdeckenPage(state, onBack = onBack, onOpen = onOpen, oeffnen = oeffnen)
        route.startsWith("discover/filter/") -> {
            val kind = runCatching { DiscoverKind.valueOf(route.removePrefix("discover/filter/")) }.getOrDefault(DiscoverKind.STOCKS)
            FilterPage(state, kind, onBack = onBack, onOpen = onOpen)
        }
    }
}

// DERIVATIVES: all underlyings for leveraged products; INDICES, COMMODITIES and CURRENCIES: own entry points of the search.
enum class DiscoverKind { STOCKS, ETFS, DERIVATIVES, INDICES, COMMODITIES, CURRENCIES, BONDS }

// Data

// Load the catalogue in the background; null until then.
@Composable
fun rememberCatalog(): Catalog.Data? {
    var data by remember { mutableStateOf(Catalog.loaded()) }
    LaunchedEffect(Unit) {
        if (data == null) data = withContext(Dispatchers.IO) { Catalog.get() }
    }
    return data
}

// Prices for a long list: queried once, collectively; continuously watched securities are fresher.
@Composable
fun rememberSnapshot(state: AppState, symbols: List<String>): Map<String, Quote> {
    val live by state.quotes.collectAsStateWithLifecycle()
    var snap by remember { mutableStateOf(emptyMap<String, Quote>()) }
    // [0.81] After adding missing values (chain of the detail page, in the background) reread the prices from the cache
    val nachtrag by state.market.nachtrag.collectAsStateWithLifecycle()
    LaunchedEffect(symbols, nachtrag) {
        snap = if (symbols.isEmpty()) emptyMap() else state.market.snapshot(symbols)
    }
    // [scrolling] Long lists (catalogue, filter page): merging with the live prices runs on every price update and cost
    // thousands of queries during composition; it runs in the background, until then the last card stays. Short lists as before.
    if (symbols.size <= 300) {
        return remember(snap, live, symbols) {
            if (live.isEmpty()) snap else snap + symbols.mapNotNull { s -> live[s]?.let { s to it } }
        }
    }
    val gemischt by androidx.compose.runtime.produceState(snap, snap, live, symbols) {
        value = if (live.isEmpty()) snap else withContext(Dispatchers.Default) { snap + symbols.mapNotNull { s -> live[s]?.let { s to it } } }
    }
    return gemischt
}

// The day's trading volume in euros (price times unit count).
private fun Quote.turnover(): Double = if (price.isFinite() && volume.isFinite()) price * volume else 0.0

// Popularity: average trading volume of the last ten days in euros. With the daily volume only Asian securities whose trading day
// is already over would be in front in the morning.
fun Quote.popularity(): Double {
    val v = if (avgVolume10 > 0) avgVolume10 else volume
    return if (price.isFinite() && v.isFinite()) price * v else 0.0
}

// Candidates for „Beliebt“ and the „Aktien“ (stocks) preview.
private fun Catalog.Stock.popularCandidate(): Boolean = c == "US" || c == "DE"

// The day's largest moves among the catalogue stocks. Only securities with notable volume so that
// no price from yesterday or a single trade in a small cap determines the list.
// An outdated price from the cache does not count (0.86).
fun movers(quotes: Map<String, Quote>, stocks: List<Catalog.Stock>, jetzt: Long = System.currentTimeMillis()): List<Pair<Catalog.Stock, Quote>> =
    stocks.mapNotNull { s -> quotes[s.s]?.takeIf { it.prevClose > 0 && it.price > 0 && it.turnover() >= 2_000_000.0 && app.tryfolio.engine.BewegungenStand.frisch(it, jetzt) }?.let { s to it } }

// „Beliebt“: the US and German securities with the highest average trading volume of the
// last ten days, plus at least two German ones. Without prices the fixed selection remains.
fun popularStocks(quotes: Map<String, Quote>, stocks: List<Catalog.Stock>, heimat: String = app.tryfolio.engine.Regionen.aktuell): List<Pair<String, String>> {
    val ranked = stocks.filter { it.popularCandidate() }
        .mapNotNull { s -> quotes[s.s]?.popularity()?.takeIf { it > 0 }?.let { s to it } }.sortedByDescending { it.second }
    if (ranked.size < 20) return Symbols.popular.filter { app.tryfolio.engine.Runde8aLogik.beliebtFuerLand(it.symbol, heimat) }.map { it.symbol to it.name }
    val out = mutableListOf<Catalog.Stock>()
    val seen = mutableSetOf<String>()
    for ((s, _) in ranked) {
        // Share classes of the same company (Alphabet A and C) only once
        if (seen.add(s.n.substringBefore(" (").lowercase())) out += s
        if (out.size >= 6) break
    }
    // For country USA no German securities are among the popular ones (886)
    if (heimat != "US") ranked.map { it.first }.filter { it.c == "DE" && it !in out && seen.add(it.n.substringBefore(" (").lowercase()) }.take(2).forEach { out += it }
    // If the German securities are already at the top, the next by volume fill up to eight
    for ((s, _) in ranked) {
        if (out.size >= 8) break
        if (s !in out && seen.add(s.n.substringBefore(" (").lowercase())) out += s
    }
    return out.map { it.s to it.n }
}

// An entry of the filter page, whether stock, ETF or underlying.
data class DiscoverItem(
    val symbol: String,
    val name: String,
    val subtitle: String = "",
    val industry: String = "",
    val country: String = "",
    val region: String = "",
    val indices: List<String> = emptyList(),
    val assetClass: String = "",
    val isin: String = "",
    // Commodity group or group of the currency pair (search groups)
    val group: String = "",
)

fun discoverItems(kind: DiscoverKind, d: Catalog.Data, lang: Lang, anzeigeWaehrung: String = ""): List<DiscoverItem> = when (kind) {
    DiscoverKind.STOCKS -> d.aktien.map { it.toItem() }
    DiscoverKind.ETFS -> d.etfs.map {
        DiscoverItem(it.s, it.n, subtitle = it.a, industry = it.i, region = it.r, indices = listOfNotNull(it.x), assetClass = "ETF", isin = it.isin)
    }
    DiscoverKind.DERIVATIVES -> d.basiswerte.map {
        DiscoverItem(it.s, if (lang == Lang.DE) it.nameDe else it.nameEn, country = it.c, region = it.r.ifBlank { "GLOBAL" }, assetClass = it.k)
    } + d.aktien.map { it.toItem() }
    DiscoverKind.INDICES -> (d.basiswerte.filter { it.k == "INDEX" }.map { u ->
        val region = Suchgruppen.indexRegion(u.c, u.r)
        DiscoverItem(u.s, if (lang == Lang.DE) u.nameDe else u.nameEn, subtitle = indexUnterzeile(u.c, region), country = u.c, region = region, assetClass = "INDEX")
    } + Suchgruppen.INDIZES.map { w ->
        val region = Suchgruppen.indexRegion(w.land)
        DiscoverItem(w.symbol, if (lang == Lang.DE) w.de else w.en, subtitle = indexUnterzeile(w.land, region), country = w.land, region = region, assetClass = "INDEX")
    }).distinctBy { it.symbol }
    DiscoverKind.COMMODITIES -> (d.basiswerte.filter { it.k == "ROHSTOFF" }.map { it.s to (if (lang == Lang.DE) it.nameDe else it.nameEn) } +
        Suchgruppen.ROHSTOFFE.map { it.symbol to (if (lang == Lang.DE) it.de else it.en) }).distinctBy { it.first }.map { (s, n) ->
        val g = Suchgruppen.rohstoffGruppe(s)
        DiscoverItem(s, n, subtitle = if (g.isEmpty()) "" else S.suGruppe(g), assetClass = "ROHSTOFF", group = g)
    }
    // Pairs against the euro first, in the order of the groups
    DiscoverKind.CURRENCIES -> (d.basiswerte.filter { it.k == "WAEHRUNG" }.map { it.s to (if (lang == Lang.DE) it.nameDe else it.nameEn) } +
        Suchgruppen.WAEHRUNGEN.map { it.symbol to it.de }).distinctBy { it.first }.map { (s, n) ->
        val g = Suchgruppen.listenGruppe(s)
        DiscoverItem(s, n, subtitle = if (g.isEmpty()) "" else S.suGruppe(g), assetClass = "WAEHRUNG", group = g)
    }.sortedWith(compareBy<DiscoverItem> { if (Suchgruppen.paarMitWaehrung(it.symbol, anzeigeWaehrung)) 0 else 1 }
        .thenBy { Suchgruppen.WAEHRUNGS_GRUPPEN.indexOf(it.group).let { i -> if (i < 0) Int.MAX_VALUE else i } })
    // Bonds come from the yield curves, not from the catalogue (anleihenItems)
    DiscoverKind.BONDS -> emptyList()
}

// Subline of an index: its country, for indices spanning several countries the region.
private fun indexUnterzeile(land: String, region: String): String =
    if (land.length == 2 && land != "EU") S.countryLabel(land) else S.regionName(region)

private fun Catalog.Stock.toItem() = DiscoverItem(s, n, industry = i, country = c, region = Region.ofCountry(c), indices = x, assetClass = "AKTIE")

// Selected filters; within a kind „oder“ (or) applies, between the kinds „und“ (and).
data class DiscoverFilters(
    val industries: Set<String> = emptySet(),
    val countries: Set<String> = emptySet(),
    val regions: Set<String> = emptySet(),
    val indices: Set<String> = emptySet(),
    val classes: Set<String> = emptySet(),
    val groups: Set<String> = emptySet(),
) {
    val active: Boolean get() = industries.isNotEmpty() || countries.isNotEmpty() || regions.isNotEmpty() || indices.isNotEmpty() || classes.isNotEmpty() || groups.isNotEmpty()

    fun matches(i: DiscoverItem): Boolean =
        (industries.isEmpty() || i.industry in industries) &&
            (countries.isEmpty() || i.country in countries) &&
            (regions.isEmpty() || i.region in regions) &&
            (indices.isEmpty() || i.indices.any { it in indices }) &&
            (classes.isEmpty() || i.assetClass in classes) &&
            (groups.isEmpty() || i.group in groups)
}

enum class FilterDim { CLASS, INDUSTRY, COUNTRY, REGION, INDEX, GROUP }

fun dimsFor(kind: DiscoverKind): List<FilterDim> = when (kind) {
    // An index shows all its securities from the catalogue
    DiscoverKind.STOCKS -> listOf(FilterDim.INDEX, FilterDim.INDUSTRY, FilterDim.COUNTRY)
    DiscoverKind.ETFS -> listOf(FilterDim.INDUSTRY, FilterDim.REGION, FilterDim.INDEX)
    DiscoverKind.DERIVATIVES -> listOf(FilterDim.CLASS, FilterDim.INDUSTRY, FilterDim.COUNTRY, FilterDim.REGION)
    // Few fixed groups: are directly in the row as pills (pillenFilter)
    DiscoverKind.INDICES, DiscoverKind.COMMODITIES, DiscoverKind.CURRENCIES, DiscoverKind.BONDS -> emptyList()
}

// Sub-filter whose options are in the row as pills without a selection sheet, with the options in a fixed order.
fun pillenFilter(kind: DiscoverKind): Pair<FilterDim, List<String>>? = when (kind) {
    DiscoverKind.INDICES -> FilterDim.REGION to Suchgruppen.REGIONEN
    DiscoverKind.COMMODITIES -> FilterDim.GROUP to Suchgruppen.ROHSTOFF_GRUPPEN
    DiscoverKind.CURRENCIES -> FilterDim.GROUP to Suchgruppen.WAEHRUNGS_GRUPPEN
    DiscoverKind.BONDS -> FilterDim.GROUP to anleihenGruppen()
    else -> null
}

private fun kindTitle(kind: DiscoverKind): String = when (kind) {
    DiscoverKind.STOCKS -> S.stocks; DiscoverKind.ETFS -> S.etfs; DiscoverKind.DERIVATIVES -> S.derivatives
    DiscoverKind.INDICES -> S.indices; DiscoverKind.COMMODITIES -> S.assetClassName("ROHSTOFF"); DiscoverKind.CURRENCIES -> S.assetClassName("WAEHRUNG")
    DiscoverKind.BONDS -> app.tryfolio.i18n.AnleihenTexte.text(I18n.lang == Lang.DE, "titel")
}

private fun DiscoverFilters.get(dim: FilterDim): Set<String> = when (dim) {
    FilterDim.CLASS -> classes; FilterDim.INDUSTRY -> industries; FilterDim.COUNTRY -> countries
    FilterDim.REGION -> regions; FilterDim.INDEX -> indices; FilterDim.GROUP -> groups
}

private fun DiscoverFilters.with(dim: FilterDim, v: Set<String>): DiscoverFilters = when (dim) {
    FilterDim.CLASS -> copy(classes = v); FilterDim.INDUSTRY -> copy(industries = v); FilterDim.COUNTRY -> copy(countries = v)
    FilterDim.REGION -> copy(regions = v); FilterDim.INDEX -> copy(indices = v); FilterDim.GROUP -> copy(groups = v)
}

internal fun DiscoverItem.values(dim: FilterDim): List<String> = when (dim) {
    FilterDim.CLASS -> listOf(assetClass); FilterDim.INDUSTRY -> listOf(industry); FilterDim.COUNTRY -> listOf(country)
    FilterDim.REGION -> listOf(region); FilterDim.INDEX -> indices; FilterDim.GROUP -> listOf(group)
}.filter { it.isNotBlank() }

private fun dimTitle(dim: FilterDim): String = when (dim) {
    FilterDim.CLASS -> S.assetClass; FilterDim.INDUSTRY -> S.industries; FilterDim.COUNTRY -> S.countries
    FilterDim.REGION -> S.regions; FilterDim.INDEX -> S.indices; FilterDim.GROUP -> S.suGruppeTitel
}

private fun optionLabel(dim: FilterDim, key: String): String = when (dim) {
    FilterDim.CLASS -> S.assetClassName(key); FilterDim.INDUSTRY -> S.industryName(key); FilterDim.COUNTRY -> S.countryLabel(key)
    FilterDim.REGION -> S.regionName(key); FilterDim.INDEX -> Catalog.indexName(key); FilterDim.GROUP -> if (key.startsWith("BOND_")) app.tryfolio.i18n.AnleihenTexte.gruppe(I18n.lang == Lang.DE, key) else S.suGruppe(key)
}

// Top movers

@Composable
fun MoversPage(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit = {}) {
    // All catalogue stocks and the largest moves of the US market according to Yahoo (since 5.92), 20 winners and losers each
    val list = rememberBewegungen(state)
    // Period from one day to five years and the filter RVOL from 2. Longer periods apply to the 200
    // largest securities of the list so that the price query stays small.
    var zeit by rememberSaveable { mutableIntStateOf(0) }
    var nurRvol by rememberSaveable { mutableStateOf(false) }
    val tage = MOVER_TAGE.getOrElse(zeit) { 1 }
    val gross = remember(list) { list.sortedByDescending { it.third.marketCap }.take(200) }
    var lang by remember(tage, gross) { mutableStateOf<Map<String, Double>?>(null) }
    LaunchedEffect(tage, gross) { if (tage > 1 && gross.isNotEmpty()) lang = runCatching { ZeitraumKurse.aenderungen(state, gross.map { it.first }, tage) }.getOrDefault(emptyMap()) }
    val eintraege = remember(list, gross, lang, tage, nurRvol) {
        val basis = if (tage <= 1) list.map { MoverEintrag(it.first, it.second, it.third, it.third.sitzungPct) }
        else gross.mapNotNull { (s, n, q) -> lang?.get(s)?.let { MoverEintrag(s, n, q, it) } }
        if (nurRvol) basis.filter { (MoverGrund.rvol(it.q) ?: 0.0) >= MoverGrund.RVOL_FILTER } else basis
    }
    val best = remember(eintraege) { eintraege.filter { it.aenderung > 0 }.sortedByDescending { it.aenderung }.take(20) }
    val worst = remember(eintraege) { eintraege.filter { it.aenderung < 0 }.sortedBy { it.aenderung }.take(20) }
    val hinweise = rememberMoverHinweise(state, remember(best, worst) { (best + worst).map { it.symbol to it.name } })
    val laedt = list.isEmpty() || (tage > 1 && lang == null)
    // Date of the daily percentages if it is not today's trading day (pre-market, last session)
    val standText = remember(best, worst) { app.tryfolio.i18n.BewegungenTexte.beschriftung(app.tryfolio.engine.BewegungenStand.stand((best + worst).map { it.q }, System.currentTimeMillis())) }
    val liste = rememberLazyListState()
    val dismiss = rememberSwipeDownDismiss(onBack)

    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item { DiscoverTitle(S.topMovers, null, onBack) }
        item {
            ZeitLeiste(MOVER_TAGE.indices.map { S.moverZeit(it) }, selected = zeit, onSelect = { zeit = it }, modifier = Modifier.padding(horizontal = 12.dp))
            Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) { Chip(S.moverRvolFilter, active = nurRvol) { nurRvol = !nurRvol } }
            // Longer periods only calculate the 200 largest securities; without a note the day's small caps are missing (861)
            if (tage > 1) Text(app.tryfolio.i18n.Runde8aTexte.t("mv.gross"), Modifier.padding(horizontal = 20.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else standText?.let { BewegungenStandZeile(it) }
        }
        item { SectionHeader(S.bestPerformers) }
        item(key = "yahoo-aus") { QuellenAusHinweis(listOf(app.tryfolio.engine.Quellenrang.Q.YAHOO), oeffnen) }
        if (best.isEmpty()) item { MoverLeer(state, laedt, oeffnen) }
        itemsIndexed(best, key = { _, it -> "b-" + it.symbol }, contentType = { _, _ -> "mover" }) { zi, it -> MitTrenner(zi > 0) { MoverZeile(state, it, hinweise, onOpen) } }
        item { SectionHeader(S.worstPerformers) }
        if (worst.isEmpty()) item { MoverLeer(state, laedt, oeffnen) }
        itemsIndexed(worst, key = { _, it -> "w-" + it.symbol }, contentType = { _, _ -> "mover" }) { zi, it -> MitTrenner(zi > 0) { MoverZeile(state, it, hinweise, onOpen) } }
        item { Spacer(Modifier.height(60.dp)) }
    }
}

// IPOs (5.94 new, 0.68 tabs to swipe): pill bar with count above swipeable pages, dates from the
// IPO calendar of Nasdaq, supplemented with a Finnhub key, and per offering a detail sheet with timeline, key data,
// assessment, industry, discussion and prospectuses. The catalogue provides the hand-written texts and the
// well-known IPOs of recent years.

// LOCK-UPS (0.78): lock-ups that end soon, ui/IpoSperrfristen.kt
private enum class IpoReiter { UEBERSICHT, DEMNAECHST, EINGEREICHT, NEU, ZURUECK, BEKANNT, SPERRFRISTEN }

// Filed, newly listed and withdrawn offerings of the last 75 days; announced ones always.
private const val IPO_TAGE = 75
internal const val IPO_TAG_MS = 86_400_000L

// Same company in the calendar and in the catalogue: same name stem or the catalogue name as the beginning („Acme, Inc.“).
private fun ipoGleich(kalender: String, katalog: String): Boolean {
    val a = GleicheFirma.stamm(kalender)
    val b = GleicheFirma.stamm(katalog)
    return b.length >= 3 && (a == b || a.startsWith("$b "))
}

internal fun ipoDollar(v: Double): String =
    if (I18n.lang == Lang.DE) Fmt.compact(v).replace(' ', '\u00A0') + " $" else "$" + Fmt.compact(v).replace(' ', '\u00A0')

// Price or range of the source („14.00-16.00“) in the language's notation.
internal fun ipoPreisText(preis: String): String? =
    preis.split('-', '–').mapNotNull { IpoKalender.zahl(it) }.takeIf { it.isNotEmpty() }
        ?.joinToString(" " + r2("bis") + " ") { Fmt.num(it, 2) }?.let { if (I18n.lang == Lang.DE) "$it $" else "$$it" }

// A single price in the language's notation.
internal fun ipoPreisEinzeln(v: Double): String =
    Fmt.num(v, 2).let { if (I18n.lang == Lang.DE) "$it $" else "$$it" }

internal fun boerseKurz(b: String): String = when {
    b.contains("nasdaq", true) -> "Nasdaq"
    b.contains("american", true) -> "NYSE American"
    b.contains("nyse", true) || b.contains("new york", true) -> "NYSE"
    else -> b
}

private fun ipoDatum(tag: Long): String = Fmt.date(tag * IPO_TAG_MS + 12 * 3_600_000L)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IposPage(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val catalog = rememberCatalog()
    val ipos = catalog?.ipos ?: Catalog.Ipos()
    var angebote by remember { mutableStateOf<List<IpoKalender.Angebot>?>(null) }
    var geladen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { angebote = ohneAbbruch { state.ipoKalender() }.getOrNull(); geladen = true }
    val heute = remember { java.time.LocalDate.now().toEpochDay() }
    val aktuell = remember(angebote) {
        angebote.orEmpty().filter { it.status == IpoKalender.Status.ANGEKUENDIGT || (it.tag ?: 0L) >= heute - IPO_TAGE }
    }
    val gruppen = remember(aktuell) {
        mapOf(
            IpoReiter.DEMNAECHST to aktuell.filter { it.status == IpoKalender.Status.ANGEKUENDIGT }.sortedBy { it.tag ?: Long.MAX_VALUE },
            // Large offerings first, shell companies last so that well-known names do not get lost among them
            IpoReiter.EINGEREICHT to IpoUebersicht.grossZuerst(aktuell.filter { it.status == IpoKalender.Status.EINGEREICHT }),
            IpoReiter.NEU to aktuell.filter { it.status == IpoKalender.Status.PREIS }.sortedByDescending { it.tag ?: 0L },
            IpoReiter.ZURUECK to aktuell.filter { it.status == IpoKalender.Status.ZURUECK }.sortedByDescending { it.tag ?: 0L },
        )
    }
    // Catalogue texts on offerings in the calendar; planned ones without an entry there are under „Bekannte“ (well-known), without an old date
    val katalogText = remember(angebote, ipos) {
        buildMap { for (k in ipos.bevorstehend) angebote.orEmpty().firstOrNull { ipoGleich(it.name, k.name) }?.let { put(it.deal, k) } }
    }
    val geplant = remember(angebote, ipos) { ipos.bevorstehend.filter { k -> angebote.orEmpty().none { ipoGleich(it.name, k.name) } } }
    // Headline numbers and large offerings of the overview
    val kopf = remember(aktuell, heute) { IpoUebersicht.kopf(aktuell, heute) }
    val grosse = remember(aktuell) { IpoUebersicht.grosse(aktuell) }
    val symbols = remember(gruppen, ipos) {
        (gruppen[IpoReiter.NEU].orEmpty().mapNotNull { it.symbol } + ipos.abgeschlossen.map { it.s }).distinct()
    }
    val quotes = rememberSnapshot(state, symbols)
    // Result of the first trading day of the newly listed offerings: close against issue price
    var ersterTag by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    LaunchedEffect(gruppen) {
        val neu = gruppen[IpoReiter.NEU].orEmpty().filter { it.symbol != null && it.tag != null && it.tag < heute && it.preisZahl != null }
        if (neu.isEmpty()) return@LaunchedEffect
        val kerzen = neu.mapNotNull { it.symbol }.chunked(20).fold(emptyMap<String, List<app.tryfolio.data.Candle>>()) { acc, c -> acc + runCatching { state.schlusskurse(c, "6mo") }.getOrDefault(emptyMap()) }
        ersterTag = neu.mapNotNull { a -> app.tryfolio.engine.ErsterTag.ergebnis(kerzen[a.symbol].orEmpty(), a.tag!!, a.preisZahl)?.let { a.deal to it } }.toMap()
    }
    val dismiss = rememberSwipeDownDismiss(onBack)
    var auswahl by remember { mutableStateOf<IpoKalender.Angebot?>(null) }
    var katalogAuswahl by remember { mutableStateOf<Catalog.IpoUpcoming?>(null) }
    var reiterWahl by rememberSaveable { mutableStateOf<Int?>(null) }
    // Start tab as long as the user has not chosen anything
    val start = if (geladen && angebote == null) IpoReiter.BEKANNT else IpoReiter.UEBERSICHT
    val de = I18n.lang == Lang.DE
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val mitKontakt = SecInsider.kennung(settings.secKontakt) != null
    val ohneKalender = geladen && angebote == null
    // Without a calendar (no response from Nasdaq, no Finnhub key): the prospectuses from the SEC's daily index
    var secListe by remember { mutableStateOf<List<SecIpo.Eintrag>?>(null) }
    LaunchedEffect(mitKontakt, ohneKalender) { secListe = null; if (mitKontakt && ohneKalender) secListe = runCatching { state.secIpos() }.getOrDefault(emptyList()) }

    val pager = rememberPagerState(initialPage = reiterWahl ?: IpoReiter.UEBERSICHT.ordinal) { IpoReiter.entries.size }
    // Lock-ups: the prospectuses are only read once the tab is open; null: not yet loaded
    var sperrfristen by remember { mutableStateOf<List<app.tryfolio.engine.IpoSperrfristen.Eintrag>?>(null) }
    var sperrGeladen by remember { mutableStateOf(false) }
    val sperrOffen = pager.settledPage == IpoReiter.SPERRFRISTEN.ordinal
    LaunchedEffect(sperrOffen, mitKontakt) {
        if (sperrOffen && mitKontakt && !sperrGeladen) {
            ohneAbbruch { state.ipoSperrfristen { sperrfristen = it } }.getOrNull()?.let { sperrfristen = it }
            sperrGeladen = true
        }
    }
    val listen = remember { IpoReiter.entries.map { LazyListState() } }
    val scope = rememberCoroutineScope()
    // If the user tapped or swiped before loading, their page stays
    var nutzerVorLaden by remember { mutableStateOf(false) }
    val geladenJetzt by rememberUpdatedState(geladen)
    LaunchedEffect(pager) {
        pager.interactionSource.interactions.collect { if (it is DragInteraction.Start && !geladenJetzt) nutzerVorLaden = true }
    }
    LaunchedEffect(start, reiterWahl, geladen, nutzerVorLaden) {
        if (reiterWahl == null) {
            if (nutzerVorLaden) {
                if (geladen) reiterWahl = pager.currentPage
            } else {
                pager.scrollToPage(start.ordinal)
                if (geladen) reiterWahl = start.ordinal
            }
        }
    }
    // Once the start tab is fixed, every resting page counts as the user's choice
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { if (geladenJetzt && reiterWahl != null) reiterWahl = it }
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { listen.getOrNull(pager.currentPage)?.canScrollBackward != true },
    ) {
        DiscoverTitle(S.ipos, null, onBack)
        val wm = rememberReiterWidgetMenue(state) { WidgetVorgabe.termine(WidgetVorgabe.TERMIN_IPO) }
        MitlaufendeReiter(
            anzahl = IpoReiter.entries.size,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.menue(i) },
            titel = { i ->
                val r = IpoReiter.entries[i]
                val n = if (r == IpoReiter.BEKANNT) geplant.size + ipos.abgeschlossen.size else gruppen[r].orEmpty().size
                // Without a calendar no number: „0“ would mean there are no IPOs
                val zahl = if (r == IpoReiter.SPERRFRISTEN) (if (sperrGeladen) "  " + sperrfristen.orEmpty().size else "")
                else if (r == IpoReiter.UEBERSICHT || (r != IpoReiter.BEKANNT && (!geladen || ohneKalender))) "" else "  $n"
                S.ipoReiter(i) + zahl
            },
            modifier = Modifier.padding(vertical = 12.dp),
        ) { i ->
            if (!geladen) nutzerVorLaden = true
            scope.launch { pager.animateScrollToPage(i) }
        }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mausWischen(pager)) { seite ->
            if (IpoReiter.entries[seite] == IpoReiter.SPERRFRISTEN) IpoSperrfristSeite(listen[seite], sperrfristen, sperrGeladen, mitKontakt, if (sperrGeladen) app.tryfolio.IpoSperrfristSpeicher.ohneFrist else emptyList()) { auswahl = it }
            else IpoReiterSeite(
                r = IpoReiter.entries[seite], liste = listen[seite], geladen = geladen, ohneKalender = ohneKalender,
                gruppe = gruppen[IpoReiter.entries[seite]].orEmpty(), geplant = geplant, ipos = ipos, quotes = quotes, ersterTag = ersterTag,
                secListe = secListe, mitKontakt = mitKontakt, mitFinnhub = settings.keyFinnhub.isNotBlank(),
                kopf = kopf, grosse = grosse,
                onReiter = { i -> scope.launch { pager.animateScrollToPage(IpoReiter.DEMNAECHST.ordinal + i) } },
                onAngebot = { auswahl = it }, onKatalog = { katalogAuswahl = it }, onOpen = onOpen,
            )
        }
    }

    auswahl?.let { a ->
        val kurs = a.symbol?.let { quotes[it] }?.takeIf { it.nativeCurrency.equals("USD", true) }
        // After the opened security the sheet is there again
        WiederkehrBlatt("ipo-" + a.deal) { w -> IpoDetail(state, a, katalogText[a.deal], mitKontakt, kurs, aktuell, ersterTag, onOpen = { w.verlassen(); onOpen(it) }) { auswahl = null } }
    }

    katalogAuswahl?.let { ipo ->
        ModalBottomSheet(
            onDismissRequest = { katalogAuswahl = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        ) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp).verticalScroll(rememberScrollState())) {
                Text(S.ipoCardTitle(ipo.name), style = MaterialTheme.typography.headlineSmall)
                Text(S.ipoKatalogGeplant(isoDate(ipos.stand) ?: ipos.stand), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                Text(if (de) ipo.textDe else ipo.textEn, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 16.dp))
            }
        }
    }
}

// A page of the IPOs: introduction, then the tab's content with its own list.
@Composable
private fun IpoReiterSeite(
    r: IpoReiter, liste: LazyListState, geladen: Boolean, ohneKalender: Boolean,
    gruppe: List<IpoKalender.Angebot>, geplant: List<Catalog.IpoUpcoming>, ipos: Catalog.Ipos, quotes: Map<String, Quote>, ersterTag: Map<String, Double>,
    secListe: List<SecIpo.Eintrag>?, mitKontakt: Boolean, mitFinnhub: Boolean,
    kopf: IpoUebersicht.Kopf, grosse: List<IpoKalender.Angebot>, onReiter: (Int) -> Unit,
    onAngebot: (IpoKalender.Angebot) -> Unit, onKatalog: (Catalog.IpoUpcoming) -> Unit, onOpen: (String) -> Unit,
) {
    val uri = appLinks()
    // More than eight rows: the first are shown, the rest is collapsed with a summary (state memoized per tab)
    var restOffen by rememberSaveable(r.name) { mutableStateOf(false) }
    // [0812] Filter by deal size and type; the rest after eight rows applies to the filtered list
    var ipoGroesse by rememberSaveable { mutableStateOf(app.tryfolio.engine.ListenAuswahl.Groesse.ALLE) }
    var ipoTyp by rememberSaveable { mutableStateOf(app.tryfolio.engine.ListenAuswahl.Typ.ALLE) }
    val gefiltert = remember(gruppe, ipoGroesse, ipoTyp) { app.tryfolio.engine.ListenAuswahl.ipos(gruppe, ipoGroesse, ipoTyp) }
    val sichtbar = remember(gefiltert) { gefiltert.take(IpoUebersicht.ZEILEN_OFFEN) }
    val rest = remember(gefiltert) { gefiltert.drop(IpoUebersicht.ZEILEN_OFFEN) }
    val restKern = remember(rest, I18n.lang) {
        val spacs = rest.count { it.spac }
        val summe = IpoUebersicht.volumenSumme(rest)
        val teile = listOfNotNull(
            if (spacs > 0) KernTeil(S.ipoDavonSpac(spacs)) else null,
            if (summe > 0) KernTeil(S.ipoVolumen + " " + ipoDollar(summe)) else null,
        )
        if (teile.isEmpty()) null else KernZeile(teile)
    }
    val seitFuer = { a: IpoKalender.Angebot ->
        val q = a.symbol?.let { quotes[it] }
        if (a.status == IpoKalender.Status.PREIS && q != null && q.nativeCurrency.equals("USD", true)) IpoBewertung.seitAusgabe(a.preisZahl, q.nativePrice) else null
    }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        if (r == IpoReiter.BEKANNT) {
            if (geplant.isNotEmpty()) {
                item { SectionHeader(S.ipoKatalogGeplant(isoDate(ipos.stand) ?: ipos.stand)) }
                itemsIndexed(geplant, key = { _, it -> "plan:" + it.name }, contentType = { _, _ -> "asset" }) { zi, k ->
                    AssetRow(symbol = k.name, name = k.name, subtitle = null, trenner = zi > 0, onClick = { onKatalog(k) })
                }
            }
            if (ipos.abgeschlossen.isNotEmpty()) {
                item { SectionHeader(S.completed) }
                itemsIndexed(ipos.abgeschlossen, key = { _, it -> it.s }, contentType = { _, _ -> "asset" }) { zi, ipo ->
                    val q = quotes[ipo.s]
                    val since = if (q != null && q.nativeCurrency.equals(ipo.waehrung, true)) IpoBewertung.seitAusgabe(ipo.preis, q.nativePrice) else null
                    val sub = listOfNotNull(
                        isoDate(ipo.datum)?.let { S.ipoListed(it) },
                        since?.let { S.ipoSinceIssue(Fmt.signedPct(it, 1)) },
                    ).joinToString("\n")
                    AssetRow(
                        symbol = ipo.s, name = ipo.name, subtitle = sub.ifBlank { null }, subtitleLines = 2, trenner = zi > 0,
                        change = q?.changePct, changeText = q?.let { Fmt.pct(abs(it.changePct)) },
                        onClick = { onOpen(ipo.s) },
                    )
                }
            }
            item {
                Text(
                    S.ipoAsOf(isoDate(ipos.stand) ?: ipos.stand),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
            }
        } else if (!geladen) {
            item { EmptyHint(S.loading) }
        } else if (ohneKalender) {
            item { EmptyHint(S.nkIpoFehlt) }
            item { SectionHeader(S.secIpoTitel) }
            when {
                !mitKontakt -> item { EmptyHint(S.secIpoKontakt) }
                secListe == null -> item { EmptyHint(S.loading) }
                secListe.isEmpty() -> item { EmptyHint(S.secIpoLeer) }
                else -> itemsIndexed(secListe, key = { _, it -> it.datei }, contentType = { _, _ -> "sec-ipo" }) { zi, e ->
                    val formText = (when (e.art) {
                        SecIpo.Art.PROSPEKT -> S.secIpoProspekt
                        SecIpo.Art.AENDERUNG -> S.secIpoAenderung
                        SecIpo.Art.PREIS -> S.secIpoPreis
                    }) + " (" + e.formular + ")"
                    MitTrenner(zi > 0) {
                    Column(Modifier.fillMaxWidth().clickable { runCatching { uri.openUri(e.link) } }.padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Text(e.name, style = MaterialTheme.typography.titleMedium)
                        Text(listOf(formText, isoDate(e.tag) ?: e.tag).joinToString("  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    }
                }
            }
        } else if (r == IpoReiter.UEBERSICHT) {
            item(key = "kopf", contentType = "ipo-kopf") { IpoKopf(kopf, onReiter) }
            if (grosse.isEmpty()) item(key = "grosse-leer") { EmptyHint(S.ipoReiterLeer) }
            else {
                item(key = "grosse-titel", contentType = "ipo-titel") { SectionHeader(S.ipoGrosse) }
                itemsIndexed(grosse, key = { _, it -> "g-" + it.deal }, contentType = { _, _ -> "ipo" }) { zi, a -> MitTrenner(zi > 0) { IpoZeile(a, null, null) { onAngebot(a) } } }
            }
        } else {
            if (gruppe.isEmpty()) item { EmptyHint(S.ipoReiterLeer) }
            else {
                item(key = "ipo-filter", contentType = "ipo-filter") { IpoFilterLeiste(ipoGroesse, ipoTyp, { ipoGroesse = it }, { ipoTyp = it }) }
                if (gefiltert.isEmpty()) item(key = "ipo-filter-leer") { EmptyHint(app.tryfolio.i18n.MarktDaten0812Texte.t("ipo.leer")) }
            }
            itemsIndexed(sichtbar, key = { _, it -> it.deal }, contentType = { _, _ -> "ipo" }) { zi, a ->
                MitTrenner(zi > 0) { IpoZeile(a, seitFuer(a), ersterTag[a.deal]) { onAngebot(a) } }
            }
            if (rest.isNotEmpty()) {
                item(key = "rest-kopf", contentType = "kern-kopf") {
                    KernKopf(S.ipoWeitere(rest.size), restKern, restOffen, gross = false) { restOffen = !restOffen }
                }
                if (restOffen) itemsIndexed(rest, key = { _, it -> it.deal }, contentType = { _, _ -> "ipo" }) { zi, a ->
                    MitTrenner(zi > 0) { IpoZeile(a, seitFuer(a), ersterTag[a.deal]) { onAngebot(a) } }
                }
            }
        }
        if (r != IpoReiter.BEKANNT && !ohneKalender && mitFinnhub) item { QuellenAnhang(listOf(FINNHUB_QUELLE)) }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

// Three steps side by side: filed, price set, trading. Reached steps filled, the date is at the
// step it belongs to, below it the distance to today. Withdrawn: the second step in red, the third
// stays open.
@Composable
private fun IpoZeitleiste(zl: IpoBewertung.Zeitleiste, tag: Long?, heute: Long, modifier: Modifier = Modifier) {
    val voll = MaterialTheme.colorScheme.onSurface
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val blass = MaterialTheme.colorScheme.outlineVariant
    Row(modifier.fillMaxWidth()) {
        for (i in 0..2) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(2.dp).background(if (i == 0) Color.Transparent else if (i <= zl.erreicht) voll else blass))
                    val rot = zl.zurueck && i == 1
                    val kreis = Modifier.size(12.dp).clip(CircleShape)
                    when {
                        rot -> Box(kreis.background(LocalSignal.current.down))
                        i <= zl.erreicht -> Box(kreis.background(voll))
                        else -> Box(kreis.border(1.5.dp, grau, CircleShape))
                    }
                    Box(Modifier.weight(1f).height(2.dp).background(if (i == 2) Color.Transparent else if (i + 1 <= zl.erreicht) voll else blass))
                }
                Text(
                    if (zl.zurueck && i == 1) S.ipoSchrittZurueck else S.ipoSchritt(i),
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
                if (tag != null && i == zl.datumBei) {
                    Text(
                        ipoDatum(tag), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                    )
                    IpoBlatt.tageBis(tag, heute)?.let {
                        Text(
                            ipoTageText(it), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false,
                            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

// Detail sheet of an offering, built like a security page: header with logo, name and large value, after the
// first listing the price history with the issue price line, then timeline, key data, size against the other
// offerings (all) and the first trading day of the most recent IPOs (ersterTag per offering, calculated by the list);
// after that the texts. Prospectuses only with a contact address: CIK from the SEC's ticker list or via the name from the
// daily index of the last days; otherwise a link to the SEC's full-text search. kurs: price in dollars after the first listing,
// otherwise null.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IpoDetail(
    state: AppState, a: IpoKalender.Angebot, katalog: Catalog.IpoUpcoming?, mitKontakt: Boolean, kurs: Quote?,
    alle: List<IpoKalender.Angebot>, ersterTag: Map<String, Double>,
    onOpen: (String) -> Unit, onDismiss: () -> Unit,
) {
    val uri = appLinks()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    var cik by remember(a.deal) { mutableStateOf<String?>(null) }
    LaunchedEffect(a.deal, mitKontakt) {
        if (mitKontakt) cik = runCatching {
            state.ipoCik(a.symbol) ?: state.secIpos().firstOrNull { ipoGleich(a.name, it.name) }?.cik
                ?: GleicheFirma.stamm(a.name).takeIf { it.length >= 3 }?.let { stamm -> state.ipoCikNachName(a.name) { GleicheFirma.stamm(it) == stamm } }
        }.getOrNull()
    }
    var doks by remember(a.deal) { mutableStateOf<List<IpoKalender.Dokument>?>(null) }
    LaunchedEffect(cik, mitKontakt) { val c = cik; if (c != null && mitKontakt) doks = runCatching { state.ipoDokumente(c) }.getOrNull() }
    // Latest press report on an upcoming or filed offering
    var bericht by remember(a.deal) { mutableStateOf<LaenderZusatz.Meldung?>(null) }
    // The report comes from Google News: without consent there is the notice with a switch, with it the report loads right after (0.89)
    val berichtArt = a.status == IpoKalender.Status.ANGEKUENDIGT || a.status == IpoKalender.Status.EINGEREICHT
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    val googleAus = app.tryfolio.engine.QuelleLeer.googleNewsAus().also { ausWahl.size }
    LaunchedEffect(a.deal, a.status, googleAus) {
        if (berichtArt && !googleAus) bericht = ohneAbbruch { state.ipoBericht(a.name) }.getOrNull()
    }
    var netz by remember(a.deal) { mutableStateOf<app.tryfolio.market.Ersatzabrufe.Netz?>(null) }
    LaunchedEffect(a.deal) { netz = state.netzErwaehnungen(a.name) }
    // Daily prices since the first listing
    var verlauf by remember(a.deal) { mutableStateOf<List<Candle>>(emptyList()) }
    LaunchedEffect(a.symbol) {
        val s = a.symbol
        if (s != null && a.status == IpoKalender.Status.PREIS) verlauf = runCatching { state.kurseNativ(s) }.getOrDefault(emptyList())
    }
    val kerzen = remember(verlauf, a.tag) { IpoBlatt.kerzenAb(verlauf, a.tag) }
    var scrub by remember(a.deal) { mutableStateOf<Candle?>(null) }
    val newsStand by state.news.stand.collectAsStateWithLifecycle()
    // The app's headlines with the first word of the name (at least four letters, otherwise too many chance hits)
    val wort = remember(a.name) { GleicheFirma.stamm(a.name).split(' ').firstOrNull()?.takeIf { it.length >= 4 } }
    val schlagzeilen = remember(newsStand.eintraege, wort) {
        if (wort == null) emptyList() else {
            val m = Regex("\\b" + Regex.escape(wort) + "\\b", RegexOption.IGNORE_CASE)
            Rss.drittel(newsStand.eintraege.filter { m.containsMatchIn(it.titel) }.distinctBy { it.titel }.take(5))
        }
    }
    // The report is the first headline, not below the header
    val nachrichten = remember(bericht, schlagzeilen) {
        val b = bericht?.let { m -> Rss.Eintrag(titel = m.titel, link = m.link, zeit = m.zeit, herausgeber = m.quelle, quelle = "Google News") }
        listOfNotNull(b) + schlagzeilen.filter { it.titel != b?.titel }
    }
    var offeneNachricht by remember { mutableStateOf<Rss.Eintrag?>(null) }
    val heute = remember { java.time.LocalDate.now().toEpochDay() }
    val de = I18n.lang == Lang.DE
    val punkte = remember(a) { IpoBewertung.punkte(a) }
    val branche = remember(a) { IpoBewertung.branche(a.name, null) }
    val zeitleiste = remember(a, heute) { IpoBewertung.zeitleiste(a.status, a.tag, heute) }
    val spanne = remember(a) { IpoBewertung.spanne(a.preis)?.takeIf { it.first < it.second } }
    val gestartet = a.status == IpoKalender.Status.PREIS
    val kopfwert = remember(a, kurs?.nativePrice) { IpoBlatt.kopfwert(a, kurs?.nativePrice) }
    val ausgabe = a.preisZahl?.takeIf { gestartet && it > 0 }
    val eigenerTag = if (gestartet) ersterTag[a.deal] else null
    val mitVergleich = a.status != IpoKalender.Status.ZURUECK
    val groesse = remember(a, alle) { if (mitVergleich) IpoBlatt.groesse(a, alle) else null }
    val ersteTage = remember(a, alle, ersterTag) { if (mitVergleich) IpoBlatt.ersteTage(a, alle, ersterTag) else null }
    // Price of other IPOs of the same type after the start
    var fristen by remember(a.deal) { mutableStateOf<List<IpoBlatt.Frist>>(emptyList()) }
    LaunchedEffect(a.deal, mitVergleich) { if (mitVergleich) fristen = ohneAbbruch { state.ipoVerlauf(a.spac) }.getOrDefault(emptyList()) }
    val forschung = mitVergleich && !a.spac
    // Shareholders, banks and lock-up from the prospectus
    var prospekt by remember(a.deal) { mutableStateOf<IpoProspekt.Auszug?>(null) }
    LaunchedEffect(doks, mitKontakt) { val d = doks; if (d != null && mitKontakt) prospekt = ohneAbbruch { state.ipoProspekt(d) }.getOrNull() }
    var halterOffen by rememberSaveable(a.deal) { mutableStateOf(false) }
    var bankenOffen by rememberSaveable(a.deal) { mutableStateOf(false) }
    val sperrfrist = prospekt?.sperrfristTage
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        LazyColumn(Modifier.fillMaxWidth()) {
            item(key = "kopf", contentType = "kopf") {
                // The value at the crosshair is only read here: while dragging only this header is rebuilt.
                val gewaehlt = scrub
                Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IpoLogo(a, 48)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.name, style = MaterialTheme.typography.headlineSmall)
                            PunktZeile(
                                listOfNotNull(a.symbol, a.boerse?.let(::boerseKurz), if (a.spac) "SPAC" else null),
                                Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    if (kopfwert != null) {
                        val alsKurs = kopfwert.art == IpoBlatt.WertArt.KURS
                        val wert = if (alsKurs && gewaehlt != null) gewaehlt.close else kopfwert.wert
                        val seit = if (alsKurs) IpoBewertung.seitAusgabe(ausgabe, wert) else null
                        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.Bottom) {
                            Text(ipoPreisEinzeln(wert), style = MaterialTheme.typography.displayMedium, maxLines = 1, softWrap = false)
                            if (seit != null) {
                                Spacer(Modifier.width(12.dp))
                                ChangeValue(
                                    change = seit, text = Fmt.pct(abs(seit), 1), style = MaterialTheme.typography.titleSmall,
                                    triangleWidth = 10.dp, modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }
                        }
                        val unter = when {
                            alsKurs && gewaehlt != null -> Fmt.date(gewaehlt.t)
                            alsKurs -> ausgabe?.let { ipoText("wert.KURS", ipoPreisEinzeln(it)) }
                            else -> ipoText("wert." + kopfwert.art.name)
                        }
                        if (unter != null) Text(unter, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
                    }
                    if (gestartet && a.symbol != null) {
                        TextButton(onClick = { onOpen(a.symbol) }, contentPadding = PaddingValues(0.dp)) { Text(S.nwZurAktie) }
                    }
                }
            }
            // Price history since the first listing with the issue price line
            if (gestartet && kurs != null && kerzen.size >= 2) item(key = "chart", contentType = "chart") {
                // The issue price is shown as a dotted line (reference) and in the sentence "seit Ausgabe zu ..." (since issue at ...) above; a second label
                // in the chart lay on the lowest value
                val linien = remember { emptyList<KursLinie>() }
                Box(Modifier.fillMaxWidth().padding(top = 10.dp).height(210.dp)) {
                    PriceChart(
                        candles = kerzen, modifier = Modifier.fillMaxWidth().height(210.dp),
                        baseline = ausgabe, onScrub = { scrub = it }, linien = linien, preisText = { ipoPreisEinzeln(it) },
                    )
                    ChartCrosshair(
                        candles = kerzen, selected = scrub, color = signal.line, baseline = ausgabe,
                        modifier = Modifier.fillMaxWidth().height(210.dp), linien = linien,
                    )
                }
                PriceChartRand(kerzen)
            }
            item(key = "zeitleiste") { IpoZeitleiste(zeitleiste, a.tag, heute, Modifier.padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 4.dp)) }
            if (spanne != null || a.aktien != null || a.volumen != null || eigenerTag != null || sperrfrist != null) {
                item { SectionHeader(S.ipoEckdaten) }
                if (spanne != null) item(key = "spanne") { IpoSpanne(spanne.first, spanne.second) }
                eigenerTag?.let { item { KeyValueRow(ipoText("ersterTag"), Fmt.signedPct(it, 1), valueColor = signal.forChange(it)) } }
                a.aktien?.let { item { KeyValueRow(S.ipoAktien, Fmt.compact(it.toDouble()).replace(' ', ' ')) } }
                a.volumen?.let { item { KeyValueRow(if (IpoUebersicht.platzhalter(a)) S.ipoVolumenProspekt else S.ipoVolumen, ipoDollar(it)) } }
                sperrfrist?.let { tage ->
                    // The period runs from the prospectus, i.e. from the pricing
                    val bis = a.tag?.takeIf { gestartet }?.let { ipoText("sperrfrist.bis", ipoDatum(it + tage)) }
                    item { KeyValueRow(ipoText("sperrfrist"), ipoText("sperrfrist.tage", Fmt.num(tage.toDouble(), 0)), hint = bis) }
                }
            } else if (kopfwert == null) {
                item { SectionHeader(S.ipoEckdaten) }
                item { EmptyHint(S.ipoKeineEckdaten) }
            }
            prospekt?.let { p ->
                val ende = { t: Int -> a.tag?.takeIf { gestartet }?.let { ipoDatum(it + t) } }
                ipoAngebot(p, ende)
                ipoStufen(p, ende)
            }
            prospekt?.eigner?.let { e ->
                val groesster = e.halter.first().anteil
                // If only one or two rows would be missing, all are shown
                val sichtbar = if (e.halter.size <= IpoProspekt.HALTER_OFFEN + 2) e.halter else e.halter.take(IpoProspekt.HALTER_OFFEN)
                val rest = e.halter.drop(sichtbar.size)
                item { SectionHeader(ipoText("eigner.titel")) }
                if (e.stimmrechte) item {
                    Text(ipoText("eigner.stimmrechte"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 2.dp))
                }
                items(sichtbar, key = { "h-" + it.name }, contentType = { "halter" }) { IpoHalterZeile(it, groesster) }
                if (rest.isNotEmpty()) {
                    item(key = "halter-rest") {
                        KernKopf(S.ipoWeitere(rest.size), KernZeile(listOf(KernTeil(ipoText("eigner.bis", Fmt.pct(rest.first().anteil, 1))))), halterOffen, gross = false) { halterOffen = !halterOffen }
                    }
                    if (halterOffen) items(rest, key = { "h-" + it.name }, contentType = { "halter" }) { IpoHalterZeile(it, groesster) }
                }
                e.gruppe?.let { g -> item { KeyValueRow(ipoText("eigner.gruppe"), Fmt.pct(g, 1)) } }
            }
            prospekt?.banken?.takeIf { it.isNotEmpty() }?.let { banken ->
                val mitZahl = banken.all { it.aktien != null }
                val summe = if (mitZahl) banken.sumOf { it.aktien ?: 0L } else 0L
                val groesste = banken.maxOf { it.aktien ?: 0L }.coerceAtLeast(1L)
                val sichtbar = if (banken.size <= IpoProspekt.BANKEN_OFFEN + 2) banken else banken.take(IpoProspekt.BANKEN_OFFEN)
                val rest = banken.drop(sichtbar.size)
                item { SectionHeader(ipoText("banken.titel")) }
                if (mitZahl) item {
                    Text(ipoText("banken.anteil"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 2.dp))
                }
                items(sichtbar, key = { "b-" + it.name }, contentType = { "bank" }) { IpoBankZeile(it, summe, groesste) }
                if (rest.isNotEmpty()) {
                    item(key = "banken-rest") { KernKopf(S.ipoWeitere(rest.size), null, bankenOffen, gross = false) { bankenOffen = !bankenOffen } }
                    if (bankenOffen) items(rest, key = { "b-" + it.name }, contentType = { "bank" }) { IpoBankZeile(it, summe, groesste) }
                }
            }
            if (groesse != null) {
                item { SectionHeader(ipoText("groesse.titel")) }
                item(key = "groesse") { IpoGroesseBalken(groesse) }
                item { KeyValueRow(ipoText("groesse.rang"), ipoText("von", Fmt.num(groesse.rang.toDouble(), 0), Fmt.num(groesse.anzahl.toDouble(), 0))) }
            }
            if (ersteTage != null) {
                item { SectionHeader(ipoText("erste.titel")) }
                item(key = "erste") { IpoErsteTageBalken(ersteTage) }
                item {
                    KeyValueRow(
                        ipoText("erste.plus"), ipoText("von", Fmt.num(ersteTage.imPlus.toDouble(), 0), Fmt.num(ersteTage.werte.size.toDouble(), 0)),
                        hint = ipoText("erste.zeitraum", Fmt.num(IPO_TAGE.toDouble(), 0)),
                    )
                }
                item { KeyValueRow(ipoText("erste.median"), Fmt.signedPct(ersteTage.median, 1), valueColor = signal.forChange(ersteTage.median)) }
            }
            if (fristen.isNotEmpty() || forschung) {
                item { SectionHeader(ipoText("verlauf.titel")) }
                item {
                    Text(ipoText("verlauf.spalte"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 2.dp))
                }
                items(fristen, key = { "frist-" + it.tage }, contentType = { "frist" }) { IpoFristZeile(it, ipoFristZusatz(it)) }
                if (fristen.isNotEmpty()) item(key = "frist-grundlage") {
                    Text(
                        ipoText(if (a.spac) "verlauf.grundlageSpac" else "verlauf.grundlage", Fmt.num(IpoBlatt.RUECKBLICK_MONATE.toDouble(), 0)),
                        style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 2.dp, bottom = 8.dp),
                    )
                }
                // Long term from research (without shell companies)
                if (forschung) {
                    item(key = "frist-forschung", contentType = "frist") {
                        val f = IpoForschung.dreiJahre
                        val jahre = ipoText("verlauf.jahre", IpoForschung.DREI_VON.toString(), IpoForschung.DREI_BIS.toString())
                        IpoFristZeile(f, ipoText("verlauf.dividenden", ipoFristZusatz(f, jahre)))
                    }
                    item(key = "frist-jahr") {
                        val jahre = ipoText("verlauf.jahre", IpoForschung.JAHR_VON.toString(), IpoForschung.JAHR_BIS.toString())
                        KeyValueRow(
                            ipoText("verlauf.jahr"), Fmt.signedPunkte(IpoForschung.JAHR_IPO - IpoForschung.JAHR_VERGLEICH, 1), valueColor = signal.down,
                            hint = ipoText("verlauf.gegen", Fmt.pct(IpoForschung.JAHR_IPO, 1), Fmt.pct(IpoForschung.JAHR_VERGLEICH, 1)) + ", " +
                                ipoText("verlauf.anzahlJahre", ipoAnzahl(IpoForschung.JAHR_ANZAHL), jahre),
                        )
                    }
                }
            }
            if (punkte.isNotEmpty()) item { SectionHeader(S.ipoEinschaetzung) }
            items(punkte, key = { "p" + it.merkmal.name }, contentType = { "punkt" }) { p ->
                val wert = when (p.merkmal) {
                    IpoBewertung.Merkmal.GROESSE -> p.wert?.let(::ipoDollar)
                    IpoBewertung.Merkmal.SPAC -> null
                }
                // Traffic light with a short label, the explanation is behind the info icon
                var erklaerung by rememberBlattOffen("Discover:erklaerung#1")
                Row(
                    Modifier.fillMaxWidth().clickable { erklaerung = true }.padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AmpelPunkt(fwAmpelZeichen(p.ampel), fwAmpelFarbe(p.ampel))
                    Spacer(Modifier.width(10.dp))
                    Text(S.ipoPunktKurz(p.merkmal.ordinal), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.weight(1f))
                    if (wert != null) Text(wert, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
                }
                if (erklaerung) MarktInfoBlatt(S.ipoPunktKurz(p.merkmal.ordinal), S.ipoPunktErklaerung(p.merkmal.ordinal)) { erklaerung = false }
            }
            branche?.let { b ->
                item { SectionHeader(S.ipoBrancheTitel) }
                item { Text(S.ipoBranche(b.ordinal), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 20.dp)) }
                item { Box(Modifier.padding(top = 4.dp)) { Text(S.ipoBrancheText(b.ordinal), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp)) } }
            }
            // If the calendar already knows a date, the catalogue's phrase on the planned period is dropped (874)
            val eigen = katalog?.let { if (de) it.textDe else it.textEn }?.takeIf { it.isNotBlank() }
                ?.let { t -> if (a.tag != null && a.status == IpoKalender.Status.ANGEKUENDIGT) app.tryfolio.engine.Runde8aLogik.ohneTerminsatz(t) else t }
            if (eigen != null) {
                item { SectionHeader(S.ipoUeber) }
                item { Text(eigen, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp)) }
            }
            item { SectionHeader(S.ipoDiskussion) }
            // Hacker News only for AI and software companies (5.97)
            netz?.hn?.takeIf { TrendsErklaerung.hackerNewsBeiIpo(branche) }?.let { hn ->
                item { KeyValueRow("Hacker News", S.ersMastodonKurz(hn.woche)) }
            }
            netz?.mastodon?.takeIf { it.isNotEmpty() }?.let { m ->
                item { KeyValueRow("Mastodon", S.ersMastodonKurz(m.sumOf { it.beitraege })) }
            }
            item { Zwischenkopf(S.ipoSchlagzeilen) }
            if (nachrichten.isEmpty()) {
                item {
                    if (berichtArt && googleAus) GoogleNewsAusHinweis(null, Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                    else Text(S.ipoKeineSchlagzeilen, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp))
                }
            } else nachrichten.forEachIndexed { i, n ->
                item(key = "n" + n.link + n.titel) {
                    Column {
                        if (i > 0) Trennlinie()
                        Column(Modifier.fillMaxWidth().clickable { offeneNachricht = n }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                            Text(n.titel, style = MaterialTheme.typography.bodyMedium)
                            PunktZeile(listOf(n.herausgeber.ifBlank { n.quelle }, Fmt.date(n.zeit)).filter { it.isNotBlank() })
                        }
                    }
                }
            }
            if (berichtArt && googleAus && nachrichten.isNotEmpty()) item { GoogleNewsAusHinweis(null, Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
            val c = cik
            if (c != null) {
                item { SectionHeader(S.ipoDokumente) }
                val d = doks
                when {
                    !mitKontakt -> item { Text(S.secIpoKontakt, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp)) }
                    d == null -> item { EmptyHint(S.loading) }
                    else -> d.forEachIndexed { i, dok ->
                        item(key = "d" + dok.link) {
                            Column {
                                if (i > 0) Trennlinie()
                                Row(
                                    Modifier.fillMaxWidth().clickable { runCatching { uri.openUri(dok.link) } }.padding(horizontal = 20.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(S.ipoFormular(dok.formular), style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link, modifier = Modifier.weight(1f))
                                    Text(
                                        isoDate(dok.tag) ?: dok.tag, style = MaterialTheme.typography.bodySmall, color = grau,
                                        maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 12.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                item { QuellenZeile(S.ipoEdgarLink, Modifier.padding(top = 4.dp), onClick = { runCatching { uri.openUri(IpoKalender.edgarSeite(c)) } }) }
            } else {
                item { QuellenZeile(S.ipoEdgarSuche, Modifier.padding(top = 4.dp), onClick = { runCatching { uri.openUri(IpoKalender.edgarSuche(a.name)) } }) }
            }
            val quellen = listOfNotNull(
                FINNHUB_QUELLE.takeIf { state.settingsFlow.value.keyFinnhub.isNotBlank() },
                if (forschung) QuelleLink(ipoText("quelle.ritter", isoDate(IpoForschung.STAND) ?: IpoForschung.STAND), IpoForschung.LINK) else null,
            )
            if (quellen.isNotEmpty()) item { QuellenAnhang(quellen) }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
    offeneNachricht?.let { NachrichtBlatt(state, it, onDismiss = { offeneNachricht = null }, onOpen = onOpen) }
}

// "2026-06-12" in the language's notation.
internal fun isoDate(iso: String): String? = runCatching {
    java.time.LocalDate.parse(iso).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
}.getOrNull()?.let { Fmt.date(it) }

// Filter page

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterPage(state: AppState, kind: DiscoverKind, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val catalog = rememberCatalog()
    val lang = I18n.lang
    // Bonds: today's offer from the yield curves, without catalogue and without exchange prices
    val zins by state.anleihenZinsen.collectAsStateWithLifecycle()
    if (kind == DiscoverKind.BONDS) LaunchedEffect(Unit) { runCatching { state.zinskurven() } }
    // Pairs with the display's base currency are in front (866)
    val basisWaehrung = Fmt.basis
    val importStand by app.tryfolio.market.EigeneImporte.stand.collectAsStateWithLifecycle()
    val all = remember(catalog, kind, lang, zins, basisWaehrung, importStand) {
        if (kind == DiscoverKind.BONDS) anleihenItems(zins, System.currentTimeMillis(), lang == Lang.DE) else catalog?.let { discoverItems(kind, it, lang, basisWaehrung) }.orEmpty()
    }
    val quotes = if (kind == DiscoverKind.BONDS) emptyMap<String, Quote>() else rememberSnapshot(state, remember(all) { all.map { it.symbol } })
    var filters by remember { mutableStateOf(DiscoverFilters()) }
    var query by rememberSaveable { mutableStateOf("") }
    var sheet by remember { mutableStateOf<FilterDim?>(null) }
    val dismiss = rememberSwipeDownDismiss(onBack)
    val listState = rememberLazyListState()

    // Indices, commodities, currencies: groups as pills, only those with securities
    val pillen = remember(kind, all) {
        pillenFilter(kind)?.let { (dim, optionen) -> dim to optionen.filter { o -> all.any { o in it.values(dim) } } }
    }
    // Order: most traded first; without prices the order of the catalogue (well-known securities in front). The lists of
    // indices, commodities and currencies are already ordered by prominence and group.
    val ordered = remember(all, quotes) {
        if (quotes.size < 10 || pillen != null) all
        else all.withIndex().sortedWith(compareByDescending<IndexedValue<DiscoverItem>> {
            if (kind == DiscoverKind.DERIVATIVES && it.value.assetClass != "AKTIE") Double.MAX_VALUE else quotes[it.value.symbol]?.popularity() ?: 0.0
        }.thenBy { it.index }).map { it.value }
    }
    val q = query.trim().lowercase()
    val shown = remember(ordered, filters, q) {
        ordered.filter { filters.matches(it) && (q.isEmpty() || it.name.lowercase().contains(q) || it.symbol.lowercase().contains(q) || it.isin.lowercase().startsWith(q) || it.subtitle.lowercase().contains(q)) }
    }

    // Indices, commodities, currencies: swipeable pills per group (0.80)
    if (pillen != null) {
        GruppenFilterSeite(state, kind, all, quotes, catalog != null || kind == DiscoverKind.BONDS, pillen.first, pillen.second, query, { query = it }, onBack, onOpen)
        return
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        LazyColumn(Modifier.fillMaxSize().sheetDismiss(dismiss) { !listState.canScrollBackward }, state = listState) {
            item { DiscoverTitle(if (kind == DiscoverKind.DERIVATIVES) S.derivatives else S.filterTitle, null, onBack) }
            // Derivatives depend on an underlying: the rows are underlyings (869)
            if (kind == DiscoverKind.DERIVATIVES) item(key = "derivate-hinweis") {
                Text(app.tryfolio.i18n.Runde8aTexte.t("fl.derivate"), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (filters.active) {
                        Box(
                            Modifier.size(48.dp).clip(RoundedCornerShape(Radius.chip)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable { filters = DiscoverFilters(); query = "" },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Filled.Close, S.resetFilters, modifier = Modifier.size(20.dp)) }
                    }
                    FilterChipPill(kindTitle(kind), selected = true, dropdown = false) {}
                    dimsFor(kind).forEach { dim ->
                        val n = filters.get(dim).size
                        FilterChipPill(dimTitle(dim) + if (n > 0) "  $n" else "", selected = n > 0, dropdown = true) { sheet = dim }
                    }
                }
            }
            item {
                Text(
                    S.resultCount(shown.size), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 6.dp),
                )
            }
            if (catalog == null) item { EmptyHint(S.loading) }
            else if (shown.isEmpty()) item { EmptyHint(S.noFilterResults) }
            itemsIndexed(shown, key = { _, it -> it.symbol }, contentType = { _, _ -> "asset" }) { zi, it ->
                val quote = quotes[it.symbol]
                AssetRow(
                    state = state, trenner = zi > 0,
                    symbol = it.symbol, name = it.name, subtitle = it.subtitle.ifBlank { null },
                    change = quote?.changePct, changeText = quote?.let { qq -> Fmt.pct(abs(qq.changePct)) },
                    onClick = { onOpen(it.symbol) },
                )
            }
            item { Spacer(Modifier.height(120.dp)) }
        }

        // Search field at the bottom, within thumb reach: searches within the selected filters
        FilterSuchfeld(query, { query = it }, Modifier.align(Alignment.BottomCenter))
    }

    sheet?.let { dim ->
        FilterSheet(
            dim = dim,
            items = all,
            filters = filters,
            onDismiss = { sheet = null },
            onApply = { chosen -> filters = filters.with(dim, chosen); sheet = null },
        )
    }
}

// Search field of the filter pages, at the bottom within thumb reach.
@Composable
private fun FilterSuchfeld(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp)
            .height(58.dp).clip(RoundedCornerShape(Radius.chip)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, null, modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(S.filterSearchPlaceholder, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            BasicTextField(
                value = query, onValueChange = onQuery, singleLine = true,
                textStyle = LocalTextStyle.current.merge(MaterialTheme.typography.bodyLarge).copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            IconButton(onClick = { onQuery("") }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Close, S.clear, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// Indices, commodities and currencies (0.80): swipeable pills at the top with a pill moving along as in copytrading, first „Alle“ (all),
// then per group (region, commodity group, pair type) a page with its own list. The search at the bottom applies to every page.
@Composable
private fun GruppenFilterSeite(
    state: AppState, kind: DiscoverKind, alle: List<DiscoverItem>, quotes: Map<String, Quote>, geladen: Boolean,
    dim: FilterDim, gruppen: List<String>, query: String, onQuery: (String) -> Unit, onBack: () -> Unit, onOpen: (String) -> Unit,
) {
    // Page 0 is „Alle“, after that the groups in a fixed order
    val seiten = remember(gruppen) { listOf("") + gruppen }
    var gemerkt by rememberSaveable { mutableIntStateOf(0) }
    val pager = rememberPagerState(initialPage = gemerkt.coerceIn(0, seiten.size - 1)) { seiten.size }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { gemerkt = it } }
    val scope = rememberCoroutineScope()
    val listen = remember(seiten.size) { List(seiten.size) { LazyListState() } }
    val dismiss = rememberSwipeDownDismiss(onBack)
    val q = query.trim().lowercase()
    val treffer = remember(alle, q) {
        alle.filter { q.isEmpty() || it.name.lowercase().contains(q) || it.symbol.lowercase().contains(q) || it.isin.lowercase().startsWith(q) || it.subtitle.lowercase().contains(q) }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        Column(Modifier.fillMaxSize().sheetDismiss(dismiss) { listen.getOrNull(pager.currentPage)?.canScrollBackward != true }) {
            DiscoverTitle(kindTitle(kind), null, onBack)
            MitlaufendeReiter(
                anzahl = seiten.size,
                pager = pager,
                titel = { i -> if (i == 0) S.all else optionLabel(dim, seiten[i]) },
                modifier = Modifier.padding(vertical = 12.dp),
            ) { i -> scope.launch { pager.animateScrollToPage(i) } }
            HorizontalPager(
                state = pager, beyondViewportPageCount = 1, verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth().weight(1f).mausWischen(pager),
            ) { seite ->
                val g = seiten[seite]
                val zeilen = remember(treffer, g, dim) { if (g.isEmpty()) treffer else treffer.filter { g in it.values(dim) } }
                LazyColumn(Modifier.fillMaxSize(), state = listen[seite]) {
                    item(key = "zahl") {
                        Text(
                            S.resultCount(zeilen.size), style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 6.dp),
                        )
                    }
                    if (!geladen) item(key = "laedt") { EmptyHint(S.loading) }
                    else if (zeilen.isEmpty()) item(key = "leer") { EmptyHint(S.noFilterResults) }
                    itemsIndexed(zeilen, key = { _, it -> it.symbol }, contentType = { _, _ -> "wert" }) { zi, it ->
                        val quote = quotes[it.symbol]
                        AssetRow(
                            state = state, trenner = zi > 0,
                            // On a group page the subline does not repeat the group in every row
                            symbol = it.symbol, name = it.name, subtitle = it.subtitle.ifBlank { null }.takeUnless { dim == FilterDim.GROUP && g.isNotEmpty() },
                            change = quote?.changePct, changeText = quote?.let { qq -> Fmt.pct(abs(qq.changePct)) },
                            // A pair without a price from the source shows the dash instead of an empty spot (865)
                            rightPlain = if (quote == null && geladen && kind == DiscoverKind.CURRENCIES) "–" else null,
                            onClick = { onOpen(it.symbol) },
                        )
                    }
                    item(key = "ende") { Spacer(Modifier.height(120.dp)) }
                }
            }
        }
        FilterSuchfeld(query, onQuery, Modifier.align(Alignment.BottomCenter))
    }
}

// Filter pill: selected light with dark text, otherwise dark; with an arrow if it opens a selection sheet.
@Composable
internal fun FilterChipPill(label: String, selected: Boolean, dropdown: Boolean, onClick: () -> Unit) {
    val fg = auswahlChipSchrift(selected)
    Row(
        Modifier.auswahlChip(selected, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1)
        if (dropdown) {
            Spacer(Modifier.width(10.dp))
            ChevronDown(width = 12.dp, color = fg)
        }
    }
}

// Selection sheet of a filter kind: list with checkboxes, above it the hit count, at the bottom „Anwenden“ (apply).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSheet(
    dim: FilterDim,
    items: List<DiscoverItem>,
    filters: DiscoverFilters,
    onDismiss: () -> Unit,
    onApply: (Set<String>) -> Unit,
) {
    var chosen by remember(dim) { mutableStateOf(filters.get(dim)) }
    // Offered is what exists under the other filters, alphabetically by the displayed label
    val others = filters.with(dim, emptySet())
    val base = remember(items, others) { items.filter { others.matches(it) } }
    val collator = remember(I18n.lang) { Collator.getInstance(I18n.locale) }
    val options = remember(base, dim, I18n.lang) {
        base.flatMap { it.values(dim) }.distinct().sortedWith { a, b -> collator.compare(optionLabel(dim, a), optionLabel(dim, b)) }
    }
    val count = remember(base, chosen) { base.count { chosen.isEmpty() || it.values(dim).any { v -> v in chosen } } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        // The „Anwenden“ button is below the list and covers no row (863)
        Column(Modifier.fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                item {
                    Text(dimTitle(dim), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(start = 24.dp, top = 4.dp))
                    Text(
                        S.resultCount(count), style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 24.dp, top = 6.dp, bottom = 12.dp),
                    )
                }
                items(options, key = { it }, contentType = { "option" }) { key ->
                    val on = key in chosen
                    Row(
                        Modifier.fillMaxWidth().clickable { chosen = if (on) chosen - key else chosen + key }.padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OptionIcon(dim, key)
                        Spacer(Modifier.width(18.dp))
                        Text(optionLabel(dim, key), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Box(
                            Modifier.size(24.dp).clip(RoundedCornerShape(6.dp))
                                .background(if (on) MaterialTheme.colorScheme.onSurface else Color.Transparent)
                                .border(1.6.dp, if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center,
                        ) { if (on) CheckMark(size = 14.dp, color = MaterialTheme.colorScheme.surface) }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
            Row(
                Modifier.align(Alignment.End).padding(24.dp).height(58.dp).clip(RoundedCornerShape(Radius.chip))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { onApply(chosen) }.padding(horizontal = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(S.apply, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(28.dp))
                CheckMark(size = 16.dp)
            }
        }
    }
}

// Sign in front of a filter option: icon of the industry or asset class, flag of the country, the region or the index.
@Composable
private fun OptionIcon(dim: FilterDim, key: String) {
    when (dim) {
        FilterDim.INDUSTRY, FilterDim.CLASS -> Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (dim == FilterDim.CLASS) classIcon(key) else industryIcon(key), null, tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(22.dp))
        }
        else -> {
            // Flag only for a country; regions and indices without a country get the drawn globe symbol
            val flag: String? = when (dim) {
                FilterDim.COUNTRY -> key.takeIf { flaggenCode(it) != null }
                FilterDim.INDEX -> Catalog.indexCountry(key).let { if (it.isEmpty() || flaggenCode(it) == null) null else it }
                else -> when (key) {
                    "DEUTSCHLAND" -> "DE"; "NORDAMERIKA" -> "US"; "EUROPA" -> "EU"
                    else -> null
                }
            }
            if (flag == null) Box(
                Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Public, null, tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(22.dp))
            } else
            // The flag character is larger than the circle that cuts a round flag from the middle
            LandFlaggeRund(flag, 40.dp)
        }
    }
}

// Flag character from the country code (two regional indicator letters); null without a valid code, then the drawn globe symbol is shown.
fun flagOf(iso: String): String? {
    if (iso.length != 2 || !iso.all { it in 'A'..'Z' || it in 'a'..'z' }) return null
    val a = Character.toChars(0x1F1E6 + (iso[0].uppercaseChar() - 'A'))
    val b = Character.toChars(0x1F1E6 + (iso[1].uppercaseChar() - 'A'))
    return String(a) + String(b)
}

private fun industryIcon(key: String): ImageVector = when (key) {
    "ALKOHOL_TABAK" -> Icons.Filled.LocalBar; "BANKEN" -> Icons.Filled.AccountBalance; "BAU" -> Icons.Filled.Construction
    "BERGBAU" -> Icons.Filled.Terrain; "HOLDINGS" -> Icons.Filled.Workspaces; "BIOTECH" -> Icons.Filled.Biotech
    "CHEMIE" -> Icons.Filled.Science; "COMPUTER" -> Icons.Filled.Computer; "DIENSTLEISTUNGEN" -> Icons.Filled.HomeRepairService
    "ELEKTRO" -> Icons.Filled.ElectricalServices; "HALBLEITER" -> Icons.Filled.Memory; "VERSORGER" -> Icons.Filled.Bolt
    "FAHRZEUGE" -> Icons.Filled.DirectionsCar; "LUFTFAHRT" -> Icons.Filled.Flight; "FORST" -> Icons.Filled.Park
    "GASTGEWERBE" -> Icons.Filled.Hotel; "GESUNDHEIT" -> Icons.Filled.LocalHospital; "HANDEL" -> Icons.Filled.Timeline
    "IMMOBILIEN" -> Icons.Filled.Apartment; "SOFTWARE" -> Icons.Filled.Code; "EINZELHANDEL" -> Icons.Filled.ShoppingBag
    "KONSUM" -> Icons.Filled.ShoppingCart; "MASCHINEN" -> Icons.Filled.PrecisionManufacturing; "NAHRUNG" -> Icons.Filled.Restaurant
    "PHARMA" -> Icons.Filled.Medication; "MEDIEN" -> ZeitungIcon; "ROHSTOFFE" -> Icons.Filled.Diamond
    "TELEKOM" -> Icons.Filled.Wifi; "TEXTIL" -> Icons.Filled.Checkroom; "UMWELT" -> Icons.Filled.Recycling
    "VERKEHR" -> Icons.Filled.LocalShipping; "VERSICHERUNG" -> Icons.Filled.Umbrella; "OEL_GAS" -> Icons.Filled.OilBarrel
    "SEKTORUEBERGREIFEND" -> Icons.Filled.Category; "LARGE_CAPS" -> Icons.Filled.Domain; "MID_CAPS" -> Icons.Filled.Business
    "SMALL_CAPS" -> Icons.Filled.Store; "UNTERNEHMENSANLEIHEN" -> Icons.Filled.Description; "STAATSANLEIHEN" -> Icons.Filled.AccountBalance
    "GELDMARKT" -> Icons.Filled.Euro
    else -> Icons.Filled.MoreHoriz
}

private fun classIcon(key: String): ImageVector = when (key) {
    "INDEX" -> Icons.Filled.ShowChart; "AKTIE" -> Icons.Filled.Timeline; "ROHSTOFF" -> Icons.Filled.Diamond
    "WAEHRUNG" -> Icons.Filled.Euro; "KRYPTO" -> Icons.Filled.CurrencyBitcoin
    else -> Icons.Filled.MoreHoriz
}

// Common

// Header of a discover page: arrow, large title, optionally an introduction.
@Composable
internal fun DiscoverTitle(title: String, intro: String?, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
    }
    Text(title, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(start = 20.dp, top = 4.dp))
    if (intro != null) {
        Text(
            intro, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp),
        )
    }
}

private val FINNHUB_QUELLE = QuelleLink("Finnhub", "https://finnhub.io")

// Empty list of movers: loading indicator only until the deadline, after that the reason (no network, Yahoo switched off)
@Composable
private fun MoverLeer(state: AppState, laedt: Boolean, oeffnen: (String) -> Unit) {
    val frist = rememberLadeFrist(laedt)
    if (laedt && !frist) EmptyHint(S.loading)
    else KeineKurseHinweis(state, oeffnen, S.heatmapLeer, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
}
