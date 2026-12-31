package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.NasdaqKalender.Wirtschaftstermin
import kotlin.math.abs

// [Wirkungskette] Conclusions from economic news (0.69): which report came, how far it was from
// expectations, what typically follows for interest rates, yields, currency and sectors, and what the market actually did
// on the same day. Pure functions without network.
//
// The rules are fixed and are documented with references in the file wirkungsketten-belege.md; in short:
// - Interest rates: reaction function of the central bank (Taylor 1993, Clarida/Gali/Gertler 2000): stronger growth and higher
//   inflation argue for later cuts or for hikes, weaker ones for earlier cuts.
// - Yields and currency: news about growth usually lifts yields and the currency (Andersen u. a. 2003).
// - Sectors: securities with long equity duration (growth, tech) react more strongly to interest rates (Dechow/Sloan/Soliman 2004).
// - Limit: whether data are good or bad for stocks depends on the state of the economy (Boyd/Hu/Jagannathan 2005).
// There are no probabilities and no price targets, only the direction of the typical consequence.
object Wirkungskette {

    // ------------------------------------------------------------ Regions

    enum class Region { US, EURO, UK, JP, CH, CN }

    // Country of the Nasdaq list; Germany and France hang on the ECB and the euro
    fun region(land: String): Region? = when (land) {
        "United States" -> Region.US
        "Euro Zone", "Germany", "France" -> Region.EURO
        "United Kingdom" -> Region.UK
        "Japan" -> Region.JP
        "Switzerland" -> Region.CH
        "China" -> Region.CN
        else -> null
    }

    // ------------------------------------------------------------ Event types

    enum class Thema { ARBEIT, WACHSTUM, KONSUM, STIMMUNG, IMMOBILIEN, PREISE, LOEHNE, ZINS }

    // Tolerance for "as expected": deviations up to max(absolute, relative to the expectation) count as within range.
    // Absolute in the units of the parsed value (K, M, B are already multiplied out, percentages in points).
    // vorzeichen: +1 if a higher value means stronger growth or higher prices, -1 if weaker.
    // gewicht: how strongly the report enters the overall statement.
    enum class Art(val thema: Thema, val vorzeichen: Int, val gewicht: Int, val absolut: Double, val relativ: Double) {
        STELLEN(Thema.ARBEIT, 1, 2, 15_000.0, 0.10),
        STELLEN_ADP(Thema.ARBEIT, 1, 1, 15_000.0, 0.15),
        ARBEITSLOSENQUOTE(Thema.ARBEIT, -1, 2, 0.05, 0.0),
        ERSTANTRAEGE(Thema.ARBEIT, -1, 1, 3_000.0, 0.04),
        ARBEITSLOSE_AENDERUNG(Thema.ARBEIT, -1, 1, 5_000.0, 0.0),
        OFFENE_STELLEN(Thema.ARBEIT, 1, 1, 100_000.0, 0.03),
        LOEHNE(Thema.LOEHNE, 1, 1, 0.05, 0.0),
        BIP(Thema.WACHSTUM, 1, 2, 0.1, 0.0),
        EINKAUFSMANAGER_ISM(Thema.WACHSTUM, 1, 2, 0.5, 0.0),
        EINKAUFSMANAGER(Thema.WACHSTUM, 1, 1, 0.5, 0.0),
        PRODUKTION(Thema.WACHSTUM, 1, 1, 0.3, 0.0),
        AUFTRAEGE(Thema.WACHSTUM, 1, 1, 0.5, 0.0),
        EINZELHANDEL(Thema.KONSUM, 1, 2, 0.3, 0.0),
        KONSUMAUSGABEN(Thema.KONSUM, 1, 1, 0.2, 0.0),
        VERTRAUEN(Thema.STIMMUNG, 1, 1, 1.0, 0.02),
        ZEW(Thema.STIMMUNG, 1, 1, 3.0, 0.0),
        IMMOBILIEN(Thema.IMMOBILIEN, 1, 1, 0.1, 0.04),
        VERBRAUCHERPREISE(Thema.PREISE, 1, 2, 0.05, 0.0),
        VERBRAUCHERPREISE_TOKIO(Thema.PREISE, 1, 1, 0.05, 0.0),
        ERZEUGERPREISE(Thema.PREISE, 1, 1, 0.1, 0.0),
        PREISINDEX_UMFRAGE(Thema.PREISE, 1, 1, 1.0, 0.0),
        INFLATIONSERWARTUNG(Thema.PREISE, 1, 1, 0.2, 0.0),
        ZINSENTSCHEID(Thema.ZINS, 1, 3, 0.01, 0.0),
    }

