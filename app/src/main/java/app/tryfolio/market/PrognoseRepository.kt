package app.tryfolio.market

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

// Loads prediction markets: lists by category, search, single events and markets,
// price histories. Lists and events are cached for two minutes, histories for ten minutes.
class PrognoseRepository(private val api: MarketApi) {

    private val cache = ConcurrentHashMap<String, Pair<Long, Any>>()

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> remembered(schluessel: String, ms: Long, neu: Boolean, laden: suspend () -> T?): T? {
        val jetzt = System.currentTimeMillis()
        if (!neu) cache[schluessel]?.takeIf { jetzt - it.first < ms }?.let { return it.second as T }
        val wert = laden()
        if (wert == null) {
            // The fresh fetch did not arrive: the list comes from storage and the page says so (3404)
            return (cache[schluessel]?.second as? T)?.also { veraltet.add(schluessel) }
        }
        veraltet.remove(schluessel)
        cache[schluessel] = jetzt to wert
        return wert
    }

    // Keys whose last fetch failed and which delivered the old state
    private val veraltet: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // Did the last fetch of the list (for „Wichtigste“: of one of the categories) deliver only the remembered state?
    fun isFromCachedList(quelle: Prognose.Quelle, kategorie: String, wichtig: Boolean): Boolean {
        val kategorien = if (wichtig) app.tryfolio.engine.PrognoseAuswahl.umbrellaCategories(Prognose.visibleCategories(quelle)) else listOf(kategorie)
        if (quelle == Prognose.Quelle.METACULUS) return if (wichtig) "wichtig|$quelle|${accountOf(quelle)}" in veraltet else "liste|$quelle|$kategorie|null|${accountOf(quelle)}" in veraltet
        return kategorien.any { "liste|$quelle|$it|null|${accountOf(quelle)}" in veraltet }
    }

    private suspend fun text(url: String, max: Int = 6_000_000, kopf: Map<String, String> = emptyMap()): String? = withContext(Dispatchers.IO) {
        api.fileOf(url, max, kopf)?.toString(Charsets.UTF_8)
    }

    // Own token for Metaculus from the „Zugaenge“; empty: the source stays off.
    var metaculusToken: () -> String = { "" }

    // Fetch from Metaculus with the token; null without a valid token or without response.
    private suspend fun fetchMetaculus(url: String): String? = PrognoseWeitere.metaculusHeaders(metaculusToken())?.let { text(url, 8_000_000, it) }

    // Part of the storage key: after a new token, remembered data no longer applies.
    private fun accountOf(quelle: Prognose.Quelle): String = if (quelle == Prognose.Quelle.METACULUS) metaculusToken().hashCode().toString() else ""

    // Folder for the last state of the first list pages (set at startup). On opening, the app immediately shows
    // this state and refreshes in the background. Metaculus is left out (fetch with own token).
    @Volatile var ordner: java.io.File? = null

    private fun fileOf(quelle: Prognose.Quelle, kategorie: String): java.io.File? =
        ordner?.let { java.io.File(it, "liste-${quelle.name.lowercase()}-${kategorie.ifBlank { "alle" }.replace(Regex("[^A-Za-z0-9_-]"), "_")}.json") }

    // Address and maximum size of a list page (without Metaculus).
    private fun listingsUrl(quelle: Prognose.Quelle, kategorie: String, weiter: String?): Pair<String, Int>? = when (quelle) {
        Prognose.Quelle.POLYMARKET -> Prognose.polyListUrl(kategorie, weiter?.toIntOrNull() ?: 0, polyPageSize(kategorie)) to 12_000_000
        Prognose.Quelle.KALSHI -> Prognose.kalshiListUrl(kategorie, weiter) to 6_000_000
        Prognose.Quelle.MANIFOLD -> PrognoseWeitere.manifoldListUrl(kategorie, weiter?.toIntOrNull() ?: 0, 15) to 6_000_000
        Prognose.Quelle.METACULUS -> null
    }

    // Without a category Polymarket delivers very large events (sports with hundreds of markets): smaller pages
    private fun polyPageSize(kategorie: String) = if (kategorie.isBlank()) 5 else 15

