package app.tryfolio

import app.tryfolio.data.Candle
import app.tryfolio.engine.Gesamtrendite
import app.tryfolio.engine.Kaufkraft
import app.tryfolio.market.Symbols

// Lange Gesamtrendite eines Werts (seit Beginn der Notierung, Dividenden am Ex-Tag wiederangelegt) mit der Handelswaehrung, fuer
// Rueckgang und rollierende Renditen im Kennzahlen-Vergleich. Die Kurse stehen in Handelswaehrung, die Renditen sind also die
// der Waehrung, in der der Wert notiert. Ohne lange Historie gilt die Reihe der letzten zehn Jahre (ohne Umrechnung in Handelswaehrung,
// aber mit gleicher Rendite, weil nur ein fester Faktor dazwischen liegt).
internal class LangeGesamtreihe(val kerzen: List<Candle>, val waehrung: String?)

// Abrufwege der Ansicht; die Bildtests setzen Ersaetze ohne Netz
internal object Gesamtreihen {
    var reihe: suspend (AppState, String) -> LangeGesamtreihe = { s, sym -> s.langeGesamtreiheAbrufen(sym) }
    var preiseUsa: suspend (AppState) -> List<Kaufkraft.Monat> = { it.verbraucherpreiseUsa() }
    var preiseEuro: suspend (AppState) -> List<Kaufkraft.Monat> = { it.verbraucherpreiseEuro() }
}

internal suspend fun AppState.langeGesamtreiheAbrufen(symbol: String): LangeGesamtreihe {
    val waehrung = runCatching { market.handelswaehrung(symbol) }.getOrNull()
    val roh = gesamtHistorie(symbol)
    if (roh.size < 300) return LangeGesamtreihe(dailyGesamt(symbol), waehrung)
    val divs = if (Gesamtrendite.traegtDividenden(Symbols.typeOf(symbol))) {
        runCatching { market.gesamtDividendenNativ(symbol) }.getOrDefault(emptyList()).map { it.exDate to it.amount }
    } else emptyList()
    return LangeGesamtreihe(Gesamtrendite.reihe(roh, divs), waehrung)
}
