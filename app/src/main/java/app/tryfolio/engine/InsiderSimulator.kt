package app.tryfolio.engine

import app.tryfolio.market.SecInsider
import java.time.LocalDate

// Insider simulator (0.77): the backtest of the cluster buys from „Wirkt das?“ ("Does it work?") with adjustable rules, computed from
// the buys of the Form 4 filings (SecInsider, with person, role, amount and filing day) and the daily closing prices. The
// standard rule is that of the shipped calculation (tools/sec/cluster_rueckschau.py): at least three insiders within ten
// days, from the filing, entry at the closing price of the first trading day after it, 60 trading days, per stock at most
// one cluster in 90 days, against the S&P 500. Pure calculation without network.
object InsiderSimulator {

    // Minimum amount: per buy (each buy only counts from the amount) or per cluster (sum of the buys in the window).
    enum class Je { KAUF, CLUSTER }

    data class Betrag(val je: Je, val dollar: Double) {
        val keiner: Boolean get() = dollar <= 0
    }

    data class Regeln(
        val mindest: Int = 3,
        val fenster: Int = 10,
        val betrag: Betrag = Betrag(Je.KAUF, 0.0),
        // Only executive board and other executives (roles S and F)
        val nurFuehrung: Boolean = false,
        val halten: Int = 60,
        // Costs per buy and per sell in percent
        val kosten: Double = 0.0,
    ) {
        val standard: Boolean get() = this == STANDARD
    }

    val STANDARD = Regeln()

    // Selection of the adjustable parameters
    val MINDEST = listOf(1, 2, 3, 4, 5)
    val FENSTER = listOf(5, 10, 20, 30)
    val BETRAEGE = listOf(
        Betrag(Je.KAUF, 0.0), Betrag(Je.KAUF, 25_000.0), Betrag(Je.KAUF, 100_000.0),
        Betrag(Je.CLUSTER, 250_000.0), Betrag(Je.CLUSTER, 1_000_000.0),
    )
    val HALTEN = listOf(20, 60, 120, 250)
    val KOSTEN = listOf(0.0, 0.1, 0.25, 0.5, 1.0)

    // Per stock at most one cluster in this many days
    private const val SPERRE = 90

    // A cluster: stock, filing day of the buyer who fulfils the rule (JJJJ-MM-TT), number of insiders, sum of the buys
    class Cl(val symbol: String, val tag: String, val insider: Int, val betrag: Double)

    private fun nr(tag: String): Long = LocalDate.parse(tag).toEpochDay()

    // Clusters by the rules, oldest first. The filing (filing day) counts, not the day of the transaction.
    fun cluster(liste: List<SecInsider.Geschaeft>, r: Regeln): List<Cl> {
        val kaeufe = liste.filter { g ->
            g.kauf && g.wert > 0 && g.f.isNotBlank() &&
                (!r.nurFuehrung || g.r == "S" || g.r == "F") &&
                (r.betrag.je != Je.KAUF || g.wert >= r.betrag.dollar)
        }
        val aus = ArrayList<Cl>()
        for ((k, l0) in kaeufe.groupBy { it.k }) {
            val l = l0.sortedBy { it.f }
            val tage = LongArray(l.size) { nr(l[it].f) }
            var letzter: Long? = null
            for (i in l.indices) {
                val t = tage[i]
                // Buys of the filing days t - window to t (the list is sorted by filing day)
                val im = l.indices.filter { tage[it] in (t - r.fenster)..t }
                val personen = im.map { l[it].person.trim().lowercase() }.toSet()
                if (personen.size < r.mindest) continue
                if (letzter != null && t - letzter < SPERRE) continue
                val summe = im.sumOf { l[it].wert }
                if (r.betrag.je == Je.CLUSTER && summe < r.betrag.dollar) continue
                aus += Cl(k, l[i].f, personen.size, summe)
                letzter = t
            }
        }
        return aus.sortedWith(compareBy<Cl> { it.tag }.thenBy { it.symbol })
    }

    // First index with day > tag (day number); anzahl if there is none.
    private fun indexAfterDay(k: KongressAuswertung.Kurse, tag: Long): Int {
        var lo = 0
        var hi = k.anzahl
        while (lo < hi) { val m = (lo + hi) ushr 1; if (k.dayAt(m) > tag) hi = m else lo = m + 1 }
        return lo
    }