    private fun parseSanctionList(quelle: Prognose.Quelle, kategorie: String, weiter: String?, t: String): Prognose.Seitenliste? = when (quelle) {
        Prognose.Quelle.POLYMARKET -> {
            val versatz = weiter?.toIntOrNull() ?: 0
            val n = polyPageSize(kategorie)
            val liste = Prognose.parsePolyList(t)
            Prognose.Seitenliste(liste, if (liste.size >= n * 2 / 3) (versatz + n).toString() else null)
        }
        Prognose.Quelle.KALSHI -> Prognose.parseKalshiList(t)
        Prognose.Quelle.MANIFOLD -> {
            val versatz = weiter?.toIntOrNull() ?: 0
            val liste = PrognoseWeitere.parseManifoldList(t, kategorie)
            // The source pages at most up to offset 1,000
            Prognose.Seitenliste(liste, if (liste.size >= 15 && versatz + 15 <= 1000) (versatz + 15).toString() else null)
        }
        Prognose.Quelle.METACULUS -> PrognoseWeitere.parseMetaculusList(t, weiter?.toIntOrNull() ?: 0)
    }

    // One page of the list: at Polymarket by volume of the last 24 hours (optionally of a category), at Kalshi
    // the exchange's trends (optionally of a category). weiter is the value from the previous page.
    suspend fun listOfItems(quelle: Prognose.Quelle, kategorie: String, weiter: String? = null, neu: Boolean = false): Prognose.Seitenliste? =
        remembered("liste|$quelle|$kategorie|$weiter|${accountOf(quelle)}", 120_000L, neu) {
            if (quelle == Prognose.Quelle.METACULUS) {
                return@remembered fetchMetaculus(PrognoseWeitere.metaculusListUrl(kategorie, weiter?.toIntOrNull() ?: 0))?.let { parseSanctionList(quelle, kategorie, weiter, it) }
            }
            val (adresse, max) = listingsUrl(quelle, kategorie, weiter) ?: return@remembered null
            val t = text(adresse, max) ?: return@remembered null
            val s = parseSanctionList(quelle, kategorie, weiter, t)
            // Back up only the first page and only readable responses for the next start
            if (weiter == null && s != null) withContext(Dispatchers.IO) {
                runCatching { fileOf(quelle, kategorie)?.let { d -> d.parentFile?.mkdirs(); d.writeText(t) } }
            }
            s
        }

    // Last state of the first list page without network: from memory (of any age), otherwise from the device.
    @Suppress("UNCHECKED_CAST")
    suspend fun cachedEventPage(quelle: Prognose.Quelle, kategorie: String): Prognose.Seitenliste? {
        (cache["liste|$quelle|$kategorie|null|${accountOf(quelle)}"]?.second as? Prognose.Seitenliste)?.let { return it }
        if (quelle == Prognose.Quelle.METACULUS) return null
        return withContext(Dispatchers.IO) {
            runCatching { fileOf(quelle, kategorie)?.takeIf { it.exists() }?.readText()?.let { parseSanctionList(quelle, kategorie, null, it) } }.getOrNull()
        }
    }

    // Time (ms) of the remembered state of a list: memory, otherwise the date of the file on the device; 0 without state.
    suspend fun cachedPageTime(quelle: Prognose.Quelle, kategorie: String): Long {
        cache["liste|$quelle|$kategorie|null|${accountOf(quelle)}"]?.first?.let { return it }
        return withContext(Dispatchers.IO) { runCatching { fileOf(quelle, kategorie)?.takeIf { it.exists() }?.lastModified() ?: 0L }.getOrDefault(0L) }
    }

    suspend fun cachedTopPageTime(quelle: Prognose.Quelle): Long =
        app.tryfolio.engine.PrognoseAuswahl.umbrellaCategories(Prognose.visibleCategories(quelle)).maxOfOrNull { cachedPageTime(quelle, it) } ?: 0L

