package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalMouseScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Risiko
import app.tryfolio.engine.Runde2Logik
import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Portfolioverlauf

// Height of the header row with the names of the lines.
private val KOPF = 40.dp

// Strip to the right of the scrolling columns where the swipe arrow is
private val WISCH_RAND = 16.dp

// Metrics that carry the suffix „(nur Wertpapiere)“ (securities only) for your own portfolio.
private val NUR_WERTPAPIERE = setOf("schwankung", "rueckgang")

// Rows are the metrics, columns the lines. First return, volatility and drawdown, optionally the
// risk metrics and beta, alpha and correlation against the first line. nurWertpapiere: own portfolio whose line
// contains no cash; volatility and drawdown then carry the suffix in the name.
// onJahr: the „Pro Jahr“ (per year) row is called „zeitgewichtet“ (time-weighted) and leads further on tap (portfolio history: to Portfolio Performance).
@Composable
internal fun MetricTable(linien: List<Linie>, hauptLinie: Linie?, modifier: Modifier = Modifier, zins: Double = 0.0, nurWertpapiere: Boolean = false, onJahr: (() -> Unit)? = null) {
    if (linien.isEmpty()) return
    var mehr by remember { mutableStateOf(false) }
    var erklaert by remember { mutableStateOf<String?>(null) }
    val einfach = remember(linien) { linien.associateWith { Portfolioverlauf.metricsFor(it.punkte) } }
    // Volatility and risk metrics only from enough days; before that „ab 20 Tagen“ (from 20 days) is shown
    val abTagen = Runde2Texte.t("kz.abTagen", Runde2Logik.MIN_TAGE_KENNZAHL.toString())
    fun hasEnoughPoints(l: Linie) = Runde2Logik.hasEnoughForMetric(l.punkte)
    val risiko = remember(linien, mehr) { if (mehr) linien.associateWith { Risiko.metricsFor(it.punkte, zins) } else emptyMap() }
    val gegen = remember(linien, hauptLinie, mehr) {
        if (!mehr || hauptLinie == null) emptyMap() else linien.filter { it !== hauptLinie }.associateWith { Risiko.comparisonOf(hauptLinie.punkte, it.punkte, zins) }
    }
    val zeilen = buildList<Pair<String, (Linie) -> String?>> {
        add("gesamt" to { l -> einfach[l]?.let { Fmt.signedPct(it.gesamt * 100, 1) } })
        add("jahr" to { l -> einfach[l]?.proJahr?.let { Fmt.signedPct(it * 100, 1) } })
        add("schwankung" to { l -> if (!hasEnoughPoints(l)) abTagen else einfach[l]?.schwankung?.let { Fmt.pct(it * 100, 1) } })
        add("rueckgang" to { l -> einfach[l]?.let { Fmt.signedPct(it.maxVerlust * 100, 1) } })
        if (mehr) {
            add("sharpe" to { l -> if (!hasEnoughPoints(l)) abTagen else risiko[l]?.sharpe?.let { Fmt.num(it, 2) } })
            add("sortino" to { l -> if (!hasEnoughPoints(l)) abTagen else risiko[l]?.sortino?.let { Fmt.num(it, 2) } })
            add("calmar" to { l -> if (!hasEnoughPoints(l)) abTagen else risiko[l]?.calmar?.let { Fmt.num(it, 2) } })
            add("ulcer" to { l -> if (!hasEnoughPoints(l)) abTagen else risiko[l]?.let { Fmt.num(it.ulcer, 1) } })
            add("var" to { l -> if (!hasEnoughPoints(l)) abTagen else risiko[l]?.var95?.let { Fmt.pct(it * 100, 1) } })
            add("es" to { l -> if (!hasEnoughPoints(l)) abTagen else risiko[l]?.es95?.let { Fmt.pct(it * 100, 1) } })
            add("dauer" to { l -> if (!hasEnoughPoints(l)) abTagen else risiko[l]?.let { it.rueckgangTage.toString() + if (it.laufend) "+" else "" } })
            if (gegen.isNotEmpty()) {
                add("beta" to { l -> gegen[l]?.let { Fmt.num(it.beta, 2) } })
                add("alpha" to { l -> gegen[l]?.let { Fmt.signedPct(it.alphaProJahr * 100, 1) } })
                add("korrelation" to { l -> gegen[l]?.let { Fmt.num(it.korrelation, 2) } })
            }
        }
    }
    // VaR and ES apply per segment of the series: one day or, for long periods, one week
    val wochen = risiko.values.firstOrNull()?.let { it.proJahr < 100.0 } ?: false
    fun name(k: String) = S.pvMetric(
        when {
            nurWertpapiere && k in NUR_WERTPAPIERE -> "$k.depot"
            wochen && (k == "var" || k == "es") -> "$k.woche"
            else -> k
        },
    )
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Column width: at least 84 dp, otherwise wide enough that the longest word of a line name fits entirely on the line
    // (a name wraps at word boundaries, never in the middle of a word)
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val kopfStil = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
    val dichteSpalte = LocalDensity.current
    val spalte = remember(linien, kopfStil, dichteSpalte) {
        val wort = linien.flatMap { it.name.split(' ') }.filter { it.isNotBlank() }
            .maxOfOrNull { messer.measure(it, kopfStil, maxLines = 1, softWrap = false).size.width } ?: 0
        // Dot 8 dp, spacing 4 dp, left margin 6 dp, plus some air on the right
        // Smallest width at which name and values fit entirely; if all columns fit in the row with it, they fill it evenly
        // and nothing has to be scrolled sideways (2522: the fourth line was off screen)
        maxOf(56.dp, with(dichteSpalte) { wort.toDp() } + 22.dp)
    }
    // A name with a suffix can wrap: the row's values get the measured height of the name and are at
    // the height of its first line
    val hoehen = remember { mutableStateMapOf<String, Int>() }
    val dichte = LocalDensity.current
    fun heightOf(k: String) = hoehen[k]?.let { Modifier.height(with(dichte) { it.toDp() }) } ?: Modifier
    // Header height: at least KOPF, grows with the longest line name (names wrap, never cut off)
    var kopfHoehe by remember(linien.size) { mutableStateOf(KOPF) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth()) {
            // Column with the metric names stays fixed, the values can be scrolled sideways when there are many lines
            Column(Modifier.width(if (onJahr != null) 140.dp else 112.dp)) {
                Spacer(Modifier.height(kopfHoehe))
                zeilen.forEach { (k, _) ->
                    val weiter = onJahr != null && k == "jahr"
                    Beschriftung(
                        if (weiter) S.dp("dv.zeitgewichtet") else name(k), style = MaterialTheme.typography.bodySmall,
                        color = if (weiter) LocalSignal.current.link else if (erklaert == k) MaterialTheme.colorScheme.onSurface else grau,
                        modifier = Modifier.onSizeChanged { if (hoehen[k] != it.height) hoehen[k] = it.height }.textClick(0.dp) { if (weiter) onJahr?.invoke() else erklaert = if (erklaert == k) null else k }.padding(vertical = 6.dp),
                    )
                }
            }
            // The right edge fades out as long as further columns follow: the third and fourth lines are visibly reachable (round 9a, 2522)
            val rollSpalten = rememberScrollState()
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) {
                // If all columns fit, they fill the width evenly. Otherwise each column gets enough width that
                // a whole number of them fits in the space next to the arrow edge without clipped values; the arrow
                // on the right shows that more follow (round 13, 2522)
                val alle = spalte * linien.size <= maxWidth
                val rand = if (alle) 0.dp else WISCH_RAND
                val platz = maxWidth - rand
                val breite = if (alle) maxWidth / linien.size else platz / (platz / maxOf(64.dp, spalte)).toInt().coerceAtLeast(1)
                Row(Modifier.fillMaxWidth().swipeArrow(rollSpalten, rand)) {
                Row(Modifier.width(platz).horizontalMouseScroll(rollSpalten)) {
                linien.forEach { l ->
                    Column(Modifier.width(breite), horizontalAlignment = Alignment.End) {
                        // Header as high as on the left, names wrap at word boundaries
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.heightIn(min = kopfHoehe).onSizeChanged { h -> val d = with(dichte) { h.height.toDp() }; if (d > kopfHoehe) kopfHoehe = d }
                                .padding(top = 4.dp, start = 6.dp),
                        ) {
                            Box(Modifier.padding(top = 4.dp).size(8.dp).clip(CircleShape).background(l.farbe))
                            Spacer(Modifier.width(4.dp))
                            Box(Modifier.weight(1f), contentAlignment = Alignment.TopEnd) {
                                NameText(l.name, modifier = Modifier.wrapContentWidth(), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold))
                            }
                        }
                        zeilen.forEach { (k, wert) ->
                            // Values are numbers, they stay on one line
                            Text(wert(l) ?: "–", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.then(heightOf(k)).padding(vertical = 6.dp))
                        }
                    }
                }
                }
                }
            }
        }
        erklaert?.let { k -> BulletText(S.pvMetricExplain(k), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 4.dp)) }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (mehr) S.pvLessStats else S.pvMoreStats, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                modifier = Modifier.textClick(0.dp) { mehr = !mehr }.padding(vertical = 4.dp),
            )
        }
    }
}
