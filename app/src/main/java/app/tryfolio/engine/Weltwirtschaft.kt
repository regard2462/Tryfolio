package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Economic data per country from the IMF DataMapper (World Economic Outlook), free and without a key.
// Response: {"values": {"<Kennung>": {"<ISO3>": {"<Jahr>": Zahl, ...}, ...}, ...}, "api": {...}}. Besides countries there are
// groups (EURO, WE, ...) and the world (WEOWORLD); Kosovo is called UVK, West Bank and Gaza WBG.
object Imf {
    const val WACHSTUM = "NGDP_RPCH"
    const val INFLATION = "PCPIPCH"
    const val ARBEITSLOS = "LUR"
    const val SCHULDEN = "GGXWDG_NGDP"
    const val LEISTUNG = "BCA_NGDPD"
    const val BIP = "NGDPD"
    // [Globus Wirtschaft] GDP per capita in dollars and at purchasing power parity, budget balance in % of GDP, population in millions,
    // share of world GDP (purchasing power) in %
    const val BIP_KOPF = "NGDPDPC"
    const val BIP_KOPF_KKP = "PPPPC"
    const val HAUSHALT = "GGXCNL_NGDP"
    const val BEVOELKERUNG = "LP"
    const val WELT_ANTEIL = "PPPSH"
    val INDIKATOREN = listOf(WACHSTUM, INFLATION, ARBEITSLOS, SCHULDEN, LEISTUNG, BIP, BIP_KOPF, BIP_KOPF_KKP, HAUSHALT, BEVOELKERUNG, WELT_ANTEIL)

    // State of the stored file: 2 with the five series above, 3 with years from 2000. Older states are reloaded once.
    const val STAND = 3

    // One query for all indicators, with all years (periods has no effect).
    val ADRESSE = "https://www.imf.org/external/datamapper/api/v1/" + INDIKATOREN.joinToString("/")

    // ID of the world in the data, under this ID in the data set
    const val WELT = "WEOWORLD"

    // Natural Earth calls Kosovo KOS and Palestine PSE, the IMF UVK and WBG.
    internal val IWF_ZU_KARTE = mapOf("UVK" to "KOS", "WBG" to "PSE")

    // From 2000: time slider of the globe and multi-year trend of the economic cycle phase
    const val ERSTES_JAHR = 2000

    // ID -> country (code of the map) -> year -> value
    // [Globus Gesamtbild 0.73] Substitute value for a series that the IMF does not carry for the country: the latest known value with
    // year and source (WB World Bank, UN United Nations, CIA World Factbook). It applies from the year of the value up to at most the
    // current year and at most MAX_ALTER years after it; forecast years stay empty.
    @Serializable
    data class ErsatzWert(val jahr: Int, val wert: Double, val quelle: String)

    // ersatz: ID -> country -> substitute value; not stored with the IMF fetch but applied afterwards (ImfErsatz).
    @Serializable
    data class Datensatz(
        val abgerufen: Long = 0L, val werte: Map<String, Map<String, Map<Int, Double>>> = emptyMap(), val stand: Int = 0,
        val ersatz: Map<String, Map<String, ErsatzWert>> = emptyMap(),
    )

    const val MAX_ALTER = 5

    // Substitute value that applies for this year; null if the IMF carries the year or there is no valid substitute.
    fun originOf(d: Datensatz, kennung: String, land: String, jahr: Int): ErsatzWert? {
        if (d.werte[kennung]?.get(land)?.get(jahr) != null) return null
        val e = d.ersatz[kennung]?.get(land) ?: return null
        return e.takeIf { jahr >= it.jahr && jahr <= runningYear() && jahr - it.jahr <= MAX_ALTER }
    }

    // [Speicher] Ask for the current year only once per minute: LocalDate.now() creates clock and time zone anew on every call, and herkunft
    // is asked for every number of a missing year (Gesamtbild: thousands of calls per computation).
    @Volatile private var jahrMinute = Long.MIN_VALUE
    @Volatile private var jahrMerk = 0
    private fun runningYear(): Int {
        val min = System.currentTimeMillis() / 60_000L
        if (min != jahrMinute) { jahrMerk = java.time.LocalDate.now().year; jahrMinute = min }
        return jahrMerk
    }

