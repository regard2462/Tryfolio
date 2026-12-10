package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.Normalizer

// Profilbilder fuer Copytrading, alle mitgeliefert (die App ruft keine Bilder von GitHub ab). Kongressmitglieder: amtliche,
// gemeinfreie Portraets des U.S. Government Publishing Office unter assets/copytrading/kongress/<Bioguide-Kennung>.jpg,
// die tools/copytrading/kongress_bilder.py beim Bauen holt. Investoren und Regierung: freie Bilder von Wikimedia Commons
// mit Urheber und Lizenz, verkleinert unter assets/copytrading/bilder. Sonst bleiben die Initialen.
@Serializable
data class Personenbilder(
    val stand: String = "",
    val kongressFoto: String = "",
    // „CA11|pelosi“ und „CA|pelosi“ -> Bioguide-Kennung.
    val haus: Map<String, String> = emptyMap(),
    // „sanders|bernard“ und „sanders“ (wenn eindeutig) -> Bioguide-Kennung.
    val senat: Map<String, String> = emptyMap(),
    val personen: Map<String, Foto> = emptyMap(),
) {
    @Serializable
    data class Foto(
        val url: String = "",
        val autor: String = "",
        val lizenz: String = "",
        val quelle: String = "",
        val seite: String = "",
        val datei: String = "",
        // Mitgelieferte Fassung unter assets, leer bei Kongressfotos.
        val lokal: String = "",
        // Logo der Firma statt eines Fotos; quelle ist die Domain.
        val logo: Boolean = false,
        // Zweite Adresse, wenn die erste nicht laedt.
        val ersatz: String = "",
    ) {
        // Adresse fuer die Anzeige: asset: und Pfad fuer mitgelieferte Bilder, sonst die Internetadresse.
        val adresse: String get() = if (lokal.isNotBlank()) "asset:$lokal" else url

        // Amtliches Kongressportraet (gemeinfrei, ohne Urheberangabe je Bild).
        val kongress: Boolean get() = autor.isEmpty() && lizenz.isEmpty()
    }

    // Mitgeliefertes Portraet; ein Mitglied ohne Datei (neu seit dem Bauen) zeigt die Initialen.
    private fun kongress(id: String) = kongressFoto.takeIf { it.contains("{id}") }?.let {
        Foto(lokal = it.replace("{id}", id))
    }

    // Abgeordnete nach Nachname und Wahlkreis („CA11“; ohne Nummer nur der Bundesstaat).
    fun haus(nachname: String, wahlkreis: String, vorname: String = ""): Foto? = hausId(nachname, wahlkreis, vorname)?.let { kongress(it) }

    // Bioguide-Kennung eines Abgeordneten (auch fuer Personeninfo, seit 5.92).
    fun hausId(nachname: String, wahlkreis: String, vorname: String = ""): String? {
        val st = wahlkreis.take(2).uppercase()
        val n = norm(ohneZusatz(nachname))
        if (st.length < 2 || n.isEmpty()) return null
        val d = wahlkreis.drop(2).toIntOrNull()
        // Doppelnamen: „Delaney, April McClain“ steht in der Liste als „McClain Delaney“
        val namen = listOf(n, norm(vorname.trim().substringAfterLast(' ') + nachname), norm(ohneZusatz(nachname).substringAfterLast(' '))).filter { it.isNotEmpty() }.distinct()
        return namen.firstNotNullOfOrNull { k -> d?.let { haus["$st${it.toString().padStart(2, '0')}|$k"] } ?: haus["$st|$k"] }
    }

    // Senatoren nach Nachname und Vorname (Rufname oder erster Vorname), sonst nach eindeutigem Nachnamen.
    fun senator(nachname: String, vorname: String): Foto? = senatorId(nachname, vorname)?.let { kongress(it) }

    fun senatorId(nachname: String, vorname: String): String? {
        val n = norm(ohneZusatz(nachname))
        if (n.isEmpty()) return null
        val v = norm(vorname.trim().substringBefore(' '))
        return senat["$n|$v"] ?: senat[n]
    }

    fun person(id: String): Foto? = personen[id]?.takeIf { it.url.isNotBlank() || it.lokal.isNotBlank() }

    // Amtliches Foto zu einer Bioguide-Kennung, auch fuer Ehemalige (5.96).
    fun fotoVon(id: String): Foto? = kongress(id)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun lesen(text: String): Personenbilder? = runCatching { json.decodeFromString<Personenbilder>(text) }.getOrNull()

        // Die Meldungen schreiben „McConnell, Jr.“ oder „Justice, II“, die Liste der Mitglieder nur den Namen.
        // [Rollen] Muster einmal bauen: die Zeilen der Listen rufen es mehrfach je Zeile, auch beim schnellen Rollen
        private val ZUSATZ = Regex(",?\\s+(Jr\\.?|Sr\\.?|II|III|IV|V)\\s*$", RegexOption.IGNORE_CASE)

        fun ohneZusatz(nachname: String): String =
            nachname.trim().replace(ZUSATZ, "").trim()

        // Nur Kleinbuchstaben a bis z, ohne Akzente (wie beim Erzeugen der Datei).
        fun norm(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFKD).lowercase().filter { it in 'a'..'z' }
    }
}
