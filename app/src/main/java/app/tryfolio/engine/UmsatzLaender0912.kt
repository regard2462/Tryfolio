package app.tryfolio.engine

import app.tryfolio.market.SecBericht

// [0.88, no. 18] Revenue per country from the annual report (SecBericht.Auswertung.regionen), so that politics and macro hit a company by its
// revenue and not only by its headquarters country. Only figures that clearly name a single country are counted: a
// country code of the XBRL figure, the headquarters country ("Domestic") or a name that denotes exactly one country. Aggregate regions (Europe,
// Asia-Pacific, Americas, rest of the world) are never distributed to countries. Pure calculation without network.
object UmsatzLaender0912 {

    // Names that stand for a country in reports but are not listed that way in the app's country directory
    private val ALIAS = mapOf(
        "united states" to "US", "united states of america" to "US", "u.s." to "US", "usa" to "US", "u.s.a." to "US", "us" to "US",
        "greater china" to "CN", "mainland china" to "CN", "people's republic of china" to "CN", "prc" to "CN", "china" to "CN",
        "uk" to "GB", "u.k." to "GB", "united kingdom" to "GB", "great britain" to "GB", "britain" to "GB",
        "south korea" to "KR", "korea" to "KR", "republic of korea" to "KR", "russia" to "RU", "russian federation" to "RU",
        "taiwan" to "TW", "hong kong" to "HK", "vietnam" to "VN", "turkey" to "TR", "turkiye" to "TR", "czech republic" to "CZ", "czechia" to "CZ",
    )

    // Name (lower case, German and English) to alpha-2, from the app's country directory plus ALIAS
    fun namesToA2(laender: Map<String, Pair<String, String>>): Map<String, String> {
        val m = HashMap<String, String>()
        for ((a2, n) in laender) { m[n.first.lowercase()] = a2; m[n.second.lowercase()] = a2 }
        m.putAll(ALIAS)
        return m
    }

    // Share of revenue per country (alpha-2, 0 to 1). Same countries in several rows add up. status: 0 = present.
    // sitz: headquarters country of the company for the figure "Domestic" (null: the figure does not count).
    fun sharesOf(regionen: List<SecBericht.Posten>, status: Int, sitz: String?, namen: Map<String, String>): Map<String, Double> {
        if (status != 0) return emptyMap()
        val aus = LinkedHashMap<String, Double>()
        for (p in regionen) {
            if (p.w <= 0.0 || !p.w.isFinite()) continue
            val a2 = when (p.k) {
                3 -> p.l.takeIf { it.length == 2 }
                4 -> sitz
                5 -> null
                else -> namen[p.n.trim().lowercase()]
            } ?: continue
            aus[a2] = (aus[a2] ?: 0.0) + p.w
        }
        return aus
    }

    // Share of revenue in the named countries
    fun shareInCountries(anteile: Map<String, Double>, laender: Set<String>): Double = laender.sumOf { anteile[it] ?: 0.0 }.coerceIn(0.0, 1.0)
}
