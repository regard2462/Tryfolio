package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

// Calculations (0.76): contributions of the holdings to the daily movement of ETFs and indices, risk metrics
// for the stock comparison, price target range of the analysts, deviation in the economic calendar, breadth of the watchlist,
// pairs per sector and the filter for management among the insiders. All textbook calculation, without judgement.
object Beitraege {
    // anteil: share of the reference quantity (0.05 = 5 %), aenderung: daily change of the holding in percent. beitrag in
    // percentage points of the reference quantity (share times change).
    data class Eintrag(val symbol: String, val name: String, val anteil: Double, val aenderung: Double) {
        val beitrag: Double get() = anteil * aenderung
    }

    // Bring shares to a sum of 1 (index weight by market value); securities without weight stay 0.
    fun normalizedWeights(gewichte: List<Double>): List<Double> {
        val s = gewichte.filter { it > 0 && it.isFinite() }.sum()
        return if (s <= 0) gewichte.map { 0.0 } else gewichte.map { if (it > 0 && it.isFinite()) it / s else 0.0 }
    }

    fun totalOf(l: List<Eintrag>): Double = l.sumOf { it.beitrag }

    // The entries with the largest amount of the contribution, of which at most n per direction, sorted by contribution.
    fun largestSegments(l: List<Eintrag>, n: Int): List<Eintrag> {
        val plus = l.filter { it.beitrag > 0 }.sortedByDescending { it.beitrag }.take(n)
        val minus = l.filter { it.beitrag < 0 }.sortedBy { it.beitrag }.take(n)
        return (plus + minus).sortedByDescending { it.beitrag }
    }

    // Tickers of the indices in Yahoo spelling to the key of the members in the catalogue.
    private val INDEX = mapOf(
        "^GDAXI" to "DAX", "^MDAXI" to "MDAX", "^TECDAX" to "TECDAX", "^SDAXI" to "SDAX", "^GSPC" to "SP500", "^NDX" to "NDX",
        "^DJI" to "DJIA", "^STOXX50E" to "ESTX50", "^FTSE" to "FTSE100", "^FCHI" to "CAC40", "^SSMI" to "SMI", "^AEX" to "AEX",
        "^IBEX" to "IBEX35", "FTSEMIB.MI" to "FTSEMIB", "^ATX" to "ATX", "^OMXS30" to "OMXS30", "^OMXC25" to "OMXC25",
        "^OMXH25" to "OMXH25", "OBX.OL" to "OBX", "^N225" to "NIKKEI225",
    )

    fun indexKey(symbol: String): String? = INDEX[symbol.uppercase()]
}

object Risikokennzahlen {
    data class Ergebnis(val volatilitaet: Double, val maxRueckgang: Double)

    // From daily closing prices (oldest first) of the last up to 252 trading days: volatility as standard deviation of the
    // logarithmic daily returns times square root of 252, in percent; largest drawdown from the high to the following low in
    // percent (negative). Null with fewer than 30 prices.
    fun computeFrom(schluss: List<Double>): Ergebnis? {
        val k = schluss.filter { it > 0 && it.isFinite() }.takeLast(253)
        if (k.size < 30) return null
        val r = (1 until k.size).map { ln(k[it] / k[it - 1]) }
        val m = r.average()
        val v = r.sumOf { (it - m) * (it - m) } / (r.size - 1)
        var hoch = k[0]
        var tief = 0.0
        for (c in k) {
            if (c > hoch) hoch = c
            val d = (c / hoch - 1.0) * 100.0
            if (d < tief) tief = d
        }
        return Ergebnis(sqrt(v) * sqrt(252.0) * 100.0, tief)
    }
}

object KurszielLage {
    // Position of price and target values on a scale from 0 to 1 over the range of all values (with a little margin).
    data class Lage(val tief: Double, val hoch: Double, val skalaVon: Double, val skalaBis: Double, val kurs: Double, val median: Double?) {
        private fun f(x: Double) = ((x - skalaVon) / (skalaBis - skalaVon)).coerceIn(0.0, 1.0).toFloat()
        val tiefPos: Float get() = f(tief)
        val hochPos: Float get() = f(hoch)
        val kursPos: Float get() = f(kurs)
        val medianPos: Float? get() = median?.let { f(it) }
        // Distance of the price to the median in percent of the median (negative: price below the median)
        val abweichung: Double? get() = median?.takeIf { it > 0 }?.let { (kurs / it - 1.0) * 100.0 }
    }

