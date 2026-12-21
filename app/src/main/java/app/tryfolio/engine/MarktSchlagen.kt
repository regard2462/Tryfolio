package app.tryfolio.engine

import kotlin.math.roundToInt

// Tool „Markt schlagen“ (0.78): fixed stored figures from freely accessible studies and reports, each figure with
// source, and the calculations from them. No fetch at runtime. Every figure is verbatim in the named source
// (abstract of the study or table of the report); derived values are calculations of this object.
object MarktSchlagen {

    // Day on which the sources were last read
    const val STAND = "2026-11-12"

    // herausgeber, titel and jahr make up the mention in the source appendix; stand is the period or reference date of the data.
    data class Quelle(val herausgeber: String, val titel: String, val jahr: Int, val stand: String, val url: String) {
        val name: String get() = "$herausgeber: $titel ($jahr)"
    }

    data class Zahl(val schluessel: String, val wert: Double, val quelle: Quelle)

    val ESMA_KOSTEN = Quelle(
        "ESMA", "Costs and Performance of EU Retail Investment Products 2025", 2026, "2015 bis 2024",
        "https://www.esma.europa.eu/sites/default/files/2026-03/ESMA50-1949966494-4065_Market_Report_-_Costs_and_Performance_of_EU_Retail_Investment_Products.pdf",
    )
    val BESSEMBINDER_2018 = Quelle(
        "Bessembinder", "Do stocks outperform Treasury bills? Journal of Financial Economics 129", 2018, "seit 1926",
        "https://ideas.repec.org/a/eee/jfinec/v129y2018i3p440-457.html",
    )
    val BESSEMBINDER_2023 = Quelle(
        "Bessembinder, Chen, Choi, Wei", "Long-Term Shareholder Returns: Evidence from 64,000 Global Stocks. Financial Analysts Journal 79", 2023,
        "1990 bis 2020",
        "https://rpc.cfainstitute.org/research/financial-analysts-journal/2023/long-term-shareholder-returns-evidence-from-64000-global-stocks",
    )
    val BARBER_ODEAN_2000 = Quelle(
        "Barber, Odean", "Trading Is Hazardous to Your Wealth. Journal of Finance 55", 2000, "1991 bis 1996",
        "https://faculty.haas.berkeley.edu/odean/papers%20current%20versions/individual_investor_performance_final.pdf",
    )
    val BARBER_2014 = Quelle(
        "Barber, Lee, Liu, Odean", "The cross-section of speculator skill: Evidence from day trading. Journal of Financial Markets 18", 2014,
        "1992 bis 2006",
        "https://ideas.repec.org/a/eee/finmar/v18y2014icp1-24.html",
    )
    val CHAGUE_2020 = Quelle(
        "Chague, De-Losso, Giovannetti", "Day trading for a living? FGV EESP, Textos para discussão 525", 2020, "Einstieg 2013 bis 2015",
        "https://econpapers.repec.org/RePEc:fgv:eesptd:525",
    )

    // Statement without a figure: abstract of the paper (Crossref metadata of the DOI), rights with the publisher, only cited
    val FAMA_FRENCH_2010 = Quelle(
        "Fama, French", "Luck versus Skill in the Cross-Section of Mutual Fund Returns. Journal of Finance 65", 2010, "US-Aktienfonds",
        "https://doi.org/10.1111/j.1540-6261.2010.01598.x",
    )

    // Data set behind the building block ANOMALIEN (engine/Anomalien.kt), licence CC BY 4.0
    val CHEN_ZIMMERMANN = Quelle(
        "Chen, Zimmermann", "Open Source Cross-Sectional Asset Pricing. Critical Finance Review 11, CC BY 4.0", 2022, "Datenstand 2026.10",
        "https://www.openassetpricing.com/",
    )
    val MCLEAN_2016 = Quelle(
        "McLean, Pontiff", "Does Academic Research Destroy Stock Return Predictability? Journal of Finance 71", 2016, "97 Signale",
        "https://doi.org/10.1111/jofi.12365",
    )

