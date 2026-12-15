package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

// Eine Linie des Vergleichs: Name fuer die Legende, Punkte (Zeit in ms, Wert), Farbe.
data class Linie(val name: String, val punkte: List<Pair<Long, Double>>, val farbe: Color)

// Marke auf der ersten Linie: Kauf (Dreieck nach oben) oder Verkauf (nach unten), mit Text fuer das Fadenkreuz.
data class Marke(val t: Long, val text: String, val kauf: Boolean, val teil: Boolean = false)

// Farben fuer weitere Linien, gut unterscheidbar auf dunklem und hellem Grund (gemeinsame Kategorienpalette).
val VERGLEICHS_FARBEN = Kategorie.farben

// Linienvergleich fuer Portfolioverlaeufe und Wahrscheinlichkeiten: mehrere Linien mit Legende,
// Kauf- und Verkaufsmarken auf der ersten Linie, Fadenkreuz beim Ziehen (Finger und Maus) mit den Werten aller
// Linien und den Marken des Tages. format beschriftet Werte (etwa „+12,3 %“ oder „63 %“); yMin/yMax fest
// vorgeben, sonst aus den Daten.
@Composable
fun VergleichsChart(
    linien: List<Linie>,
    format: (Double) -> String,
    modifier: Modifier = Modifier,
    hoehe: Dp = 200.dp,
    yMin: Double? = null,
    yMax: Double? = null,
    marken: List<Marke> = emptyList(),
    zeit: (Long) -> String = { Fmt.date(it) },
    nullLinie: Double? = null,
    // Handelszeit-Achse: Punkte an Wochenenden fallen weg, und jeder Zeitpunkt der Linien bekommt gleich viel
    // Platz. So stehen Naechte und Wochenenden nicht als flache Strecken im Bild.
    handelszeit: Boolean = false,
    // Erklaerung zum Zeitpunkt unter dem Fadenkreuz; ersetzt beim Ziehen die Texte der Marken in der Naehe.
    erklaerung: (@Composable (Long) -> Unit)? = null,
    // Beschriftung der Werte in der Legende, wenn sie von den Gitterwerten abweichen soll (etwa mit Cent).
    wertText: ((Double) -> String)? = null,
    // Zusatz hinter dem Wert einer Linie am Fadenkreuz (etwa die Veraenderung seit Beginn) mit Farbe.
    zusatz: ((Linie, Long, Double) -> Pair<String, Color?>?)? = null,
    // false: keine feste Datumszeile ueber dem Chart; das Datum steht nur beim Beruehren am Fadenkreuz
    datumKopf: Boolean = true,
    // false: keine Legende mit Namen und Werten unter dem Chart (die Namen stehen schon daneben)
    legende: Boolean = true,
) {
    // halteAb: je Linie (Index in sichtbar) der Zeitpunkt, ab dem sie nur noch den letzten Wert haelt (Boerse zu); [Runde 14z, 1752]
    val (sichtbar, halteAb) = remember(linien, handelszeit) {
        val l = linien.filter { it.punkte.size >= 2 }
        val halte = HashMap<Int, Long>()
        val liste = if (!handelszeit) l else {
            val ohne = l.map { x -> x.copy(punkte = x.punkte.filter { !wochenende(it.first) }) }.filter { it.punkte.size >= 2 }
            // Eine Boerse, die frueher schliesst (Europa gegen USA am selben Tag), haelt ihren letzten Wert bis zum Ende
            // der anderen Linien: die Linie reicht bis zum rechten Rand, statt bei 60 % der Breite zu enden
            val ende = ohne.maxOfOrNull { it.punkte.last().first } ?: 0L
            // Nur in der Tagesansicht ist die Uhrzeit des letzten Kurses eine Auskunft
            val tagesansicht = ohne.isNotEmpty() && ende - ohne.minOf { it.punkte.first().first } < 3 * 86_400_000L
            ohne.mapIndexed { i, x ->
                val letzter = x.punkte.last()
                if (letzter.first < ende && ende - letzter.first < 4 * 86_400_000L) {
                    if (tagesansicht && ende - letzter.first >= app.tryfolio.engine.Runde14z.HALTE_MIN_MS) halte[i] = letzter.first
                    x.copy(punkte = x.punkte + (ende to letzter.second))
                } else x
            }
        }
        liste to halte
    }
    if (sichtbar.isEmpty()) return
    val t0 = sichtbar.minOf { it.punkte.first().first }
    val t1 = sichtbar.maxOf { it.punkte.last().first }.coerceAtLeast(t0 + 1)
    // Achse: Anteil 0..1 je Zeitpunkt und umgekehrt; bei der Handelszeit-Achse nach der Reihenfolge aller Zeitpunkte
    val stempel = remember(sichtbar, handelszeit) { if (handelszeit) sichtbar.flatMap { l -> l.punkte.map { it.first } }.distinct().sorted().toLongArray() else null }
    fun anteil(t: Long): Double {
        val s = stempel
        if (s == null || s.size < 2) return (t - t0).toDouble() / (t1 - t0)
        val i = java.util.Arrays.binarySearch(s, t).let { if (it >= 0) it else (-it - 2).coerceAtLeast(0) }
        return i.toDouble() / (s.size - 1)
    }
    fun zeitpunkt(f: Float): Long {
        val s = stempel
        if (s == null || s.size < 2) return t0 + (f.coerceIn(0f, 1f) * (t1 - t0)).toLong()
        return s[Math.round(f.coerceIn(0f, 1f) * (s.size - 1))]
    }
    // Eine Marke kurz vor dem ersten Punkt (Kauf vor dem ersten Kurs der Reihe) steht auf dem ersten Punkt
    fun markeT(m: Marke): Long? = app.tryfolio.engine.Runde9bLogik.markeZeit(m.t, t0, t1)
    val alle = sichtbar.flatMap { l -> l.punkte.map { it.second } }
    var lo = yMin ?: alle.min()
    var hi = yMax ?: alle.max()
    if (nullLinie != null && yMin == null) { lo = minOf(lo, nullLinie); hi = maxOf(hi, nullLinie) }
    if (hi - lo < 1e-9) { hi += 1.0; lo -= 1.0 }
    // Prozentverlauf (Null bei 100): Schwankung unter 0,6 Punkten nicht auf die Achse ziehen, sonst stehen drei Marken mit demselben Wert
    else if (nullLinie != null && yMin == null && yMax == null && hi - lo < 0.6) { val m = (hi + lo) / 2; hi = m + 0.3; lo = m - 0.3 }
    val rand = (hi - lo) * 0.06
    if (yMin == null) lo -= rand
    if (yMax == null) hi += rand

    var fadenX by remember { mutableStateOf<Float?>(null) }
    val textMesser = rememberTextMeasurer()
    val achse = MaterialTheme.colorScheme.onSurfaceVariant
    val gitter = MaterialTheme.colorScheme.surfaceContainerHigh
    val grund = flaeche()
    val auf = LocalSignal.current.up
    val ab = LocalSignal.current.down
    val achsenStil = TextStyle(fontSize = 10.sp, color = achse)

    // Eigene Spalte fuer die Gitterwerte: die Linien enden davor, damit kein Wert Linie oder Marken ueberdeckt (0.68)
    val spaltePx = (0..2).maxOf { k ->
        textMesser.measure(format(lo + (hi - lo) * (0.1 + 0.4 * k)), achsenStil).size.width
    } + with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.toPx() }

    Column(modifier.fillMaxWidth()) {
        // Werte am Fadenkreuz oder die letzten Werte
        val breiteRef = remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
        val tAuswahl: Long? = fadenX?.let { x -> zeitpunkt(x / breiteRef.value) }
        if (datumKopf) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                tAuswahl?.let { zeit(it) } ?: zeit(t1),
                style = MaterialTheme.typography.bodySmall, color = achse,
            )
        }
        Box(Modifier.fillMaxWidth().height(hoehe).padding(horizontal = 20.dp, vertical = 6.dp)) {
            Canvas(
                Modifier.fillMaxWidth().height(hoehe)
                    .pointerInput(t0, t1, spaltePx, marken) {
                        awaitEachGesture {
                            val start = awaitFirstDown(requireUnconsumed = false)
                            breiteRef.value = minOf(size.width * (1f - RECHTER_RAND), size.width - spaltePx)
                            fadenX = start.position.x
                            var horizontal: Boolean? = null
                            var bewegt = false
                            while (true) {
                                val ev = awaitPointerEvent()
                                val c = ev.changes.firstOrNull { it.id == start.id } ?: break
                                if (!c.pressed) break
                                val d = c.position - start.position
                                if (horizontal == null && (abs(d.x) > 8f || abs(d.y) > 8f)) horizontal = abs(d.x) >= abs(d.y)
                                if (horizontal == false) break
                                if (horizontal == true) { c.consume(); bewegt = true }
                                fadenX = c.position.x
                            }
                            // Ein Tipp auf eine Marke laesst das Fadenkreuz dort stehen: der Text zur Stelle bleibt sichtbar
                            val nahe = if (bewegt || horizontal == false) null else marken.mapNotNull { m ->
                                markeT(m)?.let { mt -> (anteil(mt) * breiteRef.value).toFloat() }
                            }.minByOrNull { abs(it - start.position.x) }?.takeIf { abs(it - start.position.x) <= 28.dp.toPx() }
                            fadenX = nahe
                        }
                    },
            ) {
                val w = size.width
                val h = size.height - 16.dp.toPx()
                // Die Linien enden vor der Spalte der Gitterwerte am rechten Rand
                val wLinie = minOf(w * (1f - RECHTER_RAND), w - spaltePx)
                breiteRef.value = wLinie
                fun x(t: Long) = (anteil(t) * wLinie).toFloat()
                fun y(v: Double) = (h - (v - lo) / (hi - lo) * h).toFloat()
                // Gitter mit drei Werten
                for (k in 0..2) {
                    val v = lo + (hi - lo) * (0.1 + 0.4 * k)
                    val yy = y(v)
                    drawLine(gitter, Offset(0f, yy), Offset(w, yy), strokeWidth = 1f)
                    val txt = textMesser.measure(format(v), achsenStil)
                    drawText(txt, topLeft = Offset(w - txt.size.width, yy - txt.size.height - 2f))
                }
                nullLinie?.let { n ->
                    if (n in lo..hi) drawLine(achse.copy(alpha = 0.5f), Offset(0f, y(n)), Offset(w, y(n)), strokeWidth = 1.dp.toPx())
                }
                // Zeitachse: Anfang, Mitte, Ende
                // Gleiche Beschriftungen stehen nur einmal; reicht der Zeitraum nicht ueber einen Tag, steht die Uhrzeit
                val tagGleich = zeit(t0) == zeit(t1)
                val marken3 = listOf(t0, zeitpunkt(0.5f), t1)
                val texte = marken3.map { t -> if (tagGleich && t1 - t0 < 2 * 86_400_000L) Fmt.time(t) else zeit(t) }
                val gezeichnet = HashSet<String>()
                marken3.forEachIndexed { i, t ->
                    if (!gezeichnet.add(texte[i])) return@forEachIndexed
                    val txt = textMesser.measure(texte[i], achsenStil)
                    val xx = when (i) { 0 -> 0f; 1 -> x(t) - txt.size.width / 2f; else -> w - txt.size.width }
                    drawText(txt, topLeft = Offset(xx, h + 3.dp.toPx()))
                }
                // Linien, die erste zuletzt (oben)
                sichtbar.reversed().forEachIndexed { idx, l ->
                    val p = Path()
                    l.punkte.forEachIndexed { i, (t, v) -> if (i == 0) p.moveTo(x(t), y(v)) else p.lineTo(x(t), y(v)) }
                    val erste = idx == sichtbar.size - 1
                    val breite = (if (erste) 2.5 else 1.8).dp.toPx()
                    val halt = halteAb[sichtbar.size - 1 - idx]
                    if (halt == null) drawPath(p, l.farbe, style = Stroke(width = breite))
                    else {
                        // Ab dem letzten Kurs der geschlossenen Boerse gestrichelt
                        val vorn = Path()
                        val hinten = Path()
                        var gehalten = false
                        l.punkte.forEachIndexed { i, (t, v) ->
                            if (i == 0) vorn.moveTo(x(t), y(v)) else if (t <= halt) vorn.lineTo(x(t), y(v))
                            else {
                                if (!gehalten) { gehalten = true; val b = l.punkte[i - 1]; hinten.moveTo(x(b.first), y(b.second)) }
                                hinten.lineTo(x(t), y(v))
                            }
                        }
                        drawPath(vorn, l.farbe, style = Stroke(width = breite))
                        drawPath(hinten, l.farbe, style = Stroke(width = breite, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
                    }
                }
                val erste = sichtbar.first()
                marken.forEach { m ->
                    val mt = markeT(m) ?: return@forEach
                    val v = wertAm(erste.punkte, mt) ?: return@forEach
                    val xx = x(mt)
                    val yy = y(v)
                    val s = 5.dp.toPx()
                    val dreieck = Path().apply {
                        if (m.kauf) { moveTo(xx, yy - s * 2.2f); lineTo(xx - s, yy - s * 0.6f); lineTo(xx + s, yy - s * 0.6f) }
                        else { moveTo(xx, yy + s * 2.2f); lineTo(xx - s, yy + s * 0.6f); lineTo(xx + s, yy + s * 0.6f) }
                        close()
                    }
                    drawPath(dreieck, if (m.kauf) auf else ab)
                }
                fadenX?.let { fx ->
                    val xx = fx.coerceIn(0f, wLinie)
                    // Perle wie im Kurschart: gedaempfte Linie, je Kurve ein Punkt mit Rand in der Farbe des Grunds
                    drawLine(achse.copy(alpha = 0.4f), Offset(xx, 0f), Offset(xx, h), strokeWidth = 1.dp.toPx())
                    val t = zeitpunkt(xx / wLinie)
                    if (!datumKopf) {
                        // Datum oben am Fadenkreuz, auf dem Grund des Charts, an den Rand geschoben
                        val dt = textMesser.measure(zeit(t), achsenStil)
                        val dx = (xx - dt.size.width / 2f).coerceIn(0f, w - dt.size.width)
                        drawRect(grund, Offset(dx - 3.dp.toPx(), 0f), Size(dt.size.width + 6.dp.toPx(), dt.size.height + 2.dp.toPx()))
                        drawText(dt, topLeft = Offset(dx, 1.dp.toPx()))
                    }
                    sichtbar.reversed().forEach { l ->
                        wertAm(l.punkte, t)?.let { v ->
                            drawCircle(grund, 7.dp.toPx(), Offset(xx, y(v)))
                            drawCircle(l.farbe, 4.5.dp.toPx(), Offset(xx, y(v)))
                        }
                    }
                }
            }
        }
        // Legende mit den Werten am Fadenkreuz bzw. am Ende
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (legende) sichtbar.forEach { l ->
                // Ohne Auswahl gilt der letzte Wert der ganzen Linie, auch wenn er auf ein Wochenende fiele und im Bild fehlt:
                // so steht in Legende und Kennzahlentabelle (Gesamt) dieselbe Zahl
                val v = if (tAuswahl != null) wertAm(l.punkte, tAuswahl)
                    else (linien.firstOrNull { it.name == l.name && it.farbe == l.farbe }?.punkte?.lastOrNull()?.second ?: l.punkte.last().second)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(l.farbe))
                    Spacer(Modifier.width(8.dp))
                    NamenText(l.name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Text(v?.let(wertText ?: format) ?: "–", style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
                    if (tAuswahl != null && v != null && zusatz != null) zusatz(l, tAuswahl, v)?.let { (text, farbe) ->
                        Spacer(Modifier.width(10.dp))
                        Text(text, style = MaterialTheme.typography.bodySmall, color = farbe ?: Color.Unspecified, maxLines = 1, softWrap = false)
                    }
                }
            }
            // Eine gestrichelte Strecke sagt, warum die Linie flach ist
            halteAb.entries.sortedBy { it.key }.forEach { (i, t) ->
                Text(
                    app.tryfolio.i18n.DiagrammTexte.t("vg.halte", sichtbar[i].name, Fmt.time(t)),
                    style = MaterialTheme.typography.labelSmall, color = achse,
                )
            }
            // Marken in der Naehe des Fadenkreuzes, die zwei naechsten; fester Platz, damit beim Ziehen nichts springt
            if (marken.isNotEmpty() || erklaerung != null) {
                Column(Modifier.fillMaxWidth().heightIn(min = if (erklaerung != null) 58.dp else 38.dp).padding(top = 4.dp)) {
                    if (tAuswahl != null && erklaerung != null) {
                        erklaerung(tAuswahl)
                    } else if (tAuswahl != null) {
                        // die zwei naechsten Marken, solange sie hoechstens ein Zwoelftel des Zeitraums entfernt sind
                        // (bei fuenf Jahren rund fuenf Monate, so steht bei Quartalsmarken immer das naechste Quartal da)
                        val spanne = (t1 - t0) / 12
                        marken.filter { abs(it.t - tAuswahl) <= spanne }.sortedBy { abs(it.t - tAuswahl) }.take(2).forEach { m ->
                            // Vollstaendig mit Umbruch, damit alle Positionen der Marke zu sehen sind
                            Text(m.text, style = MaterialTheme.typography.bodySmall, color = if (m.kauf) auf else ab, modifier = Modifier.padding(bottom = 2.dp))
                        }
                    } else if (marken.isNotEmpty()) {
                        // Ohne Auswahl sagt die Legende, was die Dreiecke bedeuten
                        LegendeLeiste(
                            listOf(
                                LegendeEintrag(app.tryfolio.i18n.DiagrammTexte.t("vg.kauf"), auf, LegendeForm.DREIECK_HOCH),
                                LegendeEintrag(app.tryfolio.i18n.DiagrammTexte.t("vg.verkauf"), ab, LegendeForm.DREIECK_RUNTER),
                            ) + (if (marken.any { it.teil }) listOf(LegendeEintrag(app.tryfolio.i18n.DiagrammTexte.t("vg.teilverkauf"), ab, LegendeForm.DREIECK_RUNTER)) else emptyList()),
                            Modifier, MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

// Samstag oder Sonntag in der Zeitzone der Boersen der App (Frankfurt).
fun wochenende(t: Long): Boolean =
    java.time.Instant.ofEpochMilli(t).atZone(app.tryfolio.engine.MarketHours.zone).dayOfWeek.value >= 6

// Wert einer Reihe zum Zeitpunkt t: der letzte Punkt davor (Stufen), vor dem ersten Punkt null.
fun wertAm(punkte: List<Pair<Long, Double>>, t: Long): Double? {
    if (punkte.isEmpty() || t < punkte.first().first) return null
    var lo = 0
    var hi = punkte.size - 1
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        if (punkte[mid].first <= t) lo = mid else hi = mid - 1
    }
    return punkte[lo].second
}

// Anteil der Breite, den die Linien rechts frei lassen.
private const val RECHTER_RAND = 0.07f
