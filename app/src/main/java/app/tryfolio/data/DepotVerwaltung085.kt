package app.tryfolio.data

import app.tryfolio.plattform.SichereDatei
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

// Verwaltung mehrerer getrennter Depots im Datenordner (0.85):
// Das Hauptdepot ("haupt") liegt immer unveraendert in account.json (volle Rueckwaertskompatibilitaet).
// Weitere Depots liegen unter depots/depot_<id>.json und nutzen bei aktivierter App-Sperre dieselbe Verschluesselung.
// Die Rueckblicke eines Zweitdepots liegen in depots/rueckblicke_<id>.json (die des Hauptdepots in rueckblicke.json).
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

    fun standardVerzeichnis(hauptName: String = "Hauptdepot"): Verzeichnis =
        Verzeichnis(HAUPT_ID, listOf(Eintrag(HAUPT_ID, hauptName)))

    fun dateiFuer(ordner: File, id: String): File =
        if (id == HAUPT_ID) File(ordner, "account.json")
        else File(File(ordner, "depots"), "depot_${sichereId(id)}.json")

    fun rueckblickDatei(ordner: File, id: String): File =
        if (id == HAUPT_ID) File(ordner, "rueckblicke.json")
        else File(File(ordner, "depots"), "rueckblicke_${sichereId(id)}.json")

    fun verzeichnisDatei(ordner: File): File = File(ordner, "depots.json")

    // Alle Kennungen, zu denen es eine Datei gibt: die Eintraege des Verzeichnisses und jede depots/depot_<id>.json im Ordner
    // (auch ohne Eintrag), damit keine Depotdatei bei der Verschluesselung uebersehen wird.
    fun alleIds(ordner: File, v: Verzeichnis): Set<String> {
        val ids = LinkedHashSet<String>()
        ids += HAUPT_ID
        v.eintraege.forEach { ids += it.id }
        File(ordner, "depots").listFiles()?.forEach { f ->
            val n = f.name
            if (f.isFile && n.startsWith("depot_") && n.endsWith(".json")) ids += n.removePrefix("depot_").removeSuffix(".json")
        }
        return ids
    }

    fun laden(ordner: File, hauptName: String = "Hauptdepot"): Verzeichnis {
        val d = verzeichnisDatei(ordner)
        val text = if (d.exists()) runCatching { SichereDatei(d).lesen().toString(Charsets.UTF_8) }.getOrNull() else null
        val gelesen = text?.let { runCatching { json.decodeFromString(Verzeichnis.serializer(), it) }.getOrNull() }
            ?: return ausDateien(ordner, hauptName).also {
                // Die beschaedigte Datei als Kopie behalten: darin stehen die Namen der Depots
                if (text != null) runCatching { File(ordner, "depots.unlesbar-${System.currentTimeMillis()}.json").writeText(text, Charsets.UTF_8) }
            }
        val bereinigt = gelesen.eintraege
            .filter { it.id.isNotBlank() && it.name.isNotBlank() }
            .distinctBy { it.id }
            .let { l -> if (l.any { it.id == HAUPT_ID }) l else listOf(Eintrag(HAUPT_ID, hauptName)) + l }
        val aktiv = if (bereinigt.any { it.id == gelesen.aktiv }) gelesen.aktiv else HAUPT_ID
        return Verzeichnis(aktiv, bereinigt)
    }

    // Verzeichnis fehlt oder ist beschaedigt: Jede vorhandene Depotdatei bekommt wieder einen Eintrag, benannt nach ihrer Kennung.
    // Sonst verschwaenden Zweitdepots still aus der Liste, obwohl ihre Dateien noch da sind.
    private fun ausDateien(ordner: File, hauptName: String): Verzeichnis {
        val standard = standardVerzeichnis(hauptName)
        val weitere = alleIds(ordner, standard).filter { it != HAUPT_ID && it == sichereId(it) }.sorted().map { id ->
            Eintrag(id, id.replace('-', ' ').replace('_', ' ').trim().replaceFirstChar { it.titlecase(Locale.ROOT) }.ifBlank { "Depot" }, dateiFuer(ordner, id).lastModified())
        }
        return standard.copy(eintraege = standard.eintraege + weitere)
    }

    // true, wenn das Verzeichnis geschrieben wurde
    fun speichern(ordner: File, v: Verzeichnis): Boolean =
        runCatching {
            ordner.mkdirs()
            SichereDatei(verzeichnisDatei(ordner)).schreiben(json.encodeToString(Verzeichnis.serializer(), v).toByteArray(Charsets.UTF_8))
        }.isSuccess

    fun neueId(bestehend: Set<String>, name: String, now: Long = System.currentTimeMillis()): String {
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

    fun anlegen(v: Verzeichnis, name: String, now: Long = System.currentTimeMillis()): Pair<Verzeichnis, Eintrag>? {
        val sauber = name.trim().take(36)
        if (sauber.isBlank() || v.eintraege.size >= MAX_DEPOTS) return null
        val id = neueId(v.eintraege.map { it.id }.toSet(), sauber, now)
        val neu = Eintrag(id, sauber, now)
        return v.copy(eintraege = v.eintraege + neu) to neu
    }

    // Eintrag mit fester Kennung (Wiederherstellung aus einer Sicherung); ein vorhandener Eintrag bekommt den Namen aus der Sicherung.
    // null, wenn das Verzeichnis voll ist.
    fun mitEintrag(v: Verzeichnis, id: String, name: String, now: Long = System.currentTimeMillis()): Verzeichnis? {
        val sauber = name.trim().take(36).ifBlank { "Depot" }
        if (v.eintraege.any { it.id == id }) return v.copy(eintraege = v.eintraege.map { if (it.id == id) it.copy(name = sauber) else it })
        if (v.eintraege.size >= MAX_DEPOTS) return null
        return v.copy(eintraege = v.eintraege + Eintrag(id, sauber, now))
    }

    fun umbenennen(v: Verzeichnis, id: String, neuerName: String): Verzeichnis? {
        val sauber = neuerName.trim().take(36)
        if (sauber.isBlank() || v.eintraege.none { it.id == id }) return null
        return v.copy(eintraege = v.eintraege.map { if (it.id == id) it.copy(name = sauber) else it })
    }

    fun loeschen(v: Verzeichnis, id: String): Verzeichnis? {
        // Das Hauptdepot und das letzte verbleibende Depot koennen nicht geloescht werden
        if (id == HAUPT_ID || v.eintraege.size <= 1 || v.eintraege.none { it.id == id }) return null
        val rest = v.eintraege.filterNot { it.id == id }
        val neuAktiv = if (v.aktiv == id) HAUPT_ID else v.aktiv
        return Verzeichnis(neuAktiv, rest)
    }

    // Kennung, wie sie im Dateinamen steht (nur Kleinbuchstaben, Ziffern, _ und -); die Hauptkennung bleibt erhalten.
    fun sichereId(id: String): String =
        id.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9_-]"), "").ifBlank { "x" }
}
