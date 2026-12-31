package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate

// Early signals from public data (since 5.92): inventories of oil and gas, initial claims for
// unemployment benefits, air passengers and drought in the US, with a key also the EU gas storage. Each signal
// gets a traffic light that shows how unusual the level is: green within the usual range, yellow clearly
// deviating, red outside what occurred at the same time of year in the last five years. Whether a signal
// is already priced in is estimated since 5.92 by engine/Eingepreist.kt from history (section „Im Preis“ below).
object Fruehindikatoren {

    const val ROHOEL = "rohoel"
    const val BENZIN = "benzin"
    const val DESTILLAT = "destillat"
    const val CUSHING = "cushing"
    const val SPR = "spr"
    const val GAS_US = "gas_us"
    const val GAS_EU = "gas_eu"
    const val ERSTANTRAEGE = "erstantraege"
    const val FLUGGAESTE = "fluggaeste"
    const val DUERRE = "duerre"

    // order in the section „Fruehe Signale“ (early signals) of the markets
    val AUSBLICK = listOf(ROHOEL, GAS_US, GAS_EU, ERSTANTRAEGE, FLUGGAESTE, DUERRE)

    // order of the inventories on the oil page
    val OEL = listOf(ROHOEL, CUSHING, BENZIN, DESTILLAT)

    // weekly series of the EIA (Energy Information Administration): series ID and area of the address.
    val EIA = mapOf(
        ROHOEL to "WCESTUS1", // crude oil without the strategic reserve, thousand barrels
        BENZIN to "WGTSTUS1",
        DESTILLAT to "WDISTUS1", // diesel and heating oil
        CUSHING to "W_EPC0_SAX_YCUOK_MBBL", // storage site Cushing (Oklahoma), delivery point of the WTI contract
        SPR to "WCSSTUS1", // strategic reserve
        GAS_US to "NW2_EPG0_SWO_R48_BCF", // working gas in the lower 48 states, billion cubic feet
    )

    fun eiaUrl(reihe: String): String =
        "https://www.eia.gov/dnav/" + (if (reihe.startsWith("NW")) "ng" else "pet") + "/hist_xls/${reihe}w.xls"

    // initial claims for unemployment benefits (US Department of Labor), seasonally adjusted, via FRED.
    // Fetch with the app's ID.
    fun fredUrl(von: LocalDate, reihe: String = "ICSA") = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=$reihe&cosd=$von"

    // air passengers at the TSA checkpoints, one page per year (the current one without a year number).
    fun tsaUrl(jahr: Int?) = "https://www.tsa.gov/travel/passenger-volumes" + (jahr?.let { "/$it" } ?: "")

    // share of the US area (without Alaska and Hawaii) in drought (level D1 to D4), weekly.
    fun droughtUrl(von: LocalDate, bis: LocalDate): String {
        fun us(d: LocalDate) = "${d.monthValue}/${d.dayOfMonth}/${d.year}"
        return "https://usdmdataservices.unl.edu/api/USStatistics/GetDroughtSeverityStatisticsByAreaPercent" +
            "?aoi=us&startdate=${us(von)}&enddate=${us(bis)}&statisticsType=1"
    }

    // EU gas storage (GIE AGSI+), only with your own free key: without a date the last 30 gas days,
    // with a date exactly that day.
    fun agsiUrl(datum: LocalDate? = null) = "https://agsi.gie.eu/api?type=eu" + (datum?.let { "&date=$it" } ?: "")

    // ------------------------------------------------------------ Classification

    enum class Lage { DARUNTER, KNAPP, UEBLICH, REICHLICH, DARUEBER }

    // range of the same time of year in previous years: smallest, largest and mean value, number of years.
    data class Band(val min: Double, val max: Double, val schnitt: Double, val jahre: Int)

    // A signal. wert in the source's unit, stand as day since 1970. abweichung: for inventories against the
    // five-year average (in % or, for shares, in points), for initial claims the rise above the year's low in %,
    // for air passengers the change from the previous year in %. aenderung: versus the previous week, in the unit of wert.
    data class Signal(
        val schluessel: String,
        val ampel: Fruehwarnung.Ampel,
        val wert: Double,
        val stand: Long,
        val abweichung: Double?,
        val aenderung: Double? = null,
        val band: Band? = null,
        val lage: Lage? = null,
    )

