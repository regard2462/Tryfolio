package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.engine.KongressBestand
import app.tryfolio.AppState
import app.tryfolio.engine.CopyUebersicht
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Runde10cTexte
import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.i18n.Runde7bTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.Investoren
import app.tryfolio.market.Kongress
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Strategien
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.horizontalScrollMaus
import app.tryfolio.plattform.mausWischen
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.net.URLDecoder
import java.net.URLEncoder
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight

// Copytrading: Geschaefte von US-Politikern, Bestaende bekannter Investoren und bewaehrte Anlagestrategien. Jede Person
// und Strategie hat eine eigene Seite mit Aufschluesselung, Portfolioverlauf und Nachbilden im Uebungsdepot.
// Die Daten kommen aus amtlichen Meldungen (siehe Kongress, Investoren). Die App zeigt nur die ausgelesenen Angaben,
// nie die Dokumente selbst.
object CopyRouten {
    const val START = "copytrading"
    fun person(schluessel: String) = "copy-k/" + URLEncoder.encode(schluessel, "UTF-8")
    fun investor(id: String) = "copy-i/$id"
    // Senat und Regierung.
    fun senator(schluessel: String) = "copy-n/" + URLEncoder.encode(schluessel, "UTF-8")
    fun regierung(id: String) = "copy-r/$id"
    fun strategie(id: String) = "copy-s/$id"
    // Strategie aus allen gemeldeten Kaeufen und Rangliste der Abgeordneten und Senatoren.
    const val KONGRESS_KAUFT = "copy-kk"
    const val RANGLISTE = "copy-rang"
    const val KONGRESS_FLOW = "copy-flow"
    // Lernseiten „Wirkt das?“ (0.76)
    const val WIRKT_DAS = "copy-wd"
    // Konvergenz: Aktien, bei denen Insider, Kongress und Fonds zugleich kaufen (0.77)
    const val KONVERGENZ = "copy-kv"
    // Uebersicht einer Gruppe: groesste Positionen, Meistgehandeltes, Werte unter Einstiegskurs.
    fun uebersicht(gruppe: String) = "copy-ue/$gruppe"
    // Mitteilungen bei Copytrading.
    const val GLOCKEN = "copy-glocken"
    // Truth-Social-Beitraege des Praesidenten aus dem Archiv Trump's Truth.
    const val TRUTH = "copy-truth"
    // Vergleichsseite, s mit Strategien und i mit Investoren vorausgewaehlt.
    fun vergleich(vorauswahl: String) = "copy-v/$vorauswahl"
    fun schluessel(route: String) = URLDecoder.decode(route.substringAfter('/'), "UTF-8")

    // Kuerzel fuer Yahoo: Aktienklassen wie BRK.B oder BF/B werden zu BRK-B, Boersenendungen wie NESN.SW bleiben.
    // [Rollen] Muster einmal gebaut: symbol() und name() laufen je Zeile der Listen
    private val AKTIENKLASSE = Regex("^([A-Z0-9]+)[./]([A-KM-Z])$")
    private val KLASSE = Regex("Class ([A-Z])\\b")

    fun symbol(kuerzel: String) = kuerzel.trim().replace(AKTIENKLASSE, "$1-$2")

    // Aus der Kursliste der App oder dem Katalog der Suche (O(1)-Nachschlagetabelle je Katalogstand).
    @Volatile private var katalogRef: Any? = null
    @Volatile private var katalogIndex: Map<String, String> = emptyMap()

    fun katalogName(sym: String): String? {
        Symbols.find(sym)?.name?.let { return it }
        val k = Catalog.loaded() ?: return null
        if (katalogRef !== k) {
            val map = HashMap<String, String>(k.aktien.size + k.etfs.size)
            for (e in k.etfs) map.putIfAbsent(e.s, e.n)
            for (a in k.aktien) map[a.s] = a.n
            katalogIndex = map
            katalogRef = k
        }
        return katalogIndex[sym]
    }

    // Zusaetze der Meldungen, die nur die Art des Papiers nennen, etwa Common Stock.
    private val ZUSATZ = Regex(
        "\\s*-?\\s*(Class [A-Z] )?(Common Stock|Common Shares|Ordinary Shares?|Ordinary Share|Units|Shares|American Depositary Shares.*|ADS.*|Sponsored ADR.*|Depositary Shares.*)\\s*$",
        RegexOption.IGNORE_CASE,
    )

    // Aus dem Katalog, sonst der gemeldete Name ohne Zusatz zur Papierart und ohne Grossschrift.
    fun name(kuerzel: String?, gemeldet: String): String {
        kuerzel?.let { katalogName(symbol(it))?.let { n -> return n } }
        // Papiermeldung, deren Name sich nicht lesen liess
        if (gemeldet.isBlank()) return kuerzel ?: S.copyNameUnreadable
        val klasse = KLASSE.find(gemeldet)?.groupValues?.get(1)
        val ohne = gemeldet.replace(ZUSATZ, "").trim().trimEnd('-', ',', ' ').ifBlank { gemeldet }
        val mitKlasse = app.tryfolio.engine.Runde10a.fondsAbkuerzungen(if (klasse != null && !ohne.contains("Class $klasse")) "$ohne Class $klasse" else ohne)
        if (mitKlasse.any { it.isLowerCase() }) return app.tryfolio.engine.Runde9a.rechtsformGross(mitKlasse)
        val gemeldet = mitKlasse
        val worte = gemeldet.split(' ').filter { it.isNotBlank() }.toMutableList()
        // Zusatz der Meldung zum Sitz („Corp Del“, „Inc New“) sagt nichts und fliegt hinter der Rechtsform raus
        if (worte.size > 2 && worte.last().uppercase() in SITZ && worte[worte.size - 2].uppercase() in RECHTSFORM) worte.removeAt(worte.size - 1)
        return app.tryfolio.engine.Runde9a.rechtsformGross(worte.joinToString(" ") { w ->
            val u = w.uppercase()
            val voll = MELDUNG_KURZ[u]
            if (voll != null) voll
            else if (w.length <= 3 && u in setOf("INC", "LLC", "LTD", "PLC", "CORP", "CO", "NV", "AG", "SA", "LP", "ADR", "ETF", "CL", "A", "B", "C")) u
            else w.lowercase().replaceFirstChar { it.titlecase() }
        })
    }

    // Abkuerzungen der 13F-Meldungen in Namen, die der Katalog nicht kennt („ISHARES TR“, „GLOBAL PMTS INC“).
    private val MELDUNG_KURZ = mapOf(
        "ISHARES" to "iShares", "TR" to "Trust", "PMTS" to "Payments", "HLDGS" to "Holdings", "GRP" to "Group", "INTL" to "International",
        "FINL" to "Financial", "SVCS" to "Services", "NATL" to "National", "AMER" to "American", "INDS" to "Industries", "PPTYS" to "Properties",
        "RLTY" to "Realty", "HLTH" to "Health", "MGMT" to "Management", "RES" to "Resources", "ENTMT" to "Entertainment", "COMMNS" to "Communications",
        "SYS" to "Systems", "MFG" to "Manufacturing", "RESH" to "Research", "TECHS" to "Technologies", "ACQ" to "Acquisition",
        "OPT" to "Option", "OPTN" to "Option", "INCM" to "Income", "STRTGY" to "Strategy", "STRG" to "Strategy", "YIELDMAX" to "YieldMax",
    )
    private val SITZ = setOf("DEL", "NEW")
    private val RECHTSFORM = setOf("INC", "CORP", "CO", "LTD", "LLC", "PLC", "CORPORATION", "LP")
}

// Reiter, den ein Widget beim Oeffnen der Seite verlangt (WidgetZiel.COPY_*): wird beim ersten Aufbau der Seite genommen.
internal object CopyStart {
    @Volatile private var reiter: String? = null
    @Volatile private var politikTeil: String? = null

    fun setzen(ziel: String) {
        val teile = ziel.split('/')
        reiter = teile.getOrNull(1)
        politikTeil = teile.getOrNull(2)
    }

    fun reiterNehmen(): String? = reiter.also { reiter = null }
    fun teilNehmen(): String? = politikTeil.also { politikTeil = null }
}

// POLITIK fasst Repraesentantenhaus, Senat und Regierung zusammen, VORSTAENDE zeigt die Eigengeschaefte der Fuehrung
// deutscher Emittenten (BaFin, seit 5.5).
private enum class CopyReiter { POLITIK, VORSTAENDE, INVESTOREN, STRATEGIEN, GEFOLGT }

private enum class PolitikTeil { KONGRESS, SENAT, REGIERUNG, WEITERE }

// Bekannte Abgeordnete nach Nachnamen. Sie stehen oben, wenn sie im Verzeichnis vorkommen.
private val BEKANNT = listOf("Pelosi", "Khanna", "Gottheimer", "McCaul", "Taylor", "Hern", "Cisneros")

// Katalog im Hintergrund laden, die Seite zeichnet sich neu, sobald die Namen da sind.
@Composable
internal fun katalogBereit(): Boolean {
    var da by remember { mutableStateOf(Catalog.loaded() != null) }
    LaunchedEffect(Unit) { if (!da) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Catalog.get() }; da = true } }
    return da
}

