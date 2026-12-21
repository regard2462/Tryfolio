package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Oil worldwide (0.78): production per country and region, crude oil of OPEC+, consumption and OECD inventories per month from the
// Short-Term Energy Outlook of the U.S. Energy Information Administration (public domain). Shipped as
// assets/welt/oel.json (tools/daten/oel_welt.py). Quantities in million barrels per day, inventories in million barrels. The
// latest months of the country values are EIA estimates. Months as the number jahr * 12 + monat - 1.
object OelWelt {

    const val DATEI = "welt/oel.json"
    const val SEITE = "https://www.eia.gov/outlooks/steo/"

    @Serializable
    class Land(val a2: String, val de: String, val en: String, val w: List<Double?>, val opec: Boolean = false, val opecplus: Boolean = false)

    // id: NORDAMERIKA, SUEDAMERIKA, EUROPA, EURASIEN, NAHOST, AFRIKA, ASIEN; w: sum of the region
    @Serializable
    class Gruppe(val id: String, val w: List<Double?>, val laender: List<Land> = emptyList())

    @Serializable
    class Foerderung(val welt: List<Double?>, val opec: List<Double?> = emptyList(), val opecplus: List<Double?> = emptyList(), val gruppen: List<Gruppe>)

    // kapazitaet and frei: OPEC production capacity and spare capacity; ausfallOpec and ausfallAndere: unplanned outages
    @Serializable
    class Rohoel(
        val welt: List<Double?>, val opecplus: List<Double?>, val laender: List<Land>, val kapazitaet: List<Double?> = emptyList(),
        val frei: List<Double?> = emptyList(), val ausfallOpec: List<Double?> = emptyList(), val ausfallAndere: List<Double?> = emptyList(),
    )

    @Serializable
    class Verbrauch(val welt: List<Double?>, val gruppen: List<Gruppe>)

    // Commercial inventories at month end in million barrels; abbauWelt: world inventory draw in million barrels per day
    // (negative: build)
    @Serializable
    class Lager(val oecd: List<Double?>, val usa: List<Double?> = emptyList(), val oecdOhneUsa: List<Double?> = emptyList(), val abbauWelt: List<Double?> = emptyList())

    // EIA forecast for the months after ist
    @Serializable
    class Prognose(val foerderung: List<Double?> = emptyList(), val verbrauch: List<Double?> = emptyList())

    // OPEC+ quotas in thousand barrels per day per country (ISO code), valid in month monat (YYYY-MM)
    @Serializable
    class Quoten(val monat: String, val laender: Map<String, Double>)

    @Serializable
    class Datei(
        val stand: String, val quelle: String = "", val ab: String, val ist: String, val foerderung: Foerderung, val rohoel: Rohoel,
        val verbrauch: Verbrauch, val lager: Lager, val prognose: Prognose? = null, val quoten: Quoten? = null,
    ) {
        // First month of the series and last month with actual or estimate
        val abMonat: Int get() = monthOf(ab) ?: 0
        val istMonat: Int get() = monthOf(ist) ?: 0
        val monate: Int get() = foerderung.welt.size
    }

    private val json = Json { ignoreUnknownKeys = true }

    fun monthOf(text: String): Int? {
        val t = text.trim()
        if (t.length < 7 || t[4] != '-') return null
        val j = t.substring(0, 4).toIntOrNull() ?: return null
        val m = t.substring(5, 7).toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        return j * 12 + m - 1
    }

    // First day of the month in milliseconds (UTC)
    fun ms(m: Int): Long = java.time.LocalDate.of(m.floorDiv(12), m.mod(12) + 1, 1).toEpochDay() * 86_400_000L

