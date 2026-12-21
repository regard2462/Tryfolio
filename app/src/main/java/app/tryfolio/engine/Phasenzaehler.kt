package app.tryfolio.engine

// [0.78] Phase counter in the outlook: seven indicators, each counts for or against stocks. Measured against the value
// one year ago:
//   RELATIVZINS    yield of ten-year US Treasuries minus the yearly change of commodity prices; higher than a
//                  year ago counts positive
//   ZINSSTRUKTUR   yield ten years minus one year; above zero counts positive
//   RENDITE        yield of ten-year US Treasuries; lower than a year ago counts positive
//   DOLLAR         dollar against euro; stronger than a year ago counts positive
//   ROHSTOFFE      mean of the yearly change of a basket of commodities; below zero counts positive
//   OEL            yearly change of the oil price; below zero counts positive
//   SAISON         November to April counts positive
// Over two thirds positive means fully invested, from half partly, over two thirds negative not invested.
// Series as (day since 1970, value), ascending. Shows a count, not a recommendation.
object Phasenzaehler {
    enum class Groesse { RELATIVZINS, ZINSSTRUKTUR, RENDITE, DOLLAR, ROHSTOFFE, OEL, SAISON }
    enum class Lage { VOLL, TEILWEISE, ABWARTEND, NICHT }

    // wert and vorjahr per indicator: relative rate, yield curve and yield in percentage points, dollar, commodities and oil as
    // yearly change in percent (vorjahr null), season as month 1 to 12. tag: date of the value.
    data class Zeile(val groesse: Groesse, val positiv: Boolean, val wert: Double, val vorjahr: Double?, val tag: Long)

    data class Ergebnis(val lage: Lage, val positiv: Int, val zeilen: List<Zeile>)

    // euroDollar: dollars per euro. rohstoffe: one price series per commodity of the basket.
    class Eingaben(
        val rendite10: List<Pair<Long, Double>>, val rendite1: List<Pair<Long, Double>>, val euroDollar: List<Pair<Long, Double>>,
        val rohstoffe: List<List<Pair<Long, Double>>>, val oel: List<Pair<Long, Double>>, val heute: Long,
    )

    const val JAHR = 365L
    // This far a data point may lie from the searched day (holidays, weekends)
    const val TOLERANZ = 10L
    // The latest value of a series must not be older than this
    const val FRISCH = 30L
    // Minimum number of indicators for a statement and of commodities for the basket
    const val MINDEST = 5
    const val MINDEST_KORB = 4

    // Nearest point on or before the day, otherwise shortly after; null outside the tolerance.
    fun wertAm(reihe: List<Pair<Long, Double>>, tag: Long): Pair<Long, Double>? {
        val davor = reihe.lastOrNull { it.first <= tag }?.takeIf { tag - it.first <= TOLERANZ }
        return davor ?: reihe.firstOrNull { it.first > tag }?.takeIf { it.first - tag <= TOLERANZ }
    }

    // Latest point up to today; null if it is too old.
    fun letzter(reihe: List<Pair<Long, Double>>, heute: Long): Pair<Long, Double>? =
        reihe.lastOrNull { it.first <= heute }?.takeIf { heute - it.first <= FRISCH }

    // Change in percent against the value one year before the day.
    fun jahresaenderung(reihe: List<Pair<Long, Double>>, tag: Long): Double? {
        val jetzt = wertAm(reihe, tag)?.second ?: return null
        val vor = wertAm(reihe, tag - JAHR)?.second?.takeIf { it > 0 } ?: return null
        return (jetzt / vor - 1) * 100
    }

    // Mean of the yearly changes of the basket; null with too few commodities.
    fun korbAenderung(korb: List<List<Pair<Long, Double>>>, tag: Long): Double? {
        val a = korb.mapNotNull { jahresaenderung(it, tag) }
        return if (a.size < MINDEST_KORB) null else a.average()
    }

    fun lage(positiv: Int, gesamt: Int): Lage {
        val negativ = gesamt - positiv
        return when {
            positiv * 3 > gesamt * 2 -> Lage.VOLL
            negativ * 3 > gesamt * 2 -> Lage.NICHT
            positiv * 2 >= gesamt -> Lage.TEILWEISE
            else -> Lage.ABWARTEND
        }
    }

    // Month (1 to 12) of a day since 1970.
    fun monat(tag: Long): Int = java.time.LocalDate.ofEpochDay(tag).monthValue

    fun saisonPositiv(monat: Int): Boolean = monat >= 11 || monat <= 4

    // All indicators for which data exists; null with fewer than MINDEST.
    fun auswerten(e: Eingaben): Ergebnis? {
        val z = ArrayList<Zeile>()
        val r10 = letzter(e.rendite10, e.heute)
        val r10Vor = r10?.let { wertAm(e.rendite10, it.first - JAHR) }
        val korbTag = e.rohstoffe.mapNotNull { letzter(it, e.heute)?.first }.maxOrNull()
        val korb = korbTag?.let { korbAenderung(e.rohstoffe, it) }
        if (r10 != null && r10Vor != null && korbTag != null && korb != null) {
            korbAenderung(e.rohstoffe, korbTag - JAHR)?.let { korbVor ->
                val jetzt = r10.second - korb
                val vor = r10Vor.second - korbVor
                z += Zeile(Groesse.RELATIVZINS, jetzt > vor, jetzt, vor, minOf(r10.first, korbTag))
            }
        }
        if (r10 != null) {
            wertAm(e.rendite1, r10.first)?.let { r1 ->
                val vor = r10Vor?.let { a -> wertAm(e.rendite1, a.first)?.let { a.second - it.second } }
                val jetzt = r10.second - r1.second
                z += Zeile(Groesse.ZINSSTRUKTUR, jetzt > 0, jetzt, vor, r10.first)
            }
            if (r10Vor != null) z += Zeile(Groesse.RENDITE, r10.second < r10Vor.second, r10.second, r10Vor.second, r10.first)
        }
        letzter(e.euroDollar, e.heute)?.let { k ->
            val vor = wertAm(e.euroDollar, k.first - JAHR)?.second ?: return@let
            if (k.second <= 0) return@let
            // Value of the dollar in euros against the previous year
            val a = (vor / k.second - 1) * 100
            z += Zeile(Groesse.DOLLAR, a > 0, a, null, k.first)
        }
        if (korbTag != null && korb != null) z += Zeile(Groesse.ROHSTOFFE, korb < 0, korb, null, korbTag)
        letzter(e.oel, e.heute)?.let { k ->
            jahresaenderung(e.oel, k.first)?.let { a -> z += Zeile(Groesse.OEL, a < 0, a, null, k.first) }
        }
        val m = monat(e.heute)
        z += Zeile(Groesse.SAISON, saisonPositiv(m), m.toDouble(), null, e.heute)
        if (z.size < MINDEST) return null
        val positiv = z.count { it.positiv }
        return Ergebnis(lage(positiv, z.size), positiv, z)
    }
}
