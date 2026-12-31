package app.tryfolio

import app.tryfolio.data.Lang
import app.tryfolio.engine.KonfliktArtikel
import app.tryfolio.engine.KonfliktWiki
import app.tryfolio.market.AbrufAblage
import app.tryfolio.market.Browserkennung
import app.tryfolio.market.MarketApi
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// Live fetch of ongoing conflicts directly from the permitted Wikipedia HTML pages (/wiki/...):
// Chrome user agent, 2 s pause between requests, 24 h cache on the device, fully fault-tolerant
// (when offline/on error the existing UCDP view stays untouched).

private val konfliktWikiJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val konfliktWikiSperre = Mutex()
private val konfliktWikiStand = ConcurrentHashMap<String, KonfliktWiki.Stand>()
private val konfliktWikiFehlerAm = ConcurrentHashMap<String, Long>()
private var konfliktWikiLetzterAbruf = 0L
private const val KONFLIKT_WIKI_FEHLER_PAUSE_MS = 3_600_000L

private fun AppState.conflictWikiFile(sprache: String): SichereDatei =
    SichereDatei(File(File(store.ordner, "risiken").apply { mkdirs() }, "konflikte-wiki-$sprache.json"))

// Immediately known stored state without I/O (for a stutter-free first build)
internal fun AppState.knownConflictWiki(deutsch: Boolean = settingsFlow.value.sprache == Lang.DE): KonfliktWiki.Stand? =
    konfliktWikiStand[if (deutsch) "de" else "en"] ?: konfliktWikiStand["en"]

private suspend fun fetchWithPause(api: MarketApi, url: String): String? {
    val jetzt = System.currentTimeMillis()
    val warte = konfliktWikiLetzterAbruf + KonfliktWiki.PAUSE_MS - jetzt
    if (warte > 0) delay(warte)
    konfliktWikiLetzterAbruf = System.currentTimeMillis()
    val kopf = mapOf(
        "User-Agent" to Browserkennung.windows(),
        "Accept" to "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8",
    )
    return runCatching { api.buildRequest(url, kopf, max = 4_000_000).takeIf { it.ok }?.text }
        .onFailure { if (it is CancellationException) throw it }
        .getOrNull()
}

// Loads the ongoing conflicts from Wikipedia (24 h cache). When offline/on error the last stored
// state or null is returned; the existing UCDP view always stays untouched.
internal suspend fun AppState.liveConflictWiki(deutsch: Boolean = settingsFlow.value.sprache == Lang.DE): KonfliktWiki.Stand? {
    val sprache = if (deutsch) "de" else "en"
    val jetzt = System.currentTimeMillis()
    return konfliktWikiSperre.withLock {
        val speicher = konfliktWikiStand[sprache]
        if (speicher != null && jetzt >= speicher.abgerufen && jetzt - speicher.abgerufen < KonfliktWiki.GUELTIG_MS) {
            return@withLock speicher
        }
        val datei = conflictWikiFile(sprache)
        val alt = speicher ?: withContext(Dispatchers.IO) {
            runCatching { datei.readFrom().toString(Charsets.UTF_8) }.getOrNull()
        }?.let { text ->
            runCatching { konfliktWikiJson.decodeFromString(KonfliktWiki.Stand.serializer(), text) }.getOrNull()
        }
        if (alt != null) {
            konfliktWikiStand[sprache] = alt
            if (jetzt >= alt.abgerufen && jetzt - alt.abgerufen < KonfliktWiki.GUELTIG_MS) {
                return@withLock alt
            }
        }
        if (jetzt - (konfliktWikiFehlerAm[sprache] ?: 0L) < KONFLIKT_WIKI_FEHLER_PAUSE_MS) {
            return@withLock alt
        }

        val api = MarketApi()
        // English is the most comprehensive structured list; with German first the de list, on gaps/error the en list (with a 2 s pause)
        var neu: KonfliktWiki.Stand? = null
        if (deutsch) {
            val deHtml = fetchWithPause(api, KonfliktWiki.DE_LISTE_URL)
            neu = deHtml?.let { withContext(Dispatchers.Default) { KonfliktWiki.parseConflictPage(it, "de", jetzt) } }
        }
        if (neu == null || neu.eintraege.isEmpty()) {
            val enHtml = fetchWithPause(api, KonfliktWiki.EN_LISTE_URL)
            neu = enHtml?.let { withContext(Dispatchers.Default) { KonfliktWiki.parseConflictPage(it, "en", jetzt) } }
        }

        if (neu == null || neu.eintraege.isEmpty()) {
            konfliktWikiFehlerAm[sprache] = jetzt
            return@withLock alt
        }
        konfliktWikiStand[sprache] = neu
        withContext(Dispatchers.IO) {
            runCatching { datei.writeOut(konfliktWikiJson.encodeToString(KonfliktWiki.Stand.serializer(), neu).toByteArray(Charsets.UTF_8)) }
        }
        neu
    }
}

