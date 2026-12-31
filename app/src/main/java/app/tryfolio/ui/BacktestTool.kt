package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.Kaufkraft
import app.tryfolio.engine.PortfolioBacktest
import app.tryfolio.engine.StrategieLabor
import app.tryfolio.engine.Testdepot
import app.tryfolio.engine.Trading
import app.tryfolio.engine.Vierer
import app.tryfolio.i18n.BacktestTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.i18n.Runde8cTexte
import app.tryfolio.engine.Runde8cLogik
import app.tryfolio.engine.Runde14z
import app.tryfolio.i18n.S
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Strategien
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.horizontalMouseScroll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// Tool „Portfolio-Backtest“ (0.78): up to three mixes of securities with weights, computed on
// daily closing prices in euros with rebalancing rule, starting amount, savings rate and costs (engine/PortfolioBacktest.kt), against
// a benchmark index. At the top the result, below it mixes and rules. Price series as in the strategy test: the whole
// price history in euros at today's rate, otherwise the last ten years, dividends reinvested.

internal fun btText(key: String, vararg w: String): String = BacktestTexte.text(I18n.lang == Lang.DE, key, w.toList())

internal data class BtPosten(val symbol: String, val name: String, val prozent: Double)

// vorlage: identifier of the template (portfolio or model portfolio) as long as the mix matches it; otherwise empty.
internal data class BtMischung(val vorlage: String, val posten: List<BtPosten>)

internal class BtReihe(val kurse: List<Pair<Long, Double>>, val mitDividenden: Boolean)

// Inputs and loaded price series stay until the program ends, even if the sheet is closed.
internal object BacktestZustand {
    const val MAX_MISCHUNGEN = 3

    // At most this many securities come from the portfolio, the largest first (each security needs a price fetch).
    const val MAX_DEPOTWERTE = 20
    const val DEPOT = "depot"
    val BAENDER = listOf(2, 5, 10, 15)

    val mischungen = mutableStateListOf<BtMischung>()
    var vorbelegt = false
    var gewaehlt by mutableIntStateOf(0)
    var takt by mutableStateOf(PortfolioBacktest.Takt.JAEHRLICH)
    var bandAn by mutableStateOf(false)
    var band by mutableIntStateOf(5)
    var start by mutableStateOf("10000")
    var sparrate by mutableStateOf("0")
    var real by mutableStateOf(false)
    var massstab by mutableStateOf(Portfolioverlauf.MASSSTAEBE.first().id)
    // 0 = whole common period
    var jahre by mutableIntStateOf(0)
    val offen = mutableStateMapOf<String, Boolean>()
    val reihen = HashMap<String, BtReihe>()
}

// Mix from the portfolio: value per underlying as weight in percent, without derivatives.
internal fun btPortfolioMix(positionen: List<ValuedPosition>): BtMischung? {
    val werte = Testdepot.entriesFromPortfolio(positionen).take(BacktestZustand.MAX_DEPOTWERTE)
    val summe = werte.sumOf { it.betrag }
    if (werte.isEmpty() || summe <= 0) return null
    return BtMischung(BacktestZustand.DEPOT, werte.map { BtPosten(it.symbol, it.name, (it.betrag / summe * 1000).roundToInt() / 10.0) })
}

internal fun btModelMix(s: Strategien.Strategie): BtMischung =
    BtMischung(s.id, s.anteile.map { (sym, w) -> BtPosten(sym, CopyRouten.catalogNameOf(sym) ?: Symbols.name(sym), (w * 1000).roundToInt() / 10.0) })

private fun btMixName(m: BtMischung, stelle: Int): String = when {
    m.vorlage == BacktestZustand.DEPOT -> Runde2Texte.t("bt.depot")
    m.vorlage.isNotEmpty() -> Strategien.findMatch(m.vorlage)?.let { if (I18n.lang == Lang.DE) it.nameDe else it.nameEn } ?: btText("mischung", (stelle + 1).toString())
    else -> btText("mischung", (stelle + 1).toString())
}

private fun btPercentText(p: Double): String = if (p % 1.0 == 0.0) p.toInt().toString() else Fmt.num(p, 1)

// Price series of a security as in the strategy test: preferably the whole price history in euros, otherwise ten years.
internal suspend fun btLoadSeries(state: AppState, symbol: String): BtReihe {
    val lang = runCatching { state.market.fullHistoryEur(symbol) }.getOrDefault(emptyList())
    if (lang.size >= 300) {
        val divs = runCatching { state.market.fullDividends(symbol) }.getOrDefault(emptyList())
        return BtReihe(StrategieLabor.totalReturnCandles(lang, divs).map { it.t to it.close }, divs.isNotEmpty())
    }
    val kurz = state.dailyCloses(symbol)
    val divs = if (kurz.isEmpty()) emptyList() else runCatching { state.market.dividendHistory(symbol) }.getOrDefault(emptyList())
    return BtReihe(StrategieLabor.totalReturnCandles(kurz, divs).map { it.t to it.close }, divs.isNotEmpty())
}

// Calculation

internal data class BtEingabe(
    val mischungen: List<BtMischung>,
    val regel: PortfolioBacktest.Regel,
    val band: Double,
    val start: Double,
    val sparrate: Double,
    val real: Boolean,
    val massstab: String,
    val jahre: Int,
    val kosten: PortfolioBacktest.Kosten,
    val zins: Double,
    val gewaehlt: Int,
)