    private fun m(regex: String, art: Art) = Regex(regex, RegexOption.IGNORE_CASE) to art

    // Names of the Nasdaq list (English, as delivered); the first matching row applies. Regional figures
    // (Bayern, Hessen), imports, balances, CFTC and auctions do not count.
    private val MUSTER: List<Pair<Regex, Art>> = listOf(
        m("^(Fed|ECB|BoE|BoJ|SNB|PBoC) Interest Rate Decision$|^Loan Prime Rate.*", Art.ZINSENTSCHEID),
        m("^(Nonfarm Payrolls|Private Nonfarm Payrolls)$", Art.STELLEN),
        m("^(ADP Nonfarm Employment Change|Manufacturing Payrolls)$", Art.STELLEN_ADP),
        m("^(U6 )?Unemployment Rate( s\\.a\\.)?$|^German Unemployment Rate$", Art.ARBEITSLOSENQUOTE),
        m("^(Initial|Continuing) Jobless Claims$", Art.ERSTANTRAEGE),
        m("^German Unemployment Change$", Art.ARBEITSLOSE_AENDERUNG),
        m("^JOLTS Job Openings$", Art.OFFENE_STELLEN),
        m("^(Average Hourly Earnings( \\(YoY\\))?|Employment Cost Index|Average Cash Earnings|Overall wage income of employees)$", Art.LOEHNE),
        m("^((French|German) )?GDP$", Art.BIP),
        m("^ISM (Manufacturing|Non-Manufacturing) PMI$", Art.EINKAUFSMANAGER_ISM),
        m("^(?!.*Construction).*PMI$", Art.EINKAUFSMANAGER),
        m("^((French|German) )?Industrial Production$", Art.PRODUKTION),
        m("^((German) )?Factory Orders$|^Durable Goods Orders$|^Core Durable Goods Orders$|^Core Machinery Orders$", Art.AUFTRAEGE),
        m("^((German) )?Retail Sales$|^Core Retail Sales.*$|^Retail Sales Ex.*$", Art.EINZELHANDEL),
        m("^(Personal Spending|French Consumer Spending|Real Consumer Spending)$", Art.KONSUMAUSGABEN),
        m("^ZEW .*$", Art.ZEW),
        m("^(CB Consumer Confidence|Consumer Confidence|Michigan Consumer Sentiment|Michigan Consumer Expectations|French Consumer Confidence|GfK German Consumer Climate|SECO Consumer Climate|Ifo .*|Business Climate|Business and Consumer Survey|Industrial Sentiment|Services Sentiment|KOF Leading Indicators|Household Confidence)$", Art.VERTRAUEN),
        m("^(Housing Starts|Building Permits|New Home Sales|Existing Home Sales|Pending Home Sales|Nationwide HPI|Lloyds House Price Index|House Price Index|Mortgage Approvals)$", Art.IMMOBILIEN),
        m("^(Tokyo CPI|Tokyo Core CPI|BoJ Core CPI)$", Art.VERBRAUCHERPREISE_TOKIO),
        m("^(CPI|Core CPI|French CPI|French HICP|German CPI|German HICP|HICP ex Energy & Food|Core PCE Price Index|Core PCE Prices|PCE Price index|PCE Prices)$", Art.VERBRAUCHERPREISE),
        m("^ISM (Manufacturing|Non-Manufacturing) Prices$", Art.PREISINDEX_UMFRAGE),
        m("^(PPI|French PPI|German WPI|German Import Price Index)$", Art.ERZEUGERPREISE),
        m("^(Michigan 1-Year Inflation Expectations|NY Fed 1-Year Consumer Inflation Expectations)$", Art.INFLATIONSERWARTUNG),
    )

    fun kindFor(name: String): Art? = MUSTER.firstOrNull { it.first.containsMatchIn(name.trim()) }?.second

    // ------------------------------------------------------------ Reading values

    // „165K“, „1,701K“, „7.523M“, „4.1%“, „-132.60B“: number with the suffix multiplied out; null if unreadable
    fun numberFrom(s: String?): Double? {
        var t = s?.trim()?.removeSuffix("%")?.trim() ?: return null
        if (t.isEmpty()) return null
        val faktor = when (t.last()) { 'K' -> 1e3; 'M' -> 1e6; 'B' -> 1e9; 'T' -> 1e12; else -> 1.0 }
        if (faktor != 1.0) t = t.dropLast(1)
        t = t.replace(",", "").replace("$", "").replace("€", "").replace("£", "").replace("¥", "")
        return t.toDoubleOrNull()?.times(faktor)
    }

