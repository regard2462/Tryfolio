package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Order
import app.tryfolio.data.OrderType
import app.tryfolio.data.Side
import app.tryfolio.i18n.S
import app.tryfolio.market.BehoerdenRepository
import app.tryfolio.market.Politik
import androidx.compose.ui.semantics.Role

// Building blocks of the security page (5.91): header of an expandable section, open orders of the security, the sheet with
// all metrics and the shared card of short sales. Price alert and note have been in the header row since 5.92.

// Topics in the collapsed section „Hintergrund“ (background) in the order of the cards.
internal enum class HintergrundThema { TRENDS, HANDELNDE, FUEHRUNG, HALTER, STRUKTUR, FDA, BEHOERDEN, LOBBY, STUDIEN, FAHRZEUGE, PRODUKTE, BESCHWERDEN, ACHTK_WARN, ACHTK_DEAL, FINANZIERUNG, KETTE }

// Header of a section that expands and collapses on tap: title like SectionHeader, below it a gray line on
// what is inside, the arrow on the right.
@Composable
internal fun ExpandHeader(titel: String, untertitel: String, offen: Boolean, maxZeilen: Int = 2, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp)
            .padding(horizontal = 20.dp).padding(top = 22.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.titleLarge)
            if (untertitel.isNotBlank()) DotSeparatedText(untertitel, maxZeilen = maxZeilen, modifier = Modifier.padding(top = 2.dp))
        }
        Spacer(Modifier.width(12.dp))
        ExpandArrow(offen, hoehe = PfeilGroesse.KOPF)
    }
}

// Expandable row in the tools section (5.93): looks like a tool row, the arrow points down
// and rotates on expanding.
@Composable
internal fun ExpandRow(titel: String, untertitel: String, offen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.titleSmall)
            if (untertitel.isNotBlank()) DotSeparatedText(untertitel, modifier = Modifier.padding(end = 56.dp))
        }
        ExpandArrow(offen)
    }
}

// Open orders of this security as a short list; a tap opens the page of all orders to change or cancel.
@Composable
internal fun OpenOrdersSummary(orders: List<Order>, onClick: () -> Unit) {
    if (orders.isEmpty()) return
    IntermediateHeading(S.bwOffeneOrders)
    orders.take(4).forEachIndexed { zi, o ->
        if (zi > 0) SeparatorLine()
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DotSeparatedText(shortOrderText(o), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            ChevronRight()
        }
    }
    if (orders.size > 4) Text(
        S.bbAlleAnzeigen, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
        modifier = Modifier.textClick(20.dp, onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
    )
}

// Kind, share count and price limit of an order in one row, as in the order list.
private fun shortOrderText(o: Order): String = buildString {
    append(if (o.side == Side.BUY) S.buy else S.sell)
    append("  ").append(Fmt.qty(o.qty)).append(" ").append(S.pieces)
    when (o.type) {
        OrderType.LIMIT -> append("  ").append(S.limit).append(" ").append(Fmt.limitPriceText(o))
        OrderType.STOP -> append("  ").append(S.stop).append(" ").append(Fmt.limitPriceText(o))
        OrderType.TRAILING_STOP -> append("  ").append(S.trailingInfo(Fmt.pct(o.trailPct), Fmt.priceEuro(o.limitPrice)))
        OrderType.MARKET -> {}
    }
}

// All metrics in one sheet, for stocks in groups (5.92); a tap explains the metric, the ISIN can be
// copied.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AllMetricsSheet(
    name: String,
    gruppen: List<Pair<String?, List<Pair<String, String>>>>,
    onRowClick: (String) -> Unit,
    aktion: (String) -> Pair<String, () -> Unit>?,
    onDismiss: () -> Unit,
    ende: @Composable () -> Unit = {},
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text(S.bwAlleKennzahlen, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
            Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            Spacer(Modifier.height(8.dp))
            gruppen.forEach { (titel, zeilen) ->
                if (titel != null) IntermediateHeading(titel, Modifier.padding(top = 8.dp))
                StatPages(listOf(zeilen), onRowClick = onRowClick, aktion = aktion, infoSymbol = true)
            }
            ende()
        }
    }
}

