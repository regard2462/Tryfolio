package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

// [0.77] Ranking of the analyst firms from the bundled file analysten/haeuser.json (generator:
// tools/daten/analystenhaeuser.py). Per firm: number of upgrades and downgrades, hit rate (after an upgrade the stock
// did better than its index, after a downgrade worse, 3, 6 and 12 months later, pooled over all
// elapsed horizons) and mean lead in the direction of the rating. Only firms with at least minUrteilen.
object Haeuserliste {

    class Haus(
        val name: String,
        val urteile: Int,
        val hoch: Int,
        val ab: Int,
        // Share 0 to 1
        val quote: Double,
        val q3: Double?,
        val q6: Double?,
        val q12: Double?,
        // mean excess return against the index in the direction of the rating, in percent
        val vorsprung: Double,
        val aktien: Int,
        // Month of the most recent evaluated rating (JJJJ-MM)
        val zuletzt: String,
    )

    class Liste(
        val stand: String,
        val von: String,
        val bis: String,
        val aktien: Int,
        val urteile: Int,
        val minUrteile: Int,
        val haeuser: List<Haus>,
    ) {
        private val karte: Map<String, Haus> = haeuser.associateBy { keyOf(it.name) }

        fun findHits(name: String): Haus? = karte[keyOf(name)]
    }

    // From this many ratings on, a firm's hit rate counts as reliable; below that it is listed separately at the end, without a place.
    const val MIN_BELASTBAR = 50

    // Firms with enough ratings first in the given order, then those with fewer.
    fun reliableFirst(haeuser: List<Haus>): List<Haus> = haeuser.filter { it.urteile >= MIN_BELASTBAR } + haeuser.filter { it.urteile < MIN_BELASTBAR }

    // Order of the ranking
    enum class Sortierung {
        TREFFER, GESICHERT, VORSPRUNG, URTEILE;

        companion object {
            // Remembered name; unknown or empty counts as hit rate
            fun von(name: String): Sortierung = entries.firstOrNull { it.name == name } ?: TREFFER
        }
    }

    // Lower bound of the hit rate according to Wilson (95 %, z = 1.96): the share that the firm very probably has at least
    // with this number of ratings. Few ratings lower it; 0 without ratings.
    fun confidenceAdjustedRate(quote: Double, urteile: Int): Double {
        if (urteile <= 0) return 0.0
        val z2 = 1.96 * 1.96
        val n = urteile.toDouble()
        val p = quote.coerceIn(0.0, 1.0)
        val mitte = p + z2 / (2 * n)
        val rand = 1.96 * kotlin.math.sqrt(p * (1 - p) / n + z2 / (4 * n * n))
        return ((mitte - rand) / (1 + z2 / n)).coerceIn(0.0, 1.0)
    }

    fun confidenceAdjustedRate(h: Haus): Double = confidenceAdjustedRate(h.quote, h.urteile)

    // Firms in the selected order (descending); on a tie hit rate, ratings, name
    fun sortiert(haeuser: List<Haus>, s: Sortierung): List<Haus> {
        val erste: Comparator<Haus> = when (s) {
            Sortierung.TREFFER -> compareByDescending<Haus> { it.quote }
            Sortierung.GESICHERT -> compareByDescending<Haus> { confidenceAdjustedRate(it) }
            Sortierung.VORSPRUNG -> compareByDescending<Haus> { it.vorsprung }
            Sortierung.URTEILE -> compareByDescending<Haus> { it.urteile }
        }
        return haeuser.sortedWith(erste.thenByDescending { it.quote }.thenByDescending { it.urteile }.thenBy { it.name })
    }

    // Make names comparable: lower case, only letters and digits.
    fun keyOf(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }

    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonObject.numberFrom(k: String): Double? = (this[k] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

    // List from the text of the file; null for a wrong form or without firms. The firms are ordered by hit rate
    // descending, on a tie by number of ratings.
    fun readFrom(text: String): Liste? = runCatching {
        val o = json.parseToJsonElement(text) as? JsonObject ?: return null
        val haeuser = (o["haeuser"] as? JsonArray).orEmpty().mapNotNull { e ->
            val h = e as? JsonObject ?: return@mapNotNull null
            val name = h.text("h")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val q = h.numberFrom("q")?.takeIf { it in 0.0..1.0 } ?: return@mapNotNull null
            val u = h.numberFrom("u")?.toInt()?.takeIf { it > 0 } ?: return@mapNotNull null
            Haus(
                name, u, h.numberFrom("hoch")?.toInt() ?: 0, h.numberFrom("ab")?.toInt() ?: 0, q,
                h.numberFrom("q3"), h.numberFrom("q6"), h.numberFrom("q12"), h.numberFrom("v") ?: 0.0, h.numberFrom("a")?.toInt() ?: 0, h.text("z").orEmpty(),
            )
        }.sortedWith(compareByDescending<Haus> { it.quote }.thenByDescending { it.urteile }.thenBy { it.name })
        if (haeuser.isEmpty()) return null
        Liste(
            o.text("stand").orEmpty(), o.text("von").orEmpty(), o.text("bis").orEmpty(),
            (o["aktien"] as? JsonPrimitive)?.intOrNull ?: 0, (o["urteile"] as? JsonPrimitive)?.intOrNull ?: 0,
            (o["minUrteile"] as? JsonPrimitive)?.intOrNull ?: 20, haeuser,
        )
    }.getOrNull()

    // JJJJ-MM-TT or JJJJ-MM as a point in time in milliseconds (UTC); null if unreadable.
    fun timeOf(datum: String): Long? = Alter.dayOf(datum)?.let { it * 86_400_000L }
}