    // Last state of „Wichtigste“ without network (from the saved categories).
    suspend fun cachedTopEvents(quelle: Prognose.Quelle): Prognose.Seitenliste? {
        if (quelle == Prognose.Quelle.METACULUS) return null
        val teile = app.tryfolio.engine.PrognoseAuswahl.umbrellaCategories(Prognose.visibleCategories(quelle)).mapNotNull { cachedEventPage(quelle, it) }
        if (teile.isEmpty()) return null
        return Prognose.Seitenliste(app.tryfolio.engine.PrognoseAuswahl.eventList(teile.flatMap { it.ereignisse }, System.currentTimeMillis()), null)
    }

    // Selection „Wichtigste“: the first pages of the categories except trends, sports and entertainment together, filtered
    // and ordered by volume (engine/PrognoseAuswahl). Each category goes through liste() and thus through the same
    // cache as its own chip; at most four fetches at the same time.
    suspend fun mostImportant(quelle: Prognose.Quelle, neu: Boolean = false): Prognose.Seitenliste? {
        // Metaculus: one fetch of the most popular questions instead of one per category
        if (quelle == Prognose.Quelle.METACULUS) {
            return remembered("wichtig|$quelle|${accountOf(quelle)}", 120_000L, neu) {
                fetchMetaculus(PrognoseWeitere.metaculusListUrl("", 0, 40))?.let { PrognoseWeitere.parseMetaculusList(it, 0, 40) }
            }?.let { s -> Prognose.Seitenliste(app.tryfolio.engine.PrognoseAuswahl.eventList(s.ereignisse, System.currentTimeMillis()), null, s.verborgen) }
        }
        val kategorien = app.tryfolio.engine.PrognoseAuswahl.umbrellaCategories(Prognose.visibleCategories(quelle))
        val gleichzeitig = kotlinx.coroutines.sync.Semaphore(4)
        val teile = coroutineScope { kategorien.map { k -> async { gleichzeitig.withPermit { listOfItems(quelle, k, null, neu) } } }.awaitAll() }
        if (teile.all { it == null }) return null
        return Prognose.Seitenliste(
            app.tryfolio.engine.PrognoseAuswahl.eventList(teile.filterNotNull().flatMap { it.ereignisse }, System.currentTimeMillis()), null,
        )
    }

    suspend fun suche(quelle: Prognose.Quelle, begriff: String): List<Prognose.Ereignis>? {
        val q = begriff.trim()
        if (q.length < 2) return emptyList()
        return remembered("suche|$quelle|${q.lowercase()}|${accountOf(quelle)}", 120_000L, false) {
            when (quelle) {
                Prognose.Quelle.POLYMARKET -> text(Prognose.polySearchUrl(q))?.let { Prognose.parsePolyList(it) }
                Prognose.Quelle.KALSHI -> text(Prognose.kalshiSearchUrl(q))?.let { Prognose.parseKalshiList(it).ereignisse }
                Prognose.Quelle.MANIFOLD -> text(PrognoseWeitere.manifoldSearchUrl(q))?.let { PrognoseWeitere.parseManifoldList(it) }
                Prognose.Quelle.METACULUS -> fetchMetaculus(PrognoseWeitere.metaculusListUrl("", 0, 20, q))?.let { PrognoseWeitere.parseMetaculusList(it)?.ereignisse }
            }
        }
    }

    // An event with all markets, including closed ones; at Kalshi with the rules.
    suspend fun eventOf(quelle: Prognose.Quelle, id: String, neu: Boolean = false): Prognose.Ereignis? =
        remembered("ereignis|$quelle|$id|${accountOf(quelle)}", 60_000L, neu) {
            when (quelle) {
                Prognose.Quelle.POLYMARKET -> text(Prognose.polyEventUrl(id))?.let { Prognose.parsePolyEvent(it) }
                Prognose.Quelle.KALSHI -> text(Prognose.kalshiEventUrl(id))?.let { Prognose.parseKalshiEvent(it) }
                Prognose.Quelle.MANIFOLD -> text(PrognoseWeitere.manifoldMarketUrl(id), 3_000_000)?.let { PrognoseWeitere.parseManifoldEvent(it) }
                Prognose.Quelle.METACULUS -> fetchMetaculusPost(id, neu)?.let { PrognoseWeitere.parseMetaculusEvent(it) }
            }
        }

