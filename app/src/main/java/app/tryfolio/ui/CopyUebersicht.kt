package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.CopyUebersicht
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.KongressAuswertung
import app.tryfolio.engine.KurseSpeicher
import app.tryfolio.engine.ListenKern
import app.tryfolio.engine.SplitFaktoren
import app.tryfolio.i18n.GeschaeftTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.Kongress
import app.tryfolio.market.Politik
import app.tryfolio.market.RegierungOge
import app.tryfolio.plattform.SichereDatei
import app.tryfolio.plattform.horizontalScrollMaus
import app.tryfolio.plattform.mausWischen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// Overview per group in copytrading (since 0.69): largest positions, most traded and securities below the
// entry price; plus the „Unter Einstiegskurs“ (below entry price) section on a person's page. The calculation is in
// engine/CopyUebersicht.kt, here are the loading of trades and prices and the rendering.

internal enum class UebersichtGruppe { HAUS, SENAT, REGIERUNG, INVESTOREN, INSIDER }

private enum class UebersichtSeite { POSITIONEN, GEHANDELT, EINSTIEG }

// A person's page for the key as used for following (k:, n:, r:, o:, i:); null where there is no person page.
internal fun uebersichtRoute(key: String): String? {
    val r = key.substringAfter(':')
    return when (key.substringBefore(':')) {
        "k" -> CopyRouten.person(r)
        "n" -> CopyRouten.senator(r)
        "r" -> CopyRouten.regierung(r)
        "o" -> ogeRoute(r)
        "i" -> CopyRouten.investor(r)
        else -> null
    }
}

// State of the split lists for displays that compare investor quarters; fetches the lists of the suspicious securities once a day.
// If the state changes, the displays recalculate.
@Composable
internal fun splitStand(state: AppState): Int {
    LaunchedEffect(Unit) { runCatching { state.splitsHolen(SplitFaktoren.kandidaten(state.investoren, CopyRouten::symbol)) } }
    return SplitFaktoren.stand.collectAsState().value
}

internal object CopyUebersichtDaten {

    class Satz(
        val geschaefte: List<CopyUebersicht.Geschaeft>,
        val bestaende: List<CopyUebersicht.Bestand>,
        val optionen: Map<String, List<CopyUebersicht.OptionsBestand>> = emptyMap(),
    )

    // Stocks, funds and other with a ticker; options and bonds not.
    private val ARTEN = setOf("ST", "EF", "OT")
    private const val FRISCH_MS = 6 * 3_600_000L

    // At most this many stocks per group get prices (the ones with the largest purchases), otherwise it becomes thousands of fetches.
    private const val MAX_AKTIEN = 1200

    fun geschaeft(person: String, name: String, g: Kongress.Geschaeft): CopyUebersicht.Geschaeft? {
        val k = g.kuerzel?.takeIf { it.isNotBlank() } ?: return null
        if (g.typ !in ARTEN || !(g.kauf || g.verkauf) || g.mitte <= 0 || g.datum <= 0) return null
        CopyNamen.merken(CopyRouten.symbol(k), g.wert)
        return CopyUebersicht.Geschaeft(person, name, CopyRouten.symbol(k), g.kauf, g.datum, g.mitte)
    }

    private val lock = Mutex()
    @Volatile private var kongress: Pair<Long, Map<UebersichtGruppe, Satz>>? = null

    fun fertig(g: UebersichtGruppe): Satz? = when (g) {
        UebersichtGruppe.INVESTOREN, UebersichtGruppe.INSIDER -> null
        else -> kongress?.takeIf { System.currentTimeMillis() - it.first < FRISCH_MS }?.second?.get(g)
    }

    // Trades and holdings of a group. House, Senate and government are prepared together and memoized
    // for six hours.
    suspend fun laden(state: AppState, g: UebersichtGruppe): Satz = withContext(Dispatchers.Default) {
        when (g) {
            UebersichtGruppe.INVESTOREN -> {
                runCatching { state.splitsHolen(SplitFaktoren.kandidaten(state.investoren, CopyRouten::symbol)) }
                for (inv in state.investoren) for (q in listOfNotNull(inv.aktuell, inv.vorher)) for (pos in q.positionen) {
                    pos.kuerzel?.takeIf { it.isNotBlank() }?.let { CopyNamen.merken(CopyRouten.symbol(it), pos.name) }
                }
                val opt = CopyUebersicht.optionenAusInvestoren(state.investoren, CopyRouten::symbol)
                CopyUebersicht.ausInvestoren(state.investoren, CopyRouten::symbol).let { Satz(it.first, it.second, opt) }
            }
            UebersichtGruppe.INSIDER -> {
                runCatching { state.secOhneNetz() }
                val meldungen = state.sec.value?.geschaefte.orEmpty()
                for (m in meldungen) if (m.k.isNotBlank()) CopyNamen.merken(CopyRouten.symbol(m.k), m.e)
                CopyUebersicht.ausInsidern(meldungen, CopyRouten::symbol).let { Satz(it.first, it.second) }
            }
            else -> kongressSaetze(state).getValue(g)
        }
    }