    // values of previous years around the same calendar day: per year the nearest point at most toleranz days away.
    // At least three years, otherwise null.
    fun band(reihe: List<Pair<Long, Double>>, jahre: Int = 5, toleranz: Int = 4): Band? {
        val letzter = reihe.lastOrNull() ?: return null
        val tag = LocalDate.ofEpochDay(letzter.first)
        val werte = (1..jahre).mapNotNull { j ->
            val ziel = tag.minusYears(j.toLong()).toEpochDay()
            reihe.filter { kotlin.math.abs(it.first - ziel) <= toleranz }.minByOrNull { kotlin.math.abs(it.first - ziel) }?.second
        }
        if (werte.size < 3) return null
        return Band(werte.min(), werte.max(), werte.average(), werte.size)
    }

    // ISO calendar week: week year and number. The week begins on Monday, week 1 contains the first Thursday; around the
    // turn of the year a day belongs to the neighboring year (2021-01-01 is in week 53 of 2020, 2024-12-30 in week 1 of 2025).
    data class Woche(val jahr: Int, val nummer: Int)

    // Computed by hand (without IsoFields, which the iOS replacement for java.time does not know): the Thursday of the week determines the week year,
    // the number follows from its day in the year.
    fun weekOf(tag: Long): Woche {
        val donnerstag = LocalDate.ofEpochDay(tag + 4 - LocalDate.ofEpochDay(tag).dayOfWeek.value)
        return Woche(donnerstag.year, (donnerstag.dayOfYear - 1) / 7 + 1)
    }

    // number of weeks of a week year, 52 or 53 (December 28 is always in the last week)
    fun weeksInYear(jahr: Int): Int = weekOf(LocalDate.of(jahr, 12, 28).toEpochDay()).nummer

    // the same calendar week j years earlier. If that year has no week 53, its week 52 applies, which is closest to the turn of the year.
    fun previousYearWeek(w: Woche, j: Int): Woche {
        val y = w.jahr - j
        return Woche(y, minOf(w.nummer, weeksInYear(y)))
    }

    // level per calendar week; with several points in one week the last one applies. reihe ascending by day.
    fun valuesPerWeek(reihe: List<Pair<Long, Double>>): Map<Woche, Double> {
        val m = HashMap<Woche, Double>()
        for ((t, v) in reihe) m[weekOf(t)] = v
        return m
    }

    // like band, but by calendar week instead of calendar day: per previous year the level of the same ISO week (see previousYearWeek). The
    // EIA weekly series always carry the Friday's date; this way the row compares week with week, also across the turn of the year.
    // At least three years, otherwise null.
    fun weeklyBand(reihe: List<Pair<Long, Double>>, jahre: Int = 5): Band? {
        val letzter = reihe.lastOrNull() ?: return null
        val je = valuesPerWeek(reihe)
        val w = weekOf(letzter.first)
        val werte = (1..jahre).mapNotNull { j -> je[previousYearWeek(w, j)] }
        if (werte.size < 3) return null
        return Band(werte.min(), werte.max(), werte.average(), werte.size)
    }

    // inventory against previous years. punkte: the value is itself a share in %, compared in points.
    // nurHoch: only a high level is conspicuous (drought), a low one stays green.
    // nachWoche: comparison with the same calendar week of previous years instead of the same calendar day (EIA inventories).
    fun storageOf(schluessel: String, reihe: List<Pair<Long, Double>>, punkte: Boolean = false, nurHoch: Boolean = false, nachWoche: Boolean = false): Signal? {
        val sauber = reihe.filter { it.second.isFinite() }.sortedBy { it.first }
        val letzter = sauber.lastOrNull() ?: return null
        val b = (if (nachWoche) weeklyBand(sauber) else band(sauber)) ?: return null
        val abw = if (punkte) letzter.second - b.schnitt else if (b.schnitt > 0) (letzter.second / b.schnitt - 1) * 100 else return null
        val lage = when {
            letzter.second < b.min -> Lage.DARUNTER
            letzter.second > b.max -> Lage.DARUEBER
            abw <= -5 -> Lage.KNAPP
            abw >= 5 -> Lage.REICHLICH
            else -> Lage.UEBLICH
        }
        val ampel = when (lage) {
            Lage.DARUNTER -> if (nurHoch) Fruehwarnung.Ampel.GRUEN else Fruehwarnung.Ampel.ROT
            Lage.KNAPP -> if (nurHoch) Fruehwarnung.Ampel.GRUEN else Fruehwarnung.Ampel.GELB
            Lage.UEBLICH -> Fruehwarnung.Ampel.GRUEN
            Lage.REICHLICH -> Fruehwarnung.Ampel.GELB
            Lage.DARUEBER -> Fruehwarnung.Ampel.ROT
        }
        val vorher = sauber.getOrNull(sauber.size - 2)?.takeIf { letzter.first - it.first in 1..10 }
        return Signal(schluessel, ampel, letzter.second, letzter.first, abw, vorher?.let { letzter.second - it.second }, b, lage)
    }

