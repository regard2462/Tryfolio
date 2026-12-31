package app.tryfolio.engine

// Common list „Branchen und Themen“ (Sectors and topics) in the Trends tab: sectors (US sector ETFs), theme baskets (stock lists) and
// topics of the breakthroughs in one list. What means the same is in one row and shows the metrics of all
// sides: price of the sector, median and breadth of the basket, number of new breakthroughs.
object TrendListe {

    // One row. branche: ticker of the sector ETF, korb: key of the theme basket, durchbrueche: IDs of the
    // topics. etf: theme ETF of a row without sector; it supplies logo, P/E, dividend, price and history like a
    // sector ETF. Without a matching, liquid ETF it stays empty (weight-loss drugs, hydrogen), then the median of the
    // basket is shown as price. de/en only where none of the part names fits the whole row.
    class Eintrag(
        val id: String,
        val branche: String? = null,
        val korb: String? = null,
        val durchbrueche: List<String> = emptyList(),
        val de: String = "",
        val en: String = "",
        val etf: String? = null,
    ) {
        // Fund of the row: sector ETF, otherwise theme ETF
        val fonds: String? get() = branche ?: etf
        val teile: Int get() = (if (branche != null) 1 else 0) + (if (korb != null) 1 else 0) + durchbrueche.size
    }

    // Mapping of sector, basket, breakthrough topic. Each sector, each basket and each topic appears exactly once; since 0.79
    // each row has at least one breakthrough topic.
    val EINTRAEGE: List<Eintrag> = listOf(
        Eintrag("technologie", branche = "XLK", durchbrueche = listOf("technologie")),
        Eintrag("halbleiter", branche = "SMH", korb = "HALBLEITER", durchbrueche = listOf("halbleiter")),
        Eintrag("ki", korb = "KI", durchbrueche = listOf("ki"), etf = "AIQ"),
        Eintrag("software", branche = "IGV", durchbrueche = listOf("software")),
        Eintrag("cyber", korb = "CYBER", durchbrueche = listOf("cyber"), etf = "CIBR"),
        Eintrag("quanten", durchbrueche = listOf("quanten"), etf = "QTUM"),
        Eintrag("kommunikation", branche = "XLC", durchbrueche = listOf("kommunikation")),
        Eintrag("spiele", korb = "SPIELE", durchbrueche = listOf("spiele"), etf = "ESPO"),
        Eintrag("robotik", korb = "ROBOTIK", durchbrueche = listOf("robotik"), etf = "BOTZ"),
        Eintrag("konsum", branche = "XLY", durchbrueche = listOf("konsum")),
        Eintrag("basiskonsum", branche = "XLP", durchbrueche = listOf("basiskonsum")),
        Eintrag("gesundheit", branche = "XLV", durchbrueche = listOf("gesundheit")),
        Eintrag("pharma", branche = "PPH", durchbrueche = listOf("medizin"), de = "Pharma und Medizin", en = "Pharma and medicine"),
        Eintrag("abnehmen", korb = "ABNEHMEN", durchbrueche = listOf("abnehmen")),
        Eintrag("biotech", branche = "XBI", durchbrueche = listOf("krebs", "genetik")),
        Eintrag("medizintechnik", branche = "IHI", durchbrueche = listOf("medizintechnik")),
        Eintrag("finanzen", branche = "XLF", durchbrueche = listOf("finanzen")),
        Eintrag("banken", branche = "KBE", durchbrueche = listOf("banken")),
        Eintrag("versicherungen", branche = "KIE", durchbrueche = listOf("versicherungen")),
        Eintrag("krypto", korb = "KRYPTO", durchbrueche = listOf("krypto"), etf = "BLOK"),
        Eintrag("oel", branche = "XLE", durchbrueche = listOf("oel")),
        Eintrag("energie", branche = "ICLN", durchbrueche = listOf("energie")),
        Eintrag("solar", korb = "SOLAR", durchbrueche = listOf("solar"), etf = "TAN"),
        Eintrag("wasserstoff", korb = "WASSERSTOFF", durchbrueche = listOf("wasserstoff")),
        Eintrag("kernenergie", korb = "KERNENERGIE", durchbrueche = listOf("fusion"), etf = "URA", de = "Kernenergie und Fusion", en = "Nuclear energy and fusion"),
        Eintrag("batterie", durchbrueche = listOf("batterie"), etf = "LIT"),
        Eintrag("versorger", branche = "XLU", durchbrueche = listOf("versorger")),
        Eintrag("industrie", branche = "XLI", durchbrueche = listOf("industrie")),
        Eintrag("ruestung", branche = "ITA", korb = "VERTEIDIGUNG", durchbrueche = listOf("ruestung")),
        Eintrag("raumfahrt", korb = "WELTRAUM", durchbrueche = listOf("raumfahrt"), etf = "UFO"),
        Eintrag("metalle", branche = "XME", durchbrueche = listOf("metalle")),
        Eintrag("goldminen", branche = "GDX", durchbrueche = listOf("goldminen")),
        Eintrag("materialien", durchbrueche = listOf("materialien"), etf = "XLB"),
        Eintrag("klima", durchbrueche = listOf("klima"), etf = "MOO"),
        Eintrag("immobilien", branche = "XLRE", durchbrueche = listOf("immobilien")),
    )

