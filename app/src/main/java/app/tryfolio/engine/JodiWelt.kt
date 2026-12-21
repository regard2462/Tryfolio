package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Crude oil and natural gas per country and month: production and stocks at month end from the JODI World Database (Joint Organisations
// Data Initiative). The device loads them from the source and saves them as a file of this interface (market/JodiAbruf.kt).
// Oil: production in thousand barrels per day, stocks in thousand barrels; natural gas: production and stocks in billion cubic metres per
// month or at month end.
object JodiWelt {

    const val OEL_SEITE = "https://www.jodidata.org/oil/"
    const val GAS_SEITE = "https://www.jodidata.org/gas/"

    // f: production, l: stocks at month end; gaps as null; one number per month from ab to bis ist
    @Serializable
    class Land(val c: String, val en: String, val de: String = "", val f: List<Double?> = emptyList(), val l: List<Double?> = emptyList()) {
        fun name(deutsch: Boolean) = if (deutsch && de.isNotEmpty()) de else en
    }

    @Serializable
    class Block(val laender: List<Land> = emptyList())

    @Serializable
    class Datei(val stand: String, val quelle: String = "", val ab: String, val ist: String, val oel: Block? = null, val gas: Block? = null) {
        val abMonat: Int get() = OelWelt.monthOf(ab) ?: 0
        val istMonat: Int get() = OelWelt.monthOf(ist) ?: 0
        val monate: Int get() = istMonat - abMonat + 1
    }

    private val json = Json { ignoreUnknownKeys = true }

    // Read the file; null if it does not fit (months missing, series of a different length than the months)
    fun readFrom(text: String): Datei? = runCatching {
        val d = json.decodeFromString(Datei.serializer(), text)
        if (Alter.dayOf(d.stand) == null) return null
        val ab = OelWelt.monthOf(d.ab) ?: return null
        val ist = OelWelt.monthOf(d.ist) ?: return null
        val n = ist - ab + 1
        if (n < 1) return null
        listOfNotNull(d.oel, d.gas).forEach { b ->
            if (b.laender.any { it.c.isEmpty() || it.f.size != n || (it.l.isNotEmpty() && it.l.size != n) }) return null
        }
        d
    }.getOrNull()

    fun writeOut(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    fun hasEntry(b: Block?, lager: Boolean): Boolean = b != null && b.laender.any { l -> (if (lager) l.l else l.f).any { it != null } }

    class Eintrag(val land: Land, val wert: Double, val vorjahr: Double?, val anteil: Double) {
        val aenderung: Double? get() = vorjahr?.takeIf { it > 0 }?.let { (wert / it - 1) * 100 }
    }

    // Ranking in the most recent month in which at least "mindestens" countries have a value (or all, if there are fewer).
    // monat: month as a number (year * 12 + month - 1); summe: sum of all countries in this month.
    class Rang(val monat: Int, val summe: Double, val eintraege: List<Eintrag>) {
        fun topOf(n: Int): Double = eintraege.take(n).sumOf { it.anteil }

        // Countries after the first n: header count (all entries) = n + remainingEntries(n).size, the row "Weitere" (more) names only these
        fun remainingEntries(n: Int): List<Eintrag> = eintraege.drop(n)
    }

    fun rankOf(d: Datei, b: Block, lager: Boolean, mindestens: Int = 15): Rang? {
        fun seriesOf(l: Land) = if (lager) l.l else l.f
        val i = (d.monate - 1 downTo 0).firstOrNull { k -> b.laender.count { seriesOf(it).getOrNull(k) != null } >= minOf(mindestens, b.laender.size).coerceAtLeast(1) } ?: return null
        val summe = b.laender.sumOf { seriesOf(it).getOrNull(i) ?: 0.0 }
        if (summe <= 0) return null
        val liste = b.laender.mapNotNull { l ->
            val w = seriesOf(l).getOrNull(i)?.takeIf { it > 0 } ?: return@mapNotNull null
            Eintrag(l, w, seriesOf(l).getOrNull(i - 12), w / summe * 100)
        }.sortedByDescending { it.wert }
        return Rang(d.abMonat + i, summe, liste)
    }

    // Sum of the countries against the value twelve months before: only countries that report in both months, so that a newly
    // reporting country does not distort the change. Result: (sum now, sum a year ago, change in percent).
    class Summe(val jetzt: Double, val vorjahr: Double, val laender: Int) {
        val aenderung: Double get() = (jetzt / vorjahr - 1) * 100
    }

    fun sumVersusPreviousYear(d: Datei, b: Block, lager: Boolean, monat: Int): Summe? {
        val i = monat - d.abMonat
        if (i < 12) return null
        var jetzt = 0.0
        var davor = 0.0
        var n = 0
        b.laender.forEach { l ->
            val r = if (lager) l.l else l.f
            val a = r.getOrNull(i) ?: return@forEach
            val v = r.getOrNull(i - 12) ?: return@forEach
            jetzt += a; davor += v; n++
        }
        return if (n > 0 && davor > 0) Summe(jetzt, davor, n) else null
    }
}
