package app.tryfolio.market

import app.tryfolio.engine.Alter
import app.tryfolio.engine.JodiWelt
import app.tryfolio.engine.OelWelt
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.LocalDate
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToLong

// Crude oil and natural gas per country and month from the JODI World Database (Joint Organisations Data Initiative, jodidata.org),
// loaded at runtime on the device and saved as a small file in the app's folder (JodiWelt.Datei).
// Oil: annual files of the oil database (CSV, without login): primaryyear<Jahr>.csv for the current year, <Jahr>.csv for
// completed years. The first load fetches the current and the previous year, every refresh only the current one.
// Gas: ZIP with one CSV of the gas database; the edition is named by the publication's file list (JSON).
// The header names area, time, product, flow, unit, value and assessment; missing values ("x", "-", empty) stay empty.
object JodiAbruf {

    const val OEL_ORDNER = "https://www.jodidata.org/_resources/files/downloads/oil-data/annual-csv/primary/"
    const val GAS_LISTE = "https://api.publisher.jodidata.org/web/files/gas"
    const val GAS_ZIP = "https://www.jodidata.org/jodi-publisher/gas/%d/GAS_world_NewFormat.zip"
    const val QUELLE = "Joint Organisations Data Initiative (JODI)"

    // Months in the saved window and the number of countries from which a month counts as reported
    const val MONATE = 24
    const val MIN_LAENDER = 20

    // Refresh after this many days; after a failure again at the earliest after this many hours
    const val FRISCH_TAGE = 20
    const val RETRY_STUNDEN = 6

    private const val MAX_OEL = 24_000_000
    private const val MAX_GAS_ZIP = 8_000_000
    private const val MAX_GAS_CSV = 60_000_000
    private const val PAUSE_MS = 2_000L

    // Deviation between daily average and monthly total up to which two units count as the same quantity; factor of an
    // outlier against both neighboring months
    private const val TOLERANZ = 0.02
    private const val SPRUNG = 4.0

    // Product, flow and unit per block: f = production, l = stock at month end, fb = production per month (cross-check)
    private class Regel(val produkt: String, val fluss: String, val einheit: String, val reihe: String)

    private val REGELN = mapOf(
        "oel" to listOf(
            Regel("CRUDEOIL", "INDPROD", "KBD", "f"), Regel("CRUDEOIL", "CLOSTLV", "KBBL", "l"), Regel("CRUDEOIL", "INDPROD", "KBBL", "fb"),
        ),
        "gas" to listOf(Regel("NATGAS", "INDPROD", "M3", "f"), Regel("NATGAS", "CLOSTLV", "M3", "l")),
    )

    // Gas comes in million cubic meters, stored in billions; decimals when rounding
    private val FAKTOR = mapOf("oel" to 1.0, "gas" to 0.001)
    private val STELLEN = mapOf("oel" to 1, "gas" to 3)

    // Country -> series (f, l, fb) -> month (year * 12 + month - 1) -> value
    class Roh(val laender: MutableMap<String, MutableMap<String, TreeMap<Int, Double>>> = HashMap())

    private fun yearMonthLabel(n: Int): String = "%04d-%02d".format(n.floorDiv(12), n.mod(12) + 1)

    private fun daysWithin(n: Int): Int = LocalDate.of(n.floorDiv(12), n.mod(12) + 1, 1).lengthOfMonth()

    // Put values of a block from the text of a CSV file into roh
    fun readFrom(csv: String, block: String, roh: Roh) {
        val regeln = REGELN[block] ?: return
        var gebiet = -1; var zeit = -1; var produkt = -1; var fluss = -1; var einheit = -1; var wert = -1
        var kopf = true
        for (zeile in csv.lineSequence()) {
            if (zeile.isBlank()) continue
            val t = zeile.split(',')
            if (kopf) {
                val k = t.map { it.trim().removePrefix("\uFEFF") }
                fun columnOf(vararg namen: String) = k.indexOfFirst { it in namen }
                gebiet = columnOf("REF_AREA", "AREA", "COUNTRY", "REF_AREA_CODE"); zeit = columnOf("TIME_PERIOD", "TIME", "PERIOD")
                produkt = columnOf("ENERGY_PRODUCT", "PRODUCT"); fluss = columnOf("FLOW_BREAKDOWN", "FLOW")
                einheit = columnOf("UNIT_MEASURE", "UNIT"); wert = columnOf("OBS_VALUE", "VALUE")
                if (listOf(gebiet, zeit, produkt, fluss, einheit, wert).any { it < 0 }) return
                kopf = false
                continue
            }
            if (t.size <= wert) continue
            val p = t[produkt]; val f = t[fluss]; val e = t[einheit]
            val reihe = regeln.firstOrNull { it.produkt == p && it.fluss == f && it.einheit == e }?.reihe ?: continue
            val x = t[wert].trim().toDoubleOrNull() ?: continue
            val n = OelWelt.monthOf(t[zeit]) ?: continue
            roh.laender.getOrPut(t[gebiet]) { HashMap() }.getOrPut(reihe) { TreeMap() }[n] = x
        }
    }

