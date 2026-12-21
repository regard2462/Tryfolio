package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.companyStory
import app.tryfolio.storedCompanyStory
import app.tryfolio.i18n.GeschichteTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Zusatz083Texte
import app.tryfolio.engine.IndexZugehoerigkeit
import androidx.compose.runtime.mutableStateOf
import app.tryfolio.market.AchtK
import app.tryfolio.market.AchtKAbruf
import app.tryfolio.market.FirmaGeschichte
import app.tryfolio.market.FirmaGeschichte.Art
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.time.YearMonth

// Company history as a timeline (security page, background): founding, IPO, acquisitions, names, tickers,
// headquarters, splits, CEO and insolvency. The card only loads once the background is open; without events the
// section is omitted. The newest entries are shown, older ones are collapsed. Events with an exact day show the
// price reaction of that day from the available price data.
@Composable
internal fun CompanyHistoryCard(state: AppState, symbol: String, name: String, merker: SeitenMerker? = null) {
    var daten by remembered<FirmaGeschichte.Daten?>(merker, "geschichte/daten") { null }
    var kerzen by remembered<List<Candle>>(merker, "geschichte/kerzen") { emptyList() }
    var geladen by remembered(merker, "geschichte/geladen") { false }
    var indexListe by remembered<List<FirmaGeschichte.Ereignis>>(merker, "geschichte/index") { emptyList() }
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    // The 8-K filings come from the fetch of the „Uebernahmen“ (Acquisitions) card; when they arrive the timeline is recomputed
    val achtK by AchtKAbruf.schwere.collectAsStateWithLifecycle()
    val achtStand = achtK[symbol]
    val deutsch = I18n.lang == Lang.DE
    LaunchedEffect(symbol, settings.secKontakt, deutsch) {
        val lade: suspend CoroutineScope.() -> Unit = {
            try {
                if (daten == null) daten = withContext(Dispatchers.IO) { state.storedCompanyStory(symbol) }
                indexListe = withContext(Dispatchers.IO) { indexEventsFromLists(symbol) }
                val neu = state.companyStory(symbol, name)
                if (neu != null) daten = neu
                if (daten?.ereignisse?.any { it.taggenau } == true) kerzen = state.totalReturnHistory(symbol)
            } finally {
                if (isActive) geladen = true
            }
        }
        if (geladen) return@LaunchedEffect
        if (merker != null) merker.fetchUntilDone("geschichte", { geladen }, lade) else lade()
    }
    val alle = remember(daten, achtStand, indexListe) {
        val d = daten
        val acht = AchtKAbruf.remembered(symbol)?.let { FirmaGeschichte.eventsFromEightK(it) }.orEmpty()
        val roh = d?.ereignisse.orEmpty() + acht + indexListe
        if (roh.isEmpty()) emptyList() else FirmaGeschichte.mergeEntries(IndexZugehoerigkeit.tidyUp(roh), emptyList())
    }
    val modell = remember(alle, kerzen, deutsch) { if (alle.isEmpty()) null else companyHistoryModel(alle, kerzen) }
    ModelOutput(merker, "geschichte", modell)
    if (modell != null) {
        val quellen = buildList {
            if (alle.any { it.link.contains("wikidata.org") }) add(QuelleLink(GeschichteTexte.t("quelleWikidata"), "https://www.wikidata.org/wiki/Wikidata:Licensing"))
            if (alle.any { it.link.contains("sec.gov") }) add(QuelleLink(GeschichteTexte.t("quelleSec"), "https://www.sec.gov/edgar/search/"))
            if (alle.any { it.link == IndexZugehoerigkeit.QUELLE_SP500 }) add(QuelleLink(Zusatz083Texte.t("idx.quelleSp500"), IndexZugehoerigkeit.QUELLE_SP500))
            if (alle.any { it.link == IndexZugehoerigkeit.QUELLE_NASDAQ100 }) add(QuelleLink(Zusatz083Texte.t("idx.quelleNdx"), IndexZugehoerigkeit.QUELLE_NASDAQ100))
        }
        ReportSources(*quellen.toTypedArray())
    }
}

// Inclusion in S&P 500 and Nasdaq-100 from the bundled lists; without a readable file empty
private fun indexEventsFromLists(symbol: String): List<FirmaGeschichte.Ereignis> = runCatching {
    listOfNotNull(
        IndexZugehoerigkeit.eventFromList(app.tryfolio.market.Daten.text("indizes/sp500_mitglieder.json"), IndexZugehoerigkeit.SP500, symbol, IndexZugehoerigkeit.QUELLE_SP500),
        IndexZugehoerigkeit.eventFromList(app.tryfolio.market.Daten.text("indizes/ndx100_mitglieder.json"), IndexZugehoerigkeit.NASDAQ100, symbol, IndexZugehoerigkeit.QUELLE_NASDAQ100),
    )
}.getOrDefault(emptyList())

private fun historyDateText(tag: String): String = when (tag.length) {
    4 -> tag
    7 -> runCatching { Fmt.monthYear(YearMonth.parse(tag)) }.getOrDefault(tag)
    else -> app.tryfolio.engine.Runde10a.isoDayNoon(tag)?.let { Fmt.date(it) } ?: tag
}

