package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.time.LocalDate

// Maritime trade chokepoints (layer „Engpaesse“ in the globe): transits per day per IMF PortWatch (AIS ship signals,
// service Daily_Chokepoints_Data, 28 chokepoints). The average of the last seven days is compared with the average
// of the same period in the previous year (28 days around the same day). One request returns at most 1000 rows.
object Engpaesse {
    const val DIENST = "https://services9.arcgis.com/weJ1QsnbMYJlCHdG/arcgis/rest/services/Daily_Chokepoints_Data/FeatureServer/0/query"
    const val SEITE = "https://portwatch.imf.org"
    const val GUELTIG_MS = 24 * 3_600_000L

    // Days in the current average and half width of the previous-year window
    const val TAGE = 7
    const val VORJAHR_HALB = 14
    // History in the sheet: this many days back (one year plus previous-year window)
    const val VERLAUF_TAGE = 400
    // Decline or increase in percent at which the color is fully opaque
    const val VOLL_PROZENT = 40.0
    // From this decline in percent a transit counts as considerably disrupted (marking in the list)
    const val STOERUNG_PROZENT = -20.0
    const val MIND_VORJAHR = 10.0

    // id: identifier in the service; anrainer: ISO alpha-3 of the states on the chokepoint (for the sanctions note);
    // werte: tickers in the app's catalog (only existing ones are shown)
    class Stelle(val id: String, val lat: Double, val lon: Double, val anrainer: List<String>, val werte: List<String>)

