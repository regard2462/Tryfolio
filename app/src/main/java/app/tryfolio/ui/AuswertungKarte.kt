package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.i18n.S
import app.tryfolio.market.Auswertung
import app.tryfolio.market.Catalog
import app.tryfolio.market.Kongress
import app.tryfolio.market.Portfolioverlauf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

// This many of the most traded securities get prices; one bulk query per 20.
private const val AUSWERTUNG_WERTE = 60

// Evaluation of a person's transactions: purchases and sales afterwards, size and frequency, conspicuous
// months and transactions before large price moves. Prices: five years of daily prices, up to 20 securities per query,
// plus the S&P 500 as comparison.
@Composable
fun TradeAnalysisCard(state: AppState, geschaefte: List<Kongress.Geschaeft>) {
    val signal = LocalSignal.current
    var ergebnis by remember(geschaefte) { mutableStateOf<Auswertung.Ergebnis?>(null) }
    var laedt by remember(geschaefte) { mutableStateOf(true) }
    LaunchedEffect(geschaefte) {
        if (geschaefte.isEmpty()) { laedt = false; return@LaunchedEffect }
        val werte = Auswertung.valuesOf(geschaefte, AUSWERTUNG_WERTE)
        val symbole = werte.associateWith { CopyRouten.symbolFor(it) }
        val kerzen = coroutineScope {
            (symbole.values.toList() + "^GSPC").distinct().chunked(20).map { teil -> async { state.closingPrices(teil, "5y") } }.awaitAll()
        }.fold(HashMap<String, List<app.tryfolio.data.Candle>>()) { m, x -> m.apply { putAll(x) } }
        ergebnis = withContext(Dispatchers.Default) {
            val kurse = werte.mapNotNull { k -> kerzen[symbole.getValue(k)]?.takeIf { it.size > 20 }?.let { k to Portfolioverlauf.cardOf(it) } }.toMap()
            Auswertung.calculateIt(
                geschaefte, kurse, kerzen["^GSPC"]?.let { Portfolioverlauf.cardOf(it) },
                { k -> Catalog.industryOf(CopyRouten.symbolFor(k))?.let { S.industryName(it) } },
                System.currentTimeMillis(),
            )
        }
        laedt = false
    }

    Column(Modifier.fillMaxWidth()) {
        SectionHeader(S.awTitle)
        val e = ergebnis
        if (e == null) {
            Text(if (laedt) S.awLoading else S.awNone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        } else {
            TradeAnalysisContent(e, signal)
        }
    }
}

// Purchases and sales afterwards as a small table (period, in profit, better than the market, median),
// size and frequency as value rows, notes as bullet points behind „Mehr“.
@Composable
private fun TradeAnalysisContent(e: Auswertung.Ergebnis, signal: Signal) {
    Column(Modifier.fillMaxWidth()) {
        fun pct(teil: Int, ganz: Int) = Fmt.pct(if (ganz > 0) teil * 100.0 / ganz else 0.0, 0)
        // Without a comparison value of the market (S&P 500 prices missing, median exactly zero) a dash is shown instead of a rate that only repeats the first column
        fun marketMedianPct(h: Auswertung.Horizont) = if (h.medianMarkt == null || h.medianMarkt == 0.0) "–" else pct(h.gegenMarkt, h.anzahl)

        if (e.kaeufe.isNotEmpty()) {
            SubHeader(S.awBuysAfter(e.kaeufe.maxOf { it.anzahl }))
            TableLine(listOf("", S.awImPlus, S.awBesserAlsMarkt, S.awMitte), kopf = true)
            e.kaeufe.forEach { h ->
                TableLine(listOf(S.awHorizon(h.tage), pct(h.treffer, h.anzahl), marketMedianPct(h), Fmt.signedPct(h.median * 100, 1)),
                    farbe = signal.forChange(h.median))
            }
        }
        if (e.verkaeufe.isNotEmpty()) {
            SubHeader(S.awSalesAfter(e.verkaeufe.maxOf { it.anzahl }))
            TableLine(listOf("", S.awGefallen, S.awSchwaecherAlsMarkt, S.awMitte), kopf = true)
            e.verkaeufe.forEach { h ->
                TableLine(listOf(S.awHorizon(h.tage), pct(h.treffer, h.anzahl), marketMedianPct(h), Fmt.signedPct(h.median * 100, 1)),
                    farbe = signal.forChange(h.median))
            }
        }

        SubHeader(S.awFrequency)
        val f = e.haeufigkeit
        KeyValueRow(S.awPerMonth, Fmt.num(f.proMonat, 1))
        KeyValueRow(S.awTypical, Fmt.compactDollar(f.medianBetrag))
        KeyValueRow(S.awBuyShare, Fmt.pct(f.kaufAnteil * 100, 0), hint = app.tryfolio.i18n.Runde9aTexte.t("aw.anteilVon", Fmt.num(f.geschaefte.toDouble(), 0)))
        // Buy against sell as a two-colour bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(6.dp).clip(RoundedCornerShape(3.dp))) {
            val kauf = f.kaufAnteil.toFloat().coerceIn(0f, 1f)
            if (kauf > 0f) Box(Modifier.weight(kauf).fillMaxHeight().background(signal.up))
            if (kauf < 1f) Box(Modifier.weight(1f - kauf).fillMaxHeight().background(signal.down))
        }
        // Strongest month and large transactions as one line
        DotSeparatedRow(
            S.awFrequencyParts(f.staerksterMonat?.let { Fmt.monthYear(it) }, Fmt.num(f.staerksterAnzahl.toDouble(), 0), Fmt.num(f.ueberMillion.toDouble(), 0)),
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )

        if (e.auffaellig.isNotEmpty()) {
            SubHeader(S.awUnusual)
            e.auffaellig.forEach { m -> KeyValueRow(Fmt.monthYear(m.monat), S.awUnusualShort(Fmt.num(m.anzahl.toDouble(), 0), Fmt.num(m.schnitt, 0))) }
        }

        e.vorBewegung?.let { v ->
            SubHeader(S.awBeforeMoves)
            if (v.kaeufe > 0) KeyValueRow(S.awBeforeRise(v.kaeufe), S.awVsChance(pct(v.vorAnstieg, v.kaeufe), Fmt.pct(v.basisKauf * 100, 0)))
            if (v.verkaeufe > 0) KeyValueRow(S.awBeforeDecline(v.verkaeufe), S.awVsChance(pct(v.vorRueckgang, v.verkaeufe), Fmt.pct(v.basisVerkauf * 100, 0)))
        }

        ExpandableText(S.awNotes(e.bewertet, e.werte), Modifier.padding(horizontal = 20.dp, vertical = 10.dp), nachZeile = true)
    }
}

@Composable
private fun SubHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 4.dp))
}

// Row of the small table: first column wider, the numbers right-aligned; the last column in the colour of the direction.
@Composable
private fun TableLine(zellen: List<String>, kopf: Boolean = false, farbe: androidx.compose.ui.graphics.Color? = null) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = if (kopf) 2.dp else 4.dp)) {
        zellen.forEachIndexed { i, z ->
            if (kopf) {
                Beschriftung(
                    z,
                    style = MaterialTheme.typography.labelSmall,
                    color = grau,
                    textAlign = if (i == 0) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.weight(if (i == 0) 1.1f else 1f),
                )
            } else {
                Text(
                    z,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (i == zellen.lastIndex && farbe != null) farbe else MaterialTheme.colorScheme.onSurface,
                    textAlign = if (i == 0) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.weight(if (i == 0) 1.1f else 1f),
                )
            }
        }
    }
}
