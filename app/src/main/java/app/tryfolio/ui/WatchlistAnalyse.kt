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

// Eine Watchlist als gedachtes Portfolio analysieren, mit allen Werkzeugen von Analytics. Jeder Wert der Liste zählt
// mit gleichem Betrag (1.000 Euro), ohne Bargeld. Trägt die Liste Gewichte (0.82), verteilt sich die Summe n mal 1.000 Euro danach. Das läuft über denselben Weg wie das geschätzte Depot einer Person
// (LocalFremdesDepot): Analytics und seine Werkzeuge rechnen dann mit diesem Depot statt mit dem eigenen.

// Wird vom Startbildschirm um das Watchlist-Blatt gesetzt: Antippen der Zeile "Als Portfolio analysieren" meldet den Index der Liste.
val LocalWatchlistAnalyse = compositionLocalOf<((Int) -> Unit)?> { null }

private const val BETRAG_JE_WERT = 1000.0

@Composable
internal fun rememberWatchlistDepot(state: AppState, name: String, symbole: List<String>, gewichte: Map<String, Double> = emptyMap()): FremdesDepot? {
    val liste = remember(symbole) { symbole.distinct() }
    val betraege = remember(liste, gewichte) { app.tryfolio.engine.Watchlisten.betraege(liste, gewichte, BETRAG_JE_WERT) }
    LaunchedEffect(liste) { if (liste.isNotEmpty()) runCatching { state.market.track(liste) } }
    val quotes by state.quotes.collectAsStateWithLifecycle()
    // Wie die Bewertung des eigenen Depots: bis der frische Kurs da ist (oder ohne Netz) zaehlt der gemerkte Kurs des letzten Starts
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
    return watchlistDepot(name, positionen)
}

// Das gedachte Depot: Bewertung und Konto tragen dieselben Positionen, damit jedes Werkzeug dasselbe sieht
internal fun watchlistDepot(name: String, positionen: List<ValuedPosition>): FremdesDepot {
    val v = Valuation(positions = positionen, cash = 0.0, deposited = positionen.sumOf { it.invested })
    return FremdesDepot(name, v, Account(positions = positionen.map { it.position }), emptyMap(), "EUR")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WatchlistAnalyseBlatt(state: AppState, index: Int, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val konto by state.account.collectAsStateWithLifecycle()
    val liste = konto.watchlisten.getOrNull(index)
    val name = liste?.name?.ifBlank { null } ?: S.watchlist
    val depot = rememberWatchlistDepot(state, name, liste?.symbole.orEmpty(), liste?.gewichte.orEmpty())
    // Reiter und offenes Werkzeug merkt sich dieses Blatt, sonst bleibt der Tipp auf ein Werkzeug ohne Wirkung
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
