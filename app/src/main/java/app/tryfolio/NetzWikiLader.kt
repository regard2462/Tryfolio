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

// [0.80] Wikipedia und Wikidata zu einem Knoten des Netzes (Regeln der Zuordnung in market/NetzWiki.kt). Ergebnis je Knoten,
// Sprache und Firmen des Mandats 30 Tage auf dem Geraet in netz_wiki.json, auch "kein eindeutiger Eintrag"; ein Fehlschlag
// (kein Netz) wird nicht gespeichert. Urheber und Lizenz des Bilds stehen im Profil (Abfrage bei Commons, gedrosselt).

@Serializable
private class NetzWikiEintrag(val z: Long = 0L, val p: NetzWiki.Profil? = null)

private val netzWikiJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
private val netzWikiListe = MapSerializer(serializer<String>(), NetzWikiEintrag.serializer())
private val netzWikiSperre = Mutex()
private val netzWikiStand = java.util.concurrent.ConcurrentHashMap<String, NetzWikiEintrag>()
private const val NETZ_WIKI_TAGE_MS = 30L * 86_400_000L
private const val NETZ_WIKI_MAX = 300

private fun AppState.netzWikiDatei(): SichereDatei = SichereDatei(File(File(store.ordner, "globus").apply { mkdirs() }, "netz_wiki.json"))

// Commons: Lizenzabfragen der Bilder hoechstens zwei je Sekunde, nacheinander (API:Etiquette: Abrufe in Reihe, nicht parallel)
private val commonsSperre = Mutex()
private var commonsLetzter = 0L
private const val COMMONS_ABSTAND_MS = 500L

// Abruf mit Antworttext oder null; HTML statt Daten (Sperrseiten) zaehlt als Fehlschlag
internal suspend fun MarketApi.wikiHolen(url: String, bei429: () -> Unit = {}): String? {
    if (url.startsWith("https://commons.wikimedia.org/")) commonsSperre.withLock {
        val warte = commonsLetzter + COMMONS_ABSTAND_MS - System.currentTimeMillis()
        if (warte > 0) delay(warte)
        commonsLetzter = System.currentTimeMillis()
    }
    return runCatching { anfrage(url, mapOf("Accept" to "application/json"), max = 4_000_000).also { if (it.code == 429) bei429() }.takeIf { it.ok }?.text }.getOrNull()
        ?.takeIf { !Abrufgedaechtnis.htmlStattDaten(it) }
}

suspend fun AppState.netzProfil(k: Netz.Knoten, graph: Netz.Graph): NetzWiki.Profil? {
    if (k.typ != Netz.Typ.FIRMA && k.typ != Netz.Typ.PERSON) return null
    val sprache = if (settingsFlow.value.sprache == Lang.DE) "de" else "en"
    val firmen = if (k.typ == Netz.Typ.PERSON) graph.kanten(k.id).filter { it.art == Netz.Art.MANDAT }.map { it.andere(k.id) }.distinct().sorted().joinToString(",") else ""
    val schluessel = "$sprache|${k.id}|$firmen"
    val jetzt = System.currentTimeMillis()
    return netzWikiSperre.withLock {
        if (netzWikiStand.isEmpty()) {
            val g = withContext(Dispatchers.IO) { runCatching { netzWikiDatei().lesen().toString(Charsets.UTF_8) }.getOrNull() }
            g?.let { runCatching { netzWikiJson.decodeFromString(netzWikiListe, it) }.getOrNull() }?.let { netzWikiStand.putAll(it) }
        }
        // Ein gespeichertes Bild ohne gepruefte Lizenz (alter Stand, Commons nicht erreichbar) zaehlt nicht: neu laden
        netzWikiStand[schluessel]?.takeIf { jetzt - it.z < NETZ_WIKI_TAGE_MS && it.p?.bildOffen() != true }?.let { return@withLock it.p }
        val api = MarketApi()
        val isin = k.symbol?.let { runCatching { isinFor(it) }.getOrNull() }?.takeIf { it.length == 12 }
        val ergebnis = runCatching {
            NetzWiki.laden(k, graph, isin, sprache, { java.net.URLEncoder.encode(it, "UTF-8") }, { AbrufAblage.gesperrt(MarketApi.WIKI_SPERRE) }) { api.wikiHolen(it) }
        }
        if (ergebnis.isFailure) return@withLock null
        netzWikiStand[schluessel] = NetzWikiEintrag(jetzt, ergebnis.getOrNull())
        if (netzWikiStand.size > NETZ_WIKI_MAX) netzWikiStand.entries.sortedBy { it.value.z }.take(netzWikiStand.size - NETZ_WIKI_MAX).forEach { netzWikiStand.remove(it.key) }
        withContext(Dispatchers.IO) { runCatching { netzWikiDatei().schreiben(netzWikiJson.encodeToString(netzWikiListe, netzWikiStand.toMap()).toByteArray()) } }
        ergebnis.getOrNull()
    }
}

// Lateinischer Name zu einem Knoten, dessen Name in anderer Schrift steht und keine Umschrift hat: Beschriftung des Wikidata-Eintrags
// ueber die Kennung (LEI, CIK, Wikidata). Ohne eindeutigen Eintrag oder ohne Netz null.
internal suspend fun AppState.netzLateinName(k: Netz.Knoten, api: MarketApi): String? {
    val sprache = if (settingsFlow.value.sprache == Lang.DE) "de" else "en"
    return runCatching { NetzWiki.lateinName(k, sprache) { api.wikiHolen(it) } }.getOrNull()
}
