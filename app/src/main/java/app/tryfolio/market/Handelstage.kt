package app.tryfolio.market

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

// Calendar of a person's reported transactions, per day of the transaction, not of the report.
// Amounts are, as everywhere in copy trading, the middle of the reported range.
object Handelstage {

    data class Tag(val datum: LocalDate, val geschaefte: List<Kongress.Geschaeft>) {
        val kaeufe: Int = geschaefte.count { it.kauf }
        val verkaeufe: Int = geschaefte.count { it.verkauf }
        val kaufSumme: Double = geschaefte.filter { it.kauf }.sumOf { it.mitte }
        val verkaufSumme: Double = geschaefte.filter { it.verkauf }.sumOf { it.mitte }
        val netto: Double get() = kaufSumme - verkaufSumme
        val volumen: Double get() = kaufSumme + verkaufSumme
    }

    data class Monat(val geschaefte: Int, val tage: Int, val kaeufe: Int, val verkaeufe: Int, val kaufSumme: Double, val verkaufSumme: Double)

    // The dates of the reports are at midnight UTC.
    fun dateOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()

    // Within a day buys before sales, the largest first in each case.
    fun daysOf(geschaefte: List<Kongress.Geschaeft>): Map<LocalDate, Tag> =
        geschaefte.filter { it.datum > 0L }.groupBy { dateOf(it.datum) }.mapValues { (d, l) ->
            Tag(d, l.sortedWith(compareBy<Kongress.Geschaeft>({ if (it.kauf) 0 else if (it.verkauf) 1 else 2 }, { -it.mitte })))
        }

    fun monthOf(tage: Map<LocalDate, Tag>, ym: YearMonth): Monat {
        val drin = tage.values.filter { YearMonth.from(it.datum) == ym }
        return Monat(
            geschaefte = drin.sumOf { it.geschaefte.size },
            tage = drin.size,
            kaeufe = drin.sumOf { it.kaeufe },
            verkaeufe = drin.sumOf { it.verkaeufe },
            kaufSumme = drin.sumOf { it.kaufSumme },
            verkaufSumme = drin.sumOf { it.verkaufSumme },
        )
    }

    // From the first to the last month with transactions, without transactions only today.
    fun spreadOf(tage: Map<LocalDate, Tag>, heute: YearMonth): ClosedRange<YearMonth> {
        val erster = tage.keys.minOrNull()?.let { YearMonth.from(it) } ?: return heute..heute
        val letzter = tage.keys.maxOrNull()?.let { YearMonth.from(it) } ?: heute
        return erster..letzter
    }
}
