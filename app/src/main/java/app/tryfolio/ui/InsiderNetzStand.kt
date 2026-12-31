package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.AppState
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

// [0.90] The insider data of a stock comes on opening the page first from the device and then from the network. If the page computed with the first data,
// insider line and balance (and with it the thresholds of the valuation by models) jumped when the second arrived: Apple first stood at 0 buyers
// and 1 seller, then at 0 and 8. Now balance and insider line show their placeholder until the network response is there or INSIDER_FRIST_MS
// have elapsed; after that what is on the device applies, and the lines no longer change. Page (Opportunities and risks) and marker of the
// signals call the same function, so that the fetch runs only once per security.
internal const val INSIDER_FRIST_MS = 8_000L

internal object InsiderNetzStand {
    // How long a completed fetch is valid (after that the next opening of the page fetches the data again)
    private const val GUELTIG_MS = 10 * 60_000L

    private val erledigt = ConcurrentHashMap<String, Long>()
    private val sperren = ConcurrentHashMap<String, Mutex>()

    // Is the fetch of this security behind us (network response or deadline), and less than GUELTIG_MS ago?
    fun brokerListReadiness(schluessel: String, jetzt: Long = System.currentTimeMillis()): Boolean =
        erledigt[schluessel]?.let { jetzt - it < GUELTIG_MS } == true

    // Runs the fetch for at most frist milliseconds and afterwards marks it as done, also on error and timeout.
    // A second call for the same security waits for the first (at most the same deadline) and does not fetch again.
    // Returns true if the network response came within the deadline.
    suspend fun backUp(schluessel: String, frist: Long = INSIDER_FRIST_MS, abruf: suspend () -> Unit): Boolean {
        if (brokerListReadiness(schluessel)) return true
        return sperren.getOrPut(schluessel) { Mutex() }.withLock {
            if (brokerListReadiness(schluessel)) return@withLock true
            var fertig = false
            var abgebrochen = false
            try {
                fertig = withTimeoutOrNull(frist) { abruf(); true } == true
            } catch (e: kotlinx.coroutines.CancellationException) {
                // The page was left: the fetch does not count as done
                abgebrochen = true
                throw e
            } catch (_: Exception) {
            } finally {
                if (!abgebrochen) erledigt[schluessel] = System.currentTimeMillis()
            }
            fertig
        }
    }

    // Only for tests
    internal fun forgetAll() { erledigt.clear(); sperren.clear() }
}

// Returns true as soon as the network data of this security's insider filings is there or the deadline expired (aktiv false: immediately).
// Until then balance and insider line show their placeholder; the balance also feeds into the thresholds of the valuation by models,
// therefore none of it computes with the interim state.
@Composable
internal fun rememberInsiderReady(state: AppState, symbol: String, isin: String, usWert: Boolean, euInsider: Boolean, aktiv: Boolean): Boolean {
    val schluessel = symbol + "|" + isin
    var bereit by remember(schluessel, aktiv) { mutableStateOf(!aktiv || InsiderNetzStand.brokerListReadiness(schluessel)) }
    LaunchedEffect(schluessel, aktiv) {
        if (!aktiv || bereit) return@LaunchedEffect
        InsiderNetzStand.backUp(schluessel) { reloadInsiderData(state, symbol, isin, usWert, euInsider) }
        bereit = true
    }
    return bereit
}
