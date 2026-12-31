package app.tryfolio.engine

import app.tryfolio.market.Rss
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Liveblogs on wars (0.89): the media's ongoing blogs, as the row „Liveblog“ in the current news per conflict. This object
// knows no network: assignment of the conflicts, reading the responses of ZDFheute (JSON interface of the blogs) and helpers for time
// and text. Which sources a version shows and how further sources are read is in market/LiveblogFassung.
object Liveblog {
    // This many entries a source shows
    const val ANZAHL = 5

    // Length of the teaser where a version shows it (at most about three lines next to the time column)
    const val ANRISS_ZEICHEN = 140

    const val ART_ZDF = "zdf"
    const val ART_GUARDIAN = "guardian"

    // Fixed link without fetch: the source only shows the address and title of the blog (no network, no content)
    const val ART_LINK = "link"

    // Blogs of the Guardian count as ongoing for this long
    const val GUARDIAN_ALTER_MS = 48 * 3_600_000L

    // BOERSE: daily market blog (interest rates and economy situation, tab Bewegungen). ZINSTAG: the same on the day of a Fed or
    // ECB rate decision in the calendar, with priority for a dedicated blog on the meeting.
    enum class Thema { UKRAINE, NAHOST, BOERSE, ZINSTAG }

    // uhr: only set where the source delivers no full time (n-tv only gives „HH:MM“); otherwise the UI shows the local time for zeit.
    class Eintrag(val zeit: Long, val uhr: String, val titel: String, val anriss: String, val link: String)

    // sofort: source with history, is loaded on expanding; otherwise only on tapping its header (large pages). Sources that only link to
    // blogs (isLinkSource) load when the tile is expanded, independently of sofort.
    // weitere: additional addresses of the same kind (Guardian: several topic feeds). titel: title of the fixed links (ART_LINK); if it
    // starts with „liveblog.“, it is a key of the UI texts.
    // muster: which links of a Guardian feed count as a blog (regex); bevorzugt: links that come first (blog on the central bank's meeting)
    class Quelle(
        val id: String, val name: String, val art: String, val adresse: String, val sofort: Boolean, val kanalFest: String = "",
        val weitere: List<String> = emptyList(), val titel: String = "", val muster: String = "/live/", val bevorzugt: String = "",
    )

    private val UKRAINE = Regex("ukrain")
    // Yemen and Houthis belong to it: the blog on the Iran war carries their attacks on Saudi Arabia and shipping
    private val NAHOST = Regex("gaza|hamas|hezbollah|hisbollah|israel|nahost|middle east|palest|\\biran|yemen|jemen|houthi|huthi|hormuz|hormus|red sea|rotes meer")
    private val NICHT_NAHOST = Regex("jaish|baluch|belutsch")

    // Liveblog topic for a conflict (ID of the news: „konflikt-<Pair>“ or „wiki-<Name>“); null without a matching blog.
    // Iran and Israel including Gaza and Lebanon belong to the blog on the Iran war and Middle East; the insurgency in Balochistan does not.
    fun topicOf(kennung: String): Thema? {
        val k = kennung.lowercase()
        // Exchange: interest rates and economy situation, tab Bewegungen, calendar on rate day
        when (k) {
            "lage-zinsen", "lage-konjunktur", "boerse-bewegungen" -> return Thema.BOERSE
            "boerse-kalender" -> return Thema.ZINSTAG
        }
        if (!k.startsWith("konflikt-") && !k.startsWith("wiki-")) return null
        return when {
            UKRAINE.containsMatchIn(k) -> Thema.UKRAINE
            NICHT_NAHOST.containsMatchIn(k) -> null
            NAHOST.containsMatchIn(k) -> Thema.NAHOST
            else -> null
        }
    }

    // ZDFheute: fixed blog pages, the blog's ID is in the page's HTML; kanalFest applies if the page is not readable.
    fun zdfSource(t: Thema): Quelle = when (t) {
        Thema.UKRAINE -> Quelle("zdf-ukraine", "ZDFheute", ART_ZDF, "https://www.zdfheute.de/politik/ausland/ukraine-russland-konflikt-blog-102.html", true, "3gAe4KkgHuZ7g9EkU97bcQ")
        else -> Quelle("zdf-nahost", "ZDFheute", ART_ZDF, "https://www.zdfheute.de/politik/ausland/iran-israel-usa-angriff-liveblog-100.html", true, "dyHbPYWpjcfs3nkA2K5TQm")
    }

