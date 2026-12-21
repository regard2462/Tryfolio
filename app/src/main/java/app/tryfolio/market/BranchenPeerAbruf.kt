package app.tryfolio.market

import app.tryfolio.engine.BranchenPeer
import app.tryfolio.engine.BranchenPeer.Eingabe
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// Abruf des Branchenvergleichs (0.87): SIC-Branche der Firma (data.sec.gov/submissions), Firmen der Branche (Liste der SEC nach SIC),
// Kennzahlen aller US-Firmen fuers Jahr (data.sec.gov/api/xbrl/frames) und Kurse der Vergleichsfirmen (Yahoo, ein Abruf je 100
// Kuerzel). Rechnen steht in engine/BranchenPeer.kt. Nur Firmen mit Kuerzel und Berichten in US-Dollar bei der SEC.
// Zwischenspeicher: Kennung zum Kuerzel 90 Tage, Branche der Firma 60 Tage, Liste je vierstelligem SIC-Code 14 Tage, Tabelle der
// Vergleichsfirmen 7 Tage (auf dem Geraet, ueber MarketRepository.datenMerken), dazu das Ergebnis im Speicher. Ohne Antwort oder bei 403 und 429
// bricht der Abruf ab (null) und versucht es erst nach einer Pause wieder.
object BranchenPeerAbruf {

    // Zugriff auf den Speicher des Geraets: lesen liefert Text und Abrufzeit, schreiben legt ihn ab.
    class Ablage(val lesen: (String) -> Pair<Long, String>?, val schreiben: (String, String) -> Unit) {
        companion object {
            val KEINE = Ablage({ null }, { _, _ -> })
        }
    }

    private const val STUNDE = 3_600_000L
    private const val TAG = 24 * STUNDE
    private const val PAUSE_MS = 250L

    private val api by lazy { MarketApi() }
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, BranchenPeer.Ergebnis?>>()
    @Volatile private var kuerzelText: String? = null
    @Volatile private var pauseBis = 0L

    private fun jetzt() = System.currentTimeMillis()

    // Zuordnung Kennung zu SIC aus dem Datenpaket; null, wenn die Datei fehlt oder nicht vollstaendig ist. Einmal gelesen.
    @Volatile private var zuordnungGelesen = false
    @Volatile private var zuordnung: BranchenPeer.SicZuordnung? = null
    internal fun sicZuordnung(): BranchenPeer.SicZuordnung? {
        if (!zuordnungGelesen) synchronized(this) {
            if (!zuordnungGelesen) {
                zuordnung = runCatching { BranchenPeer.sicZuordnungLesen(Daten.text(BranchenPeer.SIC_DATEI)) }.getOrNull()
                zuordnungGelesen = true
            }
        }
        return zuordnung
    }

    private fun Ablage.frisch(schluessel: String, haltbarMs: Long): String? =
        lesen(schluessel)?.takeIf { jetzt() - it.first < haltbarMs }?.second

    // Ergebnis fuer die Firma; null fuer Firmen ohne SEC-Daten, ohne Branche oder bei Fehlern (dann bleibt die Ansicht wie bisher).
    suspend fun laden(symbol: String, kennung: String, heute: LocalDate, ablage: Ablage = Ablage.KEINE): BranchenPeer.Ergebnis? {
        val schluessel = symbol.trim().uppercase() + "|" + heute.year
        speicher[schluessel]?.takeIf { jetzt() - it.first < (if (it.second == null) 2 * STUNDE else 6 * STUNDE) }?.let { return it.second }
        if (jetzt() < pauseBis) return null
        return sperre.withLock {
            speicher[schluessel]?.takeIf { jetzt() - it.first < (if (it.second == null) 2 * STUNDE else 6 * STUNDE) }?.let { return@withLock it.second }
            // Ein Abbruch (Seite verlassen) gilt nicht als "keine Daten"
            val e = ohneAbbruch { aufbauen(symbol.trim().uppercase(), kennung, heute, ablage) }.getOrNull()
            // Ein Fehler (null) merkt sich der Speicher kurz, damit nicht jedes Oeffnen alles erneut abruft
            speicher[schluessel] = jetzt() to e
            e
        }
    }

