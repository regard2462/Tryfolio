package app.tryfolio.engine

import app.tryfolio.market.Prognose

// Selection „Wichtigste“ (most important) of the prediction markets and the large bets: what counts for markets and investors. One rule
// for both lists. Dropped are sports (also e-sports and game bets under another tag), entertainment,
// daily weather bets, counters for posts and mentions, price bets on a minute, hour and daily rhythm,
// events with very little volume and practically decided markets.
object PrognoseAuswahl {
    // Key of the selection in the category chips; no category of the exchanges.
    const val SCHLUESSEL = "wichtigste"

    // Minimum volume of an event since start (Polymarket in dollars, Kalshi in contracts of at most 1 dollar).
    const val MIN_VOLUMEN = 50_000.0

    // Minimum volume for play money (Manifold, in mana); the amounts are smaller there.
    const val MIN_VOLUMEN_SPIELGELD = 10_000.0

    // Minimum number of forecasters for a community forecast without volume (Metaculus).
    const val MIN_TEILNEHMER = 20

    // Practically decided: every probability at most this far from 0 or 100 %.
    const val ENTSCHIEDEN_RAND = 0.02

    // Crypto events that end earlier are price bets on minutes, hours or the day.
    const val KRYPTO_MINDESTFRIST_STUNDEN = 48.0

    enum class Grund { SPORT, UNTERHALTUNG, WETTER, ZAEHLER, KURZFRIST, VOLUMEN, ENTSCHIEDEN }

    // What the rule needs from an event or a bet. text: title plus identifier of the source; schlagworte
    // lowercase; volumen and restStunden null if the source does not deliver them.
    data class Merkmale(
        val text: String,
        val schlagworte: Set<String> = emptySet(),
        val chancen: List<Double> = emptyList(),
        val volumen: Double? = null,
        val restStunden: Double? = null,
        val minVolumen: Double = MIN_VOLUMEN,
    )

    private val SPORT_WORTE = setOf(
        "sports", "sport", "esports", "games", "soccer", "football", "basketball", "baseball", "hockey", "tennis", "golf", "mma", "ufc",
        "boxing", "cricket", "rugby", "nba", "nfl", "mlb", "nhl", "ncaa", "f1", "formula-1", "formula 1", "chess",
    )
    private val UNTERHALTUNG_WORTE = setOf(
        "culture", "pop-culture", "pop culture", "entertainment", "movies", "music", "awards", "celebrities", "tv", "gaming",
    )
    private val ZAEHLER_WORTE = setOf("mentions", "tweet-markets", "tweets-markets")
    private val KRYPTO_WORTE = setOf("crypto", "bitcoin", "ethereum", "solana", "xrp", "crypto-prices")

    // Tags that mark an event as a topic for investors; then „A vs. B“ does not count as a match pairing.
    private val ANLEGER_WORTE = setOf(
        "economy", "economics", "finance", "financials", "business", "companies", "stocks", "geopolitics", "politics", "us-politics",
        "elections", "tech", "science and technology", "ai", "world", "crypto", "fed", "tariffs", "earnings", "middle-east", "ukraine",
        "health", "climate and weather",
    )

