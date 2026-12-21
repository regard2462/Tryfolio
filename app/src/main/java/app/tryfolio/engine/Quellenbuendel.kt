package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

// Self-repair of the data sources (since 5.92), calculation part: if a supply source changes address, headers or
// field names, a signed bundle (quellen.json + quellen.json.sig) can replace the built-in values without a new
// version. It is only accepted with a valid Ed25519 signature, with hosts from the fixed list per source and with
// a higher version. Missing keys take the built-in value. Plus the health counters per source.
object Quellenbuendel {

    // Source with the host suffixes a bundle may name for it. The list is fixed in the code; a bundle
    // cannot add new hosts or new sources. Own-key services such as DeepL are not in
    // it and run unchanged.
    // Addition for the Datenquellen page (maintained centrally here): license in short form, links to the terms and the
    // sources the app falls back to on failure (names, ersatzSchluessel: only with the user's own key).
    // Without a fallback the last saved state stays visible.
    data class Art(
        val id: String,
        val hosts: List<String>,
        val lizenz: Lizenz = Lizenz.ANBIETER,
        val bedingungen: List<String> = emptyList(),
        val ersatz: List<String> = emptyList(),
        val ersatzSchluessel: Boolean = false,
    )

    // Short form of the condition: ANBIETER means use follows the provider's terms, GEMISCHT that
    // the group covers several providers with their own terms.
    enum class Lizenz { GEMEINFREI, QUELLENANGABE, CC_BY_SA_CC0, ANBIETER, GEMISCHT, NUTZER }