    // A post at Metaculus including the history of the community forecast; event and history read the same text.
    private suspend fun fetchMetaculusPost(id: String, neu: Boolean = false): String? =
        PrognoseWeitere.fetchMetaculusPost(id)?.let { url -> remembered("mc-beitrag|$id|${accountOf(Prognose.Quelle.METACULUS)}", 60_000L, neu) { fetchMetaculus(url) } }

    // Trading of a Manifold market, newest first: as many pages of 1,000 until the period is covered, at most three.
    private suspend fun fetchManifoldHistory(id: String, sekunden: Long): List<Pair<Long, Double>>? {
        val ab = System.currentTimeMillis() - sekunden * 1000L
        val alle = ArrayList<Pair<Long, Double>>()
        var vor: String? = null
        var seiten = 0
        while (seiten < 3) {
            val t = text(PrognoseWeitere.manifoldTradesUrl(id, vor), 4_000_000) ?: if (seiten == 0) return null else break
            val teil = PrognoseWeitere.parseManifoldHistory(t)
            alle += teil
            seiten++
            vor = PrognoseWeitere.manifoldTradesNextCursor(t)
            if (vor == null || teil.isEmpty() || teil.first().first < ab) break
        }
        return PrognoseWeitere.thinOut(alle.filter { it.first >= ab }.distinctBy { it.first }.sortedBy { it.first })
    }

    // Topics of the events by their slug; they do not change and stay until the app ends.
    private val themen = ConcurrentHashMap<String, String>()

    // Largest bets in the period across all markets, by stake, with topic; two minutes in memory.
    // The query delivers the newest first, so it pages until the period is covered.
    suspend fun largeBets(zeit: Prognose.WettZeit = Prognose.WettZeit.TAG, neu: Boolean = false): List<Prognose.GrosseWette>? =
        remembered("gross|$zeit", 120_000L, neu) {
            val grenze = System.currentTimeMillis() - zeit.stunden * 3_600_000L
            val alle = ArrayList<Prognose.GrosseWette>()
            var cursor: String? = null
            var seiten = 0
            while (seiten < 8) {
                val t = text(Prognose.largeBetsUrl(zeit.mindestens, cursor = cursor)) ?: if (seiten == 0) return@remembered null else break
                val seite = Prognose.parseLargeBets(t)
                alle += seite
                seiten++
                cursor = Prognose.largeBetsNextCursor(t)
                if (cursor == null || seite.isEmpty() || seite.minOf { it.zeit } < grenze) break
            }
            val top = alle.filter { it.zeit >= grenze }.sortedByDescending { it.betrag }.take(150)
            loadBetTopics(top)
            top.map { it.copy(thema = themen[it.ereignis].orEmpty()) }
        }

    // Load the topics for the events of the bets, eight at a time.
    private suspend fun loadBetTopics(wetten: List<Prognose.GrosseWette>) {
        val offen = wetten.map { it.ereignis }.distinct().filter { it.isNotBlank() && !themen.containsKey(it) }
        offen.chunked(8).forEach { gruppe ->
            coroutineScope {
                gruppe.map { s ->
                    async { text(Prognose.polyEventUrl(s), 3_000_000)?.let { themen[s] = Prognose.topicOf(Prognose.polyTags(it)) } }
                }.awaitAll()
            }
        }
    }

    // Successful traders from the leaderboards for politics, economics and finance (overall and last month),
    // six hours in memory (since 5.92).
    suspend fun proTraders(neu: Boolean = false): Map<String, app.tryfolio.engine.Wettprofis.Profi>? =
        remembered("profis", 6 * 3_600_000L, neu) {
            val plaetze = coroutineScope {
                app.tryfolio.engine.Wettprofis.KATEGORIEN.flatMap { k ->
                    app.tryfolio.engine.Wettprofis.ZEITEN.map { z ->
                        async { text(Prognose.leaderboardUrl(k, z), 2_000_000)?.let { Prognose.parseLeaderboard(it, k, z) } }
                    }
                }.awaitAll()
            }
            if (plaetze.all { it == null }) null else app.tryfolio.engine.Wettprofis.proTraders(plaetze.filterNotNull().flatten())
        }

