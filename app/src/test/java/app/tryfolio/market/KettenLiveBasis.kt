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

// Gemeinsame Hilfen der Live-Tests (Fassung0112*LiveTest): Gesundheitscheck aller Datenketten (Hauptquelle und jeder Ersatzweg) ueber den
// echten Code der App, nur lokal und nur mit dem Schalter:
//   gradlew :desktop:cleanTest :desktop:test --tests '*Fassung0112*' -Dtryfolio.live=kurs,ersatz,krypto
// Der Wert von tryfolio.live waehlt die Ketten: "true" = alle, sonst eine kommagetrennte Liste. Ketten: kurs, ersatz, krypto, devisen, eia, pinksheet, bundesbank, news,
// moex, sec, insider, insidersec, makro, makrokorr, frueh, aar, laender, kalender, etf, leerverkauf, firmen, globus, rss, diag.
// Ohne den Schalter wird alles uebersprungen (keine Netzabhaengigkeit in der normalen Testreihe).
// Nur ueber :desktop:test: In :app:testDebugUnitTest (Android-Variante von OkHttp ohne Robolectric) scheitert jeder Abruf schon im
// Cookie-Speicher, die Quellen sehen dann scheinbar nur "kein Netz".
//
// Das Netz geht durch einen eigenen Abfang im Client der App (MarketApi.pruefAbfang):
//  - mindestens zwei Sekunden Pause je Domain,
//  - nach dem ersten 403 oder 429 einer Domain kein weiterer Abruf an sie in diesem Lauf (Befund "gesperrt"),
//  - Ersatzwege werden erzwungen, indem die Hauptquelle ein synthetisches 503 bekommt (es verlaesst den Rechner nicht).
// Kette bundesbank: Zinsstruktur der Bundeswertpapiere (BBSIS) ueber Marktkurven.bundesbankAdresse, Abruf wie in AppState.zinskurven;
// eine Umleitung auf eine Pruefseite (Challenge) gilt als gesperrt, danach folgt kein Abruf mehr an die Domain (nichts wird umgangen).
// Kette eia: Spotpreise der EIA (Excel-Dateien), Kette pinksheet: Monatsmittel der Weltbank (Seite, dann Excel-Datei).
// Ausgabe je Stufe: KETTE|kette|stufe|befund|beleg|http. Gesendet wird nur die Chrome-Kennung der App; fuer die SEC die zufaellige
// Kontaktadresse @example.org, die die App selbst erzeugt.
internal class Veraltet(text: String) : Exception(text)
internal class Unplausibel(text: String) : Exception(text)

abstract class KettenLiveBasis {

    // ------------------------------------------------------------ Netzprotokoll

    internal class Protokoll : Interceptor {
        class Eintrag(val host: String, val pfad: String, val code: Int, val kurz: String, val erzwungen: Boolean)

        val eintraege = CopyOnWriteArrayList<Eintrag>()
        val kennungen: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val gesperrt: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private val letzte = ConcurrentHashMap<String, Long>()
        private val schloesser = ConcurrentHashMap<String, Any>()

        // Teile von Hostnamen, die ein synthetisches 503 bekommen (Ersatzweg erzwingen)
        @Volatile var erzwingen: Set<String> = emptySet()

        // Mindestabstand je Domain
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
                // Eine Umleitung auf eine Pruefseite endet hier als Antwort der Pruefseite: gilt wie ein 403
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

    // Neuer Client mit leeren Zwischenspeichern der Quellen (sonst beantwortet der Speicher einen erzwungenen Ausfall)
    internal fun frischeApi(): MarketApi { apiInstanz = MarketApi(prot); return api }

    private fun live() = System.getProperty("tryfolio.live") != null

    @Before fun vorher() {
        // Ohne den Schalter bleibt der Zustand der App unberuehrt (normale Testreihe)
        assumeTrue(live())
        app.tryfolio.market.Quellen.fuerTest(null)
        // Ohne Zustimmung gelten Quellen mit Zustimmungspflicht (Yahoo, Nasdaq, Kraken ...) als aus: die Zustimmung gibt der Nutzer in der App
        Quellenwahl.zustimmungSetzen(Quellenwahl.zustimmungsQuellen().map { it.schluessel }.toSet())
        Quellenwahl.setzen(emptySet())
        // Die App erzeugt fuer die SEC eine zufaellige Adresse @example.org, wenn die Person keine eintraegt
        Browserkennung.secKontakt = SecInsider.zufallsKontakt()
    }

