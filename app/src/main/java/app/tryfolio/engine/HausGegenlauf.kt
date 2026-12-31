package app.tryfolio.engine

import java.time.LocalDate

// [0.88] Analyst firm against its own holdings: a firm recommends buying and in the same or the following 13F quarter has
// significantly reduced its holdings (or the reverse: selling, and significantly increased). Pure calculation without network.
//
// Limits that must be stated in the app's text: the 13F holdings of large banks include client accounts, asset management funds,
// hedges and market making. Research is separate from that. The result is a hint and not proof.
//
// Rules:
// - Stance: a firm counts with its most recent rating (buy or sell, also reiterated). If it is hold, there is no
//   statement. The ratings of the last FENSTER_TAGE days that carry the same direction without interruption are counted.
// - Quarter: a rating applies to the change in the quarter in which it was issued and to that in the following one. Earlier changes do not count,
//   a quarter not yet reported says nothing.
// - Threshold: at least MIN_PROZENT change in the share count and at least MIN_BETRAG dollars change in value. An exit is -100 %,
//   a new holding has no percentage. If the holding is missing in both quarters, there is no statement.
// - Splits: if a split lies in the comparison period or the change looks like one, it is left out.
object HausGegenlauf {

    const val FENSTER_TAGE = 183
    const val MIN_PROZENT = 20.0
    const val MIN_BETRAG = 10_000_000.0

    private const val TAG = 86_400_000L

    enum class Quelle { EDGAR, GESAMT13F, YAHOO }

    // Change in a firm's share count in a 13F quarter. stichtag: end of the quarter (JJJJ-MM-TT). kurs: value per share on the reference date in
    // dollars, kursVorher on the reference date before (0 = unknown).
    data class Aenderung(
        val stichtag: String, val vorher: Double, val nachher: Double, val kurs: Double = 0.0, val kursVorher: Double = 0.0,
        val quelle: Quelle = Quelle.EDGAR,
    ) {
        val prozent: Double? get() = if (vorher > 0.0) (nachher / vorher - 1.0) * 100.0 else null

        // Value of the change in dollars, additional purchase positive; 0 without a price
        val betrag: Double get() = (nachher - vorher) * kurs
    }

    // Holdings of a firm according to a source: name as the source calls it (holder or filer).
    data class Bestand(val name: String, val aenderungen: List<Aenderung>)

    // kauft: the firm recommends buying (and has reduced). Otherwise it recommends selling (and has increased).
    // empfehlung: rating as at Yahoo (e.g. "Buy"); zeit: day of the rating; prozent null for a new holding; betrag in dollars with sign
    data class Fall(
        val haus: String, val kauft: Boolean, val empfehlung: String, val zeit: Long, val stichtag: String,
        val prozent: Double?, val betrag: Double, val quelle: Quelle,
    ) {
        val ausgestiegen: Boolean get() = kauft && prozent != null && prozent <= -99.95
    }

    // Rating as direction: +1 buy (also Outperform, Overweight), -1 sell, 0 hold or unknown.
    fun directionOf(nach: String): Int {
        val s = Analystenbilanz.levelOf(nach) ?: return 0
        return if (s > 0) 1 else if (s < 0) -1 else 0
    }

    // Day as epoch day (UTC)
    private fun dayOf(ms: Long): LocalDate = LocalDate.ofEpochDay(Math.floorDiv(ms, TAG))

    // Last day of the calendar quarter in which the day falls (13F reference dates are quarter ends).
    fun quarterEnd(tag: LocalDate): LocalDate {
        val m = ((tag.monthValue - 1) / 3 + 1) * 3
        return LocalDate.of(tag.year, m, 1).plusMonths(1).minusDays(1)
    }

    fun quarterEnd(ms: Long): LocalDate = quarterEnd(dayOf(ms))

    fun followingQuarterEnd(ende: LocalDate): LocalDate = quarterEnd(ende.plusDays(1))

