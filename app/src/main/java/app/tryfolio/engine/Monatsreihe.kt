package app.tryfolio.engine

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

// Monthly series with a gapless time axis: months are kept as the number jahr * 12 + (monat - 1). Common basis for
// the Geopolitical Risk Index and the uncertainty indices (indikatoren/gpr.json, indikatoren/epu.json).
class Monatsreihe(val von: Int, val werte: List<Double?>) {
    val bis: Int get() = von + werte.size - 1
    fun valueFor(monat: Int): Double? = werte.getOrNull(monat - von)

    // Last month with a value and this value
    fun lastValueOf(): Pair<Int, Double>? {
        for (i in werte.indices.reversed()) werte[i]?.let { return (von + i) to it }
        return null
    }

    companion object {
        fun monthOf(jahr: Int, monat: Int): Int = jahr * 12 + (monat - 1)
        fun yearFor(m: Int): Int = Math.floorDiv(m, 12)
        fun monthOfYear(m: Int): Int = Math.floorMod(m, 12) + 1

        // "YYYY-MM" to the month; null for any other form
        fun parseMonth(text: String): Int? {
            val m = Regex("^(\\d{4})-(\\d{2})$").find(text.trim()) ?: return null
            val mo = m.groupValues[2].toInt()
            if (mo !in 1..12) return null
            return monthOf(m.groupValues[1].toInt(), mo)
        }

        // "10/2026"
        fun markOf(m: Int): String = monthOfYear(m).toString().padStart(2, '0') + "/" + yearFor(m)

        // {"a": "YYYY-MM", "w": [value or null, ...]}
        fun readFrom(o: JsonObject?): Monatsreihe? {
            o ?: return null
            val von = parseMonth((o["a"] as? JsonPrimitive)?.content ?: return null) ?: return null
            val w = (o["w"] as? JsonArray)?.map { x -> if (x is JsonNull) null else ((x as? JsonPrimitive)?.doubleOrNull ?: return null) } ?: return null
            if (w.isEmpty() || w.any { it != null && (!it.isFinite() || it < 0.0) }) return null
            return Monatsreihe(von, w)
        }

        // {"a": year, "w": [...]} for annual series
        fun parseYears(o: JsonObject?): Pair<Int, List<Double?>>? {
            o ?: return null
            val von = (o["a"] as? JsonPrimitive)?.intOrNull ?: return null
            val w = (o["w"] as? JsonArray)?.map { x -> if (x is JsonNull) null else ((x as? JsonPrimitive)?.doubleOrNull ?: return null) } ?: return null
            if (w.isEmpty()) return null
            return von to w
        }
    }
}

// Classification of a monthly value against its own series
object MonatsreiheRechnung {

    // Last month before `monat` whose value was at least as high as the value of `monat`; null if there was none
    // (highest level of the whole series).
    fun highestSince(r: Monatsreihe, monat: Int? = null): Int? {
        val ziel = monat ?: r.lastValueOf()?.first ?: return null
        val v = r.valueFor(ziel) ?: return null
        var m = ziel - 1
        while (m >= r.von) {
            val x = r.valueFor(m)
            if (x != null && x >= v) return m
            m--
        }
        return null
    }

    // Share of the months (0 to 100) in [ab, bis] whose value is below the given one
    fun percentileOf(r: Monatsreihe, wert: Double, ab: Int = r.von, bis: Int = r.bis): Double? {
        var n = 0
        var kleiner = 0
        for (m in maxOf(ab, r.von)..minOf(bis, r.bis)) {
            val x = r.valueFor(m) ?: continue
            n++
            if (x < wert) kleiner++
        }
        return if (n < 12) null else kleiner * 100.0 / n
    }

    fun meanOf(r: Monatsreihe, ab: Int, bis: Int): Double? {
        val w = (maxOf(ab, r.von)..minOf(bis, r.bis)).mapNotNull { r.valueFor(it) }
        return if (w.size < 6) null else w.average()
    }

    // Mean of the last n months up to and including `bis`
    fun trailingAverage(r: Monatsreihe, bis: Int, n: Int): Double? = meanOf(r, bis - n + 1, bis)

    // Annual mean; a year counts from six monthly values
    fun annualMeans(r: Monatsreihe): List<Pair<Int, Double>> {
        val je = LinkedHashMap<Int, MutableList<Double>>()
        for (m in r.von..r.bis) r.valueFor(m)?.let { je.getOrPut(Monatsreihe.yearFor(m)) { ArrayList() } += it }
        return je.filter { it.value.size >= 6 }.map { it.key to it.value.average() }
    }

    // Points (time in years with month fraction, value) from a month on, each in the middle of the month
    fun pointsOf(r: Monatsreihe, ab: Int = r.von): List<Pair<Double, Double>> =
        (maxOf(ab, r.von)..r.bis).mapNotNull { m -> r.valueFor(m)?.let { (m + 0.5) / 12.0 to it } }

    // Classification of the last value by its rank in the series
    enum class Stufe { NIEDRIG, NORMAL, ERHOEHT, HOCH }

    fun levelOf(perzentil: Double): Stufe = when {
        perzentil < 25.0 -> Stufe.NIEDRIG
        perzentil < 75.0 -> Stufe.NORMAL
        perzentil < 95.0 -> Stufe.ERHOEHT
        else -> Stufe.HOCH
    }
}