    // Notable bets of successful traders in the period: their latest purchases (one query per trader, the 30
    // best) and their bets among the large bets; ten minutes in memory (since 5.92).
    suspend fun unusualBets(zeit: Prognose.WettZeit, neu: Boolean = false): List<app.tryfolio.engine.Wettprofis.Auffaellig>? =
        remembered("auffaellig|$zeit", 600_000L, neu) {
            val profis = proTraders() ?: return@remembered null
            val ab = System.currentTimeMillis() - zeit.stunden * 3_600_000L
            val auswahl = profis.values.sortedWith(compareBy<app.tryfolio.engine.Wettprofis.Profi> { it.rang }.thenByDescending { it.gewinn }).take(30)
            val gleichzeitig = kotlinx.coroutines.sync.Semaphore(4)
            val eigene = coroutineScope {
                auswahl.map { p ->
                    async {
                        gleichzeitig.withPermit {
                            Prognose.traderTradesUrl(p.wallet)?.let { url -> text(url, 3_000_000)?.let { Prognose.parseLargeBets(it) } }.orEmpty()
                        }
                    }
                }.awaitAll().flatten()
            }
            val gross = largeBets(zeit).orEmpty().filter { it.wallet.lowercase() in profis }
            val alle = (eigene + gross).filter { it.zeit >= ab && it.kauf }
                .distinctBy { Triple(it.wallet.lowercase(), it.zeit, it.betrag) }
            loadBetTopics(alle)
            app.tryfolio.engine.Wettprofis.isNotable(alle.map { it.copy(thema = themen[it.ereignis].orEmpty()) }, profis, ab).take(60)
        }

    // Own positions at Polymarket for the public address, one minute in memory; null without response.
    suspend fun realPositions(adresse: String, neu: Boolean = false): List<Prognose.EchtePosition>? {
        val offen = Prognose.positionsUrl(adresse) ?: return null
        val einloesbar = Prognose.positionsUrl(adresse, "REDEEMABLE") ?: return null
        return remembered("echt|${adresse.lowercase()}", 60_000L, neu) {
            text(offen, 3_000_000)?.let { Prognose.parsePositions(it) }?.let { o -> o + text(einloesbar, 3_000_000)?.let { Prognose.parsePositions(it) }.orEmpty() }
        }
    }

    // The largest bets of a Polymarket event from 1,000 dollars.
    suspend fun largeBets(nummer: String): List<Prognose.GrosseWette>? = remembered("gross|$nummer", 120_000L, false) {
        text(Prognose.largeBetsUrl(1_000, nummer))?.let { t -> Prognose.parseLargeBets(t).sortedByDescending { it.betrag }.take(10) }
    }

    // A single market with current price and resolution status (without cache).
    suspend fun marketOf(quelle: Prognose.Quelle, id: String): Prognose.Markt? = when (quelle) {
        Prognose.Quelle.POLYMARKET -> text(Prognose.polyMarketUrl(id), 2_000_000)?.let { Prognose.parsePolyMarket(it) }
        Prognose.Quelle.KALSHI -> text(Prognose.kalshiMarketUrl(id), 2_000_000)?.let { Prognose.parseKalshiMarket(it) }
        Prognose.Quelle.MANIFOLD -> text(PrognoseWeitere.manifoldMarketUrl(id), 3_000_000)?.let { PrognoseWeitere.parseManifoldMarket(it) }
        // No practice bets on Metaculus, so no single price
        Prognose.Quelle.METACULUS -> null
    }

