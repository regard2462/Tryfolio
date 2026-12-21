package app.tryfolio.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

// Local error log: a ring buffer of the latest errors (at most MAX_EINTRAEGE entries and MAX_BYTES characters) as a
// text file in the app's data folder. Nothing is sent, the error report (Fehlerbericht.kt) reads it only on request.
// Entries are brief and structured: time, area, message. They never contain addresses with path or query, tickers of
// securities, file names or amounts. Repetitions of the same message count up so that a network outage does not
// fill the log. Without a folder (tests, before start) everything stays in memory.
object Fehlerprotokoll {
    const val MAX_EINTRAEGE = 300
    const val MAX_BYTES = 200_000
    const val MAX_MELDUNG = 240
    const val MAX_ABSTURZ = 4_000
    private const val MAX_STAPEL = 18
    private const val RUECKBLICK = 40
    private const val VERZOEGERUNG_MS = 2_000L

    // erst: first occurrence, zeit: last one, anzahl: how often in this time
    data class Eintrag(val erst: Long, val zeit: Long, val bereich: String, val meldung: String, val anzahl: Int = 1)

    private val lock = Any()
    private val eintraege = ArrayList<Eintrag>()
    @Volatile private var datei: File? = null
    private val geplant = AtomicBoolean(false)
    private val hintergrund = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // additional patterns that are removed before writing (stored credentials); the report redacts once more
    @Volatile var geheimnisse: List<String> = emptyList()

    // once per process: read the log of the last run
    fun startUp(ordner: File) {
        synchronized(lock) {
            datei = File(ordner, "fehlerprotokoll.txt")
            val vorher = runCatching { datei?.takeIf { it.isFile }?.readText() }.getOrNull().orEmpty()
            eintraege.clear()
            eintraege += readFrom(vorher)
            trimDown()
        }
    }

    // entries, oldest first
    fun listOfItems(): List<Eintrag> = synchronized(lock) { eintraege.toList() }

    fun clearAll() {
        synchronized(lock) { eintraege.clear() }
        runCatching { datei?.delete() }
    }

    // A caught error. meldung is already brief and free of the person's content (only source, status, class).
    fun reportIt(bereich: String, meldung: String, jetzt: Long = Uhr.nowValue()) {
        val m = Schwaerzung.applyTo(meldung.replace('\n', ' ').replace('\r', ' '), geheimnisse).take(MAX_MELDUNG)
        addLogEntry(Eintrag(jetzt, jetzt, bereich, m), sofort = false)
    }

    // A caught error with exception: only the class, never the text of the exception
    fun logException(bereich: String, was: String, e: Throwable, jetzt: Long = Uhr.nowValue()) {
        reportIt(bereich, was + " " + (e::class.simpleName ?: "Throwable"), jetzt)
    }

    // An exception of a crash, already in text form (class, message, frames of the call chain). The platform builds it from
    // the exception because call chains are named differently per platform.
    class Ursache(val klasse: String, val meldung: String?, val stellen: List<String>)

    // Uncaught crash: class, redacted message and the top frames. Written immediately because the
    // process is about to end.
    fun logCrash(thread: String, ursachen: List<Ursache>, jetzt: Long = Uhr.nowValue()) {
        val text = StringBuilder()
        text.append("thread ").append(thread.take(40)).append('\n')
        ursachen.take(4).forEachIndexed { i, u ->
            text.append(if (i == 0) "" else "caused by ").append(u.klasse)
            val m = Schwaerzung.redactedExceptionMessage(u.meldung, geheimnisse)
            if (m.isNotBlank()) text.append(": ").append(m)
            text.append('\n')
            u.stellen.take(if (i == 0) MAX_STAPEL else 6).forEach { text.append("  ").append(it).append('\n') }
        }
        val m = Schwaerzung.applyTo(text.toString().trimEnd(), geheimnisse).take(MAX_ABSTURZ)
        addLogEntry(Eintrag(jetzt, jetzt, "crash", m), sofort = true)
    }

    private fun addLogEntry(neu: Eintrag, sofort: Boolean) {
        synchronized(lock) {
            // same message in the latest entries: combine, do not append
            val von = (eintraege.size - RUECKBLICK).coerceAtLeast(0)
            val i = (eintraege.size - 1 downTo von).firstOrNull { eintraege[it].bereich == neu.bereich && eintraege[it].meldung == neu.meldung }
            if (i != null) {
                val alt = eintraege.removeAt(i)
                eintraege += alt.copy(zeit = neu.zeit, anzahl = alt.anzahl + 1)
            } else {
                eintraege += neu
            }
            trimDown()
        }
        if (sofort) runCatching { writeOut() } else scheduleRun()
    }

    // oldest entries go first until count and size fit
    private fun trimDown() {
        while (eintraege.size > MAX_EINTRAEGE) eintraege.removeAt(0)
        var groesse = eintraege.sumOf { it.meldung.length + it.bereich.length + 40 }
        while (groesse > MAX_BYTES && eintraege.size > 1) { val e = eintraege.removeAt(0); groesse -= e.meldung.length + e.bereich.length + 40 }
    }

    // writing is batched in the background, never within the call
    private fun scheduleRun() {
        if (datei == null || !geplant.compareAndSet(false, true)) return
        hintergrund.launch {
            delay(VERZOEGERUNG_MS)
            geplant.set(false)
            runCatching { writeOut() }
        }
    }

    internal fun writeOut() {
        val d = datei ?: return
        val text = synchronized(lock) { text(eintraege) }
        d.parentFile?.mkdirs()
        val tmp = File(d.parentFile, d.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(d)) { d.writeText(text); tmp.delete() }
    }

    // file format: one line per entry, fields separated by tab, line break and tab in the message escaped
    internal fun text(liste: List<Eintrag>): String = liste.joinToString("") {
        "${it.erst}\t${it.zeit}\t${it.anzahl}\t${it.bereich}\t${maskSeparators(it.meldung)}\n"
    }

    internal fun readFrom(text: String): List<Eintrag> = text.lineSequence().mapNotNull { z ->
        val f = z.split('\t', limit = 5)
        if (f.size < 5) return@mapNotNull null
        Eintrag(f[0].toLongOrNull() ?: return@mapNotNull null, f[1].toLongOrNull() ?: return@mapNotNull null, f[3], unmaskSeparators(f[4]), f[2].toIntOrNull() ?: 1)
    }.toList()

    private fun maskSeparators(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t").replace("\r", "")

    private fun unmaskSeparators(s: String): String {
        val b = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                b.append(when (s[i + 1]) { 'n' -> '\n'; 't' -> '\t'; else -> s[i + 1] })
                i += 2
            } else { b.append(c); i++ }
        }
        return b.toString()
    }

    // only for tests: reset memory and folder
    internal fun resetState() {
        synchronized(lock) { eintraege.clear() }
        datei = null
        geheimnisse = emptyList()
    }
}
