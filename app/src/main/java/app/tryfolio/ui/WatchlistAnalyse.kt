package app.tryfolio.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Account
import app.tryfolio.data.Position
import app.tryfolio.data.Valuation
import app.tryfolio.data.ValuedPosition
import app.tryfolio.i18n.Runde24Texte
import app.tryfolio.i18n.S

// Analyze a watchlist as an imagined portfolio, with all tools of Analytics. Every security of the list counts
// with the same amount (1,000 euros), without cash. If the list carries weights (0.82), the sum of n times 1,000 euros is distributed accordingly. This runs the same way as a person's estimated portfolio
// (LocalFremdesDepot): Analytics and its tools then compute with this portfolio instead of one's own.

// Set by the start screen around the watchlist sheet: tapping the row "Als Portfolio analysieren" (analyze as portfolio) reports the index of the list.
val LocalWatchlistAnalyse = compositionLocalOf<((Int) -> Unit)?> { null }

private const val BETRAG_JE_WERT = 1000.0

@Composable
internal fun rememberWatchlistPortfolio(state: AppState, name: String, symbole: List<String>, gewichte: Map<String, Double> = emptyMap()): FremdesDepot? {
    val liste = remember(symbole) { symbole.distinct() }
    val betraege = remember(liste, gewichte) { app.tryfolio.engine.Watchlisten.amountsOf(liste, gewichte, BETRAG_JE_WERT) }
    LaunchedEffect(liste) { if (liste.isNotEmpty()) runCatching { state.market.track(liste) } }
    val quotes by state.quotes.collectAsStateWithLifecycle()
    // Like the valuation of one's own portfolio: until the fresh price is there (or without network) the price remembered from the last start counts
    val gemerkt by state.market.altKurse.collectAsStateWithLifecycle()
    val positionen = liste.mapNotNull { sym ->
        val q = quotes[sym]?.takeIf { it.price > 0.0 && it.price.isFinite() } ?: gemerkt[sym]?.quote ?: return@mapNotNull null
        if (!(q.price > 0.0) || !q.price.isFinite()) return@mapNotNull null
        ValuedPosition(
            Position(key = sym, name = q.name.ifBlank { sym }, symbol = sym, qty = (betraege[sym] ?: BETRAG_JE_WERT) / q.price, avgPrice = q.price, openedAt = 0L),
            price = q.price, prevPrice = q.prevClose.takeIf { it > 0 } ?: q.price,
        )
    }
    if (positionen.isEmpty()) return null
    return watchlistPortfolio(name, positionen)
}

// The imagined portfolio: valuation and account carry the same positions so that every tool sees the same thing
internal fun watchlistPortfolio(name: String, positionen: List<ValuedPosition>): FremdesDepot {
    val v = Valuation(positions = positionen, cash = 0.0, deposited = positionen.sumOf { it.invested })
    return FremdesDepot(name, v, Account(positions = positionen.map { it.position }), emptyMap(), "EUR")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WatchlistAnalysisSheet(state: AppState, index: Int, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val konto by state.account.collectAsStateWithLifecycle()
    val liste = konto.watchlisten.getOrNull(index)
    val name = liste?.name?.ifBlank { null } ?: S.watchlist
    val depot = rememberWatchlistPortfolio(state, name, liste?.symbole.orEmpty(), liste?.gewichte.orEmpty())
    // This sheet remembers tab and open tool, otherwise the tap on a tool has no effect
    var seite by rememberSaveable { mutableIntStateOf(0) }
    var werkzeug by rememberSaveable { mutableStateOf<String?>(null) }
    if (depot == null) {
        ModalBottomSheet(onDismissRequest = onDismiss) { EmptyHint(Runde24Texte.t("wl.analyseLaedt")) }
        return
    }
    CompositionLocalProvider(LocalFremdesDepot provides depot) {
        AnalyticsSheet(state, onDismiss, onOpen, seite = seite, onSeite = { seite = it }, werkzeug = werkzeug, onWerkzeug = { werkzeug = it })
    }
}
