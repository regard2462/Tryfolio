package app.tryfolio.market

import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Quellenwahl
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

// Shared helpers of the live tests (Fassung0112*LiveTest): health check of all data chains (main source and every fallback path) through the
// app's real code, only locally and only with the switch:
//   gradlew :desktop:cleanTest :desktop:test --tests '*Fassung0112*' -Dtryfolio.live=kurs,ersatz,krypto
// The value of tryfolio.live selects the chains: "true" = all, otherwise a comma-separated list. Chains: kurs, ersatz, krypto, devisen, eia, pinksheet, bundesbank, news,
// moex, sec, insider, insidersec, makro, makrokorr, frueh, aar, laender, kalender, etf, leerverkauf, firmen, globus, rss, diag.
// Without the switch everything is skipped (no network dependency in the normal test run).
// Only via :desktop:test: in :app:testDebugUnitTest (Android variant of OkHttp without Robolectric) every fetch already fails in the
// cookie storage, the sources then apparently only see "no network".
//
// The network goes through an own interceptor in the app's client (MarketApi.pruefAbfang):
//  - at least two seconds pause per domain,
//  - after the first 403 or 429 of a domain no further fetch to it in this run (finding "gesperrt" = blocked),
//  - fallback paths are forced by giving the main source a synthetic 503 (it does not leave the machine).
// Chain bundesbank: term structure of federal securities (BBSIS) via Marktkurven.bundesbankUrl, fetch as in AppState.zinskurven;
// a redirect to a check page (challenge) counts as blocked, afterwards no more fetch to the domain (nothing is circumvented).
// Chain eia: EIA spot prices (Excel files), chain pinksheet: World Bank monthly averages (page, then Excel file).
// Output per stage: KETTE|kette|stufe|befund|beleg|http. Only the app's Chrome user agent is sent; for the SEC the random
// contact address @example.org that the app generates itself.
internal class Veraltet(text: String) : Exception(text)
internal class Unplausibel(text: String) : Exception(text)

abstract class KettenLiveBasis {

    // ------------------------------------------------------------ Network log

    internal class Protokoll : Interceptor {
        class Eintrag(val host: String, val pfad: String, val code: Int, val kurz: String, val erzwungen: Boolean)

        val eintraege = CopyOnWriteArrayList<Eintrag>()
        val kennungen: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val gesperrt: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private val letzte = ConcurrentHashMap<String, Long>()
        private val schloesser = ConcurrentHashMap<String, Any>()

        // Parts of host names that get a synthetic 503 (force the fallback path)
        @Volatile var erzwingen: Set<String> = emptySet()

        // Minimum interval per domain
        @Volatile var abstandMs = 2_100L

        private fun domain(host: String): String {
            val t = host.split('.')
            return if (t.size <= 2) host else t.takeLast(if (t[t.size - 2].length <= 3 && t.last().length == 2) 3 else 2).joinToString(".")
        }

        override fun intercept(chain: Interceptor.Chain): Response {
            val req = chain.request()
            val host = req.url.host
            val dom = domain(host)
            if (dom in gesperrt) {
                eintraege += Eintrag(host, req.url.encodedPath, 0, "Domain in diesem Lauf gesperrt", false)
                throw IOException("blocked: $dom")
            }
            if (erzwingen.any { host.contains(it) }) {
                eintraege += Eintrag(host, req.url.encodedPath, 503, "erzwungen", true)
                return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(503).message("forced").body("".toResponseBody(null)).build()
            }
            req.header("User-Agent")?.let { kennungen += it.take(60) }
            val schloss = schloesser.getOrPut(dom) { Any() }
            synchronized(schloss) {
                val warten = (letzte[dom] ?: 0L) + abstandMs - System.currentTimeMillis()
                if (warten > 0) Thread.sleep(warten)
                val r = try {
                    chain.proceed(req)
                } catch (e: IOException) {
                    letzte[dom] = System.currentTimeMillis()
                    eintraege += Eintrag(host, req.url.encodedPath, 0, e::class.simpleName.orEmpty(), false)
                    throw e
                }
                letzte[dom] = System.currentTimeMillis()
                val kurz = runCatching { r.peekBody(140).string().replace(Regex("\\s+"), " ") }.getOrDefault("")
                // A redirect to a check page ends here as the response of the check page: counts like a 403
                val pruefung = r.request.url.encodedPath.let { it.contains("challenge", true) || it.contains("enodia", true) }
                eintraege += Eintrag(host, req.url.encodedPath, r.code, if (pruefung) "Pruefseite (Challenge) $kurz" else kurz, false)
                if (r.code == 403 || r.code == 429 || pruefung) gesperrt += dom
                return r
            }
        }
    }

