package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder
import java.time.Instant

// Two further sources of prediction markets, both without real money and therefore only for display (no practice bets):
// Manifold: markets with play money (mana). Public interface api.manifold.markets/v0, reading without key
// (search-markets, market/<id>, bets for the history). Only yes/no markets are read.
// Metaculus: community forecast without money at stake. The interface www.metaculus.com/api requires the token of an own account
// with every request (header Authorization: Token …) and gives the community forecast only
// to accounts that Metaculus has enabled for it; otherwise null comes back (counted here as „verborgen“, hidden).
// This object contains only addresses and parsing. It does not read names or IDs of users.
object PrognoseWeitere {
    const val MANIFOLD = "https://api.manifold.markets/v0"
    const val MANIFOLD_SEITE = "https://manifold.markets"
    const val METACULUS = "https://www.metaculus.com/api"
    const val METACULUS_SEITE = "https://www.metaculus.com"
    const val METACULUS_TOKEN_SEITE = "https://www.metaculus.com/accounts/settings/account/#api-access"

    // The first category is that of the widget; keys are the topics (topicSlug) of Manifold.
    val MANIFOLD_KATEGORIEN = listOf(
        Prognose.Kategorie("economics-default", "Wirtschaft", "Economics"), Prognose.Kategorie("finance", "Finanzen", "Finance"),
        Prognose.Kategorie("stocks", "Aktien", "Stocks"), Prognose.Kategorie("business", "Unternehmen", "Business"),
        Prognose.Kategorie("geopolitics", "Geopolitik", "Geopolitics"), Prognose.Kategorie("politics-default", "Politik", "Politics"),
        Prognose.Kategorie("us-politics", "US-Politik", "US politics"), Prognose.Kategorie("world-default", "Welt", "World"),
        Prognose.Kategorie("technology-default", "Technik", "Tech"), Prognose.Kategorie("ai", "KI", "AI"),
        Prognose.Kategorie("science-default", "Wissenschaft", "Science"), Prognose.Kategorie("crypto-speculation", "Krypto", "Crypto"),
        Prognose.Kategorie("", "Trends", "Trending"), Prognose.Kategorie("sports-default", "Sport", "Sports"),
    )

    // Categories (slug) of Metaculus.
    val METACULUS_KATEGORIEN = listOf(
        Prognose.Kategorie("economy-business", "Wirtschaft", "Economy"), Prognose.Kategorie("geopolitics", "Geopolitik", "Geopolitics"),
        Prognose.Kategorie("politics", "Politik", "Politics"), Prognose.Kategorie("elections", "Wahlen", "Elections"),
        Prognose.Kategorie("artificial-intelligence", "KI", "AI"), Prognose.Kategorie("technology", "Technik", "Tech"),
        Prognose.Kategorie("health-pandemics", "Gesundheit", "Health"), Prognose.Kategorie("nuclear", "Atomwaffen und Kernkraft", "Nuclear"),
        Prognose.Kategorie("environment-climate", "Klima und Umwelt", "Climate"), Prognose.Kategorie("cryptocurrencies", "Krypto", "Crypto"),
        Prognose.Kategorie("", "Trends", "Trending"),
    )

    private val json = Json { ignoreUnknownKeys = true }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.arr(): JsonArray? = this as? JsonArray
    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private fun JsonElement?.numberFrom(): Double? = text()?.toDoubleOrNull()
    private fun JsonElement?.isTrueValue(): Boolean? = text()?.toBooleanStrictOrNull()
    private fun timeOf(iso: String?): Long = iso?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
    private fun rootOf(text: String): JsonElement? = runCatching { json.parseToJsonElement(text) }.getOrNull()

    private fun yesNoOutcomes(p: Double): List<Prognose.Seite> {
        val q = p.coerceIn(0.0, 1.0)
        return listOf(Prognose.Seite("Yes", q, q, q), Prognose.Seite("No", 1.0 - q, 1.0 - q, 1.0 - q))
    }

    // Tags in the form of the selection „Wichtigste“: lowercase, without the suffix „-default“.
    private fun wordFor(s: String): String = s.lowercase().removeSuffix("-default")

    // Manifold

    fun manifoldListUrl(thema: String, versatz: Int, n: Int = 15): String =
        "$MANIFOLD/search-markets?term=&sort=score&filter=open&contractType=BINARY&limit=$n&offset=$versatz" +
            if (thema.isNotBlank()) "&topicSlug=${enc(thema)}" else ""

