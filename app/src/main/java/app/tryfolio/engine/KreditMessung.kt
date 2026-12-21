package app.tryfolio.engine

// Credit growth and financial crises [0.78], measured on all countries in HistorieJst: how often did a crisis year follow within JAHRE years
// after a year in which credit to GDP had risen by at least ANSTIEG points within JAHRE years, and how
// often was that the case across all country-years (base rate). Country-years are counted; consecutive years of one
// country overlap and are not independent.
object KreditMessung {

    const val JAHRE = 5
    const val ANSTIEG = 20.0

    // Change of credit to GDP in points against the value JAHRE years before; null with a gap.
    fun creditRise(l: HistorieJst.Land, jahr: Int): Double? {
        val jetzt = l.kredit.getOrNull(jahr - l.von) ?: return null
        val vorher = l.kredit.getOrNull(jahr - JAHRE - l.von) ?: return null
        return jetzt - vorher
    }

    // faelle: country-years with a rise from the threshold, mitKrise: of those with a crisis year in the JAHRE years after.
    // alle and alleMitKrise: the same across all country-years with a value. von and bis: first and last counted year.
    data class Bilanz(val faelle: Int, val mitKrise: Int, val alle: Int, val alleMitKrise: Int, val laender: Int, val von: Int, val bis: Int) {
        val quote: Double get() = if (faelle > 0) mitKrise.toDouble() / faelle else 0.0
        val grund: Double get() = if (alle > 0) alleMitKrise.toDouble() / alle else 0.0
    }

    fun balanceOf(d: HistorieJst.Datei, schwelle: Double = ANSTIEG): Bilanz? {
        var faelle = 0
        var mitKrise = 0
        var alle = 0
        var alleMitKrise = 0
        var von = Int.MAX_VALUE
        var bis = Int.MIN_VALUE
        val laender = HashSet<String>()
        for (l in d.laender.values) {
            val krisen = l.krisen.toHashSet()
            for (i in l.kredit.indices) {
                val jahr = l.von + i
                // The following years must be in the file
                if (jahr + JAHRE > d.ende) continue
                val a = creditRise(l, jahr) ?: continue
                val krise = (1..JAHRE).any { (jahr + it) in krisen }
                alle++
                if (krise) alleMitKrise++
                laender += l.a3
                von = minOf(von, jahr)
                bis = maxOf(bis, jahr)
                if (a >= schwelle) {
                    faelle++
                    if (krise) mitKrise++
                }
            }
        }
        return if (alle == 0) null else Bilanz(faelle, mitKrise, alle, alleMitKrise, laender.size, von, bis)
    }
}
