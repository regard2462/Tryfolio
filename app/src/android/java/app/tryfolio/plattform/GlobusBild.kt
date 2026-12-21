package app.tryfolio.plattform

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import app.tryfolio.engine.GlobusAnsicht
import app.tryfolio.engine.GlobusFarbe
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.GlobusPalette
import app.tryfolio.engine.GlobusPfad
import app.tryfolio.engine.GlobusZeichner

// Globe as a bitmap, e.g. for a widget. Same geometry and color calculation as the view in the app.
object GlobusBild {

    private class AndroidPfad(val pfad: Path) : GlobusPfad {
        override fun nach(x: Float, y: Float) = pfad.moveTo(x, y)
        override fun lineFor(x: Float, y: Float) = pfad.lineTo(x, y)
        override fun closeIt() = pfad.close()
    }

    // breite, hoehe: pixels of the image; lon, lat: view center in degrees. farbe: ARGB per country (for example
    // GlobusFarbe.farbe with the values of the country), null = country without data. hintergrund: GlobusFarbe.HINTERGRUND or
    // 0 for transparent. fuellung: share of the smaller image side that the sphere fills.
    fun drawIt(
        karte: GlobusKarte, breite: Int, hoehe: Int, lon: Double, lat: Double,
        farbe: (GlobusLand) -> Int?,
        hintergrund: Int = GlobusFarbe.HINTERGRUND,
        fuellung: Float = 0.96f,
        palette: GlobusPalette = GlobusPalette.DUNKEL,
    ): Bitmap {
        val bild = Bitmap.createBitmap(breite.coerceAtLeast(1), hoehe.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bild)
        if (hintergrund != 0) c.drawColor(hintergrund)
        val r = minOf(breite, hoehe) / 2f * fuellung
        val a = GlobusAnsicht()
        a.setValueOf(lon, lat, breite / 2f, hoehe / 2f, r)
        val fuell = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        c.drawCircle(breite / 2f, hoehe / 2f, r, fuell.apply { color = palette.kugel })
        val pfad = Path().apply { fillType = Path.FillType.EVEN_ODD }
        val ziel = AndroidPfad(pfad)
        val mindest = 0.6f
        for (l in karte.laender) {
            pfad.rewind()
            if (!GlobusZeichner.areaOf(l, a, ziel, mindest)) continue
            fuell.color = farbe(l) ?: palette.ohneDaten
            c.drawPath(pfad, fuell)
        }
        val strich = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = maxOf(0.7f, r / 220f)
            color = palette.grenze
            alpha = 190
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        pfad.rewind()
        GlobusZeichner.lineSet(karte.linien, a, ziel, mindest)
        c.drawPath(pfad, strich)
        strich.color = palette.rand; strich.alpha = 255
        c.drawCircle(breite / 2f, hoehe / 2f, r, strich)
        return bild
    }
}
