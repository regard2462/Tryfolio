package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Blattaufbau
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.StromMarkt
import app.tryfolio.i18n.S
import app.tryfolio.i18n.StromTexte
import app.tryfolio.market.StromAbruf
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

// Electricity in the country sheet ("Strom" section): wholesale price (day-ahead) of the country's bidding zone with daily value,
// assessment and history of the last 30 days, only with the ENTSO-E token under access credentials. For Germany additionally generation
// by source and consumption from SMARD, without a key. Both first show the stored state and then reload.

private const val TAG_MS = 86_400_000L
private const val STUNDE_MS = 3_600_000L

private fun st(key: String, vararg w: String) = StromTexte.t(key, *w)

private fun dayText(tag: Long) = Fmt.dayMonthNumWithYear(tag * TAG_MS + TAG_MS / 2)

private fun powerMessageKey(m: StromAbruf.Meldung?): String = when (m) {
    StromAbruf.Meldung.SCHLUESSEL -> "m.schluessel"
    StromAbruf.Meldung.ABGELEHNT -> "m.abgelehnt"
    StromAbruf.Meldung.LIMIT -> "m.limit"
    StromAbruf.Meldung.NETZ -> "m.netz"
    StromAbruf.Meldung.KEINE_DATEN, null -> "m.keine"
}

