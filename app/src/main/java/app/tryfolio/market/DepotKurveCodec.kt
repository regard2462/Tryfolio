package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// Depotkurve der Startseite als Text (0.80): nur Zeit und Wert, auf hoechstens MAX_PUNKTE Punkte ausgeduennt (der letzte
// bleibt). Vorn steht der Schluessel des Bestands, damit eine Kurve nach einem Kauf oder Verkauf nicht mehr gilt.
object DepotKurveCodec {
    const val MAX_PUNKTE = 600

    @Serializable
    private class Dto(val s: Long, val e: Long, val t: List<Long>, val c: List<Double>)

    private val json = Json { allowSpecialFloatingPointValues = true; ignoreUnknownKeys = true }

    fun kodieren(serie: Series, schluessel: String, max: Int = MAX_PUNKTE): String {
        val k = serie.candles
        val idx = if (k.size <= max || max < 2) k.indices.toList() else List(max) { (it.toLong() * (k.size - 1) / (max - 1)).toInt() }
        val dto = Dto(serie.dayStart, serie.dayEnd, idx.map { k[it].t }, idx.map { k[it].close })
        return schluessel + "~" + json.encodeToString(dto)
    }

    // null bei anderem Schluessel, unlesbarem Text, ungleich langen Listen oder weniger als zwei Punkten
    fun lesen(text: String, schluessel: String): Series? {
        val i = text.indexOf('~')
        if (i < 0 || text.substring(0, i) != schluessel) return null
        val d = runCatching { json.decodeFromString<Dto>(text.substring(i + 1)) }.getOrNull() ?: return null
        if (d.t.size != d.c.size || d.t.size < 2) return null
        if (d.c.any { !it.isFinite() }) return null
        return Series(List(d.t.size) { Candle(d.t[it], d.c[it], d.c[it], d.c[it], d.c[it]) }, d.s, d.e)
    }
}