    // Average P/E of a basket: median of the positive P/E of its stocks (like the median of the price change, outliers
    // and loss values do not pull it). Null without a stock with positive P/E. Second: number of stocks in the calculation.
    fun basketPe(korb: Themenkoerbe.Korb, kgv: Map<String, Double>): Pair<Double, Int>? {
        val l = korb.symbole.distinct().mapNotNull { kgv[it]?.takeIf { v -> v.isFinite() && v > 0 } }
        return Themenkoerbe.median(l)?.let { it to l.size }
    }

    // Baskets without a fund in the row: their stocks supply the P/E themselves
    val KORB_OHNE_FONDS: List<Themenkoerbe.Korb> = EINTRAEGE.filter { it.fonds == null && it.korb != null }
        .mapNotNull { e -> Themenkoerbe.KOERBE.firstOrNull { it.schluessel == e.korb } }

    fun entryFor(id: String): Eintrag? = EINTRAEGE.firstOrNull { it.id == id }

    // Theme ETFs of the rows without sector, for fetching prices and metrics
    val THEMEN_ETFS: List<String> = EINTRAEGE.mapNotNull { it.etf }

    // Row in which a breakthrough topic is
    fun entryForBreakthrough(thema: String): Eintrag? = EINTRAEGE.firstOrNull { thema in it.durchbrueche }

    // Name of the row: own name, otherwise sector, otherwise the first topic. null for a row of only a basket whose
    // name comes from the UI texts.
    fun name(e: Eintrag, deutsch: Boolean): String? {
        val eigen = if (deutsch) e.de else e.en
        if (eigen.isNotEmpty()) return eigen
        e.branche?.let { s -> Branchentrends.BRANCHEN.firstOrNull { it.symbol == s } }?.let { return if (deutsch) it.de else it.en }
        return e.durchbrueche.firstOrNull()?.let { Durchbrueche.topicOf(it) }?.name(deutsch)
    }

    // A row with its data. fonds: ticker of the row's ETF (sector or topic), only with a price. kurs: its
    // change over the period (percent), korb: evaluation of the basket, bloecke: breakthrough topics with reports
    // or maintained content.
    class Zeile(
        val eintrag: Eintrag,
        val branche: Branchentrends.Branche?,
        val fonds: String?,
        val kurs: Double?,
        val korb: Themenkoerbe.Ergebnis?,
        val bloecke: List<Durchbrueche.Block>,
    ) {
        // Number on the right of the row: price of the ETF, without ETF the median of the basket
        val wert: Double? get() = kurs ?: korb?.median
        val neu: Int get() = bloecke.sumOf { it.neu.size }
        // Median of the basket as a separate figure if the price of the ETF is already on the right
        val korbMedian: Double? get() = if (kurs != null) korb?.median else null
        // Only one part: its content is shown directly on expanding, without an intermediate row
        val einTeil: Boolean get() = (if (fonds != null) 1 else 0) + (if (korb != null) 1 else 0) + bloecke.size == 1
    }

    // The list. kurs: change per ETF (sectors and topics). Rows with price or median first, the strongest value on top; then rows without a number, those with the
    // most new breakthroughs first, otherwise in the order of the table. Parts without data are missing in the row,
    // rows entirely without data are missing in the list.
    fun linesFor(kurs: Map<String, Double>, koerbe: Map<String, Themenkoerbe.Ergebnis>, bloecke: List<Durchbrueche.Block>): List<Zeile> {
        val jeThema = bloecke.associateBy { it.thema.id }
        val alle = EINTRAEGE.mapNotNull { e ->
            val k = e.fonds?.let { kurs[it] }?.takeIf { it.isFinite() }
            val b = if (k != null) Branchentrends.BRANCHEN.firstOrNull { it.symbol == e.branche } else null
            val fonds = if (k != null) e.fonds else null
            val korb = e.korb?.let { koerbe[it] }?.takeIf { it.anzahl > 0 }
            val db = e.durchbrueche.mapNotNull { jeThema[it] }
            if (fonds == null && korb == null && db.isEmpty()) null else Zeile(e, b, fonds, k, korb, db)
        }
        val (mit, ohne) = alle.partition { it.wert != null }
        return mit.sortedByDescending { it.wert!! } + ohne.sortedByDescending { it.neu }
    }
}
