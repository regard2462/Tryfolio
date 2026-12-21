package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.analystData
import app.tryfolio.cachedAnalysts
import app.tryfolio.data.AssetType
import app.tryfolio.engine.Analystenbilanz
import app.tryfolio.engine.ChartEreignisse
import app.tryfolio.engine.ChartEreignisse.Art
import app.tryfolio.engine.ChartEreignisse.Ereignis
import app.tryfolio.engine.ChartEreignisseZusatz
import app.tryfolio.engine.MarketHours
import app.tryfolio.i18n.ChartEreignisTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.AchtK
import app.tryfolio.market.AchtKAbruf
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.SichereDatei
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate

// Events in the price chart (can be switched on): collecting the events from what the app already loads, and the sheet at the marker.
// The calculation is in engine/ChartEreignisse.kt, the drawing of the markers in ProfiChart.kt (PriceArea).

// What is in the sheet when tapping a marker or a jump day.
internal class EreignisAuswahl(
    val titel: String,
    // Jumps of the selected days with their matching events
    val spruenge: List<Triple<Long, ChartEreignisse.Sprung, List<Ereignis>>>,
    val ereignisse: List<Ereignis>,
    // Day of the last selected candle; events after it are under "Kommende Termine" (upcoming events)
    val kerzenTag: Long = Long.MAX_VALUE,
)

// Text of the row „Wahrscheinlicher Anlass“ (likely trigger): the first n kinds, the rest as „und n weitere“.
internal fun occasionText(anlass: List<Ereignis>, n: Int = 2): String {
    val titel = anlass.map { it.titel }.distinct()
    val kopf = titel.take(n).joinToString(", ") + if (titel.size > n) " " + ChartEreignisTexte.t("mehr", (titel.size - n).toString()) else ""
    return ChartEreignisTexte.t("anlass", kopf)
}

// Selection for the candles indizes: events of these days, plus jumps of these days with their trigger. A jump day without
// a marker shows the events that match it (day before or after).
internal fun selectEvents(
    indizes: List<Int>, kerzenZeiten: List<Long>, proIndex: Map<Int, List<Ereignis>>,
    anlaesse: Map<Int, Pair<ChartEreignisse.Sprung, List<Ereignis>>>,
): EreignisAuswahl? {
    val tage = indizes.sorted()
    if (tage.isEmpty()) return null
    val roh = tage.flatMap { proIndex[it].orEmpty() }
    val sp = tage.mapNotNull { i -> anlaesse[i]?.let { Triple(kerzenZeiten[i], it.first, it.second) } }
    val ereignisse = (roh + sp.flatMap { it.third }).distinct()
    if (ereignisse.isEmpty()) return null
    val von = Fmt.date(kerzenZeiten[tage.first()])
    val bis = Fmt.date(kerzenZeiten[tage.last()])
    val titel = if (von == bis) ChartEreignisTexte.t("titel", von) else ChartEreignisTexte.t("titelBis", von, bis)
    val kerzenTag = Instant.ofEpochMilli(kerzenZeiten[tage.last()]).atZone(MarketHours.zone).toLocalDate().toEpochDay()
    return EreignisAuswahl(titel, sp, ereignisse, kerzenTag)
}

// Events of a security when the switch is on. Uses the page's existing loading paths (insider backfill of the
// markers, 8-K, 13D/13G, analysts, dividends, splits), which cache their responses; without the switch nothing happens.
@Composable
internal fun rememberChartEvents(state: AppState, symbol: String, waehrung: String?, an: Boolean): List<Ereignis> {
    val isin = remember(symbol) { state.isinFor(symbol) }
    val aktie = remember(symbol) { Symbols.typeOf(symbol) == AssetType.STOCK && !app.tryfolio.market.KursQuellen.isExternalSymbol(symbol) }
    val usWert = isUsStock(symbol, waehrung)
    val euInsider = aktie && (app.tryfolio.market.InsiderWelt.placeOffset(symbol, isin) != null ||
        app.tryfolio.market.InsiderWelt.browserOnlyLink(symbol, isin) != null ||
        (!usWert && isin.length == 12 && !isin.startsWith("DE")))
    // As on the security page: fetch the security's insider filings, once per security
    val laedt = reloadMarkers(state, symbol, isin, usWert, euInsider, an, an && aktie)
    var liste by remember(symbol) { mutableStateOf<List<Ereignis>>(emptyList()) }
    LaunchedEffect(symbol, an, laedt) {
        if (!an || laedt) return@LaunchedEffect
        val neu = withTimeoutOrNull(60_000L) { withContext(Dispatchers.Default) { collectEvents(state, symbol, isin, usWert, aktie, erweitert = true) } }
        if (neu != null) liste = neu
    }
    return if (an) liste else emptyList()
}

