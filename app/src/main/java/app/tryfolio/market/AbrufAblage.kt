package app.tryfolio.market

import app.tryfolio.engine.Abrufgedaechtnis
import app.tryfolio.engine.Uhr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

// Storage of the locks after rejected fetches on the device (rules in engine/Abrufgedaechtnis.kt). Applies to the whole
// app: sources with a bundle (Wikipedia, SEC, FRED, Nasdaq ...), hosts without a source (news feeds) and individual securities.
// Written in batches and in the background, never within the call; without a folder (tests, before start) it stays in memory.
object AbrufAblage : Abrufgedaechtnis.Dienst {
    val speicher = Abrufgedaechtnis.Speicher()
    @Volatile private var datei: StandDatei? = null
    private val gestartet = AtomicBoolean(false)
    private val geplant = AtomicBoolean(false)
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Once per process: read the stored locks of the last run
    fun starten(ordner: File) {
        if (!gestartet.compareAndSet(false, true)) return
        val d = SichereStandDatei(File(ordner, "abrufsperren.txt"))
        datei = d
        runCatching { speicher.laden(d.lesen(), Uhr.jetzt()) }
        // Locks by Wikimedia applied to the earlier identifier. If the identifier changes, this part is dropped once.
        runCatching {
            val merk = File(ordner, "abrufsperren.kennung")
            val kennung = Browserkennung.appKennung()
            if (merk.takeIf { it.exists() }?.readText() != kennung) {
                if (speicher.entfernen(::wikimediaSperre) > 0) ablegen()
                merk.writeText(kennung)
            }
        }
    }

    // Locks concerning Wikimedia: the Wikipedia source, its hosts and the company data per security
    internal fun wikimediaSperre(schluessel: String): Boolean =
        schluessel == MarketApi.WIKI_SPERRE || schluessel.startsWith("firma:") ||
            (schluessel.startsWith("h:") || schluessel.startsWith("u:")) && Browserkennung.istWikimedia(schluessel.substring(2).substringBefore('/'))

    override fun gesperrtBis(schluessel: String): Long = speicher.bis(schluessel, Uhr.jetzt())

    fun gesperrt(schluessel: String): Boolean = speicher.gesperrt(schluessel, Uhr.jetzt())

    override fun ablehnung(schluessel: String, code: Int, retryAfter: String?, mindestMs: Long): Long {
        val s = speicher.ablehnung(schluessel, code, retryAfter, Uhr.jetzt(), mindestMs)
        ablegen()
        return s.bis
    }

    override fun erfolg(schluessel: String) {
        if (speicher.erfolg(schluessel)) ablegen()
    }

    // Lift all locks (reset the counters of the data sources)
    fun zuruecksetzen() {
        speicher.zuruecksetzen()
        ablegen()
    }

    // Write after a short pause, several changes in one step
    private fun ablegen() {
        if (datei == null || !geplant.compareAndSet(false, true)) return
        bereich.launch {
            delay(1_500L)
            geplant.set(false)
            val d = datei ?: return@launch
            runCatching { d.schreiben(speicher.text(Uhr.jetzt())) }
        }
    }
}
