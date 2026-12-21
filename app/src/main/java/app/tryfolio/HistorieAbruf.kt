package app.tryfolio

import app.tryfolio.engine.Positionierung
import app.tryfolio.engine.RezessionNyFed
import app.tryfolio.engine.XlsLeser
import app.tryfolio.market.MarketApi
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

// Long series from the data bundle, continued on the user's device (terms of the sources permit the automatic
// fetch): recession probability of the New York Fed. The loaded state is on the device; without network it or
// the shipped file applies.
internal object HistorieSpeicher {
    val netz by lazy { MarketApi() }
    val nyFedSperre = Mutex()
    @Volatile var nyFed: RezessionNyFed.Reihe? = null
    @Volatile var nyFedGeprueft = 0L
    @Volatile var nyFedFehler = 0L

    const val TAG_MS = 86_400_000L
    const val STUNDE_MS = 3_600_000L
}

// Recession probability from the yield curve: immediately the newer of the shipped file and the state on the device,
// at most once a day (after an error only again after one hour) the current allmonth.xls.
suspend fun AppState.nyFedRezession(): RezessionNyFed.Reihe? = HistorieSpeicher.nyFedSperre.withLock {
    val sp = HistorieSpeicher
    val datei = SichereDatei(File(store.ordner, "nyfed-rezession.txt"))
    if (sp.nyFed == null) {
        // First line: time of the last fetch, then the series
        val gespeichert = withContext(Dispatchers.IO) { runCatching { datei.lesen().toString(Charsets.UTF_8) }.getOrNull() }
        sp.nyFedGeprueft = gespeichert?.substringBefore('\n')?.toLongOrNull() ?: 0L
        sp.nyFed = RezessionNyFed.neuere(RezessionNyFed.datei, gespeichert?.substringAfter('\n')?.let(RezessionNyFed::lesen))
    }
    val jetzt = System.currentTimeMillis()
    if (jetzt - sp.nyFedGeprueft < sp.TAG_MS && jetzt >= sp.nyFedGeprueft) return@withLock sp.nyFed
    if (jetzt - sp.nyFedFehler < sp.STUNDE_MS) return@withLock sp.nyFed
    val neu = runCatching {
        sp.netz.datei(RezessionNyFed.ADRESSE, 2_000_000)?.let { b -> withContext(Dispatchers.Default) { RezessionNyFed.ausTabelle(XlsLeser.tabelle(b, 0, 6)) } }
    }.getOrNull()
    if (neu == null) {
        sp.nyFedFehler = jetzt
        return@withLock sp.nyFed
    }
    sp.nyFed = RezessionNyFed.neuere(sp.nyFed, neu)
    sp.nyFedGeprueft = jetzt
    val text = jetzt.toString() + "\n" + RezessionNyFed.schreiben(neu)
    withContext(Dispatchers.IO) { runCatching { datei.schreiben(text.toByteArray(Charsets.UTF_8)) } }
    sp.nyFed
}

// Without a fetch: what is already known (for the first build)
fun nyFedRezessionBekannt(): RezessionNyFed.Reihe? = HistorieSpeicher.nyFed ?: RezessionNyFed.datei

// Positioning on the futures markets: CFTC archive from the data bundle, plus in one query all weeks after its
// last week (without archive three years). nur: only these markets.
internal suspend fun positionierungLaden(nur: Set<String>?): List<Positionierung.Lage> {
    val p = Positionierung
    val maerkte = p.MAERKTE.filter { nur == null || it.first in nur }
    if (maerkte.isEmpty()) return emptyList()
    val archiv = p.archiv
    val jetzt = System.currentTimeMillis()
    val seitMs = maerkte.minOf { (k, _) -> archiv[k]?.lastOrNull()?.first ?: (jetzt - 3 * 366 * HistorieSpeicher.TAG_MS) }
    val seit = java.time.LocalDate.ofEpochDay(seitMs / HistorieSpeicher.TAG_MS)
    val neu = runCatching {
        HistorieSpeicher.netz.anfrage(p.adresseSeit(maerkte.map { it.second }, seit), mapOf("Accept" to "application/json")).takeIf { it.ok }?.text
    }.getOrNull()?.let(p::lesenMehrere).orEmpty()
    return withContext(Dispatchers.Default) { maerkte.mapNotNull { (k, code) -> p.lageLang(k, archiv[k].orEmpty(), neu[code].orEmpty(), jetzt) } }
}
