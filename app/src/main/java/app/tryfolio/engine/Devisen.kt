package app.tryfolio.engine

import app.tryfolio.data.Quote
import app.tryfolio.market.EzbKurse

// Devisen im Uebungsdepot (0.80): Paare gegen den Euro (EURUSD=X und andere) werden als Kassabestand gehandelt. Kaufen heisst
// Fremdwaehrung gegen Euro tauschen, Verkaufen heisst zurueck. Der Bestand ist eine normale Position: key und symbol sind das
// Paar, qty ist der Betrag in Fremdwaehrung, avgPrice der Einstand in EUR je Einheit Fremdwaehrung. Der Kurs je Einheit ist
// 1 / nativePrice (EURUSD=X meldet Dollar je Euro). Die App ist Gegenpartei, es geht nichts an einen Broker.
object Devisen {

    // Paar gegen den Euro in der Form EUR???=X; EURUSD=X ja, USDJPY=X und EUREUR=X nein
    fun istPaar(symbol: String): Boolean = EzbKurse.paar(symbol)?.let { (basis, gegen) -> basis == "EUR" && gegen != "EUR" } == true

    // Fremdwaehrung des Paars (USD bei EURUSD=X), sonst leer
    fun waehrung(symbol: String): String = if (istPaar(symbol)) EzbKurse.paar(symbol)!!.second else ""

    // Gesamtspanne in Basispunkten je Paargruppe (Suchgruppen.waehrungsGruppe): Hauptwaehrungen eng wie bei Brokern mit
    // knapp einem Pip, Nebenwaehrungen weiter, Schwellenlaender und unbekannte Waehrungen am weitesten.
    const val SPANNE_HAUPT = 3.0
    const val SPANNE_NEBEN = 10.0
    const val SPANNE_SCHWELLEN = 40.0

    fun spanneBps(symbol: String): Double = when (Suchgruppen.waehrungsGruppe(symbol)) {
        "HAUPT" -> SPANNE_HAUPT
        "NEBEN" -> SPANNE_NEBEN
        else -> SPANNE_SCHWELLEN
    }

    // Reihe des Paars als Wert des Bestands: Euro je Einheit Fremdwaehrung ist 1 / Kurs, hoch und tief tauschen.
    fun gekehrt(kerzen: List<app.tryfolio.data.Candle>): List<app.tryfolio.data.Candle> =
        kerzen.filter { it.close > 0 && it.open > 0 && it.high > 0 && it.low > 0 }
            .map { app.tryfolio.data.Candle(it.t, 1.0 / it.open, 1.0 / it.low, 1.0 / it.high, 1.0 / it.close, it.volume) }

    // Euro je Einheit Fremdwaehrung laut Kurs (Mittelkurs); 0 ohne gueltigen Kurs
    fun eurJe(q: Quote?): Double {
        val n = q?.nativePrice ?: return 0.0
        return if (n.isFinite() && n > 0.0) 1.0 / n else 0.0
    }

    // Euro je Einheit Fremdwaehrung an einem Punkt der Kursreihe: die Reihe steht in Euro-Umrechnung zum heutigen Kurs
    // (Wechselkurs des Tages durch heutigen Kurs), nativJetzt ist der heutige Wechselkurs. Ohne beides 0.
    fun einheitswert(reihenWert: Double, nativJetzt: Double): Double {
        val k = reihenWert * nativJetzt
        return if (reihenWert.isFinite() && nativJetzt.isFinite() && k > 0.0) 1.0 / k else 0.0
    }

    // Dasselbe zum Schluss des Vortags; prevClose steht schon durch den heutigen Kurs geteilt (Umrechnung in Euro), der
    // Vortagskurs in Fremdwaehrung je Euro ist also prevClose * nativePrice.
    fun eurJeVortag(q: Quote?): Double {
        val n = q?.nativePrice ?: return 0.0
        val p = q.prevClose * n
        return if (n > 0.0 && p.isFinite() && p > 0.0) 1.0 / p else 0.0
    }

    // Handelszeit: Montag bis Freitag rund um die Uhr (Sonntag ab 22 Uhr UTC bis Freitag 22 Uhr UTC)
    fun offen(now: Long): Boolean {
        val t = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneOffset.UTC)
        return when (t.dayOfWeek) {
            java.time.DayOfWeek.SATURDAY -> false
            java.time.DayOfWeek.SUNDAY -> t.hour >= 22
            java.time.DayOfWeek.FRIDAY -> t.hour < 22
            else -> true
        }
    }
}