    private suspend fun kongressSaetze(state: AppState): Map<UebersichtGruppe, Satz> = lock.withLock {
        kongress?.takeIf { System.currentTimeMillis() - it.first < FRISCH_MS }?.let { return@withLock it.second }
        val haus = ArrayList<CopyUebersicht.Geschaeft>()
        val senat = ArrayList<CopyUebersicht.Geschaeft>()
        val regierung = ArrayList<CopyUebersicht.Geschaeft>()
        val bestand = ArrayList<CopyUebersicht.Bestand>()
        fun dazu(l: MutableList<CopyUebersicht.Geschaeft>, person: String, name: String, g: Kongress.Geschaeft) { geschaeft(person, name, g)?.let { l += it } }
        // House of Representatives: bundled and already read filings, plus up to 150 newer ones from the index
        val h = state.haus
        val bekannt = HashSet<String>()
        h?.meldungen?.forEach { m ->
            bekannt += m.docId
            val g = h.geschaefte[m.docId] ?: state.copy?.papier?.geschaefte(m.docId) ?: return@forEach
            g.forEach { dazu(haus, "k:" + m.person, m.name, it) }
        }
        state.copy?.let { r ->
            runCatching { r.verzeichnis() }
            val neu = r.stand.value.meldungen.filter { it.docId !in bekannt && r.lesbar(it) }.take(150)
            runCatching { r.geschaefte(neu) }.getOrDefault(emptyList()).forEach { (m, g) -> g?.forEach { dazu(haus, "k:" + m.person, m.name, it) } }
        }
        state.senat?.meldungen?.forEach { sm ->
            if (sm.papier) return@forEach
            val t = Politik.tag(sm.eingang)
            sm.geschaefte.forEach { dazu(senat, "n:" + sm.person, sm.name, Politik.geschaeft(it, t)) }
        }
        state.regierung?.personen?.forEach { p ->
            Politik.daten(p).forEach { (_, g) -> g?.forEach { dazu(regierung, "r:" + p.id, p.name, it) } }
            // Holdings from the financial disclosure (such as the vice president)
            p.bestand?.positionen?.forEach { b ->
                val k = Politik.kuerzel(b.k)
                if (k != null && b.t in ARTEN && b.mitte > 0) bestand += CopyUebersicht.Bestand("r:" + p.id, p.name, CopyRouten.symbol(k), b.mitte)
            }
        }
        // Other government members: only filings already on the device
        (state.ogeRegierung.value ?: runCatching { state.ogeLaden(netz = false) }.getOrNull())?.personen?.forEach { p ->
            RegierungOge.geschaefte(p).forEach { dazu(regierung, "o:" + p.id, p.name, it) }
        }
        val saetze = mapOf(
            UebersichtGruppe.HAUS to Satz(haus, emptyList()),
            UebersichtGruppe.SENAT to Satz(senat, emptyList()),
            UebersichtGruppe.REGIERUNG to Satz(regierung, bestand),
        )
        kongress = System.currentTimeMillis() to saetze
        saetze
    }

    class EinstiegErgebnis(
        val einstaende: List<CopyUebersicht.Einstand>,
        // Age of the oldest price used.
        val stand: Long,
        // Prices could not be refetched, the last state is shown.
        val veraltet: Boolean,
        val keineKurse: Boolean,
        // Completely sold positions (per person and stock the most recent closed round).
        val verkauft: List<CopyUebersicht.Einstand> = emptyList(),
        // Sales without a prior purchase (without an entry price).
        val ohneKauf: List<CopyUebersicht.Verkauf> = emptyList(),
    )

    // For this many stocks that were only sold the current price is fetched (the ones with the largest sales).
    private const val MAX_NUR_VERKAUFT = 60
    const val JAHR_MS = 365L * 24 * 3_600_000L

    // Entry prices for the trades: fetch prices bundled (see CopyKurse), then calculate.
    // verkaufAb: from this day on sales without a prior purchase count; ohneKauf = false omits them (investors: there
    // „sales“ are changes against the previous quarter and are on the investor's page).
    suspend fun einstieg(
        state: AppState, geschaefte: List<CopyUebersicht.Geschaeft>, verkaufAb: Long = 0L, ohneKauf: Boolean = true, fortschritt: (Float) -> Unit = {},
    ): EinstiegErgebnis =
        withContext(Dispatchers.Default) {
            val jetzt = System.currentTimeMillis()
            val kaeufe = geschaefte.filter { it.kauf }
            val gekauft = kaeufe.map { it.symbol }.toSet()
            val symbole = kaeufe.groupBy { it.symbol }.entries.sortedByDescending { e -> e.value.sumOf { it.betrag } }.take(MAX_AKTIEN).map { it.key }.toSet()
            // Stocks that were only sold: all trades count, the current price comes for the largest ones with a price
            val nurVerkauft = if (ohneKauf) geschaefte.filter { !it.kauf && it.symbol !in gekauft && it.datum >= verkaufAb } else emptyList()
            val nurSymbole = nurVerkauft.filter { (it.preis ?: 0.0) > 0 }.groupBy { it.symbol }.entries
                .sortedByDescending { e -> e.value.sumOf { it.betrag } }.take(MAX_NUR_VERKAUFT).map { it.key }.toSet()
            // How far back prices are needed: to the oldest purchase (also with its own price: the filing's price
            // is in the denomination of its day and is checked against the adjusted price)
            val bedarf = HashMap<String, Long>()
            for (g in kaeufe) if (g.symbol in symbole) bedarf.merge(g.symbol, g.datum) { a, b -> minOf(a, b) }
            for (g in nurVerkauft) if (g.symbol in nurSymbole) bedarf.merge(g.symbol, g.datum) { a, b -> minOf(a, b) }
            val k = CopyKurse.laden(state, bedarf, fortschritt)
            // If a filing's price deviates clearly from the day's adjusted closing price, a split lies in between:
            // only then are the security's splits fetched
            val benutzt = geschaefte.filter { it.symbol in symbole } + nurVerkauft
            val verdaechtig = benutzt.filter { g ->
                val p = g.preis?.takeIf { it > 0 } ?: return@filter false
                if (g.symbol !in k.kurse) return@filter false
                val c = k.kurse[g.symbol]?.am(g.datum)?.takeIf { it > 0 } ?: return@filter true
                p / c < CopyUebersicht.PREIS_MIN || p / c > CopyUebersicht.PREIS_MAX
            }.map { it.symbol }.distinct()
            if (verdaechtig.isNotEmpty()) runCatching { state.splitsHolen(verdaechtig) }
            // If a price remains unexplained after the splits, the calculation takes the day's closing price. Without a closing price
            // and without split data (fetch failed) the price does not count; stocks entirely without prices keep it,
            // nothing is compared there.
            fun rechnen() = CopyUebersicht.einstiege(
                benutzt, { s, t -> k.kurse[s]?.am(t) }, { s -> k.kurse[s]?.letzter }, verkaufAb = verkaufAb,
                splitBekannt = { s -> s !in k.kurse || SplitFaktoren.bekannt(s) },
            )
            var e = rechnen()
            // Losses of 90 percent and more often come from a split that the prices do not yet reflect: the split lists
            // of these securities (from the price source, not from a fixed list) are fetched, then it recalculates once
            val extrem = e.gehalten.filter { it.abstand <= -0.9 }.map { it.symbol }.distinct().filter { !SplitFaktoren.bekannt(it) }
            if (extrem.isNotEmpty() && runCatching { state.splitsHolen(extrem) }.isSuccess) e = rechnen()
            EinstiegErgebnis(e.gehalten, k.stand, k.veraltet, symbole.isNotEmpty() && k.kurse.isEmpty(), e.verkauft, if (ohneKauf) e.ohneKauf else emptyList())
        }
}

