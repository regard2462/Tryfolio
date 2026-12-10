package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import app.tryfolio.market.Catalog
import app.tryfolio.i18n.Runde4Texte
import app.tryfolio.i18n.Runde7Texte
import app.tryfolio.i18n.Runde7bTexte
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.items
import kotlinx.coroutines.launch
import app.tryfolio.engine.NportBestand
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.BoxWithConstraints
import app.tryfolio.AppState
import app.tryfolio.engine.Beitraege
import app.tryfolio.engine.Durchschau
import app.tryfolio.engine.HeatmapBeschriftung
import app.tryfolio.engine.Komponenten
import app.tryfolio.i18n.EtfAnbieterTexte
import app.tryfolio.i18n.EtfTexte
import app.tryfolio.market.Symbols
import app.tryfolio.engine.KurszielLage
import app.tryfolio.engine.WatchBreite
import app.tryfolio.i18n.S
import kotlin.math.abs

// Bausteine (0.76): Beitraege zur Tagesbewegung bei ETFs und Indizes, Kursziel-Spanne der Analysten und
// Breite der Watchlist.

@Composable
private fun farbeFuer(v: Double): androidx.compose.ui.graphics.Color {
    val signal = LocalSignal.current
    return when {
        v > 0.0005 -> signal.up
        v < -0.0005 -> signal.down
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

// Breiten der beiden Zahlenspalten der Komponentenliste (Gewicht und Aenderung heute), gleich in Kopf und Zeile.
// Mindestbreite plus gemessene Breite von Kopftext und Beispielwert, damit bei grosser Schrift nichts abgeschnitten wird.
internal val GEWICHT_SPALTE = 60.dp
internal val AENDERUNG_SPALTE = 72.dp

@Composable
internal fun zahlenSpalten(): Pair<androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp> {
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val d = androidx.compose.ui.platform.LocalDensity.current
    val kopf = MaterialTheme.typography.labelMedium
    val wert = MaterialTheme.typography.bodyMedium
    val g = app.tryfolio.i18n.Runde15Texte.t("etf.gewicht")
    val a = app.tryfolio.i18n.Runde15Texte.t("etf.aenderung")
    return remember(d.density, d.fontScale, g, a, kopf, wert) {
        fun px(t: String, s: androidx.compose.ui.text.TextStyle) = messer.measure(t, s, softWrap = false).size.width
        with(d) {
            val gb = maxOf(px(g, kopf), px("00,00 %", wert)).toDp() + 2.dp
            val ab = maxOf(px(a, kopf).toDp(), px("0,00 %", wert).toDp() + 20.dp) + 2.dp
            maxOf(GEWICHT_SPALTE, gb) to maxOf(AENDERUNG_SPALTE, ab)
        }
    }
}

// Eine Zeile je Komponente: Logo, Name (bricht an Wortgrenzen um, nie abgeschnitten), rechts die Tagesaenderung mit
// gezeichnetem Dreieck. Gewicht und Beitrag zeigt die Heatmap darueber (Flaeche und Farbe). trenner: feine Linie oben.
@Composable
internal fun KomponentenZeile(state: AppState, e: Komponenten.Komponente, trenner: Boolean, mitGewicht: Boolean = false, onClick: (() -> Unit)? = null) {
    val (gewichtBreite, aenderungBreite) = zahlenSpalten()
    Column(Modifier.fillMaxWidth()) {
        if (trenner) Trennlinie(
            Modifier.padding(horizontal = 20.dp), thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        )
        Row(
            Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InstrumentLogo(state, e.symbol.ifBlank { e.name }, e.name, size = 28)
            Spacer(Modifier.width(12.dp))
            NamenText(e.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            // Gewicht im Fonds in fester Spalte vor der Aenderung von heute (die Kopfzeile nennt beide Spalten)
            if (mitGewicht) {
                Text(
                    Fmt.pct(e.anteil * 100.0, 2), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(gewichtBreite),
                )
                Spacer(Modifier.width(12.dp))
            }
            val a = e.aenderung
            androidx.compose.foundation.layout.Box(if (mitGewicht) Modifier.width(aenderungBreite) else Modifier, contentAlignment = Alignment.CenterEnd) {
                if (a != null) MetricValue(a, Fmt.pct(abs(a), 2), style = MaterialTheme.typography.bodyMedium)
                else Text("–", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
    }
}

// Mitglieder eines Index mit Gewicht nach Boersenwert und Tagesaenderung, nach Gewicht sortiert. Im Merker der Seite:
// Beim Zurueckscrollen wird nichts neu geholt und gerechnet. Ohne Mitglieder im Katalog bleibt die Liste leer.
@Composable
internal fun indexKomponentenLaden(state: AppState, symbol: String, merker: SeitenMerker): List<Komponenten.Komponente> {
    val schluessel = Beitraege.indexSchluessel(symbol)
    var liste by gemerkt<List<Komponenten.Komponente>>(merker, "index/komponenten") { emptyList() }
    LaunchedEffect(symbol) {
        if (schluessel == null || liste.isNotEmpty()) return@LaunchedEffect
        val w = runCatching { state.heatmap(schluessel) }.getOrDefault(emptyList()).filter { it.aenderung != null && it.gewicht > 0 }
        val anteile = Beitraege.normiert(w.map { it.gewicht })
        liste = Komponenten.sortiert(w.mapIndexed { i, h -> Komponenten.Komponente(h.symbol, h.name, anteile[i], h.aenderung) })
    }
    return liste
}

// Bestand eines ETFs (Positionen, Branchen, Anlageklassen); null, solange er nicht da ist oder es keinen gibt.
@Composable
internal fun etfBestandLaden(state: AppState, symbol: String, merker: SeitenMerker): Durchschau.Bestand? {
    var bestand by gemerkt<Durchschau.Bestand?>(merker, "etf/bestand") { null }
    var geholt by gemerkt(merker, "etf/geholt") { false }
    LaunchedEffect(symbol) {
        if (geholt) return@LaunchedEffect
        bestand = state.etfBestand(symbol)
        geholt = true
    }
    return bestand
}

// Positionen eines ETFs mit der Tagesaenderung ihres Bestands, nach Anteil sortiert; ohne Kurs bleibt die Aenderung leer.
@Composable
internal fun etfKomponentenLaden(state: AppState, symbol: String, merker: SeitenMerker, bestand: Durchschau.Bestand?): List<Komponenten.Komponente> {
    var liste by gemerkt<List<Komponenten.Komponente>>(merker, "etf/komponenten") { emptyList() }
    LaunchedEffect(bestand) {
        val pos = bestand?.positionen.orEmpty().filter { it.anteil.isFinite() && it.anteil > 0 }
        if (pos.isEmpty() || liste.isNotEmpty()) return@LaunchedEffect
        val kurse = state.durchbruchKurse(pos.map { it.symbol }.filter { it.isNotBlank() })
        liste = Komponenten.sortiert(
            pos.map { p -> Komponenten.Komponente(p.symbol, NportBestand.kurzname(p.name), p.anteil, app.tryfolio.engine.Runde10a.heatAenderung(kurse[p.symbol])) },
        )
    }
    return liste
}

// Vollstaendiger Bestand eines US-ETFs aus der Meldung N-PORT der SEC (null bei anderen Fonds oder ohne Antwort); im Merker der Seite.
// fertig: die Abfrage ist beendet (mit oder ohne Bestand). Danach werden die groessten Positionen ohne Kuerzel ueber die ISIN aufgeloest.
internal class NportLage(val anzeige: NportBestand.Anzeige?, val fertig: Boolean)

@Composable
internal fun etfNportLaden(state: AppState, symbol: String, merker: SeitenMerker): NportLage {
    var anzeige by gemerkt<NportBestand.Anzeige?>(merker, "etf/nport") { null }
    var geholt by gemerkt(merker, "etf/nport/geholt") { false }
    var aufgeloest by gemerkt(merker, "etf/nport/aufgeloest") { false }
    LaunchedEffect(symbol) {
        if (!geholt) {
            anzeige = try { state.etfNport(symbol) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            geholt = true
        }
        val a = anzeige
        if (a != null && !aufgeloest) {
            anzeige = try { state.etfNportAufloesen(a) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { a }
            aufgeloest = true
        }
    }
    return NportLage(anzeige, geholt)
}

// So viele Bestandteile stehen in der kleinen Karte einzeln, so viele in der grossen Ansicht (der Rest als "Sonstige")
private const val KLEIN_EINZELN = 30
private const val GROSS_EINZELN = 300

private fun standTag(iso: String): String = runCatching {
    Fmt.date(java.time.LocalDate.parse(iso.take(10)).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli())
}.getOrDefault(iso)

// Was unter der Karte steht: die zuletzt angetippte Kachel ohne bekanntes Kuerzel. art: INFO mit Kurs oder ohne, SUCHE solange die
// Suche nach dem Wert laeuft, KEIN_WERT, wenn weder ISIN noch Name einen handelbaren Wert ergeben haben.
private enum class KachelArt { INFO, SUCHE, KEIN_WERT }

private class KachelMeldung(val kachel: Komponenten.Kachel, val art: KachelArt)

// Heatmap unter dem Chart eines Index oder ETFs: Flaeche nach Gewicht, Farbe nach Tagesaenderung, wie die Heatmap der
// Maerkte. Die kleine Karte hat einen Knopf zum Vergroessern; die grosse Ansicht zeigt so viele Bestandteile einzeln, wie die Quelle
// nennt. Jede Kachel eines Bestandteils ist antippbar: mit bekanntem Kuerzel oeffnet sie die Wertpapierseite, sonst sucht sie den Wert
// ueber ISIN oder Namen und oeffnet ihn, oder sagt unter der Karte, dass kein handelbarer Wert gefunden wurde. "Sonstige" oeffnet die
// Liste der restlichen Positionen, wo die Quelle sie nennt, sonst den Grund. Bei US-ETFs kommt der Bestand vollstaendig aus der
// N-PORT-Meldung (Fondsliste oder Suche ueber den Namen der Serie), sonst nennt die Quelle nur die zehn groessten Positionen. Quelle
// und Stand stehen an der kleinen wie an der grossen Karte.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KomponentenHeatmap(state: AppState, symbol: String, merker: SeitenMerker, etf: Boolean, onFinder: (() -> Unit)? = null, onRoute: (String) -> Unit = {}, onOpen: (String) -> Unit) {
    val yahooListe = if (etf) etfKomponentenLaden(state, symbol, merker, etfBestandLaden(state, symbol, merker)) else indexKomponentenLaden(state, symbol, merker)
    val lage = if (etf) etfNportLaden(state, symbol, merker) else null
    val nport = lage?.anzeige
    val voll = nport != null && nport.komponenten.size >= 2
    val liste = if (nport != null && voll) nport.komponenten else yahooListe
    // Bis die Liste da ist, hält ein Platzhalter die Höhe der Karte frei; er entfällt sanft, wenn es nach der Ladefrist keine gibt
    // Fertig: die Abfragen sind beendet; erst dann (nach kurzer Frist fuer die Kurse) entfaellt der Platzhalter ohne Liste
    val bestandFertig by gemerkt(merker, "etf/geholt") { false }
    val abfrageFertig = if (etf) bestandFertig && lage?.fertig == true else false
    if (liste.size < 2) { HeatmapPlatzhalter(symbol, etf, abfrageFertig, onRoute); return }
    // Ein Anleihen-ETF hat Anleihen als Positionen, ohne Kurse und ohne Namen von Firmen: keine Heatmap aus grauer Flaeche
    if (etf && NportBestand.anleihenListe(liste.map { it.name })) return
    var gross by remember { mutableStateOf(false) }
    var bildOffen by remember { mutableStateOf(false) }
    var meldung by remember { mutableStateOf<KachelMeldung?>(null) }
    var sonstigeAb by remember { mutableStateOf<Int?>(null) }
    val oeffnen by androidx.compose.runtime.rememberUpdatedState(onOpen)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Position ohne Kuerzel: ISIN oder Namen suchen; ein Treffer oeffnet die Aktie, sonst steht es unter der Karte
    fun antippen(k: Komponenten.Kachel, zumOeffnen: (String) -> Unit) {
        meldung = KachelMeldung(k, KachelArt.SUCHE)
        scope.launch {
            val s = try { state.symbolFuerPosition(k.isin, k.name) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            if (s != null) { meldung = null; zumOeffnen(s) } else meldung = KachelMeldung(k, KachelArt.KEIN_WERT)
        }
    }
    fun kacheln(hoechstens: Int, zumOeffnen: (String) -> Unit): List<FirmaKachel> {
        // Die Restkachel nennt keine Zahl: Karte (ab Rang 31) und Vollbild (ab Rang 301) fassen verschieden viele Werte
        // zusammen, zwei Zahlen wirkten wie ein Widerspruch. Die Zahl und der Rang, ab dem die Liste beginnt, stehen im Blatt.
        val rest = Runde4Texte.t("hm.sonstige")
        return Komponenten.kacheln(liste, etf, rest, hoechstens).map { k ->
            val ziel = k.symbol?.takeIf { it.isNotBlank() }
            val tipp: () -> Unit = when {
                k.rest -> { { sonstigeAb = hoechstens } }
                ziel != null -> { { zumOeffnen(ziel) } }
                else -> { { antippen(k, zumOeffnen) } }
            }
            FirmaKachel(ziel?.let { HeatmapBeschriftung.firmenKuerzel(it) }, k.name, k.gewicht, k.aenderung, null, tipp)
        }
    }
    val klein = remember(liste, etf) { kacheln(KLEIN_EINZELN) { oeffnen(it) } }
    val nurZehn = etf && lage?.fertig == true && !voll
    // Bei US-Fonds kommt der vollstaendige Bestand erst nach der Abfrage bei der SEC: bis dahin steht die Karte der zehn groessten
    // Positionen da und sagt es, damit der spaetere Umbau kein stiller Wechsel der Quelle ist
    val untertext = when {
        nurZehn -> Runde7Texte.t(if (NportBestand.usKuerzel(symbol)) "hm.nurZehnUs" else "hm.nurZehnWelt")
        etf && lage?.fertig != true && NportBestand.usKuerzel(symbol) -> Runde7bTexte.t("hm.laedt")
        else -> null
    }
    val stand = if (nport != null && voll) standTag(nport.stand) else null
    // Liste vom Anbieter (Name und Urheber im Quellenanhang) oder, als Naeherung, von einem US-Zwilling (N-PORT der SEC)
    val anbieter = nport?.herkunft?.anbieter
    val zwilling = nport?.herkunft?.zwilling
    if (stand != null) {
        if (anbieter != null) QuellenMelden(QuelleLink(anbieter.quelle, anbieter.seite))
        else QuellenMelden(QuelleLink(NportBestand.QUELLE_NAME, NportBestand.QUELLE_SEITE))
    }
    val indexArt = zwilling?.let { EtfAnbieterTexte.t(if (it.gleicherIndex) "hm.indexGleich" else "hm.indexAehnlich") }.orEmpty()
    val naeherungOhne = zwilling?.let { EtfAnbieterTexte.t("hm.naeherung", it.ticker, indexArt) }
    // [0.88 Welle 1] Wertpapierleihe des US-Fonds (N-PORT): eine Zeile unter der Karte, nur mit Angabe
    val leihe = nport?.verliehen?.takeIf { voll && it >= 0.0005 }?.let { app.tryfolio.i18n.Welle1SecTexte.t("nport.verliehen", Fmt.pct(it * 100, 1)) }
    val naeherung = listOfNotNull(naeherungOhne, leihe).joinToString("\n").ifEmpty { null }
    // Quelle und Stand: N-PORT mit dem Berichtstag der Meldung, sonst Yahoo Finance (ETF) oder der Katalog (Index) mit dem Tag der Kurse
    // Der Tag der Kurse ist der Tag der Notierung des Index oder Fonds, nicht der heutige: vor Handelsbeginn zeigt die Karte
    // die letzte Sitzung, die Listen mit vorbörslichem Kurs weichen dann ab (864)
    val heute = Fmt.date(state.quotes.value[symbol]?.marketTime?.takeIf { it > 0 } ?: System.currentTimeMillis())
    val kopfText = when {
        stand != null && anbieter != null -> EtfAnbieterTexte.t("hm.standAnbieter", anbieter.anzeige, stand)
        stand != null && zwilling != null -> EtfAnbieterTexte.t("hm.standNaeherung", zwilling.ticker, stand, indexArt)
        stand != null -> Runde4Texte.t("hm.standNport", stand)
        // Yahoo abgeschaltet: die Kacheln tragen keine Kurse, die Unterzeile behauptet keine Quelle von heute
        etf && app.tryfolio.engine.Quellenwahl.hauptquelleAus() -> app.tryfolio.i18n.Runde15Texte.t("hm.quelleAus", app.tryfolio.i18n.Runde12Texte.quelleName(app.tryfolio.engine.Quellenrang.Q.YAHOO))
        etf -> Runde7Texte.t("hm.quelleYahoo", heute)
        else -> Runde7Texte.t("hm.quelleIndex", heute)
    }
    val flaeche = Runde7Texte.t(if (etf) "hm.flaecheFonds" else "hm.flaecheIndex")
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // [0.84] Ohne Quellenzeile ueber der Karte (Wunsch 29.11.)
            Spacer(Modifier.weight(1f))
            // Die Heatmap eines Fonds oder Index als Bild: Vorschau, Speichern, Teilen
            BildExportKnopf(app.tryfolio.i18n.BildVorschauTexte.t("heat.knopf")) { bildOffen = true }
            IconButton(onClick = { gross = true }) { Icon(Icons.Filled.OpenInFull, Runde4Texte.t("hm.gross")) }
        }
        FirmenTreemap(klein, 220.dp, flaeche)
        // [0.84] Ohne Satz zu den zehn groessten Positionen (Wunsch 29.11.)
        HeatmapUnterzeile(meldung, naeherung)
        // Eine Zeile zum Aktienfinder mit diesem ETF als Grundmenge
        if (etf && onFinder != null) ActionLineWide(app.tryfolio.i18n.FinderEtfTexte.t("eintritt")) { onFinder() }
    }
    if (bildOffen) BildExportDialog(
        schluessel = null, onZu = { bildOffen = false }, onFehler = { state.showToast(S.exportFailed) },
        erzeugen = {
            komponentenHeatmapSeite(
                kurzName(symbol, state.quotes.value[symbol]?.name.orEmpty()), symbol, liste, etf, Runde4Texte.t("hm.sonstige"), kopfText,
            )
        },
    )
    if (gross) {
        val gk = remember(liste, etf) { kacheln(GROSS_EINZELN) { gross = false; oeffnen(it) } }
        ModalBottomSheet(
            onDismissRequest = { gross = false; meldung = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Fast der ganze Bildschirm: die Hoehe des Blatts abzueglich Kopf und Zeile darunter
                val hoehe = (if (maxHeight.value.isFinite()) maxHeight else 640.dp).minus(170.dp).coerceAtLeast(320.dp)
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Runde4Texte.t("hm.titelGross"), style = MaterialTheme.typography.titleSmall)
                        }
                        IconButton(onClick = { gross = false; meldung = null }) { Icon(Icons.Filled.Close, S.close) }
                    }
                    FirmenTreemap(gk, hoehe, flaeche)
                    HeatmapUnterzeile(meldung, naeherung)
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
    sonstigeAb?.let { ab ->
        val alle = remember(liste) { Komponenten.sortiert(liste) }
        val uebrige = alle.drop(ab)
        // Anteil, der in keiner Position steht (Bargeld, Anleihen, Derivate, Rundung); nur bei Fonds
        val unbekannt = if (etf) Komponenten.restAnteil(alle.sumOf { it.anteil }) else 0.0
        val grund = when {
            !etf || voll -> null
            NportBestand.usKuerzel(symbol) -> Runde7Texte.t("hm.nurZehnUs")
            else -> Runde7Texte.t("hm.nurZehnWelt")
        }
        ModalBottomSheet(
            onDismissRequest = { sonstigeAb = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            SonstigeBlatt(
                state = state, uebrige = uebrige, ab = ab, unbekannt = unbekannt, grund = grund, quelle = kopfText,
                onZu = { sonstigeAb = null },
                onTipp = { k ->
                    val kachel = Komponenten.Kachel(k.symbol, k.name, k.anteil, k.aenderung, false, k.isin)
                    val ziel = k.symbol.takeIf { it.isNotBlank() }
                    val zumOeffnen: (String) -> Unit = { sonstigeAb = null; gross = false; oeffnen(it) }
                    if (ziel != null) zumOeffnen(ziel) else antippen(kachel, zumOeffnen)
                },
                meldung = meldung,
            )
        }
    }
}

// Blatt "Sonstige": die Positionen, die die Karte nicht einzeln zeigt, nach Gewicht, mit Anteil und Tagesaenderung. Fehlt die Liste
// (die Quelle nennt nur die groessten Positionen), steht der Grund da. Ein Tipp auf eine Zeile oeffnet die Aktie oder sucht sie.
@Composable
private fun SonstigeBlatt(
    state: AppState, uebrige: List<Komponenten.Komponente>, ab: Int, unbekannt: Double, grund: String?, quelle: String,
    onZu: () -> Unit, onTipp: (Komponenten.Komponente) -> Unit, meldung: KachelMeldung?,
) {
    // Tagesaenderung der Positionen ohne Kurs (hinter dem Rang 300 holt die Karte keine Kurse): Sammelabfragen, wenn das Blatt aufgeht
    var nachgeladen by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    LaunchedEffect(uebrige) {
        val symbole = uebrige.filter { it.aenderung == null && it.symbol.isNotBlank() }.map { it.symbol }.distinct().take(200)
        for (stapel in symbole.chunked(40)) {
            val kurse = state.durchbruchKurse(stapel, nurSammel = true)
            nachgeladen = nachgeladen + kurse.mapNotNull { (s, q) -> q.takeIf { it.prevClose > 0 }?.sitzungPct?.let { s to it } }
        }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Runde4Texte.t("hm.sonstige"), style = MaterialTheme.typography.titleSmall)
                Text(quelle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onZu) { Icon(Icons.Filled.Close, S.close) }
        }
        if (uebrige.isNotEmpty()) Text(
            Runde7bTexte.t("hm.sonstigeAb", uebrige.size.toString(), (ab + 1).toString(), Fmt.pct(uebrige.sumOf { it.anteil } * 100, 2)),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
        if (unbekannt >= Komponenten.REST_AB) Text(
            Runde7Texte.t("hm.sonstigeRest", Fmt.pct(unbekannt * 100, 2)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
        if (grund != null) Text(
            grund, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
        meldung?.let { Box(Modifier.padding(top = 4.dp)) { HeatmapUnterzeile(it, null) } }
        if (uebrige.isNotEmpty()) androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
            items(uebrige.size, key = { i -> "s-" + i + uebrige[i].isin + uebrige[i].name }) { i ->
                val e = uebrige[i]
                Column(Modifier.fillMaxWidth()) {
                    if (i > 0) Trennlinie(
                        Modifier.padding(horizontal = 20.dp), thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    )
                    Row(
                        Modifier.fillMaxWidth().clickable { onTipp(e) }.padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        InstrumentLogo(state, e.symbol.ifBlank { e.name }, e.name, size = 28)
                        Spacer(Modifier.width(12.dp))
                        NamenText(e.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        Text(Fmt.pct(e.anteil * 100, 2), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
                        val a = e.aenderung ?: nachgeladen[e.symbol]
                        Spacer(Modifier.width(10.dp))
                        if (a != null) MetricValue(a, Fmt.pct(abs(a), 2), style = MaterialTheme.typography.bodyMedium)
                        else Text("–", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

// Unter der Karte: Name, Gewicht und Aenderung der zuletzt angetippten Kachel ohne bekanntes Kuerzel (der Name steht so auch dort, wo
// die Kachel zu klein fuer Text ist), die Suche nach dem Wert oder, dass keiner gefunden wurde; dazu bei Quellen mit nur zehn Positionen
// der Satz, warum der Rest nicht aufgeschluesselt ist
@Composable
private fun HeatmapUnterzeile(meldung: KachelMeldung?, nurZehnText: String?) {
    if (meldung == null && nurZehnText == null) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 6.dp)) {
        meldung?.let { m ->
            val k = m.kachel
            val a = k.aenderung
            val gewicht = Fmt.pct(k.gewicht * 100, 2)
            Text(
                when {
                    m.art == KachelArt.SUCHE -> Runde7Texte.t("hm.sucht", k.name)
                    m.art == KachelArt.KEIN_WERT -> Runde7Texte.t("hm.keinWert", k.name, gewicht)
                    a != null -> Runde4Texte.t("hm.info", k.name, gewicht, Fmt.signedPct(a, 2))
                    else -> Runde4Texte.t("hm.infoOhne", k.name, gewicht)
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (nurZehnText != null) Text(nurZehnText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
    }
}

// Komponenten eines Index: die groessten zehn, ein Tipp zeigt bis zu fuenfzig. Ohne Mitglieder im Katalog bleibt die
// Karte weg.
@Composable
internal fun IndexKomponentenKarte(state: AppState, symbol: String, merker: SeitenMerker, onOpen: (String) -> Unit) {
    if (Beitraege.indexSchluessel(symbol) == null) {
        ModellMelden(merker, "index", null)
        return
    }
    val liste = indexKomponentenLaden(state, symbol, merker)
    val alleZustand = merker.zustand("index/alle") { false }
    if (liste.isEmpty()) {
        ModellMelden(merker, "index", null)
        return
    }
    val alle = alleZustand.value
    val weg = androidx.compose.runtime.rememberUpdatedState(onOpen)
    val modell = remember(liste, alle) {
        val gezeigt = if (alle) liste.take(50) else liste.take(10)
        val rows = ArrayList<ZeilenDaten>()
        gezeigt.forEachIndexed { i, e -> rows.add(ZeilenDaten("k-${e.symbol}") { KomponentenZeile(state, e, trenner = i > 0) { weg.value(e.symbol) } }) }
        if (liste.size > 10) {
            rows.add(ZeilenDaten("mehr") {
                Text(
                    if (alleZustand.value) S.less else S.bbAlle(minOf(50, liste.size)), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
                    modifier = Modifier.textKlick(20.dp) { alleZustand.value = !alleZustand.value }.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            })
        }
        ListenModell(titel = "", gross = true, kern = null, zeilen = rows, immerOffen = true, kopf = { SectionHeader(S.vbKomponenten) })
    }
    ModellMelden(merker, "index", modell)
}

internal fun LazyListScope.indexKomponentenAbschnitt(merker: SeitenMerker) {
    listenAbschnitt(merker, "index")
}

// Kursziel-Spanne der Analysten: Balken vom tiefsten zum hoechsten Ziel, darauf Median und aktueller Kurs.
@Composable
internal fun KurszielSpanne(lage: KurszielLage.Lage, tiefText: String, medianText: String?, hochText: String, kursText: String) {
    val spur = MaterialTheme.colorScheme.surfaceContainerHigh
    val voll = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    val signal = LocalSignal.current
    val hell = MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(22.dp)) {
            val mitte = size.height / 2
            val h = 8.dp.toPx()
            drawRoundRect(spur, Offset(0f, mitte - h / 2), Size(size.width, h), CornerRadius(h / 2, h / 2))
            val x0 = size.width * lage.tiefPos
            val x1 = size.width * lage.hochPos
            drawRoundRect(voll, Offset(x0, mitte - h / 2), Size((x1 - x0).coerceAtLeast(h), h), CornerRadius(h / 2, h / 2))
            lage.medianPos?.let { p ->
                drawRect(hell, Offset(size.width * p - 1.5.dp.toPx(), mitte - 9.dp.toPx()), Size(3.dp.toPx(), 18.dp.toPx()))
            }
            drawCircle(signal.link, 6.dp.toPx(), Offset(size.width * lage.kursPos, mitte))
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(S.vbTief + " " + tiefText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            if (medianText != null) Text(S.vbMedian + " " + medianText, style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
            Text(S.vbHoch + " " + hochText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
        Text(S.vbKurs + " " + kursText, style = MaterialTheme.typography.bodySmall, color = signal.link, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp))
        // Liegt der Kurs unter dem Median der Ziele, ist Luft nach oben (grün), darüber ist er schon weiter (rot)
        lage.abweichung?.let { a ->
            val richtung = if (kotlin.math.abs(a) < 0.5) 0 else if (a < 0) -1 else 1
            Text(
                S.vbKursMedian(Fmt.pct(kotlin.math.abs(a), 0), richtung), style = MaterialTheme.typography.bodySmall,
                color = signal.forChange(-richtung.toDouble()), maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

// Breite der Liste: wie viele Werte heute im Plus und im Minus stehen, als zweifarbiger Balken, dazu das Mittel.
@Composable
internal fun WatchBreiteZeile(aenderungen: List<Double?>) {
    val b = WatchBreite.berechne(aenderungen)
    val gesamt = b.steigen + b.fallen + b.gleich
    if (gesamt == 0) return
    val signal = LocalSignal.current
    val spur = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            val r = CornerRadius(size.height / 2, size.height / 2)
            val wUp = size.width * b.steigen / gesamt
            val wDown = size.width * b.fallen / gesamt
            // Das Grau zwischen Gruen und Rot ist heller und ein eigener, abgerundeter Abschnitt mit kleinem Abstand
            val luecke = 3.dp.toPx()
            val vonX = if (wUp > 0f) wUp.coerceAtLeast(size.height) + luecke else 0f
            val bisX = if (wDown > 0f) size.width - wDown.coerceAtLeast(size.height) - luecke else size.width
            if (bisX - vonX > 1f) drawRoundRect(spur, Offset(vonX, 0f), Size(bisX - vonX, size.height), r)
            if (wUp > 0f) drawRoundRect(signal.up, size = Size(wUp.coerceAtLeast(size.height), size.height), cornerRadius = r)
            if (wDown > 0f) drawRoundRect(signal.down, Offset(size.width - wDown.coerceAtLeast(size.height), 0f), Size(wDown.coerceAtLeast(size.height), size.height), r)
        }
        Row(Modifier.padding(top = 4.dp)) {
            Text(S.vbImPlus(b.steigen), style = MaterialTheme.typography.bodySmall, color = signal.up, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(12.dp))
            Text(S.vbImMinus(b.fallen), style = MaterialTheme.typography.bodySmall, color = signal.down, maxLines = 1, softWrap = false)
            Spacer(Modifier.weight(1f))
            b.mittel?.let { Text("Ø " + Fmt.signedPct(it, 2), style = MaterialTheme.typography.bodySmall, color = farbeFuer(it), maxLines = 1, softWrap = false) }
        }
    }
}

// Platzhalter der Heatmap (Karte: 8 dp oben, Kopfzeile 48 dp, Treemap 220 dp, bei ETFs die Zeile zum Aktienfinder, 4 dp unten)
@androidx.compose.runtime.Composable
private fun HeatmapPlatzhalter(symbol: String, etf: Boolean, fertig: Boolean, onRoute: (String) -> Unit) {
    // Ist Yahoo ausgeschaltet, fehlt die Quelle: derselbe kurze Hinweis wie in Maerkte mit dem Schalter, der den Zustimmungsdialog oeffnet
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahl.size
    val quelleAus = app.tryfolio.engine.Quellenwahl.hauptquelleAus()
    var weg by remember(symbol) { mutableStateOf(false) }
    // Der Platz bleibt, solange geladen wird (hoechstens 40 s), damit nichts darunter nach unten rutscht
    androidx.compose.runtime.LaunchedEffect(symbol, fertig, quelleAus) { if (quelleAus) return@LaunchedEffect; kotlinx.coroutines.delay(if (fertig) 4_000L else 40_000L); weg = true }
    androidx.compose.animation.AnimatedVisibility(
        visible = !weg,
        exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(250)) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(250)),
    ) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
            Spacer(Modifier.height(48.dp))
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(220.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) {
                if (quelleAus) QuellenAusHinweis(listOf(app.tryfolio.engine.Quellenrang.Q.YAHOO), onRoute)
                else androidx.compose.material3.CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
            }
            if (etf) Spacer(Modifier.height(56.dp))
        }
    }
}
