package app.tryfolio.engine

import kotlin.math.abs

// [0912, item 31] Version states: earlier state of a value (price target, probability on the prediction market, macro value) from
// a small local store, so that a row can show "vor 27 Tagen 1,92 $" (27 days ago $1,92) or "revidiert von 2,1 % auf 1,8 %" (revised from 2,1 % to 1,8 %).
// Pure calculation without network and without file. Per key at most one state per day, older than MAX_TAGE is dropped.
// For macro values the key contains the observation period (series and month or year), otherwise a new
// monthly value would count as a revision.
object Versionsstaende {

    // Days since 1970 (UTC) and value
    class Stand(val tag: Long, val wert: Double)

    const val MAX_TAGE = 400L
    const val MAX_SCHLUESSEL = 600

    // Review: a state that is at least MIN_TAGE and at most MAX_RUECK days old, closest to ZIEL_TAGE.
    const val ZIEL_TAGE = 30L
    const val MIN_TAGE = 21L
    const val MAX_RUECK = 45L

    private const val TAG_MS = 86_400_000L

    fun dayFrom(ms: Long): Long = Math.floorDiv(ms, TAG_MS)

    // Record a new state: on the same day it replaces the old one, whatever is older than MAX_TAGE is dropped. Non-finite
    // values are not recorded. The list stays ascending by day.
    fun capture(liste: List<Stand>, tag: Long, wert: Double): List<Stand> {
        if (!wert.isFinite()) return liste
        val rest = liste.filter { it.tag != tag && it.tag >= tag - MAX_TAGE }
        return (rest + Stand(tag, wert)).sortedBy { it.tag }
    }

    // Did aufnehmen change anything (new day or different value on the same day)?
    fun hasChanged(liste: List<Stand>, tag: Long, wert: Double): Boolean {
        if (!wert.isFinite()) return false
        val heute = liste.firstOrNull { it.tag == tag }
        return heute == null || heute.wert != wert || liste.any { it.tag < tag - MAX_TAGE }
    }

    // State closest to zielTage relative to today, but at least minTage and at most maxTage old.
    fun lookBack(liste: List<Stand>, heute: Long, zielTage: Long = ZIEL_TAGE, minTage: Long = MIN_TAGE, maxTage: Long = MAX_RUECK): Stand? =
        liste.filter { heute - it.tag in minTage..maxTage }.minByOrNull { abs((heute - it.tag) - zielTage) }

    // Row "vor n Tagen" (n days ago): age in days and value; null if there is no suitable state or the shown value
    // (after the rounding of the display) is the same as today. gezeigt formats a value into the display text.
    class Rueck(val tage: Long, val wert: Double, val text: String)

    fun lookbackLine(liste: List<Stand>, heute: Long, jetzt: Double, gezeigt: (Double) -> String): Rueck? {
        if (!jetzt.isFinite()) return null
        val s = lookBack(liste, heute) ?: return null
        val alt = gezeigt(s.wert)
        if (alt == gezeigt(jetzt)) return null
        return Rueck(heute - s.tag, s.wert, alt)
    }

    // Revision: the value before the last change against the newest, if the display text differs.
    // Searched backwards is the latest state whose display differs from that of the newest.
    class Revision(val von: String, val auf: String, val tage: Long)

    fun revisionPercent(liste: List<Stand>, heute: Long, gezeigt: (Double) -> String): Revision? {
        val neu = liste.lastOrNull() ?: return null
        val zeigtNeu = gezeigt(neu.wert)
        val vorher = liste.dropLast(1).lastOrNull { gezeigt(it.wert) != zeigtNeu } ?: return null
        return Revision(gezeigt(vorher.wert), zeigtNeu, (heute - vorher.tag).coerceAtLeast(0L))
    }

    // Key of a macro value with observation period, e.g. makro("fred", "GDPC1", "2026-07")
    fun macroOf(quelle: String, reihe: String, zeitraum: String): String = "mk:$quelle:$reihe:$zeitraum"

    // Storage as text: per line key, tab, then "tag:wert" separated by commas. Keys contain neither tab nor line break.
    fun encodeText(m: Map<String, List<Stand>>): String = buildString {
        for ((k, l) in m) {
            if (l.isEmpty() || k.any { it == '\t' || it == '\n' || it == '\r' }) continue
            append(k).append('\t').append(l.joinToString(",") { "${it.tag}:${it.wert}" }).append('\n')
        }
    }

    fun decodeText(text: String): Map<String, List<Stand>> {
        val aus = LinkedHashMap<String, List<Stand>>()
        for (zeile in text.split('\n')) {
            val i = zeile.indexOf('\t')
            if (i <= 0) continue
            val liste = zeile.substring(i + 1).split(',').mapNotNull { p ->
                val j = p.indexOf(':')
                if (j <= 0) return@mapNotNull null
                val t = p.substring(0, j).toLongOrNull() ?: return@mapNotNull null
                val w = p.substring(j + 1).toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
                Stand(t, w)
            }.sortedBy { it.tag }
            if (liste.isNotEmpty()) aus[zeile.substring(0, i)] = liste
        }
        return aus
    }

    // With more than MAX_SCHLUESSEL keys those with the oldest last state are dropped.
    fun clampValue(m: Map<String, List<Stand>>, heute: Long): Map<String, List<Stand>> {
        val frisch = m.mapValues { (_, l) -> l.filter { it.tag >= heute - MAX_TAGE } }.filterValues { it.isNotEmpty() }
        if (frisch.size <= MAX_SCHLUESSEL) return frisch
        return frisch.entries.sortedByDescending { it.value.last().tag }.take(MAX_SCHLUESSEL).associate { it.key to it.value }
    }
}
