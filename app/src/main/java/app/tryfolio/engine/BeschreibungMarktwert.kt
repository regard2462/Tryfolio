package app.tryfolio.engine

// Beschreibungen aus Wikipedia und der Profilquelle nennen oft einen Marktwert von einem fremden Stichtag („mit einer Marktkapitalisierung von
// rund 350 Milliarden Dollar“). Neben der Kennzahl Börsenwert der Seite wirkt das wie ein Widerspruch: Sätze mit einer solchen Zahl entfallen.
// Ebenso entfallen Sätze mit einer Messgröße (Marktanteil, Rang, Umsatz, Mitarbeiter) von einem Stichtag, der mindestens zwei
// Kalenderjahre zurückliegt: Der NVIDIA-Text nannte den Marktanteil bei Desktop-Grafikkarten aus dem zweiten Quartal 2022.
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

    private fun aktuellesJahr(jetzt: Long): Int = (1970L + jetzt / 31_556_952_000L).toInt()

    // Satz mit Messgröße und einem Jahr, das mindestens zwei Kalenderjahre zurückliegt
    internal fun veraltet(satz: String, jetzt: Long = System.currentTimeMillis()): Boolean {
        if (!MESSGROESSE.containsMatchIn(satz)) return false
        // Jahre in Gruendungsangaben ("gegruendet 1993", "founded in 1976", "seit 1998") sind keine Stichtage der Messgroesse
        val jahre = JAHR.findAll(satz).filter { m -> !GRUENDUNG.containsMatchIn(satz.substring(maxOf(0, m.range.first - 28), m.range.first)) }.map { it.value.toInt() }.toList()
        return jahre.isNotEmpty() && jahre.max() <= aktuellesJahr(jetzt) - 2
    }

    // Trennt an Satzenden (Punkt, Leerzeichen, Großbuchstabe oder Ziffer); Zahlen mit Punkt („350.5“) bleiben im Satz
    fun ohneMarktwert(text: String, jetzt: Long = System.currentTimeMillis()): String {
        val saetze = text.split(SATZENDE)
        val rest = saetze.filter { !MARKTWERT.containsMatchIn(it) && !veraltet(it, jetzt) }
        return if (rest.isEmpty() || rest.size == saetze.size) text else rest.joinToString(" ")
    }
}
