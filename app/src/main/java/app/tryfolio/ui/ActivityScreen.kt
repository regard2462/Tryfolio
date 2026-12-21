package app.tryfolio.ui

import androidx.compose.foundation.lazy.itemsIndexed
import app.tryfolio.plattform.mouseSwipe
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.docs.Documents
import app.tryfolio.i18n.S
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.setValue

// Title in the chosen language, older bookings keep their text.
fun txTitleOf(tx: Transaction): String {
    // The title of a bet is, as on the bets page, in the app's language (2539e)
    val titel = if (tx.type == app.tryfolio.data.TxType.BET) pmText(tx.title) else tx.title
    return when (tx.tag) {
        "FEE" -> S.txTitle("FEE", titel)
        "" -> titel
        else -> S.txTitle(tx.tag, titel).ifBlank { S.txLabel(tx.type) }
    }
}

private fun betSubtitle(tx: Transaction): String =
    if (tx.type == app.tryfolio.data.TxType.BET) app.tryfolio.engine.Wetten.subtitleParts(tx.subtitle).joinToString("  ") { pmText(it) } else tx.subtitle

fun txSubtitleOf(tx: Transaction): String {
    if (tx.tag.isBlank()) return betSubtitle(tx)
    if (tx.tag == "FEE") return tx.title
    val extra = when (tx.tag) {
        "INTEREST" -> Fmt.pct(tx.extra)
        "ALERT_ABOVE", "ALERT_BELOW" -> Fmt.priceEuro(tx.extra)
        "ALERT_MOVE", "ALERT_SIGMA", "ALERT_RADAR" -> Fmt.signedPct(tx.extra)
        "ALERT_SMA_UP", "ALERT_SMA_DOWN", "ALERT_VOLUME", "ALERT_EXDIV", "ALERT_INSIDER", "ALERT_INSIDER_SELL", "ALERT_HIGH52", "ALERT_LOW52", "ALERT_EARNINGS", "ALERT_8K" -> Fmt.alertExtra(tx.tag, tx.extra)
        "PLAN_FAILED" -> Fmt.parseEuroAmount(tx.extra)
        "PLAN_SKIPPED" -> Fmt.qty(tx.extra)
        else -> ""
    }
    return S.txSubtitle(tx.tag, tx.via, Fmt.qty(tx.qty), Fmt.exchangeRateText(tx.symbol, tx.price, tx.derivative != null, tx.ts), Fmt.signedEuro(app.tryfolio.engine.VerkaufTagKurs.realizedVolatility(tx)), extra, betSubtitle(tx))
}

// Type and subtitle of a row; if the subtitle already starts with the type ("Kauf 1 zu 6,35 €"), it is not put in front twice
internal fun txLinesSubtitle(art: String, unter: String): String {
    if (unter.isBlank()) return art
    if (art.isBlank() || app.tryfolio.engine.Wetten.subtitleParts(unter).any { it.startsWith(art) }) return unter
    return "$art  $unter"
}

// All events of the portfolio grouped by day. Each entry opens a sheet with details and statement.
@Composable
fun ActivityScreen(
    state: AppState,
    onOpen: (String) -> Unit,
    onBack: () -> Unit = {},
    onOpenDerivative: (String) -> Unit,
    onDeposit: () -> Unit = {},
    // Tab on opening: 0 All, 1 Trade, 2 Cash, 3 Income
    startFilter: Int = 0,
) = ProvideHiddenAmounts(state) { ActivityContent(state, onOpen, onBack, onOpenDerivative, onDeposit, startFilter) }

