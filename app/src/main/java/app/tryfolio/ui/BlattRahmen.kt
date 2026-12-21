package app.tryfolio.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// [0.82 sheet swipe] Common frame of all sheets. Every sheet of the app calls this function instead of Material's:
// it is in the same package, the import of the Material version is missing in the sheet files (test Fassung082BlattWischTest).
//
// Material draws a pulled-up sheet up to the top screen edge, under the status bar, and moves the content
// down only by the height the window reports as the status bar. If a device reports less than the bar's height,
// the drag handle sits in the status bar: a finger there pulls down the notification shade, the system
// cancels the sheet's drag after a few pixels and the sheet snaps back (video Finanzen ASR Nederland).
// The frame therefore keeps the top padding at least OBEN_MIN, the top edge of the drag handle then lies at least
// GRIFF_OBEN_MIN from the top screen edge. At the bottom at least the height of the navigation bar as the page reports it applies,
// even if the sheet's window does not report it. Both are padding within the sheet itself: the sheet remains a
// single body that glides as a whole when dragged, without a shifted or shortened height. The swiping itself
// (drag handle, title, content at the start) remains Material's business and closes the sheet as before.
internal object BlattRahmen {
    // Distance of the top edge of the drag handle from the top screen edge: tallest status bar (about 36 dp) plus 14 dp
    val GRIFF_OBEN_MIN = 50.dp

    // Distance Material places between the top content edge and the drag handle (DragHandle)
    val GRIFF_RAND = 22.dp

    // Minimum top padding so that the drag handle is GRIFF_OBEN_MIN away from the screen edge
    val OBEN_MIN = GRIFF_OBEN_MIN - GRIFF_RAND

    // Padding of a sheet: Material default (top and bottom, with keyboard) at least as large as the given top and bottom
    @Composable
    fun sheetWindowInsets(untenMin: Dp): WindowInsets =
        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom)
            .union(WindowInsets(top = OBEN_MIN, bottom = untenMin))

    // Padding of a sheet with its own scroll area: at the bottom only the keyboard. The scroll area then reaches the
    // bottom screen edge, under the gesture bar, and brings the distance to the navigation bar as padding
    // itself (BlattScroll.kt). A margin below the scroll area would cut off the last line in a black strip.
    @Composable
    fun scrollingSheetInsets(): WindowInsets =
        WindowInsets.safeDrawing.only(WindowInsetsSides.Top)
            .union(WindowInsets(top = OBEN_MIN))
            .union(WindowInsets.ime.only(WindowInsetsSides.Bottom))

    // Air below the last line in addition to the navigation bar
    val LUFT_UNTEN = 8.dp

    // Height of the navigation bar, read in the page's window
    @Composable
    fun navigationBarHeight(): Dp {
        // Screenshot tests set a height because the Robolectric page reports no bar
        LocalNavigationsleisteVorgabe.current?.let { return it }
        val dichte = LocalDensity.current
        return with(dichte) { WindowInsets.navigationBars.getBottom(dichte).toDp() }
    }
}

// A sheet reports whether it has its own scroll area (verticalScroll or LazyColumn from BlattScroll.kt). Then
// scrollingSheetInsets applies, otherwise the margin of the navigation bar remains around the content.
@Stable
internal class BlattSpur {
    var rollt by mutableStateOf(false)
}

// Only for screenshot tests: fixed height of the navigation bar instead of the reported one
internal val LocalNavigationsleisteVorgabe = compositionLocalOf<Dp?> { null }

internal val LocalBlattSpur = compositionLocalOf<BlattSpur?> { null }

// Distance a scroll area in the sheet keeps at the bottom as padding: navigation bar plus air, without keyboard.
internal val LocalBlattUnten = compositionLocalOf { 0.dp }

// Like BlattRahmen content of a sheet: provide track and distance for the scroll areas inside.
@Composable
internal fun SheetContentFrame(spur: BlattSpur, inhalt: @Composable () -> Unit) {
    val dichte = LocalDensity.current
    val tastatur = with(dichte) { WindowInsets.ime.getBottom(dichte) } > 0
    val unten = if (tastatur) 0.dp else BlattRahmen.navigationBarHeight() + BlattRahmen.LUFT_UNTEN
    CompositionLocalProvider(LocalBlattSpur provides spur, LocalBlattUnten provides unten) { inhalt() }
}

// [0.86 sheet closing] When a released sheet closes. Material requires 56 dp distance or 125 dp/s speed.
// The sheet follows the finger only partly on a calm drag: after 200 pixels of finger travel it was only at about 65 pixels
// (emulator, 420 dpi). A calm downward drag therefore reaches the 56 dp only after a very long path, the sheet slides
// a bit and snaps back. With WEG and TEMPO a calm drag of about 40 dp or a light swipe is enough.
// Applies to all sheets via the rememberModalBottomSheetState of this file (instead of Material's).
internal object BlattWisch {
    // Distance of the sheet from its rest position from which it closes on release
    val WEG = 16.dp

    // Downward speed from which it always closes on release (dp per second)
    val TEMPO = 80.dp
}

// State of a sheet with the thresholds from BlattWisch. Same parameters and defaults as in Material.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberModalBottomSheetState(
    skipPartiallyExpanded: Boolean = false,
    confirmValueChange: (SheetValue) -> Boolean = { true },
): SheetState {
    val dichte = LocalDensity.current
    return remember(skipPartiallyExpanded) {
        SheetState(
            skipPartiallyExpanded = skipPartiallyExpanded,
            positionalThreshold = { with(dichte) { BlattWisch.WEG.toPx() } },
            velocityThreshold = { with(dichte) { BlattWisch.TEMPO.toPx() } },
            initialValue = SheetValue.Hidden,
            confirmValueChange = confirmValueChange,
        )
    }
}

// The same parameters as in Material, as far as the app uses them.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModalBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(),
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    dragHandle: (@Composable () -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable ColumnScope.() -> Unit,
) {
    val unten = BlattRahmen.navigationBarHeight()
    val spur = remember { BlattSpur() }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = containerColor,
        shape = shape,
        dragHandle = dragHandle,
        contentWindowInsets = { if (spur.rollt) BlattRahmen.scrollingSheetInsets() else BlattRahmen.sheetWindowInsets(unten) },
        content = { SheetContentFrame(spur) { content() } },
    )
}
