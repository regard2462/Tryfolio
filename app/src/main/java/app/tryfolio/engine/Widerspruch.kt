package app.tryfolio.engine

import app.tryfolio.engine.Bewertungsblick.Ampel
import kotlin.math.abs
import kotlin.math.pow

// Contradictions on the security page of a stock (0.81): where metrics diverge, the page states the reason.
// Pure computation without network, the texts are in i18n/Widerspruch081Texte.kt.
//  - Special situation: loss or collapse of the last annual profit after profit years, also due to high write-downs.
//    Metrics on the last year (profit, Piotroski, growth) see the collapse, multi-year values do not.
//  - Growth in two readings: a single outlier year distorts the growth per year, then both figures are shown.
//  - Verdict of the finances line with the reason named; an outlier year alone does not set a red cross.
//  - Balance sheet line: names which measurement carries it (Piotroski, Altman, debt), with the same levels as the card below.
object Widerspruch {

    // ------------------------------------------------------------------ Special situation

    // At least this many profit years before the last year, at most this many prior years in the comparison.
    const val MIN_GEWINNJAHRE = 2
    const val MAX_VORJAHRE = 4

    // The last annual profit is below this share of the median of the profit years before: collapse.
    const val EINBRUCH_ANTEIL = 0.5

    // Write-downs in the last year at least twice the average before and at least as high
    // as this share of the balance sheet total: large one-off item.
    const val ABSCHREIBUNG_FAKTOR = 2.0
    const val ABSCHREIBUNG_BILANZ = 0.02

    enum class Art { VERLUSTJAHR, EINBRUCH, EINMALPOSTEN }

    // letzter: annual profit of the last year, median: median of the profit years before, unterMedian: how far the last
    // profit lies below the median (fraction, 0.62 = 62 percent; above 1 for a loss). abschreibungen: high
    // write-downs in the last year, betriebsgewinn: loss despite a positive operating result (special items below it).
    class Sonder(
        val arten: Set<Art>, val jahr: Int, val letzter: Double, val median: Double, val unterMedian: Double,
        val abschreibungen: Boolean, val betriebsgewinn: Boolean,
        // Number of prior years the median is taken from (at most MAX_VORJAHRE)
        val vorjahre: Int = 0,
    ) {
        val verlust: Boolean get() = Art.VERLUSTJAHR in arten
    }

    private fun numberFrom(v: Double?): Double? = v?.takeIf { it.isFinite() }

