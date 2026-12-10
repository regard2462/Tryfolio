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

// Klimawandel-Laenderdaten aus eindeutig freien OFFEN-Quellen (CC BY 4.0, ohne API-Schluessel):
// 1. World Bank Climate Change Knowledge Portal (CCKP, CMIP6): Erwaermung (tas, p10/median/p90),
//    zusaetzliche heisse Tage ueber 35 Grad (hd35), heissester Tag (txx) und Niederschlag (pr)
//    fuer die Szenarien SSP1-2.6, SSP2-4.5, SSP3-7.0 und SSP5-8.5 in 2040-2059 sowie 2080-2099.
// 2. Weltbank-Indikatoren API v2 (WDI): Kuestenbevoelkerung unter 5 m, Landwirtschaft am BIP,
//    Wasserstress, CO2 je Kopf, CO2-Intensitaet des BIP, Anteil erneuerbarer Strom, Rohstoffrenten.
// 3. Eigener, klar gekennzeichneter Expositions-Index aus diesen beiden Quellen (keine BIP-Prognose).
object KlimaLaenderApi {

    const val QUELLE_CCKP_NAME = "Weltbank CCKP / World Bank (CC BY 4.0)"
    const val QUELLE_CCKP_URL = "https://climateknowledgeportal.worldbank.org/"
    const val QUELLE_WB_URL = "https://data.worldbank.org/"
    const val QUELLE_CT_NAME = "Climate TRACE (CC BY 4.0)"
    const val QUELLE_CT_URL = "https://climatetrace.org/"

    private const val CCKP_BASIS = "https://cckpapi.worldbank.org/cckp/v1"
    private const val WB_BASIS = "https://api.worldbank.org/v2/country/all/indicator"
    private const val CACHE_MS = 24L * 3_600_000L

    // Climate TRACE v6 (CC BY 4.0, ohne Schluessel): Emissionen je Land aus Satelliten- und Sensordaten, ein Land und ein Jahr je Abruf
    private const val CT_BASIS = "https://api.climatetrace.org/v6/country/emissions"
    private const val CT_JAHRE_ZURUECK = 3

    // Gepruefte Weltbank-Kennungen (CC BY 4.0, mrnev=1)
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

