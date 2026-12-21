package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import app.tryfolio.market.Derivate
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Account
import app.tryfolio.data.Position
import app.tryfolio.data.Valuation
import app.tryfolio.data.ValuedPosition
import app.tryfolio.i18n.S
import app.tryfolio.market.Portfolioverlauf

// Another person's portfolio for the tools from Analytics: representatives, senators and the President.
// Otherwise the tools read the user's own portfolio; inside LocalFremdesDepot they compute with this one.
data class FremdesDepot(
    val name: String,
    val valuation: Valuation,
    val account: Account,
    // Value in options per symbol (euros), part of the position; the portfolio check counts it as a leveraged product.
    val optionen: Map<String, Double> = emptyMap(),
    // The person's home currency (representatives, senators, President: US dollar).
    val heim: String = "USD",
)

val LocalFremdesDepot = compositionLocalOf<FremdesDepot?> { null }

// Conversion of the reported dollar amounts into shares and euros. nativePrice is the price in the trading currency (for foreign tickers
// e.g. GBp), so the conversion computes via the euro price and the dollar rate. If the dollar rate is unknown, the price in the
// trading currency applies only for a listing in US dollars; otherwise null.
internal object FremdesDepotRechnung {
    private fun amountInEuro(usd: Double, usdJeEuro: Double): Double? = if (usdJeEuro > 0.0) usd / usdJeEuro else null

    fun piecesOf(usd: Double, preisEur: Double, nativePreis: Double, nativeWaehrung: String, usdJeEuro: Double): Double? {
        if (preisEur <= 0.0 || usd <= 0.0) return null
        amountInEuro(usd, usdJeEuro)?.let { return it / preisEur }
        return if (nativeWaehrung.equals("USD", ignoreCase = true) && nativePreis > 0.0) usd / nativePreis else null
    }

    fun optionPriceEur(optionUsd: Double, preisEur: Double, nativePreis: Double, nativeWaehrung: String, usdJeEuro: Double): Double? {
        if (preisEur <= 0.0 || optionUsd <= 0.0) return null
        amountInEuro(optionUsd, usdJeEuro)?.let { return it }
        return if (nativeWaehrung.equals("USD", ignoreCase = true) && nativePreis > 0.0) optionUsd / nativePreis * preisEur else null
    }
}

// Valuation for the tools: the other person's portfolio, otherwise the user's own.
@Composable
internal fun portfolioValuation(state: AppState): Valuation {
    val f = LocalFremdesDepot.current
    if (f != null) return f.valuation
    val v by state.valuation.collectAsStateWithLifecycle()
    return v
}

// Account for the tools: the other person's portfolio (without cash, savings plans and bookings), otherwise the user's own.
@Composable
internal fun portfolioAccount(state: AppState): Account {
    val f = LocalFremdesDepot.current
    if (f != null) return f.account
    val a by state.account.collectAsStateWithLifecycle()
    return a
}

// Estimated holdings of a person as positions in euros: share count from the value in US dollars and today's price.
// Without amounts (precomputed history of the President) ersatzSumme distributes the shares.
@Composable
internal fun rememberForeignPortfolio(state: AppState, name: String, pv: Portfolioverlauf.KongressVerlauf?, ersatzSumme: Double): FremdesDepot? {
    val werte = remember(pv, ersatzSumme) {
        pv?.werte?.takeIf { it.isNotEmpty() }
            ?: pv?.bestand?.let { Portfolioverlauf.valuesFromHoldings(it, ersatzSumme) }.orEmpty()
    }
    val symbole = remember(werte) { werte.map { CopyRouten.symbolFor(it.kuerzel) }.distinct() }
    LaunchedEffect(symbole) { if (symbole.isNotEmpty()) runCatching { state.market.track(symbole) } }
    val quotes by state.quotes.collectAsStateWithLifecycle()
    if (werte.isEmpty()) return null
    val positionen = werte.mapNotNull { w ->
        val sym = CopyRouten.symbolFor(w.kuerzel)
        val q = quotes[sym] ?: return@mapNotNull null
        if (q.price <= 0 || w.usd <= 0) return@mapNotNull null
        val stueck = FremdesDepotRechnung.piecesOf(w.usd, q.price, q.nativePrice, q.nativeCurrency, Fmt.usdJeEuro) ?: return@mapNotNull null
        val einstand = if (w.einstand > 0) w.einstand / w.usd * q.price else q.price
        ValuedPosition(
            Position(key = sym, name = CopyRouten.name(w.kuerzel, w.name), symbol = sym, qty = stueck, avgPrice = einstand, openedAt = 0L),
            price = q.price, prevPrice = q.prevClose.takeIf { it > 0 } ?: q.price,
        )
    }
    if (positionen.isEmpty()) return null
    val v = Valuation(positions = positionen, cash = 0.0, deposited = positionen.sumOf { it.invested })
    val optionen = werte.filter { it.optionUsd > 0 }.mapNotNull { w ->
        val sym = CopyRouten.symbolFor(w.kuerzel)
        val q = quotes[sym] ?: return@mapNotNull null
        FremdesDepotRechnung.optionPriceEur(w.optionUsd, q.price, q.nativePrice, q.nativeCurrency, Fmt.usdJeEuro)?.let { sym to it }
    }.toMap()
    return FremdesDepot(name, v, Account(positions = positionen.map { it.position }), optionen)
}

