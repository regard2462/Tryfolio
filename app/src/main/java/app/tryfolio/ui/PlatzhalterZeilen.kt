package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp

// Platzhalter für eine Wertzeile (Logo, Name, Kurs), solange die Liste lädt: gleiche Höhe und gleicher Aufbau wie AssetRow,
// damit die Seite beim Eintreffen der Daten nicht springt.
@Composable
fun PlatzhalterZeile(trenner: Boolean = false, mitUnterzeile: Boolean = true) {
    val farbe = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)
    Column {
        if (trenner) Trennlinie()
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(farbe))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).height(36.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                Box(Modifier.width(140.dp).height(14.dp).clip(RoundedCornerShape(4.dp)).background(farbe))
                if (mitUnterzeile) {
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.width(80.dp).height(11.dp).clip(RoundedCornerShape(4.dp)).background(farbe))
                }
            }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.width(56.dp).height(14.dp).clip(RoundedCornerShape(4.dp)).background(farbe))
        }
    }
}

// Ladefrist eines Platzhalters, die das Verlassen der Komposition uebersteht: Die Liste der Seite entfernt Eintraege ausserhalb des
// Bildschirms, ein einfacher remember finge beim Zurueckscrollen neu an und der Platzhalter bliebe stehen. Der erste Anblick je
// Schluessel wird gemerkt; wer laenger als eine Minute nicht zu sehen war, beginnt wieder von vorn.
private val FRIST_ZEITEN = java.util.concurrent.ConcurrentHashMap<Any, LongArray>()
private const val FRIST_VERGESSEN = 60_000L

@Composable
internal fun rememberFristAbgelaufen(schluessel: Any, frist: Long): Boolean {
    val jetzt = System.currentTimeMillis()
    val start = androidx.compose.runtime.remember(schluessel) {
        FRIST_ZEITEN.compute(schluessel) { _, alt ->
            if (alt == null || jetzt - alt[1] > FRIST_VERGESSEN) longArrayOf(jetzt, jetzt) else alt.also { it[1] = jetzt }
        }!![0]
    }
    var abgelaufen by androidx.compose.runtime.remember(schluessel) { androidx.compose.runtime.mutableStateOf(frist != Long.MAX_VALUE && jetzt - start >= frist) }
    androidx.compose.runtime.LaunchedEffect(schluessel) {
        if (frist == Long.MAX_VALUE) return@LaunchedEffect
        val rest = frist - (System.currentTimeMillis() - start)
        if (rest > 0) kotlinx.coroutines.delay(rest)
        abgelaufen = true
    }
    androidx.compose.runtime.DisposableEffect(schluessel) { onDispose { FRIST_ZEITEN[schluessel]?.set(1, System.currentTimeMillis()) } }
    return abgelaufen
}

// Gerüst eines datenabhängigen Abschnitts: Solange der Inhalt nichts zeichnet, steht die Überschrift mit einer Fläche in
// typischer Höhe da. Zeichnet der Inhalt, ersetzt er das Gerüst; kommt nach der Ladefrist nichts, entfällt es.
@Composable
fun LadeGeruest(schluessel: Any, titel: String, hoehe: androidx.compose.ui.unit.Dp, frist: Long = 6_000L, leer: String? = null, inhalt: @Composable () -> Unit) {
    val fertig = rememberFristAbgelaufen(schluessel to titel, frist)
    val farbe = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)
    androidx.compose.ui.layout.Layout(
        content = {
            Column {
                SectionHeader(titel)
                Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height((hoehe - 56.dp).coerceAtLeast(24.dp)).clip(RoundedCornerShape(12.dp)).background(farbe))
            }
            // Fertige Aussage, wenn nach der Ladefrist nichts kam: Ueberschrift mit einem Satz statt eines Platzhalters
            if (leer != null) Column {
                SectionHeader(titel)
                app.tryfolio.ui.umbruch.Text(
                    leer, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
                )
            }
            inhalt()
        },
    ) { messbar, c ->
        val vorne = if (leer != null) 2 else 1
        val rest = messbar.drop(vorne).map { it.measure(c) }
        val restHoehe = rest.sumOf { it.height }
        if (restHoehe > 0) {
            layout(rest.maxOfOrNull { it.width } ?: c.minWidth, restHoehe) {
                var y = 0
                rest.forEach { it.placeRelative(0, y); y += it.height }
            }
        } else if (fertig && leer != null) {
            val s = messbar[1].measure(c)
            layout(s.width, s.height) { s.placeRelative(0, 0) }
        } else if (fertig) {
            layout(c.minWidth, 0) { }
        } else {
            val p = messbar.first().measure(c)
            layout(p.width, p.height) { p.placeRelative(0, 0) }
        }
    }
}

// Gerüst der Ergebnisliste des Aktienfinders, solange der Markt lädt: Ansichtsreiter, Feld für eine Einzelsuche, Filterreihe und
// Platzhalterzeilen stehen an dem Platz, den die fertige Liste einnimmt, damit Gewichte und Methodik darunter nicht springen.
@Composable
fun FinderGeruest(fortschritt: Float? = null) {
    val farbe = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        Chip(app.tryfolio.i18n.S.afAnsichtListe, active = true) { }
        Chip(app.tryfolio.i18n.S.afAnsichtRadar, active = false) { }
        Chip(app.tryfolio.i18n.S.afAnsichtBranchen, active = false) { }
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp).height(56.dp).clip(RoundedCornerShape(8.dp)).background(farbe))
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        repeat(3) { Box(Modifier.width(120.dp).height(40.dp).clip(RoundedCornerShape(50)).background(farbe)) }
    }
    // Ladebalken und Satz stehen dort, wo nach dem Laden die Zeile mit Anzahl und Stand kommt: kein Platzhalter danach, kein Sprung
    Column(Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 20.dp).padding(top = 14.dp)) {
        if (fortschritt != null) {
            androidx.compose.material3.LinearProgressIndicator(progress = { fortschritt }, modifier = Modifier.fillMaxWidth())
            androidx.compose.material3.Text(app.tryfolio.i18n.S.afLaedt, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
    }
    repeat(5) { PlatzhalterZeile(trenner = it > 0, mitUnterzeile = true); Spacer(Modifier.height(26.dp)) }
}