    // Emissionen eines Landes in einem Jahr: Millionen Tonnen CO2-Aequivalente (100-Jahre-Wert), Rang unter allen Laendern, Anteil an den Weltemissionen
    data class ClimateTraceLand(
        val iso3: String,
        val jahr: Int,
        val co2eMegatonnen: Double,
        val rang: Int?,
        val weltAnteilProzent: Double?,
        // Weltsumme desselben Jahres in Mio. t; dient der Probe, ob das Jahr voll ist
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

    // ------------------------------------------------------------ URL-Bau

    // Elf Unterstrich-Felder gemaess CCKP v1 Spezifikation.
    fun cckpAdresse(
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

    fun weltbankAdresse(kennung: String): String =
        "$WB_BASIS/$kennung?format=json&mrnev=1&per_page=400"

    // Ohne countries= liefert die Schnittstelle nur eine Summenzeile "all", deshalb immer mit dem Laenderkuerzel
    fun climateTraceAdresse(iso3: String, jahr: Int): String =
        "$CT_BASIS?since=$jahr&to=$jahr&countries=${iso3.trim().uppercase()}"

    // ------------------------------------------------------------ Parser

    // Parst CCKP-Antworten der Form {"metadata":{"status":"success"},"data":{"DEU":{"2040-07":1.34}}}
    // sowie mehrstufige Antworten {"data":{"tas":{"DEU":{"2040-07":1.34}}}}.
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

    // Parst Weltbank-Indikator-API v2: [ {seite}, [ {countryiso3code, date, value}, ... ] ].
    // Eintraege mit leerem ISO3 oder Wert null werden verworfen.
    fun parseWeltbankIndikator(text: String): Map<String, WbWert> = runCatching {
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

    private fun zahlOderNull(el: kotlinx.serialization.json.JsonElement?): Double? =
        (el as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull?.takeIf { it.isFinite() }

    // Parst die Antwort von Climate TRACE v6: Liste mit je einem Eintrag je Land ({country, rank, emissions{co2e_100yr}, worldEmissions{co2e_100yr}}, Tonnen).
    // Den Anteil an der Welt gibt die Quelle nicht an, er wird aus beiden Summen gerechnet. Null ohne Eintrag fuer das Land oder ohne positive Menge.
    fun parseClimateTrace(text: String, iso3: String, jahr: Int): ClimateTraceLand? = runCatching {
        val norm = iso3.trim().uppercase()
        val liste = json.parseToJsonElement(text) as? JsonArray ?: return@runCatching null
        val o = liste.firstNotNullOfOrNull { e ->
            (e as? JsonObject)?.takeIf { it["country"]?.jsonPrimitive?.contentOrNull?.trim().equals(norm, ignoreCase = true) }
        } ?: return@runCatching null
        val co2e = zahlOderNull((o["emissions"] as? JsonObject)?.get("co2e_100yr"))?.takeIf { it > 0.0 } ?: return@runCatching null
        val welt = zahlOderNull((o["worldEmissions"] as? JsonObject)?.get("co2e_100yr"))?.takeIf { it > 0.0 }
        val rang = zahlOderNull(o["rank"])?.toInt()?.takeIf { it > 0 }
        ClimateTraceLand(norm, jahr, co2e / 1_000_000.0, rang, welt?.let { (co2e / it * 100.0).takeIf { a -> a.isFinite() && a <= 100.0 } }, welt?.div(1_000_000.0))
    }.getOrNull()

    // Climate TRACE summiert, was an Monaten da ist: ein angefangenes Jahr sähe wie ein Jahreswert aus. Gewählt wird das jüngste Jahr, dessen Weltsumme
    // nicht mehr als fünf Prozent unter der des Vorjahres liegt (ohne Vorjahr oder ohne Weltsumme gilt es als voll). kandidaten: jüngstes Jahr zuerst.
    fun ctJahrWaehlen(kandidaten: List<ClimateTraceLand>): ClimateTraceLand? = kandidaten.sortedByDescending { it.jahr }.let { l ->
        l.firstOrNull { k ->
            val vor = l.firstOrNull { it.jahr == k.jahr - 1 }
            val w = k.weltMegatonnen
            val wv = vor?.weltMegatonnen
            w == null || wv == null || w >= wv * 0.95
        }
    }

    // ------------------------------------------------------------ Expositions-Index (eigene Rechnung)

    private fun skaliere(wert: Double, maxWert: Double): Double =
        ((wert / maxWert) * 100.0).coerceIn(0.0, 100.0)

    // Eigene, transparente Rechnung aus CCKP + Weltbank (keine Dritt-Rangliste, keine BIP-Prognose).
    // Fehlende Werte werden nie als 0 gewertet; die Gewichte werden auf die vorhandenen Faktoren normiert.
    // Physisch (70 %): Erwaermung (25), heisse Tage >35 C (15), Kueste <5 m (10), Agrar am BIP (10), Wasserstress (10).
    // Uebergang (30 %): CO2-Intensitaet des BIP (15), Rohstoffrenten am BIP (15).
    fun berechneExpositionsIndex(cckp: CckpLandStand?, wb: WbKlimaProfil?): ExpositionsIndex? {
        val physischPosten = ArrayList<Pair<Double, Double>>(5)
        val uebergangPosten = ArrayList<Pair<Double, Double>>(2)

        cckp?.erwaermungGrad?.median?.takeIf { it.isFinite() }?.let {
            physischPosten += skaliere(it, 5.0) to 0.25
        }
        cckp?.heisseTage35?.takeIf { it.isFinite() }?.let {
            physischPosten += skaliere(it, 60.0) to 0.15
        }
        wb?.kuesteUnter5mPct?.wert?.takeIf { it.isFinite() }?.let {
            physischPosten += skaliere(it, 30.0) to 0.10
        }
        wb?.landwirtschaftBipPct?.wert?.takeIf { it.isFinite() }?.let {
            physischPosten += skaliere(it, 30.0) to 0.10
        }
        wb?.wasserstressPct?.wert?.takeIf { it.isFinite() }?.let {
            physischPosten += skaliere(it, 100.0) to 0.10
        }

        wb?.co2IntensitaetBip?.wert?.takeIf { it.isFinite() }?.let {
            uebergangPosten += skaliere(it, 1.2) to 0.15
        }
        wb?.rohstoffrentenPct?.wert?.takeIf { it.isFinite() }?.let {
            uebergangPosten += skaliere(it, 25.0) to 0.15
        }

        val alle = physischPosten + uebergangPosten
        if (alle.size < 2) return null

        fun gewichtetesMittel(posten: List<Pair<Double, Double>>): Double? {
            if (posten.isEmpty()) return null
            val gewichtSumme = posten.sumOf { it.second }
            if (gewichtSumme <= 0.0) return null
            return posten.sumOf { it.first * it.second } / gewichtSumme
        }

        val gesamt = gewichtetesMittel(alle) ?: return null
        val physisch = gewichtetesMittel(physischPosten)
        val uebergang = gewichtetesMittel(uebergangPosten)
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

    // ------------------------------------------------------------ Abruf mit 24h-Cache

    private suspend fun holeText(url: String, maxBytes: Int = 512_000): String? = try {
        api.anfrage(url, kopf, max = maxBytes).takeIf { it.ok }?.text
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    suspend fun ladeCckpLand(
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
            val tasMedJob = async { holeText(cckpAdresse(norm, "tas", zeitraum, szenario, "median")) }
            val tasP10Job = async { holeText(cckpAdresse(norm, "tas", zeitraum, szenario, "p10")) }
            val tasP90Job = async { holeText(cckpAdresse(norm, "tas", zeitraum, szenario, "p90")) }
            val hd35Job = async { holeText(cckpAdresse(norm, "hd35", zeitraum, szenario, "median")) }
            val txxJob = async { holeText(cckpAdresse(norm, "txx", zeitraum, szenario, "median")) }
            val prJob = async { holeText(cckpAdresse(norm, "pr", zeitraum, szenario, "median")) }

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

    private suspend fun ladeWeltbankReihe(kennung: String): Map<String, WbWert> {
        val jetzt = System.currentTimeMillis()
        wbCache[kennung]?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        return wbLock.withLock {
            val now = System.currentTimeMillis()
            wbCache[kennung]?.takeIf { now - it.zeit < CACHE_MS }?.let { return@withLock it.wert }
            val text = holeText(weltbankAdresse(kennung), maxBytes = 1_500_000)
            val gelesen = text?.let(::parseWeltbankIndikator).orEmpty()
            if (gelesen.isNotEmpty()) {
                wbCache[kennung] = CacheEintrag(gelesen, now)
                gelesen
            } else {
                wbCache[kennung]?.wert.orEmpty()
            }
        }
    }

    suspend fun ladeWeltbankProfil(iso3: String): WbKlimaProfil? {
        val norm = iso3.trim().uppercase()
        if (norm.length != 3) return null
        val profil = coroutineScope {
            val kuesteJob = async { ladeWeltbankReihe(WB_KUESTE_5M)[norm] }
            val agrarJob = async { ladeWeltbankReihe(WB_AGRAR_BIP)[norm] }
            val wasserJob = async { ladeWeltbankReihe(WB_WASSERSTRESS)[norm] }
            val co2KopfJob = async { ladeWeltbankReihe(WB_CO2_KOPF)[norm] }
            val co2IntJob = async { ladeWeltbankReihe(WB_CO2_INTENSITAET)[norm] }
            val erneuerbarJob = async { ladeWeltbankReihe(WB_ERNEUERBAR)[norm] }
            val rentenJob = async { ladeWeltbankReihe(WB_ROHSTOFFRENTEN)[norm] }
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

    // Das juengste Jahr mit Daten: Climate TRACE liefert ein volles Jahr mit Verzug, deshalb vom Vorjahr bis zu drei Jahre zurueck
    suspend fun ladeClimateTrace(iso3: String): ClimateTraceLand? {
        val norm = iso3.trim().uppercase()
        if (norm.length != 3) return null
        val jetzt = System.currentTimeMillis()
        ctCache[norm]?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }
        val dieses = java.time.Year.now().value
        val kandidaten = coroutineScope {
            ((dieses - 1) downTo (dieses - CT_JAHRE_ZURUECK)).map { jahr ->
                async { holeText(climateTraceAdresse(norm, jahr), maxBytes = 64_000)?.let { parseClimateTrace(it, norm, jahr) } }
            }.mapNotNull { it.await() }
        }
        val land = ctJahrWaehlen(kandidaten)
        if (land != null) ctCache[norm] = CacheEintrag(land, System.currentTimeMillis())
        return land ?: ctCache[norm]?.wert
    }

    suspend fun ladeLand(
        iso3: String,
        szenario: Szenario = Szenario.SSP245,
        zeitraum: Zeitraum = Zeitraum.MITTE,
    ): KlimaLandDaten? {
        val norm = iso3.trim().uppercase()
        if (norm.length != 3) return null
        val (cckp, wb, ct) = coroutineScope {
            val cckpJob = async { ladeCckpLand(norm, szenario, zeitraum) }
            val wbJob = async { ladeWeltbankProfil(norm) }
            val ctJob = async { ladeClimateTrace(norm) }
            Triple(cckpJob.await(), wbJob.await(), ctJob.await())
        }
        val exposition = berechneExpositionsIndex(cckp, wb)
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
