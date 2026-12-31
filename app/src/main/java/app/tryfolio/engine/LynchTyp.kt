package app.tryfolio.engine

// Stock type after Peter Lynch (0.78): six types, from earnings and revenue growth, dividend, industry, loss years
// and price-to-book ratio. The limits are the app's own definitions. Checked in this order, the first
// match applies:
//  1. Turnaround: loss in the last fiscal year, or profit after a loss in the previous year.
//  2. Cyclical: industry fluctuates with the economy (BullBear.zyklisch).
//  3. Asset play: price below book value (P/B below 1).
//  4. By growth per year (earnings, without a usable earnings series revenue):
//     - fast grower from 20 %; if revenue grows below 10 % at the same time, only stalwart;
//     - stalwart from 10 % to below 20 %;
//     - from 5 % to below 10 %: with at least 2 % dividend yield slow grower, otherwise stalwart;
//     - slow grower below 5 %.
// Without a growth figure and without a match in 1 to 3 there is no type. Pure calculation.
object LynchTyp {

    enum class Typ { LANGSAM, STETIG, SCHNELL, ZYKLIKER, TURNAROUND, SUBSTANZ }

    const val SCHNELL_AB = 20.0
    const val STETIG_AB = 10.0
    const val LANGSAM_BIS = 5.0
    // Fast grower only if revenue also grows at least this strongly
    const val UMSATZ_MIN = 10.0
    // From this dividend yield a stock with 5 to 10 % growth counts as a slow grower
    const val DIVIDENDE_AB = 2.0
    const val KBV_SUBSTANZ = 1.0

    // Checklist for fast growers: debt to equity at most 80 %, growth above 50 % per year rarely
    // lasts.
    const val SCHULDEN_MAX = 80.0
    const val WACHSTUM_WARNUNG = 50.0

    // gewinne and umsaetze: annual values, oldest first. dividende: yield in percent (0 = none). kbv: 0 or
    // negative = no value. verschuldung: debt to equity in percent, null without a value.
    data class Eingabe(
        val gewinne: List<Double>,
        val umsaetze: List<Double>,
        val dividende: Double,
        val kbv: Double,
        val zyklisch: Boolean,
        val verschuldung: Double? = null,
    )

    enum class Grund { VERLUST, VERLUST_VORJAHR, BRANCHE, KBV, GEWINNWACHSTUM, UMSATZWACHSTUM }

    // schuldenOk: null without a value. Both checks only for fast growers.
    data class Pruefliste(val verschuldung: Double?, val schuldenOk: Boolean?, val wachstumZuHoch: Boolean)

    // wachstum: earnings per year in percent, umsatzwachstum: revenue per year; null where the series does not provide it.
    data class Ergebnis(
        val typ: Typ, val grund: Grund, val wachstum: Double?, val umsatzwachstum: Double?, val dividende: Double, val kbv: Double?,
        val pruefliste: Pruefliste?,
        // The earnings growth comes from a low starting year: the type then follows revenue growth
        val basiseffekt: Boolean = false,
    )

    // The first earnings are below this share of the median of the other years: low starting year.
    const val BASIS_ANTEIL = 0.5

    // [0.90] Only the first half of the base effect: the first earnings year is below BASIS_ANTEIL of the median of the others (Salesforce 0.2 bn against 4 to 8 bn).
    // For the note on past growth; the Lynch type additionally requires that the other years do not grow strongly themselves (basiseffekt).
    fun isStartYearWeak(gewinne: List<Double>): Boolean {
        if (gewinne.size < 3) return false
        val rest = gewinne.drop(1).sorted()
        val med = if (rest.size % 2 == 1) rest[rest.size / 2] else (rest[rest.size / 2 - 1] + rest[rest.size / 2]) / 2
        return gewinne.first() > 0 && med > 0 && gewinne.first() < BASIS_ANTEIL * med
    }

    fun hasBaseEffect(gewinne: List<Double>): Boolean {
        if (gewinne.size < 3) return false
        val erster = gewinne.first()
        val rest = gewinne.drop(1).sorted()
        val med = if (rest.size % 2 == 1) rest[rest.size / 2] else (rest[rest.size / 2 - 1] + rest[rest.size / 2]) / 2
        if (!(erster > 0 && med > 0 && erster < BASIS_ANTEIL * med)) return false
        // If earnings grow strongly even without the first year (evenly high growth), it is not a base effect
        val ohne = ReverseDcf.pastGrowth(gewinne.drop(1))
        return ohne == null || ohne < SCHNELL_AB
    }

    fun computeFrom(e: Eingabe): Ergebnis? {
        val gw = ReverseDcf.pastGrowth(e.gewinne)
        val uw = ReverseDcf.pastGrowth(e.umsaetze)
        val kbv = e.kbv.takeIf { it > 0 && it.isFinite() }
        val letzter = e.gewinne.lastOrNull()
        val vorher = e.gewinne.dropLast(1).lastOrNull()
        fun aus(t: Typ, g: Grund, liste: Pruefliste? = null, basis: Boolean = false) = Ergebnis(t, g, gw, uw, e.dividende, kbv, liste, basis)
        if (letzter != null && letzter < 0) return aus(Typ.TURNAROUND, Grund.VERLUST)
        if (letzter != null && vorher != null && letzter > 0 && vorher < 0) return aus(Typ.TURNAROUND, Grund.VERLUST_VORJAHR)
        if (e.zyklisch) return aus(Typ.ZYKLIKER, Grund.BRANCHE)
        if (kbv != null && kbv < KBV_SUBSTANZ) return aus(Typ.SUBSTANZ, Grund.KBV)
        // Base effect: earnings growth from SCHNELL_AB with weak revenue, whose starting year is far below the other years, says
        // nothing about the company's pace. Then revenue growth counts.
        val basis = gw != null && uw != null && gw >= SCHNELL_AB && uw < UMSATZ_MIN && hasBaseEffect(e.gewinne)
        val w = if (basis && uw != null) uw else gw ?: uw ?: return null
        val grund = if (gw != null && !basis) Grund.GEWINNWACHSTUM else Grund.UMSATZWACHSTUM
        val typ = when {
            w >= SCHNELL_AB -> if (gw != null && uw != null && uw < UMSATZ_MIN) Typ.STETIG else Typ.SCHNELL
            w >= STETIG_AB -> Typ.STETIG
            w >= LANGSAM_BIS -> if (e.dividende >= DIVIDENDE_AB) Typ.LANGSAM else Typ.STETIG
            else -> Typ.LANGSAM
        }
        val liste = if (typ == Typ.SCHNELL) {
            val v = e.verschuldung?.takeIf { it.isFinite() && it >= 0 }
            Pruefliste(v, v?.let { it <= SCHULDEN_MAX }, w > WACHSTUM_WARNUNG)
        } else null
        return aus(typ, grund, liste, basis)
    }
}
