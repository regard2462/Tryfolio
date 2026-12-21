package app.tryfolio.engine

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Map section around a chokepoint (sheet „Engpass“): the same orthographic view as in the globe, only zoomed in closely.
// Computes bounding box, radius, label anchors and placement of names without a UI.
object EngpassAusschnitt {
    // Width to height of the image
    const val SEITENVERHAELTNIS = 1.5f
    const val STANDARD_HALB_GRAD = 5.0

    // Half width of the section in degrees of arc (from center to edge), depending on the size of the strait
    private val HALB_GRAD = mapOf(
        "chokepoint6" to 5.0, "chokepoint4" to 5.0, "chokepoint1" to 4.0, "chokepoint2" to 3.5, "chokepoint5" to 6.0,
        "chokepoint11" to 6.0, "chokepoint3" to 3.5, "chokepoint8" to 4.0, "chokepoint7" to 9.0, "chokepoint9" to 4.0,
        "chokepoint10" to 3.5, "chokepoint28" to 4.5, "chokepoint12" to 5.0, "chokepoint14" to 6.0, "chokepoint17" to 6.0,
        "chokepoint13" to 4.0, "chokepoint15" to 4.0, "chokepoint19" to 4.0, "chokepoint20" to 6.0, "chokepoint16" to 5.0,
        "chokepoint25" to 4.0, "chokepoint27" to 4.0, "chokepoint18" to 6.0, "chokepoint22" to 5.0, "chokepoint23" to 4.0,
        "chokepoint24" to 4.0, "chokepoint21" to 7.0, "chokepoint26" to 7.0,
    )

    fun halfDegrees(id: String): Double = HALB_GRAD[id] ?: STANDARD_HALB_GRAD

    // Bounding box in degrees: center, half extent in longitude and latitude. The longitude is stretched with the latitude of the
    // place (a degree of longitude is shorter there); it runs beyond 180 degrees so that the box does not split.
    class Rahmen(val lon: Double, val lat: Double, val halbLon: Double, val halbLat: Double) {
        val minLon: Double get() = lon - halbLon
        val maxLon: Double get() = lon + halbLon
        val minLat: Double get() = lat - halbLat
        val maxLat: Double get() = lat + halbLat

        fun containsAny(l: Double, b: Double): Boolean {
            if (b < minLat || b > maxLat) return false
            return longitudeOverlaps(l, l)
        }

        // Does the range (von, bis) in longitude and latitude lie wholly or partly inside the box? Longitudes also shifted by 360 degrees.
        fun intersects(vonLon: Double, bisLon: Double, vonLat: Double, bisLat: Double): Boolean =
            bisLat >= minLat && vonLat <= maxLat && longitudeOverlaps(vonLon, bisLon)

        private fun longitudeOverlaps(von: Double, bis: Double): Boolean {
            for (v in doubleArrayOf(-360.0, 0.0, 360.0)) if (bis + v >= minLon && von + v <= maxLon) return true
            return false
        }
    }

    // Width of the image in pixels and half width in degrees of arc: radius of the sphere so that the edge reaches exactly that far.
    fun radius(breite: Float, halbGrad: Double): Float = breite / 2f / sin(Math.toRadians(halbGrad.coerceIn(0.5, 60.0))).toFloat()

    // Half height in degrees of arc at this width and aspect ratio
    fun halfHeightDegrees(halbGrad: Double, seitenverhaeltnis: Float = SEITENVERHAELTNIS): Double {
        val s = sin(Math.toRadians(halbGrad.coerceIn(0.5, 60.0))) / seitenverhaeltnis
        return Math.toDegrees(asin(s.coerceIn(0.0, 1.0)))
    }

    fun frameOf(s: Engpaesse.Stelle, seitenverhaeltnis: Float = SEITENVERHAELTNIS): Rahmen {
        val halb = halfDegrees(s.id)
        val dehnung = 1.0 / max(0.2, cos(Math.toRadians(s.lat)))
        return Rahmen(s.lon, s.lat, min(halb * dehnung, 180.0), halfHeightDegrees(halb, seitenverhaeltnis))
    }

    // View of the chokepoint: center in the image, radius by width. Return value: the box in degrees.
    fun viewFor(s: Engpaesse.Stelle, breite: Float, hoehe: Float, a: GlobusAnsicht): Rahmen {
        val r = radius(breite, halfDegrees(s.id))
        a.setValueOf(s.lon, s.lat, breite / 2f, hoehe / 2f, r)
        return frameOf(s, breite / hoehe)
    }

    // Does the country touch the box? Rough selection via the outline boxes of the rings so that only nearby countries are drawn.
    fun touchesFrame(l: GlobusLand, r: Rahmen): Boolean {
        for (ring in l.ringe) if (r.intersects(ring.minLon.toDouble(), ring.maxLon.toDouble(), ring.minLat.toDouble(), ring.maxLat.toDouble())) return true
        return false
    }