    private fun patternOf(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    // Leagues, tournaments and sports in the title or in the identifier.
    private val SPORT_NAMEN = patternOf(
        "\\b(nfl|nba|wnba|mlb|nhl|mls|ncaa[a-z]*|ufc|mma|epl|premier league|la liga|laliga|bundesliga|serie a|ligue 1|eredivisie|" +
            "champions league|europa league|conference league|world cup|super bowl|stanley cup|world series|grand prix|formula 1|f1|" +
            "nascar|indycar|motogp|wimbledon|french open|roland garros|australian open|atp|wta|pga|liv golf|ryder cup|" +
            "the masters|olympics?|copa america|copa del rey|fa cup|fifa|uefa|ballon d.or|heisman|mvp|playoffs?|tour de france|ipl|" +
            "t20|cricket|boxing|tennis|league of legends|lol|counter-strike|cs2|dota( 2)?|valorant|lck|lpl|lec|esports?|" +
            "call of duty|overwatch|rocket league)\\b",
    )

    // Markets on a match result.
    private val SPIEL = patternOf(
        "\\bspread:|\\b(moneyline|over/under|o/u|both teams to score|btts|handicap|total (kills|points|goals|runs|games|sets|maps)|" +
            "map \\d|game \\d|set \\d|touchdowns?|to win the match|match winner|wins? by (ko|tko|submission|decision)|" +
            "anytime (goal ?)?scorer|draw no bet)\\b",
    )

    // Pairing „A vs. B“ or „A @ B“.
    private val PAARUNG = patternOf("\\bvs?\\.?\\s|\\s@\\s")

    private val UNTERHALTUNG = patternOf(
        "\\b(oscars?|academy awards?|grammys?|emmys?|golden globes?|box office|opening weekend|rotten tomatoes|billboard|eurovision|" +
            "album|engaged|pregnan(t|cy)|divorce|wedding|married|marry|dating|baby|celebrity|reality show|bachelor(ette)?|met gala|" +
            "person of the year)\\b",
    )

    private val WETTER = patternOf(
        "\\b(highest|lowest|high|low|average|max|min)\\s+temp(erature)?s?\\b|\\btemperatures?\\b|\\b(rain|rainfall|snow|snowfall|precipitation)\\b|" +
            "°\\s?[fc]\\b|\\b(hottest|coldest)\\b",
    )

    private val ZAEHLER = patternOf(
        "\\b(tweets?|retweets?)\\b|(\\bnumber|#) of (posts|tweets|times)\\b|\\bhow many (posts|tweets|times)\\b|\\btruth social posts?\\b|" +
            "\\b\\d+[-–+]?\\d*\\+? posts\\b|\\bwhat will .+ say\\b|\\bmentions?\\b|\\bfollowers\\b",
    )

    // Short-term price bets, also on stocks and indices.
    private val KURZFRIST = patternOf("\\bup or down\\b|\\bupdown\\b|\\bhourly\\b|\\b\\d+[- ]?(min|minutes?)\\b")
    private val UHRZEIT = patternOf("\\b\\d{1,2}(:\\d{2})?\\s?(am|pm)\\b")
    private val KRYPTO = patternOf("\\b(bitcoin|btc|ethereum|eth|solana|sol|xrp|dogecoin|doge|crypto)\\b")

    // Reason why an entry does not belong to the selection; null if it stays.
    fun groundFor(m: Merkmale): Grund? {
        val worte = m.schlagworte
        val t = m.text
        val krypto = worte.any { it in KRYPTO_WORTE } || KRYPTO.containsMatchIn(t)
        return when {
            worte.any { it in SPORT_WORTE } || SPORT_NAMEN.containsMatchIn(t) || SPIEL.containsMatchIn(t) -> Grund.SPORT
            worte.none { it in ANLEGER_WORTE } && PAARUNG.containsMatchIn(t) -> Grund.SPORT
            worte.any { it in UNTERHALTUNG_WORTE } || UNTERHALTUNG.containsMatchIn(t) -> Grund.UNTERHALTUNG
            WETTER.containsMatchIn(t) -> Grund.WETTER
            worte.any { it in ZAEHLER_WORTE } || ZAEHLER.containsMatchIn(t) -> Grund.ZAEHLER
            KURZFRIST.containsMatchIn(t) -> Grund.KURZFRIST
            krypto && (UHRZEIT.containsMatchIn(t) || (m.restStunden != null && m.restStunden < KRYPTO_MINDESTFRIST_STUNDEN)) -> Grund.KURZFRIST
            m.volumen != null && m.volumen < m.minVolumen -> Grund.VOLUMEN
            m.chancen.isNotEmpty() && m.chancen.all { it <= ENTSCHIEDEN_RAND + 1e-9 || it >= 1.0 - ENTSCHIEDEN_RAND - 1e-9 } -> Grund.ENTSCHIEDEN
            else -> null
        }
    }

    fun eventFeatures(e: Prognose.Ereignis, jetzt: Long): Merkmale = Merkmale(
        // At Polymarket the identifier is readable (league and teams are often only there)
        text = e.titel + " " + e.untertitel + if (e.quelle == Prognose.Quelle.POLYMARKET) " " + e.id.replace('-', ' ') else "",
        schlagworte = (e.schlagworte + e.kategorie).map { it.lowercase() }.filter { it.isNotBlank() }.toSet(),
        chancen = e.maerkte.map { it.chance },
        // Without volume (Metaculus) the forecasters count, converted to the same threshold
        volumen = if (e.quelle == Prognose.Quelle.METACULUS) e.teilnehmer.toDouble() else e.volumen,
        restStunden = if (e.ende > 0) (e.ende - jetzt) / 3_600_000.0 else null,
        minVolumen = when (e.quelle) {
            Prognose.Quelle.MANIFOLD -> MIN_VOLUMEN_SPIELGELD
            Prognose.Quelle.METACULUS -> MIN_TEILNEHMER.toDouble()
            else -> MIN_VOLUMEN
        },
    )

    // A large bet: title of the market, identifier of the event, topic and the price of the traded side.
    fun eventFeatures(w: Prognose.GrosseWette): Merkmale = Merkmale(
        text = w.titel + " " + w.ereignis.replace('-', ' '),
        schlagworte = setOfNotNull(w.thema.lowercase().takeIf { it.isNotBlank() }),
        chancen = listOf(w.preis),
    )

    fun isImportant(e: Prognose.Ereignis, jetzt: Long): Boolean = groundFor(eventFeatures(e, jetzt)) == null
    fun isImportant(w: Prognose.GrosseWette): Boolean = groundFor(eventFeatures(w)) == null

    // Events of several categories together: each once, by volume of the last 24 hours, then by total volume.
    fun eventList(alle: List<Prognose.Ereignis>, jetzt: Long): List<Prognose.Ereignis> =
        alle.distinctBy { it.quelle to it.id }.filter { isImportant(it, jetzt) }
            .sortedWith(compareByDescending<Prognose.Ereignis> { it.volumen24h }.thenByDescending { it.volumen }.thenByDescending { it.teilnehmer })

    // Large bets in the delivered order (by stake).
    fun largestOfferings(alle: List<Prognose.GrosseWette>): List<Prognose.GrosseWette> = alle.filter { isImportant(it) }

    // Categories of an exchange from whose lists the selection is built: all except trends, sports and entertainment.
    fun umbrellaCategories(kategorien: List<Prognose.Kategorie>): List<String> =
        kategorien.map { it.schluessel }.filter { k -> k.isNotBlank() && k.lowercase().removeSuffix("-default").let { it !in SPORT_WORTE && it !in UNTERHALTUNG_WORTE } }
}