    // „Q3 2026“ for the reference date, null for an unreadable day
    fun quarterName(stichtag: String): String? {
        val d = runCatching { LocalDate.parse(stichtag.trim()) }.getOrNull() ?: return null
        return "Q" + ((d.monthValue - 1) / 3 + 1) + " " + d.year
    }

    // A rating with direction
    class Haltung(val haus: String, val richtung: Int, val einstufungen: List<Analystenbilanz.Urteil>)

    // Stance per firm from the ratings: the most recent rating determines the direction; plus the ratings in the window that carry it without a break
    // (newest first). Ratings with an unknown level are skipped. Without a rating in the window or with hold there is no stance.
    fun analystStances(urteile: List<Analystenbilanz.Urteil>, jetzt: Long, tage: Int = FENSTER_TAGE): List<Haltung> {
        val ab = jetzt - tage * TAG
        val aus = ArrayList<Haltung>()
        urteile.filter { it.haus.isNotBlank() && it.zeit <= jetzt }.groupBy { it.haus.trim().lowercase() }.values.forEach { liste ->
            val neu = liste.sortedByDescending { it.zeit }.filter { Analystenbilanz.levelOf(it.nach) != null }
            val r = neu.firstOrNull()?.let { directionOf(it.nach) } ?: return@forEach
            if (r == 0) return@forEach
            val lauf = neu.takeWhile { directionOf(it.nach) == r }.filter { it.zeit >= ab }
            if (lauf.isNotEmpty()) aus += Haltung(lauf.first().haus.trim(), r, lauf)
        }
        return aus
    }

    // Split in the comparison period (previous quarter, reference date] or a change that looks like it: the share count changes by more than
    // a factor of 1.8 and the price moves the opposite way, so that the value of the position stays almost the same.
    fun isSplitSuspected(a: Aenderung, splits: List<Long>): Boolean {
        val ende = runCatching { LocalDate.parse(a.stichtag) }.getOrNull() ?: return false
        val start = quarterEnd(ende.minusMonths(3))
        if (splits.any { val d = dayOf(it); d > start && d <= ende }) return true
        if (a.vorher <= 0.0 || a.nachher <= 0.0 || a.kurs <= 0.0 || a.kursVorher <= 0.0) return false
        val r = a.nachher / a.vorher
        val p = a.kurs / a.kursVorher
        val wert = r * p
        if (wert !in 0.6..1.5) return false
        return (r >= 1.8 && p <= 0.6) || (r <= 1.0 / 1.8 && p >= 1.0 / 0.6)
    }

    // Does the change go against the direction of the recommendation? kauft: reduction, otherwise increase.
    internal fun isCounterMove(a: Aenderung, kauft: Boolean): Boolean {
        if (a.vorher <= 0.0 && a.nachher <= 0.0) return false
        if (a.kurs <= 0.0) return false
        val betrag = a.betrag
        if (kauft) {
            if (betrag > -MIN_BETRAG) return false
            val p = a.prozent ?: return false
            return p <= -MIN_PROZENT + 1e-9
        }
        if (betrag < MIN_BETRAG) return false
        val p = a.prozent
        return p == null || p >= MIN_PROZENT - 1e-9
    }

    // Changes from different sources for one firm: one per reference date, EDGAR before Gesamtbild before Yahoo.
    fun joinTogether(bestaende: List<Aenderung>): List<Aenderung> =
        bestaende.groupBy { it.stichtag }.map { (_, l) -> l.minByOrNull { it.quelle.ordinal }!! }.sortedBy { it.stichtag }

