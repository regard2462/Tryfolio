package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.engine.Einsichten
import app.tryfolio.engine.Historie078
import app.tryfolio.i18n.Einsichten0812Texte
import app.tryfolio.i18n.I18n
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecBericht
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// [0.88] Insights: three to six short sentences from numbers the page shows anyway (engine/Einsichten.kt). A tap on a
// sentence opens the calculation behind it. The P/E against its own median comes asynchronously from the same calculation as the card of the
// valuation range, the largest segment only once the company's annual report is already stored (the section triggers no
// fetch of its own from the SEC). Without at least two sentences nothing is shown.

internal class EinsichtenFormatierer(private val preisWie: (Double) -> String) : Einsichten.Format {
    // Number and unit stay on one line (non-breaking space)
    override fun pct(v: Double, stellen: Int): String = Fmt.pct(v, stellen).replace(' ', ' ')
    override fun numberFrom(v: Double, stellen: Int): String = Fmt.num(v, stellen)
    override fun priceFor(v: Double): String = preisWie(v).replace(' ', ' ')
    override fun compacted(v: Double): String = Fmt.compact(v).replace(' ', ' ')
}

private fun keyOf(a: Einsichten.Art): String = when (a) {
    Einsichten.Art.LAGE_52 -> "lage"
    Einsichten.Art.KGV_EIGEN -> "kgv"
    Einsichten.Art.HEBEL -> "hebel"
    Einsichten.Art.BILANZ -> "bilanz"
    Einsichten.Art.SEGMENT -> "segment"
}

internal fun insightSentence(e: Einsichten.Einsicht): String = Einsichten0812Texte.t(keyOf(e.art) + "." + e.fall, *e.args.toTypedArray())

internal fun insightCalculation(e: Einsichten.Einsicht): String = Einsichten0812Texte.t(keyOf(e.art) + ".rechnung", *e.rechnung.toTypedArray())

internal fun insightTitle(e: Einsichten.Einsicht): String = Einsichten0812Texte.t(keyOf(e.art) + ".titel")

// Two consecutive fiscal years with revenue and operating profit from the profile's annual statements
internal fun insightYearPair(p: MarketApi.Profile): Einsichten.JahrePaar? {
    val z = p.yearly.takeLast(2)
    if (z.size < 2) return null
    val alt = z[0]
    val neu = z[1]
    val ja = alt.label.take(4).toIntOrNull() ?: return null
    val jn = neu.label.take(4).toIntOrNull() ?: return null
    if (jn - ja != 1) return null
    return Einsichten.JahrePaar(neu.label.take(4), alt.label.take(4), neu.revenue, alt.revenue, neu.operatingIncome, alt.operatingIncome)
}

// Two consecutive fiscal years from the app's annual statements (revenue and operating income, source SEC or Yahoo)
internal fun insightYearsFromStatements(jahre: List<app.tryfolio.engine.Qualitaet.Jahr>): Einsichten.JahrePaar? {
    // Operating income takes precedence over EBIT (the latter contains interest and ancillary income); the sentence speaks of operating profit
    fun resultFor(j: app.tryfolio.engine.Qualitaet.Jahr) = j.betriebsergebnis ?: j.ebit
    val z = jahre.filter { it.umsatz != null && resultFor(it) != null }.sortedBy { it.ende }.takeLast(2)
    if (z.size < 2) return null
    val ja = z[0].ende.take(4).toIntOrNull() ?: return null
    val jn = z[1].ende.take(4).toIntOrNull() ?: return null
    if (jn - ja != 1) return null
    return Einsichten.JahrePaar(jn.toString(), ja.toString(), z[1].umsatz!!, z[0].umsatz!!, resultFor(z[1])!!, resultFor(z[0])!!)
}

@Composable
internal fun InsightsSection(state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, kontakt: String, preis: (Double) -> String) {
    val p = profile ?: return
    val q = quote ?: return
    if (q.price <= 0.0) return
    var kgv by remember(symbol) { mutableStateOf<Einsichten.KgvSchnitt?>(null) }
    var segmente by remember(symbol) { mutableStateOf<Einsichten.Segmente?>(null) }
    var abschlussJahre by remember(symbol) { mutableStateOf<Einsichten.JahrePaar?>(null) }
    val mitKgv = p.trailingPe > 0.0 || q.peRatio > 0.0
    LaunchedEffect(symbol, kontakt, mitKgv) {
        val jahre = withContext(Dispatchers.Default) { runCatching { state.annualStatements(symbol) }.getOrNull().orEmpty() }
        abschlussJahre = insightYearsFromStatements(jahre)
        if (!mitKgv) return@LaunchedEffect
        val ergebnis = withContext(Dispatchers.Default) {
            runCatching {
                spannenLader(state, symbol, q, p, kontakt, jahre).firstOrNull { it.art == Historie078.Art.KGV }?.spanne
            }.getOrNull()
        }
        if (ergebnis != null) kgv = Einsichten.KgvSchnitt(ergebnis.heute, ergebnis.median, ergebnis.von, ergebnis.bis, ergebnis.n)
    }
    LaunchedEffect(symbol) {
        // The annual report arrives once its card has loaded it; at most four follow-up checks at intervals of ten seconds
        for (versuch in 0 until 4) {
            val b = runCatching { state.firmenberichte.storedValue(symbol) }.getOrNull()
                ?.takeIf { it.status == SecBericht.Status.OK }?.bericht?.takeIf { it.segmenteStatus == 0 }
            if (b != null) {
                segmente = Einsichten.Segmente(b.segmente.filter { it.k == 0 }.map { app.tryfolio.engine.QuartalsNamen.segmentInsight(it.n, I18n.lang == app.tryfolio.data.Lang.DE) to it.w }, b.jahr)
                return@LaunchedEffect
            }
            delay(10_000L)
        }
    }
    val sprache = I18n.lang
    val liste = remember(q.price, q.weekHigh52, q.weekLow52, p.yearly, p.epsHistory, kgv, segmente, abschlussJahre, sprache) {
        Einsichten.allOf(
            Einsichten.Lage(q.price, q.weekHigh52, q.weekLow52), kgv, abschlussJahre ?: insightYearPair(p),
            Einsichten.Quartale(p.epsHistory.map { it.actual to it.estimate }), segmente, EinsichtenFormatierer(preis),
        ).map { Triple(insightSentence(it), insightTitle(it), insightCalculation(it)) }
    }
    if (liste.size < 2) return
    var offen by rememberSaveable(symbol) { mutableStateOf(-1) }
    SectionHeader(Einsichten0812Texte.t("kopf"))
    liste.forEachIndexed { i, (satz, _, _) ->
        WithDivider(i > 0) {
            Column(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).rowClick(role = Role.Button) { offen = i }.padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(satz, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    // If the SEC is pausing and the sentence on the segments is therefore missing, the reason is below the sentences
    if (segmente == null) activeSecNotice(symbol)?.let { SecNoticeRow(it) }
    liste.getOrNull(offen)?.let { (_, titel, rechnung) -> MarketInfoSheet(titel, rechnung) { offen = -1 } }
}
