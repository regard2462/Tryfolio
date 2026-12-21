package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Candle
import app.tryfolio.engine.Gesamtrichtung
import app.tryfolio.engine.IndikatorTreffer
import app.tryfolio.engine.Indikatoren
import app.tryfolio.engine.Kerzenmuster
import app.tryfolio.i18n.S
import java.util.TreeMap

// Colors of the indicator lines in the price chart: muted shades, distinct from green and red. The texts below stay grey.
// The dark design takes them as they are, in the light and the sepia design they are darkened with themedIndicatorColor.
internal val SMA50_FARBE = Color(0xFF6F9BE8)
internal val SMA200_FARBE = Color(0xFFD9A55B)
internal val BOLLINGER_FARBE = Color(0xFFA48FD6)
internal val MACD_FARBE = Color(0xFF5FB3BF)
internal val MACD_SIGNAL_FARBE = Color(0xFFD9927A)
internal val STOCH_FARBE = Color(0xFFC98DB5)
internal val ATR_FARBE = Color(0xFF9FB0BA)
internal val OBV_FARBE = Color(0xFFB59F8C)
internal val ICHIMOKU_FARBE = Color(0xFF7FB8A8)
internal val SAR_FARBE = Color(0xFFC9C28A)
internal val KREUZ_FARBE = Color(0xFFC49A9A)

// All indicators in the order of the selection; keys as in Indikatoren.Deutung.art.
// The candle pattern (5.94) draws no line, it is only in the interpretation. Golden/Death Cross (0.76) uses the two
// average lines and marks the crossing in the chart.
internal val INDIKATOREN = listOf("sma50", "sma200", "kreuz", "bb", "ichimoku", "sar", "rsi", "stoch", "macd", "atr", "obv", "kerzen")

// Toggles the indicator k (key from INDIKATOREN) in the settings; unknown keys change nothing.
// Each indicator has its own switch, otherwise a tap on it switched another one.
internal fun toggleIndicatorSetting(it: app.tryfolio.data.Settings, k: String): app.tryfolio.data.Settings = when (k) {
    "sma50" -> it.copy(indSma50 = !it.indSma50)
    "sma200" -> it.copy(indSma200 = !it.indSma200)
    "kreuz" -> it.copy(indKreuz = !it.indKreuz)
    "bb" -> it.copy(indBollinger = !it.indBollinger)
    "rsi" -> it.copy(indRsi = !it.indRsi)
    "stoch" -> it.copy(indStoch = !it.indStoch)
    "atr" -> it.copy(indAtr = !it.indAtr)
    "obv" -> it.copy(indObv = !it.indObv)
    "ichimoku" -> it.copy(indIchimoku = !it.indIchimoku)
    "sar" -> it.copy(indSar = !it.indSar)
    "kerzen" -> it.copy(indKerzen = !it.indKerzen)
    "macd" -> it.copy(indMacd = !it.indMacd)
    else -> it
}

