package app.tryfolio.data

import app.tryfolio.plattform.SichereDatei
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

// Management of several separate portfolios in the data folder (0.85):
// The main portfolio ("haupt") is always unchanged in account.json (full backward compatibility).
// Further portfolios are under depots/depot_<id>.json and use the same encryption when the app lock is on.
// The reviews of a secondary portfolio are in depots/rueckblicke_<id>.json (those of the main portfolio in rueckblicke.json).
object DepotVerwaltung085 {

    const val HAUPT_ID = "haupt"
    const val MAX_DEPOTS = 12

    @Serializable
    data class Eintrag(
        @SerialName("id") val id: String,
        @SerialName("name") val name: String,
        @SerialName("erstelltAm") val erstelltAm: Long = 0L,
    )

    @Serializable
    data class Verzeichnis(
        @SerialName("aktiv") val aktiv: String = HAUPT_ID,
        @SerialName("eintraege") val eintraege: List<Eintrag> = listOf(Eintrag(HAUPT_ID, "Hauptdepot")),
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    fun defaultDirectory(hauptName: String = "Hauptdepot"): Verzeichnis =
        Verzeichnis(HAUPT_ID, listOf(Eintrag(HAUPT_ID, hauptName)))

    fun portfolioFileFor(ordner: File, id: String): File =
        if (id == HAUPT_ID) File(ordner, "account.json")
        else File(File(ordner, "depots"), "depot_${safeId(id)}.json")

    fun reviewFile(ordner: File, id: String): File =
        if (id == HAUPT_ID) File(ordner, "rueckblicke.json")
        else File(File(ordner, "depots"), "rueckblicke_${safeId(id)}.json")

    fun directoryFile(ordner: File): File = File(ordner, "depots.json")

    // All identifiers for which there is a file: the entries of the directory and every depots/depot_<id>.json in the folder
    // (also without an entry), so that no portfolio file is overlooked during encryption.
    fun allPortfolioIds(ordner: File, v: Verzeichnis): Set<String> {
        val ids = LinkedHashSet<String>()
        ids += HAUPT_ID
        v.eintraege.forEach { ids += it.id }
        File(ordner, "depots").listFiles()?.forEach { f ->
            val n = f.name
            if (f.isFile && n.startsWith("depot_") && n.endsWith(".json")) ids += n.removePrefix("depot_").removeSuffix(".json")
        }
        return ids
    }

    fun loadFrom(ordner: File, hauptName: String = "Hauptdepot"): Verzeichnis {
        val d = directoryFile(ordner)
        val text = if (d.exists()) runCatching { SichereDatei(d).readFrom().toString(Charsets.UTF_8) }.getOrNull() else null
        val gelesen = text?.let { runCatching { json.decodeFromString(Verzeichnis.serializer(), it) }.getOrNull() }
            ?: return directoryFromFiles(ordner, hauptName).also {
                // Keep the damaged file as a copy: it contains the names of the portfolios
                if (text != null) runCatching { File(ordner, "depots.unlesbar-${System.currentTimeMillis()}.json").writeText(text, Charsets.UTF_8) }
            }
        val bereinigt = gelesen.eintraege
            .filter { it.id.isNotBlank() && it.name.isNotBlank() }
            .distinctBy { it.id }
            .let { l -> if (l.any { it.id == HAUPT_ID }) l else listOf(Eintrag(HAUPT_ID, hauptName)) + l }
        val aktiv = if (bereinigt.any { it.id == gelesen.aktiv }) gelesen.aktiv else HAUPT_ID
        return Verzeichnis(aktiv, bereinigt)
    }

    // Directory missing or damaged: every existing portfolio file gets an entry again, named after its identifier.
    // Otherwise secondary portfolios would silently disappear from the list, although their files are still there.
    private fun directoryFromFiles(ordner: File, hauptName: String): Verzeichnis {
        val standard = defaultDirectory(hauptName)
        val weitere = allPortfolioIds(ordner, standard).filter { it != HAUPT_ID && it == safeId(it) }.sorted().map { id ->
            Eintrag(id, id.replace('-', ' ').replace('_', ' ').trim().replaceFirstChar { it.titlecase(Locale.ROOT) }.ifBlank { "Depot" }, portfolioFileFor(ordner, id).lastModified())
        }
        return standard.copy(eintraege = standard.eintraege + weitere)
    }

    // true if the directory was written
    fun persist(ordner: File, v: Verzeichnis): Boolean =
        runCatching {
            ordner.mkdirs()
            SichereDatei(directoryFile(ordner)).writeOut(json.encodeToString(Verzeichnis.serializer(), v).toByteArray(Charsets.UTF_8))
        }.isSuccess

    fun newPortfolioId(bestehend: Set<String>, name: String, now: Long = System.currentTimeMillis()): String {
        val basis = name.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(16)
            .ifBlank { "depot" }
        var kandidat = basis
        var nr = 2
        while (kandidat == HAUPT_ID || kandidat in bestehend) {
            kandidat = if (nr <= 20) "$basis-$nr" else "$basis-${now % 100000}"
            nr++
        }
        return kandidat
    }

    fun createEntry(v: Verzeichnis, name: String, now: Long = System.currentTimeMillis()): Pair<Verzeichnis, Eintrag>? {
        val sauber = name.trim().take(36)
        if (sauber.isBlank() || v.eintraege.size >= MAX_DEPOTS) return null
        val id = newPortfolioId(v.eintraege.map { it.id }.toSet(), sauber, now)
        val neu = Eintrag(id, sauber, now)
        return v.copy(eintraege = v.eintraege + neu) to neu
    }

    // Entry with a fixed identifier (restore from a backup); an existing entry gets the name from the backup.
    // null if the directory is full.
    fun withRenamedEntry(v: Verzeichnis, id: String, name: String, now: Long = System.currentTimeMillis()): Verzeichnis? {
        val sauber = name.trim().take(36).ifBlank { "Depot" }
        if (v.eintraege.any { it.id == id }) return v.copy(eintraege = v.eintraege.map { if (it.id == id) it.copy(name = sauber) else it })
        if (v.eintraege.size >= MAX_DEPOTS) return null
        return v.copy(eintraege = v.eintraege + Eintrag(id, sauber, now))
    }

    fun renameEntry(v: Verzeichnis, id: String, neuerName: String): Verzeichnis? {
        val sauber = neuerName.trim().take(36)
        if (sauber.isBlank() || v.eintraege.none { it.id == id }) return null
        return v.copy(eintraege = v.eintraege.map { if (it.id == id) it.copy(name = sauber) else it })
    }

    fun deleteItem(v: Verzeichnis, id: String): Verzeichnis? {
        // The main portfolio and the last remaining portfolio cannot be deleted
        if (id == HAUPT_ID || v.eintraege.size <= 1 || v.eintraege.none { it.id == id }) return null
        val rest = v.eintraege.filterNot { it.id == id }
        val neuAktiv = if (v.aktiv == id) HAUPT_ID else v.aktiv
        return Verzeichnis(neuAktiv, rest)
    }

    // Identifier as it is in the file name (only lowercase letters, digits, _ and -); the main identifier is kept.
    fun safeId(id: String): String =
        id.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9_-]"), "").ifBlank { "x" }
}