    val ARTEN: List<Art> = listOf(
        Art("yahoo", listOf("yahoo.com"), Lizenz.ANBIETER, listOf("https://legal.yahoo.com/us/en/yahoo/terms/otos/index.html"), ersatz = listOf("Finnhub", "Massive", "Tiingo", "Twelve Data"), ersatzSchluessel = true),
        Art("sec", listOf("sec.gov"), Lizenz.GEMEINFREI, listOf("https://www.sec.gov/privacy")),
        // Parent company and subsidiaries (level 2) from the directory of legal entity identifiers, CC0
        Art("gleif", listOf("api.gleif.org", "gleif.org"), Lizenz.GEMEINFREI, listOf("https://www.gleif.org/en/meta/lei-data-terms-of-use")),
        // ESEF statements of European companies (XBRL International), only for empty fields and only with an open security page [0.88]
        Art("esef", listOf("filings.xbrl.org"), Lizenz.ANBIETER, listOf("https://filings.xbrl.org/docs/about")),
        Art("ezb", listOf("ecb.europa.eu"), Lizenz.QUELLENANGABE, listOf("https://www.ecb.europa.eu/services/disclaimer/html/index.en.html")),
        // List of non-cooperative tax jurisdictions (Council conclusions), only as evidence link in the locations
        Art("eurat", listOf("consilium.europa.eu"), Lizenz.QUELLENANGABE, listOf("https://www.consilium.europa.eu/en/about-site/copyright/")),
        Art("wikipedia", listOf("wikipedia.org", "wikidata.org", "wikimedia.org"), Lizenz.CC_BY_SA_CC0, listOf("https://foundation.wikimedia.org/wiki/Policy:Terms_of_Use")),
        // Report density of the tension areas and tone of the reports per company (GDELT DOC API): free to use with citation
        Art("gdelt", listOf("gdeltproject.org"), Lizenz.QUELLENANGABE, listOf("https://www.gdeltproject.org/about.html")),
        Art("polymarket", listOf("polymarket.com"), Lizenz.ANBIETER),
        Art("kalshi", listOf("kalshi.com"), Lizenz.ANBIETER),
        // Hacker News (Algolia) and Mastodon as open substitute signals since 5.92, Bluesky with own app password (login
        // at bsky.social, fetches via the account's server)
        Art("erwaehnungen", listOf("reddit.com", "apewisdom.io", "tradestie.com", "hn.algolia.com", "mastodon.social", "bsky.social", "bsky.network", "bsky.app"), Lizenz.GEMISCHT, listOf("https://www.redditinc.com/policies/data-api-terms"), ersatz = listOf("Hacker News", "Mastodon")),
        // Plus the member list of unitedstates/congress-legislators (fetched at build time, not by the app)
        Art("kongress", listOf("house.gov", "senate.gov", "congress.gov"), Lizenz.GEMEINFREI, listOf("https://www.usa.gov/government-works", "https://github.com/unitedstates/congress-legislators")),
        Art("usbehoerden", listOf("usaspending.gov", "fec.gov", "uspto.gov", "oge.gov", "whitehouse.gov", "fda.gov", "finra.org", "texas.gov", "courtlistener.com"), Lizenz.GEMISCHT, listOf("https://www.usa.gov/government-works")),
        // Substitute sources 5.92: supply chain index of the New York Fed, Shiller data (page and storage service of the file)
        Art("uswirtschaft", listOf("treasury.gov", "treasurydirect.gov", "bls.gov", "bea.gov", "federalreserve.gov", "stlouisfed.org", "cftc.gov", "newyorkfed.org", "financialresearch.gov", "shillerdata.com", "img1.wsimg.com"), Lizenz.GEMISCHT, listOf("https://www.usa.gov/government-works", "https://fred.stlouisfed.org/docs/api/terms_of_use.html")),
        Art("bafin", listOf("bafin.de"), Lizenz.ANBIETER, listOf("https://www.bafin.de/DE/service/impressum/impressum_node.html")),
        // Nasdaq calendar since 5.95; the longest matching host suffix wins, so the calendars do not end up
        // with the European registers under nasdaq.com
        Art("nasdaq", listOf("api.nasdaq.com"), Lizenz.ANBIETER, listOf("https://www.nasdaq.com/legal")),
        Art("europa", listOf(
            "amf-france.org", "afm.nl", "fca.org.uk", "fi.se", "1info.it", "cnb.cz", "mnb.hu", "luxse.com", "cse.com.cy",
            "nasdaq.com", "data.gouv.fr", "consob.it", "investegate.co.uk", "fsma.be", "oslobors.no", "ssr.finanstilsynet.no",
        ), Lizenz.GEMISCHT, listOf("https://www.afm.nl/en/over-de-afm/over-deze-website", "https://www.etalab.gouv.fr/licence-ouverte-open-licence/")),
        Art("welt", listOf("hkex.com.hk", "cse.lk", "mcd.om", "nseindia.com", "bseindia.com", "sedi.ca", "ser-ag.com", "boursakuwait.com.kw", "dados.cvm.gov.br", "openapi.twse.com.tw"), Lizenz.GEMISCHT, listOf("https://www.hkex.com.hk/Global/Exchange/Disclaimer?sc_lang=en", "https://www.ser-ag.com/en/legal.html")),
        // Cboe put/call ratio since 5.92
        Art("stimmung", listOf("alternative.me", "cnn.io", "cnn.com", "aaii.com", "cboe.com"), Lizenz.GEMISCHT, listOf("https://www.cboe.com/terms/", "https://www.cnn.com/terms", "https://www.aaii.com/terms", "https://alternative.me/crypto/api/")),
        Art("truth", listOf("trumpstruth.org"), Lizenz.ANBIETER, listOf("https://trumpstruth.org/")),
        Art("nachrichten", listOf("guardianapis.com", "finnhub.io", "alphavantage.co", "eodhd.com"), Lizenz.NUTZER, listOf("https://open-platform.theguardian.com/access/", "https://finnhub.io/terms-of-service")),
        // Second price source with own key (formerly polygon.io)
        Art("kursrueckfall", listOf("massive.com", "polygon.io", "tiingo.com", "twelvedata.com"), Lizenz.NUTZER, listOf("https://massive.com/legal/terms", "https://twelvedata.com/terms")),
        // Prices without key as fallback behind Yahoo: crypto (Kraken, Binance market data), exchange rates
        // (Frankfurter, ECB daily rates)
        Art("kursfrei", listOf("api.kraken.com", "data-api.binance.vision", "api.frankfurter.dev"), Lizenz.GEMISCHT, listOf("https://www.kraken.com/legal", "https://www.binance.com/en/terms", "https://frankfurter.dev")),
        // Crypto search and trending coins as fallback behind Yahoo [0.81]; the terms of use require the credit "Powered by CoinGecko"
        // Complete holdings lists of European ETFs at the provider (market/EtfAnbieterAbruf.kt); on failure the report of the US twin
        Art("ishares", listOf("ishares.com"), Lizenz.ANBIETER, listOf("https://www.ishares.com/uk/individual/en/compliance/terms-and-conditions"), ersatz = listOf("SEC N-PORT")),
        Art("spdr", listOf("ssga.com"), Lizenz.ANBIETER, listOf("https://www.ssga.com/us/en/footer/terms-and-conditions"), ersatz = listOf("SEC N-PORT")),
        Art("invesco", listOf("invesco.com"), Lizenz.ANBIETER, listOf("https://www.invesco.com/uk/en/global-footer/terms-and-conditions.html"), ersatz = listOf("SEC N-PORT")),
        Art("amundi", listOf("amundietf.de", "amundietf.com"), Lizenz.ANBIETER, listOf("https://www.amundietf.de/de/privatanleger/rechtshinweise"), ersatz = listOf("SEC N-PORT")),
        Art("coingecko", listOf("api.coingecko.com"), Lizenz.ANBIETER, listOf("https://www.coingecko.com/en/api_terms")),
        // What investors write (5.92): letters from the senders' pages (engine/Investorenbriefe.kt)
        Art("investorenbriefe", listOf(
            "tweedyfunds.com", "southeasternasset.com", "weitzinvestments.com", "brownadvisory.com", "montaka.com",
            "generationim.com", "polencapital.com", "oaktreecapital.com", "fairfax.ca", "himcap.com",
        ), Lizenz.ANBIETER),
        // GitHub: only the check for a new version (market/Aktualisierung.kt), otherwise the app fetches nothing there
        Art("github", listOf("api.github.com"), Lizenz.ANBIETER, listOf("https://docs.github.com/en/site-policy/github-terms/github-terms-of-service")),
        // Early signals (5.92): EIA inventories, TSA passengers, Drought Monitor, EU gas storage (GIE AGSI+)
        // Plus container freight (Drewry), weekly figures of US railroads (AAR) and semiconductor revenues (WSTS) since 5.92
        // Electricity in Europe: day-ahead prices of the ENTSO-E Transparency Platform (with the person's token) and SMARD of the Federal Network Agency
        // Day-ahead prices without token from Energy-Charts (Fraunhofer ISE), only zones with CC-BY statement of the API (engine/StromMarkt.kt)
        Art("stromec", listOf(StromMarkt.EC_HOST), Lizenz.QUELLENANGABE, listOf("https://www.energy-charts.info/", "https://api.energy-charts.info/")),
        Art("strom", listOf("web-api.tp.entsoe.eu", "smard.de"), Lizenz.GEMISCHT, listOf("https://www.smard.de/en/datennutzung", "https://www.entsoe.eu/data/transparency-platform/")),
        // Litigation and auditors: Form AP file of the PCAOB (use with attribution) and environmental penalties from EPA ECHO
        Art("pcaob", listOf("assets.pcaobus.org", "pcaobus.org"), Lizenz.QUELLENANGABE, listOf("https://pcaobus.org/privacypolicy")),
        Art("epa", listOf("echodata.epa.gov", "echo.epa.gov"), Lizenz.GEMEINFREI, listOf("https://www.epa.gov/web-policies-and-procedures/epa-disclaimers")),
        // Direct emissions per company: verified emissions of the EU Emissions Trading System from the Union Registry of the European Commission
        // (reuse per Decision 2011/833/EU, CC BY 4.0), shipped as firmen/emissionen-eu.json
        Art("emissionshandel", listOf("climate.ec.europa.eu"), Lizenz.QUELLENANGABE, listOf("https://commission.europa.eu/legal-notice_en", "https://eur-lex.europa.eu/eli/dec/2011/833/oj")),
        // State money: awards from TED (reuse per Decision 2011/833/EU), Contracts Finder (Open Government Licence v3.0);
        // the EU budget (Financial Transparency System, CC BY 4.0) is shipped as firmen/staatsgeld-eu.json
        Art("staatsgeld", listOf("api.ted.europa.eu", "ted.europa.eu", "contractsfinder.service.gov.uk"), Lizenz.QUELLENANGABE, listOf("https://ted.europa.eu/en/legal-notice", "https://www.nationalarchives.gov.uk/doc/open-government-licence/version/3/", "https://eur-lex.europa.eu/eli/dec/2011/833/oj", "https://commission.europa.eu/legal-notice_en")),
        // OSHA inspections and penalties via the Open Data Portal of the Department of Labor (with own key); US government data
        Art("osha", listOf("apiprod.dol.gov", "api.dol.gov", "enforcedata.dol.gov"), Lizenz.GEMEINFREI, listOf("https://www.dataportal.dol.gov/terms-of-use", "https://www.usa.gov/government-works")),
        // Lawsuits, rulings and agency decisions: Department of Justice (US government data), rulings of the CJEU and General Court from CELLAR
        // (Decision 2011/833/EU), CMA cases via GOV.UK (Open Government Licence v3.0)
        Art("klagen", listOf("justice.gov", "publications.europa.eu", "eur-lex.europa.eu", "gov.uk"), Lizenz.GEMISCHT, listOf(
            "https://www.justice.gov/legalpolicies", "https://eur-lex.europa.eu/eli/dec/2011/833/oj",
            "https://www.nationalarchives.gov.uk/doc/open-government-licence/version/3/",
        )),
        Art("fruehsignale", listOf("eia.gov", "tsa.gov", "usdmdataservices.unl.edu", "agsi.gie.eu", "drewry.co.uk", "aar.org", "wsts.org"), Lizenz.GEMISCHT, listOf("https://www.eia.gov/about/copyrights_reuse.php", "https://droughtmonitor.unl.edu/About/Permission.aspx")),
    )

