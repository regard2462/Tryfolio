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

// [0.81] Wikipedia short summary for a box of the organization charts (rules of assignment in market/OrgInfo.kt). Fetched only on tap,
// result per box and language seven days on the device in org_info.json, also "no unambiguous article". A failure (no
// network, Wikipedia throttles with 429) is not stored; after that there is no further fetch until release.

// profil: null = no unambiguous article; spaeter: fetch failed or throttled, try again later
class OrgInfoAntwort(val profil: NetzWiki.Profil?, val spaeter: Boolean)

@Serializable
private class OrgInfoEintrag(val z: Long = 0L, val p: NetzWiki.Profil? = null)

private val orgInfoJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
private val orgInfoListe = MapSerializer(serializer<String>(), OrgInfoEintrag.serializer())
private val orgInfoSperre = Mutex()
private val orgInfoStand = java.util.concurrent.ConcurrentHashMap<String, OrgInfoEintrag>()
private const val ORG_INFO_TAGE_MS = 7L * 86_400_000L
private const val ORG_INFO_MAX = 300

private fun AppState.orgInfoFile(): SichereDatei = SichereDatei(File(File(store.ordner, "globus").apply { mkdirs() }, "org_info.json"))

suspend fun AppState.orgInfo(a: OrgInfo.Anfrage): OrgInfoAntwort {
    val sprache = if (settingsFlow.value.sprache == Lang.DE) "de" else "en"
    val schluessel = a.keyOf(sprache)
    val jetzt = System.currentTimeMillis()
    return orgInfoSperre.withLock {
        if (orgInfoStand.isEmpty()) {
            val g = withContext(Dispatchers.IO) { runCatching { orgInfoFile().readFrom().toString(Charsets.UTF_8) }.getOrNull() }
            g?.let { runCatching { orgInfoJson.decodeFromString(orgInfoListe, it) }.getOrNull() }?.let { orgInfoStand.putAll(it) }
        }
        // A stored image without a checked license (Commons not reachable) does not count: load anew
        orgInfoStand[schluessel]?.takeIf { jetzt - it.z < ORG_INFO_TAGE_MS && it.p?.isImagePending() != true }?.let { return@withLock OrgInfoAntwort(it.p, false) }
        if (AbrufAblage.isBlocked(MarketApi.WIKI_SPERRE)) return@withLock OrgInfoAntwort(null, true)
        val api = MarketApi()
        var gedrosselt = false
        val ergebnis = runCatching {
            OrgInfo.loadFrom(a, sprache, { java.net.URLEncoder.encode(it, "UTF-8") }, { gedrosselt || AbrufAblage.isBlocked(MarketApi.WIKI_SPERRE) }) { url ->
                api.fetchWiki(url) { gedrosselt = true }
            }
        }
        if (ergebnis.isFailure) {
            if (ergebnis.exceptionOrNull() is kotlinx.coroutines.CancellationException) throw ergebnis.exceptionOrNull()!!
            return@withLock OrgInfoAntwort(null, true)
        }
        orgInfoStand[schluessel] = OrgInfoEintrag(jetzt, ergebnis.getOrNull())
        if (orgInfoStand.size > ORG_INFO_MAX) orgInfoStand.entries.sortedBy { it.value.z }.take(orgInfoStand.size - ORG_INFO_MAX).forEach { orgInfoStand.remove(it.key) }
        withContext(Dispatchers.IO) { runCatching { orgInfoFile().writeOut(orgInfoJson.encodeToString(orgInfoListe, orgInfoStand.toMap()).toByteArray()) } }
        OrgInfoAntwort(ergebnis.getOrNull(), false)
    }
}
