package app.tryfolio.engine

import kotlin.math.abs

// [0912, Punkt 31] Versionsstaende: frueherer Stand eines Werts (Kursziel, Wahrscheinlichkeit am Prognosemarkt, Makrowert) aus
// einer kleinen lokalen Ablage, damit eine Zeile "vor 27 Tagen 1,92 $" oder "revidiert von 2,1 % auf 1,8 %" zeigen kann.
// Reine Rechnung ohne Netz und ohne Datei. Je Schluessel hoechstens ein Stand je Tag, aelter als MAX_TAGE faellt weg.
// Der Schluessel enthaelt bei Makrowerten den Beobachtungszeitraum (Reihe und Monat oder Jahr), sonst gaelte ein neuer
// Monatswert als Revision.
object Versionsstaende {

    // Tage seit 1970 (UTC) und Wert
    class Stand(val tag: Long, val wert: Double)

    const val MAX_TAGE = 400L
    const val MAX_SCHLUESSEL = 600

    // Rueckblick: ein Stand, der mindestens MIN_TAGE und hoechstens MAX_RUECK Tage alt ist, am naechsten an ZIEL_TAGE.
    const val ZIEL_TAGE = 30L
    const val MIN_TAGE = 21L
    const val MAX_RUECK = 45L

    private const val TAG_MS = 86_400_000L

    fun tagVon(ms: Long): Long = Math.floorDiv(ms, TAG_MS)

    // Neuen Stand aufnehmen: am selben Tag ersetzt er den alten, was aelter als MAX_TAGE ist, faellt weg. Nicht endliche
    // Werte werden nicht aufgenommen. Die Liste bleibt nach Tag aufsteigend.
    fun aufnehmen(liste: List<Stand>, tag: Long, wert: Double): List<Stand> {
        if (!wert.isFinite()) return liste
        val rest = liste.filter { it.tag != tag && it.tag >= tag - MAX_TAGE }
        return (rest + Stand(tag, wert)).sortedBy { it.tag }
    }

    // Hat sich durch aufnehmen etwas geaendert (neuer Tag oder anderer Wert am selben Tag)?
    fun geaendert(liste: List<Stand>, tag: Long, wert: Double): Boolean {
        if (!wert.isFinite()) return false
        val heute = liste.firstOrNull { it.tag == tag }
        return heute == null || heute.wert != wert || liste.any { it.tag < tag - MAX_TAGE }
    }

    // Stand, der gegen heute am naechsten bei zielTage liegt, aber mindestens minTage und hoechstens maxTage alt ist.
    fun rueckblick(liste: List<Stand>, heute: Long, zielTage: Long = ZIEL_TAGE, minTage: Long = MIN_TAGE, maxTage: Long = MAX_RUECK): Stand? =
        liste.filter { heute - it.tag in minTage..maxTage }.minByOrNull { abs((heute - it.tag) - zielTage) }

    // Zeile "vor n Tagen": Alter in Tagen und Wert; null, wenn es keinen passenden Stand gibt oder der gezeigte Wert
    // (nach der Rundung der Anzeige) derselbe wie heute ist. gezeigt formt einen Wert in den Anzeigetext.
    class Rueck(val tage: Long, val wert: Double, val text: String)

    fun rueckZeile(liste: List<Stand>, heute: Long, jetzt: Double, gezeigt: (Double) -> String): Rueck? {
        if (!jetzt.isFinite()) return null
        val s = rueckblick(liste, heute) ?: return null
        val alt = gezeigt(s.wert)
        if (alt == gezeigt(jetzt)) return null
        return Rueck(heute - s.tag, s.wert, alt)
    }

    // Revision: der Wert vor der letzten Aenderung gegen den neuesten, wenn sich der Anzeigetext unterscheidet.
    // Gesucht wird ruecklaufend der juengste Stand, dessen Anzeige von der des neuesten abweicht.
    class Revision(val von: String, val auf: String, val tage: Long)

    fun revision(liste: List<Stand>, heute: Long, gezeigt: (Double) -> String): Revision? {
        val neu = liste.lastOrNull() ?: return null
        val zeigtNeu = gezeigt(neu.wert)
        val vorher = liste.dropLast(1).lastOrNull { gezeigt(it.wert) != zeigtNeu } ?: return null
        return Revision(gezeigt(vorher.wert), zeigtNeu, (heute - vorher.tag).coerceAtLeast(0L))
    }

    // Schluessel eines Makrowerts mit Beobachtungszeitraum, z. B. makro("fred", "GDPC1", "2026-07")
    fun makro(quelle: String, reihe: String, zeitraum: String): String = "mk:$quelle:$reihe:$zeitraum"

    // Ablage als Text: je Zeile Schluessel, Tab, dann "tag:wert" mit Komma getrennt. Schluessel enthalten weder Tab noch Zeilenumbruch.
    fun kodieren(m: Map<String, List<Stand>>): String = buildString {
        for ((k, l) in m) {
            if (l.isEmpty() || k.any { it == '\t' || it == '\n' || it == '\r' }) continue
            append(k).append('\t').append(l.joinToString(",") { "${it.tag}:${it.wert}" }).append('\n')
        }
    }

    fun dekodieren(text: String): Map<String, List<Stand>> {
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

    // Bei mehr als MAX_SCHLUESSEL Schluesseln fallen die mit dem aeltesten letzten Stand weg.
    fun begrenzen(m: Map<String, List<Stand>>, heute: Long): Map<String, List<Stand>> {
        val frisch = m.mapValues { (_, l) -> l.filter { it.tag >= heute - MAX_TAGE } }.filterValues { it.isNotEmpty() }
        if (frisch.size <= MAX_SCHLUESSEL) return frisch
        return frisch.entries.sortedByDescending { it.value.last().tag }.take(MAX_SCHLUESSEL).associate { it.key to it.value }
    }
}
