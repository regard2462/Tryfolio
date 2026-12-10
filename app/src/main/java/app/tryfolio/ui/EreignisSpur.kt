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
import app.tryfolio.analystenDaten
import app.tryfolio.analystenGemerkt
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

// Ereignisse im Kurschart (zuschaltbar): Sammeln der Ereignisse aus dem, was die App schon laedt, und das Blatt am Marker.
// Die Rechnung steht in engine/ChartEreignisse.kt, das Zeichnen der Marker in ProfiChart.kt (KursFlaeche).

// Was beim Antippen eines Markers oder eines Sprungtags im Blatt steht.
internal class EreignisAuswahl(
    val titel: String,
    // Spruenge der gewaehlten Tage mit ihren passenden Ereignissen
    val spruenge: List<Triple<Long, ChartEreignisse.Sprung, List<Ereignis>>>,
    val ereignisse: List<Ereignis>,
    // Tag der letzten gewaehlten Kerze; Termine dahinter stehen unter "Kommende Termine"
    val kerzenTag: Long = Long.MAX_VALUE,
)

// Text der Zeile „Wahrscheinlicher Anlass“: die ersten n Arten, der Rest als „und n weitere“.
internal fun anlassText(anlass: List<Ereignis>, n: Int = 2): String {
    val titel = anlass.map { it.titel }.distinct()
    val kopf = titel.take(n).joinToString(", ") + if (titel.size > n) " " + ChartEreignisTexte.t("mehr", (titel.size - n).toString()) else ""
    return ChartEreignisTexte.t("anlass", kopf)
}