    // Cases: per firm with a matching holding at most one, the one with the largest amount. gleich decides whether a holding belongs to a firm
    // (HausListe.gleich). Sorted by amount, the largest first.
    fun counterMoveCases(
        urteile: List<Analystenbilanz.Urteil>, bestaende: List<Bestand>, jetzt: Long, splits: List<Long> = emptyList(),
        gleich: (String, String) -> Boolean = HausListe::isSameAs,
    ): List<Fall> {
        val aus = ArrayList<Fall>()
        for (h in analystStances(urteile, jetzt)) {
            val aenderungen = joinTogether(bestaende.filter { gleich(h.haus, it.name) }.flatMap { it.aenderungen })
            if (aenderungen.isEmpty()) continue
            val kauft = h.richtung > 0
            var beste: Fall? = null
            for (u in h.einstufungen) {
                val q = quarterEnd(u.zeit)
                val gilt = setOf(q.toString(), followingQuarterEnd(q).toString())
                for (a in aenderungen) {
                    val stichtag = runCatching { quarterEnd(LocalDate.parse(a.stichtag)) }.getOrNull() ?: continue
                    if (stichtag.toString() !in gilt) continue
                    if (isSplitSuspected(a, splits) || !isCounterMove(a, kauft)) continue
                    val f = Fall(h.haus, kauft, u.nach.trim(), u.zeit, stichtag.toString(), a.prozent, a.betrag, a.quelle)
                    if (beste == null || kotlin.math.abs(f.betrag) > kotlin.math.abs(beste.betrag)) beste = f
                }
            }
            beste?.let { aus += it }
        }
        return aus.sortedByDescending { kotlin.math.abs(it.betrag) }
    }

    // Sum of the sought share count of a firm in one quarter (source EDGAR); zeilen: number of all rows of the table.
    class QuartalSumme(val stichtag: String, val zeilen: Int, val stueck: Double)

    // Smallest ratio of the row counts of two filings from which they are comparable. A filing with only a fraction of the rows of the
    // neighbouring quarter is incomplete (e.g. only part of the corporate group) and is no good for comparison.
    const val MIN_ZEILEN_VERHAELTNIS = 0.5

    // Changes from consecutive quarters: the previous quarter must be the immediately preceding quarter end. kurs returns the
    // price in dollars on the reference date (0 = unknown). If the holding is missing in both quarters, no change is produced.
    fun changesOf(quartale: List<QuartalSumme>, kurs: (String) -> Double): List<Aenderung> {
        val nach = quartale.associateBy { it.stichtag }
        return quartale.sortedBy { it.stichtag }.mapNotNull { q ->
            val ende = runCatching { LocalDate.parse(q.stichtag) }.getOrNull() ?: return@mapNotNull null
            val v = nach[quarterEnd(ende.minusMonths(3)).toString()] ?: return@mapNotNull null
            if (v.stueck <= 0.0 && q.stueck <= 0.0) return@mapNotNull null
            if (v.zeilen <= 0 || q.zeilen <= 0) return@mapNotNull null
            if (minOf(v.zeilen, q.zeilen).toDouble() / maxOf(v.zeilen, q.zeilen) < MIN_ZEILEN_VERHAELTNIS) return@mapNotNull null
            Aenderung(q.stichtag, v.stueck, q.stueck, kurs(q.stichtag), kurs(v.stichtag), Quelle.EDGAR)
        }
    }

    // Holder of a list (Yahoo or Gesamtbild) with change in the share count in percent compared with the previous quarter: a change in the quarter of the
    // reference date. wert: value of the position in dollars. Null without share count, value or information.
    fun caseFromHolder(name: String, stichtag: Long, stueck: Double, wert: Double, prozent: Double?, quelle: Quelle): Bestand? {
        if (prozent == null || !prozent.isFinite() || prozent <= -100.0 || stueck <= 0.0 || wert <= 0.0 || stichtag <= 0L) return null
        val vorher = stueck / (1.0 + prozent / 100.0)
        return Bestand(name, listOf(Aenderung(quarterEnd(stichtag).toString(), vorher, stueck, wert / stueck, 0.0, quelle)))
    }

    // Weight on the scales by number of firms on one side: one firm 0.75, two 1.0, three and more 1.25.
    fun factorOf(anzahl: Int): Double = when {
        anzahl <= 0 -> 0.0
        anzahl == 1 -> 0.75
        anzahl == 2 -> 1.0
        else -> 1.25
    }
}
