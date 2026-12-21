package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Optionsanalyse
import app.tryfolio.engine.RohstoffHandel
import app.tryfolio.engine.RohstoffWaage
import app.tryfolio.engine.RohstoffWaage.Richtung
import app.tryfolio.engine.RohstoffWaage.Treiber
import app.tryfolio.engine.Signale
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.commodityInputs
import kotlin.math.abs

// Pros and cons for commodities (0.78): drivers from measurements with fixed thresholds (engine/RohstoffWaage.kt). Key line
// with the number of points for and against, expanded the balance and per driver a row with number and date; a
// tap on a point shows the mechanism.

internal val EIA_QUELLE = QuelleLink("U.S. Energy Information Administration (EIA)", "https://www.eia.gov")

// Number with sign, without unit
private fun vz(v: Double, stellen: Int): String = (if (v > 0) "+" else if (v < 0) "−" else "±") + Fmt.num(abs(v), stellen)

private fun commodityMonthName(ms: Long): String =
    java.time.LocalDate.ofEpochDay(Math.floorDiv(ms, 86_400_000L)).let { Fmt.monthYear(java.time.YearMonth.of(it.year, it.monthValue)) }

// Statement of the point, e.g. „Realzins fällt“ (real rate falling)
private fun statementOf(p: RohstoffWaage.Punkt): String {
    val w = when (p.treiber) {
        Treiber.SAISON -> listOf(commodityMonthName(p.stand).substringBefore(' '))
        Treiber.ENSO -> listOf(if (p.vergleich > 0) "El Niño" else "La Niña")
        else -> emptyList()
    }
    return S.rawForm("p." + p.treiber.name + "." + p.richtung.ordinal, w)
}

// Measurement with date, e.g. „1,82 % · −0,31 Punkte in 3 Monaten · 10.11.2026“
private fun measurementOf(p: RohstoffWaage.Punkt): String {
    val w = when (p.treiber) {
        Treiber.REALZINS, Treiber.INFLATION -> listOf(Fmt.pct(p.wert, 2), vz(p.vergleich, 2))
        Treiber.DOLLAR -> listOf(Fmt.num(p.wert, 1), Fmt.signedPct(p.vergleich, 1))
        Treiber.POSITIONIERUNG -> listOf(Fmt.signedPct(p.wert, 0), p.vergleich.toInt().toString())
        Treiber.TREND, Treiber.BOERSENLAGER -> listOf(Fmt.signedPct(p.vergleich, 1))
        Treiber.SAISON -> listOf(Fmt.signedPct(p.wert, 1), p.vergleich.toInt().toString(), (p.zusatz ?: 0.0).toInt().toString())
        Treiber.LAGER, Treiber.TERMINKURVE -> listOf(Fmt.signedPct(p.wert, 1))
        Treiber.ENSO -> listOf(vz(p.wert, 1))
        Treiber.KONJUNKTUR -> listOf(Fmt.pct(p.wert, 0))
        Treiber.OPEC -> listOf(Fmt.num(p.wert, 1), Fmt.signedPct(p.vergleich, 1))
        Treiber.WELTLAGER -> listOf(Fmt.num(p.wert, 0), Fmt.signedPct(p.vergleich, 1))
    }
    val stand = when (p.treiber) {
        Treiber.SAISON -> null
        Treiber.KONJUNKTUR, Treiber.OPEC, Treiber.WELTLAGER -> p.stand.takeIf { it > 0 }?.let { commodityMonthName(it) }
        else -> p.stand.takeIf { it > 0 }?.let { Fmt.date(it) }
    }
    return listOfNotNull(S.rawForm("m." + p.treiber.name, w), stand).joinToString(PUNKT)
}

