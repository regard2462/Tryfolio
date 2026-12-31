package app.tryfolio.market

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs

// The same stock on different exchanges, so that all listings show the company's logo.
// Listings count as the same stock if their names without legal form, share class and punctuation are equal
// (abbreviations such as „Res.“ count as equal, additional words do not) and their euro prices differ by at most
// ABWEICHUNG. The price separates companies with the same name such as Castellum Inc. and Castellum AB.
// MarketRepository itself checks the German secondary listings by price.
object Gleichwerte {

    // Maximum deviation of the euro prices of two listings of the same stock.
    const val ABWEICHUNG = 0.15

    // For penny stocks a small absolute deviation is enough (price steps on small venues).
    private const val CENT = 0.005

    // The app does not remember more listings per company.
    private const val HOECHSTENS = 16

    private val ZUSATZ = setOf(
        "inc", "incorporated", "corp", "corporation", "co", "company", "ltd", "limited", "plc", "ag", "se", "sa", "nv",
        "ab", "publ", "asa", "oyj", "as", "spa", "kgaa", "gmbh", "group", "holding", "holdings", "class", "cl", "the",
        "adr", "ads", "reg", "registered", "shares", "share", "ordinary", "common", "stock", "sponsored", "bearer",
        "a", "b", "c", "o", "n", "on", "eo", "dl", "sf", "dk", "nk", "ls", "nam", "inh", "vz", "akt", "aktie", "aktien",
        "rc", "new", "sp", "spons", "unsp", "unsponsored", "rep", "repr", "ser", "series", "ord", "shs",
    )

    // Words of the name without legal form, share class, par value, punctuation and upper and lower case; cleaned beforehand
    // with Firmenname.bereinigt.
    fun stemOf(name: String): List<String> =
        Firmenname.cleaned(name).lowercase().replace("&", " and ").replace(Regex("\\(.*?\\)"), " ").map { if (it.isWordCharacter()) it else ' ' }.joinToString("").trim()
            .split(' ').filter { it.length >= 2 && it !in ZUSATZ && it.any { c -> c.isLetter() } }

    // Same company by name: equally many words, the first equal, the others equal or abbreviated.
    fun namesMatch(a: String, b: String): Boolean {
        if (incConflict(a, b)) return false
        val x = stemOf(a)
        val y = stemOf(b)
        if (x.isEmpty() || x.size != y.size || x.sumOf { it.length } < 4) return false
        if (x[0] != y[0]) return false
        return x.indices.all { i ->
            val p = x[i]
            val q = y[i]
            p == q || (minOf(p.length, q.length) >= 3 && (p.startsWith(q) || q.startsWith(p)))
        }
    }

    // If exactly one of the names ends in Inc. (almost always a US company) and the two names without legal form have
    // a different number of words, the name comparison does not apply ("Orion Group Holdings, Inc." is not Orion Oyj).
    internal fun incConflict(a: String, b: String): Boolean {
        val ia = Firmenname.endsWithInc(a)
        if (ia == Firmenname.endsWithInc(b)) return false
        // [0.86] Also with equally many words: Inc. versus a legal form of other countries (AB, ASA, Oyj, AG ...) are different companies
        return Firmenname.wordTokens(a).size != Firmenname.wordTokens(b).size || AUSLAENDISCHE_FORM.containsMatchIn(if (ia) b else a)
    }

    private val AUSLAENDISCHE_FORM = Regex("(?i)[,\\s](ab|asa|a/s|oyj|plc|ag|n\\.?v\\.?|s\\.?p\\.?a\\.?|gmbh|kgaa)\\.?(?:\\s*\\(publ\\))?\\s*$")

    fun isSamePrice(a: Double, b: Double): Boolean =
        a > 0 && b > 0 && (abs(a / b - 1) <= ABWEICHUNG || abs(a - b) <= CENT)

    // Groups of identical stocks among treffer (ticker and name). euro: price of a ticker in euros, null if
    // unknown; listings without a price go into no group. At least two tickers per group.
    fun groupsOf(treffer: List<Pair<String, String>>, euro: (String) -> Double?): List<Set<String>> {
        val l = treffer.distinctBy { it.first }
            .mapNotNull { (k, n) -> euro(k)?.takeIf { it.isFinite() && it > 0 }?.let { Triple(k, n, it) } }
        val wurzel = IntArray(l.size) { it }
        fun findMatch(i: Int): Int { var r = i; while (wurzel[r] != r) r = wurzel[r]; return r }
        for (i in l.indices) for (j in i + 1 until l.size) {
            if (namesMatch(l[i].second, l[j].second) && isSamePrice(l[i].third, l[j].third)) wurzel[findMatch(j)] = findMatch(i)
        }
        return l.indices.groupBy { findMatch(it) }.values.filter { it.size >= 2 }.map { g -> g.map { l[it].first }.toSet() }
    }

    private val stand = MutableStateFlow<Map<String, Set<String>>>(emptyMap())

    // Ticker -> all known listings of the same stock (including itself).
    val familien: StateFlow<Map<String, Set<String>>> = stand.asStateFlow()

    // Storage for newly found groups (the UI stores them on the device).
    @Volatile var ablage: ((Set<String>) -> Unit)? = null

    // Remember the listings gruppe as the same stock; merken = store on the device.
    fun connectStream(gruppe: Set<String>, merken: Boolean = true) {
        if (gruppe.size < 2) return
        var neu: Set<String>? = null
        stand.update { m ->
            val alle = gruppe.flatMapTo(LinkedHashSet()) { m[it] ?: setOf(it) }
            if (alle.size > HOECHSTENS || gruppe.all { m[it] == alle }) return@update m
            neu = alle
            m + alle.associateWith { alle }
        }
        if (merken) neu?.let { n -> ablage?.invoke(n) }
    }

    // For tests.
    internal fun clearAll() { stand.value = emptyMap() }
}
