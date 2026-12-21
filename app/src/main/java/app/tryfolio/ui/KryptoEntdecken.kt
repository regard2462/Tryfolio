package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.engine.Stimmungsbarometer
import app.tryfolio.engine.Suchgruppen
import app.tryfolio.engine.Suchgruppen.KryptoListe
import app.tryfolio.engine.Suchgruppen.KryptoZeile
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.plattform.horizontalScrollMaus
import app.tryfolio.plattform.mausWischen
import kotlin.math.abs

const val KRYPTO_ROUTE = "discover/krypto"

// Cryptocurrencies of the search: those of the catalogue, then the maintained extra list (ticker, name).
fun kryptoWerte(d: Catalog.Data?): List<Pair<String, String>> =
    (d?.basiswerte.orEmpty().filter { it.k == "KRYPTO" }.map { it.s to it.nameDe } + Suchgruppen.KRYPTO.map { it.symbol to it.de }).distinctBy { it.first }

// Row for the lists from the price; for crypto the price source already reports the volume of the last 24 hours in the
// trading currency, here euros.
internal fun kryptoZeile(symbol: String, name: String, q: Quote?, woche: Double?): KryptoZeile =
    if (q == null || q.price <= 0) KryptoZeile(symbol, name, woche = woche)
    else KryptoZeile(
        symbol, name, kurs = q.price, tag = q.changePct.takeIf { q.prevClose > 0 }, woche = woche,
        marktwert = q.marketCap.takeIf { it.isFinite() } ?: 0.0, umsatz = q.volume.takeIf { it.isFinite() } ?: 0.0, hoch52 = q.weekHigh52,
    )

