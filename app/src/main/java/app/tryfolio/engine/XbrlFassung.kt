package app.tryfolio.engine

// [0.86] Which version of a report value applies. The same period appears several times in the SEC's XBRL data because later
// reports repeat or correct it as a comparison value. Two rules, deliberately separate and here in one place:
//  - ZUERST: the value filed first. The backtest and the finder compute this way, so that on the reference date only what
//    was already known at the time counts (no look-ahead through later corrections).
//  - ZULETZT: the last reported, adjusted value. Time series and the valuation history compute this way, so that splits,
//    restatements and reclassified items stay comparable within one series.
// Pure computation without network.
object XbrlFassung {

    enum class Regel { ZUERST, ZULETZT }

    // One entry per key. On the same filing date ZUERST keeps the first, ZULETZT the later one in the list.
    fun <T, K> je(eintraege: Iterable<T>, regel: Regel, schluessel: (T) -> K, eingang: (T) -> Long): Map<K, T> {
        val aus = LinkedHashMap<K, T>()
        for (e in eintraege) {
            val k = schluessel(e)
            val alt = aus[k]
            val nimm = when {
                alt == null -> true
                regel == Regel.ZUERST -> eingang(e) < eingang(alt)
                else -> eingang(e) >= eingang(alt)
            }
            if (nimm) aus[k] = e
        }
        return aus
    }

    // Several maps (one per concept) into one: the first takes precedence, the following ones only fill gaps. This way a series runs through without
    // a gap and without double counting when the concept changes (revenue until 2017 SalesRevenueNet, after that
    // RevenueFromContractWithCustomerExcludingAssessedTax).
    fun <K, T> mergeByPriority(vararg karten: Map<K, T>): Map<K, T> {
        val aus = LinkedHashMap<K, T>()
        for (k in karten) for ((s, w) in k) if (s !in aus) aus[s] = w
        return aus
    }

    fun isAnnualForm(form: String): Boolean = form.startsWith("10-K") || form.startsWith("20-F") || form.startsWith("40-F")

    // Text key (Quelle086Texte) of the version a usage employs
    fun ruleTextKey(regel: Regel): String = if (regel == Regel.ZUERST) "fassung.zuerst" else "fassung.zuletzt"
}
