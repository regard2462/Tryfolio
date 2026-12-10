package app.tryfolio.engine

// Kreditspreads nach Ratingklasse (0.88): ICE-BofA-Optionsbereinigte Aufschlaege (OAS) ueber FRED, je Klasse eine Reihe.
// Sie erscheinen als Zeilen im aufgeklappten Hochzins-Spread der Fruehwarnung. FRED verbietet das Speichern, der Abruf
// bleibt wie bei den anderen FRED-Reihen im Arbeitsspeicher; die Quelle steht im Anhang (FredRegeln.zitat).
object KreditSpreads {

    const val AAA = "BAMLC0A1CAAA"
    const val BBB = "BAMLC0A4CBBB"
    const val HOCHZINS = "BAMLH0A0HYM2"
    const val CCC = "BAMLH0A3HYC"

    // Schluessel der Zeile mit der Reihe, in der Reihenfolge der Anzeige (beste Bonitaet zuerst)
    val KLASSEN = listOf("aaa" to AAA, "bbb" to BBB, "hy" to HOCHZINS, "ccc" to CCC)

    // Reihen, die zusaetzlich zum Hochzins-Spread geholt werden
    val ZUSATZ = KLASSEN.filter { it.second != HOCHZINS }

    fun adresse(id: String, von: java.time.LocalDate) = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=$id&cosd=$von"

    // Letzter Wert einer Reihe (Zeit in ms, Aufschlag in Prozentpunkten); null ohne Wert
    fun letzter(reihe: List<Pair<Long, Double>>): Double? = reihe.lastOrNull()?.second?.takeIf { it.isFinite() && it >= 0.0 }

    // Zeilen fuer das Zeichen: Klasse und Aufschlag, der Hochzins-Wert kommt vom Zeichen selbst. Leer, wenn keine
    // Zusatzreihe ankam (dann gaebe es nur eine einzelne Zeile).
    fun zeilen(hochzins: Double, zusatz: Map<String, Double>): List<Pair<String, Double>> {
        if (zusatz.isEmpty()) return emptyList()
        return KLASSEN.mapNotNull { (k, id) -> (if (id == HOCHZINS) hochzins else zusatz[id])?.let { k to it } }
    }
}