    // Only a value of exactly this year (IMF or substitute in the year of the substitute value), without carrying forward
    fun exactImfValue(d: Datensatz, kennung: String, land: String, jahr: Int): Double? =
        d.werte[kennung]?.get(land)?.get(jahr) ?: d.ersatz[kennung]?.get(land)?.takeIf { it.jahr == jahr }?.wert

    private val json = Json { ignoreUnknownKeys = true }

    // Reads the response. gueltig: the country codes of the map; everything else (groups) is dropped, the world stays.
    // null if there is nothing usable in it.
    fun readFrom(text: String, abgerufen: Long, gueltig: Set<String>): Datensatz? {
        ImfLesen.networkOf(text, abgerufen, gueltig)?.let { return it.daten }
        return parseImfTree(text, abgerufen, gueltig)
    }

    // The route via the whole tree, for responses that the fast reader does not understand (and as a comparison in the test)
    internal fun parseImfTree(text: String, abgerufen: Long, gueltig: Set<String>): Datensatz? {
        val wurzel = runCatching { json.parseToJsonElement(text).jsonObject["values"] as? JsonObject }.getOrNull() ?: return null
        val aus = HashMap<String, Map<String, Map<Int, Double>>>()
        for (kennung in INDIKATOREN) {
            val je = (wurzel[kennung] as? JsonObject) ?: continue
            val laender = HashMap<String, Map<Int, Double>>()
            for ((code, reihe) in je) {
                val ziel = IWF_ZU_KARTE[code] ?: code
                if (ziel != WELT && ziel !in gueltig) continue
                val jahre = HashMap<Int, Double>()
                for ((jahr, wert) in (reihe as? JsonObject).orEmpty()) {
                    val j = jahr.toIntOrNull() ?: continue
                    if (j < ERSTES_JAHR) continue
                    val d = runCatching { wert.jsonPrimitive.doubleOrNull }.getOrNull() ?: continue
                    jahre[j] = d
                }
                if (jahre.isNotEmpty()) laender[ziel] = jahre
            }
            if (laender.isNotEmpty()) aus[kennung] = laender
        }
        if (aus[WACHSTUM].isNullOrEmpty()) return null
        return Datensatz(abgerufen, aus, STAND)
    }

    fun writeOut(d: Datensatz): String = json.encodeToString(Datensatz.serializer(), d)

    fun parseStoredState(text: String): Datensatz? =
        (ImfLesen.storedValue(text) ?: parseSavedImfTree(text))?.takeIf { it.werte[WACHSTUM].orEmpty().isNotEmpty() }

    internal fun parseSavedImfTree(text: String): Datensatz? = runCatching { json.decodeFromString(Datensatz.serializer(), text) }.getOrNull()

    // How long a fetch is valid: one day.
    const val GUELTIG_MS = 24 * 3_600_000L

    // [0.73] If a whole series is missing (partial failure of the fetch), the state counts as incomplete and is renewed sooner
    fun isDatasetIncomplete(d: Datensatz): Boolean = INDIKATOREN.any { d.werte[it].isNullOrEmpty() }

    // Pause after a failure, staggered: one, five, then fifteen minutes
    fun retryDelay(fehlschlaege: Int): Long = when {
        fehlschlaege <= 1 -> 60_000L
        fehlschlaege == 2 -> 5 * 60_000L
        else -> 15 * 60_000L
    }

    fun isOutdated(d: Datensatz?, jetzt: Long): Boolean = d == null || d.stand < STAND || jetzt - d.abgerufen >= GUELTIG_MS || jetzt < d.abgerufen

