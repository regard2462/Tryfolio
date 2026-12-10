package app.tryfolio.plattform

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import app.tryfolio.engine.ExportSchrift
import app.tryfolio.engine.ExportSeite
import app.tryfolio.engine.SeitenAusrichtung
import app.tryfolio.engine.SeitenKreis
import app.tryfolio.engine.SeitenLinie
import app.tryfolio.engine.SeitenPfad
import app.tryfolio.engine.SeitenRechteck
import app.tryfolio.engine.SeitenText
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

// Export einer Aktie (engine/ExportBericht.kt): Seite als PNG zeichnen und Bytes ueber den Dateidialog sichern. Das Gegenstueck
// fuer Windows und Linux liegt in desktop/src/main/kotlin, das fuer iOS in ios/src/iosMain unter demselben Namen.

// Die Kurzuebersicht laesst sich als Bild ausgeben
val exportBildMoeglich: Boolean = true

private const val OPAK = 0xFF000000.toInt()

// Seite mit breitePx Pixeln Breite als PNG; null, wenn das Zeichnen scheitert. Die Schrift wird auf die Breite der Helvetica-Werte
// zusammengezogen, wenn sie breiter ausfaellt, damit nichts ueber den Rand laeuft und das PDF gleich aussieht.
fun seiteAlsPng(seite: ExportSeite, breitePx: Int): ByteArray? = runCatching {
    val skala = breitePx / seite.breite
    val hoehePx = (seite.hoehe * skala).roundToInt()
    val bmp = Bitmap.createBitmap(breitePx, hoehePx, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(OPAK or 0xFFFFFF)
    c.scale(skala, skala)
    val fuellen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val strich = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT; strokeJoin = Paint.Join.MITER }
    // Ohne Hinting und mit Subpixel-Lage: auf der skalierten Leinwand sonst ungleiche Buchstabenabstaende bei kleiner Schrift
    val schrift = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply { style = Paint.Style.FILL; hinting = Paint.HINTING_OFF }
    val normal = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    val fett = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    val gestrichelt = DashPathEffect(floatArrayOf(3f, 2f), 0f)

    fun malen(p: Path?, rect: RectF?, radius: Float, fuell: Int?, rand: Int?, breite: Float, strichelt: Boolean) {
        if (fuell != null) {
            fuellen.color = OPAK or fuell
            if (p != null) c.drawPath(p, fuellen) else if (rect != null) { if (radius > 0f) c.drawRoundRect(rect, radius, radius, fuellen) else c.drawRect(rect, fuellen) }
        }
        if (rand != null) {
            strich.color = OPAK or rand
            strich.strokeWidth = breite
            strich.pathEffect = if (strichelt) gestrichelt else null
            if (p != null) c.drawPath(p, strich) else if (rect != null) { if (radius > 0f) c.drawRoundRect(rect, radius, radius, strich) else c.drawRect(rect, strich) }
        }
    }

    for (b in seite.befehle) {
        when (b) {
            is SeitenRechteck -> malen(null, RectF(b.x, b.y, b.x + b.b, b.y + b.h), b.radius, b.fuell, b.rand, b.randBreite, false)
            is SeitenLinie -> {
                strich.color = OPAK or b.farbe
                strich.strokeWidth = b.breite
                strich.pathEffect = if (b.gestrichelt) gestrichelt else null
                c.drawLine(b.x1, b.y1, b.x2, b.y2, strich)
            }
            is SeitenText -> {
                schrift.typeface = if (b.fett) fett else normal
                schrift.textSize = b.groesse
                schrift.color = OPAK or b.farbe
                val soll = ExportSchrift.breite(b.text, b.groesse, b.fett)
                val ist = schrift.measureText(b.text)
                schrift.textScaleX = if (ist > soll && soll > 0f) soll / ist else 1f
                val breite = if (schrift.textScaleX < 1f) soll else ist
                val x = when (b.aus) {
                    SeitenAusrichtung.LINKS -> b.x
                    SeitenAusrichtung.MITTE -> b.x - breite / 2f
                    SeitenAusrichtung.RECHTS -> b.x - breite
                }
                c.drawText(b.text, x, b.y, schrift)
            }
            is SeitenPfad -> {
                if (b.punkte.size < 4) continue
                val p = Path()
                var i = 0
                while (i + 1 < b.punkte.size) {
                    if (i == 0) p.moveTo(b.punkte[i], b.punkte[i + 1]) else p.lineTo(b.punkte[i], b.punkte[i + 1])
                    i += 2
                }
                if (b.geschlossen) p.close()
                malen(p, null, 0f, b.fuell, b.rand, b.randBreite, b.gestrichelt)
            }
            is SeitenKreis -> {
                if (b.fuell != null) { fuellen.color = OPAK or b.fuell; c.drawCircle(b.cx, b.cy, b.r, fuellen) }
                if (b.rand != null) { strich.color = OPAK or b.rand; strich.strokeWidth = b.randBreite; strich.pathEffect = null; c.drawCircle(b.cx, b.cy, b.r, strich) }
            }
        }
    }
    val aus = ByteArrayOutputStream()
    val ok = bmp.compress(Bitmap.CompressFormat.PNG, 100, aus)
    bmp.recycle()
    if (ok) aus.toByteArray() else null
}.getOrNull()

// Fragt mit dem vorgeschlagenen Namen nach dem Ziel und schreibt die Bytes dorthin. inhalt wird erst nach der Wahl des Ziels
// gelesen. Ein Abbruch meldet nichts; fertig bekommt, ob das Schreiben geklappt hat. Das System legt die Datei beim Bestaetigen
// des Ziels leer an: Fehlen die Bytes, ist das Ergebnis leer oder scheitert das Schreiben, wird die leere Datei wieder entfernt,
// damit nie eine Datei mit 0 Byte zurueckbleibt (B9).
@Composable
fun rememberSpeichernBytes(inhalt: () -> ByteArray?, mime: String, fertig: (ok: Boolean) -> Unit): (dateiname: String) -> Unit {
    val context = LocalContext.current
    val daten by rememberUpdatedState(inhalt)
    val ende by rememberUpdatedState(fertig)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bytes = daten()
        val ok = bytes != null && bytes.isNotEmpty() && runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes); it.flush() } != null &&
                (context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: bytes.size.toLong()) >= bytes.size
        }.getOrDefault(false)
        if (!ok) runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri) }
        ende(ok)
    }
    return { name -> launcher.launch(name) }
}
