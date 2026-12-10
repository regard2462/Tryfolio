package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.abs
import kotlin.math.min

object Ticks {
    // Entfernt ein oder zwei Punkte, die gegenueber beiden Nachbarn um mehr als threshold in dieselbe Richtung abweichen,
    // waehrend die Nachbarn nah beieinanderliegen. Yahoo liefert nachboerslich gelegentlich solche Fehlkurse ohne Umsatz,
    // etwa Apple am 25.09.2026: 341, 328, 341 Dollar. Ein Sprung ohne Rueckkehr bleibt, ebenso erster und letzter Punkt.
    // maxAbstandMs: Ein Punkt gilt nur dann als Ausreisser, wenn Vorgaenger und Nachfolger hoechstens so weit auseinanderliegen (duenne Reihen
    // mit Kursen im Abstand von Viertelstunden: ein Sprung dazwischen kann eine echte Bewegung sein).
    fun despike(candles: List<Candle>, threshold: Double = 0.015, maxAbstandMs: Long = Long.MAX_VALUE): List<Candle> {
        if (candles.size < 3) return candles
        val keep = BooleanArray(candles.size) { true }
        var prev = 0
        var i = 1
        while (i < candles.size - 1) {
            val len = spikeLength(candles, prev, i, threshold, maxAbstandMs)
            if (len > 0) {
                for (k in i until i + len) keep[k] = false
                // Der Punkt danach bestaetigt den Ausreisser und bleibt; verglichen wird weiter mit prev.
                i += len
            } else {
                prev = i
                i++
            }
        }
        return if (keep.all { it }) candles else candles.filterIndexed { k, _ -> keep[k] }
    }

    // Schwelle und Reichweite fuer den ersten Kurs des Tagescharts: mehr als 1 % neben den beiden folgenden Kursen, die untereinander
    // zusammenliegen, und diese Kurse hoechstens 20 Minuten nach ihm.
    const val START_SCHWELLE = 0.01
    const val START_ABSTAND_MS = 20 * 60_000L

    // [01.12.] Der erste Kurs eines Tages hat keinen Vorgaenger, despike prueft ihn nie (erster und letzter Punkt bleiben). Ein Eroeffnungskurs
    // ohne Umsatz oder ein Kurs der Vorboerse eines anderen Platzes weit neben dem folgenden Verlauf zog die Linie am linken Rand steil nach
    // unten (Novo Nordisk, Kopenhagen und Frankfurt). Er faellt weg, wenn die zwei folgenden Kurse in dieselbe Richtung mehr als schwelle
    // von ihm abweichen und selbst beieinanderliegen (hoechstens ein Viertel des Abstands zu ihm). Ein Eroeffnungssprung, der ueber mehrere
    // Kurse laeuft (Nachrichten), und ein erster Kurs, der schon auf dem neuen Niveau liegt, bleiben. Es faellt hoechstens ein Kurs weg.
    fun ohneStartAusreisser(candles: List<Candle>, schwelle: Double = START_SCHWELLE, maxAbstandMs: Long = START_ABSTAND_MS): List<Candle> {
        if (candles.size < 4) return candles
        val erster = candles[0].close
        val a = candles[1]
        val b = candles[2]
        if (!(erster > 0.0) || !(a.close > 0.0) || !(b.close > 0.0)) return candles
        if (b.t - candles[0].t > maxAbstandMs) return candles
        val da = a.close / erster - 1.0
        val db = b.close / erster - 1.0
        // Beide folgenden Kurse liegen auf derselben Seite, ueber der Schwelle
        if (!((da > schwelle && db > schwelle) || (da < -schwelle && db < -schwelle))) return candles
        val kleinster = min(abs(da), abs(db))
        // Die folgenden Kurse liegen beieinander (bestaetigen einander), sonst ist es ein Anlauf und kein Einzelkurs
        if (abs(b.close / a.close - 1.0) >= kleinster / 4) return candles
        return ArrayList(candles.subList(1, candles.size))
    }

    // Ab diesem Abstand zweier Kurse des Tagescharts gilt es als Handelsluecke (Nachboerse nach Schluss des Heimatplatzes mit
    // einzelnen Umsaetzen im Stundenabstand): die Linie verbindet die Kurse nicht, eine Gerade ueber Stunden zeichnete einen
    // Verlauf, den es nie gab (Badger Meter, 28.11.2026). Normale Pausen der Heimatboerse und der Regionalplaetze liegen darunter.
    const val LUECKE_MS = 45 * 60_000L