@Composable
private fun ActivityContent(
    state: AppState,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onOpenDerivative: (String) -> Unit,
    onDeposit: () -> Unit,
    startFilter: Int,
) {
    val account by state.account.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<Transaction?>(null) }
    val scope = rememberCoroutineScope()
    // The tabs are pages between which one swipes horizontally
    val filters = listOf(null, TxType.BUY, TxType.DEPOSIT, TxType.DIVIDEND)
    val labels = listOf(S.all, S.filterTrade, S.cash, S.filterIncome)
    val pager = rememberPagerState(initialPage = startFilter.coerceIn(0, filters.size - 1)) { filters.size }
    val sorted = remember(account.transactions) { account.transactions.sortedByDescending { it.ts } }
    // Own list per tab, swiping away downwards only if it is at the top
    val listen = remember { List(filters.size) { LazyListState() } }
    val dismiss = rememberSwipeDownDismiss(onBack)

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { !listen[pager.currentPage].canScrollBackward },
    ) {
        ScreenHeader(S.activity, null, onBack)
        TrackingTabs(labels.size, pager, titel = { labels[it] }, modifier = Modifier.padding(vertical = 14.dp)) {
            scope.launch { pager.animateScrollToPage(it) }
        }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mouseSwipe(pager), beyondViewportPageCount = 1) { page ->
            val filter = filters[page]
            val transactions = remember(sorted, filter) { sorted.filter { matches(it, filter) } }
            val grouped = transactions.groupBy { Fmt.date(it.ts) }
            LazyColumn(Modifier.fillMaxSize(), state = listen[page]) {
                if (transactions.isEmpty()) item { EmptyHint(S.noActivity, if (account.transactions.isEmpty()) S.deposit to onDeposit else null) }
                grouped.forEach { (day, list) ->
                    item(key = "day-$day") {
                        Text(
                            day, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 4.dp),
                        )
                    }
                    itemsIndexed(list, key = { _, it -> it.id }) { zi, tx -> WithDivider(zi > 0) { TimelineRow(tx) { selected = tx } } }
                }
                item { Spacer(Modifier.height(40.dp)) }
            }
        }
    }

    // The booking again after the security
    val rueck = rememberReturnState()
    selected?.let { tx ->
        if (!rueck.wartet) TransactionSheet(state, tx, onDismiss = { selected = null; rueck.forgetAll() }, sofort = rueck.sofort, onOpen = {
            // Imported securities without a price (real derivatives from Trade Republic) have no page of their own
            if (tx.symbol.startsWith(app.tryfolio.engine.TradeRepublicImport.OHNE_KURS)) Unit
            else if (tx.key.isNotBlank() && tx.key != tx.symbol && tx.type != TxType.CFD) { rueck.leave(); onOpenDerivative(tx.key) }
            else if (tx.symbol.isNotBlank()) { rueck.leave(); onOpen(tx.symbol) }
        })
        SheetSnapshot(rueck, "buchung") { TransactionContent(state, tx, onOpen = {}) }
    }
}

// Filter "Handel" covers buy and sell, "Cash" deposits and withdrawals, "Ertraege" dividends and interest.
private fun matches(tx: Transaction, filter: TxType?): Boolean = when (filter) {
    null -> true
    TxType.BUY -> tx.type == TxType.BUY || tx.type == TxType.SELL || tx.type == TxType.KNOCKOUT || tx.type == TxType.EXPIRY
    TxType.DEPOSIT -> tx.type == TxType.DEPOSIT || tx.type == TxType.WITHDRAWAL
    TxType.DIVIDEND -> tx.type == TxType.DIVIDEND || tx.type == TxType.INTEREST
    else -> tx.type == filter
}

