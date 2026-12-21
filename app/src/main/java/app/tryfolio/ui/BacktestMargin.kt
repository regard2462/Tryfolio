package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.HebelSimulator
import app.tryfolio.engine.MarginBacktest
import app.tryfolio.engine.PortfolioBacktest
import app.tryfolio.i18n.MarginTexte

// Section "Mit Kredit und Margin-Call" in the portfolio backtest: the chosen basket is held on credit with leverage 1 to 3 and a minimum margin
// of 5 to 90 percent, day by day (engine/MarginBacktest.kt). At the top is the drawdown until the margin call,
// below it day, additional payment, forced sale and total loss in the period, then metrics against the basket without leverage.

internal fun mgText(key: String, vararg w: String): String = MarginTexte.t(key, *w)

// Name of the loan interest rate in the note: by the currency of the basket and the series that was actually loaded (policy rate as substitute)
internal fun mgZinsName(waehrung: String, zins: HebelSimulator.Zinsdaten?): String {
    val leit = zins?.quellen.orEmpty().any { it.schluessel.startsWith("bis-verlauf") }
    return when {
        !leit && waehrung == "USD" -> mgText("zins.USD")
        !leit && waehrung == "EUR" -> mgText("zins.EUR")
        else -> mgText("zins.andere", waehrung)
    }
}

// Inputs stay until the program ends, even if the sheet is closed.
internal object MarginZustand {
    var hebel by mutableDoubleStateOf(MarginBacktest.HEBEL_STANDARD)
    var deckung by mutableIntStateOf(MarginBacktest.DECKUNG_STANDARD)
    var verlaufOffen by mutableStateOf(false)
}

// Values of a series at anzahl evenly chosen places (the last one is always included)
private fun ausduennen(zeiten: LongArray, werte: DoubleArray, anzahl: Int): List<Pair<Long, Double>> {
    if (zeiten.size <= anzahl) return zeiten.indices.map { zeiten[it] to werte[it] }
    return (0 until anzahl).map { k -> val i = (k.toLong() * (zeiten.size - 1) / (anzahl - 1)).toInt(); zeiten[i] to werte[i] }
}