    fun manifoldSearchUrl(q: String): String = "$MANIFOLD/search-markets?term=${enc(q)}&sort=score&filter=open&contractType=BINARY&limit=20"
    fun manifoldMarketUrl(id: String): String = "$MANIFOLD/market/${enc(id)}"

    // Trading of a market, newest first, at most 1,000 per fetch; vor: ID of the oldest one already read.
    fun manifoldTradesUrl(id: String, vor: String? = null): String =
        "$MANIFOLD/bets?contractId=${enc(id)}&limit=1000" + (vor?.takeIf { it.isNotBlank() }?.let { "&before=${enc(it)}" } ?: "")

    private fun manifoldMarketFrom(m: JsonObject): Prognose.Markt? {
        if (m["outcomeType"].text() != "BINARY") return null
        val id = m["id"].text() ?: return null
        val p = m["probability"].numberFrom() ?: return null
        val frage = m["question"].text().orEmpty()
        val aufgeloest = m["isResolved"].isTrueValue() == true
        val auszahlung = if (!aufgeloest) null else when (m["resolution"].text()) {
            "YES" -> 1.0
            "NO" -> 0.0
            "MKT" -> m["resolutionProbability"].numberFrom()
            else -> null
        }
        return Prognose.Markt(
            quelle = Prognose.Quelle.MANIFOLD, id = id, titel = frage, frage = frage, seiten = yesNoOutcomes(p), aenderung = null,
            volumen = m["volume"].numberFrom() ?: 0.0, ende = m["closeTime"].numberFrom()?.toLong() ?: 0L, offen = !aufgeloest,
            gewinner = when (auszahlung) { 1.0 -> 0; 0.0 -> 1; else -> null }, auszahlung = auszahlung,
            regeln = m["textDescription"].text().orEmpty(),
        )
    }

    // A market as an event with one outcome. thema: the queried topic, if the market itself names none.
    private fun manifoldEventFrom(m: JsonObject, thema: String): Prognose.Ereignis? {
        val markt = manifoldMarketFrom(m) ?: return null
        val themen = m["groupSlugs"].arr()?.mapNotNull { it.text() }.orEmpty()
        val link = m["url"].text()?.takeIf { it.startsWith("$MANIFOLD_SEITE/") } ?: MANIFOLD_SEITE
        return Prognose.Ereignis(
            quelle = Prognose.Quelle.MANIFOLD, id = markt.id, titel = markt.titel, untertitel = "",
            kategorie = thema.ifBlank { themen.firstOrNull { t -> MANIFOLD_KATEGORIEN.any { it.schluessel == t } }.orEmpty() },
            bild = m["coverImageUrl"].text().orEmpty(), beschreibung = markt.regeln, volumen = markt.volumen, volumen24h = m["volume24Hours"].numberFrom() ?: 0.0,
            ende = markt.ende, maerkte = listOf(markt), link = link,
            schlagworte = (themen + thema).filter { it.isNotBlank() }.map { wordFor(it) }.distinct(),
            teilnehmer = m["uniqueBettorCount"].numberFrom()?.toInt() ?: 0,
        )
    }

    fun parseManifoldList(text: String, thema: String = ""): List<Prognose.Ereignis> =
        rootOf(text).arr()?.mapNotNull { it.obj()?.let { m -> manifoldEventFrom(m, thema) } }.orEmpty()

    fun parseManifoldEvent(text: String): Prognose.Ereignis? = rootOf(text).obj()?.let { manifoldEventFrom(it, "") }
    fun parseManifoldMarket(text: String): Prognose.Markt? = rootOf(text).obj()?.let { manifoldMarketFrom(it) }

    // History from the trading: probability after each transaction, oldest first. Who traded is left out.
    fun parseManifoldHistory(text: String): List<Pair<Long, Double>> =
        rootOf(text).arr()?.mapNotNull { b ->
            val o = b.obj() ?: return@mapNotNull null
            if (o["isRedemption"].isTrueValue() == true) return@mapNotNull null
            val t = o["createdTime"].numberFrom() ?: return@mapNotNull null
            val p = o["probAfter"].numberFrom() ?: return@mapNotNull null
            t.toLong() to p
        }.orEmpty().sortedBy { it.first }

