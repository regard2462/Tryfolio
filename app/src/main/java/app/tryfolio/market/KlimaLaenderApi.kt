package app.tryfolio.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap

// Climate change country data from clearly free OPEN sources (CC BY 4.0, without API key):
// 1. World Bank Climate Change Knowledge Portal (CCKP, CMIP6): warming (tas, p10/median/p90),
//    additional hot days above 35 degrees (hd35), hottest day (txx) and precipitation (pr)
//    for the scenarios SSP1-2.6, SSP2-4.5, SSP3-7.0 and SSP5-8.5 in 2040-2059 and 2080-2099.
// 2. World Bank Indicators API v2 (WDI): coastal population below 5 m, agriculture in GDP,
//    water stress, CO2 per capita, CO2 intensity of GDP, share of renewable electricity, resource rents.
// 3. Own, clearly marked exposure index from these two sources (no GDP forecast).
object KlimaLaenderApi {

    const val QUELLE_CCKP_NAME = "Weltbank CCKP / World Bank (CC BY 4.0)"
    const val QUELLE_CCKP_URL = "https://climateknowledgeportal.worldbank.org/"
    const val QUELLE_WB_URL = "https://data.worldbank.org/"
    const val QUELLE_CT_NAME = "Climate TRACE (CC BY 4.0)"
    const val QUELLE_CT_URL = "https://climatetrace.org/"

    private const val CCKP_BASIS = "https://cckpapi.worldbank.org/cckp/v1"
    private const val WB_BASIS = "https://api.worldbank.org/v2/country/all/indicator"
    private const val CACHE_MS = 24L * 3_600_000L

    // Climate TRACE v6 (CC BY 4.0, without key): emissions per country from satellite and sensor data, one country and one year per fetch
    private const val CT_BASIS = "https://api.climatetrace.org/v6/country/emissions"
    private const val CT_JAHRE_ZURUECK = 3

    // Verified World Bank identifiers (CC BY 4.0, mrnev=1)
    const val WB_KUESTE_5M = "EN.POP.EL5M.ZS"
    const val WB_AGRAR_BIP = "NV.AGR.TOTL.ZS"
    const val WB_WASSERSTRESS = "ER.H2O.FWST.ZS"
    const val WB_CO2_KOPF = "EN.GHG.CO2.PC.CE.AR5"
    const val WB_CO2_INTENSITAET = "EN.GHG.CO2.RT.GDP.KD"
    const val WB_ERNEUERBAR = "EG.ELC.RNEW.ZS"
    const val WB_ROHSTOFFRENTEN = "NY.GDP.TOTL.RT.ZS"

    val WB_KENNUNGEN = listOf(
        WB_KUESTE_5M,
        WB_AGRAR_BIP,
        WB_WASSERSTRESS,
        WB_CO2_KOPF,
        WB_CO2_INTENSITAET,
        WB_ERNEUERBAR,
        WB_ROHSTOFFRENTEN,
    )

    enum class Szenario(val code: String, val kurz: String) {
        SSP126("ssp126", "SSP1-2.6"),
        SSP245("ssp245", "SSP2-4.5"),
        SSP370("ssp370", "SSP3-7.0"),
        SSP585("ssp585", "SSP5-8.5"),
    }

    enum class Zeitraum(val code: String, val kurz: String) {
        MITTE("2040-2059", "2040-59"),
        ENDE("2080-2099", "2080-99"),
    }

    enum class ExpositionsStufe {
        NIEDRIG,
        MITTEL,
        ERHOEHT,
        HOCH,
    }

    data class CckpSpanne(
        val median: Double,
        val p10: Double? = null,
        val p90: Double? = null,
    )

    data class CckpLandStand(
        val iso3: String,
        val szenario: Szenario,
        val zeitraum: Zeitraum,
        val erwaermungGrad: CckpSpanne? = null,
        val heisseTage35: Double? = null,
        val heissesterTagGrad: Double? = null,
        val niederschlagMm: Double? = null,
    ) {
        val vorhanden: Boolean
            get() = erwaermungGrad != null || heisseTage35 != null || heissesterTagGrad != null || niederschlagMm != null
    }

    data class WbWert(
        val wert: Double,
        val jahr: Int,
    )

    data class WbKlimaProfil(
        val iso3: String,
        val kuesteUnter5mPct: WbWert? = null,
        val landwirtschaftBipPct: WbWert? = null,
        val wasserstressPct: WbWert? = null,
        val co2JeKopfT: WbWert? = null,
        val co2IntensitaetBip: WbWert? = null,
        val erneuerbarStromPct: WbWert? = null,
        val rohstoffrentenPct: WbWert? = null,
    ) {
        val vorhanden: Boolean
            get() = kuesteUnter5mPct != null || landwirtschaftBipPct != null || wasserstressPct != null ||
                co2JeKopfT != null || co2IntensitaetBip != null || erneuerbarStromPct != null ||
                rohstoffrentenPct != null
    }

