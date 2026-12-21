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

internal fun marginLabel(key: String, vararg w: String): String = MarginTexte.t(key, *w)

// Name of the loan interest rate in the note: by the currency of the basket and the series that was actually loaded (policy rate as substitute)
internal fun marginRateName(waehrung: String, zins: HebelSimulator.Zinsdaten?): String {
    val leit = zins?.quellen.orEmpty().any { it.schluessel.startsWith("bis-verlauf") }
    return when {
        !leit && waehrung == "USD" -> marginLabel("zins.USD")
        !leit && waehrung == "EUR" -> marginLabel("zins.EUR")
        else -> marginLabel("zins.andere", waehrung)
    }
}

// Inputs stay until the program ends, even if the sheet is closed.
internal object MarginZustand {
    var hebel by mutableDoubleStateOf(MarginBacktest.HEBEL_STANDARD)
    var deckung by mutableIntStateOf(MarginBacktest.DECKUNG_STANDARD)
    var verlaufOffen by mutableStateOf(false)
}

// Values of a series at anzahl evenly chosen places (the last one is always included)
private fun thinOut(zeiten: LongArray, werte: DoubleArray, anzahl: Int): List<Pair<Long, Double>> {
    if (zeiten.size <= anzahl) return zeiten.indices.map { zeiten[it] to werte[it] }
    return (0 until anzahl).map { k -> val i = (k.toLong() * (zeiten.size - 1) / (anzahl - 1)).toInt(); zeiten[i] to werte[i] }
}

