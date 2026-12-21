package app.tryfolio.engine

import app.tryfolio.market.HistorieJstAbruf
import kotlin.math.sin

// Invented sample table in the layout of the Excel sheet of the Jorda-Schularick-Taylor database (one row per country and year,
// columns iso, year, cpi, eq_tr, bond_tr, housing_tr, stir, crisisJST, tloans, gdp), 18 countries from 1870 to 2020.
// The numbers follow fixed formulas so that tests can recompute results independently:
// - Prices rise by 2 % per year; Germany jumps a thousandfold each year 1922 to 1924 (hyperinflation).
// - Canada and Ireland have no return columns, Australia has the text „NA“ for stocks up to 1875.
// - Crisis years per country: 1873 plus position, 1930 plus remainder of position divided by 3, 2007.
internal object JstTestdaten {

    val LAENDER = listOf("AUS", "BEL", "CAN", "CHE", "DEU", "DNK", "ESP", "FIN", "FRA", "GBR", "IRL", "ITA", "JPN", "NLD", "NOR", "PRT", "SWE", "USA")
    val OHNE_RENDITEN = setOf("CAN", "IRL")
    const val ERSTES = 1870
    const val ENDE = 2020

    val KOPF = listOf("iso", "year", "cpi", "eq_tr", "bond_tr", "housing_tr", "stir", "crisisJST", "tloans", "gdp")

    fun placeFor(a3: String) = LAENDER.indexOf(a3)

    // Nominal returns and interest rate (in percent) per country and year
    fun stocksOf(a3: String, j: Int) = 0.085 + 0.19 * sin(0.83 * j + 1.9 * placeFor(a3) + 0.4)
    fun bondSeries(a3: String, j: Int) = 0.045 + 0.04 * sin(0.6 * j + placeFor(a3))
    fun realEstateTestData(a3: String, j: Int) = 0.06 + 0.05 * sin(0.3 * j + placeFor(a3) + 1.5)
    fun rateAt(a3: String, j: Int) = 3.0 + 1.5 * sin(0.2 * j + placeFor(a3))

    // Price index: 2 % per year; in Germany times a thousand for each year of the hyperinflation
    fun priceFor(a3: String, j: Int): Double {
        var p = 100.0
        for (y in ERSTES + 1..j) {
            p *= 1.02
            if (a3 == "DEU" && y in 1922..1924) p *= 1000.0
        }
        return p
    }

    fun crisisPeriods(a3: String): List<Int> = listOf(1873 + placeFor(a3), 1930 + placeFor(a3) % 3, 2007).sorted()

    // Loans and economic output; credit to GDP varies between 30 and 100 percent
    fun creditText(a3: String, j: Int): Pair<Double, Double> {
        val bip = 1000.0 + 8.0 * (j - ERSTES)
        return bip * (0.65 + 0.35 * sin(0.45 * j + 0.5 * placeFor(a3))) to bip
    }

    // The sheet's rows as GdpNowAtlanta.zeilen delivers them: column to text, empty ones are missing
    fun linesFor(): List<Map<Int, String>> {
        val aus = ArrayList<Map<Int, String>>()
        aus += KOPF.indices.associateWith { KOPF[it] }
        for (a3 in LAENDER) for (j in ERSTES..ENDE) {
            val z = HashMap<Int, String>()
            z[0] = a3
            z[1] = j.toString()
            z[2] = priceFor(a3, j).toString()
            if (a3 !in OHNE_RENDITEN) {
                z[3] = if (a3 == "AUS" && j <= 1875) "NA" else stocksOf(a3, j).toString()
                z[4] = bondSeries(a3, j).toString()
                z[5] = realEstateTestData(a3, j).toString()
            }
            z[6] = rateAt(a3, j).toString()
            z[7] = if (j in crisisPeriods(a3)) "1" else "0"
            val (kr, bip) = creditText(a3, j)
            z[8] = kr.toString()
            z[9] = bip.toString()
            aus += z
        }
        return aus
    }

    val text: String by lazy { HistorieJstAbruf.convertAmount(linesFor(), "2026-11-29")!! }
    val datei: HistorieJst.Datei by lazy { HistorieJst.readFrom(text)!! }
}