// Daily closing prices for the entry calculation: bundled (20 stocks per fetch), cached on the device
// (engine/KurseSpeicher.kt) and fresh for six hours. If the fetch fails, the last state applies.
internal object CopyKurse {

    class Ergebnis(val kurse: Map<String, KongressAuswertung.Kurse>, val stand: Long, val veraltet: Boolean)

    private val lock = Mutex()
    private var speicher: HashMap<String, KurseSpeicher.Eintrag>? = null
    private const val TAG = KongressAuswertung.TAG

    // bedarf: per stock the earliest day for which a price is needed.
    suspend fun laden(state: AppState, bedarf: Map<String, Long>, fortschritt: (Float) -> Unit = {}): Ergebnis = withContext(Dispatchers.Default) {
        lock.withLock {
            val datei = SichereDatei(File(state.store.ordner, "einstiegskurse.bin"))
            val sp = speicher ?: HashMap<String, KurseSpeicher.Eintrag>().also { m ->
                runCatching { KurseSpeicher.lesen(datei.lesen())?.forEach { m[it.symbol] = it } }
                speicher = m
            }
            val jetzt = System.currentTimeMillis()
            val noetig = bedarf.mapValues { (_, ab) -> KurseSpeicher.bereich((jetzt - ab) / TAG + 7) }
            val offen = noetig.filter { (s, b) -> !KurseSpeicher.frisch(sp[s], jetzt, b.second) }
            var geholt = 0
            if (offen.isNotEmpty()) {
                val teile = offen.entries.groupBy({ it.value }) { it.key }.flatMap { (b, l) -> l.chunked(20).map { b to it } }
                val neu = ConcurrentHashMap<String, KurseSpeicher.Eintrag>()
                val fertig = AtomicInteger(0)
                val gleichzeitig = Semaphore(4)
                coroutineScope {
                    teile.map { (b, symbole) ->
                        async {
                            gleichzeitig.withPermit {
                                val antwort = state.schlusskurse(symbole, b.first, "1d")
                                // Without a response the old state remains; stocks Yahoo does not know are memoized as empty
                                if (antwort.isNotEmpty()) {
                                    val t = System.currentTimeMillis()
                                    for (s in symbole) {
                                        val f = antwort[s]?.filter { it.close > 0 }.orEmpty()
                                        val kurse = if (f.isEmpty()) KongressAuswertung.Kurse(IntArray(0), FloatArray(0))
                                        else KongressAuswertung.Kurse(IntArray(f.size) { Math.floorDiv(f[it].t, TAG).toInt() }, FloatArray(f.size) { f[it].close.toFloat() })
                                        neu[s] = KurseSpeicher.Eintrag(s, t, b.second, kurse)
                                    }
                                }
                                fortschritt(fertig.incrementAndGet().toFloat() / teile.size)
                            }
                        }
                    }.awaitAll()
                }
                sp.putAll(neu)
                geholt = neu.size
                if (neu.isNotEmpty()) {
                    // Entries not needed for a week are dropped
                    sp.entries.removeAll { jetzt - it.value.am > 7 * 24 * 3_600_000L }
                    val kopie = sp.values.toList()
                    withContext(Dispatchers.IO) { runCatching { datei.schreiben(KurseSpeicher.schreiben(kopie)) } }
                }
            }
            val benutzt = bedarf.keys.mapNotNull { s -> sp[s]?.let { s to it } }
            Ergebnis(
                kurse = benutzt.filter { !it.second.kurse.leer }.associate { it.first to it.second.kurse },
                stand = benutzt.minOfOrNull { it.second.am } ?: jetzt,
                veraltet = offen.isNotEmpty() && geholt < offen.size && benutzt.any { jetzt - it.second.am > 6 * 3_600_000L },
            )
        }
    }
}

@Composable
private fun UebersichtLaden(f: Float?) {
    if (f == null) CopyLade()
    else Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
        LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
        Text(S.kaLaedt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    }
}

private fun gruppenName(g: UebersichtGruppe): String = when (g) {
    UebersichtGruppe.HAUS -> S.copyCongress
    UebersichtGruppe.SENAT -> S.copySenate
    UebersichtGruppe.REGIERUNG -> S.copyGovernment
    UebersichtGruppe.INVESTOREN -> S.copyInvestors
    UebersichtGruppe.INSIDER -> S.copyExecutives
}

// Core statement in one line, the explanation behind it is in the sheet behind the info icon.
@Composable
private fun KurzMitInfo(kurz: String, titel: String, text: String) {
    var offen by rememberBlattOffen("CopyUebersicht:offen#1")
    Row(
        Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { offen = true }.padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(kurz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
    }
    if (offen) MarktInfoBlatt(titel, text) { offen = false }
}

// Section header; tapping explains.
@Composable
private fun KopfMitInfo(titel: String, text: String) {
    var offen by rememberBlattOffen("CopyUebersicht:offen#2")
    Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { offen = true }, verticalAlignment = Alignment.Bottom) {
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { SectionHeader(titel) }
    }
    if (offen) MarktInfoBlatt(titel, text) { offen = false }
}

// Names of the stocks from the filings themselves (issuer per Form 4, designation in the filing, position in the 13F), for
// securities the app's catalogue does not know.
internal object CopyNamen {
    private val namen = ConcurrentHashMap<String, String>()

    fun merken(symbol: String, name: String) { if (symbol.isNotBlank() && name.isNotBlank()) namen.putIfAbsent(symbol, name) }