    @After fun nachher() {
        if (!live()) return
        Quellenwahl.setzen(emptySet())
        Quellenwahl.zustimmungSetzen(emptySet())
        prot.erzwingen = emptySet()
        Browserkennung.secKontakt = ""
        println("KENNUNGEN|" + prot.kennungen.joinToString(" // "))
        println("GESPERRT|" + prot.gesperrt.joinToString(","))
    }

    internal fun aktiv(kette: String): Boolean {
        val w = System.getProperty("tryfolio.live") ?: return false
        return w == "true" || w.split(',').map { it.trim() }.contains(kette)
    }

    // ------------------------------------------------------------ Pruefhilfen


    internal fun zeit(t: Long): String {
        if (t <= 0) return "ohne Zeit"
        val ms = if (t < 100_000_000_000L) t * 1000 else t
        return java.time.Instant.ofEpochMilli(ms).toString().take(16)
    }

    private fun alterTage(t: Long): Long {
        val ms = if (t < 100_000_000_000L) t * 1000 else t
        return (System.currentTimeMillis() - ms) / 86_400_000L
    }

    // Kurs: Preis > 0, jung genug (maxTage seit letztem Kurs; Wochenende und Feiertage eingerechnet)
    internal fun kurs(q: Quote?, maxTage: Long = 6): String {
        if (q == null) throw Unplausibel("kein Kurs")
        val preis = if (q.nativePrice > 0) q.nativePrice else q.price
        if (!(preis > 0)) throw Unplausibel("Preis ${q.price}")
        // Boersenzeit des Kurses, nicht der Abrufzeitpunkt: ein archivierter Stand soll als veraltet auffallen
        val t = if (q.marketTime > 0) q.marketTime else q.updatedAt
        val text = "${q.symbol} $preis ${q.nativeCurrency.ifBlank { q.currency }} ${q.exchange} ${zeit(t)}"
        if (t > 0 && alterTage(t) > maxTage) throw Veraltet(text)
        return text
    }

    internal fun reihe(s: Series?, minKerzen: Int, maxTage: Long = 6): String {
        val c = s?.candles.orEmpty()
        if (c.size < minKerzen) throw Unplausibel("${c.size} Kerzen")
        val l = c.last()
        if (!(l.close > 0)) throw Unplausibel("Schluss ${l.close}")
        val text = "${c.size} Kerzen, letzte ${zeit(l.t)} Schluss ${l.close}"
        if (alterTage(l.t) > maxTage) throw Veraltet(text)
        return text
    }

    // Eine Stufe ausfuehren und den Befund aus dem Netzprotokoll ableiten
    internal fun probe(kette: String, stufe: String, zeitgrenzeS: Long = 120, block: suspend () -> String?): String {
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

    internal fun nichtPruefbar(kette: String, stufe: String, grund: String) = println("KETTE|$kette|$stufe|nicht pruefbar|$grund|")

    internal fun <T> mitErzwungen(teile: Set<String>, block: () -> T): T {
        frischeApi()
        prot.erzwingen = teile
        try { return block() } finally { prot.erzwingen = emptySet() }
    }

    internal fun mitAus(schluessel: Set<String>, block: () -> Unit) {
        Quellenwahl.setzen(schluessel)
        try { block() } finally { Quellenwahl.setzen(emptySet()) }
    }

    internal fun neuerLauf() = app.tryfolio.market.Quellen.fuerTest(null)


    // Objekte, die ihren Client selbst anlegen (private val api by lazy), bekommen den Client des Tests eingehaengt,
    // damit Pause, Sperre und Protokoll auch fuer sie gelten. Gibt die Zahl der umgestellten Objekte zurueck.
    internal fun einhaengen(vararg objekte: Any): Int {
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