    // ------------------------------------------------------------ Surprise

    // STAERKER: higher in the direction of growth or prices (so lower for unemployment rate and initial claims)
    enum class Lage { STAERKER, SCHWAECHER, ERWARTET }

    // Reference: against the expectation (consensus) or, if there is none, against the previous value
    enum class Bezug { ERWARTUNG, VORWERT }

    data class Posten(
        val art: Art,
        val name: String,
        val land: String,
        val region: Region,
        val ist: String,
        val referenz: String,
        val bezug: Bezug,
        val lage: Lage,
    )

    // Surprise of a published report; null for unknown type, without an actual value or without a comparison value
    fun surpriseOf(t: Wirtschaftstermin): Posten? {
        val art = kindFor(t.name) ?: return null
        val region = region(t.land) ?: return null
        val istText = t.ist ?: return null
        val ist = numberFrom(istText) ?: return null
        val bezug = if (t.erwartet != null && numberFrom(t.erwartet) != null) Bezug.ERWARTUNG else Bezug.VORWERT
        val refText = (if (bezug == Bezug.ERWARTUNG) t.erwartet else t.vorher) ?: return null
        val ref = numberFrom(refText) ?: return null
        val d = ist - ref
        val grenze = maxOf(art.absolut, art.relativ * abs(ref))
        val lage = when {
            abs(d) <= grenze + 1e-9 -> Lage.ERWARTET
            d * art.vorzeichen > 0 -> Lage.STAERKER
            else -> Lage.SCHWAECHER
        }
        return Posten(art, t.name, t.land, region, istText, refText, bezug, lage)
    }

    // ------------------------------------------------------------ Chain

    enum class Fall {
        ERWARTET, GEMISCHT, STARK, SCHWACH, HEISS, GOLDILOCKS, STAGFLATION, SCHWACH_ENTSPANNT, INFLATION_HOCH, INFLATION_NIEDRIG,
        ZINS_STRAFFER, ZINS_LOCKERER, ZINS_ERWARTET,
    }

    enum class ZinsFolge { SENKUNG_WENIGER, ERHOEHUNG_MEHR, SENKUNG_MEHR, KEIN_DRUCK, ZIELKONFLIKT, STRAFFER, LOCKERER, LOCKERUNG_WENIGER, LOCKERUNG_MEHR }

    enum class Rich { HOEHER, TIEFER, OFFEN }

    enum class Sektor { TECH, IMMOBILIEN, VERSORGER, KLEINWERTE, BANKEN, ZYKLIKER, ENERGIE, ROHSTOFFE, DEFENSIV, EXPORTEURE, LUXUS }

    data class Kette(
        val zins: ZinsFolge?,
        val rendite: Rich?,
        val waehrung: Rich?,
        val gestuetzt: List<Sektor>,
        val belastet: List<Sektor>,
    )

    // Direction of an axis from the reports: null without a report, ERWARTET if all within range, a null value cannot represent
    // GEMISCHT as a state, hence a pair (state, mixed)
    private data class Achse(val lage: Lage?, val gemischt: Boolean)

    private fun axisFor(posten: List<Posten>): Achse {
        if (posten.isEmpty()) return Achse(null, false)
        val plus = posten.filter { it.lage == Lage.STAERKER }.sumOf { it.art.gewicht }
        val minus = posten.filter { it.lage == Lage.SCHWAECHER }.sumOf { it.art.gewicht }
        return when {
            plus == 0 && minus == 0 -> Achse(Lage.ERWARTET, false)
            minus == 0 -> Achse(Lage.STAERKER, false)
            plus == 0 -> Achse(Lage.SCHWAECHER, false)
            plus >= 2 * minus -> Achse(Lage.STAERKER, false)
            minus >= 2 * plus -> Achse(Lage.SCHWAECHER, false)
            else -> Achse(null, true)
        }
    }

    private fun growthItems(p: List<Posten>) = p.filter { it.art.thema != Thema.PREISE && it.art.thema != Thema.LOEHNE && it.art.thema != Thema.ZINS }
    private fun priceItems(p: List<Posten>) = p.filter { it.art.thema == Thema.PREISE || it.art.thema == Thema.LOEHNE }

