package app.tryfolio.engine

// Interest in a company from the daily views of its Wikipedia article, as a freely usable
// replacement for Google Trends. Average of the last seven days against the four weeks before.
object Interesse {

    data class Wert(val proTag: Double, val veraenderung: Double)

    // aufrufe oldest first. null with fewer than 35 days or without views in the comparison period.
    fun calculate(aufrufe: List<Int>): Wert? {
        if (aufrufe.size < 35) return null
        val zuletzt = aufrufe.takeLast(7).average()
        val davor = aufrufe.dropLast(7).takeLast(28).average()
        if (davor <= 0) return null
        return Wert(zuletzt, (zuletzt / davor - 1) * 100)
    }
}