    // Hosts under which bundle and project links may be located.
    val PROJEKT_HOSTS = listOf("github.com", "raw.githubusercontent.com", "github.io", "cdn.jsdelivr.net", "codeberg.org", "codeberg.page", "buymeacoffee.com")

    // Names of the project links a bundle may replace.
    val LINK_NAMEN = setOf("repo", "releases", "releasesApi", "issues", "spenden", "lizenz")

    // Headers a bundle may set only for Yahoo.
    private val FESTE_KOEPFE = setOf("user-agent", "referer", "origin")

    // Headers a bundle never sets (login, cookies, connection, key).
    private val KOPF_GESPERRT = setOf(
        "host", "cookie", "cookie2", "authorization", "proxy-authorization", "connection", "content-length", "content-type",
        "transfer-encoding", "te", "upgrade", "x-api-key", "x-finnhub-token", "apca-api-key-id", "apca-api-secret-key",
    )

    // Settings per source. Hosts without scheme, paths with leading slash.
    data class Quelle(
        // Kill switch: fetches end immediately as if without network, the app shows the last saved state
        val aus: Boolean = false,
        // Fallback hosts per host, one after the other, if a fetch fails
        val ersatz: Map<String, List<String>> = emptyMap(),
        // Host that is always replaced by another one (move)
        val umzug: Map<String, String> = emptyMap(),
        // Path beginning that is replaced by another one (new API version)
        val pfade: Map<String, String> = emptyMap(),
        // Headers that apply if the fetch does not set them itself
        val kopf: Map<String, String> = emptyMap(),
        // Field and key names for readers that allow this
        val felder: Map<String, String> = emptyMap(),
        // 0: the fetch timeout stays
        val zeitlimitMs: Int = 0,
        // Minimum gap between two fetches of this source
        val abstandMs: Int = 0,
        // Pause after 403/429 if the response names no waiting time
        val pauseMs: Int = 60_000,
    )