// Discover crypto: swipeable pills at the top for the lists (market value, gainers, losers, volume, distance to the
// 52-week high), each page with sentiment and Bitcoin share as header and the list, narrowable to a category. All figures come from the securities' prices
// and the sentiment barometer, which the app loads anyway.
@Composable
fun KryptoEntdeckenPage(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit = {}) {
    val catalog = rememberCatalog()
    val werte = remember(catalog) { kryptoWerte(catalog) }
    val symbole = remember(werte) { werte.map { it.first } }
    val quotes = rememberSnapshot(state, symbole)
    // The lists are pages with a swipeable pill as for commodities and currencies (0.80)
    val arten = KryptoListe.entries
    var gemerkt by rememberSaveable { mutableIntStateOf(0) }
    val pager = rememberPagerState(initialPage = gemerkt.coerceIn(0, arten.size - 1)) { arten.size }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { gemerkt = it } }
    val scope = rememberCoroutineScope()
    val listen = remember { List(arten.size) { LazyListState() } }
    var wochenweise by rememberSaveable { mutableStateOf(false) }
    var kategorie by rememberSaveable { mutableStateOf("") }

    // Weekly values only once the week is selected
    var woche by remember { mutableStateOf<Map<String, Double>?>(null) }
    LaunchedEffect(wochenweise, symbole) {
        if (wochenweise && woche == null && symbole.isNotEmpty()) woche = runCatching { ZeitraumKurse.aenderungen(state, symbole, 7) }.getOrDefault(emptyMap())
    }
    var stimmung by remember { mutableStateOf<Stimmungsbarometer.Barometer?>(null) }
    LaunchedEffect(Unit) { stimmung = runCatching { state.stimmungen().krypto }.getOrNull() }
    // Stablecoin circulating supply and capital locked in DeFi (0.78)
    var markt by remember { mutableStateOf<KryptoMarkt?>(null) }
    LaunchedEffect(Unit) { markt = kryptoMarktLaden(state) }
    // Bitcoin on-chain data via mempool.space
    var btcOnChain by remember { mutableStateOf<app.tryfolio.market.MempoolSpaceApi.BitcoinOnChain?>(null) }
    LaunchedEffect(Unit) { btcOnChain = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.tryfolio.market.MempoolSpaceApi.laden() } }

    val zeilen = remember(werte, quotes, woche) { werte.map { (s, n) -> kryptoZeile(s, n, quotes[s], woche?.get(s)) } }
    val kategorien = remember(zeilen) { Suchgruppen.KRYPTO_KATEGORIEN.filter { k -> zeilen.any { it.kategorie == k } } }
    val anteil = remember(zeilen) { Suchgruppen.bitcoinAnteil(zeilen) }

    val dismiss = rememberSwipeDownDismiss(onBack)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
        .sheetDismiss(dismiss) { listen.getOrNull(pager.currentPage)?.canScrollBackward != true }) {
        DiscoverTitle(S.crypto, null, onBack)
        MitlaufendeReiter(
            anzahl = arten.size, pager = pager, titel = { i -> S.kyListe(arten[i].name) },
            modifier = Modifier.padding(vertical = 12.dp),
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        HorizontalPager(
            state = pager, beyondViewportPageCount = 1, verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth().weight(1f).mausWischen(pager),
        ) { seite ->
        val art = arten[seite]
        val mitZeitraum = art == KryptoListe.GEWINNER || art == KryptoListe.VERLIERER
        val gezeigt = remember(zeilen, art, wochenweise, kategorie) { Suchgruppen.kryptoListe(zeilen, art, wochenweise && mitZeitraum, kategorie) }
        val laedt = quotes.isEmpty() || (mitZeitraum && wochenweise && woche == null)
        LazyColumn(Modifier.fillMaxSize(), state = listen[seite]) {
            stimmung?.let { b ->
                // A tap leads to the barometer with history in the sentiment tab
                item(key = "stimmung") {
                    val sig = LocalSignal.current
                    val farbe = when (b.stufe) {
                        Stimmungsbarometer.Stufe.EXTREME_ANGST, Stimmungsbarometer.Stufe.ANGST -> sig.down
                        Stimmungsbarometer.Stufe.NEUTRAL -> MaterialTheme.colorScheme.onSurface
                        Stimmungsbarometer.Stufe.GIER, Stimmungsbarometer.Stufe.EXTREME_GIER -> sig.up
                    }
                    Column {
                        KeyValueRow(S.sbKrypto, S.sbStufe(b.stufe.ordinal) + "\u00A0" + Fmt.num(b.wert, 0), valueColor = farbe, onClick = { oeffnen("$MAERKTE_ROUTE/stimmung") })
                        StimmungsLeiste(b.wert)
                    }
                }
            }
            anteil?.let { (prozent, anzahl) ->
                item(key = "anteil") { KeyValueRow(S.kyBitcoinAnteil, Fmt.pct(prozent, 1), hint = S.kyBitcoinAnteilHinweis(anzahl)) }
            }
            markt?.takeIf { it.vorhanden }?.let { m -> item(key = "markt") { KryptoMarktKarten(m) } }
            btcOnChain?.takeIf { it.vorhanden }?.let { b -> item(key = "btc-onchain") { BitcoinOnChainMarktKarte(b) } }
            if (mitZeitraum) item(key = "zeitraum") {
                PillenZeile {
                    FilterChipPill(S.kyTag, selected = !wochenweise, dropdown = false) { wochenweise = false }
                    FilterChipPill(S.kyWoche, selected = wochenweise, dropdown = false) { wochenweise = true }
                }
            }
            if (kategorien.size > 1) item(key = "kategorien") {
                PillenZeile {
                    kategorien.forEach { k ->
                        FilterChipPill(S.suGruppe(k), selected = k == kategorie, dropdown = false) { kategorie = if (k == kategorie) "" else k }
                    }
                }
            }
            item(key = "titel") {
                Text(
                    S.kyListeTitel(art.name, wochenweise && mitZeitraum), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 6.dp),
                )
            }
            // If only few securities are rising, the sentence below says how many of all they are
            if (!laedt && art == KryptoListe.GEWINNER && gezeigt.isNotEmpty() && kategorie.isEmpty()) {
                val mitKurs = zeilen.count { it.kategorie != "STABLECOIN" && (if (wochenweise) it.woche else it.tag) != null }
                val imPlus = gezeigt.size
                if (mitKurs > 0 && imPlus * 4 < mitKurs) item(key = "wenige") {
                    Text(
                        app.tryfolio.i18n.Runde10aTexte.t(if (wochenweise) "ky.weniger.woche" else "ky.weniger", imPlus.toString(), mitKurs.toString()),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
                    )
                }
            }
            if (laedt) item(key = "laedt") { EmptyHint(S.loading) }
            else if (gezeigt.isEmpty()) item(key = "leer") { EmptyHint(S.noFilterResults) }
            else itemsIndexed(gezeigt, key = { _, it -> it.symbol }, contentType = { _, _ -> "wert" }) { zi, z ->
                val aenderung = if (wochenweise && mitZeitraum) z.woche else z.tag
                val unterzeile = when (art) {
                    KryptoListe.MARKTWERT -> Fmt.compactMoney(z.marktwert)
                    KryptoListe.UMSATZ -> Fmt.compactMoney(z.umsatz)
                    else -> z.kategorie.takeIf { it.isNotEmpty() }?.let { S.suGruppe(it) }
                }
                val hoch = z.unterHoch
                if (art == KryptoListe.HOCH && hoch != null) AssetRow(
                    state = state, symbol = z.symbol, name = z.name, subtitle = unterzeile,
                    rightPlain = Fmt.pct(hoch, 1), rightCaption = S.kyUnterHoch, onClick = { onOpen(z.symbol) }, trenner = zi > 0,
                ) else AssetRow(
                    state = state, symbol = z.symbol, name = z.name, subtitle = unterzeile,
                    change = aenderung, changeText = aenderung?.let { Fmt.pct(abs(it)) }, onClick = { onOpen(z.symbol) }, trenner = zi > 0,
                )
            }
            item(key = "quellen") {
                QuellenAnhang(listOfNotNull(
                    stimmung?.let { QuelleLink("alternative.me", Stimmungsbarometer.KRYPTO_SEITE) },
                    LLAMA_QUELLE.takeIf { markt?.vorhanden == true },
                    MEMPOOL_QUELLE.takeIf { btcOnChain?.vorhanden == true },
                ))
            }
            item(key = "ende") { Spacer(Modifier.height(48.dp)) }
        }
        }
    }
}

