package app.tryfolio.market

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// [0.81] Ein Abruf fuer alle Wartenden (zum Beispiel Cookie und crumb von Yahoo). Wer wartet, bekommt das Ergebnis des Versuchs, der
// gerade lief; schlug er fehl, versucht nicht jeder Wartende der Reihe nach dasselbe noch einmal (bei haengendem Server hiesse das
// Anzahl Wartende mal Zeitlimit). Wird der holende Aufruf abgebrochen, ist die Sperre frei und der naechste holt selbst. Ein Aufruf, der
// nach einem fehlgeschlagenen Versuch kommt, versucht es neu.
internal class EinmalHolen<T : Any>(private val holen: suspend () -> T?) {
    private val sperre = Mutex()
    @Volatile var wert: T? = null
        private set
    // Zaehlt abgeschlossene Versuche (mit oder ohne Ergebnis), abgebrochene nicht
    @Volatile private var versuche = 0

    suspend fun hole(): T? {
        wert?.let { return it }
        val vorher = versuche
        return sperre.withLock {
            wert?.let { return@withLock it }
            // Ein Versuch ist abgeschlossen, waehrend dieser Aufruf wartete, und hat nichts gebracht: Ergebnis teilen
            if (versuche != vorher) return@withLock null
            val neu = holen()
            wert = neu
            versuche++
            neu
        }
    }

    // Wert vergessen, aber nur, wenn er noch der ist, mit dem es nicht ging; ein inzwischen neu geholter bleibt.
    fun verwerfen(gesehen: T?) {
        if (wert == gesehen) wert = null
    }
}
