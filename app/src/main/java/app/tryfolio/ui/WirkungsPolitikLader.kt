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

// [0.88, no. 18] Data for politics and macro in the impact network: the President's posts (archive) and the revenue per country from the
// annual reports of the securities in the portfolio. The report comes from the device's storage first; if missing, it is fetched for at most
// BERICHTE_NEU US securities of the largest positions (the app's SEC fetches with a pause, one week in storage). Securities without a
// report (foreign securities, funds) count by their country of domicile.
internal class PolitikStand(val ergebnis: PolitikWirkung0912.Ergebnis, val umsatz: Map<String, Pair<Int, Map<String, Double>>>)

private const val BERICHTE_NEU = 6
private const val BERICHT_FRIST_MS = 25_000L
private const val MAX_WERTE = 25
private const val ERSTE_SEITE_FRIST_MS = 30_000L

// In stages (0.88): first the posts of the first archive page with the stored revenue, then the further pages, finally the
// reports that have to be fetched first. Each stage goes to zwischen, so that the factor „Beiträge des Präsidenten“ is there after a few
// seconds and not only after fetching the reports.
internal suspend fun loadPolitics(
    state: AppState, bestand: List<Bestand>, namen: Map<String, Pair<String, String>>, zwischen: (PolitikStand) -> Unit = {},
): PolitikStand? = withContext(Dispatchers.Default) {
    val heute = LocalDate.now().toEpochDay()
    val namenZuA2 = UmsatzLaender0912.namesToA2(namen)
    val kennung = SecInsider.identifierOf(state.settingsFlow.value.secKontakt)
    val umsatz = LinkedHashMap<String, Pair<Int, Map<String, Double>>>()
    val gross = bestand.sortedByDescending { it.gewicht }.take(MAX_WERTE)
    // Companies a post can mention: name as in TruthNews.firmen or the ticker (dollar sign in the post)
    val firmenListe = TruthNews.companiesOf()
    val firmen = HashMap<String, MutableList<String>>()
    for (b in bestand) {
        val s = b.wert.symbol
        Symbols.find(s)?.name?.trim()?.takeIf { it in firmenListe }?.let { firmen.getOrPut(it) { ArrayList() } += s }
        app.tryfolio.engine.ChartEreignisseZusatz.tickerForPosts(s)?.let { firmen.getOrPut(it) { ArrayList() } += s }
    }
    fun buildBackup(beitraege: List<app.tryfolio.market.TruthArchiv.Beitrag>): PolitikStand? {
        val eingabe = PolitikWirkung0912.Eingabe(
            posts = beitraege.map { PolitikWirkung0912.Post(newYorkEpochDay(it.zeit), it.text, it.link) }, heute = heute, laenderNamen = namenZuA2,
            landName = { a2, de -> namen[a2]?.let { if (de) it.first else it.second } ?: a2 },
            firmen = firmen, umsatz = umsatz.toMap(),
            datum = { tag, _ -> Fmt.date(LocalDate.ofEpochDay(tag).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()) },
            firmenListe = firmenListe,
        )
        val erg = PolitikWirkung0912.buildIndex(eingabe)
        return if (erg.leer && umsatz.isEmpty()) null else PolitikStand(erg, umsatz.toMap())
    }
    fun capture(b: Bestand, e: app.tryfolio.market.Firmenberichte.Ergebnis?) {
        val bericht = e?.takeIf { it.status == SecBericht.Status.OK }?.bericht ?: return
        val a = UmsatzLaender0912.sharesOf(bericht.regionen, bericht.regionenStatus, b.wert.sitz, namenZuA2)
        if (a.isNotEmpty()) umsatz[b.wert.symbol] = bericht.jahr to a
    }
    // Stage 1: stored reports and the first archive page
    val fehlen = ArrayList<Bestand>()
    for (b in gross) {
        val e = runCatching { state.firmenberichte.storedValue(b.wert.symbol) }.getOrNull()
        if (e == null) fehlen += b else capture(b, e)
    }
    val erste = withTimeoutOrNull(ERSTE_SEITE_FRIST_MS) { runCatching { state.copy?.truth() }.getOrNull() }.orEmpty().filter { !it.geloescht }
    var stand = buildBackup(erste)
    stand?.let(zwischen)
    // Stage 2: further archive pages (the first is in the archive's cache)
    val posts = truthPosts(state).ifEmpty { erste }
    if (posts.size != erste.size) { stand = buildBackup(posts); stand?.let(zwischen) }
    // Stage 3: missing reports, at most BERICHTE_NEU, one notification per report
    if (kennung != null) {
        var neu = 0
        for (b in fehlen) {
            if (neu >= BERICHTE_NEU) break
            if (!SecRueckfall.US_KUERZEL.matches(b.wert.symbol)) continue
            neu++
            val e = withTimeoutOrNull(BERICHT_FRIST_MS) { runCatching { state.firmenberichte.loadFrom(b.wert.symbol, b.name, true, state.isinFor(b.wert.symbol)) }.getOrNull() }
            val vorher = umsatz.size
            capture(b, e)
            if (umsatz.size != vorher) { stand = buildBackup(posts); stand?.let(zwischen) }
        }
    }
    stand
}
