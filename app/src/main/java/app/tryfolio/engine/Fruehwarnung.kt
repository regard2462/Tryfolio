package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Early warning signs for the stock market, each with a traffic light. None predicts a crash reliably;
// together they show whether risks are piling up.
// Yield curve (10 years minus 3 months, US Treasuries, source US Treasury): an inversion preceded all
// US recessions since 1968, with a gap of 6 to 18 months. It often becomes dangerous when it steepens again.
// Sahm rule (US unemployment rate, Bureau of Labor Statistics): when the three-month average rises 0.5 points above
// its low of the last twelve months, a recession had usually already begun.
// A VIX above 30 counts as panic. If the VIX is above the VIX3M, the stress is acute.
// Trend: the big bear markets ran below the 200-day line.
// Financial stress (since 5.94): St. Louis Fed Financial Stress Index (STLFSI4) from 18 weekly series, among them six
// yield spreads. Zero is the average since 1993, one is one standard deviation above it.
// High-yield spread (since 5.94): ICE BofA US High Yield Index Option-Adjusted Spread (BAMLH0A0HYM2) via FRED. The
// user fetches it himself; FRED shows only the last three years for ICE series.
object Fruehwarnung {

    enum class Ampel { GRUEN, GELB, ROT }

    // a sign: key, traffic light, current value, history (time in milliseconds, oldest first) and time
    // of the fetch, where the source requires it (BLS).
    data class Zeichen(
        val schluessel: String, val ampel: Ampel, val wert: Double, val verlauf: List<Pair<Long, Double>> = emptyList(), val abgerufen: Long = 0L,
        // rows in the expanded sign (high yield: spread per rating class, KreditSpreads), only in memory
        val zeilen: List<Pair<String, Double>> = emptyList(),
    )

    const val ZINSKURVE = "zinskurve"
    const val SAHM = "sahm"
    const val VIX = "vix"
    const val VIX_STRUKTUR = "vix_struktur"
    const val VIX_ABSTAND = "vix_abstand"
    const val TREND_SP500 = "trend_sp500"
    const val TREND_DAX = "trend_dax"
    const val STRESS = "stress"
    const val HOCHZINS = "hochzins"

    // Display order
    val ALLE = listOf(ZINSKURVE, SAHM, VIX, VIX_STRUKTUR, VIX_ABSTAND, STRESS, HOCHZINS, TREND_SP500, TREND_DAX)

    // weekly values of the STLFSI4 at FRED (CSV without key), source attribution mandatory
    fun stressUrl(von: java.time.LocalDate) = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=STLFSI4&cosd=$von"
    const val STRESS_SEITE = "https://fred.stlouisfed.org/series/STLFSI4"

    // financial stress: from 1 red (clearly more stress than average), from 0 yellow, below that green. History two years.
    fun financialStressSignal(reihe: List<Pair<Long, Double>>): Zeichen? {
        val (t, w) = reihe.lastOrNull() ?: return null
        val ampel = if (w >= 1.0) Ampel.ROT else if (w >= 0.0) Ampel.GELB else Ampel.GRUEN
        return Zeichen(STRESS, ampel, w, reihe.filter { it.first >= t - 730 * TAG })
    }

    // daily values of the high-yield spread in percentage points (CSV without key), source attribution mandatory
    fun highYieldUrl(von: java.time.LocalDate) = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=BAMLH0A0HYM2&cosd=$von"

    // high-yield spread: red from 6 points or 2 points above the low of the last 52 weeks (lenders are pulling back
    // quickly), yellow from 4.5 or 1 point above the low, otherwise green. History two years.
    fun highYieldSignal(reihe: List<Pair<Long, Double>>): Zeichen? {
        val (t, w) = reihe.lastOrNull() ?: return null
        val tief = reihe.filter { it.first >= t - 364 * TAG }.minOf { it.second }
        val ampel = when {
            w >= 6.0 || w - tief >= 2.0 -> Ampel.ROT
            w >= 4.5 || w - tief >= 1.0 -> Ampel.GELB
            else -> Ampel.GRUEN
        }
        return Zeichen(HOCHZINS, ampel, w, reihe.filter { it.first >= t - 730 * TAG })
    }

