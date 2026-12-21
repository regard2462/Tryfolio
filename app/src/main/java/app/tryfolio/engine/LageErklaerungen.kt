package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// [0.78] Maintained explanations of the situation (assets/welt/erklaerungen.json): per conflict, area of tension and chokepoint one sentence
// on what it is about, German and English. Conflicts also carry a short title (parties in the app language). Keys:
// conflicts "SideA|SideB" as in the conflict data, areas the ID from Spannungen, chokepoints the ID from
// Engpaesse. If an entry is missing, the row stays without an explanation.
object LageErklaerungen {
    const val DATEI = "welt/erklaerungen.json"

    // de, en: the sentence; tde, ten: short title (conflicts only)
    @Serializable
    class Text(val de: String = "", val en: String = "", val tde: String = "", val ten: String = "") {
        fun sentenceOrRate(deutsch: Boolean): String? = (if (deutsch) de else en).ifBlank { null }
        fun titleOf(deutsch: Boolean): String? = (if (deutsch) tde else ten).ifBlank { null }
    }

    @Serializable
    class Datei(
        val stand: String = "", val konflikte: Map<String, Text> = emptyMap(), val gebiete: Map<String, Text> = emptyMap(),
        val engpaesse: Map<String, Text> = emptyMap(),
    )

    private val json = Json { ignoreUnknownKeys = true }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()

    @Volatile private var geladen: Datei? = null

    // File already read (immediately, without reading); null before the first laden()
    fun knownFor(): Datei? = geladen

    // Reads the file once per process; a missing or broken file yields an empty one
    fun loadFrom(): Datei = geladen ?: (WeltDaten.text(DATEI)?.let { readFrom(it) } ?: Datei()).also { geladen = it }
}