// Indicators from the daily series of a security, one value per day (day number); plus the last price for alignment.
internal class IndikatorReihen(
    val sma50: TreeMap<Long, Double>,
    val sma200: TreeMap<Long, Double>,
    val bbOben: TreeMap<Long, Double>,
    val bbUnten: TreeMap<Long, Double>,
    val rsi: TreeMap<Long, Double>,
    val macd: TreeMap<Long, Double>,
    val macdSignal: TreeMap<Long, Double>,
    val macdHist: TreeMap<Long, Double>,
    val stochK: TreeMap<Long, Double>,
    val stochD: TreeMap<Long, Double>,
    // ATR in percent of the price.
    val atr: TreeMap<Long, Double>,
    // On-balance volume, empty without volumes.
    val obv: TreeMap<Long, Double>,
    val ichimokuKijun: TreeMap<Long, Double>,
    val ichimokuA: TreeMap<Long, Double>,
    val ichimokuB: TreeMap<Long, Double>,
    // Parabolic SAR separated by side, so that the line breaks on a change.
    val sarUnten: TreeMap<Long, Double>,
    val sarOben: TreeMap<Long, Double>,
    val letzterKurs: Double,
    // What the indicators say about the last price.
    val deutungen: List<Indikatoren.Deutung>,
    // All crossings of the 50- and the 200-day line: day number and direction (true = Golden Cross).
    val kreuzungen: List<Pair<Long, Boolean>>,
    // Most recent candle pattern of the last days for the jump into the extended chart.
    val kerzenMarke: Kerzenmuster.Marke?,
    // Overall direction from all indicators of the page and the additional ones of the extended chart.
    val gesamt: Gesamtrichtung.Ergebnis?,
    // [0812] Trend regime from price, 20-, 50- and 200-day average; null below 200 daily candles
    val regime: app.tryfolio.engine.Trendregime.Regime? = null,
) {
    companion object {
        fun aus(kerzen: List<Candle>): IndikatorReihen {
            val l = kerzen.filter { it.close.isFinite() && it.close > 0 }.sortedBy { it.t }
            val tage = l.map { Math.floorDiv(it.t, 86_400_000L) }
            val werte = l.map { it.close }
            // If high and low are missing (some series only have closing prices), the closing price counts
            val hoch = l.map { if (it.high > 0 && it.high.isFinite()) maxOf(it.high, it.close) else it.close }
            val tief = l.map { if (it.low > 0 && it.low.isFinite()) minOf(it.low, it.close) else it.close }
            val umsatz = l.map { if (it.volume.isFinite() && it.volume > 0) it.volume else 0.0 }
            fun cardOf(r: List<Double?>) = TreeMap<Long, Double>().apply { r.forEachIndexed { i, v -> if (v != null) put(tage[i], v) } }
            val bb = Indikatoren.bollinger(werte)
            val m = Indikatoren.macd(werte)
            val s = Indikatoren.stochastics(hoch, tief, werte)
            val a = Indikatoren.atr(hoch, tief, werte)
            val mitUmsatz = umsatz.takeLast(60).count { it > 0 } >= 40
            val ich = Indikatoren.ichimoku(hoch, tief)
            val sar = Indikatoren.sar(hoch, tief)
            val eroeffnung = l.map { if (it.open > 0 && it.open.isFinite()) it.open else Double.NaN }
            val s50 = Indikatoren.sma(werte, 50)
            val deutungen = Indikatoren.interpretIndicators(tage, werte, hoch, tief, umsatz) + listOfNotNull(Kerzenmuster.patternReading(tage, eroeffnung, hoch, tief, werte)) +
                listOfNotNull(app.tryfolio.engine.Chartformationen.patternReading(tage, hoch, tief, werte))
            return IndikatorReihen(
                cardOf(Indikatoren.sma(werte, 50)),
                cardOf(Indikatoren.sma(werte, 200)),
                cardOf(bb.oben),
                cardOf(bb.unten),
                cardOf(Indikatoren.rsi(werte, 14)),
                cardOf(m.linie),
                cardOf(m.signal),
                cardOf(m.histogramm),
                cardOf(s.k),
                cardOf(s.d),
                cardOf(werte.indices.map { i -> a[i]?.let { it / werte[i] * 100 } }),
                if (mitUmsatz) cardOf(Indikatoren.obv(werte, umsatz)) else TreeMap(),
                cardOf(ich.kijun),
                cardOf(ich.spanA),
                cardOf(ich.spanB),
                cardOf(sar.wert.mapIndexed { i, v -> v.takeIf { sar.aufwaerts[i] } }),
                cardOf(sar.wert.mapIndexed { i, v -> v.takeIf { !sar.aufwaerts[i] } }),
                werte.lastOrNull() ?: 0.0,
                deutungen,
                Indikatoren.allCrossings(s50, Indikatoren.sma(werte, 200)).map { tage[it.first] to it.second },
                Kerzenmuster.markOf(tage, eroeffnung, hoch, tief, werte),
                Gesamtrichtung.calculate(deutungen + Gesamtrichtung.extrasOf(werte, hoch, tief, umsatz) + listOfNotNull(Gesamtrichtung.trend(hoch, tief, werte))),
                app.tryfolio.engine.Trendregime.aus(werte),
            )
        }
    }
}

