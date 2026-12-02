package app.tryfolio.market

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.coroutineContext

// [0.81] Vorrang fuer Kurs und Chart der geoeffneten Seite. Beim Oeffnen einer Wertpapierseite starten gleichzeitig Kurs, Chart und rund
// ein Dutzend Nebenabrufe (Kennzahlen, Nachrichten, Schwankung, Dividenden). OkHttp laesst je Host nur fuenf Anfragen gleichzeitig zu, der
// Rest steht in der Warteschlange, ohne Vorrang. Wer mit diesem Element im Kontext laeuft, geht an der Schleuse vorbei; alle anderen
// Abrufe an denselben Host belegen hoechstens NEBEN Plaetze. So bleiben immer Plaetze fuer Kurs und Chart frei. Die Zahl der
// Abrufe und die Pausen je Quelle aendern sich nicht.
class AbrufVorrang : AbstractCoroutineContextElement(AbrufVorrang) {
    companion object Key : CoroutineContext.Key<AbrufVorrang>
}

// Gemeinsame Marke: withContext(AbrufVorrangMarke) { ... }
val AbrufVorrangMarke: CoroutineContext = AbrufVorrang()

// Nebenabrufe je Host begrenzt, Abrufe mit Vorrang laufen frei. Reine Kotlin-Klasse (kein OkHttp, damit auch die iOS-Fassung sie nutzt).
internal class HostSchleuse(private val neben: Int = NEBEN) {
    private val tore = ConcurrentHashMap<String, Semaphore>()

    // Hoechste Zahl gleichzeitiger Nebenabrufe je Host seit Beginn (fuer den Test)
    private val laeuft = ConcurrentHashMap<String, Int>()
    private val spitzen = ConcurrentHashMap<String, Int>()

    fun spitze(host: String): Int = spitzen[host] ?: 0

    suspend fun <T> durch(host: String, abruf: suspend () -> T): T {
        if (coroutineContext[AbrufVorrang] != null) return abruf()
        val tor = tore.computeIfAbsent(host) { Semaphore(neben) }
        return tor.withPermit {
            val n = laeuft.merge(host, 1) { a, b -> a + b } ?: 1
            spitzen.merge(host, n) { a, b -> maxOf(a, b) }
            try { abruf() } finally { laeuft.merge(host, -1) { a, b -> a + b } }
        }
    }

    companion object {
        // Fuenf Plaetze je Host hat OkHttp; zwei bleiben fuer Kurs und Chart
        const val NEBEN = 3
    }
}

// Ein Abruf je Schluessel: Wer denselben Abruf anfordert, solange er laeuft, bekommt dessen Ergebnis (zum Beispiel Schwankung und
// historische Schwankung, die beide dieselbe Jahresreihe holen). Der Abruf laeuft im Bereich des Repositorys weiter, auch wenn ein
// Wartender abbricht; er behaelt den Vorrang des ersten Anfordernden.
internal class GeteilteAbrufe<K : Any, V>(private val bereich: CoroutineScope) {
    private val laufend = ConcurrentHashMap<K, Deferred<V>>()

    private val zaehler = java.util.concurrent.atomic.AtomicInteger()

    // Zahl der tatsaechlich gestarteten Abrufe (fuer den Test)
    val gestartet: Int get() = zaehler.get()

    suspend fun holen(schluessel: K, abruf: suspend () -> V): V {
        val kontext = if (coroutineContext[AbrufVorrang] != null) AbrufVorrangMarke else EmptyCoroutineContext
        var neu = false
        val d = laufend.computeIfAbsent(schluessel) {
            neu = true
            bereich.async(kontext, start = CoroutineStart.LAZY) { abruf() }
        }
        if (neu) {
            zaehler.incrementAndGet()
            d.invokeOnCompletion { laufend.remove(schluessel, d) }
            d.start()
        }
        return d.await()
    }
}