    // ID of the oldest transaction of the page for the next fetch; null if the page was not full.
    fun manifoldTradesNextCursor(text: String, voll: Int = 1000): String? {
        val l = rootOf(text).arr() ?: return null
        return if (l.size < voll) null else l.lastOrNull().obj()?.get("id").text()
    }

    // At most max points at equal intervals, the last one stays.
    fun thinOut(punkte: List<Pair<Long, Double>>, max: Int = 400): List<Pair<Long, Double>> {
        if (punkte.size <= max || max < 2) return punkte
        val schritt = (punkte.size - 1).toDouble() / (max - 1)
        return (0 until max).map { punkte[Math.round(it * schritt).toInt().coerceAtMost(punkte.size - 1)] }
    }

    // Metaculus

    private val TOKEN = Regex("^[A-Za-z0-9_-]{16,128}$")

    // Only characters of a token; that way nothing else gets into the header.
    fun isTokenValid(s: String): Boolean = TOKEN.matches(s.trim())
    fun metaculusHeaders(token: String): Map<String, String>? = if (isTokenValid(token)) mapOf("Authorization" to "Token ${token.trim()}") else null

    // Open questions with yes/no, choice or question group, the most popular first.
    fun metaculusListUrl(kategorie: String, versatz: Int, n: Int = 20, suche: String = ""): String =
        "$METACULUS/posts/?statuses=open&forecast_type=binary&forecast_type=multiple_choice&forecast_type=group_of_questions" +
            "&with_cp=true&order_by=-hotness&limit=$n&offset=$versatz" +
            (if (kategorie.isNotBlank()) "&categories=${enc(kategorie)}" else "") +
            (if (suche.isNotBlank()) "&search=${enc(suche)}" else "")

    fun fetchMetaculusPost(id: String): String? =
        if (id.isNotEmpty() && id.length <= 12 && id.all(Char::isDigit)) "$METACULUS/posts/$id/?with_cp=true&include_cp_history=true" else null

    fun metaculusLink(id: String): String = "$METACULUS_SEITE/questions/$id/"

    private fun communityPrediction(q: JsonObject): JsonObject? = q["aggregations"].obj()?.get("recency_weighted").obj()

    // Markets of a question: yes/no as one market (middle of the community forecast), a choice as one market per
    // option. null if the source does not give out the forecast; empty for other types (number, date).
    private fun metaculusMarkets(q: JsonObject, einzeln: Boolean, beitrag: String): List<Prognose.Markt>? {
        val id = q["id"].text() ?: return emptyList()
        val titel = q["label"].text().orEmpty().ifBlank { q["title"].text().orEmpty() }
        val frage = q["title"].text().orEmpty()
        val ende = timeOf(q["scheduled_close_time"].text())
        val status = q["status"].text().orEmpty()
        val offen = status.isBlank() || status == "open"
        val ergebnis = q["resolution"].text().orEmpty().lowercase()
        val regeln = listOfNotNull(q["description"].text(), q["resolution_criteria"].text(), q["fine_print"].text()).filter { it.isNotBlank() }.joinToString("\n\n")
        val stand = communityPrediction(q)?.get("latest").obj()
        return when (q["type"].text()) {
            "binary" -> {
                val p = stand?.get("centers").arr()?.firstOrNull().numberFrom() ?: return null
                listOf(
                    Prognose.Markt(
                        quelle = Prognose.Quelle.METACULUS, id = id, titel = titel, frage = frage, seiten = yesNoOutcomes(p), aenderung = null, volumen = 0.0,
                        ende = ende, offen = offen, gewinner = when (ergebnis) { "yes" -> 0; "no" -> 1; else -> null },
                        auszahlung = when (ergebnis) { "yes" -> 1.0; "no" -> 0.0; else -> null }, serie = beitrag, regeln = regeln,
                    ),
                )
            }
            "multiple_choice" -> if (!einzeln) emptyList() else {
                val optionen = q["options"].arr()?.mapNotNull { it.text() }.orEmpty()
                val werte = stand?.get("forecast_values").arr()?.map { it.numberFrom() }
                if (optionen.isEmpty()) emptyList()
                else if (werte == null || werte.size != optionen.size || werte.any { it == null }) null
                else optionen.mapIndexed { i, o ->
                    Prognose.Markt(
                        quelle = Prognose.Quelle.METACULUS, id = "$id-$i", titel = o, frage = frage, seiten = yesNoOutcomes(werte[i] ?: 0.0), aenderung = null,
                        volumen = 0.0, ende = ende, offen = offen, gewinner = if (ergebnis.isBlank()) null else if (ergebnis == o.lowercase()) 0 else 1,
                        serie = beitrag, regeln = regeln,
                    )
                }
            }
            else -> emptyList()
        }
    }

