package app.tryfolio.market

import app.tryfolio.engine.Rohstoffprofil
import app.tryfolio.market.SecBericht.Status
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.InputStream

// Abruf und Speicher der Firmenangaben aus den Jahresberichten der SEC (Segmente, Regionen, Grosskunden) und der
// Konzernmutter aus GLEIF. Abgerufen wird nur, wenn die Karte geoeffnet wird; das Ergebnis liegt je Wert auf dem Geraet.
// Die SEC wird hoechstens einmal je Woche gefragt und der Bericht nur gelesen, wenn ein neuer vorliegt; die Mutter wird
// hoechstens monatlich erneuert. Netz, Speicher, Uhr und Pause sind einspeisbar.
interface FirmenAbruf {
    // Antworttext der SEC (Kennung mit Kontakt gehoert in die Umsetzung); null bei Fehler
    suspend fun sec(url: String): String?

    // Antwort der SEC als Strom; null bei Fehler
    suspend fun secStrom(url: String, lesen: (InputStream) -> Xbrl.Gelesen): Xbrl.Gelesen?

    // Jahresbericht (HTML) als Text, nur bis zum Abschnitt Risk Factors und hoechstens SecBericht.MAX_TEXT_BYTES entpackt;
    // null bei Fehler. Ohne eigene Umsetzung gilt der ganze Text der Antwort.
    suspend fun secAbschnitt(url: String): String? = sec(url)

    // Jahresbericht (HTML) bis kurz hinter den Beginn der Risikofaktoren (BerichtText.lesenBericht); null bei Fehler.
    // Ohne eigene Umsetzung gilt der ganze Text der Antwort.
    suspend fun secBericht(url: String): String? = sec(url)

    // Antworttext von GLEIF ohne Kennung; null bei Fehler
    suspend fun gleif(url: String): String?
}

interface FirmenSpeicher {
    fun lesen(name: String): String?
    fun schreiben(name: String, text: String)
}