    data class ExpositionsIndex(
        val punktzahl: Double,
        val stufe: ExpositionsStufe,
        val physisch: Double?,
        val uebergang: Double?,
        val genutzteFaktoren: Int,
        val moeglicheFaktoren: Int,
    )

    // Emissions of a country in a year: million tonnes of CO2 equivalents (100-year value), rank among all countries, share of world emissions
    data class ClimateTraceLand(
        val iso3: String,
        val jahr: Int,
        val co2eMegatonnen: Double,
        val rang: Int?,
        val weltAnteilProzent: Double?,
        // World total of the same year in million t; serves to check whether the year is complete
        val weltMegatonnen: Double? = null,
    )

    data class KlimaLandDaten(
        val iso3: String,
        val cckp: CckpLandStand?,
        val weltbank: WbKlimaProfil?,
        val exposition: ExpositionsIndex?,
        val climateTrace: ClimateTraceLand? = null,
    ) {
        val vorhanden: Boolean
            get() = cckp?.vorhanden == true || weltbank?.vorhanden == true || climateTrace != null
    }

    private class CacheEintrag<T>(val wert: T, val zeit: Long)

    private val api by lazy { MarketApi() }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA, "Accept" to "application/json")

    private val cckpCache = ConcurrentHashMap<String, CacheEintrag<CckpLandStand>>()
    private val wbCache = ConcurrentHashMap<String, CacheEintrag<Map<String, WbWert>>>()
    private val wbLock = Mutex()
    private val ctCache = ConcurrentHashMap<String, CacheEintrag<ClimateTraceLand>>()

    // ------------------------------------------------------------ URL construction

    // Eleven underscore fields according to the CCKP v1 specification.
    fun cckpUrl(
        iso3Liste: String,
        variable: String,
        zeitraum: Zeitraum,
        szenario: Szenario,
        perzentil: String = "median",
    ): String {
        val normIso = iso3Liste.trim().uppercase()
        val spez = "cmip6-x0.25_climatology_${variable}_anomaly_annual_${zeitraum.code}_${perzentil}_${szenario.code}_ensemble_all_mean"
        return "$CCKP_BASIS/$spez/$normIso?_format=json"
    }

    fun worldBankUrl(kennung: String): String =
        "$WB_BASIS/$kennung?format=json&mrnev=1&per_page=400"

    // Without countries= the interface only delivers a total row "all", therefore always with the country code
    fun climateTraceUrl(iso3: String, jahr: Int): String =
        "$CT_BASIS?since=$jahr&to=$jahr&countries=${iso3.trim().uppercase()}"

    // ------------------------------------------------------------ Parser

    // Parses CCKP responses of the form {"metadata":{"status":"success"},"data":{"DEU":{"2040-07":1.34}}}
    // as well as multi-level responses {"data":{"tas":{"DEU":{"2040-07":1.34}}}}.
    fun parseCckpAnomalie(text: String, variable: String? = null): Map<String, Double> = runCatching {
        val wurzel = json.parseToJsonElement(text) as? JsonObject ?: return emptyMap()
        val status = (wurzel["metadata"] as? JsonObject)?.get("status")?.jsonPrimitive?.contentOrNull
        if (status != null && !status.equals("success", ignoreCase = true)) return emptyMap()
        val datenObj = wurzel["data"] as? JsonObject ?: return emptyMap()

        val zielEbene = if (variable != null && datenObj[variable] is JsonObject) {
            datenObj[variable] as JsonObject
        } else {
            datenObj
        }

        val ergebnis = LinkedHashMap<String, Double>()
        for ((isoRaw, eintrag) in zielEbene) {
            val iso3 = isoRaw.trim().uppercase()
            if (iso3.length != 3) continue
            val zeitObj = eintrag as? JsonObject ?: continue
            var gefunden: Double? = null
            for ((_, wertEl) in zeitObj) {
                if (wertEl is JsonNull) continue
                val zahl = wertEl.jsonPrimitive.doubleOrNull?.takeIf { it.isFinite() }
                if (zahl != null) {
                    gefunden = zahl
                    break
                }
            }
            if (gefunden != null) {
                ergebnis[iso3] = gefunden
            }
        }
        ergebnis
    }.getOrDefault(emptyMap())

    fun parseCckpWertFuerLand(text: String, iso3: String, variable: String? = null): Double? {
        val norm = iso3.trim().uppercase()
        if (norm.length != 3) return null
        return parseCckpAnomalie(text, variable)[norm]
    }

    // Parses World Bank Indicator API v2: [ {seite}, [ {countryiso3code, date, value}, ... ] ].
    // Entries with empty ISO3 or null value are discarded.
    fun parseWorldBankIndicator(text: String): Map<String, WbWert> = runCatching {
        val wurzel = json.parseToJsonElement(text) as? JsonArray ?: return emptyMap()
        val liste = wurzel.getOrNull(1) as? JsonArray ?: return emptyMap()
        val aus = LinkedHashMap<String, WbWert>()
        for (e in liste) {
            val o = e as? JsonObject ?: continue
            val iso3 = o["countryiso3code"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase()
            if (iso3 == null || iso3.length != 3) continue
            val wertEl = o["value"] ?: continue
            if (wertEl is JsonNull) continue
            val zahl = wertEl.jsonPrimitive.doubleOrNull?.takeIf { it.isFinite() } ?: continue
            val jahr = o["date"]?.jsonPrimitive?.contentOrNull?.take(4)?.toIntOrNull() ?: continue
            val alt = aus[iso3]
            if (alt == null || alt.jahr < jahr) {
                aus[iso3] = WbWert(wert = zahl, jahr = jahr)
            }
        }
        aus
    }.getOrDefault(emptyMap())

    private fun numberOrNull(el: kotlinx.serialization.json.JsonElement?): Double? =
        (el as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull?.takeIf { it.isFinite() }

    // Parses the response of Climate TRACE v6: list with one entry per country ({country, rank, emissions{co2e_100yr}, worldEmissions{co2e_100yr}}, tonnes).
    // The source does not state the share of the world, it is computed from both totals. Null without an entry for the country or without a positive quantity.
    fun parseClimateTrace(text: String, iso3: String, jahr: Int): ClimateTraceLand? = runCatching {
        val norm = iso3.trim().uppercase()
        val liste = json.parseToJsonElement(text) as? JsonArray ?: return@runCatching null
        val o = liste.firstNotNullOfOrNull { e ->
            (e as? JsonObject)?.takeIf { it["country"]?.jsonPrimitive?.contentOrNull?.trim().equals(norm, ignoreCase = true) }
        } ?: return@runCatching null
        val co2e = numberOrNull((o["emissions"] as? JsonObject)?.get("co2e_100yr"))?.takeIf { it > 0.0 } ?: return@runCatching null
        val welt = numberOrNull((o["worldEmissions"] as? JsonObject)?.get("co2e_100yr"))?.takeIf { it > 0.0 }
        val rang = numberOrNull(o["rank"])?.toInt()?.takeIf { it > 0 }
        ClimateTraceLand(norm, jahr, co2e / 1_000_000.0, rang, welt?.let { (co2e / it * 100.0).takeIf { a -> a.isFinite() && a <= 100.0 } }, welt?.div(1_000_000.0))
    }.getOrNull()

    // Climate TRACE sums whatever months are there: a started year would look like an annual value. The latest year is chosen whose world total
    // is not more than five percent below that of the previous year (without previous year or world total it counts as complete). kandidaten: latest year first.
    fun pickClimateYear(kandidaten: List<ClimateTraceLand>): ClimateTraceLand? = kandidaten.sortedByDescending { it.jahr }.let { l ->
        l.firstOrNull { k ->
            val vor = l.firstOrNull { it.jahr == k.jahr - 1 }
            val w = k.weltMegatonnen
            val wv = vor?.weltMegatonnen
            w == null || wv == null || w >= wv * 0.95
        }
    }

    // ------------------------------------------------------------ Exposure index (own calculation)

    private fun scaleToHundred(wert: Double, maxWert: Double): Double =
        ((wert / maxWert) * 100.0).coerceIn(0.0, 100.0)

    // Own, transparent calculation from CCKP + World Bank (no third-party ranking, no GDP forecast).
    // Missing values are never counted as 0; the weights are normalized to the available factors.
    // Physical (70 %): warming (25), hot days >35 C (15), coast <5 m (10), agriculture in GDP (10), water stress (10).
    // Transition (30 %): CO2 intensity of GDP (15), resource rents in GDP (15).
    fun computeExposureIndex(cckp: CckpLandStand?, wb: WbKlimaProfil?): ExpositionsIndex? {
        val physischPosten = ArrayList<Pair<Double, Double>>(5)
        val uebergangPosten = ArrayList<Pair<Double, Double>>(2)

        cckp?.erwaermungGrad?.median?.takeIf { it.isFinite() }?.let {
            physischPosten += scaleToHundred(it, 5.0) to 0.25
        }
        cckp?.heisseTage35?.takeIf { it.isFinite() }?.let {
            physischPosten += scaleToHundred(it, 60.0) to 0.15
        }
        wb?.kuesteUnter5mPct?.wert?.takeIf { it.isFinite() }?.let {
            physischPosten += scaleToHundred(it, 30.0) to 0.10
        }
        wb?.landwirtschaftBipPct?.wert?.takeIf { it.isFinite() }?.let {
            physischPosten += scaleToHundred(it, 30.0) to 0.10
        }
        wb?.wasserstressPct?.wert?.takeIf { it.isFinite() }?.let {
            physischPosten += scaleToHundred(it, 100.0) to 0.10
        }

        wb?.co2IntensitaetBip?.wert?.takeIf { it.isFinite() }?.let {
            uebergangPosten += scaleToHundred(it, 1.2) to 0.15
        }
        wb?.rohstoffrentenPct?.wert?.takeIf { it.isFinite() }?.let {
            uebergangPosten += scaleToHundred(it, 25.0) to 0.15
        }

        val alle = physischPosten + uebergangPosten
        if (alle.size < 2) return null

        fun weightedMean(posten: List<Pair<Double, Double>>): Double? {
            if (posten.isEmpty()) return null
            val gewichtSumme = posten.sumOf { it.second }
            if (gewichtSumme <= 0.0) return null
            return posten.sumOf { it.first * it.second } / gewichtSumme
        }

        val gesamt = weightedMean(alle) ?: return null
        val physisch = weightedMean(physischPosten)
        val uebergang = weightedMean(uebergangPosten)
        val stufe = when {
            gesamt < 25.0 -> ExpositionsStufe.NIEDRIG
            gesamt < 50.0 -> ExpositionsStufe.MITTEL
            gesamt < 70.0 -> ExpositionsStufe.ERHOEHT
            else -> ExpositionsStufe.HOCH
        }
        return ExpositionsIndex(
            punktzahl = gesamt.coerceIn(0.0, 100.0),
            stufe = stufe,
            physisch = physisch?.coerceIn(0.0, 100.0),
            uebergang = uebergang?.coerceIn(0.0, 100.0),
            genutzteFaktoren = alle.size,
            moeglicheFaktoren = 7,
        )
    }

    // ------------------------------------------------------------ Fetch with 24h cache

    private suspend fun fetchTextOrNull(url: String, maxBytes: Int = 512_000): String? = try {
        api.buildRequest(url, kopf, max = maxBytes).takeIf { it.ok }?.text
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    suspend fun loadCckpCountry(
        iso3: String,
        szenario: Szenario = Szenario.SSP245,
        zeitraum: Zeitraum = Zeitraum.MITTE,
    ): CckpLandStand? {
        val norm = iso3.trim().uppercase()
        if (norm.length != 3) return null
        val cacheId = "$norm|${szenario.code}|${zeitraum.code}"
        val jetzt = System.currentTimeMillis()
        cckpCache[cacheId]?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }

        val geladen = coroutineScope {
            val tasMedJob = async { fetchTextOrNull(cckpUrl(norm, "tas", zeitraum, szenario, "median")) }
            val tasP10Job = async { fetchTextOrNull(cckpUrl(norm, "tas", zeitraum, szenario, "p10")) }
            val tasP90Job = async { fetchTextOrNull(cckpUrl(norm, "tas", zeitraum, szenario, "p90")) }
            val hd35Job = async { fetchTextOrNull(cckpUrl(norm, "hd35", zeitraum, szenario, "median")) }
            val txxJob = async { fetchTextOrNull(cckpUrl(norm, "txx", zeitraum, szenario, "median")) }
            val prJob = async { fetchTextOrNull(cckpUrl(norm, "pr", zeitraum, szenario, "median")) }

            val tasMed = tasMedJob.await()?.let { parseCckpWertFuerLand(it, norm, "tas") }
            val tasP10 = tasP10Job.await()?.let { parseCckpWertFuerLand(it, norm, "tas") }
            val tasP90 = tasP90Job.await()?.let { parseCckpWertFuerLand(it, norm, "tas") }
            val hd35 = hd35Job.await()?.let { parseCckpWertFuerLand(it, norm, "hd35") }
            val txx = txxJob.await()?.let { parseCckpWertFuerLand(it, norm, "txx") }
            val pr = prJob.await()?.let { parseCckpWertFuerLand(it, norm, "pr") }

            val erwaermung = tasMed?.let { CckpSpanne(median = it, p10 = tasP10, p90 = tasP90) }
            CckpLandStand(
                iso3 = norm,
                szenario = szenario,
                zeitraum = zeitraum,
                erwaermungGrad = erwaermung,
                heisseTage35 = hd35,
                heissesterTagGrad = txx,
                niederschlagMm = pr,
            )
        }

        return if (geladen.vorhanden) {
            cckpCache[cacheId] = CacheEintrag(geladen, System.currentTimeMillis())
            geladen
        } else {
            cckpCache[cacheId]?.wert
        }
    }

    private suspend fun loadWorldBankSeries(kennung: String): Map<String, WbWert> {
        val jetzt = System.currentTimeMillis()
        wbCache[kennung]?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        return wbLock.withLock {
            val now = System.currentTimeMillis()
            wbCache[kennung]?.takeIf { now - it.zeit < CACHE_MS }?.let { return@withLock it.wert }
            val text = fetchTextOrNull(worldBankUrl(kennung), maxBytes = 1_500_000)
            val gelesen = text?.let(::parseWorldBankIndicator).orEmpty()
            if (gelesen.isNotEmpty()) {
                wbCache[kennung] = CacheEintrag(gelesen, now)
                gelesen
            } else {
                wbCache[kennung]?.wert.orEmpty()
            }
        }
    }

    suspend fun loadWorldBankProfile(iso3: String): WbKlimaProfil? {
        val norm = iso3.trim().uppercase()
        if (norm.length != 3) return null
        val profil = coroutineScope {
            val kuesteJob = async { loadWorldBankSeries(WB_KUESTE_5M)[norm] }
            val agrarJob = async { loadWorldBankSeries(WB_AGRAR_BIP)[norm] }
            val wasserJob = async { loadWorldBankSeries(WB_WASSERSTRESS)[norm] }
            val co2KopfJob = async { loadWorldBankSeries(WB_CO2_KOPF)[norm] }
            val co2IntJob = async { loadWorldBankSeries(WB_CO2_INTENSITAET)[norm] }
            val erneuerbarJob = async { loadWorldBankSeries(WB_ERNEUERBAR)[norm] }
            val rentenJob = async { loadWorldBankSeries(WB_ROHSTOFFRENTEN)[norm] }
            WbKlimaProfil(
                iso3 = norm,
                kuesteUnter5mPct = kuesteJob.await(),
                landwirtschaftBipPct = agrarJob.await(),
                wasserstressPct = wasserJob.await(),
                co2JeKopfT = co2KopfJob.await(),
                co2IntensitaetBip = co2IntJob.await(),
                erneuerbarStromPct = erneuerbarJob.await(),
                rohstoffrentenPct = rentenJob.await(),
            )
        }
        return profil.takeIf { it.vorhanden }
    }

    // The latest year with data: Climate TRACE delivers a full year with a delay, therefore from the previous year up to three years back
    suspend fun loadClimateTrace(iso3: String): ClimateTraceLand? {
        val norm = iso3.trim().uppercase()
        if (norm.length != 3) return null
        val jetzt = System.currentTimeMillis()
        ctCache[norm]?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        val dieses = java.time.Year.now().value
        val kandidaten = coroutineScope {
            ((dieses - 1) downTo (dieses - CT_JAHRE_ZURUECK)).map { jahr ->
                async { fetchTextOrNull(climateTraceUrl(norm, jahr), maxBytes = 64_000)?.let { parseClimateTrace(it, norm, jahr) } }
            }.mapNotNull { it.await() }
        }
        val land = pickClimateYear(kandidaten)
        if (land != null) ctCache[norm] = CacheEintrag(land, System.currentTimeMillis())
        return land ?: ctCache[norm]?.wert
    }

    suspend fun loadCountryStats(
        iso3: String,
        szenario: Szenario = Szenario.SSP245,
        zeitraum: Zeitraum = Zeitraum.MITTE,
    ): KlimaLandDaten? {
        val norm = iso3.trim().uppercase()
        if (norm.length != 3) return null
        val (cckp, wb, ct) = coroutineScope {
            val cckpJob = async { loadCckpCountry(norm, szenario, zeitraum) }
            val wbJob = async { loadWorldBankProfile(norm) }
            val ctJob = async { loadClimateTrace(norm) }
            Triple(cckpJob.await(), wbJob.await(), ctJob.await())
        }
        val exposition = computeExposureIndex(cckp, wb)
        val ergebnis = KlimaLandDaten(
            iso3 = norm,
            cckp = cckp,
            weltbank = wb,
            exposition = exposition,
            climateTrace = ct,
        )
        return ergebnis.takeIf { it.vorhanden }
    }
}
