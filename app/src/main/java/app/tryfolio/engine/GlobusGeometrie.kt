package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

// Geometry of the globe without UI (since 0.69): outlines from assets/globus/laender.json, orthographic
// projection, hit test. Compose rendering and widget image use the same code.

// A ring on the sphere: longitude and latitude in degrees (for the hit test) and the densified points as
// unit vectors x, y, z (for drawing), plus the smallest cap around all points.
class GlobusRing(val lonLat: FloatArray, val vek: FloatArray) {
    val minLon: Float
    val maxLon: Float
    val minLat: Float
    val maxLat: Float

    init {
        var a = Float.MAX_VALUE; var b = -Float.MAX_VALUE; var c = Float.MAX_VALUE; var d = -Float.MAX_VALUE
        var i = 0
        while (i < lonLat.size) {
            val x = lonLat[i]; val y = lonLat[i + 1]
            if (x < a) a = x
            if (x > b) b = x
            if (y < c) c = y
            if (y > d) d = y
            i += 2
        }
        minLon = a; maxLon = b; minLat = c; maxLat = d
    }

    // Even-odd rule in the plane of longitude and latitude.
    fun containsAny(lon: Double, lat: Double): Boolean {
        if (lon < minLon || lon > maxLon || lat < minLat || lat > maxLat) return false
        var innen = false
        val n = lonLat.size / 2
        var k = n - 1
        for (i in 0 until n) {
            val xi = lonLat[i * 2]; val yi = lonLat[i * 2 + 1]
            val xk = lonLat[k * 2]; val yk = lonLat[k * 2 + 1]
            if ((yi > lat) != (yk > lat) && lon < (xk - xi) * (lat - yi) / (yk - yi) + xi) innen = !innen
            k = i
        }
        return innen
    }
}

// A line (arc) as vectors, with a cap for quick culling.
class GlobusLinie(val vek: FloatArray) {
    val kappe = GlobusKappe.von(vek)
}

// Centre (unit vector) and half opening angle (as sine) around a set of points.
class GlobusKappe(val x: Float, val y: Float, val z: Float, val sinR: Float) {
    // Can any point of the set be visible from the centre (fx, fy, fz)?
    fun isShown(fx: Float, fy: Float, fz: Float): Boolean = x * fx + y * fy + z * fz > -sinR

    companion object {
        fun von(vek: FloatArray): GlobusKappe {
            var sx = 0.0; var sy = 0.0; var sz = 0.0
            var i = 0
            while (i < vek.size) { sx += vek[i]; sy += vek[i + 1]; sz += vek[i + 2]; i += 3 }
            val l = sqrt(sx * sx + sy * sy + sz * sz)
            // If the points surround the sphere evenly, there is no centre: never cull
            if (l < 1e-6) return GlobusKappe(0f, 0f, 1f, 2f)
            val mx = sx / l; val my = sy / l; val mz = sz / l
            var kleinster = 1.0
            i = 0
            while (i < vek.size) {
                val d = mx * vek[i] + my * vek[i + 1] + mz * vek[i + 2]
                if (d < kleinster) kleinster = d
                i += 3
            }
            val winkel = acos(kleinster.coerceIn(-1.0, 1.0)) + 0.01
            // from a quarter circle of opening on there is nothing left to cull
            return GlobusKappe(mx.toFloat(), my.toFloat(), mz.toFloat(), if (winkel >= Math.PI / 2) 2f else sin(winkel).toFloat())
        }
    }
}

class GlobusLand(
    val a2: String,
    val a3: String,
    val de: String,
    val en: String,
    // All rings of all polygons, even-odd fill rule
    val ringe: Array<GlobusRing>,
    // Per polygon the range in `ringe` (from, to exclusive), for the hit test with holes
    val teile: IntArray,
) {
    val kappe: GlobusKappe = GlobusKappe.von(FloatArray(ringe.sumOf { it.vek.size }).also { alle ->
        var p = 0
        for (r in ringe) { r.vek.copyInto(alle, p); p += r.vek.size }
    })

    fun name(deutsch: Boolean): String = if (deutsch) de else en

    fun containsAny(lon: Double, lat: Double): Boolean {
        var t = 0
        while (t < teile.size) {
            val von = teile[t]; val bis = teile[t + 1]
            var innen = false
            for (i in von until bis) if (ringe[i].containsAny(lon, lat)) innen = !innen
            if (innen) return true
            t += 2
        }
        return false
    }
}

