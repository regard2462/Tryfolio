package app.tryfolio.ui

import app.tryfolio.AppState
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.PortfolioBacktest
import app.tryfolio.engine.PortfolioTools
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

// Own history for the draw in wealth building: the monthly returns of today's holding, calculated back from the prices
// (with dividends, rebalanced annually, like the strategy test). Historical and hypothetical, not a result of the portfolio.
internal sealed interface EigeneHistorie {
    // No holding from which a mix can be formed
    object Fehlt : EigeneHistorie

    // Fewer months of history than PortfolioTools.MIN_HISTORIE_MONATE
    class Kurz(val monate: Int) : EigeneHistorie

    class Da(val renditen: DoubleArray, val von: Long, val bis: Long) : EigeneHistorie {
        val monate: Int get() = renditen.size

        // Mean annual return (geometric) and annual volatility, in percent
        val renditeProzent: Double get() = (exp(renditen.sumOf { ln(1.0 + it) } * 12.0 / renditen.size) - 1.0) * 100.0
        val schwankungProzent: Double get() {
            val m = renditen.average()
            return sqrt(renditen.sumOf { (it - m).pow(2) } / (renditen.size - 1).coerceAtLeast(1)) * sqrt(12.0) * 100.0
        }
    }
}

// Loading path of the history; the screenshot tests set a substitute without network
internal var eigeneHistorieLader: suspend (AppState, List<ValuedPosition>) -> EigeneHistorie = { s, p -> eigeneHistorieLaden(s, p) }

// Loads the prices of the holding (the largest securities, as in the strategy test) and forms the monthly returns of the mix.
internal suspend fun eigeneHistorieLaden(state: AppState, positionen: List<ValuedPosition>): EigeneHistorie {
    val mischung = btDepotMischung(positionen) ?: return EigeneHistorie.Fehlt
    val reihen = BacktestZustand.reihen
    val fehlend = mischung.posten.map { it.symbol }.filter { it !in reihen }
    if (fehlend.isNotEmpty()) {
        val geladen = coroutineScope { fehlend.chunked(6).flatMap { g -> g.map { s -> async { s to btLaden(state, s) } }.awaitAll() } }
        geladen.forEach { (s, r) -> if (r.kurse.size >= 2) reihen[s] = r }
    }
    val posten = mischung.posten.filter { it.prozent > 0 && reihen[it.symbol] != null }
    if (posten.isEmpty()) return EigeneHistorie.Fehlt
    return historieAusKursen(posten.map { reihen.getValue(it.symbol).kurse }, posten.map { it.prozent })
}

// Pure calculation: index of the mix over the common period, from it the monthly returns
internal fun historieAusKursen(kurse: List<List<Pair<Long, Double>>>, gewichte: List<Double>): EigeneHistorie {
    val e = PortfolioBacktest.rechnen(PortfolioBacktest.Eingabe(kurse, gewichte, PortfolioBacktest.Regel(PortfolioBacktest.Takt.JAEHRLICH)))
        ?: return EigeneHistorie.Kurz(0)
    val r = PortfolioTools.monatsrenditen(e.index)
    if (r.size < PortfolioTools.MIN_HISTORIE_MONATE) return EigeneHistorie.Kurz(r.size)
    return EigeneHistorie.Da(r, e.index.first().first, e.index.last().first)
}