    // Order by importance for investors: first the seven major chokepoints of the energy and container routes
    val STELLEN: List<Stelle> = listOf(
        Stelle("chokepoint6", 26.3, 56.9, listOf("IRN", "OMN", "ARE"), listOf("BZ=F", "CL=F", "NG=F", "FRO.OL", "HAFNI.OL", "BWLPG.OL", "QDVF.DE", "XOM", "SHEL.L", "DAL", "UAL", "LHA.DE", "EXV7.DE")),
        Stelle("chokepoint4", 12.8, 43.3, listOf("YEM", "DJI", "ERI"), listOf("MAERSK-B.CO", "HLAG.DE", "DSV.CO", "KNIN.SW", "9101.T", "9104.T", "9107.T", "BZ=F", "FRO.OL")),
        Stelle("chokepoint1", 30.6, 32.4, listOf("EGY"), listOf("MAERSK-B.CO", "HLAG.DE", "DSV.CO", "KNIN.SW", "9101.T", "9104.T", "9107.T", "BZ=F", "NG=F")),
        Stelle("chokepoint2", 9.1, -79.8, listOf("PAN"), listOf("MAERSK-B.CO", "HLAG.DE", "FDX", "UPS", "ZW=F", "ZC=F", "NG=F", "WAWI.OL", "HAUTO.OL")),
        Stelle("chokepoint5", 1.5, 102.7, listOf("MYS", "IDN", "SGP"), listOf("BZ=F", "MAERSK-B.CO", "HLAG.DE", "FRO.OL", "HAFNI.OL", "9101.T", "9104.T", "SB=F", "EXV7.DE")),
        Stelle("chokepoint11", 24.7, 119.8, listOf("TWN", "CHN"), listOf("TSM", "VVSM.DE", "SEC0.DE", "NVDA", "005930.KS", "MAERSK-B.CO", "HLAG.DE", "DFEN.DE")),
        Stelle("chokepoint3", 41.2, 29.1, listOf("TUR"), listOf("ZW=F", "ZC=F", "BZ=F", "ADM", "BG", "YAR.OL", "CF")),
        Stelle("chokepoint8", 35.9, -5.8, listOf("ESP", "MAR"), listOf("MAERSK-B.CO", "HLAG.DE", "DSV.CO", "BZ=F", "NG=F")),
        Stelle("chokepoint7", -34.9, 20.9, listOf("ZAF"), listOf("MAERSK-B.CO", "HLAG.DE", "BZ=F", "FRO.OL", "9101.T")),
        Stelle("chokepoint9", 51.0, 1.5, listOf("GBR", "FRA"), listOf("MAERSK-B.CO", "HLAG.DE", "DSV.CO", "DHL.DE", "KNIN.SW")),
        Stelle("chokepoint10", 55.5, 12.9, listOf("DNK", "SWE"), listOf("MAERSK-B.CO", "BZ=F", "DSV.CO")),
        Stelle("chokepoint28", 45.3, 36.5, listOf("RUS", "UKR"), listOf("ZW=F", "ZC=F", "BZ=F", "ADM", "BG")),
        Stelle("chokepoint12", 34.1, 129.2, listOf("KOR", "JPN"), listOf("005930.KS", "9101.T", "9104.T", "9107.T", "HLAG.DE", "TSM")),
        Stelle("chokepoint14", 20.5, 121.4, listOf("PHL", "TWN"), listOf("TSM", "VVSM.DE", "SEC0.DE", "MAERSK-B.CO", "HLAG.DE")),
        Stelle("chokepoint17", 38.4, 120.9, listOf("CHN"), listOf("BZ=F", "MAERSK-B.CO", "HLAG.DE")),
        Stelle("chokepoint13", 41.3, 140.4, listOf("JPN"), listOf("9101.T", "9104.T", "9107.T")),
        Stelle("chokepoint15", -8.4, 115.8, listOf("IDN"), listOf("BZ=F", "9101.T", "9104.T", "FRO.OL")),
        Stelle("chokepoint19", -6.0, 105.8, listOf("IDN"), listOf("BZ=F", "9101.T", "9104.T")),
        Stelle("chokepoint20", 0.4, 119.3, listOf("IDN"), listOf("BZ=F", "9101.T", "9104.T")),
        Stelle("chokepoint16", -8.4, 125.1, listOf("IDN", "TLS"), listOf("9101.T", "9104.T")),
        Stelle("chokepoint25", 7.4, 117.1, listOf("PHL", "MYS"), listOf("9101.T", "9104.T")),
        Stelle("chokepoint27", 12.5, 120.4, listOf("PHL"), listOf("9101.T", "9104.T")),
        Stelle("chokepoint18", -9.9, 142.2, listOf("AUS", "PNG"), listOf("9101.T", "9104.T")),
        Stelle("chokepoint22", 21.8, -85.6, listOf("CUB", "MEX"), listOf("BZ=F", "XOM", "NG=F")),
        Stelle("chokepoint23", 20.0, -73.7, listOf("CUB", "HTI"), listOf("MAERSK-B.CO", "HLAG.DE")),
        Stelle("chokepoint24", 18.4, -67.7, listOf("DOM", "USA"), listOf("MAERSK-B.CO", "HLAG.DE")),
        Stelle("chokepoint21", -52.6, -69.6, listOf("CHL", "ARG"), listOf("9101.T")),
        Stelle("chokepoint26", 66.0, -165.5, listOf("RUS", "USA"), listOf("9101.T")),
    )

    private val NACH_ID = STELLEN.associateBy { it.id }
    fun placeOf(id: String): Stelle? = NACH_ID[id]

    // One day of a chokepoint: day since 1970, all ships, tankers, container ships
    @Serializable
    class Tag(val t: Int, val n: Int, val k: Int, val c: Int)

    // One row of the response with the chokepoint's identifier
    class Zeile(val id: String, val tag: Tag)

    // Request addresses. The service's date fields are pure dates (DateOnly), the query takes text with hyphens.
    // cacheHint=true makes the service answer identical queries from its cache; without the addition it often
    // answers with „Too many requests“ (rate limit per minute for all users).
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun addressFrom(wo: String, sortiert: Boolean): String =
        DIENST + "?where=" + enc(wo) + "&outFields=" + enc("portid,date,n_total,n_tanker,n_container") +
            (if (sortiert) "&orderByFields=" + enc("date DESC") else "") + "&returnGeometry=false&cacheHint=true&f=json"

