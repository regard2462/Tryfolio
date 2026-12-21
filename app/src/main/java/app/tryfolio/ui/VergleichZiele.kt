package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.engine.Analysis
import app.tryfolio.engine.StrategieLabor
import app.tryfolio.engine.Vergleichsrechnung
import app.tryfolio.i18n.S
import app.tryfolio.market.Kongress
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Politik
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Symbols
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Comparison targets for „Was waere, wenn“ (what if) and „Depots vergleichen“ (5.96): keys and names of the targets,
// loading the value series and the lists for selection.
object VergleichZiele {

    // Names from the search (key „a:SYMBOL“), so that chips and rows show the name even if the security is not in the catalog.
    val namen = ConcurrentHashMap<String, String>()

    // Most recently selected targets in „Was waere, wenn“, for the next security page.
    var zuletzt: List<String> = listOf("m:msci")

    // Preselection for symbol: last used without the security itself („a:symbol“ and benchmarks with the same symbol).
    fun start(symbol: String): List<String> = zuletzt.filter { k ->
        k != "a:$symbol" && Portfolioverlauf.MASSSTAEBE.none { "m:" + it.id == k && it.symbol == symbol }
    }

    fun name(state: AppState, schluessel: String): String {
        if (schluessel.startsWith("l:")) Vergleichsrechnung.labRule(schluessel.substringAfter(':'))?.let { return rebalanceRuleName(it) }
        return VerlaufLader.name(state, schluessel)
    }

    // Value series of a target; geschaefte only for politicians (number of transactions included).
    data class Daten(val reihe: List<Pair<Long, Double>>?, val geschaefte: Int? = null)

    // Loading for „Was waere, wenn“, computed like the stock itself: stocks, ETFs and benchmarks with
    // state.dailyCloses (ten years, euros at today's rate); stocks and ETFs with reinvested dividends
    // (Analysis.thesaurierend with state.market.dividendHistory, a fetch error counts as no dividends);
    // benchmarks without (accumulating ETFs, performance index). „l:“ runs on the total return candles of the
    // stock. All others via VerlaufLader.reihe, the currency stays as the stock computes in its trading
    // currency; for politicians („k:“, „n:“, „r:“) the included transactions count.
    suspend fun loadWhatIfData(state: AppState, schluessel: String, basis: List<Candle>?): Daten {
        val praefix = schluessel.substringBefore(':')
        val id = schluessel.substringAfter(':')
        return when (praefix) {
            "a" -> {
                val kurse = state.dailyCloses(id)
                if (kurse.size < 2) return Daten(null)
                val divs = runCatching { state.market.dividendHistory(id) }.getOrDefault(emptyList())
                Daten(Analysis.accumulating(kurse, divs).map { it.t to it.close })
            }
            "m" -> {
                val m = Portfolioverlauf.MASSSTAEBE.firstOrNull { it.id == id } ?: return Daten(null)
                Daten(state.dailyCloses(m.symbol).map { it.t to it.close }.takeIf { it.size >= 2 })
            }
            "l" -> {
                val regel = Vergleichsrechnung.labRule(id) ?: return Daten(null)
                val kerzen = basis ?: return Daten(null)
                Daten(Vergleichsrechnung.labSeries(kerzen, regel, StrategieLabor.Kosten(state.settingsFlow.value.spreadStockBps.toDouble())))
            }
            else -> {
                val reihe = VerlaufLader.seriesOf(state, schluessel)?.first
                val geschaefte = if (praefix == "k" || praefix == "n" || praefix == "r") VerlaufLader.tradesOf(schluessel) else null
                Daten(reihe, geschaefte)
            }
        }
    }