class GlobusKarte(val laender: List<GlobusLand>, val linien: List<GlobusLinie>) {
    // If several areas share one code (Brazil and an island, Australia and its external territories), the
    // main area stands for the code: the one with the most vertices.
    private val nachA3 = mainTerritories(laender) { it.a3 }
    private val nachA2 = mainTerritories(laender.filter { it.a2.isNotEmpty() }) { it.a2 }

    fun landByA3(code: String): GlobusLand? = nachA3[code]
    fun landByA2(code: String): GlobusLand? = nachA2[code]

    // The country that an area represents on the map: for a shared code the main area, otherwise the area itself.
    fun mainTerritory(land: GlobusLand): GlobusLand = nachA3[land.a3] ?: land

    private fun mainTerritories(liste: List<GlobusLand>, kuerzel: (GlobusLand) -> String): Map<String, GlobusLand> =
        liste.groupBy(kuerzel).mapValues { (_, gebiete) -> gebiete.maxByOrNull { g -> g.ringe.sumOf { it.lonLat.size } }!! }

    // The country at a location; otherwise the nearest country whose outline lies within toleranzGrad (small
    // states and islands cannot be hit precisely with a finger). Secondary areas of a country return the main country.
    fun landAt(lon: Double, lat: Double, toleranzGrad: Double = 0.0): GlobusLand? = nearestTerritory(lon, lat, toleranzGrad)?.let(::mainTerritory)

    private fun nearestTerritory(lon: Double, lat: Double, toleranzGrad: Double): GlobusLand? {
        for (l in laender) if (l.containsAny(lon, lat)) return l
        if (toleranzGrad <= 0.0) return null
        val bl = Math.toRadians(lat); val bo = Math.toRadians(lon)
        val x = cos(bl) * cos(bo); val y = cos(bl) * sin(bo); val z = sin(bl)
        val grenze = cos(Math.toRadians(toleranzGrad))
        var best: GlobusLand? = null
        var bestD = grenze
        for (l in laender) {
            // Cap: if the location is farther from the centre than radius plus tolerance, nothing can hit
            val k = l.kappe
            if (k.sinR < 1.5f) {
                val d = (k.x * x + k.y * y + k.z * z).toDouble().coerceIn(-1.0, 1.0)
                if (acos(d) > asin(k.sinR.toDouble()) + Math.toRadians(toleranzGrad) + 0.02) continue
            }
            for (r in l.ringe) {
                val v = r.vek
                var i = 0
                while (i < v.size) {
                    val d = v[i] * x + v[i + 1] * y + v[i + 2] * z
                    if (d > bestD) { bestD = d; best = l }
                    i += 3
                }
            }
        }
        return best
    }
}

// View direction and image section: view centre (longitude, latitude) in degrees, centre and radius of the sphere in pixels.
class GlobusAnsicht {
    var fx = 1f; var fy = 0f; var fz = 0f
    var rx = 0f; var ry = 1f
    var ux = 0f; var uy = 0f; var uz = 1f
    var cx = 0f; var cy = 0f; var radius = 1f
    var lon = 0.0; var lat = 0.0

    fun setValueOf(lonGrad: Double, latGrad: Double, mitteX: Float, mitteY: Float, r: Float) {
        lon = lonGrad; lat = latGrad
        val lo = Math.toRadians(lonGrad); val la = Math.toRadians(latGrad)
        fx = (cos(la) * cos(lo)).toFloat(); fy = (cos(la) * sin(lo)).toFloat(); fz = sin(la).toFloat()
        rx = (-sin(lo)).toFloat(); ry = cos(lo).toFloat()
        ux = (-sin(la) * cos(lo)).toFloat(); uy = (-sin(la) * sin(lo)).toFloat(); uz = cos(la).toFloat()
        cx = mitteX; cy = mitteY; radius = r
    }

