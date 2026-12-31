package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

// Permanent cache on the device (Version 0.76): per key a text with fetch time. It only bridges
// the waiting time after opening; the fetch itself still happens according to the previous intervals (StandRegel).
interface StandDatei {
    // null if the file does not exist or cannot be read
    fun readFrom(): String?
    fun writeOut(text: String)
}

// File in the storage folder; written via SichereDatei, so never half finished.
class SichereStandDatei(private val datei: File) : StandDatei {
    override fun readFrom(): String? = runCatching { SichereDatei(datei).readFrom().toString(Charsets.UTF_8) }.getOrNull()
    override fun writeOut(text: String) { SichereDatei(datei).writeOut(text.toByteArray(Charsets.UTF_8)) }
}

// Keys and values in several files (by hash of the key), per file at most maxZeichen characters and
// maxEintraege entries; if one is full, the oldest entries of that file are dropped. One line per entry:
// key, fetch time and value (single-line text), separated by tabs. A damaged line is dropped
// on its own, an unreadable file counts as empty. Writing happens only on backUp(), which the caller invokes in the background.
class StandSpeicher(
    dateien: List<StandDatei>,
    private val maxZeichen: Int = 800_000,
    private val maxEintraege: Int = 40,
    private val jetzt: () -> Long = { System.currentTimeMillis() },
) {
    data class Eintrag(val t: Long, val wert: String)

    private class Teil(val datei: StandDatei) {
        var karte: MutableMap<String, Eintrag>? = null
        var geaendert = false
    }

    private val teile = dateien.map { Teil(it) }

    init { require(teile.isNotEmpty()) }

    private fun partOf(key: String): Teil = teile[(key.hashCode() and Int.MAX_VALUE) % teile.size]

    private fun cardOf(t: Teil): MutableMap<String, Eintrag> = t.karte ?: parseSurveys(runCatching { t.datei.readFrom() }.getOrNull()).also { t.karte = it }

    private fun parseSurveys(text: String?): MutableMap<String, Eintrag> {
        val m = mutableMapOf<String, Eintrag>()
        if (text.isNullOrEmpty()) return m
        for (zeile in text.split('\n')) {
            val teile = zeile.split('\t', limit = 3)
            if (teile.size != 3 || teile[0].isBlank()) continue
            val t = teile[1].toLongOrNull() ?: continue
            if (teile[2].isEmpty()) continue
            m[teile[0]] = Eintrag(t, teile[2])
        }
        return m
    }

    private fun fitsOneLine(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    @Synchronized
    fun readFrom(key: String): Eintrag? = cardOf(partOf(key))[fitsOneLine(key)]

    @Synchronized
    fun writeOut(key: String, wert: String, t: Long = jetzt()) {
        if (wert.isEmpty()) return
        val te = partOf(key)
        val m = cardOf(te)
        m[fitsOneLine(key)] = Eintrag(t, fitsOneLine(wert))
        evictOldEntries(m)
        te.geaendert = true
    }

    @Synchronized
    fun removeEntry(key: String) {
        val te = partOf(key)
        if (cardOf(te).remove(fitsOneLine(key)) != null) te.geaendert = true
    }

    // All entries (for lists such as the stored prices)
    @Synchronized
    fun allOf(): Map<String, Eintrag> = teile.flatMap { cardOf(it).entries }.associate { it.key to it.value }

    private fun sizeFor(m: Map<String, Eintrag>) = m.entries.sumOf { it.key.length + it.value.wert.length + 24 }

    private fun evictOldEntries(m: MutableMap<String, Eintrag>) {
        if (m.size <= maxEintraege && sizeFor(m) <= maxZeichen) return
        val nachAlter = m.entries.sortedBy { it.value.t }.map { it.key }
        var i = 0
        // Keep the newest entry, even if it alone would be too large
        while (i < nachAlter.size - 1 && (m.size > maxEintraege || sizeFor(m) > maxZeichen)) m.remove(nachAlter[i++])
    }

    // Characters of all entries (rough file size)
    @Synchronized
    fun signsOf(): Int = teile.sumOf { sizeFor(cardOf(it)) }

    @Synchronized
    fun listEntries(): Int = teile.sumOf { cardOf(it).size }

    @Synchronized
    fun openOnes(): Boolean = teile.any { it.geaendert }

    // Write changed files; returns the number of files written. An error leaves the file open for the
    // next attempt.
    fun backUp(): Int {
        var n = 0
        for (te in teile) {
            val text = synchronized(this) {
                if (!te.geaendert) null
                else {
                    te.geaendert = false
                    cardOf(te).entries.joinToString("\n") { "${it.key}\t${it.value.t}\t${it.value.wert}" }
                }
            } ?: continue
            try {
                te.datei.writeOut(text)
                n++
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                synchronized(this) { te.geaendert = true }
            }
        }
        return n
    }
}

// Rules for the stored state. It never replaces the fetch: first it is shown, then the new response goes over it.
object StandRegel {
    // wert belongs to the time abgerufen; frisch = within the interval, i.e. valid anyway
    class Gespeichert<T>(val wert: T, val abgerufen: Long, val frisch: Boolean)

    // What the page shows: wert (null = nothing there), abgerufen (time of the value), alt = stored state outside the
    // interval (mark with the time), laedt = fetch still running
    class Anzeige<T>(val wert: T?, val abgerufen: Long, val alt: Boolean, val laedt: Boolean)

    // A value counts as fresh only within its interval; with a clock that was set back (age below zero) never.
    fun freshOne(abgerufen: Long, fristMs: Long, jetzt: Long): Boolean = jetzt - abgerufen in 0 until fristMs

    // Time of day if the state is from today, otherwise date with time.
    fun captionFor(abgerufen: Long, jetzt: Long, zeit: (Long) -> String, datumZeit: (Long) -> String, tag: (Long) -> String): String =
        if (tag(abgerufen) == tag(jetzt)) zeit(abgerufen) else datumZeit(abgerufen)

    // Report the stored state immediately, then fetch and report the response. Without a response (null) the state stays
    // visible, now marked as old; without a state nothing remains. Cancellation of the coroutine is not swallowed.
    suspend fun <T> loadFrom(gespeichert: Gespeichert<T>?, jetzt: () -> Long, abruf: suspend () -> T?, ausgabe: (Anzeige<T>) -> Unit) {
        ausgabe(
            if (gespeichert != null) Anzeige(gespeichert.wert, gespeichert.abgerufen, alt = !gespeichert.frisch, laedt = true)
            else Anzeige(null, 0L, alt = false, laedt = true),
        )
        val neu = try { abruf() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        ausgabe(
            if (neu != null) Anzeige(neu, jetzt(), alt = false, laedt = false)
            else Anzeige(gespeichert?.wert, gespeichert?.abgerufen ?: 0L, alt = gespeichert != null, laedt = false),
        )
    }
}

// Price series as text with parallel number lists (smaller than a list of objects).
object SerieCodec {
    @Serializable
    private class Dto(
        val s: Long, val e: Long, val t: List<Long>, val o: List<Double>, val h: List<Double>,
        val l: List<Double>, val c: List<Double>, val v: List<Double>, val p: String = "",
    )

    private val json = Json { allowSpecialFloatingPointValues = true; ignoreUnknownKeys = true }

    fun encodeText(s: Series): String {
        val k = s.candles
        return json.encodeToString(Dto(s.dayStart, s.dayEnd, k.map { it.t }, k.map { it.open }, k.map { it.high }, k.map { it.low }, k.map { it.close }, k.map { it.volume }, s.platz))
    }

    // null for unreadable text or lists of unequal length
    fun readFrom(text: String): Series? {
        val d = runCatching { json.decodeFromString<Dto>(text) }.getOrNull() ?: return null
        val n = d.t.size
        if (d.o.size != n || d.h.size != n || d.l.size != n || d.c.size != n || d.v.size != n) return null
        return Series(List(n) { Candle(d.t[it], d.o[it], d.h[it], d.l[it], d.c[it], d.v[it]) }, d.s, d.e, d.p)
    }
}