@Composable
internal fun BtMarginSection(
    state: AppState, e: BtErgebnis, mischung: BtMischung, regel: PortfolioBacktest.Regel, reihen: Map<String, BtReihe>, start: Double, farbe: Color,
) {
    val z = MarginZustand
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var info by rememberSheetOpen("BacktestMargin:info#1")
    // The loan costs the interest of the currency in which the basket is quoted: the currency with the largest weight of the mix
    // (dollar: Fed funds, euro: euro overnight money, otherwise the policy rate). The price series are in euros at today's rate, so the ratio
    // of the prices is that of the trading currency.
    val waehrung by produceState<String?>(null, mischung) {
        val gewichte = LinkedHashMap<String, Double>()
        for (p in mischung.posten) {
            val w = app.tryfolio.engine.ExchangeRates.majorCurrency(runCatching { state.market.tradingCurrency(p.symbol) }.getOrNull().orEmpty().ifEmpty { "EUR" })
            gewichte[w] = (gewichte[w] ?: 0.0) + p.prozent
        }
        value = gewichte.maxByOrNull { it.value }?.key ?: "EUR"
    }
    val zins by produceState<HebelSimulator.Zinsdaten?>(null, waehrung) {
        value = null
        // Only once the currency of the basket is fixed, no fetch with a guessed currency
        val w = waehrung ?: return@produceState
        value = state.financingRate(w, abJahr = 1999)
    }
    // The basket with the chosen rebalancing rule, nominal and without costs (value 1 at the start)
    val korb = remember(e, mischung, regel) {
        val p = mischung.posten.filter { it.prozent > 0 }
        if (p.isEmpty() || p.any { reihen[it.symbol] == null }) null
        else PortfolioBacktest.calculateIt(
            PortfolioBacktest.Eingabe(p.map { reihen.getValue(it.symbol).kurse }, p.map { it.prozent }, regel, 1.0, emptyList(), PortfolioBacktest.Kosten(), e.von, e.bis),
        )?.index
    }
    val l = z.hebel
    val m = z.deckung / 100.0
    val aufschlag = HebelSimulator.AUFSCHLAG_STANDARD
    val mit = remember(korb, zins, l, m, start) {
        val d = zins
        if (korb == null || d == null) null
        else MarginBacktest.calculateIt(MarginBacktest.Eingabe(korb, l, m, start, d.reihe, HebelSimulator.ZINS_ANNAHME, aufschlag))
    }
    val ohne = remember(korb, zins, start) {
        val d = zins
        if (korb == null || d == null) null
        else MarginBacktest.calculateIt(MarginBacktest.Eingabe(korb, 1.0, 0.25, start, d.reihe, HebelSimulator.ZINS_ANNAHME, aufschlag))
    }

    SeparatorLine()
    SectionHeader(marginLabel("titel"))

    // Key statement: from which drawdown the margin call comes; tapping explains the formula
    val hebelText = leverageText("h.mal", leverageNumberText(l))
    val schwelle = MarginBacktest.declineUntilCall(l, m)
    val unterdeckt = MarginBacktest.isUndercoveredAtStart(l, m)
    Column(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { info = true }.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 6.dp)) {
        when {
            l <= 1.0 -> {
                Text(marginLabel("kern.keinKredit"), style = MaterialTheme.typography.headlineMedium)
                Text(marginLabel("kern.keinKredit.unter"), style = MaterialTheme.typography.bodySmall, color = grau)
            }
            unterdeckt -> {
                Text(marginLabel("kern.unterdeckt"), style = MaterialTheme.typography.headlineMedium, color = signal.forChange(-1.0))
                Text(
                    marginLabel("kern.unterdeckt.unter", hebelText, Fmt.pct(MarginBacktest.initialCoverage(l) * 100, 1), Fmt.pct(z.deckung.toDouble(), 0)),
                    style = MaterialTheme.typography.bodySmall, color = grau,
                )
            }
            schwelle != null && schwelle < 0.0005 -> {
                Text(marginLabel("kern.sofort"), style = MaterialTheme.typography.headlineMedium, color = signal.forChange(-1.0))
                Text(marginLabel("kern.sofort.unter", Fmt.pct(z.deckung.toDouble(), 0), hebelText), style = MaterialTheme.typography.bodySmall, color = grau)
            }
            schwelle != null -> {
                Text(marginLabel("kern.ab"), style = MaterialTheme.typography.bodySmall, color = grau)
                Text(
                    Fmt.signedPct(-schwelle * 100, 1), style = MaterialTheme.typography.headlineMedium, color = signal.forChange(-1.0), softWrap = false,
                )
                Text(marginLabel("kern.unter", hebelText, Fmt.pct(z.deckung.toDouble(), 0)), style = MaterialTheme.typography.bodySmall, color = grau)
            }
        }
    }
    if (info) MarketInfoSheet(marginLabel("info.titel"), marginLabel("info")) { info = false }

    ToolChoice(marginLabel("hebel"), MarginBacktest.HEBEL.map { leverageText("h.mal", leverageNumberText(it)) to it }, l) { z.hebel = it }
    SliderRow(
        marginLabel("deckung"), Fmt.pct(z.deckung.toDouble(), 0), z.deckung.toFloat(),
        MarginBacktest.DECKUNG_MIN.toFloat()..MarginBacktest.DECKUNG_MAX.toFloat(), MarginBacktest.DECKUNG_SCHRITT.toFloat(),
    ) { z.deckung = it.toInt() }

    if (korb == null || korb.size < MarginBacktest.MIN_PUNKTE) { ToolNote(marginLabel("zuKurz")); return }
    if (zins == null) { ToolNote(marginLabel("laedt")); return }
    if (mit == null || ohne == null) { if (!unterdeckt) ToolNote(marginLabel("zuKurz")); return }

    // Result in the period
    IntermediateHeading(marginLabel("zeitraum"))
    val c = mit.ersterCall
    if (c == null) {
        KeyValueRow(marginLabel("call"), marginLabel("call.kein"), valueColor = signal.forChange(1.0))
        if (l > 1.0) KeyValueRow(marginLabel("tiefste"), Fmt.pct(mit.tiefsteDeckung * 100, 1))
    } else {
        KeyValueRow(marginLabel("call"), Fmt.date(c.zeit), valueColor = signal.forChange(-1.0))
        KeyValueRow(marginLabel("korb"), Fmt.signedPct(c.korbSeitStart * 100, 1), valueColor = signal.forChange(c.korbSeitStart))
        if (!c.totalverlust) {
            KeyValueRow(marginLabel("deckung.tag"), Fmt.pct(c.verhaeltnis * 100, 1))
            KeyValueRow(marginLabel("nachschuss"), Fmt.parseEuroAmount(c.ausgleich, 0))
            KeyValueRow(marginLabel("verkauf"), Fmt.parseEuroAmount(c.verkauf, 0))
            if (mit.calls.size > 1) KeyValueRow(marginLabel("weitere"), Fmt.num((mit.calls.size - 1).toDouble(), 0))
        } else {
            KeyValueRow(marginLabel("fehlbetrag"), Fmt.parseEuroAmount(c.fehlbetrag, 0))
        }
    }
    KeyValueRow(
        marginLabel("total"), mit.totalverlustAm?.let { Fmt.date(it) } ?: marginLabel("total.kein"),
        valueColor = if (mit.totalverlustAm != null) signal.forChange(-1.0) else null,
    )

    // Metrics against the basket without leverage
    fun shareOf(v: Double?) = v?.let { Fmt.signedPct(it * 100, 1) } ?: "–"
    BtTable(
        listOf(BtKopf(marginLabel("tab.mit", hebelText), farbe), BtKopf(marginLabel("tab.ohne"), MaterialTheme.colorScheme.onSurfaceVariant)),
        listOf(
            marginLabel("endwert") to listOf(Fmt.parseEuroAmount(mit.endwert, 0), Fmt.parseEuroAmount(ohne.endwert, 0)),
            marginLabel("rendite") to listOf(shareOf(mit.rendite), shareOf(ohne.rendite)),
            marginLabel("cagr") to listOf(shareOf(mit.cagr), shareOf(ohne.cagr)),
            marginLabel("sharpe") to listOf(mit.sharpe?.let { Fmt.num(it, 2) } ?: "–", ohne.sharpe?.let { Fmt.num(it, 2) } ?: "–"),
            marginLabel("rueckgang") to listOf(shareOf(mit.rueckgang), shareOf(ohne.rueckgang)),
            marginLabel("zinsen") to listOf(Fmt.parseEuroAmount(mit.zinsenGesamt, 0), Fmt.parseEuroAmount(0.0, 0)),
        ),
    )

    // Equity over time, collapsed
    SeparatorLine()
    ExpandRow(marginLabel("verlauf.titel"), marginLabel("verlauf.unter", hebelText), z.verlaufOffen) { z.verlaufOffen = !z.verlaufOffen }
    if (z.verlaufOffen) {
        val linien = remember(mit, ohne, farbe) {
            listOf(
                Linie(marginLabel("tab.mit", hebelText), thinOut(mit.zeiten, mit.eigenkapital, 240), farbe),
                Linie(marginLabel("tab.ohne"), thinOut(ohne.zeiten, ohne.eigenkapital, 240), grau),
            )
        }
        ComparisonChart(linien, format = { Fmt.parseEuroAmount(it, 0) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), hoehe = 210.dp, datumKopf = false, legende = false)
    }
    NoteInfo(
        marginLabel("hinweis", Fmt.pct(aufschlag, 1), marginRateName(waehrung ?: "EUR", zins)) + (if (zins?.reihe.isNullOrEmpty()) " " + marginLabel("zins.fest", Fmt.pct(HebelSimulator.ZINS_ANNAHME, 1)) else ""),
        kurz = infoNoteText("hist"),
    )
    val quellen = zins?.quellen.orEmpty()
    if (quellen.isNotEmpty()) SourcesAppendix(quellen.distinctBy { it.schluessel }.map { q ->
        val reihe = if (q.fred) app.tryfolio.engine.FredRegeln.seriesIdFromUrl(q.seite) else null
        if (reihe != null) fredSourceLink(reihe) else QuelleLink(leverageText(q.text), q.seite)
    })
}