// Line color for the design: dark unchanged, light and sepia a bit towards black, so that on a light background they
// reach at least about 3:1.
internal fun themedIndicatorColor(c: Color, dunkel: Boolean): Color = if (dunkel) c else androidx.compose.ui.graphics.lerp(c, Color.Black, 0.38f)

internal fun indicatorColor(art: String, standard: Color, dunkel: Boolean = true): Color = darkIndicatorColor(art)?.let { themedIndicatorColor(it, dunkel) } ?: standard

private fun darkIndicatorColor(art: String): Color? = when (art) {
    "sma50" -> SMA50_FARBE
    "sma200" -> SMA200_FARBE
    "bb" -> BOLLINGER_FARBE
    "macd" -> MACD_FARBE
    "stoch" -> STOCH_FARBE
    "atr" -> ATR_FARBE
    "obv" -> OBV_FARBE
    "ichimoku" -> ICHIMOKU_FARBE
    "sar" -> SAR_FARBE
    "kreuz" -> KREUZ_FARBE
    else -> null
}


// Hit records per security (5.92) while the app runs: the computation over ten years of daily prices takes a
// moment and hardly changes over the day.
// General hit record over many stocks and indices (bundled), read once.
internal val ALLGEMEIN: app.tryfolio.engine.IndikatorAllgemein.Datei? by lazy {
    runCatching {
        app.tryfolio.engine.IndikatorAllgemein.readFrom(app.tryfolio.plattform.Plattform.asset("indikatoren/allgemein.json").decodeToString())
    }.getOrNull()
}

internal object TrefferSpeicher {
    private val speicher = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Map<String, IndikatorTreffer.Bilanz>>>()

    fun readFrom(symbol: String): Map<String, IndikatorTreffer.Bilanz>? =
        speicher[symbol]?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second

    // Computes in the calling thread (call from a background context) and remembers the result.
    fun calculateIt(symbol: String, kerzen: List<Candle>): Map<String, IndikatorTreffer.Bilanz> =
        IndikatorTreffer.allOf(kerzen, INDIKATOREN).also { speicher[symbol] = System.currentTimeMillis() to it }
}

// Grey button „Indikatoren“ (Indicators) below the chart; expanded the names follow below it (IndicatorNames). The
// touch area is at least 48 dp high.
@Composable
internal fun IndicatorButton(offen: Boolean, aufZu: () -> Unit, modifier: Modifier = Modifier) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier.textClick(0.dp, 12.dp, onClick = aufZu).heightIn(min = 48.dp).padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Open = bright and bold, so that the button shows its state (round 8b, 968)
        Text(S.indButton, style = MaterialTheme.typography.labelSmall, color = if (offen) MaterialTheme.colorScheme.onSurface else grau, fontWeight = if (offen) androidx.compose.ui.text.font.FontWeight.SemiBold else null)
    }
}

