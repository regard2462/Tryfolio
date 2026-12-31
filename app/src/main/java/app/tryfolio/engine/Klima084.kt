package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import kotlin.math.abs

// [0.84] Climate beyond ENSO: further indices and measurement series from free sources (NOAA, US Drought Monitor, PEGELONLINE),
// per signal a documented chain of effects on markets (strength of evidence, source, lag) and a measurement of the historical
// reaction from the price series. All numbers come from the fetches, nothing is estimated.
object Klima084 {

    // t: day since 1970 (for monthly values the 15th of the month), wert: measured value
    @Serializable
    class Punkt(val t: Int, val wert: Double)

    @Serializable
    class Reihe(val abgerufen: Long, val punkte: List<Punkt>)

    const val TAG = 86_400_000L
    private const val AB_JAHR = 1970
    private const val FEHLT = 90.0

    // Source of a fetch: key (also name of the cache file), address, validity, read function
    class Quelle(val schluessel: String, val gueltigMs: Long, val max: Int, val adresse: (LocalDate) -> String, val lesen: (String, Long) -> Reihe?)

    private const val CPC = "https://www.cpc.ncep.noaa.gov/"

    val QUELLEN: List<Quelle> = listOf(
        Quelle("NAO", 2 * TAG, 1_000_000, { CPC + "products/precip/CWlink/pna/norm.nao.monthly.b5001.current.ascii.table" }, ::parsePeerTable),
        Quelle("AO", 2 * TAG, 1_000_000, { CPC + "products/precip/CWlink/daily_ao_index/monthly.ao.index.b50.current.ascii.table" }, ::parsePeerTable),
        Quelle("PDO", 2 * TAG, 1_000_000, { "https://www.ncei.noaa.gov/pub/data/cmb/ersst/v5/index/ersst.v5.pdo.dat" }, ::parsePeerTable),
        Quelle("NINO12", 2 * TAG, 1_000_000, { CPC + "data/indices/sstoi.indices" }) { t, j -> parseColumnSeries(t, j, 3) },
        Quelle("NATL", 2 * TAG, 1_000_000, { CPC + "data/indices/sstoi.atl.indices" }) { t, j -> parseColumnSeries(t, j, 3) },
        Quelle("DUERRE", TAG, 1_000_000, { usdmUrl(it) }, ::parseUsdm),
        Quelle("KAUB", 3 * 3_600_000L, 3_000_000, { "https://www.pegelonline.wsv.de/webservices/rest-api/v2/stations/KAUB/W/measurements.json?start=P30D" }, ::parseWaterLevel),
        Quelle("STURM", 3_600_000L, 500_000, { "https://www.nhc.noaa.gov/CurrentStorms.json" }, ::parseStorms),
    )

    fun dayOf(jahr: Int, monat: Int): Int = LocalDate.of(jahr, monat, 15).toEpochDay().toInt()

    // ---- Reading -----------------------------------------------------------------------------------------------

    // Table "year, twelve monthly values" (NAO, AO, PDO): rows with fewer values (current year) are allowed, missing values (99.99 and similar) are dropped
    fun parsePeerTable(text: String, jetzt: Long): Reihe? = runCatching {
        val aus = ArrayList<Punkt>()
        for (z in text.lineSequence()) {
            val t = z.trim().split(Regex("\\s+"))
            val j = t.firstOrNull()?.toIntOrNull() ?: continue
            if (j !in 1800..2200 || t.size !in 2..13) continue
            for (i in 1 until t.size) {
                val w = t[i].toDoubleOrNull() ?: continue
                if (abs(w) < FEHLT && j >= AB_JAHR) aus += Punkt(dayOf(j, i), w)
            }
        }
        if (aus.isEmpty()) null else Reihe(jetzt, aus)
    }.getOrNull()