    fun treasuryUrl(jahr: Int) =
        "https://home.treasury.gov/resource-center/data-chart-center/interest-rates/daily-treasury-rates.csv/$jahr/all" +
            "?type=daily_treasury_yield_curve&field_tdr_date_value=$jahr&page&_format=csv"

    const val BLS = "https://api.bls.gov/publicAPI/v1/timeseries/data/LNS14000000"

    private const val TAG = 86_400_000L

    // yield gap 10 years minus 3 months from the US Treasury CSV (date MM/DD/YYYY), oldest first.
    fun parseTreasuryCsv(csv: String): List<Pair<Long, Double>> {
        val zeilen = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (zeilen.isEmpty()) return emptyList()
        val kopf = zeilen[0].split(',').map { it.trim().trim('"').lowercase() }
        val i3 = kopf.indexOf("3 mo"); val i10 = kopf.indexOf("10 yr")
        if (i3 < 0 || i10 < 0) return emptyList()
        // [memory] cut out only the three needed fields per line (instead of splitting all fourteen) and read the date without a pattern
        return zeilen.drop(1).mapNotNull { z ->
            val t = treasuryTimestamp(fieldOf(z, 0)?.trim()?.trim('"').orEmpty()) ?: return@mapNotNull null
            val a = fieldOf(z, i3)?.trim()?.toDoubleOrNull() ?: return@mapNotNull null
            val b = fieldOf(z, i10)?.trim()?.toDoubleOrNull() ?: return@mapNotNull null
            t to (b - a)
        }.sortedBy { it.first }
    }

    // field number spalte of a line (like split(',')[spalte]); null if the line is shorter
    private fun fieldOf(z: String, spalte: Int): String? {
        var von = 0
        for (k in 0 until spalte) {
            val c = z.indexOf(',', von)
            if (c < 0) return null
            von = c + 1
        }
        val bis = z.indexOf(',', von).let { if (it < 0) z.length else it }
        return z.substring(von, bis)
    }

    // MM/DD/YYYY as a point in time (12:00 UTC) like BrokerExport.zeit; null if the spelling does not match
    private fun treasuryTimestamp(s: String): Long? {
        if (s.length != 10 || s[2] != '/' || s[5] != '/') return null
        for (k in 0 until 10) if (k != 2 && k != 5 && s[k] !in '0'..'9') return null
        val mo = (s[0] - '0') * 10 + (s[1] - '0')
        val ta = (s[3] - '0') * 10 + (s[4] - '0')
        val ja = s.substring(6, 10).toInt()
        if (mo !in 1..12 || ta !in 1..31) return 0L
        return try {
            java.time.LocalDate.of(ja, mo, ta).toEpochDay() * TAG + 12 * 3_600_000L
        } catch (_: java.time.DateTimeException) {
            BrokerExport.timeOf(s.substring(6, 10) + "-" + s.substring(0, 2) + "-" + s.substring(3, 5))
        }
    }

    // yield curve: yellow while it is inverted (below zero); red if after an inversion in the last
    // 18 months it is above zero again; otherwise green.
    fun yieldCurveSignal(reihe: List<Pair<Long, Double>>): Zeichen? {
        val (t, w) = reihe.lastOrNull() ?: return null
        val invertiertKuerzlich = reihe.any { it.first >= t - 548 * TAG && it.second < 0 }
        val ampel = when {
            w < 0 -> Ampel.GELB
            invertiertKuerzlich -> Ampel.ROT
            else -> Ampel.GRUEN
        }
        return Zeichen(ZINSKURVE, ampel, w, reihe.filter { it.first >= t - 730 * TAG })
    }

