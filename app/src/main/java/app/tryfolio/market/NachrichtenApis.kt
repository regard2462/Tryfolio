package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import app.tryfolio.engine.findAllSparingly

// News and translation with own key: The Guardian (Content API), Finnhub (Market News),
// Alpha Vantage (News & Sentiment), EODHD (news per security) and DeepL for the Prediction Markets. Every person gets the key
// from the provider themselves, the app only sends it to that provider. Conditions that the app complies with:
// Guardian Open Platform: non-commercial, at most 500 fetches a day and one per second. Headline,
// byline, link to the original and the logo Powered by The Guardian stay, content at most 24 hours.
// The app does not read the website itself.
// Finnhub: for personal use only, 60 fetches per minute, no redistribution of the data.
// Alpha Vantage: 25 fetches a day with free key. News & Sentiment counts as premium, on rejection
// the app shows the service's message.
// DeepL API Free: 500,000 characters a month.
object NachrichtenApis {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.arr(): JsonArray? = this as? JsonArray
    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    // Headlines or a message of the provider, e.g. about key, limit or premium.
    data class Ergebnis(val eintraege: List<Rss.Eintrag>, val meldung: String? = null)

    // The Guardian

    const val GUARDIAN = "https://content.guardianapis.com"
    const val GUARDIAN_LOGO_HELL = "https://static.guim.co.uk/sys-images/Guardian/Pix/pictures/2010/03/01/poweredbyguardianBLACK.png"
    const val GUARDIAN_LOGO_DUNKEL = "https://static.guim.co.uk/sys-images/Guardian/Pix/pictures/2010/03/01/poweredbyguardianWHITE.png"
    // The Content API allows at most 24 hours, one hour stays as reserve.
    const val GUARDIAN_HALTBAR_MS = 23 * 3_600_000L

    // rubrik as section or tag as keyword.
    fun guardianListUrl(schluessel: String, rubrik: String? = null, tag: String? = null, n: Int = 30): String =
        "$GUARDIAN/search?order-by=newest&page-size=$n&show-fields=trailText,byline" +
            (rubrik?.let { "&section=${enc(it)}" } ?: "") + (tag?.let { "&tag=${enc(it)}" } ?: "") + "&api-key=${enc(schluessel)}"

    // Article with text, derived from the link on theguardian.com.
    fun guardianArticle(link: String, schluessel: String): String? {
        val pfad = runCatching { java.net.URI(link) }.getOrNull()?.takeIf { it.host?.endsWith("theguardian.com") == true }?.path?.trim('/')
            ?.takeIf { it.isNotBlank() } ?: return null
        return "$GUARDIAN/$pfad?show-fields=body,byline,headline&api-key=${enc(schluessel)}"
    }

    // The app does not read Guardian pages itself.
    fun isGuardianLink(link: String): Boolean = Rss.domain(link).endsWith("theguardian.com")

    fun parseGuardian(text: String, quelle: String, kategorie: Rss.Kategorie, schluessel: String): Ergebnis {
        val w = runCatching { json.parseToJsonElement(text).obj() }.getOrNull() ?: return Ergebnis(emptyList(), "?")
        val r = w["response"].obj()
        if (r == null || r["status"].text() != "ok") return Ergebnis(emptyList(), (r?.get("message") ?: w["message"]).text() ?: "?")
        val liste = r["results"].arr().orEmpty().mapNotNull { x ->
            val o = x.obj() ?: return@mapNotNull null
            val titel = o["webTitle"].text()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val link = o["webUrl"].text().orEmpty()
            val f = o["fields"].obj()
            Rss.Eintrag(
                titel = titel, link = link, zeit = Rss.timeOf(o["webPublicationDate"].text()),
                zusammenfassung = f?.get("trailText").text()?.let { Rss.toPlainText(it) }.orEmpty().take(400),
                herausgeber = "theguardian.com", quelle = quelle, kategorien = setOf(kategorie),
                quellen = setOf(schluessel), autor = f?.get("byline").text().orEmpty(),
            )
        }
        return Ergebnis(liste)
    }

    // Paragraphs and byline of an article of the Content API.
    data class Artikel(val titel: String, val autor: String, val absaetze: List<String>)