    internal val prot = Protokoll()
    private var apiInstanz: MarketApi? = null
    internal val api: MarketApi get() = apiInstanz ?: MarketApi(prot).also { apiInstanz = it }

    // New client with empty caches of the sources (otherwise the storage answers a forced outage)
    internal fun freshApi(): MarketApi { apiInstanz = MarketApi(prot); return api }

    private fun live() = System.getProperty("tryfolio.live") != null

    @Before fun beforeState() {
        // Without the switch the app's state stays untouched (normal test run)
        assumeTrue(live())
        app.tryfolio.market.Quellen.resetForTest(null)
        // Without consent, sources requiring consent (Yahoo, Nasdaq, Kraken ...) count as off: the user gives consent in the app
        Quellenwahl.setConsents(Quellenwahl.consentSources().map { it.schluessel }.toSet())
        Quellenwahl.setTo(emptySet())
        // The app generates a random address @example.org for the SEC if the person does not enter one
        Browserkennung.secKontakt = SecInsider.randomContact()
    }

    @After fun afterState() {
        if (!live()) return
        Quellenwahl.setTo(emptySet())
        Quellenwahl.setConsents(emptySet())
        prot.erzwingen = emptySet()
        Browserkennung.secKontakt = ""
        println("KENNUNGEN|" + prot.kennungen.joinToString(" // "))
        println("GESPERRT|" + prot.gesperrt.joinToString(","))
    }

    internal fun activeOnes(kette: String): Boolean {
        val w = System.getProperty("tryfolio.live") ?: return false
        return w == "true" || w.split(',').map { it.trim() }.contains(kette)
    }

    // ------------------------------------------------------------ Check helpers


    internal fun timeOf(t: Long): String {
        if (t <= 0) return "ohne Zeit"
        val ms = if (t < 100_000_000_000L) t * 1000 else t
        return java.time.Instant.ofEpochMilli(ms).toString().take(16)
    }

    private fun ageInDays(t: Long): Long {
        val ms = if (t < 100_000_000_000L) t * 1000 else t
        return (System.currentTimeMillis() - ms) / 86_400_000L
    }

    // Price: price > 0, recent enough (maxTage since last price; weekends and holidays included)
    internal fun priceQuoteOf(q: Quote?, maxTage: Long = 6): String {
        if (q == null) throw Unplausibel("kein Kurs")
        val preis = if (q.nativePrice > 0) q.nativePrice else q.price
        if (!(preis > 0)) throw Unplausibel("Preis ${q.price}")
        // Exchange time of the price, not the fetch time: an archived state should stand out as outdated
        val t = if (q.marketTime > 0) q.marketTime else q.updatedAt
        val text = "${q.symbol} $preis ${q.nativeCurrency.ifBlank { q.currency }} ${q.exchange} ${timeOf(t)}"
        if (t > 0 && ageInDays(t) > maxTage) throw Veraltet(text)
        return text
    }

    internal fun seriesOf(s: Series?, minKerzen: Int, maxTage: Long = 6): String {
        val c = s?.candles.orEmpty()
        if (c.size < minKerzen) throw Unplausibel("${c.size} Kerzen")
        val l = c.last()
        if (!(l.close > 0)) throw Unplausibel("Schluss ${l.close}")
        val text = "${c.size} Kerzen, letzte ${timeOf(l.t)} Schluss ${l.close}"
        if (ageInDays(l.t) > maxTage) throw Veraltet(text)
        return text
    }

