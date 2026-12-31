package app.tryfolio.engine

import java.util.concurrent.ConcurrentHashMap

// Fixed search patterns compiled once. On Android ICU compiles every regex anew; patterns with Unicode classes like \p{L}
// cost a lot of CPU time and native memory if they are created in loops per line or name.
object Muster {
    private val cache = ConcurrentHashMap<String, Regex>()

    fun re(muster: String): Regex = cache[muster] ?: Regex(muster).also { cache[muster] = it }

    fun re(muster: String, option: RegexOption): Regex {
        val k = option.name + "\u0000" + muster
        return cache[k] ?: Regex(muster, option).also { cache[k] = it }
    }
}
