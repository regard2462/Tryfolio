package app.tryfolio.engine

import kotlin.math.ceil
import kotlin.math.max

// Auswahl der Logo-Quelle nach Pixelgroesse (0.86). Manche Quellen liefern fuer eine Aktie nur ein 16-Pixel-Symbol, das auf
// 48 dp hochgezogen treppig aussieht. Ein Bild gilt als gut, wenn seine lange Kante mindestens 60 Prozent der angezeigten
// Pixel hat (dp mal Dichte, also hoechstens 1,7 fach hochgezogen), als Notloesung ab 35 Prozent (bis 2,9 fach). Darunter
// kommt die naechste Quelle, am Ende die beste Notloesung oder das Buchstabenfeld. Rein rechnerisch, ohne Netz und Oberflaeche.
object LogoAufloesung {
    enum class Eignung { GUT, NOTFALL, ZU_KLEIN }

    // Logos werden hoechstens so gross entschluesselt (Coil: size 256), mehr Pixel kann ein geladenes Bild nicht haben.
    const val DECODE_KANTE = 256

    const val GUT_ANTEIL = 0.6
    const val NOTFALL_ANTEIL = 0.35

    // Bezugsgroesse fuer das Vorladen der Listen (36 dp bei etwa 2,75 facher Dichte), die Anzeige prueft mit der echten Groesse.
    const val LISTE_PIXEL = 96

    // Angezeigte Pixel der Kachel: dp mal Dichte, nie mehr als entschluesselt wird.
    fun noetigePixel(dp: Int, dichte: Float): Int = ceil(dp * dichte.toDouble()).toInt().coerceIn(1, DECODE_KANTE)

    fun kante(breite: Int, hoehe: Int): Int = max(breite, hoehe)

    // Seitenverhaeltnis, ab dem eine Wortmarke in der Kachel zu klein wird (Index-Logos: Flagge oder Globus statt ihrer)
    const val ZU_BREIT = 3f

    fun zuBreit(breite: Int, hoehe: Int): Boolean = hoehe > 0 && breite >= hoehe * ZU_BREIT

    fun eignung(kante: Int, noetig: Int): Eignung = when {
        kante >= noetig * GUT_ANTEIL -> Eignung.GUT
        kante >= noetig * NOTFALL_ANTEIL -> Eignung.NOTFALL
        else -> Eignung.ZU_KLEIN
    }

    class Kandidat(val url: String, val kante: Int)

    // Groesste Kante gewinnt, bei Gleichstand die frueher genannte Quelle.
    fun beste(kandidaten: List<Kandidat>): Kandidat? {
        var best: Kandidat? = null
        for (k in kandidaten) if (best == null || k.kante > best.kante) best = k
        return best
    }

    // Erste Quelle in Reihenfolge, die gut genug ist; sonst die groesste, die wenigstens als Notloesung taugt; sonst null
    // (dann bleibt das Buchstabenfeld). Quellen ohne bekannte Groesse (null) zaehlen als gut, damit nichts verloren geht.
    fun auswahl(kandidaten: List<Pair<String, Int?>>, noetig: Int): String? {
        val bekannt = mutableListOf<Kandidat>()
        for ((url, kante) in kandidaten) {
            if (kante == null || eignung(kante, noetig) == Eignung.GUT) return url
            bekannt += Kandidat(url, kante)
        }
        return beste(bekannt)?.takeIf { eignung(it.kante, noetig) != Eignung.ZU_KLEIN }?.url
    }

    // Weitester Abstand des Inhalts vom Mittelpunkt, als Bruchteil der Bildbreite (0,5 = Mitte der Kante, 0,71 = Ecke).
    // px ist eine n mal n Vorschau (ARGB). Mit grund (Flaechenfarbe) zaehlt als Inhalt, was sich davon abhebt, ohne grund
    // alles Sichtbare. Null ohne Inhalt oder bei einem durchgehend gefuellten Bild (Foto), das nicht verkleinert werden soll.
    fun inhaltsRadius(px: IntArray, n: Int, grund: Int?): Float? {
        if (n < 8 || px.size < n * n) return null
        val c = (n - 1) / 2.0
        var weit = 0.0
        var anzahl = 0
        for (y in 0 until n) for (x in 0 until n) {
            val p = px[y * n + x]
            if (((p ushr 24) and 0xFF) < 64) continue
            if (grund != null) {
                val dr = kotlin.math.abs(((p shr 16) and 0xFF) - ((grund shr 16) and 0xFF))
                val dg = kotlin.math.abs(((p shr 8) and 0xFF) - ((grund shr 8) and 0xFF))
                val db = kotlin.math.abs((p and 0xFF) - (grund and 0xFF))
                if (maxOf(dr, dg, db) <= 48) continue
            }
            anzahl++
            val r = kotlin.math.hypot(kotlin.math.abs(x - c) + 0.5, kotlin.math.abs(y - c) + 0.5)
            if (r > weit) weit = r
        }
        if (anzahl == 0) return null
        if (grund == null && anzahl > n * n * 0.9) return null
        return (weit / n).toFloat()
    }