// Horizontally scrolling row with selection pills, as on the filter page.
@Composable
private fun PillenZeile(inhalt: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { inhalt() }
}

// Scale from 0 (fear) to 100 (greed) in five steps as for the markets' sentiment barometer, the dot shows the value.
@Composable
private fun StimmungsLeiste(wert: Double) {
    val sig = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val punkt = MaterialTheme.colorScheme.onSurface
    val farben = listOf(sig.down, sig.down.copy(alpha = 0.55f), grau.copy(alpha = 0.6f), sig.up.copy(alpha = 0.55f), sig.up)
    val grenzen = listOf(0.0, 25.0, 45.0, 55.0, 75.0, 100.0)
    Column {
    Canvas(Modifier.fillMaxWidth().height(14.dp).padding(horizontal = 20.dp)) {
        val h = 6.dp.toPx()
        val oben = (size.height - h) / 2f
        val luecke = 2.dp.toPx()
        for (i in 0 until 5) {
            val x0 = size.width * (grenzen[i] / 100.0).toFloat()
            val x1 = size.width * (grenzen[i + 1] / 100.0).toFloat()
            drawRoundRect(farben[i], Offset(x0 + if (i == 0) 0f else luecke / 2, oben), Size(x1 - x0 - (if (i == 0 || i == 4) luecke / 2 else luecke), h), CornerRadius(h / 2))
        }
        drawCircle(punkt, 5.dp.toPx(), Offset(size.width * (wert.coerceIn(0.0, 100.0) / 100.0).toFloat(), size.height / 2f))
    }
    // The ends of the scale carry their names
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(app.tryfolio.i18n.Runde10aTexte.t("ky.angst"), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
        Text(app.tryfolio.i18n.Runde10aTexte.t("ky.gier"), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
    }
    }
}