// Explanation to expand (5.97): a quiet row with a short label and an arrow on the right; a tap on row or text expands and collapses again.
// Expanded it shows bullet points with hanging indent (0.68). zwischen: further content after the text (0.80), after that
// optionally a second text (nach).
@Composable
internal fun ExpandableExplanation(
    text: String, modifier: Modifier = Modifier, titel: String = S.infoErklaerung, zusatz: String? = null,
    zwischen: (@Composable () -> Unit)? = null, nach: String? = null, kopf: (@Composable () -> Unit)? = null,
) {
    var offen by rememberSaveable(text) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { offen = !offen }.heightIn(min = 48.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(titel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (zusatz != null) Text(zusatz, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            ExpandArrow(offen)
        }
        if (offen && kopf != null) kopf()
        if (offen) BulletText(
            text,
            modifier = Modifier.textClick(20.dp) { offen = !offen }.padding(horizontal = 20.dp).padding(bottom = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (offen && zwischen != null) zwischen()
        if (offen && nach != null) BulletText(
            nach,
            modifier = Modifier.textClick(20.dp) { offen = !offen }.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// Note without FINRA access: where to get it and the FINRA pages in the browser.
@Composable
private fun FinraWithoutAccess(kopf: Boolean, oeffnen: ((String) -> Unit)?) {
    val uri = appLinks()
    Column(Modifier.fillMaxWidth()) {
        if (kopf) SectionHeader(S.bhLeer)
        oeffnen?.let { NavRow(S.bhFinraOhne) { it("zugaenge") } }
        SourceLine(S.bhFinraLeerLink, onClick = { runCatching { uri.openUri(app.tryfolio.market.Finra.LEER_SEITE) } })
        SourceLine(S.bhFinraAtsLink, onClick = { runCatching { uri.openUri(app.tryfolio.market.Finra.ATS_SEITE) } })
    }
}

// Trading via dark pools (ATS) per week (5.94), only with own FINRA access: share of the week's trading volume, history
// over half a year and the largest platforms of the most recent week.
@Composable
internal fun DarkPoolCard(state: AppState, symbol: String) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    if (settings.keyFinraId.isBlank() || settings.keyFinraSecret.isBlank()) return
    var dp by remember(symbol) { mutableStateOf<BehoerdenRepository.DarkPool?>(null) }
    var kerzen by remember(symbol) { mutableStateOf<List<app.tryfolio.data.Candle>>(emptyList()) }
    LaunchedEffect(symbol, settings.keyFinraId, settings.keyFinraSecret) {
        dp = runCatching { state.behoerden.darkPool(symbol.replace('-', '.'), settings.keyFinraId, settings.keyFinraSecret) }.getOrNull()
        if (dp != null) kerzen = state.dailyCloses(symbol)
    }
    val d = dp ?: return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val anteile = remember(d, kerzen) { app.tryfolio.market.Finra.sharesOf(d.wochen, kerzen) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(S.dpTitel, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        val letzte = d.wochen.last()
        val anteil = anteile.lastOrNull()?.takeIf { it.first == letzte.woche }?.second
        val schnitt = anteile.takeIf { it.size >= 4 }?.let { l -> l.sumOf { it.second } / l.size }
        Text(
            S.dpWeek(Fmt.date(Politik.dayOf(letzte.woche)), Fmt.num(letzte.aktien, 0), anteil?.let { Fmt.pct(it * 100, 1) }, schnitt?.let { Fmt.pct(it * 100, 1) }, anteile.size),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        if (anteile.size >= 4) {
            val punkte = remember(anteile) { anteile.mapNotNull { (w, a) -> Politik.dayOf(w).takeIf { it > 0 }?.let { it to a * 100 } } }
            Column(Modifier.padding(horizontal = 20.dp)) {
                SinceLevelRow(punkte)
                FreeHistoryChart(punkte, punkte.minOf { it.second })
            }
        }
        if (d.plaetze.isNotEmpty()) {
            val summe = d.plaetze.sumOf { it.aktien }.coerceAtLeast(1.0)
            IntermediateHeading(S.dpPlattformen)
            d.plaetze.take(3).forEachIndexed { i, p ->
                ShareBar(p.name, Fmt.pct(p.aktien / summe * 100, 0), p.aktien / summe, AnteilsFarben.sequenceOf(i))
            }
        }
        Text(S.dpDelay(d.stufe), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
        ExpandableExplanation(S.dpErklaerung, Modifier.padding(bottom = 4.dp))
    }
}

// Short sales in one card: for US stocks share of trading volume and open short interest according to FINRA, otherwise the
// published short positions from Paris, Stockholm and London. Without data the card stays away.
@Composable
internal fun ShortSaleCard(state: AppState, symbol: String, isin: String, usWert: Boolean, kopf: Boolean = true, oeffnen: ((String) -> Unit)? = null) {
    ShortSaleCore(state, symbol, isin, usWert, kopf, oeffnen)
    // Borrow fee for US stocks: only the link to the report page, no fetch
    if (usWert) {
        val uri = appLinks()
        SourceLine(S.bhLeihgebuehr, onClick = { runCatching { uri.openUri("https://www.iborrowdesk.com/report/" + symbol.uppercase()) } })
    }
}

@Composable
private fun ShortSaleCore(state: AppState, symbol: String, isin: String, usWert: Boolean, kopf: Boolean, oeffnen: ((String) -> Unit)?) {
    if (!usWert) {
        if (isin.length == 12 && !isin.startsWith("US")) ShortPositionsCard(state, isin, kopf)
        return
    }
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    // Without own FINRA access (5.94) only a note and the way to the numbers in the browser
    if (settings.keyFinraId.isBlank() || settings.keyFinraSecret.isBlank()) {
        FinraWithoutAccess(kopf, oeffnen)
        return
    }
    var l by remember(symbol) { mutableStateOf<BehoerdenRepository.Leerverkauf?>(null) }
    LaunchedEffect(symbol, settings.keyFinraId, settings.keyFinraSecret) {
        l = runCatching { state.behoerden.shortSaleData(symbol.replace('-', '.'), settings.keyFinraId, settings.keyFinraSecret) }.getOrNull()
    }
    val d = l ?: return
    if (d.tage.isEmpty() && d.bestand.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        if (kopf) SectionHeader(S.bhLeer)
        if (d.tage.isNotEmpty()) {
            val zehn = d.tage.takeLast(10)
            KeyValueRow(
                S.bhShortShare(zehn.size), Fmt.pct(zehn.sumOf { it.leer } / zehn.sumOf { it.gesamt }.coerceAtLeast(1.0) * 100, 0),
                hint = S.bhLeerAnteilHinweis,
            )
        }
        d.bestand.lastOrNull()?.let { b ->
            val aenderung = if (b.vorher > 0) (b.aktien.toDouble() / b.vorher - 1) * 100 else null
            KeyValueRow(S.bhShortOpen(Fmt.date(Politik.dayOf(b.stichtag))), Fmt.num(b.aktien.toDouble(), 0))
            aenderung?.let { KeyValueRow(S.bhLeerAenderung, Fmt.signedPct(it, 1)) }
            b.tageEindecken?.let { KeyValueRow(S.bhLeerEindecken, Fmt.num(it, 1)) }
        }
        // History of open short sales over up to three years (5.94), in millions of shares
        if (d.bestand.size >= 3) {
            val punkte = remember(d) { d.bestand.mapNotNull { b -> Politik.dayOf(b.stichtag).takeIf { it > 0 }?.let { it to b.aktien / 1e6 } } }
            Text(
                S.bhShortHistory(Fmt.date(punkte.first().first), Fmt.num(punkte.minOf { it.second }, 1), Fmt.num(punkte.maxOf { it.second }, 1)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp),
            )
            Column(Modifier.padding(horizontal = 20.dp)) {
                SinceLevelRow(punkte)
                FreeHistoryChart(punkte, punkte.minOf { it.second })
            }
        }
        ExpandableExplanation(S.bhLeerErklaerung, Modifier.padding(bottom = 4.dp))
    }
}
