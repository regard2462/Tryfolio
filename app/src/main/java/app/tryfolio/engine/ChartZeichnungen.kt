package app.tryfolio.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// Drawings in the advanced chart, remembered per security. A point is time and price in euros,
// so that a drawing sits at the same place in every time range.
@Serializable
data class Zeichnung(
    @SerialName("art") val art: String,
    @SerialName("t1") val t1: Long,
    @SerialName("p1") val p1: Double,
    @SerialName("t2") val t2: Long = 0L,
    @SerialName("p2") val p2: Double = 0.0,
    // Text of the note or the emoji.
    @SerialName("text") val text: String = "",
    // Further points of a drawing with more than two anchors (wave count): the first point is in t1 and p1.
    @SerialName("punkte") val punkte: List<ZeichenPunkt> = emptyList(),
)

// A point of a drawing: time and price in euros.
@Serializable
data class ZeichenPunkt(@SerialName("t") val t: Long, @SerialName("p") val p: Double)

object ChartZeichnungen {
    const val LINIE = "linie"
    const val WAAGERECHT = "waagerecht"
    const val NOTIZ = "notiz"
    const val EMOJI = "emoji"
    const val FIBONACCI = "fibonacci"
    const val ELLIOTT = "elliott"

    const val MAX = 200

    private val ZWEI_ANKER = setOf(LINIE, FIBONACCI)

    private val json = Json { ignoreUnknownKeys = true }

    // Symbol to list, an unreadable state counts as empty.
    fun readFrom(text: String): Map<String, List<Zeichnung>> =
        if (text.isBlank()) emptyMap() else runCatching { json.decodeFromString<Map<String, List<Zeichnung>>>(text) }.getOrDefault(emptyMap())

    fun writeOut(alle: Map<String, List<Zeichnung>>): String = json.encodeToString(alle.filterValues { it.isNotEmpty() })

    // Invalid points are dropped; line and Fibonacci need two anchors (time of the second set).
    fun setTo(alle: Map<String, List<Zeichnung>>, symbol: String, liste: List<Zeichnung>): Map<String, List<Zeichnung>> {
        val gut = liste.filter {
            it.p1.isFinite() && it.p2.isFinite() && it.t1 > 0 && (it.art !in ZWEI_ANKER || it.t2 > 0) &&
                (it.art != ELLIOTT || ElliottWellen.validated(it))
        }.takeLast(MAX)
        return if (gut.isEmpty()) alle - symbol else alle + (symbol to gut)
    }
}