    // monthly unemployment rate from the BLS response (month as mid-month), oldest first.
    fun parseBls(text: String): List<Pair<Long, Double>> = runCatching {
        val w = Json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        val serie = ((w["Results"] as? JsonObject)?.get("series") as? JsonArray)?.firstOrNull() as? JsonObject ?: return emptyList()
        (serie["data"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val jahr = (o["year"] as? JsonPrimitive)?.content?.toIntOrNull() ?: return@mapNotNull null
            val monat = (o["period"] as? JsonPrimitive)?.content?.removePrefix("M")?.toIntOrNull()?.takeIf { it in 1..12 } ?: return@mapNotNull null
            val wert = (o["value"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
            BrokerExport.timeOf("$jahr-${monat.toString().padStart(2, '0')}-15") to wert
        }.sortedBy { it.first }
    }.getOrDefault(emptyList())

    // Sahm rule: three-month average of the unemployment rate minus its low of the preceding twelve months. From 0.5
    // red, from 0.3 yellow. Needs at least 15 months.
    // By calendar months: if a month is missing (October 2025, government shutdown), the average counts the existing
    // two months, and the window of the preceding twelve months stays twelve calendar months long.
    fun sahmSignal(quote: List<Pair<Long, Double>>): Zeichen? {
        val jeMonat = quote.associate { (t, q) -> yearAndMonth(t).let { (j, m) -> j * 12 + m - 1 } to (t to q) }
        if (jeMonat.size < 15) return null
        val schnitt = jeMonat.keys.sorted().mapNotNull { k ->
            val drei = (k - 2..k).mapNotNull { jeMonat[it]?.second }
            if (drei.size < 2) null else k to (jeMonat.getValue(k).first to drei.average())
        }.toMap()
        val reihe = schnitt.keys.sorted().mapNotNull { k ->
            val vorher = (k - 12 until k).mapNotNull { schnitt[it]?.second }
            if (vorher.size < 10) null else schnitt.getValue(k).let { (t, s) -> t to s - vorher.min() }
        }
        val w = reihe.lastOrNull()?.second ?: return null
        return Zeichen(SAHM, sahmTrafficLight(w), w, reihe)
    }

    // traffic light of the Sahm rule: from 0.5 red, from 0.3 yellow
    fun sahmTrafficLight(w: Double): Ampel = when {
        w >= 0.5 - 1e-9 -> Ampel.ROT
        w >= 0.3 - 1e-9 -> Ampel.GELB
        else -> Ampel.GRUEN
    }

    // VIX: from 30 red, from 20 yellow.
    fun vixSignal(kurse: List<Pair<Long, Double>>): Zeichen? {
        val w = kurse.lastOrNull()?.second ?: return null
        return Zeichen(VIX, if (w >= 30) Ampel.ROT else if (w >= 20) Ampel.GELB else Ampel.GRUEN, w, kurse.takeLast(260))
    }

    // VIX to VIX3M on common days: above 1 red (more fear in the short term than over three months), from 0.95 yellow.
    fun vixStructureSignal(vix: List<Pair<Long, Double>>, vix3m: List<Pair<Long, Double>>): Zeichen? {
        val drei = vix3m.associate { it.first / TAG to it.second }
        val reihe = vix.mapNotNull { (t, v) -> drei[t / TAG]?.takeIf { it > 0 }?.let { t to v / it } }
        val w = reihe.lastOrNull()?.second ?: return null
        return Zeichen(VIX_STRUKTUR, if (w > 1.0) Ampel.ROT else if (w >= 0.95) Ampel.GELB else Ampel.GRUEN, w, reihe.takeLast(260))
    }

    // VIX distance (0.78): close of the VIX against its average of the last twelve trading days in percent. Yellow as
    // a pullback sign if it is more than 10 % above it, the index is above its 200-day line and closes below
    // its average of the last five trading days; otherwise green. History: the distance per day.
    const val ABSTAND_TAGE = 12
    const val ABSTAND_SCHWELLE = 10.0

    fun vixGapSignal(vix: List<Pair<Long, Double>>, index: List<Pair<Long, Double>>): Zeichen? {
        if (vix.size < ABSTAND_TAGE || index.size < 200) return null
        val reihe = (ABSTAND_TAGE - 1 until vix.size).mapNotNull { i ->
            val schnitt = vix.subList(i - ABSTAND_TAGE + 1, i + 1).sumOf { it.second } / ABSTAND_TAGE
            if (schnitt > 0) vix[i].first to (vix[i].second / schnitt - 1) * 100 else null
        }
        val w = reihe.lastOrNull()?.takeIf { it.first == vix.last().first }?.second ?: return null
        val letzter = index.last().second
        val lang = index.takeLast(200).sumOf { it.second } / 200
        val kurz = index.takeLast(5).sumOf { it.second } / 5
        val ruecksetzer = w > ABSTAND_SCHWELLE && letzter > lang && letzter < kurz
        return Zeichen(VIX_ABSTAND, if (ruecksetzer) Ampel.GELB else Ampel.GRUEN, w, reihe.takeLast(260))
    }

    // distance of the index to its 200-day line in percent: below it red, up to 3 percent above yellow, otherwise green.
    // History: the distance per day.
    fun trend(schluessel: String, kurse: List<Pair<Long, Double>>): Zeichen? {
        if (kurse.size < 200) return null
        val reihe = (199 until kurse.size).map { i ->
            val linie = kurse.subList(i - 199, i + 1).sumOf { it.second } / 200
            kurse[i].first to (kurse[i].second / linie - 1) * 100
        }
        val w = reihe.last().second
        return Zeichen(schluessel, if (w < 0) Ampel.ROT else if (w < 3) Ampel.GELB else Ampel.GRUEN, w, reihe.takeLast(260))
    }

    // AAII survey

    const val AAII = "https://www.aaii.com/sentimentsurvey/sent_results"
    const val AAII_SEITE = "https://www.aaii.com/sentimentsurvey"

    // one week of the AAII survey: shares in percent.
    data class Umfrage(val zeit: Long, val bullisch: Double, val neutral: Double, val baerisch: Double)

    private val MONATE = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    // year and month (1 to 12) of a point in time in UTC.
    fun yearAndMonth(ms: Long): Pair<Int, Int> {
        val z = Math.floorDiv(ms, TAG) + 719_468L
        val era = Math.floorDiv(z, 146_097L)
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        val y = (yoe + era * 400 + if (m <= 2) 1 else 0).toInt()
        return y to m
    }

    // weeks of the AAII survey from the results page (table with date without year, Bullish, Neutral, Bearish), newest
    // first. The year is derived backwards from now.
    fun parseAaiiSurvey(html: String, jetzt: Long): List<Umfrage> {
        val zelle = Regex("""<td[^>]*class="tableTxt"[^>]*>\s*([^<]*?)\s*</td>""", RegexOption.IGNORE_CASE)
        val werte = zelle.findAllSparingly(html).map { it.groupValues[1].trim() }.toList()
        val (heuteJahr, heuteMonat) = yearAndMonth(jetzt)
        var jahr = heuteJahr
        var letzterMonat = 13
        val aus = ArrayList<Umfrage>()
        var i = 0
        while (i + 3 < werte.size) {
            val m = Regex("""^([A-Za-z]{3})[a-z]*\.?\s+(\d{1,2})$""").matchEntire(werte[i])
            val b = werte[i + 1].removeSuffix("%").trim().toDoubleOrNull()
            val n = werte[i + 2].removeSuffix("%").trim().toDoubleOrNull()
            val s = werte[i + 3].removeSuffix("%").trim().toDoubleOrNull()
            if (m == null || b == null || n == null || s == null) { i++; continue }
            val monat = MONATE.indexOf(m.groupValues[1].lowercase()) + 1
            if (monat == 0) { i++; continue }
            // the table runs backwards; if the month jumps up, the previous year begins
            if (monat > letzterMonat || (aus.isEmpty() && monat > heuteMonat)) jahr--
            letzterMonat = monat
            val tag = m.groupValues[2].padStart(2, '0')
            aus += Umfrage(BrokerExport.timeOf("$jahr-${monat.toString().padStart(2, '0')}-$tag"), b, n, s)
            i += 4
        }
        return aus
    }
}
