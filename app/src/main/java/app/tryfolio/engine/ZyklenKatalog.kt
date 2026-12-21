package app.tryfolio.engine

import app.tryfolio.engine.Zyklen.Anzeichen
import app.tryfolio.engine.Zyklen.Einheit

// The app's cycles (0.88): per cycle the series, the rule, the indications and the affected industries. All series are
// freely usable (FRED with attribution and without storing, World Bank CC BY 4.0, NBER dating as a fact with source). The
// thresholds are the app's own definitions and are in the explainer sheet of the cycle.
object ZyklenKatalog {

    enum class Quelle { NBER, FRED, WELTBANK, CLI }

    // Condition on a value: ueber (greater than grenze) or unter (less than grenze)
    class Bed(val ueber: Boolean, val grenze: Double) {
        fun appliesTo(w: Double) = if (ueber) w > grenze else w < grenze
    }

    private fun isAboveLimit(g: Double) = Bed(true, g)
    private fun unter(g: Double) = Bed(false, g)

    // What is measured of the series: last value, change in points or percent over monate, or the annual rate
    // of an index (display) with the change of this rate over monate (check)
    enum class Messung { LETZTER, AENDERUNG, PROZENT, RATE }

    // quelle: FRED ID of the series or a sign of the early warning (ZINSKURVE, SAHM, HOCHZINS, STRESS) or NYFED.
    // beiSteigend and beiFallend: condition under which the rule points to a change, depending on whether the current phase is
    // a rising or falling phase of the series; null: there is no rule for this phase.
    class AnzeichenDef(
        val id: String, val quelle: String, val messung: Messung = Messung.LETZTER, val monate: Int = 0,
        val beiSteigend: Bed? = null, val beiFallend: Bed? = null, val einheit: String = "pkt",
    )

    // Rule of the cycle: schwelle (absolute or as a fraction), relativ
    class Def(
        val id: String, val quelle: Quelle, val reihe: String, val schwelle: Double, val relativ: Boolean,
        val steigend: String, val fallend: String, val einheit: Einheit, val unit: String,
        val branchen: Set<String>, val beispiele: List<String>, val anzeichen: List<AnzeichenDef>,
        val ereignisse: List<String>, val treiber: String? = null, val land: String? = null,
        // The rule cuts the phases from the annual rate of the series (percent against the month of the previous year), not from its level
        val jahresrate: Boolean = false,
        val lizenz: String = "",
    )

    const val NBER_ID = "konjunktur"
    const val LAENDER_ID = "laender"

    // Keys of the early warning and the NY Fed for indications from existing signs of the app
    const val NYFED = "NYFED"

    // Phases of the leading indicator, in the order of a cycle
    val CLI_PHASEN = listOf("AUFSCHWUNG", "ABSCHWAECHUNG", "ABSCHWUNG", "ERHOLUNG")

    // Countries with an OECD leading indicator at FRED (alpha-3) and their catalog country (alpha-2)
    val LAENDER = listOf(
        "USA" to "US", "DEU" to "DE", "CHN" to "CN", "JPN" to "JP", "GBR" to "GB", "FRA" to "FR", "ITA" to "IT", "ESP" to "ES",
        "CAN" to "CA", "KOR" to "KR", "IND" to "IN", "BRA" to "BR", "MEX" to "MX", "AUS" to "AU", "TUR" to "TR", "IDN" to "ID", "ZAF" to "ZA",
    )

    fun cliSeriesId(land: String) = land + Fruehindikator.FRED_ENDUNG

