package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.sqrt

// Interpretation of a daily movement in the review (0.88): how unusual it is (multiple of the usual daily volatility) and
// what kind of news presumably explains it. Both are calculations from existing data, not a prediction.
object BewegungsDeutung {
    const val FENSTER = 60
    const val MIN_HISTORIE = 20

    // From this multiple on, the statement appears in the review (below it the movement is ordinary for the security).
    const val ANZEIGE_AB = 1.5

    // Daily changes as a share (0.01 = 1 %) from closing prices in chronological order; gaps and zeros are dropped.
    fun percentChanges(schluesse: List<Double>): List<Double> =
        (1 until schluesse.size).mapNotNull { i ->
            val a = schluesse[i - 1]
            val b = schluesse[i]
            if (a > 0.0 && b > 0.0 && a.isFinite() && b.isFinite()) b / a - 1.0 else null
        }

    // Multiple of the usual daily volatility: |movement| divided by the standard deviation of the last FENSTER daily changes
    // before it. Without MIN_HISTORIE values or without volatility no result, so that there is never a number from too little data.
    // prozent: movement of the day in percent; davor: daily changes before the day, oldest first.
    fun sigma(prozent: Double, davor: List<Double>): Double? {
        val fenster = davor.takeLast(FENSTER)
        if (fenster.size < MIN_HISTORIE || !prozent.isFinite()) return null
        val mittel = fenster.average()
        val streuung = sqrt(fenster.sumOf { (it - mittel) * (it - mittel) } / fenster.size)
        if (streuung <= 0.0) return null
        return abs(prozent / 100.0) / streuung
    }

    // Kind of the explaining news
    enum class Art { ANALYST, AUSBLICK, ZAHLEN, UEBERNAHME, REGULIERUNG, KAPITAL, PRODUKT, AUFTRAG }

    private val I = RegexOption.IGNORE_CASE
    private val ANALYST = Regex("\\b(upgrad\\w*|downgrad\\w*|price target|analysts?|initiates coverage|raises? target|cuts? target)\\b|kursziel|hochgestuft|abgestuft|analyst|einstufung", I)
    private val AUSBLICK = Regex("\\b(guidance|outlook|forecasts?)\\b|\\b(raises?|lifts?|cuts?|lowers?|trims?|withdraws?)\\b.{0,30}\\b(targets?|view|expectations)\\b|prognose (angehoben|gesenkt|erhöht)|hebt .{0,20}prognose|senkt .{0,20}prognose|\\bausblick\\b", I)
    private val KAPITAL = Regex("\\b(share|stock) (offering|sale|buyback|repurchase)\\b|\\bbuybacks?\\b|\\bconvertible\\b|\\bdividend\\w*\\b|\\bstock split\\b|aktienrückkauf|kapitalerhöhung|dividende|aktiensplit|wandelanleihe", I)
    private val PRODUKT = Regex("\\b(launch(es|ed)?|unveils?|introduces?|rolls? out|announces new|debuts?)\\b|\\bnew (model|chip|product|device)\\b|präsentiert|stellt .{0,25}vor\\b|startet|vorgestellt|markteinführung", I)
    private val AUFTRAG = Regex("\\b(contracts?|orders?|partnerships?|partners? with|awarded|wins?|signs?)\\b.{0,40}|auftrag|partnerschaft|kooperation|rahmenvertrag", I)

    // Kind from the title: first analyst ratings and outlook (they often contain wording of results), then the topics of the
    // news page (results, acquisition, regulation, financing), last product and contract. Without a clear kind null.
    fun kindFor(titel: String): Art? {
        if (ANALYST.containsMatchIn(titel)) return Art.ANALYST
        if (AUSBLICK.containsMatchIn(titel)) return Art.AUSBLICK
        for (t in NewsThemen.topicsOf(titel)) {
            when (t) {
                NewsThemen.Thema.QUARTALSZAHLEN -> return Art.ZAHLEN
                NewsThemen.Thema.UEBERNAHMEN -> return Art.UEBERNAHME
                NewsThemen.Thema.REGULIERUNG -> return Art.REGULIERUNG
                NewsThemen.Thema.FINANZIERUNG -> return Art.KAPITAL
                else -> {}
            }
        }
        if (KAPITAL.containsMatchIn(titel)) return Art.KAPITAL
        if (PRODUKT.containsMatchIn(titel)) return Art.PRODUKT
        if (AUFTRAG.containsMatchIn(titel)) return Art.AUFTRAG
        return null
    }

    fun kindFrom(name: String?): Art? = name?.let { n -> Art.values().firstOrNull { it.name == n } }
}