    // Case from the growth and price axes; rate decisions take precedence
    fun caseOf(posten: List<Posten>): Fall {
        posten.filter { it.art == Art.ZINSENTSCHEID }.let { z ->
            if (z.isNotEmpty()) return when {
                z.any { it.lage == Lage.STAERKER } -> Fall.ZINS_STRAFFER
                z.any { it.lage == Lage.SCHWAECHER } -> Fall.ZINS_LOCKERER
                else -> Fall.ZINS_ERWARTET
            }
        }
        val w = axisFor(growthItems(posten))
        val p = axisFor(priceItems(posten))
        val wl = w.lage?.takeIf { it != Lage.ERWARTET }
        val pl = p.lage?.takeIf { it != Lage.ERWARTET }
        return when {
            wl == Lage.STAERKER && pl == Lage.SCHWAECHER -> Fall.GOLDILOCKS
            wl == Lage.STAERKER && pl == Lage.STAERKER -> Fall.HEISS
            wl == Lage.STAERKER -> Fall.STARK
            wl == Lage.SCHWAECHER && pl == Lage.STAERKER -> Fall.STAGFLATION
            wl == Lage.SCHWAECHER && pl == Lage.SCHWAECHER -> Fall.SCHWACH_ENTSPANNT
            wl == Lage.SCHWAECHER -> Fall.SCHWACH
            pl == Lage.STAERKER -> Fall.INFLATION_HOCH
            pl == Lage.SCHWAECHER -> Fall.INFLATION_NIEDRIG
            w.gemischt || p.gemischt -> Fall.GEMISCHT
            else -> Fall.ERWARTET
        }
    }

    // Chain for a case; null without a clear consequence (as expected, mixed, rate decision as expected)
    fun chainOf(fall: Fall, region: Region): Kette? {
        if (region == Region.CN) return chinaChain(fall)
        val k = when (fall) {
            Fall.STARK -> Kette(ZinsFolge.SENKUNG_WENIGER, Rich.HOEHER, Rich.HOEHER,
                listOf(Sektor.BANKEN, Sektor.ZYKLIKER), listOf(Sektor.TECH, Sektor.IMMOBILIEN, Sektor.VERSORGER, Sektor.KLEINWERTE))
            Fall.HEISS -> Kette(ZinsFolge.ERHOEHUNG_MEHR, Rich.HOEHER, Rich.HOEHER,
                listOf(Sektor.BANKEN, Sektor.ZYKLIKER, Sektor.ENERGIE), listOf(Sektor.TECH, Sektor.IMMOBILIEN, Sektor.VERSORGER, Sektor.KLEINWERTE))
            Fall.INFLATION_HOCH -> Kette(ZinsFolge.SENKUNG_WENIGER, Rich.HOEHER, Rich.HOEHER,
                listOf(Sektor.ENERGIE, Sektor.ROHSTOFFE, Sektor.BANKEN), listOf(Sektor.TECH, Sektor.IMMOBILIEN, Sektor.VERSORGER, Sektor.KLEINWERTE))
            Fall.INFLATION_NIEDRIG -> Kette(ZinsFolge.SENKUNG_MEHR, Rich.TIEFER, Rich.TIEFER,
                listOf(Sektor.TECH, Sektor.IMMOBILIEN, Sektor.VERSORGER, Sektor.KLEINWERTE), emptyList())
            Fall.SCHWACH, Fall.SCHWACH_ENTSPANNT -> Kette(ZinsFolge.SENKUNG_MEHR, Rich.TIEFER, Rich.TIEFER,
                listOf(Sektor.TECH, Sektor.IMMOBILIEN, Sektor.VERSORGER, Sektor.DEFENSIV), listOf(Sektor.BANKEN, Sektor.ZYKLIKER))
            Fall.GOLDILOCKS -> Kette(ZinsFolge.KEIN_DRUCK, null, null,
                listOf(Sektor.TECH, Sektor.ZYKLIKER, Sektor.KLEINWERTE), emptyList())
            Fall.STAGFLATION -> Kette(ZinsFolge.ZIELKONFLIKT, Rich.OFFEN, Rich.OFFEN,
                listOf(Sektor.ENERGIE, Sektor.ROHSTOFFE, Sektor.DEFENSIV), listOf(Sektor.ZYKLIKER, Sektor.TECH, Sektor.KLEINWERTE))
            // Surprising rate decision: banks are missing because their reaction to rate surprises was measured as negative
            Fall.ZINS_STRAFFER -> Kette(ZinsFolge.STRAFFER, Rich.HOEHER, Rich.HOEHER,
                emptyList(), listOf(Sektor.TECH, Sektor.IMMOBILIEN, Sektor.VERSORGER, Sektor.KLEINWERTE))
            Fall.ZINS_LOCKERER -> Kette(ZinsFolge.LOCKERER, Rich.TIEFER, Rich.TIEFER,
                listOf(Sektor.TECH, Sektor.IMMOBILIEN, Sektor.VERSORGER, Sektor.KLEINWERTE), emptyList())
            Fall.ERWARTET, Fall.GEMISCHT, Fall.ZINS_ERWARTET -> return null
        }
        // A stronger currency burdens exporters (foreign revenue shrinks in home currency), a weaker one supports them
        return when (k.waehrung) {
            Rich.HOEHER -> k.copy(belastet = k.belastet + Sektor.EXPORTEURE)
            Rich.TIEFER -> k.copy(gestuetzt = k.gestuetzt + Sektor.EXPORTEURE)
            else -> k
        }
    }

