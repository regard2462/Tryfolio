package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import java.time.Instant
import java.time.ZoneId
import kotlin.math.pow

// Compact dividend data for financials (stocks) and metrics (ETFs) (5.97)
object DividendenUeberblick {
    data class Werte(
        val rendite: Double?,            // Dividend yield in %
        val jeAktieEuro: Double?,        // Sum of the ex-dates of the last 12 months per share in EUR
        val wachstum: Double?,           // Growth per year in % (from Analysis.dividends(...).growth)
        val quote: Double?,              // Payout ratio in %
        val naechsterExTag: Long?,       // ms
        val naechsteZahlung: Long?,      // ms
        val jahre: List<Pair<Int, Double>>, // full calendar years (without the current one), at most the last 8, ascending, EUR per share
        val jahreErhoeht: Int = 0,       // full years in a row in which the annual sum has risen (0.76)
        val wachstum5: Double? = null,   // Growth per year over exactly five full years in % (0.76)
        val kauftag: Long? = null,       // last trading day before the next ex-date in ms (0.76)
        val letzterExTag: Long? = null,  // most recent ex-date of the history in ms if no future one is known (round 8b)
        val laufend: Pair<Int, Double>? = null, // Sum of the current year to date (year, EUR per share), null without a payment this year (round 26)
    )

    // Full years in a row with a higher annual sum than the year before, backwards from the most recent full year. Gaps
    // in the calendar or equal sums end the streak. full: full years ascending.
    fun consecutiveYears(full: List<Pair<Int, Double>>): Int {
        var n = 0
        for (i in full.indices.reversed()) {
            if (i == 0) break
            val (jahr, summe) = full[i]
            val (vorJahr, vorSumme) = full[i - 1]
            if (jahr == vorJahr + 1 && vorSumme > 0 && summe > vorSumme * 1.001) n++ else break
        }
        return n
    }

    // [0.90] Special dividends: a payment more than twice as high as the middle value (median) of the other payments of the two years before
    // and after, with at least three such neighbors. It does not count as an increase or cut of the regular dividend (Costco: 15 $ next to 1 $).
    // With a single payment per year (annual dividend) only a payment that jumps above twice the median of the neighboring years stands out.
    fun withoutSpecials(events: List<MarketApi.DividendEvent>): List<MarketApi.DividendEvent> {
        if (events.size < 4) return events
        val zwei = 2 * 365L * 86_400_000L
        return events.filter { e ->
            val nachbarn = events.filter { it !== e && kotlin.math.abs(it.exDate - e.exDate) <= zwei && it.amount > 0 }.map { it.amount }.sorted()
            if (nachbarn.size < 3) return@filter true
            val med = if (nachbarn.size % 2 == 1) nachbarn[nachbarn.size / 2] else (nachbarn[nachbarn.size / 2 - 1] + nachbarn[nachbarn.size / 2]) / 2
            !(med > 0 && e.amount > 2.0 * med)
        }
    }

    // Years without a payment between the first and last year of the series are listed with 0 (suspensions like 2020 and 2021 stay
    // visible on the time axis). Ascending full years in, ascending full years out.
    fun withZeroYears(jahre: List<Pair<Int, Double>>): List<Pair<Int, Double>> {
        if (jahre.size < 2) return jahre
        val je = jahre.associate { it.first to it.second }
        return (jahre.first().first..jahre.last().first).map { it to (je[it] ?: 0.0) }
    }

    // Year of a one-off spike (special dividend): a year far above the middle of the others (median times 2.5), but not if the
    // series rises steadily and strongly (the last three steps each by at least 25 %, e.g. 0,10, 0,20, 0,40, 0,80, 1,60). At least four years.
    fun peakYear(jahre: List<Pair<Int, Double>>): Int? {
        if (jahre.size < 4) return null
        val spitze = jahre.maxByOrNull { it.second } ?: return null
        val rest = jahre.filter { it !== spitze }.map { it.second }.sorted()
        val median = rest[rest.size / 2]
        if (!(median > 0.0) || spitze.second <= 2.5 * median) return null
        val letzte = jahre.takeLast(4).map { it.second }
        val stetig = spitze === jahre.last() && letzte.zipWithNext().all { (a, b) -> a > 0.0 && b >= a * 1.25 }
        return if (stetig) null else spitze.first
    }