    // Note to the users; stufe „dringend“ (urgent) appears as a dialog, otherwise as a card on the Datenquellen page.
    // minApp/maxApp: only for versions from minApp or up to maxApp (empty: no limit), so that an urgent notice reaches exactly
    // the affected versions.
    data class Hinweis(
        val id: String, val stufe: String, val titel: String, val text: String, val link: String, val titelEn: String, val textEn: String,
        val minApp: String = "", val maxApp: String = "",
    ) {
        val dringend: Boolean get() = stufe == "dringend" || stufe == "urgent"

        // Does the note apply to this version of the app?
        fun appliesTo(fassung: String): Boolean =
            (minApp.isEmpty() || !app.tryfolio.market.Aktualisierung.isNewerVersion(minApp, fassung)) &&
                (maxApp.isEmpty() || !app.tryfolio.market.Aktualisierung.isNewerVersion(fassung, maxApp))
    }

    data class Buendel(
        val version: Long,
        val adressen: List<String>,
        val links: Map<String, String>,
        val quellen: Map<String, Quelle>,
        val hinweise: List<Hinweis>,
        val einstellungen: Map<String, Double>,
        // Smallest version of the app that reads this bundle; older versions leave it and keep the last one.
        val minApp: String = "",
        // New starting point for the advancing Chrome identifier: major version browserChrome applies from the day browserAb.
        val browserChrome: Int = 0,
        val browserAb: String = "",
    ) {
        fun quelle(id: String): Quelle = quellen[id] ?: Quelle()
    }

    val EINGEBAUT = Buendel(
        version = 1,
        adressen = emptyList(),
        links = mapOf(
            "repo" to "https://github.com/regard2462/Tryfolio",
            "releases" to "https://github.com/regard2462/Tryfolio/releases",
            "releasesApi" to "https://api.github.com/repositories/1481010267/releases/latest",
            "issues" to "https://github.com/regard2462/Tryfolio/issues",
            "spenden" to "https://buymeacoffee.com/regard2462",
            "lizenz" to "https://github.com/regard2462/Tryfolio/blob/main/LICENSE",
        ),
        quellen = mapOf(
            // Both Yahoo hosts provide the same APIs
            "yahoo" to Quelle(
                ersatz = mapOf(
                    "query1.finance.yahoo.com" to listOf("query2.finance.yahoo.com"),
                    "query2.finance.yahoo.com" to listOf("query1.finance.yahoo.com"),
                ),
                felder = mapOf("kennzahlen" to "trailingPE,priceToBook,epsTrailingTwelveMonths,epsForward,bookValue,trailingAnnualDividendYield"),
            ),
        ),
        hinweise = emptyList(),
        einstellungen = emptyMap(),
    )

    // ------------------------------------------------------------ Hosts

    // Does host belong to the suffix e (equal or subdomain)?
    fun fitsTo(host: String, e: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        return h == e || h.endsWith(".$e")
    }

    // Source of a host: the longest matching suffix wins (ecb.europa.eu before a more general one).
    fun sourceForHost(host: String): String? =
        ARTEN.flatMap { a -> a.hosts.filter { fitsTo(host, it) }.map { it.length to a.id } }.maxByOrNull { it.first }?.second

    // ------------------------------------------------------------ Pause and counter per host

    // A group with several operators (such as the early signals: EIA, TSA, AAR ...) pauses and counts per host, so that the
    // rejection of one host does not stop the others. Groups of one operator with hosts under different suffixes stay whole.
    private val EIN_BETREIBER = setOf("wikipedia", "amundi")

