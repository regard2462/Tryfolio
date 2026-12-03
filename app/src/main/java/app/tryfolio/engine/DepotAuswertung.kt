package app.tryfolio.engine

import java.time.YearMonth
import kotlin.math.abs

// Kleine Auswertungen fuer Analytics (0.81): groesster Rueckgang mit Beginn, Tief und Erholung, bester und schlechtester
// Monat, bestes und schlechtestes Geschaeft. Reine Rechnung auf vorhandenen Reihen.

// Groesster Rueckgang einer Reihe: vom Hoch (beginn) ueber das Tief (tief) bis zur Erholung (erholt, null solange das alte Hoch
// nicht wieder erreicht ist). tiefe ist der Abstand zum Hoch als Anteil (negativ).
object RueckgangPhase {

    data class Phase(val beginn: Long, val tief: Long, val erholt: Long?, val tiefe: Double, val ende: Long) {
        val tageBisTief: Long get() = (tief - beginn) / TAG
        // Vom Hoch bis zur Erholung, ohne Erholung bis zum Ende der Reihe
        val tageGesamt: Long get() = ((erholt ?: ende) - beginn) / TAG
    }

    private const val TAG = 86_400_000L

    // Rundungsreste (unter 0,01 Prozent) zaehlen nicht als Rueckgang. null bei weniger als zwei Punkten.
    fun groesster(reihe: List<Pair<Long, Double>>): Phase? {
        val p = reihe.filter { it.second.isFinite() && it.second > 0 }.sortedBy { it.first }
        if (p.size < 2) return null
        var hochT = p[0].first
        var hoch = p[0].second
        var besteTiefe = 0.0
        var bHoch = hochT
        var bTief = hochT
        var bHochWert = hoch
        for (i in 1 until p.size) {
            val (t, v) = p[i]
            if (v >= hoch) { hoch = v; hochT = t; continue }
            val d = v / hoch - 1.0
            if (d < besteTiefe) { besteTiefe = d; bHoch = hochT; bTief = t; bHochWert = hoch }
        }
        if (besteTiefe > -1e-4) return null
        val erholt = p.firstOrNull { it.first > bTief && it.second >= bHochWert }?.first
        return Phase(bHoch, bTief, erholt, besteTiefe, p.last().first)
    }
}

object Monatsextreme {

    data class Extreme(val bester: Pair<YearMonth, Double>, val schlechtester: Pair<YearMonth, Double>)

    // Monatsrenditen als Anteil; null unter zwei Monaten (dann waeren bester und schlechtester derselbe).
    fun auswerten(monate: Map<YearMonth, Double>): Extreme? {
        val m = monate.filterValues { it.isFinite() }
        if (m.size < 2) return null
        val b = m.maxByOrNull { it.value } ?: return null
        val s = m.minByOrNull { it.value } ?: return null
        return Extreme(b.key to b.value, s.key to s.value)
    }
}

object Geschaeftsextreme {

    data class Extreme(val bestes: Geschaeftsauswertung.Geschaeft, val schlechtestes: Geschaeftsauswertung.Geschaeft)

    // Bestes und schlechtestes abgeschlossenes Geschaeft nach Ergebnis in Euro; null ohne Gewinn oder ohne Verlust.
    fun auswerten(geschaefte: List<Geschaeftsauswertung.Geschaeft>): Extreme? {
        val b = geschaefte.maxByOrNull { it.euro }?.takeIf { it.euro > 0 } ?: return null
        val s = geschaefte.minByOrNull { it.euro }?.takeIf { it.euro < 0 } ?: return null
        return Extreme(b, s)
    }

    // Mittlerer Gewinn geteilt durch den mittleren Verlust (Betrag). Anders als der Gewinnfaktor (Summe der Gewinne durch
    // Summe der Verluste) hebt es hervor, wie gross ein Gewinn gegen einen Verlust im Schnitt ist. null ohne beides.
    fun gewinnVerlustVerhaeltnis(v: Risiko.Verkaeufe): Double? {
        val g = v.mittelGewinn ?: return null
        val l = v.mittelVerlust?.let { abs(it) }?.takeIf { it > 0 } ?: return null
        return g / l
    }
}