    private fun median(l: List<Double>): Double {
        val s = l.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    fun yearOfMonthIndex(j: Qualitaet.Jahr): Int = j.ende.take(4).toIntOrNull() ?: 0

    // Special situation of the last year; null without profit years before or for a normal year.
    fun specialSituation(jahre: List<Qualitaet.Jahr>): Sonder? {
        val mit = jahre.sortedBy { it.ende }.filter { numberFrom(it.nettogewinn) != null }.takeLast(MAX_VORJAHRE + 1)
        if (mit.size < MIN_GEWINNJAHRE + 1) return null
        val letztes = mit.last()
        val vor = mit.dropLast(1)
        val gewinne = vor.mapNotNull { numberFrom(it.nettogewinn) }.filter { it > 0 }
        if (gewinne.size < MIN_GEWINNJAHRE || gewinne.size * 2 <= vor.size) return null
        val med = median(gewinne)
        val l = numberFrom(letztes.nettogewinn) ?: return null
        val arten = LinkedHashSet<Art>()
        if (l < 0) arten.add(Art.VERLUSTJAHR)
        else if (l < EINBRUCH_ANTEIL * med) arten.add(Art.EINBRUCH)
        // Large one-off item: write-downs jump, or the operating result is positive and the year is still in the red
        val schnittAbschr = vor.mapNotNull { numberFrom(it.abschreibungen)?.takeIf { a -> a > 0 } }.let { if (it.isEmpty()) null else it.average() }
        val abschr = numberFrom(letztes.abschreibungen)
        val bilanz = numberFrom(letztes.bilanzsumme)?.takeIf { it > 0 }
        val sprung = schnittAbschr != null && abschr != null && abschr >= ABSCHREIBUNG_FAKTOR * schnittAbschr &&
            (bilanz == null || abschr >= ABSCHREIBUNG_BILANZ * bilanz)
        val betrieb = l < 0 && (numberFrom(letztes.ebit) ?: 0.0) > 0
        if ((sprung && l < med) || betrieb) arten.add(Art.EINMALPOSTEN)
        if (arten.isEmpty()) return null
        return Sonder(arten, yearOfMonthIndex(letztes), l, med, (1.0 - l / med), sprung && l < med, betrieb, vor.size)
    }

    // ------------------------------------------------------------------ Growth in two readings

    // A year deviates from the median of the series by more than this share of the median: outlier.
    const val AUSREISSER_ABWEICHUNG = 1.0
    const val LESART_MIN_JAHRE = 4
    const val LESART_MAX_JAHRE = 6

    // jahr: the outlier year, median: median of the series without this year. mit and ohne: growth per year in percent
    // from the first and last profit of the whole series or of the series without the outlier year; null where start or end
    // are not positive.
    class Lesarten(val jahr: Int, val medianOhne: Double, val mit: Double?, val ohne: Double?) {
        // If the outlier year lies between the first and the last year, both series have the same start and the same end:
        // the growth per year from start and end is then equal, two numbers would be a spurious statement.
        val gleich: Boolean get() = mit != null && ohne != null && abs(mit - ohne) < 0.05
    }

    private fun annualRate(punkte: List<Pair<Int, Double>>): Double? {
        if (punkte.size < 2) return null
        val (j0, a) = punkte.first()
        val (j1, b) = punkte.last()
        val n = j1 - j0
        if (n < 1 || !(a > 0) || !(b > 0)) return null
        return ((b / a).pow(1.0 / n) - 1.0) * 100.0
    }

    // Both readings if exactly one year of the last years is an outlier; otherwise null (then the usual growth counts).
    fun earningsReadings(jahre: List<Qualitaet.Jahr>): Lesarten? {
        val reihe = jahre.sortedBy { it.ende }.mapNotNull { j -> numberFrom(j.nettogewinn)?.let { yearOfMonthIndex(j) to it } }.takeLast(LESART_MAX_JAHRE)
        if (reihe.size < LESART_MIN_JAHRE) return null
        val med = median(reihe.map { it.second })
        if (!(med > 0)) return null
        val aus = reihe.filter { abs(it.second - med) > AUSREISSER_ABWEICHUNG * med }
        if (aus.size != 1) return null
        val ohne = reihe.filter { it !== aus[0] }
        return Lesarten(aus[0].first, median(ohne.map { it.second }), annualRate(reihe), annualRate(ohne))
    }

    // ------------------------------------------------------------------ Sentences in the overview of the assessments

    // A classification of the models without reservation needs at least this many models with a value; an analyst consensus at least
    // this many analysts. Below that the note on the thin data basis is shown.
    const val MIN_MODELLE_URTEIL = Bewertungsmodelle.SPANNE_MIN_MODELLE
    const val MIN_ANALYSTEN = 3

    // Recovery (turnaround): the year before last was a loss, the last one a profit. Returns the loss year.
    fun recoveryYears(jahre: List<Qualitaet.Jahr>): Int? {
        val mit = jahre.sortedBy { it.ende }.filter { numberFrom(it.nettogewinn) != null }
        if (mit.size < 2) return null
        val letzt = numberFrom(mit.last().nettogewinn) ?: return null
        val davor = numberFrom(mit[mit.size - 2].nettogewinn) ?: return null
        return if (davor < 0 && letzt > 0) yearOfMonthIndex(mit[mit.size - 2]) else null
    }

    enum class Zusatz { ERHOLUNG, AUSREISSER }

    // zusatz and jahr: special sentence other than collapse and loss of the last year (Sonder has those); keineModelleVerlust: loss-making company
    // without models; duennModelle and duennAnalysten: number where it is below the minimum.
    class Hinweise(
        val zusatz: Zusatz?, val jahr: Int, val keineModelleVerlust: Boolean, val duennModelle: Int?, val duennAnalysten: Int?,
    ) {
        val leer: Boolean get() = zusatz == null && !keineModelleVerlust && duennModelle == null && duennAnalysten == null
    }

    // Which sentences the block „Einschaetzungen im Ueberblick“ shows besides the special sentence, so that it says something and only where there is
    // something to say: without special situation, outlier, loss without models and thin basis nothing is shown.
    // modelle: number of models with a value, null without a model line; analysten: number of analysts of the line (0 without a line).
    fun structureClues(sonder: Sonder?, lesarten: Lesarten?, jahre: List<Qualitaet.Jahr>?, modelle: Int?, analysten: Int, verlust: Boolean): Hinweise {
        var zusatz: Zusatz? = null
        var jahr = 0
        if (sonder == null && jahre != null) {
            val e = recoveryYears(jahre)
            if (e != null) { zusatz = Zusatz.ERHOLUNG; jahr = e }
            else if (lesarten != null) { zusatz = Zusatz.AUSREISSER; jahr = lesarten.jahr }
        }
        return Hinweise(
            zusatz, jahr, modelle == null && verlust,
            modelle?.takeIf { it < MIN_MODELLE_URTEIL }, analysten.takeIf { it in 1 until MIN_ANALYSTEN },
        )
    }

    // The standard sentence on models and analysts is shown only where there is a special situation, an outlier or a recovery
    fun isModelFootnoted(sonder: Sonder?, hinweise: Hinweise): Boolean = sonder != null || hinweise.zusatz != null

    // ------------------------------------------------------------------ Verdict of the finances line with reason

    // An annual value that is missing in the data arrives as 0.0 (never as null). Net profit and revenue are in practice
    // never exactly 0: 0.0 means missing, then there is no change and no statement about the profit.
    fun positiveAnnualValue(v: Double?): Double? = v?.takeIf { it.isFinite() && it != 0.0 }

    // Both years at a loss: a loss that became smaller or larger. The percentage refers to the amount of the
    // previous year (from -4.75 to -3.65 bn is +23 %), read as profit growth it would mislead.
    enum class VerlustLage { KEINE, KLEINER, GROESSER }

    fun lossSituation(jetzt: Double?, vorher: Double?): VerlustLage = when {
        jetzt == null || vorher == null || jetzt >= 0.0 || vorher >= 0.0 -> VerlustLage.KEINE
        jetzt > vorher -> VerlustLage.KLEINER
        jetzt < vorher -> VerlustLage.GROESSER
        else -> VerlustLage.KEINE
    }

    enum class Grund { UMSATZ_FAELLT, UMSATZ_FLACH, VERLUST, GEWINN_FAELLT, GEWINN_MINUS, AUSREISSER, VERLUST_BLEIBT }

    class Urteil(val ampel: Ampel?, val gruende: List<Grund>)

    // Revenue and profit in percent against the previous year; gewinnLetzt and gewinnVorjahr as amounts (for loss). sonder: the
    // last year is a special situation (Sondersituation). If the profit is the only reason for red and it is an
    // outlier year, yellow with the reason AUSREISSER is shown instead of the red cross. Every traffic light except green names its reason.
    fun verdictOf(umsatz: Double?, gewinn: Double?, gewinnLetzt: Double?, gewinnVorjahr: Double?, sonder: Boolean): Urteil? {
        val basis = Bewertungsblick.growthOf(umsatz, gewinn) ?: return null
        val verlust = gewinnLetzt != null && gewinnLetzt < 0 && gewinnVorjahr != null && gewinnVorjahr > 0
        val umsatzFaellt = umsatz != null && umsatz < -3.0
        val gewinnFaellt = (gewinn != null && gewinn < -15.0) || verlust
        val gruende = ArrayList<Grund>()
        when (basis) {
            Ampel.ROT -> {
                if (umsatzFaellt) gruende.add(Grund.UMSATZ_FAELLT)
                if (verlust) gruende.add(Grund.VERLUST) else if (gewinnFaellt) gruende.add(Grund.GEWINN_FAELLT)
            }
            Ampel.GELB -> {
                if (umsatz != null && umsatz <= 3.0) gruende.add(Grund.UMSATZ_FLACH)
                if (gewinn != null && gewinn < 0.0) gruende.add(Grund.GEWINN_MINUS)
            }
            Ampel.GRUEN -> {}
        }
        if (basis == Ampel.ROT && sonder && gewinnFaellt && !umsatzFaellt) return Urteil(Ampel.GELB, listOf(Grund.AUSREISSER))
        // [0.81] Still a loss in the fiscal year: at most yellow, even if the loss shrinks and revenue grows
        if (basis == Ampel.GRUEN && gewinnLetzt != null && gewinnLetzt < 0) return Urteil(Ampel.GELB, listOf(Grund.VERLUST_BLEIBT))
        return Urteil(basis, gruende)
    }

    // ------------------------------------------------------------------ Balance sheet line from Piotroski, Altman, debt

    enum class Treiber(val gut: Boolean?) {
        PIOTROSKI_STARK(true), PIOTROSKI_MITTEL(null), PIOTROSKI_SCHWACH(false),
        ALTMAN_SICHER(true), ALTMAN_GRAU(null), ALTMAN_GEFAEHRDET(false), SCHULDEN_KRITISCH(false),
    }

    class BilanzLage(val ampel: Ampel, val treiber: List<Treiber>)

    // The same logic as Bewertungsblick.bilanz (Piotroski and Altman) and Stabilitaet.sectionLight (debt), plus the
    // measurements that appear in the line. A red traffic light has at least one bad driver, a green one none.
    fun balanceSituation(f: Qualitaet.Piotroski?, z: Qualitaet.Altman?, schuldenKritisch: Boolean): BilanzLage? {
        val b = Bewertungsblick.balanceOf(f, z) ?: return null
        val ampel = if (b.ampel == Ampel.GRUEN && schuldenKritisch) Ampel.GELB else b.ampel
        val t = ArrayList<Treiber>()
        f?.let { Qualitaet.levelOf(it) }?.let {
            t.add(when (it) { Qualitaet.Stufe.STARK -> Treiber.PIOTROSKI_STARK; Qualitaet.Stufe.MITTEL -> Treiber.PIOTROSKI_MITTEL; Qualitaet.Stufe.SCHWACH -> Treiber.PIOTROSKI_SCHWACH })
        }
        z?.let {
            t.add(when (it.zone) { Qualitaet.Zone.SICHER -> Treiber.ALTMAN_SICHER; Qualitaet.Zone.GRAU -> Treiber.ALTMAN_GRAU; Qualitaet.Zone.GEFAEHRDET -> Treiber.ALTMAN_GEFAEHRDET })
        }
        if (schuldenKritisch) t.add(Treiber.SCHULDEN_KRITISCH)
        return BilanzLage(ampel, t)
    }

    // ------------------------------------------------------------------ Altman per industry

    // Whether an Altman Z is computed for the industry, and which version: manufacturers (industrials) with the version of
    // 1968, all others with Z'' (without revenue, book value instead of market value). Banks, insurers and financials not at all,
    // real estate likewise not.
    enum class AltmanGeltung { INDUSTRIE, NICHT_INDUSTRIE, NICHT_ANWENDBAR }

    fun altmanApplicability(sektor: String, branche: String): AltmanGeltung = when (Qualitaet.modelVariant(sektor, branche)) {
        Qualitaet.Fassung.HERSTELLER -> AltmanGeltung.INDUSTRIE
        Qualitaet.Fassung.ANDERE -> AltmanGeltung.NICHT_INDUSTRIE
        null -> AltmanGeltung.NICHT_ANWENDBAR
    }
}
