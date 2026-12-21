package app.tryfolio.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Rollstand
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// [0.78] Keeps the scroll position of a scrolling column that is rebuilt (sheet comes back after a stock page,
// image of the sheet below the page): the position at setup is the target. Until the content has grown back, a
// minimum height supports the position so that the scroll area does not shorten it and nothing jumps.
@Stable
internal class RollstandHalter(val ziel: Int) {
    var halten by mutableStateOf(ziel > 0)
    var inhalt by mutableIntStateOf(0)
}

// Goes after verticalScroll(scroll): Modifier.verticalScroll(scroll).keepScrollPosition(scroll)
fun Modifier.keepScrollPosition(scroll: ScrollState): Modifier = composed {
    val halter = remember(scroll) { RollstandHalter(scroll.value) }
    val ersatz = with(LocalDensity.current) { 1000.dp.roundToPx() }
    LaunchedEffect(halter) {
        if (halter.ziel <= 0) return@LaunchedEffect
        var gerollt = false
        withTimeoutOrNull(Rollstand.STUETZE_MS) {
            snapshotFlow { Rollstand.shouldPadEnd(halter.inhalt, halter.ziel, scroll.viewportSize, scroll.isScrollInProgress) }.first { it }
        }
        gerollt = scroll.isScrollInProgress
        halter.halten = false
        if (gerollt) return@LaunchedEffect
        // Content that is only long enough later: catch up to the position once, as long as the person is not scrolling themselves
        withTimeoutOrNull(Rollstand.NACHHOLEN_MS) {
            snapshotFlow { scroll.isScrollInProgress to Rollstand.shouldRestoreScroll(halter.inhalt, halter.ziel, scroll.viewportSize, scroll.value, false) }
                .first { (rollt, jetzt) -> rollt || jetzt || scroll.value >= halter.ziel }
                .let { (rollt, jetzt) -> if (!rollt && jetzt) scroll.scrollTo(halter.ziel) }
        }
    }
    layout { messbar, grenzen ->
        val p = messbar.measure(grenzen)
        halter.inhalt = p.height
        layout(p.width, Rollstand.heightOf(p.height, halter.ziel, scroll.viewportSize, ersatz, halter.halten)) { p.place(0, 0) }
    }
}

// Scrolling column of a sheet with remembered and held position.
@Composable
fun Modifier.scrollWithSavedPosition(): Modifier {
    val scroll = rememberScrollState()
    return this.verticalScroll(scroll).keepScrollPosition(scroll)
}

// The same for lists of individual entries: if entries are still missing on rebuild, the remembered entry is
// scrolled to as soon as it exists.
@Composable
fun KeepScrollPosition(liste: LazyListState) {
    val ziel = remember(liste) { liste.firstVisibleItemIndex to liste.firstVisibleItemScrollOffset }
    LaunchedEffect(liste) {
        if (ziel.first <= 0 && ziel.second <= 0) return@LaunchedEffect
        withTimeoutOrNull(Rollstand.NACHHOLEN_MS) {
            val rollt = snapshotFlow { liste.isScrollInProgress to Rollstand.isEntryReachable(ziel.first, liste.layoutInfo.totalItemsCount) }
                .first { it.first || it.second }.first
            if (Rollstand.shouldRestoreList(ziel.first, ziel.second, liste.firstVisibleItemIndex, liste.firstVisibleItemScrollOffset, liste.layoutInfo.totalItemsCount, rollt)) {
                liste.scrollToItem(ziel.first, ziel.second)
            }
        }
    }
}

// The returning sheet in which a content lies (ReturnableSheet); null outside.
val LocalBlattRueck = staticCompositionLocalOf<Wiederkehr?> { null }

// State of a sheet in a ReturnableSheet: on coming back it is open immediately, otherwise it slides in.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun localSheetState(): SheetState = sheetStateFor(LocalBlattRueck.current?.sofort == true)

// A sheet from which a security or a subpage can be opened: call w.leave() before opening. The
// sheet then closes, waits below the page and is there again after going back, with scroll position, tab and
// expanded sections (everything from rememberSaveable in the sheet). If the sheet is really closed, the
// caller leaves this component; the remembered state ends with it.
// If the sheet itself lies in a returning sheet (sheet over sheet), it goes and comes with it: both are
// separate windows and must give way to the page. Its state then lies with the outer sheet; the caller remembers
// with rememberSaveable that it is open.
@Composable
fun ReturnableSheet(schluessel: Any, w: Wiederkehr? = null, inhalt: @Composable (Wiederkehr) -> Unit) {
    val aussen = LocalBlattRueck.current
    if (w == null && aussen != null) {
        inhalt(aussen)
        return
    }
    val eigen = w ?: rememberReturnState()
    val halter = rememberSaveableStateHolder()
    if (!eigen.wartet) halter.SaveableStateProvider(schluessel) {
        CompositionLocalProvider(LocalBlattRueck provides eigen) { inhalt(eigen) }
    }
    DisposableEffect(schluessel) { onDispose { halter.removeState(schluessel) } }
}
