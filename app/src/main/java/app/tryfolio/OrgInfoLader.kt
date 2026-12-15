package app.tryfolio

import app.tryfolio.data.Lang
import app.tryfolio.market.AbrufAblage
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NetzWiki
import app.tryfolio.market.OrgInfo
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import java.io.File

// [0.81] Wikipedia-Kurzfassung zu einem Kasten der Organigramme (Regeln der Zuordnung in market/OrgInfo.kt). Abruf erst beim Antippen,
// Ergebnis je Kasten und Sprache sieben Tage auf dem Geraet in org_info.json, auch "kein eindeutiger Artikel". Ein Fehlschlag (kein
// Netz, Wikipedia drosselt mit 429) wird nicht gespeichert; danach gibt es bis zur Freigabe keinen weiteren Abruf.

// profil: null = kein eindeutiger Artikel; spaeter: Abruf misslungen oder gedrosselt, spaeter erneut versuchen
class OrgInfoAntwort(val profil: NetzWiki.Profil?, val spaeter: Boolean)

@Serializable
private class OrgInfoEintrag(val z: Long = 0L, val p: NetzWiki.Profil? = null)

private val orgInfoJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
private val orgInfoListe = MapSerializer(serializer<String>(), OrgInfoEintrag.serializer())
private val orgInfoSperre = Mutex()
private val orgInfoStand = java.util.concurrent.ConcurrentHashMap<String, OrgInfoEintrag>()
private const val ORG_INFO_TAGE_MS = 7L * 86_400_000L
private const val ORG_INFO_MAX = 300

private fun AppState.orgInfoDatei(): SichereDatei = SichereDatei(File(File(store.ordner, "globus").apply { mkdirs() }, "org_info.json"))

suspend fun AppState.orgInfo(a: OrgInfo.Anfrage): OrgInfoAntwort {
    val sprache = if (settingsFlow.value.sprache == Lang.DE) "de" else "en"
    val schluessel = a.schluessel(sprache)
    val jetzt = System.currentTimeMillis()
    return orgInfoSperre.withLock {
        if (orgInfoStand.isEmpty()) {
            val g = withContext(Dispatchers.IO) { runCatching { orgInfoDatei().lesen().toString(Charsets.UTF_8) }.getOrNull() }
            g?.let { runCatching { orgInfoJson.decodeFromString(orgInfoListe, it) }.getOrNull() }?.let { orgInfoStand.putAll(it) }
        }
        // Ein gespeichertes Bild ohne gepruefte Lizenz (Commons nicht erreichbar) zaehlt nicht: neu laden
        orgInfoStand[schluessel]?.takeIf { jetzt - it.z < ORG_INFO_TAGE_MS && it.p?.bildOffen() != true }?.let { return@withLock OrgInfoAntwort(it.p, false) }
        if (AbrufAblage.gesperrt(MarketApi.WIKI_SPERRE)) return@withLock OrgInfoAntwort(null, true)
        val api = MarketApi()
        var gedrosselt = false
        val ergebnis = runCatching {
            OrgInfo.laden(a, sprache, { java.net.URLEncoder.encode(it, "UTF-8") }, { gedrosselt || AbrufAblage.gesperrt(MarketApi.WIKI_SPERRE) }) { url ->
                api.wikiHolen(url) { gedrosselt = true }
            }
        }
        if (ergebnis.isFailure) {
            if (ergebnis.exceptionOrNull() is kotlinx.coroutines.CancellationException) throw ergebnis.exceptionOrNull()!!
            return@withLock OrgInfoAntwort(null, true)
        }
        orgInfoStand[schluessel] = OrgInfoEintrag(jetzt, ergebnis.getOrNull())
        if (orgInfoStand.size > ORG_INFO_MAX) orgInfoStand.entries.sortedBy { it.value.z }.take(orgInfoStand.size - ORG_INFO_MAX).forEach { orgInfoStand.remove(it.key) }
        withContext(Dispatchers.IO) { runCatching { orgInfoDatei().schreiben(orgInfoJson.encodeToString(orgInfoListe, orgInfoStand.toMap()).toByteArray()) } }
        OrgInfoAntwort(ergebnis.getOrNull(), false)
    }
}
