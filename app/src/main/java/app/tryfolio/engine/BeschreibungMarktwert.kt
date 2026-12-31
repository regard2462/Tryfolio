package app.tryfolio.engine

// Descriptions from Wikipedia and the profile source often name a market value from an unrelated reference date („mit einer Marktkapitalisierung von
// rund 350 Milliarden Dollar“). Next to the page's metric Börsenwert this looks like a contradiction: sentences with such a number are dropped.
// Likewise dropped are sentences with a measure (market share, rank, revenue, employees) from a reference date that is at least two
// calendar years back: the NVIDIA text named the market share for desktop graphics cards from the second quarter of 2022.
object BeschreibungMarktwert {
    private val MARKTWERT = Regex(
        "(?i)(market capitali[sz]ation|market cap\\b|marktkapitalisierung|b[oö]rsenwert|b[oö]rsenkapitalisierung|market value of)[^.]{0,80}?\\d",
    )

    private val MESSGROESSE = Regex(
        "(?i)\\b(market share|marktanteil|anteil am markt|ranked|rank(ed|ing)?\\b|rang\\b|größte[rn]? (hersteller|anbieter)|largest (maker|vendor|manufacturer|supplier)|" +
            "revenue|\\bumsatz\\b|employees|mitarbeiter|beschäftigte)",
    )

    private val JAHR = Regex("\\b(19|20)\\d{2}\\b")

    private val GRUENDUNG = Regex("(?i)(gegründet|gegründung|founded|since|seit|established|incorporated|gründung)[^.]{0,24}$")

    private val SATZENDE = Regex("(?<=[.!?])\\s+(?=[\\p{Lu}\\d„\"])")

    private fun currentYear(jetzt: Long): Int = (1970L + jetzt / 31_556_952_000L).toInt()

    // Sentence with a measure and a year that is at least two calendar years back
    internal fun isOutdated(satz: String, jetzt: Long = System.currentTimeMillis()): Boolean {
        if (!MESSGROESSE.containsMatchIn(satz)) return false
        // Years in founding statements ("gegruendet 1993", "founded in 1976", "seit 1998") are not reference dates of the measure
        val jahre = JAHR.findAll(satz).filter { m -> !GRUENDUNG.containsMatchIn(satz.substring(maxOf(0, m.range.first - 28), m.range.first)) }.map { it.value.toInt() }.toList()
        return jahre.isNotEmpty() && jahre.max() <= currentYear(jetzt) - 2
    }

    // Splits at sentence ends (period, space, capital letter or digit); numbers with a period („350.5“) stay within the sentence
    fun withoutMarketValue(text: String, jetzt: Long = System.currentTimeMillis()): String {
        val saetze = text.split(SATZENDE)
        val rest = saetze.filter { !MARKTWERT.containsMatchIn(it) && !isOutdated(it, jetzt) }
        return if (rest.isEmpty() || rest.size == saetze.size) text else rest.joinToString(" ")
    }
}