    // Loading for the review Top 20: whole history since listing, total return (stocks and ETFs with reinvested
    // dividends, benchmarks accumulate themselves) in US dollars like the portfolios there. Foreign currencies go via the
    // exchange rate series of the respective day ("EURUSD=X"), not via today's rate. Only stocks, ETFs and benchmarks,
    // everything else delivers no data.
    suspend fun totalDollarData(state: AppState, schluessel: String): Daten {
        val id = schluessel.substringAfter(':')
        val symbol = when (schluessel.substringBefore(':')) {
            "a" -> id
            "m" -> Portfolioverlauf.MASSSTAEBE.firstOrNull { it.id == id }?.symbol ?: return Daten(null)
            else -> return Daten(null)
        }
        val kerzen = state.market.totalReturnHistory(symbol)
        if (kerzen.size < 2) return Daten(null)
        val mit = if (schluessel.startsWith("a:")) {
            val divs = runCatching { state.market.fullDividendsNative(symbol) }.getOrDefault(emptyList())
            Analysis.accumulating(kerzen, divs)
        } else kerzen
        var reihe = mit.map { it.t to it.close }
        val waehrung = state.market.tradingCurrency(symbol) ?: return Daten(null)
        val paar = app.tryfolio.engine.FinderTop20Ansicht.usdPairFor(waehrung)
        if (paar != null) {
            val fx = state.market.totalReturnHistory(paar).map { it.t to it.close }
            reihe = app.tryfolio.engine.FinderTop20Ansicht.toUsdSeries(reihe, fx)
            if (reihe.isEmpty()) return Daten(null)
        }
        return Daten(reihe)
    }

    // Politicians to choose from: government, Senate, House of Representatives, followed ones always first. With alle=true all; otherwise
    // the followed ones plus up to 2 from the government, the 5 most active from the House and the 3 most active from the
    // Senate, without duplicates.
    fun loadPoliticianTargets(state: AppState, gefolgt: Set<String>, alle: Boolean, jetzt: Long = System.currentTimeMillis()): List<VerlaufLader.Wahl> {
        val regierung = state.regierung?.personen.orEmpty().filter { it.bestand == null }
            .map { VerlaufLader.Wahl("r:" + it.id, it.name, S.vgRegierung) }
        val senat = state.senat?.let { Politik.personsOf(it, jetzt) }.orEmpty()
            .map { VerlaufLader.Wahl("n:" + it.schluessel, it.name, S.vgSenat + "  " + S.copyFilings(it.meldungen.size)) }
        val haus = Kongress.personsOf(state.copy?.stand?.value?.meldungen.orEmpty())
            .map { VerlaufLader.Wahl("k:" + it.schluessel, it.name, S.vgHaus + "  " + S.copyFilings(it.meldungen.size)) }
        val personen = (regierung + senat + haus).distinctBy { it.schluessel }
        val vorn = personen.filter { it.schluessel in gefolgt }
        val rest = personen.filter { it.schluessel !in gefolgt }
        if (alle) return vorn + rest
        return vorn +
            rest.filter { it.schluessel.startsWith("r:") }.take(2) +
            rest.filter { it.schluessel.startsWith("k:") }.take(5) +
            rest.filter { it.schluessel.startsWith("n:") }.take(3)
    }

    // Groups without search: the candidates of the history without the group of followed members (those are
    // at the front among the politicians), after the strategies the rules of the strategy lab on the shown stock, at the
    // end the politicians.
    fun groupsOf(state: AppState, gefolgt: Set<String>, laborSymbol: String?): List<Pair<String, List<VerlaufLader.Wahl>>> {
        val gruppen = VerlaufLader.candidatesFor(state, gefolgt).filter { it.first != S.pvGroupMembers }.toMutableList()
        if (laborSymbol != null) {
            val labor = S.vgLabor to StrategieLabor.REGELN.filter { it.art != StrategieLabor.Art.HALTEN }.map {
                VerlaufLader.Wahl("l:" + Vergleichsrechnung.labRuleKey(it), rebalanceRuleName(it), S.vgLaborSubtitle(Symbols.name(laborSymbol)))
            }
            val bei = gruppen.indexOfFirst { it.first == S.copyStrategies }
            if (bei >= 0) gruppen.add(bei + 1, labor) else gruppen.add(labor)
        }
        gruppen.add(S.vgPolitiker to loadPoliticianTargets(state, gefolgt, alle = false))
        return gruppen
    }
}

