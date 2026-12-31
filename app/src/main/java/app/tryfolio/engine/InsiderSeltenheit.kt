package app.tryfolio.engine

import app.tryfolio.market.SecInsider
import java.time.LocalDate

// Rare insider buys (0.77): every recent buy of a US company against the buys of the same company in the available
// data (Form 345, 18 months). Three statements, each only if true: first buy after at least LUECKE_TAGE without a
// buy (the company had insider filings before), at least MIN_KAEUFER buyers in one week as never in the data
// (or since LUECKE_TAGE), largest buy with at least FAKTOR times the largest so far. Buys below MIN_BETRAG do not
// count, investment funds and similar issuers are dropped (istFonds). If there was no earlier case, the statement applies
// since the start of the data (seitBeginn). With InsiderHistorie (buying history from 2016, lying before) the gap counts from the
// last buy there, "since the start" then means since the start of the history (seitJahr); without an entry for the ticker the
// calculation applies with the available data only. Pure calculation without network.
object InsiderSeltenheit {

    enum class Art { WOCHE, GROESSTER, ERSTER }

    // A statement about a company. tag: day of the buy (filing day), seit: day of the last comparable case or start of the
    // data, luecke: days in between (measure of rarity), zahl: buyers in the week (only for WOCHE).
    class Fund(
        val symbol: String, val name: String, val art: Art, val tag: String, val betrag: Double,
        val seit: String, val seitBeginn: Boolean, val luecke: Int, val zahl: Int = 0,
        // Ratio to the largest buy so far (only for GROESSTER)
        val faktor: Double = 0.0,
        // Year from which the history reaches back if seitBeginn is based on it (otherwise 0)
        val seitJahr: Int = 0,
    ) {
        // Days of the gap in whole months
        val monate: Int get() = Math.round(luecke / 30.4).toInt()
    }

    // Smallest amount of a buy for it to count (small additional buys are rare but not informative).
    const val MIN_BETRAG = 500_000.0

    // Smallest gap to the last buy (first buy) and to the last equally strong week.
    const val LUECKE_TAGE = 365

    // Buyers in one week from which the statement counts.
    const val MIN_KAEUFER = 3

    // The largest buy must exceed the largest so far by this factor.
    const val FAKTOR = 3.0

    private val FONDS_NAME = Regex("\\bfunds?\\b", RegexOption.IGNORE_CASE)
    private val BDC_NAME = Regex("\\b(BDC|lending|specialty finance|capital corp)\\b", RegexOption.IGNORE_CASE)
    private val TRUST_NAME = Regex("\\btrust\\b", RegexOption.IGNORE_CASE)
    private val TRUST_ART = Regex("income|credit|municipal|private|term|dividend|convertible|equity|growth|global|yield|science|technology|opportunit|micro|small-cap|series|investment", RegexOption.IGNORE_CASE)
    private val IMMO_NAME = Regex("realty|propert|mortgage|residential|real estate investment|healthcare|bancorp|hotel", RegexOption.IGNORE_CASE)
    private val SONST_FONDS = Regex("interval|private real estate|private equity|private credit|municipal|\\bETF\\b|tender offer|portfolio, inc", RegexOption.IGNORE_CASE)
    private val FONDS_KUERZEL = Regex("[A-Z]{4}X")

    // Investment funds and closed-end funds: symbols with five letters and X at the end (US mutual funds), names with
    // Fund (except listed BDCs such as Ares Capital or Blackstone Secured Lending Fund), trusts with income,
    // credit, municipal and the like (without real estate trusts), interval and private market funds. Buys by their managers
    // are not a signal for a company.
    fun isFund(kuerzel: String, name: String): Boolean = when {
        FONDS_KUERZEL.matches(kuerzel.trim().uppercase()) -> true
        SONST_FONDS.containsMatchIn(name) -> true
        FONDS_NAME.containsMatchIn(name) && !BDC_NAME.containsMatchIn(name) -> true
        TRUST_NAME.containsMatchIn(name) && TRUST_ART.containsMatchIn(name) && !IMMO_NAME.containsMatchIn(name) -> true
        else -> false
    }

    // Period of the "recent" buys before the end of the data.
    const val NEU_TAGE = 30

    private class Kauf(val person: String, val tag: String, val tagNr: Long, val wert: Double)

    private fun nr(tag: String): Long = LocalDate.parse(tag).toEpochDay()

    // Day of the filing, otherwise of the transaction.
    private fun filingDay(g: SecInsider.Geschaeft): String = g.f.ifBlank { g.d }

    // First day of the data (smallest day of a transaction), null without transactions.
    fun startOf(liste: List<SecInsider.Geschaeft>): String? = liste.minOfOrNull { it.d }

    // Statements about all companies of the list, rarest first. ende: last day that the data cover (JJJJ-MM-TT).
    fun rarityFindings(liste: List<SecInsider.Geschaeft>, ende: String, beginn: String, neuTage: Int = NEU_TAGE, historie: InsiderHistorie? = null): List<Fund> =
        liste.groupBy { it.k }
            .flatMap { (_, g) -> findingsForCompany(g, ende, beginn, neuTage, historie) }
            .sortedWith(compareByDescending<Fund> { it.luecke }.thenBy { it.art.ordinal }.thenByDescending { it.betrag })

    // Per company only the rarest statement: for the list across all securities.
    fun bestPerCompany(funde: List<Fund>): List<Fund> = funde.groupBy { it.symbol }.map { (_, l) -> l.first() }
        .sortedWith(compareByDescending<Fund> { it.luecke }.thenBy { it.art.ordinal }.thenByDescending { it.betrag })

