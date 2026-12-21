package app.tryfolio.ui

import app.tryfolio.data.AssetType
import app.tryfolio.data.CompanyInfo
import app.tryfolio.engine.LogoSeite
import app.tryfolio.market.Catalog
import app.tryfolio.market.MarketRepository
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.Plattform
import kotlinx.coroutines.sync.withLock

// Additional free logo sources (0.86 rework), when Wikidata knows no logo for the company or the security is a fund:
// 1. Stock: the icons in the header of the company's own website (address from Wikidata)
// 2. Fund: the Wikidata logo of the fund provider, otherwise the icons of its website
// The result is remembered per security (found 90 days, nothing found 7 days), so not every launch searches anew.
object LogoSuche {
    private const val TAG_MS = 86_400_000L
    private const val GEFUNDEN_TAGE = 90L
    private const val LEER_TAGE = 7L
    private fun keyOf(symbol: String) = "~!w:$symbol"

    // Remembered entries in memory (read once at launch), so no fetch re-reads the file
    private val speicher = java.util.concurrent.ConcurrentHashMap<String, String>()

    // Load the remembered sources of all securities into the memory of Logos (at launch)
    fun loadFrom() {
        val jetzt = System.currentTimeMillis() / TAG_MS
        runCatching {
            Plattform.loadLogoLooks().forEach { (k, v) ->
                if (!k.startsWith("~!w:")) return@forEach
                speicher[k.removePrefix("~!w:")] = v
                val teile = v.split(' ').filter { it.isNotBlank() }
                val tag = teile.firstOrNull()?.toLongOrNull() ?: return@forEach
                val urls = teile.drop(1)
                if (urls.isNotEmpty() && jetzt - tag < GEFUNDEN_TAGE) Logos.addLogoUrlsSilently(k.removePrefix("~!w:"), urls)
            }
        }
    }

    internal fun freshOne(gemerkt: String?, jetzt: Long): Boolean {
        val teile = gemerkt?.split(' ')?.filter { it.isNotBlank() } ?: return false
        val tag = teile.firstOrNull()?.toLongOrNull() ?: return false
        val grenze = if (teile.size > 1) GEFUNDEN_TAGE else LEER_TAGE
        return (jetzt - tag) < grenze
    }

    // Searches the sources of a security and stores them with Logos. firmaLaden first fetches the master data for stocks without it.
    // At most one search at a time, with a pause in between. If Wikimedia is blocked (429), there is no further search
    // in this session and nothing is remembered as "nothing found".
    private val reihe = kotlinx.coroutines.sync.Mutex()
    @Volatile private var letzte = 0L

    suspend fun suchen(market: MarketRepository, symbol: String, name: String, info: CompanyInfo?, firmaLaden: suspend () -> CompanyInfo?) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { reihe.withLock {
            if (app.tryfolio.market.AbrufAblage.isBlocked(app.tryfolio.market.MarketApi.WIKI_SPERRE)) return@withLock
            val pause = letzte + 1_500L - System.currentTimeMillis()
            if (pause > 0) kotlinx.coroutines.delay(pause)
            try { searchSingleLogo(market, symbol, name, info, firmaLaden) } finally { letzte = System.currentTimeMillis() }
        } }
    }

    private suspend fun searchSingleLogo(market: MarketRepository, symbol: String, name: String, info: CompanyInfo?, firmaLaden: suspend () -> CompanyInfo?) {
        val art = Symbols.typeOf(symbol)
        if (art == AssetType.CRYPTO || art == AssetType.INDEX || art == AssetType.COMMODITY || art == AssetType.CURRENCY || art == AssetType.BOND) return
        val jetzt = System.currentTimeMillis() / TAG_MS
        val gemerkt = speicher[symbol]
        if (freshOne(gemerkt, jetzt)) return
        val katalogEtf = runCatching { Catalog.get().etfs.firstOrNull { it.s == symbol } }.getOrNull()
        val istFonds = art == AssetType.ETF || katalogEtf != null
        val urls = ArrayList<String>()
        var vollstaendig = true
        if (istFonds) {
            val anbieter = LogoSeite.fundProvider(name, katalogEtf?.a.orEmpty())
            if (anbieter != null) {
                runCatching { market.providerLogo(anbieter.name) }.getOrNull()?.let { urls += it }
                val text = runCatching { market.pageText(anbieter.seite) }.getOrNull()
                if (text == null) vollstaendig = false
                else {
                    urls += LogoSeite.pageIcons(text, anbieter.seite).take(2).map { it.url }
                    if (urls.isEmpty()) LogoSeite.headerLogo(text, anbieter.seite, anbieter.praefixe.map { it.trim() })?.let { urls += it.url }
                }
            }
        } else {
            val firma = info ?: runCatching { firmaLaden() }.getOrNull()
            if (firma == null) return
            val seite = firma.website.takeIf { it.startsWith("https://") }
            if (seite != null) {
                val text = runCatching { market.pageText(seite) }.getOrNull()
                if (text == null) vollstaendig = false
                else {
                    urls += LogoSeite.pageIcons(text, seite).take(2).map { it.url }
                    if (urls.isEmpty()) LogoSeite.headerLogo(text, seite, listOfNotNull(name.lowercase().split(' ', '.', ',').firstOrNull { it.length > 2 }))?.let { urls += it.url }
                }
            }
        }
        // A page without a response (network, block) is not remembered as "nothing found"
        if (urls.isEmpty() && (!vollstaendig || app.tryfolio.market.AbrufAblage.isBlocked(app.tryfolio.market.MarketApi.WIKI_SPERRE))) return
        val eintrag = (listOf(jetzt.toString()) + urls).joinToString(" ")
        speicher[symbol] = eintrag
        runCatching { Plattform.saveLogoLook(keyOf(symbol), eintrag) }
        if (urls.isNotEmpty()) Logos.supplement(symbol, urls)
    }
}
