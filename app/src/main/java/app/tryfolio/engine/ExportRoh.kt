package app.tryfolio.engine

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Raw data of a security for the export, independent of language: prices, statements, filings and all fetches are loaded once per
// security and remembered for ten minutes. Image, PDF and report in both languages are built from the same raw data; only
// the texts are built per language. So a German and an English file generated shortly after one another carry the same
// numbers and the same data date (ms). E is the state of the page at the first call (price, profile, news, scale).
class ExportRoh<E>(val ms: Long, val eingang: E) {
    private val werte = HashMap<String, Any?>()
    private val sperre = Mutex()

    // value for the key: loaded the first time, after that the same value is returned
    @Suppress("UNCHECKED_CAST")
    suspend fun <T> je(schluessel: String, laden: suspend () -> T): T {
        sperre.withLock { if (werte.containsKey(schluessel)) return werte[schluessel] as T }
        val v = laden()
        return sperre.withLock {
            if (!werte.containsKey(schluessel)) werte[schluessel] = v
            werte[schluessel] as T
        }
    }
}

// remembers the raw data of the last exported security (ID e.g. symbol and type); jetzt supplies the clock in ms
class ExportRohSpeicher<E>(private val dauerMs: Long = 10 * 60_000L, private val jetzt: () -> Long) {
    private var aktuell: Pair<String, ExportRoh<E>>? = null

    // the remembered raw data as long as it is fresh enough, otherwise new data with the state eingang
    fun fetchOrGet(kennung: String, eingang: E): ExportRoh<E> {
        val t = jetzt()
        val a = aktuell
        if (a != null && a.first == kennung && t - a.second.ms < dauerMs) return a.second
        return ExportRoh(t, eingang).also { aktuell = kennung to it }
    }
}