    fun projectedDepth(x: Float, y: Float, z: Float): Float = fx * x + fy * y + fz * z
    fun px(x: Float, y: Float, z: Float): Float = cx + radius * (rx * x + ry * y)
    fun py(x: Float, y: Float, z: Float): Float = cy - radius * (ux * x + uy * y + uz * z)

    // Screen point of a location (degrees) into aus[0], aus[1]; false if it is on the far side.
    fun projectToScreen(lonGrad: Double, latGrad: Double, aus: FloatArray): Boolean {
        val lo = Math.toRadians(lonGrad); val la = Math.toRadians(latGrad)
        val x = (cos(la) * cos(lo)).toFloat(); val y = (cos(la) * sin(lo)).toFloat(); val z = sin(la).toFloat()
        if (projectedDepth(x, y, z) <= 0.02f) return false
        aus[0] = px(x, y, z); aus[1] = py(x, y, z)
        return true
    }

    // Screen point back onto the sphere: longitude and latitude in degrees into aus[0], aus[1]. false outside the sphere.
    fun unprojectFromScreen(sx: Float, sy: Float, aus: DoubleArray): Boolean {
        val nx = ((sx - cx) / radius).toDouble()
        val ny = (-(sy - cy) / radius).toDouble()
        val r2 = nx * nx + ny * ny
        if (r2 > 1.0) return false
        val nz = sqrt(1.0 - r2)
        val vx = nx * rx + ny * ux + nz * fx
        val vy = nx * ry + ny * uy + nz * fy
        val vz = ny * uz + nz * fz
        aus[0] = Math.toDegrees(atan2(vy, vx))
        aus[1] = Math.toDegrees(asin(vz.coerceIn(-1.0, 1.0)))
        return true
    }
}

// Target for paths: Compose Path, android.graphics.Path or test.
interface GlobusPfad {
    fun nach(x: Float, y: Float)
    fun lineFor(x: Float, y: Float)
    fun closeIt()
}

object GlobusZeichner {

    // Fill area of a country as closed paths of the visible hemisphere. Points behind the edge move onto the
    // edge. minAbstand: points closer than this many pixels to the last one are skipped. false if nothing is visible.
    fun areaOf(land: GlobusLand, a: GlobusAnsicht, pfad: GlobusPfad, minAbstand: Float): Boolean {
        val k = land.kappe
        if (!k.isShown(a.fx, a.fy, a.fz)) return false
        var etwas = false
        for (ring in land.ringe) if (ringPath(ring, a, pfad, minAbstand)) etwas = true
        return etwas
    }

    private fun ringPath(ring: GlobusRing, a: GlobusAnsicht, pfad: GlobusPfad, minAbstand: Float): Boolean {
        val v = ring.vek
        val n = v.size / 3
        var sichtbar = false
        var i = 0
        while (i < n) {
            if (a.projectedDepth(v[i * 3], v[i * 3 + 1], v[i * 3 + 2]) > 0f) { sichtbar = true; break }
            i++
        }
        if (!sichtbar) return false
        val m2 = minAbstand * minAbstand
        var lx = 0f; var ly = 0f
        var erster = true
        for (j in 0 until n) {
            val x = v[j * 3]; val y = v[j * 3 + 1]; val z = v[j * 3 + 2]
            var sx = a.px(x, y, z); var sy = a.py(x, y, z)
            if (a.projectedDepth(x, y, z) <= 0f) {
                val dx = sx - a.cx; val dy = sy - a.cy
                val l = hypot(dx, dy)
                if (l > 1e-4f) { sx = a.cx + dx / l * a.radius; sy = a.cy + dy / l * a.radius }
            }
            if (erster) { pfad.nach(sx, sy); erster = false; lx = sx; ly = sy; continue }
            val ddx = sx - lx; val ddy = sy - ly
            if (ddx * ddx + ddy * ddy < m2 && j != n - 1) continue
            pfad.lineFor(sx, sy); lx = sx; ly = sy
        }
        pfad.closeIt()
        return true
    }