    // Table "YR MON" with columns (CPC sstoi): the value is in column `spalte`; missing values are dropped
    fun parseColumnSeries(text: String, jetzt: Long, spalte: Int): Reihe? = runCatching {
        val aus = ArrayList<Punkt>()
        for (z in text.lineSequence()) {
            val t = z.trim().split(Regex("\\s+"))
            if (t.size <= spalte) continue
            val j = t[0].toIntOrNull() ?: continue
            val m = t[1].toIntOrNull() ?: continue
            val w = t[spalte].toDoubleOrNull() ?: continue
            if (j in AB_JAHR..2200 && m in 1..12 && abs(w) < FEHLT) aus += Punkt(dayOf(j, m), w)
        }
        if (aus.isEmpty()) null else Reihe(jetzt, aus)
    }.getOrNull()

    fun usdmUrl(heute: LocalDate): String {
        fun f(d: LocalDate) = "${d.monthValue}/${d.dayOfMonth}/${d.year}"
        return "https://usdmdataservices.unl.edu/api/USStatistics/GetDroughtSeverityStatisticsByAreaPercent?aoi=us&startdate=" +
            f(heute.minusDays(400)) + "&enddate=" + f(heute) + "&statisticsType=1"
    }

    // US Drought Monitor: header MapDate,AreaOfInterest,None,D0..D4; cumulative (D1 contains D2 to D4). Value: share of the
    // area of the 48 states (CONUS) with drought from D1, newest row last.
    fun parseUsdm(text: String, jetzt: Long): Reihe? = runCatching {
        val zeilen = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val kopf = zeilen.firstOrNull()?.split(',') ?: return null
        val iDatum = kopf.indexOf("MapDate"); val iGebiet = kopf.indexOf("AreaOfInterest"); val iD1 = kopf.indexOf("D1")
        if (iDatum < 0 || iGebiet < 0 || iD1 < 0) return null
        val aus = ArrayList<Punkt>()
        for (z in zeilen.drop(1)) {
            val t = z.split(',')
            if (t.size <= iD1 || t[iGebiet] != "CONUS") continue
            val d = t[iDatum]
            if (d.length != 8) continue
            val tag = LocalDate.of(d.take(4).toInt(), d.substring(4, 6).toInt(), d.substring(6, 8).toInt()).toEpochDay().toInt()
            val w = t[iD1].toDoubleOrNull() ?: continue
            if (w in 0.0..100.0) aus += Punkt(tag, w)
        }
        if (aus.isEmpty()) null else Reihe(jetzt, aus.sortedBy { it.t })
    }.getOrNull()

    // PEGELONLINE Kaub: JSON list {timestamp, value} (cm, quarter hours), one mean per day, last 30 days
    fun parseWaterLevel(text: String, jetzt: Long): Reihe? = runCatching {
        val liste = Laenderrisiken.json.parseToJsonElement(text) as? JsonArray ?: return null
        val je = java.util.TreeMap<Int, MutableList<Double>>()
        for (e in liste) {
            val o = e as? JsonObject ?: continue
            val ts = o["timestamp"]?.jsonPrimitive?.contentOrNull ?: continue
            val w = o["value"]?.jsonPrimitive?.doubleOrNull ?: continue
            val d = runCatching { LocalDate.parse(ts.take(10)).toEpochDay().toInt() }.getOrNull() ?: continue
            je.getOrPut(d) { ArrayList() } += w
        }
        if (je.isEmpty()) null else Reihe(jetzt, je.entries.map { Punkt(it.key, it.value.average()) }.takeLast(30))
    }.getOrNull()

    // NHC: {"activeStorms":[...]}; an empty list is a valid state (no active storms)
    fun parseStorms(text: String, jetzt: Long): Reihe? = runCatching {
        val l = Laenderrisiken.json.parseToJsonElement(text).jsonObject["activeStorms"] as? JsonArray ?: return null
        Reihe(jetzt, listOf(Punkt((jetzt / TAG).toInt(), l.size.toDouble())))
    }.getOrNull()

    // ---- Metrics -----------------------------------------------------------------------------------------------

