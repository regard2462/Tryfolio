package app.tryfolio.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.HeatmapQuelle
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Range
import app.tryfolio.engine.BildExporte
import app.tryfolio.engine.ChartIndikatoren
import app.tryfolio.engine.ExportFormat
import app.tryfolio.engine.ExportSeite
import app.tryfolio.engine.Zeichnung
import app.tryfolio.i18n.BildExportRundeTexte
import app.tryfolio.i18n.BildVorschauTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.plattform.exportBildMoeglich
import app.tryfolio.plattform.seiteAlsPng
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Stellen, die ein Bild erzeugen (Erweiterter Chart, Depot, Heatmap) und es in der gemeinsamen Vorschau (ui/BildVorschau.kt)
// zeigen. Seitenaufbau und Texte stehen in engine/BildExporte.kt, das PNG zeichnet plattform/Seitenausgabe.kt.

private fun deutsch() = I18n.lang == Lang.DE

// Datum und Uhrzeit des Erzeugens mit Zeitzone, etwa „19.11.2026, 01:16 (UTC+1)“
private fun standMitZone(): String = Fmt.dateTime(System.currentTimeMillis()) + " (" + app.tryfolio.engine.ExportHilfen.zone(java.time.ZonedDateTime.now().offset.totalSeconds) + ")"