    // Lines of the visible hemisphere; at the edge of the sphere they are clipped exactly.
    fun lineSet(linien: List<GlobusLinie>, a: GlobusAnsicht, pfad: GlobusPfad, minAbstand: Float) {
        val m2 = minAbstand * minAbstand
        for (l in linien) {
            if (!l.kappe.isShown(a.fx, a.fy, a.fz)) continue
            val v = l.vek
            val n = v.size / 3
            var lastD = 0f
            var lastX = 0f; var lastY = 0f; var lastZ = 0f
            var offen = false
            var lx = 0f; var ly = 0f
            for (j in 0 until n) {
                val x = v[j * 3]; val y = v[j * 3 + 1]; val z = v[j * 3 + 2]
                val d = a.projectedDepth(x, y, z)
                if (j > 0 && (d > 0f) != (lastD > 0f)) {
                    // Intersection with the edge: point between the two, put back onto the sphere
                    val t = lastD / (lastD - d)
                    var cx = lastX + t * (x - lastX); var cy = lastY + t * (y - lastY); var cz = lastZ + t * (z - lastZ)
                    val len = sqrt(cx * cx + cy * cy + cz * cz)
                    if (len > 1e-6f) { cx /= len; cy /= len; cz /= len }
                    val sx = a.px(cx, cy, cz); val sy = a.py(cx, cy, cz)
                    if (d > 0f) { pfad.nach(sx, sy); offen = true } else if (offen) pfad.lineFor(sx, sy)
                    lx = sx; ly = sy
                }
                if (d > 0f) {
                    val sx = a.px(x, y, z); val sy = a.py(x, y, z)
                    if (!offen) { pfad.nach(sx, sy); offen = true; lx = sx; ly = sy }
                    else {
                        val dx = sx - lx; val dy = sy - ly
                        if (dx * dx + dy * dy >= m2 || j == n - 1) { pfad.lineFor(sx, sy); lx = sx; ly = sy }
                    }
                } else offen = false
                lastD = d; lastX = x; lastY = y; lastZ = z
            }
        }
    }
}

object GlobusLesen {
    private const val SCHRITT_GRAD = 1.5

    // Reads laender.json (format v 1, see tools/globus for generation): arcs as integers in 1/q degrees, from the
    // second point on differences; countries as [a2, a3, German, English, polygons > rings > arc references], a
    // negative reference ~i means arc i reversed. null for a foreign format.
    // [Memory] The arcs (the main part of the file) are read directly as integers, only the small country list becomes a tree:
    // this saves about two thirds of the intermediate objects compared with a tree for the whole file.
    @Serializable
    private class Datei(val v: Int = 0, val q: Int = 0, val arcs: List<IntArray> = emptyList(), val c: List<JsonArray> = emptyList())

    fun readFrom(text: String): GlobusKarte? = runCatching {
        val w = Json.decodeFromString(Datei.serializer(), text)
        if (w.v != 1 || w.q <= 0) return null
        val q = w.q.toDouble()
        val boegen = w.arcs.map { e ->
            val n = e.size / 2
            val out = FloatArray(n * 2)
            var lon = 0; var lat = 0
            for (i in 0 until n) {
                lon += e[i * 2]; lat += e[i * 2 + 1]
                out[i * 2] = (lon / q).toFloat(); out[i * 2 + 1] = (lat / q).toFloat()
            }
            out
        }
        val linien = boegen.map { GlobusLinie(densify(it, false)) }
        val laender = w.c.map { c ->
            val e = c.jsonArray
            val ringe = ArrayList<GlobusRing>()
            val teile = ArrayList<Int>()
            for (teil in e[4].jsonArray) {
                val von = ringe.size
                for (ring in teil.jsonArray) ringe += ringPath(ring.jsonArray, boegen)
                teile += von; teile += ringe.size
            }
            GlobusLand(
                e[0].jsonPrimitive.content, e[1].jsonPrimitive.content, e[2].jsonPrimitive.content, e[3].jsonPrimitive.content,
                ringe.toTypedArray(), teile.toIntArray(),
            )
        }
        GlobusKarte(laender, linien)
    }.getOrNull()