// Current positions of a person, estimated from the reported transactions, directly as LazyColumn items
// (stutter-free even with over 1,000 positions, as for the President). Calls and puts are shown below as an indented,
// smaller subcategory (organization chart line), expanded by default, and can be collapsed via the V.
internal fun LazyListScope.currentPositions(
    state: AppState,
    werte: List<Portfolioverlauf.Wert>,
    bestand: List<Pair<String, Double>>,
    alle: Boolean,
    onAlle: () -> Unit,
    eingeklappt: Set<String>,
    onUmschalten: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    val summe = werte.sumOf { it.usd }
    if (werte.isEmpty() && bestand.isEmpty()) return
    item(key = "pos-kopf", contentType = "abschnitt") { SectionHeader(S.copyPositionsTitle) }
    if (werte.isNotEmpty() && summe > 0) {
        val mitZweigen = werte.any { hasBranches(it) }
        val gezeigt = if (alle) werte else werte.take(10)
        itemsIndexed(gezeigt, key = { _, w -> "pos-" + w.kuerzel }, contentType = { _, _ -> "position" }) { idx, w ->
            CurrentPositionRow(
                state = state,
                w = w,
                summe = summe,
                mitTrenner = idx > 0,
                mitZweigen = mitZweigen,
                auf = w.kuerzel !in eingeklappt,
                onUmschalten = { onUmschalten(w.kuerzel) },
                onOpen = onOpen,
            )
        }
        if (werte.size > 10) {
            item(key = "pos-mehr", contentType = "aktion") {
                ActionLineWide(if (alle) S.copyPositionsFewer else S.copyPositionsAll(werte.size), onClick = onAlle)
            }
        }
    } else {
        val gezeigt = if (alle) bestand else bestand.take(10)
        itemsIndexed(gezeigt, key = { _, it -> "posb-" + it.first }, contentType = { _, _ -> "position-anteil" }) { idx, (k, anteil) ->
            val sym = remember(k) { CopyRouten.symbolFor(k) }
            val name = remember(k) { CopyRouten.name(k, k) }
            WithDivider(idx > 0) {
                Row(Modifier.fillMaxWidth().clickable { onOpen(sym) }.padding(horizontal = 20.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    InstrumentLogo(state, sym, name, size = 32)
                    Spacer(Modifier.width(12.dp))
                    NameText(name, zusatz = " ($k)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text(Fmt.pct(anteil * 100, 1), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                }
            }
        }
        if (bestand.size > 10) {
            item(key = "posb-mehr", contentType = "aktion") {
                ActionLineWide(if (alle) S.copyPositionsFewer else S.copyPositionsAll(bestand.size), onClick = onAlle)
            }
        }
    }
    item(key = "pos-hinweis", contentType = "hinweis") {
        NoteInfo(S.copyPositionsNote + " " + app.tryfolio.i18n.Runde9aTexte.t("pos.ergebnis"), kurz = S.copyPositionsNote.substringBefore(":"), modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
    }
}

@Composable
private fun CurrentPositionRow(
    state: AppState,
    w: Portfolioverlauf.Wert,
    summe: Double,
    mitTrenner: Boolean,
    mitZweigen: Boolean,
    auf: Boolean,
    onUmschalten: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sym = remember(w.kuerzel) { CopyRouten.symbolFor(w.kuerzel) }
    val name = remember(w.kuerzel, w.name) { CopyRouten.name(w.kuerzel, w.name) }
    val hatZweige = hasBranches(w)
    Column {
        if (mitTrenner) SeparatorLine()
        Row(
            Modifier.fillMaxWidth().clickable { onOpen(sym) }.padding(start = 20.dp, end = if (mitZweigen) 8.dp else 20.dp).padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InstrumentLogo(state, sym, name, size = 32)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                NameText(name, zusatz = " (${w.kuerzel})", style = MaterialTheme.typography.titleSmall)
                Text(S.copyPositionShare(Fmt.pct(w.usd / summe * 100, 1)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(undivided(Fmt.compactDollar(w.usd)), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                resultOf(w.usd, w.einstand)?.let { r ->
                    ChangeValue(r, Fmt.pct(kotlin.math.abs(r), 1), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (mitZweigen) ExpandButton(auf, hatZweige, onUmschalten)
        }
        if (auf && hatZweige) {
            w.teile.forEachIndexed { i, t ->
                BranchRows(state, sym, name, t, w.usd, letzter = i == w.teile.lastIndex, rechts = if (mitZweigen) ZWEIG_KNOPF + 8.dp else 20.dp) {
                    val d = t.derivat
                    if (d == null) onOpen(sym) else scope.launch {
                        val id = state.derivativeForOption(sym, d.art == Derivate.Art.CALL, d.strike!!, d.verfall!!)
                        onOpen(if (id != null) DERIVAT_ROUTE + id else sym)
                    }
                }
            }
        }
    }
}

// Width of the V for expanding on the right of the line.
internal val ZWEIG_KNOPF = 36.dp

// A position expands as soon as it contains an option with strike and expiry.
private fun hasBranches(w: Portfolioverlauf.Wert): Boolean = w.teile.any { it.derivat != null }

private fun resultOf(usd: Double, einstand: Double): Double? = if (einstand > 0) (usd / einstand - 1) * 100 else null

// Sub-branch of an estimated position: shares or an option with strike and expiry.
@Composable
private fun BranchRows(
    state: AppState, sym: String, name: String, t: Portfolioverlauf.Teil, gesamt: Double, letzter: Boolean, rechts: Dp, onClick: () -> Unit,
) {
    val signal = LocalSignal.current
    val d = t.derivat
    val titel = if (d == null) S.copyPartShares else S.copyPartOption(
        d.art == Derivate.Art.CALL, Fmt.num(d.strike!!, if (d.strike % 1.0 == 0.0) 0 else 2), Fmt.date(d.verfall!!),
        d.verfall < System.currentTimeMillis(),
    )
    val r = resultOf(t.usd, t.einstand)
    BranchRow(
        logo = { InstrumentLogo(state, sym, name, size = 22) }, titel = titel, untertitel = S.copyPartShare(Fmt.pct(t.usd / gesamt * 100, 1)),
        wert = Fmt.compactDollar(t.usd), zusatz = r?.let { Fmt.pct(kotlin.math.abs(it), 1) }, zusatzFarbe = if ((r ?: 0.0) >= 0) signal.up else signal.down,
        zusatzRichtung = r, letzter = letzter, rechts = rechts, onClick = onClick,
    )
}

// Sub-branch of a position (current positions, investors' holdings): line from the position's logo (32 to 36 dp),
// smaller logo, title, subtitle, on the right the value and below it optionally an addition. rechts: spacing on the right so that
// the values are below those of the position.
@Composable
internal fun BranchRow(
    logo: @Composable () -> Unit,
    titel: String,
    untertitel: String,
    wert: String,
    letzter: Boolean,
    rechts: Dp,
    untertitelFarbe: Color? = null,
    // Color of the title (calls green, puts red)
    titelFarbe: Color? = null,
    zusatz: String? = null,
    zusatzFarbe: Color? = null,
    // With a direction the drawn triangle is before the addition (the addition is then the amount without sign)
    zusatzRichtung: Double? = null,
    onClick: () -> Unit,
) {
    val linie = MaterialTheme.colorScheme.outlineVariant
    SubcategoryContent {
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(onClick = onClick).padding(start = 24.dp, end = rechts),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Organization chart connecting line from the position down and indented to the sub-branch
            Canvas(Modifier.width(30.dp).fillMaxHeight()) {
                val x = 12.dp.toPx()
                val mitte = size.height / 2f
                val st = 1.dp.toPx()
                drawLine(linie, Offset(x, 0f), Offset(x, if (letzter) mitte else size.height), st)
                drawLine(linie, Offset(x, mitte), Offset(size.width, mitte), st)
            }
            Spacer(Modifier.width(4.dp))
            logo()
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                FullText(titel, style = MaterialTheme.typography.bodySmall.let { if (titelFarbe != null) it.copy(color = titelFarbe) else it })
                DotSeparatedText(untertitel, style = MaterialTheme.typography.labelSmall, color = untertitelFarbe ?: MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(undivided(wert), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
                zusatz?.let {
                    if (zusatzRichtung != null) ChangeValue(zusatzRichtung, it, style = MaterialTheme.typography.labelSmall)
                    else Text(it, style = MaterialTheme.typography.labelSmall, color = zusatzFarbe ?: MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

// The wide V on the right of a line that expands and collapses its sub-branches; without branches the space stays empty.
@Composable
internal fun ExpandButton(auf: Boolean, aktiv: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.width(ZWEIG_KNOPF).height(40.dp).clip(RoundedCornerShape(Radius.chip))
            .then(if (aktiv) Modifier.clickable(onClick = onClick).semantics { contentDescription = S.copyPartsToggle(auf) } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (aktiv) ExpandArrow(auf)
    }
}

// Tools from Analytics that compute with a person's holdings; the comparison with indices is in the portfolio history.
// [0.82] Weighting (efficient frontier, factors) computes solely from positions and values of portfolioValuation.
internal val PERSONEN_WERKZEUGE = listOf(PortfolioTool.CHECK, PortfolioTool.DIVIDENDS, PortfolioTool.WEALTH, PortfolioTool.WITHDRAWAL, PortfolioTool.GRENZE, PortfolioTool.FAKTOREN)
// Pages that are in the persons' sheets: the tools above and all pages of the portfolio check. The lines are bundles
// as in the tool list, with the pages of this set (personToolRows).
internal val PERSONEN_ERLAUBT: Set<PortfolioTool> = PERSONEN_WERKZEUGE.toSet() + CHECK_SEITEN

// Sheet with the tools for a person; a tap opens the tool with their estimated portfolio.
// [0.75] depot null: the prices of the holdings are still missing. The sheet is there immediately anyway and shows that it is loading
// (without connection with a button for a new attempt); the tools appear in it as soon as the prices are there.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PersonTools(
    state: AppState,
    name: String,
    depot: FremdesDepot?,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    // Open tool; the caller remembers it so that it comes back after an opened security (Wiederkehr).
    werkzeug: PortfolioTool? = null,
    onWerkzeug: (PortfolioTool?) -> Unit = {},
    sofort: Boolean = false,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetStateFor(sofort),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text(S.toolsTitle, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
            Text(S.copyToolsFor(depot?.name ?: name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp))
            Spacer(Modifier.height(8.dp))
            if (depot != null) personToolRows().forEach { (titel, unter, start) -> NavRow(titel, unter) { reopenBundle(start.name); onWerkzeug(start) } }
            else ToolsLoading(state)
        }
    }
    if (depot != null) werkzeug?.let { t ->
        CompositionLocalProvider(LocalFremdesDepot provides depot) {
            PortfolioToolSheet(state, t, onDismiss = { onWerkzeug(null) }, onOpen = onOpen, sofort = sofort)
        }
    }
}

// While the prices of the holdings are missing: "Laedt" (Loading), without connection the note with a button for a new attempt.
// The button requests the prices again; when they arrive, the tools appear in the open sheet.
@Composable
private fun ToolsLoading(state: AppState) {
    var takt by remember { mutableStateOf(0) }
    // Check every few seconds whether the connection is missing (the prices arrive via the running price query)
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(3_000); takt++ } }
    val ohneNetz = remember(takt) { state.market.isOffline() }
    val scope = rememberCoroutineScope()
    if (ohneNetz) EmptyHint(S.ohneVerbindung, S.erneutVersuchen to { scope.launch { runCatching { state.market.refresh() } } })
    else ToolNote(S.toolLoading)
}

// Image of a person's tools (or of the open tool) below an opened security.
@Composable
internal fun PersonToolsPage(state: AppState, depot: FremdesDepot, werkzeug: PortfolioTool?) {
    CompositionLocalProvider(LocalFremdesDepot provides depot) {
        if (werkzeug != null) PortfolioToolContent(state, werkzeug, onOpen = {})
        else Column(Modifier.fillMaxSize().padding(bottom = 32.dp)) {
            Text(S.toolsTitle, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
            Text(S.copyToolsFor(depot.name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp))
            Spacer(Modifier.height(8.dp))
            personToolRows().forEach { (titel, unter, _) -> NavRow(titel, unter) {} }
        }
    }
}
