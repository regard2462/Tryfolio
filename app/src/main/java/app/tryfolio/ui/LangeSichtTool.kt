package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.HistorieJst
import app.tryfolio.engine.LangeReihen
import app.tryfolio.engine.LangeReihen.Anlage
import app.tryfolio.engine.LangeVergleich
import app.tryfolio.engine.WaehrungReihen
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.LangeSichtTexte
import app.tryfolio.i18n.Runde8cTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.FaktorAbruf
import kotlin.math.abs
import app.tryfolio.plattform.horizontalMouseScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// „Lange Sicht“ (long view) tool (0.78): mixes of stocks, bonds, money market and gold over the whole documented period, real and in
// yearly steps. One to three mixes can be compared, each in its fixed colour. The headline number is the real return
// per year, below it the history, collapsed the distribution per holding period. The calculation is in engine/LangeReihen.kt, the
// helpers of the comparison in engine/LangeVergleich.kt.

internal fun longSightText(key: String, vararg w: String): String = LangeSichtTexte.text(I18n.lang == Lang.DE, key, w.toList())

// Real annual returns per asset, read once per process; laender: number of countries behind „Welt ohne USA“ (world ex USA)
internal object LangeSichtLader {
    class Stand(val anlagen: Map<Anlage, LangeReihen.Jahre>, val laender: Int, val mitGold: Boolean, val datei: LangeReihen.Datei? = null, val jst: HistorieJst.Datei? = null)

    @Volatile private var stand: Stand? = null

    fun storedValue(): Stand? = stand

    suspend fun loadFrom(): Stand? {
        stand?.let { return it }
        val jst = HistorieLader.loadFrom(false).jst ?: HistorieLader.loadFrom(true).jst ?: return null
        val s = withContext(Dispatchers.Default) {
            val d = runCatching { LangeReihen.readFrom(app.tryfolio.market.Daten.text(LangeReihen.DATEI)) }.getOrNull()
            val anlagen = LangeReihen.assetClassYears(jst, d)
            val laender = jst.laender.values.count { it.a3 != LangeReihen.USA && it.reihen[HistorieJst.Art.AKTIEN] != null }
            Stand(anlagen, laender, Anlage.GOLD in anlagen, d, jst)
        }
        stand = s
        return s
    }

    // Small cap value comes from the Fama/French data by fetch; only with them are there mixes with it. Without a response the state remains.
    suspend fun supplement(): Stand? {
        val s = stand ?: return null
        if (Anlage.AKTIEN_KLEIN_WERT in s.anlagen) return s
        val jst = s.jst ?: return s
        val nominal = runCatching { app.tryfolio.market.FaktorAbruf.smallValueYears() }.getOrNull() ?: return s
        val neu = withContext(Dispatchers.Default) { LangeReihen.assetClassYears(jst, s.datei, nominal) }
        if (Anlage.AKTIEN_KLEIN_WERT !in neu) return s
        val n = Stand(neu, s.laender, s.mitGold, s.datei, s.jst)
        stand = n
        return n
    }
}

// Label of a preset: ratio of stocks to bonds or a name
private fun longPresetName(v: LangeReihen.Vorgabe): String = when (v.name) {
    "A100" -> longSightText("v.A100", Fmt.pct(100.0, 0))
    "GOLD10" -> longSightText("v.GOLD10", Fmt.pct(v.gold.toDouble(), 0))
    "VIER" -> longSightText("v.VIER")
    "ALLWEATHER" -> longSightText("v.ALLWEATHER")
    "GOLDEN" -> longSightText("v.GOLDEN")
    else -> "${v.aktien}/${v.anleihen}"
}

// Fixed colour per mix (by place in the list of all presets), independent of what else is selected
// From the palette with eight colours: with seven colours the first and the eighth mix shared the same one.
private fun longPresetColor(v: LangeReihen.Vorgabe): Color = Kategorie.froh[Math.floorMod(LangeReihen.VORGABEN.indexOfFirst { it.name == v.name }.coerceAtLeast(0), Kategorie.froh.size)]

