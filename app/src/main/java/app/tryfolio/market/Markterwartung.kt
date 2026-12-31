package app.tryfolio.market

// „Was der Markt erwartet“ („What the market expects“, since 5.92): for fixed topics the matching event on Polymarket, found via the
// open search (see Prognose). The prices are the probabilities that the bettors give an outcome.
object Markterwartung {

    // NAECHSTES: the event that ends first (e.g. the next rate meeting); VOLUMEN: the most traded one.
    enum class Wahl { NAECHSTES, VOLUMEN }

    data class Thema(val schluessel: String, val suche: String, val muster: Regex, val wahl: Wahl)

    private fun r(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    // Display order.
    val THEMEN = listOf(
        Thema("fed", "fed decision", r("^Fed decision in"), Wahl.NAECHSTES),
        Thema("fed_jahr", "how many fed rate cuts", r("^How many Fed rate cuts in"), Wahl.NAECHSTES),
        Thema("ezb", "ECB interest rates", r("^ECB interest rates"), Wahl.NAECHSTES),
        Thema("rezession", "US recession", r("^US recession by end of"), Wahl.NAECHSTES),
        Thema("inflation", "how high will inflation get", r("^How high will inflation get"), Wahl.NAECHSTES),
        Thema("oel", "WTI crude oil hit", r("^What will WTI crude oil.*hit in"), Wahl.NAECHSTES),
        Thema("hormus", "Strait of Hormuz", r("Hormuz"), Wahl.VOLUMEN),
        Thema("iran", "Iran", r("Iran"), Wahl.VOLUMEN),
        Thema("wahlen", "midterms", r("(House|Senate|Congress|midterm)"), Wahl.VOLUMEN),
    )

    // The event for the topic: title matches, still open, with markets.
    fun pickFrom(t: Thema, liste: List<Prognose.Ereignis>, jetzt: Long): Prognose.Ereignis? {
        val passend = liste.filter { t.muster.containsMatchIn(it.titel) && it.maerkte.isNotEmpty() && (it.ende <= 0 || it.ende > jetzt) }
        return when (t.wahl) {
            Wahl.NAECHSTES -> passend.filter { it.ende > 0 }.minByOrNull { it.ende } ?: passend.maxByOrNull { it.volumen }
            Wahl.VOLUMEN -> passend.maxByOrNull { it.volumen }
        }
    }

    // The most meaningful outcomes with probability (0 to 1). If the outcomes are mutually exclusive (sum
    // close to 1, e.g. „no change“ or „cut by 0.25“), the most probable ones. Otherwise they are thresholds like
    // „above 90 dollars“, and those close to 50 % say the most, sorted by title.
    // From more than five outcomes (evaluation instead of display), thresholds already reached count with
    // probability 1; the display names them separately (Ereignis.erreicht).
    fun topOutcomes(e: Prognose.Ereignis, n: Int = 3, mitErreicht: Boolean = n > 5): List<Pair<String, Double>> {
        // A threshold that has already been reached is not listed again among the open ones with its residual probability
        val erreichtTitel = e.erreicht.map { it.titel.trim() }.toSet()
        val m = e.maerkte.filter { it.offen && it.chance.isFinite() && it.titel.trim() !in erreichtTitel }
        if (m.isEmpty()) return emptyList()
        val erreicht = if (mitErreicht) e.erreicht.map { it.titel to 1.0 } else emptyList()
        // Yes/no: the question is already shown above, as outcome the first side (usually „Yes“)
        if (m.size == 1 && erreicht.isEmpty()) return listOf((m[0].seiten.firstOrNull()?.name ?: m[0].titel) to m[0].chance)
        val summe = m.sumOf { it.chance }
        // In the display (few outcomes) the probabilities of mutually exclusive outcomes add up to 100 %:
        // the prices contain the bid-ask spread and otherwise come to 101 %
        if (summe in 0.8..1.25) {
            val teiler = if (n <= 5 && summe in 0.95..1.08) summe else 1.0
            return m.sortedByDescending { it.chance }.filter { it.chance >= 0.03 }.take(n).map { it.titel to it.chance / teiler }
        }
        return (m.map { it.titel to it.chance } + erreicht).sortedBy { kotlin.math.abs(it.second - 0.5) }.take(n).sortedBy { it.first }
    }
}
