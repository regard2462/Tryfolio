package app.tryfolio

import app.tryfolio.data.AssetType
import app.tryfolio.data.Position
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.DividendenUeberblick
import app.tryfolio.engine.OrderVorschau0912
import app.tryfolio.market.Symbols
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

// Before-after preview in the order sheet (09.12.2026): the parts that load data. The calculation is in engine/OrderVorschau0912.kt.

private fun withQuantity(basis: List<ValuedPosition>, key: String, name: String, symbol: String, menge: Double, kurs: Double, kauf: Boolean): List<ValuedPosition>? {
    val bestehend = basis.firstOrNull { it.key == key }
    if (bestehend == null) {
        if (!kauf || menge <= 0.0 || kurs <= 0.0) return null
        return basis + ValuedPosition(Position(key, name, symbol, menge, kurs, System.currentTimeMillis()), kurs, kurs)
    }
    val q = if (kauf) bestehend.qty + menge else bestehend.qty - menge
    return basis.mapNotNull { vp ->
        if (vp.key != key) vp else if (q > 1e-9) vp.copy(position = vp.position.copy(qty = q)) else null
    }
}

// Sector, country (shares of the whole portfolio) and clusters before and after the order with the ETF holdings that the portfolio
// look-through loads. null without a security (leveraged products and currencies do not count in the look-through) or if the calculation
// fails.
suspend fun AppState.orderPreviewLookThrough0912(key: String, name: String, symbol: String, menge: Double, kurs: Double, kauf: Boolean): OrderVorschau0912.Durchschau? {
    val basis = valuation.value.positions
    val nachher = withQuantity(basis, key, name, symbol, menge, kurs, kauf) ?: return null
    return try {
        val (vor, nach) = multiLookThrough085(listOf(basis, nachher))
        val v = valuation.value
        val depot = v.securities + v.cash
        withContext(Dispatchers.Default) { OrderVorschau0912.lookThroughLines(vor, nach, depot, depot - app.tryfolio.engine.Trading.FEE) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

// Dividend yield of the portfolio before and after the order; null if the security pays no dividend or nothing is known.
// The traded security is computed as on its page (DividendenUeberblick), the other positions with the yield from their profile.
suspend fun AppState.orderPreviewReturn0912(key: String, symbol: String, betrag: Double, kauf: Boolean): OrderVorschau0912.VorNach? {
    val typ = Symbols.typeOf(symbol)
    if (typ != AssetType.STOCK && typ != AssetType.ETF) return null
    return try {
        val p = profileFor(symbol) ?: return null
        val quote = quotes.value[symbol]
        val kursEuro = quote?.price ?: 0.0
        val inEuro = quote?.takeIf { it.nativePrice > 0 && it.price > 0 }?.let { it.price / it.nativePrice } ?: 0.0
        val w = DividendenUeberblick.valuesOf(
            dividendPastPayments(symbol), p.dividendYield, p.payoutRatio, p.exDividendDate, p.dividendDate, kursEuro,
            jeAktieProfilEuro = p.dividendRate * inEuro, land = app.tryfolio.engine.Alarmarten.countryOf(symbol),
        )
        val eigen = w?.rendite ?: p.dividendYield.takeIf { it > 0 } ?: return null
        val sperre = Semaphore(4)
        val posten = coroutineScope {
            valuation.value.positions.filter { it.value > 0.0 && it.position.derivative == null }.map { vp ->
                async(Dispatchers.IO) {
                    val s = vp.position.symbol
                    val t = Symbols.typeOf(s)
                    val r = if (vp.key == key) eigen else if (t != AssetType.STOCK && t != AssetType.ETF) null else sperre.withPermit {
                        try { profileFor(s)?.dividendYield } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                    }
                    OrderVorschau0912.Posten(vp.key, vp.value, r)
                }
            }.awaitAll()
        }
        OrderVorschau0912.portfolioReturn(posten, key, eigen, betrag, kauf)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
