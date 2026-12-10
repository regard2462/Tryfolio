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

// Eigene Historie fuer die Ziehung im Vermoegensaufbau: die Monatsrenditen des heutigen Bestands, rueckgerechnet aus den Kursen
// (mit Dividenden, jaehrlich umgeschichtet, wie der Strategietest). Historisch und hypothetisch, kein Ergebnis des Depots.
internal sealed interface EigeneHistorie {
    // Kein Bestand, aus dem sich eine Mischung bilden laesst
    object Fehlt : EigeneHistorie

    // Weniger Monate Verlauf als PortfolioTools.MIN_HISTORIE_MONATE
    class Kurz(val monate: Int) : EigeneHistorie

    class Da(val renditen: DoubleArray, val von: Long, val bis: Long) : EigeneHistorie {
        val monate: Int get() = renditen.size

        // Mittlere Rendite pro Jahr (geometrisch) und Schwankung pro Jahr, in Prozent
        val renditeProzent: Double get() = (exp(renditen.sumOf { ln(1.0 + it) } * 12.0 / renditen.size) - 1.0) * 100.0
        val schwankungProzent: Double get() {
            val m = renditen.average()
            return sqrt(renditen.sumOf { (it - m).pow(2) } / (renditen.size - 1).coerceAtLeast(1)) * sqrt(12.0) * 100.0
        }
    }
}

// Ladeweg der Historie; die Bildtests setzen einen Ersatz ohne Netz
internal var eigeneHistorieLader: suspend (AppState, List<ValuedPosition>) -> EigeneHistorie = { s, p -> eigeneHistorieLaden(s, p) }

// Laedt die Kurse des Bestands (die groessten Werte, wie im Strategietest) und bildet die Monatsrenditen der Mischung.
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

// Reine Rechnung: Index der Mischung ueber den gemeinsamen Zeitraum, daraus die Monatsrenditen
internal fun historieAusKursen(kurse: List<List<Pair<Long, Double>>>, gewichte: List<Double>): EigeneHistorie {
    val e = PortfolioBacktest.rechnen(PortfolioBacktest.Eingabe(kurse, gewichte, PortfolioBacktest.Regel(PortfolioBacktest.Takt.JAEHRLICH)))
        ?: return EigeneHistorie.Kurz(0)
    val r = PortfolioTools.monatsrenditen(e.index)
    if (r.size < PortfolioTools.MIN_HISTORIE_MONATE) return EigeneHistorie.Kurz(r.size)
    return EigeneHistorie.Da(r, e.index.first().first, e.index.last().first)
}