    // Scale and threshold per metric. schwelle: notable from this magnitude (null: display only); amtlich: the threshold comes
    // from a government agency, otherwise it is a threshold of the app (the explanation says so)
    class Art(val schluessel: String, val kennzahl: String, val skala: Double, val schwelle: Double?, val amtlich: Boolean, val monatlich: Boolean = true)

    val ARTEN = listOf(
        Art("NAO", "K_NAO", 3.0, 1.0, false),
        Art("AO", "K_AO", 3.0, 1.0, false),
        Art("PDO", "K_PDO", 3.0, 1.0, false),
        Art("NINO12", "K_NINO12", 5.0, null, false),
        Art("NATL", "K_NATL", 2.0, 0.5, false),
        Art("DUERRE", "K_DUERRE", 100.0, SCHWELLE_DUERRE, false, false),
        Art("KAUB", "K_KAUB", 300.0, null, false, false),
        Art("STURM", "K_STURM", 0.0, null, true, false),
    )

    // Share of the area of the 48 states from drought level D1 at which the app shows the situation as notable
    const val SCHWELLE_DUERRE = 40.0

    // Kaub water level in cm: load factor of a large motor vessel about half at 135 cm, about a quarter at 75 cm
    // (Wikipedia and Contargo, search excerpt); below that the trip becomes uneconomical for most vessels
    const val KAUB_HALB = 135.0
    const val KAUB_VIERTEL = 75.0

    // Months of the season in which a signal applies (1 to 12)
    val WINTER = setOf(11, 12, 1, 2, 3)
    val HURRIKAN = setOf(6, 7, 8, 9, 10, 11)
    val ANBAU_USA = setOf(5, 6, 7, 8, 9)

    private fun name(t: Int): String = LocalDate.ofEpochDay(t.toLong()).let { "%04d-%02d".format(it.year, it.monthValue) }
    private fun isoDayOf(t: Int): String = LocalDate.ofEpochDay(t.toLong()).toString()

    // Metrics of the series: in each case the latest value, the one before (month, week, day) or the same point in time a year ago
    // as comparison, up to twelve values as history
    fun metricsFor(reihen: Map<String, Reihe>): List<Lagebild.Kennzahl> {
        val aus = ArrayList<Lagebild.Kennzahl>()
        for (a in ARTEN) {
            val r = reihen[a.schluessel] ?: continue
            val p = r.punkte.lastOrNull() ?: continue
            val stand = r.abgerufen / TAG
            val vor = r.punkte.getOrNull(r.punkte.size - 2)?.wert
            val vorJahr = r.punkte.lastOrNull { it.t <= p.t - 360 }?.wert
            val auff = a.schwelle != null && abs(p.wert) >= a.schwelle
            aus += when (a.schluessel) {
                "DUERRE" -> Lagebild.Kennzahl(a.kennzahl, Lagebild.Einheit.PROZENT, p.wert, vorJahr, stand, p.wert >= SCHWELLE_DUERRE, isoDayOf(p.t),
                    r.punkte.takeLast(12).map { Lagebild.Posten(isoDayOf(it.t), it.wert) })
                "KAUB" -> Lagebild.Kennzahl(a.kennzahl, Lagebild.Einheit.PUNKTE, p.wert, r.punkte.getOrNull(r.punkte.size - 8)?.wert, stand, p.wert <= KAUB_HALB, isoDayOf(p.t),
                    r.punkte.takeLast(30).map { Lagebild.Posten(isoDayOf(it.t), it.wert) })
                "STURM" -> Lagebild.Kennzahl(a.kennzahl, Lagebild.Einheit.ANZAHL, p.wert, null, stand, p.wert >= 1.0, isoDayOf(p.t))
                else -> Lagebild.Kennzahl(a.kennzahl, Lagebild.Einheit.PUNKTE, p.wert, vor, stand, auff, name(p.t),
                    r.punkte.takeLast(12).map { Lagebild.Posten(name(it.t), it.wert) })
            }
        }
        return aus
    }

    // ---- Signals and chains of effects --------------------------------------------------------------------------