    // leerBei404: eine Adresse ohne Daten liefert einen leeren Text statt null
    private suspend fun text(url: String, kennung: String, leerBei404: Boolean = false): String? {
        delay(PAUSE_MS)
        val a = runCatching { api.anfrage(url, mapOf("User-Agent" to kennung, "Accept" to "*/*"), max = 8_000_000) }.getOrNull() ?: return null
        if (a.code == 403 || a.code == 429) pauseBis = jetzt() + 30 * 60_000L
        if (leerBei404 && a.code == 404) return ""
        return a.takeIf { it.ok }?.text
    }

    private suspend fun kuerzelListeText(kennung: String): String? =
        kuerzelText ?: text(SecFormen.KUERZEL, kennung)?.also { kuerzelText = it }

    private suspend fun aufbauen(symbol: String, kennung: String, heute: LocalDate, ablage: Ablage): BranchenPeer.Ergebnis? {
        // Kennung der Firma
        var cik = ablage.frisch("peercik|$symbol", 90 * TAG)?.toLongOrNull()
        if (cik == null) {
            val liste = BranchenPeer.kuerzelListe(kuerzelListeText(kennung) ?: return null, nurStamm = false)
            cik = BranchenPeer.cikZuKuerzel(liste, symbol) ?: return null
            ablage.schreiben("peercik|$symbol", cik.toString())
        }
        // Branche der Firma
        val bKey = "peerfirma|$cik"
        val gespeichert = ablage.frisch(bKey, 60 * TAG)?.split('|', limit = 2)?.takeIf { it.size == 2 && it[0].isNotEmpty() }
        val branche = if (gespeichert != null) BranchenPeer.Branche(gespeichert[0], gespeichert[1]) else {
            val b = text(SecFormen.submissionsAdresse(cik.toString()), kennung)?.let { BranchenPeer.brancheLesen(it) } ?: return null
            ablage.schreiben(bKey, b.sic + "|" + b.beschreibung.replace('\n', ' '))
            b
        }
        val jahr = BranchenPeer.frameJahr(heute)
        // Stufe der Branche: der ganze SIC-Code, bei zu wenigen Firmen mit Kuerzel die Gruppe, dann die Hauptgruppe
        val kuerzel = BranchenPeer.kuerzelListe(kuerzelListeText(kennung) ?: return null)
        var anfang = branche.sic
        var ciksDerBranche = emptyList<Long>()
        for (a in BranchenPeer.sicStufen(branche.sic)) {
            ciksDerBranche = branchenCiks(a, kuerzel, kennung, ablage) ?: return null
            anfang = a
            if (ciksDerBranche.count { it != cik } >= BranchenPeer.PEER_ZIEL) break
        }
        // Tabelle der Vergleichsfirmen (der Schluessel nennt das Wunschjahr, die Tabelle das tatsaechlich genommene)
        val tKey = "peertab|$anfang|$jahr"
        val tabelle = ablage.frisch(tKey, 7 * TAG)?.let { BranchenPeer.tabelleLesen(it) }
            ?: tabelleBauen(BranchenPeer.Branche(anfang, branche.beschreibung), heute, cik, kennung, kuerzel, ciksDerBranche)
                ?.also { ablage.schreiben(tKey, BranchenPeer.tabelleText(it)) }
            ?: return null
        return BranchenPeer.auswerten(tabelle, cik)
    }

    // Firmen mit heutigem Kuerzel in den SIC-Codes mit diesem Anfang. Je vierstelligem Code liegt die Liste einzeln im Speicher des Geraets
    // (der Code 3571 zaehlt so auch fuer die Gruppe 357 und die Hauptgruppe 35), sonst Seite fuer Seite aus der Liste der SEC. null bei
    // Abbruch, bereits geholte Codes bleiben gespeichert.
    private suspend fun branchenCiks(anfang: String, kuerzel: List<Pair<Long, String>>, kennung: String, ablage: Ablage): List<Long>? {
        val mitKuerzel = kuerzel.map { it.first }.toHashSet()
        // Mitgelieferte Zuordnung zuerst: kein Abruf der Branchenliste, erste Anzeige nach wenigen Abrufen; die Liste der SEC bleibt der Rueckfall
        sicZuordnung()?.let { z -> return BranchenPeer.ciksAusZuordnung(z, anfang).filter { it in mitKuerzel } }
        val alle = LinkedHashSet<Long>()
        for (code in BranchenPeer.sicCodes(anfang)) {
            val lKey = "peercode|$code"
            val gespeichert = ablage.frisch(lKey, 14 * TAG)?.split(',')?.mapNotNull { it.toLongOrNull() }
            if (gespeichert != null) { alle += gespeichert; continue }
            val vomCode = LinkedHashSet<Long>()
            for (s in 0 until BranchenPeer.MAX_SEITEN) {
                val seite = BranchenPeer.branchenSeiteLesen(text(BranchenPeer.branchenListeAdresse(code, s * BranchenPeer.SEITE), kennung) ?: return null)
                vomCode += seite
                if (seite.size < BranchenPeer.SEITE) break
            }
            val l = vomCode.filter { it in mitKuerzel }
            ablage.schreiben(lKey, l.joinToString(","))
            alle += l
        }
        return alle.toList()
    }

