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
import app.tryfolio.plattform.pageAsPng
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Places that generate an image (advanced chart, portfolio, heatmap) and show it in the common preview (ui/BildVorschau.kt).
// Page layout and texts are in engine/BildExporte.kt, the PNG is drawn by plattform/Seitenausgabe.kt.

private fun inGerman() = I18n.lang == Lang.DE

// Date and time of generation with time zone, for example „19.11.2026, 01:16 (UTC+1)“
private fun timestampWithZone(): String = Fmt.dateTime(System.currentTimeMillis()) + " (" + app.tryfolio.engine.ExportHilfen.zone(java.time.ZonedDateTime.now().offset.totalSeconds) + ")"

// Icon at the top right next to the title; on iOS there is no image, then it is left out
@Composable
internal fun ImageExportButton(beschreibung: String, aktiv: Boolean = true, onClick: () -> Unit) {
    if (!exportBildMoeglich) return
    IconButton(onClick = onClick, enabled = aktiv) {
        Icon(Icons.Outlined.FileDownload, beschreibung, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
    }
}

// Generates the image once (off the main thread) and shows the preview. If schluessel changes (e.g. the switch to hide
// amounts), a new image is created; until then the old one stays. If it fails, onZu goes to onFehler.
@Composable
internal fun ImageExportDialog(
    schluessel: Any?, createExport: suspend () -> Pair<ExportSeite, String>?, onZu: () -> Unit, onFehler: () -> Unit,
    unten: (@Composable () -> Unit)? = null,
) {
    var ergebnis by remember { mutableStateOf<Pair<ByteArray, String>?>(null) }
    LaunchedEffect(schluessel) {
        val neu = runCatching {
            val (seite, name) = createExport() ?: return@runCatching null
            withContext(Dispatchers.Default) { pageAsPng(seite, 1080) }?.let { it to name }
        }.getOrNull()
        if (neu == null) { onFehler(); onZu() } else ergebnis = neu
    }
    ergebnis?.let { (bytes, name) -> ImagePreview(bytes, name, onZu = onZu, unten = unten) }
}

// „Beträge verbergen“ switch below the preview
@Composable
internal fun HideAmountsToggle(an: Boolean, onWechsel: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(BildVorschauTexte.t("verbergen"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = an, onCheckedChange = onWechsel, modifier = Modifier.tradeDescription(BildVorschauTexte.t("verbergen")))
    }
}

// ------------------------------------------------------------ Chart

// The visible advanced chart: candles or line, indicators in the price and below it, drawings
internal fun chartExportPage(
    name: String, kuerzel: String, zeitraum: String, kerzenEuro: List<Candle>, linie: Boolean,
    ergebnisse: Map<ChartIndikatoren.Indikator, ChartIndikatoren.Ergebnis>, zeichnungenEuro: List<Zeichnung>, intraday: Boolean,
    // The source that actually delivered the price history (Runde9bLogik.chartSourceLabel), not fixed Yahoo Finance
    quelle: String = app.tryfolio.engine.Runde9bLogik.chartSourceLabel(null, null, kuerzel, false, inGerman()),
): Pair<ExportSeite, String> {
    val de = inGerman()
    val jetzt = System.currentTimeMillis()
    // Data as of, with time and time zone
    val datum = Fmt.dateTime(jetzt) + " (" + app.tryfolio.engine.ExportHilfen.zone(java.time.ZonedDateTime.now().offset.totalSeconds) + ")"
    // The candles are in euros, the chart shows the display currency: the image states the same numbers and the currency
    val f = Fmt.anzeigeJeEuro.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
    val kerzen = if (f == 1.0) kerzenEuro else kerzenEuro.map { it.copy(open = it.open * f, high = it.high * f, low = it.low * f, close = it.close * f) }
    val zeichnungen = if (f == 1.0) zeichnungenEuro else zeichnungenEuro.map { it.copy(p1 = it.p1 * f, p2 = it.p2 * f, punkte = it.punkte.map { q -> q.copy(p = q.p * f) }) }
    val ueber = ChartIndikatoren.Indikator.entries.filter { it.ort == ChartIndikatoren.Ort.KURS }.mapNotNull { ergebnisse[it] }.flatMap { it.linien }
        .let { l -> if (f == 1.0) l else l.map { x -> x.copy(werte = x.werte.map { v -> v?.times(f) }) } }
    fun ct(k: String) = app.tryfolio.i18n.ChartExportTexte.text(de, k)
    // A ticker with a currency suffix (BTC-EUR) is a crypto pair: its volume is a turnover in the counter currency, not a unit count
    val paar = kuerzel.length > 4 && kuerzel[kuerzel.length - 4] == '-' && kuerzel.takeLast(3).all { it.isUpperCase() }
    val umsatzWaehrung = if (paar) kuerzel.takeLast(3) else ""
    val volumenEinheit = if (paar) ct("vol.umsatz").replace("{0}", umsatzWaehrung) else ct("vol.einheit")
    val felder = ChartIndikatoren.Indikator.entries.filter { it.ort == ChartIndikatoren.Ort.UNTEN }
        .mapNotNull { i -> ergebnisse[i]?.let { BildExporte.ChartFeld(S.chartIndicatorName(i.key) + (if (i == ChartIndikatoren.Indikator.VOLUMEN) " (" + volumenEinheit + ")" else ""), it) } }
    // Legend: candles or line, then one line per shown indicator with the colors of its lines; series starting later get a note
    val legende = ArrayList<String>()
    val farben = ArrayList<List<Int>>()
    legende += if (linie) ct("linie") else ct("kerzen")
    farben += emptyList<Int>()
    val aktive = ChartIndikatoren.Indikator.entries.filter { ergebnisse[it] != null }
    for (i in aktive) {
        val beschreibung = if (i == ChartIndikatoren.Indikator.VOLUMEN && paar) ct("ind.volumenUmsatz") else ct("ind." + i.key)
        legende += S.chartIndicatorName(i.key) + ": " + beschreibung
        farben += (ergebnisse[i]?.linien.orEmpty()).flatMap { u ->
            when (u.farbe) {
                // In the price the image draws such lines grey (only bars below the price are green or red by direction)
                ChartIndikatoren.FARBE_RICHTUNG, ChartIndikatoren.FARBE_VORZEICHEN ->
                    if (i.ort == ChartIndikatoren.Ort.KURS) listOf(app.tryfolio.engine.ExportFarbe.GRAU) else listOf(app.tryfolio.engine.ExportFarbe.GRUEN, app.tryfolio.engine.ExportFarbe.ROT)
                else -> listOf(BildExporte.indicatorLineColor(u.farbe))
            }
        }.distinct()
    }
    if (aktive.any { i -> ergebnisse[i]?.linien?.any { l -> l.werte.firstOrNull() == null } == true }) { legende += ct("spaeter"); farben += emptyList<Int>() }
    // Last closing price with the day of the last candle: otherwise header, chart and other files state different points in time
    val letzter = kerzen.lastOrNull()?.let { k ->
        val tag = if (intraday) Fmt.dateTime(k.t) else Fmt.date(k.t)
        ct("letzter").replace("{0}", app.tryfolio.engine.ExportFormat.priceFor(k.close, de) + " " + Fmt.anzeigeWaehrung).replace("{1}", tag)
    }.orEmpty()
    val achse = if (kerzen.size < 2) emptyList() else {
        val f: (Long) -> String = { if (intraday) Fmt.dateTime(it) else Fmt.date(it) }
        if (intraday) listOf(f(kerzen.first().t), f(kerzen.last().t)) else listOf(f(kerzen.first().t), f(kerzen[kerzen.size / 2].t), f(kerzen.last().t))
    }
    val bild = BildExporte.ChartBild(name, if (paar) kuerzel.dropLast(4) else kuerzel, zeitraum + "  " + (if (de) "in " else "in ") + Fmt.anzeigeWaehrung, datum, quelle, kerzen, linie, ueber, felder, zeichnungen, achse, legende, letzter, farben)
    // File name by content: a pair like BTC-EUR is named by asset and display currency (BTC-USD), not by the quotation
    val dateiKennung = if (paar) kuerzel.dropLast(3) + Fmt.anzeigeWaehrung else kuerzel
    val datei = BildExporte.fileNameFor(BildExporte.Art.CHART, dateiKennung, zeitraum, java.time.LocalDate.now().toString())
    return BildExporte.chart(bild, de) to datei
}

// ------------------------------------------------------------ Portfolio

internal fun portfolioExportPage(
    state: AppState, kurve: List<Pair<Long, Double>>, verbergen: Boolean,
): Pair<ExportSeite, String> {
    val de = inGerman()
    val v = state.valuation.value
    // The image is in the app's display currency (as with the chart), the calculation in euros
    val f = Fmt.anzeigeJeEuro.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
    val basis = v.total.takeIf { it > 0 } ?: 1.0
    fun t2(k: String, vararg w: String) = BildExportRundeTexte.text(de, k, *w)
    // Shares of the total portfolio: securities, cash and open bets add up to 100 percent
    val zeilen = ArrayList<BildExporte.DepotZeile>()
    for (p in v.positions.filter { it.value > 0 }) {
        val name = if (p.position.isDerivative) t2("depot.basiswert", p.position.name, p.position.symbol) else BildExporte.abbreviatedName(p.position.name)
        // Without a previous day price (bond) no change: "–" instead of 0,00 %
        val aenderung = p.dayChangePct.takeIf { x -> p.prevPrice > 0 && x.isFinite() }
        zeilen += BildExporte.DepotZeile(name, p.value * f, p.value / basis * 100.0, aenderung, ohneKurs = aenderung == null)
    }
    if (v.cash > 0) zeilen += BildExporte.DepotZeile(t2("depot.bargeld"), v.cash * f, v.cash / basis * 100.0, null)
    if (v.wetten > 0) zeilen += BildExporte.DepotZeile(t2("depot.wetten"), v.wetten * f, v.wetten / basis * 100.0, null)
    val von = kurve.firstOrNull()?.first
    val bis = kurve.lastOrNull()?.first
    // Over several days only dates, otherwise with time (a trading day consists of many points in time)
    val mehrtaegig = von != null && bis != null && bis - von > 2 * 86_400_000L
    fun timeOf(t: Long) = if (mehrtaegig) Fmt.date(t) else Fmt.dateTime(t)
    val zeitraum = if (von != null && bis != null) t2("depot.bis", timeOf(von), timeOf(bis)) else ""
    // One calculation, with a named reference value: today in percent of yesterday's portfolio value; the securities alone are below
    val gestern = v.total - v.dayChange
    val tagProzent = if (gestern > 0) v.dayChange / gestern * 100.0 else v.dayChangePct
    val hinweise = if (verbergen) emptyList() else listOf(
        t2("depot.bezugDepot"), t2("depot.bezugWertpapiere", ExportFormat.percentOf(v.dayChangePct, 2, de, true)),
    )
    val bild = BildExporte.DepotBild(
        titel = t2("depot.titel"), zeitraum = zeitraum, datum = timestampWithZone(), waehrung = Fmt.anzeigeWaehrung,
        gesamt = v.total * f, tagBetrag = v.dayChange * f, tagProzent = tagProzent,
        kurve = kurve.map { it.second }, kurveVon = von?.let { timeOf(it) }.orEmpty(), kurveBis = bis?.let { timeOf(it) }.orEmpty(),
        positionen = zeilen, verbergen = verbergen, hinweise = hinweise,
        verlaufText = t2(if (verbergen) "depot.verlaufProzent" else "depot.verlaufIndex"),
    )
    val datei = BildExporte.fileNameFor(BildExporte.Art.DEPOT, "", if (verbergen) "prozent" else "", java.time.LocalDate.now().toString())
    return BildExporte.portfolioOf(bild, de) to datei
}

// ------------------------------------------------------------ Heatmap

// Grouped like HeatmapScreen: none, by industry ("BRANCHE") or world region ("REGION")
internal suspend fun heatmapExportPage(state: AppState, quelleWahl: String, titel: String, zeitraumNr: Int, gruppiertWahl: String): Pair<ExportSeite, String>? {
    val de = inGerman()
    val quelle = quelleWahl
    val tage = app.tryfolio.engine.Branchentrends.ZEITRAEUME.getOrElse(zeitraumNr) { 1 }
    val werte = state.heatmapFor(quelle, tage)
    if (werte.isEmpty()) return null
    // A single group alone (all 30 stocks of the Dow Jones in „Nordamerika“) is no grouping: the image stays ungrouped, without a header bar
    val gruppiert = if (gruppiertWahl.isNotEmpty() && werte.map { (if (gruppiertWahl == "REGION") it.region else it.branche).ifBlank { "GLOBAL" } }.distinct().size < 2) "" else gruppiertWahl
    val nachRegion = gruppiert == "REGION"
    fun groupFor(w: AppState.HeatmapWert): String {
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
    // The grouping is in the title and in the file name: otherwise three images of the same source cannot be told apart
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
        titel = listOf(titel, auswahl, gruppeText).filter { it.isNotEmpty() }.joinToString("  "), zeitraum = S.rangeCaption(zeit), stand = timestampWithZone(),
        kacheln = werte.map { BildExporte.HeatKachel(it.symbol, it.name, it.gewicht, it.aenderung, groupFor(it)) }, gruppiert = gruppiert.isNotEmpty(), voll = voll,
        flaeche = flaeche, gesamt = gesamt, namenZuerst = quelle == HeatmapQuelle.DEPOT || quelle == HeatmapQuelle.WATCHLIST,
        stellen = if (quelle == HeatmapQuelle.DEPOT || quelle == HeatmapQuelle.WATCHLIST) 2 else 1,
    )
    val datei = BildExporte.fileNameFor(BildExporte.Art.HEATMAP, quelle, listOf(S.rangeLabel(zeit), gruppeDatei).filter { it.isNotEmpty() }.joinToString("-"), java.time.LocalDate.now().toString())
    return BildExporte.heatmapFor(bild, de) to datei
}

// Heatmap of a fund or index (security page): area by weight, color by daily change, plus the
// source and date of the constituents (quelle). A tile without a ticker gets its name, the remainder tile is called rest.
internal fun componentHeatmapExportPage(
    name: String, symbol: String, liste: List<app.tryfolio.engine.Komponenten.Komponente>, etf: Boolean, rest: String, quelle: String,
): Pair<ExportSeite, String>? {
    val de = inGerman()
    val kacheln = app.tryfolio.engine.Komponenten.tilesOf(liste, etf, rest)
    if (kacheln.isEmpty()) return null
    // If the remainder tile („Sonstige“, without price data) takes up a quarter or more of the area, it is not drawn: a large area
    // with no information makes the map look empty. It is listed as a line below the title, the tiles' shares remain those in the fund.
    val restKachel = kacheln.firstOrNull { it.rest }
    val gesamtGewicht = kacheln.sumOf { it.gewicht }.coerceAtLeast(1e-9)
    val restProzent = restKachel?.let { it.gewicht / gesamtGewicht * 100.0 }
    val ohneRest = restKachel != null && (restProzent ?: 0.0) >= 25.0
    val gezeichnet = if (ohneRest) kacheln.filter { !it.rest } else kacheln
    if (gezeichnet.isEmpty()) return null
    val bild = BildExporte.HeatBild(
        titel = S.heatmap + "  " + name, zeitraum = S.rangeCaption(Range.D1), stand = timestampWithZone(),
        kacheln = gezeichnet.map { BildExporte.HeatKachel(it.symbol.orEmpty(), it.name, it.gewicht, it.aenderung, "") },
        gruppiert = false, voll = app.tryfolio.engine.HeatmapBeschriftung.VOLL_PROZENT.first(), quelle = quelle,
        flaeche = if (ohneRest) BildExportRundeTexte.text(de, "heat.flaecheFondsRest", ExportFormat.numberFrom(restProzent ?: 0.0, 0, de), restKachel?.name.orEmpty())
            else BildExportRundeTexte.text(de, "heat.flaecheFonds"),
        anteilAnzeigen = true, bezug = if (ohneRest) gesamtGewicht else null,
    )
    val datei = BildExporte.fileNameFor(BildExporte.Art.HEATMAP, symbol, "bestand", java.time.LocalDate.now().toString())
    return BildExporte.heatmapFor(bild, de) to datei
}

// Portfolio as an image: button with preview and switch "Beträge verbergen" (then only percentages). reihe: portfolio value per point in time; ab and bis
// bound the selected period.
@Composable
internal fun PortfolioImageButton(state: AppState, reihe: app.tryfolio.market.Reihe?, ab: Long, bis: Long) {
    var offen by remember { mutableStateOf(false) }
    var verbergen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    ImageExportButton(BildVorschauTexte.t("depot.knopf"), aktiv = (reihe?.size ?: 0) >= 2) { offen = true }
    if (offen) ImageExportDialog(
        schluessel = verbergen, onZu = { offen = false }, onFehler = { state.showToast(S.exportFailed) },
        createExport = { portfolioExportPage(state, reihe.orEmpty().filter { it.first >= ab && it.first <= bis }, verbergen) },
        unten = { HideAmountsToggle(verbergen) { verbergen = it } },
    )
}
