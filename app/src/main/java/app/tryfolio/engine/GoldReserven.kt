package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Gold reserves of the central banks per country from the monthly reports to the International Monetary Fund (IMF, International
// Reserves and Foreign Currency Liquidity, IRFCL), gold holdings in troy ounces. Shipped as assets/welt/gold.json
// (tools/daten/goldreserven.py). Per country the last month with a value (m), the ounces there (u) and the ounces twelve months before
// (u12, if reported). Only countries that report; each country has its own last month.
object GoldReserven {

    const val DATEI = "welt/gold.json"
    const val IWF_SEITE = "https://data.imf.org/en/datasets/IMF.STA:IRFCL"

    // Troy ounces per tonne
    const val UNZEN_JE_TONNE = 32150.7466

    // Smallest change in tonnes that counts as a purchase or sale (below this the display shows 0,0)
    const val MIN_AENDERUNG = 0.1

    // c: country code (ISO-3), m: last month (JJJJ-MM), u: ounces in month m, u12: ounces twelve months before
    @Serializable
    class Land(val c: String, val en: String, val de: String = "", val m: String, val u: Double, val u12: Double? = null) {
        fun name(deutsch: Boolean) = if (deutsch && de.isNotEmpty()) de else en
        val tonnen: Double get() = u / UNZEN_JE_TONNE
        val tonnenVor: Double? get() = u12?.let { it / UNZEN_JE_TONNE }
    }

    @Serializable
    class Datei(val stand: String, val quelle: String = "", val laender: List<Land> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }

    // Read the file; null if it does not fit (no JSON, nonsensical date, country without code or month, holdings of 0 or
    // below). A file without countries is valid, its section stays invisible.
    fun readFrom(text: String): Datei? = runCatching {
        val d = json.decodeFromString(Datei.serializer(), text)
        if (Alter.dayOf(d.stand) == null) return null
        if (d.laender.any { it.c.isEmpty() || Alter.dayOf(it.m) == null || !(it.u > 0) || (it.u12 != null && !(it.u12 > 0)) }) return null
        d
    }.getOrNull()

    val datei: Datei? by lazy { runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }

    // Is there data to display?
    fun hasEntry(d: Datei?): Boolean = d != null && d.laender.isNotEmpty()

    // A country in the ranking: tonnes and share of the sum of all countries in percent
    class Eintrag(val land: Land, val tonnen: Double, val anteil: Double)

    // Ranking descending by tonnes; summe: tonnes of all countries in the file
    class Rang(val summe: Double, val eintraege: List<Eintrag>) {
        // Share of the first n countries in the sum in percent
        fun topOf(n: Int): Double = eintraege.take(n).sumOf { it.anteil }

        // Tonnes of the first n countries
        fun topTonnes(n: Int): Double = eintraege.take(n).sumOf { it.tonnen }
    }

    fun rankOf(d: Datei): Rang? {
        val summe = d.laender.sumOf { it.tonnen }
        if (summe <= 0) return null
        val liste = d.laender.map { Eintrag(it, it.tonnen, it.tonnen / summe * 100) }.sortedByDescending { it.tonnen }
        return Rang(summe, liste)
    }

    // Change in tonnes compared with twelve months before; countries without both values are missing
    class Aenderung(val land: Land, val tonnen: Double)

    fun changesOf(d: Datei): List<Aenderung> = d.laender.mapNotNull { l ->
        val vor = l.tonnenVor ?: return@mapNotNull null
        Aenderung(l, l.tonnen - vor)
    }

    // Largest buyers and sellers, n each; less than MIN_AENDERUNG does not count
    fun topBuyers(a: List<Aenderung>, n: Int): List<Aenderung> = a.filter { it.tonnen >= MIN_AENDERUNG }.sortedByDescending { it.tonnen }.take(n)
    fun topSellers(a: List<Aenderung>, n: Int): List<Aenderung> = a.filter { it.tonnen <= -MIN_AENDERUNG }.sortedBy { it.tonnen }.take(n)

    // The month in which most countries have their last value (on a tie the more recent one); null without countries
    fun mostCommonMonth(d: Datei): String? =
        d.laender.groupingBy { it.m }.eachCount().entries.maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenBy { it.key })?.key
}
