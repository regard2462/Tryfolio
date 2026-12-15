package app.tryfolio.plattform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import app.tryfolio.engine.ExportSchrift
import app.tryfolio.engine.ExportSeite
import app.tryfolio.engine.SeitenAusrichtung
import app.tryfolio.engine.SeitenKreis
import app.tryfolio.engine.SeitenLinie
import app.tryfolio.engine.SeitenPfad
import app.tryfolio.engine.SeitenRechteck
import app.tryfolio.engine.SeitenText
import app.tryfolio.i18n.ExportTexte
import java.awt.BasicStroke
import java.awt.Color
import java.awt.FileDialog
import java.awt.Font
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.GeneralPath
import java.awt.geom.Line2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.roundToInt

// Export einer Aktie (engine/ExportBericht.kt): Seite als PNG zeichnen und Bytes ueber den Dateidialog sichern. Das Gegenstueck
// fuer Android liegt in app/src/android/java, das fuer iOS in ios/src/iosMain unter demselben Namen.

// Die Kurzuebersicht laesst sich als Bild ausgeben
val exportBildMoeglich: Boolean = true

// Seite mit breitePx Pixeln Breite als PNG; null, wenn das Zeichnen scheitert. Die Schrift wird auf die Breite der Helvetica-Werte
// zusammengezogen, wenn sie breiter ausfaellt.
fun seiteAlsPng(seite: ExportSeite, breitePx: Int): ByteArray? = runCatching {
    val skala = breitePx / seite.breite.toDouble()
    val hoehePx = (seite.hoehe * skala).roundToInt()
    val bild = BufferedImage(breitePx, hoehePx, BufferedImage.TYPE_INT_RGB)
    val g = bild.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    g.color = Color.WHITE
    g.fillRect(0, 0, breitePx, hoehePx)
    g.scale(skala, skala)

    fun strich(breite: Float, gestrichelt: Boolean) {
        g.stroke = if (gestrichelt) BasicStroke(breite, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(3f, 2f), 0f)
        else BasicStroke(breite, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER)
    }
    fun malen(form: java.awt.Shape, fuell: Int?, rand: Int?, breite: Float, gestrichelt: Boolean) {
        if (fuell != null) { g.color = Color(fuell); g.fill(form) }
        if (rand != null) { g.color = Color(rand); strich(breite, gestrichelt); g.draw(form) }
    }

    for (b in seite.befehle) {
        when (b) {
            is SeitenRechteck -> {
                val r = b.radius.coerceAtMost(minOf(b.b, b.h) / 2f)
                val form: java.awt.Shape = if (r > 0f) RoundRectangle2D.Float(b.x, b.y, b.b, b.h, r * 2f, r * 2f) else Rectangle2D.Float(b.x, b.y, b.b, b.h)
                malen(form, b.fuell, b.rand, b.randBreite, false)
            }
            is SeitenLinie -> { g.color = Color(b.farbe); strich(b.breite, b.gestrichelt); g.draw(Line2D.Float(b.x1, b.y1, b.x2, b.y2)) }
            is SeitenText -> {
                val font = Font("SansSerif", if (b.fett) Font.BOLD else Font.PLAIN, 1).deriveFont(b.groesse)
                g.font = font
                g.color = Color(b.farbe)
                val soll = ExportSchrift.breite(b.text, b.groesse, b.fett).toDouble()
                val ist = font.getStringBounds(b.text, g.fontRenderContext).width
                val eng = ist > soll && soll > 0.0
                val breite = if (eng) soll else ist
                val x = when (b.aus) {
                    SeitenAusrichtung.LINKS -> b.x.toDouble()
                    SeitenAusrichtung.MITTE -> b.x - breite / 2.0
                    SeitenAusrichtung.RECHTS -> b.x - breite
                }
                if (eng) {
                    val alt = g.transform
                    g.translate(x, b.y.toDouble())
                    g.scale(soll / ist, 1.0)
                    g.drawString(b.text, 0f, 0f)
                    g.transform = alt
                } else g.drawString(b.text, x.toFloat(), b.y)
            }
            is SeitenPfad -> {
                if (b.punkte.size < 4) continue
                val p = GeneralPath()
                var i = 0
                while (i + 1 < b.punkte.size) {
                    if (i == 0) p.moveTo(b.punkte[i], b.punkte[i + 1]) else p.lineTo(b.punkte[i], b.punkte[i + 1])
                    i += 2
                }
                if (b.geschlossen) p.closePath()
                malen(p, b.fuell, b.rand, b.randBreite, b.gestrichelt)
            }
            is SeitenKreis -> malen(Ellipse2D.Float(b.cx - b.r, b.cy - b.r, b.r * 2f, b.r * 2f), b.fuell, b.rand, b.randBreite, false)
        }
    }
    g.dispose()
    val aus = ByteArrayOutputStream()
    if (ImageIO.write(bild, "png", aus)) aus.toByteArray() else null
}.getOrNull()

// Datei sichern mit dem Datei-Dialog des Systems. inhalt wird erst nach der Wahl des Ziels gelesen; fertig bekommt, ob das
// Schreiben geklappt hat. Ein Abbruch meldet nichts.
@Composable
fun rememberSpeichernBytes(inhalt: () -> ByteArray?, mime: String, fertig: (ok: Boolean) -> Unit): (dateiname: String) -> Unit {
    val daten by rememberUpdatedState(inhalt)
    val ende by rememberUpdatedState(fertig)
    return { name ->
        val dialog = FileDialog(hauptfenster, ExportTexte.t("symbol"), FileDialog.SAVE).apply { file = name }
        dialog.isVisible = true
        val datei = dialog.file?.let { File(dialog.directory, it) }
        if (datei != null) {
            val bytes = daten()
            ende(bytes != null && runCatching { datei.writeBytes(bytes) }.isSuccess)
        }
    }
}
