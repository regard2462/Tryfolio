package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

// Market curves (since 5.91): US Treasury yield curve (CSV from the US Treasury, the same one as for the
// early warning signals) and the euro area AAA government bonds (ECB, dataset YC, spot rates), plus the curve of the
// VIX indices from one day to one year. Since 5.94 also the curve of German federal securities (Deutsche Bundesbank,
// term structure per Svensson, daily values). Per curve today, one month ago and one year ago.
// Normally the yield curve rises with maturity. Flat means: short and long rates are nearly equal. Inverted
// means: short maturities yield more than ten years, which preceded many recessions in the US.
object Marktkurven {

    // Maturity in calendar days and value (rate in percent or VIX level).
    @Serializable
    data class Punkt(val tage: Int, val wert: Double)

    // Curve of one day (days since 1970), points sorted by maturity.
    @Serializable
    data class Kurve(val tag: Long, val punkte: List<Punkt>) {
        fun valueFor(tage: Int): Double? = punkte.firstOrNull { it.tage == tage }?.wert
    }

    // Today, one month ago and one year ago; if a reference date is missing, it stays empty.
    @Serializable
    data class Vergleich(val heute: Kurve, val monat: Kurve? = null, val jahr: Kurve? = null)

    // Cached state of both yield curves.
    @Serializable
    // laender: further countries (0.82) by issuer code, only the latest curve per country; old files without the field read as empty.
    data class Zinskurven(
        val abgerufen: Long = 0L, val usa: Vergleich? = null, val euro: Vergleich? = null, val deutschland: Vergleich? = null,
        val laender: Map<String, Vergleich> = emptyMap(),
    )

    enum class Form { NORMAL, FLACH, INVERS }

    enum class VixForm { CONTANGO, FLACH, BACKWARDATION }

    private const val TAG = 86_400_000L
    const val ZEHN_JAHRE = 3650

    // Below this spread (percentage points) between ten years and the highest short maturity the curve counts as flat.
    const val FLACH_GRENZE = 0.25

    private val json = Json { ignoreUnknownKeys = true }

    fun monthsOf(m: Double): Int = (m * 30.4375).roundToInt()
    fun yearsOf(j: Int): Int = j * 365

    // Maturity from strings like „3 Mo“, „1.5 Month“, „10 Yr“ (US Treasury) or „SR_6M“, „SR_10Y“ (ECB).
    fun durationOf(text: String): Int? {
        val t = text.trim().trim('"').lowercase().removePrefix("sr_")
        val m = Regex("""^(\d+(?:\.\d+)?)\s*(mo|month|months|m|yr|year|years|y)$""").matchEntire(t) ?: return null
        val n = m.groupValues[1].toDoubleOrNull() ?: return null
        return if (m.groupValues[2].startsWith("y")) (n * 365).roundToInt() else monthsOf(n)
    }

    // All maturities per day from the US Treasury CSV (date MM/DD/YYYY), oldest first. Empty
    // fields are missing from the curve.
    fun treasuryCurves(csv: String): List<Kurve> {
        val zeilen = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (zeilen.isEmpty()) return emptyList()
        val kopf = zeilen[0].split(',').map { it.trim().trim('"') }
        val spalten = kopf.mapIndexedNotNull { i, k -> if (i == 0) null else durationOf(k)?.let { i to it } }
        if (spalten.isEmpty()) return emptyList()
        return zeilen.drop(1).mapNotNull { z ->
            val f = z.split(',')
            val d = Regex("""^(\d{2})/(\d{2})/(\d{4})$""").matchEntire(f.getOrNull(0)?.trim()?.trim('"').orEmpty()) ?: return@mapNotNull null
            val tag = Math.floorDiv(BrokerExport.timeOf("${d.groupValues[3]}-${d.groupValues[1]}-${d.groupValues[2]}"), TAG)
            val punkte = spalten.mapNotNull { (i, tage) -> f.getOrNull(i)?.trim()?.trim('"')?.toDoubleOrNull()?.let { Punkt(tage, it) } }
                .sortedBy { it.tage }
            if (punkte.isEmpty()) null else Kurve(tag, punkte)
        }.sortedBy { it.tag }.distinctBy { it.tag }
    }

    val EZB_LAUFZEITEN = listOf("3M", "6M", "1Y", "2Y", "3Y", "5Y", "7Y", "10Y", "20Y", "30Y")

    // One query for all maturities from start (YYYY-MM-DD), data only without description.
    fun ecbCurveUrl(start: String): String =
        "https://data-api.ecb.europa.eu/service/data/YC/B.U2.EUR.4F.G_N_A.SV_C_YM." +
            EZB_LAUFZEITEN.joinToString("+") { "SR_$it" } + "?format=csvdata&detail=dataonly&startPeriod=$start"

