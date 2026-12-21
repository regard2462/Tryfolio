package app.tryfolio

import app.tryfolio.data.Lang
import app.tryfolio.engine.Abrufgedaechtnis
import app.tryfolio.engine.Netz
import app.tryfolio.market.AbrufAblage
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NetzWiki
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import java.io.File

// [0.80] Wikipedia and Wikidata for a node of the network (rules of assignment in market/NetzWiki.kt). Result per node,
// language and companies of the mandate 30 days on the device in netz_wiki.json, also "no unambiguous entry"; a failure
// (no network) is not stored. Author and license of the image are in the profile (query at Commons, throttled).

@Serializable
private class NetzWikiEintrag(val z: Long = 0L, val p: NetzWiki.Profil? = null)

private val netzWikiJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
private val netzWikiListe = MapSerializer(serializer<String>(), NetzWikiEintrag.serializer())
private val netzWikiSperre = Mutex()
private val netzWikiStand = java.util.concurrent.ConcurrentHashMap<String, NetzWikiEintrag>()
private const val NETZ_WIKI_TAGE_MS = 30L * 86_400_000L
private const val NETZ_WIKI_MAX = 300

private fun AppState.networkWikiFile(): SichereDatei = SichereDatei(File(File(store.ordner, "globus").apply { mkdirs() }, "netz_wiki.json"))

// Commons: license queries of the images at most two per second, in succession (API:Etiquette: fetches in series, not in parallel)
private val commonsSperre = Mutex()
private var commonsLetzter = 0L
private const val COMMONS_ABSTAND_MS = 500L

// Fetch with response text or null; HTML instead of data (block pages) counts as a failure
internal suspend fun MarketApi.fetchWiki(url: String, bei429: () -> Unit = {}): String? {
    if (url.startsWith("https://commons.wikimedia.org/")) commonsSperre.withLock {
        val warte = commonsLetzter + COMMONS_ABSTAND_MS - System.currentTimeMillis()
        if (warte > 0) delay(warte)
        commonsLetzter = System.currentTimeMillis()
    }
    return runCatching { buildRequest(url, mapOf("Accept" to "application/json"), max = 4_000_000).also { if (it.code == 429) bei429() }.takeIf { it.ok }?.text }.getOrNull()
        ?.takeIf { !Abrufgedaechtnis.isHtmlInsteadOfData(it) }
}

suspend fun AppState.networkProfile(k: Netz.Knoten, graph: Netz.Graph): NetzWiki.Profil? {
    if (k.typ != Netz.Typ.FIRMA && k.typ != Netz.Typ.PERSON) return null
    val sprache = if (settingsFlow.value.sprache == Lang.DE) "de" else "en"
    val firmen = if (k.typ == Netz.Typ.PERSON) graph.edgesOf(k.id).filter { it.art == Netz.Art.MANDAT }.map { it.oppositeEnd(k.id) }.distinct().sorted().joinToString(",") else ""
    val schluessel = "$sprache|${k.id}|$firmen"
    val jetzt = System.currentTimeMillis()
    return netzWikiSperre.withLock {
        if (netzWikiStand.isEmpty()) {
            val g = withContext(Dispatchers.IO) { runCatching { networkWikiFile().readFrom().toString(Charsets.UTF_8) }.getOrNull() }
            g?.let { runCatching { netzWikiJson.decodeFromString(netzWikiListe, it) }.getOrNull() }?.let { netzWikiStand.putAll(it) }
        }
        // A stored image without a checked license (old state, Commons not reachable) does not count: load anew
        netzWikiStand[schluessel]?.takeIf { jetzt - it.z < NETZ_WIKI_TAGE_MS && it.p?.isImagePending() != true }?.let { return@withLock it.p }
        val api = MarketApi()
        val isin = k.symbol?.let { runCatching { isinFor(it) }.getOrNull() }?.takeIf { it.length == 12 }
        val ergebnis = runCatching {
            NetzWiki.loadFrom(k, graph, isin, sprache, { java.net.URLEncoder.encode(it, "UTF-8") }, { AbrufAblage.isBlocked(MarketApi.WIKI_SPERRE) }) { api.fetchWiki(it) }
        }
        if (ergebnis.isFailure) return@withLock null
        netzWikiStand[schluessel] = NetzWikiEintrag(jetzt, ergebnis.getOrNull())
        if (netzWikiStand.size > NETZ_WIKI_MAX) netzWikiStand.entries.sortedBy { it.value.z }.take(netzWikiStand.size - NETZ_WIKI_MAX).forEach { netzWikiStand.remove(it.key) }
        withContext(Dispatchers.IO) { runCatching { networkWikiFile().writeOut(netzWikiJson.encodeToString(netzWikiListe, netzWikiStand.toMap()).toByteArray()) } }
        ergebnis.getOrNull()
    }
}

// Latin name for a node whose name is in another script and has no transliteration: label of the Wikidata entry
// via the identifier (LEI, CIK, Wikidata). Without an unambiguous entry or without network null.
internal suspend fun AppState.networkLatinName(k: Netz.Knoten, api: MarketApi): String? {
    val sprache = if (settingsFlow.value.sprache == Lang.DE) "de" else "en"
    return runCatching { NetzWiki.latinName(k, sprache) { api.fetchWiki(it) } }.getOrNull()
}