    // Price history of the side bet on from purchase to closing or until now, for „Meine Wetten“.
    // Up to two days in 10-minute steps, up to two weeks hourly, otherwise daily; ten minutes in memory.
    suspend fun betPriceHistory(w: app.tryfolio.data.Wette, jetzt: Long = System.currentTimeMillis()): List<Pair<Long, Double>> {
        val bis = (if (w.offen || w.geschlossen == 0L) jetzt else w.geschlossen) / 1000
        val von = w.eroeffnet / 1000 - 3600
        val spanne = bis - von
        return remembered("wett|${w.id}|${bis / 600}", 600_000L, false) {
            when (runCatching { Prognose.Quelle.valueOf(w.quelle) }.getOrNull()) {
                Prognose.Quelle.POLYMARKET -> if (w.token.isBlank()) null else {
                    // Polymarket rejects sections longer than about 15 days („interval is too long“): fetch longer periods
                    // in pieces of 14 days and assemble them
                    val fid = if (spanne <= 2 * 86_400L) 10 else if (spanne <= 60 * 86_400L) 60 else 1440
                    val stuecke = generateSequence(von) { it + POLY_ABSCHNITT }.takeWhile { it < bis }.toList()
                    val teile = kotlinx.coroutines.coroutineScope {
                        stuecke.map { a ->
                            async {
                                text(Prognose.polyHistoryBetweenUrl(w.token, a, minOf(a + POLY_ABSCHNITT, bis), fid), 3_000_000)
                                    ?.let { Prognose.parsePolyHistory(it) }
                            }
                        }.awaitAll()
                    }
                    // If a piece is missing, remember nothing (otherwise a gap would sit in the cache for ten minutes)
                    if (teile.any { it == null }) null else teile.filterNotNull().flatten().distinctBy { it.first }.sortedBy { it.first }
                }
                Prognose.Quelle.KALSHI -> if (w.serie.isBlank()) null else {
                    val min = if (spanne <= 14 * 86_400L) 60 else 1440
                    text(Prognose.kalshiHistoryUrl(w.serie, w.markt, von, bis, min), 3_000_000)?.let { Prognose.parseKalshiHistory(it) }
                        ?.let { l -> if (w.seite == 0) l else l.map { it.first to 1.0 - it.second } }
                }
                // No practice bets on these sources
                Prognose.Quelle.MANIFOLD, Prognose.Quelle.METACULUS, null -> null
            }
        } ?: emptyList()
    }

    // History of the probability of a side (0 = first side) in bereich; time in milliseconds.
    suspend fun historyOf(markt: Prognose.Markt, seite: Int, bereich: Prognose.Bereich): List<Pair<Long, Double>> =
        remembered("verlauf|${markt.quelle}|${markt.id}|$seite|$bereich|${accountOf(markt.quelle)}", 600_000L, false) {
            when (markt.quelle) {
                Prognose.Quelle.POLYMARKET -> {
                    val token = markt.seiten.getOrNull(seite)?.token.orEmpty()
                    if (token.isBlank()) null else text(Prognose.polyHistoryUrl(token, bereich), 3_000_000)?.let { Prognose.parsePolyHistory(it) }
                }
                Prognose.Quelle.KALSHI -> {
                    val bis = System.currentTimeMillis() / 1000
                    val von = bis - bereich.sekunden
                    text(Prognose.kalshiHistoryUrl(markt.serie, markt.id, von, bis, bereich.kalshiMinuten), 3_000_000)
                        ?.let { Prognose.parseKalshiHistory(it) }
                        ?.let { liste -> if (seite == 0) liste else liste.map { it.first to 1.0 - it.second } }
                }
                Prognose.Quelle.MANIFOLD -> fetchManifoldHistory(markt.id, bereich.sekunden)
                // serie: number of the post the question belongs to
                Prognose.Quelle.METACULUS -> fetchMetaculusPost(markt.serie)?.let { t ->
                    val ab = System.currentTimeMillis() - bereich.sekunden * 1000L
                    PrognoseWeitere.thinOut(PrognoseWeitere.parseMetaculusHistory(t, markt.id).filter { it.first >= ab })
                }
            }
        } ?: emptyList()
}

// Longest section per fetch of the Polymarket price history in seconds.
private const val POLY_ABSCHNITT = 14 * 86_400L
