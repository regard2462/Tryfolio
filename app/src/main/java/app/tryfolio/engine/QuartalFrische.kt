package app.tryfolio.engine

import app.tryfolio.market.MarketApi

// How old a quarter at the data provider is. Quarterly data more than MAX_TAGE days back (ASR Nederland: "4. Quartal 2017")
// does not count as "in the quarter": neither in the block "Was zuletzt passiert ist" nor in scale, metrics and comparison. Centrally in the profile
// (MarketApi) the changes against the prior-year quarter are then set to 0 (= unknown).
object QuartalFrische {
    // Quarter plus reporting deadline plus buffer
    const val MAX_TAGE = 200L

    private const val TAG_MS = 86_400_000L
    private val NR = Regex("^(\\d)Q(\\d{4})$")

    // Last day of the quarter as day since 1970. endeMs: end according to the provider (0 = unknown), otherwise the label
    // ("3Q2025" as calendar quarter, "2025-09-30" or "2025-09" as date); null if it is unreadable
    internal fun endeTag(label: String, endeMs: Long = 0L): Long? {
        if (endeMs > 0L) return endeMs.floorDiv(TAG_MS)
        val s = label.trim()
        fun vorErstem(jahr: Int, monat: Int): Long? {
            val ny = if (monat == 12) jahr + 1 else jahr
            val nm = if (monat == 12) 1 else monat + 1
            return ExportAktuell.tagAusIso(ny.toString() + "-" + nm.toString().padStart(2, '0') + "-01")?.minus(1L)
        }
        NR.find(s)?.let { m ->
            val q = m.groupValues[1].toInt()
            if (q in 1..4) return vorErstem(m.groupValues[2].toInt(), q * 3)
            return null
        }
        if (s.length >= 10) ExportAktuell.tagAusIso(s)?.let { return it }
        if (s.length == 7 && s[4] == '-') {
            val y = s.substring(0, 4).toIntOrNull() ?: return null
            val mo = s.substring(5, 7).toIntOrNull()?.takeIf { it in 1..12 } ?: return null
            return vorErstem(y, mo)
        }
        return null
    }

    // Age in days; null if the quarter does not name its end
    fun alterTage(label: String, endeMs: Long, jetztMs: Long): Long? =
        endeTag(label, endeMs)?.let { jetztMs.floorDiv(TAG_MS) - it }

    fun veraltet(q: MarketApi.FinPeriod?, jetztMs: Long): Boolean =
        q != null && (alterTage(q.label, q.endDate, jetztMs) ?: return false) > MAX_TAGE

    // The end of the latest quarter according to the provider (ms, 0 = unknown) is more than MAX_TAGE back
    fun veraltetMs(endeMs: Long, jetztMs: Long): Boolean = endeMs > 0L && jetztMs.floorDiv(TAG_MS) - endeMs.floorDiv(TAG_MS) > MAX_TAGE

    // The latest quarter of the series is too old; an empty or unreadable series does not count as outdated (no evidence)
    fun veraltetReihe(quartale: List<MarketApi.FinPeriod>, jetztMs: Long): Boolean =
        veraltet(ExportAktuell.juengstesQuartal(quartale), jetztMs)
}