    // Order as in the source appendix
    val QUELLEN = listOf(
        ESMA_KOSTEN, BESSEMBINDER_2018, BESSEMBINDER_2023, CHEN_ZIMMERMANN, MCLEAN_2016, BARBER_ODEAN_2000, BARBER_2014, CHAGUE_2020,
        FAMA_FRENCH_2010,
    )

    // Sources that support a statement without a figure
    val AUSSAGEQUELLEN = listOf(FAMA_FRENCH_2010)

    // Sources from which the app evaluates a data set instead of naming individual figures
    val DATENQUELLEN = listOf(CHEN_ZIMMERMANN)

    // EU equity funds (UCITS), annual return after ongoing costs over ten years, percent
    val FONDS_AKTIV = Zahl("fonds.aktiv", 7.6, ESMA_KOSTEN)
    val FONDS_PASSIV = Zahl("fonds.passiv", 9.3, ESMA_KOSTEN)
    val FONDS_ETF = Zahl("fonds.etf", 9.3, ESMA_KOSTEN)
    // Ongoing costs per year with an investment period of ten years, as of 2024, percent
    val KOSTEN_AKTIV = Zahl("kosten.aktiv", 1.39, ESMA_KOSTEN)
    val KOSTEN_ETF = Zahl("kosten.etf", 0.26, ESMA_KOSTEN)
    // EU bond funds in 2024, return after ongoing costs, percent
    val ANLEIHEN_AKTIV = Zahl("anleihen.aktiv", 7.2, ESMA_KOSTEN)
    val ANLEIHEN_PASSIV = Zahl("anleihen.passiv", 6.3, ESMA_KOSTEN)

    // Share of listed US companies that explains the entire excess return of the stock market over short-term
    // government bonds, percent
    val WENIGE_USA = Zahl("wenige.usa", 4.0, BESSEMBINDER_2018)
    // Share of stocks with a lower return than one-month US government bonds, percent
    val SCHATZ_USA = Zahl("schatz.usa", 55.2, BESSEMBINDER_2023)
    val SCHATZ_WELT = Zahl("schatz.welt", 57.4, BESSEMBINDER_2023)

    // Comparison study on return patterns: number of signals, decline of portfolio return out of sample
    // before publication and after publication, percent
    val MUSTER_ANZAHL = Zahl("muster.anzahl", 97.0, MCLEAN_2016)
    val MUSTER_DAVOR = Zahl("muster.davor", 26.0, MCLEAN_2016)
    val MUSTER_DANACH = Zahl("muster.danach", 58.0, MCLEAN_2016)

    // Households at a US discount broker: annual return after costs, percent
    val HAUSHALTE_ANZAHL = Zahl("haushalte.anzahl", 66465.0, BARBER_ODEAN_2000)
    val HAUSHALTE_MARKT = Zahl("haushalte.markt", 17.9, BARBER_ODEAN_2000)
    val HAUSHALTE_SCHNITT = Zahl("haushalte.schnitt", 16.4, BARBER_ODEAN_2000)
    val HAUSHALTE_VIEL = Zahl("haushalte.viel", 11.4, BARBER_ODEAN_2000)

    // Day traders in Taiwan: fewer than this share reliably achieve an excess return after fees, percent
    val TAIWAN_GRENZE = Zahl("taiwan.grenze", 1.0, BARBER_2014)
    // The 500 best of the previous year: return per day after fees, basis points
    val TAIWAN_BESTE = Zahl("taiwan.beste", 37.9, BARBER_2014)
    val TAIWAN_BESTE_ANZAHL = Zahl("taiwan.besteAnzahl", 500.0, BARBER_2014)
    // Day traders in Brazil who stayed for at least 300 days: share with a loss, percent
    val BRASILIEN_VERLUST = Zahl("brasilien.verlust", 97.0, CHAGUE_2020)
    val BRASILIEN_TAGE = Zahl("brasilien.tage", 300.0, CHAGUE_2020)