    // The Guardian: blog of the day from the topic feeds (links with /live/); title and link as in the feed. Ukraine: feed Ukraine,
    // Middle East: feeds Middle East and Israel.
    fun guardianSource(t: Thema): Quelle = when (t) {
        Thema.UKRAINE -> Quelle("guardian-ukraine", "The Guardian", ART_GUARDIAN, "https://www.theguardian.com/world/ukraine/rss", false)
        else -> Quelle(
            "guardian-nahost", "The Guardian", ART_GUARDIAN, "https://www.theguardian.com/world/middleeast/rss", false,
            weitere = listOf("https://www.theguardian.com/world/israel/rss"),
        )
    }

    // Blogs in the feed: links with /live/, not older than GUARDIAN_ALTER_MS (the topic feeds also carry blogs from weeks ago), newest first
    fun parseGuardian(rss: String, jetzt: Long, muster: Regex = Regex("/live/")): List<Eintrag> =
        Rss.readFrom(rss, "The Guardian", Rss.Kategorie.KRIEG).filter { muster.containsMatchIn(it.link) && it.zeit > 0 && jetzt - it.zeit <= GUARDIAN_ALTER_MS }
            .sortedByDescending { it.zeit }.map { Eintrag(it.zeit, "", tidyUp(it.titel), "", it.link) }

    // Several feeds together: without duplicates, newest first, at most two blogs
    // bevorzugt: blogs whose address matches (own blog on the central bank's meeting) come before the rest
    fun mergeGuardian(listen: List<List<Eintrag>>, bevorzugt: Regex? = null): List<Eintrag> {
        val alle = listen.flatten().distinctBy { it.link.substringBefore('?') }.sortedByDescending { it.zeit }
        val vorn = if (bevorzugt == null) emptyList() else alle.filter { bevorzugt.containsMatchIn(it.link) }
        return (vorn + alle.filterNot { it in vorn }).take(2)
    }

    // Exchange: the Guardian's Business live (daily blog, weekdays) from the business feed the app already reads; never the page itself.
    // On rate day additionally the feeds on Fed and interest rates, a dedicated blog on the meeting comes first.
    fun guardianMarketSource(t: Thema): Quelle = if (t == Thema.ZINSTAG) Quelle(
        "guardian-zinstag", "The Guardian", ART_GUARDIAN, "https://www.theguardian.com/business/federal-reserve/rss", false,
        weitere = listOf("https://www.theguardian.com/business/interest-rates/rss", "https://www.theguardian.com/uk/business/rss"),
        muster = "/business/live/|/live/\\d{4}/[a-z]{3}/\\d{1,2}/[a-z-]*(federal-reserve|bank-of-england|ecb|interest-rate|central-bank)",
        bevorzugt = "federal-reserve|bank-of-england|ecb|interest-rate|central-bank|rate-decision",
    ) else Quelle(
        "guardian-boerse", "The Guardian", ART_GUARDIAN, "https://www.theguardian.com/uk/business/rss", true,
        muster = "/business/live/",
    )

    // n-tv Der Boersen-Tag: own feed of the day's entries (time, headline, link to the entry), only title and link as with all feeds;
    // the prefix „Der Boersen-Tag:“ is dropped, newest first, at most ANZAHL
    const val ART_NTV_BOERSE = "ntv-boerse"

    fun ntvMarketSource(): Quelle = Quelle("ntv-boerse", "n-tv", ART_NTV_BOERSE, "https://www.n-tv.de/wirtschaft/der_boersen_tag/rss", false)

    private val NTV_VORSATZ = Regex("^Der B(?:ö|oe)rsen-Tag:\\s*")

    fun parseNtvMarkets(rss: String): List<Eintrag> =
        Rss.readFrom(rss, "n-tv", Rss.Kategorie.MAERKTE).filter { it.zeit > 0 }.sortedByDescending { it.zeit }.take(ANZAHL)
            .map { Eintrag(it.zeit, "", tidyUp(it.titel).replace(NTV_VORSATZ, ""), "", it.link) }