internal class BtLauf(val ergebnis: PortfolioBacktest.Ergebnis?, val kennzahlen: PortfolioBacktest.Kennzahlen?, val fehler: String?)

internal class BtRegelZeile(val regel: PortfolioBacktest.Regel, val kennzahlen: PortfolioBacktest.Kennzahlen, val umschichtungen: Int, val kosten: Double)

internal class BtErgebnis(
    val von: Long,
    val bis: Long,
    // Length of the common period before the choice in the timeline.
    val jahreDa: Double,
    val laeufe: List<BtLauf>,
    val index: BtLauf?,
    val halte: List<PortfolioBacktest.Haltedauer>,
    val regeln: List<BtRegelZeile>,
    val begrenzer: String?,
    val alleMitDividenden: Boolean,
)

// All mixes and the index over the same period. preise and preisAb (start of the price index in ms) only for
// the real calculation. Mixes without securities or with missing prices get an error text and are not included.
internal fun btCompute(e: BtEingabe, reihen: Map<String, BtReihe>, massstabSymbol: String, preise: Kaufkraft.Index?, preisAb: Long): BtErgebnis {
    val posten = e.mischungen.map { m -> m.posten.filter { it.prozent > 0 } }
    val fehler = posten.map { p ->
        when {
            p.isEmpty() -> btText("leer")
            p.any { reihen[it.symbol] == null } -> btText("fehlt", p.filter { reihen[it.symbol] == null }.joinToString(", ") { it.name })
            else -> null
        }
    }
    val nutzbar = posten.indices.filter { fehler[it] == null }
    val symbole = (nutzbar.flatMap { i -> posten[i].map { it.symbol } } + listOfNotNull(massstabSymbol.takeIf { it in reihen })).distinct()
    val spanne = if (nutzbar.isEmpty()) null else PortfolioBacktest.periodFor(symbole.map { reihen.getValue(it).kurse })
    val real = e.real && preise != null
    val bis = spanne?.second ?: 0L
    var von = spanne?.first ?: 0L
    if (real) von = maxOf(von, preisAb)
    if (spanne == null || bis - von < 30 * PortfolioBacktest.TAG) {
        return BtErgebnis(0, 0, 0.0, fehler.map { BtLauf(null, null, it ?: btText("kurz")) }, null, emptyList(), emptyList(), null, false)
    }
    val jahrMs = 365.25 * PortfolioBacktest.TAG
    val jahreDa = (bis - von) / jahrMs
    // The security with the latest start limits the period
    val begrenzer = symbole.takeIf { it.size > 1 }?.maxByOrNull { reihen.getValue(it).kurse.first().first }
        ?.takeIf { reihen.getValue(it).kurse.first().first >= von - 3 * PortfolioBacktest.TAG }
    if (e.jahre > 0 && e.jahre <= jahreDa + 0.05) von = maxOf(von, bis - (e.jahre * jahrMs).toLong())
    val zahlungen = PortfolioBacktest.savingsContributions(von, bis, e.sparrate)

    fun runOnce(kurse: List<List<Pair<Long, Double>>>, gewichte: List<Double>, regel: PortfolioBacktest.Regel): Pair<PortfolioBacktest.Ergebnis, PortfolioBacktest.Kennzahlen>? {
        val nominal = PortfolioBacktest.calculateIt(PortfolioBacktest.Eingabe(kurse, gewichte, regel, e.start, zahlungen, e.kosten, von, bis)) ?: return null
        val kn = PortfolioBacktest.metricsFor(nominal, e.zins)
        if (!real) return nominal to kn
        val r = PortfolioBacktest.realValue(nominal) { preise!!.valueFor(it) } ?: return null
        // Sharpe and Sortino stay nominal: the interest on cash is a nominal interest rate
        return r to PortfolioBacktest.metricsFor(r, 0.0).copy(sharpe = kn.sharpe, sortino = kn.sortino)
    }

    val laeufe = posten.indices.map { i ->
        if (fehler[i] != null) return@map BtLauf(null, null, fehler[i])
        val l = runOnce(posten[i].map { reihen.getValue(it.symbol).kurse }, posten[i].map { it.prozent }, e.regel)
        if (l == null) BtLauf(null, null, btText("kurz")) else BtLauf(l.first, l.second, null)
    }
    val index = reihen[massstabSymbol]?.let { runOnce(listOf(it.kurse), listOf(1.0), PortfolioBacktest.Regel(PortfolioBacktest.Takt.NIE)) }
        ?.let { BtLauf(it.first, it.second, null) }
    val g = e.gewaehlt.coerceIn(0, (posten.size - 1).coerceAtLeast(0))
    val gewaehlt = laeufe.getOrNull(g)?.ergebnis
    val halte = gewaehlt?.let { PortfolioBacktest.holdingPeriods(it.index) }.orEmpty()
    val regeln = if (gewaehlt == null || posten[g].size < 2) emptyList() else {
        val kurse = posten[g].map { reihen.getValue(it.symbol).kurse }
        val gewichte = posten[g].map { it.prozent }
        listOf(
            PortfolioBacktest.Regel(PortfolioBacktest.Takt.NIE), PortfolioBacktest.Regel(PortfolioBacktest.Takt.JAEHRLICH),
            PortfolioBacktest.Regel(PortfolioBacktest.Takt.HALBJAEHRLICH), PortfolioBacktest.Regel(PortfolioBacktest.Takt.QUARTAL),
            PortfolioBacktest.Regel(PortfolioBacktest.Takt.MONATLICH), PortfolioBacktest.Regel(PortfolioBacktest.Takt.JAEHRLICH, e.band),
        ).mapNotNull { r -> runOnce(kurse, gewichte, r)?.let { BtRegelZeile(r, it.second, it.first.umschichtungen, it.first.kosten) } }
    }
    return BtErgebnis(
        von, bis, jahreDa, laeufe, index, halte, regeln, begrenzer?.let { s -> posten.flatten().firstOrNull { it.symbol == s }?.name ?: Symbols.name(s) },
        symbole.all { reihen.getValue(it).mitDividenden },
    )
}

