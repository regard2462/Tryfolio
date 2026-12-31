package app.tryfolio.engine

import app.tryfolio.engine.Fruehindikator.Phase
import java.time.YearMonth

// Economic cycle phase for every country with IMF data. Two ways with the same four phases:
// 1. OECD composite leading indicator (CLI) where available: monthly and more current (see Fruehindikator.phase).
// 2. Otherwise IMF growth: real growth of the current year is above or below the country's own trend, the
//    direction comes from the IMF forecast for the following year.
//    Trend: median of real growth of the last ten years before the current year. The year 2020 (pandemic) is left
//    out. The median is insensitive to single outliers like the catch-up jump of 2021, a mean would
//    not be. At least four annual values, otherwise no phase.
//    Direction: growth in the following year equal to or higher than in the current year = rising. Without the forecast, the
//    current year counts against the previous year.
object Konjunkturphase {
    const val FENSTER = 10
    const val MIN_JAHRE = 4
    const val AUSGELASSEN = 2020

    // Where the phase comes from: leading indicator (month "JJJJ-MM") or IMF growth (year and following year)
    class Ergebnis(val phase: Phase, val ausCli: Boolean, val monat: String? = null, val jahr: Int = 0)

    private fun median(w: List<Double>): Double {
        val s = w.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    // Trend of the country (median) or null with too few years
    fun trend(d: Imf.Datensatz, code: String, jahr: Int): Double? {
        val w = (jahr - FENSTER until jahr).filter { it != AUSGELASSEN }.mapNotNull { Imf.exactImfValue(d, Imf.WACHSTUM, code, it) }
        return if (w.size >= MIN_JAHRE) median(w) else null
    }

    fun phase(ueber: Boolean, steigend: Boolean): Phase =
        if (ueber) (if (steigend) Phase.AUFSCHWUNG else Phase.ABSCHWAECHUNG) else (if (steigend) Phase.ERHOLUNG else Phase.ABSCHWUNG)

    fun phaseFromImf(d: Imf.Datensatz?, code: String, jahr: Int): Phase? {
        if (d == null) return null
        val jetzt = Imf.exactImfValue(d, Imf.WACHSTUM, code, jahr) ?: return null
        val trend = trend(d, code, jahr) ?: return null
        val spaeter = Imf.exactImfValue(d, Imf.WACHSTUM, code, jahr + 1)
        val steigend = if (spaeter != null) spaeter >= jetzt else {
            val vorher = Imf.exactImfValue(d, Imf.WACHSTUM, code, jahr - 1) ?: return null
            jetzt >= vorher
        }
        return phase(jetzt > trend, steigend)
    }

    // Phase of a country (alpha-3): OECD leading indicator, else IMF growth, else null.
    fun von(cli: Fruehindikator.Datensatz?, imf: Imf.Datensatz?, code: String, monat: YearMonth, jahr: Int): Ergebnis? {
        val reihe = Fruehindikator.currentOne(cli?.laender?.get(code), monat)
        Fruehindikator.phase(reihe)?.let { return Ergebnis(it, true, reihe!!.last().monat) }
        return phaseFromImf(imf, code, jahr)?.let { Ergebnis(it, false, null, jahr) }
    }

    // Countries in downturn among all countries with a phase, plus their share of economic output (GDP in dollars).
    class Welt(val abschwung: Int, val mitPhase: Int, val bipAbschwung: Double, val bipGesamt: Double) {
        val bipAnteil: Double? get() = if (bipGesamt > 0) bipAbschwung / bipGesamt else null
    }

    fun worldBasis(cli: Fruehindikator.Datensatz?, imf: Imf.Datensatz?, monat: YearMonth, jahr: Int): Welt {
        if (imf == null) return Welt(0, 0, 0.0, 0.0)
        var n = 0; var ab = 0; var bipAb = 0.0; var bip = 0.0
        for (code in Imf.countryCodes(imf)) {
            val p = von(cli, imf, code, monat, jahr)?.phase ?: continue
            val b = Imf.valueFor(imf, Imf.BIP, code, jahr) ?: 0.0
            n++; bip += b
            if (p == Phase.ABSCHWUNG) { ab++; bipAb += b }
        }
        return Welt(ab, n, bipAb, bip)
    }
}