// Symbol oben rechts neben dem Titel; auf iOS gibt es kein Bild, dann bleibt es weg
@Composable
internal fun BildExportKnopf(beschreibung: String, aktiv: Boolean = true, onClick: () -> Unit) {
    if (!exportBildMoeglich) return
    IconButton(onClick = onClick, enabled = aktiv) {
        Icon(Icons.Outlined.FileDownload, beschreibung, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
    }
}

// Erzeugt das Bild einmal (abseits des Hauptthreads) und zeigt die Vorschau. Aendert sich schluessel (etwa der Schalter Betraege
// verbergen), entsteht ein neues Bild; bis dahin bleibt das alte stehen. Misslingt es, geht onZu nach onFehler.
@Composable
internal fun BildExportDialog(
    schluessel: Any?, erzeugen: suspend () -> Pair<ExportSeite, String>?, onZu: () -> Unit, onFehler: () -> Unit,
    unten: (@Composable () -> Unit)? = null,
) {
    var ergebnis by remember { mutableStateOf<Pair<ByteArray, String>?>(null) }
    LaunchedEffect(schluessel) {
        val neu = runCatching {
            val (seite, name) = erzeugen() ?: return@runCatching null
            withContext(Dispatchers.Default) { seiteAlsPng(seite, 1080) }?.let { it to name }
        }.getOrNull()
        if (neu == null) { onFehler(); onZu() } else ergebnis = neu
    }
    ergebnis?.let { (bytes, name) -> BildVorschau(bytes, name, onZu = onZu, unten = unten) }
}

// Schalter „Beträge verbergen“ unter der Vorschau
@Composable
internal fun VerbergenSchalter(an: Boolean, onWechsel: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(BildVorschauTexte.t("verbergen"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = an, onCheckedChange = onWechsel, modifier = Modifier.beschreibung(BildVorschauTexte.t("verbergen")))
    }
}

// ------------------------------------------------------------ Chart

// Der sichtbare Erweiterte Chart: Kerzen oder Linie, Indikatoren im Kurs und darunter, Zeichnungen
internal fun chartSeite(
    name: String, kuerzel: String, zeitraum: String, kerzenEuro: List<Candle>, linie: Boolean,
    ergebnisse: Map<ChartIndikatoren.Indikator, ChartIndikatoren.Ergebnis>, zeichnungenEuro: List<Zeichnung>, intraday: Boolean,
    // Die Quelle, die den Kursverlauf wirklich geliefert hat (Runde9bLogik.chartQuelle), nicht fest Yahoo Finance
    quelle: String = app.tryfolio.engine.Runde9bLogik.chartQuelle(null, null, kuerzel, false, deutsch()),
): Pair<ExportSeite, String> {
    val de = deutsch()
    val jetzt = System.currentTimeMillis()
    // Stand mit Uhrzeit und Zeitzone
    val datum = Fmt.dateTime(jetzt) + " (" + app.tryfolio.engine.ExportHilfen.zone(java.time.ZonedDateTime.now().offset.totalSeconds) + ")"
    // Die Kerzen stehen in Euro, der Chart zeigt die Anzeigewaehrung: das Bild nennt dieselben Zahlen und die Waehrung
    val f = Fmt.anzeigeJeEuro.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
    val kerzen = if (f == 1.0) kerzenEuro else kerzenEuro.map { it.copy(open = it.open * f, high = it.high * f, low = it.low * f, close = it.close * f) }
    val zeichnungen = if (f == 1.0) zeichnungenEuro else zeichnungenEuro.map { it.copy(p1 = it.p1 * f, p2 = it.p2 * f, punkte = it.punkte.map { q -> q.copy(p = q.p * f) }) }
    val ueber = ChartIndikatoren.Indikator.entries.filter { it.ort == ChartIndikatoren.Ort.KURS }.mapNotNull { ergebnisse[it] }.flatMap { it.linien }
        .let { l -> if (f == 1.0) l else l.map { x -> x.copy(werte = x.werte.map { v -> v?.times(f) }) } }
    fun ct(k: String) = app.tryfolio.i18n.ChartExportTexte.text(de, k)
    // Ein Kuerzel mit Waehrungssuffix (BTC-EUR) ist ein Krypto-Paar: sein Volumen ist ein Umsatz in der Gegenwaehrung, keine Stueckzahl
    val paar = kuerzel.length > 4 && kuerzel[kuerzel.length - 4] == '-' && kuerzel.takeLast(3).all { it.isUpperCase() }
    val umsatzWaehrung = if (paar) kuerzel.takeLast(3) else ""
    val volumenEinheit = if (paar) ct("vol.umsatz").replace("{0}", umsatzWaehrung) else ct("vol.einheit")
    val felder = ChartIndikatoren.Indikator.entries.filter { it.ort == ChartIndikatoren.Ort.UNTEN }
        .mapNotNull { i -> ergebnisse[i]?.let { BildExporte.ChartFeld(S.chartIndikatorName(i.key) + (if (i == ChartIndikatoren.Indikator.VOLUMEN) " (" + volumenEinheit + ")" else ""), it) } }
    // Legende: Kerzen oder Linie, dann je eingeblendetem Indikator eine Zeile mit den Farben seiner Linien; spaeter beginnende Reihen bekommen einen Hinweis
    val legende = ArrayList<String>()
    val farben = ArrayList<List<Int>>()
    legende += if (linie) ct("linie") else ct("kerzen")
    farben += emptyList<Int>()
    val aktive = ChartIndikatoren.Indikator.entries.filter { ergebnisse[it] != null }
    for (i in aktive) {
        val beschreibung = if (i == ChartIndikatoren.Indikator.VOLUMEN && paar) ct("ind.volumenUmsatz") else ct("ind." + i.key)
        legende += S.chartIndikatorName(i.key) + ": " + beschreibung
        farben += (ergebnisse[i]?.linien.orEmpty()).flatMap { u ->
            when (u.farbe) {
                // Im Kurs zeichnet das Bild solche Linien grau (nur Balken unter dem Kurs sind nach Richtung gruen oder rot)
                ChartIndikatoren.FARBE_RICHTUNG, ChartIndikatoren.FARBE_VORZEICHEN ->
                    if (i.ort == ChartIndikatoren.Ort.KURS) listOf(app.tryfolio.engine.ExportFarbe.GRAU) else listOf(app.tryfolio.engine.ExportFarbe.GRUEN, app.tryfolio.engine.ExportFarbe.ROT)
                else -> listOf(BildExporte.linienFarbe(u.farbe))
            }
        }.distinct()
    }
    if (aktive.any { i -> ergebnisse[i]?.linien?.any { l -> l.werte.firstOrNull() == null } == true }) { legende += ct("spaeter"); farben += emptyList<Int>() }
    // Letzter Schlusskurs mit dem Tag der letzten Kerze: Kopf, Diagramm und andere Dateien nennen sonst verschiedene Zeitpunkte
    val letzter = kerzen.lastOrNull()?.let { k ->
        val tag = if (intraday) Fmt.dateTime(k.t) else Fmt.date(k.t)
        ct("letzter").replace("{0}", app.tryfolio.engine.ExportFormat.preis(k.close, de) + " " + Fmt.anzeigeWaehrung).replace("{1}", tag)
    }.orEmpty()
    val achse = if (kerzen.size < 2) emptyList() else {
        val f: (Long) -> String = { if (intraday) Fmt.dateTime(it) else Fmt.date(it) }
        if (intraday) listOf(f(kerzen.first().t), f(kerzen.last().t)) else listOf(f(kerzen.first().t), f(kerzen[kerzen.size / 2].t), f(kerzen.last().t))
    }
    val bild = BildExporte.ChartBild(name, if (paar) kuerzel.dropLast(4) else kuerzel, zeitraum + " · " + (if (de) "in " else "in ") + Fmt.anzeigeWaehrung, datum, quelle, kerzen, linie, ueber, felder, zeichnungen, achse, legende, letzter, farben)
    // Dateiname nach dem Inhalt: ein Paar wie BTC-EUR heisst nach Wert und Anzeigewaehrung (BTC-USD), nicht nach der Notierung
    val dateiKennung = if (paar) kuerzel.dropLast(3) + Fmt.anzeigeWaehrung else kuerzel
    val datei = BildExporte.dateiname(BildExporte.Art.CHART, dateiKennung, zeitraum, java.time.LocalDate.now().toString())
    return BildExporte.chart(bild, de) to datei
}

// ------------------------------------------------------------ Depot

internal fun depotSeite(
    state: AppState, kurve: List<Pair<Long, Double>>, verbergen: Boolean,
): Pair<ExportSeite, String> {
    val de = deutsch()
    val v = state.valuation.value
    // Das Bild steht in der Anzeigewaehrung der App (wie beim Chart), die Rechnung in Euro
    val f = Fmt.anzeigeJeEuro.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
    val basis = v.total.takeIf { it > 0 } ?: 1.0
    fun t2(k: String, vararg w: String) = BildExportRundeTexte.text(de, k, *w)
    // Anteile am Gesamtdepot: Wertpapiere, Bargeld und offene Wetten ergeben zusammen 100 Prozent
    val zeilen = ArrayList<BildExporte.DepotZeile>()
    for (p in v.positions.filter { it.value > 0 }) {
        val name = if (p.position.isDerivative) t2("depot.basiswert", p.position.name, p.position.symbol) else BildExporte.kurzName(p.position.name)
        // Ohne Vortageskurs (Anleihe) keine Aenderung: "–" statt 0,00 %
        val aenderung = p.dayChangePct.takeIf { x -> p.prevPrice > 0 && x.isFinite() }
        zeilen += BildExporte.DepotZeile(name, p.value * f, p.value / basis * 100.0, aenderung, ohneKurs = aenderung == null)
    }
    if (v.cash > 0) zeilen += BildExporte.DepotZeile(t2("depot.bargeld"), v.cash * f, v.cash / basis * 100.0, null)
    if (v.wetten > 0) zeilen += BildExporte.DepotZeile(t2("depot.wetten"), v.wetten * f, v.wetten / basis * 100.0, null)
    val von = kurve.firstOrNull()?.first
    val bis = kurve.lastOrNull()?.first
    // Ueber mehrere Tage nur Daten, sonst mit Uhrzeit (ein Handelstag besteht aus vielen Zeitpunkten)
    val mehrtaegig = von != null && bis != null && bis - von > 2 * 86_400_000L
    fun zeit(t: Long) = if (mehrtaegig) Fmt.date(t) else Fmt.dateTime(t)
    val zeitraum = if (von != null && bis != null) t2("depot.bis", zeit(von), zeit(bis)) else ""
    // Eine Rechnung, mit benannter Bezugsgroesse: heute in Prozent vom Depotwert von gestern; die Wertpapiere allein stehen darunter
    val gestern = v.total - v.dayChange
    val tagProzent = if (gestern > 0) v.dayChange / gestern * 100.0 else v.dayChangePct
    val hinweise = if (verbergen) emptyList() else listOf(
        t2("depot.bezugDepot"), t2("depot.bezugWertpapiere", ExportFormat.prozent(v.dayChangePct, 2, de, true)),
    )
    val bild = BildExporte.DepotBild(
        titel = t2("depot.titel"), zeitraum = zeitraum, datum = standMitZone(), waehrung = Fmt.anzeigeWaehrung,
        gesamt = v.total * f, tagBetrag = v.dayChange * f, tagProzent = tagProzent,
        kurve = kurve.map { it.second }, kurveVon = von?.let { zeit(it) }.orEmpty(), kurveBis = bis?.let { zeit(it) }.orEmpty(),
        positionen = zeilen, verbergen = verbergen, hinweise = hinweise,
        verlaufText = t2(if (verbergen) "depot.verlaufProzent" else "depot.verlaufIndex"),
    )
    val datei = BildExporte.dateiname(BildExporte.Art.DEPOT, "", if (verbergen) "prozent" else "", java.time.LocalDate.now().toString())
    return BildExporte.depot(bild, de) to datei
}

// ------------------------------------------------------------ Heatmap

// Wie HeatmapScreen gruppiert: keine, nach Branche ("BRANCHE") oder Weltregion ("REGION")
internal suspend fun heatmapSeite(state: AppState, quelleWahl: String, titel: String, zeitraumNr: Int, gruppiertWahl: String): Pair<ExportSeite, String>? {
    val de = deutsch()
    val quelle = quelleWahl
    val tage = app.tryfolio.engine.Branchentrends.ZEITRAEUME.getOrElse(zeitraumNr) { 1 }
    val werte = state.heatmap(quelle, tage)
    if (werte.isEmpty()) return null
    // Eine Gruppe allein (alle 30 Werte des Dow Jones in „Nordamerika“) ist keine Gruppierung: das Bild bleibt ungruppiert, ohne Kopfleiste
    val gruppiert = if (gruppiertWahl.isNotEmpty() && werte.map { (if (gruppiertWahl == "REGION") it.region else it.branche).ifBlank { "GLOBAL" } }.distinct().size < 2) "" else gruppiertWahl
    val nachRegion = gruppiert == "REGION"
    fun gruppe(w: AppState.HeatmapWert): String {
        if (gruppiert.isEmpty()) return ""
        val k = if (nachRegion) w.region else w.branche
        return when {
            k.isBlank() || k == "GLOBAL" -> S.heatmapOhneBranche
            nachRegion && k == "KRYPTO" -> S.ptGroup("CRYPTO")
            nachRegion -> S.regionName(k)
            else -> S.industryName(k)
        }
    }
    val zeit = HEATMAP_ZEITRAEUME.getOrElse(zeitraumNr) { Range.D1 }
    val voll = app.tryfolio.engine.HeatmapBeschriftung.VOLL_PROZENT.getOrElse(zeitraumNr) { 3.0 }
    fun t2(k: String, vararg w: String) = BildExportRundeTexte.text(de, k, *w)
    // Die Gruppierung steht im Titel und im Dateinamen: drei Bilder derselben Quelle sind sonst nicht zu unterscheiden
    val gruppeText = when (gruppiert) { "REGION" -> t2("heat.gruppiertRegion"); "BRANCHE" -> t2("heat.gruppiertBranche"); else -> "" }
    val gruppeDatei = when (gruppiert) { "REGION" -> "region"; "BRANCHE" -> "branche"; else -> "" }
    val auswahl = if (quelle == HeatmapQuelle.MARKT) t2("heat.marktAuswahl", state.MARKT_KACHELN.toString()) else ""
    val flaeche = when (quelle) {
        HeatmapQuelle.DEPOT -> t2("heat.flaecheDepot"); HeatmapQuelle.WATCHLIST -> t2("heat.flaecheGleich"); else -> t2("heat.flaecheMarkt")
    }
    val gesamt = when (quelle) {
        HeatmapQuelle.MARKT -> state.MARKT_KACHELN
        HeatmapQuelle.DEPOT, HeatmapQuelle.WATCHLIST -> null
        else -> app.tryfolio.market.Catalog.get().aktien.count { quelle in it.x }.takeIf { it > 0 }
    }
    val bild = BildExporte.HeatBild(
        titel = listOf(titel, auswahl, gruppeText).filter { it.isNotEmpty() }.joinToString(" · "), zeitraum = S.rangeCaption(zeit), stand = standMitZone(),
        kacheln = werte.map { BildExporte.HeatKachel(it.symbol, it.name, it.gewicht, it.aenderung, gruppe(it)) }, gruppiert = gruppiert.isNotEmpty(), voll = voll,
        flaeche = flaeche, gesamt = gesamt, namenZuerst = quelle == HeatmapQuelle.DEPOT || quelle == HeatmapQuelle.WATCHLIST,
        stellen = if (quelle == HeatmapQuelle.DEPOT || quelle == HeatmapQuelle.WATCHLIST) 2 else 1,
    )
    val datei = BildExporte.dateiname(BildExporte.Art.HEATMAP, quelle, listOf(S.rangeLabel(zeit), gruppeDatei).filter { it.isNotEmpty() }.joinToString("-"), java.time.LocalDate.now().toString())
    return BildExporte.heatmap(bild, de) to datei
}

// Heatmap eines Fonds oder Index (Seite des Wertpapiers): Flaeche nach Gewicht, Farbe nach der Tagesaenderung, dazu die
// Quelle und der Stand der Bestandteile (quelle). Eine Kachel ohne Kuerzel bekommt ihren Namen, die Restkachel heisst rest.
internal fun komponentenHeatmapSeite(
    name: String, symbol: String, liste: List<app.tryfolio.engine.Komponenten.Komponente>, etf: Boolean, rest: String, quelle: String,
): Pair<ExportSeite, String>? {
    val de = deutsch()
    val kacheln = app.tryfolio.engine.Komponenten.kacheln(liste, etf, rest)
    if (kacheln.isEmpty()) return null
    // Macht die Restkachel („Sonstige“, ohne Kursdaten) ein Viertel oder mehr der Flaeche aus, wird sie nicht gezeichnet: eine grosse Flaeche
    // ohne Aussage laesst die Karte leer wirken. Sie steht als Zeile unter dem Titel, die Anteile der Kacheln bleiben die im Fonds.
    val restKachel = kacheln.firstOrNull { it.rest }
    val gesamtGewicht = kacheln.sumOf { it.gewicht }.coerceAtLeast(1e-9)
    val restProzent = restKachel?.let { it.gewicht / gesamtGewicht * 100.0 }
    val ohneRest = restKachel != null && (restProzent ?: 0.0) >= 25.0
    val gezeichnet = if (ohneRest) kacheln.filter { !it.rest } else kacheln
    if (gezeichnet.isEmpty()) return null
    val bild = BildExporte.HeatBild(
        titel = S.heatmap + " · " + name, zeitraum = S.rangeCaption(Range.D1), stand = standMitZone(),
        kacheln = gezeichnet.map { BildExporte.HeatKachel(it.symbol.orEmpty(), it.name, it.gewicht, it.aenderung, "") },
        gruppiert = false, voll = app.tryfolio.engine.HeatmapBeschriftung.VOLL_PROZENT.first(), quelle = quelle,
        flaeche = if (ohneRest) BildExportRundeTexte.text(de, "heat.flaecheFondsRest", ExportFormat.zahl(restProzent ?: 0.0, 0, de), restKachel?.name.orEmpty())
            else BildExportRundeTexte.text(de, "heat.flaecheFonds"),
        anteilAnzeigen = true, bezug = if (ohneRest) gesamtGewicht else null,
    )
    val datei = BildExporte.dateiname(BildExporte.Art.HEATMAP, symbol, "bestand", java.time.LocalDate.now().toString())
    return BildExporte.heatmap(bild, de) to datei
}

// Depot als Bild: Knopf mit Vorschau und Schalter "Beträge verbergen" (dann nur Prozente). reihe: Depotwert je Zeitpunkt; ab und bis
// begrenzen den gewählten Zeitraum.
@Composable
internal fun DepotBildKnopf(state: AppState, reihe: app.tryfolio.market.Reihe?, ab: Long, bis: Long) {
    var offen by remember { mutableStateOf(false) }
    var verbergen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    BildExportKnopf(BildVorschauTexte.t("depot.knopf"), aktiv = (reihe?.size ?: 0) >= 2) { offen = true }
    if (offen) BildExportDialog(
        schluessel = verbergen, onZu = { offen = false }, onFehler = { state.showToast(S.exportFailed) },
        erzeugen = { depotSeite(state, reihe.orEmpty().filter { it.first >= ab && it.first <= bis }, verbergen) },
        unten = { VerbergenSchalter(verbergen) { verbergen = it } },
    )
}
