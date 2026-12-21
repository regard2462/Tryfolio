package app.tryfolio.market

import java.time.LocalDate

// Layoffs and closures of a company under the WARN Act (notices to the labor departments of the US states),
// computation part: twelve months with number of notices and jobs, history per quarter, list with a link to the state's page.
// The notices come from behoerden/entlassungen.json (WARN Feed, CC BY 4.0, all states with a free list, including Texas).
object FirmaEntlassungen {

    class Quartal(val jahr: Int, val q: Int, val meldungen: Int, val stellen: Int)

    class Auswertung(
        // Notices of the last twelve months, newest first
        val liste: List<Behoerden.Entlassung>,
        val stellen: Int,
        val schliessungen: Int,
        // The last eight quarters up to the current one, oldest first
        val quartale: List<Quartal>,
    ) {
        val meldungen: Int get() = liste.size
    }

    const val QUARTALE = 8

    private fun quarterOf(d: LocalDate) = (d.monthValue - 1) / 3 + 1

    // Notices of the company, without duplicates (date, state, number), only up to today. Without a notice in the last twelve months null:
    // then the section is omitted.
    fun evaluate(alle: List<Behoerden.Entlassung>, heute: LocalDate): Auswertung? {
        val eindeutig = alle.distinctBy { it.d + "|" + it.s + "|" + it.n }.filter { it.d.isNotBlank() && it.d <= heute.toString() }
        val ab = heute.minusYears(1).toString()
        val liste = eindeutig.filter { it.d >= ab }.sortedByDescending { it.d }
        if (liste.isEmpty()) return null
        var j = heute.year
        var q = quarterOf(heute)
        val folge = ArrayList<Pair<Int, Int>>()
        repeat(QUARTALE) {
            folge.add(j to q)
            if (--q == 0) { q = 4; j-- }
        }
        val je = eindeutig.groupBy { e -> runCatching { LocalDate.parse(e.d.take(10)) }.getOrNull()?.let { it.year to quarterOf(it) } }
        val quartale = folge.reversed().map { (jahr, qq) ->
            val l = je[jahr to qq].orEmpty()
            Quartal(jahr, qq, l.size, l.sumOf { it.n })
        }
        return Auswertung(liste, liste.sumOf { it.n }, liste.count { it.t == "S" }, quartale)
    }
}
