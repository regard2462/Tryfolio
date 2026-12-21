package app.tryfolio.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.engine.HeatmapBeschriftung
import app.tryfolio.engine.MoverGrund
import app.tryfolio.engine.NachrichtArt
import app.tryfolio.engine.NewsInfoAuswahl
import app.tryfolio.engine.NachrichtEinordnung
import app.tryfolio.i18n.S
import app.tryfolio.market.Rss
import app.tryfolio.plattform.horizontalMouseScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

// Movers and headlines: notes on results and analyst ratings, row with reason and RVOL, kind and
// price move per headline with the filters for them.

// Periods of the movers in days: 1T, 1W, 1M, 1J, 3J, 5J
internal val MOVER_TAGE = listOf(1, 7, 30, 365, 1095, 1825)

internal class MoverEintrag(val symbol: String, val name: String, val q: Quote, val aenderung: Double)

internal class MoverHinweise(val zahlen: Set<String>, val analyst: Set<String>) {
    companion object { val LEER = MoverHinweise(emptySet(), emptySet()) }
}

// Results from the Nasdaq calendar (today and yesterday, on Mondays also Friday) and from headlines, analyst ratings
// from the headlines of the last two days. The candidates' catalogue recognises named securities.
@Composable
internal fun rememberMoverHints(state: AppState, kandidaten: List<Pair<String, String>>): MoverHinweise {
    val stand by state.news.stand.collectAsStateWithLifecycle()
    var kalender by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(Unit) {
        val heute = LocalDate.now(ZoneId.of("America/New_York"))
        val tage = buildList {
            add(heute); add(heute.minusDays(1))
            if (heute.dayOfWeek == DayOfWeek.MONDAY) add(heute.minusDays(3))
        }
        kalender = runCatching { state.quarterlyDates(tage).values.filterNotNull().flatten().map { it.symbol }.toSet() }.getOrDefault(emptySet())
    }
    LaunchedEffect(Unit) { if (stand.eintraege.isEmpty()) runCatching { state.loadNews() } }
    var aus by remember { mutableStateOf(MoverHinweise.LEER) }
    LaunchedEffect(stand.eintraege, kandidaten, kalender) {
        if (kandidaten.isEmpty()) { aus = MoverHinweise(kalender, emptySet()); return@LaunchedEffect }
        val grenze = System.currentTimeMillis() - 2 * 86_400_000L
        aus = withContext(Dispatchers.Default) {
            val zahlen = HashSet(kalender)
            val analyst = HashSet<String>()
            for (e in stand.eintraege) {
                if (e.zeit in 1 until grenze) continue
                val arten = NachrichtArt.kindsOf(e.titel)
                val z = NachrichtArt.Art.ZAHLEN in arten
                val a = NachrichtArt.Art.ANALYST in arten
                if (!z && !a) continue
                for ((s, _) in NachrichtEinordnung.companiesIn(e.titel, kandidaten)) { if (z) zahlen += s; if (a) analyst += s }
            }
            MoverHinweise(zahlen, analyst)
        }
    }
    return aus
}

// Row of a mover: below it price and reason, on the right the change with RVOL.
@Composable
internal fun MoverRow(state: AppState, e: MoverEintrag, hinweise: MoverHinweise, onOpen: (String) -> Unit) {
    // Below 0,1 there is no value (861: "0,0" for foreign listings with little trading)
    val rvol = MoverGrund.rvol(e.q)?.takeIf { it >= 0.1 }
    val grund = MoverGrund.groundFor(e.q, e.symbol in hinweise.zahlen, e.symbol in hinweise.analyst)
    AssetRow(
        state = state, symbol = e.symbol, name = e.name,
        subtitle = Fmt.quotePriceText(e.q),
        zusatz = listOfNotNull(app.tryfolio.sessionMarker(e.q).ifBlank { null }, rvol?.let { S.moverRvol(Fmt.num(it, 1)) }, grund?.let { S.moverReason(it.ordinal) }).joinToString(PUNKT).ifBlank { null },
        change = e.aenderung, changeText = Fmt.pct(abs(e.aenderung)),
        onClick = { onOpen(e.symbol) },
    )
}

// Headline with kind and, if a stock is named, its symbol
internal class NewsInfo(val arten: List<NachrichtArt.Art>, val symbol: String?)

// Kind and named stock of the latest 1000 headlines (NewsInfoAuswahl), plus of all headlines from extra (portfolio tab, older headlines
// of a kind), computed in the background. The key is the item's id; computed results are kept.
@Composable
internal fun rememberNewsInfos(eintraege: List<Rss.Eintrag>, extra: List<Rss.Eintrag> = emptyList()): Map<String, NewsInfo> {
    var aus by remember { mutableStateOf<Map<String, NewsInfo>>(emptyMap()) }
    val katalog = remember { app.tryfolio.market.Catalog.get().aktien.map { it.s to it.n } }
    val bekannt = remember { java.util.concurrent.ConcurrentHashMap<String, NewsInfo>() }
    LaunchedEffect(eintraege, extra) {
        aus = withContext(Dispatchers.Default) {
            NewsInfoAuswahl.selectItems(eintraege, extra).associate { e ->
                e.id to bekannt.getOrPut(e.id + "|" + e.titel) { NewsInfo(NachrichtArt.kindsOf(e.titel), NachrichtEinordnung.companiesIn(e.titel, katalog).firstOrNull()?.first) }
            }
        }
    }
    return aus
}

