package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

// Early Bitcoin prices [0.78]: daily closing prices in US dollars from July 2010 from Coin Metrics Community Data (CC BY-NC 4.0),
// file indikatoren/btc_frueh.json (tools/daten/btc_frueh.py). They extend the price history backwards for
// backtests. The ordinary price path takes precedence: only days before its first price come from the file.
//
// Interface for backtests: verlaengern(symbol, kerzen, datei) returns the series and the day from which the
// ordinary price path applies (null if nothing was added).
object BtcFrueh {

    const val DATEI = "indikatoren/btc_frueh.json"
    const val SYMBOL = "BTC-USD"
    const val QUELLE_NAME = "Coin Metrics Community Data (CC BY-NC 4.0)"
    const val QUELLE_ADRESSE = "https://github.com/coinmetrics/data"
    private const val TAG_MS = 86_400_000L

    // kurse: closing price in US dollars per day from `von` (days since 1970), null on a gap
    class Datei(val stand: String, val von: Long, val kurse: List<Double?>, val lizenz: String) {
        val bis: Long get() = von + kurse.size - 1
    }

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val von = (w["von"] as? JsonPrimitive)?.content?.let { Alter.dayOf(it) } ?: return null
        val lizenz = (w["lizenz"] as? JsonPrimitive)?.content.orEmpty()
        val kurse = (w["w"] as? JsonArray)?.map { e ->
            if (e is JsonNull) null else ((e as? JsonPrimitive)?.longOrNull ?: return null).takeIf { it > 0 }?.let { it / 10000.0 }
        } ?: return null
        if (kurse.isEmpty() || kurse.first() == null) null else Datei(stand, von, kurse, lizenz)
    }.getOrNull()

    // uebernahme: first day (since 1970) from the ordinary price path; ergaenzt: number of days put in front
    class Reihe(val kerzen: List<Candle>, val uebernahme: Long?, val ergaenzt: Int)

    // Puts the early days in front of the BTC-USD candles. faktor converts US dollars into the currency of the candles
    // (1 for candles in US dollars; for euro at today's rate, the same fixed factor as for the other candles).
    // Other symbols, empty series and series that already start before the file remain unchanged.
    fun extendHistory(symbol: String, kerzen: List<Candle>, datei: Datei?, faktor: Double = 1.0): Reihe {
        if (symbol != SYMBOL || datei == null || kerzen.isEmpty() || !faktor.isFinite() || faktor <= 0) return Reihe(kerzen, null, 0)
        val erster = Math.floorDiv(kerzen.first().t, TAG_MS)
        if (erster <= datei.von) return Reihe(kerzen, null, 0)
        val frueh = ArrayList<Candle>()
        for ((i, k) in datei.kurse.withIndex()) {
            val tag = datei.von + i
            if (tag >= erster) break
            val v = (k ?: continue) * faktor
            frueh += Candle(tag * TAG_MS, v, v, v, v)
        }
        if (frueh.isEmpty()) return Reihe(kerzen, null, 0)
        return Reihe(frueh + kerzen, erster, frueh.size)
    }

    // Factor from US dollars into the currency of a converted series: ratio of the closing prices on the same day (the first
    // common one). null if no day is in both series.
    fun factorOf(inDollar: List<Candle>, umgerechnet: List<Candle>): Double? {
        val u = umgerechnet.firstOrNull() ?: return null
        val tag = Math.floorDiv(u.t, TAG_MS)
        val d = inDollar.firstOrNull { Math.floorDiv(it.t, TAG_MS) == tag } ?: return null
        return (u.close / d.close).takeIf { it.isFinite() && it > 0 }
    }
}