    enum class Evidenz { STARK, MAESSIG, SCHWACH, UMSTRITTEN }

    // markt: key of the market (text), richtung: +1 rises, -1 falls, 0 mixed; evidenz: strength of the evidence for exactly
    // this statement; quelle: key in QUELLEN_TEXT; verzug: key of the lag time; symbol: price series for the
    // measurement (null: none); laender: affected countries (alpha-3), laenderRichtung +1 winners, -1 losers
    class Kette(
        val signal: String, val markt: String, val richtung: Int, val evidenz: Evidenz, val quelle: String, val verzug: String,
        val symbol: String? = null,
    )

    class Laender(val signal: String, val gewinner: List<String>, val verlierer: List<String>, val quelle: String)

    // Mapping to Enso's effect lists: those hold commodity and direction, here strength and evidence are added
    private fun ensoEffects(signal: String, liste: List<Enso.Wirkung>, ev: Map<String, Triple<Evidenz, String, String>>, richtung: Map<String, Int> = emptyMap()): List<Kette> =
        liste.map { w ->
            val (e, q, v) = ev[w.schluessel] ?: Triple(Evidenz.SCHWACH, "ohne", "unklar")
            Kette(signal, w.schluessel, richtung[w.schluessel] ?: w.richtung, e, q, v, ENSO_SYMBOLE[w.schluessel])
        }

    // Price series for the measurement (Yahoo continuous series, available since 2000, fetched on 24.11.2026)
    val ENSO_SYMBOLE = mapOf(
        "weizen" to "ZW=F", "mais" to "ZC=F", "soja" to "ZS=F", "zucker" to "SB=F", "kaffee" to "KC=F", "kakao" to "CC=F",
        "erdgas" to "NG=F", "kupfer" to "HG=F",
    )

    private val EV_NINO = mapOf(
        "palmoel" to Triple(Evidenz.MAESSIG, "iwf16", "m9_24"),
        "zucker" to Triple(Evidenz.MAESSIG, "iwf16", "m12_18"),
        "kakao" to Triple(Evidenz.UMSTRITTEN, "mcdermott22", "jahre"),
        "kaffee" to Triple(Evidenz.SCHWACH, "iwf16", "m6_16"),
        "reis" to Triple(Evidenz.MAESSIG, "ezb23", "m16"),
        "weizen" to Triple(Evidenz.SCHWACH, "ezb23", "m16"),
        "soja" to Triple(Evidenz.UMSTRITTEN, "ezb23", "m16"),
        "erdgas" to Triple(Evidenz.SCHWACH, "iwf16", "winter"),
    )
    private val EV_NINA = mapOf(
        "soja" to Triple(Evidenz.STARK, "dialogue23", "saison"),
        "mais" to Triple(Evidenz.MAESSIG, "ezb23", "saison"),
        "weizen" to Triple(Evidenz.SCHWACH, "ezb23", "saison"),
        "erdgas" to Triple(Evidenz.SCHWACH, "ohne", "unklar"),
        "kohle" to Triple(Evidenz.SCHWACH, "ohne", "unklar"),
    )

