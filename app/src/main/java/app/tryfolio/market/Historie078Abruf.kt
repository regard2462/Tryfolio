package app.tryfolio.market

import app.tryfolio.engine.FaktQuelle
import app.tryfolio.engine.Historie078
import app.tryfolio.engine.Historie078.Punkt
import app.tryfolio.engine.Rechnungslegung
import app.tryfolio.engine.Splits
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// Abrufe (0.76), alle mit Zwischenspeicher im Speicher: Jahres- und Quartalszahlen von Yahoo
// (ws/fundamentals-timeseries), XBRL-Reihen der SEC (companyconcept, mit Kontaktkennung wie die uebrigen SEC-Abrufe),
// Leerverkaeufe der Nasdaq (nur an der Nasdaq notierte Werte), Fail-to-Deliver-Dateien der SEC und die
// Reg-SHO-Schwellenliste von Nasdaq Trader. Rechnen und Lesen steht in engine/Historie078.kt.
object Historie078Abruf {

    private val api by lazy { MarketApi() }
    private val nasdaq by lazy { NasdaqAbruf({ api.anfrage(it, NasdaqKalender.KOPF) }, sperre = AbrufAblage) }
    private val speicher = ConcurrentHashMap<String, Pair<Long, Any>>()
    private val secSperre = Mutex()
    private var kuerzelText: String? = null

    private fun frisch(schluessel: String, haltbarMs: Long): Any? =
        speicher[schluessel]?.takeIf { System.currentTimeMillis() - it.first < haltbarMs }?.second

    private fun merken(schluessel: String, wert: Any) { speicher[schluessel] = System.currentTimeMillis() to wert }

    private const val STUNDE = 3_600_000L

    // ------------------------------------------------------------ Yahoo

    // Stichtage mit TTM-Werten aus Yahoo; null ohne Antwort, leer ohne Daten.
    @Suppress("UNCHECKED_CAST")
    suspend fun yahooBasen(symbol: String): List<Historie078.Basis>? {
        (frisch("yb|$symbol", 12 * STUNDE) as? List<Historie078.Basis>)?.let { return it }
        val text = api.jahresabschluesse(symbol, Historie078.YAHOO_TYPEN) ?: return null
        val reihen = Historie078.yahooReihen(text)
        app.tryfolio.engine.YahooLuecken.melden(symbol, Historie078.luecken(reihen))
        val basen = Historie078.basenYahoo(reihen)
        if (basen.isNotEmpty()) merken("yb|$symbol", basen)
        return basen
    }

    // ------------------------------------------------------------ SEC XBRL

    // standard: Rechnungslegung der Zahlen (US-GAAP oder IFRS); quellen: je Groesse die Einreichung des juengsten Werts; cik: Kennung der Firma
    // fuer den Link auf die Einreichung.
    class SecReihen(
        val basen: List<Historie078.Basis>, val umsatz: List<Punkt>, val standard: Rechnungslegung.Standard,
        val quellen: Map<String, FaktQuelle>, val cik: String,
    )

    // [0.90] Werte, bei denen der letzte Abruf der SEC-Reihen an einem Netz- oder Serverfehler (oder einer Sperre) scheiterte und die Karte darum auf Yahoo zurueckfiel;
    // die Karte nennt es in ihrer Quellenzeile. Ein Abruf ohne Fehler (auch ohne Berichte der Firma) loescht den Vermerk.
    private val secAus = ConcurrentHashMap.newKeySet<String>()
    fun secAusgefallen(symbol: String): Boolean = symbol in secAus

    // Nur fuer Tests
    internal fun zuruecksetzen() { secRuheBis = 0L; speicher.clear(); secAus.clear(); kuerzelText = null; secAnfrage = null; secRueckoffMs = 5_000L; secPauseMs = 2_000L }

    // Nach einer Sperre (403, 429) fragt die App die SEC zehn Minuten lang nicht
    @Volatile private var secRuheBis = 0L
    private const val SEC_RUHE_MS = 10 * 60_000L

    // Pausen vor dem Wiederholungsversuch des ganzen Abrufs (Rueckoff); fuer Tests kuerzbar
    internal var secRueckoffMs: Long = 5_000L
    // Pause vor dem zweiten Versuch je Anfrage; fuer Tests kuerzbar
    internal var secPauseMs: Long = 2_000L
    // Ersatz des Abrufs fuer Tests: Adresse und Kopf hinein, Antwort heraus
    internal var secAnfrage: (suspend (String, Map<String, String>) -> MarketApi.Antwort?)? = null