    private fun ringPath(refs: JsonArray, boegen: List<FloatArray>): GlobusRing {
        var gesamt = 0
        for (r in refs) { val i = r.jsonPrimitive.int; gesamt += boegen[if (i < 0) i.inv() else i].size / 2 }
        val ll = FloatArray(gesamt * 2)
        var j = 0
        for ((k, r) in refs.withIndex()) {
            val i = r.jsonPrimitive.int
            val b = boegen[if (i < 0) i.inv() else i]
            val n = b.size / 2
            for (s in 0 until n) {
                // the common end point of consecutive arcs appears only once
                if (k > 0 && s == 0) continue
                val p = if (i < 0) n - 1 - s else s
                ll[j++] = b[p * 2]; ll[j++] = b[p * 2 + 1]
            }
        }
        val punkte = ll.copyOf(j)
        return GlobusRing(punkte, densify(punkte, true))
    }

    // Split long edges into steps of at most SCHRITT_GRAD (linear in longitude and latitude) so that they run
    // curved on the sphere; result as unit vectors. geschlossen: also the edge from the last to the first point.
    fun densify(lonLat: FloatArray, geschlossen: Boolean): FloatArray {
        val n = lonLat.size / 2
        if (n == 0) return FloatArray(0)
        val kanten = if (geschlossen) n else n - 1
        // [Memory] Count first, then fill: without an intermediate list of Float objects (three per point)
        var punkte = if (geschlossen) 0 else 1
        for (i in 0 until kanten) punkte += partsOf(lonLat, i, n)
        val aus = FloatArray(punkte * 3)
        var p = 0
        fun pointOf(lon: Double, lat: Double) {
            val lo = Math.toRadians(lon); val la = Math.toRadians(lat)
            aus[p++] = (cos(la) * cos(lo)).toFloat(); aus[p++] = (cos(la) * sin(lo)).toFloat(); aus[p++] = sin(la).toFloat()
        }
        for (i in 0 until kanten) {
            val l0 = lonLat[i * 2].toDouble(); val b0 = lonLat[i * 2 + 1].toDouble()
            val k = (i + 1) % n
            var l1 = lonLat[k * 2].toDouble(); val b1 = lonLat[k * 2 + 1].toDouble()
            var dl = l1 - l0
            if (dl > 180) dl -= 360 else if (dl < -180) dl += 360
            l1 = l0 + dl
            val teile = partsOf(lonLat, i, n)
            for (s in 0 until teile) {
                val t = s.toDouble() / teile
                pointOf(l0 + (l1 - l0) * t, b0 + (b1 - b0) * t)
            }
        }
        if (!geschlossen) pointOf(lonLat[(n - 1) * 2].toDouble(), lonLat[(n - 1) * 2 + 1].toDouble())
        return aus
    }

    // Number of segments of edge i (at most SCHRITT_GRAD per segment), as needed by verdichten
    private fun partsOf(lonLat: FloatArray, i: Int, n: Int): Int {
        val l0 = lonLat[i * 2].toDouble(); val b0 = lonLat[i * 2 + 1].toDouble()
        val k = (i + 1) % n
        val l1 = lonLat[k * 2].toDouble(); val b1 = lonLat[k * 2 + 1].toDouble()
        var dl = l1 - l0
        if (dl > 180) dl -= 360 else if (dl < -180) dl += 360
        return max(1, Math.ceil(max(Math.abs(dl), Math.abs(b1 - b0)) / SCHRITT_GRAD).toInt())
    }
}