    // Figures of a country for one year (jahr) and the following one.
    data class Land(
        val wachstum: Double?,
        val wachstumNaechstes: Double?,
        val inflation: Double?,
        val arbeitslosigkeit: Double?,
        val schulden: Double?,
        val leistungsbilanz: Double?,
        // Economic output in billion dollars
        val bip: Double?,
        // [Globus Wirtschaft]
        val bipKopf: Double? = null,
        val bipKopfKkp: Double? = null,
        val haushalt: Double? = null,
        // Population in millions
        val bevoelkerung: Double? = null,
        val weltAnteil: Double? = null,
    ) {
        // Change in growth next year in percentage points
        val ausblick: Double? get() = if (wachstum != null && wachstumNaechstes != null) wachstumNaechstes - wachstum else null
        val leer: Boolean get() = wachstum == null && wachstumNaechstes == null && inflation == null && arbeitslosigkeit == null &&
            schulden == null && leistungsbilanz == null
    }

    fun valueFor(d: Datensatz, kennung: String, land: String, jahr: Int): Double? =
        d.werte[kennung]?.get(land)?.get(jahr) ?: originOf(d, kennung, land, jahr)?.wert

    fun countryOf(d: Datensatz, code: String, jahr: Int): Land = Land(
        valueFor(d, WACHSTUM, code, jahr), valueFor(d, WACHSTUM, code, jahr + 1), valueFor(d, INFLATION, code, jahr),
        valueFor(d, ARBEITSLOS, code, jahr), valueFor(d, SCHULDEN, code, jahr), valueFor(d, LEISTUNG, code, jahr), valueFor(d, BIP, code, jahr),
        valueFor(d, BIP_KOPF, code, jahr), valueFor(d, BIP_KOPF_KKP, code, jahr), valueFor(d, HAUSHALT, code, jahr),
        valueFor(d, BEVOELKERUNG, code, jahr), valueFor(d, WELT_ANTEIL, code, jahr),
    )

    fun countryCodes(d: Datensatz): Set<String> = d.werte[WACHSTUM].orEmpty().keys - WELT

    // Statement about a country, from the figures. a and b: the figures the sentence names.
    enum class Art { REZESSION, REZESSION_FOLGEJAHR, ZIEHT_AN, SCHWAECHT_AB, STAGNATION, DEFLATION, HOHE_INFLATION, ERHOEHTE_INFLATION,
        HOHE_ARBEITSLOSIGKEIT, HOHE_SCHULDEN, UEBERSCHUSS, DEFIZIT }

    data class Hinweis(val art: Art, val a: Double, val b: Double = 0.0)

    const val SCHWELLE_AUSBLICK = 0.5
    const val SCHWELLE_INFLATION_HOCH = 10.0
    const val SCHWELLE_INFLATION_ERHOEHT = 5.0
    const val SCHWELLE_ARBEITSLOSIGKEIT = 10.0
    const val SCHWELLE_SCHULDEN = 100.0
    const val SCHWELLE_LEISTUNGSBILANZ = 5.0

    // Short assessment in order of importance, at most `max`.
    fun classify(l: Land, max: Int = 4): List<Hinweis> {
        val h = ArrayList<Hinweis>()
        val w = l.wachstum
        val n = l.wachstumNaechstes
        if (w != null && w < 0) h += Hinweis(Art.REZESSION, w)
        else if (n != null && n < 0) h += Hinweis(Art.REZESSION_FOLGEJAHR, n)
        else if (w != null && w < 1.0 && (n == null || n < 1.0)) h += Hinweis(Art.STAGNATION, w)
        if (w != null && n != null && h.none { it.art == Art.REZESSION || it.art == Art.REZESSION_FOLGEJAHR }) {
            if (n - w >= SCHWELLE_AUSBLICK) h += Hinweis(Art.ZIEHT_AN, w, n)
            else if (n - w <= -SCHWELLE_AUSBLICK) h += Hinweis(Art.SCHWAECHT_AB, w, n)
        }
        val i = l.inflation
        if (i != null) when {
            i >= SCHWELLE_INFLATION_HOCH -> h += Hinweis(Art.HOHE_INFLATION, i)
            i >= SCHWELLE_INFLATION_ERHOEHT -> h += Hinweis(Art.ERHOEHTE_INFLATION, i)
            i < 0 -> h += Hinweis(Art.DEFLATION, i)
        }
        l.arbeitslosigkeit?.let { if (it >= SCHWELLE_ARBEITSLOSIGKEIT) h += Hinweis(Art.HOHE_ARBEITSLOSIGKEIT, it) }
        l.schulden?.let { if (it >= SCHWELLE_SCHULDEN) h += Hinweis(Art.HOHE_SCHULDEN, it) }
        l.leistungsbilanz?.let {
            if (it >= SCHWELLE_LEISTUNGSBILANZ) h += Hinweis(Art.UEBERSCHUSS, it)
            else if (it <= -SCHWELLE_LEISTUNGSBILANZ) h += Hinweis(Art.DEFIZIT, it)
        }
        return h.take(max)
    }