    // initial claims: four-week average against its low of the last 52 weeks. A rise of 20 % or more often
    // preceded a recession in the past (red), from 10 % yellow.
    fun initialClaimsSignal(reihe: List<Pair<Long, Double>>): Signal? {
        val r = reihe.filter { it.second > 0 }.sortedBy { it.first }
        if (r.size < 56) return null
        val schnitte = (3 until r.size).map { i -> (i - 3..i).sumOf { r[it].second } / 4 }
        val jetzt = schnitte.last()
        val tief = schnitte.takeLast(52).min()
        val anstieg = (jetzt / tief - 1) * 100
        val ampel = when {
            anstieg >= 20 -> Fruehwarnung.Ampel.ROT
            anstieg >= 10 -> Fruehwarnung.Ampel.GELB
            else -> Fruehwarnung.Ampel.GRUEN
        }
        return Signal(ERSTANTRAEGE, ampel, r.last().second, r.last().first, anstieg, r.last().second - r[r.size - 2].second)
    }

    // air passengers: sum of the last 28 days against the same weekdays a year before (364 days), so that weekends
    // meet weekends. wert is the daily average of the last seven days. From 3 % less red, less yellow.
    fun airPassengerSignal(tage: List<Pair<Long, Double>>): Signal? {
        val k = tage.filter { it.second > 0 }.associate { it.first to it.second }
        val letzter = k.keys.maxOrNull() ?: return null
        val paare = (0 until 28).mapNotNull { i -> val t = letzter - i; k[t]?.let { a -> k[t - 364]?.let { b -> a to b } } }
        if (paare.size < 25) return null
        val veraenderung = (paare.sumOf { it.first } / paare.sumOf { it.second } - 1) * 100
        val woche = (0 until 7).mapNotNull { k[letzter - it] }
        val ampel = when {
            veraenderung >= 0 -> Fruehwarnung.Ampel.GRUEN
            veraenderung > -3 -> Fruehwarnung.Ampel.GELB
            else -> Fruehwarnung.Ampel.ROT
        }
        return Signal(FLUGGAESTE, ampel, woche.average(), letzter, veraenderung)
    }

    // EU gas storage: fill level in % against the same time in previous years, weekly change in points.
    fun euGasSignal(reihe: List<Pair<Long, Double>>): Signal? = storageOf(GAS_EU, reihe, punkte = true)?.let { s ->
        val vor = reihe.firstOrNull { it.first == s.stand - 7 }
        s.copy(aenderung = vor?.let { s.wert - it.second })
    }

    // ------------------------------------------------------------ Readers

    // FRED CSV (header row, then date YYYY-MM-DD and value; missing values as a dot).
    fun parseFredSeries(csv: String): List<Pair<Long, Double>> {
        // [memory] line by line without intermediate lists (split, sequences); result as before: per day the first value, ordered by day
        val aus = ArrayList<Pair<Long, Double>>()
        val n = csv.length
        var i = 0
        // skip the header row (line end: LF, CR LF or CR)
        while (i < n && csv[i] != '\n' && csv[i] != '\r') i++
        while (i < n) {
            if (csv[i] == '\r' && i + 1 < n && csv[i + 1] == '\n') i += 2 else i++
            var e = i
            while (e < n && csv[e] != '\n' && csv[e] != '\r') e++
            val komma = csv.indexOf(',', i).takeIf { it in 0 until e }
            if (komma != null) {
                val zweites = csv.indexOf(',', komma + 1).takeIf { it in 0 until e } ?: e
                val t = dayOf(csv, i, komma)
                if (t != null) {
                    val w = csv.substring(komma + 1, zweites).trim().toDoubleOrNull()?.takeIf { it.isFinite() }
                    if (w != null) aus += t to w
                }
            }
            i = e
        }
        for (k in 1 until aus.size) if (aus[k].first <= aus[k - 1].first) return aus.distinctBy { it.first }.sortedBy { it.first }
        return aus
    }

