package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.BildExporte
import app.tryfolio.engine.BildVorschauLogik
import app.tryfolio.engine.ExportFarbe
import app.tryfolio.engine.ExportFormat
import app.tryfolio.engine.ExportHilfen
import app.tryfolio.engine.ExportSeite
import app.tryfolio.engine.FinderVorlagen
import app.tryfolio.engine.Leinwand
import app.tryfolio.engine.SeitenAusrichtung
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.plattform.horizontalScrollMaus
import kotlin.math.hypot

// Achsen fuer das Quadranten-Streudiagramm im Aktienfinder.
enum class QuadrantAchse {
    PUNKTE,
    KGV,
    UMSATZWACHSTUM,
    MARGE,
    ROE,
    DIVIDENDE,
    TREND_JAHR,
}

// Reine Rechenlogik fuer das Quadranten-Streudiagramm (Achsenwerte, Median, Grenzen, Treffersuche).
object AktienfinderQuadrant {

    data class Punkt(
        val ergebnis: Aktienfinder.Ergebnis,
        val x: Double,
        val y: Double,
    )

    data class Daten(
        val punkte: List<Punkt>,
        val minX: Double,
        val maxX: Double,
        val minY: Double,
        val maxY: Double,
        val medianX: Double,
        val medianY: Double,
        // Punkte ausserhalb der Achsen (Ausreisser): sie liegen am Rand und werden als hohler Kreis gezeichnet
        val ausreisser: Int = 0,
    ) {
        fun istAusreisser(p: Punkt): Boolean = p.x < minX || p.x > maxX || p.y < minY || p.y > maxY
    }

    // Achsenbereich: bei vielen Punkten und einzelnen Ausreissern der Bereich innerhalb von zwei Quartilsabstaenden um die
    // mittleren 50 Prozent, hoechstens aber so, dass je Seite nicht mehr als 10 Prozent der Punkte ausserhalb liegen.
    // Sonst der ganze Bereich. Die Mediane bleiben die ueber alle Punkte.
    private const val MIN_PUNKTE_FUER_KAPPUNG = 50
    private const val KAPPUNG_FAKTOR = 1.6

    private fun achsenBereich(werte: List<Double>): Pair<Double, Double> {
        val sortiert = werte.sorted()
        val voll = sortiert.first() to sortiert.last()
        if (sortiert.size < MIN_PUNKTE_FUER_KAPPUNG) return voll
        fun q(anteil: Double) = sortiert[(sortiert.size * anteil).toInt().coerceIn(0, sortiert.lastIndex)]
        val q1 = q(0.25)
        val q3 = q(0.75)
        val abstand = q3 - q1
        val lo = minOf(q1 - 2 * abstand, q(0.10)).coerceAtLeast(voll.first)
        val hi = maxOf(q3 + 2 * abstand, q(0.90)).coerceAtMost(voll.second)
        val ganz = voll.second - voll.first
        return if (hi - lo > 1e-6 && ganz > KAPPUNG_FAKTOR * (hi - lo)) lo to hi else voll
    }

    fun wert(e: Aktienfinder.Ergebnis, achse: QuadrantAchse): Double? {
        val d = e.daten
        val raw = when (achse) {
            QuadrantAchse.PUNKTE -> e.gesamt
            QuadrantAchse.KGV -> (d.kgv ?: d.kgvErwartet)?.takeIf { it > 0.0 && it <= 250.0 }
            QuadrantAchse.UMSATZWACHSTUM -> d.werte[FinderVorlagen.Feld.UMSATZ_QUARTAL]
                ?: d.werte[FinderVorlagen.Feld.GEWINN_JAHR]
            QuadrantAchse.MARGE -> d.marge ?: d.werte[FinderVorlagen.Feld.BRUTTOMARGE]
            QuadrantAchse.ROE -> d.eigenkapitalRendite ?: d.werte[FinderVorlagen.Feld.ROE]
            QuadrantAchse.DIVIDENDE -> d.dividende ?: d.werte[FinderVorlagen.Feld.DIVIDENDE]
            QuadrantAchse.TREND_JAHR -> d.jahr ?: d.werte[FinderVorlagen.Feld.JAHR]
        }
        return raw?.takeIf { it.isFinite() }
    }