private fun toIsoDate(s: String?): Long? = s?.takeIf { it.length >= 10 }?.let { runCatching { LocalDate.parse(it.substring(0, 10)).toEpochDay() }.getOrNull() }

private fun dayMillis(ms: Long): Long = Instant.ofEpochMilli(ms).atZone(MarketHours.zone).toLocalDate().toEpochDay()

private fun secIndexUrl(cik: String, accession: String): String =
    "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${accession.replace("-", "")}/$accession-index.htm"

// erweitert: also headlines, the president's posts and events (only the chart, not the page's jump explainer)
internal suspend fun collectEvents(state: AppState, symbol: String, isin: String, usWert: Boolean, aktie: Boolean, erweitert: Boolean = false): List<Ereignis> {
    val aus = ArrayList<Ereignis>()
    val profile = runCatching { state.profileFor(symbol) }.getOrNull()
    val kennung = SecInsider.identifierOf(state.settingsFlow.value.secKontakt)
    val usK = runCatching { state.usTicker(symbol, isin) }.getOrNull()

    if (aktie) {
        // Quarterly results: publication days from the earnings calendar (US), the memoized events and the profile's confirmed date
        val ueberraschung = runCatching { state.nasdaqSurprise(symbol) }.getOrNull().orEmpty()
        val gesehen = HashSet<Long>()
        ueberraschung.forEach { u ->
            if (gesehen.add(u.tag)) aus += Ereignis(u.tag, Art.ZAHLEN, S.eventEarnings, u.prozent?.let { "EPS " + Fmt.signedPct(it, 1) }.orEmpty(), "Nasdaq")
        }
        state.cachedEarningsDays(symbol).forEach { t -> if (gesehen.add(t)) aus += Ereignis(t, Art.ZAHLEN, S.eventEarnings) }
        profile?.takeIf { it.earningsDate in 1..System.currentTimeMillis() && it.quartal?.geschaetzt != true }?.let { p ->
            val t = newYorkEpochDay(p.earningsDate)
            if (gesehen.add(t)) aus += Ereignis(t, Art.ZAHLEN, S.eventEarnings, "", "Yahoo Finance")
        }

        // 8-K: warning signs and acquisitions
        val cikHinweis = state.sec.value?.geschaefte?.firstOrNull { it.k.equals(symbol, true) || (usK != null && it.k.equals(usK, true)) }?.c?.ifBlank { null }
        val achtk = AchtKAbruf.remembered(symbol) ?: if (usWert && kennung != null) {
            val datei = runCatching { SichereDatei(java.io.File(state.store.ordner, "achtk_gelesen.json")) }.getOrNull()
            runCatching { AchtKAbruf.loadFrom(symbol, kennung, cikHinweis, LocalDate.now(java.time.ZoneOffset.UTC), datei) }.getOrNull()
        } else null
        achtk?.let { erg ->
            fun link(accession: String, datei: String) = if (erg.cik.isBlank() || accession.isBlank()) null
                else if (datei.isBlank()) secIndexUrl(erg.cik, accession) else SecInsider.filingArchiveUrl(erg.cik, accession, datei)
            erg.warnzeichen.filter { AchtK.countsMetric(it) }.forEach { w ->
                val t = toIsoDate(w.tag) ?: return@forEach
                val unter = w.detail?.unterart
                val titel = when {
                    unter != null -> S.achtKind(unter.name)
                    w.art == AchtK.Art.FUEHRUNG -> S.achtRole(w.rolle.name)
                    else -> S.achtKind(w.art.name)
                }
                aus += Ereignis(t, Art.WARNZEICHEN, titel, "", "SEC", link(w.accession, w.datei))
            }
            erg.vorgaenge.forEach { v ->
                val t = toIsoDate(v.tag) ?: return@forEach
                aus += Ereignis(t, Art.UEBERNAHME, S.achtKind(v.art.name), v.gegenseite.orEmpty(), "SEC", link(v.accession, v.datei))
            }
        }

        // Insiders: the same source order as the signals (SEC, then BaFin, then the registers of other countries)
        val sec = state.sec.value?.geschaefte?.filter { it.k.equals(symbol, true) || (usK != null && it.k.equals(usK, true)) }.orEmpty()
        val bafin = state.bafin.value?.eigengeschaefte?.filter { (isin.isNotBlank() && it.isin == isin) || it.k == symbol }.orEmpty()
        val welt = state.weltInsider.value[symbol]?.second ?: state.euInsider.value.values.map { d -> d.geschaefte.filter { isin.isNotBlank() && it.isin == isin } }.maxByOrNull { it.size }.orEmpty()
        if (sec.isNotEmpty()) {
            sec.filter { it.wert >= ChartEreignisseQuellen.MIN_WERT_SEC }.groupBy { Triple(it.d, it.kauf, it.p) }.forEach { (k, l) ->
                val t = toIsoDate(k.first) ?: return@forEach
                val gemeldet = l.mapNotNull { toIsoDate(it.f) }.maxOrNull() ?: t
                val erste = l.first()
                aus += Ereignis(
                    t, if (k.second) Art.INSIDER_KAUF else Art.INSIDER_VERKAUF,
                    ChartEreignisTexte.t(if (k.second) "insKauf" else "insVerkauf"),
                    k.third + "  " + Fmt.compactDollar(l.sumOf { it.wert }), "SEC",
                    erste.c.takeIf { it.isNotBlank() && erste.a.isNotBlank() }?.let { secIndexUrl(it, erste.a) }, bekannt = maxOf(t, gemeldet),
                )
            }
        } else if (bafin.isNotEmpty()) {
            bafin.filter { (it.kauf || it.verkauf) && it.i.equals("Aktie", true) && (it.vol ?: 0.0) > 0 }.groupBy { Triple(it.d, it.kauf, it.p) }.forEach { (k, _) ->
                val t = toIsoDate(k.first) ?: return@forEach
                aus += Ereignis(t, if (k.second) Art.INSIDER_KAUF else Art.INSIDER_VERKAUF, ChartEreignisTexte.t(if (k.second) "insKauf" else "insVerkauf"), k.third, "BaFin")
            }
        } else if (welt.isNotEmpty()) {
            welt.filter { (it.kauf || it.verkauf) && it.i.equals("Aktie", true) && it.wert > 0 && it.n >= 10 }.groupBy { Triple(it.d, it.kauf, it.p) }.forEach { (k, _) ->
                val t = toIsoDate(k.first) ?: return@forEach
                aus += Ereignis(t, if (k.second) Art.INSIDER_KAUF else Art.INSIDER_VERKAUF, ChartEreignisTexte.t(if (k.second) "insKauf" else "insVerkauf"), k.third, ChartEreignisTexte.t("quelleInsider"))
            }
        }

        // 13D and 13G: filings of major shareholders on the security (only filings that concern the security itself)
        if (usWert && kennung != null) runCatching { state.loadSecForms(symbol) }
        val eigeneCik = (AchtKAbruf.remembered(symbol)?.cik ?: cikHinweis)?.trimStart('0')
        state.secFormen.value[symbol]?.halter.orEmpty().filter { eigeneCik == null || it.emittentCik.isBlank() || it.emittentCik.trimStart('0') == eigeneCik }.forEach { h ->
            val t = toIsoDate(h.tag) ?: toIsoDate(h.gemeldet) ?: return@forEach
            val zusatz = h.name + if (h.anteil > 0) "  " + Fmt.num(h.anteil, 1) + " %" else ""
            aus += Ereignis(t, Art.GROSSHALTER, ChartEreignisTexte.t(if (h.aktiv) "g13d" else "g13g"), zusatz, "SEC",
                (eigeneCik ?: h.emittentCik).takeIf { it.isNotBlank() && h.a.isNotBlank() }?.let { secIndexUrl(it, h.a) }, bekannt = maxOf(t, toIsoDate(h.gemeldet) ?: t))
        }

        // Analysts: upgrades and downgrades (confirmations and neutral initiations do not count)
        val analysten = cachedAnalysts(symbol) ?: runCatching { state.analystData(symbol, profile?.country) }.getOrNull()
        val ny = java.time.ZoneId.of("America/New_York")
        analysten?.verlauf?.urteile.orEmpty().forEach { u ->
            val r = Analystenbilanz.directionOf(u) ?: return@forEach
            val t = Instant.ofEpochMilli(u.zeit).atZone(ny).toLocalDate().toEpochDay()
            val stufe = Analystenbilanz.levelOf(u.nach)?.let { S.anLevel(it) } ?: u.nach
            aus += Ereignis(t, if (r > 0) Art.ANALYST_HOCH else Art.ANALYST_RUNTER, if (r > 0) S.anHochgestuft else S.anAbgestuft,
                listOf(u.haus, stufe).filter { it.isNotBlank() }.joinToString("  "), "Yahoo Finance")
        }

        // Headlines, the president's posts and events (results, dividend, annual general meeting)
        if (erweitert) aus += extraEvents(state, symbol, usWert, profile, AchtKAbruf.remembered(symbol)?.cik ?: cikHinweis, kennung)
    }

    // Dividends and splits
    if (Symbols.typeOf(symbol).let { it == AssetType.STOCK || it == AssetType.ETF }) {
        runCatching { state.dividendPastPayments(symbol) }.getOrNull().orEmpty().forEach { d ->
            aus += Ereignis(dayMillis(d.exDate), Art.DIVIDENDE, S.eventExDividend, "", "Yahoo Finance")
        }
        runCatching { state.fetchSplits(listOf(symbol)) }
        state.cachedSplits(symbol).orEmpty().forEach { s ->
            aus += Ereignis(dayMillis(s.t), Art.SPLIT, ChartEreignisTexte.t("split"), s.text, "Yahoo Finance")
        }
    }
    return aus.distinctBy { listOf(it.tag, it.art, it.titel, it.zusatz, it.link) }
}

