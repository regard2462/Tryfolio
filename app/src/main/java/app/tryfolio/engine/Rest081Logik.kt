package app.tryfolio.engine

// Kleine Logik der letzten Korrekturen aus dem Nutzertest (0.81, Reste aus Runde 3 und 4); die Oberflaeche ruft nur auf.
object Rest081Logik {

    // Kryptowerte laufen als "BTC-EUR", ihre Kurse stehen in der Anzeigewaehrung: Das Kuerzel nennt nur die Waehrung ("BTC").
    fun anzeigeKuerzel(symbol: String, krypto: Boolean): String =
        if (krypto && symbol.contains('-')) symbol.substringBefore('-').ifBlank { symbol } else symbol

    // Kurzer Name an Punkten in Grafiken: Kryptokuerzel ohne Gegenwaehrung, Devisenpaare und andere Kennungen mit "=" oder "-"
    // als Name, sonst das Symbol ohne Boersenendung.
    fun grafikKuerzel(symbol: String, name: String, krypto: Boolean, devise: Boolean): String = when {
        krypto -> anzeigeKuerzel(symbol, true)
        devise -> name.ifBlank { symbol }
        else -> symbol.substringBefore('.').ifBlank { symbol }
    }

    // Unter dieser Prozentzahl steht "unter 0,01 %" statt einer auf 0,00 gerundeten Zahl.
    const val ANTEIL_KLEIN = 0.01

    fun anteilKlein(prozent: Double): Boolean = prozent < ANTEIL_KLEIN

    // Anteil der festen Gebuehr am Gegenwert in Prozent; null ohne Gegenwert.
    fun gebuehrAnteil(gebuehr: Double, gegenwert: Double): Double? =
        if (gegenwert.isFinite() && gegenwert > 0 && gebuehr.isFinite() && gebuehr >= 0) gebuehr / gegenwert * 100.0 else null

    // Rotation: Bei so vielen Plaetzen wie Werten und ohne absolutes Momentum bleibt jeder Wert im Depot; der Unterschied zu
    // Kaufen und Halten ist dann nur das monatliche Angleichen der Gewichte.
    fun rotationBleibtAlles(plaetze: Int, werte: Int, absolut: Boolean): Boolean = !absolut && werte > 0 && plaetze >= werte

    // Vorzeichenbehaftete Zahl fuer Prozentpunkte ("+4,4"); der Aufrufer formatiert den Betrag.
    fun vorzeichen(v: Double, nachkommastellen: Int): String {
        val f = Math.pow(10.0, nachkommastellen.toDouble())
        val null_ = Math.round(Math.abs(v) * f) == 0L
        return if (null_) "" else if (v > 0) "+" else "−"
    }

    // Namen der Positionen, die nicht in die Rechnung kamen (zu kurze Kursreihe), in der Reihenfolge der Auswahl.
    fun fehlende(alle: List<Pair<String, String>>, dabei: List<Pair<String, String>>): List<String> {
        val da = dabei.map { it.first }.toSet()
        return alle.filter { it.first !in da }.map { it.second }
    }
}
