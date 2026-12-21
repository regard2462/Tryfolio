package app.tryfolio.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

// [0.90] Country sheet: load sources in parallel and deliver every partial result immediately. Before, the sheet waited for the
// slowest of the 23 World Bank series (one fetch for all countries per series, one series at times only answers after 30 to
// 70 seconds or not at all), and all fetches went through the same host gate with three slots. Now everything that
// is there is in the sheet immediately; after FRIST_MS without a response a row marks the slow source.
object LaenderLaden090 {

    // After this time without a complete response the notice about the slow source appears (milliseconds).
    const val FRIST_MS = 4_000L

    enum class Stand { LAEDT, LANGSAM, AUSGEFALLEN, FERTIG }

    // offen: still without a response, ausgefallen: ended without data. No message before the deadline has passed.
    fun stateOf(verstrichenMs: Long, offen: Int, ausgefallen: Int): Stand = when {
        offen > 0 -> if (verstrichenMs >= FRIST_MS) Stand.LANGSAM else Stand.LAEDT
        ausgefallen > 0 -> Stand.AUSGEFALLEN
        else -> Stand.FERTIG
    }

    // Starts all sources at once; fertig(name, ergebnis) comes per source as soon as it responds (null: without data).
    // A cancellation of the coroutine propagates upwards, any other exception counts as a source without data.
    suspend fun <T> collectAll(quellen: List<Pair<String, suspend () -> T?>>, fertig: (String, T?) -> Unit) = coroutineScope {
        for ((name, holen) in quellen) {
            launch {
                val r = try { holen() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                fertig(name, r)
            }
        }
    }
}
