package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.engine.Analysis
import app.tryfolio.engine.EinstiegVergleich
import app.tryfolio.engine.Trading
import app.tryfolio.i18n.EinstiegTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs

// Two sections of the savings plan review (0.78): lump sum against installments across all start months and buying
// dips against stubbornly saving. Calculation in engine/EinstiegVergleich.kt, prices come from the tool.

private fun entryText(key: String, vararg w: String): String = EinstiegTexte.text(I18n.lang == Lang.DE, key, w.toList())

// Selection of both sections; lives in the tool so that it survives reloading the prices. horizont 0 = end of the
// installments, warten 0 = never.
internal class EinstiegWahl(raten: Int = 12, horizont: Int = 0, schwelle: Int = 10, warten: Int = 12) {
    var raten by mutableIntStateOf(raten)
    var horizont by mutableIntStateOf(horizont)
    var schwelle by mutableIntStateOf(schwelle)
    var warten by mutableIntStateOf(warten)
    var einmalOffen by mutableStateOf(false)
    var dipOffen by mutableStateOf(false)

    companion object {
        val Sicherung = listSaver<EinstiegWahl, Int>(
            save = { listOf(it.raten, it.horizont, it.schwelle, it.warten, if (it.einmalOffen) 1 else 0, if (it.dipOffen) 1 else 0) },
            restore = { l -> EinstiegWahl(l[0], l[1], l[2], l[3]).apply { einmalOffen = l[4] == 1; dipOffen = l[5] == 1 } },
        )
    }
}

@Composable
internal fun rememberEntryChoice(): EinstiegWahl = rememberSaveable(saver = EinstiegWahl.Sicherung) { EinstiegWahl() }

private val RATEN = listOf(6, 12, 24, 36)
private val HORIZONTE = listOf(60, 120)
private val SCHWELLEN = listOf(5, 10, 15, 20)
private val WARTEN = listOf(6, 12, 24, 0)

private fun monthOf(t: Long): String = Fmt.monthYear(YearMonth.from(Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())))

@Composable
internal fun EntrySections(
    name: String, daily: List<Candle>, divs: List<MarketApi.DividendEvent>, rate: Double, spreadBps: Double, wahl: EinstiegWahl,
) {
    val monate = remember(daily, divs) {
        EinstiegVergleich.monthEnds(Analysis.accumulating(daily.filter { it.close > 0 && it.close.isFinite() }, divs))
    }
    val kurse = remember(monate) { monate.map { it.kurs } }
    val kosten = remember(spreadBps) { EinstiegVergleich.Kosten(spreadBps) }
    SeparatorLine()
    LumpSumSection(name, monate, kurse, rate, kosten, wahl)
    SeparatorLine()
    PullbackSection(monate, kurse, rate, kosten, wahl)
    NoteInfo(entryText("hinweis", Fmt.parseEuroAmount(Trading.FEE, 0)))
}