    fun median(werte: List<Double>): Double {
        if (werte.isEmpty()) return 0.0
        val sortiert = werte.sorted()
        val m = sortiert.size / 2
        return if (sortiert.size % 2 == 1) sortiert[m] else (sortiert[m - 1] + sortiert[m]) / 2.0
    }

    fun aufbereiten(
        ergebnisse: List<Aktienfinder.Ergebnis>,
        achseX: QuadrantAchse,
        achseY: QuadrantAchse,
    ): Daten {
        val punkte = ergebnisse.mapNotNull { e ->
            val x = wert(e, achseX) ?: return@mapNotNull null
            val y = wert(e, achseY) ?: return@mapNotNull null
            Punkt(e, x, y)
        }
        if (punkte.isEmpty()) return Daten(emptyList(), 0.0, 1.0, 0.0, 1.0, 0.5, 0.5)
        val xs = punkte.map { it.x }
        val ys = punkte.map { it.y }
        val medX = median(xs)
        val medY = median(ys)
        val ohneMinus = xs.min() >= 0.0
        val ohneMinusY = ys.min() >= 0.0
        var (minX, maxX) = achsenBereich(xs)
        var (minY, maxY) = achsenBereich(ys)
        if (maxX - minX < 1e-6) {
            minX -= 1.0
            maxX += 1.0
        } else {
            val padX = (maxX - minX) * 0.06
            minX -= padX
            maxX += padX
        }
        if (maxY - minY < 1e-6) {
            minY -= 1.0
            maxY += 1.0
        } else {
            val padY = (maxY - minY) * 0.06
            minY -= padY
            maxY += padY
        }
        if (ohneMinus) minX = maxOf(minX, 0.0)
        if (ohneMinusY) minY = maxOf(minY, 0.0)
        val ausserhalb = punkte.count { it.x < minX || it.x > maxX || it.y < minY || it.y > maxY }
        return Daten(punkte, minX, maxX, minY, maxY, medX, medY, ausserhalb)
    }

    fun achseName(achse: QuadrantAchse, deutsch: Boolean = I18n.lang == Lang.DE): String = when (achse) {
        QuadrantAchse.PUNKTE -> if (deutsch) "Punktzahl" else "Score"
        QuadrantAchse.KGV -> if (deutsch) "KGV" else "P/E"
        QuadrantAchse.UMSATZWACHSTUM -> if (deutsch) "Umsatzwachstum" else "Revenue growth"
        QuadrantAchse.MARGE -> if (deutsch) "Marge" else "Margin"
        QuadrantAchse.ROE -> if (deutsch) "Eigenkapitalrendite" else "ROE"
        QuadrantAchse.DIVIDENDE -> if (deutsch) "Dividendenrendite" else "Dividend yield"
        QuadrantAchse.TREND_JAHR -> if (deutsch) "1-Jahr-Trend" else "1Y trend"
    }

    fun wertFormat(achse: QuadrantAchse, v: Double, deutsch: Boolean = I18n.lang == Lang.DE): String = when (achse) {
        QuadrantAchse.PUNKTE -> Fmt.num(v, 0) + if (deutsch) " Pkt." else " pts"
        QuadrantAchse.KGV -> Fmt.num(v, 1) + "x"
        QuadrantAchse.UMSATZWACHSTUM,
        QuadrantAchse.MARGE,
        QuadrantAchse.ROE,
        QuadrantAchse.DIVIDENDE,
        QuadrantAchse.TREND_JAHR -> Fmt.num(v, 1) + " %"
    }
}

internal fun quadrantAnsichtTitel(): String = if (I18n.lang == Lang.DE) "Quadrant" else "Quadrant"

// Zoom (Gesten, Mausrad mit Strg) wie bei der Heatmap ueber KartenZoom; die Achsen bleiben stehen, gezoomt wird nur die Lage der Punkte.
private const val QUADRANT_MAX_ZOOM = 8f
private val QPAD_LINKS = 44.dp
private val QPAD_RECHTS = 12.dp
private val QPAD_OBEN = 14.dp
private val QPAD_UNTEN = 28.dp