// A selected mix with label, colour and result (with several, cut to the common period)
private class LangSpalte(val vorgabe: LangeReihen.Vorgabe, val name: String, val farbe: Color, val e: LangeReihen.Ergebnis)

private class LangLinie(val name: String, val farbe: Color, val e: LangeReihen.Ergebnis)

private class LangZelle(val text: String, val farbe: Color? = null, val unter: String? = null)

private class LangZeile(val name: String, val zellen: List<LangZelle>)

// The series run in US dollars
private fun usd(v: Double) = Fmt.textWithSymbol(Fmt.num(v, 0), "$")

@Composable
internal fun LongViewTool() {
    var stand by remember { mutableStateOf(LangeSichtLader.storedValue()) }
    LaunchedEffect(Unit) {
        if (stand == null) stand = LangeSichtLader.loadFrom()
        stand = LangeSichtLader.supplement() ?: stand
    }
    val st = stand ?: run { ToolNote(longSightText("laedt")); return }
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var welt by rememberSaveable { mutableStateOf(false) }
    // Selected mixes as names separated by commas; empty gives the preset (pure stocks and 60/40)
    var gemerkt by rememberSaveable { mutableStateOf("") }
    var dauer by rememberSaveable { mutableStateOf(10) }
    var offen by rememberSaveable { mutableStateOf(false) }

    // Only mixes whose assets all have a series (gold, commodities, small cap value only after data is loaded)
    val vorgaben = remember(st) { LangeReihen.VORGABEN.filter { v -> v.sharesOf(Anlage.AKTIEN_USA).keys.all { it in st.anlagen } } }
    val wahl = remember(gemerkt, vorgaben) { LangeVergleich.readFrom(gemerkt, vorgaben.map { it.name }) }
    val aktien = if (welt && Anlage.AKTIEN_WELT in st.anlagen) Anlage.AKTIEN_WELT else Anlage.AKTIEN_USA
    val roh = remember(st, wahl, aktien) {
        wahl.mapNotNull { n -> vorgaben.firstOrNull { it.name == n } }.mapNotNull { v ->
            LangeReihen.assetMix(st.anlagen, v.sharesOf(aktien).filter { it.value > 0.0 })?.let { v to it }
        }
    }
    val geschnitten = remember(roh) { LangeVergleich.trimCard(roh.map { it.second }) }
    val sprache = I18n.lang
    val spalten = remember(roh, geschnitten, sprache) {
        val es = geschnitten ?: return@remember emptyList<LangSpalte>()
        roh.mapIndexed { i, (v, _) -> LangSpalte(v, longPresetName(v), longPresetColor(v), es[i]) }
    }

    if (Anlage.AKTIEN_WELT in st.anlagen) {
        ToolChoice(longSightText("aktien"), listOf(longSightText("aktien.usa") to false, longSightText("aktien.welt") to true), welt) { welt = it }
    }
    // Multiple selection: active chips carry the colour of the mix
    Text(
        longSightText("mischung"), style = MaterialTheme.typography.bodySmall, color = grau,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 6.dp),
    )
    Row(
        Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        vorgaben.forEach { v ->
            Chip(longPresetName(v), v.name in wahl, accent = longPresetColor(v)) { gemerkt = LangeVergleich.writeOut(LangeVergleich.toggleIt(wahl, v.name)) }
        }
    }

    if (wahl.size >= LangeVergleich.MAX) Text(
        Runde8cTexte.t("lang.max", LangeVergleich.MAX.toString()), style = MaterialTheme.typography.labelSmall, color = grau,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp),
    )

    if (spalten.isEmpty()) {
        Text(
            longSightText(if (wahl.size > 1) "leer.mehr" else "leer"), style = MaterialTheme.typography.bodyMedium, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
        )
        return
    }
    val linien = remember(spalten) { spalten.map { LangLinie(it.name, it.farbe, it.e) } }
    val e0 = spalten.first().e

    if (spalten.size == 1) {
        val s = spalten[0]
        val e = s.e
        val anteile = s.vorgabe.sharesOf(aktien).filter { it.value > 0.0 }
        // Core statement: real return per year, below it period and composition
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 6.dp)) {
            Text(
                Fmt.signedPct(e.rendite, 1), style = MaterialTheme.typography.headlineMedium, color = if (e.rendite >= 0) signal.up else signal.down,
                maxLines = 1, softWrap = false,
            )
            val teile = anteile.entries.joinToString(", ") { (a, w) -> Fmt.pct(w * 100.0, if (abs(w * 100.0 - Math.round(w * 100.0)) > 1e-9) 1 else 0) + " " + longSightText("n." + a.name) }
            Text(longSightText("kern", e.von.toString(), e.bis.toString()) + ". " + teile, style = MaterialTheme.typography.bodySmall, color = grau)
        }
        LongHistory(linien, signal.down)
        KeyValueRow(longSightText("ende", usd(1000.0)), usd(e.verlauf.last() * 1000.0))
        e.rueckgang?.let { r ->
            val erholt = r.erholt
            val zeit = if (erholt != null) {
                longSightText("rueckgang.erholt", r.hoch.toString(), r.tief.toString(), erholt.toString(), S.toolYearsDative(erholt - r.hoch))
            } else {
                longSightText("rueckgang.offen", r.hoch.toString(), r.tief.toString(), e.bis.toString())
            }
            KeyValueRow(longSightText("rueckgang"), Fmt.signedPct(r.tiefe, 0), signal.down, hint = zeit)
        }

        // Distribution per holding period: collapsed one row for the selected duration
        val dauern = e.haltedauern
        if (dauern.isNotEmpty()) {
            val gewaehlt = dauern.firstOrNull { it.jahre == dauer } ?: dauern[dauern.size / 2]
            ExpandHeader(
                longSightText("halte.titel"), longSightText("halte.kurz", S.toolYears(gewaehlt.jahre), Fmt.pct(gewaehlt.verlust * 100.0, 0)), offen,
            ) { offen = !offen }
            if (offen) {
                LongRanges(dauern, signal.up, signal.down)
                ToolPeriodChoice(longSightText("halte.wahl"), dauern.map { S.toolYearsShort(it.jahre) to it.jahre }, gewaehlt.jahre) { dauer = it }
                fun colorFor(v: Double) = if (v >= 0) signal.up else signal.down
                KeyValueRow(longSightText("halte.max"), Fmt.signedPct(gewaehlt.max, 1), colorFor(gewaehlt.max))
                KeyValueRow(longSightText("halte.q3"), Fmt.signedPct(gewaehlt.q3, 1), colorFor(gewaehlt.q3))
                KeyValueRow(
                    longSightText("halte.median"), Fmt.signedPct(gewaehlt.median, 1), colorFor(gewaehlt.median),
                    hint = longSightText("halte.faelle", gewaehlt.faelle.toString()),
                )
                KeyValueRow(longSightText("halte.q1"), Fmt.signedPct(gewaehlt.q1, 1), colorFor(gewaehlt.q1))
                KeyValueRow(longSightText("halte.min"), Fmt.signedPct(gewaehlt.min, 1), colorFor(gewaehlt.min))
                KeyValueRow(longSightText("halte.verlust"), Fmt.pct(gewaehlt.verlust * 100.0, 0))
            }
        }
    } else {
        // Core statement: real return per year, one row per mix
        Text(
            longSightText("kern", e0.von.toString(), e0.bis.toString()), style = MaterialTheme.typography.bodySmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 2.dp),
        )
        spalten.forEach { s ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                BtDot(s.farbe)
                Spacer(Modifier.width(10.dp))
                Text(s.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Text(
                    Fmt.signedPct(s.e.rendite, 1), style = MaterialTheme.typography.titleLarge,
                    color = if (s.e.rendite >= 0) signal.up else signal.down, maxLines = 1, softWrap = false, textAlign = TextAlign.End,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        LongHistory(linien, signal.down)

        val es = remember(spalten) { spalten.map { it.e } }
        val dauern = remember(es) { LangeVergleich.commonDurations(es) }
        val gew = LangeVergleich.chooseDuration(dauern, dauer)
        val halten = gew?.let { g -> es.map { LangeVergleich.holdingFor(it, g) } }?.takeIf { l -> l.all { it != null } }?.map { it!! }

        // Comparison table: colour dot and name per column, values in fixed columns
        val zeilen = listOfNotNull(
            LangZeile(Runde8cTexte.t("lang.ende.kurz", usd(1000.0)), spalten.map { LangZelle(usd(it.e.verlauf.last() * 1000.0)) }),
            LangZeile(
                longSightText("rueckgang"),
                spalten.map { s ->
                    val r = s.e.rueckgang
                    if (r == null) LangZelle("–") else LangZelle(Fmt.signedPct(r.tiefe, 0), signal.down, longSightText("t.zeitraum", r.hoch.toString(), r.tief.toString()))
                },
            ),
            LangZeile(
                longSightText("t.erholt"),
                spalten.map { s ->
                    val r = s.e.rueckgang
                    val j = r?.jahreBisErholt
                    when {
                        r == null -> LangZelle("–")
                        j != null -> LangZelle(S.toolYears(j))
                        else -> LangZelle(longSightText("t.offen"), signal.down)
                    }
                },
            ),
            if (gew != null && halten != null) {
                LangZeile(longSightText("t.verlust", S.toolYearsDative(gew)), halten.map { LangZelle(Fmt.pct(it.verlust * 100.0, 0)) })
            } else null,
        )
        LongTable(spalten, zeilen)

        // Distribution per holding period: collapsed the loss share per mix
        if (gew != null && halten != null) {
            val kurz = spalten.indices.joinToString(", ") { spalten[it].name + " " + Fmt.pct(halten[it].verlust * 100.0, 0) }
            ExpandHeader(longSightText("halte.titel"), longSightText("halte.kurz.mehr", S.toolYears(gew), kurz), offen, maxZeilen = 3) { offen = !offen }
            if (offen) {
                LongRangesMore(spalten, halten)
                ToolPeriodChoice(longSightText("halte.wahl"), dauern.map { S.toolYearsShort(it) to it }, gew) { dauer = it }
                fun colorFor(v: Double) = if (v >= 0) signal.up else signal.down
                fun zeile(name: String, wert: (LangeReihen.Haltedauer) -> Double) =
                    LangZeile(name, halten.map { LangZelle(Fmt.signedPct(wert(it), 1), colorFor(wert(it))) })
                LongTable(
                    spalten,
                    listOf(
                        zeile(longSightText("halte.max")) { it.max }, zeile(longSightText("halte.q3")) { it.q3 }, zeile(longSightText("halte.median")) { it.median },
                        zeile(longSightText("halte.q1")) { it.q1 }, zeile(longSightText("halte.min")) { it.min },
                    ),
                )
            }
        }
    }

    CurrencySection(st.datei)

    // Approximations of the selected mixes behind the info icon
    val naeherungen = spalten.flatMap { it.vorgabe.naeherungen }.distinct()
    if (naeherungen.isNotEmpty()) {
        NoteInfo(naeherungen.joinToString("\n\n") { longSightText("nae.$it") }, kurz = longSightText("nae.kurz"))
    }
    NoteInfo(longSightText("hinweis", st.laender.toString()), kurz = infoNoteText("hist"))
    val gold = spalten.any { it.vorgabe.gold > 0 }
    val rohstoffe = spalten.any { it.vorgabe.prozent.containsKey(LangeReihen.Teil.ROHSTOFFE) }
    val klein = spalten.any { it.vorgabe.prozent.containsKey(LangeReihen.Teil.KLEIN_WERT) }
    val kurse = remember(st.datei) { st.datei?.let { WaehrungReihen.availableCurrencies(it).isNotEmpty() } == true }
    SourcesAppendix(
        listOfNotNull(
            histSource(),
            if (gold || rohstoffe) requiredSource("World Bank", "https://www.worldbank.org/en/research/commodity-markets") else null,
            if (gold || klein) QuelleLink("U.S. Bureau of Labor Statistics", "https://www.bls.gov/cpi/") else null,
            if (rohstoffe) QuelleLink("Board of Governors of the Federal Reserve System", "https://www.federalreserve.gov/releases/h15/") else null,
            if (kurse) QuelleLink("Board of Governors of the Federal Reserve System (H.10)", "https://www.federalreserve.gov/releases/h10/") else null,
            if (klein) QuelleLink("Kenneth R. French Data Library", FaktorAbruf.FRENCH_SEITE) else null,
        ),
    )
}

// Table with labels on the left and fixed value columns on the right, per mix one column with colour dot and name in the header.
// Values stay on one line, labels and names wrap; a cell's subline is small.
@Composable
private fun LongTable(spalten: List<LangSpalte>, zeilen: List<LangZeile>) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    val wertStil = MaterialTheme.typography.bodyMedium
    val kleinStil = MaterialTheme.typography.labelSmall
    // Column width by the widest text of the column (value, period below it, longest word in the header), so nothing is cut off
    val breite = remember(spalten, zeilen, wertStil, kleinStil, dichte) {
        fun singleOf(t: String, st: androidx.compose.ui.text.TextStyle) = messer.measure(t, st, maxLines = 1, softWrap = false).size.width
        val px = spalten.indices.maxOf { i ->
            val kopf = spalten[i].name.split(' ').maxOf { singleOf(it, kleinStil) }
            val zellen = zeilen.maxOfOrNull { z -> z.zellen.getOrNull(i)?.let { c -> maxOf(singleOf(c.text, wertStil), c.unter?.let { singleOf(it, kleinStil) } ?: 0) } ?: 0 } ?: 0
            maxOf(kopf, zellen)
        }
        with(dichte) { px.toDp() } + 6.dp
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Spacer(Modifier.weight(1f))
            spalten.forEach { s ->
                Column(Modifier.width(breite).padding(start = 6.dp), horizontalAlignment = Alignment.End) {
                    BtDot(s.farbe)
                    Spacer(Modifier.height(4.dp))
                    Text(s.name, style = MaterialTheme.typography.labelSmall, color = grau, textAlign = TextAlign.End)
                }
            }
        }
        zeilen.forEachIndexed { i, z ->
            if (i > 0) SeparatorLine(Modifier, thickness = 1.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(z.name, style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.weight(1f))
                z.zellen.forEach { c ->
                    Column(Modifier.width(breite).padding(start = 6.dp), horizontalAlignment = Alignment.End) {
                        Text(
                            c.text, style = MaterialTheme.typography.bodyMedium, color = c.farbe ?: MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.End, maxLines = 1, softWrap = false,
                        )
                        c.unter?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = grau, textAlign = TextAlign.End, maxLines = 1, softWrap = false) }
                    }
                }
            }
        }
    }
}