    private suspend fun tabelleBauen(
        b: BranchenPeer.Branche, heute: LocalDate, cik: Long, kennung: String, kuerzel: List<Pair<Long, String>>, branchenCiks: List<Long>,
    ): BranchenPeer.Tabelle? {
        val peers = BranchenPeer.peerListe(branchenCiks, kuerzel, cik)
        if (peers.size < BranchenPeer.MINDEST_PEERS + 1) return null
        val ciks = peers.map { it.first }.toHashSet()
        // Faellt eine Abfrage aus (Sperre, Netz), entsteht keine Tabelle: sie bliebe sonst sieben Tage ohne diese Spalte gespeichert
        suspend fun frame(taxonomie: String, begriff: String, einheit: String, periode: String): Map<Long, Double>? =
            text(BranchenPeer.framesAdresse(taxonomie, begriff, einheit, periode), kennung, leerBei404 = true)
                ?.let { t -> if (t.isEmpty()) emptyMap() else BranchenPeer.karte(BranchenPeer.framesLesen(t)).filterKeys { it in ciks } }
        // Jahr nach Deckung: das letzte abgeschlossene Kalenderjahr, bei zu wenigen Firmen mit Reingewinn das davor
        var jahr = BranchenPeer.frameJahr(heute)
        var gewinn = frame("us-gaap", "NetIncomeLoss", "USD", BranchenPeer.periodeJahr(jahr)) ?: return null
        if (!BranchenPeer.deckungGenuegt(gewinn.size, ciks.size)) {
            val alt = frame("us-gaap", "NetIncomeLoss", "USD", BranchenPeer.periodeJahr(jahr - 1)) ?: return null
            if (alt.size > gewinn.size) { gewinn = alt; jahr -= 1 }
        }
        if (gewinn.isEmpty()) return null
        val jp = BranchenPeer.periodeJahr(jahr)
        val vp = BranchenPeer.periodeJahr(jahr - 1)
        val cashflow = frame("us-gaap", "NetCashProvidedByUsedInOperatingActivities", "USD", jp) ?: return null
        val ek = frame("us-gaap", "StockholdersEquity", "USD", BranchenPeer.periodeBestand(jahr)) ?: return null
        // Umsatz: der Begriff mit Vorrang, je Firma der erste mit Wert in beiden Jahren (sonst nur im Berichtsjahr)
        val umsatz = HashMap<Long, Double>()
        val vorjahr = HashMap<Long, Double>()
        for (begriff in listOf("RevenueFromContractWithCustomerExcludingAssessedTax", "Revenues")) {
            val u = frame("us-gaap", begriff, "USD", jp) ?: return null
            val v = frame("us-gaap", begriff, "USD", vp) ?: return null
            for ((c, w) in u) {
                if (c in vorjahr) continue
                if (c !in umsatz || c in v) { umsatz[c] = w; v[c]?.let { vorjahr[c] = it } }
            }
        }
        // Marktwerte der ersten PREIS_PEERS Firmen (Dollar, ein Abruf je 100 Kuerzel)
        val marktwert = HashMap<Long, Double>()
        val nachKuerzel = peers.take(BranchenPeer.PREIS_PEERS).associate { it.second to it.first }
        for (teil in nachKuerzel.keys.toList().chunked(100)) {
            val q = ohneAbbruch { api.quotesBatchOnly(teil) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
            for ((sym, k) in q) {
                val c = nachKuerzel[sym] ?: continue
                if (k.nativeCurrency == "USD" && k.marketCap > 0) marktwert[c] = k.marketCap
            }
        }
        if (marktwert.isEmpty()) return null
        val zeilen = BranchenPeer.zeilen(Eingabe(gewinn, cashflow, ek, umsatz, vorjahr, marktwert), peers.map { it.first })
        return BranchenPeer.Tabelle(b.sic, b.beschreibung, jahr, zeilen)
    }
}
