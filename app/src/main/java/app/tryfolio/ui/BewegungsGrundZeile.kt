package app.tryfolio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Range
import app.tryfolio.engine.BewegungsGrund
import app.tryfolio.engine.ChartEreignisse
import app.tryfolio.engine.MarketHours
import app.tryfolio.i18n.Bewegung0812Texte
import app.tryfolio.i18n.I18n
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Rss
import app.tryfolio.market.Wichtig
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// [0.88] Eine Zeile unter dem Kurs der Wertpapierseite: Bei einer ungewoehnlichen Tagesbewegung steht der wahrscheinlichste Anlass
// da (Quartalszahlen, 8-K, Analystenaenderung, Grossaktionaer, Schlagzeile); ein Tipp oeffnet die Liste mit Regel und Rang. Der
// Sprung kommt aus den Tageskerzen (ChartEreignisse.sprunge), die Ereignisse aus derselben Sammlung wie die Marker im Chart
// (ereignisseSammeln); sie wird erst abgerufen, wenn der letzte Handelstag wirklich ein Sprung ist. Regel in engine/BewegungsGrund.kt.

private class BewegungsDaten(val tage: LongArray, val schluss: DoubleArray, val kandidaten: List<BewegungsGrund.Kandidat>)

private suspend fun bewegungsDaten(state: AppState, symbol: String, isin: String, usWert: Boolean): BewegungsDaten? {
    val kerzen = state.market.candles(symbol, Range.Y1).filter { it.close > 0.0 }
    if (kerzen.size < ChartEreignisse.MIN_HISTORIE + 2) return null
    val tage = LongArray(kerzen.size) { Instant.ofEpochMilli(kerzen[it].t).atZone(MarketHours.zone).toLocalDate().toEpochDay() }
    val schluss = DoubleArray(kerzen.size) { kerzen[it].close }
    if (BewegungsGrund.letzterSprung(tage, schluss) == null) return BewegungsDaten(tage, schluss, emptyList())
    val ereignisse = withTimeoutOrNull(25_000L) { ereignisseSammeln(state, symbol, isin, usWert, true) }.orEmpty()
    return BewegungsDaten(tage, schluss, BewegungsGrund.ausEreignissen(ereignisse))
}

// Schlagzeilen der Seite als Kandidaten: Tag in New York, nach 16 Uhr schon der naechste Handelstag
private fun schlagzeilen(news: List<MarketApi.NewsItem>): List<BewegungsGrund.Kandidat> = news.mapNotNull { n ->
    if (n.published <= 0L) return@mapNotNull null
    val e = Rss.Eintrag(titel = n.title, link = n.link, zeit = n.published, zusammenfassung = n.summary, quelle = n.source)
    val punkte = Wichtig.bewerten(e).punkte
    val tag = nyTagVon(n.published) + if (nyStundeVon(n.published) >= 16) 1L else 0L
    BewegungsGrund.ausSchlagzeile(n.title, tag, punkte, Wichtig.SCHWELLE, n.source, n.link)
}

private fun bezeichnung(k: BewegungsGrund.Kandidat): String = when (k.art) {
    BewegungsGrund.Art.MELDUNG, BewegungsGrund.Art.MELDUNG_WICHTIG -> Bewegung0812Texte.t("art." + k.art.name)
    else -> k.titel + k.zusatz.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
}

private fun blattText(e: BewegungsGrund.Erklaerung): String {
    val ms = LocalDate.ofEpochDay(e.tag).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val kopf = Bewegung0812Texte.t(
        "blatt.kopf", Fmt.signedPct(e.sprung.aenderung * 100.0, 1).replace(' ', ' '), Fmt.date(ms), Fmt.num(e.sprung.vielfaches, 1),
        Fmt.pct(e.streuung * 100.0, 1).replace(' ', ' '),
    )
    val liste = if (e.gruende.isEmpty()) Bewegung0812Texte.t("blatt.keine") else
        Bewegung0812Texte.t("blatt.liste") + "\n" + e.gruende.mapIndexed { i, g ->
            val k = g.kandidat
            val kern = if (k.art == BewegungsGrund.Art.MELDUNG || k.art == BewegungsGrund.Art.MELDUNG_WICHTIG) k.titel else bezeichnung(k)
            val tag = Bewegung0812Texte.t(if (g.abstand == 0) "blatt.tag0" else "blatt.tag1")
            "${i + 1}. " + listOf(kern, k.quelle, tag).filter { it.isNotBlank() }.joinToString("  ")
        }.joinToString("\n")
    return kopf + "\n\n" + liste + "\n\n" + Bewegung0812Texte.t("blatt.regel")
}

@Composable
internal fun BewegungsGrundZeile(state: AppState, symbol: String, waehrung: String?, news: List<MarketApi.NewsItem>) {
    val isin = remember(symbol) { state.isinFor(symbol) }
    val usWert = istUsAktie(symbol, waehrung)
    var daten by remember(symbol) { mutableStateOf<BewegungsDaten?>(null) }
    LaunchedEffect(symbol) {
        daten = withContext(Dispatchers.Default) { runCatching { bewegungsDaten(state, symbol, isin, usWert) }.getOrNull() }
    }
    val sprache = I18n.lang
    val erg = remember(daten, news, sprache) { daten?.let { d -> BewegungsGrund.erklaeren(d.tage, d.schluss, d.kandidaten + schlagzeilen(news)) } } ?: return
    var offen by rememberSaveable(symbol) { mutableStateOf(false) }
    val faktor = Fmt.num(erg.sprung.vielfaches, 1)
    val zeile = erg.gruende.firstOrNull()?.let { g ->
        val erste = bezeichnung(g.kandidat)
        Bewegung0812Texte.t("zeile.mit", faktor, if (erg.gruende.size > 1) Bewegung0812Texte.t("zeile.mehr", erste, (erg.gruende.size - 1).toString()) else erste)
    } ?: Bewegung0812Texte.t("zeile.ohne", faktor)
    Text(
        zeile, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.textKlick(0.dp) { offen = true }.padding(top = 4.dp),
    )
    if (offen) MarktInfoBlatt(Bewegung0812Texte.t("blatt.titel"), blattText(erg)) { offen = false }
}
