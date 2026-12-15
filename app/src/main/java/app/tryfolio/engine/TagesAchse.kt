package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.time.Instant

// [0.86] Zeitachse des Tagescharts (1T) vom Beginn bis zum Ende des Handelsfensters. pausen sind Handelspausen mitten im Tag
// (Mittagspause in Tokio, Hongkong, Shanghai, Singapur und anderswo) als Paare (Beginn, Ende) in Millisekunden. Die Achse zieht sie zusammen:
// die Pausenzeit nimmt keine Breite ein, die Linie laeuft durch. Uhrzeiten (Fadenkreuz, Zeitrand) bleiben echte Uhrzeiten.
data class TagesAchse(val first: Long, val second: Long, val pausen: List<Pair<Long, Long>> = emptyList()) {
    // Zeit ohne die Pausen davor: eine Zeit in der Pause steht am Pausenbeginn
    fun komp(t: Long): Long {
        var abzug = 0L
        for ((von, bis) in pausen) {
            if (t >= bis) abzug += bis - von else if (t > von) abzug += t - von
        }
        return t - abzug
    }

    // Gesamtlaenge der Achse ohne Pausen
    val laenge: Long get() = komp(second) - komp(first)

    // Stelle von t auf der Achse als Anteil 0 bis 1; ausserhalb am Rand
    fun anteil(t: Long): Float {
        val l = laenge
        if (l <= 0L) return 0f
        return ((komp(t) - komp(first)).coerceIn(0L, l).toFloat() / l.toFloat())
    }

    // Liegt zwischen den beiden Zeiten eine Pause, deren Zeit die Achse zusammenzieht?
    fun pauseZwischen(a: Long, b: Long): Boolean = pausen.any { (von, bis) -> a <= von && b >= bis }
}

object Handelspausen {
    // [0.88] Handelsluecken ohne jeden Umsatz (Sydney schliesst um 6:00, die deutschen Plaetze oeffnen um 8:00; vor der Eroeffnung von Xetra
    // nur einzelne Kurse in Muenchen) zieht die Achse wie eine Pause zusammen: uebrig bleibt LUECKE_REST_MS, die Linie laeuft durch statt
    // eine Lücke oder eine Gerade ueber Stunden zu zeigen. Uhrzeiten unter dem Finger bleiben echt.
    const val LUECKE_REST_MS = 2 * 60_000L

    fun luecken(kerzen: List<Candle>, start: Long, ende: Long, pausen: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
        val aus = ArrayList<Pair<Long, Long>>()
        for (i in 1 until kerzen.size) {
            val a = kerzen[i - 1].t
            val b = kerzen[i].t
            if (a < start || b > ende || b - a <= Ticks.LUECKE_MS) continue
            val von = a + LUECKE_REST_MS
            if (pausen.any { (pv, pb) -> pv < b && pb > von }) continue
            aus += von to b
        }
        return aus
    }

    // Kurse in der Naehe von Beginn und Ende einer Pause (letzter Umsatz, erster Umsatz nach der Pause) gehoeren noch nicht zu einer Pause mit Handel
    private const val RAND_MS = 2 * 60_000L

    // Vor dem Ende der Pause laufen Voreroeffnung und Eroeffnungsauktion mit einzelnen Kursen (Singapur 12:58, Thailand ab 13:56): bis fuenf Minuten davor zaehlt noch als Pause
    private const val ENDE_RAND_MS = 5 * 60_000L

    // Pausen des Platzes von symbol an dem Tag, an dem die Achse beginnt: die Zeit zwischen zwei Sitzungen laut Boersenzeiten. Nur Pausen,
    // die ganz im Fenster liegen und in denen kein Kurs liegt (Kurse in der Pause hiessen: die Zeiten stimmen nicht, dann bleibt die Achse linear).
    fun pausen(symbol: String?, start: Long, ende: Long, kerzen: List<Candle>): List<Pair<Long, Long>> {
        if (symbol == null || ende <= start) return emptyList()
        val platz = Intraday.platz(symbol) ?: return emptyList()
        val zone = platz.handel.zone
        val tag = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
        val sitzungen = platz.handel.sitzungenAm(tag)
        if (sitzungen.size < 2) return emptyList()
        val aus = ArrayList<Pair<Long, Long>>()
        for (i in 1 until sitzungen.size) {
            val von = tag.atTime(sitzungen[i - 1].second).atZone(zone).toInstant().toEpochMilli()
            val bis = tag.atTime(sitzungen[i].first).atZone(zone).toInstant().toEpochMilli()
            if (bis <= von || von < start || bis > ende) continue
            if (kerzen.any { it.t > von + RAND_MS && it.t < bis - ENDE_RAND_MS }) continue
            aus += von to bis
        }
        return aus
    }
}
