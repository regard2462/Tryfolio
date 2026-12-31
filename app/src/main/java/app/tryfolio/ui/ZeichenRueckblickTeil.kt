package app.tryfolio.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Blasen
import app.tryfolio.engine.Boden
import app.tryfolio.engine.ZeichenRueckblick
import app.tryfolio.i18n.S

// Look back in the outlook (0.78): below the bottom signs the major bottoms of the S&P 500 with the state of the
// signs at that time, below the bubble detector the highs before crashes with the state of the measures. One core line each with
// the latest case; a tap expands the list (latest first), a tap on a case shows the values.
// The list stands as individual items in the tab's LazyColumn. Calculation and file: engine/ZeichenRueckblick.kt.

internal class ZeichenRueckblickZustand(
    val datei: ZeichenRueckblick.Datei?, val bodenAuf: MutableState<Boolean>, val blasenAuf: MutableState<Boolean>,
    val fall: MutableState<String?>,
) {
    // latest first
    val boeden: List<ZeichenRueckblick.Tief> = datei?.boeden.orEmpty().sortedByDescending { it.tief }
    val hochs: List<ZeichenRueckblick.Hoch> = datei?.blasen.orEmpty().sortedByDescending { it.hoch }
    val alarme: List<ZeichenRueckblick.Alarm> = datei?.let { ZeichenRueckblick.alarme(it) }.orEmpty()
}

@Composable
internal fun rememberSignalReview(): ZeichenRueckblickZustand {
    val bodenAuf = rememberSaveable { mutableStateOf(false) }
    val blasenAuf = rememberSaveable { mutableStateOf(false) }
    val fall = rememberSaveable { mutableStateOf<String?>(null) }
    return remember { ZeichenRueckblickZustand(ZeichenRueckblick.datei, bodenAuf, blasenAuf, fall) }
}

private fun monthOf(tag: Int): String = ZeichenRueckblick.yearAndMonth(tag).let { (j, m) -> Fmt.monthYear(java.time.YearMonth.of(j, m)) }

private fun yearFor(tag: Int): String = ZeichenRueckblick.yearAndMonth(tag).first.toString()

// Entries below the bottom signs; returns: number of entries
internal fun LazyListScope.bottomReview(z: ZeichenRueckblickZustand): Int {
    val letzter = z.boeden.firstOrNull() ?: return 0
    val auf = z.bodenAuf.value
    item(key = "boden-rueck", contentType = "zr-kern") {
        val (e, n) = remember(letzter) { ZeichenRueckblick.tallyOf(letzter) }
        KernZeile(
            S.mz("zr.b.kern", listOf(monthOf(letzter.tief))),
            S.mz("zr.b.satz", listOf(e.toString(), n.toString(), z.boeden.size.toString(), yearFor(z.boeden.last().tief))), auf,
        ) { z.bodenAuf.value = !auf }
    }
    if (!auf) return 1
    var zahl = 1
    if (z.alarme.isNotEmpty()) {
        zahl++
        item(key = "boden-rueck-phasen", contentType = "zr-phasen") {
            Column(Modifier.fillMaxWidth()) {
                IntermediateHeading(S.mz("zr.b.phasen"), oben = 4.dp)
                for (a in z.alarme) KeyValueRow(
                    if (a.id == ZeichenRueckblick.VIELE) S.mz("b.stufe.2") else S.mz("b.n." + a.id),
                    S.mz("zr.b.fehl", listOf(a.fehlalarme.toString(), a.phasen.toString())),
                    hint = S.mz("zr.b.treffer", listOf(a.erfuellt.toString(), a.boeden.toString(), Fmt.pct(a.zeit * 100, 0), yearFor(a.ab))),
                )
                IntermediateHeading(S.mz("zr.b.liste"))
            }
        }
    }
    itemsIndexed(z.boeden, key = { _, it -> "boden-rueck-" + it.tief }, contentType = { _, _ -> "zr-boden" }) { zi, b ->
        val k = "b" + b.tief
        WithDivider(zi > 0) { BottomCase(b, z.fall.value == k) { z.fall.value = if (z.fall.value == k) null else k } }
    }
    return zahl + z.boeden.size
}

