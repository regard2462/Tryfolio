package app.tryfolio.engine

import app.tryfolio.engine.Fruehwarnung.Ampel
import app.tryfolio.market.IpoKalender

// Assessment of an IPO (5.94): explanatory traffic lights on risk features from the calendar data, not a
// buy recommendation. Plus the sector from the name, so that the page can say what matters there.
object IpoBewertung {

    enum class Merkmal { SPAC, GROESSE }

    // wert: number for the feature (dollars), otherwise null.
    data class Punkt(val merkmal: Merkmal, val ampel: Ampel, val wert: Double? = null)

    // Small offerings under 25 million dollars: little attention, strong swings.
    const val KLEIN_DOLLAR = 25_000_000.0

    fun pointsOf(a: IpoKalender.Angebot): List<Punkt> {
        val aus = ArrayList<Punkt>()
        if (a.spac) aus += Punkt(Merkmal.SPAC, Ampel.GELB)
        a.volumen?.takeIf { it > 0 && it < KLEIN_DOLLAR }?.let { aus += Punkt(Merkmal.GROESSE, Ampel.GELB, it) }
        return aus
    }

    enum class Branche { KI, SOFTWARE, BIOTECH, BANK, ENERGIE, KONSUM, SPAC }

    private fun r(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    // Order counts: shell before everything else, biotech before AI (AI in drug discovery stays biotech).
    private val REGELN: List<Pair<Branche, Regex>> = listOf(
        Branche.SPAC to r("\\bacquisition\\s+(corp|co\\b|company|ltd|inc)|blank\\s+check|special\\s+purpose\\s+acquisition"),
        Branche.BIOTECH to r("therapeutic|biotech|bioscience|pharma|clinical[- ]stage|oncology|biopharm|drug\\s+candidate|neuroscience"),
        Branche.BANK to r("\\bbank\\b|banking|bancorp|bancshares|savings\\s+and\\s+loan"),
        Branche.KI to r("artificial\\s+intelligence|\\bAI\\b|machine\\s+learning|large\\s+language|frontier\\s+model|\\bGPUs?\\b|ai\\s+cloud"),
        Branche.ENERGIE to r("\\boil\\b|natural\\s+gas|\\benergy\\b|solar|nuclear|uranium|\\bpower\\s+generation|lithium"),
        Branche.SOFTWARE to r("software|\\bSaaS\\b|cloud|cyber\\s*security|platform\\s+for|data\\s+analytics|semiconductor"),
        Branche.KONSUM to r("consumer|restaurant|retail|apparel|wearable|beverage|brand"),
    )

    fun sectorOf(name: String, beschreibung: String?): Branche? {
        val text = name + " " + beschreibung.orEmpty().take(3000)
        return REGELN.firstOrNull { it.second.containsMatchIn(text) }?.first
    }

    // Price range of the source ("14.00-16.00", "$14.00 - $16.00", "16.00") as (lowest, highest); a single price twice.
    fun spreadOf(preis: String?): Pair<Double, Double>? {
        val zahlen = preis?.split('-', '–')?.mapNotNull { IpoKalender.numberFrom(it) }.orEmpty()
        if (zahlen.isEmpty()) return null
        return zahlen.min() to zahlen.max()
    }

    // Position of a value within the range as a fraction from 0 to 1.
    fun situationOf(wert: Double?, von: Double, bis: Double): Double? {
        if (wert == null || bis <= von) return null
        return ((wert - von) / (bis - von)).coerceIn(0.0, 1.0)
    }

    enum class Schritt { EINGEREICHT, PREIS, HANDEL }

    // erreicht: index of the last reached step (-1 none), datumBei: step under which the date stands (-1 without).
    data class Zeitleiste(val erreicht: Int, val datumBei: Int, val zurueck: Boolean)

    // Steps of the timeline. Nasdaq reports the day of the pricing, trading usually starts on the same or
    // the next day; the date therefore stands at trading if it is already running.
    fun timelineOf(status: IpoKalender.Status, tag: Long?, heute: Long): Zeitleiste {
        val z = when (status) {
            IpoKalender.Status.EINGEREICHT -> Zeitleiste(0, 0, false)
            IpoKalender.Status.ANGEKUENDIGT -> Zeitleiste(0, 1, false)
            IpoKalender.Status.PREIS ->
                if (tag != null && tag > heute) Zeitleiste(1, 1, false) else Zeitleiste(2, 2, false)
            IpoKalender.Status.ZURUECK -> Zeitleiste(1, 1, true)
        }
        return if (tag == null) z.copy(datumBei = -1) else z
    }

    // Performance since issue in percent; null if a value is missing or unusable.
    fun changeSinceIssue(ausgabe: Double?, kurs: Double?): Double? {
        if (ausgabe == null || kurs == null || ausgabe <= 0 || kurs <= 0) return null
        val v = (kurs / ausgabe - 1.0) * 100.0
        return v.takeIf { it.isFinite() }
    }

    // Closing prices from the day abTag (days since 1970) sorted by time, at most the last 250.
    fun historyFrom(punkte: List<Pair<Long, Double>>, abTag: Long?): List<Double> {
        if (abTag == null) return emptyList()
        return punkte.filter { it.second.isFinite() && it.second > 0 && it.first / 86_400_000L >= abTag }
            .sortedBy { it.first }.map { it.second }.takeLast(250)
    }
}
