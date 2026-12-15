package app.tryfolio.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.tryfolio.engine.BildAblage
import app.tryfolio.engine.BildVorschauLogik
import app.tryfolio.engine.BildVorschauZustand
import app.tryfolio.engine.BildWeiter
import app.tryfolio.i18n.BildVorschauTexte
import app.tryfolio.plattform.pngBild
import app.tryfolio.plattform.rememberBildAblage

// Gemeinsame Vorschau fuer jeden Bildexport: das fertige Bild ganz sichtbar (einpassen, mit zwei Fingern
// vergroessern, Doppeltipp setzt zurueck), darunter Herunterladen und Abbrechen. Nach dem Speichern steht an derselben Stelle
// Teilen (Desktop: Im Ordner zeigen) mit einer Zeile, wo die Datei liegt. Das Bild wird vom Export einmal erzeugt; die Vorschau
// liest nur diese Bytes, die Datei bekommt dieselben Bytes.
@Composable
fun BildVorschau(bytes: ByteArray, dateiname: String, onZu: () -> Unit, mime: String = "image/png", unten: (@Composable () -> Unit)? = null) {
    var zustand by remember(bytes, dateiname) { mutableStateOf(BildVorschauLogik.anfang) }
    val bild = remember(bytes) { pngBild(bytes) }
    val ablage = rememberBildAblage({ bytes }, mime) { name, ort -> zustand = BildVorschauLogik.nachSpeichern(name, ort) }

    Dialog(onDismissRequest = onZu, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                ZoomFlaeche(Modifier.weight(1f).fillMaxWidth()) { m ->
                    if (bild != null) Image(bild, BildVorschauTexte.t("bild"), m, contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
                }
                // Platz für einen Schalter über den Knöpfen (Depot: Beträge verbergen)
                unten?.invoke()
                AblageBereich(zustand, ablage, dateiname, bild != null, onZu)
            }
        }
    }
}

// Für Grafiken, die schon sichtbar auf dem Blatt stehen (SVG-Exporte von Organigramm und Verflechtungen): kleines Fenster mit
// derselben Ablage, die Grafik dahinter ist die Vorschau. inhalt wird erst nach der Wahl des Ziels erzeugt.
@Composable
fun GrafikAblage(inhalt: () -> ByteArray?, dateiname: String, mime: String, onZu: () -> Unit) {
    var zustand by remember(dateiname) { mutableStateOf(BildVorschauLogik.anfang) }
    val ablage = rememberBildAblage(inhalt, mime) { name, ort -> zustand = BildVorschauLogik.nachSpeichern(name, ort) }
    Dialog(onDismissRequest = onZu, properties = DialogProperties(dismissOnClickOutside = false)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.padding(vertical = 4.dp)) { AblageBereich(zustand, ablage, dateiname, true, onZu) }
        }
    }
}

// Zeile mit Dateiname oder Ort und die Knöpfe: Herunterladen und Abbrechen, nach dem Speichern an derselben Stelle Teilen
// (Desktop: Im Ordner zeigen) und Schließen
@Composable
private fun AblageBereich(z: BildVorschauZustand, ablage: BildAblage, dateiname: String, bereit: Boolean, onZu: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (z is BildVorschauZustand.Gespeichert) {
            Text(BildVorschauTexte.t("gespeichert", BildVorschauLogik.ablageZeile(z)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(dateiname, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (BildVorschauLogik.fehlerSichtbar(z)) Text(BildVorschauTexte.t("fehler"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (BildVorschauLogik.weiterSichtbar(z)) {
                Button(onClick = ablage.weiter, modifier = Modifier.weight(1f)) {
                    Text(BildVorschauTexte.t(if (ablage.art == BildWeiter.TEILEN) "teilen" else "imOrdner"))
                }
            }
            // [0.84] Teilen direkt neben Herunterladen, ohne vorher zu speichern (Wunsch 29.11.)
            val direkt = ablage.teilen
            if (direkt != null && BildVorschauLogik.herunterladenSichtbar(z)) {
                OutlinedIconButton(onClick = { direkt(dateiname) }, enabled = bereit, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Share, BildVorschauTexte.t("teilen"))
                }
            }
            if (BildVorschauLogik.herunterladenSichtbar(z)) {
                Button(onClick = { ablage.speichern(dateiname) }, enabled = bereit, modifier = Modifier.weight(1f)) { Text(BildVorschauTexte.t("herunterladen")) }
            }
            OutlinedButton(onClick = onZu, modifier = Modifier.weight(1f)) {
                Text(BildVorschauTexte.t(if (BildVorschauLogik.weiterSichtbar(z)) "schliessen" else "abbrechen"))
            }
        }
    }
}

// Fläche mit Zoom (1 bis 6 fach) und Verschieben; bei Faktor 1 liegt das Bild mittig und ganz. Doppeltipp setzt zurück.
@Composable
private fun ZoomFlaeche(modifier: Modifier, inhalt: @Composable (Modifier) -> Unit) {
    var skala by remember { mutableStateOf(1f) }
    var versatz by remember { mutableStateOf(Offset.Zero) }
    var groesse by remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier.clipToBounds().onSizeChanged { groesse = it }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { skala = 1f; versatz = Offset.Zero }) }
            .pointerInput(Unit) {
                detectTransformGestures { mitte, pan, zoom, _ ->
                    val neu = (skala * zoom).coerceIn(1f, 6f)
                    val faktor = neu / skala
                    // Zoom um den Fingerpunkt (Mitte der Flaeche als Ursprung der Ebene)
                    val m = mitte - Offset(groesse.width / 2f, groesse.height / 2f)
                    var v = (versatz - m) * faktor + m + pan
                    // Das Bild bleibt im Rahmen: höchstens so weit verschieben, wie es über den Rand hinausragt
                    val mx = groesse.width * (neu - 1f) / 2f
                    val my = groesse.height * (neu - 1f) / 2f
                    v = Offset(v.x.coerceIn(-mx, mx), v.y.coerceIn(-my, my))
                    skala = neu
                    versatz = if (neu <= 1f) Offset.Zero else v
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        inhalt(Modifier.fillMaxSize().padding(8.dp).graphicsLayer { scaleX = skala; scaleY = skala; translationX = versatz.x; translationY = versatz.y })
    }
}