    val KETTEN: List<Kette> =
        ensoEffects("ENSO_NINO", Enso.WIRKUNG_NINO, EV_NINO, richtung = mapOf("soja" to 0)) + listOf(
            Kette("ENSO_NINO", "rohstoffe", 1, Evidenz.MAESSIG, "iwf16", "m12", null),
            Kette("ENSO_NINO", "kupfer", 1, Evidenz.SCHWACH, "iwf16", "m12", "HG=F"),
            Kette("ENSO_NINO", "fischmehl", 1, Evidenz.MAESSIG, "seafood26", "wochen"),
            Kette("ENSO_NINO", "hurrikane", -1, Evidenz.STARK, "noaa_aoml", "saison"),
        ) +
        ensoEffects("ENSO_NINA", Enso.WIRKUNG_NINA, EV_NINA) + listOf(
            Kette("ENSO_NINA", "hurrikane", 1, Evidenz.STARK, "noaa_aoml", "saison"),
            Kette("ENSO_NINA", "euroinflation", 1, Evidenz.UMSTRITTEN, "bde24", "m12"),
        ) + listOf(
            Kette("NAO_NEG", "gas_eu", 1, Evidenz.SCHWACH, "erl19", "wochen"),
            Kette("NAO_NEG", "strom_eu", 1, Evidenz.SCHWACH, "erl19", "wochen"),
            Kette("NAO_POS", "gas_eu", -1, Evidenz.SCHWACH, "erl19", "wochen"),
            Kette("NAO_POS", "strom_eu", -1, Evidenz.SCHWACH, "erl19", "wochen"),
            Kette("ATL_WARM", "golf_foerderung", -1, Evidenz.STARK, "eia_golf", "sofort"),
            Kette("ATL_WARM", "versicherer", 1, Evidenz.MAESSIG, "munichre25", "tage"),
            Kette("ATL_WARM", "oelpreis", 1, Evidenz.SCHWACH, "ohne", "tage"),
            Kette("ATL_WARM", "orangensaft", 1, Evidenz.MAESSIG, "oj24", "wochen"),
            Kette("DUERRE_US", "mais", 1, Evidenz.MAESSIG, "cornejo26", "saison", "ZC=F"),
            Kette("DUERRE_US", "soja", 1, Evidenz.MAESSIG, "cornejo26", "saison", "ZS=F"),
            Kette("DUERRE_US", "weizen", 1, Evidenz.SCHWACH, "brooks14", "saison", "ZW=F"),
            Kette("KAUB_NIEDRIG", "industrie_de", -1, Evidenz.STARK, "kiel2155", "wochen"),
            Kette("KAUB_NIEDRIG", "fracht_rhein", 1, Evidenz.MAESSIG, "kiel2155", "tage"),
            Kette("KAUB_NIEDRIG", "basf", -1, Evidenz.MAESSIG, "basf18", "wochen", "BAS.DE"),
        )

    // Affected countries per signal (IMF F&D 2016 for ENSO: short-term output loss or gain)
    val LAENDER = listOf(
        Laender("ENSO_NINO", listOf("USA", "ARG", "CAN", "MEX"), listOf("AUS", "CHL", "IND", "IDN", "JPN", "NZL", "ZAF", "PER"), "iwf16"),
        Laender("ENSO_NINA", emptyList(), listOf("ARG"), "dialogue23"),
    )

    // Order of the signals in the overview
    val SIGNALE = listOf("ENSO_NINO", "ENSO_NINA", "NAO_NEG", "NAO_POS", "ATL_WARM", "DUERRE_US", "KAUB_NIEDRIG")

    fun causalChains(signal: String): List<Kette> = KETTEN.filter { it.signal == signal }

    // Active signals from the metrics of the climate statement. ensoPhase: +1 El Nino, -1 La Nina (ongoing or possible), monat: 1 to 12.
    // A signal outside its season does not count as active.
    fun activeChains(k: List<Lagebild.Kennzahl>, ensoPhase: Int, monat: Int): List<String> {
        fun w(s: String) = k.firstOrNull { it.schluessel == s }?.wert
        val aus = ArrayList<String>()
        if (ensoPhase > 0) aus += "ENSO_NINO"
        if (ensoPhase < 0) aus += "ENSO_NINA"
        val kalt = listOfNotNull(w("K_NAO"), w("K_AO"))
        if (monat in WINTER) {
            if (kalt.any { it <= -1.0 }) aus += "NAO_NEG"
            if (kalt.any { it >= 1.0 }) aus += "NAO_POS"
        }
        val sturm = (w("K_STURM") ?: 0.0) >= 1.0
        val warm = (w("K_NATL") ?: 0.0) >= 0.5
        if (monat in HURRIKAN && (sturm || warm)) aus += "ATL_WARM"
        if (monat in ANBAU_USA && (w("K_DUERRE") ?: 0.0) >= SCHWELLE_DUERRE) aus += "DUERRE_US"
        if ((w("K_KAUB") ?: Double.MAX_VALUE) <= KAUB_HALB) aus += "KAUB_NIEDRIG"
        return SIGNALE.filter { it in aus }
    }