// Headline filters: kind (null = all) and minimum move of the named stock in percent (0 = off)
internal fun newsFilter(
    liste: List<Rss.Eintrag>, art: NachrichtArt.Art?, kursAb: Int, infos: Map<String, NewsInfo>, kurse: Map<String, Quote>,
): List<Rss.Eintrag> {
    if (art == null && kursAb <= 0) return liste
    return liste.filter { e ->
        val i = infos[e.id]
        (art == null || (i != null && art in i.arten)) &&
            (kursAb <= 0 || (i?.symbol?.let { s -> kurse[s]?.todayPct(System.currentTimeMillis())?.let { abs(it) >= kursAb } } == true))
    }
}

internal val NEWS_KURS_AB = listOf(1, 2, 5)

// Pills above the list: kind of headline and minimum move
@Composable
internal fun NewsKindBar(
    art: NachrichtArt.Art?, kursAb: Int, onArt: (NachrichtArt.Art?) -> Unit, onKurs: (Int) -> Unit,
    // Theme filter (0.81): a pill before the kinds that opens a filter sheet; without onThema it is missing
    thema: app.tryfolio.engine.NewsThemen.Thema? = null, onThema: ((app.tryfolio.engine.NewsThemen.Thema?) -> Unit)? = null,
    // Themes with items in the list (0.88), most frequent first; without a specification all themes are there
    themenListe: List<app.tryfolio.engine.NewsThemen.Thema>? = null,
    // Categories of the themes in the Wichtigste (most important) tab (0.88); without onKat they are missing
    kategorien: List<app.tryfolio.engine.WichtigThemen.Kat> = emptyList(), kat: app.tryfolio.engine.WichtigThemen.Kat? = null,
    onKat: ((app.tryfolio.engine.WichtigThemen.Kat?) -> Unit)? = null,
    // Industry or theme (0.86): a pill after the themes with a selection sheet; without onBranche it is missing
    branche: String? = null, brancheEintraege: List<Rss.Eintrag> = emptyList(), onBranche: ((String?) -> Unit)? = null,
) {
    val rollen = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().horizontalMouseScroll(rollen).padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip(S.all, active = art == null && thema == null && branche == null && kat == null) { onArt(null); onThema?.invoke(null); onBranche?.invoke(null); onKat?.invoke(null) }
        if (onKat != null) kategorien.forEach { k -> Chip(app.tryfolio.i18n.WichtigTexte.categoryOf(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, k), active = kat == k) { onKat(if (kat == k) null else k) } }
        if (onThema != null) NewsTopicPills(themenListe ?: app.tryfolio.engine.NewsThemen.Thema.entries.filter { it != app.tryfolio.engine.NewsThemen.Thema.ANALYSEN }, thema, onThema)
        if (onBranche != null) NewsIndustryPill(branche, brancheEintraege, onBranche, rollen)
        NachrichtArt.Art.entries.forEach { a -> Chip(S.nwKind(a.ordinal), active = art == a) { onArt(if (art == a) null else a) } }
        NEWS_KURS_AB.forEach { x -> Chip(S.nwPriceFrom(x), active = kursAb == x) { onKurs(if (kursAb == x) 0 else x) } }
    }
}

// Row below the headline: kind, named stock and its price change
@Composable
internal fun NewsKindRow(art: NachrichtArt.Art?, symbol: String?, aenderung: Double?, modifier: Modifier = Modifier) {
    if (art == null && (symbol == null || aenderung == null)) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        val grau = MaterialTheme.colorScheme.onSurfaceVariant
        if (art != null) Text(S.nwKind(art.ordinal), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
        if (art != null && symbol != null && aenderung != null) Text(PUNKT, style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
        // The name from the catalogue replaces numeric tickers (7203.T, 000660.KS); without a name the detail is dropped
        val anzeige = symbol?.let { HeatmapBeschriftung.displayLabel(it, app.tryfolio.market.Symbols.find(it)?.name, ohneEndung = false) }
        if (anzeige != null && aenderung != null) {
            Text(anzeige + " ", style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
            MetricValue(aenderung, Fmt.pct(abs(aenderung)), style = MaterialTheme.typography.labelSmall)
        }
    }
}

// As-of date of the percentages in the lists of the biggest moves, if it is not today's trading day (0.86): small line below the heading
@Composable
internal fun MoversAsOfRow(text: String) {
    Text(
        text, Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