// Values of a series at anzahl evenly spread points in time between von and bis (in each case the last point before).
internal fun btDateGrid(reihe: List<Pair<Long, Double>>, von: Long, bis: Long, anzahl: Int): List<Double> {
    if (reihe.isEmpty() || anzahl < 2) return emptyList()
    var j = 0
    return (0 until anzahl).map { i ->
        val t = von + (bis - von) * i / (anzahl - 1)
        while (j + 1 < reihe.size && reihe[j + 1].first <= t) j++
        reihe[j].second
    }
}

private fun rebalanceRuleName(r: PortfolioBacktest.Regel): String =
    r.band?.let { btText("band.name", (it * 100).roundToInt().toString()) } ?: btText("takt." + r.takt.name)

// "nie" as a rule reads in "hoechste Rendite: nie" like "never": there "ohne Umschichtung" is shown.
private fun bestRuleName(r: PortfolioBacktest.Regel): String =
    if (r.band == null && r.takt == PortfolioBacktest.Takt.NIE) Runde8cTexte.t("bt.regel.nie") else rebalanceRuleName(r)

private const val RASTER = 240

@Composable
internal fun BacktestTool(state: AppState, onOpen: (String) -> Unit) {
    isCatalogReady()
    val z = BacktestZustand
    val valuation = portfolioValuation(state)
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val de = I18n.lang == Lang.DE

    // Default: the own portfolio, without a portfolio the classic model portfolio
    if (!z.vorbelegt) {
        z.vorbelegt = true
        if (z.mischungen.isEmpty()) z.mischungen += btPortfolioMix(valuation.positions) ?: btModelMix(Strategien.findMatch("klassisch") ?: Strategien.alle.first())
    }
    val mischungen = z.mischungen.toList()
    val massstab = Portfolioverlauf.MASSSTAEBE.firstOrNull { it.id == z.massstab } ?: Portfolioverlauf.MASSSTAEBE.first()
    val symbole = remember(mischungen, massstab) {
        (mischungen.flatMap { m -> m.posten.filter { it.prozent > 0 }.map { it.symbol } } + massstab.symbol).distinct()
    }

    // Load price series once per security, in small groups; without a response the security stays without prices
    var stand by remember { mutableIntStateOf(0) }
    var laedt by remember { mutableStateOf(false) }
    val versucht = remember { HashSet<String>() }
    LaunchedEffect(symbole) {
        val fehlend = symbole.filter { it !in z.reihen && it !in versucht }
        if (fehlend.isEmpty()) return@LaunchedEffect
        laedt = true
        try {
            for (gruppe in fehlend.chunked(6)) {
                val geladen = coroutineScope { gruppe.map { s -> async { s to btLoadSeries(state, s) } }.awaitAll() }
                geladen.forEach { (s, r) -> if (r.kurse.size >= 2) z.reihen[s] = r else versucht += s }
                stand++
            }
        } finally { laedt = false }
    }

    // Consumer prices for the real calculation; without them there is only nominal
    val preise by produceState<Pair<Kaufkraft.Index, Long>?>(null) {
        val monate = try { state.euroConsumerPrices() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        value = monate.takeIf { it.size >= 36 }?.let { Kaufkraft.Index(it) to Portfolioverlauf.iso(it.first().m + "-01") }
    }

    val kosten = PortfolioBacktest.Kosten(settings.spreadStockBps.toDouble(), Trading.FEE)
    val eingabe = BtEingabe(
        mischungen = mischungen,
        regel = PortfolioBacktest.Regel(z.takt, if (z.bandAn) z.band / 100.0 else null),
        band = z.band / 100.0,
        // Start and savings rate are in the display currency; computation is in euros
        start = Fmt.eurosFromInput(parseAmountText(z.start)?.takeIf { it > 0 } ?: 10_000.0),
        sparrate = Fmt.eurosFromInput(parseAmountText(z.sparrate)?.takeIf { it > 0 } ?: 0.0),
        real = z.real && preise != null,
        massstab = massstab.symbol,
        jahre = z.jahre,
        kosten = kosten,
        zins = settings.interestPct / 100.0,
        gewaehlt = z.gewaehlt,
    )
    val ergebnis by produceState<BtErgebnis?>(null, eingabe, stand, preise, de) {
        val reihen = HashMap(z.reihen)
        val p = preise
        value = withContext(Dispatchers.Default) { btCompute(eingabe, reihen, massstab.symbol, p?.first, p?.second ?: 0L) }
    }

    val farben = Kategorie.farben
    val indexFarbe = grau
    // The result arrives in the background and after "Mischung entfernen" or "hinzu" is briefly still the old one, with a
    // different number of runs than mixes: as long as it does not match, it counts as not yet there (otherwise access behind the list)
    val e = ergebnis?.takeIf { Runde14z.isResultMatching(it.laeufe.size, mischungen.size) }
    val sparen = eingabe.sparrate > 0
    val g = Runde14z.validIndex(z.gewaehlt, mischungen.size)

    // Result: per mix final value and return per year, below it the index
    // The portfolio mix is a back-calculation, not a result of the portfolio: the note is at the top, visible
    if (mischungen.any { it.vorlage == BacktestZustand.DEPOT }) Text(
        Runde2Texte.t("bt.hinweis"), style = MaterialTheme.typography.bodySmall, color = grau,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp),
    )
    Spacer(Modifier.height(6.dp))
    mischungen.forEachIndexed { i, m ->
        val l = e?.laeufe?.getOrNull(i)
        BtSummaryRow(farben[i % farben.size], btMixName(m, i), l?.kennzahlen, l?.fehler ?: if (l == null && !laedt && e != null) btText("kurz") else null, laedt || e == null, eingabe.real)
    }
    e?.index?.kennzahlen?.let { BtSummaryRow(indexFarbe, S.ptBenchName(massstab.schluessel), it, null, false, eingabe.real) }

    if (e != null && e.bis > e.von) {
        val zeiten = remember(e.jahreDa) { listOf(1, 3, 5, 10, 15, 20).filter { it <= e.jahreDa - 0.2 }.map { S.toolYearsShort(it) to it } + (S.toolMax to 0) }
        ToolPeriodChoice(S.widgetZeitraum, zeiten, if (zeiten.any { it.second == z.jahre }) z.jahre else 0) { z.jahre = it }
        val linien = remember(e) {
            val zeiten = (0 until RASTER).map { e.von + (e.bis - e.von) * it / (RASTER - 1) }
            e.laeufe.mapIndexedNotNull { i, l ->
                l.ergebnis?.let { Linie(btMixName(mischungen[i], i), zeiten.zip(btDateGrid(it.verlauf, e.von, e.bis, RASTER)), farben[i % farben.size]) }
            } + listOfNotNull(
                e.index?.ergebnis?.let { Linie(S.ptBenchName(massstab.schluessel), zeiten.zip(btDateGrid(it.verlauf, e.von, e.bis, RASTER)), indexFarbe) },
            )
        }
        // Date and values on the axes; the names with final value are already in the rows above
        ComparisonChart(
            linien, format = { Fmt.parseEuroAmount(it, 0) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), hoehe = 210.dp,
            datumKopf = false, legende = false,
        )
        // The range is on the time axis; here only if a security limits the start
        if (e.begrenzer != null && z.jahre == 0) Text(
            btText("begrenzer", S.copyRange(Fmt.date(e.von), Fmt.date(e.bis)), e.begrenzer),
            style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp),
        )

        // Metrics per mix and index side by side
        val spalten = e.laeufe.mapIndexedNotNull { i, l -> l.kennzahlen?.let { Triple(farben[i % farben.size], it, l.ergebnis!!) } } +
            listOfNotNull(e.index?.let { ix -> ix.kennzahlen?.let { Triple(indexFarbe, it, ix.ergebnis!!) } })
        if (spalten.isNotEmpty()) {
            fun zeile(name: String, wert: (PortfolioBacktest.Kennzahlen, PortfolioBacktest.Ergebnis) -> String) = name to spalten.map { wert(it.second, it.third) }
            fun shareOf(v: Double?, vorzeichen: Boolean = true) = v?.let { if (vorzeichen) Fmt.signedPct(it * 100, 1) else Fmt.pct(it * 100, 1) } ?: "–"
            val realZusatz = if (eingabe.real) Runde8cTexte.t("bt.real.zusatz") else ""
            val zeilen = listOfNotNull(
                // Without the starting amount the final value cannot be read (finding 169): it stands above the final value
                if (!sparen) zeile(btText("start")) { k, _ -> Fmt.parseEuroAmount(k.eingezahlt, 0) } else null,
                zeile(btText("endwert") + realZusatz) { k, _ -> Fmt.parseEuroAmount(k.endwert, 0) },
                if (sparen) zeile(btText("eingezahlt")) { k, _ -> Fmt.parseEuroAmount(k.eingezahlt, 0) } else null,
                if (spalten.any { it.second.zeitgewichtet != null }) zeile(btText(if (sparen) "rendite.zeit" else "rendite") + realZusatz) { k, _ -> shareOf(k.zeitgewichtet) }
                else zeile(btText("rendite.gesamt") + realZusatz) { k, _ -> shareOf(k.gesamt) },
                if (sparen) zeile(btText("rendite.geld")) { k, _ -> shareOf(k.geldgewichtet) } else null,
                zeile(S.toolVolatility) { k, _ -> shareOf(k.schwankung, false) },
                zeile(S.copyMaxDrawdown) { k, _ -> shareOf(k.rueckgang?.tiefe) },
                zeile(btText("dauer")) { k, _ ->
                    k.rueckgang?.takeIf { it.tiefe < 0 }?.let { btText(if (it.bis == null) "dauer.laufend" else "dauer.tage", Fmt.num(it.tage.toDouble(), 0)) } ?: "–"
                },
                zeile(btText("sharpe")) { k, _ -> k.sharpe?.let { Fmt.num(it, 2) } ?: "–" },
                zeile(btText("sortino")) { k, _ -> k.sortino?.let { Fmt.num(it, 2) } ?: "–" },
                zeile(btText("umschichtungen")) { _, r -> Fmt.num(r.umschichtungen.toDouble(), 0) },
                zeile(btText("kosten")) { _, r -> Fmt.parseEuroAmount(r.kosten, 0) },
            )
            val spaltenNamen = e.laeufe.mapIndexedNotNull { i, l -> l.kennzahlen?.let { btMixName(mischungen[i], i) } } +
                listOfNotNull(e.index?.let { ix -> ix.kennzahlen?.let { S.ptBenchName(massstab.schluessel) } })
            BtTable(spalten.mapIndexed { i, s -> BtKopf(spaltenNamen.getOrElse(i) { "" }, s.first) }, zeilen)
        }

        // Return per holding period of the chosen mix
        val farbe = farben[g % farben.size]
        if (e.laeufe.getOrNull(g)?.ergebnis != null) {
            SectionHeader(btText("halte.titel"))
            Text(
                btText("halte.unter", btMixName(mischungen[g], g)), style = MaterialTheme.typography.bodySmall, color = grau,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            if (e.halte.isEmpty()) ToolNote(btText("halte.kurz")) else {
                BtHoldingPeriods(e.halte, farbe)
                NoteInfo(btText("halte.info", PortfolioBacktest.MIN_FENSTER.toString()))
            }
        }

        // Drawdown history, collapsed
        // Subtitle names the chosen mix and its value, not the lowest value of all lines
        val tiefster = e.laeufe.getOrNull(g)?.kennzahlen?.rueckgang?.tiefe ?: spalten.mapNotNull { it.second.rueckgang?.tiefe }.minOrNull()
        if (tiefster != null && tiefster < 0) {
            SeparatorLine()
            val auf = z.offen["rueckgang"] == true
            ExpandRow(btText("rueckgang.titel"), Runde8cTexte.t("bt.rueckgang.unter", btMixName(mischungen[g], g), Fmt.pct(-tiefster * 100, 1)), auf) { z.offen["rueckgang"] = !auf }
            if (auf) {
                val rueck = remember(e) {
                    e.laeufe.mapIndexedNotNull { i, l ->
                        l.ergebnis?.let { Runde8cLogik.gridValues(PortfolioBacktest.drawdownSeries(it.index), e.von, e.bis, RASTER).map { v -> v * 100 } to farben[i % farben.size] }
                    } + listOfNotNull(e.index?.ergebnis?.let { Runde8cLogik.gridValues(PortfolioBacktest.drawdownSeries(it.index), e.von, e.bis, RASTER).map { v -> v * 100 } to indexFarbe })
                }
                LinesChart(
                    rueck, Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(146.dp), baseline = 0.0, scrubben = false,
                    startLabel = Fmt.date(e.von), endLabel = Fmt.date(e.bis), wertText = { Fmt.num(it, 0) + " %" },
                )
                LegendBar(
                    e.laeufe.mapIndexedNotNull { i, l -> l.ergebnis?.let { LegendeEintrag(btMixName(mischungen[i], i), farben[i % farben.size], LegendeForm.LINIE) } } +
                        listOfNotNull(e.index?.ergebnis?.let { LegendeEintrag(S.ptBenchName(massstab.schluessel), indexFarbe, LegendeForm.LINIE) }),
                    Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp),
                )
            }
        }

        // Rebalancing rules side by side for the chosen mix, collapsed
        if (e.regeln.size >= 2) {
            SeparatorLine()
            val auf = z.offen["regeln"] == true
            val beste = e.regeln.maxByOrNull { it.kennzahlen.zeitgewichtet ?: it.kennzahlen.gesamt }!!
            ExpandRow(btText("regeln.titel"), btText("regeln.unter", btMixName(mischungen[g], g), bestRuleName(beste.regel)), auf) { z.offen["regeln"] = !auf }
            if (auf) {
                val kopf = listOf(btText("rendite"), S.copyMaxDrawdown, btText("umschichtungen"), btText("kosten"))
                BtTable(
                    kopf.map { k -> BtKopf(k) },
                    e.regeln.map { r ->
                        rebalanceRuleName(r.regel) to listOf(
                            Fmt.signedPct((r.kennzahlen.zeitgewichtet ?: r.kennzahlen.gesamt) * 100, 1), r.kennzahlen.rueckgang?.let { Fmt.signedPct(it.tiefe * 100, 1) } ?: "–",
                            Fmt.num(r.umschichtungen.toDouble(), 0), Fmt.parseEuroAmount(r.kosten, 0),
                        )
                    },
                )
            }
        }
        // Chosen mix on credit with margin call (ui/BacktestMargin.kt)
        if (e.laeufe.getOrNull(g)?.ergebnis != null) BtMarginSection(state, e, mischungen[g], eingabe.regel, z.reihen, eingabe.start, farben[g % farben.size])
        SeparatorLine()
    }

    // Mixes
    SectionHeader(btText("mischungen"))
    Row(
        Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        mischungen.forEachIndexed { i, m -> Chip(btMixName(m, i), active = i == g, accent = farben[i % farben.size]) { z.gewaehlt = i } }
        if (mischungen.size < BacktestZustand.MAX_MISCHUNGEN) {
            Chip(btText("hinzu"), active = false) {
                // A new mix starts with the next model portfolio that is not yet chosen
                val frei = Strategien.alle.firstOrNull { s -> mischungen.none { it.vorlage == s.id } } ?: Strategien.alle.first()
                z.mischungen += btModelMix(frei)
                z.gewaehlt = z.mischungen.lastIndex
            }
        }
    }
    mischungen.getOrNull(g)?.let { m ->
        BtMixEditor(state, m, g, valuation.positions) { neu -> if (g < z.mischungen.size) z.mischungen[g] = neu }
        if (mischungen.size > 1) ActionLineWide(btText("entfernen"), danger = true) {
            if (g < z.mischungen.size) z.mischungen.removeAt(g)
            z.gewaehlt = Runde14z.indexAfterRemoval(z.mischungen.size)
        }
    }

    // Rules
    SectionHeader(btText("regeln"))
    val taktWahl = PortfolioBacktest.Takt.entries.map { btText("takt." + it.name) to it.name } + (btText("takt.band") to "BAND")
    ToolChoice(btText("umschichtung"), taktWahl, if (z.bandAn) "BAND" else z.takt.name) { wahl ->
        if (wahl == "BAND") z.bandAn = true else { z.bandAn = false; z.takt = PortfolioBacktest.Takt.valueOf(wahl) }
    }
    if (z.bandAn) ToolChoice(btText("band.wahl"), BacktestZustand.BAENDER.map { btText("band.punkte", it.toString()) to it }, z.band) { z.band = it }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BtAmountField(btText("start"), z.start, Modifier.weight(1f)) { z.start = it }
        BtAmountField(btText("sparrate"), z.sparrate, Modifier.weight(1f)) { z.sparrate = it }
    }
    ToolChoice(btText("vergleich"), Portfolioverlauf.MASSSTAEBE.map { S.ptBenchName(it.schluessel) to it.id }, massstab.id) { z.massstab = it }
    if (preise != null) ToolChoice(btText("kaufkraft"), listOf(btText("nominal") to false, btText("real") to true), z.real) { z.real = it }

    NoteInfo(
        listOfNotNull(
            btText("hinweis", Fmt.pct(kosten.spreadBps / 200.0, 2), Fmt.parseEuroAmount(kosten.gebuehr, 0)),
            e?.takeIf { it.bis > it.von }?.let { btText(if (it.alleMitDividenden) "dividenden.ja" else "dividenden.teils") },
            if (z.bandAn) btText("band.hinweis") else null,
            if (eingabe.real) btText("real.hinweis") else null,
        ).joinToString(" "),
        kurz = infoNoteText("hist"),
    )
    if (eingabe.real) SourcesAppendix(listOf(QuelleLink(S.ecbAbbrev, Vierer.EZB_SEITE)))
}

