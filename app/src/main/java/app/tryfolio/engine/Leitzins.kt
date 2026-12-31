package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate
import kotlin.math.abs

// Key interest rate history [0.78]: policy rates of the central banks from the BIS data portal (Central bank policy rates,
// data set WS_CBPOL). The file globus/leitzins.json (tools/daten/leitzins.py) carries per country the monthly series as
// a run-length list and the latest rate steps with day. The app fetches newer daily values per country (adresse, ergaenzen).
// Rates in percent; the file stores thousandths.
object Leitzins {

    const val DATEI = "globus/leitzins.json"

    // Maximum number of rate steps per country
    const val SCHRITTE = 12

    // Accession to the euro area (January of the year), where not 1999. Until then the series of the own central bank applies.
    private val EURO_BEITRITT = mapOf(
        "GR" to 2001, "SI" to 2007, "CY" to 2008, "MT" to 2008, "SK" to 2009, "EE" to 2011, "LV" to 2014, "LT" to 2015, "HR" to 2023, "BG" to 2026,
    )

    class Schritt(val tag: LocalDate, val vorher: Double, val nachher: Double) {
        val aenderung: Double get() = nachher - vorher
    }

    // ab: first month as year * 12 + (month - 1). werte: one rate per month from there, null without a value.
    // schritte: oldest first. letzterTag: last day with a daily value, null without daily values.
    class Reihe(val ab: Int, val werte: List<Double?>, val schritte: List<Schritt>, val letzterTag: LocalDate?) {
        val bis: Int get() = ab + werte.size - 1
    }

    class Datei(val stand: String, val laender: Map<String, Reihe>)

    private fun sentenceOrRate(e: JsonElement?): Double? = (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull?.div(1000.0)

    // "1999-01" to year * 12 + (month - 1); null for a different form
    fun monthOf(s: String): Int? {
        if (s.length != 7 || s[4] != '-') return null
        val j = s.substring(0, 4).toIntOrNull() ?: return null
        val m = s.substring(5).toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        return j * 12 + m - 1
    }

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val l = w["l"] as? JsonObject ?: return null
        val aus = LinkedHashMap<String, Reihe>()
        for ((land, v) in l) {
            val o = v as? JsonObject ?: continue
            val ab = (o["ab"] as? JsonPrimitive)?.content?.let { monthOf(it) } ?: continue
            val lauf = o["w"] as? JsonArray ?: continue
            if (lauf.size % 2 != 0) continue
            val werte = ArrayList<Double?>()
            var gut = true
            for (i in 0 until lauf.size step 2) {
                val n = (lauf[i + 1] as? JsonPrimitive)?.intOrNull
                if (n == null || n <= 0 || werte.size + n > 2400) { gut = false; break }
                val s = sentenceOrRate(lauf[i])
                repeat(n) { werte.add(s) }
            }
            if (!gut || werte.isEmpty() || werte.all { it == null }) continue
            val schritte = (o["s"] as? JsonArray).orEmpty().mapNotNull { e ->
                val a = e as? JsonArray ?: return@mapNotNull null
                if (a.size != 3) return@mapNotNull null
                val tag = runCatching { LocalDate.parse((a[0] as JsonPrimitive).content) }.getOrNull() ?: return@mapNotNull null
                Schritt(tag, sentenceOrRate(a[1]) ?: return@mapNotNull null, sentenceOrRate(a[2]) ?: return@mapNotNull null)
            }.sortedBy { it.tag }
            val letzter = (o["t"] as? JsonPrimitive)?.content?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            aus[land] = Reihe(ab, werte, schritte, letzter)
        }
        if (aus.isEmpty()) null else Datei(stand, aus)
    }.getOrNull()

    // BIS area whose key rate applies in a country today: the euro area for euro countries, otherwise the country itself.
    fun rateArea(a2: String): String = if (a2 in LaenderMarkt.EURO) LaenderMarkt.EURORAUM else a2

    // Series of a country (alpha-2). Euro countries: the own series until accession, then that of the euro area; the
    // rate steps are those of the ECB since accession.
    fun forItem(d: Datei, a2: String): Reihe? {
        val eigen = d.laender[a2]
        if (a2 !in LaenderMarkt.EURO) return eigen
        val euro = d.laender[LaenderMarkt.EURORAUM] ?: return eigen
        val beitritt = maxOf((EURO_BEITRITT[a2] ?: 1999) * 12, euro.ab)
        if (beitritt > euro.bis) return eigen
        val danach = euro.werte.subList(beitritt - euro.ab, euro.werte.size)
        val beitrittTag = LocalDate.of(beitritt / 12, beitritt % 12 + 1, 1)
        val schritte = euro.schritte.filter { it.tag >= beitrittTag }
        if (eigen == null || eigen.ab >= beitritt) return Reihe(beitritt, danach, schritte, euro.letzterTag)
        val davor = ArrayList<Double?>(beitritt - eigen.ab)
        for (m in eigen.ab until beitritt) davor.add(eigen.werte.getOrNull(m - eigen.ab))
        return Reihe(eigen.ab, davor + danach, schritte, euro.letzterTag)
    }

    // ---- Adding from the daily values of the BIS