    // Last days of all chokepoints (returns the most recent day)
    fun latestUrl(heute: LocalDate): String = addressFrom("date >= '" + heute.minusDays(21) + "'", true)

    // Previous-year window around the day `letzter` (days since 1970)
    fun previousYearUrl(letzter: Int): String {
        val mitte = LocalDate.ofEpochDay(letzter.toLong()).minusDays(365)
        return addressFrom("date >= '" + mitte.minusDays(VORJAHR_HALB.toLong()) + "' AND date <= '" + mitte.plusDays(VORJAHR_HALB.toLong()) + "'", false)
    }

    // One year of a chokepoint
    fun historyUrl(id: String, heute: LocalDate): String =
        addressFrom("portid = '" + id.replace("'", "") + "' AND date >= '" + heute.minusDays(VERLAUF_TAGE.toLong()) + "'", false)

    // Response of the service. null on errors (the message „Too many requests“ is also inside an object „error“).
    fun readFrom(text: String): List<Zeile>? = runCatching {
        val w = Laenderrisiken.json.parseToJsonElement(text).jsonObject
        if ("error" in w) return null
        val liste = w["features"] as? JsonArray ?: return null
        val aus = ArrayList<Zeile>(liste.size)
        for (f in liste) {
            val a = (f as? JsonObject)?.get("attributes") as? JsonObject ?: continue
            val id = a["portid"]?.jsonPrimitive?.contentOrNull ?: continue
            val d = a["date"]?.jsonPrimitive ?: continue
            val tag = if (d.isString) LocalDate.parse(d.content.take(10)).toEpochDay() else Math.floorDiv(d.content.toLong(), 86_400_000L)
            val n = a["n_total"]?.jsonPrimitive?.doubleOrNull ?: continue
            aus += Zeile(id, Tag(tag.toInt(), n.toInt(), (a["n_tanker"]?.jsonPrimitive?.doubleOrNull ?: 0.0).toInt(), (a["n_container"]?.jsonPrimitive?.doubleOrNull ?: 0.0).toInt()))
        }
        if (aus.isEmpty()) null else aus
    }.getOrNull()

    // Average per day and comparison value in the previous year; abw in percent (null without a previous-year value)
    @Serializable
    class Lage(val n: Double, val k: Double, val c: Double, val vn: Double?, val vk: Double?, val vc: Double?) {
        val abw: Double? get() = vn?.takeIf { it > 0.0 }?.let { (n / it - 1.0) * 100.0 }
    }

    // tag: most recent day of the data (since 1970)
    @Serializable
    class Uebersicht(val abgerufen: Long, val tag: Int, val lage: Map<String, Lage>)

    private fun meanOf(tage: List<Tag>, von: Int, bis: Int, mind: Int, f: (Tag) -> Int): Double? {
        val x = tage.filter { it.t in von..bis }
        return if (x.size < mind) null else x.sumOf { f(it) }.toDouble() / x.size
    }

    // Situation of a chokepoint from its days (ascending or not) as of the reference day `letzter`
    fun situationOf(tage: List<Tag>, letzter: Int): Lage? {
        val von = letzter - TAGE + 1
        val n = meanOf(tage, von, letzter, TAGE - 3) { it.n } ?: return null
        val vl = letzter - 365
        fun v(f: (Tag) -> Int) = meanOf(tage, vl - VORJAHR_HALB, vl + VORJAHR_HALB, 14, f)
        return Lage(n, meanOf(tage, von, letzter, TAGE - 3) { it.k } ?: 0.0, meanOf(tage, von, letzter, TAGE - 3) { it.c } ?: 0.0, v { it.n }, v { it.k }, v { it.c })
    }