// Loader: fetches the measurements once per page (result in the cache) and reports the model for commodityBalanceSection.
@Composable
internal fun CommodityBalanceLoader(state: AppState, symbol: String, schluessel: String, merker: SeitenMerker) {
    var eingaben by remembered<RohstoffWaage.Eingaben?>(merker, "rohwaage/eingaben") { null }
    LaunchedEffect(symbol) { if (eingaben == null) eingaben = runCatching { state.commodityInputs(symbol, schluessel) }.getOrNull() }
    val e = eingaben
    val punkte = remember(e) { e?.let { RohstoffWaage.evaluate(schluessel, it) }.orEmpty() }
    if (punkte.any { it.treiber == Treiber.REALZINS }) ReportSources(fredSourceLink(app.tryfolio.RohstoffSpeicher.REALZINS))
    if (punkte.any { it.treiber == Treiber.INFLATION }) ReportSources(fredSourceLink(app.tryfolio.RohstoffSpeicher.INFLATION))
    if (punkte.any { it.treiber == Treiber.LAGER || it.treiber == Treiber.OPEC || it.treiber == Treiber.WELTLAGER }) ReportSources(EIA_QUELLE)
    val sprache = I18n.lang
    val modell = remember(punkte, sprache) { if (punkte.isEmpty()) null else balanceListModel(merker, punkte) }
    ReportModel(merker, "rohwaage", modell)
}

internal fun LazyListScope.commodityBalanceSection(merker: SeitenMerker) {
    listSection(merker, "rohwaage")
}

private fun balanceListModel(merker: SeitenMerker, punkte: List<RohstoffWaage.Punkt>): ListenModell {
    val erklaert = merker.zustand("rohwaage/erklaert") { mutableStateMapOf<String, Boolean>() }.value
    val waage = RohstoffWaage.balanceScale(punkte)
    val dafuer = punkte.count { it.richtung == Richtung.STUETZT }
    val dagegen = punkte.count { it.richtung == Richtung.BELASTET }
    val zeilen = ArrayList<ZeilenDaten>()
    waage?.let { w ->
        zeilen.add(ZeilenDaten("waage") {
            val signal = LocalSignal.current
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(S.rawForm("saldo"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text(S.bbLevel(w.stufe.ordinal), style = MaterialTheme.typography.titleSmall, color = trendColor(w.wert), maxLines = 1, softWrap = false)
                }
                val plus = ((w.wert + 100) / 200f).coerceIn(0f, 1f)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).height(8.dp).clip(RoundedCornerShape(4.dp))) {
                    if (plus > 0f) Box(Modifier.weight(plus).fillMaxHeight().background(signal.up))
                    if (plus < 1f) Box(Modifier.weight(1f - plus).fillMaxHeight().background(signal.down))
                }
            }
        })
    }
    listOf(Richtung.STUETZT to S.bbDafuer, Richtung.BELASTET to S.bbDagegen, Richtung.NEUTRAL to S.rawForm("neutral")).forEach { (r, titel) ->
        val liste = punkte.filter { it.richtung == r }.sortedByDescending { it.gewicht }
        if (liste.isEmpty()) return@forEach
        zeilen.add(ZeilenDaten("titel-" + r.name) {
            val signal = LocalSignal.current
            Text(
                titel, style = MaterialTheme.typography.titleSmall,
                color = when (r) { Richtung.STUETZT -> signal.up; Richtung.BELASTET -> signal.down; Richtung.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant },
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 2.dp),
            )
        })
        liste.forEachIndexed { zi, p ->
            zeilen.add(ZeilenDaten("pt-" + p.treiber.name) {
                val k = p.treiber.name
                WithDivider(zi > 0) { Row(
                    Modifier.fillMaxWidth().clickable { erklaert[k] = erklaert[k] != true }.heightIn(min = 40.dp).padding(horizontal = 20.dp, vertical = 4.dp),
                ) {
                    Box(Modifier.width(17.dp).padding(top = 6.dp)) {
                        DirectionTriangle(when (r) { Richtung.STUETZT -> 1.0; Richtung.BELASTET -> -1.0; Richtung.NEUTRAL -> 0.0 })
                    }
                    Column(Modifier.weight(1f)) {
                        Text(statementOf(p), style = MaterialTheme.typography.bodyMedium)
                        DotSeparatedText(measurementOf(p), Modifier.padding(top = 1.dp))
                        if (erklaert[k] == true) Text(
                            S.rawForm("w.$k"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp, bottom = 2.dp),
                        )
                    }
                } }
            })
        }
    }
    return ListenModell(
        titel = S.bwFuerUndWider, gross = true,
        kern = KernZeile(
            listOf(
                KernTeil(S.rawForm("k.dafuer", listOf(dafuer.toString())), if (dafuer > 0) 1.0 else 0.0),
                KernTeil(S.rawForm("k.dagegen", listOf(dagegen.toString())), if (dagegen > 0) -1.0 else 0.0),
            ),
            waage?.let { KernTeil(S.bbLevel(it.stufe.ordinal)) },
        ),
        zeilen = zeilen, info = S.rawForm("info"),
    )
}