// ------------------------------------------------------------ [0.85] Article and introduction for a conflict
// Only via the MediaWiki API (action=query): a link is only created once the API confirms the article. German first, English
// if the API reports the German one as missing. New conflicts: hit in the list of ongoing conflicts, otherwise at most two
// searches. Fetched only when the conflict sheet is opened, same spacing (2 s) and same lock as the list fetch, result
// 24 hours on the device. Without a response (no network, block) nothing is stored and the fixed link applies.

private val konfliktArtikelListe = MapSerializer(serializer<String>(), KonfliktArtikel.Ergebnis.serializer())
private val konfliktArtikelFehlerAm = ConcurrentHashMap<String, Long>()
private const val KONFLIKT_ARTIKEL_FEHLER_PAUSE_MS = 600_000L
@Volatile private var konfliktArtikelGelesen = false
private var konfliktArtikelSuchen = 0

private fun AppState.conflictArticleFile(): SichereDatei =
    SichereDatei(File(File(store.ordner, "risiken").apply { mkdirs() }, "konflikte-artikel.json"))

private suspend fun keepRequestSpacing() {
    val warte = konfliktWikiLetzterAbruf + KonfliktWiki.PAUSE_MS - System.currentTimeMillis()
    if (warte > 0) delay(warte)
    konfliktWikiLetzterAbruf = System.currentTimeMillis()
}

private suspend fun checkArticle(hole: suspend (String) -> String?, sprache: String, titel: String): KonfliktArtikel.Pruefung =
    KonfliktArtikel.qualityCheck(sprache, hole(KonfliktArtikel.articleTitleUrl(sprache, titel))?.let { KonfliktArtikel.parsePages(it) })

// Curated conflicts: check the maintained titles at runtime, English only if the German one is missing
private suspend fun chooseCurated(hole: suspend (String) -> String?, schluessel: String, deutsch: Boolean): KonfliktArtikel.Wahl {
    val deTitel = KonfliktWiki.curatedDe(schluessel)
    val enTitel = KonfliktWiki.curatedEn(schluessel)
    suspend fun de() = if (deTitel == null) KonfliktArtikel.Pruefung(KonfliktArtikel.Stand.FEHLT) else checkArticle(hole, "de", deTitel)
    suspend fun en() = if (enTitel == null) KonfliktArtikel.Pruefung(KonfliktArtikel.Stand.FEHLT) else checkArticle(hole, "en", enTitel)
    val erste = if (deutsch) de() else en()
    val zweite = if (erste.stand == KonfliktArtikel.Stand.FEHLT) (if (deutsch) en() else de()) else null
    return if (deutsch) KonfliktArtikel.chooseValue(true, erste, zweite) else KonfliktArtikel.chooseValue(false, zweite, erste)
}

// New conflicts: hit in the list (without search) or search in the English Wikipedia; the German article comes via the language link
private suspend fun chooseNewArticle(
    hole: suspend (String) -> String?, schluessel: String, deutsch: Boolean, liste: List<KonfliktWiki.Eintrag>,
): KonfliktArtikel.Wahl {
    val zerlegt = KonfliktArtikel.decomposeKey(schluessel)
    var sprache = ""
    var seite: KonfliktArtikel.Seite? = null
    val eintrag = KonfliktArtikel.bestConflictEntry(schluessel, liste)
    val eintragTitel = eintrag?.let { KonfliktArtikel.titleFromUrl(it.url) }
    if (eintrag != null && eintragTitel != null) {
        val antwort = hole(KonfliktArtikel.articleTitleUrl(eintrag.sprache, eintragTitel)) ?: return KonfliktArtikel.Wahl(null, false)
        val s = KonfliktArtikel.parsePages(antwort)?.firstOrNull() ?: return KonfliktArtikel.Wahl(null, false)
        if (s.vorhanden && !s.mehrdeutig && KonfliktArtikel.scoreArticleMatch(zerlegt, s.titel, s.auszug) != null) { sprache = eintrag.sprache; seite = s }
    }
    if (seite == null) {
        for (q in KonfliktArtikel.searchTerms(schluessel)) {
            if (konfliktArtikelSuchen >= KonfliktArtikel.MAX_SUCHEN) return KonfliktArtikel.Wahl(null, false)
            konfliktArtikelSuchen++
            val antwort = hole(KonfliktArtikel.urlForSearch(q)) ?: return KonfliktArtikel.Wahl(null, false)
            val treffer = KonfliktArtikel.parsePages(antwort) ?: return KonfliktArtikel.Wahl(null, false)
            val b = KonfliktArtikel.bestPageMatch(schluessel, treffer)
            if (b != null) { sprache = "en"; seite = b; break }
        }
    }
    val gefunden = seite ?: return KonfliktArtikel.Wahl(null, true)
    val eigener = KonfliktArtikel.Pruefung(KonfliktArtikel.Stand.DA, KonfliktArtikel.articleFrom(sprache, gefunden))
    if (sprache == "de") return KonfliktArtikel.chooseValue(deutsch, eigener, null)
    val deP = if (!deutsch) null
    else gefunden.deTitel?.let { checkArticle(hole, "de", it) } ?: KonfliktArtikel.Pruefung(KonfliktArtikel.Stand.FEHLT)
    return KonfliktArtikel.chooseValue(deutsch, deP, eigener)
}