@Composable
fun CopytradingScreen(state: AppState, onBack: () -> Unit, oeffnen: (String) -> Unit) {
    katalogBereit()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val repo = state.copy
    val stand by (repo?.stand ?: kotlinx.coroutines.flow.MutableStateFlow(app.tryfolio.market.CopyRepository.Stand())).collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val gefolgt = remember(settings.copyGefolgt) { state.gefolgt(settings) }
    LaunchedEffect(Unit) { runCatching { repo?.verzeichnis() } }

    // Der Reiter Gefolgt traegt auch die Glocken; er bleibt da, solange jemand gefolgt ist oder eine Glocke hat
    val reiter = CopyReiter.entries.filter { it != CopyReiter.GEFOLGT || gefolgt.isNotEmpty() || state.glocken(settings).isNotEmpty() }
    var gewaehlt by rememberSaveable { mutableStateOf(CopyStart.reiterNehmen()?.takeIf { r -> CopyReiter.entries.any { it.name == r } } ?: CopyReiter.POLITIK.name) }
    val pager = rememberPagerState(initialPage = reiter.indexOfFirst { it.name == gewaehlt }.coerceAtLeast(0)) { reiter.size }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { i -> reiter.getOrNull(i)?.let { gewaehlt = it.name } } }
    // Scrollstand je Reiter nach Namen (5.94): erscheint oder verschwindet „Gefolgt“, bleibt jede Liste, wo sie war
    val listen = remember { HashMap<String, LazyListState>() }
    fun listeFuer(i: Int): LazyListState? = reiter.getOrNull(i)?.let { r -> listen.getOrPut(r.name) { LazyListState() } }
    val dismiss = rememberSwipeDownDismiss(onBack)

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()
            .sheetDismiss(dismiss) { listeFuer(pager.currentPage)?.canScrollBackward != true },
    ) {
        ScreenHeader(S.copyTitle, null, onBack)
        val wm = rememberReiterWidgetMenue(state) { i -> reiter.getOrNull(i)?.let { app.tryfolio.data.WidgetVorgabe.copytrading(it.name) } }
        MitlaufendeReiter(
            anzahl = reiter.size,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.menue(i) },
            titel = { i ->
                when (reiter[i]) {
                    CopyReiter.POLITIK -> S.copyPolitics
                    CopyReiter.VORSTAENDE -> S.copyExecutives
                    CopyReiter.INVESTOREN -> S.copyInvestors
                    CopyReiter.STRATEGIEN -> S.copyStrategies
                    CopyReiter.GEFOLGT -> S.copyFollowing
                }
            },
            modifier = Modifier.padding(vertical = 12.dp),
            zusatz = { i -> if (reiter[i] == CopyReiter.GEFOLGT) gefolgt.size.toString() else null },
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mausWischen(pager), beyondViewportPageCount = 1, key = { reiter.getOrNull(it)?.name ?: it }) { seite ->
            val liste = listeFuer(seite) ?: rememberLazyListState()
            when (reiter.getOrElse(seite) { CopyReiter.POLITIK }) {
                CopyReiter.POLITIK -> PolitikSeite(state, stand, gefolgt, liste, oeffnen)
                CopyReiter.VORSTAENDE -> VorstaendeListe(state, liste, oeffnen)
                CopyReiter.INVESTOREN -> InvestorenListe(state, gefolgt, liste, oeffnen)
                CopyReiter.STRATEGIEN -> StrategienListe(state, liste, oeffnen)
                CopyReiter.GEFOLGT -> GefolgtListe(state, stand, gefolgt, liste, oeffnen)
            }
        }
    }
}

// Politik

// Oben die Wahl zwischen Repraesentantenhaus, Senat und Regierung, darunter die Liste.
@Composable
private fun PolitikSeite(
    state: AppState,
    stand: app.tryfolio.market.CopyRepository.Stand,
    gefolgt: Set<String>,
    liste: LazyListState,
    oeffnen: (String) -> Unit,
) {
    var teil by rememberSaveable { mutableStateOf(CopyStart.teilNehmen()?.takeIf { t -> PolitikTeil.entries.any { it.name == t } } ?: PolitikTeil.KONGRESS.name) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        // Der gewählte Reiter „Weitere“ rückt ganz ins Bild (Runde 9a, 2513)
        val reiterRolle = rememberScrollState()
        LaunchedEffect(teil) { if (teil == PolitikTeil.WEITERE.name) reiterRolle.animateScrollTo(reiterRolle.maxValue) }
        Row(
            Modifier.fillMaxWidth().horizontalScrollMaus(reiterRolle).padding(horizontal = 20.dp).padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PolitikTeil.entries.forEach { t ->
                val titel = when (t) {
                    PolitikTeil.KONGRESS -> S.copyCongress; PolitikTeil.SENAT -> S.copySenate; PolitikTeil.REGIERUNG -> S.copyGovernment
                    PolitikTeil.WEITERE -> S.ifMehr
                }
                WidgetLangDruck(state, if (t == PolitikTeil.WEITERE) null else app.tryfolio.data.WidgetVorgabe.copytrading("POLITIK", t.name)) {
                    Chip(titel, active = teil == t.name) { teil = t.name; scope.launch { liste.scrollToItem(0) } }
                }
            }
        }
        Box(Modifier.weight(1f)) {
            when (PolitikTeil.valueOf(teil)) {
                PolitikTeil.KONGRESS -> KongressListe(state, stand, gefolgt, liste, oeffnen)
                PolitikTeil.SENAT -> SenatListe(state, gefolgt, liste, oeffnen)
                PolitikTeil.REGIERUNG -> RegierungListe(state, gefolgt, liste, oeffnen)
                // Bundesrichter und weitere Parlamente (5.92, ui/WeitereQuellen.kt)
                PolitikTeil.WEITERE -> WeiterePolitikListe(state, liste, oeffnen)
            }
        }
    }
}

// Kongress

