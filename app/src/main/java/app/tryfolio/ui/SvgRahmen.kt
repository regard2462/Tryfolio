package app.tryfolio.ui

import androidx.compose.ui.graphics.Color
import kotlin.math.max

// Rahmen um jedes SVG-Schaubild: oben Titel und Unterzeile, unten Legende, Hinweise, Quelle, Stand und der dezente Name der App.
// Alles sind einfache Formen (SvgForm) wie beim Netz; die Breite der Texte kommt aus einer Schaetzung (SvgSchrift), damit der
// Rahmen ohne Schriftmessung entsteht und im Test pruefbar ist. Texte brechen an Wortgrenzen um, nichts wird abgeschnitten.

internal object SvgSchrift {
    private const val SCHMAL = "il.,:;'|!jt()[]/  "
    private const val BREIT = "mwMW@%"

    // Breite einer Zeile in Pixeln bei der Schriftgroesse groesse (Anteil an der Breite eines Geviertstrichs, grob fuer Sans-Schriften)
    fun breite(text: String, groesse: Float, gewicht: Int = 400): Float {
        var s = 0f
        for (c in text) {
            s += when {
                c in SCHMAL -> 0.30f
                c == 'f' || c == 'r' -> 0.38f
                c in BREIT -> if (c == 'm' || c == 'w') 0.86f else 0.95f
                c.isDigit() -> 0.56f
                c.isUpperCase() -> 0.68f
                else -> 0.56f
            }
        }
        // Reserve: die echte Schrift (Roboto, Arial) ist etwas breiter als die Schaetzung; Text stiess sonst an den Rand des Kastens
        return s * groesse * (if (gewicht >= 600) 1.11f else 1.04f)
    }

    // Zeilen, jede hoechstens max breit; ein einzelnes langes Wort bleibt ganz
    fun umbrechen(text: String, groesse: Float, gewicht: Int, max: Float): List<String> {
        val zeilen = ArrayList<String>()
        var z = StringBuilder()
        // Eine Luecke aus mehreren Leerzeichen (Trenner zwischen Angaben) bleibt stehen und haengt am Wort davor
        val worte = ArrayList<String>()
        var luecke = 0
        for (w in text.split(' ')) {
            if (w.isEmpty()) { luecke++; continue }
            if (luecke > 0 && worte.isNotEmpty()) worte[worte.lastIndex] = worte.last() + " ".repeat(luecke)
            luecke = 0
            worte += w
        }
        for (w in worte) {
            val probe = if (z.isEmpty()) w else "$z $w"
            if (z.isNotEmpty() && breite(probe, groesse, gewicht) > max) { zeilen += z.toString().trimEnd(); z = StringBuilder(w) } else { z = StringBuilder(probe) }
        }
        if (z.isNotEmpty()) zeilen += z.toString().trimEnd()
        return zeilen
    }
}

internal class SvgLegende(val art: Art, val farbe: Color, val text: String, val zeichen: String? = null) {
    enum class Art { LINIE, STRICH, PFEIL, PFEIL_STRICH, KASTEN, KASTEN_STRICH, KASTEN_HERVOR, KASTEN_RAND, PUNKT, ZEICHEN, FLAECHE }
}

internal class SvgRahmen(
    val titel: String, val untertitel: String?, val stand: String, val quelle: String?, val legende: List<SvgLegende>, val hinweise: List<String>,
    val marke: String, val farbText: Color, val farbGrau: Color, val farbKante: Color, val farbKasten: Color, val farbRand: Color, val farbStart: Color,
)

// Mindestbreite des Bildes (in dp), damit Titel und Legende Platz haben
private const val MIN_BREITE_DP = 520f

