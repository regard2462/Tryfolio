package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.QuartalsXbrl
import java.time.LocalDate

// Revenue of the last quarter against the same quarter of the previous year in percent (08.12.2026). Yahoo only gives the last four quarters,
// the prior-year quarter is then missing. Then the latest quarterly report (10-Q) of the SEC helps: it contains the revenue of the quarter and
// that of the prior-year quarter (QuartalsXbrl). It only applies if it matches the last quarter of the list (same end or same revenue),
// otherwise a number from a different quarter would remain. Pure calculation.
object UmsatzVorjahr {

    private const val TAG_MS = 86_400_000L

    // Quarter end of the report and of the list at most this many days apart (fiscal years end on weekdays, 52 and 53 weeks)
    private const val ENDE_TAGE = 10

    // Revenue of the report deviates at most this much from the revenue of the quarter of the list (different rounding, different counting)
    private const val UMSATZ_ABWEICHUNG = 0.03

    // jahre: annual revenues (Yahoo), needed for the fourth quarter: annual revenue minus revenue of the first nine months from the 10-Q of the third quarter.
    fun percentOf(quartale: List<MarketApi.FinPeriod>, sec: QuartalsXbrl.Auswertung?, jahre: List<MarketApi.FinPeriod> = emptyList()): Double? {
        if (quartale.isEmpty()) return null
        val letzte = quartale.last()
        if (quartale.size >= 2) {
            FinanzAnalyse084.yoyPercent(letzte.revenue, FinanzAnalyse084.previousYearPeriod(quartale, true)?.revenue)?.let { return it }
        }
        val s = sec ?: return null
        val jetzt = s.umsatz?.takeIf { it > 0.0 } ?: return null
        val vorher = s.umsatzVorjahr?.takeIf { it > 0.0 } ?: return null
        if (fitsTo(letzte, s, jetzt)) return FinanzAnalyse084.yoyPercent(jetzt, vorher)
        return fourthQuarter(letzte, s, jahre)
    }

    // The last quarter is the fourth of the fiscal year (only in the 10-K, not in a 10-Q): annual revenue minus the first nine months,
    // for this and the previous year. It only applies if the calculation matches the quarter of the list (at most 3 % deviation in revenue).
    internal fun fourthQuarter(letzte: MarketApi.FinPeriod, s: QuartalsXbrl.Auswertung, jahre: List<MarketApi.FinPeriod>): Double? {
        if (s.periode != "Q3") return null
        val ytd = s.umsatzYtd?.takeIf { it > 0.0 } ?: return null
        val ytdAlt = s.umsatzYtdVorjahr?.takeIf { it > 0.0 } ?: return null
        val jahr = s.jahr.takeIf { it > 0 } ?: runCatching { LocalDate.parse(s.stichtag).year }.getOrNull() ?: return null
        fun annualRevenue(j: Int) = jahre.firstOrNull { it.label.trim().take(4) == j.toString() }?.revenue?.takeIf { it > 0.0 }
        val neu = (annualRevenue(jahr) ?: return null) - ytd
        val alt = (annualRevenue(jahr - 1) ?: return null) - ytdAlt
        if (!(neu > 0.0 && alt > 0.0)) return null
        if (!(letzte.revenue > 0.0) || Math.abs(letzte.revenue / neu - 1.0) > UMSATZ_ABWEICHUNG) return null
        // The quarter of the list must follow the quarter of the report (by date or by label)
        val ende = runCatching { LocalDate.parse(s.stichtag).toEpochDay() }.getOrNull() ?: return null
        if (letzte.endDate > 0L) {
            val abstand = letzte.endDate / TAG_MS - ende
            if (abstand !in 60..120) return null
        } else if (letzte.label.trim() != calendarQuarter(ende + QUARTAL_TAGE)) return null
        return FinanzAnalyse084.yoyPercent(neu, alt)
    }

    // Yahoo labels quarters without a date by the calendar quarter of their end („3Q2026“ for a quarter to September 2026)
    internal fun calendarQuarter(tag: Long): String {
        val d = LocalDate.ofEpochDay(tag)
        return "${(d.monthValue - 1) / 3 + 1}Q${d.year}"
    }

    // One quarter later, as the distance of the quarter ends (about 13 weeks)
    private const val QUARTAL_TAGE = 90L

    internal fun fitsTo(letzte: MarketApi.FinPeriod, s: QuartalsXbrl.Auswertung, umsatzBericht: Double): Boolean {
        val ende = runCatching { LocalDate.parse(s.stichtag).toEpochDay() }.getOrNull() ?: return false
        if (letzte.endDate > 0L) return Math.abs(letzte.endDate / TAG_MS - ende) <= ENDE_TAGE
        // Without a date (Yahoo quarters only have the label): same calendar quarter and same revenue
        return letzte.label.trim() == calendarQuarter(ende) && letzte.revenue > 0.0 && Math.abs(letzte.revenue / umsatzBericht - 1.0) <= UMSATZ_ABWEICHUNG
    }
}