    // Reihen aus den XBRL-Daten der SEC fuer Firmen mit Berichten in US-Dollar (US-GAAP oder IFRS); null ohne Treffer. kennung ist die
    // Kennung der App mit Kontakt (SecInsider.kennung), ohne sie ruft die SEC nicht ab.
    @Suppress("UNCHECKED_CAST")
    suspend fun secReihen(symbol: String, kennung: String, splits: List<Splits.Split>, waehrung: String = "USD"): SecReihen? {
        val schluessel = "sec|$symbol|$waehrung"
        (frisch(schluessel, 24 * STUNDE) as? SecReihen)?.let { return it }
        return secSperre.withLock {
            (frisch(schluessel, 24 * STUNDE) as? SecReihen)?.let { return@withLock it }
            if (System.currentTimeMillis() < secRuheBis) { secAus += symbol; return@withLock null }
            val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
            // [0.90] Ein Netzfehler (Code 0) oder Serverfehler (5xx) beim Gewinn je Aktie, dem ersten Begriff, liess die ganze Reihe entfallen, und die Karte nahm die
            // vier Jahre aus Yahoo (Exxon: "seit 2023" statt der SEC-Reihe seit 2007): ein zweiter Versuch nach zwei Sekunden. 403 und 429 beenden den Abruf wie bisher,
            // 404 heisst, dass es den Begriff bei der Firma nicht gibt.
            var gestoert = false
            var gesperrt = false
            suspend fun text(url: String): String? {
                for (versuch in 0..1) {
                    delay(if (versuch == 0) 150L else secPauseMs)
                    val a = runCatching { secAnfrage?.invoke(url, kopf) ?: api.anfrage(url, kopf) }.getOrNull()
                    if (a?.ok == true) return a.text
                    if (a != null && (a.code == 403 || a.code == 429)) { gesperrt = true; secRuheBis = System.currentTimeMillis() + SEC_RUHE_MS; return null }
                    if (a != null && a.code != 0 && a.code < 500) return null
                }
                gestoert = true
                return null
            }
            // [0.90] Fiel der Abruf an einem Netz- oder Serverfehler aus, kommt ein Wiederholungsversuch des ganzen Abrufs nach einer Pause (Rueckoff), bevor die Karte auf Yahoo
            // zurueckfaellt. Eine Sperre (403, 429) wird nie wiederholt.
            var ergebnis: SecReihen? = null
            for (runde in 0..1) {
                gestoert = false
                if (runde > 0) delay(secRueckoffMs)
                ergebnis = secAbrufen(symbol, splits, waehrung, ::text)
                if (!gestoert || gesperrt) break
            }
            if (ergebnis != null && !gestoert && !gesperrt) merken(schluessel, ergebnis)
            if (gestoert || gesperrt) secAus += symbol else secAus -= symbol
            ergebnis
        }
    }

    // Ein Durchlauf: Kuerzelliste, Kennung, dann die Begriffe der Holding und ihrer Vorgaengerin
    private suspend fun secAbrufen(symbol: String, splits: List<Splits.Split>, waehrung: String, text: suspend (String) -> String?): SecReihen? {
        val liste = kuerzelText ?: text(SecFormen.KUERZEL)?.also { kuerzelText = it } ?: return null
        val cik = SecFormen.cikAusKuerzeln(liste, symbol) ?: return null
        // [0.90] Die Holding zuerst (die jungen Berichte), danach die Vorgaengerin (die Geschichte davor): je Periode gilt der Wert der Holding (Historie078.faktenAusCiks)
        val ciks = listOf(cik) + SecFormen.VORGAENGER[symbol.uppercase()].orEmpty().filter { it.trimStart('0') != cik.trimStart('0') }
        val e = Historie078.secAufbauen({ ns, begriff, einheit ->
            Historie078.faktenAusCiks(ciks.map { c -> text(Historie078.conceptAdresse(c, ns, begriff))?.let { Historie078.faktenLesen(it, einheit) }.orEmpty() })
        }, splits, waehrung) ?: return null
        return SecReihen(e.basen, e.umsatz, e.standard, e.quellen, cik)
    }

    // ------------------------------------------------------------ Wikidata: Beschaeftigte

