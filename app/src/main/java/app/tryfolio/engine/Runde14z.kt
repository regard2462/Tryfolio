package app.tryfolio.engine

// Round 14, part z: crash in the backtest, implausible metrics also from remembered fetches, and small items from the retests.
// Pure calculation, testable without network.
object Runde14z {

    // ------------------------------------------------------------ List with selected index (1757)

    // Selected entry of a list with anzahl entries: always a valid index, 0 for an empty list.
    fun validIndex(gewaehlt: Int, anzahl: Int): Int = gewaehlt.coerceIn(0, (anzahl - 1).coerceAtLeast(0))

    // After "Mischung entfernen" (remove mix) the first mix is active (null if there is none left: then 0).
    fun indexAfterRemoval(anzahlNachher: Int): Int = validIndex(0, anzahlNachher)

    // A result computed in the background only applies as long as it belongs to exactly as many entries as are now displayed.
    fun isResultMatching(ergebnisZahl: Int, eintraege: Int): Boolean = ergebnisZahl == eintraege

    // Remembered position of a selection in a series of points of length anzahl: only applies if it still lies in the series; otherwise the point
    // with the smallest abstand (e.g. to the price), 0 without points.
    fun placeOf(gemerkt: Int?, anzahl: Int, abstand: (Int) -> Double): Int =
        gemerkt?.takeIf { it in 0 until anzahl } ?: (0 until anzahl).minByOrNull(abstand) ?: 0

    // ------------------------------------------------------------ Bubbles without room for the name (1754)

    // Numbers for the bubbles whose name found no room in the picture: per position in the order of positionen (largest first) 1, 2, ...
    fun markerNumbers(positionen: List<Int>, platziert: Set<Int>): Map<Int, Int> {
        val aus = LinkedHashMap<Int, Int>()
        for (p in positionen) if (p !in platziert) aus[p] = aus.size + 1
        return aus
    }

    // ------------------------------------------------------------ Date in names (1753)

    private val MONAT = Regex("""(\d{1,2}\.) (?=(?:Jan|Feb|Mär|Mrz|Mar|Apr|Mai|May|Jun|Jul|Aug|Sep|Okt|Oct|Nov|Dez|Dec)[a-zäöü]*\.?(?![A-Za-zäöü]))""")

    // Day and month stay together ("04. Dez."): a non-breaking space between them so that a line does not break there.
    fun joinedDate(text: String): String = if (text.indexOf('.') < 0) text else MONAT.replace(text, "$1 ")

    // ------------------------------------------------------------ Data state (1706)

    // A held comparison line (exchange closed) only gets a note from this duration on
    const val HALTE_MIN_MS = 20 * 60_000L

    // ------------------------------------------------------------ Banks in the stock finder (1702)

    // Banks and insurers are valued by price-to-book ratio: it is in the row even if it is not among the three
    // strongest reasons.
    fun shouldAlwaysShowPb(branche: String, schonDrin: Boolean): Boolean = !schonDrin && Bewertungsblick.isBalanceSheetBusiness(branche)

    // ------------------------------------------------------------ Evidence of the influence directories (1755)

    // Understandable text for the evidence lines of the manual lists (bottleneck, area of tension, climate); null for any other evidence.
    fun listProofLabel(beleg: String, deutsch: Boolean): String? = when {
        beleg.startsWith("Handliste der Route") ->
            if (deutsch) "Auf der Liste der Werte, die an dieser Route hängen (IWF PortWatch)" else "On the list of stocks that depend on this route (IMF PortWatch)"
        beleg.startsWith("Handliste der Region") ->
            if (deutsch) "Auf der Liste der Werte, die von Spannungen in dieser Region betroffen sind (GDELT)" else "On the list of stocks exposed to tensions in this region (GDELT)"
        beleg.startsWith("Handliste Agrarwerte") ->
            if (deutsch) "Agrarwert, reagiert auf El Niño und La Niña (NOAA)" else "Agricultural stock, reacts to El Niño and La Niña (NOAA)"
        else -> null
    }

    // ------------------------------------------------------------ Implausible metrics (1750)

    // Expected EPS from the first usable source: Yahoo value, analyst estimate of the current and the next
    // year, value from the bulk query, otherwise price divided by the expected P/E. null if none is there.
    fun expectedEps(vararg quellen: Double?, kurs: Double? = null, kgvErwartet: Double? = null): Double? {
        for (q in quellen) if (q != null && q.isFinite() && q > 0.0) return q
        if (kurs != null && kgvErwartet != null && kurs.isFinite() && kgvErwartet.isFinite() && kurs > 0.0 && kgvErwartet > 0.0) return kurs / kgvErwartet
        return null
    }

    // The same rule as in the stock finder (Runde13b): earnings of the last twelve months more than 2.4 times above the expectation and P/E under 5.
    // If the expectation is missing, nothing can be checked (false).
    fun isEarningsUnusable(epsLetzte: Double?, epsErwartet: Double?, kgv: Double?): Boolean =
        Runde13b.isTrailingUnusable(epsLetzte?.takeIf { it > 0.0 }, epsErwartet, kgv)
}
