package app.tryfolio.market

import app.tryfolio.engine.Quellenbuendel
import app.tryfolio.engine.Quellenbuendel.Fehler
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Connection
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import java.net.ProxySelector
import java.net.Proxy
import java.net.SocketAddress
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

// Version 5.92: the interception in MarketApi with fallback hosts, pause after 429, off switch, move and counters.
class Fassung592QuellenAbfangTest {

    private class Anruf(private val r: Request) : Call {
        override fun request() = r
        override fun execute(): Response = throw UnsupportedOperationException()
        override fun enqueue(responseCallback: Callback) = Unit
        override fun cancel() = Unit
        override fun isExecuted() = true
        override fun isCanceled() = false
        override fun timeout(): Timeout = Timeout.NONE
        override fun clone(): Call = this
        // [0.71] New in OkHttp 5
        override fun addEventListener(eventListener: EventListener) = Unit
        override fun <T> tag(type: Class<out T>): T? = null
        override fun <T : Any> tag(type: kotlin.reflect.KClass<T>): T? = null
        override fun <T : Any> tag(type: kotlin.reflect.KClass<T>, computeIfAbsent: () -> T): T = computeIfAbsent()
        override fun <T : Any> tag(type: Class<T>, computeIfAbsent: () -> T): T = computeIfAbsent()
    }

