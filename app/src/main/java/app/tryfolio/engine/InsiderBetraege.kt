package app.tryfolio.engine

import java.time.LocalDate

// Period and sums of the insider transactions (since 5.93): the cards show one year, the amounts are in the
// user's display currency.
object InsiderBetraege {

    // First day of the period (default one year) as ISO date, comparable with the field d of the transactions.
    fun fromDay(heute: LocalDate, tage: Int = 365): String = heute.minusDays(tage.toLong()).toString()

    // Sum of the already converted amounts in exactly one currency; what stays in its own currency
    // without a rate drops out of the sum.
    fun totalOf(betraege: List<Pair<Double, String>>, ziel: String): Double = betraege.filter { it.second == ziel }.sumOf { it.first }

    // Number of amounts that stayed in their own currency without a rate and are therefore missing in summe.
    fun countWithoutRate(betraege: List<Pair<Double, String>>, ziel: String): Int = betraege.count { it.second != ziel }
}