    fun parseGuardianArticle(text: String): Artikel? {
        val c = runCatching { json.parseToJsonElement(text).obj()?.get("response").obj()?.get("content").obj() }.getOrNull() ?: return null
        val f = c["fields"].obj() ?: return null
        val body = f["body"].text().orEmpty()
        val absaetze = Regex("<p[^>]*>(.*?)</p>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAllSparingly(body)
            .map { Rss.toPlainText(it.groupValues[1]) }.filter { it.isNotBlank() }.toList()
        if (absaetze.isEmpty()) return null
        return Artikel(f["headline"].text() ?: c["webTitle"].text().orEmpty(), f["byline"].text().orEmpty(), absaetze)
    }

    // Finnhub

    // Categories: general, forex, crypto, merger. The key goes as a header (FinnhubKurse.kopf), never into the address.
    fun finnhubNewsUrl(kategorie: String): String =
        "https://finnhub.io/api/v1/news?category=${enc(kategorie)}"

    // Finnhub names some publishers only by name, here their domain for the logo.
    private val FINNHUB_HAEUSER = mapOf(
        "yahoo" to "finance.yahoo.com", "cnbc" to "cnbc.com", "marketwatch" to "marketwatch.com", "reuters" to "reuters.com",
        "bloomberg" to "bloomberg.com", "seekingalpha" to "seekingalpha.com", "benzinga" to "benzinga.com",
        "businessinsider" to "businessinsider.com", "motleyfool" to "fool.com", "zacks" to "zacks.com",
        "investing.com" to "investing.com", "fintel" to "fintel.io", "barrons" to "barrons.com", "wsj" to "wsj.com",
        "forbes" to "forbes.com", "thestreet" to "thestreet.com", "investopedia" to "investopedia.com", "coindesk" to "coindesk.com",
        "cointelegraph" to "cointelegraph.com", "financialtimes" to "ft.com", "ft" to "ft.com", "theguardian" to "theguardian.com",
    )

    fun parseFinnhubIpos(text: String, quelle: String, kategorie: Rss.Kategorie, schluessel: String): Ergebnis {
        val e = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return Ergebnis(emptyList(), "?")
        e.obj()?.let { o -> return Ergebnis(emptyList(), o["error"].text() ?: "?") }
        val liste = e.arr().orEmpty().mapNotNull { x ->
            val o = x.obj() ?: return@mapNotNull null
            val titel = o["headline"].text()?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val link = o["url"].text().orEmpty()
            val name = o["source"].text().orEmpty()
            val host = Rss.domain(link)
            val haus = if (host.isNotBlank() && !host.endsWith("finnhub.io")) host
                else FINNHUB_HAEUSER[name.lowercase().replace(" ", "")] ?: name
            Rss.Eintrag(
                titel = titel, link = link, zeit = (o["datetime"].text()?.toLongOrNull() ?: 0L) * 1000L,
                zusammenfassung = o["summary"].text().orEmpty().take(400).takeIf { it != titel }.orEmpty(),
                herausgeber = haus, quelle = quelle, kategorien = setOf(kategorie), quellen = setOf(schluessel),
            )
        }
        return Ergebnis(liste)
    }

    // Alpha Vantage

    fun alphaVantageNewsUrl(schluessel: String, thema: String = "financial_markets", n: Int = 50): String =
        "https://www.alphavantage.co/query?function=NEWS_SENTIMENT&topics=${enc(thema)}&sort=LATEST&limit=$n&apikey=${enc(schluessel)}"

    // Format 20261014T205308 in UTC.
    fun alphaVantageTime(s: String?): Long = runCatching {
        java.time.LocalDateTime.parse(s, java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"))
            .toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
    }.getOrDefault(0L)

    fun parseAlphaVantage(text: String, quelle: String, kategorie: Rss.Kategorie, schluessel: String): Ergebnis {
        val o = runCatching { json.parseToJsonElement(text).obj() }.getOrNull() ?: return Ergebnis(emptyList(), "?")
        val feed = o["feed"].arr() ?: return Ergebnis(emptyList(), (o["Information"] ?: o["Note"] ?: o["Error Message"]).text() ?: "?")
        val liste = feed.mapNotNull { x ->
            val f = x.obj() ?: return@mapNotNull null
            val titel = f["title"].text()?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val link = f["url"].text().orEmpty()
            val domain = f["source_domain"].text().orEmpty().removePrefix("www.").takeIf { it.contains('.') && !it.contains(' ') } ?: Rss.domain(link)
            Rss.Eintrag(
                titel = titel, link = link, zeit = alphaVantageTime(f["time_published"].text()),
                zusammenfassung = f["summary"].text().orEmpty().take(400),
                herausgeber = domain.ifBlank { f["source"].text().orEmpty() }, quelle = quelle,
                kategorien = setOf(kategorie), quellen = setOf(schluessel),
            )
        }
        return Ergebnis(liste)
    }

    // EODHD: news per security with own key

    // Ticker from Yahoo to EODHD; null without equivalent. Currencies of the form EURUSD=X, crypto of the form
    // BTC-USD, exchange suffixes like .DE or .L, without suffix .US.
    fun eodhdTicker(symbol: String): String? {
        if (symbol.startsWith("^")) return null
        if (symbol.length == 8 && symbol.endsWith("=X") && symbol.take(6).all { it.isLetter() }) return symbol.take(6) + ".FOREX"
        if ('.' !in symbol && (symbol.endsWith("-USD") || symbol.endsWith("-EUR"))) return "$symbol.CC"
        if ('.' !in symbol) return if (symbol.isNotEmpty() && symbol.all { it.isLetterOrDigit() || it == '-' }) "$symbol.US" else null
        val basis = symbol.substringBeforeLast('.')
        return when (symbol.substringAfterLast('.')) {
            "DE" -> "$basis.XETRA"
            "L" -> "$basis.LSE"
            "AX" -> "$basis.AU"
            "KS" -> "$basis.KO"
            "NS" -> "$basis.NSE"
            "BO" -> "$basis.BSE"
            "F", "PA", "AS", "SW", "MI", "MC", "TO", "V", "HK", "ST", "CO", "HE", "OL", "BR", "LS", "VI" -> symbol
            else -> null
        }
    }

    fun eodhdUrl(ticker: String, schluessel: String, anzahl: Int = 20): String =
        "https://eodhd.com/api/news?s=${enc(ticker)}&limit=$anzahl&offset=0&api_token=${enc(schluessel)}&fmt=json"

    // Code 0 means without connection
    fun isEodhdCharged(antwort: MarketApi.Antwort?): Boolean = antwort != null && antwort.code > 0

    // Parse time of the form 2026-11-03T15:31:46+00:00 without DateTimeFormatter.
    private fun eodhdTime(s: String?): Long = runCatching {
        val z = s.orEmpty()
        val utc = java.time.LocalDateTime.of(z.substring(0, 4).toInt(), z.substring(5, 7).toInt(), z.substring(8, 10).toInt(),
            z.substring(11, 13).toInt(), z.substring(14, 16).toInt(), z.substring(17, 19).toInt())
            .toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
        val o = z.substring(19)
        val versatz = if (o.length >= 6 && (o[0] == '+' || o[0] == '-'))
            (if (o[0] == '-') -1L else 1L) * (o.substring(1, 3).toLong() * 3_600_000L + o.substring(4, 6).toLong() * 60_000L)
        else 0L
        utc - versatz
    }.getOrDefault(0L)

    // List of objects with date, title, content and link; a single object with error or message is
    // a message of the provider. Only https links, summary and paragraphs from content.
    fun parseEodhd(text: String): Ergebnis {
        val e = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return Ergebnis(emptyList(), "?")
        e.obj()?.let { o -> return Ergebnis(emptyList(), o["error"].text() ?: o["message"].text() ?: "?") }
        val liste = e.arr().orEmpty().mapNotNull { x ->
            val o = x.obj() ?: return@mapNotNull null
            val titel = o["title"].text()?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val link = o["link"].text().orEmpty()
            if (!link.startsWith("https://")) return@mapNotNull null
            // Split content into paragraphs at blank lines, the first is the teaser
            val absaetze = o["content"].text().orEmpty().split(Regex("\\n[ \\t]*\\n")).map { Rss.toPlainText(it) }.filter { it.isNotBlank() }
            Rss.Eintrag(
                titel = titel, link = link, zeit = eodhdTime(o["date"].text()),
                zusammenfassung = absaetze.firstOrNull().orEmpty().take(400), absaetze = absaetze,
                herausgeber = "EODHD", quelle = "EODHD", kategorien = setOf(Rss.Kategorie.UNTERNEHMEN),
                quellen = setOf(Abrufkontingent.EODHD),
            )
        }
        return Ergebnis(liste)
    }

    // DeepL

    // Free keys end in :fx and belong to api-free.deepl.com.
    fun deeplUrl(schluessel: String): String =
        if (schluessel.trim().endsWith(":fx")) "https://api-free.deepl.com/v2/translate" else "https://api.deepl.com/v2/translate"

    fun deeplHeaders(schluessel: String): Map<String, String> = mapOf("Authorization" to "DeepL-Auth-Key ${schluessel.trim()}")

    fun deeplForm(texte: List<String>, ziel: String = "DE"): List<Pair<String, String>> =
        texte.map { "text" to it } + listOf("source_lang" to "EN", "target_lang" to ziel)

    // In the order of the texts, null on unreadable response.
    fun parseDeepl(text: String): List<String>? = runCatching {
        json.parseToJsonElement(text).obj()?.get("translations").arr()?.map { it.obj()?.get("text").text().orEmpty() }
    }.getOrNull()
}
