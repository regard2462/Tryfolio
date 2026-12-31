package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.BildVorschauTexte
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// Image exports (extended chart, portfolio, heatmap): pure logic and page layout. Drawn with the same commands as the
// quick overview (ExportSeite, Leinwand); the platform turns it into a PNG (plattform/Seitenausgabe.kt), independent of the
// screen size. Preview and saving run via ui/BildVorschau.kt.
object BildExporte {
    enum class Art(val kennung: String) { CHART("chart"), DEPOT("depot"), HEATMAP("heatmap") }

    const val BREITE = 600f
    private const val RAND = 28f
    private const val INNEN = BREITE - 2 * RAND
    private const val FUSS_HOEHE = 40f

    private fun t(de: Boolean, key: String, vararg w: String) = BildVorschauTexte.text(de, key, *w)

    // ------------------------------------------------------------ Names and texts

    // tryfolio-<art>-<kennung>-<zusatz>-<datum>.png, for instance tryfolio-chart-AAPL-3M-2026-11-18.png
    fun fileNameFor(art: Art, kennung: String, zusatz: String, datum: String): String {
        val teile = listOf("tryfolio", art.kennung, kennung, zusatz, datum).filter { it.isNotBlank() }
        return BildVorschauLogik.fileNameFor(teile.joinToString("-"), "png")
    }

    // Lines in the footer of the image: app name with version date, for the portfolio the note "Uebungsdepot" (practice portfolio), with a verdict in the image the no-investment-advice line
    fun footerLines(art: Art, mitUrteil: Boolean, stand: String, de: Boolean): List<String> {
        val z = ArrayList<String>()
        z += t(de, "fuss.app") + "  " + t(de, "fuss.stand", stand)
        if (art == Art.DEPOT) z += t(de, "fuss.uebung")
        if (mitUrteil) z += t(de, "fuss.keine")
        return z
    }

    // Header line of the chart: symbol and time range
    fun chartSubtitle(kuerzel: String, zeitraum: String): String = listOf(kuerzel, zeitraum).filter { it.isNotBlank() }.joinToString("  ")

    // Amount or, when hidden, nothing (callers then show only percentages)
    fun amountFor(v: Double, waehrung: String, verbergen: Boolean, de: Boolean, nk: Int = 2): String? =
        if (verbergen) null else ExportFormat.numberFrom(v, nk, de) + " " + waehrung

    // Change in percent since the start of a series; null without a valid start
    fun percentSince(anfang: Double, v: Double): Double? = if (anfang.isFinite() && abs(anfang) > 1e-9 && v.isFinite()) (v / anfang - 1.0) * 100.0 else null

    // ------------------------------------------------------------ Frame

    private fun frameOf(hoehe: Float, fussZeilen: List<String>, inhalt: (Leinwand) -> Unit): ExportSeite {
        val l = Leinwand()
        l.drawBox(0f, 0f, BREITE, hoehe, ExportFarbe.HINTERGRUND)
        inhalt(l)
        val oben = hoehe - FUSS_HOEHE
        l.lineFor(RAND, oben, BREITE - RAND, oben, ExportFarbe.LINIE, 0.7f)
        fussZeilen.forEachIndexed { i, z -> l.text(RAND, oben + 7f + i * 11f, z, if (i == 0) 7f else 6.8f, ExportFarbe.GRAU) }
        return ExportSeite(BREITE, hoehe, l.befehle)
    }