    // Statements about one company, rarest first; geschaefte are all its filings (buys and sells).
    fun findingsForCompany(geschaefte0: List<SecInsider.Geschaeft>, ende: String, beginn: String, neuTage: Int = NEU_TAGE, historie: InsiderHistorie? = null): List<Fund> {
        if (geschaefte0.isEmpty() || isFund(geschaefte0.first().k, geschaefte0.first().e)) return emptyList()
        val geschaefte = geschaefte0.filter { it.kauf && it.wert > 0 }
        val alleTage = geschaefte0.map { filingDay(it) }
        val alle = geschaefte.filter { it.kauf && it.wert > 0 }.map { Kauf(it.person.trim().lowercase(), filingDay(it), nr(filingDay(it)), it.wert) }.sortedBy { it.tagNr }
        if (alle.isEmpty()) return emptyList()
        val symbol = geschaefte.first { it.kauf && it.wert > 0 }.k
        val name = geschaefte.first { it.kauf && it.wert > 0 }.e
        val endeNr = nr(ende)
        val beginnNr = nr(beginn)
        // History of this company (lying before, ending at most 60 days before the start of the data: a larger gap could not be
        // bridged); without an entry the calculation applies without history
        val h = historie?.firmen?.get(symbol)?.takeIf { historie.von < beginn && historie.bis >= LocalDate.parse(beginn).minusDays(60).toString() }
        val vonNr = if (h != null) nr(historie.von) else beginnNr
        val vonTag = if (h != null) historie.von else beginn
        val vonJahr = if (h != null) historie.jahr else 0
        fun dayText(n: Long) = LocalDate.ofEpochDay(n).toString()
        val neu = alle.filter { it.tagNr in (endeNr - neuTage + 1)..endeNr }
        if (neu.isEmpty()) return emptyList()
        val aus = ArrayList<Fund>()

        // First buy since: the earliest recent buy, with nothing before it or nothing for a long time
        run {
            val erster = neu.first()
            val vorher = alle.lastOrNull { it.tagNr < erster.tagNr }
            val hLetzter = if (vorher == null) h?.letzter else null
            val luecke = (erster.tagNr - (vorher?.tagNr ?: hLetzter?.tag ?: vonNr)).toInt()
            val betrag = alle.filter { it.tagNr == erster.tagNr }.sumOf { it.wert }
            // Without an earlier filing of the company only the coverage of the data is missing; the history knows the company
            val frueheresDa = h != null || alleTage.any { it < erster.tag }
            if (luecke >= LUECKE_TAGE && betrag >= MIN_BETRAG && frueheresDa) {
                val seit = vorher?.tag ?: hLetzter?.let { dayText(it.tag) } ?: vonTag
                val ohne = vorher == null && hLetzter == null
                aus += Fund(symbol, name, Art.ERSTER, erster.tag, betrag, seit, ohne, luecke, seitJahr = if (ohne) vonJahr else 0)
            }
        }

        // As many buyers in one week as since: the largest number of different buyers in seven days among the recent buys
        run {
            fun topBuyers(bis: Long) = alle.filter { it.tagNr in (bis - 6)..bis }.map { it.person }.toSet().size
            val spitze = neu.map { it.tagNr }.distinct().map { it to topBuyers(it) }.maxWithOrNull(compareBy<Pair<Long, Int>> { it.second }.thenBy { it.first }) ?: return@run
            val (bis, zahl) = spitze
            if (zahl < MIN_KAEUFER) return@run
            // Last day before that (outside this week) on which a week had at least as many buyers
            val vorher = alle.filter { it.tagNr < bis - 6 }.map { it.tagNr }.distinct().lastOrNull { topBuyers(it) >= zahl }
            val hWoche = if (vorher == null) h?.lastWeekWith(zahl) else null
            val luecke = (bis - 6 - (vorher ?: hWoche?.tag ?: vonNr)).toInt()
            val betrag = alle.filter { it.tagNr in (bis - 6)..bis }.sumOf { it.wert }
            if (luecke >= LUECKE_TAGE && betrag >= MIN_BETRAG) {
                val tag = LocalDate.ofEpochDay(bis).toString()
                val ohne = vorher == null && hWoche == null
                aus += Fund(symbol, name, Art.WOCHE, tag, betrag, (vorher ?: hWoche?.tag)?.let { dayText(it) } ?: vonTag, ohne, luecke, zahl, seitJahr = if (ohne) vonJahr else 0)
            }
        }

        // Largest buy since: the largest recent buy against the earlier ones; at least two earlier buys for comparison
        run {
            val gross = neu.maxWithOrNull(compareBy<Kauf> { it.wert }.thenBy { it.tagNr }) ?: return@run
            val frueher = alle.filter { it.tagNr < gross.tagNr }
            if (frueher.size + (h?.n ?: 0) < 2 || gross.wert < MIN_BETRAG) return@run
            val bisher = maxOf(frueher.maxOfOrNull { it.wert } ?: 0.0, h?.groesster ?: 0.0)
            if (gross.wert < FAKTOR * bisher) return@run
            val vorher = frueher.lastOrNull { it.wert >= gross.wert }
            val hVorher = if (vorher == null) h?.lastWithAmount(gross.wert) else null
            val luecke = (gross.tagNr - (vorher?.tagNr ?: hVorher?.tag ?: vonNr)).toInt()
            val ohne = vorher == null && hVorher == null
            aus += Fund(symbol, name, Art.GROESSTER, gross.tag, gross.wert, vorher?.tag ?: hVorher?.let { dayText(it.tag) } ?: vonTag, ohne, luecke, faktor = gross.wert / bisher, seitJahr = if (ohne) vonJahr else 0)
        }
        return aus.sortedWith(compareByDescending<Fund> { it.luecke }.thenBy { it.art.ordinal })
    }
}