@Composable
internal fun BtDot(farbe: Color, groesse: Dp = 10.dp) {
    Box(Modifier.size(groesse).clip(CircleShape).background(farbe))
}

// Core row of a mix: colour dot and name on the left (wraps), on the right final value and below it the return per year.
@Composable
private fun BtSummaryRow(farbe: Color, name: String, k: PortfolioBacktest.Kennzahlen?, fehler: String?, laedt: Boolean, real: Boolean = false) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        BtDot(farbe)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            if (k == null) Text(fehler ?: if (laedt) S.toolLoading else "", style = MaterialTheme.typography.bodySmall, color = grau)
        }
        if (k != null) {
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.parseEuroAmount(k.endwert, 0), style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false)
                val rendite = k.zeitgewichtet
                Text(
                    (if (rendite != null) btText("pa", Fmt.signedPct(rendite * 100, 1)) else btText("gesamt.kurz", Fmt.signedPct(k.gesamt * 100, 1))) +
                        (if (real) Runde8cTexte.t("bt.real.zusatz") else ""),
                    style = MaterialTheme.typography.bodySmall, color = signal.forChange(rendite ?: k.gesamt), maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

// Column header of a table: name (wraps at word boundaries) with optional colour dot before it.
internal class BtKopf(val text: String, val farbe: Color? = null)

// Table with label on the left and value columns on the right. The column width follows the widest value and the longest
// word of the header; if the width is not enough, only the values swipe (all rows together), the labels stay
// in place. Values stay on one line, labels and headers wrap at word boundaries.
@Composable
internal fun BtTable(kopf: List<BtKopf>, zeilen: List<Pair<String, List<String>>>, spalte: Dp = 0.dp) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    val wertStil = MaterialTheme.typography.bodyMedium
    val kopfStil = MaterialTheme.typography.labelSmall
    val schluessel = zeilen.map { it.second }
    val namen = zeilen.map { it.first }
    val koepfe = kopf.map { it.text }
    val punkte = kopf.map { it.farbe != null }
    val (breiten0, linksMin) = remember(schluessel, namen, koepfe, punkte, wertStil, kopfStil, dichte, spalte) {
        fun dp(px: Int) = with(dichte) { px.toDp() }
        fun singleOf(t: String, st: androidx.compose.ui.text.TextStyle) = messer.measure(t, st, maxLines = 1, softWrap = false).size.width
        val b = List(kopf.size) { i ->
            val wert = schluessel.maxOfOrNull { w -> w.getOrNull(i)?.let { singleOf(it, wertStil) } ?: 0 } ?: 0
            val wort = koepfe[i].split(' ').maxOfOrNull { singleOf(it, kopfStil) } ?: 0
            maxOf(dp(maxOf(wert, wort)) + (if (punkte[i]) 14.dp else 0.dp), spalte) + 10.dp
        }
        val wortL = namen.maxOfOrNull { n -> n.split(' ').maxOfOrNull { singleOf(it, wertStil) } ?: 0 } ?: 0
        b to dp(wortL) + 12.dp
    }
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val verfuegbar = maxWidth - 40.dp
        val summe0 = breiten0.fold(0.dp) { a, c -> a + c }
        // If all columns fit next to the label, there is nothing to swipe and no hint
        val alle = summe0 + linksMin + 2.dp <= verfuegbar
        // Otherwise all columns get the same width, and a whole number of them is visible: never half a column (1304, 1305)
        val einheit = breiten0.maxOrNull() ?: 0.dp
        val breiten = if (alle) breiten0 else List(breiten0.size) { einheit }
        val anzahl = if (alle || einheit.value <= 0f) breiten.size else ((verfuegbar - linksMin) / einheit).toInt().coerceIn(1, maxOf(1, breiten.size - 1))
        val sichtbar = if (alle) summe0 else einheit * anzahl
        // Label: as much room as remains, at least the longest word, at most 200 dp
        val links = (verfuegbar - sichtbar - (if (alle) 2.dp else 0.dp)).coerceAtMost(200.dp).coerceAtLeast(linksMin)
        // After swiping the table snaps to a column boundary: no number stays half cut off
        val grenzenPx = remember(breiten, dichte) {
            var x = 0f
            listOf(0f) + breiten.map { b -> x += with(dichte) { b.toPx() }; x }
        }
        LaunchedEffect(scroll.isScrollInProgress, grenzenPx) {
            if (!scroll.isScrollInProgress && scroll.maxValue > 0) {
                val ziel = (grenzenPx.map { it.coerceAtMost(scroll.maxValue.toFloat()) } + scroll.maxValue.toFloat()).minByOrNull { kotlin.math.abs(it - scroll.value) }
                if (ziel != null && kotlin.math.abs(ziel - scroll.value) > 1f) scroll.animateScrollTo(ziel.toInt())
            }
        }
        Column(Modifier.padding(horizontal = 20.dp).padding(top = 8.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Spacer(Modifier.width(links))
                Row(Modifier.width(sichtbar).horizontalMouseScroll(scroll)) {
                    kopf.forEachIndexed { i, k ->
                        Row(Modifier.width(breiten[i]).padding(start = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.Top) {
                            if (k.farbe != null) { Box(Modifier.padding(top = 3.dp, end = 4.dp).size(8.dp).clip(CircleShape).background(k.farbe)) }
                            Text(k.text, style = kopfStil, color = grau, textAlign = TextAlign.End)
                        }
                    }
                }
            }
            zeilen.forEach { (name, werte) ->
                Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, style = wertStil, color = grau, modifier = Modifier.width(links).padding(end = 12.dp))
                    Row(Modifier.width(sichtbar).horizontalMouseScroll(scroll)) {
                        werte.forEachIndexed { i, w ->
                            // Numbers with sign: plus green, minus red
                            val farbe = if (w.startsWith("+")) signal.up else if (w.startsWith("−") || w.startsWith("-")) signal.down else MaterialTheme.colorScheme.onSurface
                            Text(w, style = wertStil, color = farbe, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.width(breiten.getOrElse(i) { 80.dp }).padding(start = 8.dp))
                        }
                    }
                }
            }
            // If the width is not enough, it says there that further columns are on the right (1304)
            if (!alle && scroll.canScrollForward) Text(app.tryfolio.i18n.Runde10cTexte.t("bt.wischen"), style = kopfStil, color = grau, modifier = Modifier.fillMaxWidth().padding(top = 2.dp), textAlign = TextAlign.End)
        }
    }
}

