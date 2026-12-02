package app.tryfolio

// Zahlungen eines Werts fuer die Dividendennoten: Ex-Tag in Millisekunden und Betrag je Aktie, alle Zahlungen seit Beginn der Notierung
// in der Handelswaehrung (die Noten rechnen nur mit Verhaeltnissen).
internal suspend fun AppState.faktorZahlungen(symbol: String): List<Pair<Long, Double>> =
    market.gesamtDividendenNativ(symbol).map { it.exDate to it.amount }
