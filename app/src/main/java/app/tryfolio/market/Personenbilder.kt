package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.Normalizer

// Profile pictures for copytrading, all shipped with the app (the app fetches no images from GitHub). Members of Congress: official,
// public-domain portraits of the U.S. Government Publishing Office under assets/copytrading/kongress/<Bioguide-Kennung>.jpg,
// which tools/copytrading/kongress_bilder.py fetches at build time. Investors and government: free images from Wikimedia Commons
// with author and license, downscaled under assets/copytrading/bilder. Otherwise the initials remain.
@Serializable
data class Personenbilder(
    val stand: String = "",
    val kongressFoto: String = "",
    // „CA11|pelosi“ and „CA|pelosi“ -> Bioguide ID.
    val haus: Map<String, String> = emptyMap(),
    // „sanders|bernard“ and „sanders“ (if unambiguous) -> Bioguide ID.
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
        // Shipped version under assets, empty for Congress photos.
        val lokal: String = "",
        // Company logo instead of a photo; quelle is the domain.
        val logo: Boolean = false,
        // Second address if the first does not load.
        val ersatz: String = "",
    ) {
        // Address for display: asset: and path for shipped images, otherwise the internet address.
        val adresse: String get() = if (lokal.isNotBlank()) "asset:$lokal" else url

        // Official Congress portrait (public domain, without author credit per image).
        val kongress: Boolean get() = autor.isEmpty() && lizenz.isEmpty()
    }

    // Shipped portrait; a member without a file (new since the build) shows the initials.
    private fun congressOf(id: String) = kongressFoto.takeIf { it.contains("{id}") }?.let {
        Foto(lokal = it.replace("{id}", id))
    }

    // Representatives by surname and district („CA11“; without a number only the state).
    fun houseOf(nachname: String, wahlkreis: String, vorname: String = ""): Foto? = houseMemberId(nachname, wahlkreis, vorname)?.let { congressOf(it) }

    // Bioguide ID of a representative (also for Personeninfo, since 5.92).
    fun houseMemberId(nachname: String, wahlkreis: String, vorname: String = ""): String? {
        val st = wahlkreis.take(2).uppercase()
        val n = norm(withoutNameSuffix(nachname))
        if (st.length < 2 || n.isEmpty()) return null
        val d = wahlkreis.drop(2).toIntOrNull()
        // Double names: „Delaney, April McClain“ is in the list as „McClain Delaney“
        val namen = listOf(n, norm(vorname.trim().substringAfterLast(' ') + nachname), norm(withoutNameSuffix(nachname).substringAfterLast(' '))).filter { it.isNotEmpty() }.distinct()
        return namen.firstNotNullOfOrNull { k -> d?.let { haus["$st${it.toString().padStart(2, '0')}|$k"] } ?: haus["$st|$k"] }
    }

    // Senators by surname and first name (nickname or first name), otherwise by unique surname.
    fun senator(nachname: String, vorname: String): Foto? = senatorIdFor(nachname, vorname)?.let { congressOf(it) }

    fun senatorIdFor(nachname: String, vorname: String): String? {
        val n = norm(withoutNameSuffix(nachname))
        if (n.isEmpty()) return null
        val v = norm(vorname.trim().substringBefore(' '))
        return senat["$n|$v"] ?: senat[n]
    }

    fun personOf(id: String): Foto? = personen[id]?.takeIf { it.url.isNotBlank() || it.lokal.isNotBlank() }

    // Official photo for a Bioguide ID, also for former members (5.96).
    fun photoById(id: String): Foto? = congressOf(id)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun readFrom(text: String): Personenbilder? = runCatching { json.decodeFromString<Personenbilder>(text) }.getOrNull()

        // The filings write „McConnell, Jr.“ or „Justice, II“, the members list only the name.
        // [Rollen] Build the pattern once: the rows of the lists call it several times per row, also during fast scrolling
        private val ZUSATZ = Regex(",?\\s+(Jr\\.?|Sr\\.?|II|III|IV|V)\\s*$", RegexOption.IGNORE_CASE)

        fun withoutNameSuffix(nachname: String): String =
            nachname.trim().replace(ZUSATZ, "").trim()

        // Only lowercase letters a to z, without accents (as when generating the file).
        fun norm(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFKD).lowercase().filter { it in 'a'..'z' }
    }
}
