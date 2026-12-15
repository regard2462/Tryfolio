package app.tryfolio.ui

import app.tryfolio.AppState
import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.PolitikWirkung0912
import app.tryfolio.engine.UmsatzLaender0912
import app.tryfolio.market.SecBericht
import app.tryfolio.market.SecInsider
import app.tryfolio.market.SecRueckfall
import app.tryfolio.market.Symbols
import app.tryfolio.market.TruthNews
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

// [0.88, Nr. 18] Daten fuer Politik und Makro im Wirkungsnetz: die Beitraege des Praesidenten (Archiv) und der Umsatz je Land aus den
// Jahresberichten der Werte im Depot. Der Bericht kommt zuerst aus dem Speicher des Geraets; fehlt er, wird er fuer hoechstens
// BERICHTE_NEU US-Werte der groessten Positionen geholt (die SEC-Abrufe der App mit Pause, eine Woche im Speicher). Werte ohne
// Bericht (Auslandswerte, Fonds) zaehlen nach ihrem Sitzland.
internal class PolitikStand(val ergebnis: PolitikWirkung0912.Ergebnis, val umsatz: Map<String, Pair<Int, Map<String, Double>>>)

private const val BERICHTE_NEU = 6
private const val BERICHT_FRIST_MS = 25_000L
private const val MAX_WERTE = 25
private const val ERSTE_SEITE_FRIST_MS = 30_000L

// Stufenweise (0.88): zuerst die Beitraege der ersten Archivseite mit dem gespeicherten Umsatz, dann die weiteren Seiten, zuletzt die
// Berichte, die erst geholt werden muessen. Jede Stufe geht an zwischen, damit die Groesse „Beitraege des Praesidenten“ nach wenigen
// Sekunden steht und nicht erst nach dem Holen der Berichte.
internal suspend fun politikLaden(
    state: AppState, bestand: List<Bestand>, namen: Map<String, Pair<String, String>>, zwischen: (PolitikStand) -> Unit = {},
): PolitikStand? = withContext(Dispatchers.Default) {
    val heute = LocalDate.now().toEpochDay()
    val namenZuA2 = UmsatzLaender0912.namenZuA2(namen)
    val kennung = SecInsider.kennung(state.settingsFlow.value.secKontakt)
    val umsatz = LinkedHashMap<String, Pair<Int, Map<String, Double>>>()
    val gross = bestand.sortedByDescending { it.gewicht }.take(MAX_WERTE)
    // Firmen, die ein Beitrag nennen kann: Name wie in TruthNews.firmen oder das Kuerzel (Dollarzeichen im Beitrag)
    val firmenListe = TruthNews.firmen()
    val firmen = HashMap<String, MutableList<String>>()
    for (b in bestand) {
        val s = b.wert.symbol
        Symbols.find(s)?.name?.trim()?.takeIf { it in firmenListe }?.let { firmen.getOrPut(it) { ArrayList() } += s }
        app.tryfolio.engine.ChartEreignisseZusatz.kuerzelFuerBeitraege(s)?.let { firmen.getOrPut(it) { ArrayList() } += s }
    }
    fun baue(beitraege: List<app.tryfolio.market.TruthArchiv.Beitrag>): PolitikStand? {
        val eingabe = PolitikWirkung0912.Eingabe(
            posts = beitraege.map { PolitikWirkung0912.Post(nyTagVon(it.zeit), it.text, it.link) }, heute = heute, laenderNamen = namenZuA2,
            landName = { a2, de -> namen[a2]?.let { if (de) it.first else it.second } ?: a2 },
            firmen = firmen, umsatz = umsatz.toMap(),
            datum = { tag, _ -> Fmt.date(LocalDate.ofEpochDay(tag).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()) },
            firmenListe = firmenListe,
        )
        val erg = PolitikWirkung0912.aufbauen(eingabe)
        return if (erg.leer && umsatz.isEmpty()) null else PolitikStand(erg, umsatz.toMap())
    }
    fun aufnehmen(b: Bestand, e: app.tryfolio.market.Firmenberichte.Ergebnis?) {
        val bericht = e?.takeIf { it.status == SecBericht.Status.OK }?.bericht ?: return
        val a = UmsatzLaender0912.anteile(bericht.regionen, bericht.regionenStatus, b.wert.sitz, namenZuA2)
        if (a.isNotEmpty()) umsatz[b.wert.symbol] = bericht.jahr to a
    }
    // Stufe 1: gespeicherte Berichte und die erste Archivseite
    val fehlen = ArrayList<Bestand>()
    for (b in gross) {
        val e = runCatching { state.firmenberichte.gespeichert(b.wert.symbol) }.getOrNull()
        if (e == null) fehlen += b else aufnehmen(b, e)
    }
    val erste = withTimeoutOrNull(ERSTE_SEITE_FRIST_MS) { runCatching { state.copy?.truth() }.getOrNull() }.orEmpty().filter { !it.geloescht }
    var stand = baue(erste)
    stand?.let(zwischen)
    // Stufe 2: weitere Archivseiten (die erste liegt im Speicher des Archivs)
    val posts = truthBeitraege(state).ifEmpty { erste }
    if (posts.size != erste.size) { stand = baue(posts); stand?.let(zwischen) }
    // Stufe 3: fehlende Berichte, hoechstens BERICHTE_NEU, je Bericht eine Meldung
    if (kennung != null) {
        var neu = 0
        for (b in fehlen) {
            if (neu >= BERICHTE_NEU) break
            if (!SecRueckfall.US_KUERZEL.matches(b.wert.symbol)) continue
            neu++
            val e = withTimeoutOrNull(BERICHT_FRIST_MS) { runCatching { state.firmenberichte.laden(b.wert.symbol, b.name, true, state.isinFor(b.wert.symbol)) }.getOrNull() }
            val vorher = umsatz.size
            aufnehmen(b, e)
            if (umsatz.size != vorher) { stand = baue(posts); stand?.let(zwischen) }
        }
    }
    stand
}