// Confirmed article with introduction for a UCDP conflict ("SeiteA|SeiteB"); null without confirmation or response
internal suspend fun AppState.conflictArticle(schluessel: String, deutsch: Boolean = settingsFlow.value.sprache == Lang.DE): KonfliktArtikel.Artikel? {
    KonfliktArtikel.remembered(schluessel, deutsch)?.let { return it.artikel }
    return konfliktWikiSperre.withLock {
        KonfliktArtikel.remembered(schluessel, deutsch)?.let { return@withLock it.artikel }
        if (!konfliktArtikelGelesen) {
            val text = withContext(Dispatchers.IO) { runCatching { conflictArticleFile().readFrom().toString(Charsets.UTF_8) }.getOrNull() }
            text?.let { runCatching { konfliktWikiJson.decodeFromString(konfliktArtikelListe, it) }.getOrNull() }?.let { KonfliktArtikel.readIn(it) }
            konfliktArtikelGelesen = true
            KonfliktArtikel.remembered(schluessel, deutsch)?.let { return@withLock it.artikel }
        }
        val fehlerSchluessel = (if (deutsch) "de|" else "en|") + schluessel
        if (System.currentTimeMillis() - (konfliktArtikelFehlerAm[fehlerSchluessel] ?: 0L) < KONFLIKT_ARTIKEL_FEHLER_PAUSE_MS) return@withLock null
        if (AbrufAblage.isBlocked(MarketApi.WIKI_SPERRE)) return@withLock null
        val api = MarketApi()
        var gedrosselt = false
        val hole: suspend (String) -> String? = { url ->
            if (gedrosselt || AbrufAblage.isBlocked(MarketApi.WIKI_SPERRE)) null
            else {
                keepRequestSpacing()
                api.fetchWiki(url) { gedrosselt = true }
            }
        }
        val liste = knownConflictWiki(deutsch)?.eintraege.orEmpty()
        val wahl = runCatching {
            if (KonfliktWiki.hasCuratedLink(schluessel)) chooseCurated(hole, schluessel, deutsch)
            else chooseNewArticle(hole, schluessel, deutsch, liste)
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        if (wahl == null || !wahl.endgueltig) {
            konfliktArtikelFehlerAm[fehlerSchluessel] = System.currentTimeMillis()
            return@withLock wahl?.artikel
        }
        KonfliktArtikel.rememberIt(schluessel, deutsch, wahl.artikel)
        val bytes = konfliktWikiJson.encodeToString(konfliktArtikelListe, KonfliktArtikel.cacheSnapshot()).toByteArray(Charsets.UTF_8)
        withContext(Dispatchers.IO) { runCatching { conflictArticleFile().writeOut(bytes) } }
        wahl.artikel
    }
}

// Address for tapping "Artikel auf Wikipedia" outside the conflict sheet: confirmed article, otherwise the fixed link.
// Curated conflicts open immediately; for new ones the search lasts at most 8 seconds.
internal suspend fun AppState.conflictLink(schluessel: String, deutsch: Boolean): String {
    val fest = KonfliktWiki.wikiLink(schluessel, deutsch)
    KonfliktArtikel.remembered(schluessel, deutsch)?.let { return it.artikel?.url ?: fest }
    if (KonfliktWiki.hasCuratedLink(schluessel)) return fest
    return withTimeoutOrNull(8_000L) { conflictArticle(schluessel, deutsch) }?.url ?: fest
}

// [0.88] Tap on a row of the list "Weitere Konflikte". A row of the German list without a German article (red link or text
// without a link) gets the English article that the search in the English Wikipedia confirms (title names a conflict and all
// distinguishing words of the row); otherwise the English search page. Everything else opens the row's address. Result 24 hours
// on the device, without a response (no network, block) the row's address applies and nothing is remembered.
internal suspend fun AppState.conflictEntryLink(e: KonfliktWiki.Eintrag, listeUrl: String): String {
    val fest = e.url.ifBlank { listeUrl }
    if (!KonfliktWiki.hasNoArticleLink(e)) return fest
    val schluessel = "liste|" + e.name
    val suche = KonfliktWiki.englishSearchUrl(e.name)
    KonfliktArtikel.remembered(schluessel, true)?.let { return it.artikel?.url ?: suche }
    return withTimeoutOrNull(15_000L) {
        konfliktWikiSperre.withLock {
            KonfliktArtikel.remembered(schluessel, true)?.let { return@withLock it.artikel?.url ?: suche }
            if (!konfliktArtikelGelesen) {
                val text = withContext(Dispatchers.IO) { runCatching { conflictArticleFile().readFrom().toString(Charsets.UTF_8) }.getOrNull() }
                text?.let { runCatching { konfliktWikiJson.decodeFromString(konfliktArtikelListe, it) }.getOrNull() }?.let { KonfliktArtikel.readIn(it) }
                konfliktArtikelGelesen = true
                KonfliktArtikel.remembered(schluessel, true)?.let { return@withLock it.artikel?.url ?: suche }
            }
            if (AbrufAblage.isBlocked(MarketApi.WIKI_SPERRE)) return@withLock fest
            val api = MarketApi()
            var gedrosselt = false
            val hole: suspend (String) -> String? = { url ->
                if (gedrosselt || AbrufAblage.isBlocked(MarketApi.WIKI_SPERRE)) null
                else {
                    keepRequestSpacing()
                    api.fetchWiki(url) { gedrosselt = true }
                }
            }
            val wahl = runCatching {
                app.tryfolio.market.WikiRueckfall.chooseValue(app.tryfolio.market.WikiRueckfall.seriesOf(true)) { l ->
                    if (l == "de") {
                        val p = checkArticle(hole, "de", KonfliktArtikel.titleFromUrl(e.url) ?: e.name)
                        when (p.stand) {
                            KonfliktArtikel.Stand.DA -> p.artikel?.let { app.tryfolio.market.WikiRueckfall.Versuch.da(it) } ?: app.tryfolio.market.WikiRueckfall.Versuch.fehlt
                            KonfliktArtikel.Stand.FEHLT -> app.tryfolio.market.WikiRueckfall.Versuch.fehlt
                            KonfliktArtikel.Stand.UNBEKANNT -> app.tryfolio.market.WikiRueckfall.Versuch.unbekannt
                        }
                    } else {
                        // Without a distinguishing word (only "Konflikt") no search makes sense
                        val seiten = if (KonfliktArtikel.coreListWords(e.name).isEmpty()) emptyList()
                        else hole(KonfliktArtikel.urlForSearch(KonfliktArtikel.listSearchTerm(e.name)))?.let { KonfliktArtikel.parsePages(it) }
                        if (seiten == null) app.tryfolio.market.WikiRueckfall.Versuch.unbekannt
                        else KonfliktArtikel.bestListMatch(e.name, seiten)
                            ?.let { app.tryfolio.market.WikiRueckfall.Versuch.da(KonfliktArtikel.articleFrom("en", it)) }
                            ?: app.tryfolio.market.WikiRueckfall.Versuch.fehlt
                    }
                }
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            when (wahl) {
                is app.tryfolio.market.WikiRueckfall.Wahl.Gefunden -> {
                    KonfliktArtikel.rememberIt(schluessel, true, wahl.wert)
                    saveConflictArticles()
                    wahl.wert.url
                }
                is app.tryfolio.market.WikiRueckfall.Wahl.Nichts -> {
                    KonfliktArtikel.rememberIt(schluessel, true, null)
                    saveConflictArticles()
                    suche
                }
                else -> fest
            }
        }
    } ?: fest
}

private suspend fun AppState.saveConflictArticles() {
    val bytes = konfliktWikiJson.encodeToString(konfliktArtikelListe, KonfliktArtikel.cacheSnapshot()).toByteArray(Charsets.UTF_8)
    withContext(Dispatchers.IO) { runCatching { conflictArticleFile().writeOut(bytes) } }
}