// Picture of the bet with this identifier from the account, empty without a picture
@Composable
private fun betImageFor(id: String): String {
    val konto = Logos.konto ?: return ""
    // Initial value once per identifier, after that the flow follows
    val start = remember(konto, id) { konto.value.wetten.firstOrNull { it.id == id }?.bild.orEmpty() }
    val bild by remember(konto, id) {
        konto.map { a -> a.wetten.firstOrNull { it.id == id }?.bild.orEmpty() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = start)
    return bild
}

@Composable
fun TimelineRow(tx: Transaction, onClick: (() -> Unit)? = null) {
    val signal = LocalSignal.current
    val verdeckt = LocalBetraegeVerdeckt.current
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Bets show the picture of the event, even if the bet is already closed
        val wettBild = if (tx.type == TxType.BET && tx.key.startsWith("pm:")) betImageFor(tx.key.removePrefix("pm:")) else ""
        var wettBildFehler by remember(wettBild) { mutableStateOf(wettBild.isBlank() || Vorfuehrung.aktiv) }
        if (!wettBildFehler) {
            SymbolImage(wettBild, null, 38.dp, RoundedCornerShape((38 * app.tryfolio.engine.LogoDarstellung.cornerFraction(LogoAnzeige.rund)).dp),
                MaterialTheme.colorScheme.surfaceContainerHigh, 0.dp, androidx.compose.ui.layout.ContentScale.Crop) { wettBildFehler = true }
        } else if (tx.symbol.isNotBlank() && tx.type != TxType.FEE) {
            InstrumentLogo(tx.symbol, tx.title, size = 38)
        } else {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                // Deposit and withdrawal show the direction as a drawn triangle, otherwise only characters with a meaning of their own
                when (tx.type) {
                    TxType.DEPOSIT -> DirectionTriangle(1.0, width = 14.dp)
                    TxType.WITHDRAWAL -> DirectionTriangle(-1.0, width = 14.dp, color = MaterialTheme.colorScheme.onSurface)
                    else -> iconFor(tx.type)?.let { Icon(it, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface) }
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            NameText(txTitleOf(tx), style = MaterialTheme.typography.titleSmall)
            DotSeparatedText(
                txLinesSubtitle(S.txLabel(tx.type), txSubtitleOf(tx).let { if (verdeckt) subtitleWithoutAmounts(it) else it }),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (tx.amount != 0.0) {
                Text(
                    if (verdeckt) hiddenAmountPlaceholder() else Fmt.signedMoneyAtTradeDay(tx.amount, tx.ts),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (tx.amount > 0) signal.up else MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(Fmt.time(tx.ts), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun iconFor(t: TxType): ImageVector? = when (t) {
    TxType.INTEREST -> Icons.Filled.Percent
    TxType.FEE, TxType.TAX -> Icons.Filled.Receipt
    TxType.ALERT -> Icons.Filled.Notifications
    TxType.PLAN -> Icons.Filled.Autorenew
    TxType.KNOCKOUT, TxType.EXPIRY -> Icons.Filled.Bolt
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionSheet(state: AppState, tx: Transaction, onDismiss: () -> Unit, onOpen: () -> Unit, sofort: Boolean = false) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetStateFor(sofort),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        TransactionContent(state, tx, onOpen)
    }
}

// Also as a picture below the opened security, see Wiederkehr.
@Composable
fun TransactionContent(state: AppState, tx: Transaction, onOpen: () -> Unit) =
    ProvideHiddenAmounts(state) { TransactionContentBody(state, tx, onOpen) }

@Composable
private fun TransactionContentBody(state: AppState, tx: Transaction, onOpen: () -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val verdeckt = settings.hideBalances
    var doc by remember { mutableStateOf<Documents.Document?>(null) }
    val lines = Documents.lines(tx, settings.ownerName)
    run {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(S.txLabel(tx.type), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    NameText(txTitleOf(tx), style = MaterialTheme.typography.headlineSmall)
                }
                if (tx.amount != 0.0) Text(if (verdeckt) hiddenAmountPlaceholder() else Fmt.signedMoneyAtTradeDay(tx.amount, tx.ts), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(10.dp))
            lines.forEach { (k, v) -> KeyValueRow(k, if (verdeckt) maskAmountString(v) else v) }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (tx.symbol.isNotBlank()) FloatingPill(label = S.toSecurity, filled = false, modifier = Modifier.weight(1f), onClick = onOpen)
                if (Documents.hasDocument(tx)) {
                    FloatingPill(label = S.showDocument, modifier = Modifier.weight(1f)) { doc = Documents.settlement(tx, settings.ownerName).let { d -> if (verdeckt) Documents.maskedDocument(d, Fmt.symbol) else d } }
                }
            }
        }
    }
    doc?.let { DocumentSheet(it, onDismiss = { doc = null }) }
}
