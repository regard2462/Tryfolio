package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Oil and natural gas per country (production, consumption) from the annual values of the U.S. Energy Information Administration
// (International Energy Data, public domain) and gas flaring per country as an estimate of the Earth Observation Group (Colorado
// School of Mines, VIIRS Nightfire, CC BY-NC 4.0). Shipped as assets/welt/energie.json (tools/daten/energie_welt.py).
// Oil in thousand barrels per day, natural gas and flaring in billion cubic meters per year. Years from "ab", one series per country.
object EnergieWelt {

    const val DATEI = "welt/energie.json"
    const val EIA_SEITE = "https://www.eia.gov/international/data/"
    const val EOG_SEITE = "https://eogdata.mines.edu/products/vnf/global_gas_flare.html"
    const val EIA_BEDINGUNGEN = "https://www.eia.gov/about/copyrights_reuse.php"
    const val EOG_BEDINGUNGEN = "https://creativecommons.org/licenses/by-nc/4.0/"

    // c: country code (ISO-3), f: production (flare volume in the block fackel), v: consumption; gaps as null
    @Serializable
    class Land(val c: String, val en: String, val de: String = "", val f: List<Double?> = emptyList(), val v: List<Double?> = emptyList()) {
        fun name(deutsch: Boolean) = if (deutsch && de.isNotEmpty()) de else en
    }

    @Serializable
    class Block(val ab: Int, val laender: List<Land> = emptyList()) {
        val jahre: Int get() = laender.maxOfOrNull { it.f.size } ?: 0
        val bis: Int get() = ab + jahre - 1
    }

    @Serializable
    class Datei(val stand: String, val quelle: String = "", val oel: Block? = null, val gas: Block? = null, val fackel: Block? = null)

    private val json = Json { ignoreUnknownKeys = true }

    // Read the file; null if it does not fit (no JSON, nonsensical year, series of a block of different length, consumption
    // and production of different length). A file without countries is valid, its section stays invisible.
    fun readFrom(text: String): Datei? = runCatching {
        val d = json.decodeFromString(Datei.serializer(), text)
        if (Alter.dayOf(d.stand) == null) return null
        listOfNotNull(d.oel, d.gas, d.fackel).forEach { b ->
            if (b.ab !in 1900..2100) return null
            val n = b.jahre
            if (b.laender.any { it.f.size != n || (it.v.isNotEmpty() && it.v.size != n) || it.c.isEmpty() }) return null
        }
        d
    }.getOrNull()

    val datei: Datei? by lazy { runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }

    // A country in a ranking: value in the year, value in the year before and share of the sum of all countries in percent
    class Eintrag(val land: Land, val wert: Double, val vorjahr: Double?, val anteil: Double) {
        val aenderung: Double? get() = vorjahr?.takeIf { it > 0 }?.let { (wert / it - 1) * 100 }
    }

    // Ranking: descending by value in the last year in which at least "mindestens" countries have a value (so a
    // year with few reports does not shift the ranking). summe: sum of all countries in this year; jahr: the year.
    class Rang(val jahr: Int, val summe: Double, val eintraege: List<Eintrag>) {
        // Share of the first n countries in the sum in percent
        fun topOf(n: Int): Double = eintraege.take(n).sumOf { it.anteil }
    }

    fun rankOf(b: Block, verbrauch: Boolean = false, mindestens: Int = 10): Rang? {
        fun seriesOf(l: Land) = if (verbrauch) l.v else l.f
        val n = b.jahre
        // A year only counts when almost all countries have reported (the EIA first delivers the previous year's consumption only for
        // the OECD; without China and India the share of the USA would be 45 % instead of 20 %)
        val zahl = (0 until n).map { k -> b.laender.count { seriesOf(it).getOrNull(k) != null } }
        val schwelle = maxOf(minOf(mindestens, b.laender.size).coerceAtLeast(1), ((zahl.maxOrNull() ?: 0) * 0.8).toInt())
        val i = (n - 1 downTo 0).firstOrNull { k -> zahl[k] >= schwelle } ?: return null
        val summe = b.laender.sumOf { seriesOf(it).getOrNull(i) ?: 0.0 }
        if (summe <= 0) return null
        val liste = b.laender.mapNotNull { l ->
            val w = seriesOf(l).getOrNull(i)?.takeIf { it > 0 } ?: return@mapNotNull null
            Eintrag(l, w, seriesOf(l).getOrNull(i - 1), w / summe * 100)
        }.sortedByDescending { it.wert }
        return Rang(b.ab + i, summe, liste)
    }

    // Net per country in the year of the ranking: production minus consumption; positive: exporting country, negative: importing country. Countries without
    // both values are missing.
    class Netto(val land: Land, val saldo: Double)

    fun netPositions(b: Block, jahr: Int): List<Netto> {
        val i = jahr - b.ab
        return b.laender.mapNotNull { l ->
            val f = l.f.getOrNull(i) ?: return@mapNotNull null
            val v = l.v.getOrNull(i) ?: return@mapNotNull null
            Netto(l, f - v)
        }.sortedByDescending { it.saldo }
    }

    // Largest exporting and importing countries, n each
    fun netExporters(netto: List<Netto>, n: Int): List<Netto> = netto.filter { it.saldo > 0 }.take(n)
    fun netImporters(netto: List<Netto>, n: Int): List<Netto> = netto.filter { it.saldo < 0 }.sortedBy { it.saldo }.take(n)

    // Is there data to show in the block?
    fun hasEntry(b: Block?, verbrauch: Boolean = false): Boolean = b != null && b.laender.any { l -> (if (verbrauch) l.v else l.f).any { it != null } }
}
