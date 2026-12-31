package app.tryfolio.engine

// [Globus Gesten 0.70] World economy from the IMF series: growth per year, shift of the shares of world GDP
// (purchasing power) and climbers. Computes only with the data set, without UI.
object WeltAusblick {
    // Economic areas of the share chart; EURO combines the members of the euro area.
    const val EURO = "EURO"
    val RAEUME = listOf("CHN", "USA", "IND", EURO, "JPN")
    private val EURO_LAENDER = listOf(
        "AUT", "BEL", "BGR", "HRV", "CYP", "EST", "FIN", "FRA", "DEU", "GRC", "IRL", "ITA", "LVA", "LTU", "LUX", "MLT", "NLD", "PRT", "SVK", "SVN", "ESP",
    )

    // Number of years before the current one that the bar history shows
    const val JAHRE_ZURUECK = 5

    // Minimum size (billion dollars in the current year) for the list of the fastest growers
    const val MIN_BIP = 100.0

    data class Balken(val jahr: Int, val wert: Double, val prognose: Boolean)

    // World growth from jahr - JAHRE_ZURUECK to the last year of the forecast. From the current year on, a value counts as forecast.
    fun barFor(d: Imf.Datensatz, jahr: Int): List<Balken> {
        val reihe = d.werte[Imf.WACHSTUM]?.get(Imf.WELT).orEmpty()
        return reihe.keys.filter { it >= jahr - JAHRE_ZURUECK }.sorted().map { Balken(it, reihe.getValue(it), it >= jahr) }
    }

    fun latestCommonYear(d: Imf.Datensatz): Int? = d.werte[Imf.WACHSTUM]?.get(Imf.WELT)?.keys?.maxOrNull()

    // Average per year and total growth in percent over the years after `von` to `bis` (compound interest)
    data class Zuwachs(val von: Int, val bis: Int, val proJahr: Double, val gesamt: Double)

    fun growthIncrease(d: Imf.Datensatz, von: Int, bis: Int): Zuwachs? {
        val reihe = d.werte[Imf.WACHSTUM]?.get(Imf.WELT) ?: return null
        if (bis <= von) return null
        var faktor = 1.0
        for (j in von + 1..bis) faktor *= 1.0 + (reihe[j] ?: return null) / 100.0
        return Zuwachs(von, bis, (Math.pow(faktor, 1.0 / (bis - von)) - 1.0) * 100.0, (faktor - 1.0) * 100.0)
    }

    // Share of world GDP (purchasing power) in percent; for EURO the sum of the members. null without figures.
    fun shareOf(d: Imf.Datensatz, raum: String, jahr: Int): Double? {
        val reihe = d.werte[Imf.WELT_ANTEIL] ?: return null
        val codes = if (raum == EURO) EURO_LAENDER else listOf(raum)
        val werte = codes.mapNotNull { reihe[it]?.get(jahr) }
        return if (werte.isEmpty()) null else werte.sum()
    }

    data class Verschiebung(val raum: String, val anteile: List<Pair<Int, Double>>) {
        val aenderung: Double get() = anteile.last().second - anteile.first().second
    }

    // Shares of the areas in the given years; areas without figures are dropped.
    fun dayShift(d: Imf.Datensatz, jahre: List<Int>): List<Verschiebung> = RAEUME.mapNotNull { r ->
        val a = jahre.mapNotNull { j -> shareOf(d, r, j)?.let { j to it } }
        if (a.size == jahre.size) Verschiebung(r, a) else null
    }

    data class Schnitt(val code: String, val wert: Double)

    // Large countries with the highest average growth from jahr + 1 to bis.
    fun fastestGrowing(d: Imf.Datensatz, jahr: Int, bis: Int, n: Int = 3): List<Schnitt> {
        if (bis <= jahr) return emptyList()
        return Imf.countryCodes(d).mapNotNull { c ->
            if ((Imf.valueFor(d, Imf.BIP, c, jahr) ?: 0.0) < MIN_BIP) return@mapNotNull null
            val w = (jahr + 1..bis).map { Imf.valueFor(d, Imf.WACHSTUM, c, it) ?: return@mapNotNull null }
            Schnitt(c, w.average())
        }.sortedByDescending { it.wert }.take(n)
    }