    // Name from the catalogue, otherwise from the filings (without the security type addition and without all capitals), otherwise the ticker.
    fun titel(symbol: String, sonst: String? = null): String =
        CopyRouten.katalogName(symbol) ?: sonst ?: namen[symbol]?.let { CopyRouten.name(null, it) } ?: symbol
}

@Composable
private fun Erklaerung(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp))
}

// A group's „Uebersicht“ (overview) page: three pages to swipe. Positions and most traded need only the
// filings, the prices for „Unter Einstiegskurs“ are only fetched on first opening that page.
@Composable
fun CopyUebersichtScreen(state: AppState, gruppe: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    katalogBereit()
    val g = remember(gruppe) { UebersichtGruppe.entries.firstOrNull { it.name == gruppe } ?: UebersichtGruppe.HAUS }
    val dismiss = rememberSwipeDownDismiss(onBack)
    val scope = rememberCoroutineScope()
    var satz by remember(g) { mutableStateOf(CopyUebersichtDaten.fertig(g)) }
    var fehler by remember(g) { mutableStateOf(false) }
    LaunchedEffect(g) {
        if (satz != null) return@LaunchedEffect
        satz = runCatching { CopyUebersichtDaten.laden(state, g) }.getOrNull()
        fehler = satz == null
    }
    val seiten = UebersichtSeite.entries
    var gewaehlt by rememberSaveable { mutableStateOf(UebersichtSeite.POSITIONEN.name) }
    val pager = rememberPagerState(initialPage = seiten.indexOfFirst { it.name == gewaehlt }.coerceAtLeast(0)) { seiten.size }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { i -> seiten.getOrNull(i)?.let { gewaehlt = it.name } } }
    val listen = remember { List(seiten.size) { LazyListState() } }
    var einstiegBesucht by remember { mutableStateOf(gewaehlt == UebersichtSeite.EINSTIEG.name) }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { i -> if (seiten.getOrNull(i) == UebersichtSeite.EINSTIEG) einstiegBesucht = true } }

    // Prices and entry prices once the page has been open
    var einstieg by remember(g) { mutableStateOf<CopyUebersichtDaten.EinstiegErgebnis?>(null) }
    var fortschritt by remember(g) { mutableStateOf<Float?>(null) }
    LaunchedEffect(satz, einstiegBesucht) {
        val s = satz ?: return@LaunchedEffect
        if (!einstiegBesucht || einstieg != null) return@LaunchedEffect
        fortschritt = 0f
        // Sales without a prior purchase from twelve months (largest period of „Meistgehandelt“)
        einstieg = runCatching {
            CopyUebersichtDaten.einstieg(state, s.geschaefte, System.currentTimeMillis() - CopyUebersichtDaten.JAHR_MS, g != UebersichtGruppe.INVESTOREN) { fortschritt = it }
        }.getOrNull()
            ?: CopyUebersichtDaten.EinstiegErgebnis(emptyList(), System.currentTimeMillis(), false, true)
        fortschritt = null
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { listen.getOrNull(pager.currentPage)?.canScrollBackward != true },
    ) {
        ScreenHeader(S.cuTitel, gruppenName(g), onBack)
        MitlaufendeReiter(
            anzahl = seiten.size, pager = pager, titel = { i -> S.cuSeite(seiten[i].name) },
            modifier = Modifier.padding(vertical = 12.dp),
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mausWischen(pager), beyondViewportPageCount = 1) { seite ->
            when (seiten[seite]) {
                UebersichtSeite.POSITIONEN -> PositionenSeite(state, g, satz, fehler, listen[seite], onOpen)
                UebersichtSeite.GEHANDELT -> GehandeltSeite(state, satz, fehler, listen[seite], onOpen)
                UebersichtSeite.EINSTIEG -> EinstiegSeite(state, einstieg, fortschritt, satz != null, fehler, listen[seite], onOpen)
            }
        }
    }
}

