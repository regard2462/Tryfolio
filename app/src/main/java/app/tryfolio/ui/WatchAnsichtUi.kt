package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Account
import app.tryfolio.data.Quote
import app.tryfolio.data.WatchMetric
import app.tryfolio.engine.WatchAnsicht
import app.tryfolio.i18n.AlarmRadar0812Texte
import app.tryfolio.sitzungsMarke
import app.tryfolio.ui.umbruch.Text
import kotlin.math.abs
import kotlinx.coroutines.sync.withPermit

// Ansicht einer Watchlist (0.88): Menue fuer Kennzahl und Layout, Karten statt Zeilen und der Griff zum Ziehen in der eigenen
// Reihenfolge. Die Zeilen selbst und die Sortierung stehen in Sheets.kt.

private fun t(key: String, vararg w: String) = AlarmRadar0812Texte.t(key, *w)

@Composable
internal fun WatchAnsichtMenue(state: AppState, liste: Int, aktuell: WatchAnsicht.Eintrag) {
    var offen by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.textKlick(4.dp, role = androidx.compose.ui.semantics.Role.Button) { offen = true }.padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(t("wl.ansicht"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            ChevronDown(width = 10.dp)
        }
        DropdownMenu(expanded = offen, onDismissRequest = { offen = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            DropdownMenuItem(text = { Text(t("wl.kz.titel"), color = MaterialTheme.colorScheme.onSurfaceVariant) }, enabled = false, onClick = {})
            WatchAnsicht.Kennzahl.values().forEach { k ->
                DropdownMenuItem(
                    text = { Text(t("wl.kz." + k.name.lowercase())) },
                    trailingIcon = if (k == aktuell.kennzahl) { { CheckMark(size = 15.dp) } } else null,
                    onClick = { state.watchAnsichtSetzen(liste, kennzahl = k); offen = false },
                )
            }
            DropdownMenuItem(text = { Text(t("wl.layout.titel"), color = MaterialTheme.colorScheme.onSurfaceVariant) }, enabled = false, onClick = {})
            WatchAnsicht.Layout.values().forEach { l ->
                DropdownMenuItem(
                    text = { Text(t("wl.layout." + l.name.lowercase())) },
                    trailingIcon = if (l == aktuell.layout) { { CheckMark(size = 15.dp) } } else null,
                    onClick = { state.watchAnsichtSetzen(liste, layout = l); offen = false },
                )
            }
        }
    }
}

// Griff am rechten Rand einer Zeile in der eigenen Reihenfolge: zwei Striche, ziehen verschiebt die Zeile
@Composable
internal fun ZiehGriff(onStart: () -> Unit, onZug: (Float) -> Unit, onEnde: () -> Unit) {
    val start by rememberUpdatedState(onStart)
    val zug by rememberUpdatedState(onZug)
    val ende by rememberUpdatedState(onEnde)
    val farbe = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(
        Modifier.size(width = 44.dp, height = 48.dp).beschreibung(t("wl.ziehen")).pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { start() },
                onDragEnd = { ende() },
                onDragCancel = { ende() },
                onDrag = { change, delta -> change.consume(); zug(delta.y) },
            )
        },
    ) {
        val x0 = size.width / 2 - 9.dp.toPx()
        val x1 = size.width / 2 + 9.dp.toPx()
        listOf(-4.dp.toPx(), 4.dp.toPx()).forEach { dy ->
            drawLine(farbe, Offset(x0, size.height / 2 + dy), Offset(x1, size.height / 2 + dy), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

// Werte einer Liste als Karten, zwei nebeneinander: Logo und Name oben, Kurs und Veraenderung darunter
internal fun LazyListScope.kartenZeilen(
    state: AppState,
    entries: List<Pair<String, Quote?>>,
    account: Account,
    metric: WatchMetric,
    kennzahl: WatchAnsicht.Kennzahl,
    onOpen: (String) -> Unit,
) {
    items(entries.chunked(2), key = { "karte-" + it.first().first }, contentType = { "karten" }) { paar ->
        // Alle Karten gleich hoch, ohne Intrinsics (die Logos tragen ein SubcomposeLayout, Intrinsics stuerzten ab): feste Mindesthoehe
        // aus den gemessenen Zeilen. Der Name hat Platz fuer zwei Zeilen, die Zeile unten steht immer da (leer als Platzhalter).
        val messer = androidx.compose.ui.text.rememberTextMeasurer()
        val dichte = androidx.compose.ui.platform.LocalDensity.current
        val typo = MaterialTheme.typography
        val namenHoehe = remember(typo, dichte) { with(dichte) { messer.measure("A" + "\u000A" + "A", typo.titleSmall).size.height.toDp() } }
        val kartenHoehe = remember(typo, dichte, namenHoehe, kennzahl) {
            with(dichte) {
                fun zeile(stil: androidx.compose.ui.text.TextStyle) = messer.measure("A", stil).size.height.toDp()
                24.dp + maxOf(namenHoehe, 28.dp) + 8.dp + zeile(typo.bodyMedium) + zeile(typo.titleSmall) + zeile(typo.bodySmall) * (if (kennzahl == WatchAnsicht.Kennzahl.BOERSENWERT) 2 else 1)
            }
        }
        // Ein Name, der in drei Zeilen umbricht (etwa ein langer ETF-Name), macht die Karten dieses Paars um eine Zeile hoeher; sonst bliebe fuer den Mini-Verlauf kein Platz
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val namenPx = with(dichte) { ((maxWidth - 50.dp) / 2 - 62.dp).roundToPx().coerceAtLeast(1) }
        val namenZeilen = paar.maxOf { (symbol, q) ->
            val ganz = app.tryfolio.engine.RoemischeZiffern.korrigieren(app.tryfolio.engine.Runde14z.datumZusammen(kurzName(symbol, q?.name.orEmpty())))
            val kandidaten = namensKuerzungen(ganz)
            if (kandidaten.any { TextBreiten.breite(messer, it, typo.titleSmall, dichte) <= namenPx }) 1
            else messer.measure(kandidaten.lastOrNull() ?: ganz, typo.titleSmall, constraints = androidx.compose.ui.unit.Constraints(maxWidth = namenPx)).lineCount
        }
        val kartenHoeheHier = kartenHoehe + (namenHoehe / 2) * (namenZeilen - 2).coerceAtLeast(0)
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            paar.forEach { (symbol, q) ->
                val change = q?.let { watchChange(it, account.watchMeta[symbol], metric) }
                val boersenwert = if (kennzahl == WatchAnsicht.Kennzahl.BOERSENWERT) q?.marketCap?.takeIf { it > 0 }?.let { Fmt.mitSymbol(Fmt.compact(Fmt.anzeige(it)), Fmt.symbol) } else null
                val marke = q?.let { sitzungsMarke(it) }?.ifBlank { null }
                Column(
                    Modifier.weight(1f).height(kartenHoeheHier).clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { onOpen(symbol) }.padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 6.dp),
                ) {
                    Row(Modifier.heightIn(min = namenHoehe), verticalAlignment = Alignment.CenterVertically) {
                        InstrumentLogo(state, symbol, kurzName(symbol, q?.name.orEmpty()), size = 28)
                        Spacer(Modifier.width(10.dp))
                        NamenText(kurzName(symbol, q?.name.orEmpty()), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(if (q != null) Fmt.quotePreis(q) else "–", style = MaterialTheme.typography.bodyMedium, softWrap = false)
                    if (change != null) MetricValue(
                        change, if (metric.isAbsolute) Fmt.money(abs(change)) else Fmt.pct(abs(change)),
                        style = MaterialTheme.typography.titleSmall,
                    ) else Text("–", style = MaterialTheme.typography.titleSmall)
                    val unten = listOfNotNull(boersenwert, marke).joinToString("  ")
                    // Unten ueber die volle Innenbreite: der Mini-Verlauf in der Flaeche, die Kurs und Veraenderung freilassen
                    if (unten.isNotEmpty()) Text(unten, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (q != null) KachelVerlauf(state, symbol, q.prevClose, Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp)) else Spacer(Modifier.weight(1f))
                }
            }
            if (paar.size == 1) Spacer(Modifier.weight(1f))
        }
        }
    }
}

// Mindesthoehe, ab der der Mini-Verlauf gezeichnet wird (steht Boersenwert oder Marke darunter, bleibt weniger Platz); sonst bleibt die Stelle leer
private val VERLAUF_MIN_HOEHE = 10.dp

// Gleichzeitige Abrufe der Mini-Verlaeufe einer Liste: wenige auf einmal, der Rest wartet (Scrollen bleibt ruhig, kein Abrufsturm)
private val verlaufAbrufe = kotlinx.coroutines.sync.Semaphore(3)

// Mini-Tagesverlauf einer Kachel: Kurslinie in Richtungsfarbe, gepunktete Linie auf Hoehe des Vortagesschlusses, Punkt am letzten Kurs.
// Daten aus dem Speicher der Tagesreihe (Intraday, sonst letzter Handelstag); nur sichtbare Kacheln laden, veraltete Staende werden
// einmal erneuert. Ohne Daten bleibt die Stelle leer.
@androidx.compose.runtime.Composable
private fun KachelVerlauf(state: AppState, symbol: String, vortag: Double, modifier: Modifier) {
    val serie by androidx.compose.runtime.produceState<app.tryfolio.data.Series?>(null, symbol) {
        val gespeichert = runCatching { state.market.serieGespeichert(symbol, app.tryfolio.data.Range.D1) }.getOrNull()
        value = gespeichert?.wert
        if (gespeichert == null || !gespeichert.frisch) {
            val neu = runCatching { verlaufAbrufe.withPermit { state.market.series(symbol, app.tryfolio.data.Range.D1) } }.getOrNull()
            if (neu != null && neu.candles.isNotEmpty()) value = neu
        }
    }
    val daten = remember(serie, vortag) { serie?.let { app.tryfolio.engine.MiniVerlauf.aufbereiten(it, vortag) } }
    val signal = LocalSignal.current
    val linie = if (daten == null) androidx.compose.ui.graphics.Color.Unspecified else signal.forChange(when (daten.steigend) { true -> 1.0; false -> -1.0; null -> 0.0 })
    val vortagFarbe = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    if (daten == null) { Spacer(modifier); return }
    Canvas(modifier) {
        if (size.height < VERLAUF_MIN_HOEHE.toPx()) return@Canvas
        val rand = 3.dp.toPx()
        val h = size.height - 2 * rand
        val b = size.width - rand
        fun px(p: Pair<Float, Float>) = Offset(p.first * b, rand + p.second * h)
        daten.vortagY?.let { y ->
            drawLine(
                vortagFarbe, Offset(0f, rand + y * h), Offset(size.width, rand + y * h), strokeWidth = 1.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())),
            )
        }
        val weg = androidx.compose.ui.graphics.Path()
        daten.punkte.forEachIndexed { i, p -> val o = px(p); if (i == 0) weg.moveTo(o.x, o.y) else weg.lineTo(o.x, o.y) }
        drawPath(weg, linie, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        drawCircle(linie, radius = 2.5.dp.toPx(), center = px(daten.punkte.last()))
    }
}
