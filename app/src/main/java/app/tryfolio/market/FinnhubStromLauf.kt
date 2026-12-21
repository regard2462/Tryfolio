package app.tryfolio.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

// Network interface of the live stream. Android and desktop implement it with OkHttp (plattform/LiveStromPlattform.kt), iOS
// and other targets deliver no binding (no stream, the HTTP queries remain).
interface StromAnbindung {
    fun oeffnen(adresse: String, hoerer: StromHoerer): StromVerbindung
}

interface StromVerbindung {
    // false if the connection did not accept the text
    fun senden(text: String): Boolean
    fun schliessen()
}

interface StromHoerer {
    fun offen()
    fun text(text: String)

    // Connection closed: status = HTTP status of the rejected connection (otherwise null), fehler = text of the error (may
    // contain the key, the run masks it)
    fun zu(status: Int?, fehler: String?)
}

// Keeps the connection to Finnhub: opens it only while a key is present, the app is in front and a suitable
// symbol is visible, syncs the subscriptions, throttles the trades and passes them collected to beiHandel (app symbols, price in
// dollars or USDT). On a break reconnects with a growing pause, on 401, 403 and 429 gives up until the key changes
// or the app starts (meldung). The computation core is in FinnhubStrom.
class FinnhubStromLauf(
    private val scope: CoroutineScope,
    private val anbindung: () -> StromAnbindung?,
    private val beiHandel: (List<FinnhubStrom.Handel>) -> Unit,
    private val uhr: () -> Long = System::currentTimeMillis,
) {
    private var schluessel = ""
    private var vordergrund = false
    private var abos = FinnhubStrom.Abos(emptyList(), emptyMap())
    private var lauf: Job? = null
    private var aufgegebenFuer: String? = null
    private var verbindung: StromVerbindung? = null
    private var steht = false
    private var nummer = 0
    private var gesendet: Set<String> = emptySet()
    private val drossel = FinnhubStrom.Drossel()

    // Latest message for the page Zugaenge (NewsRepository.SCHLUESSEL or LIMIT), null without a finding
    @Volatile var meldung: String? = null
        private set

    // Latest error text, without key
    @Volatile var letzterFehler: String? = null
        private set

    // Is the connection currently up?
    val verbunden: Boolean @Synchronized get() = steht

    // New request: key, foreground, visible symbols. Syncs a running connection, starts or ends it.
    @Synchronized
    fun setzen(neuerSchluessel: String, neuerVordergrund: Boolean, neueAbos: FinnhubStrom.Abos) {
        val s = neuerSchluessel.trim()
        val wechsel = s != schluessel
        schluessel = s
        vordergrund = neuerVordergrund
        abos = neueAbos
        if (wechsel) { aufgegebenFuer = null; meldung = null; zuMachen() }
        if (!FinnhubStrom.soll(s, neuerVordergrund, neueAbos) || aufgegebenFuer == s) { zuMachen(); return }
        if (lauf?.isActive != true) { starten(s); return }
        abgleichen()
    }

    @Synchronized
    private fun zuMachen() {
        lauf?.cancel(); lauf = null
        runCatching { verbindung?.schliessen() }
        verbindung = null; steht = false; gesendet = emptySet(); nummer++
        drossel.leeren()
    }

    private fun starten(s: String) {
        val adresse = FinnhubStrom.adresse(s) ?: return
        lauf = scope.launch {
            var versuch = 0
            val ticker = launch {
                while (isActive) { delay(FinnhubStrom.DROSSEL_MS); abgeben() }
            }
            try {
                while (isActive) {
                    val an = anbindung() ?: return@launch
                    val begonnen = uhr()
                    val status = verbinden(an, adresse, s)
                    if (!isActive) return@launch
                    if (FinnhubStrom.aufgeben(status)) {
                        synchronized(this@FinnhubStromLauf) {
                            aufgegebenFuer = s; meldung = FinnhubStrom.meldung(status); steht = false; verbindung = null
                        }
                        return@launch
                    }
                    if (uhr() - begonnen > FinnhubStrom.STABIL_MS) versuch = 0
                    delay(FinnhubStrom.pauseMs(versuch++))
                }
            } finally {
                ticker.cancel()
            }
        }
    }

    // One connection until its end; return value: HTTP status of the rejection or null
    private suspend fun verbinden(an: StromAnbindung, adresse: String, s: String): Int? = suspendCancellableCoroutine { k ->
        val nr = synchronized(this) { ++nummer }
        val hoerer = object : StromHoerer {
            override fun offen() {
                synchronized(this@FinnhubStromLauf) {
                    if (nr != nummer) return
                    steht = true; gesendet = emptySet(); abgleichen()
                }
            }

            override fun text(text: String) {
                if (nr == synchronized(this@FinnhubStromLauf) { nummer }) nachricht(text)
            }

            override fun zu(status: Int?, fehler: String?) {
                synchronized(this@FinnhubStromLauf) {
                    if (nr == nummer) { steht = false; verbindung = null; gesendet = emptySet() }
                }
                if (fehler != null) letzterFehler = FinnhubStrom.maskieren(fehler, s).take(200)
                if (k.isActive) k.resume(status)
            }
        }
        val v = try { an.oeffnen(adresse, hoerer) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            letzterFehler = FinnhubStrom.maskieren(e.message, s).take(200)
            k.resume(null)
            return@suspendCancellableCoroutine
        }
        synchronized(this) { if (nr == nummer) verbindung = v }
        k.invokeOnCancellation { runCatching { v.schliessen() } }
    }

    // Under the lock: adjust the subscriptions of the open connection to the request
    private fun abgleichen() {
        val v = verbindung ?: return
        if (!steht) return
        val (neu, weg) = FinnhubStrom.abgleich(gesendet, abos.anbieter)
        weg.forEach { v.senden(FinnhubStrom.abbestellen(it)) }
        neu.forEach { v.senden(FinnhubStrom.abonnieren(it)) }
        gesendet = abos.anbieter.toSet()
    }

    private fun nachricht(text: String) {
        val n = FinnhubStrom.lesen(text)
        if (n.art != "trade") return
        val zuordnung = synchronized(this) { abos.zuordnung }
        // Per app symbol the latest trade
        for (h in n.handel) {
            val apps = zuordnung[h.symbol] ?: continue
            for (a in apps) drossel.ein(FinnhubStrom.Handel(a, h.preis, h.zeit, h.menge))
        }
    }

    private fun abgeben() {
        val fertig = drossel.ab(uhr())
        if (fertig.isNotEmpty()) runCatching { beiHandel(fertig) }
    }
}