    // China: activity works through commodity demand; the central bank eases on weakness
    private fun chinaChain(fall: Fall): Kette? = when (fall) {
        Fall.STARK, Fall.HEISS, Fall.GOLDILOCKS -> Kette(ZinsFolge.LOCKERUNG_WENIGER, null, Rich.HOEHER,
            listOf(Sektor.ROHSTOFFE, Sektor.ENERGIE, Sektor.LUXUS, Sektor.ZYKLIKER), emptyList())
        Fall.SCHWACH, Fall.SCHWACH_ENTSPANNT -> Kette(ZinsFolge.LOCKERUNG_MEHR, null, Rich.TIEFER,
            emptyList(), listOf(Sektor.ROHSTOFFE, Sektor.ENERGIE, Sektor.LUXUS, Sektor.ZYKLIKER))
        Fall.INFLATION_NIEDRIG -> Kette(ZinsFolge.LOCKERUNG_MEHR, null, null, emptyList(), emptyList())
        Fall.INFLATION_HOCH -> Kette(ZinsFolge.LOCKERUNG_WENIGER, null, null, emptyList(), emptyList())
        Fall.STAGFLATION -> Kette(ZinsFolge.ZIELKONFLIKT, null, Rich.OFFEN, emptyList(), emptyList())
        Fall.ZINS_STRAFFER -> Kette(ZinsFolge.STRAFFER, null, Rich.HOEHER, emptyList(), emptyList())
        Fall.ZINS_LOCKERER -> Kette(ZinsFolge.LOCKERER, null, Rich.TIEFER, emptyList(), emptyList())
        Fall.ERWARTET, Fall.GEMISCHT, Fall.ZINS_ERWARTET -> null
    }

    // ------------------------------------------------------------ Overall statement

    data class Aussage(
        val tag: Long,
        val region: Region,
        val fall: Fall,
        // by weight descending, otherwise the order of the reports is kept
        val posten: List<Posten>,
        // Topic of the weightiest report that carries the case; for the heading
        val kopf: Posten?,
        val kette: Kette?,
        // Day of the trading session in which the market reacts to the report (days since 1970, local date of the region);
        // for Japan and China not the New York day of the calendar list.
        val handelstag: Long = tag,
    )

    // Time zone and market close (local time) of the regions whose reports in New York time fall on a different calendar day
    // than the session in which the market reacts.
    private fun localDecisionTime(region: Region): Pair<java.time.ZoneId, java.time.LocalTime>? = when (region) {
        Region.JP -> java.time.ZoneId.of("Asia/Tokyo") to java.time.LocalTime.of(15, 30)
        Region.CN -> java.time.ZoneId.of("Asia/Shanghai") to java.time.LocalTime.of(15, 0)
        else -> null
    }

    // Day of the session in which the region's market reacts to the events: local date of the event, after the close
    // the next day, on weekends the Monday; with several events the day with the most weight (on a tie
    // the earlier one). Without a time of day or for regions without offset the New York day.
    fun tradingDay(tag: Long, region: Region, termine: List<Wirtschaftstermin>): Long {
        val (zone, schluss) = localDecisionTime(region) ?: return tag
        val gewicht = HashMap<Long, Int>()
        for (t in termine) {
            val art = surpriseOf(t)?.art ?: continue
            val ms = app.tryfolio.market.NasdaqKalender.instantOf(t) ?: continue
            val ort = java.time.Instant.ofEpochMilli(ms).atZone(zone)
            var tagOrt = ort.toLocalDate()
            if (ort.toLocalTime() >= schluss) tagOrt = tagOrt.plusDays(1)
            if (tagOrt.dayOfWeek == java.time.DayOfWeek.SATURDAY) tagOrt = tagOrt.plusDays(2)
            if (tagOrt.dayOfWeek == java.time.DayOfWeek.SUNDAY) tagOrt = tagOrt.plusDays(1)
            val k = tagOrt.toEpochDay()
            gewicht[k] = (gewicht[k] ?: 0) + art.gewicht
        }
        return gewicht.entries.sortedWith(compareByDescending<Map.Entry<Long, Int>> { it.value }.thenBy { it.key }).firstOrNull()?.key ?: tag
    }