    // Zahl der Beschaeftigten je Jahr (Wikidata, CC0). Gesucht wird mit den Namen der Reihe nach; der Eintrag muss zum
    // Symbol passen (MitarbeiterReihe). Leer, wenn es keine Reihe gibt; null ohne Antwort (nicht gemerkt).
    @Suppress("UNCHECKED_CAST")
    suspend fun mitarbeiter(namen: List<String>, symbol: String): List<app.tryfolio.engine.MitarbeiterReihe.Punkt>? {
        (frisch("ma|$symbol", 7 * 24 * STUNDE) as? List<app.tryfolio.engine.MitarbeiterReihe.Punkt>)?.let { return it }
        var gestoert = false
        var antwortete = false
        for (n in namen.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(2)) {
            val such = api.anfrage(FirmaWikidata.suchAdresse(n, "en") { java.net.URLEncoder.encode(it, "UTF-8") }, NasdaqKalender.KOPF)
            val ids = such.takeIf { it.ok }?.text?.let { FirmaWikidata.treffer(it) }?.take(5)
            if (ids == null) { gestoert = true; continue }
            antwortete = true
            if (ids.isEmpty()) continue
            val e = api.anfrage(FirmaWikidata.eintraegeAdresse(ids, "claims"), NasdaqKalender.KOPF)
            if (!e.ok) { gestoert = true; continue }
            val reihe = e?.text?.let { app.tryfolio.engine.MitarbeiterReihe.lesen(it, ids, symbol) } ?: continue
            merken("ma|$symbol", reihe)
            return reihe
        }
        // Fiel eine Abfrage aus, ist "keine Reihe" nicht belegt
        if (!antwortete || gestoert) return null
        merken("ma|$symbol", emptyList<app.tryfolio.engine.MitarbeiterReihe.Punkt>())
        return emptyList()
    }

    // ------------------------------------------------------------ Nasdaq: Leerverkauf

    // Meldungen zum Leerverkaufsbestand (zweimal im Monat, etwa ein Jahr); nur fuer an der Nasdaq notierte Werte,
    // sonst leer. null bei Fehler oder in der Pause nach Fehlern.
    suspend fun leerverkauf(symbol: String): List<Historie078.Leer>? =
        nasdaq.holen(Historie078.leerAdresse(symbol.replace('-', '.')), { _ -> 6 * STUNDE }, Historie078::leerLesen)

    // ------------------------------------------------------------ SEC: Fail-to-Deliver

    // Fail-to-Deliver der letzten Halbmonate (Menge je Tag) aus den Dateien der SEC; null, wenn keine Datei lesbar war.
    @Suppress("UNCHECKED_CAST")
    suspend fun ftd(symbol: String, kennung: String, heute: LocalDate, dateien: Int = 6): List<Historie078.Ftd>? {
        (frisch("ftd|$symbol", 12 * STUNDE) as? List<Historie078.Ftd>)?.let { return it }
        (frisch("ftdteil|$symbol", STUNDE / 2) as? List<Historie078.Ftd>)?.let { return it }
        val kuerzel = Historie078.ftdKuerzel(symbol)
        val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
        val aus = ArrayList<Historie078.Ftd>()
        var gelesen = 0
        // Die Dateien kommen mit der neuesten zuerst; nur die neueste darf fehlen (noch nicht veroeffentlicht), sonst haette die Reihe ein Loch
        var luecke = false
        for ((nr, url) in Historie078.ftdAdressen(heute, dateien).withIndex()) {
            delay(150)
            val zip = runCatching { api.datei(url, 8_000_000, kopf) }.getOrNull()
            if (zip == null) { if (nr > 0) luecke = true; continue }
            val text = runCatching {
                java.util.zip.ZipInputStream(zip.inputStream()).use { z ->
                    z.nextEntry ?: return@use null
                    z.readBytes().decodeToString()
                }
            }.getOrNull()
            if (text == null) { luecke = true; continue }
            gelesen++
            aus += Historie078.ftdLesen(text, kuerzel)
        }
        if (gelesen == 0) return null
        val r = aus.sortedBy { it.tag }.distinctBy { it.tag }
        merken(if (luecke) "ftdteil|$symbol" else "ftd|$symbol", r)
        return r
    }

    // ------------------------------------------------------------ Nasdaq Trader: Reg SHO

    // Schwellenliste der Nasdaq (Schwellenwerte nach Regulation SHO) des juengsten verfuegbaren Handelstags.
    // Nur Nasdaq-Werte stehen darin. null ohne lesbare Liste.
    @Suppress("UNCHECKED_CAST")
    suspend fun regShoListe(heute: LocalDate): Set<String>? {
        (frisch("regsho", 6 * STUNDE) as? Set<String>)?.let { return it }
        for (tag in Historie078.regShoTage(heute, 4)) {
            val a = runCatching { api.anfrage(Historie078.regShoAdresse(tag), NasdaqKalender.KOPF) }.getOrNull() ?: continue
            val liste = a.takeIf { it.ok }?.text?.let { Historie078.regShoLesen(it) } ?: continue
            merken("regsho", liste)
            return liste
        }
        return null
    }
}
