package app.tryfolio.engine

import kotlin.math.abs

// Bezugsverhältnis eines Hinterlegungsscheins (ADR) zur Heimataktie, aus den beiden Kursen in derselben Währung.
// Gängige Verhältnisse werden gerundet, sonst gibt es keine Angabe.
object AdrVerhaeltnis {

    private val GAENGIG = listOf(0.1, 0.2, 0.25, 0.5, 1.0, 2.0, 3.0, 4.0, 5.0, 10.0, 20.0, 25.0, 50.0, 100.0, 150.0, 200.0, 500.0, 1000.0)

    // Heimataktien je ADR; null bei gleichem Preis (Verhältnis 1), ohne Kurse oder wenn kein gängiges Verhältnis auf 8 % passt.
    fun aktienJeAdr(adr: Double, heimat: Double): Double? {
        if (!(adr > 0.0) || !(heimat > 0.0) || !adr.isFinite() || !heimat.isFinite()) return null
        val r = adr / heimat
        val n = GAENGIG.minByOrNull { abs(it / r - 1.0) } ?: return null
        if (abs(n / r - 1.0) > 0.08 || n == 1.0) return null
        return n
    }
}
