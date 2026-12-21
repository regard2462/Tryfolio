package app.tryfolio.ui

import app.tryfolio.i18n.DiagrammTexte
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Enso
import app.tryfolio.engine.KonfliktWiki
import app.tryfolio.engine.Konflikte
import app.tryfolio.engine.LageErklaerungen
import app.tryfolio.engine.Klima084
import app.tryfolio.engine.Lagebild
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.knownConflictWiki
import app.tryfolio.liveConflictWiki
import app.tryfolio.situationInput
import app.tryfolio.rememberedSituation
import app.tryfolio.situationInMemory
import app.tryfolio.lastSituation
import app.tryfolio.rememberSituation
import app.tryfolio.saveSituation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

// [Situation 0.77] "Lage" (situation) tab in Markets: at the top the overall picture (how many metrics stand out, what has changed
// since the last opening), below it one card per topic with a graphic from the app's values (LagebildDetail.kt). No
// overall grade and no forecast; a metric's level comes from Lagebild.stufe.
// [0.78] Below each card an expandable table with everything to read up (LageTabelle.kt). Countries, chokepoints,
// tension areas and breakthrough topics open a sheet over the situation; after closing, the situation is there unchanged.
//
// Loading: the last known state is there immediately (memory, otherwise file, otherwise only what is already on the device); the
// fetches then run concurrently with a time limit in the background and are laid over the state. What a fetch does not
// deliver stays from the last state.

private fun signOf(v: Double, stellen: Int): String =
    (if (v > 0) "+" else if (v < 0) "−" else "") + Fmt.num(abs(v), stellen)

// Value of a metric as text
internal fun lbValueText(k: Lagebild.Kennzahl): String = when (k.schluessel) {
    "ENGPASS_SCHLECHTESTER" -> Fmt.signedPct(k.wert, 0)
    "SPANNUNG", "ENGPASS_GESTOERT" -> S.lbOfTotal(k.wert.toInt().toString(), k.zusatz.orEmpty())
    "KATASTROPHEN" -> if ((k.zusatz?.toIntOrNull() ?: 0) > 0) S.lbRed(k.wert.toInt().toString(), k.zusatz.orEmpty()) else k.wert.toInt().toString()
    "ENSO_ZUSTAND" -> S.ensoStateText(k.zusatz.orEmpty())
    "K_NAO", "K_AO", "K_PDO" -> signOf(k.wert, 2)
    "K_NINO12", "K_NATL" -> signOf(k.wert, 1) + " °C"
    "K_KAUB" -> Fmt.num(k.wert, 0) + " cm"
    else -> rawValueText(k.einheit, k.wert)
}

private fun rawValueText(e: Lagebild.Einheit, v: Double): String = when (e) {
    Lagebild.Einheit.PROZENT -> Fmt.pct(v, 1)
    Lagebild.Einheit.ANZAHL -> v.toInt().toString()
    Lagebild.Einheit.PUNKTE -> signOf(v, 1)
    Lagebild.Einheit.SCHRITTE -> S.lbSteps(signOf(v, 1))
    Lagebild.Einheit.KATEGORIE -> S.ensoStateText(Enso.Zustand.entries.getOrNull(v.toInt())?.name.orEmpty())
}

private fun dayText(tag: Long): String = Fmt.date(tag * 86_400_000L)