    // Unit cross-check of oil production (daily average against monthly total) and outliers: a single month that jumps up
    // or down against both neighboring months by more than SPRUNG, and negative values are dropped. Zeros and values
    // without both neighbors stay, as do real slumps over several months.
    fun isPlausible(roh: Roh) {
        for ((_, s) in roh.laender) {
            val fb = s.remove("fb")
            if (fb != null) {
                val f = s.getOrPut("f") { TreeMap() }
                for ((n, b) in fb) {
                    val x = f[n]
                    if (x == null) f[n] = b / daysWithin(n)
                    else if (b > 0 && abs(x * daysWithin(n) / b - 1) > TOLERANZ) f.remove(n)
                }
            }
            for ((_, reihe) in s) {
                for (n in reihe.keys.toList()) {
                    val v = reihe[n] ?: continue
                    if (v < 0) { reihe.remove(n); continue }
                    val a = reihe[n - 1]; val z = reihe[n + 1]
                    if (v == 0.0 || a == null || z == null || a <= 0 || z <= 0) continue
                    if (v > SPRUNG * max(a, z) || v * SPRUNG < minOf(a, z)) reihe.remove(n)
                }
            }
        }
    }

    // Latest month for which at least MIN_LAENDER countries report production; null if there is none
    private fun latestMonth(roh: Roh): Int? {
        val je = HashMap<Int, Int>()
        for (s in roh.laender.values) s["f"]?.keys?.forEach { je[it] = (je[it] ?: 0) + 1 }
        return je.filterValues { it >= MIN_LAENDER }.keys.maxOrNull()
    }

    private fun roundedOff(x: Double, block: String): Double {
        val f = 10.0.pow(STELLEN.getValue(block))
        return (x * FAKTOR.getValue(block) * f).roundToLong() / f
    }

    // File from the raw values; null without a block with enough reporting countries. Countries without a name in NAMEN (groups such as OECD) are missing.
    fun fileOf(oel: Roh?, gas: Roh?, heute: LocalDate): JodiWelt.Datei? {
        val blocks = listOfNotNull(oel?.let { "oel" to it }, gas?.let { "gas" to it }).map { (b, r) -> isPlausible(r); Triple(b, r, latestMonth(r)) }
            .filter { it.third != null }
        if (blocks.isEmpty()) return null
        val ist = blocks.maxOf { it.third!! }
        val ab = ist - MONATE + 1
        fun block(b: String, roh: Roh): JodiWelt.Block {
            val laender = ArrayList<JodiWelt.Land>()
            for ((c, s) in roh.laender) {
                val namen = NAMEN[c] ?: continue
                val f = s["f"] ?: continue
                val fs = (ab..ist).map { f[it] }
                if (fs.last() == null && fs[fs.size - 2] == null) continue
                val l = s["l"]
                laender += JodiWelt.Land(
                    c, namen.first, namen.second,
                    fs.map { x -> x?.let { roundedOff(it, b) } }, (ab..ist).map { n -> l?.get(n)?.let { roundedOff(it, b) } },
                )
            }
            laender.sortByDescending { it.f.last() ?: it.f[it.f.size - 2] ?: 0.0 }
            return JodiWelt.Block(laender)
        }
        val o = blocks.firstOrNull { it.first == "oel" }?.let { block("oel", it.second) }
        val g = blocks.firstOrNull { it.first == "gas" }?.let { block("gas", it.second) }
        return JodiWelt.Datei(heute.toString(), QUELLE, yearMonthLabel(ab), yearMonthLabel(ist), o, g)
    }

