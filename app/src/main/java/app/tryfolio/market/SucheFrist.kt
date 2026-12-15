package app.tryfolio.market

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withTimeoutOrNull

// Zusatzsuchen neben Yahoo (etwa die Moskauer Boerse): Sie ergaenzen nur, die Suche wartet nicht auf sie. Alles zusammen hoechstens
// EXTERN_MS nach dem Start. Hat Yahoo schon Treffer, bekommen die Zusatzsuchen danach nur noch GNADE_MS, damit die Liste sofort steht.
internal object SucheFrist {
    const val EXTERN_MS = 4_000L
    const val GNADE_MS = 1_500L

    // vergangenMs: Zeit seit dem Start der Suche; hauptDa: Yahoo hat Treffer geliefert. Liefert, was bis dahin da ist; die Zusatzsuche
    // wird danach abgebrochen (der Abruf endet mit ihr).
    suspend fun <T> abwarten(zusatz: Deferred<List<T>>, hauptDa: Boolean, vergangenMs: Long, externMs: Long = EXTERN_MS, gnadeMs: Long = GNADE_MS): List<T> {
        val rest = if (hauptDa) minOf(gnadeMs, externMs - vergangenMs) else externMs - vergangenMs
        val r = if (rest <= 0) (if (zusatz.isCompleted) zusatz.await() else null) else withTimeoutOrNull(rest) { zusatz.await() }
        if (!zusatz.isCompleted) zusatz.cancel()
        return r.orEmpty()
    }
}
