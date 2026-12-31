package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Lobbying outside the USA per stock (since 5.9): EU Transparency Register, lobby register of the Bundestag and
// Repertoire of the HATVP (France), shipped from tools/lobby/welt.py (assets/behoerden/lobby_welt.json).
object LobbyWelt {
    // Register (EU, DE, FR), name in the register, expenditure as a range in currency w, fiscal year (von/bis),
    // full-time positions, reported activities (FR only), topics and link to the entry.
    @Serializable
    data class Eintrag(
        val l: String,
        val n: String = "",
        val w: String = "EUR",
        val von: Long? = null,
        val bis: Long? = null,
        val j: String = "",
        val fte: Double? = null,
        val taetigkeiten: Int? = null,
        val themen: List<String> = emptyList(),
        val q: String = "",
    )

    @Serializable
    data class Datei(val format: Int, val stand: String = "", val firmen: Map<String, List<Eintrag>> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()?.takeIf { it.format == 1 }

    // Display order: EU, Germany, France.
    val REIHENFOLGE = listOf("EU", "DE", "FR")

    // Range of two formatted amounts with the same unit, short: "8,00 Mio. EUR" and "9,00 Mio. EUR" become
    // "8,00–9,00 Mio. EUR". With different units null.
    fun spreadOf(von: String, bis: String): String? {
        val a = von.indexOfFirst { it == ' ' || it == '\u00A0' }
        val b = bis.indexOfFirst { it == ' ' || it == '\u00A0' }
        if (a <= 0 || b <= 0 || von.substring(a) != bis.substring(b)) return null
        return von.substring(0, a) + "–" + bis
    }
}
