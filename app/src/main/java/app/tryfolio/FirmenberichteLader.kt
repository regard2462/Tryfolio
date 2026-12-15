package app.tryfolio

import app.tryfolio.market.BerichtText
import app.tryfolio.market.FirmenAbruf
import app.tryfolio.market.FirmenSpeicher
import app.tryfolio.market.Firmenberichte
import app.tryfolio.market.Gleif
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecBericht
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Xbrl
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

// [0.74] Anbindung der Firmenangaben aus Jahresberichten (SEC) und der Konzernmutter (GLEIF) an Netz, Einstellungen und
// Speicher der App. Die SEC bekommt die Kennung mit der Kontaktadresse unter Zugaenge, GLEIF keine.

private class NetzAbruf(private val api: MarketApi, private val kennung: () -> String?) : FirmenAbruf {
    override suspend fun sec(url: String): String? {
        val k = kennung() ?: return null
        return runCatching { api.anfrage(url, mapOf("User-Agent" to k, "Accept" to "application/json")).takeIf { it.ok }?.text }.getOrNull()
    }

    override suspend fun secStrom(url: String, lesen: (InputStream) -> Xbrl.Gelesen): Xbrl.Gelesen? {
        val k = kennung() ?: return null
        return runCatching { api.strom(url, mapOf("User-Agent" to k, "Accept" to "application/xml, text/xml, */*"), lesen) }.getOrNull()
    }

    // Jahresbericht (HTML): der HTTP-Weg fordert gzip an und entpackt selbst; der Abruf bricht ab, sobald Risk Factors beginnt
    override suspend fun secAbschnitt(url: String): String? {
        val k = kennung() ?: return null
        return runCatching { api.strom(url, mapOf("User-Agent" to k, "Accept" to "text/html, */*")) { SecBericht.lesenAbschnitt(it) } }.getOrNull()
    }

    // Jahresbericht (HTML) bis hinter den Beginn der Risikofaktoren: Strom wie beim Rohstoffabschnitt, aber weiter gelesen
    override suspend fun secBericht(url: String): String? {
        val k = kennung() ?: return null
        return runCatching { api.strom(url, mapOf("User-Agent" to k, "Accept" to "text/html, */*")) { BerichtText.lesenBericht(it) } }.getOrNull()
    }

    override suspend fun gleif(url: String): String? =
        runCatching { api.anfrage(url, mapOf("Accept" to "application/vnd.api+json")).takeIf { it.ok }?.text }.getOrNull()
}

private class DateiSpeicher(private val ordner: File) : FirmenSpeicher {
    override fun lesen(name: String): String? = runCatching { SichereDatei(File(ordner, name)).lesen().toString(Charsets.UTF_8) }.getOrNull()

    override fun schreiben(name: String, text: String) {
        SichereDatei(File(ordner, name)).schreiben(text.toByteArray(Charsets.UTF_8))
    }
}

internal fun AppState.neueFirmenberichte(): Firmenberichte = Firmenberichte(
    NetzAbruf(MarketApi()) { SecInsider.kennung(settingsFlow.value.secKontakt) },
    DateiSpeicher(store.ordner),
    { System.currentTimeMillis() },
)

// Ausblick des Managements aus der juengsten Quartalsmeldung (null ohne Angabe oder ohne Kontaktadresse)
suspend fun AppState.ausblickDerFirma(symbol: String): app.tryfolio.market.Ausblick.Fund? = withContext(Dispatchers.IO) {
    val mitSec = SecInsider.kennung(settingsFlow.value.secKontakt) != null
    runCatching { firmenberichte.ausblick(symbol, mitSec) }.getOrNull()
}

// [0.82] Protokoll der Telefonkonferenz: zuerst das geladene Transkriptpaket, dazu die vorbereiteten Aussagen aus der Anlage zur 8-K;
// ist deren Protokoll juenger, gilt es (Transkripte.waehlen). null ohne Fund, ohne Kontaktadresse oder bei Fehler
suspend fun AppState.transkriptDerFirma(symbol: String): app.tryfolio.market.Transkripte.Protokoll? = withContext(Dispatchers.IO) {
    app.tryfolio.market.TranskripteHf.anmelden()
    val vorrang = app.tryfolio.market.Transkripte.weitereQuellen.map { q -> runCatching { q.lesen(symbol) }.getOrNull() }
    val sec = run {
        val mitSec = SecInsider.kennung(settingsFlow.value.secKontakt) != null
        runCatching { firmenberichte.transkript(symbol, mitSec) }.getOrNull()
    }
    app.tryfolio.market.Transkripte.waehlen(vorrang, sec)
}