    // Stem of the operator of a host suffix: the last two name parts, for com.hk or co.uk three
    internal fun hostOperator(endung: String): String {
        val t = endung.lowercase().trimEnd('.').split('.')
        val n = if (t.size >= 3 && t.last().length == 2 && t[t.size - 2] in setOf("com", "co", "org", "gov", "ac", "net")) 3 else 2
        return t.takeLast(n).joinToString(".")
    }

    // ID of the host within its group, null for groups of one operator
    fun hostId(id: String, host: String): String? {
        if (id in EIN_BETREIBER) return null
        val art = ARTEN.firstOrNull { it.id == id } ?: return null
        if (art.hosts.map { hostOperator(it) }.distinct().size < 2) return null
        val e = art.hosts.filter { fitsTo(host, it) }.maxByOrNull { it.length } ?: return null
        return hostOperator(e)
    }

    // Key of the pause (AbrufAblage) for a fetch to host: per host in groups with several operators, otherwise per group
    fun blockKey(id: String, host: String): String = hostId(id, host)?.let { "q:$id@$it" } ?: "q:$id"

    // Key of the counter (health) per host; null if the group counts as a whole
    fun hostCounterKey(id: String, host: String): String? = hostId(id, host)?.let { "$id@$it" }

    // All hosts of a group with several operators (ID), otherwise empty
    fun hostIds(id: String): List<String> {
        val art = ARTEN.firstOrNull { it.id == id } ?: return emptyList()
        val k = art.hosts.mapNotNull { hostId(id, it) }.distinct()
        return if (k.size < 2) emptyList() else k
    }

    // All pause keys belonging to the hosts of a source (empty list: the whole group)
    fun blockKeysFor(id: String, hosts: List<String>): List<String> =
        hosts.mapNotNull { hostId(id, it) }.distinct().map { "q:$id@$it" }.ifEmpty { listOf("q:$id") }

    // Traffic light of the group: the worst host counts, without host entries the group's counter
    fun groupStatusLight(id: String, gesundheit: Map<String, Gesundheit>, aus: Boolean, jetzt: Long): Ampel {
        val eigene = trafficLightOf(gesundheit[id], aus, jetzt)
        if (aus) return eigene
        val hosts = hostIds(id).mapNotNull { gesundheit["$id@$it"] }.map { trafficLightOf(it, false, jetzt) }
        return (hosts + eigene).filter { it != Ampel.GRAU }.maxByOrNull { it.ordinal } ?: Ampel.GRAU
    }

    private val HOSTNAME = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")

    fun isHostAllowed(id: String, host: String): Boolean {
        val art = ARTEN.firstOrNull { it.id == id } ?: return false
        return HOSTNAME.matches(host) && art.hosts.any { fitsTo(host, it) }
    }

    // https address on a project host?
    fun isProjectUrl(url: String): Boolean {
        val m = Regex("^https://([^/:?#]+)(/[^\\s]*)?$").find(url) ?: return false
        val host = m.groupValues[1].lowercase()
        return HOSTNAME.matches(host) && PROJEKT_HOSTS.any { fitsTo(host, it) }
    }

    // All hosts and addresses of the bundle on the fixed lists?
    fun areHostsAllowed(b: Buendel): Boolean {
        if (b.adressen.any { !isProjectUrl(it) }) return false
        if (b.links.any { (k, v) -> k !in LINK_NAMEN || !isProjectUrl(v) }) return false
        return b.quellen.all { (id, q) ->
            q.ersatz.all { (h, liste) -> isHostAllowed(id, h) && liste.all { isHostAllowed(id, it) } } &&
                q.umzug.all { (a, z) -> isHostAllowed(id, a) && isHostAllowed(id, z) }
        }
    }

    // ------------------------------------------------------------ Headers and paths

    private val KOPF_NAME = Regex("^[A-Za-z0-9!#$%&'*+.^_`|~-]{1,64}$")

    // Only printable ASCII, not empty, at most 400 characters, no blocked name; otherwise null (default applies).
    fun sanitizedHeader(name: String, wert: String): Pair<String, String>? {
        if (!KOPF_NAME.matches(name) || name.lowercase() in KOPF_GESPERRT) return null
        val w = wert.trim()
        if (w.isEmpty() || w.length > 400 || w.any { it.code < 0x20 || it.code > 0x7e }) return null
        return name to w
    }

    // Path starts with /, without query, anchor, spaces or parent directory step.
    fun isPathAllowed(p: String): Boolean =
        p.startsWith("/") && p.length <= 200 && !p.contains("..") && !p.contains("//") && p.none { it == '?' || it == '#' || it.code <= 0x20 || it.code > 0x7e }

    // ------------------------------------------------------------ Reading

