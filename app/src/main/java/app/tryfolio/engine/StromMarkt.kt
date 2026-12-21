package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.time.LocalDate

// Electricity in Europe: day-ahead wholesale prices per bidding zone (ENTSO-E Transparency Platform, XML, only with the person's own
// token) and electricity generation and consumption in Germany (SMARD of the Bundesnetzagentur, JSON, without a key).
// Only the calculation is here: addresses, reading the responses, summarising. The fetch is in market/StromAbruf.kt.
object StromMarkt {

    private const val TAG_MS = 86_400_000L

    // ------------------------------------------------------------ Bidding zones

    // Bidding zone of a country with its EIC code; zusatz names the zone when a country has several (the app then shows
    // the largest or the one most closely related to the national average).
    class Zone(val a2: String, val eic: String, val zusatz: String? = null)

    val ZONEN: List<Zone> = listOf(
        Zone("DE", "10Y1001A1001A82H", "DE-LU"),
        Zone("FR", "10YFR-RTE------C"),
        Zone("NL", "10YNL----------L"),
        Zone("BE", "10YBE----------2"),
        Zone("AT", "10YAT-APG------L"),
        Zone("CH", "10YCH-SWISSGRIDZ"),
        Zone("ES", "10YES-REE------0"),
        Zone("PT", "10YPT-REN------W"),
        Zone("IT", "10Y1001A1001A73I", "Nord"),
        Zone("PL", "10YPL-AREA-----S"),
        Zone("CZ", "10YCZ-CEPS-----N"),
        Zone("SK", "10YSK-SEPS-----K"),
        Zone("HU", "10YHU-MAVIR----U"),
        Zone("SI", "10YSI-ELES-----O"),
        Zone("HR", "10YHR-HEP------M"),
        Zone("RO", "10YRO-TEL------P"),
        Zone("BG", "10YCA-BULGARIA-R"),
        Zone("GR", "10YGR-HTSO-----Y"),
        Zone("DK", "10YDK-1--------W", "DK1"),
        Zone("NO", "10YNO-2--------T", "NO2"),
        Zone("SE", "10Y1001A1001A46L", "SE3"),
        Zone("FI", "10YFI-1--------U"),
        Zone("EE", "10Y1001A1001A39I"),
        Zone("LV", "10YLV-1001A00074"),
        Zone("LT", "10YLT-1001A0008Q"),
        Zone("IE", "10Y1001A1001A59C", "SEM"),
    )

    fun zone(a2: String): Zone? = ZONEN.firstOrNull { it.a2.equals(a2, ignoreCase = true) }

    // A token of the Transparency Platform: letters, digits and hyphens, never spaces or special characters,
    // so that nothing gets into the address that does not belong there.
    private val TOKEN = Regex("^[A-Za-z0-9_-]{8,80}$")
    fun isTokenValid(t: String): Boolean = TOKEN.matches(t.trim())

    const val ENTSOE_HOST = "web-api.tp.entsoe.eu"
    const val ENTSOE_SEITE = "https://transparency.entsoe.eu/"
    const val ENTSOE_ANLEITUNG = "https://documenter.getpostman.com/view/7009892/2s93JtP3F6"
    const val SMARD_SEITE = "https://www.smard.de/"

    private fun dateStamp(d: LocalDate) = d.year.toString().padStart(4, '0') + d.monthValue.toString().padStart(2, '0') + d.dayOfMonth.toString().padStart(2, '0') + "0000"

    // Day-ahead prices (documentType A44) of a zone; period from von (inclusive) to bis (exclusive), in UTC.
    fun powerPriceUrl(zone: Zone, von: LocalDate, bis: LocalDate, token: String): String =
        "https://$ENTSOE_HOST/api?securityToken=${token.trim()}&documentType=A44&in_Domain=${zone.eic}&out_Domain=${zone.eic}" +
            "&periodStart=${dateStamp(von)}&periodEnd=${dateStamp(bis)}"

    // ------------------------------------------------------------ Energy-Charts (without token)

    const val EC_HOST = "api.energy-charts.info"
    const val EC_SEITE = "https://www.energy-charts.info/"

    // Bidding zone at Energy-Charts (Fraunhofer ISE) and time zone of its delivery day. nurFrei: the response must itself
    // state a free licence (CC BY), otherwise it remains unused.
    class EcZone(val bzn: String, val zeit: String = "Europe/Berlin", val nurFrei: Boolean = true)

