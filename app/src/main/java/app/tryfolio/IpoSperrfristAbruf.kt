package app.tryfolio

import app.tryfolio.engine.IpoSperrfristen
import app.tryfolio.market.SecInsider
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

// Lock-up periods that end soon (0.78): per IPO the prospectus at the SEC is read once (contact address
// under Zugaenge as with all SEC fetches) and the result remembered on the device. Per load only a few new
// prospectuses, the largest offerings first.
internal object IpoSperrfristSpeicher {
    val sperre = Mutex()
    @Volatile var gelesen: Map<String, IpoSperrfristen.Gelesen>? = null
    // Names of the IPOs whose prospectus states no fixed period (state of the last run)
    @Volatile var ohneFrist: List<String> = emptyList()
}

// null without a contact address. zwischenstand: the list after every prospectus read.
suspend fun AppState.ipoLockups(zwischenstand: (List<IpoSperrfristen.Eintrag>) -> Unit = {}): List<IpoSperrfristen.Eintrag>? = IpoSperrfristSpeicher.sperre.withLock {
    if (SecInsider.identifierOf(settingsFlow.value.secKontakt) == null) return@withLock null
    val sp = IpoSperrfristSpeicher
    val datei = SichereDatei(File(store.ordner, "ipo-sperrfristen.txt"))
    var gelesen = sp.gelesen ?: withContext(Dispatchers.IO) {
        runCatching { IpoSperrfristen.readFrom(datei.readFrom().toString(Charsets.UTF_8)) }.getOrDefault(emptyMap())
    }.also { sp.gelesen = it }
    val heute = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York")).toEpochDay()
    val kandidaten = IpoSperrfristen.candidatesFor(pastIpoCalendar(IpoSperrfristen.MONATE), heute)
    val jetzt = System.currentTimeMillis()
    val offen = IpoSperrfristen.openOnes(kandidaten, gelesen, jetzt)
    if (offen.isNotEmpty()) zwischenstand(IpoSperrfristen.listEntries(kandidaten, gelesen, heute))
    var geaendert = false
    // If the SEC's symbol list does not respond, nothing is read and nothing remembered
    val listeDa = offen.isEmpty() || ipoCik("AAPL") != null
    // A fetch without a response counts as „ohne Ergebnis“ (no result), but is already tried again the next day
    val baldWieder = jetzt - (IpoSperrfristen.ERNEUT_TAGE - 1) * 86_400_000L
    var fehlschlaege = 0
    if (listeDa) for (a in offen) {
        val cik = ipoCik(a.symbol)
        var zeit = jetzt
        var auszug: app.tryfolio.engine.IpoProspekt.Auszug? = null
        if (cik != null) {
            delay(200)
            val doks = ipoDocuments(cik).orEmpty()
            val wahl = app.tryfolio.engine.IpoProspekt.choiceOf(doks)
            if (wahl != null) auszug = ipoProspectus(doks)
            if (doks.isEmpty() || (wahl != null && auszug == null)) { zeit = baldWieder; fehlschlaege++ } else fehlschlaege = 0
        }
        gelesen = gelesen + (IpoSperrfristen.keyOf(a) to IpoSperrfristen.lockupFromExcerpt(auszug, zeit))
        sp.gelesen = gelesen
        geaendert = true
        sp.ohneFrist = IpoSperrfristen.missingLockup(kandidaten, gelesen)
        zwischenstand(IpoSperrfristen.listEntries(kandidaten, gelesen, heute))
        // Three fetches in a row without a response: the SEC is not reachable or is braking, do not ask further
        if (fehlschlaege >= 3) break
    }
    if (geaendert) {
        // Keep only IPOs that are still in view
        val behalten = kandidaten.map { IpoSperrfristen.keyOf(it) }.toSet()
        val text = IpoSperrfristen.writeOut(gelesen.filterKeys { it in behalten })
        withContext(Dispatchers.IO) { runCatching { datei.writeOut(text.toByteArray(Charsets.UTF_8)) } }
    }
    sp.ohneFrist = IpoSperrfristen.missingLockup(kandidaten, gelesen)
    IpoSperrfristen.listEntries(kandidaten, gelesen, heute)
}
