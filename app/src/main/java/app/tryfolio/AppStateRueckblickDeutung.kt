package app.tryfolio

import app.tryfolio.data.Range
import app.tryfolio.engine.BewegungsDeutung
import app.tryfolio.engine.Tagesrueckblick
import kotlin.math.abs

// Vielfaches der ueblichen Tagesschwankung (BewegungsDeutung.sigma) fuer die staerksten Bewegungen im Depot, aus den Tagesschluessen der
// letzten sechs Monate. Die letzte Kerze ist die des Tages und zaehlt nicht zur ueblichen Schwankung. Ohne genug Daten fehlt der Wert.
internal suspend fun AppState.rueckblickSigmen(positionen: List<Tagesrueckblick.Position>): Map<String, Double> {
    val aus = HashMap<String, Double>()
    val staerkste = positionen.filter { abs(it.prozent) >= Tagesrueckblick.MIN_PROZENT && it.wert > 0 }
        .sortedByDescending { abs(it.aenderung) }.take(Tagesrueckblick.BEWEGUNGEN)
    for (p in staerkste) {
        val schluesse = runCatching { market.candles(p.symbol, Range.M6) }.getOrDefault(emptyList()).map { it.close }.filter { it > 0.0 }
        val s = BewegungsDeutung.sigma(p.prozent, BewegungsDeutung.veraenderungen(schluesse.dropLast(1))) ?: continue
        aus[p.symbol] = s
    }
    return aus
}