    // Increase of an announced dividend against the last one before it in percent; null for an equal or smaller
    // payment (threshold 0.5 %) or without an earlier ex-date in the history.
    fun dividendIncrease(betrag: Double, exMs: Long, historie: List<MarketApi.DividendEvent>): Double? {
        val davor = historie.filter { it.exDate < exMs - 5 * 86_400_000L && it.amount > 0 }.maxByOrNull { it.exDate } ?: return null
        if (betrag <= davor.amount * 1.005) return null
        return (betrag / davor.amount - 1.0) * 100.0
    }

    // Growth per year of the last five intervals (six full years in a row); otherwise null
    fun fiveYearGrowth(full: List<Pair<Int, Double>>): Double? {
        val w = full.takeLast(6)
        if (w.size < 6 || w.last().first - w.first().first != 5 || w.first().second <= 0 || w.last().second <= 0) return null
        return ((w.last().second / w.first().second).pow(1.0 / 5.0) - 1.0) * 100.0
    }

    fun valuesOf(
        events: List<MarketApi.DividendEvent>, renditeProfil: Double, quoteProfil: Double, exTag: Long, zahltag: Long,
        kursEuro: Double, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(),
        jeAktieProfilEuro: Double = 0.0, land: String = "US",
    ): Werte? {
        val d = Analysis.dividends(events, now, zone)
        // Without payments in the history, the annual dividend per the profile (converted to EUR)
        val jeAktieEuro = d.trailing.takeIf { it > 0 } ?: jeAktieProfilEuro.takeIf { it > 0 }
        // If the amount comes from the history, the yield belongs to this amount (not to the source's trailing yield, which means a
        // different period, round 8b, 977)
        val rendite = when {
            d.trailing > 0 && kursEuro > 0 -> d.trailing / kursEuro * 100.0
            renditeProfil > 0 -> renditeProfil
            jeAktieEuro != null && kursEuro > 0 -> jeAktieEuro / kursEuro * 100.0
            else -> null
        }
        // Without a payment and without a yield in the profile there is no section
        if (jeAktieEuro == null && rendite == null) return null
        val laufendesJahr = Instant.ofEpochMilli(now).atZone(zone).year
        // [0.90] Increases and growth count without special dividends; the bars and the sum of the twelve months show all payments
        val volle = Analysis.dividends(withoutSpecials(events), now, zone).byYear.filter { it.first < laufendesJahr }
        val naechster = exTag.takeIf { it > now - 86_400_000L }
        return Werte(
            rendite = rendite,
            jeAktieEuro = jeAktieEuro,
            wachstum = d.growth,
            quote = quoteProfil.takeIf { it > 0 },
            naechsterExTag = exTag.takeIf { it > now - 86_400_000L },
            naechsteZahlung = zahltag.takeIf { it > now - 86_400_000L },
            jahre = d.byYear.filter { it.first < laufendesJahr && it.second > 0 }.takeLast(8),
            jahreErhoeht = consecutiveYears(volle),
            wachstum5 = fiveYearGrowth(volle),
            kauftag = naechster?.let { Alarmarten.lastBuyDay(it / 86_400_000L, land) * 86_400_000L + 43_200_000L },
            letzterExTag = events.filter { it.amount > 0 && it.exDate <= now }.maxOfOrNull { it.exDate },
            laufend = d.byYear.firstOrNull { it.first == laufendesJahr && it.second > 0 },
        )
    }

    // Annual gross income of a holding in EUR, before tax
    fun annualIncome(jeAktieEuro: Double, stueck: Double): Double = jeAktieEuro * stueck
}
