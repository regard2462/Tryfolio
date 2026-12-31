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
import app.tryfolio.plattform.decodePngImage
import app.tryfolio.plattform.rememberImageStorage

// Common preview for every image export: the finished image fully visible (fit, zoom with two fingers,
// double tap resets), below it download and cancel. After saving, the same place shows
// share (desktop: show in folder) with a line saying where the file is. The image is generated once by the export; the preview
// only reads these bytes, the file gets the same bytes.
@Composable
fun ImagePreview(bytes: ByteArray, dateiname: String, onZu: () -> Unit, mime: String = "image/png", unten: (@Composable () -> Unit)? = null) {
    var zustand by remember(bytes, dateiname) { mutableStateOf(BildVorschauLogik.anfang) }
    val bild = remember(bytes) { decodePngImage(bytes) }
    val ablage = rememberImageStorage({ bytes }, mime) { name, ort -> zustand = BildVorschauLogik.stateAfterSave(name, ort) }

    Dialog(onDismissRequest = onZu, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                ZoomArea(Modifier.weight(1f).fillMaxWidth()) { m ->
                    if (bild != null) Image(bild, BildVorschauTexte.t("bild"), m, contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
                }
                // Space for a switch above the buttons (portfolio: hide amounts)
                unten?.invoke()
                StorageArea(zustand, ablage, dateiname, bild != null, onZu)
            }
        }
    }
}

// For graphics already visible on the sheet (SVG exports of the organization chart and interconnections): small window with
// the same storage, the graphic behind it is the preview. inhalt is only generated after the destination is chosen.
@Composable
fun GraphicStorage(inhalt: () -> ByteArray?, dateiname: String, mime: String, onZu: () -> Unit) {
    var zustand by remember(dateiname) { mutableStateOf(BildVorschauLogik.anfang) }
    val ablage = rememberImageStorage(inhalt, mime) { name, ort -> zustand = BildVorschauLogik.stateAfterSave(name, ort) }
    Dialog(onDismissRequest = onZu, properties = DialogProperties(dismissOnClickOutside = false)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.padding(vertical = 4.dp)) { StorageArea(zustand, ablage, dateiname, true, onZu) }
        }
    }
}

// Line with file name or location and the buttons: download and cancel, after saving, in the same place, share
// (desktop: show in folder) and close
@Composable
private fun StorageArea(z: BildVorschauZustand, ablage: BildAblage, dateiname: String, bereit: Boolean, onZu: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (z is BildVorschauZustand.Gespeichert) {
            Text(BildVorschauTexte.t("gespeichert", BildVorschauLogik.storageLine(z)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(dateiname, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (BildVorschauLogik.isErrorVisible(z)) Text(BildVorschauTexte.t("fehler"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (BildVorschauLogik.isContinueVisible(z)) {
                Button(onClick = ablage.weiter, modifier = Modifier.weight(1f)) {
                    Text(BildVorschauTexte.t(if (ablage.art == BildWeiter.TEILEN) "teilen" else "imOrdner"))
                }
            }
            // [0.84] Share directly next to download, without saving first (request of 29.11.)
            val direkt = ablage.teilen
            if (direkt != null && BildVorschauLogik.isDownloadVisible(z)) {
                OutlinedIconButton(onClick = { direkt(dateiname) }, enabled = bereit, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Share, BildVorschauTexte.t("teilen"))
                }
            }
            if (BildVorschauLogik.isDownloadVisible(z)) {
                Button(onClick = { ablage.speichern(dateiname) }, enabled = bereit, modifier = Modifier.weight(1f)) { Text(BildVorschauTexte.t("herunterladen")) }
            }
            OutlinedButton(onClick = onZu, modifier = Modifier.weight(1f)) {
                Text(BildVorschauTexte.t(if (BildVorschauLogik.isContinueVisible(z)) "schliessen" else "abbrechen"))
            }
        }
    }
}

// Area with zoom (1 to 6 times) and panning; at factor 1 the image is centered and whole. Double tap resets.
@Composable
private fun ZoomArea(modifier: Modifier, inhalt: @Composable (Modifier) -> Unit) {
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
                    // Zoom around the finger point (center of the area as the origin of the layer)
                    val m = mitte - Offset(groesse.width / 2f, groesse.height / 2f)
                    var v = (versatz - m) * faktor + m + pan
                    // The image stays in the frame: pan at most as far as it extends beyond the edge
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
