package app.tryfolio.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

// Lokales Fehlerprotokoll: ein Ringpuffer der letzten Fehler (hoechstens MAX_EINTRAEGE Eintraege und MAX_BYTES Zeichen) als
// Textdatei im Datenordner der App. Es wird nichts gesendet, der Fehlerbericht (Fehlerbericht.kt) liest es nur auf Wunsch.
// Eintraege sind knapp und gegliedert: Zeit, Bereich, Meldung. Nie stehen darin Adressen mit Pfad oder Abfrage, Kurzel von
// Werten, Dateinamen oder Betraege. Wiederholungen derselben Meldung zaehlen hoch, damit ein Ausfall des Netzes das Protokoll
// nicht fuellt. Ohne Ordner (Tests, vor dem Start) bleibt alles im Speicher.
object Fehlerprotokoll {
    const val MAX_EINTRAEGE = 300
    const val MAX_BYTES = 200_000
    const val MAX_MELDUNG = 240
    const val MAX_ABSTURZ = 4_000
    private const val MAX_STAPEL = 18
    private const val RUECKBLICK = 40
    private const val VERZOEGERUNG_MS = 2_000L

    // erst: erstes Auftreten, zeit: letztes, anzahl: wie oft in dieser Zeit
    data class Eintrag(val erst: Long, val zeit: Long, val bereich: String, val meldung: String, val anzahl: Int = 1)

    private val lock = Any()
    private val eintraege = ArrayList<Eintrag>()
    @Volatile private var datei: File? = null
    private val geplant = AtomicBoolean(false)
    private val hintergrund = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Zusaetzliche Muster, die vor dem Schreiben herausfallen (gespeicherte Zugaenge); der Bericht schwaerzt noch einmal
    @Volatile var geheimnisse: List<String> = emptyList()

    // Einmal je Prozess: das Protokoll des letzten Laufs lesen
    fun starten(ordner: File) {
        synchronized(lock) {
            datei = File(ordner, "fehlerprotokoll.txt")
            val vorher = runCatching { datei?.takeIf { it.isFile }?.readText() }.getOrNull().orEmpty()
            eintraege.clear()
            eintraege += lesen(vorher)
            kuerzen()
        }
    }

    // Eintraege, aelteste zuerst
    fun liste(): List<Eintrag> = synchronized(lock) { eintraege.toList() }

    fun leeren() {
        synchronized(lock) { eintraege.clear() }
        runCatching { datei?.delete() }
    }

    // Ein abgefangener Fehler. meldung ist schon knapp und ohne Inhalte der Person (nur Quelle, Status, Klasse).
    fun melden(bereich: String, meldung: String, jetzt: Long = Uhr.jetzt()) {
        val m = Schwaerzung.anwenden(meldung.replace('\n', ' ').replace('\r', ' '), geheimnisse).take(MAX_MELDUNG)
        hinzufuegen(Eintrag(jetzt, jetzt, bereich, m), sofort = false)
    }

    // Ein abgefangener Fehler mit Ausnahme: nur die Klasse, nie der Text der Ausnahme
    fun ausnahme(bereich: String, was: String, e: Throwable, jetzt: Long = Uhr.jetzt()) {
        melden(bereich, was + " " + (e::class.simpleName ?: "Throwable"), jetzt)
    }

    // Eine Ausnahme eines Absturzes, schon in Textform (Klasse, Meldung, Stellen der Aufrufkette). Die Plattform baut sie aus
    // der Ausnahme, weil Aufrufketten je Plattform anders heissen.
    class Ursache(val klasse: String, val meldung: String?, val stellen: List<String>)

    // Nicht abgefangener Absturz: Klasse, geschwaerzte Meldung und die obersten Stellen. Wird sofort geschrieben, weil der
    // Prozess gleich endet.
    fun absturz(thread: String, ursachen: List<Ursache>, jetzt: Long = Uhr.jetzt()) {
        val text = StringBuilder()
        text.append("thread ").append(thread.take(40)).append('\n')
        ursachen.take(4).forEachIndexed { i, u ->
            text.append(if (i == 0) "" else "caused by ").append(u.klasse)
            val m = Schwaerzung.ausnahmeMeldung(u.meldung, geheimnisse)
            if (m.isNotBlank()) text.append(": ").append(m)
            text.append('\n')
            u.stellen.take(if (i == 0) MAX_STAPEL else 6).forEach { text.append("  ").append(it).append('\n') }
        }
        val m = Schwaerzung.anwenden(text.toString().trimEnd(), geheimnisse).take(MAX_ABSTURZ)
        hinzufuegen(Eintrag(jetzt, jetzt, "crash", m), sofort = true)
    }

    private fun hinzufuegen(neu: Eintrag, sofort: Boolean) {
        synchronized(lock) {
            // Dieselbe Meldung in den letzten Eintraegen: zusammenfassen, nicht anhaengen
            val von = (eintraege.size - RUECKBLICK).coerceAtLeast(0)
            val i = (eintraege.size - 1 downTo von).firstOrNull { eintraege[it].bereich == neu.bereich && eintraege[it].meldung == neu.meldung }
            if (i != null) {
                val alt = eintraege.removeAt(i)
                eintraege += alt.copy(zeit = neu.zeit, anzahl = alt.anzahl + 1)
            } else {
                eintraege += neu
            }
            kuerzen()
        }
        if (sofort) runCatching { schreiben() } else planen()
    }

    // Aelteste Eintraege zuerst weg, bis Anzahl und Groesse passen
    private fun kuerzen() {
        while (eintraege.size > MAX_EINTRAEGE) eintraege.removeAt(0)
        var groesse = eintraege.sumOf { it.meldung.length + it.bereich.length + 40 }
        while (groesse > MAX_BYTES && eintraege.size > 1) { val e = eintraege.removeAt(0); groesse -= e.meldung.length + e.bereich.length + 40 }
    }

    // Schreiben gebuendelt im Hintergrund, nie im Aufruf
    private fun planen() {
        if (datei == null || !geplant.compareAndSet(false, true)) return
        hintergrund.launch {
            delay(VERZOEGERUNG_MS)
            geplant.set(false)
            runCatching { schreiben() }
        }
    }

    internal fun schreiben() {
        val d = datei ?: return
        val text = synchronized(lock) { text(eintraege) }
        d.parentFile?.mkdirs()
        val tmp = File(d.parentFile, d.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(d)) { d.writeText(text); tmp.delete() }
    }

    // Dateiformat: eine Zeile je Eintrag, Felder durch Tabulator, Zeilenumbruch und Tabulator in der Meldung maskiert
    internal fun text(liste: List<Eintrag>): String = liste.joinToString("") {
        "${it.erst}\t${it.zeit}\t${it.anzahl}\t${it.bereich}\t${maskieren(it.meldung)}\n"
    }

    internal fun lesen(text: String): List<Eintrag> = text.lineSequence().mapNotNull { z ->
        val f = z.split('\t', limit = 5)
        if (f.size < 5) return@mapNotNull null
        Eintrag(f[0].toLongOrNull() ?: return@mapNotNull null, f[1].toLongOrNull() ?: return@mapNotNull null, f[3], entmaskieren(f[4]), f[2].toIntOrNull() ?: 1)
    }.toList()

    private fun maskieren(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t").replace("\r", "")

    private fun entmaskieren(s: String): String {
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

    // Nur fuer Tests: Speicher und Ordner zuruecksetzen
    internal fun zuruecksetzen() {
        synchronized(lock) { eintraege.clear() }
        datei = null
        geheimnisse = emptyList()
    }
}
