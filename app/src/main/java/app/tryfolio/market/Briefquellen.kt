package app.tryfolio.market

import app.tryfolio.engine.findAllSparingly

// Letters from investors and companies. The publishers have no feed, only an overview page. Per source
// a rule describes what the links to the letters look like there; the newest become headlines. The letter
// itself (HTML or PDF) is read with the news reader.
// Only publishers whose pages are accessible without registration and without a consent page.
object Briefquellen {

    // muster: regular expression over the page; link, jahr, titel, datum are the numbers of its groups
    // (0: does not exist). titelDe/titelEn: template with {jahr} and {titel}. With a year the newest win, otherwise
    // the first ones on the page. ohne: links with this part do not count (for instance the Chinese version).
    data class Regel(
        val muster: String,
        val link: Int,
        val basis: String,
        val titelDe: String,
        val titelEn: String,
        val jahr: Int = 0,
        val titel: Int = 0,
        val datum: Int = 0,
        val anzahl: Int = 1,
        val ohne: String? = null,
    )

    // Text of an address without percent encoding (file names of the PDFs).
    fun decodeText(s: String): String {
        val out = ArrayList<Byte>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length && s.substring(i + 1, i + 3).toIntOrNull(16) != null) {
                out += s.substring(i + 1, i + 3).toInt(16).toByte(); i += 3
            } else {
                c.toString().encodeToByteArray().forEach { out += it }; i++
            }
        }
        return out.toByteArray().decodeToString()
    }

    // Title from part of an address: „a-catalyst-for-the-ai-bubble-break“ becomes „A Catalyst for the AI Bubble Break“.
    fun titleFromPart(teil: String): String {
        val klein = setOf("a", "an", "the", "of", "for", "to", "in", "on", "at", "and", "or", "by", "is")
        val w = decodeText(teil).replace(Regex("[-_]+"), " ").replace(Regex("\\(?\\d{8}\\)?"), " ").trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            // The file store's identifier before the name („67a4f bd3a927077e Global Value …“) is not part of the title
            .dropWhile { x -> x.length >= 5 && x.any { it.isDigit() } && x.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' } }
        return w.mapIndexed { i, x ->
            when {
                x.length == 2 && x.lowercase() !in klein && x.all { it.isLetter() } -> x.uppercase()
                i > 0 && x.lowercase() in klein -> x.lowercase()
                else -> x.replaceFirstChar { it.uppercase() }
            }
        }.joinToString(" ")
    }

    private fun absoluteUrl(link: String, basis: String): String = when {
        link.startsWith("http") -> link
        link.startsWith("/") -> Regex("^https?://[^/]+").find(basis)?.value.orEmpty() + link
        else -> basis.trimEnd('/') + "/" + link
    }

    private fun dateOf(text: String): Long =
        runCatching { java.time.LocalDate.parse(text.take(10)).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() + 12 * 3_600_000L }.getOrDefault(0L)

    // Headlines from the overview page html according to the source's rule.
    fun readFrom(html: String, q: Rss.Quelle, deutsch: Boolean): List<Rss.Eintrag> {
        val r = q.regel ?: return emptyList()
        val treffer = Regex(r.muster, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).findAllSparingly(html).mapNotNull { m ->
            val link = Sonderleser.entitiesOf(m.groupValues[r.link]).replace("&amp;", "&")
            if (r.ohne != null && link.contains(r.ohne, true)) return@mapNotNull null
            val jahr = if (r.jahr > 0) m.groupValues[r.jahr].toIntOrNull() else null
            val titel = if (r.titel > 0) Rss.toPlainText(Sonderleser.entitiesOf(m.groupValues[r.titel])).replace('�', '–').trim() else ""
            val zeit = if (r.datum > 0) dateOf(m.groupValues[r.datum]) else 0L
            Triple(absoluteUrl(link, r.basis), jahr, titel to zeit)
        }.distinctBy { it.first }.toList()
        val geordnet = if (treffer.any { it.second != null }) treffer.sortedByDescending { it.second ?: 0 } else treffer
        return geordnet.take(r.anzahl).map { (link, jahr, tz) ->
            val vorlage = if (deutsch) r.titelDe else r.titelEn
            val titel = vorlage.replace("{jahr}", jahr?.toString().orEmpty()).replace("{titel}", tz.first.ifBlank { titleFromPart(link.trimEnd('/').substringAfterLast('/').substringBeforeLast('.').substringBefore("_gmo")) })
            Rss.Eintrag(
                titel = titel.trim(), link = link, zeit = tz.second, herausgeber = q.name, quelle = q.name,
                kategorien = setOf(q.kategorie), quellen = setOf(q.schluessel),
            )
        }
    }
}