// ------------------------------------------------------------ Signals from the price

// Expanded signals of a commodity below the chart: trend, distance to yearly high and low, breakout, volatility,
// plus the speculators (CFTC) and unusual options on the matching ETF. Rows without data are dropped.
@Composable
internal fun CommoditySignalList(state: AppState, symbol: String, schluessel: String) {
    val kurs by produceState<RohstoffWaage.Kurssignale?>(null, symbol) {
        value = runCatching { RohstoffWaage.priceSignals(state.nativePrices(symbol).map { Math.floorDiv(it.t, 86_400_000L) to it.close }) }.getOrNull()
    }
    val rang by produceState<Int?>(null, schluessel) {
        value = RohstoffWaage.cotMarket(schluessel)?.let { m -> runCatching { state.positioningData(nur = setOf(m)).firstOrNull { it.schluessel == m }?.index }.getOrNull() }
    }
    val etf = remember(symbol) { RohstoffHandel.etf(symbol)?.kuerzel }
    val optionen by produceState<Signale.Optionen?>(null, etf) {
        value = etf?.let { e -> runCatching { state.market.optionChain(e) }.getOrNull()?.let { Signale.optionsOf(Optionsanalyse.evaluate(it.first, it.second)) } }
    }
    val k = kurs
    if (k == null && rang == null && optionen == null) return
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        k?.let { s ->
            s.trend?.let { t -> SignalSeriesRow(S.rawForm("s.trend"), Fmt.signedPct(t, 1), if (abs(t) >= RohstoffWaage.TREND_PROZENT) t else 0.0) }
            SignalSeriesRow(S.rawForm("s.hoch"), Fmt.signedPct(s.hoch, 1), if (RohstoffWaage.isAtHigh(s)) 1.0 else 0.0)
            SignalSeriesRow(S.rawForm("s.tief"), Fmt.signedPct(s.tief, 1), if (RohstoffWaage.isAtLow(s)) -1.0 else 0.0)
            if (s.durchbruch != 0) SignalSeriesRow(S.rawForm("s.durchbruch"), S.rawForm(if (s.durchbruch > 0) "s.oben" else "s.unten"), s.durchbruch.toDouble())
            s.vola?.let { v -> SignalSeriesRow(S.rawForm("s.vola"), Fmt.pct(v, 0), 0.0) }
            s.volaJahr?.let { j -> SignalSeriesRow(S.rawForm("s.volaJahr"), Fmt.pct(j, 0), 0.0) }
        }
        rang?.let { r -> SignalSeriesRow(S.rawForm("s.position"), S.rawForm("s.rang", listOf(r.toString())), 0.0) }
        optionen?.let { o -> SignalSeriesRow(S.sgOptionen, S.sgOptionsValue(o.anzahl, o.calls, o.puts), 0.0, unter = etf + PUNKT + S.sgPremium(Fmt.compactDollar(o.praemie)), links = o.calls.toFloat(), rechts = o.puts.toFloat(), faerben = true) }
    }
}

// The same row as for the stock signals (SignalRow): triangle (none without direction), label left, value right, thin bar.
@Composable
private fun SignalSeriesRow(titel: String, wert: String, richtung: Double, unter: String? = null, links: Float = 0f, rechts: Float = 0f, faerben: Boolean = false) {
    SignalRow(titel, wert, unter, richtung, links, rechts, faerben = faerben)
}
