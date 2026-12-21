package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.OelWelt
import app.tryfolio.i18n.I18n
import app.tryfolio.data.Lang
import app.tryfolio.i18n.S

// Oil worldwide on the oil page (0.78), next to the US inventories: production, consumption, OPEC+ crude, spare
// capacity and OECD inventories as core rows, below them expandable by region and country with history since 2022. Data from
// the data bundle (engine/OelWelt.kt), without a fetch. Each row is an entry of the page list.

@Composable
internal fun WorldOilLoader(merker: SeitenMerker) {
    val d = OelWelt.datei
    val offen by merker.zustand("oelwelt/offen") { emptySet<String>() }
    val sprache = I18n.lang
    // Older than the file's profile allows: no section
    val veraltet = remember(d) { d != null && app.tryfolio.engine.Alter.zustand(d.stand, app.tryfolio.engine.Alter.ageProfileFor(OelWelt.DATEI), System.currentTimeMillis()) == app.tryfolio.engine.Alter.Zustand.VERALTET }
    if (d != null && !veraltet) ReportSources(EIA_QUELLE)
    val modell = remember(d, offen, sprache, veraltet) { if (d == null || veraltet) null else worldOilModel(merker, d, offen) }
    ReportModel(merker, "oelwelt", modell)
}

internal fun LazyListScope.worldOilSection(merker: SeitenMerker) {
    listSection(merker, "oelwelt")
}

private fun countryNameOf(l: OelWelt.Land) = if (I18n.lang == Lang.DE) l.de else l.en

private fun worldOilModel(merker: SeitenMerker, d: OelWelt.Datei, offen: Set<String>): ListenModell {
    val zustand = merker.zustand("oelwelt/offen") { emptySet<String>() }
    // The loader is at the top of the list and is often already discarded when tapping further down: therefore set the model again
    // here, otherwise the row would stay closed until the card's header comes back into view
    fun toggleIt(k: String) {
        zustand.value = if (k in zustand.value) zustand.value - k else zustand.value + k
        merker.zustand<ListenModell?>("modell/oelwelt") { null }.value = worldOilModel(merker, d, zustand.value)
    }
    val zeilen = ArrayList<ZeilenDaten>()
    val istMs = OelWelt.ms(d.istMonat)
    val monat = java.time.LocalDate.ofEpochDay(istMs / 86_400_000L).let { Fmt.monthYear(java.time.YearMonth.of(it.year, it.monthValue)) }
    zeilen.add(ZeilenDaten("unter") { DotSeparatedText(S.rawForm("ow.unter", listOf(monat)), Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp)) })

    // A table row from a series; stellen: decimal places of the value
    fun seriesOf(key: String, name: String, w: List<Double?>, stellen: Int = 2, stufe: Int = 0, pfeil: Boolean? = null, unter: String? = null, onClick: (() -> Unit)? = null) {
        val wert = OelWelt.valueFor(w) ?: return
        val verlauf = OelWelt.historyOf(w)
        zeilen.add(ZeilenDaten(key) { OilRow(name, verlauf, Fmt.num(wert.jetzt, stellen), wert.aenderung, stufe, pfeil, unter, onClick) })
    }
    seriesOf("k-foerderung", S.rawForm("ow.foerderung"), d.foerderung.welt)
    seriesOf("k-verbrauch", S.rawForm("ow.verbrauch"), d.verbrauch.welt)
    seriesOf("k-opecplus", S.rawForm("ow.opecplus"), d.rohoel.opecplus)
    seriesOf("k-frei", S.rawForm("ow.frei"), d.rohoel.frei)
    seriesOf("k-ausfall", S.rawForm("ow.ausfall"), d.rohoel.ausfallOpec.zip(d.rohoel.ausfallAndere) { a, b -> if (a == null || b == null) null else a + b })
    seriesOf("k-lager", S.rawForm("ow.lager"), d.lager.oecd, stellen = 0)
    // EIA forecast: average of the next full calendar year
    d.prognose?.let { p ->
        val ab = d.istMonat + 1
        OelWelt.annualMeans(p.foerderung, ab).lastOrNull()?.let { (jahr, v) ->
            zeilen.add(ZeilenDaten("p-foerderung") { KeyValueRow(S.rawForm("ow.prognoseF", listOf(jahr.toString())), Fmt.num(v, 2)) })
        }
        OelWelt.annualMeans(p.verbrauch, ab).lastOrNull()?.let { (jahr, v) ->
            zeilen.add(ZeilenDaten("p-verbrauch") { KeyValueRow(S.rawForm("ow.prognoseV", listOf(jahr.toString())), Fmt.num(v, 2)) })
        }
    }

    // Regions with countries: header row, expanded one row per region, below it its countries and the rest
    fun groupsOf(kennung: String, gruppen: List<OelWelt.Gruppe>) {
        val auf = kennung in offen
        val laender = gruppen.sumOf { it.laender.size }
        zeilen.add(ZeilenDaten("kopf-$kennung") {
            ExpandRow(S.rawForm("ow.jeLand.$kennung"), S.rawForm("ow.jeLandUnter", listOf(gruppen.size.toString(), laender.toString())), auf) { toggleIt(kennung) }
        })
        if (!auf) return
        gruppen.sortedByDescending { OelWelt.valueFor(it.w)?.jetzt ?: 0.0 }.forEach { g ->
            val gk = "$kennung/${g.id}"
            val gAuf = gk in offen
            val klappbar = g.laender.isNotEmpty()
            seriesOf(
                "g-$gk", S.rawForm("ow.r." + g.id), g.w, stufe = 1, pfeil = if (klappbar) gAuf else null,
                onClick = if (klappbar) ({ toggleIt(gk) }) else null,
            )
            if (!gAuf) return@forEach
            g.laender.forEach { l -> seriesOf("l-$gk-${l.a2}", countryNameOf(l), l.w, stufe = 2) }
            // Rest of the region as a series: total minus the listed countries
            val rest = g.w.indices.map { OelWelt.rest(g, it) }
            if ((OelWelt.valueFor(rest)?.jetzt ?: 0.0) >= 0.005) seriesOf("l-$gk-rest", S.rawForm("ow.rest"), rest, stufe = 2)
        }
    }
    groupsOf("F", d.foerderung.gruppen)
    groupsOf("V", d.verbrauch.gruppen)

    // OPEC+ crude by country, with the quota if the file has one
    val auf = "O" in offen
    val opec = d.rohoel.laender.filter { it.opecplus }
    zeilen.add(ZeilenDaten("kopf-O") { ExpandRow(S.rawForm("ow.jeLand.O"), S.rawForm("ow.laender", listOf(opec.size.toString())), auf) { toggleIt("O") } })
    if (auf) {
        val erfuellung = OelWelt.quotaCompliance(d).associateBy { it.land.a2 }
        opec.forEach { l ->
            val e = erfuellung[l.a2]
            val unter = e?.let {
                val abw = Math.round(it.abweichung).toInt()
                val richtung = S.rawForm(if (abw > 0) "ow.ueber" else if (abw < 0) "ow.unterVorgabe" else "ow.gleichVorgabe", listOf(Fmt.num(kotlin.math.abs(abw).toDouble(), 0)))
                S.rawForm("ow.vorgabe", listOf(Fmt.num(it.vorgabe / 1000, 2), richtung))
            }
            seriesOf("o-${l.a2}", countryNameOf(l), l.w, stufe = 1, unter = unter)
        }
    }
    return ListenModell(
        titel = S.rawForm("ow.titel"), gross = true, kern = null, zeilen = zeilen, immerOffen = true,
        info = S.rawForm("ow.info", listOf(Fmt.date(app.tryfolio.engine.Alter.dayOf(d.stand)?.let { it * 86_400_000L + 43_200_000L } ?: istMs))),
    )
}