    data class Platz(val code: String, val von: Int, val bis: Int)

    // Countries that gain the most places in the ranking by economic output (dollars) up to the year `bis`.
    fun rankClimbers(d: Imf.Datensatz, jahr: Int, bis: Int, oben: Int = 30, n: Int = 3): List<Platz> {
        fun rankOf(j: Int): Map<String, Int> =
            Imf.countryCodes(d).mapNotNull { c -> Imf.valueFor(d, Imf.BIP, c, j)?.let { c to it } }
                .sortedByDescending { it.second }.mapIndexed { i, p -> p.first to i + 1 }.toMap()
        if (bis <= jahr) return emptyList()
        val a = rankOf(jahr); val b = rankOf(bis)
        return a.mapNotNull { (c, r0) -> b[c]?.let { r1 -> if (r1 < r0 && r1 <= oben) Platz(c, r0, r1) else null } }
            .sortedWith(compareByDescending<Platz> { it.von - it.bis }.thenBy { it.bis }).take(n)
    }

    // Contribution of an area to world growth: growth times share of world economic output, in percentage points per year.
    // schnitt: the area's growth averaged over the forecast years, frueher: averaged over the five years before.
    data class Beitrag(val raum: String, val punkte: Double, val schnitt: Double, val frueher: Double?) {
        // Difference in growth compared with the last five years in percentage points
        val aenderung: Double? get() = frueher?.let { schnitt - it }
    }

    // Growth of an area in year j; for EURO the share-weighted mean of the members with figures.
    fun growthOf(d: Imf.Datensatz, raum: String, j: Int): Double? {
        if (raum != EURO) return Imf.valueFor(d, Imf.WACHSTUM, raum, j)
        var summe = 0.0; var gewicht = 0.0
        for (c in EURO_LAENDER) {
            val w = Imf.valueFor(d, Imf.WACHSTUM, c, j) ?: continue
            val a = Imf.valueFor(d, Imf.WELT_ANTEIL, c, j) ?: continue
            summe += w * a; gewicht += a
        }
        return if (gewicht > 0.0) summe / gewicht else null
    }

    private fun meanOf(werte: List<Double?>): Double? = werte.takeIf { it.isNotEmpty() && it.all { w -> w != null } }?.map { it!! }?.average()

    // Contributions of the largest areas to world growth in the years jahr + 1 to bis (share in year `jahr`). The rest of
    // world growth appears at the end as the contribution of the others. null if world growth or shares are missing.
    fun growthContributions(d: Imf.Datensatz, jahr: Int, bis: Int): Pair<List<Beitrag>, Double>? {
        if (bis <= jahr) return null
        val welt = growthIncrease(d, jahr, bis)?.proJahr ?: return null
        val liste = RAEUME.mapNotNull { r ->
            val a = shareOf(d, r, jahr) ?: return@mapNotNull null
            val nun = meanOf((jahr + 1..bis).map { growthOf(d, r, it) }) ?: return@mapNotNull null
            val frueher = meanOf((jahr - JAHRE_ZURUECK until jahr).map { growthOf(d, r, it) })
            Beitrag(r, nun * a / 100.0, nun, frueher)
        }.sortedByDescending { it.punkte }
        if (liste.isEmpty()) return null
        return liste to (welt - liste.sumOf { it.punkte })
    }

    // The IMF's fixed explanatory text applies only to its own outlook: after seven months or with a later
    // forecast horizon in the data set (new outlook) it is dropped. The October 2026 outlook reaches to 2031.
    const val AUSBLICK_JAHR = 2026
    const val AUSBLICK_MONAT = 10
    const val AUSBLICK_HORIZONT = 2031
    const val AUSBLICK_MONATE = 7

    fun doesRationaleApply(heute: java.time.LocalDate, letztesJahr: Int?): Boolean {
        if (letztesJahr != null && letztesJahr > AUSBLICK_HORIZONT) return false
        val ende = java.time.LocalDate.of(AUSBLICK_JAHR, AUSBLICK_MONAT, 1).plusMonths(AUSBLICK_MONATE.toLong())
        return heute.isBefore(ende)
    }
}