    // ---- Measurement of the historical reaction -----------------------------------------------------------------

    // Event months of an index: month number (year * 12 + month - 1) of the first month of every run of at least `mind`
    // months with a value from `schwelle` (richtung +1) or down to -schwelle (richtung -1). Missing months end the run.
    fun eventList(index: List<Pair<Int, Double>>, richtung: Int, schwelle: Double, mind: Int): List<Int> {
        val aus = ArrayList<Int>()
        var start = -1
        var letzt = -10
        var laenge = 0
        for ((m, w) in index.sortedBy { it.first }) {
            val erfuellt = if (richtung > 0) w >= schwelle else w <= -schwelle
            if (!erfuellt) { start = -1; laenge = 0; letzt = -10; continue }
            if (start >= 0 && m == letzt + 1) laenge++ else { start = m; laenge = 1 }
            letzt = m
            if (laenge == mind) aus += start
        }
        return aus
    }

    // n events, mittel/median/min/max: return in percent over `horizont` months from the end of the start month; positiv:
    // number of events in the plus; basis: mean return over the same period from all months of the series
    class Messung(
        val n: Int, val mittel: Double, val median: Double, val min: Double, val max: Double, val positiv: Int, val basis: Double,
        val horizont: Int, val vonJahr: Int,
    )

    fun measureUp(starts: List<Int>, enden: List<Pair<Int, Double>>, horizont: Int): Messung? {
        if (enden.size < horizont + 2 || horizont < 1) return null
        val kurs = enden.toMap()
        fun yieldOf(m: Int): Double? {
            val a = kurs[m] ?: return null
            val b = kurs[m + horizont] ?: return null
            return if (a > 0 && b > 0) (b / a - 1) * 100 else null
        }
        val r = starts.mapNotNull { yieldOf(it) }.sorted()
        if (r.isEmpty()) return null
        val alle = enden.mapNotNull { yieldOf(it.first) }
        val median = if (r.size % 2 == 1) r[r.size / 2] else (r[r.size / 2 - 1] + r[r.size / 2]) / 2
        return Messung(r.size, r.average(), median, r.first(), r.last(), r.count { it > 0 }, if (alle.isEmpty()) 0.0 else alle.average(), horizont, enden.first().first / 12)
    }

    enum class Urteil { BESTAETIGT, WIDERSPRICHT, UNKLAR, ZU_WENIG }

    const val MIND_FAELLE = 5

    // Does the measurement match the direction of the chain? Measured against the base, and the majority of events must move along.
    fun verdictOf(m: Messung?, richtung: Int): Urteil {
        if (m == null || m.n < MIND_FAELLE) return Urteil.ZU_WENIG
        if (richtung == 0) return Urteil.UNKLAR
        val diff = (m.mittel - m.basis) * richtung
        val anteil = m.positiv.toDouble() / m.n
        val mehrheit = if (richtung > 0) anteil >= 0.6 else anteil <= 0.4
        return when {
            diff > 0 && mehrheit -> Urteil.BESTAETIGT
            diff < 0 -> Urteil.WIDERSPRICHT
            else -> Urteil.UNKLAR
        }
    }

    // Month number and value of the three-month series RONI (season DJF belongs to January, NDJ to December)
    private val SAISONEN = listOf("DJF", "JFM", "FMA", "MAM", "AMJ", "MJJ", "JJA", "JAS", "ASO", "SON", "OND", "NDJ")
    fun ensoMonths(punkte: List<Enso.Punkt>): List<Pair<Int, Double>> =
        punkte.mapNotNull { p -> SAISONEN.indexOf(p.saison).takeIf { it >= 0 }?.let { (p.jahr * 12 + it) to p.wert } }

