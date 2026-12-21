package app.tryfolio.engine

// [0.76] Quantity and value of the world production of a commodity, broken down by producing countries.
// Quantity per country from the file welt/rohstoffe.json; the world quantity is always the sum of the countries plus the rest without country.
// Value = quantity x price of the year (US dollars, the display converts into the display currency). Without a price there is no value.
object Rohstoffmengen {
    // land null: other countries (rest without country)
    class Zeile(val land: String?, val menge: Double, val anteil: Double, val wert: Double?)

    class Aufschluesselung(
        val einheit: String, val jahr: Int, val welt: Double, val weltWert: Double?, val preisJahr: Int, val preisQuelle: String?,
        val zeilen: List<Zeile>,
    )

    const val QUELLE_MCS = "mcs"
    const val QUELLE_MYB = "myb"

    // Sources of the quantities and production shares of the shown commodities: myb (Minerals Yearbook), otherwise mcs (also without
    // quantities and in older data versions without a source field)
    fun quantitySources(rohstoffe: List<Einflussverzeichnis.Rohstoff>): Set<String> =
        rohstoffe.map { if (it.mengen?.mengenQuelle == QUELLE_MYB) QUELLE_MYB else QUELLE_MCS }.toSet()

    // Shares below 0.01 percent are shown as "< 0,01 %", never as "0,00 %"
    const val ANTEIL_KLEIN = 0.01
    fun isShareSmall(anteil: Double): Boolean = anteil > 0.0 && anteil < ANTEIL_KLEIN

    // Value of a quantity; null without a price
    fun valueFor(menge: Double, preis: Double?): Double? = preis?.let { menge * it }

    // All countries by quantity descending, the rest last; null if the commodity has no quantities (older data versions)
    fun quantityBreakdown(r: Einflussverzeichnis.Rohstoff): Aufschluesselung? {
        val m = r.mengen ?: return null
        val laender = m.laender.filter { it.menge > 0.0 }.sortedWith(compareByDescending<Einflussverzeichnis.LandMenge> { it.menge }.thenBy { it.land })
        val rest = m.rest.coerceAtLeast(0.0)
        val welt = laender.sumOf { it.menge } + rest
        if (welt <= 0.0) return null
        val zeilen = laender.map { Zeile(it.land, it.menge, it.menge / welt * 100.0, valueFor(it.menge, m.preis)) }.toMutableList()
        if (rest > 0.0) zeilen += Zeile(null, rest, rest / welt * 100.0, valueFor(rest, m.preis))
        return Aufschluesselung(m.einheit, m.jahr, welt, valueFor(welt, m.preis), m.preisJahr, m.preisQuelle, zeilen)
    }

    // Capacity of a company's mines: land null is never needed, the countries are sorted by capacity descending
    class KapazitaetZeile(val land: String, val menge: Double, val anteil: Double)

    class Kapazitaet(val einheit: String, val jahr: Int, val gesamt: Double, val verwertbar: Int, val anlagen: Int, val zeilen: List<KapazitaetZeile>) {
        // Not every facility of the company states a capacity
        val luecken: Boolean get() = verwertbar < anlagen
    }

    // Capacity per country; null without a unit for the commodity (no quantities) or without capacity
    fun plantCapacity(r: Einflussverzeichnis.Rohstoff, a: Einflussverzeichnis.Anlage?): Kapazitaet? {
        val einheit = r.mengen?.einheit ?: return null
        if (a == null) return null
        val laender = a.laender.filter { it.menge > 0.0 }.sortedWith(compareByDescending<Einflussverzeichnis.LandMenge> { it.menge }.thenBy { it.land })
        val gesamt = laender.sumOf { it.menge }
        if (gesamt <= 0.0) return null
        return Kapazitaet(einheit, a.jahr, gesamt, a.verwertbar, a.gesamt, laender.map { KapazitaetZeile(it.land, it.menge, it.menge / gesamt * 100.0) })
    }
}