    // A name in the image: center (x, y) and size in pixels, vorrang for the states on the chokepoint
    class Name(val land: GlobusLand, val x: Float, val y: Float, val vorrang: Boolean)

    // Anchor point of a country in the image (pixels): center of the visible part. The points of all rings with at least one point in the
    // image are pulled to the image edge; the center of the box around them lies where the country sits in the image. If it does
    // not lie on the country, the centroid of the outline points in the image applies. null if no point lies in the image.
    fun labelAnchor(l: GlobusLand, a: GlobusAnsicht, breite: Float, hoehe: Float): FloatArray? {
        var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        var sx = 0.0; var sy = 0.0; var n = 0
        for (ring in l.ringe) {
            val v = ring.vek
            var drin = false
            var i = 0
            while (i < v.size) {
                if (a.projectedDepth(v[i], v[i + 1], v[i + 2]) > 0f) {
                    val px = a.px(v[i], v[i + 1], v[i + 2]); val py = a.py(v[i], v[i + 1], v[i + 2])
                    if (px in 0f..breite && py in 0f..hoehe) { drin = true; sx += px; sy += py; n++ }
                }
                i += 3
            }
            if (!drin) continue
            i = 0
            while (i < v.size) {
                if (a.projectedDepth(v[i], v[i + 1], v[i + 2]) > 0f) {
                    val px = a.px(v[i], v[i + 1], v[i + 2]).coerceIn(0f, breite); val py = a.py(v[i], v[i + 1], v[i + 2]).coerceIn(0f, hoehe)
                    if (px < x0) x0 = px
                    if (px > x1) x1 = px
                    if (py < y0) y0 = py
                    if (py > y1) y1 = py
                }
                i += 3
            }
        }
        if (n == 0) return null
        val mitte = floatArrayOf((x0 + x1) / 2f, (y0 + y1) / 2f)
        val tmp = DoubleArray(2)
        if (a.unprojectFromScreen(mitte[0], mitte[1], tmp) && l.containsAny(tmp[0], tmp[1])) return mitte
        return floatArrayOf((sx / n).toFloat(), (sy / n).toFloat())
    }

    // Names of the countries in the image: states on the chokepoint first, then the others by number of outline points in the image.
    fun namesOf(karte: GlobusKarte, s: Engpaesse.Stelle, a: GlobusAnsicht, breite: Float, hoehe: Float, rahmen: Rahmen): List<Name> {
        val aus = ArrayList<Pair<Name, Int>>()
        for (l in karte.laender) {
            if (!touchesFrame(l, rahmen)) continue
            val an = labelAnchor(l, a, breite, hoehe) ?: continue
            val vorrang = karte.mainTerritory(l).a3 in s.anrainer
            aus += Name(l, an[0], an[1], vorrang) to l.ringe.sumOf { it.lonLat.size }
        }
        return aus.sortedWith(compareByDescending<Pair<Name, Int>> { it.first.vorrang }.thenByDescending { it.second }).map { it.first }
    }

    // A text to be placed: center and size in pixels
    class Platz(val x: Float, val y: Float, val w: Float, val h: Float, val vorrang: Boolean)

    // Places texts one after the other in the image (breite x hoehe) with distance `luft` to already placed ones and to the blocked areas
    // (box x0, y0, x1, y1). A text with priority moves vertically until it is free, the others are dropped on
    // overlap. Every text stays completely in the image. Result per slot: upper left corner or null.
    fun placeAll(plaetze: List<Platz>, sperren: List<FloatArray>, breite: Float, hoehe: Float, luft: Float): List<FloatArray?> {
        val belegt = ArrayList<FloatArray>(sperren)
        val aus = ArrayList<FloatArray?>(plaetze.size)
        for (p in plaetze) {
            if (p.w > breite || p.h > hoehe) { aus += null; continue }
            val x0 = (p.x - p.w / 2f).coerceIn(luft, max(luft, breite - p.w - luft))
            var gesetzt: FloatArray? = null
            val schritte = if (p.vorrang) intArrayOf(0, 1, -1, 2, -2, 3, -3) else intArrayOf(0)
            for (k in schritte) {
                val y0 = (p.y - p.h / 2f + k * (p.h + luft)).coerceIn(luft, max(luft, hoehe - p.h - luft))
                if (belegt.none { isCovered(x0, y0, p.w, p.h, it, luft) }) { gesetzt = floatArrayOf(x0, y0); break }
            }
            if (gesetzt != null) belegt += floatArrayOf(gesetzt[0], gesetzt[1], gesetzt[0] + p.w, gesetzt[1] + p.h)
            aus += gesetzt
        }
        return aus
    }

    private fun isCovered(x0: Float, y0: Float, w: Float, h: Float, b: FloatArray, luft: Float): Boolean =
        x0 - luft < b[2] && x0 + w + luft > b[0] && y0 - luft < b[3] && y0 + h + luft > b[1]
}