// Auswahl zu den Kerzen indizes: Ereignisse dieser Tage, dazu Spruenge dieser Tage mit ihrem Anlass. Ein Sprungtag ohne
// Marker zeigt die Ereignisse, die zu ihm passen (Tag davor oder danach).
internal fun ereignisAuswahl(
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

// Ereignisse eines Werts, wenn der Schalter an ist. Nutzt die vorhandenen Ladewege der Seite (Insider-Nachladen der
// Marker, 8-K, 13D/13G, Analysten, Dividenden, Splits), die ihre Antworten zwischenspeichern; ohne Schalter geschieht nichts.
@Composable
internal fun rememberChartEreignisse(state: AppState, symbol: String, waehrung: String?, an: Boolean): List<Ereignis> {
    val isin = remember(symbol) { state.isinFor(symbol) }
    val aktie = remember(symbol) { Symbols.typeOf(symbol) == AssetType.STOCK && !app.tryfolio.market.KursQuellen.istExtern(symbol) }
    val usWert = istUsAktie(symbol, waehrung)
    val euInsider = aktie && (app.tryfolio.market.InsiderWelt.ort(symbol, isin) != null ||
        app.tryfolio.market.InsiderWelt.nurBrowser(symbol, isin) != null ||
        (!usWert && isin.length == 12 && !isin.startsWith("DE")))
    // Wie auf der Wertpapierseite: Insider-Meldungen des Werts nachholen, je Wert einmal
    val laedt = markerNachladen(state, symbol, isin, usWert, euInsider, an, an && aktie)
    var liste by remember(symbol) { mutableStateOf<List<Ereignis>>(emptyList()) }
    LaunchedEffect(symbol, an, laedt) {
        if (!an || laedt) return@LaunchedEffect
        val neu = withTimeoutOrNull(60_000L) { withContext(Dispatchers.Default) { ereignisseSammeln(state, symbol, isin, usWert, aktie, erweitert = true) } }
        if (neu != null) liste = neu
    }
    return if (an) liste else emptyList()
}

private fun tagIso(s: String?): Long? = s?.takeIf { it.length >= 10 }?.let { runCatching { LocalDate.parse(it.substring(0, 10)).toEpochDay() }.getOrNull() }

private fun tagMs(ms: Long): Long = Instant.ofEpochMilli(ms).atZone(MarketHours.zone).toLocalDate().toEpochDay()

private fun sekIndex(cik: String, accession: String): String =
    "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${accession.replace("-", "")}/$accession-index.htm"

// erweitert: auch Schlagzeilen, Beitraege des Praesidenten und Termine (nur der Chart, nicht der Sprung-Erklaerer der Seite)
internal suspend fun ereignisseSammeln(state: AppState, symbol: String, isin: String, usWert: Boolean, aktie: Boolean, erweitert: Boolean = false): List<Ereignis> {
    val aus = ArrayList<Ereignis>()
    val profile = runCatching { state.profileFor(symbol) }.getOrNull()
    val kennung = SecInsider.kennung(state.settingsFlow.value.secKontakt)
    val usK = runCatching { state.usKuerzel(symbol, isin) }.getOrNull()

    if (aktie) {
        // Quartalszahlen: Tage der Veroeffentlichung aus dem Ergebniskalender (US), den gemerkten Terminen und dem bestaetigten Termin des Profils
        val ueberraschung = runCatching { state.nasdaqUeberraschung(symbol) }.getOrNull().orEmpty()
        val gesehen = HashSet<Long>()
        ueberraschung.forEach { u ->
            if (gesehen.add(u.tag)) aus += Ereignis(u.tag, Art.ZAHLEN, S.eventEarnings, u.prozent?.let { "EPS " + Fmt.signedPct(it, 1) }.orEmpty(), "Nasdaq")
        }
        state.zahlentageGemerkt(symbol).forEach { t -> if (gesehen.add(t)) aus += Ereignis(t, Art.ZAHLEN, S.eventEarnings) }
        profile?.takeIf { it.earningsDate in 1..System.currentTimeMillis() && it.quartal?.geschaetzt != true }?.let { p ->
            val t = nyTagVon(p.earningsDate)
            if (gesehen.add(t)) aus += Ereignis(t, Art.ZAHLEN, S.eventEarnings, "", "Yahoo Finance")
        }

        // 8-K: Warnzeichen und Uebernahmen
        val cikHinweis = state.sec.value?.geschaefte?.firstOrNull { it.k.equals(symbol, true) || (usK != null && it.k.equals(usK, true)) }?.c?.ifBlank { null }
        val achtk = AchtKAbruf.gemerkt(symbol) ?: if (usWert && kennung != null) {
            val datei = runCatching { SichereDatei(java.io.File(state.store.ordner, "achtk_gelesen.json")) }.getOrNull()
            runCatching { AchtKAbruf.laden(symbol, kennung, cikHinweis, LocalDate.now(java.time.ZoneOffset.UTC), datei) }.getOrNull()
        } else null
        achtk?.let { erg ->
            fun link(accession: String, datei: String) = if (erg.cik.isBlank() || accession.isBlank()) null
                else if (datei.isBlank()) sekIndex(erg.cik, accession) else SecInsider.archivAdresse(erg.cik, accession, datei)
            erg.warnzeichen.filter { AchtK.zaehlt(it) }.forEach { w ->
                val t = tagIso(w.tag) ?: return@forEach
                val unter = w.detail?.unterart
                val titel = when {
                    unter != null -> S.achtArt(unter.name)
                    w.art == AchtK.Art.FUEHRUNG -> S.achtRolle(w.rolle.name)
                    else -> S.achtArt(w.art.name)
                }
                aus += Ereignis(t, Art.WARNZEICHEN, titel, "", "SEC", link(w.accession, w.datei))
            }
            erg.vorgaenge.forEach { v ->
                val t = tagIso(v.tag) ?: return@forEach
                aus += Ereignis(t, Art.UEBERNAHME, S.achtArt(v.art.name), v.gegenseite.orEmpty(), "SEC", link(v.accession, v.datei))
            }
        }

        // Insider: dieselbe Quellenfolge wie die Signale (SEC, dann BaFin, dann die Register weiterer Laender)
        val sec = state.sec.value?.geschaefte?.filter { it.k.equals(symbol, true) || (usK != null && it.k.equals(usK, true)) }.orEmpty()
        val bafin = state.bafin.value?.eigengeschaefte?.filter { (isin.isNotBlank() && it.isin == isin) || it.k == symbol }.orEmpty()
        val welt = state.weltInsider.value[symbol]?.second ?: state.euInsider.value.values.map { d -> d.geschaefte.filter { isin.isNotBlank() && it.isin == isin } }.maxByOrNull { it.size }.orEmpty()
        if (sec.isNotEmpty()) {
            sec.filter { it.wert >= ChartEreignisseQuellen.MIN_WERT_SEC }.groupBy { Triple(it.d, it.kauf, it.p) }.forEach { (k, l) ->
                val t = tagIso(k.first) ?: return@forEach
                val gemeldet = l.mapNotNull { tagIso(it.f) }.maxOrNull() ?: t
                val erste = l.first()
                aus += Ereignis(
                    t, if (k.second) Art.INSIDER_KAUF else Art.INSIDER_VERKAUF,
                    ChartEreignisTexte.t(if (k.second) "insKauf" else "insVerkauf"),
                    k.third + "  " + Fmt.dollarKompakt(l.sumOf { it.wert }), "SEC",
                    erste.c.takeIf { it.isNotBlank() && erste.a.isNotBlank() }?.let { sekIndex(it, erste.a) }, bekannt = maxOf(t, gemeldet),
                )
            }
        } else if (bafin.isNotEmpty()) {
            bafin.filter { (it.kauf || it.verkauf) && it.i.equals("Aktie", true) && (it.vol ?: 0.0) > 0 }.groupBy { Triple(it.d, it.kauf, it.p) }.forEach { (k, _) ->
                val t = tagIso(k.first) ?: return@forEach
                aus += Ereignis(t, if (k.second) Art.INSIDER_KAUF else Art.INSIDER_VERKAUF, ChartEreignisTexte.t(if (k.second) "insKauf" else "insVerkauf"), k.third, "BaFin")
            }
        } else if (welt.isNotEmpty()) {
            welt.filter { (it.kauf || it.verkauf) && it.i.equals("Aktie", true) && it.wert > 0 && it.n >= 10 }.groupBy { Triple(it.d, it.kauf, it.p) }.forEach { (k, _) ->
                val t = tagIso(k.first) ?: return@forEach
                aus += Ereignis(t, if (k.second) Art.INSIDER_KAUF else Art.INSIDER_VERKAUF, ChartEreignisTexte.t(if (k.second) "insKauf" else "insVerkauf"), k.third, ChartEreignisTexte.t("quelleInsider"))
            }
        }

        // 13D und 13G: Meldungen von Grossaktionaeren zum Wert (nur Meldungen, die den Wert selbst betreffen)
        if (usWert && kennung != null) runCatching { state.secFormenLaden(symbol) }
        val eigeneCik = (AchtKAbruf.gemerkt(symbol)?.cik ?: cikHinweis)?.trimStart('0')
        state.secFormen.value[symbol]?.halter.orEmpty().filter { eigeneCik == null || it.emittentCik.isBlank() || it.emittentCik.trimStart('0') == eigeneCik }.forEach { h ->
            val t = tagIso(h.tag) ?: tagIso(h.gemeldet) ?: return@forEach
            val zusatz = h.name + if (h.anteil > 0) "  " + Fmt.num(h.anteil, 1) + " %" else ""
            aus += Ereignis(t, Art.GROSSHALTER, ChartEreignisTexte.t(if (h.aktiv) "g13d" else "g13g"), zusatz, "SEC",
                (eigeneCik ?: h.emittentCik).takeIf { it.isNotBlank() && h.a.isNotBlank() }?.let { sekIndex(it, h.a) }, bekannt = maxOf(t, tagIso(h.gemeldet) ?: t))
        }

        // Analysten: Hoch- und Abstufungen (Bestaetigungen und neutrale Erstbewertungen zaehlen nicht)
        val analysten = analystenGemerkt(symbol) ?: runCatching { state.analystenDaten(symbol, profile?.country) }.getOrNull()
        val ny = java.time.ZoneId.of("America/New_York")
        analysten?.verlauf?.urteile.orEmpty().forEach { u ->
            val r = Analystenbilanz.richtung(u) ?: return@forEach
            val t = Instant.ofEpochMilli(u.zeit).atZone(ny).toLocalDate().toEpochDay()
            val stufe = Analystenbilanz.stufe(u.nach)?.let { S.anStufe(it) } ?: u.nach
            aus += Ereignis(t, if (r > 0) Art.ANALYST_HOCH else Art.ANALYST_RUNTER, if (r > 0) S.anHochgestuft else S.anAbgestuft,
                listOf(u.haus, stufe).filter { it.isNotBlank() }.joinToString("  "), "Yahoo Finance")
        }

        // Schlagzeilen, Beitraege des Praesidenten und Termine (Zahlen, Dividende, Hauptversammlung)
        if (erweitert) aus += zusatzEreignisse(state, symbol, usWert, profile, AchtKAbruf.gemerkt(symbol)?.cik ?: cikHinweis, kennung)
    }

    // Dividenden und Splits
    if (Symbols.typeOf(symbol).let { it == AssetType.STOCK || it == AssetType.ETF }) {
        runCatching { state.dividendenVerlauf(symbol) }.getOrNull().orEmpty().forEach { d ->
            aus += Ereignis(tagMs(d.exDate), Art.DIVIDENDE, S.eventExDividend, "", "Yahoo Finance")
        }
        runCatching { state.splitsHolen(listOf(symbol)) }
        state.splitsGemerkt(symbol).orEmpty().forEach { s ->
            aus += Ereignis(tagMs(s.t), Art.SPLIT, ChartEreignisTexte.t("split"), s.text, "Yahoo Finance")
        }
    }
    return aus.distinctBy { listOf(it.tag, it.art, it.titel, it.zusatz, it.link) }
}

internal object ChartEreignisseQuellen {
    // Insidergeschaefte der SEC unter diesem Wert in Dollar gelten nicht als Ereignis (Kleinstbetraege, Steuerverkaeufe)
    const val MIN_WERT_SEC = 25_000.0
}

// Blatt mit den Ereignissen eines Markers oder Sprungtags: Titel, je Sprung eine Zeile mit Anlass, dann die Ereignisse mit Quelle und Link.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EreignisBlatt(auswahl: EreignisAuswahl, onDismiss: () -> Unit) {
    val uri = LocalUriHandler.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val link = LocalSignal.current.link
    val teile = remember(auswahl) { auswahl.ereignisse.partition { !ChartEreignisseZusatz.kommend(it, auswahl.kerzenTag) } }
    val sortiert = remember(auswahl) { teile.first.sortedWith(compareByDescending<Ereignis> { it.tag }.thenBy { it.art.ordinal }) }
    val gezeigt = sortiert.take(12)
    val kommende = remember(auswahl) { teile.second.sortedWith(compareBy<Ereignis> { it.tag }.thenBy { it.art.ordinal }) }
    // Steht am Kerzendatum selbst nichts, sondern nur ein kuenftiger Termin, ist "Kommende Termine" die Ueberschrift (kein leeres "Ereignisse am ...")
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
                        Text(anlassText(anlass), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            itemsIndexed(gezeigt, key = { i, e -> "e-$i-${e.tag}-${e.art}" }, contentType = { _, _ -> "ereignis" }) { i, e ->
                MitTrenner(i > 0) { EreignisZeile(e, uri, grau, link) }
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
                    MitTrenner(i > 0) { EreignisZeile(e, uri, grau, link) }
                }
            }
            item(key = "ende") { Spacer(Modifier.height(40.dp)) }
        }
    }
}

// Eine Zeile im Blatt: Titel, Zusatz, Datum mit Quelle; mit Link tippbar.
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
