package app.tryfolio.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Kursmuster
import app.tryfolio.i18n.S

// Patterns of the past in the outlook, below the early signals: per pattern one row with core statement (name, mean,
// how often positive, over how many years), a tap shows the graphic. The figures come from engine/Kursmuster.kt
// (bundled evaluation of long daily series) and from the warning signs review.
// saisonSprung: counts the taps on the season row of the phase counter; each new one expands the season of the S&P 500.
// At the end the way to "Wirkt das?" (does it work?) (rhythm, IPOs and further patterns with measured effect).
@Composable
internal fun PatternSection(state: AppState, oeffnen: (String) -> Unit = {}, saisonSprung: Int = 0) {
    val datei = remember { Kursmuster.datei }
    val sp = remember(datei) { Kursmuster.index(datei, "sp500") } ?: return
    val dax = remember(datei) { Kursmuster.index(datei, "dax") }
    val halb = remember { app.tryfolio.engine.Halbjahr.datei }
    val baer = remember { app.tryfolio.engine.Baerenmaerkte.aus(app.tryfolio.engine.WarnRueckblick.datei, "sp500") }
    val heute = remember { java.time.LocalDate.now() }
    var offen by rememberSaveable { mutableStateOf<String?>(null) }
    var sprungErledigt by rememberSaveable { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(saisonSprung) {
        if (saisonSprung != sprungErledigt) { sprungErledigt = saisonSprung; offen = "saison-sp500" }
    }
    fun onMetricTap(k: String): () -> Unit = { offen = if (offen == k) null else k }
    Column(Modifier.fillMaxWidth()) {
        MarketInfoHeader(S.vmTitel, null)
        if (sp.zyklus.size == 4) CycleLink(sp, heute.year, oeffnen)
        SeasonRow(sp, heute.monthValue, offen == "saison-sp500", onMetricTap("saison-sp500"))
        dax?.let { SeasonRow(it, heute.monthValue, offen == "saison-dax", onMetricTap("saison-dax")) }
        // Halloween indicator: winter versus summer, with the comparison versus invested throughout
        halb?.indizes?.forEach { h ->
            if (h.id == "sp500") {
                // The S&P 500 is in the stock market sayings with a test (nothing twice): row as a link to the card
                PatternLink(
                    halfYearText("name", S.vmIndex(h.id)), Fmt.signedPct(h.winter.mittel, 1),
                    halfYearText("satz", Fmt.signedPct(h.sommer.mittel, 1), h.winterVorn.toString(), h.jahre.toString(), h.vonJahr.toString()),
                    quote = h.winterVorn.toFloat() / h.jahre.coerceAtLeast(1),
                ) { oeffnen(WEISHEIT_ROUTE + "SELLMAY") }
            } else HalfYearRow(h, heute.monthValue, offen == "halbjahr-" + h.id, onMetricTap("halbjahr-" + h.id))
        }
        baer?.let { BearRow(state, it, offen == "baer", onMetricTap("baer")) }
        NavRow(S.wdTitel, "") { oeffnen(CopyRouten.WIRKT_DAS) }
        Spacer(Modifier.height(10.dp))
    }
}

// One row: name and value, below it the sentence of assessment; expanded, the content
@Composable
internal fun PatternRow(name: String, wert: String, satz: String, auf: Boolean, onClick: () -> Unit, quote: Float? = null, inhalt: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).animateContentSize().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                NameAndValue(name, wert, wertFarbe = colorBySign(wert))
                Text(satz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                quote?.let { PatternHitRate(it) }
            }
            Spacer(Modifier.width(8.dp))
            ExpandArrow(auf)
        }
        if (auf) {
            Spacer(Modifier.height(6.dp))
            inhalt()
        }
    }
}

// Presidential cycle: row with the value of the current cycle year, a tap opens the card in the stock market sayings
@Composable
private fun CycleLink(x: Kursmuster.Index, jahr: Int, oeffnen: (String) -> Unit) {
    val z = Kursmuster.cycleYear(jahr)
    val w = x.zyklus[z - 1]
    PatternLink(S.vmCycleName(z), Fmt.signedPct(w.mittel, 1), S.vmCycleSentence(w.positiv, w.anzahl, x.bisJahr - x.vonJahr + 1, x.vonJahr), quote = w.positiv.toFloat() / w.anzahl.coerceAtLeast(1)) {
        oeffnen(WEISHEIT_ROUTE + "PRAESI")
    }
}