    // CNBC: Stock market today, only as a link to the markets page (the blog's address changes with the date)
    const val CNBC_MAERKTE = "https://www.cnbc.com/markets/"

    fun cnbcLink(): Quelle = Quelle("cnbc-boerse", "CNBC", ART_LINK, CNBC_MAERKTE, false, titel = "liveblog.cnbc")

    // NZZ: a fixed Ukraine liveticker (ID ld.10021245), only as a link
    fun nzzSource(): Quelle = Quelle(
        "nzz-ukraine", "NZZ", ART_LINK, "https://www.nzz.ch/international/ukraine-krieg-aktuelle-news-und-entwicklungen-im-live-ticker-ld.10021245", false,
        titel = "Ukraine-Krieg: Aktuelle News und Entwicklungen im Live-Ticker",
    )

    // Al Jazeera: overview of the ongoing liveblogs, only as a link. The terms of use forbid automated extraction,
    // therefore without fetch; the uncensored version searches for the blog on the conflict (LiveblogMehr).
    const val ALJAZEERA_UEBERSICHT = "https://www.aljazeera.com/news/liveblog"

    fun aljazeeraLink(t: Thema): Quelle = Quelle("aljazeera-" + t.name.lowercase(), "Al Jazeera", ART_LINK, ALJAZEERA_UEBERSICHT, false, titel = "liveblog.aj")

    // Sources that only link to blogs (title and link, no history with times): fixed links, Guardian, Al Jazeera
    fun isLinkSource(q: Quelle): Boolean = q.art == ART_LINK || q.art == ART_GUARDIAN || q.art == "aljazeera"

    // Link as an entry: title and address of the source, no time
    fun linkEntries(q: Quelle): List<Eintrag> = listOf(Eintrag(0L, "", q.titel.ifBlank { q.name }, "", q.adresse))

    private val KANAL = Regex("liveblog\\.zdf\\.de/api/channels/([A-Za-z0-9_-]+)")

    // ID of the blog from the HTML of the blog page; null if there is none
    fun zdfChannel(seite: String): String? = KANAL.find(seite)?.groupValues?.get(1)

    fun zdfUrl(kanal: String): String = "https://liveblog.zdf.de/api/channels/$kanal/blogitems/"