    // Ist der Inhalt (alles, was sich vom Grund abhebt) unbunt, also Schwarz, Weiss und Grau? Dann laesst er sich bei einem
    // fast schwarzen Grund im dunklen Erscheinungsbild umkehren (helle Flaeche, dunkles Zeichen).
    fun inhaltUnbunt(px: IntArray, n: Int, grund: Int): Boolean {
        if (n < 8 || px.size < n * n) return false
        var anzahl = 0
        var bunt = 0L
        for (p in px) {
            if (((p ushr 24) and 0xFF) < 64) continue
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            if (maxOf(kotlin.math.abs(r - ((grund shr 16) and 0xFF)), kotlin.math.abs(g - ((grund shr 8) and 0xFF)), kotlin.math.abs(b - (grund and 0xFF))) <= 48) continue
            anzahl++
            bunt += maxOf(r, g, b) - minOf(r, g, b)
        }
        return anzahl > 0 && bunt / anzahl < 40
    }

    // Fast schwarze Flaeche: im dunklen Erscheinungsbild von der Seite nicht zu unterscheiden
    fun fastSchwarz(grund: Int): Boolean {
        val r = (grund shr 16) and 0xFF; val g = (grund shr 8) and 0xFF; val b = grund and 0xFF
        return (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0 < 0.08
    }

    // Anteil der Bildkante, der bei Logos mit deckendem Grund ringsum abgeschnitten wird (Kompressionssaum am Rand)
    const val SAUM = 0.03f

    // Gemessene Randfarbe eines Logos mit deckendem Grund: Mittelwert je Kanal der Randringe knapp hinter dem Saum
    // (Zellen 2 und n-3 einer n mal n Vorschau, ohne Ecken). Null, wenn der Rand nicht ueberwiegend deckend ist.
    fun randfarbe(px: IntArray, n: Int): Int? {
        if (n < 8 || px.size < n * n) return null
        val r = ArrayList<Int>(); val g = ArrayList<Int>(); val b = ArrayList<Int>()
        var alle = 0
        fun nimm(x: Int, y: Int) {
            alle++
            val p = px[y * n + x]
            if (((p ushr 24) and 0xFF) < 200) return
            r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
        }
        for (k in 2..n - 3) { nimm(k, 2); nimm(k, n - 3); nimm(2, k); nimm(n - 3, k) }
        if (r.size < alle * 0.75) return null
        fun med(l: ArrayList<Int>): Int { l.sort(); return l[l.size / 2] }
        return (0xFF shl 24) or (med(r) shl 16) or (med(g) shl 8) or med(b)
    }

    // Breite des Randsaums, der abgeschnitten werden darf, ohne Inhalt zu beschneiden: knapp unter dem kleinsten Abstand des
    // Inhalts (Abhebung vom Grund) zur Bildkante, hoechstens SAUM. Ohne Inhalt der volle Saum.
    fun saumFuer(px: IntArray, n: Int, grund: Int): Float {
        if (n < 8 || px.size < n * n) return 0f
        var l = n; var o = n; var r = -1; var u = -1
        for (y in 0 until n) for (x in 0 until n) {
            val p = px[y * n + x]
            if (((p ushr 24) and 0xFF) < 64) continue
            val d = maxOf(kotlin.math.abs(((p shr 16) and 0xFF) - ((grund shr 16) and 0xFF)), kotlin.math.abs(((p shr 8) and 0xFF) - ((grund shr 8) and 0xFF)), kotlin.math.abs((p and 0xFF) - (grund and 0xFF)))
            if (d <= 48) continue
            if (x < l) l = x
            if (x > r) r = x
            if (y < o) o = y
            if (y > u) u = y
        }
        if (r < 0) return SAUM
        val rand = minOf(l, o, n - 1 - r, n - 1 - u).toFloat() / n
        return (rand * 0.8f).coerceIn(0f, SAUM)
    }

    // Anteil der gut sichtbaren Pixel (Deckkraft ueber 50 Prozent) eines ARGB-Feldes
    fun sichtbarerAnteil(px: IntArray): Float {
        if (px.isEmpty()) return 0f
        var n = 0
        for (p in px) if (((p ushr 24) and 0xFF) > 128) n++
        return n.toFloat() / px.size
    }

    // Mindestanteil sichtbarer Pixel, unter dem eine Maske als fehlend gilt (0.86): ein Logo darf nie unsichtbar enden
    const val MASKE_MIN = 0.015f

    // Massstab, damit der Inhalt mit Rand im Kreis liegt: hoechstens 88 Prozent des Durchmessers (Radius 0,44).
    // basis ist der Anteil der Kachel, den das Bild einnimmt (1 bei eigener Flaeche, sonst der Zeichenanteil).
    // Nie ueber hoechstens (leichte Vergroesserung bei eigener Flaeche), nie unter 0,7.
    fun massstab(radius: Float?, basis: Float, hoechstens: Float): Float {
        if (radius == null || radius <= 0f) return hoechstens
        return (INHALT_RADIUS / (radius * basis)).coerceIn(0.7f, hoechstens)
    }

    const val INHALT_RADIUS = 0.44f

    // Schluessel fuer den Arbeitsspeicher-Zwischenspeicher: Adresse plus Entschluesselungsgroesse. Ein Eintrag mit anderer
    // Groesse (etwa ein kleiner Voransicht-Abruf) wird so nie fuer die grosse Anzeige wiederverwendet.
    fun schluessel(url: String, kante: Int = DECODE_KANTE): String = "$url@$kante"
}

// Bildgroesse aus den ersten Bytes (PNG, JPEG, GIF, WebP), ohne das Bild zu entschluesseln. Null bei unbekanntem Format.
object BildMasse {
    fun lesen(b: ByteArray): Pair<Int, Int>? = runCatching { leseUnsicher(b) }.getOrNull()?.takeIf { it.first > 0 && it.second > 0 }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
    private fun be32(b: ByteArray, i: Int) = (u8(b, i) shl 24) or (u8(b, i + 1) shl 16) or (u8(b, i + 2) shl 8) or u8(b, i + 3)
    private fun be16(b: ByteArray, i: Int) = (u8(b, i) shl 8) or u8(b, i + 1)
    private fun le16(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8)
    private fun le24(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8) or (u8(b, i + 2) shl 16)
    private fun text(b: ByteArray, i: Int, s: String) = s.indices.all { b[i + it].toInt() == s[it].code }