@Composable
internal fun BtMarginAbschnitt(
    state: AppState, e: BtErgebnis, mischung: BtMischung, regel: PortfolioBacktest.Regel, reihen: Map<String, BtReihe>, start: Double, farbe: Color,
) {
    val z = MarginZustand
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var info by rememberBlattOffen("BacktestMargin:info#1")
    // The loan costs the interest of the currency in which the basket is quoted: the currency with the largest weight of the mix
    // (dollar: Fed funds, euro: euro overnight money, otherwise the policy rate). The price series are in euros at today's rate, so the ratio
    // of the prices is that of the trading currency.
    val waehrung by produceState<String?>(null, mischung) {
        val gewichte = LinkedHashMap<String, Double>()
        for (p in mischung.posten) {
            val w = app.tryfolio.engine.ExchangeRates.hauptwaehrung(runCatching { state.market.handelswaehrung(p.symbol) }.getOrNull().orEmpty().ifEmpty { "EUR" })
            gewichte[w] = (gewichte[w] ?: 0.0) + p.prozent
        }
        value = gewichte.maxByOrNull { it.value }?.key ?: "EUR"
    }
    val zins by produceState<HebelSimulator.Zinsdaten?>(null, waehrung) {
        value = null
        // Only once the currency of the basket is fixed, no fetch with a guessed currency
        val w = waehrung ?: return@produceState
        value = state.finanzierungszins(w, abJahr = 1999)
    }
    // The basket with the chosen rebalancing rule, nominal and without costs (value 1 at the start)
    val korb = remember(e, mischung, regel) {
        val p = mischung.posten.filter { it.prozent > 0 }
        if (p.isEmpty() || p.any { reihen[it.symbol] == null }) null
        else PortfolioBacktest.rechnen(
            PortfolioBacktest.Eingabe(p.map { reihen.getValue(it.symbol).kurse }, p.map { it.prozent }, regel, 1.0, emptyList(), PortfolioBacktest.Kosten(), e.von, e.bis),
        )?.index
    }
    val l = z.hebel
    val m = z.deckung / 100.0
    val aufschlag = HebelSimulator.AUFSCHLAG_STANDARD
    val mit = remember(korb, zins, l, m, start) {
        val d = zins
        if (korb == null || d == null) null
        else MarginBacktest.rechnen(MarginBacktest.Eingabe(korb, l, m, start, d.reihe, HebelSimulator.ZINS_ANNAHME, aufschlag))
    }
    val ohne = remember(korb, zins, start) {
        val d = zins
        if (korb == null || d == null) null
        else MarginBacktest.rechnen(MarginBacktest.Eingabe(korb, 1.0, 0.25, start, d.reihe, HebelSimulator.ZINS_ANNAHME, aufschlag))
    }

    Trennlinie()
    SectionHeader(mgText("titel"))

    // Key statement: from which drawdown the margin call comes; tapping explains the formula
    val hebelText = hgText("h.mal", hebelZahl(l))
    val schwelle = MarginBacktest.rueckgangBisCall(l, m)
    val unterdeckt = MarginBacktest.startUnterdeckt(l, m)
    Column(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { info = true }.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 6.dp)) {
        when {
            l <= 1.0 -> {
                Text(mgText("kern.keinKredit"), style = MaterialTheme.typography.headlineMedium)
                Text(mgText("kern.keinKredit.unter"), style = MaterialTheme.typography.bodySmall, color = grau)
            }
            unterdeckt -> {
                Text(mgText("kern.unterdeckt"), style = MaterialTheme.typography.headlineMedium, color = signal.forChange(-1.0))
                Text(
                    mgText("kern.unterdeckt.unter", hebelText, Fmt.pct(MarginBacktest.startDeckung(l) * 100, 1), Fmt.pct(z.deckung.toDouble(), 0)),
                    style = MaterialTheme.typography.bodySmall, color = grau,
                )
            }
            schwelle != null && schwelle < 0.0005 -> {
                Text(mgText("kern.sofort"), style = MaterialTheme.typography.headlineMedium, color = signal.forChange(-1.0))
                Text(mgText("kern.sofort.unter", Fmt.pct(z.deckung.toDouble(), 0), hebelText), style = MaterialTheme.typography.bodySmall, color = grau)
            }
            schwelle != null -> {
                Text(mgText("kern.ab"), style = MaterialTheme.typography.bodySmall, color = grau)
                Text(
                    Fmt.signedPct(-schwelle * 100, 1), style = MaterialTheme.typography.headlineMedium, color = signal.forChange(-1.0), softWrap = false,
                )
                Text(mgText("kern.unter", hebelText, Fmt.pct(z.deckung.toDouble(), 0)), style = MaterialTheme.typography.bodySmall, color = grau)
            }
        }
    }
    if (info) MarktInfoBlatt(mgText("info.titel"), mgText("info")) { info = false }

    ToolChoice(mgText("hebel"), MarginBacktest.HEBEL.map { hgText("h.mal", hebelZahl(it)) to it }, l) { z.hebel = it }
    SliderRow(
        mgText("deckung"), Fmt.pct(z.deckung.toDouble(), 0), z.deckung.toFloat(),
        MarginBacktest.DECKUNG_MIN.toFloat()..MarginBacktest.DECKUNG_MAX.toFloat(), MarginBacktest.DECKUNG_SCHRITT.toFloat(),
    ) { z.deckung = it.toInt() }

    if (korb == null || korb.size < MarginBacktest.MIN_PUNKTE) { ToolNote(mgText("zuKurz")); return }
    if (zins == null) { ToolNote(mgText("laedt")); return }
    if (mit == null || ohne == null) { if (!unterdeckt) ToolNote(mgText("zuKurz")); return }

    // Result in the period
    Zwischenkopf(mgText("zeitraum"))
    val c = mit.ersterCall
    if (c == null) {
        KeyValueRow(mgText("call"), mgText("call.kein"), valueColor = signal.forChange(1.0))
        if (l > 1.0) KeyValueRow(mgText("tiefste"), Fmt.pct(mit.tiefsteDeckung * 100, 1))
    } else {
        KeyValueRow(mgText("call"), Fmt.date(c.zeit), valueColor = signal.forChange(-1.0))
        KeyValueRow(mgText("korb"), Fmt.signedPct(c.korbSeitStart * 100, 1), valueColor = signal.forChange(c.korbSeitStart))
        if (!c.totalverlust) {
            KeyValueRow(mgText("deckung.tag"), Fmt.pct(c.verhaeltnis * 100, 1))
            KeyValueRow(mgText("nachschuss"), Fmt.euro(c.ausgleich, 0))
            KeyValueRow(mgText("verkauf"), Fmt.euro(c.verkauf, 0))
            if (mit.calls.size > 1) KeyValueRow(mgText("weitere"), Fmt.num((mit.calls.size - 1).toDouble(), 0))
        } else {
            KeyValueRow(mgText("fehlbetrag"), Fmt.euro(c.fehlbetrag, 0))
        }
    }
    KeyValueRow(
        mgText("total"), mit.totalverlustAm?.let { Fmt.date(it) } ?: mgText("total.kein"),
        valueColor = if (mit.totalverlustAm != null) signal.forChange(-1.0) else null,
    )

    // Metrics against the basket without leverage
    fun anteil(v: Double?) = v?.let { Fmt.signedPct(it * 100, 1) } ?: "–"
    BtTabelle(
        listOf(BtKopf(mgText("tab.mit", hebelText), farbe), BtKopf(mgText("tab.ohne"), MaterialTheme.colorScheme.onSurfaceVariant)),
        listOf(
            mgText("endwert") to listOf(Fmt.euro(mit.endwert, 0), Fmt.euro(ohne.endwert, 0)),
            mgText("rendite") to listOf(anteil(mit.rendite), anteil(ohne.rendite)),
            mgText("cagr") to listOf(anteil(mit.cagr), anteil(ohne.cagr)),
            mgText("sharpe") to listOf(mit.sharpe?.let { Fmt.num(it, 2) } ?: "–", ohne.sharpe?.let { Fmt.num(it, 2) } ?: "–"),
            mgText("rueckgang") to listOf(anteil(mit.rueckgang), anteil(ohne.rueckgang)),
            mgText("zinsen") to listOf(Fmt.euro(mit.zinsenGesamt, 0), Fmt.euro(0.0, 0)),
        ),
    )

    // Equity over time, collapsed
    Trennlinie()
    AufklappZeile(mgText("verlauf.titel"), mgText("verlauf.unter", hebelText), z.verlaufOffen) { z.verlaufOffen = !z.verlaufOffen }
    if (z.verlaufOffen) {
        val linien = remember(mit, ohne, farbe) {
            listOf(
                Linie(mgText("tab.mit", hebelText), ausduennen(mit.zeiten, mit.eigenkapital, 240), farbe),
                Linie(mgText("tab.ohne"), ausduennen(ohne.zeiten, ohne.eigenkapital, 240), grau),
            )
        }
        VergleichsChart(linien, format = { Fmt.euro(it, 0) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), hoehe = 210.dp, datumKopf = false, legende = false)
    }
    HinweisInfo(
        mgText("hinweis", Fmt.pct(aufschlag, 1), mgZinsName(waehrung ?: "EUR", zins)) + (if (zins?.reihe.isNullOrEmpty()) " " + mgText("zins.fest", Fmt.pct(HebelSimulator.ZINS_ANNAHME, 1)) else ""),
        kurz = hinweisText("hist"),
    )
    val quellen = zins?.quellen.orEmpty()
    if (quellen.isNotEmpty()) QuellenAnhang(quellen.distinctBy { it.schluessel }.map { q ->
        val reihe = if (q.fred) app.tryfolio.engine.FredRegeln.reiheAus(q.seite) else null
        if (reihe != null) fredQuelle(reihe) else QuelleLink(hgText(q.text), q.seite)
    })
}