    // Lay new values over the stored ones: a new value replaces the old one, if missing, the old one stays. Window and end
    // follow the latest month of both files; if a block is missing in `neu`, the stored one applies.
    fun joinTogether(alt: JodiWelt.Datei?, neu: JodiWelt.Datei): JodiWelt.Datei {
        if (alt == null) return neu
        val ist = max(alt.istMonat, neu.istMonat)
        val ab = ist - MONATE + 1
        fun seriesOf(d: JodiWelt.Datei, l: List<Double?>): (Int) -> Double? = { n -> l.getOrNull(n - d.abMonat) }
        fun block(a: JodiWelt.Block?, n: JodiWelt.Block?): JodiWelt.Block? {
            if (a == null && n == null) return null
            val codes = (a?.laender.orEmpty() + n?.laender.orEmpty()).map { it.c }.distinct()
            val laender = codes.mapNotNull { c ->
                val la = a?.laender?.firstOrNull { it.c == c }
                val ln = n?.laender?.firstOrNull { it.c == c }
                val name = ln ?: la ?: return@mapNotNull null
                val fa = la?.let { seriesOf(alt, it.f) }; val fn = ln?.let { seriesOf(neu, it.f) }
                val sa = la?.let { seriesOf(alt, it.l) }; val sn = ln?.let { seriesOf(neu, it.l) }
                val f = (ab..ist).map { m -> fn?.invoke(m) ?: fa?.invoke(m) }
                if (f.last() == null && f[f.size - 2] == null) return@mapNotNull null
                JodiWelt.Land(c, name.en, name.de, f, (ab..ist).map { m -> sn?.invoke(m) ?: sa?.invoke(m) })
            }.sortedByDescending { it.f.last() ?: it.f[it.f.size - 2] ?: 0.0 }
            return JodiWelt.Block(laender)
        }
        return JodiWelt.Datei(neu.stand, QUELLE, yearMonthLabel(ab), yearMonthLabel(ist), block(alt.oel, neu.oel), block(alt.gas, neu.gas))
    }

    // Addresses of the oil file of a year: current year and start of the year with prefix, otherwise without
    fun oilUrls(jahr: Int): List<String> = listOf(OEL_ORDNER + "primaryyear$jahr.csv", "$OEL_ORDNER$jahr.csv")

    // Number of the edition from the file list of the gas database; null if it is missing or names no gas file
    fun gasEdition(liste: String): Int? {
        if (!liste.contains("GAS_world_NewFormat.zip")) return null
        return Regex("\"publicationId\"\\s*:\\s*(\\d+)").find(liste)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
    }

    // If the file is missing under the first name, the second follows after a pause
    private suspend fun fetchOilData(api: MarketApi, jahr: Int, kopf: Map<String, String>): String? {
        for ((i, url) in oilUrls(jahr).withIndex()) {
            if (i > 0) delay(PAUSE_MS)
            api.fileOf(url, MAX_OEL, kopf)?.let { return it.decodeToString() }
        }
        return null
    }