private fun quadrantStellen(spanne: Double): Int = if (spanne >= 10.0) 0 else if (spanne >= 1.0) 1 else 2

private fun quadrantStatistik(daten: AktienfinderQuadrant.Daten, achseX: QuadrantAchse, achseY: QuadrantAchse, deutsch: Boolean): String =
    if (deutsch) {
        "${daten.punkte.size} Aktien · Median X ${AktienfinderQuadrant.wertFormat(achseX, daten.medianX, true)} · Median Y ${AktienfinderQuadrant.wertFormat(achseY, daten.medianY, true)}"
    } else {
        "${daten.punkte.size} stocks · Median X ${AktienfinderQuadrant.wertFormat(achseX, daten.medianX, false)} · Median Y ${AktienfinderQuadrant.wertFormat(achseY, daten.medianY, false)}"
    }

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun FinderQuadrantAnsicht(
    state: AppState,
    ergebnisse: List<Aktienfinder.Ergebnis>,
    onOpen: (String) -> Unit,
) {
    val deutsch = I18n.lang == Lang.DE
    var achseX by remember { mutableStateOf(QuadrantAchse.KGV) }
    var achseY by remember { mutableStateOf(QuadrantAchse.PUNKTE) }
    var ausgewaehlt by remember(ergebnisse, achseX, achseY) { mutableStateOf<AktienfinderQuadrant.Punkt?>(null) }

    val daten = remember(ergebnisse, achseX, achseY) {
        AktienfinderQuadrant.aufbereiten(ergebnisse, achseX, achseY)
    }
    // Zoom und Ausschnitt gelten je Achsenpaar und Datenstand
    val zoom = remember(daten) { KartenZoom() }
    var gross by remember { mutableStateOf(false) }
    var bildOffen by remember { mutableStateOf(false) }

    val achsen = QuadrantAchse.entries
    val achsenNamen = remember(deutsch) { achsen.map { AktienfinderQuadrant.achseName(it, deutsch) } }
    val wahlRoll = rememberScrollState()

    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        // Achsenwahl fuer X und Y
        Row(
            Modifier.fillMaxWidth().randVerlauf(wahlRoll).horizontalScrollMaus(wahlRoll).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MenuePille(
                "X: " + AktienfinderQuadrant.achseName(achseX, deutsch),
                true,
                achsenNamen,
                achsen.indexOf(achseX),
            ) { achseX = achsen[it] }
            MenuePille(
                "Y: " + AktienfinderQuadrant.achseName(achseY, deutsch),
                true,
                achsenNamen,
                achsen.indexOf(achseY),
            ) { achseY = achsen[it] }
        }

        if (daten.punkte.isEmpty()) {
            EmptyHint(
                if (deutsch) "Keine Aktien mit Werten für beide gewählten Achsen vorhanden."
                else "No stocks with data for both selected axes.",
            )
            return
        }

        val grau = MaterialTheme.colorScheme.onSurfaceVariant
        val signal = LocalSignal.current
        val flaeche = MaterialTheme.colorScheme.surfaceContainer

        // Kopfzeile wie bei den Heatmaps: Kennzahlen links, rechts Bild-Export und Vollbild
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = quadrantStatistik(daten, achseX, achseY, deutsch),
                style = MaterialTheme.typography.labelSmall,
                color = grau,
                modifier = Modifier.weight(1f),
            )
            BildExportKnopf(if (deutsch) "Quadrant als Bild" else "Quadrant as image") { bildOffen = true }
            IconButton(onClick = { gross = true }) {
                Icon(Icons.Filled.OpenInFull, if (deutsch) "Vollbild" else "Fullscreen", tint = grau, modifier = Modifier.size(20.dp))
            }
        }

        QuadrantDiagramm(
            daten, ausgewaehlt, { ausgewaehlt = it }, zoom,
            Modifier.padding(horizontal = 20.dp).padding(top = 6.dp).fillMaxWidth().height(314.dp),
        )

        // Kompakte Legende
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            QuadrantLegendePunkt(signal.forChange(1.0), if (deutsch) "Günstig" else "Undervalued")
            QuadrantLegendePunkt(signal.link, if (deutsch) "Fair" else "Fair")
            QuadrantLegendePunkt(signal.forChange(-1.0), if (deutsch) "Teuer" else "Expensive")
            if (daten.ausreisser > 0) QuadrantLegendeRing(grau, if (deutsch) "${daten.ausreisser} Ausreißer am Rand" else "${daten.ausreisser} outliers at the edge")
        }

        // Info-Leiste fuer den angetippten Punkt mit direktem Oeffnen
        QuadrantInfo(ausgewaehlt, achseX, achseY, deutsch, flaeche, onOpen)

        if (bildOffen) BildExportDialog(
            schluessel = null, onZu = { bildOffen = false }, onFehler = { state.showToast(S.exportFailed) },
            erzeugen = { quadrantSeite(daten, achseX, achseY, ausgewaehlt?.ergebnis?.symbol, deutsch) },
        )
        if (gross) QuadrantVollbild(
            daten, achseX, achseY, ausgewaehlt, { ausgewaehlt = it }, { bildOffen = true },
            { gross = false; onOpen(it) }, { gross = false },
        )
    }
}