// Texte aus dem juengsten 10-K (null ohne Kontaktadresse, ohne 10-K oder bei Fehler)
suspend fun AppState.firmentextDerFirma(symbol: String): app.tryfolio.market.BerichtText.Firmentext? = withContext(Dispatchers.IO) {
    val mitSec = SecInsider.kennung(settingsFlow.value.secKontakt) != null
    runCatching { firmenberichte.firmentext(symbol, mitSec) }.getOrNull()
}

// Angaben des juengsten Jahresberichts; abgerufen wird nur, wenn der gespeicherte Stand aelter als eine Woche ist
suspend fun AppState.firmenbericht(symbol: String, name: String): Firmenberichte.Ergebnis = withContext(Dispatchers.IO) {
    val mitSec = SecInsider.kennung(settingsFlow.value.secKontakt) != null
    runCatching { firmenberichte.laden(symbol, name, mitSec, isinFor(symbol)) }.getOrDefault(Firmenberichte.Ergebnis(SecBericht.Status.FEHLER))
}

// Konzernmutter des Werts laut GLEIF, nur wenn sie vom Wert selbst verschieden ist; abgerufen hoechstens einmal im Monat
suspend fun AppState.konzernmutter(symbol: String): Gleif.Mutter? = withContext(Dispatchers.IO) {
    val isin = isinFor(symbol)
    if (isin.length != 12) null else runCatching { firmenberichte.mutter(symbol, isin) }.getOrNull()
}

// [0.82] Umsatzanteil unter den groessten boersennotierten Firmen der Branche (Naeherung, kein Marktanteil): Branchenseite und
// Jahresumsaetze von Yahoo, hoechstens zehn Abrufe je Wert, einmal pro Woche, bis zum Neustart gemerkt. Ein Netzfehler wird
// nicht gemerkt; ohne drei vergleichbare Firmen ist das Ergebnis null (das wird gemerkt).
private val umsatzAnteilStand = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, app.tryfolio.market.UmsatzAnteil.Ergebnis?>>()

suspend fun AppState.umsatzAnteilDerBranche(symbol: String, name: String, branche: String): app.tryfolio.market.UmsatzAnteil.Ergebnis? = withContext(Dispatchers.IO) {
    if (branche.isBlank()) return@withContext null
    val t = System.currentTimeMillis()
    umsatzAnteilStand[symbol]?.takeIf { t - it.first < 7L * 24 * 3600 * 1000 }?.let { return@withContext it.second }
    var netzFehler = false
    val erg = runCatching {
        suspend fun umsatz(s: String, n: String): app.tryfolio.market.UmsatzAnteil.Firma? {
            val text = market.jahresabschluesse(market.dataSymbol(s), listOf("annualTotalRevenue", "annualOperatingRevenue")) ?: return null
            return app.tryfolio.market.UmsatzAnteil.umsatz(text, s, n)
        }
        val blatt = market.brancheRoh(app.tryfolio.market.YahooBranche.schluessel(branche), true)?.let { app.tryfolio.market.YahooBranche.lesen(it) }
            ?: run { netzFehler = true; return@runCatching null }
        val selbst = umsatz(symbol, name) ?: run { netzFehler = true; return@runCatching null }
        val andere = ArrayList<app.tryfolio.market.UmsatzAnteil.Firma>()
        for (e in app.tryfolio.market.UmsatzAnteil.kandidaten(blatt, symbol)) {
            if (andere.size >= app.tryfolio.market.UmsatzAnteil.MAX_ANDERE) break
            kotlinx.coroutines.delay(300L)
            umsatz(e.symbol, e.name)?.takeIf { it.waehrung == selbst.waehrung }?.let { andere += it }
        }
        app.tryfolio.market.UmsatzAnteil.berechnen(selbst, andere)
    }.onFailure { netzFehler = true }.getOrNull()
    if (!netzFehler) umsatzAnteilStand[symbol] = t to erg
    erg
}
