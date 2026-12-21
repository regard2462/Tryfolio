package app.tryfolio.engine

import java.util.TreeMap
import kotlin.math.max
import kotlin.math.sqrt

// Evaluations across all representatives and senators: the strategy „Kongress kauft“ and the ranking.
//
// Kongress kauft: every week a new portfolio of the stocks whose purchase was reported in the last 30 days,
// weighted by the midpoint of the reported ranges, at most 10 % per stock. Calculated from the day of the filing,
// not from the trade: that is how it could actually have been replicated. Bought at the closing price of the first
// trading day after the day on which the portfolio is fixed.
//
// Ranking: for every purchase of the last twelve months the stock's performance from the closing price on the trade day
// to the latest closing price against the S&P 500 over the same period, weighted by the midpoint of the range. Both evaluations
// use daily closing prices.
object KongressAuswertung {

    const val TAG = 86_400_000L

    data class Handel(
        val person: String,
        val name: String,
        // H House of Representatives, S Senate.
        val gruppe: Char,
        val symbol: String,
        val kauf: Boolean,
        val datum: Long,
        val gemeldet: Long,
        val betrag: Double,
        // SP spouse, JT joint, DC dependent child, empty self (0.76).
        val inhaber: String = "",
    )

    // Closing prices ascending by day (day number since 1970), in arrays instead of objects: with over a thousand stocks
    // a phone's memory would otherwise not suffice.
    class Kurse(private val tage: IntArray, private val werte: FloatArray) {
        val leer: Boolean get() = tage.isEmpty()
        val anzahl: Int get() = tage.size
        fun dayAt(i: Int): Int = tage[i]
        fun valueAt(i: Int): Float = werte[i]

        // Price on the day or on the last day before; null before the first price.
        fun am(ms: Long): Double? {
            val tag = Math.floorDiv(ms, TAG).toInt()
            var lo = 0
            var hi = tage.size - 1
            var treffer = -1
            while (lo <= hi) {
                val mitte = (lo + hi) ushr 1
                if (tage[mitte] <= tag) { treffer = mitte; lo = mitte + 1 } else hi = mitte - 1
            }
            return if (treffer < 0) null else werte[treffer].toDouble()
        }

        // Closing price of the first trading day after the day of ms; null if there is no price after it yet.
        fun nach(ms: Long): Double? {
            val tag = Math.floorDiv(ms, TAG).toInt()
            var lo = 0
            var hi = tage.size - 1
            var treffer = -1
            while (lo <= hi) {
                val mitte = (lo + hi) ushr 1
                if (tage[mitte] > tag) { treffer = mitte; hi = mitte - 1 } else lo = mitte + 1
            }
            return if (treffer < 0) null else werte[treffer].toDouble()
        }

        val letzter: Double? get() = if (werte.isEmpty()) null else werte.last().toDouble()

        companion object {
            fun aus(karte: Map<Long, Double>): Kurse {
                val s = TreeMap(karte)
                return Kurse(s.keys.map { it.toInt() }.toIntArray(), s.values.map { it.toFloat() }.toFloatArray())
            }
        }
    }

    data class Strategie(
        val verlauf: List<Pair<Long, Double>>,
        val vergleich: List<Pair<Long, Double>>,
        val gewichte: List<Pair<String, Double>>,
        val renditePa: Double?,
        val vergleichPa: Double?,
        val schwankungPa: Double?,
        val maxVerlust: Double,
    )

    const val FENSTER_TAGE = 30

    // Since inception: every reported purchase stays in the portfolio until the same person sells.
    const val MAX_TAGE = 100_000

    // Selectable periods from whose purchases the portfolio consists.
    val FENSTER = listOf(30, 90, 180, 365, MAX_TAGE)
    const val HOECHSTENS = 0.10

    // Weights as of bis: per person and stock the purchases whose filing falls in (bis - tage, bis], minus
    // the sales of the same person reported up to then (never below zero); only stocks with a price.
    fun weightsOf(handel: List<Handel>, bis: Long, tage: Int = FENSTER_TAGE, hatKurs: (String) -> Boolean): List<Pair<String, Double>> {
        val ab = bis - tage.toLong() * TAG
        val sortiert = if ((1 until handel.size).all { handel[it - 1].gemeldet <= handel[it].gemeldet }) handel else handel.sortedBy { it.gemeldet }
        val bestand = HashMap<Pair<String, String>, Double>()
        for (h in sortiert) {
            if (h.gemeldet > bis) break
            val k = h.person to h.symbol
            if (h.kauf) { if (h.gemeldet > ab) bestand.merge(k, h.betrag, Double::plus) }
            else bestand[k]?.let { b -> if (b - h.betrag > 0) bestand[k] = b - h.betrag else bestand.remove(k) }
        }
        val summen = HashMap<String, Double>()
        for ((k, b) in bestand) if (b > 0 && hatKurs(k.second)) summen.merge(k.second, b, Double::plus)
        return capGrowth(summen)
    }

