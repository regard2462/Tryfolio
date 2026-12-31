package app.tryfolio.engine

import kotlinx.serialization.Serializable

// Stored states of the Reddit count. A state from about 24 hours ago counts exactly the 24 hours that form the
// comparison, even if for a busy subreddit the API does not reach back two days.
object RedditVorstand {

    // zeit: time of the count in milliseconds; zahlen: mentions in the 24 hours before, per ticker.
    @Serializable
    data class Stand(val zeit: Long, val zahlen: Map<String, Int>)

    @Serializable
    data class Vorstand(val staende: List<Stand> = emptyList())

    private const val STUNDE = 3_600_000L

    // A new state at most every two hours, kept for three days.
    private const val ABSTAND = 2 * STUNDE
    private const val BEHALTEN = 72 * STUNDE

    // A state serves as comparison if it is between 21 and 28 hours old; the one closest to 24 hours wins.
    private const val FRUEHESTENS = 21 * STUNDE
    private const val SPAETESTENS = 28 * STUNDE
    private const val ZIEL = 24 * STUNDE

    fun rememberIt(v: Vorstand, jetzt: Long, zahlen: Map<String, Int>): Vorstand {
        val behalten = v.staende.filter { jetzt - it.zeit in 0 until BEHALTEN }
        if (behalten.any { jetzt - it.zeit < ABSTAND }) return Vorstand(behalten)
        return Vorstand(behalten + Stand(jetzt, zahlen))
    }

    // Figures of the state from about 24 hours ago; null if none is that old.
    fun beforeState(v: Vorstand, jetzt: Long): Map<String, Int>? =
        v.staende.filter { jetzt - it.zeit in FRUEHESTENS..SPAETESTENS }.minByOrNull { kotlin.math.abs(jetzt - it.zeit - ZIEL) }?.zahlen
}