@Composable
private fun Kopf(titel: String, kernzahl: String?, farbe: Color, satz: String, zusatz: String? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 14.dp)) {
        Text(titel, style = MaterialTheme.typography.titleSmall)
        if (kernzahl != null) Text(kernzahl, style = MaterialTheme.typography.headlineSmall, color = farbe, maxLines = 1, softWrap = false)
        Text(satz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        if (zusatz != null) Text(zusatz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LumpSumSection(name: String, monate: List<EinstiegVergleich.Monat>, kurse: List<Double>, rate: Double, kosten: EinstiegVergleich.Kosten, wahl: EinstiegWahl) {
    val raten = wahl.raten
    val betrag = rate * raten
    // Longer horizons only if the series has enough start months for them
    val horizonte = remember(kurse.size, raten) { HORIZONTE.filter { it > raten && kurse.size - it >= EinstiegVergleich.MIN_ZEITRAEUME } }
    val horizont = if (wahl.horizont in horizonte) wahl.horizont else raten
    val v = remember(kurse, betrag, raten, horizont, kosten) { EinstiegVergleich.lumpSumVsInstallments(kurse, betrag, raten, horizont, kosten) }
    val einstellungen: @Composable () -> Unit = {
        ToolChoice(entryText("einmal.raten"), RATEN.map { "$it" to it }, raten) { wahl.raten = it }
        if (horizonte.isNotEmpty()) ToolChoice(
            entryText("einmal.stand"), listOf(entryText("einmal.ende") to raten) + horizonte.map { S.toolYearsShort(it / 12) to it }, horizont,
        ) { wahl.horizont = if (it == raten) 0 else it }
    }
    if (v == null) {
        Kopf(entryText("einmal.titel"), null, Color.Unspecified, entryText("kurz"))
        einstellungen()
        Spacer(Modifier.height(12.dp))
        return
    }
    val blau = Kategorie.blau
    val ocker = Kategorie.ocker
    val nach = if (horizont % 12 == 0 && horizont > raten) entryText("jahren", "${horizont / 12}") else entryText("monaten", "$horizont")
    Kopf(
        entryText("einmal.titel"), Fmt.pct(v.anteil, 0), if (v.anteil >= 50) blau else ocker,
        entryText("einmal.satz", "${v.vorn}", "${v.faelle.size}"),
        entryText("einmal.aufbau", Fmt.parseEuroAmount(betrag, 0), "$raten", name, nach),
    )
    val h = remember(v) { EinstiegVergleich.histogram(v.faelle.map { it.vorsprung }) }
    if (h != null) LeadDistribution(h, ocker, blau)
    einstellungen()
    ExpandRow(
        entryText("details"), entryText("einmal.kurz", Fmt.signedPct(v.median, 1), Fmt.signedPct(v.mittel, 1)), wahl.einmalOffen,
    ) { wahl.einmalOffen = !wahl.einmalOffen }
    if (wahl.einmalOffen) {
        val signal = LocalSignal.current
        KeyValueRow(entryText("einmal.median"), Fmt.signedPct(v.median, 1), valueColor = signal.forChange(v.median))
        KeyValueRow(entryText("einmal.mittel"), Fmt.signedPct(v.mittel, 1), valueColor = signal.forChange(v.mittel))
        KeyValueRow(
            entryText("einmal.bester"), Fmt.signedPct(v.bester.vorsprung, 1), valueColor = signal.forChange(v.bester.vorsprung),
            hint = entryText("einmal.start", monthOf(monate[v.bester.start].t)),
        )
        KeyValueRow(
            entryText("einmal.schlechtester"), Fmt.signedPct(v.schlechtester.vorsprung, 1), valueColor = signal.forChange(v.schlechtester.vorsprung),
            hint = entryText("einmal.start", monthOf(monate[v.schlechtester.start].t)),
        )
        KeyValueRow(
            entryText("einmal.rueckgang"), entryText("paar", Fmt.pct(v.rueckgangEinmal, 1), Fmt.pct(v.rueckgangRaten, 1)),
            hint = entryText("einmal.rueckgangHint"),
        )
    }
    Spacer(Modifier.height(6.dp))
}

// Distribution of the lead: bar per class around the zero line in the middle, installments ahead on the left, lump sum
// ahead on the right. The labels are above and below the drawing, never on the bars.
@Composable
private fun LeadDistribution(h: EinstiegVergleich.Histogramm, links: Color, rechts: Color) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val achse = MaterialTheme.colorScheme.onSurface
    val grenze = remember(h) { maxOf(abs(h.klassen.first().von), abs(h.klassen.last().von + h.breite)) }
    val hoechste = remember(h) { h.klassen.maxOf { it.anzahl }.coerceAtLeast(1) }
    val klein = MaterialTheme.typography.labelSmall
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(entryText("achse.raten"), style = klein, color = links, modifier = Modifier.weight(1f))
            Text(entryText("achse.einmal"), style = klein, color = rechts, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
        Canvas(Modifier.fillMaxWidth().padding(top = 4.dp).height(96.dp)) {
            val boden = size.height - 1.dp.toPx()
            fun x(wert: Double) = (size.width * (wert + grenze) / (2 * grenze)).toFloat()
            val luecke = 1.dp.toPx()
            h.klassen.forEach { k ->
                if (k.anzahl == 0) return@forEach
                val x0 = x(k.von)
                val x1 = x(k.von + h.breite)
                val hoehe = (boden * k.anzahl / hoechste).coerceAtLeast(2.dp.toPx())
                barRect(if (k.von < 0) links else rechts, Offset(x0 + luecke / 2, boden - hoehe), Size((x1 - x0 - luecke).coerceAtLeast(1f), hoehe))
            }
            drawLine(grau.copy(alpha = 0.6f), Offset(0f, boden), Offset(size.width, boden), strokeWidth = 1.dp.toPx())
            drawLine(achse, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = 1.5.dp.toPx())
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            Text(Fmt.signedPct(-grenze, 0), style = klein, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
            Text(Fmt.pct(0.0, 0), style = klein, color = grau, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            Text(Fmt.signedPct(grenze, 0), style = klein, color = grau, maxLines = 1, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun PullbackSection(monate: List<EinstiegVergleich.Monat>, kurse: List<Double>, rate: Double, kosten: EinstiegVergleich.Kosten, wahl: EinstiegWahl) {
    val schwelle = wahl.schwelle
    val warten = wahl.warten.takeIf { it > 0 }
    val lauf = remember(kurse, rate, schwelle, warten, kosten) {
        EinstiegVergleich.dipBuying(kurse, EinstiegVergleich.runningHighs(kurse), rate, schwelle / 100.0, warten, kosten)
    }
    val roll = remember(kurse, rate, schwelle, warten, kosten) {
        EinstiegVergleich.bestHorizon(kurse.size)?.let { EinstiegVergleich.rollingDipBuying(kurse, rate, schwelle / 100.0, warten, it, kosten) }
    }
    val einstellungen: @Composable () -> Unit = {
        ToolChoice(entryText("dip.schwelle"), SCHWELLEN.map { Fmt.pct(it.toDouble(), 0) to it }, schwelle) { wahl.schwelle = it }
        ToolChoice(entryText("dip.hoechst"), WARTEN.map { (if (it == 0) entryText("dip.nie") else "$it") to it }, wahl.warten) { wahl.warten = it }
    }
    // With less than one year of price history the comparison says nothing
    if (lauf == null || lauf.bis - lauf.von < EinstiegVergleich.MIN_ZEITRAEUME) {
        Kopf(entryText("dip.titel"), null, Color.Unspecified, entryText("kurz"))
        einstellungen()
        return
    }
    val signal = LocalSignal.current
    val sturFarbe = Kategorie.blau
    val wartenFarbe = Kategorie.ocker
    val beginn = monthOf(monate[lauf.von].t)
    if (roll != null) Kopf(
        entryText("dip.titel"), Fmt.pct(roll.anteil, 0), if (roll.anteil >= 50) wartenFarbe else sturFarbe,
        entryText("dip.satz", "${roll.vorn}", "${roll.zeitraeume}", "${roll.horizont / 12}"),
    ) else Kopf(
        entryText("dip.titel"), Fmt.signedPct(lauf.vorsprung, 1), signal.forChange(lauf.vorsprung), entryText("dip.satzGanz", beginn),
    )
    Spacer(Modifier.height(4.dp))
    KeyValueRow(entryText("dip.stur"), Fmt.parseEuroAmount(lauf.endStur, 0))
    KeyValueRow(entryText("dip.warten"), Fmt.parseEuroAmount(lauf.endWarten, 0), valueColor = signal.forChange(lauf.endWarten - lauf.endStur))
    val zeiten = remember(monate, lauf) { monate.subList(lauf.von, lauf.bis + 1).map { it.t } }
    ComparisonChart(
        linien = listOf(
            Linie(entryText("dip.stur"), zeiten.zip(lauf.verlaufStur), sturFarbe),
            Linie(entryText("dip.warten"), zeiten.zip(lauf.verlaufWarten), wartenFarbe),
        ),
        format = { Fmt.parseEuroAmount(it, 0) },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        datumKopf = false,
    )
    KeyValueRow(entryText("dip.liegen"), entryText("monate", Fmt.num(lauf.wartenMittel, 1)))
    KeyValueRow(entryText("dip.laengste"), entryText("monate", "${lauf.wartenLaengste}"))
    einstellungen()
    ExpandRow(
        entryText("details"),
        if (roll != null) entryText("dip.kurz", "${lauf.kaeufe}", Fmt.signedPct(roll.median, 1)) else entryText("dip.kurzGanz", "${lauf.kaeufe}"),
        wahl.dipOffen,
    ) { wahl.dipOffen = !wahl.dipOffen }
    if (wahl.dipOffen) {
        KeyValueRow(entryText("dip.seit", beginn), Fmt.parseEuroAmount(lauf.eingezahlt, 0))
        if (roll != null) KeyValueRow(entryText("dip.ganz", beginn), Fmt.signedPct(lauf.vorsprung, 1), valueColor = signal.forChange(lauf.vorsprung))
        KeyValueRow(entryText("dip.kaeufe"), "${lauf.kaeufe}")
        if (lauf.restBar > 0) KeyValueRow(entryText("dip.rest"), Fmt.parseEuroAmount(lauf.restBar, 0))
        if (roll != null) {
            KeyValueRow(entryText("dip.median"), Fmt.signedPct(roll.median, 1), valueColor = signal.forChange(roll.median))
            KeyValueRow(entryText("dip.mittel"), Fmt.signedPct(roll.mittel, 1), valueColor = signal.forChange(roll.mittel))
        }
    }
}