// Box plot per holding period on a common scale: line from the worst to the best result, box from the lower to the
// upper quartile, tick at the median, vertical line at zero. On the right the median, below it range and share of losses.
@Composable
private fun BtHoldingPeriods(halte: List<PortfolioBacktest.Haltedauer>, farbe: Color) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val stark = MaterialTheme.colorScheme.onSurface
    val lo = minOf(0.0, halte.minOf { it.min })
    val hi = maxOf(0.0, halte.maxOf { it.max }).let { if (it - lo < 1e-9) lo + 0.01 else it }
    halte.forEach { h ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(S.toolYearsShort(h.jahre), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false, modifier = Modifier.width(40.dp))
                Canvas(Modifier.weight(1f).height(26.dp)) {
                    fun x(v: Double) = (size.width * ((v - lo) / (hi - lo))).toFloat()
                    val mitte = size.height / 2
                    val null0 = x(0.0)
                    drawLine(grau.copy(alpha = 0.5f), Offset(null0, 0f), Offset(null0, size.height), strokeWidth = 1.dp.toPx())
                    drawLine(grau, Offset(x(h.min), mitte), Offset(x(h.max), mitte), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                    val kasten = size.height * 0.7f
                    drawRoundRect(
                        farbe, Offset(x(h.q1), mitte - kasten / 2), Size((x(h.q3) - x(h.q1)).coerceAtLeast(2.dp.toPx()), kasten),
                        CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    )
                    drawLine(stark, Offset(x(h.median), mitte - kasten / 2), Offset(x(h.median), mitte + kasten / 2), strokeWidth = 2.dp.toPx())
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    btText("halte.median", Fmt.signedPct(h.median * 100, 1)), style = MaterialTheme.typography.bodyMedium,
                    color = signal.forChange(h.median), maxLines = 1, softWrap = false,
                )
            }
            Text(
                btText(
                    "halte.zeile", Fmt.signedPct(h.min * 100, 1), Fmt.signedPct(h.max * 100, 1), Fmt.pct(h.verlust * 100, 0),
                    Fmt.num(h.fenster.toDouble(), 0),
                ),
                style = MaterialTheme.typography.bodySmall, color = if (h.verlust > 0) signal.down else grau, modifier = Modifier.padding(start = 40.dp),
            )
        }
    }
    RangeLegend(Modifier.padding(horizontal = 20.dp).padding(top = 8.dp))
}

