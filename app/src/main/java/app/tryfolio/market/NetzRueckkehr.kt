package app.tryfolio.market

import app.tryfolio.engine.Runde11
import java.util.concurrent.CopyOnWriteArrayList

// Notification "the network is back". Android reports it via the system's network callback (plattform/NetzBeobachter),
// on desktop and iOS, and as a second route on Android too, the connection watcher reports it when a response arrives again
// after an outage. The listeners (MarketRepository) renew connections, reset error states that came only from the outage
// (not the pauses after 429), and trigger a fetch. Without a preceding outage nothing happens, no fetches arise.
object NetzRueckkehr {
    private val hoerer = CopyOnWriteArrayList<() -> Unit>()
    private val regel = Runde11.Rueckkehr()
    @Volatile private var fehlerstand: () -> Boolean = { false }

    fun addReturnListener(h: () -> Unit, fehler: () -> Boolean = { false }) {
        hoerer.add(h)
        fehlerstand = fehler
    }

    fun removeReturnListener(h: () -> Unit) { hoerer.remove(h) }

    // The network is gone (system callback or watcher)
    fun markLost() = regel.markLost()

    // The network is there (again)
    fun reportIt() {
        if (!regel.reportIt(System.currentTimeMillis(), runCatching { fehlerstand() }.getOrDefault(false))) return
        for (h in hoerer) runCatching { h() }
    }
}