    // Curves per day from the ECB CSV (one row per maturity and day), oldest first.
    fun ecbCurves(csv: String): List<Kurve> {
        val zeilen = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (zeilen.size < 2) return emptyList()
        val kopf = zeilen[0].split(',').map { it.trim().trim('"') }
        val iArt = kopf.indexOf("DATA_TYPE_FM"); val iZeit = kopf.indexOf("TIME_PERIOD"); val iWert = kopf.indexOf("OBS_VALUE")
        val iSchluessel = kopf.indexOf("KEY")
        if (iZeit < 0 || iWert < 0 || (iArt < 0 && iSchluessel < 0)) return emptyList()
        val jeTag = HashMap<Long, MutableList<Punkt>>()
        for (z in zeilen.drop(1)) {
            val f = z.split(',')
            val art = if (iArt >= 0) f.getOrNull(iArt) else f.getOrNull(iSchluessel)?.substringAfterLast('.')
            val tage = art?.let { durationOf(it) } ?: continue
            val datum = f.getOrNull(iZeit)?.trim()?.trim('"') ?: continue
            if (!Regex("""^\d{4}-\d{2}-\d{2}$""").matches(datum)) continue
            val wert = f.getOrNull(iWert)?.trim()?.trim('"')?.toDoubleOrNull() ?: continue
            jeTag.getOrPut(Math.floorDiv(BrokerExport.timeOf(datum), TAG)) { ArrayList() } += Punkt(tage, wert)
        }
        return jeTag.map { (tag, p) -> Kurve(tag, p.distinctBy { it.tage }.sortedBy { it.tage }) }.sortedBy { it.tag }
    }

    // Residual maturities of the Bundesbank series in years (series keys R01XX to R30XX)
    val BUNDESBANK_JAHRE = listOf(1, 2, 3, 5, 7, 10, 20, 30)

    // Term structure of listed German federal securities (Svensson, daily values), all maturities in one query from
    // start (YYYY-MM-DD). The statistics API uses a certificate chain that every Android from 7 on knows.
    fun bundesbankUrl(start: String): String =
        "https://api.statistiken.bundesbank.de/rest/data/BBSIS/D.I.ZST.ZI.EUR.S1311.B.A604." +
            BUNDESBANK_JAHRE.joinToString("+") { "R%02dXX".format(it) } + ".R.A.A._Z._Z.A?format=csv&lang=en&startPeriod=$start"

    // Curves per day from the Bundesbank CSV: header with the series keys (per series one value and one
    // FLAGS column), then metadata and one row per calendar day; „.“ means no value (weekend, holiday).
    fun bundesbankCurves(csv: String): List<Kurve> {
        val zeilen = csv.trimStart('\uFEFF').lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val kopf = zeilen.firstOrNull()?.split(',')?.map { it.trim().trim('"') } ?: return emptyList()
        val spalten = kopf.mapIndexedNotNull { i, k ->
            if (k.endsWith("_FLAGS")) null else Regex("""\.R(\d{2})XX\.""").find(k)?.groupValues?.get(1)?.toIntOrNull()?.let { i to yearsOf(it) }
        }
        if (spalten.isEmpty()) return emptyList()
        return zeilen.drop(1).mapNotNull { z ->
            val f = z.split(',')
            val datum = f.getOrNull(0)?.trim()?.trim('"').orEmpty()
            if (!Regex("""^\d{4}-\d{2}-\d{2}$""").matches(datum)) return@mapNotNull null
            val punkte = spalten.mapNotNull { (i, tage) -> f.getOrNull(i)?.trim()?.trim('"')?.toDoubleOrNull()?.let { Punkt(tage, it) } }.sortedBy { it.tage }
            if (punkte.isEmpty()) null else Kurve(Math.floorDiv(BrokerExport.timeOf(datum), TAG), punkte)
        }.sortedBy { it.tag }.distinctBy { it.tag }
    }

    // ---- Further countries (0.82): free daily sources of the central banks, one curve per country with fixed tenor points

    // Countries with their own full curve (issuer codes); the other EU countries come as ECB monthly value (monthlyCurve)
    val TAEGLICH = listOf("GB", "CA", "JP", "NO", "CH")

    // A daily curve or a monthly value older than this many days (days from the first of the month) counts as missing
    const val ALTER_TAEGLICH = 10L
    const val ALTER_MONAT = 100L