    // First index with day >= tag (day number); anzahl if there is none.
    private fun fromDay(k: KongressAuswertung.Kurse, tag: Int): Int {
        var lo = 0
        var hi = k.anzahl
        while (lo < hi) { val m = (lo + hi) ushr 1; if (k.dayAt(m) >= tag) hi = m else lo = m + 1 }
        return lo
    }

    // Return after costs per buy and sell (k as a fraction): the entry costs k, the exit costs k of the proceeds.
    internal fun afterCosts(r: Double, k: Double): Double = (1 + r) * (1 - k) / (1 + k) - 1

    private class Ergebnis(val c: Cl, val r: Double, val i: Double, val pfad: DoubleArray, val ip: DoubleArray)

    // Result in the form of the shipped backtest, so that „Wirkt das?“ shows both the same way. null without evaluated
    // clusters. kurse returns the closing prices of a stock (null or empty: without prices), index those of the S&P 500. stand and
    // beginn: last and first day of the filings (JJJJ-MM-TT). Costs apply only to the stocks, not to the index.
    fun calculateIt(
        cluster: List<Cl>, kurse: (String) -> KongressAuswertung.Kurse?, index: KongressAuswertung.Kurse?, r: Regeln, stand: String, beginn: String,
    ): WirktDas.Cluster? {
        index ?: return null
        if (index.leer) return null
        val k = r.kosten / 100.0
        val h = r.halten
        val erg = ArrayList<Ergebnis>()
        var ohne = 0
        var offen = 0
        for (c in cluster) {
            val kk = kurse(c.symbol)
            if (kk == null || kk.leer) { ohne++; continue }
            val i = indexAfterDay(kk, nr(c.tag))
            if (i + h >= kk.anzahl) { offen++; continue }
            val e = kk.valueAt(i).toDouble()
            val j = fromDay(index, kk.dayAt(i))
            if (j + h >= index.anzahl) { offen++; continue }
            val ie = index.valueAt(j).toDouble()
            erg += Ergebnis(
                c, afterCosts(kk.valueAt(i + h) / e - 1, k), index.valueAt(j + h) / ie - 1,
                DoubleArray(h + 1) { s -> afterCosts(kk.valueAt(i + s) / e - 1, k) }, DoubleArray(h + 1) { s -> index.valueAt(j + s) / ie - 1 },
            )
        }
        if (erg.isEmpty()) return null
        val n = erg.size
        fun r4(x: Double) = Math.round(x * 10_000.0) / 10_000.0
        val jahre = erg.groupBy { it.c.tag.take(4) }.entries.sortedBy { it.key }.map { (j, l) ->
            WirktDas.ClusterJahr(
                j.toInt(), l.size, r4(l.sumOf { it.r } / l.size), r4(l.sumOf { it.i } / l.size), r4(l.count { it.r > it.i }.toDouble() / l.size),
            )
        }
        val schritt = maxOf(1, h / 20)
        val stufen = (0..h step schritt).toMutableList().also { if (it.last() != h) it += h }
        val kurve = stufen.map { s -> listOf(s.toDouble(), r4(erg.sumOf { it.pfad[s] } / n), r4(erg.sumOf { it.ip[s] } / n)) }
        val schlecht = erg.minBy { it.r }
        val gut = erg.maxBy { it.r }
        return WirktDas.Cluster(
            stand = stand, ab = beginn, halten = h, fenster = r.fenster, mindest = r.mindest,
            cluster = cluster.size, ausgewertet = n, ohneKurse = ohne, offen = offen,
            rendite = r4(erg.sumOf { it.r } / n), index = r4(erg.sumOf { it.i } / n),
            median = r4(erg.map { it.r }.sorted()[n / 2]), indexMedian = r4(erg.map { it.i }.sorted()[n / 2]),
            treffer = r4(erg.count { it.r > it.i }.toDouble() / n),
            schlechtester = WirktDas.Extrem(schlecht.c.symbol, schlecht.c.tag, r4(schlecht.r)),
            bester = WirktDas.Extrem(gut.c.symbol, gut.c.tag, r4(gut.r)),
            jahre = jahre, kurve = kurve,
        )
    }
}