@Composable
private fun KongressListe(
    state: AppState,
    stand: app.tryfolio.market.CopyRepository.Stand,
    gefolgt: Set<String>,
    liste: LazyListState,
    oeffnen: (String) -> Unit,
) {
    var suche by rememberSaveable { mutableStateOf("") }
    val personen = remember(stand.meldungen) {
        ListenMerker.von("kongress-personen", stand.meldungen) { Kongress.personen(stand.meldungen.filter { it.datum >= System.currentTimeMillis() - 365L * 86_400_000L }) }
    }
    // Mitglieder ohne Suche aus den letzten zwoelf Monaten, Ehemalige aus allen Meldungen; mit Suche beide aus den Treffern
    val bestand = remember(stand.meldungen) { state.kongressMitglieder() }
    val verzeichnis = remember(stand.meldungen) { state.kongressVerzeichnis() }
    val alle = remember(stand.meldungen) { ListenMerker.von("kongress-alle", stand.meldungen) { Kongress.personen(stand.meldungen) } }
    val (gezeigt, ehemalige) = remember(personen, alle, suche, verzeichnis) {
        val q = suche.trim()
        val treffer = if (q.isEmpty()) personen else app.tryfolio.engine.Runde9a.ortZuerst(alle.filter { app.tryfolio.engine.Runde9a.namePasst(it.name, q) || it.wahlkreis.startsWith(q, true) }, q) { it.wahlkreis }
        val zuordnung: (Kongress.Person) -> KongressBestand.Treffer? = { p -> verzeichnis?.haus(p.schluessel.substringBefore('|'), p.wahlkreis, p.schluessel.split('|').getOrElse(1) { "" }) }
        val jetzt = System.currentTimeMillis()
        val mitglieder = KongressBestand.aufteilen(treffer, zuordnung, { it.letzte }, jetzt, q.isNotEmpty()).first
        val ausgeschieden = KongressBestand.aufteilen(if (q.isEmpty()) alle else treffer, zuordnung, { it.letzte }, jetzt, q.isNotEmpty()).second
        val bekannt = mitglieder.filter { p -> BEKANNT.any { b -> p.schluessel.startsWith("$b|") } }.sortedBy { p -> BEKANNT.indexOfFirst { p.schluessel.startsWith("$it|") } }
        (bekannt + (mitglieder - bekannt.toSet())) to ausgeschieden
    }
    var neueste by remember { mutableStateOf(ListenMerker.vorhanden<List<Pair<Kongress.Meldung, Kongress.Geschaeft>>>("kongress-neueste", stand.meldungen)) }
    LaunchedEffect(stand.meldungen) {
        val repo = state.copy ?: return@LaunchedEffect
        if (stand.meldungen.isEmpty()) return@LaunchedEffect
        ListenMerker.vorhanden<List<Pair<Kongress.Meldung, Kongress.Geschaeft>>>("kongress-neueste", stand.meldungen)?.let { neueste = it; return@LaunchedEffect }
        val juengste = stand.meldungen.filter { repo.lesbar(it) }.take(10)
        neueste = repo.geschaefte(juengste).flatMap { (m, g) -> g.orEmpty().filter { it.kuerzel != null && it.art != Kongress.Art.TAUSCH }.map { m to it } }
            .sortedWith(compareByDescending<Pair<Kongress.Meldung, Kongress.Geschaeft>> { it.second.datum }.thenByDescending { it.first.datum })
            .take(25)
        ListenMerker.merken("kongress-neueste", stand.meldungen, neueste)
    }
    val rolle = androidx.compose.runtime.rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item {
            OutlinedTextField(
                value = suche, onValueChange = { suche = it.take(40) }, singleLine = true,
                placeholder = { Text(S.copySearchMember) },
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        // Die Verweise auf die Auswertungen stehen oben unter der Suche, nicht ganz unten: Dort fand man sie nicht (22.11.)
        if (suche.isBlank()) {
            item { NavRow(S.rgTitel, S.rgNav) { oeffnen(CopyRouten.RANGLISTE) } }
            item { NavRow(S.kaTitel, S.kaNav) { oeffnen(CopyRouten.KONGRESS_KAUFT) } }
            item { WidgetLangDruck(state, app.tryfolio.data.WidgetVorgabe.kongressFlow(), Modifier.fillMaxWidth()) { NavRow(S.flTitel, S.flNav) { oeffnen(CopyRouten.KONGRESS_FLOW) } } }
            item { NavRow(S.wdTitel, S.wdNav) { oeffnen(CopyRouten.WIRKT_DAS) } }
            item { NavRow(S.konTitel, S.kvNav) { oeffnen(CopyRouten.KONVERGENZ) } }
            item { NavRow(S.cuTitel, S.cuNavUnter) { oeffnen(CopyRouten.uebersicht("HAUS")) } }
        }
        if (stand.meldungen.isEmpty()) {
            item { EmptyHint(if (stand.laedt || stand.geladenAm == 0L && !stand.fehler) S.copyLoading else S.copyUnavailable) }
        }
        // Die Personenliste steht weit unten: ein Tipp springt hin
        if (suche.isBlank() && stand.meldungen.isNotEmpty()) {
            item(key = "zu-mitgliedern") { NavRow(S.copyMembers) { rolle.launch { liste.zuSchluessel("mitglieder-kopf") } } }
        }
        if (suche.isBlank() && stand.meldungen.isNotEmpty()) {
            item { SectionHeader(S.copyLatestTrades) }
            val n = neueste
            if (n == null) item { CopyLade() }
            // Laufnummer im Schluessel, weil eine Meldung dasselbe Geschaeft zweimal enthalten kann
            else itemsIndexed(n, key = { i, (m, _) -> "n-$i-${m.docId}" }, contentType = { _, _ -> "geschaeft" }) { zi, (m, g) ->
                MitTrenner(zi > 0) { GeschaeftZeile(state, g, untertitel = Fmt.date(g.datum), person = m.name) { oeffnen(CopyRouten.person(m.person)) } }
            }
            item(key = "mitglieder-kopf") { SectionHeader(S.copyMembers) }
        }
        // Suche ohne Treffer: ein Satz statt leerer Fläche (Runde 9a, 2504)
        if (suche.isNotBlank() && gezeigt.isEmpty() && ehemalige.isEmpty()) item(key = "keine-treffer") { EmptyHint(app.tryfolio.i18n.Runde9aTexte.t("co.keine")) }
        itemsIndexed(gezeigt, key = { _, it -> "p-" + it.schluessel }, contentType = { _, _ -> "abgeordneter" }) { zi, p -> MitTrenner(zi > 0) { AbgeordneterZeile(state, bestand, p, gefolgt, oeffnen, zwoelf = true) } }
        // Ausgeschiedene mit ihren bisherigen Meldungen (5.96)
        if (ehemalige.isNotEmpty()) {
            item { SectionHeader(S.copyFormer) }
            itemsIndexed(ehemalige, key = { _, it -> "pe-" + it.schluessel }, contentType = { _, _ -> "abgeordneter" }) { zi, p -> MitTrenner(zi > 0) { AbgeordneterZeile(state, bestand, p, gefolgt, oeffnen) } }
        }
        item { CopyFuss(S.copyCongressIntro, S.copyCongressNote + " " + S.copyMitgliederNote) }
    }
}

// Zeile eines Abgeordneten: Partei vorn (seit 5.92), bei Ehemaligen der Zeitraum (5.96).
@Composable
private fun AbgeordneterZeile(state: AppState, bestand: Any?, p: Kongress.Person, gefolgt: Set<String>, oeffnen: (String) -> Unit, zwoelf: Boolean = false) {
    val info = remember(bestand, p.schluessel, p.wahlkreis) { Infos.von(state, "k:${p.schluessel}", p.wahlkreis) }
    val foto = remember(bestand, p.schluessel, p.wahlkreis) { Fotos.von(state, "k:${p.schluessel}", p.wahlkreis) }
    val unter = remember(info, p.wahlkreis, p.meldungen, p.letzte, zwoelf) {
        listOfNotNull(
            Infos.kurz(info), staat(p.wahlkreis), Infos.zeitraum(info),
            // Mitglieder zählen die Meldungen der letzten zwölf Monate, in Suche und Liste gleich; Ehemalige alle (Runde 9a, 2502)
            if (zwoelf) app.tryfolio.engine.Runde9a.meldungen12(p.meldungen.map { it.datum }, System.currentTimeMillis()).let { n -> app.tryfolio.i18n.Runde9aTexte.t(if (n == 1) "co.meld12.eins" else "co.meld12", n.toString()) } else S.copyFilings(p.meldungen.size),
            S.copyLast(Fmt.date(p.letzte)),
        ).joinToString("  ")
    }
    PersonZeile(
        name = p.name,
        unter = unter,
        gefolgt = "k:${p.schluessel}" in gefolgt,
        foto = foto,
    ) { oeffnen(CopyRouten.person(p.schluessel)) }
}

// CA11 wird zu CA-11.
internal fun staat(w: String) = if (w.length > 2) w.take(2) + "-" + w.drop(2).trimStart('0').ifEmpty { "0" } else w

@Composable
internal fun PersonZeile(name: String, unter: String, gefolgt: Boolean, foto: app.tryfolio.market.Personenbilder.Foto? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        PersonBild(foto, name, size = 38)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            PunktText(unter)
        }
        if (gefolgt) Icon(Icons.Filled.Star, S.copyFollowing, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
    }
}

// Logo, Name, Art und Betragsspanne.
@Composable
internal fun GeschaeftZeile(state: AppState, g: Kongress.Geschaeft, untertitel: String, person: String? = null, onClick: () -> Unit) {
    val signal = LocalSignal.current
    val sym = remember(g.kuerzel) { g.kuerzel?.let { CopyRouten.symbol(it) } }
    val anzeigeName = remember(g.kuerzel, g.wert) { CopyRouten.name(g.kuerzel, g.wert) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Optionen mit eigener Zeile: Call oder Put, Basispreis, Verfall, Kontrakte
    val option = remember(g) { optionText(g) }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (sym != null) InstrumentLogo(state, sym, anzeigeName, size = 36) else InstrumentAvatar(g.wert, g.wert, size = 36)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            // Mit Person: die Person groß, darunter der Wert; sonst der Wert groß
            if (person != null) NamenText(person, style = MaterialTheme.typography.titleSmall)
            NamenText(
                anzeigeName, zusatz = g.kuerzel?.let { " ($it)" } ?: "",
                style = if (person != null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
            )
            if (option != null) VollText(option, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            // Darunter das volle Datum mit der Art des Papiers
            val art = if (option != null) null else typText(g.typ)
            PunktText(listOfNotNull(untertitel, art).joinToString("  "), style = MaterialTheme.typography.bodySmall, color = grau)
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                artText(g.art),
                style = MaterialTheme.typography.labelMedium,
                color = when { g.kauf -> signal.up; g.verkauf -> signal.down; else -> grau },
                maxLines = 1,
                softWrap = false,
            )
            Text(spanne(g.von, g.bis), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
        }
    }
}

internal fun artText(a: Kongress.Art): String = when (a) {
    Kongress.Art.KAUF -> S.vdKaeufe1; Kongress.Art.VERKAUF -> S.copySell; Kongress.Art.TEILVERKAUF -> S.copyPartialSale; Kongress.Art.TAUSCH -> S.copyExchange
}

// Gehandelte Option, soweit die Meldung sie nennt. null, wenn das Geschaeft keine Option ist.
internal fun optionText(g: Kongress.Geschaeft): String? {
    if (g.typ != "OP" && app.tryfolio.market.Derivate.aus(g) == null) return null
    val d = app.tryfolio.market.Derivate.aus(g) ?: return S.copyTypeOption
    return derivatText(d)
}

private fun typText(t: String): String? = when (t) {
    "ST" -> null
    "OP" -> S.copyTypeOption
    "GS" -> S.copyTypeGovBond
    "MB" -> S.copyTypeMuniBond
    "CS" -> S.copyTypeCorpBond
    "EF", "MF" -> S.copyTypeFund
    else -> null
}

// Betragsspanne wie in den Meldungen. Deren Untergrenzen enden auf 1 (1.001, 15.001), gezeigt wird die runde Zahl
// darunter. In der Anzeigewaehrung auf zwei gueltige Stellen gerundet, genauer sind die Spannen ohnehin nicht.
internal fun spanne(von: Long, bis: Long?): String {
    val unten = if (von % 1000 == 1L) von - 1 else von
    val (u, zeichen) = Fmt.ausDollar(unten.toDouble())
    val umgerechnet = zeichen != "$"
    fun k(x: Double) = betragKurz(if (umgerechnet) zweiStellen(x) else x)
    if (bis == null) return S.copyOver(Fmt.mitSymbol(k(u), zeichen))
    return Fmt.mitSymbol(k(u) + "–" + k(Fmt.ausDollar(bis.toDouble()).first), zeichen)
}

// 12.937 wird zu 13.000, 862 zu 860.
internal fun zweiStellen(x: Double): Double {
    if (x <= 0.0 || !x.isFinite()) return 0.0
    val stelle = kotlin.math.floor(kotlin.math.log10(x)).let { e -> (0 until (e - 1).toInt().coerceAtLeast(0)).fold(1.0) { p, _ -> p * 10 } }
    return kotlin.math.round(x / stelle) * stelle
}

private fun betragKurz(v: Double): String =
    if (v >= 1_000_000) Fmt.num(v / 1_000_000.0, if (v % 1_000_000 == 0.0) 0 else 1) + S.copyMillion else Fmt.num(v, 0)

@Composable
internal fun CopyHinweis(text: String) {
    AufklappText(text, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
}

// Ende einer Liste: was sie zeigt und was bei den Daten zu beachten ist, damit oben gleich die Eintraege stehen.
@Composable
internal fun CopyFuss(hinweis: String, notiz: String) {
    // Erklaerung und Anmerkungen hinter Mehr
    AufklappText(app.tryfolio.engine.Runde9a.fussText(hinweis, notiz), Modifier.padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 40.dp))
}

@Composable
internal fun Fussnote(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 40.dp),
    )
}