class Firmenberichte(
    private val abruf: FirmenAbruf,
    private val speicher: FirmenSpeicher,
    private val jetzt: () -> Long,
    private val warte: suspend (Long) -> Unit = { delay(it) },
) {
    companion object {
        const val WOCHE_MS = 7 * 86_400_000L
        const val MONAT_MS = 30 * 86_400_000L
        const val SEC_DATEI = "sec_bericht.json"
        const val GLEIF_DATEI = "gleif.json"
        // Hoechstens zwei Abrufe je Sekunde bei der SEC
        const val PAUSE_MS = 500L
        private const val MAX_WERTE = 300
    }

    // sd und roh: Angaben zu Rohstoffen aus den Einreichungen (siehe SecBericht.Eintrag)
    class Ergebnis(val status: Status, val bericht: SecBericht.Auswertung? = null, val sd: String = "", val roh: List<String> = emptyList())

    private val sperre = Mutex()
    private var sec: MutableMap<String, SecBericht.Eintrag>? = null
    private var gleif: MutableMap<String, Gleif.Eintrag>? = null
    private var kuerzel: String? = null
    private var abrufe = 0

    private suspend fun secText(url: String): String? {
        if (abrufe++ > 0) warte(PAUSE_MS)
        return abruf.sec(url)
    }

    private fun secStand(): MutableMap<String, SecBericht.Eintrag> =
        sec ?: (speicher.lesen(SEC_DATEI)?.let { SecBericht.lesen(it) }?.werte?.toMutableMap() ?: HashMap()).also { sec = it }

    private fun secSpeichern(m: MutableMap<String, SecBericht.Eintrag>) {
        if (m.size > MAX_WERTE) m.entries.sortedBy { it.value.abgerufen }.take(m.size - MAX_WERTE).forEach { m.remove(it.key) }
        runCatching { speicher.schreiben(SEC_DATEI, SecBericht.schreiben(SecBericht.Datei(m))) }
    }

    // [0.83] Ein gespeicherter Bericht in altem Format wird neu gelesen (Segmentgewinne kamen erst mit FORMAT 1)
    internal fun formatAktuell(e: SecBericht.Eintrag): Boolean = e.bericht == null || e.bericht.format >= SecBericht.FORMAT

    private fun ergebnis(e: SecBericht.Eintrag) = Ergebnis(Status.entries.getOrElse(e.status) { Status.FEHLER }, e.bericht, e.sd, e.roh)

    // Was ohne Abruf bekannt ist; null ohne gespeicherten Stand
    suspend fun gespeichert(symbol: String): Ergebnis? = sperre.withLock { secStand()[symbol]?.let { ergebnis(it) } }

    // Gespeicherte Einreichung (CIK, Archivnummer) des juengsten Jahresberichts; null ohne gespeicherten Stand (Verflechtungen)
    suspend fun einreichung(symbol: String): Pair<String, String>? =
        sperre.withLock { secStand()[symbol]?.takeIf { it.cik.isNotBlank() && it.acc.isNotBlank() }?.let { it.cik to it.acc } }

    // Ausblick des Managements aus der juengsten Pressemitteilung zu den Quartalszahlen (8-K, Punkt 2.02). Nur mit gespeichertem
    // Stand der Firma (CIK) und Kontaktadresse (mitSec); je Wert hoechstens einmal pro Woche abgefragt, bis zum Neustart gemerkt.
    private val ausblickStand = HashMap<String, Pair<Long, Ausblick.Fund?>>()

    suspend fun ausblick(symbol: String, mitSec: Boolean): Ausblick.Fund? = sperre.withLock {
        val t = jetzt()
        ausblickStand[symbol]?.takeIf { t - it.first < WOCHE_MS }?.let { return@withLock it.second }
        if (!mitSec) return@withLock null
        val cik = secStand()[symbol]?.cik?.takeIf { it.isNotBlank() } ?: return@withLock null
        var netzFehler = false
        val fund = runCatching {
            val liste = secText(SecBericht.submissionsAdresse(cik)) ?: run { netzFehler = true; return@runCatching null }
            val (acc, datum) = Ausblick.juengsteErgebnismeldung(liste) ?: return@runCatching null
            val verz = secText(SecBericht.verzeichnisAdresse(cik, acc)) ?: run { netzFehler = true; return@runCatching null }
            val datei = Ausblick.pressemitteilung(verz) ?: return@runCatching null
            val html = secText(SecBericht.archivAdresse(cik, acc, datei)) ?: run { netzFehler = true; return@runCatching null }
            Ausblick.lesen(html, datum)
        }.onFailure { netzFehler = true }.getOrNull()
        // Ein Netzfehler wird nicht gemerkt (sonst bliebe der Ausblick bis zum Neustart weg), ein Wert ohne Ausblick schon
        if (!netzFehler) ausblickStand[symbol] = t to fund
        fund
    }

    // [0.82] Protokoll der Telefonkonferenz aus der Anlage mit vorbereiteten Aussagen zur juengsten Quartalsmeldung (8-K, Punkt 2.02).
    // Wie der Ausblick: nur mit gespeichertem Stand der Firma (CIK) und Kontaktadresse, hoechstens drei Abrufe (Liste, Verzeichnis,
    // Anlage), je Wert einmal pro Woche, bis zum Neustart gemerkt. Ein Netzfehler wird nicht gemerkt.
    private val transkriptStand = HashMap<String, Pair<Long, Transkripte.Protokoll?>>()

    suspend fun transkript(symbol: String, mitSec: Boolean): Transkripte.Protokoll? = sperre.withLock {
        val t = jetzt()
        transkriptStand[symbol]?.takeIf { t - it.first < WOCHE_MS }?.let { return@withLock it.second }
        if (!mitSec) return@withLock null
        val cik = secStand()[symbol]?.cik?.takeIf { it.isNotBlank() } ?: return@withLock null
        var netzFehler = false
        val fund = runCatching {
            val liste = secText(SecBericht.submissionsAdresse(cik)) ?: run { netzFehler = true; return@runCatching null }
            val (acc, datum) = Ausblick.juengsteErgebnismeldung(liste) ?: return@runCatching null
            val verz = secText(SecBericht.verzeichnisAdresse(cik, acc)) ?: run { netzFehler = true; return@runCatching null }
            val datei = Transkripte.anlage(verz) ?: return@runCatching null
            val html = secText(SecBericht.archivAdresse(cik, acc, datei)) ?: run { netzFehler = true; return@runCatching null }
            Transkripte.lesen(html, datum)
        }.onFailure { netzFehler = true }.getOrNull()
        if (!netzFehler) transkriptStand[symbol] = t to fund
        fund
    }

    // Texte aus dem juengsten 10-K (Geschaeftsmodell, Segmente, Wettbewerber, Risikoueberschriften), nur oeffentliche SEC-Seiten.
    // Wie der Ausblick: nur mit gespeichertem Stand der Firma (CIK) und Kontaktadresse, je Wert hoechstens einmal pro Woche, bis zum Neustart
    // gemerkt; ein Netzfehler oder eine Absage der SEC (403, 429) wird nicht gemerkt und der Teil entfaellt.
    private val firmentextStand = HashMap<String, Pair<Long, BerichtText.Firmentext?>>()

    suspend fun firmentext(symbol: String, mitSec: Boolean): BerichtText.Firmentext? = sperre.withLock {
        val t = jetzt()
        firmentextStand[symbol]?.takeIf { t - it.first < WOCHE_MS }?.let { return@withLock it.second }
        if (!mitSec) return@withLock null
        val eintrag = secStand()[symbol]
        val cik = eintrag?.cik?.takeIf { it.isNotBlank() } ?: return@withLock null
        var netzFehler = false
        val fund = runCatching {
            val subs = secText(SecBericht.submissionsAdresse(cik)) ?: run { netzFehler = true; return@runCatching null }
            val jb = SecBericht.juengsterJahresbericht(subs) ?: return@runCatching null
            if (!jb.form.startsWith("10-K")) return@runCatching null
            val dok = SecBericht.hauptdokument(subs, jb.acc) ?: return@runCatching null
            if (abrufe++ > 0) warte(PAUSE_MS)
            val html = abruf.secBericht(SecBericht.archivAdresse(cik, jb.acc, dok.datei)) ?: run { netzFehler = true; return@runCatching null }
            val namen = eintrag?.bericht?.segmente?.filter { it.k == 0 }?.map { it.n }.orEmpty()
            BerichtText.auszug(html, jb.form, jb.eingang, namen)
        }.onFailure { netzFehler = true }.getOrNull()
        if (!netzFehler) firmentextStand[symbol] = t to fund
        fund
    }

    // Auswertung des juengsten Jahresberichts. mitSec false: keine Kontaktadresse, dann nur der gespeicherte Stand.
    suspend fun laden(symbol: String, name: String, mitSec: Boolean, isin: String = ""): Ergebnis = sperre.withLock {
        val stand = secStand()
        val alt = stand[symbol]
        val t = jetzt()
        if (alt != null && t - alt.abgerufen < WOCHE_MS && (formatAktuell(alt) || !mitSec)) return@withLock ergebnis(alt)
        if (!mitSec) return@withLock alt?.let { ergebnis(it) } ?: Ergebnis(Status.OHNE_KONTAKT)
        abrufe = 0

        var cik = alt?.cik.orEmpty()
        if (cik.isEmpty()) {
            val liste = kuerzel ?: secText(SecFormen.KUERZEL)?.also { kuerzel = it } ?: return@withLock alt?.let { ergebnis(it) } ?: Ergebnis(Status.FEHLER)
            cik = SecBericht.cikAusListe(liste, symbol, name).orEmpty()
            // Ist die Boersennotiz eine Tochter, zaehlt der Bericht der Konzernmutter (GLEIF) mit gleichem Namenstest
            if (cik.isEmpty() && isin.length == 12) {
                mutterOhneSperre(symbol, isin)?.let { cik = SecBericht.cikAusListe(liste, "", it.name).orEmpty() }
            }
            if (cik.isEmpty()) {
                val e = SecBericht.Eintrag(abgerufen = t, status = Status.KEIN_SEC.ordinal)
                stand[symbol] = e; secSpeichern(stand)
                return@withLock ergebnis(e)
            }
        }
        val subs = secText(SecBericht.submissionsAdresse(cik)) ?: return@withLock alt?.let { ergebnis(it) } ?: Ergebnis(Status.FEHLER)
        val neu = SecBericht.juengsterJahresbericht(subs)
        val sd = SecBericht.sdDatum(subs, 1970 + (t / 31_556_952_000L).toInt())
        if (neu == null) {
            val e = SecBericht.Eintrag(abgerufen = t, cik = cik, status = Status.KEIN_BERICHT.ordinal, sd = sd)
            stand[symbol] = e; secSpeichern(stand)
            return@withLock ergebnis(e)
        }
        // Derselbe Bericht wie beim letzten Mal: nur die Nachfrage vermerken
        // (Rohstoffabschnitt nur lesen, wenn er fuer diese Einreichung noch nicht gelesen ist)
        val roh = if (alt != null && alt.rohAcc == neu.acc) alt.roh else rohstoffeAusBericht(cik, subs, neu.acc)
        if (alt != null && alt.acc == neu.acc && alt.status != Status.FEHLER.ordinal && formatAktuell(alt)) {
            val e = SecBericht.Eintrag(t, cik, alt.acc, alt.status, alt.bericht, alt.eingang, sd, roh, neu.acc)
            stand[symbol] = e; secSpeichern(stand)
            return@withLock ergebnis(e)
        }
        fun ablegen(status: Status, b: SecBericht.Auswertung? = null): Ergebnis {
            val e = SecBericht.Eintrag(t, cik, neu.acc, status.ordinal, b, neu.eingang, sd, roh, neu.acc)
            stand[symbol] = e; secSpeichern(stand)
            return ergebnis(e)
        }
        val index = secText(SecBericht.verzeichnisAdresse(cik, neu.acc)) ?: return@withLock alt?.let { ergebnis(it) } ?: Ergebnis(Status.FEHLER)
        val inst = SecBericht.instanzDatei(index) ?: return@withLock ablegen(Status.KEIN_BERICHT)
        if (inst.groesse > SecBericht.MAX_BYTES) return@withLock ablegen(Status.ZU_GROSS)
        if (abrufe++ > 0) warte(PAUSE_MS)
        val gelesen = abruf.secStrom(SecBericht.archivAdresse(cik, neu.acc, inst.datei)) { Xbrl.lesenGrenze(it, SecBericht.MAX_BYTES) }
            ?: return@withLock alt?.let { ergebnis(it) } ?: Ergebnis(Status.FEHLER)
        when (gelesen) {
            is Xbrl.Gelesen.Gross -> ablegen(Status.ZU_GROSS)
            is Xbrl.Gelesen.Ok -> {
                val b = runCatching { Xbrl.auswerten(gelesen.roh) }.getOrNull()
                if (b == null) ablegen(Status.NICHT_LESBAR) else ablegen(Status.OK, b)
            }
        }
    }

    // [0.76] Rohstoffe, die der Rohstoffabschnitt des Jahresberichts nennt (Text des Hauptdokuments, nur bis Risk Factors und MAX_TEXT_BYTES; die Groesse in der Einreichungsliste ist die der ganzen
    // Einreichung und sagt nichts ueber das Hauptdokument);
    // leer bei Fehler
    private suspend fun rohstoffeAusBericht(cik: String, subs: String, acc: String): List<String> {
        val d = SecBericht.hauptdokument(subs, acc) ?: return emptyList()
        if (abrufe++ > 0) warte(PAUSE_MS)
        val text = abruf.secAbschnitt(SecBericht.archivAdresse(cik, acc, d.datei)) ?: return emptyList()
        return runCatching { Rohstoffprofil.ausJahresbericht(text) }.getOrDefault(emptyList())
    }

    private fun gleifStand(): MutableMap<String, Gleif.Eintrag> =
        gleif ?: (speicher.lesen(GLEIF_DATEI)?.let { Gleif.lesen(it) }?.werte?.toMutableMap() ?: HashMap()).also { m ->
            gleif = m
            m.values.forEach { Gleif.landMerken(it.isin, it.land) }
        }

    // Konzernmutter laut GLEIF; null ohne gemeldete Mutter, ohne ISIN oder bei Fehler ohne gespeicherten Stand
    suspend fun mutter(symbol: String, isin: String): Gleif.Mutter? = sperre.withLock { mutterOhneSperre(symbol, isin) }

    private suspend fun mutterOhneSperre(symbol: String, isin: String): Gleif.Mutter? {
        if (isin.length != 12) return null
        val stand = gleifStand()
        val alt = stand[symbol]?.takeIf { it.isin == isin }
        val t = jetzt()
        if (alt != null && t - alt.abgerufen < MONAT_MS) return alt.mutter
        fun ablegen(m: Gleif.Mutter?, land: String = ""): Gleif.Mutter? {
            Gleif.landMerken(isin, land)
            stand[symbol] = Gleif.Eintrag(t, isin, m, land.uppercase())
            if (stand.size > MAX_WERTE) stand.entries.sortedBy { it.value.abgerufen }.take(stand.size - MAX_WERTE).forEach { stand.remove(it.key) }
            runCatching { speicher.schreiben(GLEIF_DATEI, Gleif.schreiben(Gleif.Datei(stand))) }
            return m
        }
        val antwort = abruf.gleif(Gleif.leiSuche(isin)) ?: return alt?.mutter
        val eigen = Gleif.satzLesen(antwort) ?: return ablegen(null)
        val link = eigen.oberste ?: eigen.direkt ?: return ablegen(null, eigen.land)
        val muttertext = abruf.gleif(link) ?: return alt?.mutter
        return ablegen(Gleif.mutterVon(eigen, Gleif.satzLesen(muttertext)), eigen.land)
    }
}