    // Maximum age per issuer: SNB rendeiduebd is published once a month (daily values up to month end, curve 1Y to 30Y)
    fun maxCurveAge(code: String, taeglich: Boolean): Long =
        if (code == "CH" || !taeglich) ALTER_MONAT else ALTER_TAEGLICH

    fun isOutdated(v: Vergleich?, heuteTag: Long, maxTage: Long): Boolean = v == null || heuteTag - v.heute.tag > maxTage

    private val MONATE_EN = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    private fun tagOf(j: Int, m: Int, t: Int): Long? = runCatching { java.time.LocalDate.of(j, m, t).toEpochDay() }.getOrNull()

    private fun curvesPerDay(map: Map<Long, List<Punkt>>): List<Kurve> =
        map.map { (tag, p) -> Kurve(tag, p.distinctBy { it.tage }.sortedBy { it.tage }) }.filter { it.punkte.isNotEmpty() }.sortedBy { it.tag }

    // Latest curve with at least two points, without comparison days
    fun todayComparison(kurven: List<Kurve>): Vergleich? = kurven.filter { it.punkte.size >= 2 }.maxByOrNull { it.tag }?.let { Vergleich(it) }

    // Bank of England, IADB database: par yields of British government bonds (gilts) for 5, 10 and 20 years, daily values
    val BOE_REIHEN = mapOf("IUDSNPY" to 5, "IUDMNPY" to 10, "IUDLNPY" to 20)

    fun boeUrl(ab: java.time.LocalDate): String =
        "https://www.bankofengland.co.uk/boeapps/database/_iadb-fromshowcolumns.asp?csv.x=yes&Datefrom=" +
            "%02d/%s/%d".format(ab.dayOfMonth, MONATE_EN[ab.monthValue - 1], ab.year) +
            "&Dateto=now&SeriesCodes=" + BOE_REIHEN.keys.joinToString(",") + "&CSVF=TN&UsingCodes=Y&VPD=Y&VFD=N"

    // CSV: header "DATE,IUDSNPY,...", then "18 Nov 2026,4.92,5.27,5.56"
    fun boeCurves(csv: String): List<Kurve> {
        val zeilen = csv.trimStart('\uFEFF').lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val kopf = zeilen.firstOrNull()?.split(',')?.map { it.trim().trim('"') } ?: return emptyList()
        val spalten = kopf.mapIndexedNotNull { i, k -> BOE_REIHEN[k]?.let { i to yearsOf(it) } }
        if (spalten.isEmpty()) return emptyList()
        val aus = HashMap<Long, List<Punkt>>()
        for (z in zeilen.drop(1)) {
            val f = z.split(',')
            val d = Regex("""^(\d{1,2}) ([A-Za-z]{3}) (\d{4})$""").matchEntire(f.getOrNull(0)?.trim()?.trim('"').orEmpty()) ?: continue
            val m = MONATE_EN.indexOfFirst { it.equals(d.groupValues[2], true) } + 1
            if (m == 0) continue
            val tag = tagOf(d.groupValues[3].toInt(), m, d.groupValues[1].toInt()) ?: continue
            val p = spalten.mapNotNull { (i, tage) -> f.getOrNull(i)?.trim()?.trim('"')?.toDoubleOrNull()?.let { Punkt(tage, it) } }
            if (p.isNotEmpty()) aus[tag] = p
        }
        return curvesPerDay(aus)
    }

    // Bank of Canada, Valet API: benchmark bond yields for 2, 3, 5, 7 and 10 years, daily values
    val BOC_REIHEN = mapOf("BD.CDN.2YR.DQ.YLD" to 2, "BD.CDN.3YR.DQ.YLD" to 3, "BD.CDN.5YR.DQ.YLD" to 5, "BD.CDN.7YR.DQ.YLD" to 7, "BD.CDN.10YR.DQ.YLD" to 10)

    fun bocUrl(ab: java.time.LocalDate): String =
        "https://www.bankofcanada.ca/valet/observations/group/bond_yields_benchmark/json?start_date=$ab"

    // JSON: "observations" with one day each ("d") and per series {"v": "3.30"}, order of days does not matter
    fun bocCurves(text: String): List<Kurve> {
        val obs = runCatching { json.parseToJsonElement(text).jsonObject["observations"]?.jsonArray }.getOrNull() ?: return emptyList()
        val aus = HashMap<Long, List<Punkt>>()
        for (o in obs) {
            val ob = o as? JsonObject ?: continue
            val d = Regex("""^(\d{4})-(\d{2})-(\d{2})$""").matchEntire(ob["d"]?.jsonPrimitive?.contentOrNull.orEmpty()) ?: continue
            val tag = tagOf(d.groupValues[1].toInt(), d.groupValues[2].toInt(), d.groupValues[3].toInt()) ?: continue
            val p = BOC_REIHEN.mapNotNull { (k, j) ->
                (ob[k] as? JsonObject)?.get("v")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.let { Punkt(yearsOf(j), it) }
            }
            if (p.isNotEmpty()) aus[tag] = p
        }
        return curvesPerDay(aus)
    }