@Composable
internal fun SituationTab(
    state: AppState, liste: LazyListState, aktiv: Boolean, oeffnen: (String) -> Unit, onEngpass: (String) -> Unit = {}, onOpen: (String) -> Unit = {},
) {
    // [0.78] What is already in memory is there on the first frame (no empty build-up that jumps on coming back)
    var aussagen by remember { mutableStateOf(state.situationInMemory()?.aussagen) }
    var aenderungen by remember { mutableStateOf<List<Lagebild.Aenderung>>(emptyList()) }
    var seit by remember { mutableStateOf<Long?>(null) }
    var karte by remember { mutableStateOf(state.knownGlobeMap()) }
    var erklaerungen by remember { mutableStateOf(LageErklaerungen.knownFor()) }
    var beschleunigung by remember { mutableStateOf(state.knownBreakthroughContent()?.beschleunigung) }
    val deutsch = I18n.lang == app.tryfolio.data.Lang.DE
    var wikiStand by remember { mutableStateOf(state.knownConflictWiki(deutsch)) }
    var ucdpStand by remember { mutableStateOf<Konflikte.Stand?>(null) }
    // Sheets over the situation and open subsections; everything is kept when closing a sheet and when rotating
    var spannungId by rememberSaveable { mutableStateOf<String?>(null) }
    var landA3 by rememberSaveable { mutableStateOf<String?>(null) }
    var durchbruchId by rememberSaveable { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    val offen = rememberSaveable(saver = Saver<LageOffen, String>(save = { it.text }, restore = { LageOffen(it) })) { LageOffen("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(aktiv) {
        if (!aktiv) return@LaunchedEffect
        // Names of the countries and mapping to the country sheet, explanations of the tables
        if (karte == null) karte = runCatching { state.globeMap() }.getOrNull()
        if (erklaerungen == null) erklaerungen = withContext(Dispatchers.Default) { LageErklaerungen.loadFrom() }
        // 1. Immediately: the last known state; if there is none, what is already on the device
        val letzter = state.lastSituation()
        if (aussagen == null) {
            aussagen = letzter?.aussagen
                ?: Lagebild.statementsOf(state.situationInput(gespeichert = true)).takeIf { it.isNotEmpty() }
        }
        // 2. In the background: all fetches concurrently, each with a time limit; what is missing stays from the last state
        val alt = state.rememberedSituation()
        val neu = Lagebild.statementsOf(state.situationInput())
        if (neu.isEmpty()) {
            if (aussagen == null) aussagen = emptyList()
            return@LaunchedEffect
        }
        val a = Lagebild.mergeEntries(aussagen ?: letzter?.aussagen, neu)
        aenderungen = Lagebild.changesOf(alt, neu)
        seit = alt?.zeit?.takeIf { it > 0 }?.let { it / 86_400_000L }
        aussagen = a
        state.saveSituation(Lagebild.Stand(System.currentTimeMillis(), a))
        // At the next opening this state counts as the last one; what is missing now stays from the old state
        state.rememberSituation(Lagebild.Gemerkt(System.currentTimeMillis(), (alt?.werte.orEmpty()) + Lagebild.rememberIt(neu)))
    }
    // Metric series of the breakthroughs (self-accelerating) for the technology table
    LaunchedEffect(aktiv) {
        if (aktiv && beschleunigung == null) beschleunigung = runCatching { state.breakthroughContent() }.getOrNull()?.beschleunigung
    }
    // Live fetch of further ongoing conflicts via Wikipedia (fault-tolerant, never blocks UCDP)
    LaunchedEffect(aktiv, deutsch) {
        if (!aktiv) return@LaunchedEffect
        if (ucdpStand == null) ucdpStand = runCatching { state.conflictState() }.getOrNull()
        runCatching { state.liveConflictWiki(deutsch) }.getOrNull()?.let { wikiStand = it }
    }
    // Taps: sheets over the situation, subsections open and closed; only the way at the end of the table changes the page
    val tippen: (LageTipp) -> Unit = { t ->
        when (t) {
            is LageTipp.Land -> if (karte?.landByA3(t.a3) != null) landA3 = t.a3
            is LageTipp.Engpass -> onEngpass(t.id)
            is LageTipp.Spannung -> spannungId = t.id
            is LageTipp.Durchbruch -> durchbruchId = t.id
            is LageTipp.Abschnitt -> offen.switchTo(t.schluessel)
            is LageTipp.Seite -> oeffnen(t.route)
        }
    }
    val ziele = LageZiele(tippen, karte, state)
    spannungId?.let { id -> OpenTensionSheet(state, id, onOpen = onOpen, onDismiss = { spannungId = null }) }
    landA3?.let { a3 -> CountrySheetOverSituation(state, a3, onOpen) { landA3 = null } }
    durchbruchId?.let { id -> OpenBreakthroughSheet(state, id, onOpen) { durchbruchId = null } }
    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
    val a = aussagen
    val erk = erklaerungen
    val db = beschleunigung
    val weitereWiki = remember(wikiStand, ucdpStand, karte, erk) {
        wikiStand?.let { KonfliktWiki.reconcile(it.eintraege, ucdpStand, karte, erk) }.orEmpty()
    }
    val ix = remember { LageIndex() }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        ix.n = 0
        if (a == null) {
            item { EmptyHint(S.trLaedt) }
            return@LazyColumn
        }
        situationEntry(ix, "gesamt", "lage-gesamt") {
            BigPicture(a, aenderungen, seit) { t -> ix.karten[t.name]?.let { i -> scope.launch { liste.animateScrollToItem(i) } } }
        }
        for (t in Lagebild.Thema.entries) {
            val x = a.firstOrNull { it.thema == t }
            ix.karten[t.name] = ix.n
            if (x == null) {
                situationEntry(ix, "thema-" + t.name, "lage-karte") { SituationCard(S.lbTopic(t.name), 0, null) { SituationValue(S.lbTopic(t.name), S.lbOffen) } }
                continue
            }
            situationEntry(ix, "thema-" + t.name, "lage-karte") {
                SituationCard(S.lbTopic(t.name), Lagebild.levelOf(x), x.stand, unten = false) {
                    when (t) {
                        Lagebild.Thema.KONJUNKTUR -> EconomyContent(x, ziele)
                        Lagebild.Thema.ZINSEN -> RatesContent(x, ziele)
                        Lagebild.Thema.GEOPOLITIK -> GeopoliticsContent(x, ziele)
                        Lagebild.Thema.ROHSTOFFE -> CommoditiesContent(x, ziele)
                        Lagebild.Thema.KLIMA -> ClimateContent(x, ziele)
                        Lagebild.Thema.TECHNIK -> TechnologyContent(x, ziele)
                    }
                }
            }
            situationTable(ix, t, situationSections(x, ziele, erk, db) { info = it }, offen, S.lbPath(t.name)) { tippen(LageWege.pathOf(t)) }
            if (t == Lagebild.Thema.GEOPOLITIK && weitereWiki.isNotEmpty() && wikiStand != null) {
                situationEntry(ix, "wiki-konflikte", "lage-wiki-konflikte") {
                    MoreConflictsCard(weitereWiki, wikiStand!!.listeUrl, state = state)
                }
            }
        }
        situationEntry(ix, "quellen", "lage-quellen") {
            // The abbreviation of the International Monetary Fund follows the language (IWF, IMF in English)
            val iwf = if (app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE) "IWF" else "IMF"
            SourcesAppendix(
                listOfNotNull(
                    QuelleLink(iwf, "https://www.imf.org/en/Publications/WEO"), QuelleLink("UCDP (CC BY 4.0)", "https://ucdp.uu.se"),
                    wikiStand?.takeIf { weitereWiki.isNotEmpty() }?.let { QuelleLink("Wikipedia (CC BY-SA 4.0)", it.listeUrl) },
                    QuelleLink("$iwf PortWatch", "https://portwatch.imf.org/"), QuelleLink("GDELT", "https://www.gdeltproject.org"),
                    QuelleLink("GDACS", "https://www.gdacs.org/"),
                ) + Klima084.DATEN_QUELLEN.map { (n, u) -> QuelleLink(n, u) } +
                    Klima084.BELEGE.values.filter { it.first.isNotEmpty() }.map { QuelleLink(it.first, it.second) },
            )
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

// Overall picture: number of metrics that stand out, per topic a strip with one cell per metric (colour by level), below it
// what has changed since the last opening. A tap on a topic jumps to its card.
@Composable
private fun BigPicture(a: List<Lagebild.Aussage>, aenderungen: List<Lagebild.Aenderung>, seit: Long?, zuKarte: (Lagebild.Thema) -> Unit) {
    val signal = LocalSignal.current
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    val (auffaellig, gesamt) = Lagebild.notableChokepoints(a)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        Text(
            S.lbFlagged(auffaellig.toString(), gesamt.toString()), style = MaterialTheme.typography.titleMedium,
            color = if (auffaellig > 0) signal.warn else MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false,
        )
        // What the number measures
        Text(Verstaendnis081Texte.t("lg.kopf"), style = MaterialTheme.typography.labelMedium, color = sv, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.height(12.dp))
        for (reihe in Lagebild.Thema.entries.chunked(3)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (t in reihe) {
                    val x = a.firstOrNull { it.thema == t }
                    Column(Modifier.weight(1f).clickable { zuKarte(t) }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TopicStripe(x)
                        Text(S.lbTopicShort(t.name), style = MaterialTheme.typography.labelSmall, color = sv, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        // Colours of the cells: one cell per metric
        LegendBar(
            listOf(
                LegendeEintrag(DiagrammTexte.t("lg.ruhig"), MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), LegendeForm.FLAECHE),
                LegendeEintrag(DiagrammTexte.t("lg.auff"), signal.warn, LegendeForm.FLAECHE),
                LegendeEintrag(DiagrammTexte.t("lg.stark"), signal.down, LegendeForm.FLAECHE),
            ),
            Modifier.padding(bottom = 4.dp),
            MaterialTheme.typography.labelSmall,
        )
        if (seit != null) {
            Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(S.lbSeit, style = MaterialTheme.typography.bodySmall, color = sv, modifier = Modifier.weight(1f))
                Text(
                    if (aenderungen.isEmpty()) dayText(seit) else S.lbChanges(aenderungen.size), style = MaterialTheme.typography.titleSmall,
                    color = if (aenderungen.isEmpty()) sv else MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false,
                )
            }
            for (x in aenderungen) ChangeRow(x)
        }
    }
}

// Strip of a topic: one cell per metric, colour by level; a grey cell without data
@Composable
private fun TopicStripe(x: Lagebild.Aussage?) {
    val signal = LocalSignal.current
    val ruhig = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    val leer = MaterialTheme.colorScheme.surfaceContainerHighest
    val stufen = x?.kennzahlen?.map { Lagebild.levelOf(it) }.orEmpty()
    Canvas(Modifier.fillMaxWidth().height(10.dp)) {
        val n = stufen.size.coerceAtLeast(1)
        val luecke = 2.dp.toPx()
        val w = (size.width - luecke * (n - 1)) / n
        for (i in 0 until n) {
            val f: Color = when (stufen.getOrNull(i)) { null -> leer; 0 -> ruhig; 1 -> signal.warn; else -> signal.down }
            drawRoundRect(f, Offset(i * (w + luecke), 0f), Size(w, size.height), CornerRadius(3.dp.toPx()))
        }
    }
}

// One change: label, previous value, new value with a drawn direction triangle
@Composable
private fun ChangeRow(x: Lagebild.Aenderung) {
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(S.lbName(x.schluessel, "").trim(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Text(rawValueText(x.einheit, x.von), style = MaterialTheme.typography.labelLarge, color = sv, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
        ChangeValue(x.nach - x.von, rawValueText(x.einheit, x.nach), style = MaterialTheme.typography.labelLarge, colored = false, nullAusText = false)
    }
}
