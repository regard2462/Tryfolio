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

// [0.88] Einsichten: drei bis sechs kurze Saetze aus Zahlen, die die Seite ohnehin zeigt (engine/Einsichten.kt). Ein Tipp auf einen
// Satz oeffnet die Rechnung dahinter. Das KGV gegen den eigenen Median kommt asynchron aus derselben Rechnung wie die Karte der
// Bewertungsspanne, das groesste Segment erst, wenn der Jahresbericht der Firma schon gespeichert ist (der Abschnitt loest keinen
// eigenen Abruf bei der SEC aus). Ohne mindestens zwei Saetze steht nichts da.

internal class EinsichtenFormatierer(private val preisWie: (Double) -> String) : Einsichten.Format {
    // Zahl und Einheit bleiben in einer Zeile (geschuetztes Leerzeichen)
    override fun pct(v: Double, stellen: Int): String = Fmt.pct(v, stellen).replace(' ', ' ')
    override fun zahl(v: Double, stellen: Int): String = Fmt.num(v, stellen)
    override fun preis(v: Double): String = preisWie(v).replace(' ', ' ')
    override fun kompakt(v: Double): String = Fmt.compact(v).replace(' ', ' ')
}

private fun schluessel(a: Einsichten.Art): String = when (a) {
    Einsichten.Art.LAGE_52 -> "lage"
    Einsichten.Art.KGV_EIGEN -> "kgv"
    Einsichten.Art.HEBEL -> "hebel"
    Einsichten.Art.BILANZ -> "bilanz"
    Einsichten.Art.SEGMENT -> "segment"
}

internal fun einsichtSatz(e: Einsichten.Einsicht): String = Einsichten0812Texte.t(schluessel(e.art) + "." + e.fall, *e.args.toTypedArray())

internal fun einsichtRechnung(e: Einsichten.Einsicht): String = Einsichten0812Texte.t(schluessel(e.art) + ".rechnung", *e.rechnung.toTypedArray())

internal fun einsichtTitel(e: Einsichten.Einsicht): String = Einsichten0812Texte.t(schluessel(e.art) + ".titel")

// Zwei aufeinanderfolgende Geschaeftsjahre mit Umsatz und operativem Gewinn aus den Jahresabschluessen des Profils
internal fun einsichtJahre(p: MarketApi.Profile): Einsichten.JahrePaar? {
    val z = p.yearly.takeLast(2)
    if (z.size < 2) return null
    val alt = z[0]
    val neu = z[1]
    val ja = alt.label.take(4).toIntOrNull() ?: return null
    val jn = neu.label.take(4).toIntOrNull() ?: return null
    if (jn - ja != 1) return null
    return Einsichten.JahrePaar(neu.label.take(4), alt.label.take(4), neu.revenue, alt.revenue, neu.operatingIncome, alt.operatingIncome)
}

// Zwei aufeinanderfolgende Geschaeftsjahre aus den Jahresabschluessen der App (Umsatz und operatives Ergebnis, Quelle SEC oder Yahoo)
internal fun einsichtJahreAusAbschluss(jahre: List<app.tryfolio.engine.Qualitaet.Jahr>): Einsichten.JahrePaar? {
    // Das operative Ergebnis geht vor dem EBIT (das enthält Zins- und Nebenerträge); der Satz spricht vom operativen Gewinn
    fun erg(j: app.tryfolio.engine.Qualitaet.Jahr) = j.betriebsergebnis ?: j.ebit
    val z = jahre.filter { it.umsatz != null && erg(it) != null }.sortedBy { it.ende }.takeLast(2)
    if (z.size < 2) return null
    val ja = z[0].ende.take(4).toIntOrNull() ?: return null
    val jn = z[1].ende.take(4).toIntOrNull() ?: return null
    if (jn - ja != 1) return null
    return Einsichten.JahrePaar(jn.toString(), ja.toString(), z[1].umsatz!!, z[0].umsatz!!, erg(z[1])!!, erg(z[0])!!)
}

@Composable
internal fun EinsichtenAbschnitt(state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, kontakt: String, preis: (Double) -> String) {
    val p = profile ?: return
    val q = quote ?: return
    if (q.price <= 0.0) return
    var kgv by remember(symbol) { mutableStateOf<Einsichten.KgvSchnitt?>(null) }
    var segmente by remember(symbol) { mutableStateOf<Einsichten.Segmente?>(null) }
    var abschlussJahre by remember(symbol) { mutableStateOf<Einsichten.JahrePaar?>(null) }
    val mitKgv = p.trailingPe > 0.0 || q.peRatio > 0.0
    LaunchedEffect(symbol, kontakt, mitKgv) {
        val jahre = withContext(Dispatchers.Default) { runCatching { state.jahresabschluesse(symbol) }.getOrNull().orEmpty() }
        abschlussJahre = einsichtJahreAusAbschluss(jahre)
        if (!mitKgv) return@LaunchedEffect
        val ergebnis = withContext(Dispatchers.Default) {
            runCatching {
                spannenLader(state, symbol, q, p, kontakt, jahre).firstOrNull { it.art == Historie078.Art.KGV }?.spanne
            }.getOrNull()
        }
        if (ergebnis != null) kgv = Einsichten.KgvSchnitt(ergebnis.heute, ergebnis.median, ergebnis.von, ergebnis.bis, ergebnis.n)
    }
    LaunchedEffect(symbol) {
        // Der Jahresbericht kommt, sobald seine Karte ihn geladen hat; hoechstens vier Nachfragen im Abstand von zehn Sekunden
        for (versuch in 0 until 4) {
            val b = runCatching { state.firmenberichte.gespeichert(symbol) }.getOrNull()
                ?.takeIf { it.status == SecBericht.Status.OK }?.bericht?.takeIf { it.segmenteStatus == 0 }
            if (b != null) {
                segmente = Einsichten.Segmente(b.segmente.filter { it.k == 0 }.map { app.tryfolio.engine.QuartalsNamen.segment(it.n, I18n.lang == app.tryfolio.data.Lang.DE) to it.w }, b.jahr)
                return@LaunchedEffect
            }
            delay(10_000L)
        }
    }
    val sprache = I18n.lang
    val liste = remember(q.price, q.weekHigh52, q.weekLow52, p.yearly, p.epsHistory, kgv, segmente, abschlussJahre, sprache) {
        Einsichten.alle(
            Einsichten.Lage(q.price, q.weekHigh52, q.weekLow52), kgv, abschlussJahre ?: einsichtJahre(p),
            Einsichten.Quartale(p.epsHistory.map { it.actual to it.estimate }), segmente, EinsichtenFormatierer(preis),
        ).map { Triple(einsichtSatz(it), einsichtTitel(it), einsichtRechnung(it)) }
    }
    if (liste.size < 2) return
    var offen by rememberSaveable(symbol) { mutableStateOf(-1) }
    SectionHeader(Einsichten0812Texte.t("kopf"))
    liste.forEachIndexed { i, (satz, _, _) ->
        MitTrenner(i > 0) {
            Column(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).zeilenKlick(role = Role.Button) { offen = i }.padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(satz, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    // Ruht die SEC und fehlt deshalb der Satz zu den Segmenten, steht der Grund unter den Saetzen
    if (segmente == null) secHinweisLaufend(symbol)?.let { SecHinweisZeile(it) }
    liste.getOrNull(offen)?.let { (_, titel, rechnung) -> MarktInfoBlatt(titel, rechnung) { offen = -1 } }
}