@Composable
private fun BtAmountField(label: String, text: String, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = text, onValueChange = { t -> onChange(t.filter { it.isDigit() }.take(9)) },
        label = { Text(label) }, singleLine = true, suffix = { Text(Fmt.eingabeSymbol) },
        visualTransformation = remember { TausenderTransformation(thousandsSeparator()) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(Radius.field), modifier = modifier,
    )
}

// Edit a mix: templates (portfolio, model portfolios), securities with weight in percent, search for adding.
@Composable
private fun BtMixEditor(state: AppState, m: BtMischung, stelle: Int, eigenes: List<ValuedPosition>, onChange: (BtMischung) -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val de = I18n.lang == Lang.DE
    val depot = remember(eigenes) { btPortfolioMix(eigenes) }
    val vorlagen = listOfNotNull(depot?.let { S.ptYourDepot to BacktestZustand.DEPOT }) + Strategien.alle.map { (if (de) it.nameDe else it.nameEn) to it.id }
    // Counts up with every chosen template, so that the weight fields show its values
    var fassung by remember(stelle) { mutableIntStateOf(0) }
    ToolChoice(btText("vorlage"), vorlagen, m.vorlage) { id ->
        fassung++
        onChange(if (id == BacktestZustand.DEPOT) depot ?: m else Strategien.findMatch(id)?.let(::btModelMix) ?: m)
    }
    if (m.vorlage == BacktestZustand.DEPOT) DerivativesOmitted(portfolioValuation(state).positions)
    Spacer(Modifier.height(6.dp))
    m.posten.forEach { p ->
        // The field keeps the typed text; a new template sets it anew
        var text by remember(stelle, fassung, p.symbol) { mutableStateOf(btPercentText(p.prozent)) }
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(p.name, style = MaterialTheme.typography.bodyMedium)
                Text(p.symbol, style = MaterialTheme.typography.bodySmall, color = grau)
            }
            val beschreibung = btText("gewicht")
            OutlinedTextField(
                value = text,
                onValueChange = { neu ->
                    text = neu.filter { it.isDigit() || it == ',' || it == '.' }.take(6)
                    val wert = if (text.isBlank()) 0.0 else parseAmountText(text)?.takeIf { it in 0.0..100.0 }
                    // A changed template is its own mix
                    if (wert != null) onChange(BtMischung("", m.posten.map { if (it.symbol == p.symbol) it.copy(prozent = wert) else it }))
                },
                singleLine = true, suffix = { Text("%") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(Radius.field), modifier = Modifier.width(116.dp).semantics { contentDescription = beschreibung },
            )
            val entfernen = btText("posten.entfernen")
            Text(
                "×", style = MaterialTheme.typography.titleLarge, color = grau,
                modifier = Modifier.textClick(14.dp) { onChange(BtMischung("", m.posten.filter { it.symbol != p.symbol })) }
                    .padding(horizontal = 14.dp, vertical = 8.dp).semantics { contentDescription = entfernen },
            )
        }
    }
    val summe = m.posten.sumOf { it.prozent }
    if (m.posten.isNotEmpty() && kotlin.math.abs(summe - 100.0) > 0.05) KeyValueRow(btText("summe"), Fmt.pct(summe, 1), hint = btText("summe.hinweis"))

    // Search: hits from the catalogue immediately, further ones after a short wait
    var suche by remember(stelle) { mutableStateOf("") }
    var treffer by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var coin by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(suche) {
        val q = suche.trim()
        val lokal = if (q.length >= 2) Symbols.search(q).map { it.symbol to it.name.ifBlank { it.symbol } } else emptyList()
        treffer = lokal.take(8)
        if (q.length < 2) return@LaunchedEffect
        try {
            delay(350)
            val bekannt = lokal.map { it.first }.toSet()
            val ferne = state.market.search(q).filter { (it.type == "EQUITY" || it.type == "ETF" || it.type == "CRYPTOCURRENCY") && it.symbol !in bekannt }
            coin = app.tryfolio.market.SecRueckfall.coinSymbols(ferne)
            val fern = ferne.map { it.symbol to it.name.ifBlank { it.symbol } }
            treffer = (lokal + fern).distinctBy { it.first }.take(10)
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }
    OutlinedTextField(
        value = suche, onValueChange = { suche = it.take(40) }, singleLine = true, placeholder = { Text(btText("suche")) },
        shape = RoundedCornerShape(Radius.field), modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    )
    if (suche.trim().length >= 2) {
        treffer.filter { (s, _) -> m.posten.none { it.symbol == s } }.forEach { (symbol, name) ->
            Column(
                Modifier.fillMaxWidth().clickable {
                    // The new security gets the rest up to 100 %, at least 10 %
                    val rest = (100.0 - m.posten.sumOf { it.prozent }).takeIf { it >= 1.0 } ?: 10.0
                    onChange(BtMischung("", m.posten + BtPosten(symbol, name, rest)))
                    suche = ""
                }.padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Text(name, style = MaterialTheme.typography.bodyMedium)
                Text(symbol, style = MaterialTheme.typography.bodySmall, color = grau)
            }
        }
        if (app.tryfolio.market.SecRueckfall.showsCoinGecko(treffer.map { it.first }, coin)) CoinGeckoAttribution()
    }
}