// Loads the data of the targets for „Was waere, wenn“: if a key is missing in the map, it is still running; a
// lab rule waits for the stock's candles. Up to three attempts in case a price fetch fails. The
// result stays remembered per key as long as the page is open.
@Composable
fun rememberComparisonData(
    state: AppState, ziele: List<String>, basis: List<Candle>?,
    // How a target is loaded: by default as for „Was waere, wenn“, the review Top 20 loads the whole history
    lader: suspend (AppState, String, List<Candle>?) -> VergleichZiele.Daten = { s, k, b -> VergleichZiele.loadWhatIfData(s, k, b) },
): Map<String, VergleichZiele.Daten> {
    val daten = remember { mutableStateMapOf<String, VergleichZiele.Daten>() }
    val inArbeit = remember { mutableStateMapOf<String, Boolean>() }
    val scope = rememberCoroutineScope()
    // basis only as a switch, so that not every redraw compares the candle lists
    LaunchedEffect(ziele, basis != null) {
        // reload failed targets that are deselected on the next selection
        daten.keys.filter { it !in ziele && daten[it]?.reihe == null }.forEach { daten.remove(it) }
        ziele.filter { it !in daten && inArbeit[it] != true }.forEach { k ->
            if (k.startsWith("l:") && basis == null) return@forEach
            inArbeit[k] = true
            scope.launch {
                // up to three attempts in case a price fetch fails (e.g. with many simultaneous fetches)
                var r: VergleichZiele.Daten? = null
                for (versuch in 0..2) {
                    r = runCatching { lader(state, k, basis) }.getOrNull()
                    if (r?.reihe != null) break
                    delay(2_000L + versuch * 4_000L)
                }
                daten[k] = r ?: VergleichZiele.Daten(null)
                inArbeit[k] = false
            }
        }
    }
    return daten
}