@Composable
internal fun CountryPower(state: AppState, land: GlobusLand, onOpen: (String) -> Unit) {
    val zone = remember(land.a2) { StromMarkt.zone(land.a2) } ?: return
    val deutschland = zone.a2 == "DE"
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val mitToken = StromMarkt.isTokenValid(settings.keyEntsoe)
    // Without a token Energy-Charts delivers the prices of the countries for which it offers them freely
    val ec = !mitToken && StromMarkt.energyChartsZone(zone.a2) != null
    val laden = mitToken || ec
    // [Jank] State kept in the sheet: when scrolling back the section is immediately there at full height
    var preise by rememberSheetState("strom.preise") { null as StromAbruf.Preise? }
    var preiseFertig by rememberSheetState("strom.preiseFertig.$laden") { !laden }
    var erzeugung by rememberSheetState("strom.erzeugung") { null as StromAbruf.Erzeugung? }
    var erzeugungFertig by rememberSheetState("strom.erzeugungFertig") { !deutschland }
    var info by remember(zone.a2) { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(zone.a2, mitToken) {
        if (preise == null) preise = withContext(Dispatchers.IO) { state.savedPowerPrices(zone.a2) } ?: preise
        if (!laden || preiseFertig) return@LaunchedEffect
        preise = rethrowCancellation { state.powerPrices(zone.a2) }.getOrNull() ?: preise
        preiseFertig = true
    }
    LaunchedEffect(deutschland) {
        if (!deutschland || erzeugungFertig) return@LaunchedEffect
        erzeugung = withContext(Dispatchers.IO) { state.storedPowerGeneration() } ?: erzeugung
        erzeugung = rethrowCancellation { state.electricityGeneration() }.getOrNull() ?: erzeugung
        erzeugungFertig = true
    }

    val heute = remember { Math.floorDiv(System.currentTimeMillis(), TAG_MS) }
    val tage = preise?.tage.orEmpty()
    val lage = remember(tage, heute) { StromMarkt.situationOf(tage, heute) }
    val mix = remember(erzeugung) { erzeugung?.reihen?.let(StromMarkt::mix) }
    val signal = LocalSignal.current

    CountrySection(st("titel"), "strom") {
        // ---- Wholesale price of the bidding zone
        val zusatz = zone.zusatz?.let { " ($it)" }.orEmpty()
        when {
            lage != null -> {
                val t = lage.tag
                val titel = (if (t.tag == heute) st("preis.heute") else st("preis.am", dayText(t.tag))) + zusatz
                LbRow(titel, Fmt.num(t.mittel, 1) + " " + st("einheit")) { info = st("info.titel") to st("info.preis") }
                StromMarkt.tomorrowPrices(tage, heute)?.let { LbRow(st("morgen"), Fmt.num(it.mittel, 1) + " " + st("einheit")) }
                lage.gegenVortag?.let { PowerChange(st("vortag"), it) }
                lage.gegenSchnitt?.let { PowerChange(st("schnitt"), it) }
                LbRow(st("spanne"), st("spanne.wert", Fmt.num(t.min, 0), Fmt.num(t.max, 0)))
                val verlauf = tage.filter { it.tag <= heute }.takeLast(30)
                if (verlauf.size >= 3) {
                    LbSubHeader(st("verlauf"))
                    PowerCurve(verlauf.map { it.mittel }, dayText(verlauf.first().tag), dayText(verlauf.last().tag)) { Fmt.num(it, 0) }
                }
                PowerMessage(preise?.meldung, preise?.stand ?: 0L)
                SourceBar(listOf(if (preise?.ec == true) st("quelle.ec") to StromMarkt.EC_SEITE else st("quelle.entsoe") to StromMarkt.ENTSOE_SEITE))
            }
            !laden -> PowerWithoutToken { onOpen("zugaenge") }
            !preiseFertig && tage.isEmpty() ->
                Text(S.loading, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
            else -> PowerMessage(preise?.meldung ?: StromAbruf.Meldung.KEINE_DATEN, 0L)
        }

        // ---- Generation and consumption in Germany
        if (deutschland) {
            LbSubHeader(st("erz.titel"))
            when {
                mix != null -> {
                    val reihen = erzeugung?.reihen.orEmpty()
                    LbRow(st("erz.erneuerbar"), Fmt.pct(mix.erneuerbar, 0), signal.up) { info = st("erz.info.titel") to st("erz.info") }
                    val fossil = MaterialTheme.colorScheme.onSurfaceVariant
                    BalkenListe(mix.anteile.filter { it.prozent >= 0.1 }.map {
                        BalkenZeile(st("q." + it.schluessel), Blattaufbau.barFraction(it.prozent), Fmt.pct(it.prozent, 1), if (it.erneuerbar) signal.up else fossil)
                    })
                    StromMarkt.last(reihen["last"].orEmpty())?.let { l ->
                        LbRow(st("erz.verbrauch"), st("gw", Fmt.num(l.jetzt / 1000.0, 1)))
                        LbRow(st("erz.verbrauch24"), st("gw", Fmt.num(l.mittel24 / 1000.0, 1)))
                    }
                    val verlauf = remember(reihen) { StromMarkt.renewableShareSeries(reihen) }
                    if (verlauf.size >= 12) {
                        LbSubHeader(st("erz.verlauf"))
                        PowerCurve(verlauf.map { it.second }, Fmt.dayMonthNum(verlauf.first().first), Fmt.dayMonthNum(verlauf.last().first)) { Fmt.pct(it, 0) }
                    }
                    LbNote(st("erz.bis", Fmt.dateTime(mix.bis + STUNDE_MS)))
                    erzeugung?.meldung?.let { PowerMessage(it, 0L) }
                    SourceBar(listOf(st("quelle.smard") to StromMarkt.SMARD_SEITE))
                }
                !erzeugungFertig ->
                    Text(S.loading, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                else -> PowerMessage(erzeugung?.meldung ?: StromAbruf.Meldung.KEINE_DATEN, 0L)
            }
        }
    }
    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
}

// Message about the last fetch in the error colour, otherwise for a known state its time
@Composable
private fun PowerMessage(m: StromAbruf.Meldung?, stand: Long) {
    if (m != null) {
        Text(
            st(powerMessageKey(m)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        )
    } else if (stand > 0L) LbNote(st("stand", Fmt.dateTime(stand)))
}

// Change in percent with a drawn triangle, label on the left and value on the right on one line
@Composable
private fun PowerChange(label: String, prozent: Double) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        ChangeValue(prozent, Fmt.pct(abs(prozent), 1), style = MaterialTheme.typography.bodyMedium)
    }
}

// Without a token: one row that leads to the access credentials
@Composable
private fun PowerWithoutToken(onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(st("ohne"), style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link, modifier = Modifier.weight(1f))
        ChevronRight()
    }
}

// History line with high and low at the left edge (outside the data) and the first and last day below it
@Composable
private fun PowerCurve(werte: List<Double>, links: String, rechts: String, format: (Double) -> String) {
    if (werte.size < 2) return
    val lo = werte.min()
    val hi = werte.max()
    val linie = MaterialTheme.colorScheme.primary
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val stil = MaterialTheme.typography.labelSmall
    val messer = rememberTextMeasurer()
    val tHi = remember(hi, stil) { messer.measure(format(hi), stil) }
    val tLo = remember(lo, stil) { messer.measure(format(lo), stil) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Canvas(Modifier.fillMaxWidth().height(84.dp)) {
            val rand = 8.dp.toPx()
            val x0 = 44.dp.toPx()
            val breite = size.width - x0
            val oben = rand
            val unten = size.height - rand
            val spanne = (hi - lo).takeIf { it > 0.0 } ?: 1.0
            fun x(i: Int) = x0 + breite * i / (werte.size - 1)
            fun y(v: Double) = unten - ((v - lo) / spanne).toFloat() * (unten - oben)
            drawLine(grau.copy(alpha = 0.25f), Offset(x0, oben), Offset(size.width, oben), 1.dp.toPx())
            drawLine(grau.copy(alpha = 0.25f), Offset(x0, unten), Offset(size.width, unten), 1.dp.toPx())
            val pfad = Path()
            werte.forEachIndexed { i, v -> if (i == 0) pfad.moveTo(x(i), y(v)) else pfad.lineTo(x(i), y(v)) }
            val flaeche = Path().apply {
                addPath(pfad)
                lineTo(x(werte.size - 1), unten)
                lineTo(x(0), unten)
                close()
            }
            drawPath(flaeche, linie.copy(alpha = 0.12f))
            drawPath(pfad, linie, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawText(tHi, color = grau, topLeft = Offset(0f, (oben - tHi.size.height / 2f).coerceAtLeast(0f)))
            drawText(tLo, color = grau, topLeft = Offset(0f, (unten - tLo.size.height / 2f).coerceAtMost(size.height - tLo.size.height)))
        }
        Row(Modifier.fillMaxWidth().padding(start = 44.dp, top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(links, style = stil, color = grau, maxLines = 1, softWrap = false)
            Text(rechts, style = stil, color = grau, maxLines = 1, softWrap = false)
        }
    }
}