    val ZAHLEN = listOf(
        FONDS_AKTIV, FONDS_PASSIV, FONDS_ETF, KOSTEN_AKTIV, KOSTEN_ETF, ANLEIHEN_AKTIV, ANLEIHEN_PASSIV, WENIGE_USA, SCHATZ_USA, SCHATZ_WELT,
        MUSTER_ANZAHL, MUSTER_DAVOR, MUSTER_DANACH,
        HAUSHALTE_ANZAHL, HAUSHALTE_MARKT, HAUSHALTE_SCHNITT, HAUSHALTE_VIEL, TAIWAN_GRENZE, TAIWAN_BESTE, TAIWAN_BESTE_ANZAHL,
        BRASILIEN_VERLUST, BRASILIEN_TAGE,
    )

    // Building blocks of the page in their order
    enum class Baustein { FONDS, KOSTEN, WENIGE, SCHATZ, ANOMALIEN, HAUSHALTE, TAIWAN, BRASILIEN }

    // Assumptions of the cost calculation (no source): one-off investment, annual growth before costs, duration
    const val RECHNUNG_START = 10_000.0
    const val RECHNUNG_BRUTTO = 6.0
    const val RECHNUNG_JAHRE = 30

    // Points of the grid
    const val RASTER = 100

    // Distance in percentage points, rounded to one place (the sources give one place)
    private fun abstand(a: Double, b: Double): Double = ((a - b) * 10).roundToInt() / 10.0

    // Active equity funds behind equity ETFs, percentage points per year
    fun fondsAbstand(): Double = abstand(FONDS_ETF.wert, FONDS_AKTIV.wert)

    // Households with the most trading behind the market, percentage points per year
    fun haushalteAbstand(): Double = abstand(HAUSHALTE_MARKT.wert, HAUSHALTE_VIEL.wert)

    // Value of the investment at the end of every year, starting with the start: growth before costs, then the ongoing costs
    // on the value at year end.
    fun kostenVerlauf(
        kostenProzent: Double, start: Double = RECHNUNG_START, bruttoProzent: Double = RECHNUNG_BRUTTO, jahre: Int = RECHNUNG_JAHRE,
    ): List<Double> {
        val faktor = (1 + bruttoProzent / 100) * (1 - kostenProzent / 100)
        val werte = ArrayList<Double>(jahre + 1)
        var wert = start
        werte += wert
        repeat(jahre.coerceAtLeast(0)) { wert *= faktor; werte += wert }
        return werte
    }

    fun kostenEndwert(kostenProzent: Double): Double = kostenVerlauf(kostenProzent).last()

    // Final value with the costs of the ETF minus final value with the costs of the active fund
    fun kostenLuecke(): Double = kostenEndwert(KOSTEN_ETF.wert) - kostenEndwert(KOSTEN_AKTIV.wert)

    // Filled dots of a grid of 100 for a share in percent
    fun punkte(prozent: Double): Int = prozent.roundToInt().coerceIn(0, RASTER)

    // Sources of a building block
    fun quellen(b: Baustein): List<Quelle> = when (b) {
        Baustein.FONDS -> listOf(ESMA_KOSTEN, FAMA_FRENCH_2010)
        Baustein.KOSTEN -> listOf(ESMA_KOSTEN)
        Baustein.WENIGE -> listOf(BESSEMBINDER_2018)
        Baustein.SCHATZ -> listOf(BESSEMBINDER_2023)
        Baustein.ANOMALIEN -> listOf(CHEN_ZIMMERMANN, MCLEAN_2016)
        Baustein.HAUSHALTE -> listOf(BARBER_ODEAN_2000)
        Baustein.TAIWAN -> listOf(BARBER_2014)
        Baustein.BRASILIEN -> listOf(CHAGUE_2020)
    }
}