    // From request „neu“ (last days) and request „Vorjahr“ the situation of all chokepoints
    fun overviewOf(neu: List<Zeile>, vorjahr: List<Zeile>?, jetzt: Long): Uebersicht? {
        val letzter = neu.maxOfOrNull { it.tag.t } ?: return null
        val je = HashMap<String, MutableList<Tag>>()
        for (z in neu) je.getOrPut(z.id) { ArrayList() } += z.tag
        vorjahr?.forEach { z -> je.getOrPut(z.id) { ArrayList() } += z.tag }
        val aus = HashMap<String, Lage>()
        for ((id, tage) in je) situationOf(tage, letzter)?.let { aus[id] = it }
        return if (aus.isEmpty()) null else Uebersicht(jetzt, letzter, aus)
    }

    // One chokepoint over one year: days ascending
    @Serializable
    class Verlauf(val abgerufen: Long, val tage: List<Tag>)

    fun historyOf(zeilen: List<Zeile>, id: String, jetzt: Long): Verlauf? {
        val t = zeilen.filter { it.id == id }.map { it.tag }.distinctBy { it.t }.sortedBy { it.t }
        return if (t.size < 30) null else Verlauf(jetzt, t)
    }

    // Moving average over 7 days for the history line, at most `tage` last days: pairs (day, value).
    fun smoothed(tage: List<Tag>, tageZurueck: Int = 365): List<Pair<Int, Double>> {
        if (tage.isEmpty()) return emptyList()
        val letzter = tage.last().t
        val aus = ArrayList<Pair<Int, Double>>()
        var summe = 0
        for (i in tage.indices) {
            summe += tage[i].n
            if (i >= TAGE) summe -= tage[i - TAGE].n
            if (i >= TAGE - 1 && tage[i].t >= letzter - tageZurueck) aus += tage[i].t to summe.toDouble() / TAGE
        }
        return aus
    }

    // Ranking by deviation, largest decline first; chokepoints without a previous-year value at the end
    fun sortiert(u: Uebersicht): List<Pair<Stelle, Lage>> =
        STELLEN.mapNotNull { s -> u.lage[s.id]?.let { s to it } }
            .sortedBy { it.second.abw ?: Double.MAX_VALUE }

    // The chokepoint with the weakest development against the previous year. Only chokepoints with at least 10 transits per day
    // in the previous year: with few ships the average fluctuates too much.
    fun worstChokepoint(u: Uebersicht): Pair<Stelle, Lage>? =
        sortiert(u).firstOrNull { it.second.abw != null && (it.second.vn ?: 0.0) >= MIND_VORJAHR }

    // Disrupted chokepoints, strongest decline first: decline from STOERUNG_PROZENT with at least MIND_VORJAHR
    // transits per day in the previous year. One rule for situation, outlook and notifications.
    fun isDisrupted(l: Lage): Boolean = (l.abw ?: 0.0) <= STOERUNG_PROZENT && (l.vn ?: 0.0) >= MIND_VORJAHR

    fun disruptedChokepoints(u: Uebersicht): List<Pair<Stelle, Lage>> = sortiert(u).filter { isDisrupted(it.second) }

    // From this deviation in percent (absolute) a chokepoint counts as notable in the overview
    const val AUFFAELLIG_PROZENT = 10.0

    // The most notable chokepoints for the overview in the outlook: largest deviation against the previous year (decline as well as
    // increase), only with a previous-year value and at least MIND_VORJAHR transits per day. All from AUFFAELLIG_PROZENT are included,
    // at most `hoechstens`; if there are fewer than `mindestens`, the next largest deviations are filled in.
    fun notableChokepoints(u: Uebersicht, hoechstens: Int = 5, mindestens: Int = 3): List<Pair<Stelle, Lage>> {
        val tauglich = STELLEN.mapNotNull { s -> u.lage[s.id]?.let { s to it } }
            .filter { (_, l) -> l.abw != null && (l.vn ?: 0.0) >= MIND_VORJAHR }
            .sortedByDescending { kotlin.math.abs(it.second.abw ?: 0.0) }
        val stark = tauglich.takeWhile { kotlin.math.abs(it.second.abw ?: 0.0) >= AUFFAELLIG_PROZENT }
        val n = stark.size.coerceIn(minOf(mindestens, tauglich.size), hoechstens)
        return tauglich.take(n)
    }
}
