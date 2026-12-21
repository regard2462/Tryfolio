package app.tryfolio.engine

import app.tryfolio.market.Gesamt13f
import app.tryfolio.market.SecInsider

// Convergence (0.77): stocks where at least two of three groups are buying in the same time window. Insiders: purchases
// of the last 90 days (distinct persons, filing day). Congress: purchases of the last 90 days by filing date
// (distinct representatives and senators). Funds: in the last quarter of the 13F filers more additions than exits and
// net money inflow. Pure calculation from data the app already has.
object Konvergenz {

    const val TAGE = 90
    private const val TAG_MS = 86_400_000L

    // Per stock: number of insider buyers, of members of Congress with a purchase and of net buyers among the funds (0: group is not buying).
    class Zeile(val symbol: String, val name: String, val insider: Int, val kongress: Int, val fonds: Int) {
        val gruppen: Int get() = listOf(insider, kongress, fonds).count { it > 0 }
    }

    // Symbols as in the app's price lists: share classes BRK.B or BRK/B become BRK-B.
    fun tickerOf(k: String): String = k.trim().uppercase().replace(Regex("^([A-Z0-9]+)[./]([A-KM-Z])$"), "$1-$2")

    // Distinct persons with a purchase (filing day ab to bis, JJJJ-MM-TT), per symbol, plus the company name.
    fun insiderBuyers(liste: List<SecInsider.Geschaeft>, ab: String, bis: String): Map<String, Pair<Int, String>> =
        liste.filter { it.kauf && it.wert > 0 && it.f.ifBlank { it.d } in ab..bis }.groupBy { tickerOf(it.k) }
            .mapValues { (_, g) -> g.map { it.person.trim().lowercase() }.toSet().size to g.first().e }

    // Distinct members of Congress with a purchase, reported between abMs and bisMs, per symbol.
    fun congressBuyers(handel: List<KongressAuswertung.Handel>, abMs: Long, bisMs: Long): Map<String, Int> =
        handel.filter { it.kauf && it.gemeldet in abMs..bisMs }.groupBy { tickerOf(it.symbol) }.mapValues { (_, g) -> g.map { it.person }.toSet().size }

    // Net buyers per symbol: more additions (increasers and new holders) than exits, and net money inflow.
    fun fundBuyers(d: Gesamt13f.Datei?): Map<String, Gesamt13f.Wert> =
        d?.werte?.values?.filter { !it.sonder && it.netto > 0 && it.fluss > 0 }?.associateBy { tickerOf(it.kuerzel) }.orEmpty()

    // Fulfils a group: count equal to 0 means it is not buying.
    fun fundsOf(w: Gesamt13f.Wert?): Int = w?.takeIf { !it.sonder && it.netto > 0 && it.fluss > 0 }?.netto ?: 0

    // Stocks with at least two groups, three of three first, then by the most buyers.
    fun listOfItems(insider: Map<String, Pair<Int, String>>, kongress: Map<String, Int>, fonds: Map<String, Gesamt13f.Wert>): List<Zeile> {
        val symbole = insider.keys + kongress.keys + fonds.keys
        return symbole.map { s ->
            Zeile(s, insider[s]?.second?.takeIf { it.isNotBlank() } ?: fonds[s]?.name ?: s, insider[s]?.first ?: 0, kongress[s] ?: 0, fonds[s]?.netto ?: 0)
        }.filter { it.gruppen >= 2 }
            .sortedWith(compareByDescending<Zeile> { it.gruppen }.thenByDescending { it.insider + it.kongress }.thenByDescending { it.fonds }.thenBy { it.symbol })
    }

    // Window of the calculation: end is the last day of the insider data (at most today); start 90 days before.
    class Fenster(val ab: String, val bis: String, val abMs: Long, val bisMs: Long)

    fun windowOf(ende: java.time.LocalDate): Fenster {
        val ab = ende.minusDays(TAGE.toLong())
        return Fenster(ab.toString(), ende.toString(), ab.toEpochDay() * TAG_MS, (ende.toEpochDay() + 1) * TAG_MS - 1)
    }

    // The row of a stock if it is on the list; for the security page.
    fun referencesFor(symbol: String, insider: List<SecInsider.Geschaeft>, kongressPersonen: Int, fonds: Gesamt13f.Wert?, f: Fenster): Zeile? {
        val k = tickerOf(symbol)
        val i = insiderBuyers(insider.filter { tickerOf(it.k) == k }, f.ab, f.bis)[k]
        val z = Zeile(k, i?.second ?: fonds?.name ?: k, i?.first ?: 0, kongressPersonen, fundsOf(fonds))
        return z.takeIf { it.gruppen >= 2 }
    }
}