// Fraction of the height that the margin at top and bottom of the history leaves free (4 dp of 140 dp)
private const val LANG_RAND = 4f / 140f
private val LANG_BESCHRIFTUNG = 108.dp

// Real wealth over the whole period, logarithmic, all lines on one axis. With one mix the deepest drawdown
// from peak to trough in the loss colour; with several, name and end value at the line end (avoiding each other), without
// drawdown marking, so the picture stays calm. Below it first and last year.
@Composable
private fun LongHistory(linien: List<LangLinie>, farbeRueckgang: Color) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val text = MaterialTheme.colorScheme.onSurface
    val skala = remember(linien) { LangeVergleich.logScale(linien.map { it.e.verlauf }) } ?: return
    val einzeln = linien.size == 1
    val e0 = linien[0].e
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Canvas(Modifier.weight(1f).height(140.dp)) {
            val n = e0.verlauf.size
            if (n < 2) return@Canvas
            val rand = 4.dp.toPx()
            val breite = size.width - 2 * rand
            fun pointOf(l: LangLinie, i: Int) =
                Offset(rand + breite * i / (n - 1), size.height * LangeVergleich.yFraction(skala.n(l.e.verlauf[i]), LANG_RAND))
            fun pathFor(l: LangLinie, von: Int, bis: Int) = Path().apply {
                for (i in von..bis) pointOf(l, i).let { if (i == von) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
            }
            drawLine(grau.copy(alpha = 0.6f), Offset(rand, size.height - rand), Offset(size.width - rand, size.height - rand), strokeWidth = 1.dp.toPx())
            val strich = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            linien.forEach { l -> drawPath(pathFor(l, 0, n - 1), l.farbe, style = strich) }
            if (einzeln) {
                val l = linien[0]
                l.e.rueckgang?.let { r ->
                    val a = r.hoch - (l.e.von - 1)
                    val b = r.tief - (l.e.von - 1)
                    drawPath(pathFor(l, a, b), farbeRueckgang, style = strich)
                    drawCircle(farbeRueckgang, 3.dp.toPx(), pointOf(l, b))
                }
            }
            linien.forEach { l -> drawCircle(l.farbe, 3.dp.toPx(), pointOf(l, n - 1)) }
        }
        if (!einzeln) {
            Spacer(Modifier.width(8.dp))
            LongEndLabels(
                linien.map { LangeVergleich.yFraction(skala.n(it.e.verlauf.last()), LANG_RAND) },
                Modifier.width(LANG_BESCHRIFTUNG).height(140.dp),
            ) {
                linien.forEach { l ->
                    Column {
                        Text(l.name, style = MaterialTheme.typography.labelSmall, color = l.farbe)
                        Text(
                            usd(l.e.verlauf.last() * 1000.0), style = MaterialTheme.typography.labelLarge, color = text,
                            maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = if (einzeln) 20.dp else 20.dp + LANG_BESCHRIFTUNG + 8.dp)) {
        val stil = MaterialTheme.typography.labelSmall
        Text((e0.von - 1).toString(), style = stil, color = grau, maxLines = 1, softWrap = false)
        Spacer(Modifier.weight(1f))
        // The axis is logarithmic; with one line its end value is in its colour before the last year
        Text(app.tryfolio.i18n.DiagrammTexte.t("lang.log"), style = stil, color = grau, maxLines = 1, softWrap = false)
        Spacer(Modifier.weight(1f))
        if (einzeln) {
            Text(usd(e0.verlauf.last() * 1000.0), style = stil, color = linien[0].farbe, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(8.dp))
        }
        Text(e0.bis.toString(), style = stil, color = grau, maxLines = 1, softWrap = false)
    }
}

// Labels at the line end: each is at the height of its line (ziele: fraction of the height), overlapping ones slide
// apart (LangeVergleich.ausweichen); the real text height is measured, nothing is cut off.
@Composable
private fun LongEndLabels(ziele: List<Float>, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { messbar, c ->
        val teile = messbar.map { it.measure(Constraints(maxWidth = c.maxWidth)) }
        val h = c.maxHeight.toFloat()
        val oben = LangeVergleich.avoidOverlap(ziele.map { it * h }, teile.map { it.height.toFloat() }, h)
        layout(c.maxWidth, c.maxHeight) { teile.forEachIndexed { i, p -> p.place(0, oben[i].roundToInt()) } }
    }
}

// One row per holding period on a common scale: line from the worst to the best period (below zero in the
// loss colour), box from the lower to the upper quartile, mark at the median; on the right the median as a number.
@Composable
private fun LongRanges(dauern: List<LangeReihen.Haltedauer>, farbeAuf: Color, farbeAb: Color) {
    val text = MaterialTheme.colorScheme.onSurface
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val unten = minOf(0.0, dauern.minOf { it.min })
    val oben = maxOf(0.0, dauern.maxOf { it.max })
    val spanne = (oben - unten).takeIf { it > 0 } ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        dauern.forEach { h ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    S.toolYearsShort(h.jahre), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false,
                    modifier = Modifier.widthIn(min = 36.dp),
                )
                Canvas(Modifier.weight(1f).height(18.dp)) {
                    fun x(v: Double) = (size.width * ((v - unten) / spanne)).toFloat()
                    val mitte = size.height / 2
                    val null0 = x(0.0)
                    drawLine(grau.copy(alpha = 0.5f), Offset(null0, 0f), Offset(null0, size.height), strokeWidth = 1.dp.toPx())
                    val strich = 2.dp.toPx()
                    if (h.min < 0) drawLine(farbeAb, Offset(x(h.min), mitte), Offset(x(minOf(0.0, h.max)), mitte), strokeWidth = strich, cap = StrokeCap.Round)
                    if (h.max > 0) drawLine(farbeAuf, Offset(x(maxOf(0.0, h.min)), mitte), Offset(x(h.max), mitte), strokeWidth = strich, cap = StrokeCap.Round)
                    val kasten = 10.dp.toPx()
                    drawRect(text.copy(alpha = 0.28f), Offset(x(h.q1), mitte - kasten / 2), Size(maxOf(1f, x(h.q3) - x(h.q1)), kasten))
                    drawLine(text, Offset(x(h.median), mitte - kasten / 2 - 2.dp.toPx()), Offset(x(h.median), mitte + kasten / 2 + 2.dp.toPx()), strokeWidth = strich)
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    Fmt.signedPct(h.median, 1), style = MaterialTheme.typography.bodySmall, color = if (h.median >= 0) farbeAuf else farbeAb,
                    maxLines = 1, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 56.dp),
                )
            }
        }
        RangeLegend()
    }
}

