package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Org chart as graphic (0.80): model of nodes and edges and the arrangement as a classic tree from top to bottom.
// Pure calculation layer without UI: the sizes of the boxes come from outside (measured font), the arrangement delivers
// positions of the boxes and right-angled paths. All paths run outside the boxes: in the gaps between the levels
// (busbar, lanes), sideways in channels outside the drawing or between two neighboring boxes of one level.
object OrgGrafik {

    enum class KnotenArt { NORMAL, HERVOR, GRUPPE, WEITERE }

    // gestrichelt (dashed): control and election; pfeil (arrow): the direction counts (mere membership has no arrowhead)
    enum class KantenArt(val gestrichelt: Boolean, val pfeil: Boolean) {
        FUEHRT(false, true), WAEHLT(true, true), KONTROLLIERT(true, true), GEHOERT(false, false), ANTEIL(false, true),
    }

    enum class InfoArt { FIRMA, PERSON, INSTITUTION }

    // What a tap on a box or a row in it does
    sealed interface Ziel {
        class Person(val name: String, val qid: String) : Ziel
        class Wert(val symbol: String) : Ziel
        class Firma(val name: String) : Ziel
        class Web(val url: String) : Ziel
        // Info sheet for a box without its own sheet (subsidiary, person without entry, body, authority): Wikipedia summary via
        // the name, plus the references. land: name of the country in German and English (ambiguous cases like "Supreme Court"), url: website
        // of the body, unter: line below the name (office, type), verband: name and address of the association (BIS, IOSCO)
        class Info(
            val name: String, val art: InfoArt, val landDe: String = "", val landEn: String = "", val url: String? = null, val unter: String? = null,
            val lei: String = "", val qid: String = "", val verband: Pair<String, String>? = null,
            // landA2: ISO alpha-2 of the country; firma: company of a person without Wikidata ID (search via name and company)
            val landA2: String = "", val firma: String = "",
        ) : Ziel
        // Expand and collapse group or list; schluessel is in the set of opened keys
        class Umschalten(val schluessel: String) : Ziel
    }

    class Zeile(val text: String, val unter: String? = null, val ziel: Ziel? = null)

    class Knoten(
        val id: String, val titel: String, val unter: String? = null, val zeilen: List<Zeile> = emptyList(),
        val art: KnotenArt = KnotenArt.NORMAL, val ziel: Ziel? = null, val offen: Boolean = false, val warnung: Boolean = false,
    )

    // haupt: edge of the tree (each node has at most one main edge to its parent node). All other edges run
    // via the lanes between the levels. von and nach give the direction of the arrow.
    class Kante(val von: String, val nach: String, val art: KantenArt, val text: String? = null, val haupt: Boolean = true)

    // wurzelUnten: the root is at the bottom (owners on top, company below); the main edges then go from the children to the root
    class Modell(val knoten: List<Knoten>, val kanten: List<Kante>, val wurzelUnten: Boolean = false)

    // ------------------------------------------------------------ Arrangement

    class Groesse(val b: Float, val h: Float)

    // Distances in pixels: seite between subtrees, bus busbar below the box, stub shortest segment before the
    // child, lane distance of the lanes, kanal distance of the side channels, anschluss offset of several connections on one edge,
    // luft small distance around labels
    class Mass(val seite: Float, val bus: Float, val stub: Float, val lane: Float, val kanal: Float, val anschluss: Float, val luft: Float) {
        companion object {
            fun forItem(dichte: Float) = Mass(28f * dichte, 14f * dichte, 26f * dichte, 14f * dichte, 16f * dichte, 10f * dichte, 4f * dichte)
        }
    }

    class Pt(val x: Float, val y: Float)

    class Kasten(val id: String, val x: Float, val y: Float, val b: Float, val h: Float) {
        val cx: Float get() = x + b / 2f
        val cy: Float get() = y + h / 2f
        fun containsAny(px: Float, py: Float): Boolean = px >= x && px <= x + b && py >= y && py <= y + h
    }