    // Statement on a region's reports on one day. mindestGewicht: 2 for the daily overview, so that a
    // single marginal figure gets no card; null without a usable report.
    fun statementOf(tag: Long, region: Region, termine: List<Wirtschaftstermin>, mindestGewicht: Int = 0): Aussage? {
        // same name several times (monthly and annual value): the first row with an expectation
        val posten = termine.filter { region(it.land) == region }
            .sortedBy { it.erwartet == null }
            .mapNotNull { surpriseOf(it) }
            .distinctBy { it.name }
            .sortedByDescending { it.art.gewicht }
        if (posten.isEmpty() || posten.sumOf { it.art.gewicht } < mindestGewicht) return null
        val fall = caseOf(posten)
        val traegt: (Posten) -> Boolean = when (fall) {
            Fall.ZINS_STRAFFER, Fall.ZINS_LOCKERER, Fall.ZINS_ERWARTET -> { p -> p.art == Art.ZINSENTSCHEID }
            else -> { p -> p.lage != Lage.ERWARTET }
        }
        return Aussage(tag, region, fall, posten, posten.firstOrNull(traegt) ?: posten.first(), chainOf(fall, region), tradingDay(tag, region, termine.filter { region(it.land) == region }))
    }

    // Statements of all regions per day, newest days first, within a day US, euro area, Great Britain, Japan,
    // Switzerland, China; statements without weight are missing
    fun statementsOf(termineJeTag: Map<Long, List<Wirtschaftstermin>>): List<Aussage> =
        termineJeTag.keys.sortedDescending().flatMap { tag ->
            Region.entries.mapNotNull { r -> statementOf(tag, r, termineJeTag[tag].orEmpty(), mindestGewicht = 2) }
        }

    // Statement on a single report (for the short reference in the calendar list); null without a consequence or as expected
    fun singleSymbol(t: Wirtschaftstermin): Aussage? {
        val p = surpriseOf(t) ?: return null
        if (p.lage == Lage.ERWARTET && p.art != Art.ZINSENTSCHEID) return null
        return statementOf(t.tag, p.region, listOf(t))?.takeIf { it.kette != null }
    }

    // Country or region for the card heading: for mixed countries in the euro area "Euro Zone", otherwise the country of the head item
    fun statementCountry(a: Aussage): String? =
        if (a.region == Region.EURO && a.posten.map { it.land }.distinct().size > 1) "Euro Zone" else a.kopf?.land

    // ------------------------------------------------------------ Cross-check with prices

    enum class Urteil { PASST, ANDERS, GEMISCHT, OFFEN }

    enum class ZeilenArt { RENDITE, WAEHRUNG, INDEX, SEKTOR }

    // erwartung: +1 rises, -1 falls according to the chain, 0 without a statement; passt null without a statement or on sideways movement.
    // aenderung: basis points for the yield, otherwise percent. schluessel: ticker of the market or name of the sector.
    data class Zeile(val art: ZeilenArt, val schluessel: String, val aenderung: Double, val bp: Boolean, val erwartung: Int, val passt: Boolean?)

    // Expected policy rate in twelve months according to Fed funds futures, on the previous day and on the day of the report
    data class ZinsPfad(val vorher: Double, val nachher: Double)

    data class Reaktion(val zeilen: List<Zeile>, val sektoren: List<Zeile>, val urteil: Urteil, val zins: ZinsPfad?)

    // Prices per region: Yahoo tickers
    data class Satz(
        val rendite: String?,
        val waehrung: String?,
        val waehrungInvertiert: Boolean,
        val vergleich: String,
        val indizes: List<String>,
        val sektoren: Map<Sektor, List<String>>,
    )

