package app.tryfolio

import app.tryfolio.market.MarketApi
import app.tryfolio.market.Primaerquellen
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Symbols
import app.tryfolio.ui.bekannteCik
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

// [0.86] Anbindung der Stichwortsuche in den SEC-Meldungen (Primaerquellen) an Netz und Einstellungen. Die SEC bekommt die Kennung
// mit der Kontaktadresse unter Zugaenge, hoechstens ein Abruf je Sekunde (erlaubt sind zehn). Nach 403 oder 429 gibt es zehn Minuten
// keinen weiteren Abruf.
private val primaerNetz by lazy { MarketApi() }
private val primaerTakt = Mutex()
private var primaerLetzter = 0L
private var primaerGesperrtBis = 0L
private var primaerGesperrtCode = 429
private const val SPERRE_MS = 10 * 60_000L

// 403 zeigt den Hinweis der SEC, 429 den Hinweis zu den begrenzten Abrufen
private fun sperrErgebnis(code: Int) =
    if (code == 403) Primaerquellen.Ergebnis(Primaerquellen.Status.GESPERRT, 403) else Primaerquellen.Ergebnis(Primaerquellen.Status.ZU_VIELE, code)

private fun sec403Pause(): Boolean = app.tryfolio.market.Quellen.gesundheit.value["sec"]
    ?.let { it.inFolge > 0 && it.art == app.tryfolio.engine.Quellenbuendel.Fehler.GESPERRT && it.code == 403 } == true

// CIK der Firma: aus gemerkten Meldungen, aus dem gespeicherten Jahresbericht, sonst aus der Kuerzelliste der SEC (nur US-Aktien
// ohne Punkt im Kuerzel, nur mit Kontaktadresse). null ohne CIK, dann entfaellt die Zeile.
suspend fun AppState.primaerCik(symbol: String): String? = withContext(Dispatchers.IO) {
    if (Symbols.typeOf(symbol) != app.tryfolio.data.AssetType.STOCK) return@withContext null
    val bekannt = bekannteCik(symbol) ?: runCatching { firmenberichte.einreichung(symbol)?.first }.getOrNull()
    Primaerquellen.cik10(bekannt)?.let { return@withContext it }
    if (symbol.contains('.') || symbol.startsWith("^")) return@withContext null
    Primaerquellen.cik10(runCatching { ipoCik(symbol) }.getOrNull())
}

// Volltextsuche der Firma nach einem Stichwort in den letzten Jahren. Ohne Kontaktadresse kein Abruf.
suspend fun AppState.secVolltext(cik: String, suchwort: String, heute: LocalDate = LocalDate.now()): Primaerquellen.Ergebnis = withContext(Dispatchers.IO) {
    val kennung = SecInsider.kennung(settingsFlow.value.secKontakt) ?: return@withContext Primaerquellen.Ergebnis(Primaerquellen.Status.OHNE_KONTAKT)
    val url = Primaerquellen.suchAdresse(cik, suchwort, heute.minusYears(Primaerquellen.ZEITRAUM_JAHRE.toLong()).toString(), heute.toString()) { java.net.URLEncoder.encode(it, "UTF-8") }
        ?: return@withContext Primaerquellen.Ergebnis(Primaerquellen.Status.FEHLER)
    primaerTakt.withLock {
        val jetzt = System.currentTimeMillis()
        if (jetzt < primaerGesperrtBis) return@withLock sperrErgebnis(primaerGesperrtCode)
        val warten = primaerLetzter + 1_000L - jetzt
        if (warten > 0) delay(warten)
        val a = runCatching { primaerNetz.anfrage(url, mapOf("User-Agent" to kennung, "Accept" to "application/json"), max = 2_000_000) }.getOrNull()
        primaerLetzter = System.currentTimeMillis()
        when {
            // Ohne Antwort wegen der Pause der Quelle nach einem 403 (Quellen): derselbe Hinweis wie bei 403
            a == null || a.code == 0 -> if (sec403Pause()) sperrErgebnis(403) else Primaerquellen.Ergebnis(Primaerquellen.Status.FEHLER)
            a.code == 403 || a.code == 429 -> { primaerGesperrtBis = primaerLetzter + SPERRE_MS; primaerGesperrtCode = a.code; sperrErgebnis(a.code) }
            a.ok -> Primaerquellen.Ergebnis(Primaerquellen.Status.OK, a.code, Primaerquellen.treffer(a.text.orEmpty(), cik) ?: Primaerquellen.Seite(emptyList(), 0))
            else -> Primaerquellen.Ergebnis(Primaerquellen.Status.FEHLER, a.code)
        }
    }
}