    // Japanese Ministry of Finance: yields of Japanese government bonds, file of the current month (tenor points 1 to 40 years)
    const val JP_ADRESSE = "https://www.mof.go.jp/english/policy/jgbs/reference/interest_rate/jgbcme.csv"

    // CSV: title line, header "Date,1Y,2Y,...", then "2026/11/19,1.659,..."; "-" means no value, there is a note at the end
    fun jpCurves(csv: String): List<Kurve> {
        val zeilen = csv.trimStart('\uFEFF').lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val ki = zeilen.indexOfFirst { it.startsWith("Date,") }
        if (ki < 0) return emptyList()
        val spalten = zeilen[ki].split(',').mapIndexedNotNull { i, k ->
            Regex("""^(\d{1,2})Y$""").matchEntire(k.trim())?.groupValues?.get(1)?.toIntOrNull()?.let { i to yearsOf(it) }
        }
        val aus = HashMap<Long, List<Punkt>>()
        for (z in zeilen.drop(ki + 1)) {
            val f = z.split(',')
            val d = Regex("""^(\d{4})/(\d{1,2})/(\d{1,2})$""").matchEntire(f.getOrNull(0)?.trim().orEmpty()) ?: continue
            val tag = tagOf(d.groupValues[1].toInt(), d.groupValues[2].toInt(), d.groupValues[3].toInt()) ?: continue
            val p = spalten.mapNotNull { (i, tage) -> f.getOrNull(i)?.trim()?.toDoubleOrNull()?.let { Punkt(tage, it) } }
            if (p.isNotEmpty()) aus[tag] = p
        }
        return curvesPerDay(aus)
    }

    // Norges Bank: yields of Norwegian government bonds (GBON) for 3, 5, 7 and 10 years, business days
    fun norgesBankUrl(ab: java.time.LocalDate): String =
        "https://data.norges-bank.no/api/data/GOVT_GENERIC_RATES/B.3Y+5Y+7Y+10Y.GBON.R?format=sdmx-csv&startPeriod=$ab"

