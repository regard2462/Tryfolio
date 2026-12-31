package app.tryfolio.engine

import app.tryfolio.engine.Optionsanalyse.Kontrakt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.roundToLong

// Nasdaq option chain as a fallback (0.77): outside US trading hours the first source reports open interest,
// bid and ask at times as 0 and thus an unusable implied volatility. Nasdaq then gives the state
// of the last trading day. One fetch for all expiries of the chain, the row holds call and put of one strike.
object NasdaqKette {

    class Zeile(val letzter: Double, val geld: Double, val brief: Double, val umsatz: Long, val offen: Long)

    private val json = Json { ignoreUnknownKeys = true }
    private val KONTRAKT = Regex("--(\\d{2})(\\d{2})(\\d{2})[cp](\\d{8})$")
    private const val TAG_S = 86_400L

    fun addressFrom(symbol: String, etf: Boolean, vonS: Long, bisS: Long): String =
        "https://api.nasdaq.com/api/quote/$symbol/option-chain?assetclass=${if (etf) "etf" else "stocks"}&limit=4000" +
            "&fromdate=${NasdaqGriechen.dayText(vonS)}&todate=${NasdaqGriechen.dayText(bisS)}&excode=oprac&callput=callput&money=all&type=all"

    // Days since 1970 of a calendar day, without java.time
    private fun epochDayNumber(jahr: Int, monat: Int, tag: Int): Long {
        val y = (if (monat <= 2) jahr - 1 else jahr).toLong()
        val era = y.floorDiv(400L)
        val yoe = y - era * 400
        val doy = (153 * (monat + (if (monat > 2) -3 else 9)) + 2) / 5 + tag - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097L + doe - 719_468L
    }

    private fun numberFrom(z: JsonObject, feld: String): Double =
        (z[feld] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.replace(",", "")?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: 0.0

    // Null for an unreadable response, empty if Nasdaq does not list the security in this asset class
    fun readFrom(text: String): Map<NasdaqGriechen.Schluessel, Zeile>? {
        val wurzel = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val daten = wurzel["data"] as? JsonObject ?: return emptyMap()
        val zeilen = ((daten["table"] as? JsonObject)?.get("rows") as? JsonArray) ?: return emptyMap()
        val aus = HashMap<NasdaqGriechen.Schluessel, Zeile>()
        for (e in zeilen) {
            val z = e as? JsonObject ?: continue
            val url = (z["drillDownURL"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: continue
            val t = KONTRAKT.find(url) ?: continue
            val verfall = epochDayNumber(2000 + t.groupValues[1].toInt(), t.groupValues[2].toInt(), t.groupValues[3].toInt()) * TAG_S
            val strike = t.groupValues[4].toLongOrNull()?.div(10) ?: continue
            for (call in listOf(true, false)) {
                val v = if (call) "c_" else "p_"
                aus[NasdaqGriechen.Schluessel(verfall, strike, call)] = Zeile(
                    numberFrom(z, v + "Last"), numberFrom(z, v + "Bid"), numberFrom(z, v + "Ask"), numberFrom(z, v + "Volume").toLong(), numberFrom(z, v + "Openinterest").toLong(),
                )
            }
        }
        return aus
    }

    // Chain from the Nasdaq response alone (when the first source fails or is switched off): one row per contract
    // with data, implied volatility from bid and ask (0 = unknown), at most the first verfaelle expiry dates from now.
    fun toContracts(kurs: Double, nasdaq: Map<NasdaqGriechen.Schluessel, Zeile>, jetztS: Long, verfaelle: Int = Optionsanalyse.UMSATZ_VERFAELLE): List<Kontrakt> {
        val erste = nasdaq.keys.map { it.verfall }.filter { it > jetztS - TAG_S }.distinct().sorted().take(verfaelle).toSet()
        return nasdaq.entries.filter { (k, z) -> k.verfall in erste && (z.letzter > 0 || z.geld > 0 || z.umsatz > 0 || z.offen > 0) }
            .map { (k, z) ->
                val roh = Kontrakt(k.call, k.strike / 100.0, k.verfall, z.letzter, z.geld, z.brief, z.umsatz, z.offen, 0.0)
                roh.copy(iv = iv(kurs, roh, jetztS) ?: 0.0)
            }
            .sortedWith(compareBy<Kontrakt> { it.verfall }.thenBy { it.strike }.thenBy { !it.call })
    }

    // Does the chain need a fallback? Of the traded contracts, fewer than one third have open interest or
    // fewer than one third have bid and ask.
    fun gapIn(kontrakte: List<Kontrakt>): Boolean {
        if (Optionsanalyse.hasNoOpenInterest(kontrakte)) return true
        val gehandelt = kontrakte.filter { it.umsatz > 0 }
        return gehandelt.isNotEmpty() && gehandelt.count { it.geld > 0 && it.brief > 0 } * 3 < gehandelt.size
    }

    // Fills in what the chain lacks: open interest, bid and ask, last price, volume. Where bid and ask come from
    // Nasdaq, implied volatility is computed from their mid price (0 = unknown).
    fun supplement(kurs: Double, kontrakte: List<Kontrakt>, nasdaq: Map<NasdaqGriechen.Schluessel, Zeile>, jetztS: Long): List<Kontrakt> {
        if (nasdaq.isEmpty()) return kontrakte
        return kontrakte.map { k ->
            val n = nasdaq[NasdaqGriechen.Schluessel(k.verfall.floorDiv(TAG_S) * TAG_S, (k.strike * 100).roundToLong(), k.call)] ?: return@map k
            val ohneKurse = !(k.geld > 0 && k.brief > 0)
            val neu = k.copy(
                letzter = if (k.letzter > 0) k.letzter else n.letzter,
                geld = if (ohneKurse) n.geld else k.geld,
                brief = if (ohneKurse) n.brief else k.brief,
                umsatz = if (k.umsatz > 0) k.umsatz else n.umsatz,
                offen = if (k.offen > 0) k.offen else n.offen,
            )
            if (ohneKurse) neu.copy(iv = iv(kurs, neu, jetztS) ?: 0.0) else neu
        }
    }

    // Implied volatility from the mid price per Black-Scholes (bisection between 1 and 500 percent); null without
    // bid and ask, on the expiry day or if the mid price lies outside the range (below the intrinsic value).
    fun iv(kurs: Double, k: Kontrakt, jetztS: Long): Double? {
        if (!(k.geld > 0 && k.brief > 0) || kurs <= 0 || k.strike <= 0) return null
        val preis = (k.geld + k.brief) / 2
        // Market close 4 p.m. New York, around 9 p.m. UTC
        val jahre = (k.verfall + 21 * 3_600L - jetztS) / (365.0 * TAG_S)
        if (jahre < 1.0 / 365) return null
        fun valueFor(vol: Double) = Pricing.blackScholes(kurs, k.strike, jahre, vol, k.call).price
        var unten = 0.01
        var oben = 5.0
        if (valueFor(unten) > preis || valueFor(oben) < preis) return null
        repeat(40) {
            val mitte = (unten + oben) / 2
            if (valueFor(mitte) < preis) unten = mitte else oben = mitte
        }
        return (unten + oben) / 2
    }
}