@Composable
private fun PositionenSeite(state: AppState, g: UebersichtGruppe, satz: CopyUebersichtDaten.Satz?, fehler: Boolean, liste: LazyListState, onOpen: (String) -> Unit) {
    val positionen by produceState<List<CopyUebersicht.Position>?>(null, satz) {
        value = satz?.let { s -> withContext(Dispatchers.Default) { CopyUebersicht.positionen(s.geschaefte, s.bestaende, optionen = s.optionen) } }
    }
    var alle by rememberSaveable { mutableStateOf(false) }
    val bestand = g == UebersichtGruppe.INVESTOREN || g == UebersichtGruppe.INSIDER
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item { (if (bestand) "POSITIONEN_BESTAND" else "POSITIONEN").let { k -> KurzMitInfo(S.cuKurz(k), S.cuSeite("POSITIONEN"), S.cuErklaerung(k)) } }
        val p = positionen
        when {
            fehler -> item { EmptyHint(S.cuLeer) }
            p == null -> item { CopyLade() }
            p.isEmpty() -> item { EmptyHint(S.cuLeer) }
            else -> {
                itemsIndexed(if (alle) p else p.take(40), key = { _, it -> "p-" + it.symbol }, contentType = { _, _ -> "position" }) { zi, it -> MitTrenner(zi > 0) { PositionZeile(state, it, onOpen) } }
                if (p.size > 40) item(key = "p-alle") { ListenPfeil(alle, label = if (alle) null else S.bbAlle(p.size)) { alle = !alle } }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
private fun PositionZeile(state: AppState, p: CopyUebersicht.Position, onOpen: (String) -> Unit) {
    val name = remember(p.symbol) { CopyNamen.titel(p.symbol) }
    Column(Modifier.fillMaxWidth().clickable { onOpen(p.symbol) }.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            InstrumentLogo(state, p.symbol, name, size = 36)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                NamenText(name, zusatz = " (${p.symbol})".takeIf { name != p.symbol }.orEmpty(), style = MaterialTheme.typography.titleSmall)
                PunktText(S.cuPersonen(p.personen), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Text(ungeteilt(Fmt.dollarKompakt(p.wert)), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
        }
        // Largest holders, one row each across the full width
        PersonenZeilen(p.halter.map { it.name to Fmt.dollarKompakt(it.wert) })
        // Calls and puts as an indented, smaller subcategory with an organization chart connector line
        if (p.optionen.isNotEmpty()) OptionsUnterkategorie(p.optionen)
    }
}

// Indented, smaller subcategory for calls and puts in the portfolio overview (organization chart style).
@Composable
private fun OptionsUnterkategorie(optionen: List<CopyUebersicht.OptionsBestand>) {
    val linie = MaterialTheme.colorScheme.outlineVariant
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    UnterkategorieInhalt {
        Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            optionen.forEachIndexed { i, opt ->
                val letzter = i == optionen.lastIndex
                val titel = if (opt.art == "call") S.copyCall else S.copyPut
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Canvas(Modifier.width(24.dp).fillMaxHeight()) {
                        val x = 10.dp.toPx()
                        val mitte = size.height / 2f
                        val st = 1.dp.toPx()
                        drawLine(linie, Offset(x, 0f), Offset(x, if (letzter) mitte else size.height), st)
                        drawLine(linie, Offset(x, mitte), Offset(size.width, mitte), st)
                    }
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f).padding(vertical = 3.dp)) {
                        Text(titel, style = MaterialTheme.typography.bodySmall, color = if (opt.art == "call") LocalSignal.current.up else LocalSignal.current.down)
                        PunktText(S.cuPersonen(opt.personen), style = MaterialTheme.typography.labelSmall, color = grau)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(ungeteilt(Fmt.dollarKompakt(opt.wert)), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

// People under a stock's header, one row each across the full width: name left (wraps between words),
// value right in one piece. Shared by „Groesste Positionen“ and „Unter Einstiegskurs“ of all groups.
@Composable
private fun PersonenZeilen(zeilen: List<Pair<String, String>>) {
    if (zeilen.isEmpty()) return
    val klein = MaterialTheme.typography.bodySmall
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        for ((n, wert) in zeilen) Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.Top) {
            Text(n, style = klein, color = grau, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(ungeteilt(wert), style = klein, color = grau, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun GehandeltSeite(state: AppState, satz: CopyUebersichtDaten.Satz?, fehler: Boolean, liste: LazyListState, onOpen: (String) -> Unit) {
    var tage by rememberSaveable { mutableStateOf(90) }
    var ordnung by rememberSaveable { mutableStateOf(CopyUebersicht.Ordnung.ANZAHL.name) }
    var alle by rememberSaveable { mutableStateOf(false) }
    val umsatz by produceState<List<CopyUebersicht.Umsatz>?>(null, satz, tage, ordnung) {
        value = satz?.let { s ->
            withContext(Dispatchers.Default) { CopyUebersicht.meistgehandelt(s.geschaefte, System.currentTimeMillis(), tage, CopyUebersicht.Ordnung.valueOf(ordnung)) }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item { KurzMitInfo(S.cuKurz("GEHANDELT"), S.cuSeite("GEHANDELT"), S.cuErklaerung("GEHANDELT")) }
        item {
            Row(
                Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CopyUebersicht.ZEITRAEUME.forEach { t -> Chip(S.kaFensterKurz(t), active = tage == t) { tage = t } }
                Chip(S.cuNachAnzahl, active = ordnung == CopyUebersicht.Ordnung.ANZAHL.name) { ordnung = CopyUebersicht.Ordnung.ANZAHL.name }
                Chip(S.cuNachVolumen, active = ordnung == CopyUebersicht.Ordnung.VOLUMEN.name) { ordnung = CopyUebersicht.Ordnung.VOLUMEN.name }
            }
        }
        val u = umsatz
        when {
            fehler -> item { EmptyHint(S.cuLeer) }
            u == null -> item { CopyLade() }
            u.isEmpty() -> item { EmptyHint(S.cuLeerZeitraum) }
            else -> {
                itemsIndexed(if (alle) u else u.take(40), key = { _, it -> "u-" + it.symbol }, contentType = { _, _ -> "umsatz" }) { zi, it -> MitTrenner(zi > 0) { UmsatzZeile(state, it, onOpen) } }
                if (u.size > 40) item(key = "u-alle") { ListenPfeil(alle, label = if (alle) null else S.bbAlle(u.size)) { alle = !alle } }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
private fun UmsatzZeile(state: AppState, u: CopyUebersicht.Umsatz, onOpen: (String) -> Unit) {
    val name = CopyNamen.titel(u.symbol)
    Row(Modifier.fillMaxWidth().clickable { onOpen(u.symbol) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
        InstrumentLogo(state, u.symbol, name, size = 36)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            NamenText(name, zusatz = " (${u.symbol})".takeIf { name != u.symbol }.orEmpty(), style = MaterialTheme.typography.titleSmall)
            PunktText(
                listOfNotNull(
                    if (u.kaeufe > 0) S.cuKaeufeAnzahl(u.kaeufe) else null,
                    if (u.verkaeufe > 0) S.cuVerkaeufeAnzahl(u.verkaeufe) else null,
                    S.cuPersonen(u.personen),
                ).joinToString("  "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        // Purchases and sales separated, in the colors for gain and loss
        Column(horizontalAlignment = Alignment.End) {
            if (u.kaeufe > 0) RichtungsBetrag(true, false, Fmt.dollarKompakt(u.kaufVolumen))
            if (u.verkaeufe > 0) RichtungsBetrag(false, true, Fmt.dollarKompakt(u.verkaufVolumen))
        }
    }
}

@Composable
private fun EinstiegSeite(
    state: AppState,
    einstieg: CopyUebersichtDaten.EinstiegErgebnis?,
    fortschritt: Float?,
    datenDa: Boolean,
    fehler: Boolean,
    liste: LazyListState,
    onOpen: (String) -> Unit,
) {
    val abschlaege by produceState<List<CopyUebersicht.Abschlag>?>(null, einstieg) {
        value = einstieg?.let { e -> withContext(Dispatchers.Default) { CopyUebersicht.abschlaege(e.einstaende) } }
    }
    // Completely sold positions per stock, own section below the held ones
    val ausstiege by produceState<List<CopyUebersicht.Ausstieg>>(emptyList(), einstieg) {
        value = einstieg?.let { e -> withContext(Dispatchers.Default) { CopyUebersicht.ausstiege(e.verkauft).take(50) } }.orEmpty()
    }
    val abgaben by produceState<List<CopyUebersicht.Abgabe>>(emptyList(), einstieg) {
        value = einstieg?.let { e -> withContext(Dispatchers.Default) { CopyUebersicht.abgaben(e.ohneKauf).take(50) } }.orEmpty()
    }
    var wegOffen by rememberSaveable { mutableStateOf(false) }
    var alleUnter by rememberSaveable { mutableStateOf(false) }
    // Distances of more than 95 percent below the entry are almost always a split the prices do not reflect:
    // these securities are not in the ranking but marked below it
    val aufteilung = remember(abschlaege) { abschlaege?.let { app.tryfolio.engine.Runde11.aufteilen(it) } }
    val a = aufteilung?.rangliste
    val nv = aufteilung?.nichtVergleichbar.orEmpty()
    // Split lists arrive later; the rows recalculate as soon as new ones are there (2518)
    val splitStand = app.tryfolio.engine.SplitFaktoren.stand.collectAsState().value
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item { KurzMitInfo(S.cuKurz("EINSTIEG"), S.cuSeite("EINSTIEG"), S.cuErklaerung("EINSTIEG") + "\n\n" + S.cuErklaerung("EINSTIEG_VERKAUFT") + "\n\n" + GeschaeftTexte.t("farben")) }
        when {
            fehler -> item { EmptyHint(S.cuLeer) }
            einstieg == null || a == null -> item { if (datenDa || fortschritt != null) UebersichtLaden(fortschritt) else CopyLade() }
            else -> {
                if (einstieg.keineKurse) item { Erklaerung(S.cuKeineKurse) }
                else if (einstieg.veraltet) item { Erklaerung(S.cuStand(Fmt.relative(einstieg.stand))) }
                if (a.isEmpty() && nv.isEmpty() && !einstieg.keineKurse) item { EmptyHint(S.cuKeineUnter) }
                itemsIndexed(if (alleUnter) a else a.take(50), key = { _, it -> "a-" + it.symbol }, contentType = { _, _ -> "abschlag" }) { zi, it -> MitTrenner(zi > 0) { AbschlagZeile(state, it, onOpen) } }
                if (a.size > 50) item(key = "a-alle") { ListenPfeil(alleUnter, label = if (alleUnter) null else S.bbAlle(a.size)) { alleUnter = !alleUnter } }
                if (nv.isNotEmpty()) {
                    item(key = "nv-kopf") { Zwischenkopf(app.tryfolio.i18n.Runde11Texte.t(if (nv.all { splitBelegt(it.symbol, splitStand) }) "nv.kopf" else "nv.kopfOhne") + PUNKT + (if (nv.size == 1) app.tryfolio.i18n.Runde11Texte.t("nv.anzahlEins") else app.tryfolio.i18n.Runde11Texte.t("nv.anzahl", nv.size.toString()))) }
                    itemsIndexed(nv, key = { _, it -> "nv-" + it.symbol }, contentType = { _, _ -> "nv" }) { zi, it -> MitTrenner(zi > 0) { NichtVergleichbarZeile(state, it, splitStand, onOpen) } }
                }
                // Sold: first completely sold positions with an entry price, then sales without a prior purchase
                val w = ausstiege
                val v = abgaben
                if (w.isNotEmpty() || v.isNotEmpty()) {
                    val lohnt = ListenKern.lohnt(w.size + v.size)
                    item(key = "weg-kopf", contentType = "kern-kopf") {
                        if (lohnt) KernKopf(S.ieVerkauft, KernZeile(listOf(KernTeil(S.ieWerte(w.size + v.size)))), wegOffen, gross = false) { wegOffen = !wegOffen }
                        else Zwischenkopf(S.ieVerkauft)
                    }
                    if (!lohnt || wegOffen) {
                        itemsIndexed(w, key = { _, it -> "w-" + it.symbol }, contentType = { _, _ -> "ausstieg" }) { zi, it -> MitTrenner(zi > 0) { AusstiegZeile(state, it, onOpen) } }
                        itemsIndexed(v, key = { _, it -> "v-" + it.symbol }, contentType = { _, _ -> "abgabe" }) { zi, it -> MitTrenner(zi > 0 || w.isNotEmpty()) { AbgabeZeile(state, it, onOpen) } }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

// Split confirmed? stand ties the row to the split list counter so that it is redrawn.
@Suppress("UNUSED_PARAMETER")
private fun splitBelegt(symbol: String, stand: Int): Boolean = app.tryfolio.engine.Runde11.splitBelegt(symbol)

// Security with a distance that looks like a split: name, buyers, amount and the reason why no percentage is shown
@Composable
private fun NichtVergleichbarZeile(state: AppState, a: CopyUebersicht.Abschlag, splitStand: Int, onOpen: (String) -> Unit) {
    val name = CopyNamen.titel(a.symbol)
    Row(Modifier.fillMaxWidth().clickable { onOpen(a.symbol) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
        InstrumentLogo(state, a.symbol, name, size = 36)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            NamenText(name, zusatz = " (${a.symbol})".takeIf { name != a.symbol }.orEmpty(), style = MaterialTheme.typography.titleSmall)
            PunktText(S.cuKaeufer(a.kaeufer) + "  " + ungeteilt(Fmt.dollarKompakt(a.betrag)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(app.tryfolio.i18n.Runde11Texte.t(if (splitBelegt(a.symbol, splitStand)) "nv.zeile" else "nv.zeileOhne"), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn)
        }
    }
}

@Composable
private fun AbschlagZeile(state: AppState, a: CopyUebersicht.Abschlag, onOpen: (String) -> Unit) {
    val name = CopyNamen.titel(a.symbol)
    Column(Modifier.fillMaxWidth().clickable { onOpen(a.symbol) }.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            InstrumentLogo(state, a.symbol, name, size = 36)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                NamenText(name, zusatz = " (${a.symbol})".takeIf { name != a.symbol }.orEmpty(), style = MaterialTheme.typography.titleSmall)
                PunktText(S.cuKaeufer(a.kaeufer) + "  " + ungeteilt(Fmt.dollarKompakt(a.betrag)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            SeitGeschaeft(a.abstand, verkauf = false)
        }
        // Largest buyers, one row each with their own distance to the entry
        PersonenZeilen(a.namen.map { (n, ab, r) -> (n + (reduziertText(r)?.let { PUNKT + it } ?: "")) to Fmt.signedPct(ab * 100, 1) })
    }
}

// „Bestand um 40 % reduziert“ (holding reduced by 40 %) for a held position with sales; null without a notable sale.
private fun reduziertText(r: Double): String? = if (r < 0.005) null else ungeteilt(S.ieReduziert(Fmt.pct(r * 100, 0)))

// A stock that persons of the group sold completely after a purchase.
@Composable
private fun AusstiegZeile(state: AppState, a: CopyUebersicht.Ausstieg, onOpen: (String) -> Unit) {
    val name = CopyNamen.titel(a.symbol)
    Column(Modifier.fillMaxWidth().clickable { onOpen(a.symbol) }.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            InstrumentLogo(state, a.symbol, name, size = 36)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                NamenText(name, zusatz = " (${a.symbol})".takeIf { name != a.symbol }.orEmpty(), style = MaterialTheme.typography.titleSmall)
                PunktText(
                    S.cuPersonen(a.personen) + PUNKT + S.ieEinstieg(ungeteilt(Fmt.price(a.einstieg, "$"))),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            SeitGeschaeft(a.abstand, verkauf = false)
        }
        PersonenZeilen(a.namen.map { (n, t) -> n to S.ieVerkauftAm(Fmt.date(t)) })
    }
}

// A stock that persons of the group sold without a prior purchase: without an entry price, instead the sum of sales
// and, if the filings state the price, the current price against the sale price.
@Composable
private fun AbgabeZeile(state: AppState, a: CopyUebersicht.Abgabe, onOpen: (String) -> Unit) {
    val name = CopyNamen.titel(a.symbol)
    Column(Modifier.fillMaxWidth().clickable { onOpen(a.symbol) }.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            InstrumentLogo(state, a.symbol, name, size = 36)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                NamenText(name, zusatz = " (${a.symbol})".takeIf { name != a.symbol }.orEmpty(), style = MaterialTheme.typography.titleSmall)
                PunktText(
                    listOfNotNull(
                        S.cuPersonen(a.personen),
                        ungeteilt(S.ieVerkauftAm(Fmt.date(a.letzter))),
                        ungeteilt(S.ieVerkaeufe(Fmt.dollarKompakt(a.betrag))),
                        a.verkaufskurs?.let { ungeteilt(S.ieVerkaufskurs(Fmt.price(it, "$"))) },
                    ).joinToString(PUNKT),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            a.abstand?.let {
                Spacer(Modifier.width(12.dp))
                SeitGeschaeft(it, verkauf = true)
            }
        }
        PersonenZeilen(a.namen.map { (n, b, r) -> (n + (r?.let { x -> reduziertText(x) }?.let { PUNKT + it } ?: "")) to Fmt.dollarKompakt(b) })
    }
}

// „Unter Einstiegskurs“ section on the page of a person from Congress or the government.
@Composable
internal fun UnterEinstiegskurs(state: AppState, geschaefte: List<Kongress.Geschaeft>, onOpen: (String) -> Unit) {
    val kaeufe = remember(geschaefte) { geschaefte.mapNotNull { CopyUebersichtDaten.geschaeft("p", "", it) } }
    UnterEinstiegsAbschnitt(state, kaeufe, onOpen)
}

// The same for already converted trades (investors). Per bought stock that is still held and currently below
// the entry price: distance, purchase date and amount.
@Composable
internal fun UnterEinstiegsAbschnitt(
    state: AppState, kaeufe: List<CopyUebersicht.Geschaeft>, onOpen: (String) -> Unit, quartal: Boolean = false, namen: (String) -> String? = { null },
) {
    if (kaeufe.isEmpty() || (quartal && kaeufe.none { it.kauf })) return
    var erg by remember(kaeufe) { mutableStateOf<CopyUebersichtDaten.EinstiegErgebnis?>(null) }
    var fertig by remember(kaeufe) { mutableStateOf(false) }
    LaunchedEffect(kaeufe) {
        erg = runCatching { CopyUebersichtDaten.einstieg(state, kaeufe, ohneKauf = !quartal) }.getOrNull()
        fertig = true
    }
    val unter = remember(erg) { erg?.let { CopyUebersicht.unterEinstieg(it.einstaende) }.orEmpty() }
    val weg = remember(erg) { erg?.verkauft.orEmpty().sortedByDescending { it.verkauftAm }.take(30) }
    val ohne = remember(erg) { erg?.ohneKauf.orEmpty().sortedByDescending { it.betrag }.take(30) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var alleUnter by rememberSaveable { mutableStateOf(false) }
    KopfMitInfo(
        S.cuSeite("EINSTIEG"),
        S.cuErklaerung(if (quartal) "EINSTIEG_INVESTOR" else "EINSTIEG_PERSON") + if (quartal) "" else "\n\n" + S.cuErklaerung("EINSTIEG_VERKAUFT_PERSON") +
            "\n\n" + GeschaeftTexte.t("farben") + "\n\n" + GeschaeftTexte.t("gewinnBeleg"),
    )
    val e = erg
    when {
        !fertig -> CopyLade()
        e == null || (e.keineKurse && ohne.isEmpty()) -> Text(S.cuKeineKurse, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp))
        else -> {
            if (e.veraltet) Text(S.cuStand(Fmt.relative(e.stand)), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            if (unter.isEmpty()) Text(S.cuKeineUnter, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp))
            (if (alleUnter) unter else unter.take(15)).forEachIndexed { zi, z ->
                val name = CopyNamen.titel(z.symbol, namen(z.symbol))
                val hint = when {
                    quartal && z.kaeufe == 1 -> GeschaeftTexte.t("quartal.bis", Fmt.date(z.erstes))
                    quartal -> GeschaeftTexte.t("quartale.bis", z.kaeufe.toString(), Fmt.date(z.letztes))
                    z.kaeufe == 1 -> GeschaeftTexte.t("kauf.datum", Fmt.date(z.erstes))
                    else -> GeschaeftTexte.t("kaeufe.bis", z.kaeufe.toString(), Fmt.date(z.letztes))
                }
                MitTrenner(zi > 0) { KaeuferZeile(name, " (${z.symbol})".takeIf { name != z.symbol }.orEmpty(), hint, z, "$") { onOpen(z.symbol) } }
            }
            if (unter.size > 15) ListenPfeil(alleUnter, label = if (alleUnter) null else S.bbAlle(unter.size)) { alleUnter = !alleUnter }
            // Things completely sold after a purchase stay visible, collapsed from four securities
            // below them sales without a prior purchase, largest sum first
            if (weg.isNotEmpty() || ohne.isNotEmpty()) KernAbschnitt(
                S.ieVerkauft, KernZeile(listOf(KernTeil(S.ieWerte(weg.size + ohne.size)))), null, "einstieg-verkauft", gross = false,
                lohnt = ListenKern.lohnt(weg.size + ohne.size),
            ) {
                weg.forEachIndexed { zi, z ->
                    val name = CopyNamen.titel(z.symbol, namen(z.symbol))
                    MitTrenner(zi > 0) { AusgestiegenZeile(name, " (${z.symbol})".takeIf { name != z.symbol }.orEmpty(), z, "$") { onOpen(z.symbol) } }
                }
                ohne.forEachIndexed { zi, v ->
                    val name = CopyNamen.titel(v.symbol, namen(v.symbol))
                    MitTrenner(zi > 0 || weg.isNotEmpty()) { VerkaufsZeile(name, " (${v.symbol})".takeIf { name != v.symbol }.orEmpty(), v, Fmt.dollarKompakt(v.betrag), "$") { onOpen(v.symbol) } }
                }
            }
        }
    }
}

// „Unter Einstiegskurs“ on a stock's page (0.78): per insider who bought on the market and according to filings still
// holds, the entry price and the distance to the current price. Shared by SEC, BaFin and the registers of other
// countries; shown are the persons below their entry. waehrung: currency of the prices and the filings.
// With a memo the rows go to the page's list (listenAbschnitt with "$id-einstieg"), otherwise the card draws itself.
@Composable
internal fun InsiderEinstiegKarte(
    state: AppState, symbol: String, id: String, geschaefte: List<CopyUebersicht.Geschaeft>, waehrung: String, merker: SeitenMerker?,
) {
    // Result for exactly these trades: no recalculation when scrolling back
    var stand by gemerkt<Pair<List<CopyUebersicht.Geschaeft>, CopyUebersichtDaten.EinstiegErgebnis?>?>(merker, "einstieg/$id/$symbol") { null }
    LaunchedEffect(geschaefte) {
        if (stand?.first == geschaefte) return@LaunchedEffect
        // Sales without a prior purchase from twelve months, the period of the filings on the page
        stand = geschaefte to if (geschaefte.isEmpty()) null
            else runCatching { CopyUebersichtDaten.einstieg(state, geschaefte, System.currentTimeMillis() - CopyUebersichtDaten.JAHR_MS) }.getOrNull()
    }
    val erg = stand?.takeIf { it.first == geschaefte }?.second
    val zeichen = Derivatives.currencySymbol(waehrung)
    // Whoever sold everything after a purchase is below in a separate section and does not count above
    val verkauft = remember(erg, zeichen) {
        val weg = erg?.verkauft.orEmpty().sortedByDescending { it.verkauftAm }.take(30)
        val ohne = erg?.ohneKauf.orEmpty().sortedByDescending { it.betrag }.take(30)
        if (weg.isEmpty() && ohne.isEmpty()) null else ListenModell(
            titel = S.ieVerkauft,
            gross = false,
            kern = KernZeile(listOf(KernTeil(S.cuPersonen(weg.size + ohne.size)))),
            zeilen = weg.mapIndexed { i, z -> ZeilenDaten("$i") { MitTrenner(i > 0) { AusgestiegenZeile(z.name, "", z, zeichen) } } } +
                ohne.mapIndexed { i, v -> ZeilenDaten("o$i") { MitTrenner(i > 0 || weg.isNotEmpty()) { VerkaufsZeile(v.name, "", v, Fmt.mitSymbol(Fmt.compact(v.betrag), zeichen), zeichen) } } },
            info = S.cuErklaerung("EINSTIEG_VERKAUFT") + "\n\n" + GeschaeftTexte.t("farben") + "\n\n" + GeschaeftTexte.t("gewinnBeleg"),
        )
    }
    val modell = remember(erg, zeichen) {
        val alle = erg?.einstaende.orEmpty()
        if (alle.isEmpty()) return@remember null
        val unter = alle.filter { it.abstand < 0 }.sortedBy { it.abstand }
        ListenModell(
            titel = S.cuSeite("EINSTIEG"),
            gross = false,
            kern = KernZeile(listOf(KernTeil(S.ieKern(unter.size, alle.size)))),
            zeilen = unter.mapIndexed { i, z -> ZeilenDaten("$i") { MitTrenner(i > 0) { InsiderEinstiegZeile(z, zeichen) } } },
            kappe = 15,
            nachspann = if (unter.isEmpty()) ({
                Text(S.ieKeiner(alle.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }) else null,
            info = S.cuErklaerung("EINSTIEG_INSIDER") + "\n\n" + GeschaeftTexte.t("farben"),
        )
    }
    ModellAusgabe(merker, "$id-einstieg", modell)
    ModellAusgabe(merker, "$id-verkauft", verkauft)
}

// A person: name left (wraps), price since purchase right; below entry and day, purchase amount with today's value.
@Composable
private fun InsiderEinstiegZeile(z: CopyUebersicht.Einstand, zeichen: String) {
    val tag = if (z.kaeufe == 1) GeschaeftTexte.t("kauf.datum", Fmt.date(z.erstes)) else GeschaeftTexte.t("kaeufe.bis", z.kaeufe.toString(), Fmt.date(z.letztes))
    KaeuferZeile(z.name, "", S.ieEinstieg(Fmt.price(z.einstieg, zeichen)) + PUNKT + tag, z, zeichen)
}