    // CSV: header with TENOR, TIME_PERIOD, OBS_VALUE (column names with description), one row per maturity and day
    fun norgesBankCurves(csv: String): List<Kurve> {
        val zeilen = csv.trimStart('\uFEFF').lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val kopf = zeilen.firstOrNull()?.split(',')?.map { it.trim().trim('"') } ?: return emptyList()
        val iL = kopf.indexOfFirst { it.startsWith("TENOR") }
        val iT = kopf.indexOfFirst { it.startsWith("TIME_PERIOD") }
        val iW = kopf.indexOfFirst { it.startsWith("OBS_VALUE") }
        if (iL < 0 || iT < 0 || iW < 0) return emptyList()
        val aus = HashMap<Long, MutableList<Punkt>>()
        for (z in zeilen.drop(1)) {
            val f = z.split(',')
            val j = Regex("""^(\d{1,2})Y""").find(f.getOrNull(iL)?.trim().orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val d = Regex("""^(\d{4})-(\d{2})-(\d{2})$""").matchEntire(f.getOrNull(iT)?.trim().orEmpty()) ?: continue
            val tag = tagOf(d.groupValues[1].toInt(), d.groupValues[2].toInt(), d.groupValues[3].toInt()) ?: continue
            val w = f.getOrNull(iW)?.trim()?.toDoubleOrNull() ?: continue
            aus.getOrPut(tag) { ArrayList() } += Punkt(yearsOf(j), w)
        }
        return curvesPerDay(aus)
    }

    // ECB, dataset IRS: monthly value of the ten-year government bond yield per EU country, currency open (euro and national currency)
    const val EZB_MONAT_ADRESSE = "https://data-api.ecb.europa.eu/service/data/IRS/M..L.L40.CI.0000..N.Z?lastNObservations=1&detail=dataonly&format=csvdata"

    // One tenor point at ten years, day = first of the month; without a month no curve
    fun monthlyCurve(r: LaenderMarkt.Rendite): Vergleich? {
        val m = r.monat ?: return null
        if (!r.wert.isFinite()) return null
        return Vergleich(Kurve(m.atDay(1).toEpochDay(), listOf(Punkt(ZEHN_JAHRE, r.wert))))
    }

    // Latest curve and the last curves on or before 30 and 365 days before it. If the nearest earlier curve is
    // more than ten days before the reference date, it is missing.
    fun comparisonOf(kurven: List<Kurve>): Vergleich? {
        val sortiert = kurven.filter { it.punkte.size >= 2 }.sortedBy { it.tag }
        val heute = sortiert.lastOrNull() ?: return null
        fun am(ziel: Long) = sortiert.lastOrNull { it.tag <= ziel }?.takeIf { ziel - it.tag <= 10 }
        return Vergleich(heute, am(heute.tag - 30), am(heute.tag - 365))
    }

    // Short maturities up to two years.
    private fun shortEndPoints(k: Kurve) = k.punkte.filter { it.tage <= 730 }

    // Shape of the curve from the spread between ten years and the highest short maturity (up to two years).
    fun displayForm(k: Kurve): Form? {
        val zehn = k.valueFor(ZEHN_JAHRE) ?: return null
        val hoechste = shortEndPoints(k).maxOfOrNull { it.wert } ?: return null
        val abstand = zehn - hoechste
        return when {
            abstand < 0 -> Form.INVERS
            abstand < FLACH_GRENZE -> Form.FLACH
            else -> Form.NORMAL
        }
    }

    // Short maturities (up to two years) that yield more than ten years.
    fun invertedPoints(k: Kurve): List<Punkt> {
        val zehn = k.valueFor(ZEHN_JAHRE) ?: return emptyList()
        return shortEndPoints(k).filter { it.wert > zehn }
    }

    // Ten years minus the shortest maturity from three months, in percentage points.
    fun gapOf(k: Kurve): Pair<Int, Double>? {
        val zehn = k.valueFor(ZEHN_JAHRE) ?: return null
        val kurz = k.punkte.filter { it.tage >= monthsOf(3.0) && it.tage < ZEHN_JAHRE }.minByOrNull { it.tage } ?: return null
        return kurz.tage to zehn - kurz.wert
    }

    fun readFrom(text: String): Zinskurven? = runCatching { json.decodeFromString(Zinskurven.serializer(), text) }.getOrNull()
    fun writeOut(z: Zinskurven): String = json.encodeToString(Zinskurven.serializer(), z)

    // VIX curve

    // Yahoo symbols of the VIX indices with their maturity in days.
    val VIX_INDIZES = listOf("^VIX1D" to 1, "^VIX9D" to 9, "^VIX" to 30, "^VIX3M" to 93, "^VIX6M" to 183, "^VIX1Y" to 365)

    // Curve today (last close per index, at most five days old) and one month ago (last close on or
    // before 30 days before the latest price, at most seven days earlier). reihen: per symbol (time in ms, level),
    // oldest first.
    fun vixCurves(reihen: Map<String, List<Pair<Long, Double>>>): Pair<Kurve, Kurve?>? {
        val letzte = reihen.values.mapNotNull { it.lastOrNull()?.first }.maxOrNull() ?: return null
        val heute = Kurve(Math.floorDiv(letzte, TAG), VIX_INDIZES.mapNotNull { (s, tage) ->
            reihen[s]?.lastOrNull { it.second > 0 }?.takeIf { letzte - it.first <= 5 * TAG }?.let { Punkt(tage, it.second) }
        })
        if (heute.punkte.size < 2) return null
        val ziel = letzte - 30 * TAG
        val monat = Kurve(Math.floorDiv(ziel, TAG), VIX_INDIZES.mapNotNull { (s, tage) ->
            reihen[s]?.lastOrNull { it.first <= ziel && it.second > 0 }?.takeIf { ziel - it.first <= 7 * TAG }?.let { Punkt(tage, it.second) }
        })
        return heute to monat.takeIf { it.punkte.size >= 2 }
    }

    // VIX to VIX3M as in the early warning signals: above 1 the curve falls (backwardation, acute fear), from 0.95 it is
    // flat, otherwise it rises (contango, the normal case). Without one of the two: shortest against longest maturity.
    fun vixForm(k: Kurve): VixForm? {
        val kurz = k.valueFor(30) ?: k.punkte.firstOrNull()?.wert ?: return null
        val lang = k.valueFor(93) ?: k.punkte.lastOrNull()?.wert ?: return null
        if (lang <= 0 || k.punkte.size < 2) return null
        val q = kurz / lang
        return when {
            q > 1.0 -> VixForm.BACKWARDATION
            q >= 0.95 -> VixForm.FLACH
            else -> VixForm.CONTANGO
        }
    }
}
