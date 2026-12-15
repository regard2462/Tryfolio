package app.tryfolio.market

import okhttp3.Interceptor
import java.io.IOException

// App-weiter Takt fuer alle Abrufe an die SEC (sec.gov, www.sec.gov, data.sec.gov, efts.sec.gov). Die SEC erlaubt hoechstens zehn Anfragen
// je Sekunde je Absender und sperrt bei Ueberschreitung etwa zehn Minuten, gleich fuer welchen ihrer Hosts. Die App haelt deshalb
// einen einzigen Takt fuer alle Abrufwege (Peer-Band, Kennzahlen, Insider, 8-K, Berichte): Abrufstarts liegen mindestens ABSTAND_MS
// auseinander (vier je Sekunde), egal wie viele Instanzen von MarketApi oder Aufrufer gleichzeitig laufen. Nach 429 oder einer
// 403-Sperrseite der SEC ruht jeder weitere SEC-Abruf der App PAUSE_MS, ohne Umgehung.
object SecTakt {
    const val ABSTAND_MS = 250L
    // Laenger als so lange wartet kein Abruf auf seinen Platz; dahinter scheitert er sofort (der Aufrufer zeigt dann seinen Rueckfall)
    const val MAX_WARTEN_MS = 20_000L
    const val PAUSE_MS = 10 * 60_000L

    const val PAUSIERT = -1L
    const val VOLL = -2L

    class Takt(private val abstandMs: Long = ABSTAND_MS, private val maxWartenMs: Long = MAX_WARTEN_MS) {
        private var naechster = 0L
        private var pauseBis = 0L

        // Wartezeit in Millisekunden bis zum Start des Abrufs (0: sofort), PAUSIERT oder VOLL. Der Platz ist damit vergeben.
        @Synchronized
        fun reservieren(jetzt: Long): Long {
            if (jetzt < pauseBis) return PAUSIERT
            val start = maxOf(jetzt, naechster)
            if (start - jetzt > maxWartenMs) return VOLL
            naechster = start + abstandMs
            return start - jetzt
        }

        // Die SEC hat abgelehnt: alle Abrufe ruhen bis jetzt + dauerMs; die Reihe der wartenden Abrufe beginnt danach neu.
        @Synchronized
        fun ablehnung(jetzt: Long, dauerMs: Long = PAUSE_MS) {
            pauseBis = maxOf(pauseBis, jetzt + dauerMs)
            naechster = 0L
        }

        @Synchronized
        fun pauseBis(): Long = pauseBis

        @Synchronized
        fun zuruecksetzen() { naechster = 0L; pauseBis = 0L }
    }

    val takt = Takt()

    // Antwort der SEC auf zu viele Abrufe: 429, oder 403 mit Sperrseite ("Request Rate Threshold Exceeded", "Undeclared Automated Tool").
    // Eine 403 ohne lesbaren Text gilt als Sperre.
    internal fun istSperre(code: Int, text: String?): Boolean {
        if (code == 429) return true
        if (code != 403) return false
        if (text == null) return true
        val t = text.lowercase()
        return "rate" in t || "automated" in t || "threshold" in t || t.isBlank()
    }

    // Wartet auf den Platz im Takt (blockiert den Abrufthread der Leitung, nie den Hauptthread) und wertet die Antwort aus.
    // Als Netzwerk-Abfang eingebaut: gezaehlt wird jede Anfrage, die wirklich ins Netz geht, auch Umleitungen.
    val abfang = Interceptor { chain ->
        val anfrage = chain.request()
        if (!Browserkennung.istSec(anfrage.url.host)) return@Interceptor chain.proceed(anfrage)
        val warten = takt.reservieren(System.currentTimeMillis())
        if (warten == PAUSIERT) throw SecPause("SEC pausiert")
        if (warten == VOLL) throw SecPause("SEC-Takt voll")
        if (warten > 0) try { Thread.sleep(warten) } catch (e: InterruptedException) { Thread.currentThread().interrupt(); throw java.io.InterruptedIOException("SEC-Takt") }
        val antwort = chain.proceed(anfrage)
        if (antwort.code == 429 || antwort.code == 403) {
            val text = runCatching { antwort.peekBody(2048).string() }.getOrNull()
            if (istSperre(antwort.code, text)) {
                val ra = app.tryfolio.engine.Abrufgedaechtnis.retryAfterMs(antwort.header("Retry-After"))
                takt.ablehnung(System.currentTimeMillis(), maxOf(PAUSE_MS, ra ?: 0L))
            }
        }
        antwort
    }
}

// Abruf an die SEC, den der Takt nicht zulaesst (Pause nach Sperre, Reihe zu lang). Zaehlt nicht als fehlende Verbindung.
class SecPause(text: String) : IOException(text)
