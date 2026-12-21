package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// General hit record of the indicators (since 5.92): the same calculation as IndikatorTreffer, but added up over many stocks
// and indices with their entire price history. Shipped as assets/indikatoren/allgemein.json
// (only sums, no prices), built with :desktop:indikatorAllgemein.
object IndikatorAllgemein {
    @Serializable
    data class Eintrag(val signale: Int, val richtig: Int, val treffer: Double, val vergleich: Double)

    @Serializable
    data class Datei(val stand: String = "", val werte: Int = 0, val ab: Int = 0, val tage: Int = IndikatorTreffer.TAGE, val arten: Map<String, Eintrag> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true }

    fun lesen(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()

    fun schreiben(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    // Add up records per security into a general one: hits over all signals, comparison weighted by signals
    // (each security counts as much as the number of signals it contributes).
    fun zusammenfassen(je: List<IndikatorTreffer.Bilanz>): Eintrag? {
        val mit = je.filter { it.signale > 0 && it.vergleich != null }
        val signale = mit.sumOf { it.signale }
        if (signale == 0) return null
        val richtig = mit.sumOf { it.richtig }
        val vergleich = mit.sumOf { it.vergleich!! * it.signale } / signale
        return Eintrag(signale, richtig, richtig.toDouble() / signale, vergleich)
    }
}