    // Response of the interface: results with start (UTC), title, text (HTML), sharing_url, guid. Newest first, at most ANZAHL.
    fun parseZdf(text: String, quelle: Quelle, mitAnriss: Boolean): List<Eintrag> {
        val liste: JsonArray = runCatching { Json.parseToJsonElement(text).jsonObject["results"]?.jsonArray }.getOrNull() ?: return emptyList()
        return liste.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val titel = tidyUp(o["title"]?.jsonPrimitive?.contentOrNull.orEmpty())
            if (titel.isBlank()) return@mapNotNull null
            val zeit = iso(o["start"]?.jsonPrimitive?.contentOrNull.orEmpty()) ?: return@mapNotNull null
            val geteilt = o["sharing_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val guid = o["guid"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val link = when {
                geteilt.startsWith("//") -> "https:$geteilt"
                geteilt.startsWith("http") -> geteilt
                guid.isNotBlank() -> quelle.adresse + "#liveblog-" + guid
                else -> quelle.adresse
            }
            Eintrag(zeit, "", titel, if (mitAnriss) teaserText(textFromHtml(o["text"]?.jsonPrimitive?.contentOrNull.orEmpty()), titel) else "", link)
        }.sortedByDescending { it.zeit }.take(ANZAHL)
    }

    // Teaser: whole sentences up to ANRISS_ZEICHEN; if the first sentence is already longer, it is cut at the last word before that.
    // If the text begins with the headline, it is not repeated.
    fun teaserText(text: String, titel: String = ""): String {
        var t = tidyUp(text)
        if (titel.isNotBlank() && t.startsWith(titel)) t = t.removePrefix(titel).trim()
        if (t.isEmpty()) return ""
        if (t.length <= ANRISS_ZEICHEN) return t
        var ende = 0
        val satzEnde = Regex("[.!?](?=\\s|$)")
        for (m in satzEnde.findAll(t)) {
            if (m.range.last + 1 > ANRISS_ZEICHEN) break
            ende = m.range.last + 1
        }
        if (ende > 0) return t.substring(0, ende).trim()
        val schnitt = t.lastIndexOf(' ', ANRISS_ZEICHEN - 1).takeIf { it > 0 } ?: (ANRISS_ZEICHEN - 1)
        return t.substring(0, schnitt).trimEnd(',', ';', ':', ' ') + "\u2026"
    }

    // Single-line text: whitespace collapsed, invisible characters (zero width, soft hyphen) removed
    fun tidyUp(s: String): String =
        s.replace(Regex("[\\u200b\\u200c\\u200d\\u2060\\u00ad\\ufeff]"), "").replace(' ', ' ').replace(Regex("\\s+"), " ").trim()

    private val TAG = Regex("<[^>]*>")
    private val ABSATZ = Regex("</p>|<br\\s*/?>|</li>|</div>", RegexOption.IGNORE_CASE)
    private val NAMEN = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "auml" to "ä", "ouml" to "ö", "uuml" to "ü",
        "Auml" to "Ä", "Ouml" to "Ö", "Uuml" to "Ü", "szlig" to "ß", "ndash" to "\u2013", "mdash" to "\u2014", "hellip" to "\u2026", "bdquo" to "„",
        "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’", "laquo" to "«", "raquo" to "»", "eacute" to "é", "egrave" to "è",
        "agrave" to "à", "ccedil" to "ç", "euro" to "€", "sect" to "§", "deg" to "°",
    )
    private val ENTITAET = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[A-Za-z]+);")

    // HTML to text: paragraphs become spaces, tags are dropped, entities are resolved
    fun textFromHtml(html: String): String {
        val ohne = TAG.replace(ABSATZ.replace(html, " "), "")
        val aufgeloest = ENTITAET.replace(ohne) { m ->
            val k = m.groupValues[1]
            when {
                k.startsWith("#x") -> k.substring(2).toIntOrNull(16)?.let { signsOf(it) }
                k.startsWith("#") -> k.substring(1).toIntOrNull()?.let { signsOf(it) }
                else -> NAMEN[k]
            } ?: m.value
        }
        return tidyUp(aufgeloest)
    }

    private fun signsOf(code: Int): String? = if (code in 1..0xFFFF && code !in 0xD800..0xDFFF) code.toChar().toString() else null

    private val ISO = Regex("(\\d{4})-(\\d\\d)-(\\d\\d)[T ](\\d\\d):(\\d\\d)(?::(\\d\\d))?(?:[.,]\\d+)?\\s*(Z|[+-]\\d\\d(?::?\\d\\d)?)?")

    // ISO 8601 („2026-12-10T22:55:01Z“, also with offset or fraction) as milliseconds since 1970; without a zone UTC applies; null if unreadable
    fun iso(s: String): Long? {
        val m = ISO.find(s.trim()) ?: return null
        val g = m.groupValues
        val j = g[1].toInt(); val mo = g[2].toInt(); val tg = g[3].toInt()
        if (mo !in 1..12 || tg !in 1..31) return null
        val tage = daysSince1970(j, mo, tg)
        var sek = tage * 86_400L + g[4].toInt() * 3600L + g[5].toInt() * 60L + (g[6].toIntOrNull() ?: 0)
        val z = g[7]
        if (z.isNotEmpty() && z != "Z") {
            val vz = if (z[0] == '-') -1 else 1
            val ziffern = z.substring(1).replace(":", "")
            val h = ziffern.take(2).toInt(); val mi = ziffern.drop(2).toIntOrNull() ?: 0
            sek -= vz * (h * 3600L + mi * 60L)
        }
        return sek * 1000L
    }

    // Days since 1970-01-01 for a date (proleptic Gregorian calendar)
    private fun daysSince1970(jahr: Int, monat: Int, tag: Int): Long {
        val y = (if (monat <= 2) jahr - 1 else jahr).toLong()
        val era = y.floorDiv(400L)
        val yoe = y - era * 400
        val doy = (153 * (if (monat > 2) monat - 3 else monat + 9) + 2) / 5 + tag - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }
}