@Composable
internal fun CopyLade() {
    LinearProgressIndicator(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        color = MaterialTheme.colorScheme.onSurface, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}

// Darstellung wie bei Senat und Regierung.
@Composable
fun KongressPersonScreen(state: AppState, schluessel: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val repo = state.copy
    val stand by (repo?.stand ?: kotlinx.coroutines.flow.MutableStateFlow(app.tryfolio.market.CopyRepository.Stand())).collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { runCatching { repo?.verzeichnis() } }
    val meldungen = remember(stand.meldungen, schluessel) { repo?.meldungenVon(schluessel).orEmpty() }
    val kopf = meldungen.firstOrNull() ?: stand.meldungen.firstOrNull { it.person == schluessel }
    var daten by remember { mutableStateOf<List<Pair<Kongress.Meldung, List<Kongress.Geschaeft>?>>?>(null) }
    LaunchedEffect(meldungen) { if (repo != null && meldungen.isNotEmpty()) daten = repo.geschaefte(meldungen) }
    val papier = remember(daten) { daten.orEmpty().filter { (m, g) -> repo?.lesbar(m) != true || g == null } }
    // Ausgelesene Papiermeldungen: Zahl und unsicher gelesene Zeilen
    val ausPapier = remember(meldungen) { meldungen.filter { !it.elektronisch && repo?.papier?.enthaelt(it.docId) == true } }
    PolitikerSeite(
        state = state,
        titel = kopf?.name ?: schluessel.split('|').let { "${it.getOrElse(1) { "" }} ${it[0]}" },
        // Mit Kurzinfos steht die Kammer dort (seit 5.92)
        untertitel = kopf?.takeIf { Infos.von(state, "k:$schluessel", it.wahlkreis) == null }?.let { S.copyHouseOf(staat(it.wahlkreis)) },
        folgeKey = "k:$schluessel",
        daten = daten?.map { (m, g) -> m to (if (repo?.lesbar(m) == true) g else null) },
        meldungenText = S.copyFilings12m,
        papier = papier,
        verlaufBereit = stand.meldungen.isNotEmpty(),
        verlauf = { VerlaufLader.kongress(state, schluessel) },
        hinweis = if (ausPapier.isEmpty()) null else S.copyPaperRead(ausPapier.size, ausPapier.sumOf { repo?.papier?.unlesbar(it.docId) ?: 0 }),
        notiz = S.copyCongressNote,
        foto = Fotos.von(state, "k:$schluessel", kopf?.wahlkreis),
        onBack = onBack,
        onOpen = onOpen,
        meldungenAnzahl = meldungen.size,
        leer = meldungen.isEmpty() && stand.geladenAm > 0,
        zusatz = if (state.vermoegen.containsKey(schluessel)) ({ VermoegenZeile(state, schluessel) }) else null,
        info = Infos.von(state, "k:$schluessel", kopf?.wahlkreis),
        // Original jeder Meldung als PDF beim Clerk (seit 5.92)
        pdf = { m -> if (m.docId.startsWith("o-") || m.jahr <= 0) null else app.tryfolio.market.Kongress.meldungAdresse(m.jahr, m.docId) },
    )
}

// Glocke: Mitteilungen bei neuen Meldungen dieser Person.
@Composable
internal fun GlockenKnopf(state: AppState, key: String, name: String) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val an = key in state.glocken(settings)
    IconButton(onClick = {
        state.glocke(key, !an)
        state.showToast(
            when {
                an -> S.copyBellOffToast(name)
                !settings.notifications -> S.copyBellNotificationsOff
                key.startsWith("n:") -> S.copyBellOnToast(name) + ". " + S.ersSenatGlocke
                else -> S.copyBellOnToast(name)
            },
        )
    }) {
        Icon(
            if (an) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationsNone,
            if (an) S.copyBellOff else S.copyBellOn,
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
internal fun FolgenKnopf(an: Boolean, onChange: (Boolean) -> Unit) {
    IconButton(onClick = { onChange(!an) }) {
        Icon(if (an) Icons.Filled.Star else Icons.Outlined.StarBorder, if (an) S.copyUnfollow else S.copyFollow, tint = MaterialTheme.colorScheme.onSurface)
    }
}

// Kennzahlen in zwei Spalten; Beschriftungen brechen nur zwischen Woertern um, die Werte einer Reihe stehen auf gleicher Hoehe.
@Composable
internal fun Kennzahlen(werte: List<Pair<String, String>>, erklaerungen: Map<String, String> = emptyMap()) {
    // Antippen einer Kennzahl mit Erklaerung oeffnet das Infoblatt (kein Info-Symbol)
    var offeneInfo by remember { mutableStateOf<String?>(null) }
    offeneInfo?.let { k -> erklaerungen[k]?.let { MarktInfoBlatt(k, it) { offeneInfo = null } } }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)) {
        // Zwei Spalten; passt ein Wert bei grosser Systemschrift nicht in die halbe Breite, steht jede Kennzahl in eigener Zeile
        AdaptivRaster(2, Modifier.fillMaxWidth().padding(vertical = 4.dp), abstandX = 12.dp, abstandY = 8.dp, gleicheHoehe = true) {
            werte.forEach { (k, v) ->
                Column(Modifier.fillMaxHeight().then(if (k in erklaerungen) Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { offeneInfo = k } else Modifier)) {
                    Beschriftung(k, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Text(v.ohneUmbruch(), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

// Investoren

@Composable
private fun InvestorenListe(state: AppState, gefolgt: Set<String>, liste: LazyListState, oeffnen: (String) -> Unit) {
    val eigene by state.melder13f.collectAsStateWithLifecycle()
    // Staende, die die App selbst bei der SEC geholt hat, zeichnen die Liste neu
    @Suppress("UNUSED_VARIABLE") val investorenStand by state.investorenFluss.collectAsStateWithLifecycle()
    val einstellungenKontakt by state.settingsFlow.collectAsStateWithLifecycle()
    // 13F-Gesamtbild aller Melder: Ranglisten einmal berechnen
    val g13 = remember { app.tryfolio.market.Gesamt13f.aktuell }
    val g13Kauf = remember(g13) { g13?.let { app.tryfolio.market.Gesamt13f.meistgekauft(it) }.orEmpty() }
    val g13Verkauf = remember(g13) { g13?.let { app.tryfolio.market.Gesamt13f.meistverkauft(it) }.orEmpty() }
    var g13Offen by rememberSaveable { mutableStateOf(false) }
    var g13KaufMehr by rememberSaveable { mutableStateOf(false) }
    var g13VerkaufMehr by rememberSaveable { mutableStateOf(false) }
    val g13Zustand = Gesamt13fZustand(g13Offen, g13KaufMehr, g13VerkaufMehr, { g13Offen = !g13Offen }, { g13KaufMehr = !g13KaufMehr }, { g13VerkaufMehr = !g13VerkaufMehr })
    // Erklärung der Prozentzahl rechts in jeder Zeile (Bezug, Zeitraum, Grenzen)
    var seitInfo by rememberBlattOffen("CopytradingScreen:seitInfo#1")
    if (seitInfo) MarktInfoBlatt(app.tryfolio.i18n.Rest2Texte.t("cp.seitTitel"), app.tryfolio.i18n.Rest2Texte.t("cp.seitInfo")) { seitInfo = false }
    var ohneRenditeInfo by rememberBlattOffen("CopytradingScreen:ohneRenditeInfo#1")
    if (ohneRenditeInfo) MarktInfoBlatt(Runde7bTexte.t("c.keineRendite"), Runde7bTexte.t("c.keineRenditeInfo")) { ohneRenditeInfo = false }
    // Anfangsbuchstaben ohne Doppelte (GAMCO, Gotham, GMO, Glenn Greenberg)
    val initialen = remember(state.investoren) { eindeutigeInitialen(state.investoren.map { it.name }) }
    val faellig = remember(state.investoren) { app.tryfolio.engine.Runde10c.faelligeQuartale(state.investoren.map { it.aktuell?.stichtag }, System.currentTimeMillis()) }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        gesamt13fAbschnitt(state, g13, g13Kauf, g13Verkauf, g13Zustand, oeffnen)
        // Ist die Meldung fuer das naechste Quartal schon faellig, aber im mitgelieferten Stand noch nicht da, sagt die Liste es
        if (faellig != null) item(key = "faellig", contentType = "faellig") {
            Column {
                Text(
                    Runde10cTexte.t("inv.faellig", faellig.second.toString(), faellig.first), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
                // Steht die Liste aller Melder noch im Quartal davor, sagt der Satz es
                val g13Alt = g13?.let { quartalKurz(it.stichtag) }?.takeIf { alt -> alt != faellig.first.let { q -> q.substringBefore(' ') + " " + q.substringAfter(' ').takeLast(2) } }
                if (g13Alt != null) Text(
                    Runde10cTexte.t("inv.gesamtAlt", g13Alt), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
                // Ohne Kontaktadresse holt die App die neuen Meldungen nicht selbst: Sprung zu Zugaenge
                if (app.tryfolio.market.SecInsider.kennung(einstellungenKontakt.secKontakt) == null) Text(
                    app.tryfolio.i18n.DatenstandTexte.t("kontakt.kurz"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().clickable { oeffnen("zugaenge") }.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
        }
        item(key = "suche13f", contentType = "suche13f") { MelderSuche(state, oeffnen) }
        itemsIndexed(state.investoren, key = { _, it -> "i-" + it.id }, contentType = { _, _ -> "investor" }) { zi, inv ->
            val q = inv.aktuell
            val foto = remember(inv.id) { Fotos.von(state, "i:${inv.id}") }
            val stichtagMs = remember(q?.stichtag) { q?.let { iso(it.stichtag) } ?: 0L }
            val veraltet = remember(inv) { Investoren.veraltetSeit(inv, System.currentTimeMillis()) }
            val inUsd = Fmt.inUsd
            val verlaufReihe = remember(inv.id, inUsd) {
                state.verlaeufe.investoren[inv.id]?.reihe(if (inUsd) Portfolioverlauf.Waehrung.USD else Portfolioverlauf.Waehrung.EUR)
                    ?.takeIf { it.size >= 2 && it.first().second > 0 }
            }
            MitTrenner(zi > 0) {
            Row(Modifier.fillMaxWidth().clickable { oeffnen(CopyRouten.investor(inv.id)) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                PersonBild(foto, inv.name, size = 38, initialen = initialen[inv.name])
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(inv.name, style = MaterialTheme.typography.titleSmall)
                    Text(inv.firma, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (q != null) PunktText(
                        // Bei der Kappung steht, dass es die groessten Positionen sind, nicht alle
                        if (Investoren.gekappt(q)) Runde7bTexte.t("c.invGekappt", quartalName(stichtagMs), Fmt.date(stichtagMs), Fmt.num(q.positionen.size.toDouble(), 0), Fmt.dollarKompakt(q.summe))
                        else Runde2Texte.t("cp.invZeile", quartalName(stichtagMs), Fmt.date(stichtagMs), Fmt.num(q.positionen.size.toDouble(), 0), Fmt.dollarKompakt(q.summe)),
                    )
                    // Letzte Meldung lange her: der Vermerk steht schon auf der Karte
                    veraltet?.let { seit ->
                        Text(
                            Runde7bTexte.t("c.keineMeldung", Fmt.monthShortYear(java.time.YearMonth.parse(seit.take(7)))),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // Entwicklung laut Verlaufsdatei in der Anzeigewaehrung; ohne Verlauf sagt die Karte, warum keine Rendite steht
                if (verlaufReihe != null) {
                    val r = verlaufReihe
                    val g = r.last().second / r.first().second - 1
                    val seitJahr = remember(r.first().first) { java.time.Instant.ofEpochMilli(r.first().first).atZone(java.time.ZoneOffset.UTC).year }
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.clickable { seitInfo = true }.padding(start = 12.dp)) {
                        Text(Fmt.signedPct(g * 100, 0), style = MaterialTheme.typography.titleSmall, color = LocalSignal.current.forChange(g), maxLines = 1, softWrap = false)
                        // Kurz und einzeilig: „seit Sept. 2021“ mit vollem Jahr (Runde 9a, 2521); die Karte behält so ihre Breite für den Namen
                        Text(app.tryfolio.i18n.Runde9aTexte.t("inv.seit", Fmt.monthShort(r.first().first) + " " + seitJahr),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    }
                } else if (q != null) {
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.clickable { ohneRenditeInfo = true }.padding(start = 12.dp)) {
                        Text("–", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                        Text(Runde7bTexte.t("c.keineRendite"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    }
                }
                if ("i:${inv.id}" in gefolgt) Icon(Icons.Filled.Star, S.copyFollowing, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp).padding(start = 4.dp))
            }
            }
        }
        if (eigene.isNotEmpty()) {
            item(key = "eigene13f") { SectionHeader(S.copy13fEigene) }
            itemsIndexed(eigene.asReversed(), key = { _, it -> "x-" + it.id }, contentType = { _, _ -> "investor-eigen" }) { zi, inv ->
                val q = inv.aktuell
                MitTrenner(zi > 0) { PersonZeile(inv.name, if (q != null) S.copyInvestorLine(Fmt.date(iso(q.stichtag)), Fmt.num(q.positionen.size.toDouble(), 0), Fmt.dollarKompakt(q.summe)) else "", "i:${inv.id}" in gefolgt) {
                    oeffnen(CopyRouten.investor(inv.id))
                } }
            }
        }
        item { ActionLineWide(S.pvCompareInvestors) { oeffnen(CopyRouten.vergleich("i")) } }
        item { NavRow(S.cuTitel, S.cuNavUnter) { oeffnen(CopyRouten.uebersicht("INVESTOREN")) } }
        item { CopyFuss(S.copyInvestorsIntro, S.copyInvestorsNote + " " + S.copyPhotosCommons) }
    }
}

// Suchfeld nach beliebigen 13F-Meldern bei der SEC; ein Treffer wird geladen, gespeichert und geoeffnet.
@Composable
private fun MelderSuche(state: AppState, oeffnen: (String) -> Unit) {
    var eingabe by rememberSaveable { mutableStateOf("") }
    var ergebnis by remember { mutableStateOf<AppState.Suche13f?>(null) }
    var laedt by remember { mutableStateOf(false) }
    var waehlt by remember { mutableStateOf<String?>(null) }
    var fehler by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Das Feld steht mitten in der Liste: Mit dem Fokus und mit jedem Ergebnis rueckt es ueber die Tastatur
    val insBild = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    var fokus by remember { mutableStateOf(false) }
    val t = eingabe.trim()
    LaunchedEffect(fokus, ergebnis) { if (fokus) { kotlinx.coroutines.delay(300); insBild.bringIntoView() } }
    LaunchedEffect(t) {
        ergebnis = null
        fehler = false
        if (t.length < 3) { laedt = false; return@LaunchedEffect }
        laedt = true
        kotlinx.coroutines.delay(700)
        ergebnis = runCatching { state.melderSuchen(t) }.getOrNull() ?: AppState.Suche13f(emptyList(), AppState.SucheStatus.FEHLER)
        laedt = false
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp).bringIntoViewRequester(insBild)) {
        OutlinedTextField(
            value = eingabe,
            onValueChange = { eingabe = it.take(60) },
            label = { Text(S.copy13fSuche) },
            singleLine = true,
            shape = RoundedCornerShape(Radius.field),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).onFocusChanged { fokus = it.isFocused },
        )
        if (laedt || waehlt != null) CopyLade()
        val e = ergebnis
        val meldung = when {
            fehler -> S.copy13fFehler
            e == null -> null
            e.status == AppState.SucheStatus.OHNE_KONTAKT -> S.copy13fOhneKontakt
            e.status == AppState.SucheStatus.FEHLER -> S.copy13fFehler
            e.treffer.isEmpty() -> S.copy13fNichts
            else -> null
        }
        if (meldung != null) Text(meldung, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        if (e != null && e.status == AppState.SucheStatus.OK) e.treffer.forEachIndexed { zi, m ->
            // Ein Melder der Liste oben öffnet seine Karte statt eines zweiten Eintrags mit eigenem Stand (Runde 9a, 2520)
            val bekannt = state.investoren.firstOrNull { it.cik.trimStart('0') == m.cik.trimStart('0') }
            MitTrenner(zi > 0) { PersonZeile(bekannt?.name ?: m.name, if (m.eingang.isNotBlank()) S.copyLast(Fmt.date(iso(m.eingang))) else "", false) {
                if (bekannt != null) oeffnen(CopyRouten.investor(bekannt.id))
                else if (waehlt == null) {
                    waehlt = m.cik
                    fehler = false
                    scope.launch {
                        val id = runCatching { state.melder13fLaden(m) }.getOrNull()
                        waehlt = null
                        if (id != null) oeffnen(CopyRouten.investor(id)) else fehler = true
                    }
                }
            } }
        }
    }
}

private fun iso(s: String): Long = runCatching { java.time.LocalDate.parse(s).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrDefault(0L)

@Composable
fun InvestorScreen(state: AppState, id: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    katalogBereit()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val secNeuer by state.secNeuer.collectAsStateWithLifecycle()
    // Ein neuerer Stand, den die App selbst geholt hat, zeichnet die Seite neu; beim Oeffnen prueft sie veraltete Staende sofort
    @Suppress("UNUSED_VARIABLE") val investorenStand by state.investorenFluss.collectAsStateWithLifecycle()
    LaunchedEffect(id) { state.investorOeffnen(id) }
    val inv = state.investorMit(id)
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    var nachbilden by remember { mutableStateOf(false) }
    var eingeklappt by remember { mutableStateOf(emptySet<String>()) }
    val signal = LocalSignal.current
    val splitStand = splitStand(state)
    val zeilen = remember(inv, splitStand) { inv?.let { Investoren.zeilen(it) }.orEmpty() }
    // Einmal gruppieren und sortieren statt bei jedem Scroll- oder Klapp-Neuaufbau
    val gruppen = remember(zeilen) { investorGruppen(zeilen.filter { it.wandel != Investoren.Wandel.VERKAUFT }) }
    val mitZweigen = remember(gruppen) { gruppen.any { g -> g.any { it.position.art == "call" || it.position.art == "put" } } }
    val weg = remember(zeilen) { zeilen.filter { it.wandel == Investoren.Wandel.VERKAUFT } }
    // [0.82] Aktien mit Kuerzel, groesste zuerst, Anteile auf 100 Prozent (wie beim Nachbilden)
    val importListe = remember(inv, splitStand) {
        inv?.let { i -> app.tryfolio.engine.Watchlisten.ausPositionen(Investoren.gewichte(i, 20).map { CopyRouten.symbol(it.first) to it.second }, 20) }.orEmpty()
    }
    val de = I18n.lang == Lang.DE
    val pv = state.verlaeufe.investoren[id]
    var pvReihe by remember { mutableStateOf<List<Pair<Long, Double>>?>(null) }
    var pvLaedt by remember { mutableStateOf(pv != null) }
    LaunchedEffect(id) { if (pv != null) { pvReihe = runCatching { VerlaufLader.investor(state, id) }.getOrNull() ?: pv.usd; pvLaedt = false } }
    val pvMarken = remember(pv) { pv?.let { investorMarken(it) }.orEmpty() }

    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item {
            ScreenHeader(inv?.name ?: id, inv?.firma?.takeIf { !it.equals(inv.name, ignoreCase = true) }, onBack, trailing = {
                if (inv != null) Row {
                    GlockenKnopf(state, "i:$id", inv.name)
                    FolgenKnopf("i:$id" in state.gefolgt(settings)) { state.folgen("i:$id", it) }
                }
            })
        }
        if (inv == null) { item { EmptyHint(S.copyUnavailable) }; return@LazyColumn }
        item { PersonKopfbild(Fotos.von(state, "i:$id"), inv.name) }
        val q = inv.aktuell
        secNeuer[id]?.let { (stichtag, tag) ->
            item { CopyHinweis(S.copyNewer13f(Fmt.date(iso(stichtag)), Fmt.date(iso(tag)), q?.stichtag?.let { Fmt.date(iso(it)) } ?: "")) }
        }
        (if (de) inv.stilDe else inv.stilEn).takeIf { it.isNotBlank() }?.let { item { CopyHinweis(it) } }
        if (q != null) {
            item {
                Kennzahlen(
                    listOf(
                        S.copyAsOf to Fmt.date(iso(q.stichtag)),
                        S.copyFiled to Fmt.date(iso(q.eingereicht)),
                        S.value to Fmt.dollarKompakt(q.summe),
                        S.positions to Fmt.num(q.positionen.size.toDouble(), 0),
                    ),
                )
            }
            item(key = "adv", contentType = "adv") { Column { AdvZeilen(state, inv) } }
            item { ActionLineWide(S.copyReplicate) { nachbilden = true } }
            if (importListe.isNotEmpty()) item { ActionLineWide(app.tryfolio.i18n.Runde24Texte.t("cw.knopf")) { state.watchlisteAusSymbolen(inv.name, importListe.map { it.first }, importListe.toMap()) } }
        }
        if (pv != null) {
            item { SectionHeader(S.pvTitle) }
            item {
                PortfolioKarte(
                    state, titel = inv.name, haupt = pvReihe?.let { it to Portfolioverlauf.Waehrung.USD },
                    laedt = pvLaedt, hinweis = S.pvNoteInvestor(pv.quartale.size, pv.quartale.map { it.abgedeckt }.average()), eigener = "i:$id", marken = pvMarken,
                    standardZeitraum = VerlaufZeitraum.J5,
                )
            }
            item { Column { QuartalsBewegungen(state, pv, onOpen) } }
        } else {
            item { CopyHinweis(S.pvNoInvestorHistory) }
        }
        item(key = "einstieg") {
            val kaeufe = remember(inv, splitStand) { CopyUebersicht.ausInvestoren(listOf(inv), CopyRouten::symbol).first }
            Column {
                UnterEinstiegsAbschnitt(state, kaeufe, onOpen, quartal = true) { sym ->
                    inv?.aktuell?.positionen?.firstOrNull { p -> p.kuerzel?.let { CopyRouten.symbol(it) } == sym }?.let { CopyRouten.name(it.kuerzel, it.name) }
                }
            }
        }
        // Calls und Puts als eingerueckte, kleinere Unterkategorie direkt unter ihrer Aktie (standardmaessig aufgeklappt)
        item { SectionHeader(S.copyHoldings) }
        itemsIndexed(gruppen, key = { i, g -> "z-$i-" + g.first().position.cusip }, contentType = { _, _ -> "investor-gruppe" }) { zi, g ->
            val schluessel = g.first().position.cusip + g.first().position.name
            MitTrenner(zi > 0) { InvestorGruppe(state, g, signal, onOpen, mitZweigen, schluessel !in eingeklappt) { eingeklappt = if (schluessel in eingeklappt) eingeklappt - schluessel else eingeklappt + schluessel } }
        }
        if (mitZweigen) item {
            HinweisInfo(S.derivInvestorIntro, modifier = Modifier.padding(bottom = 4.dp))
        }
        if (weg.isNotEmpty()) {
            item { SectionHeader(S.copySoldOut) }
            itemsIndexed(weg, key = { i, z -> "w-$i-" + z.position.cusip + z.position.art }, contentType = { _, _ -> "investor-weg" }) { zi, z -> MitTrenner(zi > 0) { InvestorZeile(state, z, signal, onOpen) } }
        }
        item { Fussnote(S.copyInvestorsNote) }
        if (zeilen.any { it.position.nachgemeldet }) item(key = "nachgemeldet", contentType = "fussnote") { Fussnote(app.tryfolio.i18n.Welle1SecTexte.t("copy.nachgemeldetHinweis")) }
    }

    if (nachbilden && inv != null) {
        NachbildenBlatt(
            state = state, titel = inv.name, mitAnzahl = true, notiz = S.copyNote(inv.name),
            gewichte = { n -> Investoren.gewichte(inv, n).map { CopyRouten.symbol(it.first) to it.second } },
            namen = { sym -> inv.aktuell?.positionen?.firstOrNull { p -> p.kuerzel?.let { CopyRouten.symbol(it) } == sym }?.let { CopyRouten.name(it.kuerzel, it.name) } },
            fehlend = { n -> Investoren.nichtHandelbar(inv, n).groupBy { CopyRouten.name(null, it.first.name) }.map { (name, l) -> name to l.sumOf { it.second } }.sortedByDescending { it.second } },
            hochgerechnet = true,
            onDismiss = { nachbilden = false },
        )
    }
}

// Zeilen derselben CUSIP zusammen, Aktie zuerst, groesste Gruppe zuerst.
internal fun investorGruppen(zeilen: List<Investoren.Zeile>): List<List<Investoren.Zeile>> =
    zeilen.groupBy { it.position.cusip.ifBlank { it.position.kuerzel ?: it.position.name } }.values
        .map { g -> g.sortedWith(compareBy<Investoren.Zeile> { artRang(it.position.art) }.thenByDescending { it.position.wert }) }
        .sortedWith(compareByDescending<List<Investoren.Zeile>> { g -> g.sumOf { it.anteil } }.thenByDescending { g -> g.sumOf { it.position.wert } })

private fun artRang(art: String) = when (art) { "aktie" -> 0; "anleihe" -> 1; "call" -> 2; else -> 3 }

private fun artText(art: String): String? = when (art) { "call" -> S.copyCall; "put" -> S.copyPut; "anleihe" -> S.copyTypeCorpBond; else -> null }

private fun wandelText(z: Investoren.Zeile): String? = when (z.wandel) {
    Investoren.Wandel.NEU -> S.copyNew
    Investoren.Wandel.ERHOEHT -> S.copyIncreased(Fmt.pct((z.position.stueck / z.stueckVorher - 1) * 100, 0))
    Investoren.Wandel.VERRINGERT -> S.copyReduced(Fmt.pct((1 - z.position.stueck / z.stueckVorher) * 100, 0))
    Investoren.Wandel.VERKAUFT -> S.copySold
    Investoren.Wandel.GLEICH -> null
}

@Composable
private fun wandelFarbe(z: Investoren.Zeile, signal: Signal) = when (z.wandel) {
    Investoren.Wandel.NEU, Investoren.Wandel.ERHOEHT -> signal.up
    Investoren.Wandel.VERRINGERT, Investoren.Wandel.VERKAUFT -> signal.down
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun InvestorZeile(state: AppState, z: Investoren.Zeile, signal: Signal, onOpen: (String) -> Unit) =
    InvestorGruppe(state, listOf(z), signal, onOpen, mitZweigen = false, auf = false) {}

// Bestand eines Investors an einem Wertpapier. Mit Calls oder Puts klappt die Zeile ueber das V rechts auf, darunter
// stehen Aktie und Optionen mit Wert, Anteil an der Position und Veraenderung.
// mitZweigen haelt Platz fuer das V frei, damit die Anteile aller Zeilen untereinander stehen.
@Composable
private fun InvestorGruppe(
    state: AppState, g: List<Investoren.Zeile>, signal: Signal, onOpen: (String) -> Unit, mitZweigen: Boolean, auf: Boolean, umschalten: () -> Unit,
) {
    val z = g.first()
    val p = z.position
    val kuerzel = remember(g) { g.firstNotNullOfOrNull { it.position.kuerzel } }
    val sym = remember(kuerzel) { kuerzel?.let { CopyRouten.symbol(it) } }
    val name = remember(kuerzel, p.name) { CopyRouten.name(kuerzel, p.name) }
    val verzweigt = g.any { it.position.art == "call" || it.position.art == "put" }
    val wert = g.sumOf { it.position.wert }
    val anteil = g.sumOf { it.anteil }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = sym != null) { sym?.let(onOpen) }
            .padding(start = 20.dp, end = if (mitZweigen) 8.dp else 20.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (sym != null) InstrumentLogo(state, sym, name, size = 36) else InstrumentAvatar(name, name, size = 36)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            NamenText(name, zusatz = kuerzel?.let { " ($it)" } ?: "", style = MaterialTheme.typography.titleSmall)
            // Mit Unterzweigen stehen Art und Veraenderung dort, hier nur der Wert der ganzen Position
            PunktText(
                if (verzweigt) Fmt.dollarKompakt(wert) else listOfNotNull(
                    Fmt.dollarKompakt(wert), artText(p.art), wandelText(z),
                    if (p.nachgemeldet) app.tryfolio.i18n.Welle1SecTexte.t("copy.nachgemeldet") else null,
                ).joinToString("  "),
                style = MaterialTheme.typography.bodySmall,
                color = if (verzweigt) MaterialTheme.colorScheme.onSurfaceVariant else wandelFarbe(z, signal),
            )
            if (anteil > 0) Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Box(Modifier.fillMaxWidth(anteil.toFloat().coerceIn(0.01f, 1f)).fillMaxSize().background(AnteilsFarben.folge(0)))
            }
        }
        if (anteil > 0) Text(Fmt.pct(anteil * 100, 1), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 12.dp), maxLines = 1, softWrap = false)
        // Optionen mit Nennwert ausserhalb des Gesamtwerts haben keinen Anteil am Depot
        else if (g.any { it.nennwert }) Text(Runde7bTexte.t("c.nennwert"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp), maxLines = 1, softWrap = false)
        if (mitZweigen) AufklappKnopf(auf, verzweigt, umschalten)
    }
    if (auf && verzweigt) {
        g.forEachIndexed { i, t ->
            val tp = t.position
            ZweigZeile(
                logo = { if (sym != null) InstrumentLogo(state, sym, name, size = 22) else InstrumentAvatar(name, name, size = 22) },
                titel = artText(tp.art) ?: S.copyPartShares,
                titelFarbe = when (tp.art) { "call" -> signal.up; "put" -> signal.down; else -> null },
                untertitel = listOfNotNull(S.copyPartShare(Fmt.pct(if (wert > 0) tp.wert / wert * 100 else 0.0, 1)), wandelText(t)).joinToString("  "),
                untertitelFarbe = if (t.wandel == Investoren.Wandel.GLEICH) null else wandelFarbe(t, signal),
                wert = Fmt.dollarKompakt(tp.wert),
                letzter = i == g.lastIndex,
                rechts = ZWEIG_KNOPF + 8.dp,
            ) { sym?.let(onOpen) }
        }
    }
}

// Strategien

@Composable
private fun StrategienListe(state: AppState, liste: LazyListState, oeffnen: (String) -> Unit) {
    katalogBereit()
    val de = I18n.lang == Lang.DE
    val nachRisiko = remember { Strategien.Risiko.entries.map { r -> r to Strategien.alle.filter { it.risiko == r } } }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item(key = "rangliste") { Column { StrategienRangliste(state, oeffnen) } }
        nachRisiko.forEach { (r, gruppe) ->
            item(key = "r-" + r.name, contentType = "abschnitt") { SectionHeader(risikoName(r)) }
            itemsIndexed(gruppe, key = { _, it -> "s-" + it.id }, contentType = { _, _ -> "strategie" }) { zi, s ->
                MitTrenner(zi > 0) {
                Column(Modifier.fillMaxWidth().clickable { oeffnen(CopyRouten.strategie(s.id)) }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Text(if (de) s.nameDe else s.nameEn, style = MaterialTheme.typography.titleSmall)
                    Text(
                        (if (de) s.textDe else s.textEn).substringBefore(". ") + ".",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // Nur der Balken, die Positionen stehen auf der Seite der Strategie
                    Aufteilung(s.anteile, Modifier.padding(top = 8.dp), beschriftet = false)
                }
                }
            }
        }
        item { ActionLineWide(S.pvCompareStrategies) { oeffnen(CopyRouten.vergleich("s")) } }
        item { CopyFuss(S.copyStrategiesIntro, S.copyStrategiesNote) }
    }
}

private fun risikoName(r: Strategien.Risiko) = when (r) {
    Strategien.Risiko.DEFENSIV -> S.copyDefensive
    Strategien.Risiko.AUSGEWOGEN -> S.copyBalanced
    Strategien.Risiko.OFFENSIV -> S.copyOffensive
}

// Aufteilung einer Strategie: gedaempfte Anteilsfarben wie bei Streuung, darunter die groessten Anteile mit Kuerzel und Prozent
@Composable
private fun Aufteilung(anteile: List<Pair<String, Double>>, modifier: Modifier = Modifier, beschriftet: Boolean = true) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))) {
            anteile.forEachIndexed { i, (_, w) -> Box(Modifier.weight(w.toFloat()).fillMaxSize().background(AnteilsFarben.folge(i))) }
        }
        if (beschriftet) PunktZeile(
            // [0.81] Der Name des Fonds statt der Boersenkennung, wo die App ihn kennt (die Kennungen der Xetra sagen ausserhalb Europas nichts)
            anteile.sortedByDescending { it.second }.map { (sym, w) -> (CopyRouten.katalogName(sym) ?: sym.substringBefore('.')) + " " + Fmt.pct(w * 100, if (w * 100 % 1.0 == 0.0) 0 else 1) },
            Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
fun StrategieScreen(state: AppState, id: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    katalogBereit()
    val s = Strategien.finde(id)
    val de = I18n.lang == Lang.DE
    val importListe = remember(s) { s?.let { app.tryfolio.engine.Watchlisten.ausPositionen(it.anteile, 20) }.orEmpty() }
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    var kennzahlen by remember { mutableStateOf<Strategien.Kennzahlen?>(null) }
    var laedt by remember { mutableStateOf(true) }
    var nachbilden by remember { mutableStateOf(false) }
    var sparplan by remember { mutableStateOf(false) }
    val signal = LocalSignal.current
    LaunchedEffect(id) {
        if (s == null) return@LaunchedEffect
        val reihen = coroutineScope { s.anteile.map { (sym, _) -> async { sym to state.dailyGesamt(sym) } }.awaitAll() }.toMap()
        kennzahlen = Strategien.kennzahlen(reihen, s.anteile, System.currentTimeMillis())
        laedt = false
    }
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item { ScreenHeader(s?.let { if (de) it.nameDe else it.nameEn } ?: id, s?.let { risikoName(it.risiko) }, onBack) }
        if (s == null) { item { EmptyHint(S.copyUnavailable) }; return@LazyColumn }
        item { CopyHinweis(if (de) s.textDe else s.textEn) }
        item { SectionHeader(S.copyAllocation) }
        item { Aufteilung(s.anteile, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), beschriftet = false) }
        items(s.anteile.withIndex().toList(), key = { "a-" + it.value.first }) { (i, a) ->
            val (sym, w) = a
            MitTrenner(i > 0) {
            Row(Modifier.fillMaxWidth().clickable { onOpen(sym) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(AnteilsFarben.folge(i)))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(CopyRouten.katalogName(sym) ?: sym, style = MaterialTheme.typography.titleSmall)
                    // Die Boersenkennung sagt ausserhalb Europas nichts: Handelsplatz und Waehrung, die Zeile fuehrt zum Wertpapier
                    Text(if (sym.endsWith(".DE")) Runde7bTexte.t("c.xetraEuro") else sym, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(Fmt.pct(w * 100, if (w * 100 % 1.0 == 0.0) 0 else 1), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                Spacer(Modifier.width(10.dp))
                ChevronRight()
            }
            }
        }
        item { SectionHeader(S.copyHistory) }
        val k = kennzahlen
        when {
            laedt -> item { CopyLade() }
            k == null -> item { EmptyHint(S.copyNoHistory) }
            else -> {
                // Der Zeitraum steht in einer eigenen Zeile und bricht nicht um; die Kennzahlen gelten für ihn, das Diagramm hat eine eigene Wahl (Runde 9a, 2524)
                item { KeyValueRow(S.widgetZeitraum, S.copyRange(Fmt.date(k.von), Fmt.date(k.bis)), hint = app.tryfolio.i18n.Runde9aTexte.t("st.zeitraumHint")) }
                item {
                    Kennzahlen(
                        listOf(
                            S.ptPerYear to Fmt.signedPct(k.renditePa * 100, 1),
                            S.toolVolatility to Fmt.pct(k.schwankungPa * 100, 1),
                            S.copyMaxDrawdown to Fmt.signedPct(k.maxVerlust * 100, 1),
                        ),
                    )
                }
                item {
                    PortfolioKarte(
                        state, titel = if (de) s.nameDe else s.nameEn,
                        haupt = k.verlauf.map { it.first to it.second * 100 } to Portfolioverlauf.Waehrung.EUR,
                        laedt = false, hinweis = S.pvNoteStrategy, eigener = "s:$id", standardZeitraum = VerlaufZeitraum.J5, hauptOhneFx = true,
                    )
                }
                item {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(S.copyYears, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        k.jahre.chunked(4).forEach { zeile ->
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                zeile.forEach { (j, r) ->
                                    Column(Modifier.weight(1f)) {
                                        Text(j.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(Fmt.signedPct(r * 100, 1), style = MaterialTheme.typography.bodyMedium, color = signal.forChange(r))
                                    }
                                }
                                repeat(4 - zeile.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
        item { ActionLineWide(S.copyReplicate) { nachbilden = true } }
        if (importListe.isNotEmpty()) item { ActionLineWide(app.tryfolio.i18n.Runde24Texte.t("cw.knopf")) { state.watchlisteAusSymbolen(if (de) s.nameDe else s.nameEn, importListe.map { it.first }, importListe.toMap()) } }
        item { ActionLineWide(S.copyAsPlans) { sparplan = true } }
        item { Fussnote(S.copyStrategiesNote) }
    }
    if (s != null && nachbilden) {
        NachbildenBlatt(state, titel = if (de) s.nameDe else s.nameEn, gewichte = { s.anteile }, mitAnzahl = false, notiz = S.copyNote(if (de) s.nameDe else s.nameEn), onDismiss = { nachbilden = false })
    }
    if (s != null && sparplan) SparplanBlatt(state, s, onDismiss = { sparplan = false })
}

// Gefolgt

@Composable
private fun GefolgtListe(
    state: AppState,
    stand: app.tryfolio.market.CopyRepository.Stand,
    gefolgt: Set<String>,
    liste: LazyListState,
    oeffnen: (String) -> Unit,
) {
    val sortiert = remember(gefolgt) { gefolgt.sorted() }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item { NavRow(S.copyBellsTitle, S.copyBellsSubtitle(state.glocken().size)) { oeffnen(CopyRouten.GLOCKEN) } }
        itemsIndexed(sortiert, key = { _, it -> "f-$it" }, contentType = { _, _ -> "gefolgt" }) { zi, eintrag ->
            if (eintrag.startsWith("n:")) {
                val sk = eintrag.removePrefix("n:")
                val m = remember(state.senat, sk) { state.senat?.meldungen?.filter { it.person == sk }.orEmpty() }
                val name = remember(m, sk) { m.maxByOrNull { app.tryfolio.market.Politik.tag(it.eingang) }?.name ?: sk.replace('|', ' ') }
                val foto = remember(eintrag) { Fotos.von(state, eintrag) }
                MitTrenner(zi > 0) { PersonZeile(name, listOfNotNull(Infos.kurz(Infos.von(state, eintrag)), S.copySenatorOf, m.maxOfOrNull { app.tryfolio.market.Politik.tag(it.eingang) }?.let { S.copyLast(Fmt.date(it)) }).joinToString("  "), true, foto) {
                    oeffnen(CopyRouten.senator(sk))
                } }
            } else if (eintrag.startsWith("r:")) {
                val p = state.regierung?.personen?.firstOrNull { it.id == eintrag.removePrefix("r:") } ?: return@itemsIndexed
                val foto = remember(eintrag) { Fotos.von(state, eintrag) }
                MitTrenner(zi > 0) { PersonZeile(p.name, if (p.id == "vance") S.copyVicePresident else S.copyPresident, true, foto) { oeffnen(CopyRouten.regierung(p.id)) } }
            } else if (eintrag.startsWith("o:")) {
                // Weitere Regierungsmitglieder (seit 5.91), soweit schon auf dem Geraet
                val p = state.ogeRegierung.value?.personen?.firstOrNull { it.id == eintrag.removePrefix("o:") } ?: return@itemsIndexed
                val foto = remember(eintrag) { Fotos.von(state, eintrag) }
                MitTrenner(zi > 0) { PersonZeile(p.name, p.amt.ifBlank { S.copyGovernment }, true, foto) { oeffnen(ogeRoute(p.id)) } }
            } else if (eintrag.startsWith("k:")) {
                val sk = eintrag.removePrefix("k:")
                val m = remember(stand.meldungen, sk) { stand.meldungen.filter { it.person == sk } }
                val name = remember(m, sk) { m.firstOrNull()?.name ?: sk.split('|').let { "${it.getOrElse(1) { "" }} ${it[0]}" } }
                val foto = remember(eintrag, m.firstOrNull()?.wahlkreis) { Fotos.von(state, eintrag, m.firstOrNull()?.wahlkreis) }
                MitTrenner(zi > 0) { PersonZeile(name, listOfNotNull(Infos.kurz(Infos.von(state, eintrag, m.firstOrNull()?.wahlkreis)), m.firstOrNull()?.let { staat(it.wahlkreis) }, m.maxOfOrNull { it.datum }?.let { S.copyLast(Fmt.date(it)) }).joinToString("  "), true, foto) {
                    oeffnen(CopyRouten.person(sk))
                } }
            } else {
                val inv = state.investorMit(eintrag.removePrefix("i:")) ?: return@itemsIndexed
                val foto = remember(eintrag) { Fotos.von(state, eintrag) }
                MitTrenner(zi > 0) { PersonZeile(inv.name, inv.firma, true, foto) { oeffnen(CopyRouten.investor(inv.id)) } }
            }
        }
    }
}

// Nachbilden

// Nachbilden im Uebungsdepot: Betrag und bei Personen die Zahl der Werte waehlen, Aufteilung ansehen, kaufen.
// Ausserhalb der Handelszeit legt die App Limit-Orders an (siehe AppState.nachbilden).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NachbildenBlatt(
    state: AppState,
    titel: String,
    gewichte: (Int) -> List<Pair<String, Double>>,
    mitAnzahl: Boolean,
    notiz: String,
    onDismiss: () -> Unit,
    // Name aus der Meldung fuer Werte, die der Katalog nicht kennt.
    namen: (String) -> String? = { null },
    // Positionen (Name, Anteil am Depot), die unter den groessten stuenden, aber nicht handelbar sind (kein Kuerzel).
    fehlend: (Int) -> List<Pair<String, Double>> = { emptyList() },
    // Die Anteile sind auf die gezeigten Werte hochgerechnet (Personen: nur die groessten Aktien mit Kuerzel).
    hochgerechnet: Boolean = false,
) {
    val account by state.account.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // Der Betrag steht in der Anzeigewaehrung; betrag ist der Euro-Betrag der Kaeufe
    var betragText by remember { mutableStateOf(Fmt.num(minOf(1000.0, Fmt.zurEingabe(account.cash)).coerceAtLeast(0.0), 0).replace(".", "").replace(",", "")) }
    var anzahl by remember { mutableStateOf(10) }
    var laeuft by remember { mutableStateOf(false) }
    val betrag = Fmt.ausEingabe(betragLesen(betragText) ?: 0.0)
    val liste = remember(anzahl) { gewichte(anzahl) }
    val gebuehren = liste.size * app.tryfolio.engine.Trading.FEE
    // Angezeigt wird die Summe der einzeln gerundeten Gebuehren: zehn Kaeufe zu 1,10 $ sind 11,00 $, nicht 10,99 $
    val gebuehrAnzeige = liste.size * (Math.round(Fmt.anzeige(app.tryfolio.engine.Trading.FEE) * 100) / 100.0)
    val nichtDa = remember(anzahl) { fehlend(anzahl) }
    val geht = betrag > 0 && betrag + gebuehren <= account.cash + 1e-9 && liste.isNotEmpty() && !laeuft
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            Text(S.copyReplicateTitle(titel), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp))
            CopyHinweis(S.copyReplicateHint)
            OutlinedTextField(
                value = betragText, onValueChange = { t -> betragText = t.filter { it.isDigit() || it == ',' || it == '.' }.take(10) },
                label = { Text(S.amount) }, singleLine = true, suffix = { Text(Fmt.eingabeSymbol) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            )
            Text(S.copyCash(Fmt.euro(account.cash)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            if (mitAnzahl) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(S.copyCount, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 4.dp))
                    listOf(5, 10, 20).forEach { n -> Chip(n.toString(), active = anzahl == n) { anzahl = n } }
                }
            }
            liste.forEach { (sym, w) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(CopyRouten.katalogName(sym) ?: namen(sym) ?: sym, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(Fmt.pct(w * 100, 1), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 10.dp))
                    Text(Fmt.euro(betrag * w), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (liste.isEmpty()) EmptyHint(S.copyNothingToCopy)
            if (hochgerechnet && liste.isNotEmpty()) Text(Runde7bTexte.t("c.umgerechnet", liste.size.toString()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            if (nichtDa.isNotEmpty()) Text(
                nichtDa.joinToString(", ") { (n, a) -> n + " " + Fmt.pct(a * 100, 1) }.let { if (nichtDa.size == 1) Runde7bTexte.t("c.fehlt1", it) else Runde7bTexte.t("c.fehltN", nichtDa.size.toString(), it) },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            Text(S.copyFees(liste.size, Fmt.moneyIn(gebuehrAnzeige, Fmt.symbol)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            if (betrag > 0 && gebuehren / betrag >= 0.005) Text(app.tryfolio.i18n.Runde6Texte.t("nach.gebuehr", Fmt.pct(gebuehren / betrag * 100, 1)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            Box(
                Modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.chip))
                    .background(if (geht) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(enabled = geht) {
                        laeuft = true
                        scope.launch { state.nachbilden(liste, betrag, notiz); laeuft = false; onDismiss() }
                    }
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (laeuft) S.copyWorking else S.copyReplicateNow, style = MaterialTheme.typography.titleMedium, color = if (geht) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SparplanBlatt(state: AppState, s: Strategien.Strategie, onDismiss: () -> Unit) {
    var betragText by remember { mutableStateOf("200") }
    var tag by remember { mutableStateOf(1) }
    // Die Monatsrate steht in der Anzeigewaehrung; betrag ist der Euro-Betrag des Plans
    val betrag = Fmt.ausEingabe(betragLesen(betragText) ?: 0.0)
    val de = I18n.lang == Lang.DE
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
            Text(S.copyPlansTitle(if (de) s.nameDe else s.nameEn), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp))
            CopyHinweis(S.copyPlansHint)
            OutlinedTextField(
                value = betragText, onValueChange = { t -> betragText = t.filter { it.isDigit() || it == ',' || it == '.' }.take(8) },
                label = { Text(S.copyMonthly) }, singleLine = true, suffix = { Text(Fmt.eingabeSymbol) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            )
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.copyPlanDay, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 4.dp))
                listOf(1, 15).forEach { d -> Chip("$d.", active = tag == d) { tag = d } }
            }
            s.anteile.forEach { (sym, w) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                    Text(CopyRouten.katalogName(sym) ?: sym, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(Fmt.euro(betrag * w), style = MaterialTheme.typography.bodyMedium)
                }
            }
            val mindest = remember(s) { Strategien.mindestBetrag(s.anteile) }
            val geht = betrag >= mindest
            if (!geht && betrag > 0) CopyHinweis(S.copyPlansMin(Fmt.euro(mindest)))
            Box(
                Modifier.padding(horizontal = 20.dp, vertical = 14.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.chip))
                    .background(if (geht) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(enabled = geht) { state.sparplaeneAnlegen(s.anteile, betrag, tag); onDismiss() }
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(S.copyPlansCreate, style = MaterialTheme.typography.titleMedium, color = if (geht) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
