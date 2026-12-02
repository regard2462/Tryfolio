package app.tryfolio.engine

// Kleine Rechnungen der Korrekturen nach der vierten Testrunde (0.81), ohne Netz und Oberflaeche.
object Runde4Logik {

    // Zeile unter dem Kurs: Handelszeiten und Kennzeichnung "Live" oder "verzoegert", getrennt durch einen Punkt. Ohne Handelszeiten (Krypto
    // handelt rund um die Uhr) steht die Kennzeichnung allein, nie mit fuehrendem Trennpunkt.
    fun mitLive(zeiten: String, kennzeichnung: String): String =
        listOf(zeiten, kennzeichnung).filter { it.isNotBlank() }.joinToString(" · ")

    // Kurs in Pence (GBX, GBp) als Pfund; alles andere bleibt, wie es ist.
    fun pfund(kurs: Double, waehrung: String): Pair<Double, String> =
        if (waehrung == "GBX" || waehrung == "GBp") kurs / 100.0 to "GBP" else kurs to waehrung

    // Prozente eines Satzes von Anteilen, die zusammen genau 100 ergeben (Rundung nach dem groessten Rest). Ganzzahlen, in der
    // Reihenfolge der Eingabe; leere Eingabe oder Summe null ergibt lauter Nullen.
    fun auf100(anteile: List<Double>): List<Int> {
        val summe = anteile.sumOf { it.coerceAtLeast(0.0) }
        if (anteile.isEmpty() || !(summe > 0.0)) return anteile.map { 0 }
        val roh = anteile.map { it.coerceAtLeast(0.0) / summe * 100.0 }
        val unten = roh.map { Math.floor(it).toInt() }.toMutableList()
        var rest = 100 - unten.sum()
        val reihenfolge = roh.indices.sortedByDescending { roh[it] - unten[it] }
        var i = 0
        while (rest > 0 && reihenfolge.isNotEmpty()) {
            unten[reihenfolge[i % reihenfolge.size]]++
            rest--
            i++
        }
        return unten
    }
}