    // lb 0: no label. The label sits with its center (lx, ly) on the path.
    class Pfad(val index: Int, val kante: Kante, val punkte: List<Pt>, val lx: Float, val ly: Float, val lb: Float, val lh: Float) {
        val beschriftet: Boolean get() = lb > 0f
    }

    class Anordnung(val kaesten: Map<String, Kasten>, val pfade: List<Pfad>, val links: Float, val oben: Float, val rechts: Float, val unten: Float) {
        fun boxAt(px: Float, py: Float): Kasten? = kaesten.values.lastOrNull { it.containsAny(px, py) }
    }

    private const val EPS = 0.01f

    private fun smoothed(p: List<Pt>): List<Pt> {
        val a = ArrayList<Pt>()
        for (q in p) if (a.isEmpty() || abs(a.last().x - q.x) > EPS || abs(a.last().y - q.y) > EPS) a += q
        var i = 1
        while (i < a.size - 1) {
            val p0 = a[i - 1]; val p1 = a[i]; val p2 = a[i + 1]
            val senkrecht = abs(p0.x - p1.x) < EPS && abs(p1.x - p2.x) < EPS
            val waagrecht = abs(p0.y - p1.y) < EPS && abs(p1.y - p2.y) < EPS
            if (senkrecht || waagrecht) a.removeAt(i) else i++
        }
        return a
    }

    private const val DIREKT = 0
    private const val UKEHR = 1
    private const val NACHBAR = 2
    private const val KANAL = 3