    // Daily values of an area from the month after the end of the series
    fun addressFrom(gebiet: String, r: Reihe): String {
        val m = r.bis + 1
        val ab = "${m / 12}-${(m % 12 + 1).toString().padStart(2, '0')}-01"
        return "https://stats.bis.org/api/v2/data/dataflow/BIS/WS_CBPOL/1.0/D.$gebiet?startPeriod=$ab&detail=dataonly&format=csv"
    }

    // BIS CSV (FREQ,REF_AREA,TIME_PERIOD,OBS_VALUE) to daily values of an area, ascending; NaN and empty are omitted.
    fun parseRateDays(csv: String, gebiet: String): List<Pair<LocalDate, Double>> {
        val zeilen = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (zeilen.isEmpty()) return emptyList()
        val kopf = zeilen.first().split(',').map { it.trim().trim('"') }
        val iLand = kopf.indexOf("REF_AREA")
        val iTag = kopf.indexOf("TIME_PERIOD")
        val iWert = kopf.indexOf("OBS_VALUE")
        if (iLand < 0 || iTag < 0 || iWert < 0) return emptyList()
        val aus = ArrayList<Pair<LocalDate, Double>>()
        for (z in zeilen.drop(1)) {
            val t = z.split(',').map { it.trim().trim('"') }
            if (t.size <= maxOf(iLand, iTag, iWert) || t[iLand] != gebiet) continue
            val tag = runCatching { LocalDate.parse(t[iTag]) }.getOrNull() ?: continue
            val wert = t[iWert].toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            aus.add(tag to wert)
        }
        return aus.sortedBy { it.first }
    }

    // Reduces a response to the needed columns for storage; null without values.
    fun shortenRateDays(csv: String, gebiet: String): String? {
        val t = parseRateDays(csv, gebiet)
        if (t.isEmpty()) return null
        return "FREQ,REF_AREA,TIME_PERIOD,OBS_VALUE\n" + t.joinToString("\n") { "D,$gebiet,${it.first},${it.second}" }
    }

    // Current rate according to the series: after the last rate step, otherwise the last monthly value
    fun currentOne(r: Reihe): Double? = r.schritte.lastOrNull()?.nachher ?: r.werte.lastOrNull { it != null }

    private fun isSameAs(a: Double, b: Double) = abs(a - b) < 0.0005

    // Series extended by daily values: months after the end get the last daily value of the month, changes after the
    // last known day become rate steps. Days before the end of the series change nothing.
    fun supplement(r: Reihe, tage: List<Pair<LocalDate, Double>>): Reihe {
        if (tage.isEmpty()) return r
        val werte = ArrayList(r.werte)
        val schritte = ArrayList(r.schritte)
        var satz = currentOne(r)
        var letzter = r.letzterTag
        for ((tag, wert) in tage.sortedBy { it.first }) {
            val m = tag.year * 12 + tag.monthValue - 1
            if (m > r.bis) {
                if (m - r.ab > 2400) break
                while (werte.size <= m - r.ab) werte.add(werte.last())
                werte[m - r.ab] = wert
            }
            val neu = if (letzter != null) tag > letzter else m > r.bis
            if (!neu) continue
            if (satz != null && !isSameAs(satz, wert)) schritte.add(Schritt(tag, satz, wert))
            satz = wert
            letzter = tag
        }
        return Reihe(r.ab, werte, schritte.takeLast(SCHRITTE), letzter)
    }

    // ---- Core line and history

    // satz: current key rate. seit: day of the last rate step; without a rate step the first day of the month since which
    // the monthly series shows the rate (nurMonat).
    class Kern(val satz: Double, val seit: LocalDate, val nurMonat: Boolean)

    fun coreOf(r: Reihe): Kern? {
        val satz = currentOne(r) ?: return null
        r.schritte.lastOrNull()?.let { return Kern(satz, it.tag, false) }
        var i = r.werte.indexOfLast { it != null }
        if (i < 0) return null
        while (i > 0 && r.werte[i - 1]?.let { isSameAs(it, satz) } == true) i--
        val m = r.ab + i
        return Kern(satz, LocalDate.of(m / 12, m % 12 + 1, 1), true)
    }

    // History as a staircase for the chart: (year with fraction, rate) from the month abMonat (year * 12 + month - 1);
    // every change gets two points at the same place, gaps are skipped.
    fun stepLine(r: Reihe, abMonat: Int = r.ab): List<Pair<Double, Double>> {
        val aus = ArrayList<Pair<Double, Double>>()
        var vorher: Double? = null
        for (i in maxOf(abMonat - r.ab, 0) until r.werte.size) {
            val v = r.werte[i] ?: continue
            val x = (r.ab + i) / 12.0
            if (vorher == null) aus.add(x to v)
            else if (!isSameAs(vorher, v)) { aus.add(x to vorher); aus.add(x to v) }
            vorher = v
        }
        if (vorher != null) aus.add((r.ab + r.werte.size) / 12.0 to vorher)
        return aus
    }

    // First month of the history: at most jahre years back, at the earliest the first month with a value
    fun historyFrom(r: Reihe, jahre: Int): Int {
        val erster = r.ab + r.werte.indexOfFirst { it != null }.coerceAtLeast(0)
        return maxOf(erster, r.bis + 1 - jahre * 12)
    }

    // Highest and lowest rate from a month on
    fun spreadOf(r: Reihe, abMonat: Int): Pair<Double, Double>? {
        val w = r.werte.drop(maxOf(abMonat - r.ab, 0)).filterNotNull()
        return if (w.isEmpty()) null else w.min() to w.max()
    }
}