    // day since 1970 from YYYY-MM-DD (csv[von, bis), surrounding whitespace allowed); null if it is not a valid date
    private fun dayOf(csv: String, von: Int, bis: Int): Long? {
        var a = von; var b = bis
        while (a < b && csv[a].isWhitespace()) a++
        while (b > a && csv[b - 1].isWhitespace()) b--
        val glatt = b - a == 10 && csv[a + 4] == '-' && csv[a + 7] == '-' &&
            (0..9).all { it == 4 || it == 7 || csv[a + it] in '0'..'9' }
        if (!glatt) return runCatching { LocalDate.parse(csv.substring(a, b)).toEpochDay() }.getOrNull()
        val j = (csv[a] - '0') * 1000 + (csv[a + 1] - '0') * 100 + (csv[a + 2] - '0') * 10 + (csv[a + 3] - '0')
        val m = (csv[a + 5] - '0') * 10 + (csv[a + 6] - '0')
        val d = (csv[a + 8] - '0') * 10 + (csv[a + 9] - '0')
        return try { LocalDate.of(j, m, d).toEpochDay() } catch (_: java.time.DateTimeException) { null }
    }

    private val TSA_ZEILE = Regex("""<td[^>]*>\s*(\d{1,2})/(\d{1,2})/(\d{4})\s*</td>\s*<td[^>]*>\s*([\d,.]+)\s*</td>""")

    // table of the TSA page: date (M/D/YYYY) and number of travelers with thousands comma.
    fun parseTsaPassengers(html: String): List<Pair<Long, Double>> =
        TSA_ZEILE.findAllSparingly(html).mapNotNull { m ->
            val (mo, ta, ja) = m.destructured
            val t = runCatching { LocalDate.of(ja.toInt(), mo.toInt(), ta.toInt()).toEpochDay() }.getOrNull() ?: return@mapNotNull null
            val w = m.groupValues[4].replace(",", "").replace(".", "").toDoubleOrNull() ?: return@mapNotNull null
            t to w
        }.distinctBy { it.first }.sortedBy { it.first }.toList()

    // CSV of the Drought Monitor (cumulative): column D1 is the share of the area with at least moderate drought.
    fun parseDrought(csv: String): List<Pair<Long, Double>> {
        val zeilen = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val kopf = zeilen.firstOrNull()?.split(',')?.map { it.trim().trim('"') } ?: return emptyList()
        val iDatum = kopf.indexOf("MapDate")
        val iD1 = kopf.indexOf("D1")
        if (iDatum < 0 || iD1 < 0) return emptyList()
        return zeilen.drop(1).mapNotNull { z ->
            val f = z.split(',').map { it.trim().trim('"') }
            val d = f.getOrNull(iDatum)?.takeIf { it.length == 8 } ?: return@mapNotNull null
            val t = runCatching { LocalDate.of(d.take(4).toInt(), d.substring(4, 6).toInt(), d.substring(6).toInt()).toEpochDay() }.getOrNull()
                ?: return@mapNotNull null
            val w = f.getOrNull(iD1)?.toDoubleOrNull()?.takeIf { it in 0.0..100.0 } ?: return@mapNotNull null
            t to w
        }.distinctBy { it.first }.sortedBy { it.first }
    }