// Vollbild: dasselbe Diagramm auf dem ganzen Bildschirm, mit eigenem Zoom; Export und Oeffnen der Aktie wie im Blatt
@Composable
private fun QuadrantVollbild(
    daten: AktienfinderQuadrant.Daten,
    achseX: QuadrantAchse,
    achseY: QuadrantAchse,
    ausgewaehlt: AktienfinderQuadrant.Punkt?,
    onWahl: (AktienfinderQuadrant.Punkt?) -> Unit,
    onExport: () -> Unit,
    onOpen: (String) -> Unit,
    onZu: () -> Unit,
) {
    val deutsch = I18n.lang == Lang.DE
    val z = remember(daten) { KartenZoom() }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Dialog(onDismissRequest = onZu, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onZu) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text(quadrantAnsichtTitel(), style = MaterialTheme.typography.titleLarge)
                        Text(quadrantStatistik(daten, achseX, achseY, deutsch), style = MaterialTheme.typography.labelSmall, color = grau)
                    }
                    BildExportKnopf(if (deutsch) "Quadrant als Bild" else "Quadrant as image", onClick = onExport)
                }
                QuadrantDiagramm(daten, ausgewaehlt, onWahl, z, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp))
                QuadrantInfo(ausgewaehlt, achseX, achseY, deutsch, MaterialTheme.colorScheme.surfaceContainer, onOpen)
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun QuadrantInfo(
    treffer: AktienfinderQuadrant.Punkt?,
    achseX: QuadrantAchse,
    achseY: QuadrantAchse,
    deutsch: Boolean,
    flaeche: Color,
    onOpen: (String) -> Unit,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    if (treffer != null) {
        Row(
            Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.card))
                .background(flaeche)
                .clickable { onOpen(treffer.ergebnis.symbol) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${treffer.ergebnis.daten.name} (${treffer.ergebnis.symbol})",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "${AktienfinderQuadrant.achseName(achseX, deutsch)}: ${AktienfinderQuadrant.wertFormat(achseX, treffer.x, deutsch)} · " +
                        "${AktienfinderQuadrant.achseName(achseY, deutsch)}: ${AktienfinderQuadrant.wertFormat(achseY, treffer.y, deutsch)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = grau,
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                if (deutsch) "Öffnen" else "Open",
                style = MaterialTheme.typography.labelLarge,
                color = signal.link,
            )
        }
    } else {
        Text(
            if (deutsch) "Punkt im Diagramm antippen, um Details zu sehen und die Aktie zu öffnen."
            else "Tap a dot in the chart to view details and open the stock.",
            style = MaterialTheme.typography.bodySmall,
            color = grau,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }
}

