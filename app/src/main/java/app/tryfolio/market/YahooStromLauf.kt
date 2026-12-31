package app.tryfolio.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

// Keeps the connection to the Yahoo stream (switch, off by default). It exists only as long as the switch is on, the app is in the
// foreground and at least one symbol is visible. If the wish changes, subscriptions are updated; if the connection drops, it comes
// back with a growing pause (YahooStrom.pauseMs); on 401, 403 and 429 it gives up until the switch is switched off and on
// again. On switching off, on going to the background and on giving up, the connection is closed and all
// waiting prices are discarded. Network via StromAnbindung (like FinnhubStromLauf).
class YahooStromLauf(
    private val scope: CoroutineScope,
    private val anbindung: () -> StromAnbindung?,
    private val beiHandel: (List<FinnhubStrom.Handel>, Map<String, String>) -> Unit,
    private val uhr: () -> Long = System::currentTimeMillis,
) {
    private var an = false
    private var vordergrund = false
    private var abos = FinnhubStrom.Abos(emptyList(), emptyMap())
    private var lauf: Job? = null
    private var aufgegeben = false
    private var verbindung: StromVerbindung? = null
    private var steht = false
    private var nummer = 0
    private var gesendet: Set<String> = emptySet()
    private val drossel = FinnhubStrom.Drossel(YahooStrom.DROSSEL_MS)
    // Currency of the stream per app symbol (last read), for the check in the quote
    private val waehrung = HashMap<String, String>()

    @Volatile var letzterFehler: String? = null
        private set

    val verbunden: Boolean @Synchronized get() = steht

    // New wish: switch, foreground, visible symbols
    @Synchronized
    fun setTo(neuAn: Boolean, neuVordergrund: Boolean, neueAbos: FinnhubStrom.Abos) {
        if (neuAn != an) aufgegeben = false
        an = neuAn; vordergrund = neuVordergrund; abos = neueAbos
        if (!YahooStrom.isWanted(an, vordergrund, abos) || aufgegeben) { closeSocket(); return }
        if (lauf?.isActive != true) { startUp(); return }
        reconcile()
    }

    @Synchronized
    private fun closeSocket() {
        lauf?.cancel(); lauf = null
        runCatching { verbindung?.closeIt() }
        verbindung = null; steht = false; gesendet = emptySet(); nummer++
        drossel.clearAll()
        waehrung.clear()
    }

    private fun startUp() {
        lauf = scope.launch {
            var versuch = 0
            val ticker = launch { while (isActive) { delay(YahooStrom.DROSSEL_MS); relinquishStream() } }
            try {
                while (isActive) {
                    val a = anbindung() ?: return@launch
                    val begonnen = uhr()
                    val status = connectStream(a)
                    if (!isActive) return@launch
                    if (YahooStrom.shouldGiveUp(status)) {
                        synchronized(this@YahooStromLauf) { aufgegeben = true; steht = false; verbindung = null }
                        return@launch
                    }
                    if (uhr() - begonnen > YahooStrom.STABIL_MS) versuch = 0
                    delay(YahooStrom.pauseMillisFor(versuch++))
                }
            } finally {
                ticker.cancel()
            }
        }
    }

    // One connection until its end; return value: HTTP status of the rejection or null
    private suspend fun connectStream(a: StromAnbindung): Int? = suspendCancellableCoroutine { k ->
        val nr = synchronized(this) { ++nummer }
        val hoerer = object : StromHoerer {
            override fun openOnes() {
                synchronized(this@YahooStromLauf) {
                    if (nr != nummer) return
                    steht = true; gesendet = emptySet(); reconcile()
                }
            }

            override fun text(text: String) {
                if (nr == synchronized(this@YahooStromLauf) { nummer }) messageFor(text)
            }

            override fun zu(status: Int?, fehler: String?) {
                synchronized(this@YahooStromLauf) {
                    if (nr == nummer) { steht = false; verbindung = null; gesendet = emptySet() }
                }
                if (fehler != null) letzterFehler = fehler.take(200)
                if (k.isActive) k.resume(status)
            }
        }
        val v = try { a.openResource(YahooStrom.ADRESSE, hoerer) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            letzterFehler = e.message?.take(200)
            k.resume(null)
            return@suspendCancellableCoroutine
        }
        synchronized(this) { if (nr == nummer) verbindung = v }
        k.invokeOnCancellation { runCatching { v.closeIt() } }
    }

    // Under the lock: adjust the subscriptions of the open connection to the request
    private fun reconcile() {
        val v = verbindung ?: return
        if (!steht) return
        val (neu, weg) = YahooStrom.matchUp(gesendet, abos.anbieter)
        if (weg.isNotEmpty()) v.sendOut(YahooStrom.unsubscribeMessage(weg))
        if (neu.isNotEmpty()) v.sendOut(YahooStrom.subscribeMessage(neu))
        gesendet = abos.anbieter.toSet()
    }

    private fun messageFor(text: String) {
        val p = YahooStrom.readFrom(text) ?: return
        val apps = synchronized(this) { abos.zuordnung[p.symbol] } ?: return
        for (s in apps) {
            val h = YahooStrom.toTrade(p, s) ?: continue
            synchronized(this) { waehrung[s] = p.waehrung }
            drossel.turnOn(h)
        }
    }

    private fun relinquishStream() {
        val fertig = drossel.ab(uhr())
        if (fertig.isEmpty()) return
        val w = synchronized(this) { HashMap(waehrung) }
        runCatching { beiHandel(fertig, w) }
    }
}
