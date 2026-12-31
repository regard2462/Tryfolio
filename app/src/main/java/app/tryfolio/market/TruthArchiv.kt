package app.tryfolio.market

import app.tryfolio.engine.findAllSparingly

// The President's posts on Truth Social via the archive Trump's Truth (trumpstruth.org), a project of
// Defending Democracy Together, not affiliated with Truth Social or Donald Trump. Open RSS feed (up to 500
// posts, filter by date, updated every few minutes), robots.txt allows everything. Only the archive is fetched:
// images and videos are in its storage, links lead to the archive page. Preview images from truthsocial.com
// remain unused.
object TruthArchiv {

    const val FEED = "https://www.trumpstruth.org/feed"
    private const val SPEICHER = "linodeobjects.com/"

    enum class Art { EIGEN, ZITAT, WEITERGETEILT }

    data class Beitrag(
        // Archive page of the post, at the same time the key.
        val link: String,
        val zeit: Long,
        val text: String,
        val bilder: List<String>,
        val videos: Int,
        val art: Art,
        val geloescht: Boolean,
    )

    // The newest anzahl posts; bis (JJJJ-MM-TT) limits to that day.
    fun addressFrom(anzahl: Int = 100, bis: String? = null): String =
        "$FEED?limit=${anzahl.coerceIn(1, 500)}" + (bis?.let { "&end_date=$it" } ?: "")

    private val itemRx = Regex("<item(?:\\s[^>]*)?>(.*?)</item>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

    private fun fieldOf(block: String, name: String): String? =
        Regex("<$name(?:\\s[^>]*)?>(.*?)</$name>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(block)?.groupValues?.get(1)

    // Text of the post: without the references to images and videos and without truthsocial.com addresses.
    fun text(beschreibung: String): String {
        var t = beschreibung.trim().removePrefix("<![CDATA[").removeSuffix("]]>")
        t = t.replace(Regex("<a [^>]*>\\s*View (image|video)\\s*</a>", RegexOption.IGNORE_CASE), " ")
        t = t.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n").replace(Regex("</p>\\s*<p>", RegexOption.IGNORE_CASE), "\n")
        // Each line separately so that the paragraphs are preserved
        t = t.split("\n").joinToString("\n") { Rss.toPlainText(it) }
        t = t.replace(Regex("(RT:\\s*)?https?://(www\\.)?truthsocial\\.com/\\S*", RegexOption.IGNORE_CASE), " ")
        return t.lines().map { it.replace(Regex("[ \\t]+"), " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    fun readFrom(xml: String): List<Beitrag> = itemRx.findAllSparingly(xml).mapNotNull { m ->
        val b = m.groupValues[1]
        val link = fieldOf(b, "link")?.trim()?.takeIf { it.startsWith("https://www.trumpstruth.org/") || it.startsWith("https://trumpstruth.org/") }
            ?: return@mapNotNull null
        val medien = Regex("<media:content[^>]*url=\"([^\"]+)\"[^>]*medium=\"(\\w+)\"", RegexOption.IGNORE_CASE).findAll(b)
            .map { it.groupValues[1] to it.groupValues[2].lowercase() }.filter { SPEICHER in it.first }.toList()
        val art = when (fieldOf(b, "archive:postType")?.trim()?.lowercase()) {
            "quote" -> Art.ZITAT
            "repost" -> Art.WEITERGETEILT
            else -> Art.EIGEN
        }
        Beitrag(
            link = link,
            zeit = Rss.timeOf(fieldOf(b, "pubDate")),
            text = text(fieldOf(b, "description").orEmpty()),
            bilder = medien.filter { it.second == "image" }.map { it.first }.distinct(),
            videos = medien.count { it.second == "video" },
            art = art,
            geloescht = fieldOf(b, "archive:removed")?.trim().equals("true", ignoreCase = true),
        )
    }.toList()

    // Two pages together, newest first, without duplicate posts.
    fun joinTogether(alt: List<Beitrag>, neu: List<Beitrag>): List<Beitrag> =
        (alt + neu).distinctBy { it.link }.sortedByDescending { it.zeit }
}