    // response of AGSI: data with gasDayStart and full (fill level in %).
    fun parseAgsi(json: String): List<Pair<Long, Double>> {
        val wurzel = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return emptyList()
        return (wurzel["data"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val tag = (o["gasDayStart"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val t = runCatching { LocalDate.parse(tag).toEpochDay() }.getOrNull() ?: return@mapNotNull null
            val w = (o["full"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it in 0.0..110.0 } ?: return@mapNotNull null
            t to w
        }.distinctBy { it.first }.sortedBy { it.first }
    }

    // ------------------------------------------------------------ Priced in (5.92)

    // What the market is measured by: futures curve (contract 1 against 4), price against its yearly average,
    // airline stocks against the S&P 500, the two-year US yield below its yearly high.
    // BRANCHE (5.94): industry stocks against the S&P 500 over one year, for supply chains, freight and semiconductors.
    enum class Mass { KURVE, PREIS, AIRLINES, ZINS, BRANCHE }

    // result „Im Preis?“ (priced in?) for a signal. zusatz: for initial claims cyclical against defensive stocks. kurve:
    // today's prices of the next four contracts. markt: Yahoo ticker or root of the contracts.
    data class ImPreis(
        val schluessel: String,
        val mass: Mass,
        val einordnung: Eingepreist.Einordnung,
        val zusatz: Eingepreist.Einordnung? = null,
        val kurve: List<Pair<Eingepreist.Kontrakt, Double>> = emptyList(),
        val markt: String = "",
    )

    // futures prices of the EIA (contracts 1 to 4, weekly averages, public domain). The EIA carries them only up to
    // April 5, 2024, they serve only the estimate; today's curve comes from Yahoo.
    const val EIA_FUTURES_OEL = "https://www.eia.gov/dnav/pet/xls/PET_PRI_FUT_S1_W.xls"
    const val EIA_FUTURES_GAS = "https://www.eia.gov/dnav/ng/xls/NG_PRI_FUT_S1_W.xls"

    // file, sheet (0 is the contents sheet), Yahoo ticker and plausible price range of the first contract.
    data class Termin(val datei: String, val blatt: Int, val wurzel: String, val boerse: String, val min: Double, val max: Double)

    val TERMIN = mapOf(
        ROHOEL to Termin(EIA_FUTURES_OEL, 1, "CL", "NYM", 5.0, 500.0), // WTI Cushing, dollars per barrel
        CUSHING to Termin(EIA_FUTURES_OEL, 1, "CL", "NYM", 5.0, 500.0),
        BENZIN to Termin(EIA_FUTURES_OEL, 3, "RB", "NYM", 0.2, 20.0), // RBOB New York, dollars per gallon
        DESTILLAT to Termin(EIA_FUTURES_OEL, 4, "HO", "NYM", 0.2, 20.0), // heating oil or diesel New York
        GAS_US to Termin(EIA_FUTURES_GAS, 2, "NG", "NYM", 0.5, 50.0), // Henry Hub, dollars per million BTU
    )

    // does the table match the commodity? Mean first contract in the plausible range (otherwise wrong sheet).
    fun isFuturesContractPlausible(t: Termin, tabelle: List<Pair<Long, DoubleArray>>): Boolean {
        val erste = tabelle.mapNotNull { it.second.firstOrNull()?.takeIf { v -> v.isFinite() && v > 0 } }.sorted()
        if (erste.size < 100) return false
        return erste[erste.size / 2] in t.min..t.max
    }

    // grain for drought: continuous contract at Yahoo; without a matching value corn.
    val GETREIDE = listOf("ZC=F", "ZW=F", "ZS=F")

    fun grainKey(symbol: String?): String = symbol?.uppercase()?.takeIf { it in GETREIDE } ?: "ZC=F"

    // air passengers: airline ETF against the S&P 500 over one year. Estimated only from mid-2022 because the comparisons
    // with the previous year before that show only the pandemic and its recovery.
    const val AIRLINES = "JETS"
    const val BREITER_MARKT = "SPY"
    val FLUG_AB: LocalDate = LocalDate.of(2022, 7, 1)

    // initial claims: two-year US yield (FRED DGS2) and cyclical (XLY) against defensive consumer stocks (XLP).
    const val ZWEI_JAHRE = "DGS2"
    const val ZYKLISCH = "XLY"
    const val DEFENSIV = "XLP"

    // fallback sources (5.94): supply chains and freight against US transport stocks, semiconductor production against chip stocks,
    // each over one year against the S&P 500. More freight and more chip production should help the industry; for
    // supply chain pressure the direction is open (in 2021 shipping lines earned from it, freight forwarders suffered).
    val ERSATZ_MARKT = mapOf(Ersatzquellen.LIEFERKETTEN to "IYT", Ersatzquellen.FRACHT to "IYT", Ersatzquellen.HALBLEITER to "SOXX")
    val ERSATZ_VORZEICHEN = mapOf(Ersatzquellen.LIEFERKETTEN to 0, Ersatzquellen.FRACHT to 1, Ersatzquellen.HALBLEITER to 1)

    // monthly data appear one to three months later; the market may be that far ahead.
    const val ERSATZ_ABSTAND = 120

    // EU gas: natural gas at the Dutch trading point TTF.
    const val TTF = "TTF=F"

    // inventories against the futures curve: deviations from the inventory series, spreads from the EIA table; today the
    // deviation of the signal and the spread of the curve from Yahoo.
    fun rankInPriceAndStorage(
        schluessel: String, lager: List<Pair<Long, Double>>, tabelle: List<Pair<Long, DoubleArray>>,
        kurve: List<Pair<Eingepreist.Kontrakt, Double>>, heute: Long,
    ): ImPreis? {
        val jetzt = storageOf(schluessel, lager, nachWoche = true)?.abweichung ?: return null
        val punkte = Eingepreist.pairSeries(Eingepreist.deviationsFromAverage(lager, nachWoche = true), Eingepreist.spreadSeries(tabelle), 6)
        val s = Eingepreist.estimateFromPoints(punkte, saison = true, vorzeichen = -1) ?: return null
        val y = Eingepreist.curveSpread(kurve) ?: return null
        return ImPreis(schluessel, Mass.KURVE, Eingepreist.classify(s, jetzt, y, heute), kurve = kurve, markt = TERMIN[schluessel]?.wurzel.orEmpty())
    }

    // generally from two series, today each the last value. ab: estimate only from this day. If the
    // last values are more than abstand days (otherwise three weeks) apart, there is no classification.
    fun classificationFromSeries(
        x: List<Pair<Long, Double>>, y: List<Pair<Long, Double>>, vorzeichen: Int, saison: Boolean, ab: Long = Long.MIN_VALUE, toleranz: Int = 6,
        abstand: Int = 21,
    ): Eingepreist.Einordnung? {
        val xs = x.sortedBy { it.first }
        val ys = y.sortedBy { it.first }
        val heuteX = xs.lastOrNull() ?: return null
        val heuteY = ys.lastOrNull() ?: return null
        if (kotlin.math.abs(heuteX.first - heuteY.first) > abstand) return null
        val s = Eingepreist.estimateFromPoints(Eingepreist.pairSeries(xs.filter { it.first >= ab }, ys, toleranz), saison, vorzeichen) ?: return null
        return Eingepreist.classify(s, heuteX.second, heuteY.second, maxOf(heuteX.first, heuteY.first))
    }

    // number of pages of an AGSI response (last_page), 1 if not given.
    fun agsiPageCount(json: String): Int = runCatching {
        ((Json.parseToJsonElement(json) as? JsonObject)?.get("last_page") as? JsonPrimitive)?.content?.toIntOrNull()
    }.getOrNull() ?: 1

    // EU gas storage for a period, 300 days per page (with your own key).
    fun agsiRangeUrl(von: LocalDate, bis: LocalDate, seite: Int) = "https://agsi.gie.eu/api?type=eu&from=$von&to=$bis&size=300&page=$seite"

    // ------------------------------------------------------------ Securities

    // early signal for an industry (Yahoo industry name), empty without a matching one. Commodity keys from
    // engine/Rohstoffe.kt take precedence; soybeans (ZS=F) have no key there and count via symbol.
    fun relatedStocks(rohstoff: String?, branche: String, symbol: String = ""): List<String> = when (rohstoff) {
        "OEL" -> OEL
        "GAS" -> listOf(GAS_US, GAS_EU)
        "WEIZEN", "MAIS" -> listOf(DUERRE)
        null -> when {
            symbol.equals("ZS=F", true) -> listOf(DUERRE)
            branche.equals("Airlines", true) || branche.equals("Travel Services", true) -> listOf(FLUGGAESTE)
            branche.startsWith("Oil & Gas", true) -> listOf(ROHOEL)
            branche.equals("Utilities - Regulated Gas", true) -> listOf(GAS_US)
            branche.equals("Agricultural Inputs", true) || branche.equals("Farm Products", true) -> listOf(DUERRE)
            else -> emptyList()
        }
        else -> emptyList()
    }
}
