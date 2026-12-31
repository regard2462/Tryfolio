package app.tryfolio.ui

import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.ExchangeRates

// Price, metrics and own position of a security in the currency of its home exchange, e.g. yuan for a
// stock from Shanghai. A tap on the price switches through the app's currencies (Fmt.stufen) and the
// home currency at its place in the own sequence (Fmt.originalNach, default: after the last level).
// The home currency applies only on the security's page and only if the original currency belongs to the sequence.
// Conversion uses the exchange rates the app loads for the prices anyway.
object Heimatwaehrung {

    // Currency of the home exchange, if it is neither the chosen nor the second currency of the display and the app has an
    // exchange rate for it; otherwise null. Pence and US cent (Yahoo: GBp, GBX, USd, USX) count as pound and dollar.
    fun currencyOf(heimat: String?, kurse: Map<String, Double>): String? {
        val w = when (heimat) {
            null, "" -> return null
            "GBp", "GBX" -> "GBP"
            "USd", "USX" -> "USD"
            else -> heimat
        }
        if (!Fmt.mitOriginal || w in Fmt.stufen) return null
        return w.takeIf { ExchangeRates.rate(it, kurse) != null }
    }

    // Next display after stufe of stufen currencies of the app: the next level; if the home currency (if there is
    // one) is after nach levels, it comes in between. Result: level and whether the home currency applies.
    fun nextAfter(stufe: Int, stufen: Int, heimatMoeglich: Boolean, inHeimat: Boolean, nach: Int = Fmt.originalNach): Pair<Int, Boolean> {
        val n = stufen.coerceAtLeast(1)
        return when {
            inHeimat -> Math.floorMod(nach, n) to false
            heimatMoeglich && (stufe + 1) % n == Math.floorMod(nach, n) -> stufe to true
            else -> (stufe + 1) % n to false
        }
    }
}

// Amounts of a security page: in the home currency waehrung (units per euro: jeEuro), otherwise as everywhere
// in euros or dollars (Fmt.price, Fmt.money). All values come in in euros.
// Currency pair (paarFaktor > 0): the price is an exchange rate, not a money amount. The source converts it like every price
// into euros (value in trading currency divided by euro rate); paarFaktor = nativePrice / price turns it back into the exchange rate.
// [0.90] Trading currency of the price (nativWaehrung) and factor from the source's euro value back into it (nativePrice divided by price): if the app
// currently shows this currency (dollar for a US stock), the source's value is shown unchanged.
// The path dollar, euro, dollar with today's exchange rate let Apple's
// 52-week high wander from fetch to fetch (360,91 / 360,87 / 360,83 $).
class KursFormat(
    private val waehrung: String?, private val jeEuro: Double?, private val paarFaktor: Double = 0.0, private val punkteFaktor: Double = 0.0,
    private val nativFaktor: Double = 0.0, private val nativWaehrung: String = "",
) {

    // The page shows the trading currency of the price: amounts of the source go back into it without an exchange rate
    private val nativ: Boolean get() = !paar && !punkte && !inHeimat && nativFaktor > 0 && nativFaktor.isFinite() && nativWaehrung.isNotBlank() && Fmt.anzeigeWaehrung == nativWaehrung
    private val nativZeichen: String get() = Derivatives.currencySymbol(nativWaehrung)

    // [0.90] Rate per euro with which preis/geld compute in the "nativ" case (rate of the listing); otherwise null.
    val nativKurs: Double? get() = if (nativ) nativFaktor else null

    val paar: Boolean get() = paarFaktor > 0 && paarFaktor.isFinite()

    val inHeimat: Boolean get() = waehrung != null && jeEuro != null && jeEuro > 0

    private val zeichen: String get() = Derivatives.currencySymbol(waehrung.orEmpty())

    // Index: the level is a number of points, not a money amount (factor computes from the app's euro value back to the source's level)
    val punkte: Boolean get() = punkteFaktor > 0 && punkteFaktor.isFinite()

    fun priceFor(euro: Double): String = if (paar) Fmt.pairRateText(euro * paarFaktor) else if (punkte) Fmt.pairRateText(euro * punkteFaktor) else if (inHeimat) Fmt.price(euro * jeEuro!!, zeichen) else if (nativ) Fmt.price(euro * nativFaktor, nativZeichen) else Fmt.price(euro)

    fun moneyText(euro: Double): String = if (inHeimat) Fmt.moneyIn(euro * jeEuro!!, zeichen) else if (nativ) Fmt.moneyIn(euro * nativFaktor, nativZeichen) else Fmt.money(euro)

    // Change of a price: for the pair in price points, otherwise as amount
    fun changeOf(euro: Double): String = if (paar) Fmt.pairRateText(euro * paarFaktor) else if (punkte) Fmt.pairRateText(euro * punkteFaktor) else moneyText(euro)

    fun moneyWithSign(euro: Double): String = (if (euro > 0) "+" else "") + moneyText(euro)

    fun compacted(euro: Double): String = if (inHeimat) Fmt.compact(euro * jeEuro!!) + " " + waehrung else if (nativ) Fmt.textWithSymbol(Fmt.compact(euro * nativFaktor), nativZeichen) else Fmt.compactMoney(euro)
}