    private val SEKTOREN_US: Map<Sektor, List<String>> = mapOf(
        Sektor.TECH to listOf("XLK"), Sektor.IMMOBILIEN to listOf("XLRE"), Sektor.VERSORGER to listOf("XLU"),
        Sektor.KLEINWERTE to listOf("^RUT"), Sektor.BANKEN to listOf("XLF"), Sektor.ZYKLIKER to listOf("XLY", "XLI"),
        Sektor.ENERGIE to listOf("XLE"), Sektor.ROHSTOFFE to listOf("XLB"), Sektor.DEFENSIV to listOf("XLP", "XLV"),
    )

    // iShares STOXX Europe 600 sector ETFs (Xetra), checked with Yahoo on 07.11.2026
    private val SEKTOREN_EU: Map<Sektor, List<String>> = mapOf(
        Sektor.TECH to listOf("EXV3.DE"), Sektor.IMMOBILIEN to listOf("EXI5.DE"), Sektor.VERSORGER to listOf("EXH9.DE"),
        Sektor.BANKEN to listOf("EXV1.DE"), Sektor.ZYKLIKER to listOf("EXH4.DE"), Sektor.ENERGIE to listOf("EXH1.DE"),
        Sektor.ROHSTOFFE to listOf("EXV6.DE"), Sektor.DEFENSIV to listOf("EXH3.DE", "EXV4.DE"), Sektor.LUXUS to listOf("EXH7.DE"),
    )

    fun sentenceOrRate(region: Region): Satz = when (region) {
        Region.US -> Satz("^TNX", "DX-Y.NYB", false, "^GSPC", listOf("^GSPC", "^NDX", "^RUT"), SEKTOREN_US)
        Region.EURO -> Satz(null, "EURUSD=X", false, "EXSA.DE", listOf("EXSA.DE", "^STOXX50E"), SEKTOREN_EU)
        Region.UK -> Satz(null, "GBPUSD=X", false, "^FTSE", listOf("^FTSE"), emptyMap())
        Region.JP -> Satz(null, "JPY=X", true, "^N225", listOf("^N225"), emptyMap())
        Region.CH -> Satz(null, "CHF=X", true, "^SSMI", listOf("^SSMI"), emptyMap())
        Region.CN -> Satz(null, "CNY=X", true, "000001.SS", listOf("000001.SS"), emptyMap())
    }

    // all tickers that the regions' cross-check needs (at most 20 per query, therefore split by region)
    fun allSymbols(region: Region): List<String> {
        val s = sentenceOrRate(region)
        return (listOfNotNull(s.rendite, s.waehrung) + s.indizes + s.sektoren.values.flatten()).distinct()
    }

    // Contract of the Fed funds futures for the rate in twelve months (eleven as a substitute)
    fun rateContracts(jahr: Int, monat: Int): List<String> =
        Zinserwartung.futuresContracts(jahr, monat, 14).let { k -> listOfNotNull(k.getOrNull(12), k.getOrNull(11)).map { it.symbol } }

    // Days since 1970 of a price point; two hours offset so that currency candles of the previous evening land on the right day
    private fun dayFrom(t: Long): Long = Math.floorDiv(t + 2 * 3_600_000L, 86_400_000L)

    // Close on the day and the close before; null if the day or a previous day is missing
    fun closesAround(kerzen: List<Candle>?, tag: Long): Pair<Double, Double>? {
        val liste = kerzen?.filter { it.close.isFinite() && it.close > 0 } ?: return null
        val i = liste.indexOfLast { dayFrom(it.t) == tag }
        if (i < 0) return null
        val davor = liste.take(i).lastOrNull { dayFrom(it.t) < tag } ?: return null
        return liste[i].close to davor.close
    }

    private fun percentOf(kerzen: List<Candle>?, tag: Long): Double? = closesAround(kerzen, tag)?.let { (a, b) -> (a / b - 1) * 100 }

    // Thresholds below which a move counts as sideways
    const val SCHWELLE_BP = 2.0
    const val SCHWELLE_WAEHRUNG = 0.1
    const val SCHWELLE_SEKTOR = 0.2
    // From this absolute countermove (percent) on, the verdict is no longer PASST but GEMISCHT
    const val SCHWELLE_GEGENLAUF = 0.5

    private fun directionOf(r: Rich?): Int = when (r) { Rich.HOEHER -> 1; Rich.TIEFER -> -1; else -> 0 }

    private fun fitsTo(erwartung: Int, v: Double, schwelle: Double): Boolean? =
        if (erwartung == 0 || abs(v) < schwelle) null else (v > 0) == (erwartung > 0)