    // A post as an event and whether the source hides its forecast (then without event).
    private fun metaculusPostFrom(p: JsonObject): Pair<Prognose.Ereignis?, Boolean> {
        val id = p["id"].text() ?: return null to false
        val einzel = p["question"].obj()
        val gruppe = p["group_of_questions"].obj()
        val fragen = einzel?.let { listOf(it) } ?: gruppe?.get("questions").arr()?.mapNotNull { it.obj() }.orEmpty()
        val teile = fragen.map { metaculusMarkets(it, einzeln = einzel != null, beitrag = id) }
        val maerkte = teile.filterNotNull().flatten().sortedByDescending { it.chance }
        if (maerkte.isEmpty()) return null to teile.any { it == null }
        val kategorien = p["projects"].obj()?.get("category").arr()?.mapNotNull { it.obj() }.orEmpty()
        val slugs = kategorien.mapNotNull { it["slug"].text() }
        val regeln = listOfNotNull(gruppe?.get("description").text(), gruppe?.get("resolution_criteria").text()).filter { it.isNotBlank() }.joinToString("\n\n")
        return Prognose.Ereignis(
            quelle = Prognose.Quelle.METACULUS, id = id, titel = p["title"].text().orEmpty(), untertitel = "",
            kategorie = slugs.firstOrNull { s -> METACULUS_KATEGORIEN.any { it.schluessel == s } } ?: kategorien.firstOrNull()?.get("name").text().orEmpty(),
            bild = "", beschreibung = regeln.ifBlank { maerkte.first().regeln }, volumen = 0.0, volumen24h = 0.0,
            ende = timeOf(p["scheduled_close_time"].text()).takeIf { it > 0 } ?: maerkte.filter { it.ende > 0 }.minOfOrNull { it.ende } ?: 0L,
            maerkte = maerkte, link = metaculusLink(id),
            // The slug and its parts („sports-entertainment“ counts as sports and as entertainment)
            schlagworte = slugs.flatMap { listOf(it) + it.split('-') }.map { it.lowercase() }.filter { it.isNotBlank() }.distinct(),
            teilnehmer = p["nr_forecasters"].numberFrom()?.toInt() ?: 0,
        ) to false
    }

    // List of posts (/posts/): results and next. versatz and n for the next page.
    fun parseMetaculusList(text: String, versatz: Int = 0, n: Int = 20): Prognose.Seitenliste? {
        val w = rootOf(text).obj() ?: return null
        val ergebnisse = w["results"].arr() ?: return null
        val gelesen = ergebnisse.mapNotNull { it.obj() }.map { metaculusPostFrom(it) }
        return Prognose.Seitenliste(
            gelesen.mapNotNull { it.first }, if (w["next"].text().isNullOrBlank()) null else (versatz + n).toString(), gelesen.count { it.second },
        )
    }

    fun parseMetaculusEvent(text: String): Prognose.Ereignis? = rootOf(text).obj()?.let { metaculusPostFrom(it).first }

    // History of the community forecast of a yes/no question from the post: start of each section and its middle.
    fun parseMetaculusHistory(text: String, frage: String): List<Pair<Long, Double>> {
        val p = rootOf(text).obj() ?: return emptyList()
        val fragen = p["question"].obj()?.let { listOf(it) } ?: p["group_of_questions"].obj()?.get("questions").arr()?.mapNotNull { it.obj() }.orEmpty()
        val q = fragen.firstOrNull { it["id"].text() == frage } ?: return emptyList()
        val g = communityPrediction(q) ?: return emptyList()
        return (g["history"].arr().orEmpty() + listOfNotNull(g["latest"])).mapNotNull { h ->
            val o = h.obj() ?: return@mapNotNull null
            val t = o["start_time"].numberFrom() ?: return@mapNotNull null
            val v = o["centers"].arr()?.firstOrNull().numberFrom() ?: return@mapNotNull null
            (t * 1000).toLong() to v
        }.distinctBy { it.first }.sortedBy { it.first }
    }
}
