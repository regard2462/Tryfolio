package app.tryfolio.market

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Open energy and agricultural data without an API key:
// 1. Ember Energy Open Data (CC BY 4.0): electricity mix (solar, wind, nuclear, coal, gas) and CO2 intensity per country/world.
// 2. FAO Food Price Index (CC BY 4.0): worldwide food price index (total, meat, dairy, cereals, oils, sugar).
// Both sources use a 24-hour RAM cache and stay silently fault-tolerant on network or format errors.
object EmberFaoApi {

    const val QUELLE_EMBER = "Ember (CC BY 4.0)"
    const val EMBER_URL = "https://ember-energy.org/data/"
    const val EMBER_CSV_URL = "https://files.ember-energy.org/public-downloads/generation/outputs/release_generation_yearly_global.csv"

    const val QUELLE_FAO = "FAO (CC BY 4.0)"
    const val FAO_URL = "https://www.fao.org/worldfoodsituation/foodpricesindex/"
    const val FAO_CSV_URL = "https://www.fao.org/media/docs/worldfoodsituationlibraries/wfs-library/food_price_indices_data.csv"

    private const val CACHE_MS = 24L * 3_600_000L

    private val api by lazy { MarketApi() }
    private val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA, "Accept" to "text/csv,text/plain,*/*")

    data class EmberStromMix(
        val land: String,
        val iso3: String,
        val jahr: Int,
        val solarPct: Double? = null,
        val windPct: Double? = null,
        val kernkraftPct: Double? = null,
        val kohlePct: Double? = null,
        val gasPct: Double? = null,
        val co2Intensitaet: Double? = null,
    ) {
        val vorhanden: Boolean
            get() = solarPct != null || windPct != null || kernkraftPct != null ||
                kohlePct != null || gasPct != null || co2Intensitaet != null
    }

    data class FaoMonat(
        val monat: String,
        val gesamt: Double,
        val fleisch: Double? = null,
        val milch: Double? = null,
        val getreide: Double? = null,
        val oele: Double? = null,
        val zucker: Double? = null,
    )

    data class FaoStand(
        val aktuell: FaoMonat,
        val vorjahr: FaoMonat? = null,
        val vorjahrAenderungPct: Double? = null,
    )

    private class CacheEintrag<T>(val wert: T, val zeit: Long)

    private val emberLock = Mutex()
    private val faoLock = Mutex()

    @Volatile
    private var emberCache: CacheEintrag<Map<String, EmberStromMix>>? = null

    @Volatile
    private var faoCache: CacheEintrag<FaoStand>? = null

    private val ISO2_ZU_ISO3 = mapOf(
        "AT" to "AUT", "AU" to "AUS", "BE" to "BEL", "BG" to "BGR", "BR" to "BRA",
        "CA" to "CAN", "CH" to "CHE", "CL" to "CHL", "CN" to "CHN", "CY" to "CYP",
        "CZ" to "CZE", "DE" to "DEU", "DK" to "DNK", "EE" to "EST", "EG" to "EGY",
        "ES" to "ESP", "FI" to "FIN", "FR" to "FRA", "GB" to "GBR", "GR" to "GRC",
        "HK" to "HKG", "HR" to "HRV", "HU" to "HUN", "ID" to "IDN", "IE" to "IRL",
        "IL" to "ISR", "IN" to "IND", "IS" to "ISL", "IT" to "ITA", "JP" to "JPN",
        "KR" to "KOR", "LT" to "LTU", "LU" to "LUX", "LV" to "LVA", "MT" to "MLT",
        "MX" to "MEX", "MY" to "MYS", "NL" to "NLD", "NO" to "NOR", "NZ" to "NZL",
        "PH" to "PHL", "PL" to "POL", "PT" to "PRT", "RO" to "ROU", "RU" to "RUS",
        "SA" to "SAU", "SE" to "SWE", "SG" to "SGP", "SI" to "SVN", "SK" to "SVK",
        "TH" to "THA", "TR" to "TUR", "TW" to "TWN", "UA" to "UKR", "US" to "USA",
        "VN" to "VNM", "ZA" to "ZAF", "EU" to "EU", "WORLD" to "WORLD",
    )

    fun iso2ToIso3(iso2: String): String? = ISO2_ZU_ISO3[iso2.trim().uppercase()]

    // Splits a CSV line cleanly, taking quotation marks into account.
    internal fun splitCsvLine(zeile: String): List<String> {
        val felder = ArrayList<String>(12)
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < zeile.length) {
            val c = zeile[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < zeile.length && zeile[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == ',' && !inQuotes -> {
                    felder += sb.toString().trim()
                    sb.setLength(0)
                }
                else -> sb.append(c)
            }
            i++
        }
        felder += sb.toString().trim()
        return felder
    }

    private fun parsePdfAmount(raw: String?): Double? =
        raw?.trim()?.replace(" ", "")?.toDoubleOrNull()?.takeIf { it.isFinite() }

    // ------------------------------------------------------------ Ember Energy CSV parser

    private class EmberSammler(
        val land: String,
        val iso3: String,
        var jahr: Int,
        var solar: Double? = null,
        var wind: Double? = null,
        var kernkraft: Double? = null,
        var kohle: Double? = null,
        var gas: Double? = null,
        var co2: Double? = null,
    ) {
        fun toElectricityMix() = EmberStromMix(
            land = land,
            iso3 = iso3,
            jahr = jahr,
            solarPct = solar,
            windPct = wind,
            kernkraftPct = kernkraft,
            kohlePct = kohle,
            gasPct = gas,
            co2Intensitaet = co2,
        )
    }

    // Parses Ember Yearly Electricity Data (long-format CSV) and delivers the newest year per country (ISO-3 or Area).
    fun parseEmberAlle(csv: String): Map<String, EmberStromMix> {
        val zeilen = csv.lineSequence().iterator()
        if (!zeilen.hasNext()) return emptyMap()

        var header: List<String>? = null
        while (zeilen.hasNext()) {
            val l = zeilen.next().trim()
            if (l.isEmpty()) continue
            val cols = splitCsvLine(l.removePrefix("\uFEFF"))
            if (cols.any { it.equals("Area", true) } && cols.any { it.equals("Year", true) } &&
                (cols.any { it.equals("Variable", true) } || cols.any { it.equals("Electricity source", true) })
            ) {
                header = cols
                break
            }
        }
        val h = header ?: return emptyMap()
        val idxArea = h.indexOfFirst { it.equals("Area", true) }
        val idxIso3 = h.indexOfFirst { it.equals("Country code", true) || it.equals("ISO 3 code", true) }
        val idxYear = h.indexOfFirst { it.equals("Year", true) }
        val idxCategory = h.indexOfFirst { it.equals("Category", true) }
        val idxVariable = h.indexOfFirst { it.equals("Variable", true) }
        val idxUnit = h.indexOfFirst { it.equals("Unit", true) }
        val idxValue = h.indexOfFirst { it.equals("Value", true) }
        // New format (since 2026): one line per source with share of generation, total generation carries the CO2 intensity
        val idxQuelle = h.indexOfFirst { it.equals("Electricity source", true) }
        val idxAnteil = h.indexOfFirst { it.equals("Share of generation (%)", true) }
        val idxIntensitaet = h.indexOfFirst { it.startsWith("Emissions intensity", true) }
        val neu = idxQuelle >= 0 && idxAnteil >= 0 && idxIntensitaet >= 0
        if (idxArea < 0 || idxYear < 0 || (!neu && (idxVariable < 0 || idxValue < 0))) return emptyMap()

        val proSchluessel = HashMap<String, EmberSammler>()
        while (zeilen.hasNext()) {
            val roh = zeilen.next()
            if (roh.isBlank()) continue
            val cols = splitCsvLine(roh)
            val area = cols.getOrNull(idxArea).orEmpty()
            val iso3Raw = if (idxIso3 >= 0) cols.getOrNull(idxIso3).orEmpty().uppercase() else ""
            val jahr = cols.getOrNull(idxYear)?.toIntOrNull() ?: continue
            val variableRoh = cols.getOrNull(if (neu) idxQuelle else idxVariable).orEmpty()
            val intensitaetsZeile = neu && variableRoh.equals("Total generation", true)
            val variable = if (intensitaetsZeile) "CO2 intensity" else variableRoh
            val unit = if (neu) (if (intensitaetsZeile) "gCO2/kWh" else "%") else if (idxUnit >= 0) cols.getOrNull(idxUnit).orEmpty() else ""
            val category = if (idxCategory >= 0) cols.getOrNull(idxCategory).orEmpty() else ""
            val wert = parsePdfAmount(cols.getOrNull(if (!neu) idxValue else if (intensitaetsZeile) idxIntensitaet else idxAnteil)) ?: continue

            val feld = when {
                variable.equals("Solar", true) && unit == "%" && (category.isEmpty() || category.equals("Electricity generation", true)) -> 1
                variable.equals("Wind", true) && unit == "%" && (category.isEmpty() || category.equals("Electricity generation", true)) -> 2
                variable.equals("Nuclear", true) && unit == "%" && (category.isEmpty() || category.equals("Electricity generation", true)) -> 3
                variable.equals("Coal", true) && unit == "%" && (category.isEmpty() || category.equals("Electricity generation", true)) -> 4
                variable.equals("Gas", true) && unit == "%" && (category.isEmpty() || category.equals("Electricity generation", true)) -> 5
                variable.equals("CO2 intensity", true) && (unit.isEmpty() || unit.contains("gCO2", true)) -> 6
                else -> 0
            }
            if (feld == 0) continue

            val schluessel = iso3Raw.ifEmpty { area.uppercase() }
            if (schluessel.isEmpty()) continue
            val bisher = proSchluessel[schluessel]
            val ziel = when {
                bisher == null -> EmberSammler(area, iso3Raw.ifEmpty { schluessel }, jahr).also { proSchluessel[schluessel] = it }
                jahr > bisher.jahr -> EmberSammler(area, iso3Raw.ifEmpty { schluessel }, jahr).also { proSchluessel[schluessel] = it }
                jahr == bisher.jahr -> bisher
                else -> continue
            }
            when (feld) {
                1 -> ziel.solar = wert
                2 -> ziel.wind = wert
                3 -> ziel.kernkraft = wert
                4 -> ziel.kohle = wert
                5 -> ziel.gas = wert
                6 -> ziel.co2 = wert
            }
        }
        return proSchluessel.mapValues { it.value.toElectricityMix() }.filterValues { it.vorhanden }
    }

    // Parses one country specifically (ISO-2, ISO-3 or Area name such as "World") from an Ember CSV.
    fun parseEmberCsv(csv: String, zielLand: String): EmberStromMix? {
        val alle = parseEmberAlle(csv)
        if (alle.isEmpty()) return null
        val norm = zielLand.trim().uppercase()
        val iso3 = iso2ToIso3(norm) ?: norm
        return alle[iso3] ?: alle[norm] ?: alle.values.firstOrNull { it.land.equals(zielLand.trim(), true) }
    }

    // ------------------------------------------------------------ FAO Food Price Index CSV parser

    fun parseFaoCsv(csv: String): List<FaoMonat> {
        val zeilen = csv.lineSequence().iterator()
        var header: List<String>? = null
        while (zeilen.hasNext()) {
            val l = zeilen.next().trim().removePrefix("\uFEFF")
            if (l.isEmpty()) continue
            val cols = splitCsvLine(l)
            if (cols.any { it.equals("Date", true) } && cols.any { it.contains("Food Price Index", true) }) {
                header = cols
                break
            }
        }
        val h = header ?: return emptyList()
        val idxDate = h.indexOfFirst { it.equals("Date", true) }
        val idxGesamt = h.indexOfFirst { it.contains("Food Price Index", true) }
        val idxFleisch = h.indexOfFirst { it.equals("Meat", true) }
        val idxMilch = h.indexOfFirst { it.equals("Dairy", true) }
        val idxGetreide = h.indexOfFirst { it.equals("Cereals", true) }
        val idxOele = h.indexOfFirst { it.equals("Oils", true) }
        val idxZucker = h.indexOfFirst { it.equals("Sugar", true) }
        if (idxDate < 0 || idxGesamt < 0) return emptyList()

        val monatMuster = Regex("^(\\d{4}-\\d{2})")
        val liste = ArrayList<FaoMonat>()
        while (zeilen.hasNext()) {
            val roh = zeilen.next().trim()
            if (roh.isEmpty()) continue
            val cols = splitCsvLine(roh)
            val dateRaw = cols.getOrNull(idxDate).orEmpty()
            val monat = monatMuster.find(dateRaw)?.groupValues?.get(1) ?: continue
            val gesamt = parsePdfAmount(cols.getOrNull(idxGesamt)) ?: continue
            liste += FaoMonat(
                monat = monat,
                gesamt = gesamt,
                fleisch = if (idxFleisch >= 0) parsePdfAmount(cols.getOrNull(idxFleisch)) else null,
                milch = if (idxMilch >= 0) parsePdfAmount(cols.getOrNull(idxMilch)) else null,
                getreide = if (idxGetreide >= 0) parsePdfAmount(cols.getOrNull(idxGetreide)) else null,
                oele = if (idxOele >= 0) parsePdfAmount(cols.getOrNull(idxOele)) else null,
                zucker = if (idxZucker >= 0) parsePdfAmount(cols.getOrNull(idxZucker)) else null,
            )
        }
        return liste.sortedBy { it.monat }
    }

    fun parseFaoStand(csv: String): FaoStand? {
        val reihe = parseFaoCsv(csv)
        val aktuell = reihe.lastOrNull() ?: return null
        val jahr = aktuell.monat.substring(0, 4).toIntOrNull()
        val monatTeil = aktuell.monat.substring(5, 7)
        val vorjahrKey = jahr?.let { "${it - 1}-$monatTeil" }
        val vorjahr = vorjahrKey?.let { key -> reihe.lastOrNull { it.monat == key } }
        val aenderung = vorjahr?.takeIf { it.gesamt > 0.0 }?.let { ((aktuell.gesamt - it.gesamt) / it.gesamt) * 100.0 }
        return FaoStand(aktuell = aktuell, vorjahr = vorjahr, vorjahrAenderungPct = aenderung)
    }

    // ------------------------------------------------------------ Fetch with 24h cache

    suspend fun loadEmber(iso2: String, fallbackWelt: Boolean = true): EmberStromMix? {
        val jetzt = System.currentTimeMillis()
        val cachedMap = emberCache?.takeIf { jetzt - it.zeit < CACHE_MS }?.wert
        val karte = cachedMap ?: emberLock.withLock {
            val now = System.currentTimeMillis()
            emberCache?.takeIf { now - it.zeit < CACHE_MS }?.wert ?: run {
                val text = runCatching { api.buildRequest(EMBER_CSV_URL, kopf, max = 30_000_000).takeIf { it.ok }?.text }.getOrNull()
                val gelesen = text?.let(::parseEmberAlle).orEmpty()
                if (gelesen.isNotEmpty()) {
                    emberCache = CacheEintrag(gelesen, now)
                    gelesen
                } else {
                    emberCache?.wert.orEmpty()
                }
            }
        }
        if (karte.isEmpty()) return null
        val norm = iso2.trim().uppercase()
        val iso3 = iso2ToIso3(norm) ?: norm
        return karte[iso3] ?: karte[norm] ?: if (fallbackWelt) karte["WORLD"] else null
    }

    suspend fun loadFao(): FaoStand? {
        val jetzt = System.currentTimeMillis()
        faoCache?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        return faoLock.withLock {
            val now = System.currentTimeMillis()
            faoCache?.takeIf { now - it.zeit < CACHE_MS }?.let { return@withLock it.wert }
            val text = runCatching { api.buildRequest(FAO_CSV_URL, kopf, max = 2_000_000).takeIf { it.ok }?.text }.getOrNull()
            val stand = text?.let(::parseFaoStand)
            if (stand != null) {
                faoCache = CacheEintrag(stand, now)
                stand
            } else {
                faoCache?.wert
            }
        }
    }
}