// Names of all indicators in a wrapping row across the full width; each turns its indicator on
// or off. Enabled ones are shown bright with a stroke in their line color. Each touch area is at least 48 dp.
// imChart = false (1D, 1W, short custom period): the chart shows no lines, the names are muted and a
// note says from when on. The interpretation below applies anyway.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IndicatorNames(aktiv: Set<String>, umschalten: (String) -> Unit, modifier: Modifier = Modifier, imChart: Boolean = true) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val hell = MaterialTheme.colorScheme.onSurface
    val daempfung = if (imChart) 1f else 0.5f
    FlowRow(modifier, verticalArrangement = Arrangement.Center) {
        INDIKATOREN.forEach { k ->
            val an = k in aktiv
            val strich = indicatorColor(k, hell, LocalSignal.current.dark).copy(alpha = daempfung)
            val form = androidx.compose.foundation.shape.RoundedCornerShape(Radius.chip)
            // On and off differ at a glance: on = area and border in the line color, bold font;
            // off = only a fine border, normal font in the text color (not greyed out)
            Box(
                Modifier.sizeIn(minHeight = 48.dp).padding(horizontal = 3.dp).clip(form)
                    .clickable(role = androidx.compose.ui.semantics.Role.Switch) { umschalten(k) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    S.indName(k), style = MaterialTheme.typography.labelMedium,
                    color = hell.copy(alpha = if (an) daempfung else 0.8f * daempfung),
                    fontWeight = if (an) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, softWrap = false,
                    modifier = Modifier
                        .background(if (an) strich.copy(alpha = 0.22f * daempfung) else Color.Transparent, form)
                        .border(1.dp, if (an) strich else grau.copy(alpha = 0.45f * daempfung), form)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        if (!imChart) {
            Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
                Text(S.auIndikatorenAbMonat, style = MaterialTheme.typography.labelSmall, color = grau)
            }
        }
    }
}

// What the enabled indicators say about the last price: per indicator a line with classification and below it
// what that means, without colors. The synopsis is in the overall direction below. Since 5.92 there is per indicator a line on the significance
// of its signals for this security (bilanzen; null = still being computed). Reason, explanation and the numbers
// behind the record are only shown after a tap on the line.
@Composable
internal fun IndicatorReading(
    deutungen: List<Indikatoren.Deutung>,
    aktiv: Set<String>,
    modifier: Modifier = Modifier,
    bilanzen: Map<String, IndikatorTreffer.Bilanz>? = null,
    // Route into the extended chart to the candle pattern (ChartSprung.route), null without a pattern.
    kerzenRoute: String? = null,
    // Label of the jump: name and day of the most recent pattern
    kerzenText: String = "",
    onRoute: (String) -> Unit = {},
) {
    val gezeigt = deutungen.filter { it.art in aktiv }.sortedBy { INDIKATOREN.indexOf(it.art) }
    // Chart formations are with the candle patterns and follow their switch
    val formation = if ("kerzen" in aktiv) deutungen.firstOrNull { it.art == app.tryfolio.engine.Chartformationen.ART } else null
    if (gezeigt.isEmpty() && formation == null) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var erklaert by remember { mutableStateOf<Set<String>>(emptySet()) }
    Column(modifier) {
        gezeigt.forEach { d ->
            val offen = d.art in erklaert
            val b = bilanzen?.get(d.art)
            Column(Modifier.fillMaxWidth().rowClick { erklaert = if (offen) erklaert - d.art else erklaert + d.art }.padding(vertical = 5.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    // Name in the indicator's line color like its button above (0.84)
                    Text(S.indName(d.art), style = MaterialTheme.typography.labelLarge, color = indicatorColor(d.art, MaterialTheme.colorScheme.onSurface, LocalSignal.current.dark))
                    Spacer(Modifier.weight(1f))
                    // Classification on the right so that it lines up when skimming
                    TendencyText(Indikatoren.tendencyOf(d).name, style = MaterialTheme.typography.labelLarge)
                }
                Text(S.indSituation(d.art, d.lage), style = MaterialTheme.typography.bodySmall, color = grau)
                // A line of hit record; without enough prices (young securities) it is omitted
                val bilanzText = when {
                    bilanzen == null -> S.p1BilanzLaedt
                    b == null -> null
                    b.treffer == null || b.vergleich == null -> S.p1BilanzWenig
                    else -> S.p1RecordLine(b.stufe.name, Fmt.pct(b.treffer * 100, 0), Fmt.pct(b.vergleich * 100, 0), d.art == "atr") +
                        S.p1RecordMeasured(d.art) + S.p1RecordSince(java.time.LocalDate.ofEpochDay(b.ab).year, b.signale)
                }?.let { t ->
                    // Below it the general record over many securities, so that the single security can be put into context
                    val a = ALLGEMEIN?.let { f -> f.arten[d.art]?.let { e -> f to e } }
                    if (a == null) t else t + S.p1RecordGeneral(Fmt.pct(a.second.treffer * 100, 0), Fmt.pct(a.second.vergleich * 100, 0), a.first.werte, a.first.ab)
                } ?: ALLGEMEIN?.let { f -> f.arten[d.art]?.let { e -> S.p1RecordGeneral(Fmt.pct(e.treffer * 100, 0), Fmt.pct(e.vergleich * 100, 0), f.werte, f.ab).trimStart('\n') } }
                // Jump to the most recent pattern directly below the short lines, also when collapsed
                if (d.art == "kerzen" && kerzenRoute != null) {
                    Box(Modifier.heightIn(min = 48.dp).textClick(0.dp) { onRoute(kerzenRoute) }, contentAlignment = Alignment.CenterStart) {
                        Text(kerzenText, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link)
                    }
                }
                if (offen) {
                    // The hit record (numbers and period) is only shown after the tap on the line
                    if (bilanzText != null) Text(bilanzText.trimStart('\n'), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
                    val kreuz = d.kreuzTag?.let { Fmt.date(it * 86_400_000L) }
                    val grund = S.indReason(d.art, d.lage, Fmt.pct(kotlin.math.abs(d.wert), 1), Fmt.num(d.wert, 0), kreuz, d.kreuzAuf, d.eng)
                    if (grund.isNotBlank()) Text(grund, style = MaterialTheme.typography.bodySmall, color = grau)
                    BulletText(S.indExplanation(d.art), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
                    if (b != null) Text(
                        S.p1RecordDetail(
                            d.art, java.time.LocalDate.ofEpochDay(b.ab).year, b.signale, b.richtig,
                            b.treffer?.let { Fmt.pct(it * 100, 0) }, b.vergleich?.let { Fmt.pct(it * 100, 0) }, IndikatorTreffer.TAGE,
                        ),
                        style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp),
                    )
                    S.indResearch(d.art).takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        formation?.let { FormationRow(it) }
        var lesart by rememberSheetOpen("Indikatoranzeige:lesart#1")
        Row(
            Modifier.heightIn(min = 40.dp).textClick(0.dp) { lesart = true }.padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(S.indFussTitel, style = MaterialTheme.typography.labelSmall, color = grau)
        }
        if (lesart) MarketInfoSheet(S.indFussTitel, S.indFuss + "\n\n" + S.indForschungAllgemein) { lesart = false }
    }
}

// Overall direction across all indicators: a word, the count and a split bar (falling on the left, neutral in the
// middle, rising on the right). A tap shows what is behind it per indicator. It is a count of signals.
@Composable
internal fun OverallDirection(ergebnis: Gesamtrichtung.Ergebnis, modifier: Modifier = Modifier) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    var offen by remember { mutableStateOf(false) }
    // Lines of the list whose explanation is currently open (a tap on the line)
    var erklaert by remember { mutableStateOf(setOf<String>()) }
    val gesamt = ergebnis.einheiten.size
    Column(modifier.fillMaxWidth().rowClick { offen = !offen }.padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(S.gsrTitel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f))
            Text(S.gsrWord(ergebnis.wort.name), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        }
        Text(S.gsrCount(ergebnis.steigend, ergebnis.fallend, ergebnis.neutral), style = MaterialTheme.typography.bodySmall, color = grau)
        // The count names signals (families count once); if there are fewer than lines, the number of indicators is stated
        val indikatoren = ergebnis.einheiten.sumOf { it.mitglieder.size }
        if (indikatoren > gesamt) Text(app.tryfolio.i18n.Runde20Texte.t("gsr.indikatoren", indikatoren.toString()), style = MaterialTheme.typography.bodySmall, color = grau)
        // Rounded like the other bars of the app (half height as corner radius)
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(8.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(50))) {
            listOf(ergebnis.fallend to signal.down, ergebnis.neutral to grau.copy(alpha = 0.45f), ergebnis.steigend to signal.up).forEach { (zahl, farbe) ->
                if (zahl > 0) Box(Modifier.weight(zahl.toFloat() / gesamt).fillMaxHeight().fillMaxWidth().drawBehind { drawRect(farbe) })
            }
        }
        if (offen) {
            Text(S.gsrHinweis, style = MaterialTheme.typography.bodySmall, color = grau)
            Spacer(Modifier.heightIn(min = 6.dp))
            // On the right an own column only for the classification, all words on the same left edge; name and explanatory text to its left
            val spalte = tendencyWidth(MaterialTheme.typography.bodySmall)
            ergebnis.einheiten.forEach { e ->
                val mehrere = e.mitglieder.size > 1
                val infos = e.mitglieder.mapNotNull { m -> overallInfo(m.art).takeIf { it.isNotBlank() }?.let { overallName(m.art) to it } }
                Row(
                    Modifier.fillMaxWidth().then(
                        if (infos.isEmpty()) Modifier else Modifier.rowClick { erklaert = if (e.schluessel in erklaert) erklaert - e.schluessel else erklaert + e.schluessel },
                    ).padding(top = 8.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    androidx.compose.foundation.layout.Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            if (mehrere) S.gsrFamily(e.schluessel) else overallName(e.mitglieder.first().art),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (mehrere) Text(
                            S.gsrEinSignal + ": " + e.mitglieder.joinToString(", ") { overallName(it.art) + " " + S.indTendency(Indikatoren.tendencyOf(it).name) },
                            style = MaterialTheme.typography.bodySmall, color = grau,
                        )
                        // A tap on the line explains the indicator in one sentence (for a family each indicator)
                        if (e.schluessel in erklaert) infos.forEach { (n, t) ->
                            Text(
                                if (mehrere || t.isBlank()) "$n: $t" else t,
                                style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    androidx.compose.foundation.layout.Box(Modifier.width(spalte)) {
                        TendencyText(e.tendenz.name, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

// Name of an indicator of the overall direction: the page names its ten itself, the additional ones come from the extended chart.
private fun overallName(art: String): String = if (art == app.tryfolio.engine.Chartformationen.ART) S.fmTitel else if (art == Gesamtrichtung.TREND) S.gsrTrend else if (art in Gesamtrichtung.ZUSATZ) S.chartIndicatorName(art) else S.indName(art)

// Explanation of an indicator of the overall direction in one or two sentences; empty if there is none
private fun overallInfo(art: String): String = when {
    art == app.tryfolio.engine.Chartformationen.ART || art == "kerzen" || art == "kreuz" -> S.indExplanation(if (art == "kreuz") "kreuz" else "kerzen").substringBefore("\n\n")
    else -> S.chartIndicatorInfo(art)
}

// Width of the column for the classification: longest of the three words in this language and font, plus room for the triangle.
@Composable
private fun tendencyWidth(style: TextStyle): androidx.compose.ui.unit.Dp {
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    val breit = listOf("POSITIV", "NEGATIV", "NEUTRAL").maxOf { messer.measure(S.indTendency(it), style, softWrap = false).size.width }
    return with(dichte) { breit.toDp() + style.fontSize.toDp() * 1.6f }
}

// Classification of an indicator: for positive and negative the drawn direction triangle is before the word, otherwise only the word.
@Composable
internal fun TendencyText(tendenz: String, style: TextStyle) {
    val richtung = when (tendenz) { "POSITIV" -> 1.0; "NEGATIV" -> -1.0; else -> 0.0 }
    // Positive green, negative red, neutral in the text color (0.84)
    ChangeValue(richtung, S.indTendency(tendenz), style = style, colored = true, nullAusText = false)
}
