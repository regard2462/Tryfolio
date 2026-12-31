package app.tryfolio.engine

import app.tryfolio.data.Candle

// Reaction of the market after a post of the President (0.76): price change of SPY and the sector ETFs matching the text
// in the hours after, from candles with less than one hour interval. The price at a point in time is
// the start of the candle that contains the point in time. Outside trading hours the value is missing. Pure
// functions without network; the reaction is after the post in time, not its consequence.
object PotusReaktion {

    const val MARKT = "SPY"

    // Intervals after the post in hours.
    val STUNDEN = listOf(1, 3)

    private const val STUNDE = 3_600_000L

    // At most this many sector ETFs per post.
    const val MAX_ETFS = 2

    private val REGELN: List<Pair<Regex, String>> = listOf(
        Regex("""\b(steel|aluminum|aluminium|stahl|metals?|mining|copper|kupfer)\b""", RegexOption.IGNORE_CASE) to "XME",
        Regex("""\b(tariffs?|zoll|zölle|zoelle|manufactur\w*|factor(y|ies)|industr\w*)\b""", RegexOption.IGNORE_CASE) to "XLI",
        Regex("""\b(oil|drill\w*|energy|lng|petrol\w*|pipeline|gas|öl|oel|energie)\b""", RegexOption.IGNORE_CASE) to "XLE",
        Regex("""\b(chips?|semiconductors?|nvidia|intel|tsmc|halbleiter)\b""", RegexOption.IGNORE_CASE) to "SMH",
        Regex("""\b(software|microsoft|oracle|cloud|ai|artificial intelligence|openai)\b""", RegexOption.IGNORE_CASE) to "IGV",
        Regex("""\b(google|alphabet|meta|facebook|netflix|disney|tiktok|media|hollywood|movies?|film\w*)\b""", RegexOption.IGNORE_CASE) to "XLC",
        Regex("""\b(banks?|fed|federal reserve|interest rates?|powell|zinsen?|notenbank)\b""", RegexOption.IGNORE_CASE) to "KBE",
        Regex("""\b(pharma\w*|drugs?|medicine|medicare|medicaid|obamacare|healthcare|medikamente?)\b""", RegexOption.IGNORE_CASE) to "PPH",
        Regex("""\b(defen[sc]e|military|army|navy|missiles?|nato|weapons?|rüstung|ruestung|boeing|lockheed)\b""", RegexOption.IGNORE_CASE) to "ITA",
        Regex("""\b(gold)\b""", RegexOption.IGNORE_CASE) to "GDX",
        Regex("""\b(cars?|autos?|vehicles?|tesla|ford|general motors|autos)\b""", RegexOption.IGNORE_CASE) to "XLY",
        Regex("""\b(solar|wind|windmills?|green new deal|clean energy)\b""", RegexOption.IGNORE_CASE) to "ICLN",
        Regex("""\b(nuclear|electricity|utilities|power plants?|atom\w*|strom)\b""", RegexOption.IGNORE_CASE) to "XLU",
        Regex("""\b(housing|mortgages?|real estate|immobilien\w*|hypothek\w*)\b""", RegexOption.IGNORE_CASE) to "XLRE",
    )

    // Sector ETFs matching the text: those with the most hits first, on a tie in the order of the rules.
    fun matchingEtfs(text: String, max: Int = MAX_ETFS): List<String> =
        REGELN.mapIndexedNotNull { i, (rx, etf) ->
            val n = rx.findAll(text).count()
            if (n > 0) Triple(etf, n, i) else null
        }.sortedWith(compareByDescending<Triple<String, Int, Int>> { it.second }.thenBy { it.third }).take(max).map { it.first }

    // Interval of the candles in milliseconds: the smallest positive distance between two candles; 0 without two candles.
    fun gapOf(kerzen: List<Candle>): Long {
        var m = Long.MAX_VALUE
        for (i in 1 until kerzen.size) {
            val d = kerzen[i].t - kerzen[i - 1].t
            if (d > 0 && d < m) m = d
        }
        return if (m == Long.MAX_VALUE) 0L else m
    }

    // Start of the candle that contains zeit (candles sorted ascending); null if no candle contains the time.
    fun priceAtTime(kerzen: List<Candle>, zeit: Long, abstand: Long = gapOf(kerzen)): Double? {
        if (kerzen.isEmpty() || abstand <= 0) return null
        var lo = 0
        var hi = kerzen.size - 1
        var treffer = -1
        while (lo <= hi) {
            val mitte = (lo + hi) ushr 1
            if (kerzen[mitte].t <= zeit) { treffer = mitte; lo = mitte + 1 } else hi = mitte - 1
        }
        if (treffer < 0) return null
        val k = kerzen[treffer]
        return if (zeit < k.t + abstand && k.open > 0) k.open else null
    }

    // Change (0.01 = 1 %) from the post to stunden hours after it; null if one of the points in time lies outside the candles.
    fun changeOf(kerzen: List<Candle>, zeit: Long, stunden: Int): Double? {
        val iv = gapOf(kerzen)
        if (iv <= 0 || iv >= STUNDE) return null
        val a = priceAtTime(kerzen, zeit, iv) ?: return null
        val b = priceAtTime(kerzen, zeit + stunden * STUNDE, iv) ?: return null
        return b / a - 1
    }

    // One row per symbol: change per interval from STUNDEN, null without a value.
    data class Zeile(val symbol: String, val werte: List<Double?>)

    // Rows for SPY and the ETFs of the text; null if there is no value anywhere.
    fun linesFor(text: String, zeit: Long, kerzen: (String) -> List<Candle>?): List<Zeile>? {
        val z = (listOf(MARKT) + matchingEtfs(text)).map { s ->
            val k = kerzen(s)
            Zeile(s, STUNDEN.map { h -> k?.let { changeOf(it, zeit, h) } })
        }
        return if (z.any { r -> r.werte.any { it != null } }) z else null
    }
}
