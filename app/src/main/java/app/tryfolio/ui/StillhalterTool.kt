package app.tryfolio.ui

import kotlin.math.abs
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.engine.IvHistorie
import app.tryfolio.engine.OptionsVola
import app.tryfolio.engine.Optionsanalyse
import app.tryfolio.engine.Optionszeile
import app.tryfolio.engine.StillhalterListe
import app.tryfolio.i18n.S
import app.tryfolio.market.Symbols
import app.tryfolio.rememberWidgetOptionWriters
import kotlinx.coroutines.delay

// Cache of option chains for the list: identical chains are reused for 15 minutes.
internal object StillhalterKetten {
    val karte = HashMap<String, Pair<Long, Pair<Double, List<Optionsanalyse.Kontrakt>>>>()
    const val FRIST_MS = 15 * 60_000L
}

// Best covered call and cash-secured put per security from portfolio and watchlist (0.76), selectable by distance and term.
// The chains are fetched one after another with a pause.
@Composable
internal fun OptionWriterTool(state: AppState, onOpen: (String) -> Unit) {
    val konto by state.account.collectAsState()
    val quotes by state.quotes.collectAsState()
    val symbole = remember(konto.positions, konto.watchlist) {
        (konto.positions.filter { !it.isDerivative }.map { it.symbol } + konto.watchlist).distinct()
            .filter { Symbols.typeOf(it).let { t -> t == AssetType.STOCK || t == AssetType.ETF } }.take(40)
    }
    var abstand by rememberSaveable { mutableStateOf(1) }
    var laufzeit by rememberSaveable { mutableStateOf(0) }
    var ketten by remember { mutableStateOf<Map<String, Pair<Double, List<Optionsanalyse.Kontrakt>>>>(emptyMap()) }
    var zahlen by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var fertig by remember { mutableStateOf(0) }
    LaunchedEffect(symbole, laufzeit) {
        fertig = 0
        val jetztS = System.currentTimeMillis() / 1000
        zahlen = runCatching { state.metricsFor(symbole, listOf("earningsTimestamp", "earningsTimestampStart")) }.getOrDefault(emptyMap())
            .mapNotNull { (s, k) -> listOfNotNull(k["earningsTimestamp"], k["earningsTimestampStart"]).map { it.toLong() }.filter { it > jetztS }.minOrNull()?.let { s to it } }.toMap()
        for (s in symbole) {
            val jetzt = System.currentTimeMillis()
            val cache = StillhalterKetten.karte[s]?.takeIf { jetzt - it.first < StillhalterKetten.FRIST_MS }?.second
            val kette = cache ?: run {
                delay(400)
                runCatching { state.market.optionChain(s) }.getOrNull()?.also { StillhalterKetten.karte[s] = System.currentTimeMillis() to it }
            }
            if (kette != null) {
                // If the chain does not reach the chosen term, load the matching date and remember it too
                val termine = runCatching { state.market.optionExpiries(s) }.getOrNull().orEmpty()
                val fehlt = StillhalterListe.missingExpiry(termine, kette.second.mapTo(HashSet()) { it.verfall }, StillhalterListe.LAUFZEITEN[laufzeit], jetztS)
                val dazu = fehlt?.let { t -> runCatching { state.market.optionsAtExpiry(s, t) }.getOrNull() }.orEmpty()
                val voll = if (dazu.isEmpty()) kette else (kette.first to (kette.second + dazu)).also { v ->
                    StillhalterKetten.karte[s] = (StillhalterKetten.karte[s]?.first ?: System.currentTimeMillis()) to v
                }
                ketten = ketten + (s to voll)
                val iv30 = OptionsVola.iv30(OptionsVola.structureData(kette.first, kette.second, jetztS).map { it.second })
                if (iv30 != null) {
                    val alt = state.market.ivHistory(s)
                    val neu = IvHistorie.rememberIt(alt, (jetztS / 86_400L).toInt(), iv30)
                    if (neu != alt) state.market.saveIvHistory(s, neu)
                }
            }
            fertig++
        }
    }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val tage = StillhalterListe.LAUFZEITEN
    val abstaende = StillhalterListe.ABSTAENDE
    BulletText(S.ozErklaerung, Modifier.padding(horizontal = 20.dp).padding(top = 8.dp))
    Text(S.ozAbstandKurs, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(start = 20.dp, top = 12.dp))
    SegmentRow(abstaende.map { Fmt.pct(it.toDouble(), 0) }, abstand) { abstand = it }
    Text(S.slLaufzeit, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(start = 20.dp, top = 6.dp))
    SegmentRow(tage.map { S.opDays(it) }, laufzeit) { laufzeit = it }

    val zeilen = remember(symbole, ketten, zahlen, abstand, laufzeit) {
        val jetztS = System.currentTimeMillis() / 1000
        symbole.mapNotNull { s ->
            val k = ketten[s] ?: return@mapNotNull null
            val e = StillhalterListe.pickFrom(k.first, k.second, abstaende[abstand], tage[laufzeit], jetztS, zahlen[s], state.riskFree)
            if (e.call == null && e.put == null) null else Triple(s, k.first, e)
        }
    }
    if (fertig < symbole.size) {
        Text(S.slLaedt + " " + S.slProgress(fertig, symbole.size), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    } else if (zeilen.isEmpty()) {
        Text(S.slLeer, style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
    }
    fun priceFor(v: Double) = Fmt.price(v, "$")
    // Name from catalog, position or price; the ticker only if none is known
    fun name(s: String) = Optionszeile.name(s, Symbols.find(s)?.name, konto.positions.firstOrNull { it.symbol == s && !it.isDerivative }?.name, quotes[s]?.name)
    // The widget shows the state last computed here: the best securities by return, once all chains are there
    LaunchedEffect(fertig, abstand, laufzeit) {
        if (symbole.isEmpty() || fertig < symbole.size) return@LaunchedEffect
        val werte = zeilen.flatMap { (s, _, e) ->
            listOfNotNull(e.call, e.put).map { v ->
                app.tryfolio.data.WidgetKartenBau.Stillhalt(
                    abbreviatedName(s, name(s)), s, v.call, v.strike, v.praemie, v.verfall * 1000, v.renditeJahr,
                )
            }
        }
        runCatching { state.rememberWidgetOptionWriters(werte) }
    }
    zeilen.forEach { (s, kurs, e) ->
        Column(Modifier.fillMaxWidth().clickable { onOpen(s) }.padding(top = 18.dp)) {
            OptionsHeader(name(s), priceFor(kurs))
            listOfNotNull(e.call, e.put).forEach { v ->
                ContractTitle(v.call, priceFor(v.strike), v.verfall * 1000, Modifier.padding(top = 10.dp))
                if (v.zahlenVorVerfall == true) {
                    Text(S.slNumbers(Fmt.dayMonthNumWithYear((zahlen[s] ?: 0L) * 1000)), style = MaterialTheme.typography.labelSmall,
                        color = LocalSignal.current.warn, modifier = Modifier.padding(horizontal = 20.dp))
                }
                ValuePairs(
                    listOf(
                        // The actual distance of the strike: if the chosen one does not exist, the next matching one is shown
                        WertPaar(S.ozAbstandKurs, Fmt.pct(abs(v.strike / kurs - 1) * 100, 1)),
                        WertPaar(S.slPraemie, Fmt.priceWithDecimals(v.praemie, "$", Optionszeile.premiumDecimals(v.praemie))),
                        WertPaar(S.ozErtragJahr, Fmt.pct(v.renditeJahr * 100, 1)),
                        WertPaar(S.slAusserhalb, v.ausserhalb?.let { Fmt.pct(it * 100, 0) } ?: "–"),
                        WertPaar(S.slSpread, v.spread?.let { Fmt.pct(it * 100, 1) } ?: "–", warnung = Optionszeile.isSpreadHigh(v.spread)),
                    ),
                    Modifier.padding(top = 4.dp),
                )
            }
        }
    }
    ToolNote(S.opStand)
}