// Das Streudiagramm. Bildschirmlage eines Punkts in der Zeichenflaeche = Anteil mal Groesse mal Zoom plus Versatz (KartenZoom);
// die Achsenbeschriftung zeigt den sichtbaren Ausschnitt. Eine unsichtbare Flaeche ueber der Zeichenflaeche nimmt die Gesten:
// ein Finger bei Zoom 1 bleibt beim Pager (Markt-Wischen), zwei Finger oder ein Zoom darueber gehoeren dem Diagramm und sperren das Wischen.
@Composable
private fun QuadrantDiagramm(
    daten: AktienfinderQuadrant.Daten,
    ausgewaehlt: AktienfinderQuadrant.Punkt?,
    onWahl: (AktienfinderQuadrant.Punkt?) -> Unit,
    z: KartenZoom,
    modifier: Modifier,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    val flaeche = MaterialTheme.colorScheme.surfaceContainer
    val rahmen = MaterialTheme.colorScheme.outlineVariant
    val vordergrund = MaterialTheme.colorScheme.onSurface
    val textMessung = rememberTextMeasurer()
    val labelStil = TextStyle(color = grau, fontSize = 10.sp)
    val punktStil = TextStyle(color = vordergrund, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    val wahl by rememberUpdatedState(onWahl)

    Box(
        modifier
            .clip(RoundedCornerShape(Radius.card))
            .background(flaeche)
            .padding(12.dp),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val padLinks = QPAD_LINKS.toPx()
            val padRechts = QPAD_RECHTS.toPx()
            val padOben = QPAD_OBEN.toPx()
            val padUnten = QPAD_UNTEN.toPx()
            val breite = (size.width - padLinks - padRechts).coerceAtLeast(1f)
            val hoehe = (size.height - padOben - padUnten).coerceAtLeast(1f)
            val zk = z.zoom
            val vx = z.versatz.x
            val vy = z.versatz.y

            fun fx(v: Double): Float = ((v - daten.minX) / (daten.maxX - daten.minX)).toFloat().coerceIn(0f, 1f)
            fun fy(v: Double): Float = ((v - daten.minY) / (daten.maxY - daten.minY)).toFloat().coerceIn(0f, 1f)
            fun sx(v: Double): Float = padLinks + fx(v) * breite * zk + vx
            fun sy(v: Double): Float = padOben + (1f - fy(v)) * hoehe * zk + vy

            // Rahmen der Zeichenflaeche
            drawLine(rahmen, Offset(padLinks, padOben), Offset(padLinks, padOben + hoehe), strokeWidth = 1.dp.toPx())
            drawLine(rahmen, Offset(padLinks, padOben + hoehe), Offset(padLinks + breite, padOben + hoehe), strokeWidth = 1.dp.toPx())

            val medX = sx(daten.medianX)
            val medY = sy(daten.medianY)

            // Achsenbeschriftungen (Min / Median / Max) des sichtbaren Ausschnitts
            val xSpanne = daten.maxX - daten.minX
            val ySpanne = daten.maxY - daten.minY
            val xLo = daten.minX + (-vx / (breite * zk)) * xSpanne
            val xHi = xLo + xSpanne / zk
            val yHi = daten.maxY - (-vy / (hoehe * zk)) * ySpanne
            val yLo = yHi - ySpanne / zk
            val xSt = quadrantStellen(xSpanne / zk)
            val ySt = quadrantStellen(ySpanne / zk)

            val yMaxTxt = textMessung.measure(Fmt.num(yHi, ySt), labelStil)
            val yMinTxt = textMessung.measure(Fmt.num(yLo, ySt), labelStil)
            drawText(yMaxTxt, topLeft = Offset((padLinks - yMaxTxt.size.width - 6.dp.toPx()).coerceAtLeast(0f), padOben))
            drawText(yMinTxt, topLeft = Offset((padLinks - yMinTxt.size.width - 6.dp.toPx()).coerceAtLeast(0f), (padOben + hoehe - yMinTxt.size.height).coerceAtLeast(padOben)))
            if (medY >= padOben && medY <= padOben + hoehe) {
                val yMedTxt = textMessung.measure(Fmt.num(daten.medianY, ySt), labelStil)
                drawText(yMedTxt, topLeft = Offset((padLinks - yMedTxt.size.width - 6.dp.toPx()).coerceAtLeast(0f), (medY - yMedTxt.size.height / 2f).coerceIn(padOben, padOben + hoehe - yMedTxt.size.height)))
            }

            val xMinTxt = textMessung.measure(Fmt.num(xLo, xSt), labelStil)
            val xMaxTxt = textMessung.measure(Fmt.num(xHi, xSt), labelStil)
            val yFuss = padOben + hoehe + 6.dp.toPx()
            drawText(xMinTxt, topLeft = Offset(padLinks, yFuss))
            drawText(xMaxTxt, topLeft = Offset((padLinks + breite - xMaxTxt.size.width).coerceAtLeast(padLinks), yFuss))
            if (medX >= padLinks && medX <= padLinks + breite) {
                val xMedTxt = textMessung.measure(Fmt.num(daten.medianX, xSt), labelStil)
                drawText(xMedTxt, topLeft = Offset((medX - xMedTxt.size.width / 2f).coerceIn(padLinks, padLinks + breite - xMedTxt.size.width), yFuss))
            }

            // Median-Linien und Punkte nur in der Zeichenflaeche
            clipRect(padLinks, padOben, padLinks + breite, padOben + hoehe) {
                val strich = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                drawLine(grau.copy(alpha = 0.55f), Offset(medX, padOben), Offset(medX, padOben + hoehe), strokeWidth = 1.dp.toPx(), pathEffect = strich)
                drawLine(grau.copy(alpha = 0.55f), Offset(padLinks, medY), Offset(padLinks + breite, medY), strokeWidth = 1.dp.toPx(), pathEffect = strich)

                val radius = 4.5.dp.toPx()
                val aktivSymbol = ausgewaehlt?.ergebnis?.symbol
                for (p in daten.punkte) {
                    val cx = sx(p.x)
                    val cy = sy(p.y)
                    if (cx < padLinks - radius * 3 || cx > padLinks + breite + radius * 3 || cy < padOben - radius * 3 || cy > padOben + hoehe + radius * 3) continue
                    val farbe = when (p.ergebnis.einordnung) {
                        Aktienfinder.Einordnung.GUENSTIG -> signal.forChange(1.0)
                        Aktienfinder.Einordnung.TEUER -> signal.forChange(-1.0)
                        Aktienfinder.Einordnung.FAIR -> signal.link
                        Aktienfinder.Einordnung.UNKLAR -> grau
                    }
                    val aktiv = p.ergebnis.symbol == aktivSymbol
                    if (daten.istAusreisser(p)) {
                        drawCircle(
                            color = farbe,
                            radius = if (aktiv) radius * 1.55f else radius,
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                    } else drawCircle(
                        color = if (aktiv) farbe else farbe.copy(alpha = 0.78f),
                        radius = if (aktiv) radius * 1.55f else radius,
                        center = Offset(cx, cy),
                    )
                    if (aktiv) {
                        drawCircle(
                            color = vordergrund,
                            radius = radius * 2.1f,
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                        val kuerzel = textMessung.measure(p.ergebnis.symbol, punktStil)
                        val tx = (cx + 8.dp.toPx()).let {
                            if (it + kuerzel.size.width > padLinks + breite) (cx - 8.dp.toPx() - kuerzel.size.width).coerceAtLeast(padLinks)
                            else it
                        }
                        val ty = (cy - kuerzel.size.height / 2f).coerceIn(padOben, padOben + hoehe - kuerzel.size.height)
                        drawText(kuerzel, topLeft = Offset(tx, ty))
                    }
                }
            }
        }

        // Gestenflaeche genau ueber der Zeichenflaeche: Zoom und Verschieben (kartenZoom), Doppeltipp zurueck, Tipp waehlt den naechsten Punkt
        Box(
            Modifier
                .fillMaxSize()
                .padding(start = QPAD_LINKS, end = QPAD_RECHTS, top = QPAD_OBEN, bottom = QPAD_UNTEN)
                .wischSperre { z.vergroessert }
                .kartenZoom(z, QUADRANT_MAX_ZOOM)
                .pointerInput(daten, z) {
                    detectTapGestures(
                        onDoubleTap = { z.zurueck() },
                        onTap = { tap ->
                            val breite = size.width.toFloat().coerceAtLeast(1f)
                            val hoehe = size.height.toFloat().coerceAtLeast(1f)
                            val maxAbstand = 30.dp.toPx()
                            var bester: AktienfinderQuadrant.Punkt? = null
                            var besterAbstand = maxAbstand
                            for (p in daten.punkte) {
                                val fxp = ((p.x - daten.minX) / (daten.maxX - daten.minX)).toFloat().coerceIn(0f, 1f)
                                val fyp = ((p.y - daten.minY) / (daten.maxY - daten.minY)).toFloat().coerceIn(0f, 1f)
                                val px = fxp * breite * z.zoom + z.versatz.x
                                val py = (1f - fyp) * hoehe * z.zoom + z.versatz.y
                                val d = hypot(tap.x - px, tap.y - py)
                                if (d < besterAbstand) {
                                    besterAbstand = d
                                    bester = p
                                }
                            }
                            wahl(bester)
                        },
                    )
                },
        )
    }
}

// Das Diagramm als Bild (PNG ueber den gemeinsamen Bildexport): ganze Ansicht ohne Zoom, ausgewaehlter Punkt mit Kuerzel
internal fun quadrantSeite(
    daten: AktienfinderQuadrant.Daten,
    achseX: QuadrantAchse,
    achseY: QuadrantAchse,
    aktivSymbol: String?,
    de: Boolean,
): Pair<ExportSeite, String> {
    val breite = BildExporte.BREITE
    val rand = 28f
    val fussHoehe = 40f
    val l = Leinwand()
    val nameX = AktienfinderQuadrant.achseName(achseX, de)
    val nameY = AktienfinderQuadrant.achseName(achseY, de)

    var y = 22f
    y += l.absatz(rand, y, breite - 2 * rand, (if (de) "Quadrant · " else "Quadrant · ") + nameX + (if (de) " gegen " else " vs. ") + nameY, 17f, ExportFarbe.TEXT, true) + 2f
    l.text(rand, y, quadrantStatistik(daten, achseX, achseY, de), 8.5f, ExportFarbe.GRAU)
    y += 18f
    l.text(rand, y, "Y: $nameY", 8f, ExportFarbe.GRAU)
    y += 14f

    val plotL = rand + 30f
    val plotR = breite - rand
    val plotT = y
    val plotH = 330f
    val plotB = plotT + plotH
    val plotB2 = plotR - plotL
    fun sx(v: Double) = plotL + ((v - daten.minX) / (daten.maxX - daten.minX)).toFloat().coerceIn(0f, 1f) * plotB2
    fun sy(v: Double) = plotT + (1f - ((v - daten.minY) / (daten.maxY - daten.minY)).toFloat().coerceIn(0f, 1f)) * plotH

    l.linie(plotL, plotT, plotL, plotB, ExportFarbe.GRAU, 0.7f)
    l.linie(plotL, plotB, plotR, plotB, ExportFarbe.GRAU, 0.7f)
    val medX = sx(daten.medianX)
    val medY = sy(daten.medianY)
    l.linie(medX, plotT, medX, plotB, ExportFarbe.GRAU, 0.6f, true)
    l.linie(plotL, medY, plotR, medY, ExportFarbe.GRAU, 0.6f, true)

    val ySt = quadrantStellen(daten.maxY - daten.minY)
    val xSt = quadrantStellen(daten.maxX - daten.minX)
    l.text(plotL - 4f, plotT, ExportFormat.zahl(daten.maxY, ySt, de), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
    l.text(plotL - 4f, medY - 3.5f, ExportFormat.zahl(daten.medianY, ySt, de), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
    l.text(plotL - 4f, plotB - 8f, ExportFormat.zahl(daten.minY, ySt, de), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
    l.text(plotL, plotB + 4f, ExportFormat.zahl(daten.minX, xSt, de), 7f, ExportFarbe.GRAU)
    l.text(medX, plotB + 4f, ExportFormat.zahl(daten.medianX, xSt, de), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
    l.text(plotR, plotB + 4f, ExportFormat.zahl(daten.maxX, xSt, de), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
    l.text(plotL + plotB2 / 2f, plotB + 16f, "X: $nameX", 8f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)

    for (p in daten.punkte) {
        val farbe = when (p.ergebnis.einordnung) {
            Aktienfinder.Einordnung.GUENSTIG -> ExportFarbe.GRUEN
            Aktienfinder.Einordnung.TEUER -> ExportFarbe.ROT
            Aktienfinder.Einordnung.FAIR -> ExportFarbe.BLAU
            Aktienfinder.Einordnung.UNKLAR -> ExportFarbe.GRAU
        }
        if (daten.istAusreisser(p)) l.kreis(sx(p.x), sy(p.y), 3f, null, farbe) else l.kreis(sx(p.x), sy(p.y), 3f, farbe)
    }
    daten.punkte.firstOrNull { it.ergebnis.symbol == aktivSymbol }?.let { p ->
        l.kreis(sx(p.x), sy(p.y), 6f, null, ExportFarbe.TEXT)
        val rechts = sx(p.x) + 9f + 40f > plotR
        l.text(if (rechts) sx(p.x) - 9f else sx(p.x) + 9f, sy(p.y) - 4.5f, p.ergebnis.symbol, 8f, ExportFarbe.TEXT, true, if (rechts) SeitenAusrichtung.RECHTS else SeitenAusrichtung.LINKS)
    }

    // Legende in einer Zeile unter der Achsenbeschriftung
    var lx = rand
    val ly = plotB + 34f
    fun legende(farbe: Int, text: String, ring: Boolean = false) {
        if (ring) l.kreis(lx + 3f, ly + 4f, 3f, null, farbe) else l.kreis(lx + 3f, ly + 4f, 3f, farbe)
        lx += 10f + l.text(lx + 10f, ly, text, 7.5f, ExportFarbe.GRAU) + 12f
    }
    legende(ExportFarbe.GRUEN, if (de) "Günstig" else "Undervalued")
    legende(ExportFarbe.BLAU, "Fair")
    legende(ExportFarbe.ROT, if (de) "Teuer" else "Expensive")
    if (daten.ausreisser > 0) legende(ExportFarbe.GRAU, if (de) "${daten.ausreisser} Ausreißer am Rand" else "${daten.ausreisser} outliers at the edge", true)

    val hoehe = ly + 22f + fussHoehe
    val seite = Leinwand()
    seite.rechteck(0f, 0f, breite, hoehe, ExportFarbe.HINTERGRUND)
    seite.befehle += l.befehle
    val oben = hoehe - fussHoehe
    seite.linie(rand, oben, breite - rand, oben, ExportFarbe.LINIE, 0.7f)
    val stand = Fmt.dateTime(System.currentTimeMillis()) + " (" + ExportHilfen.zone(java.time.ZonedDateTime.now().offset.totalSeconds) + ")"
    BildExporte.fuss(BildExporte.Art.CHART, false, stand, de).forEachIndexed { i, z ->
        seite.text(rand, oben + 7f + i * 11f, z, if (i == 0) 7f else 6.8f, ExportFarbe.GRAU)
    }
    val datei = BildVorschauLogik.dateiname(
        "tryfolio-quadrant-" + achseX.name.lowercase() + "-" + achseY.name.lowercase() + "-" + java.time.LocalDate.now().toString(), "png",
    )
    return ExportSeite(breite, hoehe, seite.befehle) to datei
}

@Composable
private fun QuadrantLegendeRing(farbe: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).border(1.5.dp, farbe, CircleShape))
        Spacer(Modifier.width(5.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun QuadrantLegendePunkt(farbe: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(farbe))
        Spacer(Modifier.width(5.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