    // Run one stage and derive the finding from the network log
    internal fun liveProbe(kette: String, stufe: String, zeitgrenzeS: Long = 120, block: suspend () -> String?): String {
        val von = prot.eintraege.size
        val start = System.currentTimeMillis()
        var beleg: String? = null
        var befund: String? = null
        try {
            beleg = runBlocking { withTimeout(zeitgrenzeS * 1000) { block() } }
            if (beleg.isNullOrBlank()) { beleg = "leeres Ergebnis"; befund = "" } else befund = "ok"
        } catch (e: TimeoutCancellationException) {
            befund = "Zeitueberschreitung"
        } catch (e: Veraltet) {
            befund = "veraltet"; beleg = e.message
        } catch (e: Unplausibel) {
            befund = ""; beleg = e.message
        } catch (e: Throwable) {
            befund = ""; beleg = e::class.simpleName + ": " + e.message
        }
        val neu = prot.eintraege.drop(von)
        val endgueltig = when {
            befund == "ok" || befund == "veraltet" || befund == "Zeitueberschreitung" -> befund
            neu.any { it.code == 403 || it.code == 429 || it.kurz.startsWith("Pruefseite") } -> "gesperrt"
            neu.any { it.code == 0 && it.kurz.contains("Timeout", true) } -> "Zeitueberschreitung"
            neu.isEmpty() -> "ohne Abruf (Schalter, Schluessel oder Pause)"
            neu.all { it.code == 0 } -> "kein Netz: " + neu.first().kurz
            neu.any { it.code in 500..599 && !it.erzwungen } -> "Serverfehler"
            neu.any { it.code in 200..299 } -> "Parserfehler oder leer"
            neu.all { it.code == 404 || it.code == 410 } -> "leer (404)"
            else -> "leer"
        }
        val http = neu.groupBy { it.host + ":" + (if (it.code == 0) "ERR(" + it.kurz.take(40) + ")" else it.code.toString()) + if (it.erzwungen) "(erzwungen)" else "" }
            .entries.joinToString(" ") { it.key + "x" + it.value.size } + " " + (System.currentTimeMillis() - start) / 1000 + "s"
        val letzte2xx = neu.lastOrNull { it.code in 200..299 }?.kurz?.take(70).orEmpty()
        val hinweis = if (endgueltig == "ok" || endgueltig == "veraltet") beleg.orEmpty()
        else (beleg.orEmpty() + (if (letzte2xx.isNotEmpty()) " | Antwort: $letzte2xx" else "")).trim(' ', '|')
        println("KETTE|$kette|$stufe|$endgueltig|$hinweis|$http")
        return endgueltig
    }

    internal fun notCheckable(kette: String, stufe: String, grund: String) = println("KETTE|$kette|$stufe|nicht pruefbar|$grund|")

    internal fun <T> withForced(teile: Set<String>, block: () -> T): T {
        freshApi()
        prot.erzwingen = teile
        try { return block() } finally { prot.erzwingen = emptySet() }
    }

    internal fun withSourceOff(schluessel: Set<String>, block: () -> Unit) {
        Quellenwahl.setTo(schluessel)
        try { block() } finally { Quellenwahl.setTo(emptySet()) }
    }

    internal fun newRun() = app.tryfolio.market.Quellen.resetForTest(null)


    // Objects that create their client themselves (private val api by lazy) get the test's client hooked in,
    // so that pause, block and log apply to them too. Returns the number of objects converted.
    internal fun hookIn(vararg objekte: Any): Int {
        var n = 0
        val u = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val uk = u.javaClass
        for (o in objekte) {
            val klasse = if (o is Class<*>) o else o.javaClass
            val f = runCatching { klasse.getDeclaredField("api\$delegate") }.getOrNull() ?: continue
            val neu = lazyOf(api)
            if (java.lang.reflect.Modifier.isStatic(f.modifiers)) {
                val base = uk.getMethod("staticFieldBase", java.lang.reflect.Field::class.java).invoke(u, f)
                val off = uk.getMethod("staticFieldOffset", java.lang.reflect.Field::class.java).invoke(u, f) as Long
                uk.getMethod("putObject", Any::class.java, Long::class.javaPrimitiveType, Any::class.java).invoke(u, base, off, neu)
            } else {
                val base = o
                val off = uk.getMethod("objectFieldOffset", java.lang.reflect.Field::class.java).invoke(u, f) as Long
                uk.getMethod("putObject", Any::class.java, Long::class.javaPrimitiveType, Any::class.java).invoke(u, base, off, neu)
            }
            n++
        }
        return n
    }
}