    // Chain without network: antwort determines status and content per request (null throws as without connection).
    private class Kette(private val anfrage: Request, private val antwort: (Request) -> Pair<Int, String>?) : Interceptor.Chain {
        val gesehen = mutableListOf<Request>()
        override fun request() = anfrage
        override fun proceed(request: Request): Response {
            gesehen += request
            val (code, text) = antwort(request) ?: throw IOException("kein Netz")
            val b = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("x").body(text.toResponseBody())
            if (code == 429) b.header("Retry-After", "120")
            return b.build()
        }
        override fun connection(): Connection? = null
        override fun call(): Call = Anruf(anfrage)
        override fun connectTimeoutMillis() = 0
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit) = this
        override fun readTimeoutMillis() = 0
        override fun withReadTimeout(timeout: Int, unit: TimeUnit) = this
        override fun writeTimeoutMillis() = 0
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit) = this
        // [0.71] New in OkHttp 5
        override fun withDns(dns: Dns) = this
        override fun withSocketFactory(socketFactory: javax.net.SocketFactory) = this
        override fun withRetryOnConnectionFailure(retryOnConnectionFailure: Boolean) = this
        override fun withAuthenticator(authenticator: Authenticator) = this
        override fun withCookieJar(cookieJar: okhttp3.CookieJar) = this
        override fun withCache(cache: okhttp3.Cache?) = this
        override fun withProxy(proxy: java.net.Proxy?) = this
        override fun withProxySelector(proxySelector: java.net.ProxySelector) = this
        override fun withProxyAuthenticator(proxyAuthenticator: Authenticator) = this
        override fun withSslSocketFactory(sslSocketFactory: javax.net.ssl.SSLSocketFactory?, x509TrustManager: javax.net.ssl.X509TrustManager?) = this
        override fun withHostnameVerifier(hostnameVerifier: javax.net.ssl.HostnameVerifier) = this
        override fun withCertificatePinner(certificatePinner: okhttp3.CertificatePinner) = this
        override fun withConnectionPool(connectionPool: okhttp3.ConnectionPool) = this
        override val followSslRedirects: Boolean get() = true
        override val followRedirects: Boolean get() = true
        override val dns: Dns get() = Dns.SYSTEM
        override val socketFactory: javax.net.SocketFactory get() = javax.net.SocketFactory.getDefault()
        override val retryOnConnectionFailure: Boolean get() = true
        override val authenticator: Authenticator get() = Authenticator.NONE
        override val cookieJar: okhttp3.CookieJar get() = okhttp3.CookieJar.NO_COOKIES
        override val cache: okhttp3.Cache? get() = null
        override val proxy: java.net.Proxy? get() = null
        override val proxySelector: java.net.ProxySelector get() = withoutProxy()
        override val proxyAuthenticator: Authenticator get() = Authenticator.NONE
        override val sslSocketFactoryOrNull: javax.net.ssl.SSLSocketFactory? get() = null
        override val x509TrustManagerOrNull: javax.net.ssl.X509TrustManager? get() = null
        override val hostnameVerifier: javax.net.ssl.HostnameVerifier get() = javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier()
        override val certificatePinner: okhttp3.CertificatePinner get() = okhttp3.CertificatePinner.DEFAULT
        override val connectionPool: okhttp3.ConnectionPool get() = okhttp3.ConnectionPool()
        override val eventListener: EventListener get() = EventListener.NONE
    }

    private fun get(url: String) = Request.Builder().url(url).build()

    private fun runOnce(r: Request, antwort: (Request) -> Pair<Int, String>?): Pair<Kette, Response?> {
        val k = Kette(r, antwort)
        val a = try { Quellen.abfang.intercept(k) } catch (_: IOException) { null }
        return k to a
    }

    // All sources requiring consent are agreed to here, otherwise the interception blocks before the tests of this class even start
    @Before fun beforeState() {
        Quellen.resetForTest(null)
        app.tryfolio.engine.Quellenwahl.setConsents(app.tryfolio.engine.Quellenwahl.consentSources().map { it.schluessel }.toSet())
    }
    @After fun afterState() {
        Quellen.resetForTest(null)
        app.tryfolio.engine.Quellenwahl.setConsents(emptySet())
    }

    @Test fun fallbackHostAfterServerErrorAndFirstAfterwards() {
        val (k, a) = runOnce(get("https://query1.finance.yahoo.com/v8/finance/chart/AAPL?range=5d")) { r ->
            if (r.url.host == "query1.finance.yahoo.com") 503 to "" else 200 to "{}"
        }
        assertEquals(200, a!!.code)
        assertEquals(listOf("query1.finance.yahoo.com", "query2.finance.yahoo.com"), k.gesehen.map { it.url.host })
        // Path and query stay
        assertEquals("/v8/finance/chart/AAPL", k.gesehen[1].url.encodedPath)
        assertEquals("5d", k.gesehen[1].url.queryParameter("range"))
        val g = Quellen.gesundheit.value["yahoo"]!!
        assertEquals(1, g.erfolge)
        assertEquals(1, g.fehler)
        assertEquals(0, g.inFolge)
        assertEquals("query2.finance.yahoo.com", g.umweg)
        // The working fallback is asked first next time
        val (k2, _) = runOnce(get("https://query1.finance.yahoo.com/v7/finance/quote?symbols=X")) { 200 to "{}" }
        assertEquals(listOf("query2.finance.yahoo.com"), k2.gesehen.map { it.url.host })
    }

    @Test fun fallbackWithoutConnectionAndTimeError() {
        val (k, a) = runOnce(get("https://query2.finance.yahoo.com/v1/x")) { null }
        assertNull(a)
        assertEquals(2, k.gesehen.size)
        val g = Quellen.gesundheit.value["yahoo"]!!
        assertEquals(2, g.inFolge)
        assertEquals(Fehler.NETZ, g.art)
    }

    @Test fun blockIsRespected() {
        val (k, a) = runOnce(get("https://www.sec.gov/cgi-bin/browse-edgar")) { 429 to "" }
        assertEquals(429, a!!.code)
        assertEquals(1, k.gesehen.size)
        assertEquals(Fehler.GESPERRT, Quellen.gesundheit.value["sec"]!!.art)
        assertEquals(429, Quellen.gesundheit.value["sec"]!!.code)
        // During the pause no request goes out
        val (k2, a2) = runOnce(get("https://www.sec.gov/cgi-bin/browse-edgar")) { 200 to "ok" }
        assertNull(a2)
        assertTrue(k2.gesehen.isEmpty())
        // Other sources keep running
        val (_, a3) = runOnce(get("https://data-api.ecb.europa.eu/service/data")) { 200 to "ok" }
        assertEquals(200, a3!!.code)
    }

    // 0.86: pause and counter per host. If one host of a group with several operators rejects, the others keep running.
    @Test fun blockAppliesOnlyToRejectingHost() {
        val (k, a) = runOnce(get("https://www.aar.org/data/weekly-railroad-traffic")) { 403 to "" }
        assertEquals(403, a!!.code)
        assertEquals(1, k.gesehen.size)
        // The same host rests
        val (k2, a2) = runOnce(get("https://www.aar.org/data/weekly-railroad-traffic")) { 200 to "ok" }
        assertNull(a2)
        assertTrue(k2.gesehen.isEmpty())
        // Other hosts of the same group keep asking
        val (k3, a3) = runOnce(get("https://api.eia.gov/v2/petroleum/stoc/wstk/data")) { 200 to "{\"x\":1}" }
        assertEquals(200, a3!!.code)
        assertEquals(1, k3.gesehen.size)
        val (_, a4) = runOnce(get("https://www.drewry.co.uk/supply-chain-advisors/supply-chain-expertise/world-container-index-assessed-by-drewry")) { 200 to "ok" }
        assertEquals(200, a4!!.code)
        // Counter and pause are on the host, the group counts the success
        val g = Quellen.gesundheit.value
        assertEquals(403, g["fruehsignale@aar.org"]!!.code)
        assertEquals(Fehler.GESPERRT, g["fruehsignale@aar.org"]!!.art)
        assertEquals(0, g["fruehsignale@eia.gov"]!!.inFolge)
        assertTrue(app.tryfolio.market.AbrufAblage.blockedUntil("q:fruehsignale@aar.org") > System.currentTimeMillis())
        assertEquals(0L, app.tryfolio.market.AbrufAblage.blockedUntil("q:fruehsignale@eia.gov"))
        assertEquals(0L, app.tryfolio.market.AbrufAblage.blockedUntil("q:fruehsignale"))
    }

    @Test fun groupWithOneOperatorStaysWhole() {
        // Wikipedia, Wikidata and Wikimedia are one operator: the block applies to all
        assertEquals("q:wikipedia", Quellenbuendel.blockKey("wikipedia", "de.wikipedia.org"))
        assertEquals("q:wikipedia", Quellenbuendel.blockKey("wikipedia", "www.wikidata.org"))
        assertEquals("q:yahoo", Quellenbuendel.blockKey("yahoo", "query2.finance.yahoo.com"))
        assertEquals("q:sec", Quellenbuendel.blockKey("sec", "data.sec.gov"))
        // Several operators: per host, subdomains share the block
        assertEquals("q:fruehsignale@aar.org", Quellenbuendel.blockKey("fruehsignale", "www.aar.org"))
        assertEquals("q:welt@twse.com.tw", Quellenbuendel.blockKey("welt", "openapi.twse.com.tw"))
        assertEquals("q:kursfrei@kraken.com", Quellenbuendel.blockKey("kursfrei", "api.kraken.com"))
        // Source of the ranking: only its hosts count
        assertEquals(listOf("q:kursfrei@kraken.com"), Quellenbuendel.blockKeysFor("kursfrei", listOf("api.kraken.com", "futures.kraken.com")))
        assertEquals(listOf("q:ezb"), Quellenbuendel.blockKeysFor("ezb", emptyList()))
    }

    @Test fun groupTrafficLightFollowsWorstHost() {
        val jetzt = System.currentTimeMillis()
        val ok = Quellenbuendel.markSuccess(Quellenbuendel.Gesundheit(), jetzt)
        val schlecht = Quellenbuendel.fehler(Quellenbuendel.Gesundheit(), jetzt, Fehler.GESPERRT, 403)
        val m = mapOf("fruehsignale" to ok, "fruehsignale@eia.gov" to ok, "fruehsignale@aar.org" to schlecht)
        assertEquals(Quellenbuendel.Ampel.GELB, Quellenbuendel.groupStatusLight("fruehsignale", m, false, jetzt))
        assertEquals(Quellenbuendel.Ampel.GRUEN, Quellenbuendel.groupStatusLight("fruehsignale", m - "fruehsignale@aar.org", false, jetzt))
        assertEquals(Quellenbuendel.Ampel.GRAU, Quellenbuendel.groupStatusLight("fruehsignale", m, true, jetzt))
    }

    @Test fun notFoundDoesNotCount() {
        val (_, a) = runOnce(get("https://query1.finance.yahoo.com/v10/finance/quoteSummary/UNBEKANNT")) { 404 to "" }
        assertEquals(404, a!!.code)
        assertNull(Quellen.gesundheit.value["yahoo"])
    }

    @Test fun emptyResponseCountsAsError() {
        val (k, a) = runOnce(get("https://data-api.ecb.europa.eu/service/data")) { 200 to "" }
        assertEquals(200, a!!.code)
        assertEquals(1, k.gesehen.size)
        assertEquals(Fehler.LEER, Quellen.gesundheit.value["ezb"]!!.art)
    }

    @Test fun otherHostsUnchanged() {
        val r = Request.Builder().url("https://api.bitstamp.net/api/v2/balance/").header("API-Key", "k").post("a=b".toRequestBody()).build()
        val (k, a) = runOnce(r) { 503 to "" }
        assertEquals(503, a!!.code)
        assertEquals(1, k.gesehen.size)
        assertTrue(k.gesehen.single() === r)
        assertTrue(Quellen.gesundheit.value.isEmpty())
    }

    @Test fun postWithoutFallback() {
        val r = Request.Builder().url("https://query1.finance.yahoo.com/v1/x").post("a=b".toRequestBody()).build()
        val (k, a) = runOnce(r) { 503 to "" }
        assertEquals(503, a!!.code)
        assertEquals(1, k.gesehen.size)
    }

    @Test fun killSwitchRedirectAndHeaders() {
        val b = Quellenbuendel.readFrom(
            "{\"version\":2,\"sources\":{" +
                "\"sec\":{\"off\":true}," +
                "\"yahoo\":{\"moves\":{\"query1.finance.yahoo.com\":\"query3.finance.yahoo.com\"},\"paths\":{\"/v7/finance/quote\":\"/v8/finance/quote\"}," +
                "\"fallbacks\":{},\"headers\":{\"User-Agent\":\"Mozilla/5.0 Neu\",\"X-Test\":\"1\"}}}}",
        )!!
        Quellen.resetForTest(b)
        val (k, a) = runOnce(get("https://www.sec.gov/x")) { 200 to "ok" }
        assertNull(a)
        assertTrue(k.gesehen.isEmpty())
        assertEquals(Fehler.AUS, Quellen.gesundheit.value["sec"]!!.art)

        val r = Request.Builder().url("https://query1.finance.yahoo.com/v7/finance/quote?symbols=A").header("X-Test", "eigen").build()
        val (k2, a2) = runOnce(r) { 200 to "{}" }
        assertEquals(200, a2!!.code)
        val raus = k2.gesehen.single()
        assertEquals("query3.finance.yahoo.com", raus.url.host)
        assertEquals("/v8/finance/quote", raus.url.encodedPath)
        assertEquals("A", raus.url.queryParameter("symbols"))
        assertEquals("Mozilla/5.0 Neu", raus.header("User-Agent"))
        // What the fetch itself sets wins
        assertEquals("eigen", raus.header("X-Test"))
        // Fields for readers: from the bundle or default
        assertEquals(listOf("a"), Quellen.fieldsOf("yahoo", "unbekannt", listOf("a")))
        assertTrue("trailingPE" in Quellen.fieldsOf("yahoo", "kennzahlen", emptyList()))
    }

    @Test fun unexpectedResponseThrowsAndCounts() {
        try {
            Quellen.failUnexpected("yahoo", "quoteResponse fehlt")
            fail()
        } catch (e: UnerwarteteAntwort) {
            assertEquals("yahoo", e.quelle)
        }
        assertEquals(Fehler.FORM, Quellen.gesundheit.value["yahoo"]!!.art)
    }
}

// ProxySelector without proxy (getDefault is null on some runtimes)
private fun withoutProxy(): ProxySelector = object : ProxySelector() {
    override fun select(uri: java.net.URI?) = listOf(Proxy.NO_PROXY)
    override fun connectFailed(uri: java.net.URI?, sa: SocketAddress?, ioe: IOException?) = Unit
}