    // Zones whose day-ahead prices the interface description designates as CC BY 4.0 (Bundesnetzagentur | SMARD.de).
    // Not included: zones without this statement, and Sweden (the app shows SE3, only SE4 is free there).
    private val EC_FREI: Map<String, EcZone> = mapOf(
        "DE" to EcZone("DE-LU"), "FR" to EcZone("FR"), "NL" to EcZone("NL"), "BE" to EcZone("BE"), "AT" to EcZone("AT"),
        "CH" to EcZone("CH"), "IT" to EcZone("IT-North"), "PL" to EcZone("PL"), "CZ" to EcZone("CZ"), "HU" to EcZone("HU"),
        "SI" to EcZone("SI"), "DK" to EcZone("DK1"), "NO" to EcZone("NO2"),
    )
    private val EC_WEITERE: Map<String, EcZone> = emptyMap()

    fun energyChartsZone(a2: String): EcZone? = a2.uppercase().let { EC_FREI[it] ?: EC_WEITERE[it] }

    // Prices of a zone for the local delivery days von to bis (inclusive); day values apply in the zone's time.
    fun energyChartsUrl(zone: EcZone, von: LocalDate, bis: LocalDate): String =
        "https://$EC_HOST/price?bzn=${java.net.URLEncoder.encode(zone.bzn, "UTF-8")}&start=$von&end=$bis"

    fun isLicenseFree(text: String): Boolean = runCatching {
        ((json.parseToJsonElement(text) as? JsonObject)?.get("license_info") as? JsonPrimitive)?.content.orEmpty().trimStart().startsWith("CC BY", ignoreCase = true)
    }.getOrDefault(false)