// Entries below the bubble detector; returns: number of entries
internal fun LazyListScope.bubbleReview(z: ZeichenRueckblickZustand): Int {
    val letztes = z.hochs.firstOrNull() ?: return 0
    val auf = z.blasenAuf.value
    item(key = "blasen-rueck", contentType = "zr-kern") {
        val (r, n) = remember(letztes) { ZeichenRueckblick.tallyOf(letztes) }
        KernZeile(
            S.mz("zr.h.kern", listOf(monthOf(letztes.hoch))),
            S.mz("zr.h.satz", listOf(r.toString(), n.toString(), z.hochs.size.toString(), yearFor(z.hochs.last().hoch))), auf,
        ) { z.blasenAuf.value = !auf }
    }
    if (!auf) return 1
    itemsIndexed(z.hochs, key = { _, it -> "blasen-rueck-" + it.hoch }, contentType = { _, _ -> "zr-hoch" }) { zi, h ->
        val k = "h" + h.hoch
        WithDivider(zi > 0) { PeakCase(h, z.fall.value == k) { z.fall.value = if (z.fall.value == k) null else k } }
    }
    item(key = "blasen-rueck-ohne", contentType = "zr-ohne") {
        Text(
            S.mz("zr.h.ohne", listOf(ZeichenRueckblick.BLASEN_OHNE_REIHE.joinToString(", ") { bubbleNameAll(it) })),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
    }
    return z.hochs.size + 2
}

// Core statement with expand arrow
@Composable
private fun KernZeile(titel: String, satz: String, auf: Boolean, onClick: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.titleSmall)
            Text(satz, style = MaterialTheme.typography.bodySmall, color = grau)
        }
        Spacer(Modifier.width(4.dp))
        ExpandArrow(auf)
    }
}

// Header of a case: month and count, below it the sentence; expanded the content
@Composable
private fun Fall(name: String, wert: String, satz: String, auf: Boolean, onClick: () -> Unit, inhalt: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).animateContentSize().padding(horizontal = 20.dp, vertical = 8.dp)) {
        NameAndValue(name, wert)
        Text(satz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (auf) {
            Spacer(Modifier.height(4.dp))
            inhalt()
        }
    }
}

// Line of a sign in the case: dot, name (wraps), value on the right; zusatz small below the name
@Composable
private fun WertZeile(punkt: @Composable () -> Unit, name: String, wert: String, zusatz: String? = null) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        punkt()
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            if (zusatz != null) Text(zusatz, style = MaterialTheme.typography.labelSmall, color = grau)
        }
        Spacer(Modifier.width(10.dp))
        Text(wert, style = MaterialTheme.typography.bodyMedium, softWrap = false, maxLines = 1)
    }
}

@Composable
private fun NotStated(namen: List<String>) {
    if (namen.isEmpty()) return
    Text(
        S.mz("zr.keine", listOf(namen.joinToString(", "))), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun BottomCase(b: ZeichenRueckblick.Tief, auf: Boolean, onClick: () -> Unit) {
    val (e, n) = remember(b) { ZeichenRueckblick.tallyOf(b) }
    val satz = S.mz("zr.b.fall", listOf(Fmt.signedPct(-b.rueckgang, 0))) + (b.danach?.let { ", " + S.mz("zr.b.danach", listOf(Fmt.signedPct(it, 0))) } ?: "")
    Fall(monthOf(b.tief), S.mz("zr.von", listOf(e.toString(), n.toString())), satz, auf, onClick) {
        for (w in b.werte) {
            val lage = ZeichenRueckblick.situationOf(w) ?: continue
            val zeichen = Boden.Zeichen(w.id, w.wert, lage, w.zusatz)
            WertZeile(
                { BottomDot(lage) }, S.mz("b.n." + w.id), bottomSignValue(zeichen),
                w.zusatz?.takeIf { w.id == Boden.RUECKGANG }?.let { S.mz("b.zwei", listOf(Fmt.signedPct(it, 0))) },
            )
        }
        NotStated(remember(b) { ZeichenRueckblick.seriesWithoutData(b) }.map { S.mz("b.n.$it") })
    }
}

@Composable
private fun PeakCase(h: ZeichenRueckblick.Hoch, auf: Boolean, onClick: () -> Unit) {
    val (r, n) = remember(h) { ZeichenRueckblick.tallyOf(h) }
    val name = S.mz("zr.name." + yearFor(h.hoch))
    val satz = (if (name.isEmpty()) "" else "$name, ") + S.mz("zr.h.fall", listOf(Fmt.signedPct(-h.rueckgang, 0)))
    Fall(monthOf(h.hoch), S.mz("zr.von", listOf(r.toString(), n.toString())), satz, auf, onClick) {
        for (w in h.werte) {
            if (w.id !in ZeichenRueckblick.BLASEN_MIT_REIHE) continue
            val ampel = ZeichenRueckblick.trafficLightOf(w)
            val davor = w.zusatz?.takeIf { ZeichenRueckblick.warnsOnlyBefore(w) }?.let { S.mz("zr.h.davor", listOf(bubbleValueText(Blasen.Indikator(w.id, it, ampel)))) }
            WertZeile(
                { TrafficLightDot(earlyWarningLightSymbol(ampel), earlyWarningLightColor(ampel)) }, bubbleNameAll(w.id),
                bubbleValueText(Blasen.Indikator(w.id, w.wert, ampel)), davor,
            )
        }
        NotStated(remember(h) { ZeichenRueckblick.seriesWithoutData(h) }.map { bubbleNameAll(it) })
    }
}
