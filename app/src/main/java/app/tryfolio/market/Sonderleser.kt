package app.tryfolio.market

import app.tryfolio.engine.findAllSparsam

// Text of news whose page cannot be extracted, the same on all platforms.
// EU Commission: the page is only built by script; the text comes through the Press Corner API.
// Pages that show only the title and link of a document (SNB, Bank of England): the app reads the linked PDF.
object Sonderleser {

    private val api by lazy { MarketApi() }

    // Press Corner: the link ends in ip_26_2186, what is queried is IP/26/2186.
    fun euAdresse(link: String): String? {
        val m = Regex("""ec\.europa\.eu/commission/presscorner/detail/([a-z]{2})/([a-z]+)_(\d{2})_(\d+)""", RegexOption.IGNORE_CASE).find(link) ?: return null
        val (sprache, art, jahr, nummer) = m.destructured
        return "https://ec.europa.eu/commission/presscorner/api/documents?reference=${art.uppercase()}/$jahr/$nummer&language=${sprache.lowercase()}"
    }

    // Paragraphs from the Press Corner response (htmlContent).
    fun euText(json: String): List<String> {
        val html = runCatching {
            val o = kotlinx.serialization.json.Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject
            val r = o["docuLanguageResource"] as? kotlinx.serialization.json.JsonObject ?: return emptyList()
            (r["htmlContent"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        }.getOrNull() ?: return emptyList()
        return htmlAbsaetze(html)
    }

    // Paragraphs and bullet points from simple HTML, without tags and with characters resolved.
    fun htmlAbsaetze(html: String): List<String> =
        Regex("""<(p|li|h[2-4])\b[^>]*>(.*?)</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).findAllSparsam(html)
            .map { klartext(it.groupValues[2]) }
            .filter { it.length >= 3 }
            .distinct().take(80).toList()

    private fun klartext(s: String): String =
        Rss.klartext(entitaeten(s.replace(Regex("<[^>]+>"), " "))).replace(Regex("\\s+"), " ").trim()

    // Named HTML entities (Latin-1, dashes and quotation marks); Rss.klartext resolves &amp; and the rest.
    private val ENTITAETEN: Map<String, String> by lazy {
        val latin1 = ("nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr deg plusmn sup2 sup3 acute micro " +
            "para middot cedil sup1 ordm raquo frac14 frac12 frac34 iquest Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil Egrave Eacute " +
            "Ecirc Euml Igrave Iacute Icirc Iuml ETH Ntilde Ograve Oacute Ocirc Otilde Ouml times Oslash Ugrave Uacute Ucirc Uuml Yacute THORN " +
            "szlig agrave aacute acirc atilde auml aring aelig ccedil egrave eacute ecirc euml igrave iacute icirc iuml eth ntilde ograve oacute " +
            "ocirc otilde ouml divide oslash ugrave uacute ucirc uuml yacute thorn yuml").split(' ')
        latin1.mapIndexed { i, n -> n to (160 + i).toChar().toString() }.toMap() + mapOf(
            "ndash" to "–", "mdash" to "—", "lsquo" to "‘", "rsquo" to "’", "sbquo" to "‚", "ldquo" to "“",
            "rdquo" to "”", "bdquo" to "„", "hellip" to "…", "euro" to "€", "bull" to "•", "trade" to "™",
        )
    }

    fun entitaeten(s: String): String = s.replace(Regex("&([A-Za-z][A-Za-z0-9]{1,7});")) { m -> ENTITAETEN[m.groupValues[1]] ?: m.value }

    // First PDF on the same server that the page links to; null without one.
    fun pdfLink(html: String, seite: String): String? {
        val basis = Regex("^(https?://[^/]+)").find(seite)?.value ?: return null
        val links = Regex("""href\s*=\s*["']([^"']+\.pdf(?:\?[^"']*)?)["']""", RegexOption.IGNORE_CASE).findAllSparsam(html).map { it.groupValues[1].replace("&amp;", "&") }
        return links.map { l -> if (l.startsWith("http")) l else if (l.startsWith("/")) basis + l else null }
            .firstOrNull { it != null && it.startsWith(basis) }
    }

    // The PDF reader delivers short snippets; they are joined into sentences. A paragraph ends after the end of a sentence
    // if it is long enough, or before a bullet point. Page numbers are dropped.
    fun pdfAbsaetze(zeilen: List<String>): List<String> {
        val aus = ArrayList<String>()
        val sb = StringBuilder()
        fun ende() {
            val t = sb.toString().replace(Regex("\\s+"), " ").replace(Regex(" ([,.;:!?])"), "$1").trim()
            if (t.length >= 3) aus += t
            sb.setLength(0)
        }
        for (roh in zeilen) {
            val z = roh.trim()
            if (z.isEmpty() || Regex("^\\d{1,3}$").matches(z)) continue
            if (z.startsWith("•") || z.startsWith("–") && sb.length > 40) ende()
            if (sb.isNotEmpty() && sb.endsWith("-") && z.firstOrNull()?.isLowerCase() == true) sb.setLength(sb.length - 1) else if (sb.isNotEmpty()) sb.append(' ')
            sb.append(z)
            if (sb.length >= 280 && z.last() in ".!?") ende()
            if (sb.length >= 1400) ende()
            if (aus.size >= 60) break
        }
        if (sb.isNotEmpty() && aus.size < 60) ende()
        return aus
    }

    // Text of the EU Commission via the API; null if the link does not belong there or nothing comes back.
    suspend fun eu(link: String): List<String>? {
        val adresse = euAdresse(link) ?: return null
        val a = api.anfrage(adresse, max = 2_000_000)
        return if (a.ok) euText(a.text.orEmpty()).takeIf { it.isNotEmpty() } else null
    }

    // Text of the document that the page refers to; null without a document or if it cannot be read.
    suspend fun dokument(link: String): List<String>? {
        if (!link.startsWith("http")) return null
        val roh = api.datei(link, 15_000_000) ?: return null
        // The link is itself a PDF
        if (roh.size > 4 && roh[0] == '%'.code.toByte() && roh[1] == 'P'.code.toByte() && roh[2] == 'D'.code.toByte() && roh[3] == 'F'.code.toByte()) {
            return pdfAbsaetze(PdfText.zeilen(roh)).takeIf { l -> l.sumOf { it.length } >= 200 }
        }
        val html = roh.toString(Charsets.UTF_8)
        // Multilingual pages without a document in this language refer to the English version (e.g. the SNB)
        val pdf = pdfLink(html, link) ?: Regex("/(de|fr|it)/").find(link)?.let { m ->
            val en = link.replaceRange(m.range, "/en/")
            api.datei(en, 3_000_000)?.toString(Charsets.UTF_8)?.let { pdfLink(it, en) }
        } ?: return null
        val bytes = api.datei(pdf, 15_000_000) ?: return null
        return pdfAbsaetze(PdfText.zeilen(bytes)).takeIf { l -> l.sumOf { it.length } >= 200 }
    }
}
