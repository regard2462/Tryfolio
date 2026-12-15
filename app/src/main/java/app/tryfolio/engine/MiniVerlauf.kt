package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Series

// Mini-Tagesverlauf der Kachelansicht einer Watchlist (0.89): Aufbereitung der Tagesreihe zu Punkten in der Einheitsflaeche.
// x laeuft von 0 (links) bis 1 (rechts), y von 0 (oben, hoechster Kurs) bis 1 (unten). vortagY ist die Hoehe des Vortagesschlusses
// (null, wenn er unbekannt ist oder weit ausserhalb des Verlaufs liegt, damit die Linie nicht staucht). steigend: letzter Kurs gegen
// den Vortagesschluss, ohne den Schluss gegen den ersten Kurs der Reihe.
object MiniVerlauf {
    class Daten(val punkte: List<Pair<Float, Float>>, val vortagY: Float?, val steigend: Boolean?)

    const val MAX_PUNKTE = 60

    // Der Vortagesschluss geht nur in den Wertebereich ein (und die gepunktete Linie erscheint nur), wenn sein Abstand zum naechsten
    // Tageswert hoechstens so viel der Tagesspanne betraegt, bei Anstieg wie bei Absturz. Sonst nutzt der Verlauf die volle Hoehe.
    const val VORTAG_ABSTAND = 0.5

    // Abstand, ab dem eine Luecke zwischen zwei Kursen einen neuen Handelstag trennt
    private const val TAGESLUECKE_MS = 8L * 3_600_000L

    fun aufbereiten(serie: Series, vortagSchluss: Double): Daten? {
        val alle = serie.candles.filter { it.close.isFinite() && it.close > 0 }
        if (alle.size < 2) return null
        val tag = letzterTag(alle)
        if (tag.size < 2) return null
        val benutztFenster = serie.fensterPasst && serie.dayEnd > serie.dayStart && tag.first().t >= serie.dayStart && tag.last().t <= serie.dayEnd
        val x0 = if (benutztFenster) serie.dayStart else tag.first().t
        val x1 = if (benutztFenster) serie.dayEnd else tag.last().t
        if (x1 <= x0) return null
        val duenn = abtasten(tag)
        val kurse = duenn.map { it.close }
        val lo = kurse.min()
        val hi = kurse.max()
        val vortag = vortagSchluss.takeIf { it.isFinite() && it > 0 }
        val spanne = maxOf(hi - lo, hi * 0.005)
        val vortagImBild = vortag != null && vortag >= lo - spanne * VORTAG_ABSTAND && vortag <= hi + spanne * VORTAG_ABSTAND
        val unten = if (vortagImBild) minOf(lo, vortag!!) else lo
        val oben = if (vortagImBild) maxOf(hi, vortag!!) else hi
        val hoehe = if (oben - unten > 0.0) oben - unten else 1.0
        fun y(v: Double) = (1.0 - (v - unten) / hoehe).toFloat()
        val punkte = duenn.map { ((it.t - x0).toDouble() / (x1 - x0)).toFloat().coerceIn(0f, 1f) to y(it.close) }
        val letzter = tag.last().close
        val bezug = vortag ?: tag.first().close
        val steigend = when {
            letzter > bezug -> true
            letzter < bezug -> false
            else -> null
        }
        return Daten(punkte, if (vortagImBild) y(vortag!!) else null, steigend)
    }

    // Die Kerzen des letzten Handelstags: rueckwaerts bis zur ersten grossen Luecke
    internal fun letzterTag(kerzen: List<Candle>): List<Candle> {
        var start = kerzen.size - 1
        while (start > 0 && kerzen[start].t - kerzen[start - 1].t < TAGESLUECKE_MS) start--
        return kerzen.subList(start, kerzen.size)
    }

    // Hoechstens MAX_PUNKTE Punkte: Gruppen aufeinanderfolgender Kerzen werden gemittelt (Zeit und Kurs), danach glaettet ein Mittel aus
    // drei Nachbarn die Linie leicht. Erster und letzter Punkt bleiben die echten Kurse, damit Anfang und Endpunkt stimmen.
    internal fun abtasten(k: List<Candle>): List<Candle> {
        val gruppiert = if (k.size <= MAX_PUNKTE) k else List(MAX_PUNKTE) { i ->
            val von = (i.toLong() * k.size / MAX_PUNKTE).toInt()
            val bis = ((i + 1).toLong() * k.size / MAX_PUNKTE).toInt().coerceAtLeast(von + 1)
            val g = k.subList(von, bis)
            Candle(g.map { it.t }.average().toLong(), 0.0, 0.0, 0.0, g.map { it.close }.average())
        }.let { it.dropLast(1) + k.last() }.let { listOf(k.first()) + it.drop(1) }
        if (gruppiert.size < 3) return gruppiert
        return gruppiert.mapIndexed { i, c ->
            if (i == 0 || i == gruppiert.lastIndex) c
            else c.copy(close = (gruppiert[i - 1].close + c.close + gruppiert[i + 1].close) / 3)
        }
    }
}