    // Fetches one after the other with a two-second pause. The file of the gas database covers all years, the oil database one per year:
    // without a saved state the current and the previous year, afterwards only the current one (or the previous one as long as
    // there is no current one yet). null if nothing arrived.
    suspend fun loadFrom(api: MarketApi, alt: JodiWelt.Datei?, heute: LocalDate): JodiWelt.Datei? {
        val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA)
        val oel = Roh()
        var hat = false
        fetchOilData(api, heute.year, kopf)?.let { readFrom(it, "oel", oel); hat = true }
        if (!hat || alt == null) {
            delay(PAUSE_MS)
            fetchOilData(api, heute.year - 1, kopf)?.let { readFrom(it, "oel", oel); hat = true }
        }
        delay(PAUSE_MS)
        val gas = Roh()
        val ausgabe = api.fileOf(GAS_LISTE, 100_000, kopf)?.decodeToString()?.let { gasEdition(it) }
        if (ausgabe != null) {
            delay(PAUSE_MS)
            api.fileOf(GAS_ZIP.format(ausgabe), MAX_GAS_ZIP, kopf)
                ?.let { ZipLeser.readFrom(it, MAX_GAS_CSV) { n -> n.endsWith(".csv", ignoreCase = true) } }
                ?.values?.firstOrNull()?.decodeToString()?.let { readFrom(it, "gas", gas) }
        }
        val neu = fileOf(oel.takeIf { it.laender.isNotEmpty() }, gas.takeIf { it.laender.isNotEmpty() }, heute) ?: return null
        return joinTogether(alt, neu)
    }

    // State stored in the app's folder; fetched anew if it is missing or older than FRISCH_TAGE
    class Lader(private val ordner: File, private val api: MarketApi, private val netzErlaubt: () -> Boolean = { true }) {
        private val sperre = Mutex()
        private val datei get() = SichereDatei(File(ordner, "jodi.json"))
        @Volatile private var gemerkt: JodiWelt.Datei? = null
        @Volatile private var naechsterVersuch = 0L

        private fun storedValue(): JodiWelt.Datei? =
            gemerkt ?: runCatching { JodiWelt.readFrom(datei.readFrom().toString(Charsets.UTF_8)) }.getOrNull()?.also { gemerkt = it }

        // netz = false: only the saved state. Without data the result stays null (the display hides itself).
        suspend fun loadFrom(netz: Boolean = true): JodiWelt.Datei? = sperre.withLock {
            val alt = storedValue()
            val jetzt = System.currentTimeMillis()
            val heute = LocalDate.now(java.time.ZoneOffset.UTC)
            val tag = alt?.let { Alter.dayOf(it.stand) }
            val frisch = tag != null && heute.toEpochDay() - tag < FRISCH_TAGE
            if (!netz || !netzErlaubt() || frisch || jetzt < naechsterVersuch) return@withLock alt
            val neu = rethrowCancellation { JodiAbruf.loadFrom(api, alt, heute) }.getOrNull()
            if (neu == null) {
                naechsterVersuch = jetzt + RETRY_STUNDEN * 3_600_000L
                return@withLock alt
            }
            gemerkt = neu
            runCatching {
                ordner.mkdirs()
                datei.writeOut(JodiWelt.writeOut(neu).toByteArray(Charsets.UTF_8))
            }
            neu
        }
    }

    // ISO-2 -> (English name, German short name)
    private val NAMEN: Map<String, Pair<String, String>> = mapOf(
        "AE" to ("UAE" to "VAE"),
        "AM" to ("Armenia" to "Armenien"),
        "AO" to ("Angola" to "Angola"),
        "AR" to ("Argentina" to "Argentinien"),
        "AT" to ("Austria" to "Österreich"),
        "AU" to ("Australia" to "Australien"),
        "AZ" to ("Azerbaijan" to "Aserbaidschan"),
        "BD" to ("Bangladesh" to "Bangladesch"),
        "BE" to ("Belgium" to "Belgien"),
        "BG" to ("Bulgaria" to "Bulgarien"),
        "BH" to ("Bahrain" to "Bahrain"),
        "BN" to ("Brunei" to "Brunei"),
        "BO" to ("Bolivia" to "Bolivien"),
        "BR" to ("Brazil" to "Brasilien"),
        "BY" to ("Belarus" to "Belarus"),
        "CA" to ("Canada" to "Kanada"),
        "CG" to ("Rep. Congo" to "Rep. Kongo"),
        "CH" to ("Switzerland" to "Schweiz"),
        "CI" to ("Cote d'Ivoire" to "Elfenbeinküste"),
        "CL" to ("Chile" to "Chile"),
        "CM" to ("Cameroon" to "Kamerun"),
        "CN" to ("China" to "China"),
        "CO" to ("Colombia" to "Kolumbien"),
        "CU" to ("Cuba" to "Kuba"),
        "CZ" to ("Czechia" to "Tschechien"),
        "DE" to ("Germany" to "Deutschland"),
        "DK" to ("Denmark" to "Dänemark"),
        "DZ" to ("Algeria" to "Algerien"),
        "EC" to ("Ecuador" to "Ecuador"),
        "EE" to ("Estonia" to "Estland"),
        "EG" to ("Egypt" to "Ägypten"),
        "ES" to ("Spain" to "Spanien"),
        "ET" to ("Ethiopia" to "Äthiopien"),
        "FI" to ("Finland" to "Finnland"),
        "FR" to ("France" to "Frankreich"),
        "GA" to ("Gabon" to "Gabun"),
        "GB" to ("United Kingdom" to "Großbritannien"),
        "GE" to ("Georgia" to "Georgien"),
        "GH" to ("Ghana" to "Ghana"),
        "GQ" to ("Equatorial Guinea" to "Äquatorialguinea"),
        "GR" to ("Greece" to "Griechenland"),
        "GY" to ("Guyana" to "Guyana"),
        "HR" to ("Croatia" to "Kroatien"),
        "HU" to ("Hungary" to "Ungarn"),
        "ID" to ("Indonesia" to "Indonesien"),
        "IE" to ("Ireland" to "Irland"),
        "IL" to ("Israel" to "Israel"),
        "IN" to ("India" to "Indien"),
        "IQ" to ("Iraq" to "Irak"),
        "IR" to ("Iran" to "Iran"),
        "IT" to ("Italy" to "Italien"),
        "JO" to ("Jordan" to "Jordanien"),
        "JP" to ("Japan" to "Japan"),
        "KE" to ("Kenya" to "Kenia"),
        "KH" to ("Cambodia" to "Kambodscha"),
        "KR" to ("South Korea" to "Südkorea"),
        "KW" to ("Kuwait" to "Kuwait"),
        "KZ" to ("Kazakhstan" to "Kasachstan"),
        "LB" to ("Lebanon" to "Libanon"),
        "LK" to ("Sri Lanka" to "Sri Lanka"),
        "LT" to ("Lithuania" to "Litauen"),
        "LU" to ("Luxembourg" to "Luxemburg"),
        "LV" to ("Latvia" to "Lettland"),
        "LY" to ("Libya" to "Libyen"),
        "MA" to ("Morocco" to "Marokko"),
        "MM" to ("Myanmar" to "Myanmar"),
        "MN" to ("Mongolia" to "Mongolei"),
        "MX" to ("Mexico" to "Mexiko"),
        "MY" to ("Malaysia" to "Malaysia"),
        "MZ" to ("Mozambique" to "Mosambik"),
        "NG" to ("Nigeria" to "Nigeria"),
        "NL" to ("Netherlands" to "Niederlande"),
        "NO" to ("Norway" to "Norwegen"),
        "NZ" to ("New Zealand" to "Neuseeland"),
        "OM" to ("Oman" to "Oman"),
        "PE" to ("Peru" to "Peru"),
        "PG" to ("Papua New Guinea" to "Papua-Neuguinea"),
        "PH" to ("Philippines" to "Philippinen"),
        "PK" to ("Pakistan" to "Pakistan"),
        "PL" to ("Poland" to "Polen"),
        "PT" to ("Portugal" to "Portugal"),
        "QA" to ("Qatar" to "Katar"),
        "RO" to ("Romania" to "Rumänien"),
        "RS" to ("Serbia" to "Serbien"),
        "RU" to ("Russia" to "Russland"),
        "SA" to ("Saudi Arabia" to "Saudi-Arabien"),
        "SD" to ("Sudan" to "Sudan"),
        "SE" to ("Sweden" to "Schweden"),
        "SG" to ("Singapore" to "Singapur"),
        "SI" to ("Slovenia" to "Slowenien"),
        "SK" to ("Slovakia" to "Slowakei"),
        "SR" to ("Suriname" to "Suriname"),
        "SS" to ("South Sudan" to "Südsudan"),
        "SY" to ("Syria" to "Syrien"),
        "TD" to ("Chad" to "Tschad"),
        "TH" to ("Thailand" to "Thailand"),
        "TM" to ("Turkmenistan" to "Turkmenistan"),
        "TN" to ("Tunisia" to "Tunesien"),
        "TR" to ("Turkey" to "Türkei"),
        "TT" to ("Trinidad and Tobago" to "Trinidad und Tobago"),
        "TW" to ("Chinese Taipei" to "Taiwan"),
        "TZ" to ("Tanzania" to "Tansania"),
        "UA" to ("Ukraine" to "Ukraine"),
        "US" to ("United States" to "USA"),
        "UZ" to ("Uzbekistan" to "Usbekistan"),
        "VE" to ("Venezuela" to "Venezuela"),
        "VN" to ("Viet Nam" to "Vietnam"),
        "YE" to ("Yemen" to "Jemen"),
        "ZA" to ("South Africa" to "Südafrika"),
    )
}