internal object ChartEreignisseQuellen {
    // SEC insider transactions below this value in dollars do not count as an event (tiny amounts, tax sales)
    const val MIN_WERT_SEC = 25_000.0
}

// Sheet with the events of a marker or jump day: title, per jump a row with trigger, then the events with source and link.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EventSheet(auswahl: EreignisAuswahl, onDismiss: () -> Unit) {
    val uri = LocalUriHandler.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val link = LocalSignal.current.link
    val teile = remember(auswahl) { auswahl.ereignisse.partition { !ChartEreignisseZusatz.isComingUp(it, auswahl.kerzenTag) } }
    val sortiert = remember(auswahl) { teile.first.sortedWith(compareByDescending<Ereignis> { it.tag }.thenBy { it.art.ordinal }) }
    val gezeigt = sortiert.take(12)
    val kommende = remember(auswahl) { teile.second.sortedWith(compareBy<Ereignis> { it.tag }.thenBy { it.art.ordinal }) }
    // If there is nothing on the candle date itself but only a future event, "Kommende Termine" is the heading (no empty "Ereignisse am ...")
    val nurKommende = sortiert.isEmpty() && auswahl.spruenge.isEmpty() && kommende.isNotEmpty()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        LazyColumn(Modifier.fillMaxWidth()) {
            item(key = "kopf") {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(if (nurKommende) ChartEreignisTexte.t("kommend") else auswahl.titel, style = MaterialTheme.typography.headlineSmall)
                }
            }
            auswahl.spruenge.forEach { (zeit, s, anlass) ->
                item(key = "sprung-$zeit") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(
                            ChartEreignisTexte.t("bewegung", Fmt.signedPct(s.aenderung * 100, 1)) + "  " + Fmt.date(zeit),
                            style = MaterialTheme.typography.titleSmall,
                            color = if (s.aenderung >= 0) LocalSignal.current.up else LocalSignal.current.down,
                        )
                        Text(occasionText(anlass), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            itemsIndexed(gezeigt, key = { i, e -> "e-$i-${e.tag}-${e.art}" }, contentType = { _, _ -> "ereignis" }) { i, e ->
                WithDivider(i > 0) { EreignisZeile(e, uri, grau, link) }
            }
            if (sortiert.size > gezeigt.size) item(key = "mehr") {
                Text(
                    ChartEreignisTexte.t("mehr", (sortiert.size - gezeigt.size).toString()),
                    style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            if (kommende.isNotEmpty()) {
                if (!nurKommende) item(key = "kommend-kopf") {
                    Text(
                        ChartEreignisTexte.t("kommend"), style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 4.dp),
                    )
                }
                itemsIndexed(kommende, key = { i, e -> "k-$i-${e.tag}-${e.titel}" }, contentType = { _, _ -> "ereignis" }) { i, e ->
                    WithDivider(i > 0) { EreignisZeile(e, uri, grau, link) }
                }
            }
            item(key = "ende") { Spacer(Modifier.height(40.dp)) }
        }
    }
}

// A row in the sheet: title, addition, date with source; tappable with a link.
@Composable
private fun EreignisZeile(e: Ereignis, uri: androidx.compose.ui.platform.UriHandler, grau: androidx.compose.ui.graphics.Color, link: androidx.compose.ui.graphics.Color) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .then(if (e.link != null) Modifier.clickable { runCatching { uri.openUri(e.link) } } else Modifier)
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Text(e.titel, style = MaterialTheme.typography.titleSmall)
        if (e.zusatz.isNotBlank()) Text(e.zusatz, style = MaterialTheme.typography.bodySmall, color = grau)
        val datum = Fmt.date(java.time.LocalDate.ofEpochDay(e.tag).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
        Text(
            listOf(datum, e.quelle).filter { it.isNotBlank() }.joinToString("  "),
            style = MaterialTheme.typography.bodySmall, color = if (e.link != null) link else grau,
        )
    }
}