private fun companyHistoryModel(alle: List<FirmaGeschichte.Ereignis>, kerzen: List<Candle>): ListenModell {
    val kern = FirmaGeschichte.coreOf(alle)
    val teile = ArrayList<KernTeil>()
    kern.gegruendet?.let { teile += KernTeil(GeschichteTexte.t("kern.gegruendet", it.toString())) }
    kern.boersengang?.let { teile += KernTeil(GeschichteTexte.t("kern.boersengang", it.toString())) }
    if (kern.uebernahmen > 0) teile += KernTeil(if (kern.uebernahmen == 1) GeschichteTexte.t("kern.uebernahme.1") else GeschichteTexte.t("kern.uebernahme.n", kern.uebernahmen.toString()))
    if (teile.isEmpty()) {
        val seit = alle.minByOrNull { FirmaGeschichte.sortableDate(it.tag) }?.jahr ?: 0
        teile += KernTeil(GeschichteTexte.t("kern.n", alle.size.toString(), seit.toString()))
    }
    val reaktionen = HashMap<Int, Double>()
    if (kerzen.isNotEmpty()) alle.forEachIndexed { i, e -> if (e.taggenau) AchtK.marketReaction(kerzen, e.tag)?.let { reaktionen[i] = it.tag0 } }
    return ListenModell(
        titel = GeschichteTexte.t("titel"), gross = true, kern = KernZeile(teile),
        info = GeschichteTexte.t("info"), immerZu = true, kappe = FirmaGeschichte.ZUERST, schlussPfeil = true,
        zeilen = alle.mapIndexed { i, e ->
            ZeilenDaten("${e.art.name}-${e.tag}-$i") { TimelineEventRow(e, reaktionen[i]) }
        },
    )
}

private class Zeilentext(val titel: String, val details: List<String>)

private fun historyRowText(e: FirmaGeschichte.Ereignis): Zeilentext = when (e.art) {
    Art.SPLIT -> Zeilentext(GeschichteTexte.t(if (e.b == "REVERSE") "REVERSE" else "SPLIT", e.a), emptyList())
    Art.DEAL_ANGEKUENDIGT, Art.DEAL_ANGEBOT, Art.DEAL_ABGESCHLOSSEN -> Zeilentext(
        GeschichteTexte.t(e.art.name),
        listOfNotNull(
            e.a.takeIf { it.isNotBlank() }?.let { GeschichteTexte.t("gegenseite", it) },
            e.b.toDoubleOrNull()?.let { GeschichteTexte.t("preis", Fmt.price(it, "$")) },
        ),
    )
    Art.FUEHRUNG -> Zeilentext(S.achtRole(e.b), listOfNotNull(e.a.takeIf { it.isNotBlank() }))
    Art.INSOLVENZ -> Zeilentext(GeschichteTexte.t("INSOLVENZ"), listOfNotNull(e.a.toIntOrNull()?.takeIf { it > 0 }?.let { GeschichteTexte.t("chapter", it.toString()) }))
    Art.INDEX_AUFNAHME -> Zeilentext(Zusatz083Texte.t("idx.auf", e.a), emptyList())
    Art.INDEX_STREICHUNG -> Zeilentext(Zusatz083Texte.t("idx.weg", e.a), emptyList())
    else -> Zeilentext(GeschichteTexte.t(e.art.name, e.a, e.b), emptyList())
}

// A line of the timeline: date on the left on one line, line with dot, on the right description, price reaction and source
@Composable
private fun TimelineEventRow(e: FirmaGeschichte.Ereignis, reaktion: Double?) {
    val linie = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    val punkt = MaterialTheme.colorScheme.primary
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val links = appLinks()
    val z = historyRowText(e)
    // Index: tapping explains the line, otherwise it opens the source
    val indexZeile = IndexZugehoerigkeit.isIndexKind(e.art)
    var erklaert by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .then(
                when {
                    indexZeile -> Modifier.clickable { erklaert = !erklaert }
                    e.link.isNotBlank() -> Modifier.clickable { links.openUri(e.link) }
                    else -> Modifier
                },
            )
            .padding(horizontal = 20.dp),
    ) {
        Text(
            historyDateText(e.tag), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false,
            modifier = Modifier.width(84.dp).padding(top = 11.dp),
        )
        Box(
            Modifier.width(18.dp).fillMaxHeight().drawBehind {
                val x = size.width / 2f
                drawLine(linie, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
                drawCircle(punkt, 4.dp.toPx(), Offset(x, 17.dp.toPx()))
            },
        )
        Column(Modifier.weight(1f).padding(start = 8.dp, top = 8.dp, bottom = 10.dp)) {
            Text(z.titel, style = MaterialTheme.typography.titleSmall)
            z.details.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = grau) }
            if (indexZeile && erklaert) Text(Zusatz083Texte.t("idx.erkl", e.a), style = MaterialTheme.typography.bodySmall, color = grau)
            if (reaktion != null) {
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(GeschichteTexte.t("kurs"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.weight(1f))
                    ChangeValue(reaktion, Fmt.signedPct(reaktion, 1), style = MaterialTheme.typography.bodySmall, triangleWidth = 8.dp)
                }
            }
        }
    }
}