    // Daily prices from the response of /price: unix_seconds (start of the time slice) and price (EUR/MWh, gaps as null).
    // Per delivery day of the zone mean, lowest and highest value. Unreadable input or a response without a free licence with
    // nurFrei yields an empty list.
    fun parseEnergyCharts(text: String, zone: EcZone): List<Tag> = runCatching {
        if (zone.nurFrei && !isLicenseFree(text)) return emptyList()
        val o = json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        val zeiten = o["unix_seconds"] as? JsonArray ?: return emptyList()
        val preise = o["price"] as? JsonArray ?: return emptyList()
        val z = java.time.ZoneId.of(zone.zeit)
        val tage = java.util.TreeMap<Long, MutableList<Double>>()
        for (i in 0 until minOf(zeiten.size, preise.size)) {
            val t = (zeiten[i] as? JsonPrimitive)?.longOrNull ?: continue
            val p = (preise[i] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull ?: continue
            if (!p.isFinite()) continue
            tage.getOrPut(java.time.Instant.ofEpochSecond(t).atZone(z).toLocalDate().toEpochDay()) { ArrayList() }.add(p)
        }
        tage.map { (tag, w) -> Tag(tag, w.average(), w.min(), w.max()) }
    }.getOrDefault(emptyList())

    // ------------------------------------------------------------ Reading ENTSO-E

    // Price of a delivery day in EUR/MWh: mean of all time slices (hourly or quarter-hourly), lowest and
    // highest value. tag is the day number since 1970 of the delivery day at the zone's location.
    class Tag(val tag: Long, val mittel: Double, val min: Double, val max: Double)

    private val PERIODE = Regex("<Period>(.*?)</Period>", RegexOption.DOT_MATCHES_ALL)
    private val PUNKT = Regex("<Point>(.*?)</Point>", RegexOption.DOT_MATCHES_ALL)
    private val START = Regex("<start>\\s*([^<\\s]+)\\s*</start>")
    private val ENDE = Regex("<end>\\s*([^<\\s]+)\\s*</end>")
    private val AUFLOESUNG = Regex("<resolution>\\s*([^<\\s]+)\\s*</resolution>")
    private val POSITION = Regex("<position>\\s*(\\d+)\\s*</position>")
    private val PREIS = Regex("<price\\.amount>\\s*([^<\\s]+)\\s*</price\\.amount>")
    private val ZEIT = Regex("^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2})(?::\\d{2})?Z$")
    private val DAUER = Regex("^PT(?:(\\d+)H)?(?:(\\d+)M)?$")
    private val GRUND = Regex("<Reason>.*?<code>\\s*(\\d+)\\s*</code>", RegexOption.DOT_MATCHES_ALL)
    private val GRUND_TEXT = Regex("<Reason>.*?<text>(.*?)</text>", RegexOption.DOT_MATCHES_ALL)

    // "2026-11-12T23:00Z" as milliseconds since 1970 (UTC); null for any other form
    internal fun parseTimestamp(s: String): Long? {
        val m = ZEIT.find(s.trim()) ?: return null
        val (j, mo, t, h, mi) = m.destructured
        val tag = runCatching { LocalDate.of(j.toInt(), mo.toInt(), t.toInt()).toEpochDay() }.getOrNull() ?: return null
        return tag * TAG_MS + h.toLong() * 3_600_000L + mi.toLong() * 60_000L
    }

    // "PT60M", "PT15M", "PT1H" as milliseconds; null for any other form
    internal fun parseDuration(s: String): Long? {
        val m = DAUER.find(s.trim()) ?: return null
        val h = m.groupValues[1].toLongOrNull() ?: 0L
        val mi = m.groupValues[2].toLongOrNull() ?: 0L
        return ((h * 60 + mi) * 60_000L).takeIf { it > 0 }
    }

    // Daily prices from a Publication_MarketDocument. For each time series: missing positions repeat the previous price
    // (curve type A03), the time series extends to the end of its period. A day delivered by several time series
    // (hourly and quarter-hourly) takes the finer one. Unreadable input or an Acknowledgement yields an empty list.
    fun parsePowerPrices(xml: String): List<Tag> {
        if (!xml.contains("<Publication_MarketDocument")) return emptyList()
        // Per delivery day: time slice in milliseconds and the prices; the finest time slice wins
        val tage = HashMap<Long, Pair<Long, List<Double>>>()
        for (p in PERIODE.findAllSparingly(xml)) {
            val block = p.groupValues[1]
            val start = START.find(block)?.groupValues?.get(1)?.let(::parseTimestamp) ?: continue
            val ende = ENDE.find(block)?.groupValues?.get(1)?.let(::parseTimestamp)
            val schritt = AUFLOESUNG.find(block)?.groupValues?.get(1)?.let(::parseDuration) ?: continue
            val punkte = HashMap<Int, Double>()
            for (pt in PUNKT.findAll(block)) {
                val b = pt.groupValues[1]
                val pos = POSITION.find(b)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                val preis = PREIS.find(b)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
                if (pos in 1..100_000 && preis.isFinite()) punkte[pos] = preis
            }
            if (punkte.isEmpty()) continue
            val anzahl = maxOf(punkte.keys.max(), ende?.let { ((it - start) / schritt).toInt() } ?: 0).coerceAtMost(10_000)
            val werte = ArrayList<Double>(anzahl)
            var vorher = punkte[1] ?: continue
            for (i in 1..anzahl) {
                vorher = punkte[i] ?: vorher
                werte += vorher
            }
            // A period of about 24 hours is one day (23 and 25 hours at clock changes); longer: one day per 24 hours
            val gesamt = anzahl * schritt
            val teile = maxOf(1, Math.round(gesamt.toDouble() / TAG_MS).toInt())
            val erster = Math.floorDiv(start + TAG_MS / 2, TAG_MS)
            for (k in 0 until teile) {
                val von = k * anzahl / teile
                val bis = (k + 1) * anzahl / teile
                if (bis <= von) continue
                val tag = erster + k
                val alt = tage[tag]
                if (alt == null || schritt < alt.first) tage[tag] = schritt to werte.subList(von, bis).toList()
            }
        }
        return tage.entries.sortedBy { it.key }.map { (tag, v) ->
            val w = v.second
            Tag(tag, w.average(), w.min(), w.max())
        }
    }

    // Code and text of a refusal by the service (Acknowledgement_MarketDocument); null for a normal response.
    // Code 999: no data exists for the period.
    fun rejectionReason(xml: String): Pair<Int, String>? {
        if (!xml.contains("<Acknowledgement_MarketDocument")) return null
        val code = GRUND.find(xml)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val text = GRUND_TEXT.find(xml)?.groupValues?.get(1)?.trim().orEmpty().take(200)
        return code to text
    }

    // Classification of the latest day against the previous day and the average of the days before
    class Lage(val tag: Tag, val vortag: Tag?, val schnitt: Double?, val anzahl: Int) {
        // Change from the previous day in percent of the previous day; null without previous day or with a previous-day price near zero
        val gegenVortag: Double? get() = vortag?.takeIf { kotlin.math.abs(it.mittel) >= 1.0 }?.let { (tag.mittel - it.mittel) / kotlin.math.abs(it.mittel) * 100.0 }
        val gegenSchnitt: Double? get() = schnitt?.takeIf { kotlin.math.abs(it) >= 1.0 }?.let { (tag.mittel - it) / kotlin.math.abs(it) * 100.0 }
    }

    // Latest day up to and including today (heute: day number); days after it (tomorrow) do not count as the daily value.
    // schnitt: mean of the up to 30 days before.
    fun situationOf(tage: List<Tag>, heute: Long): Lage? {
        val bisher = tage.filter { it.tag <= heute }.sortedBy { it.tag }
        val jetzt = bisher.lastOrNull() ?: return null
        val davor = bisher.dropLast(1).takeLast(30)
        val vortag = davor.lastOrNull()?.takeIf { it.tag == jetzt.tag - 1 }
        return Lage(jetzt, vortag, davor.takeIf { it.size >= 5 }?.map { it.mittel }?.average(), davor.size)
    }

    // Tomorrow's price, as soon as the market has published it (usually from midday), otherwise null
    fun tomorrowPrices(tage: List<Tag>, heute: Long): Tag? = tage.firstOrNull { it.tag == heute + 1 }

    // ------------------------------------------------------------ Storing history (cache on the device)

    // One line per day: day number, mean, lowest, highest value, separated by semicolons
    fun serializeDays(tage: List<Tag>): String = tage.joinToString("\n") { "${it.tag};${it.mittel};${it.min};${it.max}" }

    fun deserializeDays(text: String): List<Tag> = text.lineSequence().mapNotNull { z ->
        val t = z.trim().split(';')
        if (t.size != 4) return@mapNotNull null
        val tag = t[0].toLongOrNull() ?: return@mapNotNull null
        val w = t.drop(1).map { it.toDoubleOrNull() ?: return@mapNotNull null }
        Tag(tag, w[0], w[1], w[2])
    }.sortedBy { it.tag }.toList()

    // New days replace equal old ones, those older than keep days before the newest are dropped
    fun mergeEntries(alt: List<Tag>, neu: List<Tag>, behalten: Int = 120): List<Tag> {
        val m = LinkedHashMap<Long, Tag>()
        for (t in alt) m[t.tag] = t
        for (t in neu) m[t.tag] = t
        val alle = m.values.sortedBy { it.tag }
        return alle.takeLast(behalten)
    }

    // ------------------------------------------------------------ SMARD (Germany)

    // Filters of the SMARD series: generation by source and consumption (grid load), each in MW per hour
    class Erzeuger(val filter: Int, val schluessel: String, val erneuerbar: Boolean)

    val ERZEUGER: List<Erzeuger> = listOf(
        Erzeuger(4068, "pv", true),
        Erzeuger(4067, "windOn", true),
        Erzeuger(1225, "windOff", true),
        Erzeuger(1226, "wasser", true),
        Erzeuger(4066, "biomasse", true),
        Erzeuger(1228, "sonstErneuerbar", true),
        Erzeuger(4071, "gas", false),
        Erzeuger(1223, "braunkohle", false),
        Erzeuger(4069, "steinkohle", false),
        Erzeuger(4070, "pumpspeicher", false),
        Erzeuger(1227, "sonstKonventionell", false),
    )
    const val VERBRAUCH = 410
    const val SMARD_REGION = "DE"

    fun smardIndexUrl(filter: Int) = "https://www.smard.de/app/chart_data/$filter/$SMARD_REGION/index_hour.json"
    fun smardBlockUrl(filter: Int, start: Long) = "https://www.smard.de/app/chart_data/$filter/$SMARD_REGION/${filter}_${SMARD_REGION}_hour_$start.json"

    private val json = Json { ignoreUnknownKeys = true }

    // Week starts (milliseconds) from index_hour.json, ascending; empty for an unreadable response
    fun smardIndex(text: String): List<Long> = runCatching {
        val o = json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        (o["timestamps"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.longOrNull }?.sorted().orEmpty()
    }.getOrDefault(emptyList())

    // Hourly values (milliseconds, MW) of a weekly block; hours without a value (null, not yet reported) are dropped
    fun smardSeries(text: String): List<Pair<Long, Double>> = runCatching {
        val o = json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        (o["series"] as? JsonArray).orEmpty().mapNotNull { e ->
            val a = e as? JsonArray ?: return@mapNotNull null
            if (a.size < 2) return@mapNotNull null
            val t = (a[0] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
            val v = a[1]
            if (v is JsonNull) return@mapNotNull null
            val w = (v as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            if (w.isFinite()) t to w else null
        }.sortedBy { it.first }
    }.getOrDefault(emptyList())

    class Anteil(val schluessel: String, val erneuerbar: Boolean, val mw: Double, val prozent: Double)

    // Generation of the last 24 hours: shares per source of the mean, share of renewables, end of the period
    class Mix(val bis: Long, val anteile: List<Anteil>, val erneuerbar: Double, val gesamtMw: Double)

    private const val STUNDE_MS = 3_600_000L

    // reihen: keys of the generators from ERZEUGER. The window ends at the latest hour for which all sources have a
    // value; it needs at least 12 hours, otherwise null. Sources without values count as 0.
    fun mix(reihen: Map<String, List<Pair<Long, Double>>>): Mix? {
        val vorhanden = ERZEUGER.filter { reihen[it.schluessel].orEmpty().isNotEmpty() }
        if (vorhanden.size < 6) return null
        val mengen: List<Set<Long>> = vorhanden.map { e -> reihen.getValue(e.schluessel).map { it.first }.toSet() }
        val gemeinsam: Set<Long> = mengen.reduce { a, b -> a intersect b }
        val ende = gemeinsam.maxOrNull() ?: return null
        val von = ende - 23 * STUNDE_MS
        val stunden = gemeinsam.filter { it in von..ende }.toHashSet()
        if (stunden.size < 12) return null
        val mittel = vorhanden.associate { e ->
            val w = reihen.getValue(e.schluessel).filter { it.first in stunden }.map { it.second.coerceAtLeast(0.0) }
            e to w.average()
        }
        val summe = mittel.values.sum()
        if (summe <= 0.0) return null
        val anteile = mittel.map { (e, mw) -> Anteil(e.schluessel, e.erneuerbar, mw, mw / summe * 100.0) }.sortedByDescending { it.mw }
        return Mix(ende, anteile, anteile.filter { it.erneuerbar }.sumOf { it.prozent }, summe)
    }

    // Share of renewables in generation per hour in percent, for the last tage days up to the latest
    // complete hour
    fun renewableShareSeries(reihen: Map<String, List<Pair<Long, Double>>>, tage: Int = 7): List<Pair<Long, Double>> {
        val vorhanden = ERZEUGER.filter { reihen[it.schluessel].orEmpty().isNotEmpty() }
        if (vorhanden.size < 6) return emptyList()
        val nachZeit = vorhanden.associate { e -> e to reihen.getValue(e.schluessel).toMap() }
        val mengen: List<Set<Long>> = nachZeit.values.map { it.keys }
        val gemeinsam = mengen.reduce { a, b -> a intersect b }.sorted()
        val ende = gemeinsam.lastOrNull() ?: return emptyList()
        return gemeinsam.filter { it > ende - tage * 24L * STUNDE_MS }.mapNotNull { t ->
            var alle = 0.0
            var gruen = 0.0
            for ((e, m) in nachZeit) {
                val w = (m[t] ?: 0.0).coerceAtLeast(0.0)
                alle += w
                if (e.erneuerbar) gruen += w
            }
            if (alle > 0.0) t to gruen / alle * 100.0 else null
        }
    }

    // Consumption (grid load): value of the latest hour and mean of the last 24 hours in MW; null without values
    class Last(val jetzt: Double, val mittel24: Double, val zeit: Long)

    fun last(reihe: List<Pair<Long, Double>>): Last? {
        val l = reihe.lastOrNull() ?: return null
        val fenster = reihe.filter { it.first > l.first - 24 * STUNDE_MS }
        if (fenster.size < 12) return null
        return Last(l.second, fenster.map { it.second }.average(), l.first)
    }

    // Storage: one line "Schluessel;Zeit:Wert,Zeit:Wert" per series
    fun serializeSmard(reihen: Map<String, List<Pair<Long, Double>>>): String =
        reihen.entries.joinToString("\n") { (k, r) -> "$k;" + r.joinToString(",") { "${it.first}:${it.second}" } }

    fun deserializeSmard(text: String): Map<String, List<Pair<Long, Double>>> {
        val m = LinkedHashMap<String, List<Pair<Long, Double>>>()
        for (z in text.lineSequence()) {
            val i = z.indexOf(';')
            if (i <= 0) continue
            val punkte = z.substring(i + 1).split(',').mapNotNull { p ->
                val t = p.split(':')
                if (t.size != 2) null else (t[0].toLongOrNull() ?: return@mapNotNull null) to (t[1].toDoubleOrNull() ?: return@mapNotNull null)
            }
            m[z.substring(0, i)] = punkte.sortedBy { it.first }
        }
        return m
    }
}