    // Null without a valid range or price.
    fun situationOf(kurs: Double, tief: Double, hoch: Double, median: Double?): Lage? {
        if (kurs <= 0 || tief <= 0 || hoch < tief || !kurs.isFinite()) return null
        val alle = listOfNotNull(kurs, tief, hoch, median?.takeIf { it > 0 })
        val von = alle.min()
        val bis = alle.max()
        val rand = (bis - von).takeIf { it > 0 }?.times(0.06) ?: bis * 0.05
        return Lage(tief, hoch, von - rand, bis + rand, kurs, median?.takeIf { it > 0 })
    }

    // Upgrades and downgrades within the last tage days.
    fun levelsOf(urteile: List<Analystenbilanz.Urteil>, jetzt: Long, tage: Int): Pair<Int, Int> {
        val ab = jetzt - tage * 86_400_000L
        val l = urteile.filter { it.zeit >= ab }
        return l.count { it.aktion == "up" } to l.count { it.aktion == "down" }
    }
}

object Abweichung {
    // Number and suffix from a figure such as „3.2%“, „$1.2B“, „-0.5%“, „250K“, „(0.3)%“; thousands separator comma.
    private val ZAHL = Regex("^\\(?([-+]?)\\$?([-+]?[0-9][0-9,]*\\.?[0-9]*)\\)?\\s*(.*)$")

    private fun readFrom(s: String): Pair<Double, String>? {
        val m = ZAHL.find(s.trim()) ?: return null
        val z = (m.groupValues[1] + m.groupValues[2]).replace(",", "").toDoubleOrNull() ?: return null
        return z to m.groupValues[3].trim()
    }

    // Difference between reported value and expectation with the suffix of the reported value; null if a figure is not a
    // number or the suffixes differ.
    data class Diff(val betrag: Double, val zusatz: String, val nachkommastellen: Int)

    fun diff(ist: String?, erwartet: String?): Diff? {
        if (ist == null || erwartet == null) return null
        val a = readFrom(ist) ?: return null
        val b = readFrom(erwartet) ?: return null
        if (a.second != b.second) return null
        val stellen = maxOf(placesOf(ist), placesOf(erwartet))
        val d = a.first - b.first
        return Diff(if (abs(d) < 10.0.pow(-stellen) / 2) 0.0 else d, a.second, stellen)
    }

    private fun placesOf(s: String): Int {
        val z = ZAHL.find(s.trim())?.groupValues?.get(2) ?: return 0
        return if ('.' in z) z.substringAfter('.').length else 0
    }
}

object WatchBreite {
    data class Ergebnis(val steigen: Int, val fallen: Int, val gleich: Int, val mittel: Double?)

    // From the daily changes in percent (null = no price): how many rise, fall, stay, and the simple mean.
    fun computeFrom(aenderungen: List<Double?>): Ergebnis {
        val w = aenderungen.filterNotNull().filter { it.isFinite() }
        return Ergebnis(w.count { it > 0.005 }, w.count { it < -0.005 }, w.count { it in -0.005..0.005 }, w.takeIf { it.isNotEmpty() }?.average())
    }
}

object Paare {
    // Pairs from the first four candidates (sorted by market value), two neighbouring ones each and the two largest:
    // for four candidates a,b,c,d the pairs a-b, c-d, a-c. At most three pairs.
    fun buildPairs(kandidaten: List<String>): List<Pair<String, String>> {
        val k = kandidaten.distinct().take(4)
        return buildList {
            if (k.size >= 2) add(k[0] to k[1])
            if (k.size >= 4) add(k[2] to k[3])
            if (k.size >= 3) add(k[0] to k[2])
        }
    }
}

object InsiderFuehrung {
    // Management roles: executive board and other managers, without supervisory board and major shareholders.
    val ROLLEN: Set<InsiderTrend.Rolle> = setOf(InsiderTrend.Rolle.SPITZE, InsiderTrend.Rolle.FUEHRUNG)

    fun activeOnes(rollen: Set<InsiderTrend.Rolle>): Boolean = rollen == ROLLEN
}