    // Month number and value of a series of the climate data
    fun monthsOf(r: Reihe): List<Pair<Int, Double>> = r.punkte.map { p -> LocalDate.ofEpochDay(p.t.toLong()).let { (it.year * 12 + it.monthValue - 1) to p.wert } }

    // Last price per month (without the incomplete one) from days since 1970 and prices
    fun monthEndValues(tage: LongArray, kurs: DoubleArray): List<Pair<Int, Double>> = Kursmuster.monthEndValues(tage, kurs)

    const val RONI_MIND = 5

    // Evidence for the chains: key to name and address (null: no address); the name is in the language of the source
    val BELEGE: Map<String, Pair<String, String?>> = mapOf(
        "iwf16" to ("IWF Finance & Development 2016" to "https://www.imf.org/external/pubs/ft/fandd/2016/03/cashin.htm"),
        "ezb23" to ("EZB Wirtschaftsbericht 6/2023" to "https://www.ecb.europa.eu/press/economic-bulletin/focus/2023/html/ecb.ebbox202306_01~36e78cc75e.en.html"),
        "bde24" to ("Banco de España WP 2432" to "https://www.bde.es/wbe/en/publicaciones/analisis-economico-investigacion/documentos-trabajo/el-nino-and-la-nina-revisiting-the-impact-on-food-commodity-prices-and-euro-area-consumer-prices.html"),
        "mcdermott22" to ("Scientific Reports 2022, Kakao in Ghana" to "https://www.nature.com/articles/s41598-022-22967-7"),
        "dialogue23" to ("Dialogue Earth 2023, Argentinien" to "https://dialogue.earth/en/climate/370215-la-nina-ends-but-drought-exposes-deeper-problems-for-argentina/"),
        "seafood26" to ("SeafoodSource, Peru Anchovis" to "https://www.seafoodsource.com/news/supply-trade/peru-extends-anchovy-fishing-suspension-again-threatening-global-fishmeal-supply"),
        "noaa_aoml" to ("NOAA AOML" to "https://www.aoml.noaa.gov/how-does-el-nino-impact-atlantic-hurricane-season/"),
        "erl19" to ("Environmental Research Letters 2019" to "https://physicsworld.com/a/best-predictions-of-winter-gas-demand-are-written-on-the-wind"),
        "eia_golf" to ("EIA, Golf von Mexiko" to "https://www.eia.gov/todayinenergy/detail.php?id=37212"),
        "munichre25" to ("Munich Re, Bilanz 2025" to "https://www.munichre.com/en/company/media-relations/media-information-and-corporate-news/media-information/2026/natural-disaster-figures-2025.en.html"),
        "oj24" to ("BNN Bloomberg 2024, Orangensaft" to "https://bnnbloomberg.ca/investing/commodities/2024/10/14/orange-juice-climbs-as-hurricane-milton-shrinks-florida-crop"),
        "cornejo26" to ("Cornejo u. a. 2026, Mais und Soja" to null),
        "brooks14" to ("Brooks und Mattos 2014" to "https://ageconsearch.umn.edu/record/285821"),
        "kiel2155" to ("Kiel Institut WP 2155" to "https://www.ifw-kiel.de/fileadmin/Dateiverwaltung/IfW-Publications/fis-import/859784e9-2447-4878-87b9-4014cb0d356a-KWP_2155_low_water_econ_activity.pdf"),
        "basf18" to ("BASF 2018" to "https://www.basf.com/global/en/media/news-releases/2018/08/p-18-287"),
        "ohne" to ("" to null),
    )

    // Sources of the numbers (appendix at the end of the page): name and address
    val DATEN_QUELLEN: List<Pair<String, String>> = listOf(
        "NOAA CPC" to "https://www.cpc.ncep.noaa.gov/",
        "NOAA NCEI" to "https://www.ncei.noaa.gov/",
        "NOAA NHC" to "https://www.nhc.noaa.gov/",
        "US Drought Monitor, NDMC" to "https://droughtmonitor.unl.edu",
        "PEGELONLINE (dl-de/zero-2.0)" to "https://www.pegelonline.wsv.de/",
    )
}
