package app.tryfolio.engine

import java.util.concurrent.ConcurrentHashMap

// [0.90] Remembers for which securities a Yahoo field arrived empty even after all fallback chains (Historie078.revenueChain, ebitdaChain). The data status
// (profile, extended) shows a line about it, so that a silent change at Yahoo gets noticed (on 15.12.2026 TotalRevenue and EBITDA were empty and
// were only noticed through a spot check). Only in memory.
object YahooLuecken {
    private val je = ConcurrentHashMap<String, MutableSet<String>>()

    // Sets the state of a security: felder are the fields that are empty now (empty: the security no longer has a gap)
    fun reportIt(symbol: String, felder: Collection<String>) {
        je.keys.forEach { f -> je[f]?.remove(symbol) }
        felder.forEach { f -> je.getOrPut(f) { ConcurrentHashMap.newKeySet() }.add(symbol) }
    }

    // Field and number of securities with a gap, by number descending
    fun stateOf(): List<Pair<String, Int>> = je.entries.map { it.key to it.value.size }.filter { it.second > 0 }.sortedByDescending { it.second }

    fun clearAll() { je.clear() }
}