// Row like PatternRow, but a tap opens the card in the stock market sayings instead of own content
@Composable
internal fun PatternLink(name: String, wert: String, satz: String, quote: Float? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            NameAndValue(name, wert, wertFarbe = colorBySign(wert))
            Text(satz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            quote?.let { PatternHitRate(it) }
        }
        Spacer(Modifier.width(8.dp))
        ChevronRight()
    }
}

// One bar per entry around the zero line, name below the bar, the current entry bold. At the top the current
// entry is written out; tapping or dragging shows another there. With wert, each bar instead has its
// value above it, all bars bold (for few bars that are to be compared).
@Composable
internal fun PatternBars(werte: List<Kursmuster.Wert>, aktuell: Int, name: (Int) -> String, wert: ((Int) -> String)? = null, kopf: (Int) -> String) {
    if (werte.isEmpty()) return
    val signal = LocalSignal.current
    val linie = MaterialTheme.colorScheme.outlineVariant
    val schrift = MaterialTheme.colorScheme.onSurfaceVariant
    val kraeftig = MaterialTheme.colorScheme.onSurface
    val klein = MaterialTheme.typography.labelSmall
    val messer = rememberTextMeasurer()
    var gewaehlt by remember(werte) { mutableStateOf<Int?>(null) }
    val lo = minOf(0.0, werte.minOf { it.mittel })
    val hi = maxOf(0.0, werte.maxOf { it.mittel }).let { if (it - lo < 1e-9) lo + 1 else it }
    Canvas(
        Modifier.fillMaxWidth().height(112.dp).padding(vertical = 4.dp).fingerScrub(werte) { p, groesse ->
            gewaehlt = p?.let { (it.x / (groesse.width.toFloat() / werte.size)).toInt().coerceIn(0, werte.size - 1) }
        },
    ) {
        val oben = 20.dp.toPx()
        val unten = size.height - 16.dp.toPx()
        val spalte = size.width / werte.size
        val breite = (spalte * 0.62f).coerceAtMost(40.dp.toPx())
        fun y(v: Double) = oben + (unten - oben) * (1f - ((v - lo) / (hi - lo)).toFloat())
        val zeigt = gewaehlt ?: aktuell
        werte.forEachIndexed { i, w ->
            val mitte = spalte * i + spalte / 2
            val farbe = (if (w.mittel >= 0) signal.up else signal.down).copy(alpha = if (wert != null || i == zeigt) 1f else 0.4f)
            val a = y(maxOf(w.mittel, 0.0))
            val b = y(minOf(w.mittel, 0.0))
            drawRoundRect(farbe, Offset(mitte - breite / 2, a), Size(breite, maxOf(b - a, 1.5f)), CornerRadius(2.dp.toPx(), 2.dp.toPx()))
            val t = messer.measure(name(i), klein.copy(color = if (i == aktuell) kraeftig else schrift), softWrap = false, maxLines = 1)
            if (t.size.width <= spalte) drawText(t, topLeft = Offset(mitte - t.size.width / 2f, size.height - t.size.height))
            if (wert != null) {
                val v = messer.measure(wert(i), klein.copy(color = kraeftig), softWrap = false, maxLines = 1)
                if (v.size.width <= spalte) drawText(v, topLeft = Offset(mitte - v.size.width / 2f, (a - v.size.height - 2.dp.toPx()).coerceAtLeast(0f)))
            }
        }
        drawLine(linie, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), strokeWidth = 1.5f)
        if (wert != null) return@Canvas
        val m = messer.measure(kopf(zeigt), klein.copy(color = kraeftig), softWrap = false, maxLines = 1)
        val mitte = spalte * zeigt + spalte / 2
        drawText(m, topLeft = Offset((mitte - m.size.width / 2f).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f)), 0f))
    }
}

// Value in gain or loss colour by its sign, without a sign in text colour
@Composable
internal fun colorBySign(wert: String): androidx.compose.ui.graphics.Color {
    val signal = LocalSignal.current
    return when {
        wert.startsWith("+") -> signal.up
        wert.startsWith("−") || wert.startsWith("-") -> signal.down
        else -> androidx.compose.ui.graphics.Color.Unspecified
    }
}

// Narrow bar: share of positive years green, the rest red (hit rate of the pattern at a glance)
@Composable
internal fun PatternHitRate(anteil: Float) {
    val signal = LocalSignal.current
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().padding(top = 6.dp).height(5.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(signal.down.copy(alpha = 0.55f), cornerRadius = r)
        val w = size.width * anteil.coerceIn(0f, 1f)
        if (w > 0f) drawRoundRect(signal.up, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
    }
}
