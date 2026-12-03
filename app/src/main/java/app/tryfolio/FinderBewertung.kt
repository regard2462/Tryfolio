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
import app.tryfolio.ui.SeitenWaehrung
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

// Levermann-Punkte und Median der Bewertungsmodelle fuer den Aktienfinder (FinderScores.Bewertung). Sie werden mit denselben
// Funktionen und denselben Eingaben gerechnet wie auf der Wertpapierseite (modellEingabe, Levermann.berechne), deshalb steht
// hier derselbe Wert wie dort. Der Abruf kostet je Wert Profil, Abschluesse, Kurse und Zahlentermine: er laeuft nur fuer Werte, die eine
// Sortierung danach braucht, drei gleichzeitig, zwoelf Stunden gemerkt.
internal object FinderBewertungSpeicher {
    private const val GUELTIG_MS = 12 * 3_600_000L
    internal val eintraege = ConcurrentHashMap<String, Pair<Long, FinderScores.Bewertung>>()
    // Werte ohne Antwort (Profil fehlt): eine Stunde nicht erneut anfragen
    internal val ohneAntwort = ConcurrentHashMap<String, Long>()

    fun holen(symbol: String, jetzt: Long = System.currentTimeMillis()): FinderScores.Bewertung? =
        eintraege[symbol]?.takeIf { jetzt - it.first < GUELTIG_MS }?.second

    fun vorhanden(symbol: String, jetzt: Long = System.currentTimeMillis()): Boolean = holen(symbol, jetzt) != null

    fun kuerzlichOhneAntwort(symbol: String, jetzt: Long = System.currentTimeMillis()): Boolean =
        ohneAntwort[symbol]?.let { jetzt - it < 3_600_000L } == true
}

private val damodaranDatei: Damodaran.Datei? by lazy {
    runCatching { Damodaran.lesen(app.tryfolio.market.Daten.text(Damodaran.DATEI)) }.getOrNull()
}

// Rechnet beide Werte eines Titels; null, wenn das Profil nicht kam.
private suspend fun AppState.finderBewertungRechnen(s: String, fx: Map<String, Double>, tnx: Double?): FinderScores.Bewertung? {
    val p = runCatching { profileFor(s) }.getOrNull() ?: return null
    val jahre = jahresabschluesseOderNull(s).orEmpty()
    val quote = ohneAbbruch { market.kurseRoh(listOf(s))[s] }.getOrNull()
    val seite = SeitenWaehrung(Fmt.anzeigeWaehrung, fx)
    val kurse = ohneAbbruch { kurseNativ(s) }.getOrNull().orEmpty()
    val aktien = p.mehr.aktien.takeIf { it > 0 } ?: jahre.lastOrNull()?.aktien
    val splits = if (GewinnSchnitt.splitVerdacht(jahre, aktien)) ohneAbbruch { market.splits(s) }.getOrNull().orEmpty() else emptyList()
    val brancheKgv = damodaranDatei?.let { d -> Damodaran.branche(d, p.industry)?.werte?.lastOrNull() }
    // Modelle: wie rememberModellStand, ohne Waage (sie verschiebt nur die Schwellen des Urteils, nicht den Median)
    val gesamt = if (jahre.isEmpty()) null else {
        val lage = modellEingabe(p, quote, jahre, seite, riskFree * 100.0, ModellDaten(tnx, kurse, splits), brancheKgv, laenderPraemieFuer(p.country))
        Bewertungsmodelle085.auswerten(lage.eingabe, null, kennzahlenFehlen(p, quote)).gesamt
    }
    // Levermann: wie rememberLevermann, mit den Kursgroessen aus Tageskursen und Index
    val lev = if (jahre.isEmpty()) null else {
        val k = levermannKurse(this, s, p)
        val handel = quote?.nativeCurrency.orEmpty()
        val bericht = jahre.last().waehrung.ifBlank { p.financialCurrency }.ifBlank { handel }
        val schnitt = if (p.jeAktieGesperrt) null else berichtsKurs(quote?.nativePrice ?: 0.0, handel, bericht, seite)?.let { kk ->
            GewinnSchnitt.berechne(jahre, splits, p.mehr.aktien, kk)
        }
        Levermann.berechne(levermannEingabe(p, quote, jahre, schnitt, k, fx))
    }
    return FinderScores.bewertung(lev, gesamt) ?: FinderScores.Bewertung(null, 0, 0, null, 0)
}

// Holt Levermann und Modellmedian fuer die Titel, die sie noch nicht haben. fortschritt: 0 bis 1.
suspend fun AppState.finderBewertungHolen(symbole: List<String>, fortschritt: (Float) -> Unit) {
    if (symbole.isEmpty()) return
    val gleichzeitig = Semaphore(3)
    val fertig = AtomicInteger()
    val fx = market.fxKurse.value
    val tnx = ohneAbbruch { market.kurseRoh(listOf("^TNX"))["^TNX"]?.price }.getOrNull()?.takeIf { it > 0 && it < 30 }
    coroutineScope {
        symbole.map { s ->
            async {
                gleichzeitig.withPermit {
                    val jetzt = System.currentTimeMillis()
                    val b = if (FinderBewertungSpeicher.vorhanden(s, jetzt)) null else runCatching { finderBewertungRechnen(s, fx, tnx) }.getOrNull()
                    if (b != null) FinderBewertungSpeicher.eintraege[s] = jetzt to b
                    else if (!FinderBewertungSpeicher.vorhanden(s, jetzt)) FinderBewertungSpeicher.ohneAntwort[s] = jetzt
                    fortschritt(fertig.incrementAndGet().toFloat() / symbole.size)
                }
            }
        }.awaitAll()
    }
}
