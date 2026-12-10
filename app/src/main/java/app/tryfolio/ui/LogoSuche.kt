package app.tryfolio.ui

import app.tryfolio.data.AssetType
import app.tryfolio.data.CompanyInfo
import app.tryfolio.engine.LogoSeite
import app.tryfolio.market.Catalog
import app.tryfolio.market.MarketRepository
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.Plattform
import kotlinx.coroutines.sync.withLock

// Zusaetzliche freie Logoquellen (0.86 Nachbesserung), wenn Wikidata kein Logo zur Firma kennt oder der Wert ein Fonds ist:
// 1. Aktie: die Symbole im Kopf der eigenen Webseite der Firma (Adresse aus Wikidata)
// 2. Fonds: das Wikidata-Logo des Fondsanbieters, sonst die Symbole seiner Webseite
// Das Ergebnis wird je Wert gemerkt (gefunden 90 Tage, nichts gefunden 7 Tage), damit nicht jeder Start neu sucht.
object LogoSuche {
    private const val TAG_MS = 86_400_000L
    private const val GEFUNDEN_TAGE = 90L
    private const val LEER_TAGE = 7L
    private fun schluessel(symbol: String) = "~!w:$symbol"

    // Gemerkte Eintraege im Speicher (beim Start einmal gelesen), damit kein Abruf die Datei neu liest
    private val speicher = java.util.concurrent.ConcurrentHashMap<String, String>()

    // Gemerkte Quellen aller Werte in den Speicher von Logos laden (beim Start)
    fun laden() {
        val jetzt = System.currentTimeMillis() / TAG_MS
        runCatching {
            Plattform.logoLooksLaden().forEach { (k, v) ->
                if (!k.startsWith("~!w:")) return@forEach
                speicher[k.removePrefix("~!w:")] = v
                val teile = v.split(' ').filter { it.isNotBlank() }
                val tag = teile.firstOrNull()?.toLongOrNull() ?: return@forEach
                val urls = teile.drop(1)
                if (urls.isNotEmpty() && jetzt - tag < GEFUNDEN_TAGE) Logos.ergaenzenStill(k.removePrefix("~!w:"), urls)
            }
        }
    }

    internal fun frisch(gemerkt: String?, jetzt: Long): Boolean {
        val teile = gemerkt?.split(' ')?.filter { it.isNotBlank() } ?: return false
        val tag = teile.firstOrNull()?.toLongOrNull() ?: return false
        val grenze = if (teile.size > 1) GEFUNDEN_TAGE else LEER_TAGE
        return (jetzt - tag) < grenze
    }

    // Sucht die Quellen eines Werts und legt sie bei Logos ab. firmaLaden holt bei Aktien ohne Stammdaten erst diese.
    // Hoechstens eine Suche zugleich, mit Pause dazwischen. Ist Wikimedia gesperrt (429), gibt es in dieser Sitzung keine
    // weitere Suche und nichts wird als "nichts gefunden" gemerkt.
    private val reihe = kotlinx.coroutines.sync.Mutex()
    @Volatile private var letzte = 0L

    suspend fun suchen(market: MarketRepository, symbol: String, name: String, info: CompanyInfo?, firmaLaden: suspend () -> CompanyInfo?) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { reihe.withLock {
            if (app.tryfolio.market.AbrufAblage.gesperrt(app.tryfolio.market.MarketApi.WIKI_SPERRE)) return@withLock
            val pause = letzte + 1_500L - System.currentTimeMillis()
            if (pause > 0) kotlinx.coroutines.delay(pause)
            try { suchenEinzeln(market, symbol, name, info, firmaLaden) } finally { letzte = System.currentTimeMillis() }
        } }
    }

    private suspend fun suchenEinzeln(market: MarketRepository, symbol: String, name: String, info: CompanyInfo?, firmaLaden: suspend () -> CompanyInfo?) {
        val art = Symbols.typeOf(symbol)
        if (art == AssetType.CRYPTO || art == AssetType.INDEX || art == AssetType.COMMODITY || art == AssetType.CURRENCY || art == AssetType.BOND) return
        val jetzt = System.currentTimeMillis() / TAG_MS
        val gemerkt = speicher[symbol]
        if (frisch(gemerkt, jetzt)) return
        val katalogEtf = runCatching { Catalog.get().etfs.firstOrNull { it.s == symbol } }.getOrNull()
        val istFonds = art == AssetType.ETF || katalogEtf != null
        val urls = ArrayList<String>()
        var vollstaendig = true
        if (istFonds) {
            val anbieter = LogoSeite.anbieter(name, katalogEtf?.a.orEmpty())
            if (anbieter != null) {
                runCatching { market.anbieterLogo(anbieter.name) }.getOrNull()?.let { urls += it }
                val text = runCatching { market.seitenText(anbieter.seite) }.getOrNull()
                if (text == null) vollstaendig = false
                else {
                    urls += LogoSeite.ikonen(text, anbieter.seite).take(2).map { it.url }
                    if (urls.isEmpty()) LogoSeite.kopfLogo(text, anbieter.seite, anbieter.praefixe.map { it.trim() })?.let { urls += it.url }
                }
            }
        } else {
            val firma = info ?: runCatching { firmaLaden() }.getOrNull()
            if (firma == null) return
            val seite = firma.website.takeIf { it.startsWith("https://") }
            if (seite != null) {
                val text = runCatching { market.seitenText(seite) }.getOrNull()
                if (text == null) vollstaendig = false
                else {
                    urls += LogoSeite.ikonen(text, seite).take(2).map { it.url }
                    if (urls.isEmpty()) LogoSeite.kopfLogo(text, seite, listOfNotNull(name.lowercase().split(' ', '.', ',').firstOrNull { it.length > 2 }))?.let { urls += it.url }
                }
            }
        }
        // Eine Seite ohne Antwort (Netz, Sperre) wird nicht als "nichts gefunden" gemerkt
        if (urls.isEmpty() && (!vollstaendig || app.tryfolio.market.AbrufAblage.gesperrt(app.tryfolio.market.MarketApi.WIKI_SPERRE))) return
        val eintrag = (listOf(jetzt.toString()) + urls).joinToString(" ")
        speicher[symbol] = eintrag
        runCatching { Plattform.logoLookSpeichern(schluessel(symbol), eintrag) }
        if (urls.isNotEmpty()) Logos.ergaenzen(symbol, urls)
    }
}