    // Reaction on the trading day of the statement. kurse: Yahoo tickers to daily closes.
    fun marketReaction(a: Aussage, kurse: Map<String, List<Candle>>): Reaktion {
        val s = sentenceOrRate(a.region)
        val tag = a.handelstag
        val zeilen = ArrayList<Zeile>()
        s.rendite?.let { sym ->
            closesAround(kurse[sym], tag)?.let { (c, v) ->
                val bp = (c - v) * 100
                val e = directionOf(a.kette?.rendite)
                zeilen += Zeile(ZeilenArt.RENDITE, sym, bp, true, e, fitsTo(e, bp, SCHWELLE_BP))
            }
        }
        s.waehrung?.let { sym ->
            percentOf(kurse[sym], tag)?.let { p ->
                // Dollar per foreign currency (yen, franc, yuan): if the rate falls, the foreign currency strengthens
                val v = if (s.waehrungInvertiert) -p else p
                val e = directionOf(a.kette?.waehrung)
                zeilen += Zeile(ZeilenArt.WAEHRUNG, sym, v, false, e, fitsTo(e, v, SCHWELLE_WAEHRUNG))
            }
        }
        val vergleich = percentOf(kurse[s.vergleich], tag)
        for (sym in s.indizes) percentOf(kurse[sym], tag)?.let { zeilen += Zeile(ZeilenArt.INDEX, sym, it, false, 0, null) }
        // Sectors: daily change (mean of the tickers), verdict against the benchmark index
        val kette = a.kette
        val sektoren = s.sektoren.mapNotNull { (sektor, symbole) ->
            val p = symbole.mapNotNull { percentOf(kurse[it], tag) }.takeIf { it.isNotEmpty() }?.average() ?: return@mapNotNull null
            val e = when {
                kette == null -> 0
                sektor in kette.gestuetzt -> 1
                sektor in kette.belastet -> -1
                else -> 0
            }
            Zeile(ZeilenArt.SEKTOR, sektor.name, p, false, e, vergleich?.let { fitsTo(e, p - it, SCHWELLE_SEKTOR) })
        }.sortedByDescending { it.aenderung }
        val pruefungen = (zeilen.filter { it.art != ZeilenArt.INDEX } + sektoren).mapNotNull { it.passt }
        val ja = pruefungen.count { it }
        val nein = pruefungen.size - ja
        val sektorGegenlauf = sektoren.any { it.passt == true && it.erwartung * it.aenderung <= -SCHWELLE_GEGENLAUF }
        val indexZeilen = zeilen.filter { it.art == ZeilenArt.INDEX }
        val indexGegenlauf = kette != null && indexZeilen.isNotEmpty() && (
            (kette.gestuetzt.isNotEmpty() && kette.belastet.isEmpty() && indexZeilen.all { it.aenderung <= -SCHWELLE_GEGENLAUF }) ||
                (kette.belastet.isNotEmpty() && kette.gestuetzt.isEmpty() && indexZeilen.all { it.aenderung >= SCHWELLE_GEGENLAUF })
            )
        val urteil = when {
            kette == null || pruefungen.isEmpty() -> Urteil.OFFEN
            ja >= 2 * nein -> if (sektorGegenlauf || indexGegenlauf) Urteil.GEMISCHT else Urteil.PASST
            nein >= 2 * ja -> Urteil.ANDERS
            else -> Urteil.GEMISCHT
        }
        // Rows of the card: yield, currency, indices (without duplication with single-ticker sectors such as ^RUT) and the sectors of the chain
        val kartenSektoren = sektoren.filter { it.erwartung != 0 }
        val doppelteIndizes = kartenSektoren.mapNotNull { z -> s.sektoren[Sektor.valueOf(z.schluessel)]?.singleOrNull() }.toSet()
        val kartenZeilen = zeilen.filterNot { it.art == ZeilenArt.INDEX && it.schluessel in doppelteIndizes }
        return Reaktion(kartenZeilen + kartenSektoren, sektoren, urteil, null)
    }

    // Rate path from the futures: first contract with prices on the day of the statement and before
    fun ratePath(kurse: Map<String, List<Candle>>, kontrakte: List<String>, tag: Long): ZinsPfad? {
        for (sym in kontrakte) {
            val (c, v) = closesAround(kurse[sym], tag) ?: continue
            if (c !in 80.0..100.0 || v !in 80.0..100.0) continue
            return ZinsPfad(100 - v, 100 - c)
        }
        return null
    }
}