    private fun leseUnsicher(b: ByteArray): Pair<Int, Int>? {
        if (b.size < 24) return null
        // PNG: Signatur, dann IHDR mit Breite und Hoehe
        if (u8(b, 0) == 0x89 && text(b, 1, "PNG") && text(b, 12, "IHDR")) return be32(b, 16) to be32(b, 20)
        // GIF
        if (text(b, 0, "GIF8")) return le16(b, 6) to le16(b, 8)
        // WebP
        if (text(b, 0, "RIFF") && text(b, 8, "WEBP")) {
            return when {
                text(b, 12, "VP8X") -> (le24(b, 24) + 1) to (le24(b, 27) + 1)
                text(b, 12, "VP8L") -> {
                    val v = u8(b, 21) or (u8(b, 22) shl 8) or (u8(b, 23) shl 16) or (u8(b, 24) shl 24)
                    ((v and 0x3FFF) + 1) to (((v shr 14) and 0x3FFF) + 1)
                }
                text(b, 12, "VP8 ") -> (le16(b, 26) and 0x3FFF) to (le16(b, 28) and 0x3FFF)
                else -> null
            }
        }
        // JPEG: Markerfolge bis zu einem Start-of-Frame
        if (u8(b, 0) == 0xFF && u8(b, 1) == 0xD8) {
            var i = 2
            while (i + 9 < b.size) {
                if (u8(b, i) != 0xFF) { i++; continue }
                val m = u8(b, i + 1)
                if (m == 0xFF) { i++; continue }
                if (m in 0xC0..0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) return be16(b, i + 7) to be16(b, i + 5)
                i += 2 + be16(b, i + 2)
            }
        }
        return null
    }
}
