package app.tryfolio.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

// Haelt die Verbindung zum Yahoo-Strom (Schalter, ab Werk aus). Sie steht nur, solange der Schalter an ist, die App vorn
// steht und mindestens ein Symbol sichtbar ist. Wechselt der Wunsch, werden Abos nachgezogen; faellt die Verbindung, kommt sie
// mit wachsender Pause wieder (YahooStrom.pauseMs); bei 401, 403 und 429 wird aufgegeben, bis der Schalter aus- und wieder
// eingeschaltet wird. Beim Aus, beim Wechsel in den Hintergrund und beim Aufgeben wird die Verbindung geschlossen und alle
// wartenden Preise verworfen. Netz ueber StromAnbindung (wie FinnhubStromLauf).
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
    // Waehrung des Stroms je App-Symbol (zuletzt gelesen), fuer die Pruefung im Kurs
    private val waehrung = HashMap<String, String>()

    @Volatile var letzterFehler: String? = null
        private set

    val verbunden: Boolean @Synchronized get() = steht

    // Neuer Wunsch: Schalter, Vordergrund, sichtbare Symbole
    @Synchronized
    fun setzen(neuAn: Boolean, neuVordergrund: Boolean, neueAbos: FinnhubStrom.Abos) {
        if (neuAn != an) aufgegeben = false
        an = neuAn; vordergrund = neuVordergrund; abos = neueAbos
        if (!YahooStrom.soll(an, vordergrund, abos) || aufgegeben) { zuMachen(); return }
        if (lauf?.isActive != true) { starten(); return }
        abgleichen()
    }

    @Synchronized
    private fun zuMachen() {
        lauf?.cancel(); lauf = null
        runCatching { verbindung?.schliessen() }
        verbindung = null; steht = false; gesendet = emptySet(); nummer++
        drossel.leeren()
        waehrung.clear()
    }

    private fun starten() {
        lauf = scope.launch {
            var versuch = 0
            val ticker = launch { while (isActive) { delay(YahooStrom.DROSSEL_MS); abgeben() } }
            try {
                while (isActive) {
                    val a = anbindung() ?: return@launch
                    val begonnen = uhr()
                    val status = verbinden(a)
                    if (!isActive) return@launch
                    if (YahooStrom.aufgeben(status)) {
                        synchronized(this@YahooStromLauf) { aufgegeben = true; steht = false; verbindung = null }
                        return@launch
                    }
                    if (uhr() - begonnen > YahooStrom.STABIL_MS) versuch = 0
                    delay(YahooStrom.pauseMs(versuch++))
                }
            } finally {
                ticker.cancel()
            }
        }
    }

    // Eine Verbindung bis zu ihrem Ende; Rueckgabe: HTTP-Status der Ablehnung oder null
    private suspend fun verbinden(a: StromAnbindung): Int? = suspendCancellableCoroutine { k ->
        val nr = synchronized(this) { ++nummer }
        val hoerer = object : StromHoerer {
            override fun offen() {
                synchronized(this@YahooStromLauf) {
                    if (nr != nummer) return
                    steht = true; gesendet = emptySet(); abgleichen()
                }
            }

            override fun text(text: String) {
                if (nr == synchronized(this@YahooStromLauf) { nummer }) nachricht(text)
            }

            override fun zu(status: Int?, fehler: String?) {
                synchronized(this@YahooStromLauf) {
                    if (nr == nummer) { steht = false; verbindung = null; gesendet = emptySet() }
                }
                if (fehler != null) letzterFehler = fehler.take(200)
                if (k.isActive) k.resume(status)
            }
        }
        val v = try { a.oeffnen(YahooStrom.ADRESSE, hoerer) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            letzterFehler = e.message?.take(200)
            k.resume(null)
            return@suspendCancellableCoroutine
        }
        synchronized(this) { if (nr == nummer) verbindung = v }
        k.invokeOnCancellation { runCatching { v.schliessen() } }
    }

    // Unter der Sperre: Abos der offenen Verbindung an den Wunsch anpassen
    private fun abgleichen() {
        val v = verbindung ?: return
        if (!steht) return
        val (neu, weg) = YahooStrom.abgleich(gesendet, abos.anbieter)
        if (weg.isNotEmpty()) v.senden(YahooStrom.abbestellen(weg))
        if (neu.isNotEmpty()) v.senden(YahooStrom.abonnieren(neu))
        gesendet = abos.anbieter.toSet()
    }

    private fun nachricht(text: String) {
        val p = YahooStrom.lesen(text) ?: return
        val apps = synchronized(this) { abos.zuordnung[p.symbol] } ?: return
        for (s in apps) {
            val h = YahooStrom.alsHandel(p, s) ?: continue
            synchronized(this) { waehrung[s] = p.waehrung }
            drossel.ein(h)
        }
    }

    private fun abgeben() {
        val fertig = drossel.ab(uhr())
        if (fertig.isEmpty()) return
        val w = synchronized(this) { HashMap(waehrung) }
        runCatching { beiHandel(fertig, w) }
    }
}