    // Grenze einer Handelsluecke einer Reihe: mindestens LUECKE_MS, bei duennen Reihen (Kurse im Stundenabstand den ganzen Tag) das Sechsfache
    // des mittleren Abstands, damit dort keine Punktwolke statt einer Linie entsteht. Nur ein Loch nach dichtem Handel trennt.
    fun grenze(zeiten: List<Long>): Long {
        if (zeiten.size < 3) return LUECKE_MS
        val abstaende = ArrayList<Long>(zeiten.size - 1)
        for (i in 1 until zeiten.size) abstaende += zeiten[i] - zeiten[i - 1]
        abstaende.sort()
        return maxOf(LUECKE_MS, 6L * abstaende[abstaende.size / 2])
    }

    // Zusammenhaengende Abschnitte der Reihe: ein neuer Abschnitt beginnt, wo der Abstand zum Vorgaenger grenzeMs uebersteigt.
    fun abschnitte(zeiten: List<Long>, grenzeMs: Long = grenze(zeiten)): List<IntRange> {
        if (zeiten.isEmpty()) return emptyList()
        val out = ArrayList<IntRange>()
        var start = 0
        for (i in 1 until zeiten.size) {
            if (zeiten[i] - zeiten[i - 1] > grenzeMs) { out += start until i; start = i }
        }
        out += start until zeiten.size
        return out
    }

    // [30.11.] Splitter im Tageschart: Ein Abschnitt (siehe abschnitte) mit weniger als MIN_ABSCHNITT Kursen, der nicht der letzte ist und
    // neben einem mindestens dreimal so grossen steht, zeichnet nur einen abgesetzten Punkt oder ein kurzes Stueck am Rand und dehnt die Achse
    // (Novo Nordisk: ein deutscher Kurs um 8:00 Uhr, eine Stunde vor dem ersten Kopenhagener; COPJ: zwei Kurse der Vorboerse, danach 108
    // Minuten Pause). Der letzte Abschnitt bleibt immer, auch ein einzelner Nachzuegler (laufender Kurs). Weniger als zwei Kurse ergaebe
    // keine Linie, dann bleibt die Reihe wie sie ist.
    const val MIN_ABSCHNITT = 4

    fun ohneSplitter(candles: List<Candle>, minKurse: Int = MIN_ABSCHNITT): List<Candle> {
        if (candles.size < 3) return candles
        val teile = abschnitte(candles.map { it.t })
        if (teile.size < 2) return candles
        val groesster = teile.maxOf { it.last - it.first + 1 }
        val behalten = ArrayList<Candle>(candles.size)
        for ((i, a) in teile.withIndex()) {
            val n = a.last - a.first + 1
            val splitter = i != teile.lastIndex && n < minKurse && n * 3 <= groesster
            if (!splitter) for (k in a) behalten += candles[k]
        }
        return if (behalten.size < 2 || behalten.size == candles.size) candles else behalten
    }

    // Je Rasterfeld von schrittMs bleibt der letzte Punkt, der letzte Punkt der Reihe immer.
    fun ausduennen(candles: List<Candle>, schrittMs: Long): List<Candle> {
        if (schrittMs <= 0L || candles.size < 3) return candles
        val out = ArrayList<Candle>(candles.size / 2 + 2)
        for (i in candles.indices) {
            val c = candles[i]
            val letzter = i == candles.lastIndex
            val feld = Math.floorDiv(c.t, schrittMs)
            val naechstesFeld = if (letzter) Long.MIN_VALUE else Math.floorDiv(candles[i + 1].t, schrittMs)
            // Der Punkt bleibt, wenn der naechste schon im folgenden Rasterfeld liegt oder es der letzte ist
            if (letzter || naechstesFeld != feld) out += c
        }
        return out
    }

    // 1 oder 2, wenn ab i ein Ausreisser gegenueber Punkt prev und dem Punkt danach beginnt, sonst 0.
    private fun spikeLength(c: List<Candle>, prev: Int, i: Int, threshold: Double, maxAbstandMs: Long): Int {
        val before = c[prev].close
        if (before <= 0.0) return 0
        for (len in 1..2) {
            val next = i + len
            if (next >= c.size) return 0
            if (c[next].t - c[prev].t > maxAbstandMs) return 0
            val after = c[next].close
            if (after <= 0.0) return 0
            var sign = 0
            var smallest = Double.MAX_VALUE
            var ok = true
            for (k in i until next) {
                for (ref in doubleArrayOf(before, after)) {
                    val d = c[k].close / ref - 1.0
                    val s = if (d > threshold) 1 else if (d < -threshold) -1 else 0
                    if (s == 0 || (sign != 0 && s != sign)) { ok = false; break }
                    sign = s
                    smallest = min(smallest, abs(d))
                }
                if (!ok) break
            }
            if (ok && abs(after / before - 1.0) < smallest / 4) return len
        }
        return 0
    }
}