// Das Netz oder Organigramm n mit Kopf und Fuss: die Ausdehnung waechst nach oben und unten (und bei schmalem Inhalt zu beiden Seiten)
internal fun svgMitRahmen(n: SvgNetz, r: SvgRahmen): SvgNetz {
    val d = n.dichte
    val inhaltB = n.rechts - n.links
    val b = max(inhaltB, MIN_BREITE_DP * d)
    val mitte = (n.links + n.rechts) / 2f
    val x0 = mitte - b / 2f
    val x1 = mitte + b / 2f
    val kopf = ArrayList<SvgForm>()
    val fuss = ArrayList<SvgForm>()

    // ---- Kopf
    val tSize = 24f * d
    val uSize = 14f * d
    val titelZeilen = SvgSchrift.umbrechen(r.titel, tSize, 700, b)
    val untenZeilen = r.untertitel?.takeIf { it.isNotBlank() }?.let { SvgSchrift.umbrechen(it, uSize, 400, b) }.orEmpty()
    val tH = 30f * d
    val uH = 19f * d
    val kopfH = titelZeilen.size * tH + untenZeilen.size * uH + 14f * d
    var y = n.oben - kopfH
    for (z in titelZeilen) { kopf += SvgText(listOf(SvgZeile(z, x0, y + tSize)), tSize, 700, r.farbText, klasse = "titel"); y += tH }
    for (z in untenZeilen) { kopf += SvgText(listOf(SvgZeile(z, x0, y + uSize * 0.9f)), uSize, 400, r.farbGrau, klasse = "untertitel"); y += uH }

    // ---- Fuss
    var fy = n.unten + 18f * d
    fuss += SvgLinie(x0, fy, x1, fy, r.farbGrau.copy(alpha = 0.45f), 1f * d, null, "rahmen")
    fy += 14f * d
    val lSize = 13f * d
    val sym = 30f * d
    val luecke = 8f * d
    val zwischen = 24f * d
    val zeileH = 24f * d
    if (r.legende.isNotEmpty()) {
        var x = x0
        for (e in r.legende) {
            val sb = when (e.art) {
                SvgLegende.Art.LINIE, SvgLegende.Art.STRICH, SvgLegende.Art.PFEIL, SvgLegende.Art.PFEIL_STRICH -> sym
                SvgLegende.Art.KASTEN, SvgLegende.Art.KASTEN_STRICH, SvgLegende.Art.KASTEN_HERVOR, SvgLegende.Art.KASTEN_RAND, SvgLegende.Art.FLAECHE -> 24f * d
                SvgLegende.Art.PUNKT -> 12f * d
                SvgLegende.Art.ZEICHEN -> SvgSchrift.breite(e.zeichen.orEmpty(), lSize, 700)
            }
            val tb = SvgSchrift.breite(e.text, lSize)
            val gesamt = sb + luecke + tb
            if (x > x0 && x + gesamt > x1) { x = x0; fy += zeileH }
            val cy = fy + zeileH / 2f
            when (e.art) {
                SvgLegende.Art.LINIE -> fuss += SvgLinie(x, cy, x + sb, cy, e.farbe, 1.6f * d, null, "legende")
                SvgLegende.Art.STRICH -> fuss += SvgLinie(x, cy, x + sb, cy, e.farbe, 1.6f * d, SvgStrich(8f * d, 6f * d), "legende")
                SvgLegende.Art.PFEIL, SvgLegende.Art.PFEIL_STRICH -> {
                    val strich = if (e.art == SvgLegende.Art.PFEIL_STRICH) SvgStrich(8f * d, 6f * d) else null
                    fuss += SvgLinie(x, cy, x + sb - 8f * d, cy, e.farbe, 1.6f * d, strich, "legende")
                    fuss += pfeilForm(x + sb, cy, x, cy, e.farbe, 9f * d).let { SvgDreieck(it.x1, it.y1, it.x2, it.y2, it.x3, it.y3, e.farbe, "legende") }
                }
                SvgLegende.Art.KASTEN -> fuss += SvgRechteck(x, cy - 8f * d, sb, 16f * d, 5f * d, r.farbKasten, rand = r.farbRand, randBreite = 1.2f * d, klasse = "legende")
                SvgLegende.Art.KASTEN_STRICH -> fuss += SvgRechteck(x, cy - 8f * d, sb, 16f * d, 5f * d, r.farbKasten, rand = r.farbRand, randBreite = 1.2f * d, randStrich = SvgStrich(5f * d, 4f * d), klasse = "legende")
                SvgLegende.Art.KASTEN_RAND -> fuss += SvgRechteck(x, cy - 8f * d, sb, 16f * d, 5f * d, r.farbKasten, rand = e.farbe, randBreite = 1.8f * d, klasse = "legende")
                SvgLegende.Art.KASTEN_HERVOR -> fuss += SvgRechteck(x, cy - 8f * d, sb, 16f * d, 5f * d, r.farbStart, klasse = "legende")
                SvgLegende.Art.FLAECHE -> fuss += SvgRechteck(x, cy - 8f * d, sb, 16f * d, 5f * d, e.farbe, klasse = "legende")
                SvgLegende.Art.PUNKT -> fuss += SvgKreis(x + sb / 2f, cy, sb / 2f, e.farbe, "legende")
                SvgLegende.Art.ZEICHEN -> fuss += SvgText(listOf(SvgZeile(e.zeichen.orEmpty(), x, cy + lSize * 0.35f)), lSize, 700, e.farbe, klasse = "legende")
            }
            fuss += SvgText(listOf(SvgZeile(e.text, x + sb + luecke, cy + lSize * 0.35f)), lSize, 400, r.farbText, klasse = "legende")
            x += gesamt + zwischen
        }
        fy += zeileH + 6f * d
    }
    val hSize = 12f * d
    val hH = 17f * d
    for (h in r.hinweise.filter { it.isNotBlank() }) {
        for (z in SvgSchrift.umbrechen(h, hSize, 400, b)) { fuss += SvgText(listOf(SvgZeile(z, x0, fy + hSize)), hSize, 400, r.farbGrau, klasse = "hinweis"); fy += hH }
    }
    r.quelle?.takeIf { it.isNotBlank() }?.let { q ->
        for (z in SvgSchrift.umbrechen(q, hSize, 400, b)) { fuss += SvgText(listOf(SvgZeile(z, x0, fy + hSize)), hSize, 400, r.farbGrau, klasse = "quelle"); fy += hH }
    }
    // Stand links, App rechts in einer Zeile; die Marke ist dezent
    val markeB = SvgSchrift.breite(r.marke, hSize, 600)
    val standZeilen = SvgSchrift.umbrechen(r.stand, hSize, 400, max(b - markeB - 16f * d, 40f * d))
    for ((i, z) in standZeilen.withIndex()) {
        fuss += SvgText(listOf(SvgZeile(z, x0, fy + hSize)), hSize, 400, r.farbGrau, klasse = "stand")
        if (i == 0) fuss += SvgText(listOf(SvgZeile(r.marke, x1 - markeB, fy + hSize)), hSize, 600, r.farbGrau.copy(alpha = 0.8f), klasse = "tryfolio")
        fy += hH
    }
    return SvgNetz(x0, n.oben - kopfH, x1, fy, d, n.hintergrund, kopf + n.formen + fuss)
}

// Farben der SVG-Exporte: immer hell wie die PDF- und Bildexporte (zum Teilen und Drucken), unabhaengig vom Thema der App
internal fun helleExportFarben() = ZFarben(
    text = Color(0xFF1F2937), flaeche = Color(0xFFF3F4F6), rand = Color(0xFF9CA3AF), grau = Color(0xFF6B7280),
    gutA = Color(0xFF16A34A), gutB = Color(0xFFD97706), gutC = Color(0xFFDC2626), start = Color(0xFF1D4ED8),
    knoten = Color(0xFFFFFFFF), aufStart = Color(0xFFFFFFFF), ring = Color(0xFFFFFFFF),
)
