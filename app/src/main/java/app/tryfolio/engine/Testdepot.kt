package app.tryfolio.engine

import app.tryfolio.data.Position
import app.tryfolio.data.Valuation
import app.tryfolio.data.ValuedPosition

// Own test portfolio of the crash test: per security an amount in euros, separate from the real portfolio.
object Testdepot {
    data class Eintrag(val symbol: String, val name: String, val betrag: Double)

    // One line per security: symbol, amount and name separated by tab.
    fun persist(eintraege: List<Eintrag>): String =
        eintraege.filter { it.symbol.isNotBlank() && it.betrag.isFinite() && it.betrag > 0 }
            .joinToString("\n") { it.symbol.clean() + "\t" + it.betrag.toString() + "\t" + it.name.clean() }

    fun loadFrom(text: String): List<Eintrag> =
        text.lines().mapNotNull { zeile ->
            val teile = zeile.split('\t')
            if (teile.size < 2) return@mapNotNull null
            val symbol = teile[0].trim()
            val betrag = teile[1].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return@mapNotNull null
            if (symbol.isEmpty()) null else Eintrag(symbol, teile.getOrNull(2)?.trim().orEmpty().ifEmpty { symbol }, betrag)
        }.distinctBy { it.symbol }

    // Starting point from the real portfolio: value per underlying in euros, derivatives stay out.
    fun entriesFromPortfolio(positionen: List<ValuedPosition>): List<Eintrag> =
        positionen.filter { it.position.derivative == null && it.value > 0 }
            .groupBy { it.position.symbol }
            .map { (symbol, liste) -> Eintrag(symbol, liste.first().position.name, roundValue(liste.sumOf { it.value })) }
            .sortedByDescending { it.betrag }

    // Amount as value of the position (units = euros, price 1), so that the crisis calculation stays the same.
    fun valuationOf(eintraege: List<Eintrag>): Valuation {
        val positionen = eintraege.filter { it.betrag > 0 }.map { e ->
            ValuedPosition(
                Position(key = e.symbol, name = e.name, symbol = e.symbol, qty = e.betrag, avgPrice = 1.0, openedAt = 0L),
                price = 1.0, prevPrice = 1.0,
            )
        }
        return Valuation(positions = positionen, cash = 0.0, deposited = positionen.sumOf { it.invested })
    }

    private fun roundValue(v: Double): Double = Math.round(v * 100.0) / 100.0

    private fun String.clean(): String = replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()
}
