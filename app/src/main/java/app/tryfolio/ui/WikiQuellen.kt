package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.NetzTexte

// Details Wikimedia requires for text from Wikipedia (CC BY-SA 4.0) and images from Commons: title of the article with
// link, license with link to the license text, note on the shortening, for images author and license with link to the file page.
internal object WikiQuellen {
    const val LIZENZ_DE = "https://creativecommons.org/licenses/by-sa/4.0/deed.de"
    const val LIZENZ_EN = "https://creativecommons.org/licenses/by-sa/4.0/deed.en"

    private fun inGerman() = I18n.lang == Lang.DE

    // Title of an article from its address (.../wiki/Nvidia_Corporation -> "Nvidia Corporation"); null without a title
    fun titleFromUrl(url: String?): String? {
        val roh = url?.substringAfter("/wiki/", "")?.substringBefore('#')?.substringBefore('?').orEmpty()
        return urlDecoded(roh).replace('_', ' ').trim().takeIf { it.isNotEmpty() }
    }

    // Resolve percent encoding (UTF-8); invalid sequences remain as they are
    internal fun urlDecoded(s: String): String {
        if ('%' !in s) return s
        val bytes = ArrayList<Byte>(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val hex = if (c == '%' && i + 2 < s.length) s.substring(i + 1, i + 3) else null
            val b = if (hex != null && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) hex.toInt(16) else null
            if (b != null) { bytes += b.toByte(); i += 3 }
            else { bytes += c.toString().encodeToByteArray().toList(); i++ }
        }
        return bytes.toByteArray().decodeToString()
    }

    // Name of the entry in the appendix: with title, license and (for excerpts) the note on the shortening
    fun name(titel: String?, gekuerzt: Boolean, deutsch: Boolean = inGerman()): String {
        val t = titel?.takeIf { it.isNotBlank() }
        val schluessel = "quelle.wikipedia" + (if (t != null) ".titel" else "") + (if (gekuerzt) "" else ".ganz")
        return NetzTexte.text(deutsch, schluessel, listOfNotNull(t))
    }

    fun licenseText(deutsch: Boolean = inGerman()): QuelleLink =
        QuelleLink(NetzTexte.text(deutsch, "quelle.lizenz", listOf("CC BY-SA 4.0")), if (deutsch) LIZENZ_DE else LIZENZ_EN)

    // Wikipedia text: entry with title and link to the article, plus the link to the license text
    fun wikiArticleSourceLink(url: String?, titel: String? = null, gekuerzt: Boolean = true, deutsch: Boolean = inGerman()): List<QuelleLink> =
        listOf(
            QuelleLink(name(titel?.takeIf { it.isNotBlank() } ?: titleFromUrl(url), gekuerzt, deutsch), url?.ifBlank { null }),
            licenseText(deutsch),
        )

    // Commons image: "Bild: author, license" with link to the file page, plus the link to the license text if there is one
    fun pictureOf(urheber: String, lizenz: String, lizenzUrl: String, seite: String, deutsch: Boolean = inGerman()): List<QuelleLink> {
        if (lizenz.isBlank()) return emptyList()
        val name = if (urheber.isBlank()) NetzTexte.text(deutsch, "quelle.commons.bild.ohne", listOf(lizenz))
        else NetzTexte.text(deutsch, "quelle.commons.bild", listOf(urheber, lizenz))
        val l = ArrayList<QuelleLink>()
        l += QuelleLink(name, seite.ifBlank { null })
        if (lizenzUrl.isNotBlank()) l += QuelleLink(NetzTexte.text(deutsch, "quelle.lizenz", listOf(lizenz)), lizenzUrl)
        return l
    }
}

// Reports Wikipedia text with all required details to the sheet's source appendix (no line in the section).
@Composable
internal fun ReportWikiSources(url: String?, titel: String? = null, gekuerzt: Boolean = true) {
    val sammler = LocalQuellenSammler.current ?: return
    val neu = WikiQuellen.wikiArticleSourceLink(url, titel, gekuerzt)
    SideEffect { for (q in neu) if (sammler.none { it.name == q.name }) sammler.add(q) }
}