// Table row: name (may wrap), small trend line, value and change from the previous year in fixed columns so that the
// numbers line up below each other and never wrap. stufe indents (region, country).
@Composable
private fun OilRow(name: String, verlauf: List<Double>, wert: String, aenderung: Double?, stufe: Int, pfeil: Boolean?, unter: String?, onClick: (() -> Unit)?) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 40.dp)
            .padding(start = 20.dp + 12.dp * stufe, end = 20.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f, fill = false), style = if (stufe == 2) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall)
                if (pfeil != null) {
                    Spacer(Modifier.width(6.dp))
                    ExpandArrow(pfeil)
                }
            }
            unter?.let { DotSeparatedText(it) }
        }
        Spacer(Modifier.width(8.dp))
        HistoryLine(verlauf, Modifier.size(width = 44.dp, height = 18.dp))
        Text(wert, Modifier.width(62.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
        Box(Modifier.width(74.dp), contentAlignment = Alignment.CenterEnd) {
            if (aenderung != null) ChangeValue(aenderung, Fmt.pct(kotlin.math.abs(aenderung), 1), style = MaterialTheme.typography.bodySmall, colored = false)
        }
    }
}

// Small trend line without axes, in the text color
@Composable
private fun HistoryLine(werte: List<Double>, modifier: Modifier) {
    val farbe = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier) {
        if (werte.size < 2) return@Canvas
        val min = werte.min()
        val max = werte.max()
        val spanne = (max - min).takeIf { it > 0 } ?: 1.0
        val rand = 1.5.dp.toPx()
        val pfad = Path()
        werte.forEachIndexed { i, v ->
            val x = size.width * i / (werte.size - 1)
            val y = rand + (size.height - 2 * rand) * (1f - ((v - min) / spanne).toFloat())
            if (i == 0) pfad.moveTo(x, y) else pfad.lineTo(x, y)
        }
        drawPath(pfad, farbe, style = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val letzter = werte.last()
        drawCircle(farbe, 1.75.dp.toPx(), Offset(size.width - rand, rand + (size.height - 2 * rand) * (1f - ((letzter - min) / spanne).toFloat())))
    }
}
