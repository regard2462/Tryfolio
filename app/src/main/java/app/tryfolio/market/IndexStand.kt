package app.tryfolio.market

import java.time.DayOfWeek
import java.time.LocalDate

// [Globus Boersen 0.73] State of the leading index per country with origin, date of the price and time of the fetch.
// One value per country and source; only values not older than four trading days are colored.
object IndexStand {
    // quelle: "yahoo", "yahoo-etf", "direkt:<id>" or "selbst:<id>"
    data class Wert(
        val land: String, val quelle: String, val prozent: Double, val wert: Double?, val kursDatum: LocalDate, val abruf: Long,
    ) {
        val rang: Int get() = when {
            quelle == "yahoo" -> 0
            quelle.startsWith("direkt:") -> 1
            quelle.startsWith("selbst:") -> 2
            else -> 3 // Country ETF: a real index takes precedence
        }
    }

    const val MAX_HANDELSTAGE = 4

    // Weekdays (Monday to Friday) after the price date up to and including today; holidays count
    fun tradingDaysSince(kurs: LocalDate, heute: LocalDate): Int {
        var n = 0
        var d = kurs.plusDays(1)
        while (!d.isAfter(heute)) {
            if (d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY) n++
            d = d.plusDays(1)
        }
        return n
    }

    fun freshOne(w: Wert, heute: LocalDate): Boolean = tradingDaysSince(w.kursDatum, heute) <= MAX_HANDELSTAGE

    // The valid one of a country's values: the fresh one with the best origin (Yahoo before direct fetch before self fetch before country ETF),
    // for equal origin the newer one; if none is fresh, the newest (it is shown in gray).
    fun bestOnes(kandidaten: Collection<Wert>, heute: LocalDate): Wert? {
        val frische = kandidaten.filter { freshOne(it, heute) }
        if (frische.isNotEmpty()) return frische.sortedWith(compareBy<Wert>({ it.rang }, { sourceRank(it) }, { -it.kursDatum.toEpochDay() }, { -it.abruf })).first()
        return kandidaten.sortedWith(compareBy<Wert>({ -it.kursDatum.toEpochDay() }, { it.rang })).firstOrNull()
    }

    // With several direct sources for a country, the one entered earlier in BoersenDirekt.QUELLEN wins
    private fun sourceRank(w: Wert): Int =
        if (w.quelle.startsWith("direkt:")) BoersenDirekt.QUELLEN.indexOfFirst { "direkt:" + it.id == w.quelle } else 0

    fun mergeEntries(alle: Map<String, Map<String, Wert>>, heute: LocalDate): Map<String, Wert> {
        val aus = LinkedHashMap<String, Wert>()
        for ((land, werte) in alle) bestOnes(werte.values, heute)?.let { aus[land] = it }
        return aus
    }

    // Only the fresh ones, as daily change per country (coloring of the layer and widget)
    fun freshPercentChanges(staende: Map<String, Wert>, heute: LocalDate): Map<String, Double> =
        staende.filterValues { freshOne(it, heute) }.mapValues { it.value.prozent }

    // Cache: per line land;quelle;abruf;kursDatum;prozent;wert
    fun writeOut(alle: Map<String, Map<String, Wert>>): String =
        alle.values.flatMap { it.values }.joinToString("\n") { w ->
            listOf(w.land, w.quelle, w.abruf, w.kursDatum, w.prozent, w.wert ?: "").joinToString(";")
        }

    fun readFrom(text: String): Map<String, Map<String, Wert>> {
        val aus = LinkedHashMap<String, MutableMap<String, Wert>>()
        for (z in text.lines()) {
            val f = z.split(';')
            if (f.size < 6) continue
            val abruf = f[2].toLongOrNull() ?: continue
            val datum = runCatching { LocalDate.parse(f[3]) }.getOrNull() ?: continue
            val p = f[4].toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            // Value of a self-fetch source that no longer exists
            if (f[1].startsWith("selbst:") && IndexSelbst.QUELLEN.none { "selbst:" + it.id == f[1] }) continue
            aus.getOrPut(f[0]) { LinkedHashMap() }[f[1]] = Wert(f[0], f[1], p, f[5].toDoubleOrNull(), datum, abruf)
        }
        return aus
    }

    // Countries without a stock exchange (research of 09.11.2026); all others without a price: no freely fetchable index
    val OHNE_BOERSE: Set<String> = setOf(
        "AD", "LI", "MC", "SM", "VA", "KP", "CU", "TL", "TV", "NR", "KI", "PW", "MH", "FM", "ST", "KM", "DJ", "ER", "SO", "SS",
        "BI", "LR", "SL", "GM", "GN", "MR", "LS", "TM", "YE", "GY", "HT", "BZ", "AF", "BN", "MG", "CD", "WS", "TO",
    )
}