// Selection sheet for both tools: without search the groups with the politicians at the end, with search stocks and
// ETFs from the catalog and from Yahoo first, then all groups searched.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComparisonTargetSheet(state: AppState, gewaehlt: List<String>, ausgeschlossen: Set<String>, max: Int, laborSymbol: String?, onDismiss: () -> Unit, nurAktien: Boolean = false, onToggle: (String) -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    // Read the state of the House of Representatives so that the list of persons follows
    val copy = state.copy
    val stand = if (copy != null) copy.stand.collectAsStateWithLifecycle().value else null
    LaunchedEffect(Unit) {
        val repo = state.copy ?: return@LaunchedEffect
        if (repo.stand.value.meldungen.isEmpty()) runCatching { repo.investorDirectory() }
    }
    var suche by remember { mutableStateOf("") }
    var treffer by remember { mutableStateOf<List<MarketApi.SearchHit>>(emptyList()) }
    LaunchedEffect(suche) {
        val q = suche.trim()
        // Do not leave hits of the previous input standing
        treffer = emptyList()
        if (q.length < 2) return@LaunchedEffect
        delay(300)
        treffer = runCatching { state.market.searchYahoo(q) }.getOrElse { e ->
            if (e is CancellationException) throw e
            emptyList()
        }
    }
    val gruppen = remember(settings.copyGefolgt, laborSymbol, stand, nurAktien) {
        val alle = VergleichZiele.groupsOf(state, state.followedPeople(settings), laborSymbol)
        // nurAktien (review Top 20): only benchmarks, there is no politician group at the end
        if (!nurAktien) alle else alle.dropLast(1).map { (t, w) -> t to w.filter { it.schluessel.startsWith("m:") } }.filter { it.second.isNotEmpty() }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        LazyColumn(Modifier.fillMaxWidth()) {
            item {
                Text(S.pvCompareTitle, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
                // The note about the upper limit only appears once it is reached
                if (gewaehlt.size >= max) Text(S.vgMax(max), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                OutlinedTextField(
                    value = suche, onValueChange = { suche = it.take(40) }, singleLine = true, placeholder = { Text(S.vgSuche) },
                    shape = RoundedCornerShape(Radius.field), modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            val q = suche.trim()
            if (q.length < 2) {
                gruppen.forEach { (titel, wahl) ->
                    // A group whose entries are all excluded (one's own portfolio in its own history) is not shown
                    val sichtbar = wahl.filter { it.schluessel !in ausgeschlossen }
                    if (sichtbar.isEmpty()) return@forEach
                    item(key = "g-$titel") { SectionHeader(titel) }
                    items(sichtbar, key = { "w-" + it.schluessel }) { w ->
                        Box(Modifier.padding(horizontal = 8.dp)) {
                            // Xetra tickers of the comparison funds mean nothing outside Germany
                            val unter = if (w.unter.endsWith(".DE") && app.tryfolio.engine.Regionen.aktuell != app.tryfolio.engine.Regionen.DE.code) "" else w.unter
                            OptionRow(w.name, unter, selected = w.schluessel in gewaehlt) { onToggle(w.schluessel) }
                        }
                    }
                }
                if (!nurAktien) item {
                    Text(S.vgPolitikerMehr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                }
            } else {
                // local hits immediately, those from Yahoo after a short wait in addition
                val aktien = (Symbols.search(q).take(8).map { VerlaufLader.Wahl("a:" + it.symbol, it.name.ifBlank { it.symbol }, it.symbol) } +
                    treffer.map { h ->
                        VerlaufLader.Wahl("a:" + h.symbol, h.name.ifBlank { h.symbol },
                            listOf(h.symbol, h.exchange).filter { it.isNotBlank() }.joinToString("  "))
                    }).distinctBy { it.schluessel }.filter { it.schluessel !in ausgeschlossen }
                val weiter = if (nurAktien) gruppen else gruppen.dropLast(1) + (S.vgPolitiker to VergleichZiele.loadPoliticianTargets(state, state.followedPeople(settings), alle = true))
                val sichtbar = (listOf(S.vgAktienEtfs to aktien) + weiter.map { (titel, wahl) ->
                    titel to wahl.filter {
                        it.schluessel !in ausgeschlossen && (it.name.contains(q, ignoreCase = true) || it.unter.contains(q, ignoreCase = true))
                    }.take(20)
                }).filter { it.second.isNotEmpty() }
                if (sichtbar.isEmpty()) {
                    item {
                        Text(S.vgKeineTreffer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                    }
                } else {
                    sichtbar.forEach { (titel, wahl) ->
                        item(key = "g-$titel") { SectionHeader(titel) }
                        items(wahl, key = { "w-" + it.schluessel }) { w ->
                            Box(Modifier.padding(horizontal = 8.dp)) {
                                OptionRow(w.name, w.unter, selected = w.schluessel in gewaehlt) {
                                    if (w.schluessel.startsWith("a:")) VergleichZiele.namen[w.schluessel] = w.name
                                    onToggle(w.schluessel)
                                }
                            }
                        }
                        if (titel == S.vgAktienEtfs && app.tryfolio.market.SecRueckfall.isFromCoinGecko(treffer.filter { "a:" + it.symbol !in ausgeschlossen })) item(key = "coingecko") { CoinGeckoAttribution() }
                    }
                }
            }
            item { Spacer(Modifier.size(24.dp)) }
        }
    }
}

// Chip of a selected target: dot in the line color, name and addition, a tap removes the target.
@Composable
fun TargetChip(farbe: Color, text: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(Radius.chip)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(farbe))
        Spacer(Modifier.width(6.dp))
        Text(text + "  ×", style = MaterialTheme.typography.labelMedium)
    }
}

// Result row of a target: colored dot, name, value. Like KeyValueRow: if both fit side by side, they are
// on one line, otherwise the value moves right-aligned below the name and only wraps if it alone
// is wider than the row.
@Composable
fun TargetRow(farbe: Color, name: String, wert: String, wertFarbe: Color? = null) {
    val stil = MaterialTheme.typography.bodyMedium
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    val abstand = with(dichte) { 12.dp.roundToPx() }
    // Dot including the spacing next to it
    val punkt = with(dichte) { 14.dp.roundToPx() }
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        val breite = constraints.maxWidth
        val (art, wertPasst) = remember(name, wert, breite, stil) {
            fun w(t: String) = messer.measure(t, stil, maxLines = 1, softWrap = false).size.width
            val breit = w(wert)
            app.tryfolio.engine.ZeilenLayout.kindFor(w(name) + punkt, breit, breite, abstand) to (breit <= breite)
        }
        val nebeneinander = art != app.tryfolio.engine.ZeilenLayout.Art.WERT_DARUNTER
        val nameText = @Composable { m: Modifier ->
            Row(m, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(farbe))
                Spacer(Modifier.width(6.dp))
                Text(name, style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val wertText = @Composable { m: Modifier ->
            Text(
                wert,
                style = stil,
                color = wertFarbe ?: MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.End,
                softWrap = !wertPasst,
                maxLines = if (wertPasst) 1 else Int.MAX_VALUE,
                modifier = m,
            )
        }
        if (nebeneinander) {
            Row(verticalAlignment = if (art == app.tryfolio.engine.ZeilenLayout.Art.NEBEN) Alignment.CenterVertically else Alignment.Top) {
                nameText(Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                wertText(Modifier)
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                nameText(Modifier)
                wertText(Modifier.fillMaxWidth().padding(top = 2.dp))
            }
        }
    }
}
