package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.AppState
import app.tryfolio.engine.EngpassAusschnitt
import app.tryfolio.engine.Engpaesse
import app.tryfolio.engine.GlobusAnsicht
import app.tryfolio.engine.GlobusFarbe
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.GlobusPfad
import app.tryfolio.engine.GlobusZeichner
import app.tryfolio.i18n.I18n
import app.tryfolio.market.rethrowCancellation

// [chokepoints 0.76] Section of the world map around a chokepoint in the style of the globe: dark sea, dark land areas,
// country borders of the same thickness, the chokepoint as a dot in its color, names of the countries in the picture.

private class KartenPfad(val pfad: Path) : GlobusPfad {
    override fun nach(x: Float, y: Float) = pfad.moveTo(x, y)
    override fun lineFor(x: Float, y: Float) = pfad.lineTo(x, y)
    override fun closeIt() = pfad.close()
}

// engpass: position of the chokepoint; abw: change in transits against the previous year in percent (colors the dot, null grey).
// karte: outlines of the globe (AppState.globeMap()); as long as they are missing, there is the empty sea.
@Composable
fun BottleneckCard(engpass: Engpaesse.Stelle, karte: GlobusKarte?, modifier: Modifier = Modifier, abw: Double? = null) {
    val signal = LocalSignal.current
    val deutsch = I18n.locale.language == "de"
    val messer = rememberTextMeasurer(cacheSize = 64)
    val gp = signal.globus
    val punkt = Color(GlobusFarbe.bottleneckColor(abw, signal.up.toArgb(), signal.down.toArgb(), gp))
    Box(
        modifier.fillMaxWidth().aspectRatio(EngpassAusschnitt.SEITENVERHAELTNIS).clip(RoundedCornerShape(Radius.card))
            .background(Color(gp.kugel))
            .drawWithCache {
                val w = size.width; val h = size.height
                val dichte = density
                val flaechen = ArrayList<Path>()
                var grenzen: Path? = null
                val namen = ArrayList<Triple<TextLayoutResult, TextLayoutResult, FloatArray>>()
                val marke = Offset(w / 2f, h / 2f)
                val randBreite = 11.sp.toPx() * 0.22f
                if (karte != null && w > 0f && h > 0f) {
                    val a = GlobusAnsicht()
                    val rahmen = EngpassAusschnitt.viewFor(engpass, w, h, a)
                    for (l in karte.laender) {
                        if (!EngpassAusschnitt.touchesFrame(l, rahmen)) continue
                        val p = Path().also { it.fillType = PathFillType.EvenOdd }
                        if (GlobusZeichner.areaOf(l, a, KartenPfad(p), 0.5f)) flaechen += p
                    }
                    grenzen = Path().also { GlobusZeichner.lineSet(karte.linien, a, KartenPfad(it), 0.5f) }

                    // Names: bordering states bold and white, other countries restrained; outline and fill separated
                    val groesse = 11.sp
                    val kandidaten = EngpassAusschnitt.namesOf(karte, engpass, a, w, h, rahmen)
                    val layouts = kandidaten.map { n ->
                        val text = n.land.name(deutsch)
                        val farbe = if (n.vorrang) Color(gp.schrift) else Color(gp.punktOhne)
                        val fuell = TextStyle(fontSize = groesse, color = farbe, fontWeight = FontWeight.Bold)
                        val rand = TextStyle(fontSize = groesse, color = Color(gp.schriftRand), fontWeight = FontWeight.Bold, drawStyle = Stroke(width = randBreite, join = StrokeJoin.Round))
                        messer.measure(text, fuell, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip) to
                            messer.measure(text, rand, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                    }
                    val marker = 11f * dichte
                    val plaetze = kandidaten.mapIndexed { i, n ->
                        EngpassAusschnitt.Platz(n.x, n.y, layouts[i].first.size.width.toFloat(), layouts[i].first.size.height.toFloat(), n.vorrang)
                    }
                    val sperre = listOf(floatArrayOf(marke.x - marker, marke.y - marker, marke.x + marker, marke.y + marker))
                    val gesetzt = EngpassAusschnitt.placeAll(plaetze, sperre, w, h, 3f * dichte)
                    for (i in kandidaten.indices) gesetzt[i]?.let { namen += Triple(layouts[i].first, layouts[i].second, it) }
                }
                onDrawBehind {
                    for (p in flaechen) drawPath(p, Color(gp.gedimmt))
                    grenzen?.let {
                        drawPath(
                            it, Color(gp.grenze).copy(alpha = 0.75f),
                            style = Stroke(width = 0.6f * dichte, cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                    // Dot of the chokepoint as in the globe: ring, filled dot, white border
                    drawCircle(punkt.copy(alpha = 0.3f), 11f * dichte, marke)
                    drawCircle(punkt, 6f * dichte, marke)
                    drawCircle(Color.White.copy(alpha = 0.85f), 6f * dichte, marke, style = Stroke(width = 1.2f * dichte))
                    // Set the draw style explicitly in both calls, otherwise the texts share one paint on Android
                    for ((fuell, rand, pos) in namen) {
                        val o = Offset(pos[0], pos[1])
                        drawText(rand, topLeft = o, drawStyle = Stroke(width = randBreite, join = StrokeJoin.Round))
                        drawText(fuell, topLeft = o, drawStyle = Fill)
                    }
                }
            },
    )
}

// Sheet for a chokepoint for other pages (outlook, situation): loads outlines and position itself and opens the sheet.
// onOpen as with the sheet: opens a security or a page of the app (the page closes the sheet itself beforehand).
@Composable
fun OpenBottleneckSheet(state: AppState, id: String, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    var karte by remember { mutableStateOf<GlobusKarte?>(null) }
    var uebersicht by remember { mutableStateOf<Engpaesse.Uebersicht?>(null) }
    LaunchedEffect(id) {
        karte = rethrowCancellation { state.globeMap() }.getOrNull()
        uebersicht = rethrowCancellation { state.storedChokepoints() }.getOrNull()
        rethrowCancellation { state.chokepointOverview() }.getOrNull()?.let { uebersicht = it }
    }
    // After the opened security the sheet is there again
    ReturnableSheet("engpass-$id") { w -> BottleneckSheet(state, id, uebersicht, karte, { s -> w.leave(); onOpen(s) }, onDismiss) }
}