    // Read the file; null if it does not fit (months missing, series of different length, no region).
    fun readFrom(text: String): Datei? = runCatching {
        val d = json.decodeFromString(Datei.serializer(), text)
        val n = d.foerderung.welt.size
        val ab = monthOf(d.ab) ?: return null
        val ist = monthOf(d.ist) ?: return null
        if (n < 13 || ist - ab + 1 != n || d.foerderung.gruppen.isEmpty()) return null
        val alle = d.foerderung.gruppen.flatMap { g -> listOf(g.w) + g.laender.map { it.w } } + d.verbrauch.gruppen.flatMap { g -> listOf(g.w) + g.laender.map { it.w } } +
            d.rohoel.laender.map { it.w } + listOf(d.rohoel.opecplus, d.verbrauch.welt, d.lager.oecd)
        if (alle.any { it.size != n }) return null
        d
    }.getOrNull()

    val datei: Datei? by lazy { runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }

    // Last value of a series, the value twelve months before and the change in percent; platz: position of the value.
    class Wert(val jetzt: Double, val vorjahr: Double?, val platz: Int) {
        val aenderung: Double? get() = vorjahr?.takeIf { it > 0 }?.let { (jetzt / it - 1) * 100 }
    }

    fun valueFor(reihe: List<Double?>): Wert? {
        val i = reihe.indexOfLast { it != null }
        if (i < 0) return null
        return Wert(reihe[i] ?: return null, reihe.getOrNull(i - 12), i)
    }

    // Share of a value in a sum in percent; null without a sum
    fun shareOf(teil: Double, summe: Double?): Double? = summe?.takeIf { it > 0 }?.let { teil / it * 100 }

    // Remainder of a region: sum minus listed countries, never negative; null if a value is missing
    fun rest(g: Gruppe, platz: Int): Double? {
        val summe = g.w.getOrNull(platz) ?: return null
        val laender = g.laender.sumOf { it.w.getOrNull(platz) ?: return null }
        return (summe - laender).coerceAtLeast(0.0)
    }

    // Series without gaps for a small history line
    fun historyOf(reihe: List<Double?>): List<Double> = reihe.filterNotNull()

    // Mean of the full calendar years of a monthly series: (year, mean)
    fun annualMeans(reihe: List<Double?>, abMonat: Int): List<Pair<Int, Double>> =
        reihe.withIndex().groupBy { (abMonat + it.index).floorDiv(12) }.mapNotNull { (jahr, l) ->
            val w = l.mapNotNull { it.value }
            if (w.size == 12) jahr to w.average() else null
        }.sortedBy { it.first }

    // Production of a country against its quota: deviation in thousand barrels per day (positive: above the quota).
    // foerderung in million barrels per day, vorgabe in thousand barrels per day.
    fun versusQuota(foerderung: Double, vorgabe: Double): Double = foerderung * 1000 - vorgabe

    // OPEC+ crude oil per country in the month of the quotas against the quota: (country, production, quota, deviation); empty without
    // quotas or if their month is not in the series.
    class Erfuellung(val land: Land, val foerderung: Double, val vorgabe: Double, val abweichung: Double)

    fun quotaCompliance(d: Datei): List<Erfuellung> {
        val q = d.quoten ?: return emptyList()
        val platz = (monthOf(q.monat) ?: return emptyList()) - d.abMonat
        // Quotas for a month by the data: the last month with a value applies
        val p = if (platz >= d.monate) d.monate - 1 else platz
        if (p < 0) return emptyList()
        return d.rohoel.laender.mapNotNull { l ->
            val v = q.laender[l.a2] ?: return@mapNotNull null
            val f = l.w.getOrNull(p) ?: return@mapNotNull null
            Erfuellung(l, f, v, versusQuota(f, v))
        }
    }

    // Level of the exchange inventories of a metal against the value about one month before (25 to 45 days): change in percent;
    // null without a matching comparison day. verlauf: (day since 1970, inventory), oldest first.
    fun versusPreviousMonth(verlauf: List<Pair<Long, Double>>): Double? {
        val letzter = verlauf.lastOrNull() ?: return null
        val vor = verlauf.lastOrNull { letzter.first - it.first in 25..45 }?.second?.takeIf { it > 0 } ?: return null
        return (letzter.second / vor - 1) * 100
    }
}
