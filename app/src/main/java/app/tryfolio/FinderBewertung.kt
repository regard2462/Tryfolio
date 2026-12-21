package app.tryfolio

import app.tryfolio.engine.Bewertungsmodelle
import app.tryfolio.engine.Bewertungsmodelle085
import app.tryfolio.engine.Damodaran
import app.tryfolio.engine.FinderScores
import app.tryfolio.engine.GewinnSchnitt
import app.tryfolio.engine.Levermann
import app.tryfolio.market.ohneAbbruch
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.ModellDaten
import app.tryfolio.ui.modellDatenLaden
import app.tryfolio.ui.SeitenWaehrung
import app.tryfolio.ui.SpannenSpeicher
import app.tryfolio.ui.berichtsKurs
import app.tryfolio.ui.kennzahlenFehlen
import app.tryfolio.ui.laenderPraemieFuer
import app.tryfolio.ui.levermannEingabe
import app.tryfolio.ui.levermannKurse
import app.tryfolio.ui.modellEingabe
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// Levermann points and median of the valuation models for the stock finder (FinderScores.Bewertung). They are computed with the same
// functions and the same inputs as on the security page (modellEingabe, Levermann.berechne), therefore the same value
// is here as there. The fetch costs per security profile, statements, prices and earnings dates: it runs only for securities that a
// sort by it needs, three at the same time, remembered for twelve hours.
internal object FinderBewertungSpeicher {
    private const val GUELTIG_MS = 12 * 3_600_000L
    internal val eintraege = ConcurrentHashMap<String, Pair<Long, FinderScores.Bewertung>>()
    // Securities without a response (profile missing): do not request again for one hour
    internal val ohneAntwort = ConcurrentHashMap<String, Long>()

    fun holen(symbol: String, jetzt: Long = System.currentTimeMillis()): FinderScores.Bewertung? =
        eintraege[symbol]?.takeIf { jetzt - it.first < GUELTIG_MS }?.second

    // [0.90] A simplified entry no longer applies as soon as the page has loaded the historical bands: then the finder recomputes with them
    fun vorhanden(symbol: String, jetzt: Long = System.currentTimeMillis()): Boolean {
        val b = holen(symbol, jetzt) ?: return false
        return !(b.vereinfacht && SpannenSpeicher.holen(symbol, jetzt) != null)
    }

    fun kuerzlichOhneAntwort(symbol: String, jetzt: Long = System.currentTimeMillis()): Boolean =
        ohneAntwort[symbol]?.let { jetzt - it < 3_600_000L } == true
}

private val damodaranDatei: Damodaran.Datei? by lazy {
    runCatching { Damodaran.lesen(app.tryfolio.market.Daten.text(Damodaran.DATEI)) }.getOrNull()
}

// Computes both values of a title; null if the profile did not come.
private suspend fun AppState.finderBewertungRechnen(s: String, fx: Map<String, Double>): FinderScores.Bewertung? {
    val p = runCatching { profileFor(s) }.getOrNull() ?: return null
    val jahre = jahresabschluesseOderNull(s).orEmpty()
    val quote = ohneAbbruch { market.kurseRoh(listOf(s))[s] }.getOrNull()
    val seite = SeitenWaehrung(Fmt.anzeigeWaehrung, fx)
    val kurse = ohneAbbruch { kurseNativ(s) }.getOrNull().orEmpty()
    val aktien = p.mehr.aktien.takeIf { it > 0 } ?: jahre.lastOrNull()?.aktien
    val splits = if (GewinnSchnitt.splitVerdacht(jahre, aktien)) ohneAbbruch { market.splits(s) }.getOrNull().orEmpty() else emptyList()
    val brancheKgv = damodaranDatei?.let { d -> Damodaran.branche(d, p.industry)?.werte?.lastOrNull() }
    // Models: like rememberModellStand, without Waage (it only shifts the thresholds of the verdict, not the median)
    var vereinfacht = false
    val gesamt = if (jahre.isEmpty()) null else {
        // [0.90] The same input as page and dossier, so that the list states the same median: if the page's historical bands are in memory
        // (SpannenSpeicher),
        // the finder computes with them; otherwise the median follows the annual statements and the entry counts as simplified
        // [0.90] If the full state of the page is in memory (ModellRohSpeicher: bands and SEC reference dates), the finder computes with it,
        // without a fetch: then the list states the same number as the page
        val daten = modellDatenLaden(this, s, quote, p, jahre, schlank = !app.tryfolio.ui.ModellRohSpeicher.liegtVor(s))
        vereinfacht = daten.vereinfacht
        val lage = modellEingabe(p, quote, jahre, seite, riskFree * 100.0, daten, brancheKgv, laenderPraemieFuer(p.country))
        Bewertungsmodelle085.auswerten(lage.eingabe, null, kennzahlenFehlen(p, quote)).gesamt
    }
    // Levermann: like rememberLevermann, with the price figures from daily prices and index
    val lev = if (jahre.isEmpty()) null else {
        val k = levermannKurse(this, s, p)
        val handel = quote?.nativeCurrency.orEmpty()
        val bericht = jahre.last().waehrung.ifBlank { p.financialCurrency }.ifBlank { handel }
        val schnitt = if (p.jeAktieGesperrt) null else berichtsKurs(quote?.nativePrice ?: 0.0, handel, bericht, seite)?.let { kk ->
            GewinnSchnitt.berechne(jahre, splits, p.mehr.aktien, kk)
        }
        Levermann.berechne(levermannEingabe(p, quote, jahre, schnitt, k, fx))
    }
    return FinderScores.bewertung(lev, gesamt, vereinfacht) ?: FinderScores.Bewertung(null, 0, 0, null, 0)
}

// Fetches Levermann and model median for the titles that do not have them yet. fortschritt: 0 to 1.
suspend fun AppState.finderBewertungHolen(symbole: List<String>, fortschritt: (Float) -> Unit) {
    if (symbole.isEmpty()) return
    val gleichzeitig = Semaphore(3)
    val fertig = AtomicInteger()
    val fx = market.fxKurse.value
    coroutineScope {
        symbole.map { s ->
            async {
                gleichzeitig.withPermit {
                    val jetzt = System.currentTimeMillis()
                    val b = if (FinderBewertungSpeicher.vorhanden(s, jetzt)) null else runCatching { finderBewertungRechnen(s, fx) }.getOrNull()
                    if (b != null) FinderBewertungSpeicher.eintraege[s] = jetzt to b
                    else if (!FinderBewertungSpeicher.vorhanden(s, jetzt)) FinderBewertungSpeicher.ohneAntwort[s] = jetzt
                    fortschritt(fertig.incrementAndGet().toFloat() / symbole.size)
                }
            }
        }.awaitAll()
    }
}
