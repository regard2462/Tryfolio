package app.tryfolio.engine

import app.tryfolio.market.Gesamt13f

// [0.88 Welle 2] 13F-Ueberfuellung: Wie dicht ein Wert mit den Meldern der 13F besetzt ist. Reine Rechnung auf der mitgelieferten Datei
// copytrading/gesamt13f.json (Gesamt13f), ohne Netz.
//
// Drei Zahlen, jede mit ihrem Bezug:
// - Belegung: Zahl der Melder, die den Wert halten, geteilt durch alle Melder des Quartals.
// - Veraenderung: Belegung im Quartal minus Belegung im Vorquartal, in Prozentpunkten.
// - Konzentration: Anteil der fuenf groessten Halter am gemeldeten Bestandswert.
// Die Stufe ist der Rang in der Datei: obere 10 Prozent der Werte "dicht", obere 1 Prozent "sehr dicht" besetzt. Verglichen werden nur
// Werte mit mindestens 50 Haltern, ohne Neunotierungen und Abspaltungen (wie die Ranglisten der Copytrading-Seite).
// Grenzen: Die 13F kennt nur US-Wertpapiere und Melder ab 100 Mio. Dollar. Indexhaeuser bilden die groessten fuenf Halter fast immer.
object Ueberfuellung13f {
    const val MIN_HALTER = 50
    const val DICHT_ANTEIL = 0.10
    const val SEHR_DICHT_ANTEIL = 0.01

    enum class Stufe { NORMAL, DICHT, SEHR_DICHT }

    // belegung: 0 bis 1; vorher: Belegung im Vorquartal; rang: 1 = am dichtesten besetzt; von: Zahl der verglichenen Werte (rang und
    // von null, wenn der Wert selbst nicht vergleichbar ist); konzentration: 0 bis 1 oder null ohne Halterliste
    class Ergebnis(
        val halter: Int, val melder: Int, val belegung: Double, val vorher: Double?, val rang: Int?, val von: Int,
        val konzentration: Double?, val stufe: Stufe,
    ) {
        // Aenderung der Belegung in Prozentpunkten; null ohne Vorquartal
        val aenderungPunkte: Double? get() = vorher?.let { (belegung - it) * 100.0 }
    }

    private fun vergleichbar(w: Gesamt13f.Wert) = !w.sonder && w.halter >= MIN_HALTER

    fun rechnen(d: Gesamt13f.Datei?, w: Gesamt13f.Wert?): Ergebnis? {
        if (d == null || w == null || d.melder <= 0 || w.sonder || w.halter <= 0) return null
        val b = w.halter.toDouble() / d.melder
        val vor = if (d.melderVorher > 0 && w.halterVorher > 0) w.halterVorher.toDouble() / d.melderVorher else null
        val konz = if (w.wert > 0.0 && w.top.size >= 3) (w.top.sumOf { it.wert } / w.wert).coerceIn(0.0, 1.0) else null
        if (!vergleichbar(w)) return Ergebnis(w.halter, d.melder, b, vor, null, 0, konz, Stufe.NORMAL)
        val alle = d.werte.values.filter(::vergleichbar)
        val rang = 1 + alle.count { it.halter > w.halter }
        val anteil = rang.toDouble() / alle.size
        val stufe = when {
            anteil <= SEHR_DICHT_ANTEIL -> Stufe.SEHR_DICHT
            anteil <= DICHT_ANTEIL -> Stufe.DICHT
            else -> Stufe.NORMAL
        }
        return Ergebnis(w.halter, d.melder, b, vor, rang, alle.size, konz, stufe)
    }
}
