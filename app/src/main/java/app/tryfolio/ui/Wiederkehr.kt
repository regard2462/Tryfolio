package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// Layer a sheet lies in: the start page or a page in the stack. frei: no page lies above it any
// more; aufgedeckt: the page above is being swiped away or is running out; bilder: images of sheets that
// the layer shows beneath the page above.
class Ebene(val frei: () -> Boolean, val aufgedeckt: () -> Boolean, val bilder: SnapshotStateMap<Any, @Composable () -> Unit>)

// Without a stack (preview, tests): nothing lies above, images are not shown.
val LocalEbene = staticCompositionLocalOf { Ebene(frei = { true }, aufgedeckt = { false }, bilder = mutableStateMapOf()) }

// A sheet that comes back: if a tap in the sheet opens a page, the sheet closes. When the page is swiped
// away, its image lies beneath, then the sheet opens fully at once. So after going back you land
// where you were.
@Stable
class Wiederkehr(wartet: Boolean) {
    // The sheet is closed because a page opened from it lies above.
    var wartet by mutableStateOf(wartet)
        internal set

    // The sheet is just coming back: open without sliding in.
    var sofort by mutableStateOf(false)
        internal set

    // true after leave() until the page is on the stack. A restored sheet (rotating the device,
    // sheet inside a sheet) has no page to expect any more and comes back as soon as nothing lies above.
    var seiteKommt = false
        private set

    // Before opening a page from the sheet: the sheet closes and comes back afterwards.
    fun leave() {
        wartet = true
        sofort = false
        seiteKommt = true
    }

    // The sheet was closed (swipe, back): at the next opening it slides in again.
    fun forgetAll() {
        wartet = false
        sofort = false
        seiteKommt = false
    }

    // The page is on the stack.
    fun pageSettled() {
        seiteKommt = false
    }

    // The page above the sheet is gone: the sheet is there again at once.
    fun navigateBack() {
        if (!wartet) return
        sofort = true
        wartet = false
        seiteKommt = false
    }
}

@Composable
fun rememberReturnState(): Wiederkehr {
    val w = rememberSaveable(saver = Saver<Wiederkehr, Boolean>(save = { it.wartet }, restore = { Wiederkehr(it) })) { Wiederkehr(false) }
    val ebene = LocalEbene.current
    LaunchedEffect(w, w.wartet) {
        if (!w.wartet) return@LaunchedEffect
        // First the page must lie above (two seconds at most), then the sheet waits until it is gone again
        if (w.seiteKommt) {
            if (withTimeoutOrNull(2_000) { snapshotFlow { ebene.frei() }.first { !it } } == null) {
                w.forgetAll()
                return@LaunchedEffect
            }
            w.pageSettled()
        }
        snapshotFlow { ebene.frei() }.first { it }
        w.navigateBack()
    }
    return w
}

// State of a sheet: slides in or, with sofort, stands fully open right away (applies for the whole lifetime).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun sheetStateFor(sofort: Boolean): SheetState {
    val anfang = remember { sofort }
    val dichte = LocalDensity.current
    val gleitend = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // [0.71] Thresholds instead of density: same result, runs on Compose 1.7 (Android/Desktop) and 1.9 (iOS) without a special path
    val offen = remember {
        SheetState(
            skipPartiallyExpanded = true,
            positionalThreshold = { with(dichte) { BlattWisch.WEG.toPx() } },
            velocityThreshold = { with(dichte) { BlattWisch.TEMPO.toPx() } },
            initialValue = SheetValue.Expanded,
        )
    }
    return if (anfang) offen else gleitend
}

// Image of the sheet beneath the page opened from it, as long as w waits: fully built as soon as the page stands,
// and drawn as soon as it is swiped away. The real sheet is its own window and cannot be put beneath the
// stack.
@Composable
fun SheetSnapshot(w: Wiederkehr, schluessel: Any, inhalt: @Composable ColumnScope.() -> Unit) {
    val ebene = LocalEbene.current
    val aktuell by rememberUpdatedState(inhalt)
    LaunchedEffect(w.wartet, schluessel, ebene) {
        if (w.wartet) {
            // Build only once the page stands above, otherwise building disturbs its sliding in
            delay(Seitenstapel.SHEET_IN_MS + 80L)
            ebene.bilder[schluessel] = { SheetSnapshotFrame { aktuell() } }
        } else if (schluessel in ebene.bilder) {
            // When the sheet comes back, the image stays a little longer: the real sheet is its own window and
            // only stands after one or two frames. Without this lag the page without the sheet flashes up in between.
            delay(BILD_NACHLAUF_MS)
            ebene.bilder.remove(schluessel)
        }
    }
    DisposableEffect(schluessel, ebene) { onDispose { ebene.bilder.remove(schluessel) } }
}

// This long the image still lies beneath the returned sheet.
private const val BILD_NACHLAUF_MS = 300L

// Shape of an open sheet without inputs: dimmed background, rounded at the top, handle, content below.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetSnapshotFrame(inhalt: @Composable ColumnScope.() -> Unit) {
    val spur = remember { BlattSpur() }
    val unten = BlattRahmen.navigationBarHeight()
    Box(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Final) } }
            .background(BottomSheetDefaults.ScrimColor),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .clip(RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet))
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(if (spur.rollt) BlattRahmen.scrollingSheetInsets() else BlattRahmen.sheetWindowInsets(unten)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BottomSheetDefaults.DragHandle()
            SheetContentFrame(spur) { inhalt() }
        }
    }
}

// Tool sheet whose content only loads after opening (price series, calculations): open at full height right away.
// If the content only grows while sliding in, the sheet otherwise stays at the height of the short content and
// cuts off the rest at the bottom. Full height means up to the top of the screen: the frame (BlattRahmen) keeps the content
// below the status bar, the sheet's background reaches beyond it. A fixed share below 1 would let the page
// show through at the top (0.92 showed half the header of the security page).
fun Modifier.loadingSheetHeight(): Modifier = this.then(Modifier.fillMaxHeight(1f))