    // Shares with an upper limit: whatever exceeds 10 % is distributed over the others.
    fun capGrowth(summen: Map<String, Double>, grenze: Double = HOECHSTENS): List<Pair<String, Double>> {
        val gesamt = summen.values.sum()
        if (gesamt <= 0) return emptyList()
        val w = summen.mapValues { it.value / gesamt }.toMutableMap()
        if (w.size * grenze < 1.0) return w.entries.sortedByDescending { it.value }.map { it.key to it.value }
        repeat(20) {
            val ueber = w.filterValues { it > grenze + 1e-12 }
            if (ueber.isEmpty()) return@repeat
            val rest = ueber.values.sumOf { it - grenze }
            ueber.keys.forEach { w[it] = grenze }
            val frei = w.filterValues { it < grenze - 1e-12 }
            val s = frei.values.sum()
            if (s <= 0) return@repeat
            frei.forEach { (k, v) -> w[k] = v + rest * v / s }
        }
        return w.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    // Weekly history from the first day with a full filing window, starting at 100.
    fun strategyOf(handel: List<Handel>, kurse: Map<String, Kurse>, index: Kurse?, jetzt: Long, tage: Int = FENSTER_TAGE): Strategie? {
        // Purchases and sales, sorted by filing
        val kaeufe = handel.filter { it.symbol in kurse }.sortedBy { it.gemeldet }
        val erste = kaeufe.filter { it.kauf }.minOfOrNull { it.gemeldet } ?: return null
        // Start once the window has been filled once, for long windows after 30 days
        var t = Math.floorDiv(erste, TAG) * TAG + minOf(tage, FENSTER_TAGE) * TAG
        val verlauf = ArrayList<Pair<Long, Double>>()
        val vergleich = ArrayList<Pair<Long, Double>>()
        var wert = 100.0
        var iWert = 100.0
        verlauf += t to wert
        index?.let { vergleich += t to iWert }
        val wochen = ArrayList<Double>()
        while (t + 7 * TAG <= jetzt) {
            val n = t + 7 * TAG
            // Entry on the first trading day after the reference date, exit on the first after the next one (before the first
            // price after that: the last known one)
            val w = weightsOf(kaeufe, t, tage) { s -> kurse[s]?.nach(t) != null }
            val r = if (w.isEmpty()) 0.0 else w.sumOf { (s, g) ->
                val k = kurse.getValue(s)
                val a = k.nach(t)!!
                g * ((k.nach(n) ?: k.letzter ?: a) / a - 1)
            }
            wert *= 1 + r
            wochen += r
            verlauf += n to wert
            if (index != null) {
                val a = index.nach(t)
                val b = index.nach(n) ?: index.letzter
                if (a != null && b != null && a > 0) iWert *= b / a
                vergleich += n to iWert
            }
            t = n
        }
        if (verlauf.size < 3) return null
        val jahre = (verlauf.last().first - verlauf.first().first) / (365.25 * TAG)
        fun pa(l: List<Pair<Long, Double>>) = if (jahre >= 0.9 && l.size > 1) Math.pow(l.last().second / l.first().second, 1 / jahre) - 1 else null
        var hoch = 0.0
        var tief = 0.0
        for ((_, v) in verlauf) { hoch = max(hoch, v); tief = minOf(tief, v / hoch - 1) }
        val m = wochen.average()
        val sd = if (wochen.size > 2) sqrt(wochen.sumOf { (it - m) * (it - m) } / (wochen.size - 1)) * sqrt(52.0) else null
        val heute = weightsOf(kaeufe, jetzt, tage) { s -> kurse[s]?.letzter != null }
        return Strategie(verlauf, vergleich, heute, pa(verlauf), pa(vergleich), sd, tief)
    }

    data class Rang(
        val person: String,
        val name: String,
        val gruppe: Char,
        val kaeufe: Int,
        // Weighted lead of the purchases over the S&P 500 (0.05 = 5 percentage points).
        val vorsprung: Double,
        // Share of the purchases that did better than the S&P 500.
        val quote: Double,
        val volumen: Double,
        // Reporting delay of all trades of the twelve months (0.76): median of the days, share over 45 days (0..1),
        // trades and total of the last 90 days. verzug null without an evaluable filing.
        val verzug: Int? = null,
        val spaet: Double? = null,
        val geschaefte90: Int = 0,
        val volumen90: Double = 0.0,
    )

    const val MINDEST_KAEUFE = 3

    fun rankingOf(handel: List<Handel>, kurse: Map<String, Kurse>, index: Kurse, jetzt: Long, tage: Int = 365): List<Rang> {
        val ab = jetzt - tage * TAG
        val alle = handel.filter { it.datum >= ab }.groupBy { it.person }
        return handel.filter { it.kauf && it.datum >= ab }.groupBy { it.person }.mapNotNull { (p, l) ->
            val werte = l.mapNotNull { h ->
                val k = kurse[h.symbol] ?: return@mapNotNull null
                val a = k.am(h.datum) ?: return@mapNotNull null
                val b = k.letzter ?: return@mapNotNull null
                val ia = index.am(h.datum) ?: return@mapNotNull null
                val ib = index.letzter ?: return@mapNotNull null
                if (a <= 0 || ia <= 0) return@mapNotNull null
                Triple(h.betrag, (b / a - 1) - (ib / ia - 1), h)
            }
            if (werte.size < MINDEST_KAEUFE) return@mapNotNull null
            val summe = werte.sumOf { it.first }
            if (summe <= 0) return@mapNotNull null
            val vz = KongressKennzahlen.disclosureDelay(alle[p].orEmpty().map { KongressKennzahlen.Eintrag(it.datum, it.gemeldet, it.betrag) }, jetzt)
            Rang(
                p, l.first().name, l.first().gruppe, werte.size,
                werte.sumOf { it.first * it.second } / summe,
                werte.count { it.second > 0 }.toDouble() / werte.size,
                summe, vz.median, vz.spaet, vz.geschaefte90, vz.volumen90,
            )
        }.sortedByDescending { it.vorsprung }
    }
}
