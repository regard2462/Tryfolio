package app.tryfolio.engine

// Fundamental comparison of several stocks: per metric the value of each stock and which of them is the cheapest or
// strongest. Percentages as percent (5.0 = 5 %), multiples as a number.
object Kennzahlvergleich {

    // NIEDRIG: lower is better (valuation, debt), only positive values count. HOCH: higher is better.
    enum class Richtung { NIEDRIG, HOCH }

    // hervorheben false: risk rows where no value is marked as „bester“ (best).
    enum class Zeile(val richtung: Richtung, val hervorheben: Boolean = true) {
        KGV(Richtung.NIEDRIG), KGV_ERWARTET(Richtung.NIEDRIG), KUV(Richtung.NIEDRIG), KBV(Richtung.NIEDRIG),
        EV_EBITDA(Richtung.NIEDRIG), KURS_CASHFLOW(Richtung.NIEDRIG), BRUTTOMARGE(Richtung.HOCH), OPERATIVE_MARGE(Richtung.HOCH),
        UMSATZWACHSTUM(Richtung.HOCH), ROIC(Richtung.HOCH), OWNER_EARNINGS(Richtung.HOCH), VERSCHULDUNG(Richtung.NIEDRIG),
        ZINSDECKUNG(Richtung.HOCH), DIVIDENDE(Richtung.HOCH), KURSZIEL(Richtung.HOCH),
        BETA(Richtung.NIEDRIG, false), VOLATILITAET(Richtung.NIEDRIG, false), MAX_RUECKGANG(Richtung.HOCH, false),
    }

    // Metrics of a stock from the profile; null where there is nothing.
    data class Werte(
        val kgv: Double? = null,
        val kgvErwartet: Double? = null,
        val kuv: Double? = null,
        val kbv: Double? = null,
        val evEbitda: Double? = null,
        val bruttomarge: Double? = null,
        val operativeMarge: Double? = null,
        val umsatzwachstum: Double? = null,
        // Debt divided by equity as a ratio (1.5 = 150 %).
        val verschuldung: Double? = null,
        val dividende: Double? = null,
        // Distance of the price target from the price in percent.
        val kursziel: Double? = null,
        // From the annual financial statements: multiples and return in percent.
        val kursCashflow: Double? = null,
        val roic: Double? = null,
        val ownerEarnings: Double? = null,
        val zinsdeckung: Double? = null,
        // Risk: beta, volatility of the last 252 trading days in percent, largest decline in percent (negative).
        val beta: Double? = null,
        val volatilitaet: Double? = null,
        val maxRueckgang: Double? = null,
        // The expected P/E is the app's estimate (the provider states none), as on the security page
        val kgvErwartetGeschaetzt: Boolean = false,
    ) {
        fun valueFor(z: Zeile): Double? = when (z) {
            Zeile.KGV -> kgv
            Zeile.KGV_ERWARTET -> kgvErwartet
            Zeile.KUV -> kuv
            Zeile.KBV -> kbv
            Zeile.EV_EBITDA -> evEbitda
            Zeile.BRUTTOMARGE -> bruttomarge
            Zeile.OPERATIVE_MARGE -> operativeMarge
            Zeile.UMSATZWACHSTUM -> umsatzwachstum
            Zeile.VERSCHULDUNG -> verschuldung
            Zeile.DIVIDENDE -> dividende
            Zeile.KURSZIEL -> kursziel
            Zeile.KURS_CASHFLOW -> kursCashflow
            Zeile.ROIC -> roic
            Zeile.OWNER_EARNINGS -> ownerEarnings
            Zeile.ZINSDECKUNG -> zinsdeckung
            Zeile.BETA -> beta
            Zeile.VOLATILITAET -> volatilitaet
            Zeile.MAX_RUECKGANG -> maxRueckgang
        }?.takeIf { it.isFinite() }
    }

    // 0 as a figure from Yahoo mostly means „fehlt“ (missing); for ratios and margins it therefore counts as null.
    fun positiveOrNull(v: Double): Double? = v.takeIf { it != 0.0 && it.isFinite() }

    // Price to price target in percent; null without both.
    fun distanceToTarget(kurs: Double, ziel: Double): Double? = if (kurs > 0 && ziel > 0) (ziel / kurs - 1.0) * 100.0 else null

    // Index of the best stock in a row; null if fewer than two values are comparable or several are level.
    fun bestOf(werte: List<Double?>, richtung: Richtung): Int? {
        val gueltig = werte.mapIndexedNotNull { i, v ->
            v?.takeIf { it.isFinite() && (richtung == Richtung.HOCH || it > 0) }?.let { i to it }
        }
        if (gueltig.size < 2) return null
        val ziel = if (richtung == Richtung.NIEDRIG) gueltig.minOf { it.second } else gueltig.maxOf { it.second }
        val beste = gueltig.filter { it.second == ziel }
        return beste.singleOrNull()?.first
    }
}
