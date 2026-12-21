package app.tryfolio.market

import okhttp3.Interceptor
import java.io.IOException

// App-wide pacing for all fetches to the SEC (sec.gov, www.sec.gov, data.sec.gov, efts.sec.gov). The SEC allows at most ten requests
// per second per sender and blocks for about ten minutes when exceeded, no matter for which of its hosts. The app therefore keeps
// a single pace for all fetch paths (peer band, metrics, insiders, 8-K, reports): fetch starts are at least ABSTAND_MS
// apart (four per second), no matter how many instances of MarketApi or callers run at the same time. After a 429 or a
// 403 block page from the SEC, every further SEC fetch of the app rests for PAUSE_MS, with no circumvention.
object SecTakt {
    const val ABSTAND_MS = 250L
    // No fetch waits longer than this for its slot; beyond that it fails immediately (the caller then shows its fallback)
    const val MAX_WARTEN_MS = 20_000L
    const val PAUSE_MS = 10 * 60_000L

    const val PAUSIERT = -1L
    const val VOLL = -2L

    class Takt(private val abstandMs: Long = ABSTAND_MS, private val maxWartenMs: Long = MAX_WARTEN_MS) {
        private var naechster = 0L
        private var pauseBis = 0L

        // Waiting time in milliseconds until the fetch starts (0: immediately), PAUSIERT or VOLL. The slot is thereby taken.
        @Synchronized
        fun reserveSlot(jetzt: Long): Long {
            if (jetzt < pauseBis) return PAUSIERT
            val start = maxOf(jetzt, naechster)
            if (start - jetzt > maxWartenMs) return VOLL
            naechster = start + abstandMs
            return start - jetzt
        }

        // The SEC has refused: all fetches rest until now + dauerMs; the queue of waiting fetches then starts anew.
        @Synchronized
        fun rejectionOf(jetzt: Long, dauerMs: Long = PAUSE_MS) {
            pauseBis = maxOf(pauseBis, jetzt + dauerMs)
            naechster = 0L
        }

        @Synchronized
        fun currentPauseEnd(): Long = pauseBis

        @Synchronized
        fun resetState() { naechster = 0L; pauseBis = 0L }
    }

    val takt = Takt()

    // SEC response to too many fetches: 429, or 403 with a block page ("Request Rate Threshold Exceeded", "Undeclared Automated Tool").
    // A 403 without readable text counts as a block.
    internal fun isBlockResponse(code: Int, text: String?): Boolean {
        if (code == 429) return true
        if (code != 403) return false
        if (text == null) return true
        val t = text.lowercase()
        return "rate" in t || "automated" in t || "threshold" in t || t.isBlank()
    }

    // Waits for the slot in the pacing (blocks the connection's fetch thread, never the main thread) and evaluates the response.
    // Installed as a network interceptor: every request that really goes to the network is counted, redirects too.
    val abfang = Interceptor { chain ->
        val anfrage = chain.request()
        if (!Browserkennung.isSecHost(anfrage.url.host)) return@Interceptor chain.proceed(anfrage)
        val warten = takt.reserveSlot(System.currentTimeMillis())
        if (warten == PAUSIERT) throw SecPause("SEC pausiert")
        if (warten == VOLL) throw SecPause("SEC-Takt voll")
        if (warten > 0) try { Thread.sleep(warten) } catch (e: InterruptedException) { Thread.currentThread().interrupt(); throw java.io.InterruptedIOException("SEC-Takt") }
        val antwort = chain.proceed(anfrage)
        if (antwort.code == 429 || antwort.code == 403) {
            val text = runCatching { antwort.peekBody(2048).string() }.getOrNull()
            if (isBlockResponse(antwort.code, text)) {
                val ra = app.tryfolio.engine.Abrufgedaechtnis.retryAfterMs(antwort.header("Retry-After"))
                takt.rejectionOf(System.currentTimeMillis(), maxOf(PAUSE_MS, ra ?: 0L))
            }
        }
        antwort
    }
}

// Fetch to the SEC that the pacing does not allow (pause after a block, queue too long). Does not count as a missing connection.
class SecPause(text: String) : IOException(text)
