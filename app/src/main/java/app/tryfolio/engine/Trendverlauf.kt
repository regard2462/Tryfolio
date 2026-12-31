package app.tryfolio.engine

import kotlinx.serialization.Serializable

// History of Reddit mentions. ApeWisdom only gives the last 24 hours and the 24 hours before,
// so the app records them per day. The history starts with the first fetch.
object Trendverlauf {

    @Serializable
    data class Archiv(
        // Per source (ApeWisdom filter) and day (days since 1970) the mentions per ticker in 24 hours.
        val tage: Map<String, Map<Long, Map<String, Int>>> = emptyMap(),
        // Last seen names of the tickers.
        val namen: Map<String, String> = emptyMap(),
        // Per source the last fetch in milliseconds.
        val abgerufen: Map<String, Long> = emptyMap(),
    )

    // Mentions of the last 24 hours and, if known, of the 24 hours before.
    data class Messung(val kuerzel: String, val name: String, val heute: Int, val gestern: Int?)

    // A good year.
    const val AUFBEWAHREN_TAGE = 400

    private const val TAG = 86_400_000L

    // Currencies after the hyphen of crypto securities such as BTC-EUR.
    private val WAEHRUNGEN = setOf("EUR", "USD", "USDT", "USDC", "GBP", "CHF")

    fun dayOf(ms: Long): Long = ms / TAG

    // ApeWisdom marks crypto securities with .X, e.g. BTC.X.
    fun normal(kuerzel: String): String = kuerzel.trim().uppercase().removeSuffix(".X")

    // Today the largest number of the day per ticker counts, the previous day is only added where it is missing.
    // Days older than AUFBEWAHREN_TAGE are dropped, as are names without an entry.
    fun enterInto(a: Archiv, quelle: String, heute: Long, messungen: List<Messung>, jetzt: Long = heute * TAG): Archiv {
        if (messungen.isEmpty()) return a
        val alt = a.tage[quelle].orEmpty()
        val h = HashMap(alt[heute].orEmpty())
        val g = HashMap(alt[heute - 1].orEmpty())
        for (m in messungen) {
            val k = normal(m.kuerzel)
            if (k.isEmpty()) continue
            if (m.heute > (h[k] ?: -1)) h[k] = m.heute
            val v = m.gestern
            if (v != null && v > 0 && k !in g) g[k] = v
        }
        val neu = HashMap(alt)
        neu[heute] = h
        if (g.isNotEmpty()) neu[heute - 1] = g
        val grenze = heute - AUFBEWAHREN_TAGE
        val quellen = a.tage + (quelle to neu.filterKeys { it > grenze })
        val bekannt = quellen.values.flatMapTo(HashSet()) { t -> t.values.flatMap { it.keys } }
        // The .X paper (tokenised, crypto spelling) does not overwrite a name of the security of the same name
        val neueNamen = messungen.filter { it.name.isNotBlank() }.sortedBy { it.kuerzel.trim().uppercase().endsWith(".X") }
            .fold(HashMap<String, String>()) { m, x -> m.apply { val n = normal(x.kuerzel); if (!x.kuerzel.trim().uppercase().endsWith(".X") || (n !in this && n !in a.namen)) put(n, x.name) } }
        val namen = (a.namen + neueNamen).filterKeys { it in bekannt }
        return Archiv(quellen, namen, a.abgerufen + (quelle to jetzt))
    }

    // Sum per ticker over tage days up to and including today.
    fun callPutTotals(a: Archiv, quelle: String, tage: Int, heute: Long): Map<String, Int> {
        val aus = HashMap<String, Int>()
        val von = heute - tage + 1
        a.tage[quelle].orEmpty().forEach { (t, werte) -> if (t in von..heute) werte.forEach { (k, n) -> aus[k] = (aus[k] ?: 0) + n } }
        return aus
    }

    // Most mentions first.
    fun rankingOf(a: Archiv, quelle: String, tage: Int, heute: Long): List<Pair<String, Int>> =
        callPutTotals(a, quelle, tage, heute).entries.filter { it.value > 0 }.sortedByDescending { it.value }.map { it.key to it.value }

    // Oldest day first, 0 where nothing is known.
    fun seriesOf(a: Archiv, quelle: String, kuerzel: String, tage: Int, heute: Long): List<Int> {
        val t = a.tage[quelle].orEmpty()
        return (heute - tage + 1..heute).map { t[it]?.get(kuerzel) ?: 0 }
    }

    // Summed in groups of groesse days, the youngest block is on the right.
    fun bundle(reihe: List<Int>, groesse: Int): List<Int> {
        if (groesse <= 1) return reihe
        val rest = reihe.size % groesse
        return (if (rest > 0) listOf(reihe.take(rest).sum()) else emptyList()) + reihe.drop(rest).chunked(groesse).map { it.sum() }
    }

    // Day with the most mentions, null without a mention.
    fun topOf(a: Archiv, quelle: String, kuerzel: String, tage: Int, heute: Long): Pair<Long, Int>? {
        val von = heute - tage + 1
        return a.tage[quelle].orEmpty().entries.filter { it.key in von..heute }
            .mapNotNull { (t, w) -> w[kuerzel]?.takeIf { it > 0 }?.let { t to it } }
            .maxWithOrNull(compareBy<Pair<Long, Int>> { it.second }.thenBy { it.first })
    }

    // null as long as nothing is recorded.
    fun seit(a: Archiv, quelle: String): Long? = a.tage[quelle]?.keys?.minOrNull()

    // Ticker at ApeWisdom: US securities under their ticker, crypto securities without currency. Outside the USA (SAP.DE)
    // only if the name matches namen, there the same tickers often stand for other companies. Share classes such as
    // BRK-B are listed differently by ApeWisdom, they stay out.
    fun tickerForName(symbol: String, name: String, namen: Map<String, String>): String? {
        val s = symbol.trim().uppercase()
        if (s.isEmpty() || s.startsWith("^") || s.contains("=")) return null
        if (s.contains('-')) return s.substringBefore('-').takeIf { it.isNotEmpty() && s.substringAfter('-') in WAEHRUNGEN }
        if (!s.contains('.')) return s
        val basis = s.substringBefore('.')
        val ihrName = namen[basis] ?: return null
        val wort = { t: String -> t.lowercase().split(' ', ',', '.', '-').firstOrNull { it.length >= 3 }.orEmpty() }
        return basis.takeIf { wort(ihrName).isNotEmpty() && wort(ihrName) == wort(name) }
    }
}
