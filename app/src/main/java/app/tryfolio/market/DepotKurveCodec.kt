package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// Portfolio curve of the start page as text (0.80): only time and value, thinned to at most MAX_PUNKTE points (the last one
// stays). At the front is the key of the holdings, so that a curve no longer applies after a buy or sale.
object DepotKurveCodec {
    const val MAX_PUNKTE = 600

    @Serializable
    private class Dto(val s: Long, val e: Long, val t: List<Long>, val c: List<Double>)

    private val json = Json { allowSpecialFloatingPointValues = true; ignoreUnknownKeys = true }

    fun encodeText(serie: Series, schluessel: String, max: Int = MAX_PUNKTE): String {
        val k = serie.candles
        val idx = if (k.size <= max || max < 2) k.indices.toList() else List(max) { (it.toLong() * (k.size - 1) / (max - 1)).toInt() }
        val dto = Dto(serie.dayStart, serie.dayEnd, idx.map { k[it].t }, idx.map { k[it].close })
        return schluessel + "~" + json.encodeToString(dto)
    }

    // null with a different key, unreadable text, lists of unequal length or fewer than two points
    fun readFrom(text: String, schluessel: String): Series? {
        val i = text.indexOf('~')
        if (i < 0 || text.substring(0, i) != schluessel) return null
        val d = runCatching { json.decodeFromString<Dto>(text.substring(i + 1)) }.getOrNull() ?: return null
        if (d.t.size != d.c.size || d.t.size < 2) return null
        if (d.c.any { !it.isFinite() }) return null
        return Series(List(d.t.size) { Candle(d.t[it], d.c[it], d.c[it], d.c[it], d.c[it]) }, d.s, d.e)
    }
}
