package app.tryfolio.market

import app.tryfolio.engine.Marktkurven
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.YearMonth

// Swiss National Bank (SNB) Data Portal API: spot interest rates of Swiss Confederation bonds
// (cube "rendeiduebd", daily values, issuer D0 = CHF). The earlier cube "rendoblim" ends in July 2025.
// Free use with the source credit "Schweizerische Nationalbank", without an API key.
// Semicolon-separated CSV with header "Date";"D0";"D1";"Value" (old: "Date";"D0";"Value") and maturities 1J to 30J.
object SnbZinskurveApi {

    const val CUBE = "rendeiduebd"
    const val SEITE = "https://data.snb.ch/en/topics/ziredev/cube/rendeiduebd"

    // Only Confederation bonds and a good year of history (for the year-on-year comparison), instead of the whole series since 1988
    fun addressFrom(heute: LocalDate = LocalDate.now()): String =
        "https://data.snb.ch/api/cube/$CUBE/data/csv/en?fromDate=${heute.minusDays(400)}&dimSel=D0(CHF)"
    const val QUELLE_DE = "Schweizerische Nationalbank"
    const val QUELLE_EN = "Swiss National Bank"

    // Maturities in years that are taken as support points (in particular 1J, 2J, 3J, 4J, 5J, 7J, 10J, 20J, 30J)
    val LAUFZEITEN_JAHRE = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 15, 20, 30)

    private const val CACHE_MS = 6 * 3_600_000L
    private const val FEHLER_PAUSE_MS = 5 * 60_000L

    private val lock = Mutex()
    @Volatile private var cache: Pair<Long, Marktkurven.Vergleich>? = null
    @Volatile private var pauseBis = 0L

    private val LAUFZEIT_MUSTER = Regex("""^(\d{1,2})[JY]$""", RegexOption.IGNORE_CASE)
    private val MONAT_MUSTER = Regex("""^(\d{4})-(\d{2})$""")
    private val TAG_MUSTER = Regex("""^(\d{4})-(\d{2})-(\d{2})$""")

    // Parses the CSV of the SNB cubes "rendeiduebd" (column D0 = issuer, CHF only) or "rendoblim" (without D1)
    // into sorted yield curves (oldest first). Supports monthly data ("2025-07", stored on the
    // first of the month) as well as daily data ("2025-07-15") and negative yields (e.g. "-0.096").
    fun parseSnbCurves(csv: String): List<Marktkurven.Kurve> {
        val zeilen = csv.trimStart('\uFEFF').lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val kopfIdx = zeilen.indexOfFirst { z ->
            val f = columnsOf(z)
            f.size >= 3 && f[0].equals("Date", ignoreCase = true) && f.last().equals("Value", ignoreCase = true)
        }
        if (kopfIdx < 0) return emptyList()
        val mitAussteller = columnsOf(zeilen[kopfIdx]).size >= 4
        val jeTag = HashMap<Long, MutableList<Marktkurven.Punkt>>()
        for (z in zeilen.drop(kopfIdx + 1)) {
            val f = columnsOf(z)
            if (mitAussteller && (f.size < 4 || f[1] != "CHF")) continue
            if (f.size < 3) continue
            val (laufzeit, wertText) = if (mitAussteller) f[2] to f[3] else f[1] to f[2]
            val tag = dateToEpochDay(f[0]) ?: continue
            val jahre = LAUFZEIT_MUSTER.matchEntire(laufzeit)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (jahre !in LAUFZEITEN_JAHRE) continue
            val wert = wertText.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            jeTag.getOrPut(tag) { ArrayList() } += Marktkurven.Punkt(Marktkurven.yearsOf(jahre), wert)
        }
        return jeTag.map { (tag, p) ->
            Marktkurven.Kurve(tag, p.distinctBy { it.tage }.sortedBy { it.tage })
        }.filter { it.punkte.isNotEmpty() }.sortedBy { it.tag }
    }

    // Latest curve plus comparison one month ago and one year ago (for monthly data with 45 days tolerance).
    fun comparisonOf(kurven: List<Marktkurven.Kurve>): Marktkurven.Vergleich? {
        val sortiert = kurven.filter { it.punkte.size >= 2 }.sortedBy { it.tag }
        val heute = sortiert.lastOrNull() ?: return null
        val heuteDatum = LocalDate.ofEpochDay(heute.tag)
        fun nextAfter(ziel: LocalDate): Marktkurven.Kurve? {
            val zielTag = ziel.toEpochDay()
            // The day closest to the target (on a tie the earlier one), at most 45 days before or 5 after it
            return sortiert.filter { it.tag < heute.tag && it.tag <= zielTag + 5 && zielTag - it.tag <= 45 }
                .minByOrNull { kotlin.math.abs(it.tag - zielTag) * 2 + (if (it.tag > zielTag) 1 else 0) }
        }
        return Marktkurven.Vergleich(
            heute = heute,
            monat = nextAfter(heuteDatum.minusMonths(1)),
            jahr = nextAfter(heuteDatum.minusYears(1)),
        )
    }

    fun parseSnbComparison(csv: String): Marktkurven.Vergleich? = comparisonOf(parseSnbCurves(csv))

    // Fetch via MarketApi with cache and error tolerance.
    suspend fun loadFrom(
        api: MarketApi,
        neu: Boolean = false,
        uhr: () -> Long = System::currentTimeMillis,
    ): Marktkurven.Vergleich? = lock.withLock {
        val jetzt = uhr()
        cache?.takeIf { !neu && jetzt - it.first < CACHE_MS }?.let { return@withLock it.second }
        if (!neu && jetzt < pauseBis) return@withLock cache?.second
        val antwort = runCatching {
            api.buildRequest(addressFrom(), mapOf("Accept" to "text/csv"), max = 2_000_000)
        }.getOrNull()
        val geparst = if (antwort != null && antwort.ok) antwort.text?.let(::parseSnbComparison) else null
        if (geparst != null) {
            cache = jetzt to geparst
            geparst
        } else {
            pauseBis = jetzt + FEHLER_PAUSE_MS
            cache?.second
        }
    }

    private fun columnsOf(zeile: String): List<String> =
        zeile.split(';').map { it.trim().trim('"') }

    private fun dateToEpochDay(text: String): Long? {
        MONAT_MUSTER.matchEntire(text)?.let { m ->
            val j = m.groupValues[1].toIntOrNull() ?: return null
            val mo = m.groupValues[2].toIntOrNull() ?: return null
            return runCatching { YearMonth.of(j, mo).atDay(1).toEpochDay() }.getOrNull()
        }
        TAG_MUSTER.matchEntire(text)?.let { m ->
            val j = m.groupValues[1].toIntOrNull() ?: return null
            val mo = m.groupValues[2].toIntOrNull() ?: return null
            val t = m.groupValues[3].toIntOrNull() ?: return null
            return runCatching { LocalDate.of(j, mo, t).toEpochDay() }.getOrNull()
        }
        return null
    }
}
