package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.CompanyInfo
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenrang.Q
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.engine.Quellenstand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import app.tryfolio.engine.findAllSparsam

// Abruf an die SEC ohne eingetragene Kontaktadresse: wird nicht gesendet und zaehlt nicht als fehlende Verbindung.
class OhneSecKontakt : IOException("SEC ohne Kontakt")

// Kursdaten von Yahoo Finance, Stammdaten von Wikidata und Wikipedia, Einlagesatz vom Datenportal der EZB.
// Der Quote-Endpunkt verlangt Sitzungs-Cookie und crumb-Token. Schlaegt das fehl, liefert der Chart-Endpunkt
// im meta-Block dieselben Eckdaten als Rueckfallebene. Alle Abrufe laufen mit BROWSER_UA (Ersatzabrufe.KENNUNG ist
// seit 0.69 dieselbe Chrome-Kennung), ausser Wikimedia und SEC (Browserkennung.kennungFuer).
// pruefAbfang: nur fuer Tests, ersetzt das Netz durch erfundene Antworten (am Ende der Anwendungs-Interceptor-Kette)
class MarketApi(private val pruefAbfang: okhttp3.Interceptor? = null) {

    companion object {
        // Hoechstzahl der Werte in einer Spark-Abfrage (schlusskurse); laengere Listen teilt abfrageStuecke
        const val SPARK_MAX = 20
        fun abfrageStuecke(symbole: List<String>): List<List<String>> = symbole.chunked(SPARK_MAX)

        // Schluessel der Sperre fuer Wikipedia, Wikidata und Wikimedia (Quelle "wikipedia" in AbrufAblage)
        const val WIKI_SPERRE = "q:wikipedia"
        // Chrome-Kennung mit mitlaufender Hauptfassung (Browserkennung), ueber das Quellen-Buendel anpassbar.
        private val UA: String get() = Browserkennung.windows()
        // Browser-Kennung fuer Yahoo und CNN Fear & Greed; keine Angaben zur Person.
        val BROWSER_UA: String get() = UA
        private const val ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        private const val Q1 = "https://query1.finance.yahoo.com"
        private const val Q2 = "https://query2.finance.yahoo.com"
        // Groesste Antwort in Bytes, die get liest.
        private const val MAX_ANTWORT = 16_000_000

        // Kennung fuer alle Quellen ausser Yahoo, seit 0.69 dieselbe Chrome-Kennung.
        private val WIKI_UA = Ersatzabrufe.KENNUNG
        // Neutrale Kennung der Bibliothek fuer Rechner, die bei der Chrome-Kennung nicht antworten (OHNE_BROWSER).
        private val NEUTRAL_UA = "okhttp/" + okhttp3.OkHttp.VERSION
        // Rechner, die bei der Chrome-Kennung gar nicht antworten (Verbindung haengt), gepruefte Liste vom 07.11.2026.
        private val OHNE_BROWSER = listOf("stlouisfed.org", "gpw.pl", "imf.org", "finra.org")

        // Treffer aus der Antwort der Yahoo-Suche; Optionen, Futures und Nachrichten fallen heraus.
        internal fun suchtreffer(body: String): List<SearchHit> {
            val env = runCatching { suchJson.decodeFromString<SearchEnvelope>(body) }.getOrNull() ?: return emptyList()
            return env.quotes.orEmpty().mapNotNull { hit ->
                val sym = hit.symbol ?: return@mapNotNull null
                val type = hit.quoteType?.uppercase() ?: ""
                if (type !in setOf("EQUITY", "ETF", "CRYPTOCURRENCY", "INDEX", "MUTUALFUND")) return@mapNotNull null
                Symbols.merkeArt(sym, Symbols.artAusYahoo(type))
                SearchHit(sym, hit.longname ?: hit.shortname ?: sym, type, hit.exchDisp ?: "", hit.sector ?: "", hit.industry ?: "")
            }
        }

        private val suchJson = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

        // Sammelmeldungen wie Terminkalender und Ueberblicke von dpa-AFX, die Yahoo jedem genannten Unternehmen zuordnet.
        private val SAMMELMELDUNG = Regex(
            "^(tages|wochen|monats|jahres)vorschau\\b|\\btermine (am|bis|vom|im)\\b|^dpa-afx[- ]?(überblick|börsentag)|" +
                "börsentag auf einen blick|^(earnings|economic|dividend) calendar\\b|^week ahead\\b|^(the )?day ahead\\b",
            RegexOption.IGNORE_CASE,
        )

        fun istSammelmeldung(titel: String): Boolean = SAMMELMELDUNG.containsMatchIn(titel.trim())
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private val cookies = mutableMapOf<String, MutableList<Cookie>>()

    private val client: OkHttpClient = OkHttpClient.Builder()
        // Nichts von GitHub und Verwandten ausser der Fassungspruefung (OhneGithub)
        .addInterceptor(OhneGithub.sperre)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        // Hosts, die ihr Zwischenzertifikat nicht mitsenden, bekommen es auf dem Desktop angehaengt (Android: network_security_config)
        .let { app.tryfolio.plattform.ZusatzVertrauen.anwenden(it) }
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, list: List<Cookie>) = synchronized(cookies) {
                val host = url.topPrivateDomain() ?: url.host
                val store = cookies.getOrPut(host) { mutableListOf() }
                for (c in list) {
                    store.removeAll { it.name == c.name }
                    store += c
                }
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(cookies) {
                val host = url.topPrivateDomain() ?: url.host
                cookies[host]?.filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) } ?: emptyList()
            }
        })
        // Ohne Netz scheitern weitere Abrufe sofort statt je in die Zeitgrenze zu laufen (Verbindungswaechter). Der
        // Abruf erreicht Abfang, Quellenzaehler und Pausen je Quelle gar nicht und zaehlt dort nicht als Fehler der Quelle.
        .addInterceptor { chain ->
            val host = app.tryfolio.engine.Runde10c.betreiber(chain.request().url.host)
            val jetzt = System.currentTimeMillis()
            if (waechter.sperren(jetzt)) throw java.net.UnknownHostException("offline")
            try {
                chain.proceed(chain.request()).also { waechter.antwort(System.currentTimeMillis()) }
            } catch (e: IOException) {
                // Nur Fehler der Leitung zaehlen; Sperren und Abschalter der App (andere IOException) sagen nichts ueber das Netz
                if (chain.call().isCanceled() || !(e is java.net.SocketException || e is java.net.UnknownHostException || e is java.io.InterruptedIOException)) waechter.probeBeendet()
                else waechter.fehlgeschlagen(System.currentTimeMillis(), host)
                throw e
            }
        }
        // Ersatzadressen, Abschalter und Gesundheitszaehler je Quelle (seit 5.92, Quellen.kt)
        .addInterceptor(Quellen.abfang)
        // Sperre nach 429/403 fuer Hosts ohne Quelle, auch ueber einen Neustart (AbrufAblage)
        .addInterceptor(Quellen.abfangSonstige)
        // [0.75] Ob der letzte Abruf ueberhaupt eine Antwort bekam: unterscheidet in den Werkzeugen fehlende Verbindung
        // von fehlenden Daten. Abgebrochene Abrufe (Seite verlassen) zaehlen nicht.
        .addInterceptor { chain ->
            try {
                chain.proceed(chain.request()).also { antwortAm = System.currentTimeMillis() }
            } catch (e: IOException) {
                if (!chain.call().isCanceled() && e !is OhneSecKontakt && e !is SecPause) netzfehlerAm = System.currentTimeMillis()
                throw e
            }
        }
        .addInterceptor { chain ->
            val host = chain.request().url.host
            val wiki = host.endsWith("wikipedia.org") || host.endsWith("wikidata.org") || host.endsWith("wikimedia.org") ||
                host.endsWith("sec.gov") || host.endsWith("house.gov") || host.endsWith("polymarket.com") || host.endsWith("kalshi.com") ||
                host.endsWith("guardianapis.com") || host.endsWith("finnhub.io") || host.endsWith("alphavantage.co") || host.endsWith("deepl.com") ||
                host.endsWith("github.com") || host.endsWith("reddit.com") || host.endsWith("usaspending.gov") || host.endsWith("finra.org") ||
                host.endsWith("fec.gov") || host.endsWith("texas.gov") || host.endsWith("uspto.gov")
            // Abrufe mit Chrome-Kennung oder neutraler Kennung fuer OHNE_BROWSER; bei 403 wird sauber abgebrochen.
            val yahoo = host.endsWith("yahoo.com") || host.endsWith("yimg.com")
            val gesetzt = chain.request().header("User-Agent")
            val standard = if (!yahoo && (gesetzt == null || gesetzt == UA) && OHNE_BROWSER.any { host == it || host.endsWith(".$it") }) NEUTRAL_UA
                else gesetzt ?: if (yahoo) UA else WIKI_UA
            // SEC bekommt App-Kennung mit Kontaktadresse (Browserkennung.kennungFuer); ohne Kontakt gar keinen Abruf.
            val kennung = Browserkennung.kennungFuer(host, standard, gesetzt) ?: throw OhneSecKontakt()
            val anfrage = chain.request().newBuilder()
                .header("User-Agent", kennung)
                // Ein gesetzter Accept-Kopf bleibt, Nachrichtenfeeds fragen nach XML
                .header("Accept", chain.request().header("Accept") ?: if (wiki) "application/json" else ACCEPT)
                .header("Accept-Language", "de-DE,de;q=0.9,en;q=0.8")
                .build()
            chain.proceed(anfrage)
        }
        .apply { pruefAbfang?.let { addInterceptor(it) } }
        // Ein Takt fuer alle SEC-Hosts (SecTakt): hoechstens vier Abrufe je Sekunde, Pause nach Sperre
        .addNetworkInterceptor(SecTakt.abfang)
        .addNetworkInterceptor(OhneGithub.sperre)
        .addNetworkInterceptor(OhneAdresse.sperre)
        .addNetworkInterceptor(Zertifikatssperre.pruefung)
        .build()


    // [0.75] Zeitpunkt der letzten Antwort (gleich welcher Status) und des letzten Abrufs ohne Antwort.
    @Volatile private var antwortAm = 0L
    @Volatile private var netzfehlerAm = 0L
    // Verbindungswaechter: ohne Netz scheitern Abrufe sofort (siehe Abfangjaeger im client)
    internal val waechter = app.tryfolio.engine.Runde10c.Waechter()
    init {
        // Ausfall und Rueckkehr des Netzes gehen an NetzRueckkehr (Zweitweg neben dem Rueckruf des Systems)
        waechter.beiAusfall = { NetzRueckkehr.verloren() }
        waechter.beiRueckkehr = { NetzRueckkehr.melden() }
    }

    // Das Netz ist zurueck: Verbindungen der Leitung erneuern (nach dem Wechsel von Flugmodus, WLAN, Mobilfunk haengen
    // gepoolte Verbindungen fest, bis sie in die Zeitgrenze laufen), Fehlerstand des Waechters und die Pausen nach Fehlern der
    // Leitung loeschen. Pausen nach 429 und 403 bleiben (AbrufAblage), ebenso Rangfolge und Abschalter.
    fun netzNeu() {
        runCatching { client.connectionPool.evictAll() }
        waechter.zuruecksetzen(System.currentTimeMillis())
        antwortAm = System.currentTimeMillis()
        runCatching { ezb.netzPauseAufheben() }
        runCatching { rueckfall.netzPauseAufheben() }
        runCatching { finnhub.netzPauseAufheben() }
        runCatching { tiingo.netzPauseAufheben() }
        runCatching { twelve.netzPauseAufheben() }
        runCatching { frankfurter.netzPauseAufheben() }
        runCatching { freiKrypto.netzPauseAufheben() }
        runCatching { NasdaqAbrufe.netzNeu() }
    }

    // true, wenn der juengste Abruf ohne Antwort blieb (kein Netz, Zeitueberschreitung, Server nicht erreichbar).
    fun ohneVerbindung(): Boolean = netzfehlerAm > antwortAm || waechter.ohneNetz(System.currentTimeMillis())

    // Kurze Zeitlimits fuer Quellen, die oft haengen (Moskauer Boerse): sechs Sekunden fuer Verbindung und Lesen, zehn insgesamt;
    // Cookies und Verbindungen teilt der Client mit dem normalen
    private val schnellClient: OkHttpClient by lazy {
        client.newBuilder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS).build()
    }

    // [0.81] Nebenabrufe je Host an der Schleuse (AbrufVorrang): Kurs und Chart der offenen Seite behalten freie Plaetze
    @Volatile internal var schleuse = HostSchleuse()

    // [0.86] Abrufe, die am Netz scheiterten (UnknownHost, Zeitueberschreitung, E/A-Fehler), mit Zeit. HTTP-Fehler wie 403 und 429 stehen nicht darin.
    private val netzFehlerAbrufe = java.util.concurrent.ConcurrentLinkedDeque<Pair<String, Long>>()

    // Scheiterte seit seitMs ein Chart-Abruf von symbol am Netz?
    internal fun netzFehlerBei(symbol: String, seitMs: Long): Boolean {
        val teil = "/chart/" + enc(symbol)
        return netzFehlerAbrufe.any { it.second >= seitMs && it.first.substringBefore('?').endsWith(teil) }
    }

    private suspend fun get(url: String, c: OkHttpClient = client): String? {
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?')
        return schleuse.durch(host) { getOhneSchleuse(url, c) }
    }

    private suspend fun getOhneSchleuse(url: String, c: OkHttpClient): String? = suspendCancellableCoroutine { continuation ->
        val call = c.newCall(Request.Builder().url(url).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                // [0.86] Netzfehler (kein HTTP-Status, kein Abbruch durch die App) merken: der Tageschart fragt den Hauptplatz damit noch einmal
                if (!call.isCanceled()) {
                    netzFehlerAbrufe.addLast(call.request().url.toString() to System.currentTimeMillis())
                    while (netzFehlerAbrufe.size > 60) netzFehlerAbrufe.pollFirst()
                }
                if (continuation.isActive) continuation.resume(null)
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.use { r ->
                    // Hoechstens 16 MB, damit eine feindliche Antwort nicht den Speicher fuellt
                    try {
                        val b = r.body
                        if (!r.isSuccessful || b == null) null
                        else lesenBis(b.byteStream(), MAX_ANTWORT + 1).takeIf { it.size <= MAX_ANTWORT }
                            ?.toString(b.contentType()?.charset() ?: Charsets.UTF_8)
                    } catch (_: IOException) { null }
                }
                if (continuation.isActive) continuation.resume(body)
            }
        })
    }

    // Cookie und crumb, nur einmal je Sitzung noetig.
    // [0.81] Ein Abruf fuer alle (EinmalHolen): Beim ersten Start fragten Kurse, Profil, Halter und Analysten gleichzeitig je dreimal nacheinander
    // nach Cookie und crumb. Jetzt holt einer, die uebrigen warten auf sein Ergebnis, auch auf ein fehlgeschlagenes; die beiden Cookie-Seiten
    // laufen nebeneinander.
    private val crumbHolen = EinmalHolen<String> {
        // Mit Vorrang: auf den crumb warten Kurs und Chart, ein Nebenabruf darf ihn nicht aufhalten
        withContext(AbrufVorrangMarke) { crumbAbrufen() }
    }

    private suspend fun crumbAbrufen(): String? {
        kotlinx.coroutines.coroutineScope {
            val a = async { get("https://finance.yahoo.com/") }
            val b = async { get("https://fc.yahoo.com/") }
            a.await(); b.await()
        }
        return get("$Q1/v1/test/getcrumb")?.trim()?.takeIf { it.isNotEmpty() && it.length < 40 && !it.startsWith("<") }
    }

    private suspend fun ensureCrumb(): String? = crumbHolen.hole()

    // Der crumb ging nicht (abgelaufen oder Quelle gestoert): vergessen, damit der naechste Abruf einen neuen holt; ein inzwischen
    // neu geholter bleibt.
    private fun crumbVerwerfen(benutzt: String?) = crumbHolen.verwerfen(benutzt)

    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    // ------------------------------------------------------------ Weitere Kursquellen

    // Werte mit Praefix im Kuerzel ("MOEX:GAZP") kommen nicht von Yahoo, sondern von der Boerse selbst (KursQuelle)
    // [0.78] Antwortet die Boerse nicht, liefert die allgemeine Kursabfrage den letzten bekannten Stand (ArchivQuelle)
    private val weitere: List<KursQuelle> = listOf(KursQuellenKette(listOf(
        MoexQuelle { url -> get(url, schnellClient) },
        ArchivQuelle(
            KursQuellen.MOEX, "RUB", { symbole -> quotes(symbole) },
            { s, von, bis, abstand -> chart("$Q1/v8/finance/chart/${enc(s)}?interval=$abstand&period1=$von&period2=$bis&includePrePost=false") },
        ),
    )))

    private fun quelleFuer(symbol: String): Pair<KursQuelle, String>? {
        val (praefix, kennung) = KursQuellen.teile(symbol) ?: return null
        return weitere.firstOrNull { it.praefix == praefix }?.let { it to kennung }
    }

    // true, wenn die Kursquelle des Werts mehrfach nacheinander nicht geantwortet hat
    fun externAusfall(symbol: String): Boolean = quelleFuer(symbol)?.first?.antwortetNicht == true

    suspend fun externeKurse(symbols: List<String>): Map<String, Quote> {
        val aus = HashMap<String, Quote>()
        for ((praefix, liste) in symbols.mapNotNull { s -> KursQuellen.teile(s)?.let { it.first to it.second } }.groupBy({ it.first }, { it.second })) {
            val q = weitere.firstOrNull { it.praefix == praefix } ?: continue
            aus += runCatching { q.kurse(liste) }.getOrDefault(emptyMap())
        }
        return aus
    }

    // Einheiten der Handelswaehrung der weiteren Kursquellen je Euro (etwa Rubel)
    suspend fun externeWechselkurse(): Map<String, Double> {
        val aus = HashMap<String, Double>()
        for (q in weitere) aus += runCatching { q.wechselkurse() }.getOrDefault(emptyMap())
        return aus
    }

    // ------------------------------------------------------------ Rueckfall hinter der Hauptquelle

    // Werte ohne Praefix: zuerst Yahoo, dahinter Finnhub (laufende Kurse von US-Werten und Krypto), Massive (nur US-Werte,
    // Tageskerzen nach Handelsende), Tiingo und Twelve Data, jeweils mit dem eigenen Schluessel des Nutzers. Ohne
    // eingerichteten Schluessel bleibt eine Quelle stumm. Wechselkurse (EURUSD=X und andere) kommen ersatzweise von den
    // Referenzkursen der EZB, ohne Schluessel.
    @Volatile private var rueckfallSchluessel: () -> String = { "" }
    @Volatile private var rueckfallKontingent: Abrufkontingent? = null
    val rueckfall = MassiveQuelle({ url, kopf -> anfrage(url, kopf) }, { rueckfallSchluessel() }, { rueckfallKontingent })

    // Referenzkurse der EZB; der Stand liegt auf dem Geraet (ezbEinrichten)
    @Volatile private var ezbLesen: () -> StandSpeicher.Eintrag? = { null }
    @Volatile private var ezbSchreiben: (String) -> Unit = {}
    val ezb = EzbQuelle({ url, kopf -> anfrage(url, kopf) }, { ezbLesen() }, { ezbSchreiben(it) })

    fun ezbEinrichten(lesen: () -> StandSpeicher.Eintrag?, schreiben: (String) -> Unit) {
        ezbLesen = lesen
        ezbSchreiben = schreiben
    }

    // Finnhub: laufende Kurse von US-Werten und Krypto; Krypto in Euro rechnet mit dem Dollarkurs der EZB um
    @Volatile private var finnhubSchluessel: () -> String = { "" }
    val finnhub = FinnhubQuelle({ url, kopf -> anfrage(url, kopf) }, { finnhubSchluessel() }, { rueckfallKontingent }, { ezb.jeEuro("USD") })

    // Ohne Schluessel: Krypto von Kraken und Binance, Wechselkurse hinter der EZB von Frankfurter (siehe KryptoFreiKurse)
    val freiKrypto = KryptoFreiQuelle(KryptoFreiKurse.Anbieter.values().map { a ->
        KryptoFreiStufe(a, { url, kopf -> anfrage(url, kopf) }, { rueckfallKontingent })
    })
    val frankfurter = FrankfurterQuelle({ url, kopf -> anfrage(url, kopf) }, { rueckfallKontingent })
    // Spotpreise der EIA fuer Erdoel und Erdgas hinter Yahoo (market/EiaSpotKurse.kt)
    val eia = EiaQuelle({ url -> datei(url, 4_000_000) })
    // Monatsmittel der Weltbank (Pink Sheet) fuer Metalle und Agrarrohstoffe hinter der EIA, nur Monatskerzen (market/PinkSheetKurse.kt)
    val pinkSheet = PinkSheetQuelle({ url -> anfrage(url, mapOf("Accept" to "text/html"), max = 3_000_000).takeIf { it.ok }?.text }, { url -> datei(url, 8_000_000) })

    // Dahinter Tiingo (US-Tageskurse, Splits, Dividenden) und Twelve Data, jeweils mit eigenem Schluessel der Person
    @Volatile private var tiingoSchluessel: () -> String = { "" }
    @Volatile private var twelveSchluessel: () -> String = { "" }
    val tiingo = TiingoQuelle({ url, kopf -> anfrage(url, kopf) }, { tiingoSchluessel() }, { rueckfallKontingent })
    val twelve = TwelveDataQuelle({ url, kopf -> anfrage(url, kopf) }, { twelveSchluessel() }, { rueckfallKontingent })

    fun rueckfallEinrichten(
        schluessel: () -> String, kontingent: Abrufkontingent, tiingoKey: () -> String = { "" }, twelveKey: () -> String = { "" },
        finnhubKey: () -> String = { "" },
    ) {
        rueckfallSchluessel = schluessel
        finnhubSchluessel = finnhubKey
        rueckfallKontingent = kontingent
        tiingoSchluessel = tiingoKey
        twelveSchluessel = twelveKey
    }

    // Yahoo als erste Quelle der Kette. Dividenden und Splits laufen nicht ueber die Kette: Eine leere Antwort heisst
    // dort meist „gibt es nicht“ und soll kein Kontingent der zweiten Quelle kosten.
    private inner class Hauptquelle(private val prePost: Boolean) : KursQuelle {
        override val praefix = ""
        override val waehrung = ""
        // Ein Wert unter dem Frankfurter Alias (.F), den Yahoo dort nicht fuehrt, wird unter dem kanonischen Kuerzel (.DE) gefragt
        override suspend fun kurse(kennungen: List<String>): Map<String, Quote> =
            buildMap {
                for (s in kennungen) {
                    val q = chartQuote(s) ?: Symbolabbild.kanonisch(s).takeIf { it != s }?.let { k -> chartQuote(k)?.copy(symbol = s) }
                    if (q != null) put(s, q)
                }
            }
        override suspend fun kerzen(kennung: String, range: String, interval: String): Series =
            chart("$Q1/v8/finance/chart/${enc(kennung)}?interval=$interval&range=$range&includePrePost=$prePost").ifLeer {
                Symbolabbild.kanonisch(kennung).takeIf { it != kennung }?.let { k -> chart("$Q1/v8/finance/chart/${enc(k)}?interval=$interval&range=$range&includePrePost=$prePost") }
            }
        override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series =
            chart("$Q1/v8/finance/chart/${enc(kennung)}?interval=$interval&period1=${vonMs / 1000L}&period2=${bisMs / 1000L}&includePrePost=false").ifLeer {
                Symbolabbild.kanonisch(kennung).takeIf { it != kennung }?.let { k -> chart("$Q1/v8/finance/chart/${enc(k)}?interval=$interval&period1=${vonMs / 1000L}&period2=${bisMs / 1000L}&includePrePost=false") }
            }
        override suspend fun dividenden(kennung: String): List<DividendEvent> = emptyList()
        override suspend fun splits(kennung: String): List<app.tryfolio.engine.Splits.Split> = emptyList()
        override suspend fun suche(text: String): List<SearchHit> = emptyList()
        override suspend fun wechselkurse(): Map<String, Double> = emptyMap()
    }

    // [0.81] Die Ketten entstehen aus der zentralen Rangfolge (engine/Quellenrang.kt): gleiche Reihenfolge fuer jede Anlageklasse, jede
    // Quelle bleibt fuer Werte, die sie nicht fuehrt, still. Eine abgeschaltete Quelle (Nutzer oder Quellenbuendel) wird uebersprungen.
    // Quellen ohne Schluessel stehen vor denen mit Schluessel nur dort, wo die Liste es so festlegt.
    private fun implementierung(schluessel: String, prePost: Boolean): KursQuelle? = when (schluessel) {
        Q.YAHOO -> Hauptquelle(prePost)
        Q.KRAKEN, Q.BINANCE -> freiKrypto
        Q.FINNHUB -> finnhub
        Q.MASSIVE -> rueckfall
        Q.TIINGO -> tiingo
        Q.TWELVE -> twelve
        Q.EZB -> ezb
        Q.FRANKFURTER -> frankfurter
        Q.EIA -> eia
        Q.PINKSHEET -> pinkSheet
        Q.EIGENE -> EigeneQuelle()
        else -> KursZusatz.quelle(schluessel, this)
    }

    internal fun baueKette(art: Quellenrang.Datenart, prePost: Boolean): KursQuellenKette {
        val teile = ArrayList<Pair<MutableList<String>, KursQuelle>>()
        for (k in Quellenrang.kette(art)) {
            val impl = implementierung(k, prePost) ?: continue
            val letzte = teile.lastOrNull()
            if (letzte != null && letzte.second === impl) letzte.first += k else teile += mutableListOf(k) to impl
        }
        // Yahoo bekommt das Symbol der Notierung (auch den Frankfurter Alias), alle anderen das kanonische Symbol
        return KursQuellenKette(teile.map { (ks, q) -> Schaltbar(ks, q, kanonisch = ks.first() != Q.YAHOO) }, teile.map { it.first }, art)
    }

    private val kursKette by lazy { baueKette(Quellenrang.Datenart.KURS, false) }
    private val allgemein by lazy { baueKette(Quellenrang.Datenart.HISTORIE_TAGE, true) }
    private val allgemeinOhneRand by lazy { baueKette(Quellenrang.Datenart.HISTORIE_TAGE, false) }

    // Quellen der Kette in der Reihenfolge des Codes (fuer den Test gegen die Rangfolge)
    internal fun ketteSchluessel(art: Quellenrang.Datenart): List<String> = when (art) {
        Quellenrang.Datenart.KURS -> kursKette
        else -> allgemein
    }.stufen.flatten()

    // ------------------------------------------------------------ Kurse

    suspend fun quotes(symbols: List<String>): Map<String, Quote> {
        if (symbols.isEmpty()) return emptyMap()
        if (symbols.any { KursQuellen.istExtern(it) }) {
            val (extern, yahoo) = symbols.partition { KursQuellen.istExtern(it) }
            return externeKurse(extern) + quotes(yahoo)
        }
        val viaBatch = batchQuotes(symbols)
        val missing = symbols.filter { it !in viaBatch }
        if (missing.isEmpty()) return viaBatch
        val fallback = mutableMapOf<String, Quote>()
        // Je Wert einzeln: Eckdaten aus dem Chart-Endpunkt, sonst die naechsten Quellen der Rangfolge. [0.81] Bis zu drei gleichzeitig statt
        // nacheinander: Der Hauptkurs einer Seite wartete sonst auf die Ketten von Zweitnotiz und Frischquellen hinter ihm. Pausen und
        // Sperren je Quelle gelten weiter (Interceptor), mehr als drei laufen nie zugleich.
        val tor = kotlinx.coroutines.sync.Semaphore(FALLBACK_PARALLEL)
        val einzeln = kotlinx.coroutines.coroutineScope {
            missing.map { s -> async { tor.withPermit { s to kursKette.kurse(listOf(s))[s] } } }.awaitAll()
        }
        for ((s, q) in einzeln) if (q != null) fallback[s] = q
        return viaBatch + fallback
    }

    // Kennzahlen fuer den Depotfinder je Kuerzel: KGV, KBV, Gewinn je Aktie (letzte zwoelf Monate und erwartet),
    // Buchwert je Aktie und Dividendenrendite. Bis 100 Kuerzel je Abfrage. zusatz: weitere Felder (Aktienfinder, 5.92);
    // Texte wie „2.3 - Buy“ zaehlen mit der Zahl davor.
    suspend fun kennzahlen(symbols: List<String>, zusatz: List<String> = emptyList()): Map<String, Map<String, Double>> {
        if (symbols.isEmpty() || !Quellenwahl.erlaubt(Q.YAHOO)) return emptyMap()
        // [0.81] Zweiter Versuch mit frischem crumb: ein abgelaufener crumb (Antwort 401) liess sonst den ganzen Lauf des Aktienfinders leer
        var body: String? = null
        for (versuch in 0 until 2) {
            val c = ensureCrumb() ?: return emptyMap()
            body = get("$Q1/v7/finance/quote?format=json&symbols=${symbols.take(100).joinToString(",") { enc(it) }}&crumb=${enc(c)}")
            if (body != null) break
            crumbVerwerfen(c)
        }
        val text = body ?: return emptyMap()
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyMap()
        val res = root["quoteResponse"]?.jsonObject?.get("result") as? JsonArray ?: return emptyMap()
        val felder = Quellen.felder("yahoo", "kennzahlen", listOf("trailingPE", "priceToBook", "epsTrailingTwelveMonths", "epsForward", "bookValue", "trailingAnnualDividendYield")) + zusatz + "trailingAnnualDividendRate"
        return res.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val s = o["symbol"]?.jsonPrimitive?.content ?: return@mapNotNull null
            s to felder.distinct().mapNotNull { f ->
                val t = (o[f] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@mapNotNull null
                // Zusatzfelder duerfen auch Wahrheitswerte sein (true 1, false 0)
                (t.toDoubleOrNull() ?: if (f in zusatz) when (t) { "true" -> 1.0; "false" -> 0.0; else -> t.trim().substringBefore(' ').toDoubleOrNull() } else null)?.let { f to it }
            }.toMap().let { app.tryfolio.engine.Runde13b.kennzahlenBereinigt(it) }
        }.toMap()
    }

    // Ohne Einzelabruf fehlender Werte, fuer lange Listen wie die Entdecken-Seiten.
    private val FALLBACK_PARALLEL = 3

    suspend fun quotesBatchOnly(symbols: List<String>): Map<String, Quote> {
        if (symbols.isEmpty()) return emptyMap()
        val (extern, yahoo) = symbols.partition { KursQuellen.istExtern(it) }
        return externeKurse(extern) + (if (yahoo.isEmpty()) emptyMap() else batchQuotes(yahoo))
    }

    private suspend fun batchQuotes(symbols: List<String>): Map<String, Quote> {
        if (!Quellenwahl.erlaubt(Q.YAHOO)) return emptyMap()
        val c = ensureCrumb() ?: return emptyMap()
        val list = symbols.joinToString(",") { enc(it) }
        val url = "$Q1/v7/finance/quote?format=json&symbols=$list&crumb=${enc(c)}"
        val body = get(url) ?: run { crumbVerwerfen(c); return emptyMap() }
        val parsed = runCatching { json.decodeFromString<QuoteEnvelope>(body) }.getOrNull() ?: run { Quellen.drift("yahoo"); return emptyMap() }
        val now = System.currentTimeMillis()
        return parsed.quoteResponse?.result.orEmpty().mapNotNull { it.toQuote(now) }.associateBy { it.symbol }
            .also { if (it.isNotEmpty()) Quellenstand.geantwortet(Quellenrang.Datenart.KURS, Q.YAHOO) }
    }

    // Eckdaten aus dem Chart-Endpunkt, funktioniert auch ohne crumb.
    suspend fun chartQuote(symbol: String): Quote? {
        val body = get("$Q1/v8/finance/chart/${enc(symbol)}?interval=1d&range=5d") ?: return null
        return chartQuoteAus(symbol, body)
    }

    // Quote aus der Chart-Antwort; den Vortag bestimmt ChartVortag aus Kerzen und Marktzeit.
    internal fun chartQuoteAus(symbol: String, body: String): Quote? {
        val env = runCatching { json.decodeFromString<ChartEnvelope>(body) }.getOrNull() ?: run { Quellen.drift("yahoo"); return null }
        val res = env.chart?.result?.firstOrNull() ?: return null
        val m = res.meta ?: return null
        val price = m.regularMarketPrice ?: return null
        val prev = ChartVortag.schluss(
            res.timestamp, res.indicators?.quote?.firstOrNull()?.close, m.regularMarketTime, m.gmtoffset,
            m.previousClose, m.chartPreviousClose, price,
        )
        return Quote(
            symbol = m.symbol ?: symbol,
            name = (m.longName ?: m.shortName)?.let { app.tryfolio.engine.KlammerUmbruch.einLeerzeichen(it) } ?: Symbols.name(symbol),
            price = price,
            prevClose = prev,
            dayHigh = m.regularMarketDayHigh ?: 0.0,
            dayLow = m.regularMarketDayLow ?: 0.0,
            weekHigh52 = m.fiftyTwoWeekHigh ?: 0.0,
            weekLow52 = m.fiftyTwoWeekLow ?: 0.0,
            volume = m.regularMarketVolume ?: 0.0,
            nativeCurrency = m.currency ?: "EUR",
            nativePrice = price,
            regularPrice = price,
            exchange = m.exchangeName ?: "",
            marketState = "UNKNOWN",
            updatedAt = System.currentTimeMillis(),
            marketTime = (m.regularMarketTime ?: 0L) * 1000L,
        )
    }

    // ------------------------------------------------------------ Historie

    // Kursreihe einschliesslich vor- und nachboerslichem Handel. Fuer Intraday-Zeitraeume liefert
    // das Handelsfenster des Tages den Rahmen der Zeitachse.
    suspend fun candles(symbol: String, range: String, interval: String, prePost: Boolean = true): Series {
        if (range == "max") return candlesMax(symbol, interval, prePost)
        quelleFuer(symbol)?.let { (q, k) -> return q.kerzen(k, range, interval) }
        val kette = if (prePost) allgemein else allgemeinOhneRand
        val roh = kette.kerzen(symbol, range, interval)
        val kanon = Symbolabbild.kanonisch(symbol)
        // Tagesschlusskurse der Werte in Depot und Merkliste lokal aufzeichnen; bei einem Ausfall der Quellen fuellt die Aufzeichnung den Verlauf
        withContext(Dispatchers.IO) { Kursspur.aufzeichnen(kanon, roh.candles, interval, kette.zuletztSchluessel) }
        // [0.87] Intraday-Kerzen der Charts 1T, 5T und 1M ebenso aufzeichnen; Luecken der Antwort fuellen die gespeicherten Kerzen (market/Intradayspur.kt)
        val mitSpur = if (!prePost) roh else withContext(Dispatchers.IO) {
            Intradayspur.aufzeichnen(kanon, roh.candles, interval, kette.zuletztSchluessel)
            Intradayspur.ergaenzt(kanon, roh, range, interval)
        }
        return Kursspur.ergaenzt(kanon, EigeneKurse.ergaenzt(kanon, mitSpur, range, interval), range, interval).lokalWenn(roh)
    }

    private val MAX_GENUG_KERZEN = 400

    // Ganze Geschichte eines Werts (Zeitraum Max): Anders als range=max (Quartalswerte) behaelt der Abruf ab Anfang der Zeit die
    // Wochenwerte. Liefert die Kette so nur wenig, gilt der Abruf der letzten zehn Jahre, wenn er mehr Kerzen hat.
    private suspend fun candlesMax(symbol: String, interval: String, prePost: Boolean): Series {
        if (quelleFuer(symbol) != null) return candles(symbol, "10y", interval, prePost)
        // Direkt bei Yahoo: in der Kette steht davor eine Quelle mit nur wenigen eigenen Kursen, die eine kurze Reihe liefern wuerde
        val voll = (if (Quellenwahl.erlaubt(Q.YAHOO)) runCatching { Hauptquelle(false).kerzenZwischen(symbol, 0L, System.currentTimeMillis(), interval) }.getOrNull() else null)
            ?.takeIf { it.candles.isNotEmpty() }
            ?: runCatching { candlesBetween(symbol, 0L, System.currentTimeMillis() / 1000L, interval) }.getOrNull()
        if (voll != null && voll.candles.size >= MAX_GENUG_KERZEN) return voll
        val zehn = candles(symbol, "10y", interval, prePost)
        return if (voll != null && voll.candles.size >= zehn.candles.size) voll else zehn
    }

    // Zeitpunkte in Sekunden seit 1970. Anders als bei range=max bleibt die Aufloesung erhalten,
    // bei max liefert Yahoo Wochenwerte nur als Quartalswerte.
    suspend fun candlesBetween(symbol: String, fromSec: Long, toSec: Long, interval: String = "1d"): Series {
        quelleFuer(symbol)?.let { (q, k) -> return q.kerzenZwischen(k, fromSec * 1000L, toSec * 1000L, interval) }
        val kanon = Symbolabbild.kanonisch(symbol)
        val roh = allgemeinOhneRand.kerzenZwischen(symbol, fromSec * 1000L, toSec * 1000L, interval)
        withContext(Dispatchers.IO) { Kursspur.aufzeichnen(kanon, roh.candles, interval, allgemeinOhneRand.zuletztSchluessel) }
        return Kursspur.ergaenzt(kanon, EigeneKurse.ergaenzt(kanon, roh, fromSec * 1000L, toSec * 1000L, interval), fromSec * 1000L, toSec * 1000L, interval).lokalWenn(roh)
    }

    private fun Series.lokalWenn(roh: Series): Series = if (roh.candles.isEmpty() && candles.isNotEmpty()) copy(nurLokal = true) else this

    // Bis zu 20 Werte in einer Abfrage. Werte ohne Antwort fehlen in der Karte.
    suspend fun schlusskurse(symbols: List<String>, range: String, interval: String = "1d"): Map<String, List<Candle>> {
        if (symbols.isEmpty()) return emptyMap()
        if (symbols.any { KursQuellen.istExtern(it) }) {
            val (extern, yahoo) = symbols.partition { KursQuellen.istExtern(it) }
            val ext = extern.mapNotNull { s -> quelleFuer(s)?.let { (q, k) -> runCatching { q.kerzen(k, range, interval).candles }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { s to it } } }.toMap()
            return ext + schlusskurse(yahoo, range, interval)
        }
        // [0.90] Mehr als 20 Werte (Branchenphase USA mit 21 Branchen-ETFs): in Stuecken zu 20, sonst fiel der letzte Wert still weg
        if (symbols.size > SPARK_MAX) {
            val alle = HashMap<String, List<Candle>>()
            for (stueck in abfrageStuecke(symbols)) alle.putAll(schlusskurse(stueck, range, interval))
            return alle
        }
        val liste = symbols.take(20).joinToString(",") { enc(it) }
        val aus = HashMap<String, List<Candle>>()
        val body = get("$Q1/v7/finance/spark?symbols=$liste&range=$range&interval=${enc(interval)}")
        val env = body?.let { b -> runCatching { json.decodeFromString<SparkEnvelope>(b) }.getOrNull() }
        for (r in env?.spark?.result.orEmpty()) {
            val d = r.response?.firstOrNull() ?: continue
            val ts = d.timestamp ?: continue
            val schluss = d.indicators?.quote?.firstOrNull()?.close ?: continue
            val kerzen = ts.indices.mapNotNull { i -> schluss.getOrNull(i)?.let { c -> Candle(ts[i] * 1000L, c, c, c, c) } }
            if (kerzen.isNotEmpty() && r.symbol.isNotBlank()) aus[r.symbol] = kerzen
        }
        // Krypto und Wechselkurse, die Yahoo nicht lieferte (Ausfall, leere Antwort): hoechstens sechs je Abfrage von den
        // Quellen ohne Schluessel
        for (s in symbols.take(20).filter { it !in aus && (KryptoFreiKurse.paar(it) != null || EzbKurse.paar(it) != null || EiaSpotKurse.reihe(it) != null) }.take(6)) {
            val l = runCatching { freiKerzen(s, range, interval) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: continue
            aus[s] = l
        }
        return aus
    }

    // Kerzen von den Quellen ohne Schluessel: Krypto (Kraken, Binance), Wechselkurs (Frankfurter) oder Erdoel und Erdgas (EIA)
    private suspend fun freiKerzen(symbol: String, range: String, interval: String): List<Candle> =
        (if (KryptoFreiKurse.paar(symbol) != null) freiKrypto else if (EiaSpotKurse.reihe(symbol) != null) eia else frankfurter).kerzen(symbol, range, interval).candles

    // Erwaehnung auf Reddit laut ApeWisdom: Rang, Erwaehnungen und Upvotes der letzten 24 Stunden und davor.
    data class Erwaehnung(
        val rang: Int, val ticker: String, val name: String, val erwaehnungen: Int, val upvotes: Int,
        val rangVorher: Int?, val erwaehnungenVorher: Int?,
    )

    // Fonds stehen bei ApeWisdom als "Anbieter - Fondsname"; der Fondsname allein ist die brauchbare Bezeichnung
    internal fun apeName(name: String): String = name.substringAfter(" - ", name).trim().ifEmpty { name }

    // Kuerzel, die in Beitraegen fast immer etwas anderes meinen als das Wertpapier (Behoerden, Laender, Fachwoerter)
    internal val APE_KEIN_WERT = setOf("CIA", "FBI", "IRS", "USA", "CEO", "IPO", "DD", "DTE", "AM")

    // Meisterwaehnte Aktien auf Reddit ueber die freie Schnittstelle von ApeWisdom (https://apewisdom.io/api/).
    // 100 Werte je Seite, nach Erwaehnungen der letzten 24 Stunden sortiert. Leer, wenn der Dienst nicht antwortet.
    suspend fun apeWisdom(filter: String = "all-stocks"): List<Erwaehnung> {
        val body = get("https://apewisdom.io/api/v1.0/filter/${enc(filter)}/page/1") ?: return emptyList()
        val wurzel = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
        val liste = wurzel["results"] as? kotlinx.serialization.json.JsonArray ?: return emptyList()
        fun kotlinx.serialization.json.JsonObject.zahl(k: String): Int? =
            (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim()?.toDoubleOrNull()?.toInt()
        fun kotlinx.serialization.json.JsonObject.text(k: String): String =
            (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it != "null" }.orEmpty()
        return liste.mapNotNull { e ->
            val o = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            val ticker = o.text("ticker").trim().uppercase().takeIf { it.isNotEmpty() && it !in APE_KEIN_WERT } ?: return@mapNotNull null
            Erwaehnung(o.zahl("rank") ?: 0, ticker, apeName(unescape(o.text("name"))), o.zahl("mentions") ?: 0, o.zahl("upvotes") ?: 0,
                o.zahl("rank_24h_ago"), o.zahl("mentions_24h_ago"))
        }
    }

    // Bei Yahoo Finance gerade viel aufgerufene Werte einer Region.
    suspend fun trending(region: String, anzahl: Int = 25): List<String> {
        val body = get("$Q1/v1/finance/trending/${enc(region)}?count=$anzahl") ?: return emptyList()
        return yahooSymbole(body)
    }

    // Vordefinierte Listen von Yahoo Finance wie most_actives, day_gainers oder day_losers.
    suspend fun screener(id: String, anzahl: Int = 25): List<String> {
        val c = ensureCrumb()
        val body = get("$Q1/v1/finance/screener/predefined/saved?scrIds=${enc(id)}&count=$anzahl&formatted=false" + (c?.let { "&crumb=${enc(it)}" } ?: ""))
            ?: return emptyList()
        return yahooSymbole(body)
    }

    private fun yahooSymbole(body: String): List<String> = runCatching {
        val r = (json.parseToJsonElement(body).jsonObject["finance"]?.jsonObject?.get("result") as? JsonArray)?.firstOrNull() as? JsonObject
        (r?.get("quotes") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("symbol")?.jsonPrimitive?.content?.takeIf { s -> s.isNotBlank() } }
    }.getOrDefault(emptyList())

    // Taegliche Aufrufe eines Wikipedia-Artikels ohne Bots ueber die Wikimedia-Schnittstelle, aelteste zuerst.
    // Die Daten sind frei (CC0) und etwa einen Tag verzoegert. artikel ist der Titel wie in der Adresse.
    suspend fun wikiAufrufe(sprache: String, artikel: String, tage: Int = 60): List<Int> {
        fun tag(ms: Long) = java.time.LocalDate.ofEpochDay(Math.floorDiv(ms, 86_400_000L)).let { "%04d%02d%02d".format(it.year, it.monthValue, it.dayOfMonth) }
        val jetzt = System.currentTimeMillis()
        val bis = tag(jetzt - 86_400_000L)
        val von = tag(jetzt - tage * 86_400_000L)
        val titel = enc(java.net.URLDecoder.decode(artikel, "UTF-8").replace(' ', '_'))
        val body = get("https://wikimedia.org/api/rest_v1/metrics/pageviews/per-article/${enc(sprache)}.wikipedia/all-access/user/$titel/daily/$von/$bis")
            ?: return emptyList()
        return runCatching {
            (json.parseToJsonElement(body).jsonObject["items"] as? JsonArray).orEmpty().mapNotNull {
                (it as? JsonObject)?.get("views")?.jsonPrimitive?.content?.toDoubleOrNull()?.toInt()
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun chart(url: String): Series {
        val body = get(url) ?: return Series(emptyList())
        val env = runCatching { json.decodeFromString<ChartEnvelope>(body) }.getOrNull() ?: return Series(emptyList())
        val res = env.chart?.result?.firstOrNull() ?: return Series(emptyList())
        val ts = res.timestamp ?: return Series(emptyList())
        val q = res.indicators?.quote?.firstOrNull() ?: return Series(emptyList())
        val out = ArrayList<Candle>(ts.size)
        for (i in ts.indices) {
            val close = q.close?.getOrNull(i) ?: continue
            out += Candle(
                t = ts[i] * 1000L,
                open = q.open?.getOrNull(i) ?: close,
                high = q.high?.getOrNull(i) ?: close,
                low = q.low?.getOrNull(i) ?: close,
                close = close,
                volume = q.volume?.getOrNull(i) ?: 0.0,
            )
        }
        val period = res.meta?.currentTradingPeriod
        val start = (period?.pre?.start ?: period?.regular?.start ?: 0L) * 1000L
        val end = (period?.post?.end ?: period?.regular?.end ?: 0L) * 1000L
        return Series(out, start, end)
    }

    // ------------------------------------------------------------ Dividenden

    // Ein Ausschuettungstermin: Ex-Tag und Betrag je Stueck in der Handelswaehrung.
    data class DividendEvent(val exDate: Long, val amount: Double)

    // Dividenden der letzten Monate aus dem Chart-Endpunkt (events=div).
    // Yahoo liefert nur vergangene Ex-Tage; kuenftige Termine stehen im Kalender des Profils.
    suspend fun dividends(symbol: String, range: String = "1y"): List<DividendEvent> {
        quelleFuer(symbol)?.let { (q, k) ->
            val seit = System.currentTimeMillis() - Iss.tage(range) * 86_400_000L
            return runCatching { q.dividenden(k) }.getOrDefault(emptyList()).filter { it.exDate >= seit }
        }
        // rang:dividenden:yahoo
        val body = if (Quellenwahl.erlaubt(Q.YAHOO)) get("$Q1/v8/finance/chart/${enc(symbol)}?interval=1d&range=$range&events=div") else null
        if (body == null) return dividendenRueckfall(symbol, range)
        return dividendenAus(body)
    }

    // Alle Dividenden seit Beginn der Notierung (period1=0 wie bei den Tageskerzen der ganzen Historie). interval: Raster der Kerzen,
    // die Termine sind davon unabhaengig; "1wk" liefert dieselben Dividenden mit rund einem Fuenftel der Datenmenge.
    suspend fun dividendsGesamt(symbol: String, bisSec: Long, interval: String = "1d"): List<DividendEvent> {
        quelleFuer(symbol)?.let { (q, k) -> return runCatching { q.dividenden(k) }.getOrDefault(emptyList()).filter { it.exDate <= bisSec * 1000L } }
        val body = if (Quellenwahl.erlaubt(Q.YAHOO)) get("$Q1/v8/finance/chart/${enc(symbol)}?interval=$interval&period1=0&period2=$bisSec&events=div") else null
        if (body == null) return dividendenRueckfall(symbol, null).filter { it.exDate <= bisSec * 1000L }
        return dividendenAus(body)
    }

    // [0.81] Gleiche Rangfolge fuer beide Abfragen: ohne Antwort von Yahoo Massive, dann Tiingo, jeweils mit eigenem Schluessel und
    // nur, wenn ihr Verlauf den Zeitraum ganz abdeckt (range null: ganze Historie, dann nur Tiingo mit seinen zehn Jahren).
    private suspend fun dividendenRueckfall(symbol: String, range: String?): List<DividendEvent> {
        val tage = (if (range == null) TiingoKurse.zeitraumTage("10y") else TiingoKurse.zeitraumTage(range)) ?: return emptyList()
        val seit = System.currentTimeMillis() - tage * 86_400_000L
        // rang:dividenden:massive
        if (range != null && MassiveKurse.zeitraumTage(range) != null && Quellenwahl.erlaubt(Q.MASSIVE)) {
            val m = runCatching { rueckfall.dividenden(symbol) }.getOrDefault(emptyList()).filter { it.exDate >= seit }
            if (m.isNotEmpty()) { Quellenstand.geantwortet(Quellenrang.Datenart.DIVIDENDEN, Q.MASSIVE); return m }
        }
        // rang:dividenden:tiingo
        if (!Quellenwahl.erlaubt(Q.TIINGO)) return emptyList()
        return runCatching { tiingo.dividenden(symbol) }.getOrDefault(emptyList()).let { l -> if (range == null) l else l.filter { it.exDate >= seit } }
            .also { if (it.isNotEmpty()) Quellenstand.geantwortet(Quellenrang.Datenart.DIVIDENDEN, Q.TIINGO) }
    }

    private fun dividendenAus(body: String?): List<DividendEvent> {
        if (body == null) return emptyList()
        val env = runCatching { json.decodeFromString<ChartEnvelope>(body) }.getOrNull() ?: return emptyList()
        val divs = env.chart?.result?.firstOrNull()?.events?.dividends ?: return emptyList()
        return divs.values.mapNotNull { d ->
            val ts = d.date ?: return@mapNotNull null
            val amt = d.amount ?: return@mapNotNull null
            if (amt <= 0) null else DividendEvent(ts * 1000L, amt)
        }.sortedBy { it.exDate }
    }

    // Die groessten Positionen eines Fonds (Modul topHoldings) fuer die Rueckwaertssuche: Kuerzel mit Gewicht in Prozent.
    // Nur mit eingeschaltetem Yahoo Finance. code 0: keine Antwort (auch ohne crumb), 403 und 429: gesperrt.
    class EtfTop(val code: Int, val positionen: List<Pair<String, Double>>)

    suspend fun etfTop(symbol: String): EtfTop {
        if (!Quellenwahl.erlaubt(Q.YAHOO)) return EtfTop(0, emptyList())
        val c = ensureCrumb() ?: return EtfTop(0, emptyList())
        val a = anfrage("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=topHoldings&crumb=${enc(c)}")
        if (a.code == 401) crumbVerwerfen(c)
        val liste = a.text?.let { t ->
            runCatching {
                json.parseToJsonElement(t).jsonObject["quoteSummary"]?.jsonObject?.get("result")?.let { it as? JsonArray }
                    ?.firstOrNull()?.jsonObject?.get("topHoldings")?.jsonObject?.get("holdings") as? JsonArray
            }.getOrNull()
        }.orEmpty().mapNotNull { h ->
            val o = h as? JsonObject ?: return@mapNotNull null
            val s = o["symbol"]?.jsonPrimitive?.content.orEmpty().trim()
            val raw = (o["holdingPercent"] as? JsonObject)?.get("raw")?.jsonPrimitive?.content?.toDoubleOrNull() ?: return@mapNotNull null
            if (s.isEmpty() || raw <= 0) null else s to Math.round(raw * 10_000.0) / 100.0
        }
        return EtfTop(a.code, liste)
    }

    // Fondsprofil fuer die ETF-Produkte im Aktienfinder (quoteSummary, Module fundProfile und summaryDetail): Kostenquote, Familie, Kategorie,
    // Volumen, Rendite. code 0: keine Antwort oder Yahoo ausgeschaltet, 403 und 429: gesperrt (die Sammlung bricht dann ab).
    class EtfProfilAntwort(val code: Int, val profil: app.tryfolio.engine.EtfProdukte.Profil?)

    suspend fun etfProfil(symbol: String): EtfProfilAntwort {
        if (!Quellenwahl.erlaubt(Q.YAHOO)) return EtfProfilAntwort(0, null)
        val c = ensureCrumb() ?: return EtfProfilAntwort(0, null)
        val a = anfrage("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=fundProfile,summaryDetail&crumb=${enc(c)}")
        if (a.code == 401) crumbVerwerfen(c)
        return EtfProfilAntwort(a.code, a.text?.let { app.tryfolio.engine.EtfProdukte.profilLesen(it) })
    }

    // Groesste Positionen, Branchen und Anlageklassen eines Fonds (quoteSummary, Modul topHoldings); null ohne Daten.
    suspend fun etfBestand(symbol: String): app.tryfolio.engine.Durchschau.Bestand? {
        val c = ensureCrumb() ?: return null
        val body = get("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=topHoldings,fundProfile&crumb=${enc(c)}") ?: return null
        val ergebnis = runCatching {
            json.parseToJsonElement(body).jsonObject["quoteSummary"]?.jsonObject?.get("result")?.let { it as? JsonArray }
                ?.firstOrNull()?.jsonObject
        }.getOrNull()
        val th = ergebnis?.get("topHoldings") as? JsonObject ?: JsonObject(emptyMap())
        if (ergebnis == null) return null
        // TER (5.94): fundProfile.feesExpensesInvestment.annualReportExpenseRatio als Anteil
        val kosten = ((ergebnis["fundProfile"] as? JsonObject)?.get("feesExpensesInvestment") as? JsonObject)?.get("annualReportExpenseRatio")
        fun raw(e: JsonElement?): Double = when (e) {
            is JsonObject -> e["raw"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
            null -> 0.0
            else -> runCatching { e.jsonPrimitive.content.toDoubleOrNull() }.getOrNull() ?: 0.0
        }
        val positionen = (th["holdings"] as? JsonArray).orEmpty().mapNotNull { h ->
            val o = h as? JsonObject ?: return@mapNotNull null
            val a = raw(o["holdingPercent"]).takeIf { it > 0 } ?: return@mapNotNull null
            val s = o["symbol"]?.jsonPrimitive?.content.orEmpty()
            app.tryfolio.engine.Durchschau.Position(s, o["holdingName"]?.jsonPrimitive?.content.orEmpty().ifBlank { s }, a)
        }
        val branchen = (th["sectorWeightings"] as? JsonArray).orEmpty().mapNotNull { e ->
            val (k, v) = (e as? JsonObject)?.entries?.firstOrNull() ?: return@mapNotNull null
            val a = raw(v).takeIf { it > 0 } ?: return@mapNotNull null
            app.tryfolio.engine.Durchschau.sektor(k) to a
        }.sortedByDescending { it.second }
        val ter = raw(kosten).takeIf { it > 0 && it < 0.05 }?.times(100)
        if (positionen.isEmpty() && branchen.isEmpty() && ter == null) return null
        return app.tryfolio.engine.Durchschau.Bestand(
            positionen, branchen, raw(th["stockPosition"]), raw(th["bondPosition"]), raw(th["cashPosition"]),
            ter = ter,
        )
    }

    // Aktiensplits der letzten zehn Jahre (Monatskerzen halten die Antwort klein). Der Zeitpunkt ist der Beginn des
    // Splittags in UTC.
    suspend fun splits(symbol: String, bereich: String = "10y"): List<app.tryfolio.engine.Splits.Split>? {
        quelleFuer(symbol)?.let { (q, k) -> return runCatching { q.splits(k) }.getOrNull() }
        // rang:splits:yahoo
        val body = (if (Quellenwahl.erlaubt(Q.YAHOO)) get("$Q1/v8/finance/chart/${enc(symbol)}?interval=1mo&range=$bereich&events=split") else null)
            // rang:splits:tiingo
            ?: return if (Quellenwahl.erlaubt(Q.TIINGO)) runCatching { tiingo.splitsOderNull(symbol) }.getOrNull() else null
        val env = runCatching { json.decodeFromString<ChartEnvelope>(body) }.getOrNull() ?: return null
        val splits = env.chart?.result?.firstOrNull()?.events?.splits ?: return emptyList()
        return splits.values.mapNotNull { s ->
            val ts = s.date ?: return@mapNotNull null
            val z = s.numerator?.takeIf { it > 0 } ?: return@mapNotNull null
            val n = s.denominator?.takeIf { it > 0 } ?: return@mapNotNull null
            app.tryfolio.engine.Splits.Split(ts * 1000L / 86_400_000L * 86_400_000L, z, n)
        }.sortedBy { it.t }
    }

    // ------------------------------------------------------------ Stammdaten, Kennzahlen, Finanzen

    // Ein Berichtszeitraum der Finanzen: Umsatz und Gewinn in der Berichtswaehrung.
    @Serializable
    data class FinPeriod(val label: String, val endDate: Long, val revenue: Double, val earnings: Double,
                         val grossProfit: Double = 0.0, val operatingIncome: Double = 0.0)

    @Serializable
    data class EpsPeriod(val label: String, val actual: Double, val estimate: Double)

    @Serializable
    data class Profile(
        val financialCurrency: String = "",
        val description: String = "",
        val sector: String = "",
        val industry: String = "",
        val country: String = "",
        val website: String = "",
        // Investor-Relations-Seite aus dem Firmenprofil; leer, wenn die Quelle keine nennt
        val irWebsite: String = "",
        val employees: Int = 0,
        val targetPrice: Double = 0.0,
        val targetLow: Double = 0.0,
        val targetHigh: Double = 0.0,
        val recommendation: String = "",
        val recommendationMean: Double = 0.0,
        val analystCount: Int = 0,
        // Abrufzeitpunkt der Analystenwerte (Kursziele, Empfehlung, Zahl); 0 bei aelteren gespeicherten Profilen
        val analystenStand: Long = 0L,
        val eps: Double = 0.0,
        val forwardPe: Double = 0.0,
        // Erwarteter Gewinn je Aktie (Yahoo oder Analystenschaetzung), 0 = unbekannt; Grundlage der Plausibilitaetspruefung
        val epsErwartet: Double = 0.0,
        val priceToBook: Double = 0.0,
        val beta: Double = 0.0,
        val dividendYield: Double = 0.0,
        val dividendRate: Double = 0.0,
        val payoutRatio: Double = 0.0,
        val enterpriseValue: Double = 0.0,
        val revenue: Double = 0.0,
        val ebitda: Double = 0.0,
        val netIncome: Double = 0.0,
        val revenueGrowth: Double = 0.0,
        val earningsGrowth: Double = 0.0,
        val grossMargin: Double = 0.0,
        val operatingMargin: Double = 0.0,
        val profitMargin: Double = 0.0,
        val totalCash: Double = 0.0,
        val totalDebt: Double = 0.0,
        val freeCashflow: Double = 0.0,
        val operatingCashflow: Double = 0.0,
        val returnOnEquity: Double = 0.0,
        val totalAssets: Double = 0.0,
        val totalLiabilities: Double = 0.0,
        val equity: Double = 0.0,
        val earningsDate: Long = 0L,
        val earningsEstimate: Double = 0.0,
        val exDividendDate: Long = 0L,
        val dividendDate: Long = 0L,
        val yearly: List<FinPeriod> = emptyList(),
        val quarterly: List<FinPeriod> = emptyList(),
        val epsHistory: List<EpsPeriod> = emptyList(),
        val shortName: String = "",
        val longName: String = "",
        // Fuer den Kennzahlenvergleich (seit 5.91): KGV, KUV, EV/EBITDA, Fremd- durch Eigenkapital (Verhaeltnis),
        // Kurs und Boersenwert in der Handelswaehrung
        val trailingPe: Double = 0.0,
        val priceToSales: Double = 0.0,
        val evToEbitda: Double = 0.0,
        val debtToEquity: Double = 0.0,
        val currentPrice: Double = 0.0,
        val marketCap: Double = 0.0,
        // 5.92: weitere Kennzahlen fuer das Blatt „Alle Kennzahlen“ (Anteile in Prozent wie oben)
        val mehr: MehrKennzahlen = MehrKennzahlen(),
        // 5.97: Erwartungen zu den naechsten Quartalszahlen und Verlauf der letzten (Quartalsblick)
        val quartal: Quartalsblick.Daten? = null,
        // [0.81] Felder, die Yahoo leer ließ und die aus den SEC-Abschlüssen gerechnet sind (SecRueckfall.Feld); leer, wenn alles von Yahoo kommt
        val secFelder: List<String> = emptyList(),
        // [0.88 Welle 3] Felder, die aus den ESEF-Abschluessen (filings.xbrl.org) ergaenzt sind (EsefRueckfall); leer, wenn alles von Yahoo kommt
        val esefFelder: List<String> = emptyList(),
        // Gesetzt von ProfilPlausibel: die Je-Aktie-Werte der Quelle passen nicht zu den Gesamtgroessen und sind geleert
        val jeAktieGesperrt: Boolean = false,
        // Gesetzt von ProfilPlausibel: KGV und Gewinn je Aktie sind aus Boersenwert, Nettogewinn und Aktienzahl gerechnet
        val kgvAbgeglichen: Boolean = false,
        // [0.83] Schaetzungsrevisionen (earningsTrend: epsTrend, epsRevisions) fuer laufendes und naechstes Jahr; leer ohne Angabe
        val revisionen: List<app.tryfolio.engine.Revisionen.Eingabe> = emptyList(),
    )

    // Weitere Kennzahlen aus defaultKeyStatistics, financialData, summaryDetail, majorHoldersBreakdown, earningsTrend
    // und calendarEvents (5.92). Anteile in Prozent, Betraege in der Berichtswaehrung, 0 = keine Angabe.
    @Serializable
    data class MehrKennzahlen(
        val peg: Double = 0.0,
        val gesamtkapitalRendite: Double = 0.0,
        val ebitdaMarge: Double = 0.0,
        val liquiditaet1: Double = 0.0,
        val liquiditaet2: Double = 0.0,
        val dividendeFuenfJahre: Double = 0.0,
        val leerQuote: Double = 0.0,
        val leerTage: Double = 0.0,
        val leerAktien: Double = 0.0,
        val leerAktienVormonat: Double = 0.0,
        val insider: Double = 0.0,
        val institutionen: Double = 0.0,
        val aktien: Double = 0.0,
        // Mehrere Gattungen erkennbar, aber keine verlaessliche Gesamtzahl: die Zahl der Aktien zaehlt nur eine Gattung
        val aktienNurGattung: Boolean = false,
        val buchwertJeAktie: Double = 0.0,
        val quartalEnde: Long = 0L,
        val jahrEnde: Long = 0L,
        val gewinnErwartet: Double = 0.0,
        val kurszielMedian: Double = 0.0,
        val gewinnWachstumJahr: Double = 0.0,
        val gewinnWachstumFolgejahr: Double = 0.0,
        val umsatzWachstumFolgejahr: Double = 0.0,
        val umsatzErwartet: Double = 0.0,
        val jahresVeraenderung: Double = 0.0,
    )

    // Einschaetzungen der Analysten (5.92): Verteilung der letzten Monate (recommendationTrend, aktueller Monat zuerst)
    // und einzelne Hoch- und Abstufungen mit Kursziel (upgradeDowngradeHistory, neueste zuerst; Yahoo fuehrt sie nur
    // fuer US-Aktien).
    data class Analystenverlauf(
        val verteilung: List<app.tryfolio.engine.Analystenbilanz.Verteilung>,
        val urteile: List<app.tryfolio.engine.Analystenbilanz.Urteil>,
    )

    // Braucht den crumb; null ohne Antwort.
    suspend fun analysten(symbol: String): Analystenverlauf? {
        val c = ensureCrumb() ?: return null
        val body = get("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=recommendationTrend,upgradeDowngradeHistory&crumb=${enc(c)}")
            ?: run { crumbVerwerfen(c); return null }
        return runCatching {
            val r = (json.parseToJsonElement(body).jsonObject["quoteSummary"]?.jsonObject?.get("result") as? JsonArray)?.firstOrNull() as? JsonObject
                ?: return null
            fun zahl(o: JsonObject, k: String): Double = when (val v = o[k]) {
                null -> 0.0
                is JsonObject -> v["raw"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
                else -> (v as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
            }
            fun text(o: JsonObject, k: String): String = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it != "null" }.orEmpty()
            val verteilung = ((r["recommendationTrend"] as? JsonObject)?.get("trend") as? JsonArray).orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                app.tryfolio.engine.Analystenbilanz.Verteilung(
                    text(o, "period"), zahl(o, "strongBuy").toInt(), zahl(o, "buy").toInt(), zahl(o, "hold").toInt(),
                    zahl(o, "sell").toInt(), zahl(o, "strongSell").toInt(),
                )
            }
            val urteile = ((r["upgradeDowngradeHistory"] as? JsonObject)?.get("history") as? JsonArray).orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val t = zahl(o, "epochGradeDate").toLong() * 1000L
                val haus = text(o, "firm").trim()
                if (t <= 0 || haus.isBlank()) return@mapNotNull null
                app.tryfolio.engine.Analystenbilanz.Urteil(
                    haus, t, text(o, "toGrade"), text(o, "fromGrade"), text(o, "action"), zahl(o, "currentPriceTarget"), zahl(o, "priorPriceTarget"),
                )
            }
            Analystenverlauf(verteilung, urteile)
        }.getOrNull()
    }

    // Groesste institutionelle Halter und Fonds sowie Anteile von Insidern und Institutionen (quoteSummary); braucht den crumb.
    suspend fun halter(symbol: String): Halter.Daten? {
        val c = ensureCrumb() ?: return null
        val body = get("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=institutionOwnership,fundOwnership,majorHoldersBreakdown&crumb=${enc(c)}")
            ?: run { crumbVerwerfen(c); return null }
        return Halter.parse(body)
    }

    // Braucht denselben crumb wie die Sammelabfrage, ohne ihn bleibt das Profil leer.
    // Rueckfall fuer Analysten und Gewinnverlauf (08.12.2026): nur die Module financialData, recommendationTrend und earningsHistory in einer
    // schlanken Abfrage. Sie greift, wo das volle Profil keine Analysten oder keinen Gewinnverlauf liefert. Das Ergebnis ist ein Profil mit nur diesen Feldern; null ohne Antwort oder ohne brauchbare Angabe.
    suspend fun profilSchlank(anfrage: String): Profile? {
        if (!Quellenwahl.erlaubt(Q.YAHOO)) return null
        val symbol = Kursarchiv.ersatzSymbol(anfrage) ?: anfrage
        val c = ensureCrumb() ?: return null
        val body = get("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=financialData,recommendationTrend,earningsHistory&crumb=${enc(c)}") ?: return null
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val r = root["quoteSummary"]?.jsonObject?.get("result")?.let { it as? JsonArray }?.firstOrNull()?.jsonObject ?: return null
        val fin = r["financialData"] as? JsonObject
        fun raw(o: JsonObject?, key: String): Double = when (val v = o?.get(key)) {
            null -> 0.0
            is JsonObject -> v["raw"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
            else -> v.jsonPrimitive.content.toDoubleOrNull() ?: 0.0
        }
        fun str(o: JsonObject?, key: String): String = (o?.get(key) as? JsonElement)?.let { e ->
            if (e is JsonObject) e["fmt"]?.jsonPrimitive?.content else e.jsonPrimitive.content
        }.orEmpty().takeIf { it != "null" }.orEmpty()
        val verteilung = (r["recommendationTrend"] as? JsonObject)?.get("trend") as? JsonArray
        val anzahl = verteilung.orEmpty().firstNotNullOfOrNull { e ->
            val o = e as? JsonObject ?: return@firstNotNullOfOrNull null
            if (o["period"]?.jsonPrimitive?.content != "0m") return@firstNotNullOfOrNull null
            listOf("strongBuy", "buy", "hold", "sell", "strongSell").sumOf { k -> raw(o, k).toInt() }.takeIf { it > 0 }
        } ?: raw(fin, "numberOfAnalystOpinions").toInt()
        val quartal = Quartalsblick.lesenText(body)
        val eps = quartal?.verlauf.orEmpty().mapNotNull { q -> EpsPeriod(q.ende, q.ist ?: return@mapNotNull null, q.erwartet ?: return@mapNotNull null) }
        val p = Profile(
            financialCurrency = str(fin, "financialCurrency"),
            targetPrice = raw(fin, "targetMeanPrice"), targetLow = raw(fin, "targetLowPrice"), targetHigh = raw(fin, "targetHighPrice"),
            recommendation = str(fin, "recommendationKey"), recommendationMean = raw(fin, "recommendationMean"),
            analystCount = anzahl, analystenStand = System.currentTimeMillis(), quartal = quartal, epsHistory = eps,
        )
        return p.takeIf { it.targetPrice > 0 || it.analystCount > 0 || it.recommendation.isNotBlank() || eps.isNotEmpty() }
    }

    suspend fun profile(anfrage: String): Profile? {
        // [0.78] Werte weiterer Kursquellen: Firmendaten zum letzten bekannten Stand unter dem Ersatzkuerzel
        val symbol = Kursarchiv.ersatzSymbol(anfrage) ?: anfrage
        val c = ensureCrumb() ?: return null
        val modules = "assetProfile,financialData,defaultKeyStatistics,summaryDetail,calendarEvents,earnings,earningsHistory," +
            "incomeStatementHistory,incomeStatementHistoryQuarterly,balanceSheetHistory,cashflowStatementHistory,price," +
            "majorHoldersBreakdown,earningsTrend,recommendationTrend"
        val body = get("$Q1/v10/finance/quoteSummary/${enc(symbol)}?modules=$modules&crumb=${enc(c)}")
            ?: run { crumbVerwerfen(c); return null }
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val r = root["quoteSummary"]?.jsonObject?.get("result")?.let { it as? JsonArray }?.firstOrNull()?.jsonObject ?: return null

        fun obj(name: String): JsonObject? = r[name] as? JsonObject
        fun raw(o: JsonObject?, key: String): Double = when (val v = o?.get(key)) {
            null -> 0.0
            is JsonObject -> v["raw"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
            else -> v.jsonPrimitive.content.toDoubleOrNull() ?: 0.0
        }
        fun str(o: JsonObject?, key: String): String = (o?.get(key) as? JsonElement)?.let { e ->
            if (e is JsonObject) e["fmt"]?.jsonPrimitive?.content else e.jsonPrimitive.content
        }.orEmpty().takeIf { it != "null" }.orEmpty()

        val ap = obj("assetProfile")
        val fin = obj("financialData")
        val key = obj("defaultKeyStatistics")
        val sum = obj("summaryDetail")
        val cal = obj("calendarEvents")
        val earn = obj("earnings")
        val price = obj("price")

        fun periods(arr: JsonElement?): List<FinPeriod> = (arr as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val label = o["date"]?.jsonPrimitive?.content ?: return@mapNotNull null
            FinPeriod(label, 0L, raw(o, "revenue"), raw(o, "earnings"))
        }
        val chart = earn?.get("financialsChart") as? JsonObject
        var yearly = periods(chart?.get("yearly"))
        var quarterly = periods(chart?.get("quarterly"))

        // Ausfuehrlichere Gewinn- und Verlustrechnung, wenn vorhanden
        fun statements(module: String): List<FinPeriod> =
            ((obj(module)?.get("incomeStatementHistory")) as? JsonArray).orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val end = raw(o, "endDate").toLong() * 1000L
                if (end <= 0) return@mapNotNull null
                FinPeriod(str(o, "endDate"), end, raw(o, "totalRevenue"), raw(o, "netIncome"), raw(o, "grossProfit"), raw(o, "operatingIncome"))
            }
        val isY = statements("incomeStatementHistory")
        val isQ = statements("incomeStatementHistoryQuarterly")
        if (yearly.isEmpty() && isY.isNotEmpty()) yearly = isY.sortedBy { it.endDate }.map { it.copy(label = it.label.take(4)) }
        else if (isY.isNotEmpty()) yearly = yearly.map { y -> isY.firstOrNull { it.label.startsWith(y.label) }?.let { y.copy(endDate = it.endDate, grossProfit = it.grossProfit, operatingIncome = it.operatingIncome) } ?: y }
        if (quarterly.isEmpty() && isQ.isNotEmpty()) quarterly = isQ.sortedBy { it.endDate }

        // Dieselbe Reihe wie im Quartalsblick: nur Quartale mit gemeldetem und erwartetem Wert, fehlende sind nie 0
        val quartal = Quartalsblick.lesen(r)
        val eps = quartal?.verlauf.orEmpty().mapNotNull { q ->
            EpsPeriod(q.ende, q.ist ?: return@mapNotNull null, q.erwartet ?: return@mapNotNull null)
        }
        val bs = ((obj("balanceSheetHistory")?.get("balanceSheetStatements")) as? JsonArray)?.firstOrNull() as? JsonObject
        val cf = ((obj("cashflowStatementHistory")?.get("cashflowStatements")) as? JsonArray)?.firstOrNull() as? JsonObject
        val earningsDates = (cal?.get("earnings") as? JsonObject)?.get("earningsDate") as? JsonArray
        val earningsDate = (earningsDates?.firstOrNull() as? JsonObject)?.let { raw(it, "raw").takeIf { v -> v > 0 } ?: it["raw"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0 } ?: 0.0
        val earningsAvg = ((cal?.get("earnings") as? JsonObject)?.get("earningsAverage"))?.let { e -> if (e is JsonObject) raw(e, "raw") else e.jsonPrimitive.content.toDoubleOrNull() ?: 0.0 } ?: 0.0

        // Gewinn der letzten zwoelf Monate gegen die Erwartung unglaubwuerdig (Datenfehler der Quelle): KGV, Kurs-Buchwert und Gewinn je Aktie bleiben leer
        // Fehlt forwardEps, gilt die Analystenschaetzung des laufenden oder naechsten Jahres als Erwartung
        fun trendEps(periode: String): Double? = ((obj("earningsTrend")?.get("trend")) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it["period"]?.jsonPrimitive?.content == periode }?.let { raw(it["earningsEstimate"] as? JsonObject, "avg") }?.takeIf { it > 0.0 }
        val epsErw = app.tryfolio.engine.Runde14z.erwartetEps(raw(key, "forwardEps"), trendEps("0y"), trendEps("+1y"))
        val trailingBad = app.tryfolio.engine.Runde14z.gewinnUnbrauchbar(raw(key, "trailingEps"), epsErw, raw(sum, "trailingPE"))
        return Profile(
            financialCurrency = str(fin, "financialCurrency").ifBlank { str(earn, "financialCurrency") },
            description = str(ap, "longBusinessSummary"),
            sector = str(ap, "sector"),
            industry = str(ap, "industry"),
            country = str(ap, "country"),
            website = str(ap, "website"),
            irWebsite = str(ap, "irWebsite"),
            employees = raw(ap, "fullTimeEmployees").toInt(),
            targetPrice = raw(fin, "targetMeanPrice"),
            targetLow = raw(fin, "targetLowPrice"),
            targetHigh = raw(fin, "targetHighPrice"),
            recommendation = str(fin, "recommendationKey"),
            recommendationMean = raw(fin, "recommendationMean"),
            // Die Zahl der Analysten ist die Summe der Verteilung des aktuellen Monats (alle fuenf Stufen, auch Verkaufen und
            // Stark verkaufen), dieselbe Zahl wie im Blatt; ohne Verteilung die Zahl der Einschaetzungen der Quelle
            analystCount = ((obj("recommendationTrend")?.get("trend") as? JsonArray).orEmpty().firstNotNullOfOrNull { e ->
                val o = e as? JsonObject ?: return@firstNotNullOfOrNull null
                if (o["period"]?.jsonPrimitive?.content != "0m") return@firstNotNullOfOrNull null
                listOf("strongBuy", "buy", "hold", "sell", "strongSell").sumOf { k -> raw(o, k).toInt() }.takeIf { it > 0 }
            }) ?: raw(fin, "numberOfAnalystOpinions").toInt(),
            analystenStand = System.currentTimeMillis(),
            eps = if (trailingBad) 0.0 else raw(key, "trailingEps"),
            // [0.90] Toyota u. a.: forwardPE steht nur in summaryDetail
            forwardPe = raw(key, "forwardPE").takeIf { it != 0.0 } ?: raw(sum, "forwardPE"),
            epsErwartet = epsErw ?: 0.0,
            // Kurs-Buchwert mit KGV und Eigenkapitalrendite abgleichen (Hinterlegungsscheine: Kurs in Dollar, Buchwert in Rupien)
            priceToBook = if (trailingBad) 0.0 else app.tryfolio.engine.Runde10c.kbvStimmig(raw(key, "priceToBook"), raw(sum, "trailingPE"), raw(fin, "returnOnEquity") * 100.0, str(ap, "country")),
            beta = raw(key, "beta"),
            dividendYield = if (trailingBad && raw(sum, "dividendRate") > (epsErw ?: 0.0)) 0.0 else raw(sum, "dividendYield") * 100.0,
            dividendRate = if (trailingBad && raw(sum, "dividendRate") > (epsErw ?: 0.0)) 0.0 else raw(sum, "dividendRate"),
            payoutRatio = raw(sum, "payoutRatio") * 100.0,
            enterpriseValue = raw(key, "enterpriseValue"),
            revenue = raw(fin, "totalRevenue"),
            ebitda = raw(fin, "ebitda"),
            netIncome = yearly.lastOrNull()?.earnings ?: 0.0,
            // Veraenderung zum Vorjahresquartal nur, wenn das jüngste Quartal laut Anbieter (mostRecentQuarter) nicht älter als
            // QuartalFrische.MAX_TAGE ist. Die Quartalsgrafik (financialsChart) kann viel älter sein, ohne dass die Veränderung es ist (ASR: Grafik bis 4Q2017, Quartal 30.06.2026).
            revenueGrowth = if (app.tryfolio.engine.QuartalFrische.veraltetMs((raw(key, "mostRecentQuarter") * 1000.0).toLong(), System.currentTimeMillis())) 0.0 else raw(fin, "revenueGrowth") * 100.0,
            earningsGrowth = if (app.tryfolio.engine.QuartalFrische.veraltetMs((raw(key, "mostRecentQuarter") * 1000.0).toLong(), System.currentTimeMillis())) 0.0 else raw(fin, "earningsGrowth") * 100.0,
            grossMargin = raw(fin, "grossMargins") * 100.0,
            operatingMargin = raw(fin, "operatingMargins") * 100.0,
            profitMargin = raw(fin, "profitMargins") * 100.0,
            totalCash = raw(fin, "totalCash"),
            totalDebt = raw(fin, "totalDebt"),
            // Ein freier Cashflow ueber dem operativen ist ein Fehler der Quelle (Investitionen sind nie negativ): ohne Wert (Runde 8b, 974)
            freeCashflow = app.tryfolio.engine.Runde8bLogik.freierCashflow(raw(fin, "operatingCashflow"), raw(fin, "freeCashflow")),
            operatingCashflow = raw(fin, "operatingCashflow"),
            // [3011] ROE aus den Abschluessen (Jahresgewinn durch Eigenkapital), Rueckfall die Rendite der Quelle
            returnOnEquity = app.tryfolio.engine.RoeEinheitlich.prozent(yearly.lastOrNull()?.earnings ?: 0.0, raw(bs, "totalStockholderEquity"), raw(fin, "returnOnEquity") * 100.0),
            totalAssets = raw(bs, "totalAssets"),
            totalLiabilities = raw(bs, "totalLiab"),
            equity = raw(bs, "totalStockholderEquity"),
            earningsDate = earningsDate.toLong() * 1000L,
            earningsEstimate = earningsAvg,
            exDividendDate = raw(cal, "exDividendDate").toLong() * 1000L,
            dividendDate = raw(cal, "dividendDate").toLong() * 1000L,
            yearly = yearly,
            quarterly = quarterly,
            epsHistory = eps,
            shortName = str(price, "shortName"),
            longName = str(price, "longName"),
            trailingPe = if (trailingBad) 0.0 else raw(sum, "trailingPE"),
            priceToSales = raw(sum, "priceToSalesTrailing12Months"),
            evToEbitda = raw(key, "enterpriseToEbitda"),
            // Yahoo nennt das Verhaeltnis in Prozent
            debtToEquity = raw(fin, "debtToEquity") / 100.0,
            currentPrice = raw(fin, "currentPrice"),
            marketCap = raw(price, "marketCap").takeIf { it > 0 } ?: raw(sum, "marketCap"),
            mehr = run {
                val halter = obj("majorHoldersBreakdown")
                // Wachstumserwartung je Zeitraum: 0y laufendes, +1y folgendes Geschaeftsjahr
                val trend = ((obj("earningsTrend")?.get("trend")) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                fun erwartung(periode: String, teil: String): Double =
                    trend.firstOrNull { it["period"]?.jsonPrimitive?.content == periode }?.let { raw(it[teil] as? JsonObject, "growth") } ?: 0.0
                val earnCal = cal?.get("earnings") as? JsonObject
                val aktienWahl = app.tryfolio.engine.Aktienzahl.waehle(
                    raw(key, "sharesOutstanding"), raw(key, "impliedSharesOutstanding").takeIf { it > 0 },
                    raw(price, "marketCap").takeIf { it > 0 } ?: raw(sum, "marketCap"), raw(price, "regularMarketPrice").takeIf { it > 0 },
                    app.tryfolio.engine.Aktienzahl.hinterlegung(str(price, "longName") + " " + str(price, "shortName"), str(ap, "country"), str(price, "currency").ifBlank { null }),
                )
                MehrKennzahlen(
                    peg = if (trailingBad) 0.0 else raw(key, "pegRatio"),
                    gesamtkapitalRendite = raw(fin, "returnOnAssets") * 100.0,
                    ebitdaMarge = raw(fin, "ebitdaMargins") * 100.0,
                    liquiditaet1 = raw(fin, "currentRatio"),
                    liquiditaet2 = raw(fin, "quickRatio"),
                    // Yahoo nennt diesen Wert schon in Prozent
                    dividendeFuenfJahre = raw(sum, "fiveYearAvgDividendYield"),
                    leerQuote = raw(key, "shortPercentOfFloat") * 100.0,
                    leerTage = raw(key, "shortRatio"),
                    leerAktien = raw(key, "sharesShort"),
                    leerAktienVormonat = raw(key, "sharesShortPriorMonth"),
                    insider = (raw(halter, "insidersPercentHeld").takeIf { it > 0 } ?: raw(key, "heldPercentInsiders")) * 100.0,
                    institutionen = (raw(halter, "institutionsPercentHeld").takeIf { it > 0 } ?: raw(key, "heldPercentInstitutions")) * 100.0,
                    // Mehrere Gattungen (Novo Nordisk): sharesOutstanding zaehlt nur eine, impliedSharesOutstanding alle (Aktienzahl.waehle)
                    aktien = aktienWahl.aktien,
                    aktienNurGattung = aktienWahl.nurGattung,
                    buchwertJeAktie = if (trailingBad) 0.0 else raw(key, "bookValue"),
                    // Ende des juengsten Quartals und des letzten Geschaeftsjahrs laut Anbieter, in ms (0 = keine Angabe)
                    quartalEnde = (raw(key, "mostRecentQuarter") * 1000.0).toLong(), jahrEnde = (raw(key, "lastFiscalYearEnd") * 1000.0).toLong(),
                    gewinnErwartet = raw(key, "forwardEps"),
                    kurszielMedian = raw(fin, "targetMedianPrice"),
                    gewinnWachstumJahr = erwartung("0y", "earningsEstimate") * 100.0,
                    gewinnWachstumFolgejahr = erwartung("+1y", "earningsEstimate") * 100.0,
                    umsatzWachstumFolgejahr = erwartung("+1y", "revenueEstimate") * 100.0,
                    umsatzErwartet = raw(earnCal, "revenueAverage"),
                    jahresVeraenderung = raw(key, "52WeekChange") * 100.0,
                )
            },
            quartal = quartal,
            revisionen = app.tryfolio.engine.Revisionen.lesen(obj("earningsTrend")?.get("trend") as? JsonArray),
        )
    }

    // Jahresabschluesse der letzten vier Jahre (Rohtext von ws/fundamentals-timeseries) fuer Piotroski und Altman,
    // ohne crumb. felder: Namen wie annualNetIncome; null ohne Antwort.
    suspend fun jahresabschluesse(symbol: String, felder: List<String>): String? {
        val bis = System.currentTimeMillis() / 1000L
        return get("$Q1/ws/fundamentals-timeseries/v1/finance/timeseries/${enc(symbol)}?type=${felder.joinToString(",")}&period1=1500000000&period2=$bis")
    }

    // Aehnliche Werte laut Yahoo (wer sich den einen ansieht, sieht sich auch diese an), ohne crumb.
    suspend fun aehnliche(symbol: String): List<String> {
        val body = get("$Q1/v6/finance/recommendationsbysymbol/${enc(symbol)}") ?: return emptyList()
        return runCatching {
            val r = (json.parseToJsonElement(body).jsonObject["finance"]?.jsonObject?.get("result") as? JsonArray)?.firstOrNull() as? JsonObject
            (r?.get("recommendedSymbols") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("symbol")?.jsonPrimitive?.content?.takeIf { s -> s.isNotBlank() } }
        }.getOrDefault(emptyList())
    }

    // Sektor- oder Branchenseite von Yahoo (Firmen mit Gewicht, Unterbranchen, groesste Fonds)
    suspend fun brancheRoh(schluessel: String, istBranche: Boolean): String? {
        val c = ensureCrumb() ?: return null
        val art = if (istBranche) "industries" else "sectors"
        val body = get("$Q1/v1/finance/$art/${enc(schluessel)}?formatted=true&withReturns=true&lang=en-US&region=US&crumb=${enc(c)}")
        if (body == null) crumbVerwerfen(c)
        return body
    }

    // ------------------------------------------------------------ Nachrichten

    @Serializable
    data class NewsItem(
        val title: String, val link: String, val published: Long, val summary: String = "", val source: String = "",
        // Die Zusammenfassung endet mitten im Text; das Blatt zeigt dort die Blende.
        val summaryGekuerzt: Boolean = false,
    ) {
        val id: String get() = link.ifBlank { title }
    }

    private val itemRegex = Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL)
    private val titleRegex = Regex("<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</title>", RegexOption.DOT_MATCHES_ALL)
    private val linkRegex = Regex("<link>(.*?)</link>", RegexOption.DOT_MATCHES_ALL)
    private val dateRegex = Regex("<pubDate>(.*?)</pubDate>", RegexOption.DOT_MATCHES_ALL)
    private val descRegex = Regex("<description>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</description>", RegexOption.DOT_MATCHES_ALL)

    // Die Kodierung liest Rss.text aus der XML-Kopfzeile. Nur erfolgreiche Antworten, hoechstens 2 MB.
    // Es geht nichts mit, was die Person kennzeichnet.
    suspend fun feedBytes(url: String, kopf: Map<String, String> = emptyMap()): ByteArray? =
        bytes(url, "application/rss+xml, application/atom+xml, application/xml, text/xml;q=0.9, */*;q=0.8", 2_000_000, kopf)

    // HTTP-Status (0 ohne Verbindung) und Text, auch bei Fehlern. kopf: Kopfzeilen mit Namen in Kleinbuchstaben.
    data class Antwort(val code: Int, val text: String?, val kopf: Map<String, String> = emptyMap()) {
        val ok: Boolean get() = code in 200..299 && text != null
    }

    // GET, mit formular als POST (application/x-www-form-urlencoded), kopf fuer zusaetzliche Kopfzeilen.
    // Fuer POST-Koerper auch mit anderer methode oder einem JSON-Koerper json.
    suspend fun anfrage(
        url: String, kopf: Map<String, String> = emptyMap(), formular: List<Pair<String, String>>? = null, max: Int = 4_000_000,
        methode: String? = null, json: String? = null, lesezeitS: Int = 0,
    ): Antwort {
        // [0.81] Nur reine Abrufe (GET) laufen durch die Schleuse; Sprachmodelle und Formulare (POST) brauchen ihre Plaetze
        if (formular != null || json != null || (methode != null && methode != "GET")) return anfrageOhneSchleuse(url, kopf, formular, max, methode, json, lesezeitS)
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?')
        return schleuse.durch(host) { anfrageOhneSchleuse(url, kopf, formular, max, methode, json, lesezeitS) }
    }

    private suspend fun anfrageOhneSchleuse(
        url: String, kopf: Map<String, String>, formular: List<Pair<String, String>>?, max: Int, methode: String?, json: String?, lesezeitS: Int,
    ): Antwort =
        suspendCancellableCoroutine { continuation ->
            val request = runCatching {
                val b = Request.Builder().url(url).header("Accept", "application/json")
                kopf.forEach { (k, v) -> b.header(k, v) }
                val koerper = when {
                    formular != null -> okhttp3.FormBody.Builder().apply { formular.forEach { (k, v) -> add(k, v) } }.build()
                    json != null -> json.toRequestBody("application/json; charset=utf-8".toMediaType())
                    else -> null
                }
                val m = methode ?: if (koerper != null) "POST" else "GET"
                b.method(m, koerper ?: if (m == "POST" || m == "PUT" || m == "PATCH") ByteArray(0).toRequestBody(null) else null)
                b.build()
            }.getOrNull()
            if (request == null) {
                continuation.resume(Antwort(0, null))
                return@suspendCancellableCoroutine
            }
            // lesezeitS: laengere Wartezeit fuer Antworten, die der Server erst erzeugt (Sprachmodelle)
            val call = (if (lesezeitS > 0) client.newBuilder().readTimeout(lesezeitS.toLong(), TimeUnit.SECONDS).build() else client).newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resume(Antwort(0, null))
                }
                override fun onResponse(call: Call, response: Response) {
                    val a = response.use { r ->
                        val kopf = r.header("Retry-After")?.let { mapOf("retry-after" to it) } ?: emptyMap()
                        try { Antwort(r.code, r.body?.byteStream()?.use { s -> lesenBis(s, max) }?.toString(Charsets.UTF_8), kopf) } catch (_: IOException) { Antwort(r.code, null, kopf) }
                    }
                    if (continuation.isActive) continuation.resume(a)
                }
            })
        }

    // GET, bei dem lesen den Antwortkoerper als Strom bekommt (grosse Dateien, ohne alles im Speicher zu halten); null bei
    // Netzfehler oder Status ausserhalb 200 bis 299. Ein Abbruch der Coroutine bricht den Abruf ab.
    suspend fun <T> strom(url: String, kopf: Map<String, String> = emptyMap(), lesen: (java.io.InputStream) -> T): T? = withContext(Dispatchers.IO) {
        val request = runCatching {
            Request.Builder().url(url).header("Accept", "*/*").apply { kopf.forEach { (k, v) -> header(k, v) } }.build()
        }.getOrNull() ?: return@withContext null
        val call = client.newCall(request)
        val abbruch = coroutineContext[Job]?.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { r -> if (!r.isSuccessful) null else r.body?.byteStream()?.use { lesen(it) } }
        } catch (_: IOException) {
            null
        } finally {
            abbruch?.dispose()
        }
    }

    // Nur erfolgreiche Antworten, hoechstens max Bytes. kopf fuer zusaetzliche Kopfzeilen, etwa die Kennung der App.
    suspend fun datei(url: String, max: Int = 8_000_000, kopf: Map<String, String> = emptyMap()): ByteArray? = bytes(url, "*/*", max, kopf)

    private suspend fun bytes(url: String, accept: String, max: Int, kopf: Map<String, String> = emptyMap()): ByteArray? = suspendCancellableCoroutine { continuation ->
        val request = runCatching {
            Request.Builder().url(url).header("Accept", accept).apply { kopf.forEach { (k, v) -> header(k, v) } }.build()
        }.getOrNull()
        if (request == null) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resume(null)
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.use { r ->
                    try {
                        if (!r.isSuccessful) null
                        else r.body?.byteStream()?.use { s -> lesenBis(s, max) }
                    } catch (_: IOException) { null }
                }
                if (continuation.isActive) continuation.resume(body)
            }
        })
    }

    // Antwort als Bytes, hoechstens max (der Rest wird nicht gelesen); der Aufrufer waehlt den Zeichensatz.
    suspend fun bytes(url: String, kopf: Map<String, String> = emptyMap(), max: Int = 4_000_000): ByteArray? = strom(url, kopf) { lesenBis(it, max) }

    // readNBytes gibt es erst ab Android 13.
    private fun lesenBis(s: java.io.InputStream, max: Int): ByteArray = Antwortgrenze.lesenBis(s, max)

    // Schlagzeilen aus dem oeffentlichen RSS-Feed in der gewuenschten Sprache, braucht keinen crumb.
    suspend fun news(symbol: String, lang: String = "de", limit: Int = 10): List<NewsItem> {
        val region = if (lang == "de") "region=DE&lang=de-DE" else "region=US&lang=en-US"
        val xml = get("https://feeds.finance.yahoo.com/rss/2.0/headline?s=${enc(symbol)}&$region") ?: return emptyList()
        val fmt = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", java.util.Locale.ENGLISH)
        return itemRegex.findAllSparsam(xml).mapNotNull { m ->
            val block = m.groupValues[1]
            val title = titleRegex.find(block)?.groupValues?.get(1)?.trim()?.let(::unescape)?.let(Rss::titelBereinigen) ?: return@mapNotNull null
            if (title.isBlank() || istSammelmeldung(title)) return@mapNotNull null
            val link = linkRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty().substringBefore("?.tsrc")
            val ts = dateRegex.find(block)?.groupValues?.get(1)?.trim()
                ?.let { d -> runCatching { fmt.parse(d)?.time }.getOrNull()?.takeIf { it > 0 } ?: Rss.zeit(d).takeIf { it > 0 } } ?: 0L
            val desc = descRegex.find(block)?.groupValues?.get(1)?.trim()?.let(::unescape)?.replace(Regex("<[^>]+>"), "")?.trim().orEmpty()
            val source = runCatching { java.net.URI(link).host.removePrefix("www.") }.getOrDefault("")
            NewsItem(title, link, ts ?: 0L, desc, source)
        }.take(limit).toList()
    }

    private fun unescape(s: String): String = s
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ")

    // ------------------------------------------------------------ Suche

    // Yahoo-Treffer, dazu die Treffer der weiteren Kursquellen (Werte von Boersen ohne Yahoo-Abdeckung)
    suspend fun search(query: String): List<SearchHit> {
        if (query.isBlank()) return emptyList()
        // Boersen-Quellen und Yahoo fragen gleichzeitig (vorher nacheinander, die Wartezeiten addierten sich). Die Zusatzsuchen ergaenzen
        // nur: hoechstens vier Sekunden insgesamt, nach Yahoos Treffern nur noch kurz (SucheFrist), ein Versuch je Zusatzquelle.
        val (extern, yahoo0) = kotlinx.coroutines.coroutineScope {
            val start = System.currentTimeMillis()
            val e = async { weitere.flatMap { q -> runCatching { q.suche(query) }.getOrDefault(emptyList()) } }
            val y = async { yahooSuche(query) }
            val yahooTreffer = y.await()
            SucheFrist.abwarten(e, !yahooTreffer.isNullOrEmpty(), System.currentTimeMillis() - start) to yahooTreffer
        }
        // Antwortet Yahoo nicht (nicht erreichbar, Schalter aus, kein Netz), suchen die US-Treffer von Finnhub; sonst gaebe es
        // doppelte und fremde Treffer
        // rang:suche:yahoo
        val yahoo = yahoo0
            // rang:suche:finnhub
            ?: (if (Quellenwahl.erlaubt(Q.FINNHUB)) runCatching { finnhub.suche(query) }.getOrDefault(emptyList()) else emptyList())
        // [0.90] Ein genauer Kuerzeltreffer steht vorn, auch wenn Boersenquellen davor antworten
        if (yahoo.isNotEmpty()) return app.tryfolio.engine.Wertsuche.genauZuerst(query, extern.take(5) + yahoo) { it.symbol }
        // [0.81] Liefert Yahoo nichts: US-Firmen aus der Kuerzelliste der SEC, Krypto aus der Suche von CoinGecko
        // rang:suche:sec
        // rang:suche:coingecko
        val rueck = try { secRueckfall.suche(query) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        rueck.forEach { Symbols.merkeArt(it.symbol, Symbols.artAusYahoo(it.type)) }
        return app.tryfolio.engine.Wertsuche.genauZuerst(query, extern.take(5) + rueck) { it.symbol }
    }

    // [0.81] Rueckfaelle hinter Yahoo mit Quellen, die den Abruf erlauben (SEC, CoinGecko, Wikimedia): Kennzahlen, Suche, Nachrichten, Trends
    val secRueckfall: SecRueckfallAbruf by lazy { SecRueckfallAbruf(this) }
    // [0.88 Welle 3] ESEF-Abschluesse aus filings.xbrl.org
    val esef: EsefAbruf by lazy { EsefAbruf(this) }

    // [0.81] Vollstaendige Bestandsliste eines US-ETFs aus der N-PORT-Meldung der SEC (Yahoo nennt nur die zehn groessten Positionen)
    val nport: NportAbruf by lazy { NportAbruf(this) }
    val etfAnbieter: EtfAnbieterAbruf by lazy { EtfAnbieterAbruf(this) }

    // null, wenn Yahoo nicht geantwortet hat; leer, wenn es keine Treffer gibt
    private suspend fun yahooSuche(query: String): List<SearchHit>? {
        if (query.isBlank()) return emptyList()
        if (!Quellenwahl.erlaubt(Q.YAHOO)) return null
        val body = get("$Q2/v1/finance/search?q=${enc(query)}&quotesCount=15&newsCount=0&listsCount=0&enableFuzzyQuery=false")
            ?: return null
        return suchtreffer(body)
    }

    // ISIN oder WKN bei OpenFIGI (frei, ohne Anmeldung, 25 Abfragen je Minute); null bei Netzfehler oder Sperre.
    suspend fun figi(koerper: String): String? {
        val a = anfrage("https://api.openfigi.com/v3/mapping", json = koerper, max = 2_000_000)
        return if (a.ok) a.text else null
    }

    data class SearchHit(val symbol: String, val name: String, val type: String, val exchange: String, val sector: String = "", val industry: String = "")

    // Alle Notierungen einer Aktie ueber den Yahoo-Lookup ohne crumb, etwa fuer die deutsche Zweitnotiz.
    // Liefert Symbol, Boersenkuerzel wie FRA oder STU und letzten Kurs. lookupAntwort liefert null, wenn es
    // keine lesbare Antwort gibt (Netzfehler), und eine leere Liste bei einer Antwort ohne Treffer.
    suspend fun lookup(query: String): List<Zweitnotiz.Kandidat> = lookupAntwort(query).orEmpty()

    suspend fun lookupAntwort(query: String): List<Zweitnotiz.Kandidat>? {
        if (query.isBlank()) return emptyList()
        val body = get("$Q1/v1/finance/lookup?query=${enc(query)}&type=equity&count=50&start=0") ?: return null
        val env = runCatching { json.decodeFromString<LookupEnvelope>(body) }.getOrNull() ?: return null
        return env.finance?.result.orEmpty().flatMap { it.documents.orEmpty() }.mapNotNull { d ->
            val s = d.symbol ?: return@mapNotNull null
            Zweitnotiz.Kandidat(s, d.exchange.orEmpty(), d.regularMarketPrice?.raw ?: 0.0, d.shortName.orEmpty())
        }
    }

    @Serializable
    private data class LookupEnvelope(@SerialName("finance") val finance: LookupFinance? = null)

    @Serializable
    private data class LookupFinance(@SerialName("result") val result: List<LookupResult>? = null)

    @Serializable
    private data class LookupResult(@SerialName("documents") val documents: List<LookupDoc>? = null)

    @Serializable
    private data class LookupDoc(
        @SerialName("symbol") val symbol: String? = null,
        @SerialName("exchange") val exchange: String? = null,
        @SerialName("shortName") val shortName: String? = null,
        @SerialName("regularMarketPrice") val regularMarketPrice: RawValue? = null,
    )

    @Serializable
    private data class RawValue(@SerialName("raw") val raw: Double? = null)

    // ------------------------------------------------------------ Optionsumsatz (Long/Short)

    // day ist der Zeitpunkt des letzten Handels in ms.
    // herkunft: Boerse, deren Optionsumsatz gezaehlt wurde.
    enum class Herkunft { US, EURONEXT, HKEX, EUREX, TAIFEX, JPX }

    // offen: gezaehlt wurden offene Kontrakte statt Tagesumsatz (nur wo der Umsatz zu klein war).
    data class OptionVolumes(val calls: Long, val puts: Long, val day: Long, val herkunft: Herkunft = Herkunft.US, val offen: Boolean = false) {
        val total: Long get() = calls + puts

        // Calls zaehlen als Long, Puts als Short.
        val longPct: Double get() = if (total > 0) calls * 100.0 / total else 0.0
    }

    // Summe der Calls und Puts an US-Boersen ueber die naechsten expiries Faelligkeiten, dort liegt fast der
    // ganze Umsatz; dieselben Verfaelle und dieselbe Rechnung wie das Put/Call-Verhaeltnis der Optionskette
    // (Optionsanalyse.umsatz). Braucht den crumb; fehlt er oder scheitert der erste Abruf, IOException statt null,
    // damit der Aufrufer einen Netzfehler nicht wie „keine Daten“ behandelt.
    suspend fun optionVolumes(symbol: String, expiries: Int = app.tryfolio.engine.Optionsanalyse.UMSATZ_VERFAELLE): OptionVolumes? {
        val c = ensureCrumb() ?: throw IOException("kein crumb")
        val first = get("$Q1/v7/finance/options/${enc(symbol)}?crumb=${enc(c)}")
            ?: run { crumbVerwerfen(c); throw IOException("Optionen nicht abrufbar") }
        val (_, dates, erste) = kettenLesen(first) ?: return null
        val alle = ArrayList(erste)
        for (d in dates.drop(1).take(expiries - 1)) {
            // Fehlt ein Verfall, waere die Summe unvollstaendig und verzerrte Long und Short: wie ein Netzfehler behandeln
            val body = get("$Q1/v7/finance/options/${enc(symbol)}?date=$d&crumb=${enc(c)}") ?: throw IOException("Verfall nicht abrufbar")
            alle += kettenLesen(body)?.third ?: throw IOException("Verfall nicht lesbar")
        }
        return volumenAus(alle).takeIf { it.total > 0 }
    }

    // Long/Short-Verteilung einer Optionskette.
    internal fun volumenAus(kontrakte: List<app.tryfolio.engine.Optionsanalyse.Kontrakt>): OptionVolumes =
        app.tryfolio.engine.Optionsanalyse.umsatz(kontrakte).let { OptionVolumes(it.calls, it.puts, it.tag) }

    // Antwort der Euronext-Suche nach einer ISIN (JSON); null bei Netzfehler oder Sperre.
    suspend fun euronextSuche(isin: String): String? {
        val a = anfrage(app.tryfolio.engine.EuronextOptionen.suchUrl(isin), kopf = mapOf("Accept" to "application/json, */*"), max = 500_000)
        return if (a.ok) a.text else null
    }

    // Preistabellen der Aktienoptionen einer Euronext-Klasse fuer die naechsten Faelligkeiten (HTML); null bei Netzfehler.
    suspend fun euronextTabellen(k: app.tryfolio.engine.EuronextOptionen.Klasse, jahr: Int, monat: Int): String? {
        val a = anfrage(
            app.tryfolio.engine.EuronextOptionen.tabellenUrl(k),
            kopf = mapOf("Accept" to "text/html, */*", "X-Requested-With" to "XMLHttpRequest"),
            formular = app.tryfolio.engine.EuronextOptionen.formular(jahr, monat), max = 6_000_000,
        )
        return if (a.ok) a.text else null
    }

    // Tagesbericht der HKEX zu Aktienoptionen (CSV, nur der Anfang mit der Zusammenfassung). Status 404 heisst: an dem
    // Tag gibt es keinen Bericht; Status 0 ist ein Netzfehler.
    suspend fun hkexBericht(jahr: Int, monat: Int, tag: Int): Antwort =
        anfrage(app.tryfolio.engine.HkexOptionen.url(jahr, monat, tag), kopf = mapOf("Accept" to "text/csv, */*"), max = 80_000)

    // Produktseite der Eurex zu einer ISIN (nur der Anfang). Status 404 heisst: kein Produkt; Status 0 ist ein Netzfehler.
    suspend fun eurexProdukt(isin: String): Antwort =
        anfrage(app.tryfolio.engine.EurexOptionen.produktUrl(isin), kopf = mapOf("Accept" to "text/html, */*"), max = app.tryfolio.engine.EurexOptionen.PRODUKT_MAX)

    // Seite der Eurex mit den Links der Snapshot-Berichte (HTML) und der Bericht selbst (Text, nur der Optionsteil).
    suspend fun eurexBerichteSeite(): String? {
        val a = anfrage(app.tryfolio.engine.EurexOptionen.BERICHTE_SEITE, kopf = mapOf("Accept" to "text/html, */*"), max = app.tryfolio.engine.EurexOptionen.SEITE_MAX)
        return if (a.ok) a.text else null
    }

    suspend fun eurexBericht(url: String): String? {
        val a = anfrage(url, kopf = mapOf("Accept" to "text/plain, */*"), max = app.tryfolio.engine.EurexOptionen.BERICHT_MAX)
        return if (a.ok) a.text else null
    }

    // Offene Daten der TAIFEX: Liste der Aktienoptionen und Tagesbericht der Optionen (nur der Anfang, JSON).
    suspend fun taifexListe(): String? {
        val a = anfrage(app.tryfolio.engine.TaifexOptionen.LISTE_URL, max = 200_000)
        return if (a.ok) a.text else null
    }

    suspend fun taifexBericht(): String? {
        val a = anfrage(app.tryfolio.engine.TaifexOptionen.BERICHT_URL, max = app.tryfolio.engine.TaifexOptionen.BERICHT_MAX)
        return if (a.ok) a.text else null
    }

    // Verzeichnis der Tagesdateien der JPX (JSON) und die Kurs-CSV der Aktienoptionen.
    suspend fun jpxVerzeichnis(): String? {
        val a = anfrage(app.tryfolio.engine.JpxOptionen.VERZEICHNIS_URL, max = app.tryfolio.engine.JpxOptionen.VERZEICHNIS_MAX)
        return if (a.ok) a.text else null
    }

    suspend fun jpxDatei(pfad: String): String? {
        val a = anfrage(app.tryfolio.engine.JpxOptionen.SERVER + pfad, kopf = mapOf("Accept" to "text/csv, */*"), max = app.tryfolio.engine.JpxOptionen.DATEI_MAX)
        return if (a.ok) a.text else null
    }

    // Kontrakte der naechsten faelligkeiten Termine mit Basispreis, Kursen, Umsatz, offenen Kontrakten und
    // impliziter Volatilitaet, dazu der Kurs des Basiswerts. Braucht den crumb.
    suspend fun optionskette(symbol: String, faelligkeiten: Int = app.tryfolio.engine.Optionsanalyse.UMSATZ_VERFAELLE): Pair<Double, List<app.tryfolio.engine.Optionsanalyse.Kontrakt>>? {
        val c = ensureCrumb() ?: return null
        val erste = get("$Q1/v7/finance/options/${enc(symbol)}?crumb=${enc(c)}") ?: run { crumbVerwerfen(c); return null }
        val (kurs, termine, kontrakte) = kettenLesen(erste) ?: return null
        val alle = ArrayList(kontrakte)
        for (d in termine.drop(1).take(faelligkeiten - 1)) {
            // Fehlt ein Verfall, waere die Kette unvollstaendig: null, dann gilt die Kette der Nasdaq
            val body = get("$Q1/v7/finance/options/${enc(symbol)}?date=$d&crumb=${enc(c)}") ?: return null
            alle += kettenLesen(body)?.third ?: return null
        }
        return if (alle.isEmpty() || kurs <= 0) null else kurs to alle
    }

    // Kurs, alle Verfallstermine und die Kontrakte der abgefragten Antwort der Optionskette.
    internal fun kettenLesen(body: String): Triple<Double, List<Long>, List<app.tryfolio.engine.Optionsanalyse.Kontrakt>>? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val r = (root["optionChain"]?.jsonObject?.get("result") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val kurs = (r["quote"] as? JsonObject)?.get("regularMarketPrice")?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
        val termine = (r["expirationDates"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.content.toLongOrNull() }
        val o = (r["options"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return Triple(kurs, termine, emptyList())
        fun zahl(k: JsonObject, f: String) = (k[f] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
        fun liste(key: String, call: Boolean) = (o[key] as? JsonArray).orEmpty().mapNotNull { e ->
            val k = e as? JsonObject ?: return@mapNotNull null
            val strike = zahl(k, "strike") ?: return@mapNotNull null
            val verfall = zahl(k, "expiration")?.toLong() ?: return@mapNotNull null
            app.tryfolio.engine.Optionsanalyse.Kontrakt(
                call, strike, verfall, zahl(k, "lastPrice") ?: 0.0, zahl(k, "bid") ?: 0.0, zahl(k, "ask") ?: 0.0,
                zahl(k, "volume")?.toLong() ?: 0L, zahl(k, "openInterest")?.toLong() ?: 0L, zahl(k, "impliedVolatility") ?: 0.0,
                zahl(k, "lastTradeDate")?.toLong() ?: 0L,
            )
        }
        return Triple(kurs, termine, liste("calls", true) + liste("puts", false))
    }

    // Alle gelisteten Verfallstermine (Sekunden) eines Werts, ein Abruf.
    suspend fun optionsTermine(symbol: String): List<Long>? {
        val c = ensureCrumb() ?: return null
        val body = get("$Q1/v7/finance/options/${enc(symbol)}?crumb=${enc(c)}") ?: run { crumbVerwerfen(c); return null }
        return kettenLesen(body)?.second?.takeIf { it.isNotEmpty() }
    }

    // Kontrakte eines einzelnen Verfallstermins (Sekunden), ein Abruf.
    suspend fun optionsTermin(symbol: String, datum: Long): List<app.tryfolio.engine.Optionsanalyse.Kontrakt>? {
        val c = ensureCrumb() ?: return null
        val body = get("$Q1/v7/finance/options/${enc(symbol)}?date=$datum&crumb=${enc(c)}") ?: return null
        return kettenLesen(body)?.third?.takeIf { it.isNotEmpty() }
    }

    // Alle Faelligkeitstermine und die Kontrakte der abgefragten Faelligkeit.
    internal fun parseOptionChain(body: String): Pair<List<Long>, List<OptionTrade>>? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val r = (root["optionChain"]?.jsonObject?.get("result") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val dates = (r["expirationDates"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.content.toLongOrNull() }
        val o = (r["options"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return dates to emptyList()
        fun trades(key: String, call: Boolean): List<OptionTrade> = (o[key] as? JsonArray).orEmpty().mapNotNull { e ->
            val k = e as? JsonObject ?: return@mapNotNull null
            val vol = k["volume"]?.jsonPrimitive?.content?.toDoubleOrNull()?.toLong() ?: return@mapNotNull null
            val t = k["lastTradeDate"]?.jsonPrimitive?.content?.toLongOrNull() ?: return@mapNotNull null
            if (vol <= 0) null else OptionTrade(call, vol, t * 1000L)
        }
        return dates to (trades("calls", true) + trades("puts", false))
    }

    // time ist der Zeitpunkt des letzten Handels in ms.
    data class OptionTrade(val call: Boolean, val volume: Long, val time: Long)

    // Nur Kontrakte vom Tag des juengsten Handels zaehlen, aeltere tragen noch den Umsatz eines frueheren Tages.
    internal fun sumOptionVolumes(teile: List<List<OptionTrade>>): OptionVolumes {
        val u = app.tryfolio.engine.Optionsanalyse.tagesUmsatz(teile.flatten().map { Triple(it.call, it.volume, it.time) })
        return OptionVolumes(u.calls, u.puts, u.tag)
    }

    // ------------------------------------------------------------ EZB-Einlagesatz

    data class EcbRate(val ratePct: Double, val since: String)

    // Einlagefazilitaet aus dem oeffentlichen Datenportal der EZB, CSV ohne Schluessel.
    suspend fun ecbDepositRate(): EcbRate? {
        val csv = get("https://data-api.ecb.europa.eu/service/data/FM/D.U2.EUR.4F.KR.DFR.LEV?startPeriod=2020-01-01&format=csvdata")
            ?: return null
        val lines = csv.lines().filter { it.isNotBlank() }
        if (lines.size < 2) return null
        val header = lines[0].split(",")
        val iPeriod = header.indexOf("TIME_PERIOD"); val iValue = header.indexOf("OBS_VALUE")
        if (iPeriod < 0 || iValue < 0) return null
        var rate: Double? = null; var since = ""
        for (l in lines.drop(1)) {
            val cols = l.split(",")
            val v = cols.getOrNull(iValue)?.toDoubleOrNull() ?: continue
            val p = cols.getOrNull(iPeriod) ?: continue
            if (rate == null || v != rate) { rate = v; since = p }
        }
        return rate?.let { EcbRate(it, since) }
    }

    // ------------------------------------------------------------ Wikidata / Wikipedia

    // Stammdaten zu einem Unternehmen: Wikidata liefert ISIN (P946), Logo (P154), Website (P856)
    // und die Artikeltitel; Wikipedia liefert die Kurzbeschreibung in Deutsch und Englisch.
    // Zuordnung: mit bekannter ISIN ueber die Wikidata-Suche nach der ISIN (eindeutig, unabhaengig vom Namen), sonst
    // ueber den Namen. Eine Antwort fehlt oft nur voruebergehend (Wikimedia begrenzt Abrufe mit 429): jeder Abruf
    // wird bis zu dreimal versucht, bleibt einer ohne Antwort und fehlt dadurch der Treffer, kommt null zurueck und
    // der Wert gilt nicht als "ohne Eintrag". Nur eine Suche, die Antworten bekam und nichts fand, ergibt missing.
    suspend fun companyInfo(symbol: String, name: String, isin: String = ""): CompanyInfo? {
        val now = System.currentTimeMillis()
        var luecke = false
        suspend fun wiki(url: String): String? {
            // Nach einem Abruf ohne Antwort nicht weiter fragen, die Anzeige wartet sonst minutenlang
            if (luecke) return null
            for (versuch in 0..2) {
                // Ist die Quelle gesperrt (429 mit Wartezeit, auch aus einem frueheren Lauf), gibt es keinen Abruf und keine Wartezeit
                if (AbrufAblage.gesperrt(WIKI_SPERRE)) break
                // Eine Fehlerseite statt Daten gilt wie eine ausgebliebene Antwort, nie als "kein Treffer"
                get(url)?.takeIf { !app.tryfolio.engine.Abrufgedaechtnis.htmlStattDaten(it) }?.let { return it }
                if (versuch < 2) delay(if (versuch == 0) 2_000L else 5_000L)
            }
            luecke = true
            return null
        }
        suspend fun entitaet(id: String): JsonObject? =
            wiki("https://www.wikidata.org/w/api.php?action=wbgetentities&ids=$id&props=claims|sitelinks&format=json")
                ?.let { runCatching { json.parseToJsonElement(it).jsonObject["entities"]?.jsonObject?.get(id)?.jsonObject }.getOrNull() }
        var entity: JsonObject? = null
        if (isin.length == 12) {
            val body = wiki("https://www.wikidata.org/w/api.php?action=query&list=search&srsearch=haswbstatement:P946=${enc(isin)}&srlimit=1&format=json")
            val id = body?.let {
                runCatching { (json.parseToJsonElement(it).jsonObject["query"]?.jsonObject?.get("search") as? JsonArray)?.firstOrNull() }.getOrNull()
                    ?.let { h -> (h as? JsonObject)?.get("title")?.jsonPrimitive?.content }
            }
            if (id != null) entity = entitaet(id)
        }
        if (entity == null) for (q in nameCandidates(name)) {
            val body = wiki("https://www.wikidata.org/w/api.php?action=wbsearchentities&search=${enc(q)}&language=en&limit=5&format=json&type=item")
                ?: continue
            val hits = runCatching { json.parseToJsonElement(body).jsonObject["search"] as? JsonArray }.getOrNull().orEmpty()
            for (h in hits.take(4)) {
                val id = (h as? JsonObject)?.get("id")?.jsonPrimitive?.content ?: continue
                val e = entitaet(id) ?: continue
                val claims = e["claims"] as? JsonObject
                if (claims?.containsKey("P946") == true || claims?.containsKey("P249") == true) { entity = e; break }
            }
            if (entity != null) break
        }
        val e = entity ?: return if (luecke) null else CompanyInfo(symbol, fetchedAt = now, missing = true)
        val claims = e["claims"] as? JsonObject
        fun first(prop: String): String? = ((claims?.get(prop) as? JsonArray)?.firstOrNull() as? JsonObject)
            ?.get("mainsnak")?.jsonObject?.get("datavalue")?.jsonObject?.get("value")?.let { v ->
                if (v is JsonObject) v["text"]?.jsonPrimitive?.content else v.jsonPrimitive.content
            }
        // Mehrere Aussagen P946 (alte und neue ISIN nach Aktiensplit): nicht die erste, sondern die bevorzugte ohne Endzeit
        // mit stimmender Pruefziffer; die gesuchte ISIN, falls Wikidata sie fuehrt, geht vor
        val isinWd = isinWahl(claims?.get("P946") as? JsonArray, isin, symbol).ifBlank { first("P946").orEmpty() }
        val logo = first("P154")?.let { "https://commons.wikimedia.org/wiki/Special:FilePath/${enc(it.replace(' ', '_'))}?width=256" }.orEmpty()
        val site = first("P856").orEmpty()
        val links = e["sitelinks"] as? JsonObject
        val de = (links?.get("dewiki") as? JsonObject)?.get("title")?.jsonPrimitive?.content
        val en = (links?.get("enwiki") as? JsonObject)?.get("title")?.jsonPrimitive?.content
        val sumDe = de?.let { wikiSummaryMitStand("de", it) }
        val sumEn = en?.let { wikiSummaryMitStand("en", it) }
        return CompanyInfo(
            symbol, isinWd.ifBlank { isin }, logo, site, sumDe?.first.orEmpty(), sumEn?.first.orEmpty(), now, missing = false,
            articleDe = de?.let { wikiArticle("de", it) }.orEmpty(), articleEn = en?.let { wikiArticle("en", it) }.orEmpty(),
            standDe = sumDe?.second ?: 0L, standEn = sumEn?.second ?: 0L,
        )
    }

    // Bleiben mehrere ISIN gleichen Rangs (alte und neue nach einem Aktiensplit, Umicore), entscheidet GLEIF: nur die lebende
    // ISIN ist einem LEI zugeordnet. Das Land der Boerse des Kuerzels stellt ISIN dieses Landes (nicht die ADR-ISIN) nach vorn.
    private suspend fun isinWahl(aussagen: JsonArray?, gesucht: String, symbol: String): String {
        val kand = app.tryfolio.engine.IsinKatalog.kandidaten(
            aussagen.orEmpty().mapNotNull { a ->
                val o = a as? JsonObject ?: return@mapNotNull null
                val isin = o["mainsnak"]?.jsonObject?.get("datavalue")?.jsonObject?.get("value")?.jsonPrimitive?.content ?: return@mapNotNull null
                val rang = when (o["rank"]?.jsonPrimitive?.content) { "preferred" -> 2; "deprecated" -> 0; else -> 1 }
                app.tryfolio.engine.IsinKatalog.Aussage(isin, rang, (o["qualifiers"] as? JsonObject)?.containsKey("P582") == true)
            },
            gesucht, app.tryfolio.engine.IsinKatalog.landDerBoerse(symbol),
        )
        if (kand.size < 2 || kand.first() == gesucht.trim().uppercase()) return kand.firstOrNull().orEmpty()
        // Nur ISIN des Landes der ersten Wahl pruefen (hoechstens drei Abrufe)
        val land = kand.first().take(2)
        val gleich = kand.filter { it.startsWith(land) }.take(3)
        if (gleich.size < 2) return kand.first()
        val lebend = gleich.filter { i ->
            val t = get(Gleif.leiSuche(i))?.takeIf { !app.tryfolio.engine.Abrufgedaechtnis.htmlStattDaten(it) }
            t != null && (app.tryfolio.engine.IsinKatalog.gleifTreffer(t) ?: 0) > 0
        }
        return if (lebend.size == 1) lebend.first() else kand.first()
    }

    // Startseite einer Firma als Text (fuer die Symbole im Kopf der Seite); null ohne Antwort
    suspend fun seitenText(url: String): String? =
        get(url)?.takeIf { it.length > 200 }

    // Logo eines Fondsanbieters aus Wikidata (P154, Wikimedia Commons): erster Treffer der Namenssuche, dessen Beschreibung
    // eine Fondsgesellschaft nennt. Null ohne Antwort oder ohne Logo.
    suspend fun anbieterLogo(name: String): String? {
        if (AbrufAblage.gesperrt(WIKI_SPERRE)) return null
        val treffer = get("https://www.wikidata.org/w/api.php?action=wbsearchentities&search=${enc(name)}&language=en&limit=5&format=json&type=item")
            ?.takeIf { !app.tryfolio.engine.Abrufgedaechtnis.htmlStattDaten(it) } ?: return null
        val ids = runCatching { json.parseToJsonElement(treffer).jsonObject["search"] as? JsonArray }.getOrNull().orEmpty().mapNotNull { h ->
            val o = h as? JsonObject ?: return@mapNotNull null
            val beschr = o["description"]?.jsonPrimitive?.content.orEmpty().lowercase()
            if (listOf("asset manag", "investment manag", "fund", "etf", "exchange-traded").none { it in beschr }) null
            else o["id"]?.jsonPrimitive?.content
        }.take(2)
        for (id in ids) {
            val body = get("https://www.wikidata.org/w/api.php?action=wbgetentities&ids=$id&props=claims&format=json")
                ?.takeIf { !app.tryfolio.engine.Abrufgedaechtnis.htmlStattDaten(it) } ?: continue
            val claims = runCatching { json.parseToJsonElement(body).jsonObject["entities"]?.jsonObject?.get(id)?.jsonObject?.get("claims") as? JsonObject }.getOrNull()
            val datei = ((claims?.get("P154") as? JsonArray)?.firstOrNull() as? JsonObject)
                ?.get("mainsnak")?.jsonObject?.get("datavalue")?.jsonObject?.get("value")?.jsonPrimitive?.content
            if (datei != null) return "https://commons.wikimedia.org/wiki/Special:FilePath/${enc(datei.replace(' ', '_'))}?width=256"
        }
        return null
    }

    // Firmenangaben aus Wikidata (Mitarbeiter, Gruendung, Sitz, Eigentuemer, Website); null ohne passenden Eintrag
    suspend fun firmaWikidata(name: String, sprache: String): FirmaWikidata.Angaben? =
        FirmaWikidata.laden(name, sprache, ::enc) { get(it)?.takeIf { t -> !app.tryfolio.engine.Abrufgedaechtnis.htmlStattDaten(t) } }

    fun wikiArticle(lang: String, title: String): String = "https://$lang.wikipedia.org/wiki/${enc(title.replace(' ', '_'))}"

    // Erster Absatz eines Wikipedia-Artikels.
    suspend fun wikiSummary(lang: String, title: String): String? = wikiSummaryMitStand(lang, title)?.first

    // Erster Absatz und Zeitpunkt der letzten Bearbeitung des Artikels (Millisekunden, 0 ohne Angabe)
    suspend fun wikiSummaryMitStand(lang: String, title: String): Pair<String, Long>? = wikiSummaryStand(lang, title).wert

    // [0.88] Kurzfassung mit Stand der Antwort (siehe WikiRueckfall): ein fehlender Artikel (404, Begriffsklaerung, leerer Text) ist
    // FEHLT und wird nicht wiederholt; ohne Antwort (Netz, Serverfehler) hoechstens zwei weitere Versuche; bei 403 und 429 kein
    // Wiederholen (die Sperre setzt der Abfangjaeger, WIKI_SPERRE).
    suspend fun wikiSummaryStand(lang: String, title: String): WikiRueckfall.Versuch<Pair<String, Long>> {
        val url = WikiRueckfall.kurzfassungAdresse(lang, title)
        var antwort: Antwort? = null
        for (versuch in 0..2) {
            if (AbrufAblage.gesperrt(WIKI_SPERRE)) return WikiRueckfall.Versuch.unbekannt
            val a = anfrage(url, max = 400_000)
            antwort = a
            val wiederholbar = a.code == 0 || a.code in 500..599 || (a.ok && app.tryfolio.engine.Abrufgedaechtnis.htmlStattDaten(a.text))
            if (!wiederholbar || versuch == 2) break
            delay(if (versuch == 0) 2_000L else 5_000L)
        }
        val a = antwort ?: return WikiRueckfall.Versuch.unbekannt
        val stand = WikiRueckfall.standVonStatus(a.code, a.text != null)
        if (stand == WikiRueckfall.Stand.FEHLT) return WikiRueckfall.Versuch.fehlt
        if (stand != WikiRueckfall.Stand.DA || app.tryfolio.engine.Abrufgedaechtnis.htmlStattDaten(a.text)) return WikiRueckfall.Versuch.unbekannt
        val ergebnis = WikiRueckfall.kurzfassung(a.text.orEmpty())
        return if (ergebnis == null) WikiRueckfall.Versuch.fehlt else WikiRueckfall.Versuch.da(ergebnis)
    }

    // Suchbegriffe: voller Name, ohne Rechtsform, erstes Wort.
    private fun nameCandidates(name: String): List<String> {
        val legal = Regex("\\b(Inc\\.?|Corp\\.?|Corporation|Co\\.?|Ltd\\.?|Limited|plc|PLC|AG|SE|N\\.?V\\.?|S\\.?A\\.?|SA|A/S|ASA|AB|Oyj|S\\.?p\\.?A\\.?|KGaA|GmbH|Holdings?|Group|Vz\\.?|St\\.?|\\(The\\)|The)\\b\\.?", RegexOption.IGNORE_CASE)
        val clean = name.replace(legal, " ").replace(Regex("[,&]"), " ").replace(Regex("\\s+"), " ").trim()
        val out = linkedSetOf<String>()
        if (name.isNotBlank()) out += name.trim()
        if (clean.isNotBlank()) out += clean
        clean.split(" ").firstOrNull()?.takeIf { it.length >= 3 }?.let { out += it }
        return out.toList()
    }

    // ------------------------------------------------------------ JSON-Modelle

    @Serializable
    private data class QuoteEnvelope(@SerialName("quoteResponse") val quoteResponse: QuoteResult? = null)

    @Serializable
    private data class QuoteResult(@SerialName("result") val result: List<YahooQuote>? = null)

    @Serializable
    private data class YahooQuote(
        @SerialName("symbol") val symbol: String? = null,
        @SerialName("shortName") val shortName: String? = null,
        @SerialName("longName") val longName: String? = null,
        @SerialName("currency") val currency: String? = null,
        @SerialName("exchange") val exchange: String? = null,
        @SerialName("fullExchangeName") val fullExchangeName: String? = null,
        @SerialName("marketState") val marketState: String? = null,
        @SerialName("quoteType") val quoteType: String? = null,
        @SerialName("regularMarketPrice") val price: Double? = null,
        @SerialName("regularMarketPreviousClose") val prevClose: Double? = null,
        @SerialName("regularMarketOpen") val open: Double? = null,
        @SerialName("regularMarketDayHigh") val dayHigh: Double? = null,
        @SerialName("regularMarketDayLow") val dayLow: Double? = null,
        @SerialName("regularMarketVolume") val volume: Double? = null,
        @SerialName("averageDailyVolume10Day") val avgVolume10: Double? = null,
        @SerialName("fiftyTwoWeekHigh") val high52: Double? = null,
        @SerialName("fiftyTwoWeekLow") val low52: Double? = null,
        @SerialName("marketCap") val marketCap: Double? = null,
        @SerialName("trailingPE") val pe: Double? = null,
        @SerialName("epsTrailingTwelveMonths") val epsLetzte: Double? = null,
        @SerialName("epsForward") val epsErwartet: Double? = null,
        @SerialName("preMarketPrice") val preMarketPrice: Double? = null,
        @SerialName("postMarketPrice") val postMarketPrice: Double? = null,
        @SerialName("regularMarketTime") val regularTime: Long? = null,
        @SerialName("preMarketTime") val preTime: Long? = null,
        @SerialName("postMarketTime") val postTime: Long? = null,
        @SerialName("gmtOffSetMilliseconds") val gmtOffset: Long? = null,
        // Nachtkurs (Overnight), nur in der Nachtsitzung der US-Plaetze; ohne Feld bleibt er 0
        @SerialName("overnightMarketPrice") val overnightPrice: Double? = null,
        @SerialName("overnightMarketTime") val overnightTime: Long? = null,
    ) {
        fun toQuote(now: Long): Quote? {
            val s = symbol ?: return null
            val regular = price ?: return null
            Symbols.merkeArt(s, Symbols.artAusYahoo(quoteType))
            // Vor- und nachboerslich zaehlt der zuletzt gehandelte Kurs.
            val pre = marketState.equals("PRE", true) || marketState.equals("PREPRE", true)
            val post = marketState.equals("POST", true) || marketState.equals("POSTPOST", true)
            // Ein vorboerslicher Kurs gilt nur, wenn er nach dem letzten regulaeren Handel entstand: Yahoo laesst den Kurs
            // des Morgens stehen, wenn abends auf PREPRE gewechselt wird. Er ersetzte sonst den Schlusskurs und setzte den Bezug auf 0,00 %.
            val preNeu = (preMarketPrice ?: 0.0) > 0 && (preTime == null || regularTime == null || preTime > regularTime)
            val p = when {
                post -> postMarketPrice?.takeIf { it > 0 } ?: regular
                pre -> preMarketPrice?.takeIf { preNeu } ?: regular
                else -> regular
            }
            // Zeitpunkt des verwendeten Kurses in Sekunden
            val zeit = when {
                post && (postMarketPrice ?: 0.0) > 0 -> postTime ?: regularTime
                pre && preNeu -> preTime ?: regularTime
                else -> regularTime
            }
            // Vor Handelsbeginn in den USA ist der letzte regulaere Schluss die Bezugsgroesse. regularMarketPreviousClose
            // ist dann noch der Schluss davor, sonst zaehlte die Tagesaenderung die Bewegung des Vortags doppelt.
            // Hat die Boerse heute schon gehandelt (Europa und Asien am Abend, wenn Yahoo auf PREPRE springt), gilt weiter der Schluss
            // davor: sonst stuende ein Fonds nach Handelsschluss auf 0,00 % bei sichtbarer Bewegung des Tages.
            val vorKurs = pre && preNeu
            val reference = app.tryfolio.engine.Runde7Logik.bezugskurs(pre, regular, prevClose, regularTime?.let { it * 1000L }, gmtOffset, now, vorKurs)
            val letzteSitzung = app.tryfolio.engine.Runde7Logik.letzteSitzungAlsBezug(pre, vorKurs, prevClose, regularTime?.let { it * 1000L }, gmtOffset, now)
            return Quote(
                symbol = s,
                name = (longName ?: shortName)?.let { app.tryfolio.engine.KlammerUmbruch.einLeerzeichen(it) } ?: Symbols.name(s),
                price = p,
                prevClose = reference,
                open = open ?: 0.0,
                dayHigh = dayHigh ?: 0.0,
                dayLow = dayLow ?: 0.0,
                weekHigh52 = high52 ?: 0.0,
                weekLow52 = low52 ?: 0.0,
                marketCap = marketCap ?: 0.0,
                // KGV aus einem Gewinn der letzten zwoelf Monate, der gegen die Erwartung unglaubwuerdig hoch ist, zaehlt nicht
                peRatio = pe?.takeUnless { app.tryfolio.engine.Runde13b.trailingUnbrauchbar(epsLetzte, epsErwartet, it) } ?: 0.0,
                volume = volume ?: 0.0,
                avgVolume10 = avgVolume10 ?: 0.0,
                nativeCurrency = currency ?: "EUR",
                nativePrice = p,
                regularPrice = regular,
                schlussDavor = prevClose ?: 0.0,
                exchange = fullExchangeName ?: exchange ?: "",
                marketState = marketState ?: "",
                updatedAt = now,
                marketTime = (zeit ?: 0L) * 1000L,
                letzteSitzung = letzteSitzung,
                overnightPrice = overnightPrice?.takeIf { it > 0 } ?: 0.0,
                overnightTime = (overnightTime ?: 0L) * 1000L,
                epsErwartet = epsErwartet ?: 0.0,
            )
        }
    }

    @Serializable
    private data class SparkEnvelope(@SerialName("spark") val spark: SparkResult? = null)

    @Serializable
    private data class SparkResult(@SerialName("result") val result: List<SparkWert>? = null)

    @Serializable
    private data class SparkWert(@SerialName("symbol") val symbol: String = "", @SerialName("response") val response: List<ChartData>? = null)

    @Serializable
    private data class ChartEnvelope(@SerialName("chart") val chart: ChartResult? = null)

    @Serializable
    private data class ChartResult(@SerialName("result") val result: List<ChartData>? = null)

    @Serializable
    private data class ChartData(
        @SerialName("meta") val meta: ChartMeta? = null,
        @SerialName("timestamp") val timestamp: List<Long>? = null,
        @SerialName("indicators") val indicators: Indicators? = null,
        @SerialName("events") val events: ChartEvents? = null,
    )

    @Serializable
    private data class ChartEvents(
        @SerialName("dividends") val dividends: Map<String, DividendJson>? = null,
        @SerialName("splits") val splits: Map<String, SplitJson>? = null,
    )

    @Serializable
    private data class SplitJson(
        @SerialName("date") val date: Long? = null,
        @SerialName("numerator") val numerator: Double? = null,
        @SerialName("denominator") val denominator: Double? = null,
    )

    @Serializable
    private data class DividendJson(
        @SerialName("amount") val amount: Double? = null,
        @SerialName("date") val date: Long? = null,
    )

    @Serializable
    private data class TradingPeriod(@SerialName("start") val start: Long? = null, @SerialName("end") val end: Long? = null)

    @Serializable
    private data class TradingPeriods(
        @SerialName("pre") val pre: TradingPeriod? = null,
        @SerialName("regular") val regular: TradingPeriod? = null,
        @SerialName("post") val post: TradingPeriod? = null,
    )

    @Serializable
    private data class ChartMeta(
        @SerialName("symbol") val symbol: String? = null,
        @SerialName("currency") val currency: String? = null,
        @SerialName("exchangeName") val exchangeName: String? = null,
        @SerialName("shortName") val shortName: String? = null,
        @SerialName("longName") val longName: String? = null,
        @SerialName("regularMarketPrice") val regularMarketPrice: Double? = null,
        @SerialName("chartPreviousClose") val chartPreviousClose: Double? = null,
        @SerialName("previousClose") val previousClose: Double? = null,
        @SerialName("regularMarketDayHigh") val regularMarketDayHigh: Double? = null,
        @SerialName("regularMarketDayLow") val regularMarketDayLow: Double? = null,
        @SerialName("regularMarketVolume") val regularMarketVolume: Double? = null,
        @SerialName("regularMarketTime") val regularMarketTime: Long? = null,
        @SerialName("gmtoffset") val gmtoffset: Long? = null,
        @SerialName("fiftyTwoWeekHigh") val fiftyTwoWeekHigh: Double? = null,
        @SerialName("fiftyTwoWeekLow") val fiftyTwoWeekLow: Double? = null,
        @SerialName("currentTradingPeriod") val currentTradingPeriod: TradingPeriods? = null,
    )

    @Serializable
    private data class Indicators(@SerialName("quote") val quote: List<Ohlc>? = null)

    @Serializable
    private data class Ohlc(
        @SerialName("open") val open: List<Double?>? = null,
        @SerialName("high") val high: List<Double?>? = null,
        @SerialName("low") val low: List<Double?>? = null,
        @SerialName("close") val close: List<Double?>? = null,
        @SerialName("volume") val volume: List<Double?>? = null,
    )

    @Serializable
    private data class SearchEnvelope(@SerialName("quotes") val quotes: List<SearchQuote>? = null)

    @Serializable
    private data class SearchQuote(
        @SerialName("symbol") val symbol: String? = null,
        @SerialName("shortname") val shortname: String? = null,
        @SerialName("longname") val longname: String? = null,
        @SerialName("quoteType") val quoteType: String? = null,
        @SerialName("exchDisp") val exchDisp: String? = null,
        @SerialName("sector") val sector: String? = null,
        @SerialName("industry") val industry: String? = null,
    )
}

// Leere Kursreihe durch die Antwort der Ersatzabfrage ersetzen (null: es gibt keine Ersatzabfrage)
private suspend inline fun Series.ifLeer(ersatz: () -> Series?): Series = if (candles.isNotEmpty()) this else ersatz() ?: this