// Ranges of the selected holding period, one row per mix in its colour on a common scale: line from the worst
// to the best period, coloured box from the lower to the upper quartile, mark at the median; on the right next to the name the median.
@Composable
private fun LongRangesMore(spalten: List<LangSpalte>, halten: List<LangeReihen.Haltedauer>) {
    val signal = LocalSignal.current
    val text = MaterialTheme.colorScheme.onSurface
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val unten = minOf(0.0, halten.minOf { it.min })
    val oben = maxOf(0.0, halten.maxOf { it.max })
    val spanne = (oben - unten).takeIf { it > 0 } ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        spalten.forEachIndexed { i, s ->
            val h = halten[i]
            Column(Modifier.padding(vertical = 5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BtDot(s.farbe)
                    Spacer(Modifier.width(8.dp))
                    Text(s.name, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    Text(
                        Fmt.signedPct(h.median, 1), style = MaterialTheme.typography.bodySmall, color = if (h.median >= 0) signal.up else signal.down,
                        maxLines = 1, softWrap = false, textAlign = TextAlign.End,
                    )
                }
                Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                    fun x(v: Double) = (size.width * ((v - unten) / spanne)).toFloat()
                    val mitte = size.height / 2
                    val null0 = x(0.0)
                    drawLine(grau.copy(alpha = 0.5f), Offset(null0, 0f), Offset(null0, size.height), strokeWidth = 1.dp.toPx())
                    val strich = 2.dp.toPx()
                    drawLine(grau.copy(alpha = 0.8f), Offset(x(h.min), mitte), Offset(x(h.max), mitte), strokeWidth = strich, cap = StrokeCap.Round)
                    val kasten = 12.dp.toPx()
                    drawRect(s.farbe, Offset(x(h.q1), mitte - kasten / 2), Size(maxOf(2f, x(h.q3) - x(h.q1)), kasten))
                    drawLine(text, Offset(x(h.median), mitte - kasten / 2 - 2.dp.toPx()), Offset(x(h.median), mitte + kasten / 2 + 2.dp.toPx()), strokeWidth = strich)
                }
            }
        }
        RangeLegend()
    }
}