    // labels: size of the label per index of the edge (missing: without label)
    fun arrange(m: Modell, groessen: Map<String, Groesse>, labels: Map<Int, Groesse>, a: Mass): Anordnung {
        val knoten = m.knoten.distinctBy { it.id }
        if (knoten.isEmpty()) return Anordnung(emptyMap(), emptyList(), 0f, 0f, 0f, 0f)
        val ids = knoten.map { it.id }.toSet()
        fun gr(id: String): Groesse = groessen[id] ?: Groesse(96f, 40f)

        // ---- Tree from the main edges
        val eltern = HashMap<String, String>()
        val haupt = HashSet<Int>()
        fun isAncestor(wer: String, ab: String): Boolean {
            var c: String? = ab
            var n = 0
            while (c != null && n++ <= ids.size) { if (c == wer) return true; c = eltern[c] }
            return false
        }
        m.kanten.forEachIndexed { i, k ->
            if (!k.haupt) return@forEachIndexed
            val e = if (m.wurzelUnten) k.nach else k.von
            val c = if (m.wurzelUnten) k.von else k.nach
            if (e !in ids || c !in ids || e == c || c in eltern || isAncestor(c, e)) return@forEachIndexed
            eltern[c] = e
            haupt += i
        }
        val kinder = HashMap<String, MutableList<String>>()
        for (n in knoten) eltern[n.id]?.let { kinder.getOrPut(it) { ArrayList() } += n.id }
        val wurzeln = knoten.filter { it.id !in eltern }.map { it.id }

        val tiefe = HashMap<String, Int>()
        fun assignDepths(id: String, t: Int) {
            tiefe[id] = t
            for (k in kinder[id].orEmpty()) assignDepths(k, t + 1)
        }
        for (w in wurzeln) assignDepths(w, 0)
        val maxT = tiefe.values.maxOrNull() ?: 0
        val zeilen = maxT + 1
        fun seriesOf(id: String): Int = if (m.wurzelUnten) maxT - tiefe.getValue(id) else tiefe.getValue(id)

        fun labelSize(i: Int): Groesse? = labels[i]?.takeIf { it.b > 0f && it.h > 0f && m.kanten[i].text?.isNotBlank() == true }
        // Label of the tree edge sits at the child: its slot is at least as wide as the label, otherwise the
        // labels of adjacent siblings lie on top of each other
        val labelPlatz = HashMap<String, Float>()
        for (i in haupt) {
            val k = m.kanten[i]
            val c = if (m.wurzelUnten) k.von else k.nach
            labelSize(i)?.let { labelPlatz[c] = it.b + 2f * a.luft }
        }

        // ---- Width of the subtrees and horizontal positions
        val teilBreite = HashMap<String, Float>()
        fun childrenWidth(id: String): Float {
            val ks = kinder[id].orEmpty()
            if (ks.isEmpty()) return 0f
            var s = a.seite * (ks.size - 1)
            for (k in ks) s += teilBreite.getValue(k)
            return s
        }
        fun assignWidths(id: String) {
            for (k in kinder[id].orEmpty()) assignWidths(k)
            teilBreite[id] = max(max(gr(id).b, labelPlatz[id] ?: 0f), childrenWidth(id))
        }
        for (w in wurzeln) assignWidths(w)
        val mitte = HashMap<String, Float>()
        fun placeFor(id: String, links: Float) {
            val w = teilBreite.getValue(id)
            mitte[id] = links + w / 2f
            val ks = kinder[id].orEmpty()
            var x = links + (w - childrenWidth(id)) / 2f
            for (k in ks) { placeFor(k, x); x += teilBreite.getValue(k) + a.seite }
        }
        var x0 = 0f
        for (w in wurzeln) { placeFor(w, x0); x0 += teilBreite.getValue(w) + 2f * a.seite }

        val reihenHoehe = FloatArray(zeilen)
        for (n in knoten) { val r = seriesOf(n.id); reihenHoehe[r] = max(reihenHoehe[r], gr(n.id).h) }
        val inReihe = knoten.groupBy { seriesOf(it.id) }.mapValues { (_, l) -> l.sortedBy { mitte.getValue(it.id) }.map { it.id } }

        // ---- Classify edges
        class E(val i: Int, val k: Kante, val baum: Boolean)
        val es = m.kanten.withIndex().filter { (_, k) -> k.von in ids && k.nach in ids && k.von != k.nach }.map { E(it.index, it.value, it.index in haupt) }
        val fall = HashMap<Int, Int>()
        val bahn = HashMap<Int, IntArray>()        // per edge the lane numbers (one or two), ordered by gap
        val luecke = HashMap<Int, IntArray>()
        val bahnen = IntArray(zeilen + 1)
        val baumLabelH = FloatArray(zeilen + 1)
        var extraLabelH = 0f
        for (e in es) {
            val l = labelSize(e.i)
            val rv = seriesOf(e.k.von); val rn = seriesOf(e.k.nach)
            if (e.baum) {
                val j = max(rv, rn)
                if (l != null) baumLabelH[j] = max(baumLabelH[j], l.h)
                continue
            }
            if (l != null) extraLabelH = max(extraLabelH, l.h)
            val f = when {
                rv == rn -> {
                    val reihenListe = inReihe.getValue(rv)
                    val iv = reihenListe.indexOf(e.k.von); val inn = reihenListe.indexOf(e.k.nach)
                    var direkt = abs(iv - inn) == 1
                    if (direkt && l != null) {
                        val links = if (iv < inn) e.k.von else e.k.nach
                        val rechts = if (iv < inn) e.k.nach else e.k.von
                        val raum = (mitte.getValue(rechts) - gr(rechts).b / 2f) - (mitte.getValue(links) + gr(links).b / 2f)
                        direkt = raum >= l.b + 2f * a.luft
                    }
                    if (direkt) DIREKT else UKEHR
                }
                abs(rv - rn) == 1 -> NACHBAR
                else -> KANAL
            }
            fall[e.i] = f
            when (f) {
                NACHBAR -> { val j = max(rv, rn); luecke[e.i] = intArrayOf(j); bahn[e.i] = intArrayOf(bahnen[j]++) }
                UKEHR -> { luecke[e.i] = intArrayOf(rv); bahn[e.i] = intArrayOf(bahnen[rv]++) }
                KANAL -> {
                    val runter = rn > rv
                    val jv = if (runter) rv + 1 else rv
                    val jn = if (runter) rn else rn + 1
                    luecke[e.i] = intArrayOf(jv, jn)
                    bahn[e.i] = intArrayOf(bahnen[jv]++, bahnen[jn]++)
                }
            }
        }
        val bahnAbstand = max(a.lane, if (extraLabelH > 0f) extraLabelH + 2f * a.luft else 0f)

        // ---- Vertical measurements: gaps between the levels
        val lueckenHoehe = FloatArray(zeilen + 1)
        // Space for the labels of the tree edges and the piece of line before the box
        fun zone(j: Int) = max(a.stub, baumLabelH[j] + 2f * a.luft)
        for (j in 0..zeilen) {
            lueckenHoehe[j] = if (j == 0 || j == zeilen) {
                if (bahnen[j] == 0) 0f else bahnen[j] * bahnAbstand + 2f * a.bus
            } else if (m.wurzelUnten) zone(j) + bahnen[j] * bahnAbstand + a.bus
            else a.bus + bahnen[j] * bahnAbstand + zone(j)
        }
        val lueckeOben = FloatArray(zeilen + 1)
        val reiheOben = FloatArray(zeilen)
        var y = 0f
        for (j in 0..zeilen) {
            lueckeOben[j] = y
            y += lueckenHoehe[j]
            if (j < zeilen) { reiheOben[j] = y; y += reihenHoehe[j] }
        }
        // Root at the bottom: labels of the children on top, then the lanes, the busbar sits at the bottom near the root
        fun laneY(j: Int, k: Int): Float =
            if (j == 0 || j == zeilen) lueckeOben[j] + a.bus + k * bahnAbstand
            else if (m.wurzelUnten) lueckeOben[j] + zone(j) + k * bahnAbstand
            else lueckeOben[j] + a.bus + (k + 1) * bahnAbstand

        val kaesten = LinkedHashMap<String, Kasten>()
        for (n in knoten) {
            val g = gr(n.id)
            val r = seriesOf(n.id)
            kaesten[n.id] = Kasten(n.id, mitte.getValue(n.id) - g.b / 2f, reiheOben[r] + (reihenHoehe[r] - g.h) / 2f, g.b, g.h)
        }
        val inhaltLinks = kaesten.values.minOf { it.x }
        val inhaltRechts = kaesten.values.maxOf { it.x + it.b }

        // ---- Paths
        val anschlussZahl = HashMap<String, Int>()
        fun connectionPoint(id: String, oben: Boolean): Float {
            val k = kaesten.getValue(id)
            val n = anschlussZahl.getOrPut(id + if (oben) "|o" else "|u") { 0 }
            anschlussZahl[id + if (oben) "|o" else "|u"] = n + 1
            val betrag = (n / 2 + 1) * a.anschluss
            val grenze = max(0f, k.b / 2f - 6f)
            return k.cx + min(betrag, grenze) * (if (n % 2 == 0) 1f else -1f)
        }
        var kanalLinks = 0
        var kanalRechts = 0
        val pfade = ArrayList<Pfad>()
        for (e in es) {
            val von = kaesten.getValue(e.k.von); val nach = kaesten.getValue(e.k.nach)
            val l = labelSize(e.i)
            val pt: List<Pt>
            var lx = 0f; var ly = 0f
            if (e.baum) {
                val oberer = if (seriesOf(e.k.von) < seriesOf(e.k.nach)) von else nach
                val unterer = if (oberer === von) nach else von
                val j = max(seriesOf(e.k.von), seriesOf(e.k.nach))
                val busY = if (m.wurzelUnten) lueckeOben[j] + lueckenHoehe[j] - a.bus else lueckeOben[j] + a.bus
                val roh = listOf(Pt(oberer.cx, oberer.y + oberer.h), Pt(oberer.cx, busY), Pt(unterer.cx, busY), Pt(unterer.cx, unterer.y))
                pt = smoothed(if (oberer === von) roh else roh.reversed())
                // The label sits on the vertical piece at the child (never at the root, where all siblings come together)
                if (l != null) {
                    if (m.wurzelUnten) { lx = oberer.cx; ly = lueckeOben[j] + a.luft + l.h / 2f }
                    else { lx = unterer.cx; ly = lueckeOben[j] + lueckenHoehe[j] - a.luft - l.h / 2f }
                }
            } else when (fall.getValue(e.i)) {
                DIREKT -> {
                    val vonLinks = von.cx < nach.cx
                    val xv = if (vonLinks) von.x + von.b else von.x
                    val xn = if (vonLinks) nach.x else nach.x + nach.b
                    val xm = (xv + xn) / 2f
                    pt = smoothed(listOf(Pt(xv, von.cy), Pt(xm, von.cy), Pt(xm, nach.cy), Pt(xn, nach.cy)))
                    if (l != null) { lx = xm; ly = (von.cy + nach.cy) / 2f }
                }
                UKEHR -> {
                    val j = luecke.getValue(e.i)[0]
                    val by = laneY(j, bahn.getValue(e.i)[0])
                    val xv = connectionPoint(e.k.von, true); val xn = connectionPoint(e.k.nach, true)
                    pt = smoothed(listOf(Pt(xv, von.y), Pt(xv, by), Pt(xn, by), Pt(xn, nach.y)))
                    if (l != null) { lx = (xv + xn) / 2f; ly = by }
                }
                NACHBAR -> {
                    val j = luecke.getValue(e.i)[0]
                    val by = laneY(j, bahn.getValue(e.i)[0])
                    val runter = seriesOf(e.k.nach) > seriesOf(e.k.von)
                    val xv = connectionPoint(e.k.von, !runter); val xn = connectionPoint(e.k.nach, runter)
                    val yv = if (runter) von.y + von.h else von.y
                    val yn = if (runter) nach.y else nach.y + nach.h
                    pt = smoothed(listOf(Pt(xv, yv), Pt(xv, by), Pt(xn, by), Pt(xn, yn)))
                    if (l != null) { lx = (xv + xn) / 2f; ly = by }
                }
                else -> {
                    val lk = luecke.getValue(e.i); val bk = bahn.getValue(e.i)
                    val runter = seriesOf(e.k.nach) > seriesOf(e.k.von)
                    val byV = laneY(lk[0], bk[0]); val byN = laneY(lk[1], bk[1])
                    val xv = connectionPoint(e.k.von, !runter); val xn = connectionPoint(e.k.nach, runter)
                    val yv = if (runter) von.y + von.h else von.y
                    val yn = if (runter) nach.y else nach.y + nach.h
                    val rechts = (xv + xn) / 2f >= (inhaltLinks + inhaltRechts) / 2f
                    val kx = if (rechts) inhaltRechts + a.kanal * (1 + kanalRechts++) else inhaltLinks - a.kanal * (1 + kanalLinks++)
                    pt = smoothed(listOf(Pt(xv, yv), Pt(xv, byV), Pt(kx, byV), Pt(kx, byN), Pt(xn, byN), Pt(xn, yn)))
                    if (l != null) { lx = (xv + kx) / 2f; ly = byV }
                }
            }
            pfade += Pfad(e.i, e.k, pt, lx, ly, l?.b ?: 0f, l?.h ?: 0f)
        }

        // ---- Extent
        var l0 = inhaltLinks; var r0 = inhaltRechts
        var o0 = kaesten.values.minOf { it.y }; var u0 = kaesten.values.maxOf { it.y + it.h }
        for (p in pfade) {
            for (q in p.punkte) { l0 = min(l0, q.x); r0 = max(r0, q.x); o0 = min(o0, q.y); u0 = max(u0, q.y) }
            if (p.beschriftet) {
                l0 = min(l0, p.lx - p.lb / 2f); r0 = max(r0, p.lx + p.lb / 2f)
                o0 = min(o0, p.ly - p.lh / 2f); u0 = max(u0, p.ly + p.lh / 2f)
            }
        }
        return Anordnung(kaesten, pfade, l0, o0, r0, u0)
    }
}
