package app.tryfolio.engine

import kotlin.math.abs

// Reported EPS against the expected one (0.78): one formula, one threshold and one series for all places
// that classify quarterly figures (events, movement on the figures, financials, opportunities and risks, quarterly overview).
object Gewinnueberraschung {

    // up to this deviation in percent a figure counts as expected.
    const val SCHWELLE = 2.0

    enum class Urteil { UEBERTROFFEN, WIE_ERWARTET, VERFEHLT }

    // deviation in percent of the expectation, relative to its absolute value (from -0.10 to -0.05 is +50 %); null without both
    // values or with an expectation of 0.
    fun deviationFromEstimate(ist: Double?, erwartet: Double?): Double? {
        if (ist == null || erwartet == null || erwartet == 0.0 || !erwartet.isFinite() || !ist.isFinite()) return null
        return (ist - erwartet) / abs(erwartet) * 100.0
    }

    // actual and expectation are in the same unit (876): a factor above three with a difference of more than one dollar indicates
    // different units (share versus depositary receipt, national currency versus dollar), then no comparison is shown.
    fun isComparable(ist: Double?, erwartet: Double?): Boolean {
        if (ist == null || erwartet == null || !ist.isFinite() || !erwartet.isFinite()) return true
        if (abs(ist - erwartet) <= 1.0) return true
        if (ist == 0.0 || erwartet == 0.0 || (ist > 0) != (erwartet > 0)) return true
        val faktor = abs(ist / erwartet)
        return faktor <= 3.0 && faktor >= 1.0 / 3.0
    }

    // up to this deviation in percent the percentage still says something; above it the expectation is near zero.
    const val MAX_PROZENT = 500.0

    // A percentage says something if actual and expectation have the same sign and the expectation is not near zero.
    // Otherwise the difference is shown in the currency (from -0.002 to -0.21 is -9,700 %, from 0.30 to -0.05 is -117 %).
    fun isPercentMeaningful(ist: Double?, erwartet: Double?): Boolean {
        val a = deviationFromEstimate(ist, erwartet) ?: return false
        if (ist == null || erwartet == null) return false
        if (ist != 0.0 && (ist > 0) != (erwartet > 0)) return false
        return abs(a) <= MAX_PROZENT
    }

    fun verdictOf(abweichung: Double): Urteil = when {
        abweichung > SCHWELLE -> Urteil.UEBERTROFFEN
        abweichung < -SCHWELLE -> Urteil.VERFEHLT
        else -> Urteil.WIE_ERWARTET
    }

    fun verdictOf(ist: Double?, erwartet: Double?): Urteil? = deviationFromEstimate(ist, erwartet)?.let(::verdictOf)

    // a reported quarter: ende as "yyyy-MM-dd"; missing values are null, never 0.
    data class Quartal(val ende: String, val ist: Double?, val erwartet: Double?) {
        val abweichung: Double? get() = deviationFromEstimate(ist, erwartet)
    }

    // quarters with both values, as tables and counts need them.
    fun isFactorDataComplete(q: List<Quartal>): List<Quartal> = q.filter { it.ist != null && it.erwartet != null }

    // uebertroffen (beaten) and verfehlt (missed) count only beyond the threshold; gezaehlt: quarters with a usable expectation.
    data class Bilanz(val uebertroffen: Int, val verfehlt: Int, val gezaehlt: Int)

    // paare: reported and expected per quarter, oldest first; the last anzahl are evaluated.
    fun balanceOf(paare: List<Pair<Double, Double>>, anzahl: Int = 4): Bilanz {
        val urteile = paare.takeLast(anzahl).mapNotNull { verdictOf(it.first, it.second) }
        return Bilanz(urteile.count { it == Urteil.UEBERTROFFEN }, urteile.count { it == Urteil.VERFEHLT }, urteile.size)
    }
}

// dates of the earnings reports on the security page (0.78).
object Zahlentermine {

    private const val TAG_MS = 86_400_000L

    // a date is listed among the upcoming ones as long as it is no more than one day past (like ex-date and payment date).
    fun isUpcoming(termin: Long, jetzt: Long): Boolean = termin > jetzt - TAG_MS

    // publication day for a quarter end (both days since 1970): the first known date lying up to
    // 120 days after the quarter end; null if none fits.
    fun publicationDateFor(quartalsende: Long, termine: List<Long>): Long? =
        termine.filter { it - quartalsende in 1..120 }.minOrNull()

    // up to this many days after the quarter end a past date counts as the publication of this quarter;
    // the quarter before ended clearly earlier in every rhythm (three months plus deadline).
    private const val FRIST_TAGE = 95L

    // a date is upcoming as in anstehend(termin, jetzt), unless it is already past and the figures are available:
    // a reported publication day (meldetage) or a quarter that ended shortly before the date (quartalsenden).
    // All days as days since 1970 (terminTag is the day of the date).
    fun isUpcoming(termin: Long, jetzt: Long, terminTag: Long, meldetage: List<Long>, quartalsenden: List<Long>): Boolean {
        if (!isUpcoming(termin, jetzt)) return false
        if (termin > jetzt) return true
        return terminTag !in meldetage && quartalsenden.none { terminTag - it in 1..FRIST_TAGE }
    }

    // quarter ends that share a publication day with a later quarter: there the day belongs to the
    // quarter that ended closest before it (two figures on the same day are one date, not two).
    fun displacedQuarters(quartalsenden: List<Long>, termine: List<Long>): Set<Long> =
        quartalsenden.distinct().mapNotNull { e -> publicationDateFor(e, termine)?.let { it to e } }
            .groupBy({ it.first }, { it.second })
            .values.flatMap { g -> val bester = g.max(); g.filter { it != bester } }.toSet()
}