    // Title block: name (wrapped, never shortened), subline on the left, date on the right, further lines; returns the bottom edge
    private fun headerOf(l: Leinwand, name: String, unter: String, rechts: String, weitere: List<String>): Float {
        var y = 22f
        y += l.drawParagraph(RAND, y, INNEN, name, 17f, ExportFarbe.TEXT, true) + 2f
        if (rechts.isNotBlank()) l.text(BREITE - RAND, y, rechts, 9f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
        if (unter.isNotBlank()) l.text(RAND, y, unter, 9.5f, ExportFarbe.GRAU)
        y += 14f
        for (w in weitere.filter { it.isNotBlank() }) { l.text(RAND, y, w, 8f, ExportFarbe.GRAU); y += 11f }
        return y + 6f
    }

    // Extra height when the name wraps in the header
    private fun nameExtraHeight(name: String): Float =
        (ExportSchrift.wrapText(ExportSchrift.tidyUp(name), 17f, true, INNEN).size - 1).coerceAtLeast(0) * 22f

    private fun rgb(farbe: Int) = farbe and 0xFFFFFF

    // ------------------------------------------------------------ Chart

    // Colors of the indicator lines by slot (as in ui/ProfiChart.kt, readable on white); slots 9 and 10 are up and down lines
    private val LINIEN_FARBEN = listOf(0xB7791F, 0x2F7DE1, 0x9F57E8, 0x0E8A8A, 0xD9468F, 0x0891B2, 0x7C8A00, 0xD97706, 0x6B7280)

    internal fun indicatorLineColor(platz: Int): Int = when (platz) {
        9 -> ExportFarbe.GRUEN
        10 -> ExportFarbe.ROT
        else -> LINIEN_FARBEN.getOrElse(platz) { LINIEN_FARBEN[0] }
    }

    class ChartFeld(val titel: String, val ergebnis: ChartIndikatoren.Ergebnis)

    // kerzen: the drawn candles (for Heikin Ashi the converted ones); linie: only the closing price as a line
    class ChartBild(
        val name: String, val kuerzel: String, val zeitraum: String, val datum: String, val quelle: String,
        val kerzen: List<Candle>, val linie: Boolean,
        val ueberlagerung: List<ChartIndikatoren.Linie>, val felder: List<ChartFeld>, val zeichnungen: List<Zeichnung>,
        val zeitAchse: List<String> = emptyList(),
        // Lines of the legend (candles, indicators) and the last price with currency as finished text
        val legende: List<String> = emptyList(), val letzterKurs: String = "",
        // Colors of the lines per legend row (same order as legende); empty = no color sample in front
        val legendeFarben: List<List<Int>> = emptyList(),
    )

    private const val MAX_FELDER = 3

    // Zero without decimal place, otherwise like kurz
    private fun compactOrZero(v: Double, de: Boolean): String = if (v == 0.0) "0" else shortForm(v, de)

    fun chart(d: ChartBild, de: Boolean): ExportSeite {
        val n = d.kerzen.size
        val felder = d.felder.take(MAX_FELDER)
        // Row with color sample: text is indented by the width of the samples; the first row of an entry carries the samples
        class LegendeZeile(val text: String, val farben: List<Int>, val einzug: Float)
        val legendeZeilen = d.legende.flatMapIndexed { i, eintrag ->
            val farben = d.legendeFarben.getOrNull(i).orEmpty().take(3)
            val einzug = if (farben.isEmpty()) 0f else farben.size * 11f + 3f
            ExportSchrift.wrapText(ExportSchrift.tidyUp(eintrag), 7f, false, INNEN - einzug).mapIndexed { j, z -> LegendeZeile(z, if (j == 0) farben else emptyList(), einzug) }
        }
        val kopfHoehe = 70f + (if (d.letzterKurs.isNotBlank()) 11f else 0f) + legendeZeilen.size * 9f
        val preisH = 250f
        val feldH = 74f
        val achseH = if (d.zeitAchse.isNotEmpty()) 14f else 4f
        val hoehe = kopfHoehe + nameExtraHeight(d.name) + preisH + achseH + felder.size * feldH + FUSS_HOEHE + 16f
        return frameOf(hoehe, footerLines(Art.CHART, false, d.datum, de)) { l ->
            var oben = headerOf(l, d.name, chartSubtitle(d.kuerzel, d.zeitraum), d.datum, listOf(t(de, "chart.quelle", d.quelle)) + listOfNotNull(d.letzterKurs.takeIf { it.isNotBlank() }))
            legendeZeilen.forEach { z ->
                z.farben.forEachIndexed { k, f -> l.lineFor(RAND + k * 11f, oben + 3.6f, RAND + k * 11f + 8f, oben + 3.6f, f, 1.6f) }
                l.text(RAND + z.einzug, oben, z.text, 7f, ExportFarbe.GRAU); oben += 9f
            }
            if (legendeZeilen.isNotEmpty()) oben += 4f
            val achsB = 50f
            val px = RAND
            val pw = INNEN - achsB
            if (n < 2) { l.text(px, oben + 20f, t(de, "chart.leer"), 9f, ExportFarbe.GRAU); return@frameOf }
            val schritt = pw / n
            fun x(i: Double) = px + ((i + 0.5) * schritt).toFloat()
            // Price range from candles and lines
            val werte = ArrayList<Double>()
            for (c in d.kerzen) { werte += c.high; werte += c.low }
            for (u in d.ueberlagerung) for (w in u.werte) if (w != null && w.isFinite()) werte += w
            val roh = werte.filter { it.isFinite() }
            var lo = roh.min(); var hi = roh.max()
            if (hi - lo < 1e-9) { lo -= 1.0; hi += 1.0 }
            val pad = (hi - lo) * 0.06
            lo -= pad; hi += pad
            val py = oben
            fun y(p: Double) = ZeichenGeometrie.yOfPrice(p, lo, hi, py, preisH)
            // Grid lines with prices at the right edge
            // Round steps (the ticks of the portfolio axis), never two equal labels
            val stufen = axisTicks(lo, hi, 5)
            for (p in stufen.werte) {
                val yy = y(p)
                l.lineFor(px, yy, px + pw, yy, ExportFarbe.LINIE, 0.5f)
                l.text(px + pw + 5f, yy - 4f, ExportFormat.numberFrom(p, stufen.stellen, de), 6.8f, ExportFarbe.GRAU)
            }
            // Price
            if (d.linie) {
                val punkte = ArrayList<Float>()
                val flaeche = ArrayList<Float>()
                d.kerzen.forEachIndexed { i, c -> punkte += x(i.toDouble()); punkte += y(c.close) }
                flaeche += punkte
                flaeche += x((n - 1).toDouble()); flaeche += py + preisH; flaeche += x(0.0); flaeche += py + preisH
                l.pathFor(flaeche, true, ExportFarbe.BLAU_HELL, null)
                l.pathFor(punkte, false, null, ExportFarbe.BLAU, 1.2f)
            } else {
                val breite = max(0.5f, min(schritt * 0.7f, 6f))
                d.kerzen.forEachIndexed { i, c ->
                    val farbe = if (c.close >= c.open) ExportFarbe.GRUEN else ExportFarbe.ROT
                    val xx = x(i.toDouble())
                    l.lineFor(xx, y(c.high), xx, y(c.low), farbe, min(0.8f, breite))
                    val k1 = y(max(c.open, c.close)); val k2 = y(min(c.open, c.close))
                    l.drawBox(xx - breite / 2f, k1, breite, max(0.6f, k2 - k1), farbe)
                }
            }
            // Indicators in the price
            for (u in d.ueberlagerung) drawIndicatorLine(l, u, d.kerzen, ::x, ::y, py, preisH)
            // Drawings
            paintDrawings(l, d, ::x, ::y, px, pw, py, preisH, de)
            l.drawBox(px, py, pw, preisH, null, ExportFarbe.LINIE, 0f, 0.7f)
            // Time axis
            if (d.zeitAchse.isNotEmpty()) {
                val m = d.zeitAchse.size
                d.zeitAchse.forEachIndexed { i, s ->
                    val xx = if (m == 1) px else px + pw * i / (m - 1).toFloat()
                    val aus = if (i == 0) SeitenAusrichtung.LINKS else if (i == m - 1) SeitenAusrichtung.RECHTS else SeitenAusrichtung.MITTE
                    l.text(xx, py + preisH + 3f, s, 6.8f, ExportFarbe.GRAU, false, aus)
                }
            }
            // Panels below the price
            var fy = py + preisH + achseH + 8f
            for (f in felder) {
                drawChartPanel(l, f, d.kerzen, px, pw, fy, feldH - 14f, schritt, achsB, de)
                fy += feldH
            }
        }
    }

    private fun drawIndicatorLine(
        l: Leinwand, u: ChartIndikatoren.Linie, kerzen: List<Candle>, x: (Double) -> Float, y: (Double) -> Float, oben: Float, hoehe: Float,
    ) {
        val farbe = when (u.farbe) {
            ChartIndikatoren.FARBE_RICHTUNG, ChartIndikatoren.FARBE_VORZEICHEN -> ExportFarbe.GRAU
            else -> indicatorLineColor(u.farbe)
        }
        if (u.art == ChartIndikatoren.Art.PUNKTE) {
            u.werte.forEachIndexed { i, w -> if (w != null && w.isFinite()) { val yy = y(w); if (yy in oben..(oben + hoehe)) l.drawDisc(x(i.toDouble()), yy, 1.3f, farbe) } }
            return
        }
        var strecke = ArrayList<Float>()
        fun finishUp() { if (strecke.size >= 4) l.pathFor(strecke, false, null, farbe, 0.9f); strecke = ArrayList() }
        u.werte.forEachIndexed { i, w ->
            if (w == null || !w.isFinite() || i >= kerzen.size) { finishUp(); return@forEachIndexed }
            strecke += x(i.toDouble()); strecke += y(w).coerceIn(oben, oben + hoehe)
        }
        finishUp()
    }

    private fun paintDrawings(
        l: Leinwand, d: ChartBild, x: (Double) -> Float, y: (Double) -> Float, px: Float, pw: Float, py: Float, ph: Float, de: Boolean,
    ) {
        val n = d.kerzen.size
        fun xt(t: Long) = x(ZeichenGeometrie.position(n, { d.kerzen[it].t }, t))
        fun isInsidePlot(yy: Float) = yy in py..(py + ph)
        for (z in d.zeichnungen) {
            when (z.art) {
                ChartZeichnungen.LINIE -> {
                    val x1 = xt(z.t1); val x2 = xt(z.t2)
                    l.lineFor(x1.coerceIn(px, px + pw), y(z.p1).coerceIn(py, py + ph), x2.coerceIn(px, px + pw), y(z.p2).coerceIn(py, py + ph), ExportFarbe.BLAU, 1.1f)
                }
                ChartZeichnungen.WAAGERECHT -> {
                    val yy = y(z.p1)
                    if (isInsidePlot(yy)) {
                        l.lineFor(px, yy, px + pw, yy, ExportFarbe.BLAU, 0.9f, true)
                        l.text(px + 3f, yy - 8.5f, ExportFormat.priceFor(z.p1, de), 6.8f, ExportFarbe.BLAU)
                    }
                }
                ChartZeichnungen.FIBONACCI -> {
                    val links = min(xt(z.t1), xt(z.t2)).coerceIn(px, px + pw)
                    val stufen = ZeichenGeometrie.fibPrices(z.p1, z.p2)
                    for ((s, kurs) in stufen) {
                        val yy = y(kurs)
                        if (!isInsidePlot(yy)) continue
                        val rand = s == 0.0 || s == 1.0
                        l.lineFor(links, yy, px + pw, yy, ExportFarbe.AMBER, if (rand) 1.1f else 0.7f)
                        l.text(px + pw - 2f, yy - 8f, ExportFormat.numberFrom(ZeichenGeometrie.fibLevelPercent(s), 1, de) + " %", 6.3f, ExportFarbe.AMBER, false, SeitenAusrichtung.RECHTS)
                    }
                }
                ChartZeichnungen.ELLIOTT -> {
                    val alle = ElliottWellen.pointsOf(z)
                    val px2 = alle.map { xt(it.t) }; val py2 = alle.map { y(it.p) }
                    for (k in 1 until alle.size) l.lineFor(px2[k - 1].coerceIn(px, px + pw), py2[k - 1].coerceIn(py, py + ph), px2[k].coerceIn(px, px + pw), py2[k].coerceIn(py, py + ph), ExportFarbe.BLAU, 1.1f)
                    alle.forEachIndexed { k, pt ->
                        if (px2[k] !in px..(px + pw) || !isInsidePlot(py2[k])) return@forEachIndexed
                        l.drawDisc(px2[k], py2[k], 1.8f, ExportFarbe.BLAU)
                        // Label above a high, below a low
                        val hoch = (k == 0 || pt.p >= alle[k - 1].p) && (k == alle.size - 1 || pt.p >= alle[k + 1].p)
                        l.text(px2[k], if (hoch) py2[k] - 9.5f else py2[k] + 2.5f, ElliottWellen.markOf(k), 7f, ExportFarbe.BLAU, true, SeitenAusrichtung.MITTE)
                    }
                    for (h in ElliottWellen.guideLines(alle.map { it.p })) {
                        val yy = y(h.kurs)
                        if (!isInsidePlot(yy)) continue
                        l.lineFor(px2.last().coerceIn(px, px + pw), yy, px + pw, yy, ExportFarbe.AMBER, 0.7f, true)
                        l.text(px + pw - 2f, yy - 8f, ExportFormat.numberFrom(ZeichenGeometrie.fibLevelPercent(h.anteil), 1, de) + " %", 6.3f, ExportFarbe.AMBER, false, SeitenAusrichtung.RECHTS)
                    }
                }
                ChartZeichnungen.NOTIZ -> {
                    val zeilen = ExportSchrift.wrapText(ExportSchrift.tidyUp(z.text), 7f, false, 120f)
                    if (zeilen.isEmpty()) continue
                    val b = (zeilen.maxOf { ExportSchrift.breadthOf(it, 7f, false) } + 8f)
                    val h = zeilen.size * 9f + 5f
                    var bx = xt(z.t1)
                    if (bx + b > px + pw) bx = px + pw - b
                    bx = max(bx, px)
                    val by = y(z.p1).coerceIn(py, py + ph - h)
                    l.drawBox(bx, by, b, h, ExportFarbe.KARTE, ExportFarbe.GRAU, 2f, 0.5f)
                    zeilen.forEachIndexed { i, s -> l.text(bx + 4f, by + 2.5f + i * 9f, s, 7f, ExportFarbe.TEXT) }
                }
                ChartZeichnungen.EMOJI -> {
                    val cx = xt(z.t1); val cy = y(z.p1)
                    if (cx !in px..(px + pw) || !isInsidePlot(cy)) continue
                    when (z.text) {
                        "hoch" -> l.drawTriangle(cx, cy, 8f, true, ExportFarbe.GRUEN)
                        "runter" -> l.drawTriangle(cx, cy, 8f, false, ExportFarbe.ROT)
                        "stern" -> l.drawDisc(cx, cy, 3.6f, ExportFarbe.AMBER)
                        "flagge" -> l.drawDisc(cx, cy, 3.6f, ExportFarbe.BLAU)
                        else -> l.drawDisc(cx, cy, 3.6f, null, ExportFarbe.GRAU)
                    }
                }
            }
        }
    }

    private fun drawChartPanel(
        l: Leinwand, f: ChartFeld, kerzen: List<Candle>, px: Float, pw: Float, oben: Float, hoehe: Float, schritt: Float, achsB: Float, de: Boolean,
    ) {
        l.text(px, oben - 1f, f.titel, 7.6f, ExportFarbe.GRAU, true)
        val e = f.ergebnis
        val kopf = 11f
        val py = oben + kopf
        val ph = hoehe - kopf
        val w = e.linien.flatMap { it.werte }.filterNotNull().filter { it.isFinite() } + e.stufen
        if (w.isEmpty()) return
        var lo = e.min ?: w.min(); var hi = e.max ?: w.max()
        if (hi - lo < 1e-9) { lo -= 1.0; hi += 1.0 }
        fun y(v: Double) = ZeichenGeometrie.yOfPrice(v, lo, hi, py, ph).coerceIn(py, py + ph)
        fun x(i: Int) = px + ((i + 0.5) * schritt).toFloat()
        // Two levels (e.g. 30 and 70 for RSI): the zones outside are tinted, overbought (red) at the top, oversold (green) at the bottom
        if (e.stufen.size == 2) {
            val tief = y(e.stufen.min()); val hoch = y(e.stufen.max())
            if (hoch > py) l.drawBox(px, py, pw, hoch - py, ExportFarbe.ROT_HELL)
            if (tief < py + ph) l.drawBox(px, tief, pw, py + ph - tief, ExportFarbe.GRUEN_HELL)
        }
        l.drawBox(px, py, pw, ph, null, ExportFarbe.LINIE, 0f, 0.5f)
        for (s in e.stufen) { val yy = y(s); l.lineFor(px, yy, px + pw, yy, ExportFarbe.GRAU_HELL, 0.6f, true); l.text(px + pw + 5f, yy - 4f, shortForm(s, de), 6.3f, ExportFarbe.GRAU) }
        if (e.stufen.isEmpty()) {
            l.text(px + pw + 5f, py - 3f, compactOrZero(hi, de), 6.3f, ExportFarbe.GRAU)
            l.text(px + pw + 5f, py + ph - 7f, compactOrZero(lo, de), 6.3f, ExportFarbe.GRAU)
        }
        for (u in e.linien) {
            when (u.art) {
                ChartIndikatoren.Art.BALKEN -> {
                    val null0 = y(max(lo, min(0.0, hi)))
                    val b = max(0.5f, schritt * 0.8f)
                    u.werte.forEachIndexed { i, v ->
                        if (v == null || !v.isFinite()) return@forEachIndexed
                        val farbe = when (u.farbe) {
                            ChartIndikatoren.FARBE_RICHTUNG -> kerzen.getOrNull(i)?.let { if (it.close >= it.open) ExportFarbe.GRUEN else ExportFarbe.ROT } ?: ExportFarbe.GRAU
                            ChartIndikatoren.FARBE_VORZEICHEN -> if (v >= 0) ExportFarbe.GRUEN else ExportFarbe.ROT
                            else -> indicatorLineColor(u.farbe)
                        }
                        val yy = y(v)
                        l.drawBox(x(i) - b / 2f, min(yy, null0), b, max(0.6f, abs(null0 - yy)), farbe)
                    }
                }
                ChartIndikatoren.Art.PUNKTE -> u.werte.forEachIndexed { i, v -> if (v != null && v.isFinite()) l.drawDisc(x(i), y(v), 1.2f, indicatorLineColor(u.farbe)) }
                ChartIndikatoren.Art.LINIE -> {
                    var s = ArrayList<Float>()
                    fun zu() { if (s.size >= 4) l.pathFor(s, false, null, indicatorLineColor(u.farbe), 0.9f); s = ArrayList() }
                    u.werte.forEachIndexed { i, v -> if (v == null || !v.isFinite()) zu() else { s += x(i); s += y(v) } }
                    zu()
                }
            }
        }
    }

    // Short number for axes: thousands, millions and billions abbreviated
    internal fun shortForm(v: Double, de: Boolean): String = ExportFormat.compacted(v, de).let { if (abs(v) < 1000.0) ExportFormat.numberFrom(v, if (abs(v) >= 100.0) 0 else 1, de) else it }

    // ------------------------------------------------------------ Portfolio

    // ohneKurs: security without a known daily change (shown as "–", never as 0,00 %)
    class DepotZeile(val name: String, val wert: Double, val anteil: Double, val aenderungProzent: Double?, val ohneKurs: Boolean = false)

    // verbergen: percentages only (total value, amounts and value axis omitted); kurve: value per point in time in the chosen range, oldest first
    // hinweise: lines below the key figure (reference base of the percentages); verlaufText: label below the history
    class DepotBild(
        val titel: String, val zeitraum: String, val datum: String, val waehrung: String,
        val gesamt: Double, val tagBetrag: Double, val tagProzent: Double,
        val kurve: List<Double>, val kurveVon: String, val kurveBis: String, val positionen: List<DepotZeile>, val verbergen: Boolean,
        val hinweise: List<String> = emptyList(), val verlaufText: String = "",
    )

    private const val MAX_POSITIONEN = 8

    private fun t2(de: Boolean, key: String, vararg w: String) = app.tryfolio.i18n.BildExportRundeTexte.text(de, key, *w)

    // Ticks of an axis with round steps (1, 2 or 5 times a power of ten) between lo and hi; stellen: decimal places
    // at which all labels are different (never "100, 100, 99, 99")
    internal class Teilstriche(val werte: List<Double>, val stellen: Int)

    internal fun axisTicks(lo: Double, hi: Double, mindestens: Int = 3, hoechstens: Int = 8): Teilstriche {
        val spanne = hi - lo
        if (!(spanne > 0.0) || !spanne.isFinite()) return Teilstriche(listOf(lo), 2)
        val e0 = ceil(log10(spanne)).toInt()
        // The largest round step (5, 2 or 1 times a power of ten) that yields at least this many ticks
        var schritt = spanne / mindestens
        var gefunden = false
        for (e in e0 downTo e0 - 6) {
            for (mal in doubleArrayOf(5.0, 2.0, 1.0)) {
                val s = mal * 10.0.pow(e)
                val n = floor(hi / s + 1e-9) - ceil(lo / s - 1e-9) + 1
                if (n >= mindestens && n <= hoechstens) { schritt = s; gefunden = true; break }
            }
            if (gefunden) break
        }
        var v = ceil(lo / schritt - 1e-9) * schritt
        val werte = ArrayList<Double>()
        while (v <= hi + schritt * 1e-9 && werte.size < 12) { werte += if (abs(v) < schritt * 1e-9) 0.0 else v; v += schritt }
        val stellen = max(0, -floor(log10(schritt) + 1e-9).toInt()).coerceAtMost(4)
        return Teilstriche(werte, stellen)
    }

    fun portfolioOf(d: DepotBild, de: Boolean): ExportSeite {
        val zeilen = d.positionen.sortedByDescending { it.wert }.take(MAX_POSITIONEN)
        val rest = d.positionen.size - zeilen.size
        // [0.85 L-3] Wrap multi-line position names (e.g. derivatives) and notes in advance so the image height fits exactly
        val hinweisZeilen = d.hinweise.flatMap { ExportSchrift.wrapText(ExportSchrift.tidyUp(it), 7.4f, false, INNEN) }
        val posAufbereitet = zeilen.map { z ->
            val betragText = amountFor(z.wert, d.waehrung, d.verbergen, de, 2)
            val nameMax = if (betragText != null) 160f else 178f
            val lines = ExportSchrift.wrapText(ExportSchrift.tidyUp(z.name), 8.5f, false, nameMax)
            Triple(z, betragText, lines)
        }
        val posHoehe = posAufbereitet.sumOf { max(24f, it.third.size * 10f + 6f).toDouble() }.toFloat()
        val hoehe = 424f + nameExtraHeight(d.titel) + posHoehe + (if (rest > 0) 16f else 0f) + FUSS_HOEHE +
            hinweisZeilen.size * 11f + (if (d.verlaufText.isNotBlank()) 11f else 0f)
        return frameOf(hoehe, footerLines(Art.DEPOT, false, d.datum, de)) { l ->
            var y = headerOf(l, d.titel, d.zeitraum, d.datum, emptyList())
            // Key figure: total value, otherwise the change over the range in percent
            val seit = d.kurve.firstOrNull()?.let { percentSince(it, d.kurve.last()) }
            if (!d.verbergen) {
                l.text(RAND, y, amountFor(d.gesamt, d.waehrung, false, de) ?: "", 22f, ExportFarbe.TEXT, true)
                y += 30f
                val farbe = if (d.tagProzent >= 0) ExportFarbe.GRUEN else ExportFarbe.ROT
                l.drawTriangle(RAND + 5f, y + 5f, 7f, d.tagProzent >= 0, farbe)
                l.text(RAND + 14f, y, ExportFormat.signedText(d.tagBetrag, 2, de) + " " + d.waehrung + "  " + ExportFormat.percentOf(d.tagProzent, 2, de, true) + "  " + t(de, "depot.heute"), 9.5f, farbe, true)
            } else if (seit != null) {
                val farbe = if (seit >= 0) ExportFarbe.GRUEN else ExportFarbe.ROT
                l.drawTriangle(RAND + 9f, y + 12f, 11f, seit >= 0, farbe)
                l.text(RAND + 22f, y, ExportFormat.percentOf(seit, 2, de, true), 24f, farbe, true)
                y += 30f
                l.text(RAND, y, d.zeitraum, 9.5f, ExportFarbe.GRAU)
            } else {
                l.text(RAND, y, ExportFormat.percentOf(d.tagProzent, 2, de, true) + "  " + t(de, "depot.heute"), 14f, if (d.tagProzent >= 0) ExportFarbe.GRUEN else ExportFarbe.ROT, true)
            }
            y += 16f
            for (h in hinweisZeilen) { l.text(RAND, y, h, 7.4f, ExportFarbe.GRAU); y += 11f }
            y += 8f
            // History
            val achsB = if (d.verbergen) 40f else 62f
            val pw = INNEN - achsB
            val ph = 230f
            val reihe = if (d.verbergen) d.kurve.map { v -> percentSince(d.kurve.first(), v) ?: 0.0 } else d.kurve
            if (reihe.size >= 2) {
                var lo = reihe.min(); var hi = reihe.max()
                if (hi - lo < 1e-9) { lo -= 1.0; hi += 1.0 }
                val pad = (hi - lo) * 0.08
                lo -= pad; hi += pad
                fun yy(v: Double) = ZeichenGeometrie.yOfPrice(v, lo, hi, y, ph)
                val teile = axisTicks(lo, hi)
                for (v in teile.werte) {
                    val nullLinie = d.verbergen && v == 0.0
                    l.lineFor(RAND, yy(v), RAND + pw, yy(v), if (nullLinie) ExportFarbe.GRAU_HELL else ExportFarbe.LINIE, if (nullLinie) 0.9f else 0.5f)
                    val text = if (d.verbergen) ExportFormat.percentOf(v, teile.stellen, de, v != 0.0) else ExportFormat.numberFrom(v, teile.stellen, de)
                    l.text(RAND + pw + 5f, yy(v) - 4f, text, 6.8f, ExportFarbe.GRAU)
                }
                val punkte = ArrayList<Float>()
                val m = reihe.size
                val schritt = max(1, m / 150)
                val idx = ArrayList<Int>()
                var i = 0
                while (i < m) { idx += i; i += schritt }
                if (idx.last() != m - 1) idx += m - 1
                for (k in idx) { punkte += RAND + pw * k / (m - 1).toFloat(); punkte += yy(reihe[k]) }
                val steigt = reihe.last() >= reihe.first()
                val flaeche = ArrayList<Float>(punkte)
                flaeche += RAND + pw; flaeche += y + ph; flaeche += RAND; flaeche += y + ph
                l.pathFor(flaeche, true, if (steigt) ExportFarbe.GRUEN_HELL else ExportFarbe.ROT_HELL, null)
                l.pathFor(punkte, false, null, if (steigt) ExportFarbe.GRUEN else ExportFarbe.ROT, 1.4f)
                l.drawDisc(punkte[punkte.size - 2], punkte[punkte.size - 1], 2.4f, if (steigt) ExportFarbe.GRUEN else ExportFarbe.ROT)
                l.text(RAND, y + ph + 3f, d.kurveVon, 6.8f, ExportFarbe.GRAU)
                l.text(RAND + pw, y + ph + 3f, d.kurveBis, 6.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                if (d.verlaufText.isNotBlank()) l.text(RAND, y + ph + 14f, d.verlaufText, 6.8f, ExportFarbe.GRAU)
            }
            y += ph + 22f + (if (d.verlaufText.isNotBlank()) 11f else 0f)
            // Positions with share of portfolio value
            l.text(RAND, y, t2(de, "depot.positionen"), 10f, ExportFarbe.TEXT, true)
            y += 15f
            val rechtsX = BREITE - RAND
            if (!d.verbergen) l.text(rechtsX - 128f, y, t2(de, "depot.spalteWert"), 6.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            l.text(rechtsX - 62f, y, t2(de, "depot.spalteAnteil"), 6.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            l.text(rechtsX, y, t2(de, "depot.spalteHeute"), 6.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            y += 12f
            val maxAnteil = (zeilen.maxOfOrNull { it.anteil } ?: 1.0).coerceAtLeast(1e-9)
            for ((z, betragText, lines) in posAufbereitet) {
                val aenderung = z.aenderungProzent
                val rechtsText = if (aenderung != null) ExportFormat.percentOf(aenderung, 2, de, true) else if (z.ohneKurs) "–" else ""
                if (rechtsText.isNotEmpty()) l.text(rechtsX, y, rechtsText, 8.5f, if (aenderung == null) ExportFarbe.GRAU else if (aenderung >= 0) ExportFarbe.GRUEN else ExportFarbe.ROT, true, SeitenAusrichtung.RECHTS)
                val anteilText = ExportFormat.percentOf(z.anteil, 1, de)
                l.text(rechtsX - 62f, y, anteilText, 8.5f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS)
                val nameX = RAND
                if (betragText != null) l.text(rechtsX - 128f, y, betragText, 8.5f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS)
                lines.forEachIndexed { i, s -> l.text(nameX, y + i * 10f, s, 8.5f, ExportFarbe.TEXT) }
                val balkenX = if (betragText != null) 232f else 214f
                val balkenB = (rechtsX - 128f - 8f - (if (betragText != null) 70f else 0f) - balkenX).coerceAtLeast(10f)
                if (betragText == null) l.drawBox(balkenX, y + 2f, balkenB * (z.anteil / maxAnteil).toFloat().coerceIn(0f, 1f), 6f, ExportFarbe.BLAU_HELL)
                y += max(24f, lines.size * 10f + 6f)
            }
            if (rest > 0) l.text(RAND, y, t(de, "depot.weitere", rest.toString()), 7.8f, ExportFarbe.GRAU)
        }
    }

    // ------------------------------------------------------------ Heatmap

    class HeatKachel(val symbol: String, val name: String, val gewicht: Double, val aenderung: Double?, val gruppe: String)

    // gruppiert: tiles under the header of their group; voll: full color from this change (percent)
    // quelle: line below the header with source and date of the constituents (heatmap of a fund or index), otherwise empty
    // flaeche: line saying what the area shows; gesamt: number of values of the source (for counting, null if unknown);
    // anteilAnzeigen: name each tile's share of the area in the image (fund weight)
    class HeatBild(
        val titel: String, val zeitraum: String, val stand: String, val kacheln: List<HeatKachel>, val gruppiert: Boolean, val voll: Double,
        val quelle: String = "", val flaeche: String = "", val gesamt: Int? = null, val anteilAnzeigen: Boolean = false,
        // Name before symbol (portfolio: the name of the position instead of a symbol with exchange suffix)
        val namenZuerst: Boolean = false,
        // Decimal places of the percentages in the tiles (portfolio: two, small moves are the rule there)
        val stellen: Int = 1,
        // Sum that each tile's share refers to when not all tiles are drawn (fund without remainder tile); null = sum of the tiles
        val bezug: Double? = null,
    )

    private const val HEAT_HOCH = 0xFF1FB365.toInt()
    private const val HEAT_RUNTER = 0xFFE5484D.toInt()
    private const val HEAT_NEUTRAL = 0xFF8A9099.toInt()
    // Tile without a known change (such as "Sonstige", other): darker than the neutral middle so it does not look like "unchanged"
    private const val HEAT_KEINE = 0x4A4F57

    private fun heatColor(aenderung: Double?, voll: Double): Int =
        if (aenderung == null) HEAT_KEINE else rgb(HeatmapBeschriftung.colorFor(aenderung, voll, HEAT_HOCH, HEAT_RUNTER, HEAT_NEUTRAL))

    private fun heatTextColor(fuell: Int): Int = if (HeatmapBeschriftung.brightness(0xFF000000.toInt() or fuell) > 0.45) ExportFarbe.TEXT else 0xFFFFFF

    private const val FLAECHE_H = 430f

    // Draws the tiles; returns the tiles without a label, the largest first
    private fun drawHeatArea(l: Leinwand, d: HeatBild, de: Boolean, fy: Float): List<HeatKachel> {
        val unbeschriftet = ArrayList<HeatKachel>()
        val summe = (d.bezug ?: d.kacheln.sumOf { it.gewicht }).coerceAtLeast(1e-9)
        val gruppen: List<Pair<String, List<HeatKachel>>> =
            if (d.gruppiert) d.kacheln.groupBy { it.gruppe }.entries.sortedByDescending { e -> e.value.sumOf { it.gewicht } }.map { it.key to it.value }
            else listOf("" to d.kacheln)
        val gr = Treemap.arrange(gruppen.map { g -> g.second.sumOf { it.gewicht } }, INNEN, FLAECHE_H, RAND, fy)
        gruppen.forEachIndexed { gi, (titel, mitglieder) ->
            var r = gr[gi]
            if (r.w <= 0f || r.h <= 0f) { unbeschriftet += mitglieder; return@forEachIndexed }
            var kopfH = 0f
            if (d.gruppiert) {
                l.drawBox(r.x, r.y, r.w, r.h, 0x2B2F36)
                // The group header wraps at word boundaries (up to three lines) if it does not fit on one line; never cut off
                val kopfZeilen = if (titel.isBlank()) emptyList() else ExportSchrift.wrapText(ExportSchrift.tidyUp(titel).replace(" & ", " &\u00A0"), 6.8f, true, (r.w - 6f).coerceAtLeast(1f))
                val passt = kopfZeilen.isNotEmpty() && kopfZeilen.size <= 3 && kopfZeilen.all { ExportSchrift.breadthOf(it, 6.8f, true) + 6f <= r.w } && r.h > kopfZeilen.size * 8.5f + 14f
                if (passt) { kopfZeilen.forEachIndexed { i, z -> l.text(r.x + 3f, r.y + 2.5f + i * 8.5f, z, 6.8f, 0xFFFFFF, true) }; kopfH = kopfZeilen.size * 8.5f + 2.5f }
                r = Treemap.Rechteck(r.x + 1f, r.y + 1f + kopfH, (r.w - 2f).coerceAtLeast(0f), (r.h - 2f - kopfH).coerceAtLeast(0f))
            }
            val rr = Treemap.arrange(mitglieder.map { it.gewicht }, r.w, r.h, r.x, r.y)
            mitglieder.forEachIndexed { k, m ->
                val q = rr[k]
                if (q.w <= 1f || q.h <= 1f) { unbeschriftet += m; return@forEachIndexed }
                val fuell = heatColor(m.aenderung, d.voll)
                l.drawBox(q.x, q.y, q.w, q.h, fuell, 0xFFFFFF, 0f, 0.6f)
                if (!drawTileText(l, q, m, fuell, de, m.gewicht / summe * 100.0, d.anteilAnzeigen, d.namenZuerst, d.stellen)) unbeschriftet += m
            }
        }
        return unbeschriftet.sortedByDescending { it.gewicht }
    }

    // Lines below the legend: tiles that have no room for text in the area (symbol or name and percentage), at most 24
    private fun unlabeledTiles(liste: List<HeatKachel>, de: Boolean, stellen: Int): List<String> {
        val ohneText = liste.filter { it.aenderung != null }
        if (ohneText.isEmpty()) return emptyList()
        val teile = ohneText.take(24).map { k ->
            // The name comes before the symbol (not everyone recognizes a symbol like MU or KO)
            val name = ExportSchrift.tidyUp(abbreviatedName(k.name).takeIf { it.isNotBlank() } ?: k.symbol.substringBefore('.'))
            name + " " + ExportFormat.percentOf(k.aenderung ?: 0.0, stellen, de, true)
        }
        var text = teile.joinToString(", ")
        if (ohneText.size > 24) text += ", " + t2(de, "heat.undWeitere", (ohneText.size - 24).toString())
        return ExportSchrift.wrapText(t2(de, "heat.ohneBeschriftung", text), 6.8f, false, INNEN)
    }

    fun heatmapFor(d: HeatBild, de: Boolean): ExportSeite {
        // First pass on an auxiliary canvas: which tiles stay without text, and from that the height
        val ohne = if (d.kacheln.isEmpty()) emptyList() else unlabeledTiles(drawHeatArea(Leinwand(), d, de, 0f), de, d.stellen)
        val mitUnbekannt = d.kacheln.any { it.aenderung == null }
        val hoehe = 100f + nameExtraHeight(d.titel) + FLAECHE_H + 46f + FUSS_HOEHE + (if (d.quelle.isNotBlank()) 11f else 0f) +
            (if (d.flaeche.isNotBlank()) 11f else 0f) + 12f + (if (mitUnbekannt) 10f else 0f) + (if (ohne.isNotEmpty()) 6f + ohne.size * 9f else 0f)
        return frameOf(hoehe, footerLines(Art.HEATMAP, false, d.stand, de)) { l ->
            val oben = headerOf(l, d.titel, d.zeitraum, d.stand, listOf(d.quelle, d.flaeche))
            val steigen = d.kacheln.count { (it.aenderung ?: 0.0) > 0 }
            val fallen = d.kacheln.count { (it.aenderung ?: 0.0) < 0 }
            val gleich = d.kacheln.count { it.aenderung == 0.0 }
            val mitKurs = d.kacheln.count { it.aenderung != null }
            l.drawTriangle(RAND + 4f, oben + 5f, 7f, true, ExportFarbe.GRUEN)
            val bs = l.text(RAND + 12f, oben, t(de, "heat.steigen", steigen.toString()), 8.5f, ExportFarbe.GRUEN, true)
            l.drawTriangle(RAND + 12f + bs + 18f, oben + 5f, 7f, false, ExportFarbe.ROT)
            val bf = l.text(RAND + 12f + bs + 26f, oben, t(de, "heat.fallen", fallen.toString()), 8.5f, ExportFarbe.ROT, true)
            // Count against the number of values of the source when values are missing
            val gesamt = d.gesamt
            var zx = RAND + 12f + bs + 26f + bf + 16f
            // Unchanged ones (exactly 0,0 %) are counted neither as rising nor falling: own number so the sum adds up
            if (gleich > 0) zx += l.text(zx, oben, t2(de, "heat.gleich", gleich.toString()), 8.5f, ExportFarbe.GRAU) + 16f
            // "x von y mit Kurs" (x of y with price): always against the number of values of the source, even with a complete selection only if values are missing
            if (gesamt != null && mitKurs < gesamt) l.text(zx, oben, t2(de, "heat.zaehlung", mitKurs.toString(), gesamt.toString()), 8.5f, ExportFarbe.GRAU)
            val fy = oben + 18f
            if (d.kacheln.isEmpty()) { l.text(RAND, fy + 10f, t(de, "heat.leer"), 9f, ExportFarbe.GRAU); return@frameOf }
            drawHeatArea(l, d, de, fy)
            // Legend: color scale with percentage values; the end levels apply to everything beyond
            var ly = fy + FLAECHE_H + 14f
            val stufen = listOf(-1.0, -2.0 / 3, -1.0 / 3, 0.0, 1.0 / 3, 2.0 / 3, 1.0).map { it * d.voll }
            val bw = (INNEN - 6 * 6f) / 7f
            stufen.forEachIndexed { i, v ->
                val x0 = RAND + i * (bw + 6f)
                l.drawBox(x0, ly, bw, 10f, heatColor(v, d.voll), null, 2f)
                val text = if (v == 0.0) "0" else ExportFormat.percentOf(v, 0, de, true)
                l.text(x0 + bw / 2f, ly + 13f, text, 6.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
            }
            ly += 26f
            l.text(RAND, ly, t2(de, "heat.skala", ExportFormat.numberFrom(d.voll, if (d.voll % 1.0 == 0.0) 0 else 1, de)), 6.8f, ExportFarbe.GRAU)
            if (mitUnbekannt) {
                ly += 10f
                l.drawBox(RAND, ly + 1f, 10f, 6f, HEAT_KEINE, null, 1f)
                l.text(RAND + 14f, ly, t2(de, "heat.ohneAenderung"), 6.8f, ExportFarbe.GRAU)
            }
            ly += 12f
            for (z in ohne) { l.text(RAND, ly, z, 6.8f, ExportFarbe.GRAU); ly += 9f }
        }
    }

    // Legal forms and additions that a short name omits
    private val NAMENSENDE = setOf(
        "inc", "corp", "corporation", "co", "ltd", "limited", "plc", "ag", "se", "sa", "nv", "llc", "lp", "spa", "ab", "oyj", "asa", "kk", "bhd",
        "tbk", "holdings", "holding", "group", "company", "ordinary", "shares", "class", "a", "b", "c", "ads", "adr",
    )

    // Name without legal form ("Samsung Electronics Co., Ltd" becomes "Samsung Electronics"); a whole word is never shortened
    internal fun abbreviatedName(name: String): String {
        val teile = name.trim().split(' ').filter { it.isNotEmpty() }.toMutableList()
        while (teile.size > 1 && teile.last().trim(',', '.').lowercase() in NAMENSENDE) teile.removeAt(teile.size - 1)
        // "Deere & Company": the "&" does not stay alone at the end; a leading "The" is dropped
        while (teile.size > 1 && teile.last() in setOf("&", "and")) teile.removeAt(teile.size - 1)
        if (teile.size > 1 && teile.first().equals("the", ignoreCase = true)) teile.removeAt(0)
        return teile.joinToString(" ").trimEnd(',', '.').ifBlank { name }
    }

    // Symbols only count as a label if a layperson understands them: numeric symbols ("005930") and symbols with one or two
    // characters ("T", "DE") are replaced by the company name, as far as it fits entirely into the tile
    private fun isTickerEnough(k: String): Boolean = k.length >= 3 && !k.all { it.isDigit() } && k.none { it == '-' || it == '=' || it == '^' }

    // Name or symbol, percentage and possibly share, only where they fit entirely; returns whether something was drawn
    private fun drawTileText(l: Leinwand, q: Treemap.Rechteck, m: HeatKachel, fuell: Int, de: Boolean, anteil: Double, anteilAnzeigen: Boolean, namenZuerst: Boolean, stellen: Int): Boolean {
        val farbe = heatTextColor(fuell)
        val kuerzel = ExportSchrift.tidyUp(m.symbol.substringBefore('.').ifBlank { m.name })
        // The name comes before the symbol as long as it fits at a readable size; a symbol only where a layperson understands it
        val namen = listOf(ExportSchrift.tidyUp(abbreviatedName(m.name)), ExportSchrift.tidyUp(m.name)).filter { it.isNotBlank() }.distinct()
        val kuerzelListe = if (namenZuerst) listOf(ExportSchrift.tidyUp(m.symbol)).filter { it.isNotBlank() }
            else if (isTickerEnough(kuerzel) || m.symbol.isBlank()) listOf(kuerzel) else emptyList()
        // Minimum font size 7.5 (percentage line 85 percent of that): what does not fit legibly is in the list below the legend
        val versuche = listOf(namen to 11f, namen to 9f, kuerzelListe to 11f, kuerzelListe to 9f, namen to 7.5f, kuerzelListe to 7.5f)
        val unten = ArrayList<String>()
        m.aenderung?.let { unten += ExportFormat.percentOf(it, stellen, de, true) }
        if (anteilAnzeigen || m.aenderung == null) {
            val a = ExportFormat.numberFrom(anteil, if (anteil >= 10.0) 0 else 1, de) + " %"
            unten += if (m.aenderung == null) t2(de, "heat.flaechenAnteil", a) else a
        }
        for ((kandidaten, g) in versuche) {
            val kopf = kandidaten.firstOrNull { ExportSchrift.breadthOf(it, g, true) + 4f <= q.w } ?: continue
            val pb = unten.maxOfOrNull { ExportSchrift.breadthOf(it, g * 0.85f, false) } ?: 0f
            val hohe = g * 1.05f + unten.size * g * 0.95f
            if (pb + 4f <= q.w && hohe + 3f <= q.h) {
                val y0 = q.y + (q.h - hohe) / 2f
                l.text(q.x + q.w / 2f, y0, kopf, g, farbe, true, SeitenAusrichtung.MITTE)
                unten.forEachIndexed { i, s -> l.text(q.x + q.w / 2f, y0 + g * 1.05f + i * g * 0.95f, s, g * 0.85f, farbe, false, SeitenAusrichtung.MITTE) }
                return true
            }
        }
        return false
    }
}
