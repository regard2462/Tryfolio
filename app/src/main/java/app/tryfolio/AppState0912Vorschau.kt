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

// Vorher-Nachher-Vorschau im Orderblatt (09.12.2026): die Teile, die Daten laden. Die Rechnung steht in engine/OrderVorschau0912.kt.

private fun mitMenge(basis: List<ValuedPosition>, key: String, name: String, symbol: String, menge: Double, kurs: Double, kauf: Boolean): List<ValuedPosition>? {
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

// Branche, Land (Anteile am ganzen Depot) und Klumpen vor und nach der Order mit den ETF-Bestaenden, die die Durchschau des Depots laedt. null ohne Wertpapier
// (Hebelprodukte und Devisen zaehlen nicht in die Durchschau) oder wenn die Rechnung scheitert.
suspend fun AppState.orderVorschauDurchschau0912(key: String, name: String, symbol: String, menge: Double, kurs: Double, kauf: Boolean): OrderVorschau0912.Durchschau? {
    val basis = valuation.value.positions
    val nachher = mitMenge(basis, key, name, symbol, menge, kurs, kauf) ?: return null
    return try {
        val (vor, nach) = depotDurchschauMehrere085(listOf(basis, nachher))
        val v = valuation.value
        val depot = v.securities + v.cash
        withContext(Dispatchers.Default) { OrderVorschau0912.durchschau(vor, nach, depot, depot - app.tryfolio.engine.Trading.FEE) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

// Dividendenrendite des Depots vor und nach der Order; null, wenn der Wert keine Dividende zahlt oder nichts bekannt ist.
// Der gehandelte Wert wird wie auf seiner Seite gerechnet (DividendenUeberblick), die anderen Positionen mit der Rendite aus ihrem Profil.
suspend fun AppState.orderVorschauRendite0912(key: String, symbol: String, betrag: Double, kauf: Boolean): OrderVorschau0912.VorNach? {
    val typ = Symbols.typeOf(symbol)
    if (typ != AssetType.STOCK && typ != AssetType.ETF) return null
    return try {
        val p = profileFor(symbol) ?: return null
        val quote = quotes.value[symbol]
        val kursEuro = quote?.price ?: 0.0
        val inEuro = quote?.takeIf { it.nativePrice > 0 && it.price > 0 }?.let { it.price / it.nativePrice } ?: 0.0
        val w = DividendenUeberblick.werte(
            dividendenVerlauf(symbol), p.dividendYield, p.payoutRatio, p.exDividendDate, p.dividendDate, kursEuro,
            jeAktieProfilEuro = p.dividendRate * inEuro, land = app.tryfolio.engine.Alarmarten.land(symbol),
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
        OrderVorschau0912.depotRendite(posten, key, eigen, betrag, kauf)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