    // World overview
    // von and bis: growth in the year and in the following year, only for climbers and slowers
    data class Rang(val code: String, val wert: Double, val von: Double? = null, val bis: Double? = null)

    data class Ueberblick(
        val jahr: Int,
        val welt: Double?,
        val weltNaechstes: Double?,
        // World growth from jahr on, as far as available (at most six years)
        val pfad: List<Double>,
        val laender: Int,
        val rezession: Int,
        // Share of countries in recession in the economic output of all countries with figures (0 to 1), null without GDP
        val rezessionAnteil: Double?,
        val aufsteiger: List<Rang>,
        val abschwaecher: List<Rang>,
        val hoheInflation: List<Rang>,
        val hoheInflationAnzahl: Int,
        val schuldenSchwach: List<Rang>,
        val schuldenSchwachAnzahl: Int,
    )

    // Only countries from this economic output (billion dollars) count among climbers and slowers, otherwise
    // microstates with big jumps dominate the list.
    const val MIN_BIP = 25.0
    const val SCHULDEN_WACHSTUM_MAX = 1.5

    fun economyOverview(d: Datensatz, jahr: Int, zeilen: Int = 3): Ueberblick {
        val laender = countryCodes(d).associateWith { countryOf(d, it, jahr) }.filterValues { !it.leer }
        val mitWachstum = laender.filterValues { it.wachstum != null }
        val rez = mitWachstum.filterValues { it.wachstum!! < 0 }
        val bipAlle = mitWachstum.values.sumOf { it.bip ?: 0.0 }
        val anteil = if (bipAlle > 0 && mitWachstum.values.any { it.bip != null }) rez.values.sumOf { it.bip ?: 0.0 } / bipAlle else null
        val gross = laender.filterValues { (it.bip ?: 0.0) >= MIN_BIP && it.ausblick != null }
        val hoch = laender.filterValues { (it.inflation ?: -1.0) >= SCHWELLE_INFLATION_HOCH }
        val schuld = laender.filterValues {
            (it.schulden ?: 0.0) >= SCHWELLE_SCHULDEN && (it.wachstum ?: 99.0) <= SCHULDEN_WACHSTUM_MAX
        }
        return Ueberblick(
            jahr = jahr,
            welt = valueFor(d, WACHSTUM, WELT, jahr),
            weltNaechstes = valueFor(d, WACHSTUM, WELT, jahr + 1),
            pfad = (0..5).map { valueFor(d, WACHSTUM, WELT, jahr + it) }.takeWhile { it != null }.filterNotNull(),
            laender = mitWachstum.size,
            rezession = rez.size,
            rezessionAnteil = anteil,
            aufsteiger = gross.map { Rang(it.key, it.value.ausblick!!, it.value.wachstum, it.value.wachstumNaechstes) }.filter { it.wert > 0 }.sortedByDescending { it.wert }.take(zeilen),
            abschwaecher = gross.map { Rang(it.key, it.value.ausblick!!, it.value.wachstum, it.value.wachstumNaechstes) }.filter { it.wert < 0 }.sortedBy { it.wert }.take(zeilen),
            hoheInflation = hoch.map { Rang(it.key, it.value.inflation!!) }.sortedByDescending { it.wert }.take(zeilen),
            hoheInflationAnzahl = hoch.size,
            schuldenSchwach = schuld.map { Rang(it.key, it.value.schulden!!) }.sortedByDescending { it.wert }.take(zeilen),
            schuldenSchwachAnzahl = schuld.size,
        )
    }
}