    private val json = Json { ignoreUnknownKeys = true; isLenient = false }

    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.numberFrom(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull

    private fun stringMap(o: JsonObject?): Map<String, String>? {
        if (o == null) return null
        return o.mapValues { (_, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null }
    }

    private fun stringList(e: Any?): List<String>? =
        (e as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: return null }

    // A source from the bundle over the built-in values; null for a wrong form.
    private fun parseSourceConfig(o: JsonObject, standard: Quelle, id: String = ""): Quelle? {
        var q = standard
        o["off"]?.let { q = q.copy(aus = (it as? JsonPrimitive)?.booleanOrNull ?: return null) }
        o["fallbacks"]?.let { e ->
            val m = (e as? JsonObject) ?: return null
            q = q.copy(ersatz = m.entries.associate { (k, v) -> k.lowercase() to (stringList(v)?.map { it.lowercase() } ?: return null) })
        }
        o["moves"]?.let { q = q.copy(umzug = stringMap(it as? JsonObject)?.mapKeys { (k, _) -> k.lowercase() }?.mapValues { (_, v) -> v.lowercase() } ?: return null) }
        o["paths"]?.let { e ->
            val m = stringMap(e as? JsonObject) ?: return null
            if (m.any { (a, z) -> !isPathAllowed(a) || !isPathAllowed(z) }) return null
            q = q.copy(pfade = m)
        }
        o["headers"]?.let { e ->
            val m = stringMap(e as? JsonObject) ?: return null
            // Invalid headers are dropped, the built-in value stays
            // A bundle sets identifier and origin only for Yahoo; for the other sources the app's identifier stays.
            q = q.copy(kopf = q.kopf + m.mapNotNull { (k, v) -> sanitizedHeader(k, v)?.takeIf { id == "yahoo" || k.lowercase() !in FESTE_KOEPFE } })
        }
        o["fields"]?.let { q = q.copy(felder = q.felder + (stringMap(it as? JsonObject) ?: return null)) }
        fun limitOf(k: String, max: Int): Int? = o[k]?.let { e -> ((e as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull ?: return null).coerceIn(0, max.toLong()).toInt() }
        if (o.containsKey("timeoutMs")) q = q.copy(zeitlimitMs = limitOf("timeoutMs", 120_000) ?: return null)
        if (o.containsKey("gapMs")) q = q.copy(abstandMs = limitOf("gapMs", 10_000) ?: return null)
        if (o.containsKey("pauseMs")) q = q.copy(pauseMs = limitOf("pauseMs", 3_600_000) ?: return null)
        return q
    }

    // Bundle from the text, with the built-in values for missing keys; null for a wrong form.
    fun readFrom(text: String, standard: Buendel = EINGEBAUT): Buendel? = runCatching {
        val o = json.parseToJsonElement(text) as? JsonObject ?: return null
        val version = o.numberFrom("version")?.takeIf { it > 0 } ?: return null
        val adressen = o["bundleUrls"]?.let { stringList(it) ?: return null }?.takeIf { it.isNotEmpty() } ?: standard.adressen
        val links = o["links"]?.let { standard.links + (stringMap(it as? JsonObject) ?: return null) } ?: standard.links
        val quellen = standard.quellen.toMutableMap()
        (o["sources"] as? JsonObject)?.forEach { (id, e) ->
            // Unknown sources (from a later version) do not count
            if (ARTEN.none { it.id == id }) return@forEach
            quellen[id] = parseSourceConfig(e as? JsonObject ?: return null, standard.quelle(id), id) ?: return null
        }
        if (o.containsKey("sources") && o["sources"] !is JsonObject) return null
        val hinweise = o["notices"]?.let { e ->
            (e as? JsonArray ?: return null).map { n ->
                val h = n as? JsonObject ?: return null
                Hinweis(
                    id = h.text("id")?.takeIf { it.isNotBlank() } ?: return null,
                    stufe = h.text("level").orEmpty(),
                    titel = h.text("title").orEmpty().take(200),
                    text = h.text("body").orEmpty().take(2000),
                    link = h.text("url").orEmpty().takeIf { it.isEmpty() || it.startsWith("https://") }.orEmpty(),
                    titelEn = h.text("titleEn").orEmpty().take(200),
                    textEn = h.text("bodyEn").orEmpty().take(2000),
                    minApp = h.text("minApp").orEmpty().take(20),
                    maxApp = h.text("maxApp").orEmpty().take(20),
                )
            }
        } ?: standard.hinweise
        val einstellungen = (o["tuning"] as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.let { k to it } }?.toMap()
            ?: standard.einstellungen
        val minApp = o.text("minApp").orEmpty().take(20)
        val browser = o["browser"] as? JsonObject
        val chrome = browser?.numberFrom("chrome")?.toInt()?.takeIf { it in 100..999 } ?: 0
        val ab = browser?.text("ab")?.takeIf { Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(it) }.orEmpty()
        Buendel(version, adressen, links, quellen, hinweise, einstellungen, minApp, if (ab.isEmpty()) 0 else chrome, ab)
    }.getOrNull()

    // ------------------------------------------------------------ Check

    enum class Grund { SIGNATUR, FORM, HOST, VERSION, FASSUNG }

    sealed class Ergebnis {
        data class Angenommen(val buendel: Buendel) : Ergebnis()
        data class Abgelehnt(val grund: Grund) : Ergebnis()
    }

    // Signature as 128 hex characters (whitespace does not matter); null for any other form.
    fun parseSignature(text: String): ByteArray? {
        val h = text.filterNot { it.isWhitespace() }
        if (h.length != 128 || h.any { it !in "0123456789abcdefABCDEF" }) return null
        return ByteArray(64) { h.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }

    fun hex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    // Signature valid with one of the keys (main key or backup main key)?
    fun isSignatureValid(bytes: ByteArray, signatur: String, schluessel: List<ByteArray>, sha512: (ByteArray) -> ByteArray): Boolean {
        val sig = parseSignature(signatur) ?: return false
        return schluessel.any { Ed25519.verify(it, bytes, sig, sha512) }
    }

    // A bundle only applies with a valid signature over exactly these bytes (with one of several keys), permitted
    // hosts, higher version and, if it names a minimum version, only for this or newer versions of the app.
    fun verify(
        bytes: ByteArray, signatur: String, schluessel: List<ByteArray>, aktiveVersion: Long, sha512: (ByteArray) -> ByteArray,
        standard: Buendel = EINGEBAUT, fassung: String = app.tryfolio.market.Aktualisierung.FASSUNG,
    ): Ergebnis {
        if (!isSignatureValid(bytes, signatur, schluessel, sha512)) return Ergebnis.Abgelehnt(Grund.SIGNATUR)
        val b = readFrom(bytes.toString(Charsets.UTF_8), standard) ?: return Ergebnis.Abgelehnt(Grund.FORM)
        if (!areHostsAllowed(b)) return Ergebnis.Abgelehnt(Grund.HOST)
        if (b.minApp.isNotEmpty() && app.tryfolio.market.Aktualisierung.isNewerVersion(b.minApp, fassung)) return Ergebnis.Abgelehnt(Grund.FASSUNG)
        if (b.version <= aktiveVersion) return Ergebnis.Abgelehnt(Grund.VERSION)
        return Ergebnis.Angenommen(b)
    }

    fun verify(
        bytes: ByteArray, signatur: String, schluessel: ByteArray, aktiveVersion: Long, sha512: (ByteArray) -> ByteArray,
        standard: Buendel = EINGEBAUT,
    ): Ergebnis = verify(bytes, signatur, listOf(schluessel), aktiveVersion, sha512, standard)

    // ------------------------------------------------------------ Rewrite addresses

    // Apply the move and new paths of a source to an address (host without scheme, path with /).
    fun rewriteRequest(q: Quelle, host: String, pfad: String): Pair<String, String> {
        val h = q.umzug[host.lowercase()] ?: host
        val p = q.pfade.entries.filter { pfad.startsWith(it.key) }.maxByOrNull { it.key.length }?.let { (a, z) -> z + pfad.removePrefix(a) } ?: pfad
        return h to p
    }

    // Hosts in the order of attempts: first the last successful fallback, if it is fresh.
    fun hostAttempts(q: Quelle, host: String, umweg: String?): List<String> {
        val liste = listOf(host) + q.ersatz[host.lowercase()].orEmpty().filter { it != host }
        return if (umweg != null && umweg in liste) listOf(umweg) + (liste - umweg) else liste
    }

    // ------------------------------------------------------------ Health

    enum class Fehler { LEER, FORM, GESPERRT, ZEIT, NETZ, SERVER, AUS }

    data class Gesundheit(
        val erfolge: Int = 0,
        val fehler: Int = 0,
        // Errors since the last success
        val inFolge: Int = 0,
        val letzterErfolg: Long = 0,
        val letzterFehler: Long = 0,
        val art: Fehler? = null,
        val code: Int = 0,
        // Host through which the last success came, if it was a fallback
        val umweg: String = "",
    )

    fun markSuccess(g: Gesundheit, jetzt: Long, umweg: String = ""): Gesundheit =
        g.copy(erfolge = g.erfolge + 1, inFolge = 0, letzterErfolg = jetzt, umweg = umweg)

    fun fehler(g: Gesundheit, jetzt: Long, art: Fehler, code: Int = 0): Gesundheit =
        g.copy(fehler = g.fehler + 1, inFolge = g.inFolge + 1, letzterFehler = jetzt, art = art, code = code)

    // Outcome of a response: OK, NEUTRAL (such as 404 for an unknown ticker, does not count) or an error.
    enum class Ausgang { OK, NEUTRAL, LEER, GESPERRT, SERVER }

    fun classify(code: Int, leer: Boolean): Ausgang = when {
        code in 200..299 -> if (leer && code != 204) Ausgang.LEER else Ausgang.OK
        code == 403 || code == 429 || code == 451 -> Ausgang.GESPERRT
        code >= 500 -> Ausgang.SERVER
        else -> Ausgang.NEUTRAL
    }

    enum class Ampel { GRAU, GRUEN, GELB, ROT }

    // Gray: never fetched or switched off. Red: at least three errors in a row and no success for six hours.
    fun trafficLightOf(g: Gesundheit?, aus: Boolean, jetzt: Long): Ampel = when {
        aus -> Ampel.GRAU
        g == null || (g.erfolge == 0 && g.fehler == 0) -> Ampel.GRAU
        g.inFolge == 0 -> Ampel.GRUEN
        g.inFolge >= 3 && (g.letzterErfolg <= 0 || jetzt - g.letzterErfolg > 6 * 3_600_000L) -> Ampel.ROT
        else -> Ampel.GELB
    }

    // The detour via the fallback applies for 30 minutes after its last success, then the main host is tried first again.
    fun activeDetour(g: Gesundheit?, jetzt: Long): String? =
        g?.umweg?.takeIf { it.isNotEmpty() && g.inFolge == 0 && jetzt - g.letzterErfolg < 30 * 60_000L }

    // Waiting time with random spread of plus/minus 25 percent; zufall between 0 and 1.
    fun dispersionOf(ms: Long, zufall: Double): Long = (ms * (0.75 + 0.5 * zufall.coerceIn(0.0, 1.0))).toLong()

    // Pause after 403/429: Retry-After in seconds if given, otherwise default; at most one hour.
    fun pause(retryAfter: String?, standardMs: Int): Long {
        val s = retryAfter?.trim()?.toLongOrNull()
        return ((s?.times(1000)) ?: standardMs.toLong()).coerceIn(0, 3_600_000)
    }

    // Finding of a health check: OK, BLOCKED (blocked, no network, server error) or DRIFT (response unreadable).
    enum class Befund { OK, BLOCKED, DRIFT }

    fun findingFor(ok: Boolean, art: Fehler?): Befund = when {
        ok -> Befund.OK
        art == Fehler.GESPERRT || art == Fehler.NETZ || art == Fehler.ZEIT || art == Fehler.SERVER || art == Fehler.AUS -> Befund.BLOCKED
        else -> Befund.DRIFT
    }

    // ------------------------------------------------------------ Contents

    // When a content (elections, ratings, data bundles ...) last arrived readable and how often it has been unreadable since.
    data class InhaltStand(val gueltig: Long = 0, val fehler: Long = 0, val inFolge: Int = 0)

    fun contentParsed(s: InhaltStand?, ok: Boolean, jetzt: Long): InhaltStand {
        val a = s ?: InhaltStand()
        return if (ok) a.copy(gueltig = jetzt, inFolge = 0) else a.copy(fehler = jetzt, inFolge = a.inFolge + 1)
    }

    fun serializeContentStates(m: Map<String, InhaltStand>): String = m.entries.sortedBy { it.key }.joinToString("\n") { (k, v) -> "$k\t${v.gueltig}\t${v.fehler}\t${v.inFolge}" }

    fun parseContentStates(text: String): Map<String, InhaltStand> = text.lines().mapNotNull { z ->
        val t = z.split('\t')
        if (t.size != 4 || t[0].isBlank()) return@mapNotNull null
        t[0] to InhaltStand(t[1].toLongOrNull() ?: return@mapNotNull null, t[2].toLongOrNull() ?: return@mapNotNull null, t[3].toIntOrNull() ?: return@mapNotNull null)
    }.toMap()

    // ------------------------------------------------------------ Save health

    fun serializeHealth(m: Map<String, Gesundheit>): String = JsonObject(m.mapValues { (_, g) ->
        JsonObject(buildMap {
            put("ok", JsonPrimitive(g.erfolge)); put("err", JsonPrimitive(g.fehler)); put("row", JsonPrimitive(g.inFolge))
            put("lastOk", JsonPrimitive(g.letzterErfolg)); put("lastErr", JsonPrimitive(g.letzterFehler))
            g.art?.let { put("kind", JsonPrimitive(it.name)) }
            put("code", JsonPrimitive(g.code)); put("via", JsonPrimitive(g.umweg))
        })
    }).toString()

    fun parseHealth(text: String): Map<String, Gesundheit> = runCatching {
        val o = json.parseToJsonElement(text) as? JsonObject ?: return emptyMap()
        o.mapNotNull { (id, e) ->
            val g = e as? JsonObject ?: return@mapNotNull null
            fun z(k: String) = (g[k] as? JsonPrimitive)?.longOrNull ?: 0L
            id to Gesundheit(
                erfolge = z("ok").toInt(), fehler = z("err").toInt(), inFolge = z("row").toInt(),
                letzterErfolg = z("lastOk"), letzterFehler = z("lastErr"),
                art = g.text("kind")?.let { k -> Fehler.values().firstOrNull { it.name == k } },
                code = z("code").toInt(), umweg = g.text("via").orEmpty(),
            )
        }.toMap()
    }.getOrDefault(emptyMap())
}
