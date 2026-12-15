package app.tryfolio.engine

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Rohdaten eines Werts fuer den Export, unabhaengig von der Sprache: Kurse, Abschluesse, Meldungen und alle Abrufe werden je
// Wert einmal geladen und zehn Minuten gemerkt. Aus denselben Rohdaten entstehen Bild, PDF und Bericht in beiden Sprachen; nur
// die Texte werden je Sprache gebaut. So tragen eine deutsche und eine englische Datei, kurz nacheinander erzeugt, dieselben
// Zahlen und denselben Stand (ms). E ist der Zustand der Seite beim ersten Aufruf (Kurs, Profil, Nachrichten, Waage).
class ExportRoh<E>(val ms: Long, val eingang: E) {
    private val werte = HashMap<String, Any?>()
    private val sperre = Mutex()

    // Wert zum Schluessel: beim ersten Mal wird geladen, danach kommt derselbe Wert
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

// Merkt die Rohdaten des zuletzt exportierten Werts (Kennung etwa Symbol und Art); jetzt liefert die Uhr in ms
class ExportRohSpeicher<E>(private val dauerMs: Long = 10 * 60_000L, private val jetzt: () -> Long) {
    private var aktuell: Pair<String, ExportRoh<E>>? = null

    // Die gemerkten Rohdaten, solange sie jung genug sind, sonst neue mit dem Zustand eingang
    fun holen(kennung: String, eingang: E): ExportRoh<E> {
        val t = jetzt()
        val a = aktuell
        if (a != null && a.first == kennung && t - a.second.ms < dauerMs) return a.second
        return ExportRoh(t, eingang).also { aktuell = kennung to it }
    }
}