    val ALLE: List<Def> = listOf(
        Def(
            NBER_ID, Quelle.NBER, "NBER", 0.0, false, Zyklen.EXPANSION, Zyklen.REZESSION, Einheit.MONATE, "monate",
            branchen = setOf("MASCHINEN", "FAHRZEUGE", "CHEMIE", "VERKEHR", "BAU", "BERGBAU", "GASTGEWERBE"),
            beispiele = listOf("CAT", "DE", "GM", "F", "UNP", "FDX", "DOW", "FCX", "DAL", "HD"),
            anzeichen = listOf(
                AnzeichenDef("zinskurve", "ZINSKURVE", beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0)),
                AnzeichenDef("sahm", "SAHM", beiSteigend = isAboveLimit(0.5 - 1e-9), beiFallend = unter(0.5 - 1e-9)),
                AnzeichenDef("nyfed", NYFED, einheit = "pct", beiSteigend = isAboveLimit(RezessionNyFed.SCHWELLE), beiFallend = unter(RezessionNyFed.SCHWELLE + 1e-9)),
                AnzeichenDef("hochzins", "HOCHZINS", beiSteigend = isAboveLimit(4.5 - 1e-9), beiFallend = unter(4.5 - 1e-9)),
            ),
            ereignisse = listOf("volcker", "opec1973", "golf1990", "dotcom", "lehman", "pandemie", "ukraine"),
            lizenz = "NBER, FRED",
        ),
        Def(
            LAENDER_ID, Quelle.CLI, "CLI", 0.0, false, "", "", Einheit.MONATE, "monate",
            branchen = setOf("MASCHINEN", "FAHRZEUGE", "CHEMIE", "VERKEHR", "BAU", "BERGBAU", "ELEKTRO"),
            beispiele = emptyList(),
            anzeichen = emptyList(),
            ereignisse = listOf("lehman", "pandemie", "ukraine", "wto2001"),
            lizenz = "OECD, FRED",
        ),
        Def(
            "zins", Quelle.FRED, "FEDFUNDS", 1.5, false, "erhoehung", "senkung", Einheit.MONATE, "monate",
            branchen = setOf("BANKEN", "IMMOBILIEN", "BAU", "VERSORGER"),
            beispiele = listOf("JPM", "BAC", "WFC", "GS", "PLD", "O", "DHI"),
            anzeichen = listOf(
                AnzeichenDef("kerninflation", "PCEPILFE", Messung.RATE, 6, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "pct1"),
                AnzeichenDef("zinskurve", "ZINSKURVE", beiSteigend = unter(0.0)),
                AnzeichenDef("sahm", "SAHM", beiSteigend = isAboveLimit(0.5 - 1e-9), beiFallend = unter(0.3)),
            ),
            ereignisse = listOf("volcker", "lehman", "fedNull2020", "fed2022", "fed2024"),
            lizenz = "Board of Governors, FRED",
        ),
        Def(
            "kredit", Quelle.FRED, "DRTSCILM", 20.0, false, "verschaerfung", "lockerung", Einheit.MONATE, "monate",
            branchen = setOf("BANKEN", "HOLDINGS"),
            beispiele = listOf("JPM", "BAC", "C", "WFC", "GS", "MS"),
            anzeichen = listOf(
                AnzeichenDef("hochzins", "HOCHZINS", beiSteigend = unter(4.5), beiFallend = isAboveLimit(4.5 - 1e-9)),
                AnzeichenDef("stress", "STRESS", beiSteigend = unter(0.0), beiFallend = isAboveLimit(-1e-9)),
                AnzeichenDef("sloos", "DRTSCILM", einheit = "pct", beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0)),
            ),
            ereignisse = listOf("lehman", "pandemie", "svb"),
            lizenz = "Board of Governors, FRED",
        ),
        Def(
            "rohstoffe", Quelle.FRED, "PALLFNFINDEXM", 0.25, true, "hausse", "baisse", Einheit.MONATE, "monate",
            branchen = setOf("BERGBAU", "OEL_GAS", "CHEMIE", "FORST"),
            beispiele = listOf("XOM", "CVX", "SHEL.L", "FCX", "RIO.L", "NUE"),
            anzeichen = listOf(
                AnzeichenDef("dollar", "DTWEXBGS", Messung.PROZENT, 6, beiSteigend = isAboveLimit(0.0), beiFallend = unter(0.0), einheit = "pct1"),
                AnzeichenDef("china", "CHNLOLITOAASTSAM", Messung.AENDERUNG, 6, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0)),
                AnzeichenDef("oel", "MCOILWTICO", Messung.PROZENT, 6, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "pct1"),
            ),
            ereignisse = listOf("opec1973", "golf1990", "wto2001", "lehman", "opec2014", "opec2016", "pandemie", "oelpreiskrieg", "ukraine"),
            lizenz = "IWF, EIA, Board of Governors, OECD, FRED",
        ),
        Def(
            "halbleiter", Quelle.FRED, "IPG3344S", 10.0, false, "ausweitung", "abschwung", Einheit.MONATE, "monate",
            branchen = setOf("HALBLEITER"),
            beispiele = listOf("NVDA", "MU", "AMD", "INTC", "TSM", "ASML.AS", "AMAT", "LRCX", "TXN", "QCOM"),
            anzeichen = listOf(
                AnzeichenDef("produktion", "IPG3344S", Messung.PROZENT, 3, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "pct1"),
                AnzeichenDef("auftraege", "NEWORDER", Messung.PROZENT, 6, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "pct1"),
                AnzeichenDef("lager", "ISRATIO", Messung.AENDERUNG, 6, beiSteigend = isAboveLimit(0.0), beiFallend = unter(0.0), einheit = "zahl2"),
            ),
            ereignisse = listOf("dotcom", "lehman", "pandemie", "chips", "exportkontrolle", "chatgpt"),
            jahresrate = true,
            lizenz = "Board of Governors, Census Bureau, FRED",
        ),
        Def(
            "bau", Quelle.FRED, "HOUST", 0.35, true, "ausweitung", "abschwung", Einheit.MONATE, "monate",
            branchen = setOf("BAU", "IMMOBILIEN"),
            beispiele = listOf("DHI", "LEN", "PHM", "NVR", "HD", "LOW"),
            anzeichen = listOf(
                AnzeichenDef("genehmigungen", "PERMIT", Messung.PROZENT, 3, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "pct1"),
                AnzeichenDef("zins10", "GS10", Messung.AENDERUNG, 12, beiSteigend = isAboveLimit(0.0), beiFallend = unter(0.0), einheit = "pkt"),
                AnzeichenDef("baubeginne", "HOUST", Messung.PROZENT, 3, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "pct1"),
            ),
            ereignisse = listOf("lehman", "hera2008", "fed2022", "pandemie"),
            lizenz = "Census Bureau, Board of Governors, FRED",
        ),
        Def(
            "lager", Quelle.FRED, "ISRATIO", 0.04, true, "aufbau", "abbau", Einheit.MONATE, "monate",
            branchen = setOf("VERKEHR", "EINZELHANDEL", "HANDEL"),
            beispiele = listOf("UPS", "FDX", "WMT", "TGT", "HD"),
            anzeichen = listOf(
                AnzeichenDef("lagerumsatz", "ISRATIO", Messung.AENDERUNG, 3, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "zahl2"),
                AnzeichenDef("einzelhandel", "RETAILIRSA", Messung.AENDERUNG, 3, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "zahl2"),
                AnzeichenDef("auftraege", "NEWORDER", Messung.PROZENT, 6, beiSteigend = isAboveLimit(0.0), beiFallend = unter(0.0), einheit = "pct1"),
            ),
            ereignisse = listOf("lehman", "pandemie", "suez"),
            lizenz = "Census Bureau, FRED",
        ),
        Def(
            "investition", Quelle.FRED, "NEWORDER", 0.10, true, "ausweitung", "abschwung", Einheit.MONATE, "monate",
            branchen = setOf("MASCHINEN", "ELEKTRO"),
            beispiele = listOf("CAT", "DE", "HON", "ETN", "EMR", "ROK", "SIE.DE", "ABBN.SW", "PH"),
            anzeichen = listOf(
                AnzeichenDef("auftraege", "NEWORDER", Messung.PROZENT, 6, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "pct1"),
                AnzeichenDef("auslastung", "TCU", Messung.AENDERUNG, 6, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "pkt"),
                AnzeichenDef("sloos", "DRTSCILM", einheit = "pct", beiSteigend = isAboveLimit(0.0), beiFallend = unter(0.0)),
            ),
            ereignisse = listOf("dotcom", "wto2001", "lehman", "tcja", "pandemie", "ira"),
            lizenz = "Census Bureau, Board of Governors, FRED",
        ),
        Def(
            "ruestung", Quelle.WELTBANK, "WLD", 0.3, false, "aufruestung", "rueckgang", Einheit.JAHRE, "jahre",
            branchen = emptySet(),
            beispiele = listOf("RHM.DE", "HAG.DE", "R3NK.DE", "LMT", "NOC", "GD", "RTX", "LHX", "BA.L", "LDO.MI", "SAAB-B.ST", "HO.PA", "KOG.OL", "HII", "TKMS.DE"),
            anzeichen = listOf(
                AnzeichenDef("usa", "WB:USA", Messung.AENDERUNG, 36, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "pkt2"),
                AnzeichenDef("europa", "WB:EUU", Messung.AENDERUNG, 36, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "pkt2"),
                AnzeichenDef("deutschland", "WB:DEU", Messung.AENDERUNG, 36, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "pkt2"),
                AnzeichenDef("ruestauftraege", "ADEFNO", Messung.PROZENT, 12, beiSteigend = unter(0.0), beiFallend = isAboveLimit(0.0), einheit = "pct1"),
            ),
            ereignisse = listOf("tonkin", "afghanistan1979", "udssr", "elf11", "bca2011", "krim", "ukraine", "zeitenwende", "hamas", "wales", "haag", "schuldenbremse"),
            treiber = "ukraine",
            lizenz = "SIPRI, Weltbank, Census Bureau, FRED",
        ),
    )

    fun cycleDefById(id: String): Def? = ALLE.firstOrNull { it.id == id }

    // Cycle for a stock: ranks of the assignment (1) example list of a cycle (defense), (2) industry of the catalog,
    // (3) Yahoo sector or industry as text, (4) otherwise the US business cycle. branche: catalog key (HALBLEITER)
    // or null; industrie: text of the Yahoo industry.
    fun cycleFor(symbol: String, branche: String?, industrie: String): Def {
        ALLE.firstOrNull { it.branchen.isEmpty() && symbol in it.beispiele }?.let { return it }
        val nachBranche = when (branche) {
            "HALBLEITER" -> "halbleiter"
            "BAU", "IMMOBILIEN" -> "bau"
            "BERGBAU", "OEL_GAS", "CHEMIE", "FORST" -> "rohstoffe"
            "MASCHINEN", "ELEKTRO" -> "investition"
            "BANKEN" -> "kredit"
            "VERKEHR", "EINZELHANDEL", "HANDEL" -> "lager"
            else -> null
        }
        if (nachBranche != null) return cycleDefById(nachBranche)!!
        val i = industrie.lowercase()
        val nachText = when {
            i.contains("semiconductor") -> "halbleiter"
            i.contains("real estate") || i.contains("homebuild") || i.contains("construction") || i.contains("building") -> "bau"
            i.contains("oil") || i.contains("gas") || i.contains("mining") || i.contains("steel") || i.contains("gold") || i.contains("copper") || i.contains("chemical") -> "rohstoffe"
            i.contains("machinery") || i.contains("electrical equipment") || i.contains("industrial") -> "investition"
            i.contains("bank") || i.contains("credit") -> "kredit"
            i.contains("trucking") || i.contains("logistics") || i.contains("retail") || i.contains("distribution") -> "lager"
            else -> null
        }
        return cycleDefById(nachText ?: NBER_ID)!!
    }

    // Series that a cycle needs at FRED (IDs), without signs of the early warning and World Bank
    val ZEICHEN = setOf("ZINSKURVE", "SAHM", "HOCHZINS", "STRESS", NYFED)

    fun fredSeriesIds(d: Def): Set<String> =
        buildSet {
            if (d.quelle == Quelle.FRED) add(d.reihe)
            d.anzeichen.forEach { a -> if (a.quelle !in ZEICHEN && !a.quelle.startsWith("WB:")) add(a.quelle) }
        }

    fun worldBankSeriesIds(d: Def): Set<String> =
        buildSet {
            if (d.quelle == Quelle.WELTBANK) add(d.reihe)
            d.anzeichen.forEach { a -> if (a.quelle.startsWith("WB:")) add(a.quelle.removePrefix("WB:")) }
        }

    // All series of the indications are freely usable: FRED IDs with owner for the attribution
    class Daten(
        // Monthly series per ID (month number, value); World Bank series under "WB:<Land>" with January as month of the year
        val reihen: Map<String, List<Pair<Int, Double>>>,
        // Values of the early warning and the NY Fed: key to value
        val zeichen: Map<String, Double>,
    )

    // Value and verdict of an indication for the current phase. steigend: whether the current phase is the rising one of the cycle.
    fun evaluateSign(a: AnzeichenDef, d: Daten, steigend: Boolean): Anzeichen {
        val bed = if (steigend) a.beiSteigend else a.beiFallend
        val einzel = d.zeichen[a.quelle]
        if (einzel != null) return Anzeichen(a.id, einzel, bed?.appliesTo(einzel))
        val reihe = d.reihen[a.quelle].orEmpty()
        if (reihe.isEmpty()) return Anzeichen(a.id, null, null)
        val monat = reihe.last().first
        val (wert, pruef) = when (a.messung) {
            Messung.LETZTER -> reihe.last().second.let { it to it }
            Messung.AENDERUNG -> Zyklen.changeOf(reihe, a.monate).let { it to it }
            Messung.PROZENT -> Zyklen.percentChangeOver(reihe, a.monate).let { it to it }
            Messung.RATE -> {
                val jetzt = Zyklen.annualizedRate(reihe, monat)
                val vor = Zyklen.annualizedRate(reihe, monat - a.monate)
                jetzt to (if (jetzt != null && vor != null) jetzt - vor else null)
            }
        }
        return Anzeichen(a.id, wert, if (bed != null && pruef != null) bed.appliesTo(pruef) else null, monat)
    }

    // ------------------------------------------------------------ Result

    // laeufe: all phases, a: current phase with average, jetzt: month of the last value, reihe: the series for the chart
    // (month number, value; empty for NBER), land: chosen country for the countries cycle
    class Ergebnis(
        val def: Def, val laeufe: List<Zyklen.Lauf>, val a: Zyklen.Auswertung?, val jetzt: Int,
        val reihe: List<Pair<Int, Double>>, val anzeichen: List<Anzeichen>, val land: String? = null,
    ) {
        // true if the current phase is the rising one of the cycle
        val steigend: Boolean get() = a?.aktuell?.art == def.steigend
    }

    // NBER recessions: the shipped list (Weisheiten.NBER, peak and trough) and whatever the NY Fed file knows after that.
    // The file names the recession months: from the month after the peak to the trough. A recession that reaches in the file up to its
    // last month is still ongoing (only the peak counts).
    fun nberRecessionList(eingebaut: List<IntArray>, datei: RezessionNyFed.Reihe?): List<IntArray> {
        val letztes = eingebaut.maxOfOrNull { Zyklen.monthOf(it[0], it[1]) } ?: return eingebaut
        val neu = datei?.nber.orEmpty().filter { it.first - 1 > letztes }.map { (a, b) ->
            val hoch = a - 1
            if (b >= datei!!.bisNber) intArrayOf(RezessionNyFed.yearFor(hoch), RezessionNyFed.monthOfYear(hoch))
            else intArrayOf(RezessionNyFed.yearFor(hoch), RezessionNyFed.monthOfYear(hoch), RezessionNyFed.yearFor(b), RezessionNyFed.monthOfYear(b))
        }
        return eingebaut + neu
    }

    // Computes a cycle. hauptreihe: monthly series of the cycle (empty for NBER), rezessionen: list for NBER, jetzt: month
    // of the present (only for NBER, otherwise the last month of the series counts).
    fun computeCycle(d: Def, hauptreihe: List<Pair<Int, Double>>, daten: Daten, rezessionen: List<IntArray>, jetzt: Int, land: String? = null): Ergebnis? {
        val laeufe: List<Zyklen.Lauf>
        val bis: Int
        var gezeigt = hauptreihe
        when (d.quelle) {
            Quelle.NBER -> { laeufe = Zyklen.nberRuns(rezessionen); bis = jetzt }
            Quelle.CLI -> { if (hauptreihe.size < 4) return null; laeufe = Zyklen.cliRuns(hauptreihe); bis = hauptreihe.last().first }
            else -> {
                if (hauptreihe.size < 12) return null
                // With the annual rate the rule cuts the rate, the chart shows it
                val reihe = if (d.jahresrate) Zyklen.annualSeries(hauptreihe) else hauptreihe
                if (reihe.size < 12) return null
                laeufe = Zyklen.zigzagRuns(reihe, d.schwelle, d.relativ, d.steigend, d.fallend)
                bis = reihe.last().first
                gezeigt = reihe
            }
        }
        val a = Zyklen.evaluate(laeufe, bis)
        val steigend = a?.aktuell?.art == d.steigend
        val an = when {
            d.quelle == Quelle.CLI -> cliSigns(hauptreihe)
            else -> d.anzeichen.map { evaluateSign(it, daten, steigend) }
        }
        return Ergebnis(d, laeufe, a, bis, gezeigt, an, land)
    }

    // Indications for the economic phase of a country (leading indicator): all three rules check how close a change of the
    // four phases is. Value against 100, change against the previous month, change over three months. art: current phase.
    fun cliSigns(reihe: List<Pair<Int, Double>>): List<Anzeichen> {
        if (reihe.size < 4) return emptyList()
        val w = reihe.last().second
        val monat = reihe.last().first
        val m1 = w - reihe[reihe.size - 2].second
        val m3 = w - reihe[reihe.size - 4].second
        return listOf(
            Anzeichen("abstand", w - 100.0, kotlin.math.abs(w - 100.0) < CLI_NAEHE, monat),
            Anzeichen("monat", m1, kotlin.math.abs(m1) < CLI_FLAU, monat),
            Anzeichen("quartal", m3, (m3 > 0) != (m1 > 0) && m3 != 0.0, monat),
        )
    }

    // Distance to 100 in points below which a change across 100 is likely; monthly change below which the direction is weak
    const val CLI_NAEHE = 0.5
    const val CLI_FLAU = 0.05
}
