package app.tryfolio.ui

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyColumn as GrundLazyColumn
import androidx.compose.foundation.verticalScroll as grundVerticalScroll

// [0.86 sheet edge] Scroll areas in sheets. The sheet files (all with ModalBottomSheet from BlattRahmen.kt)
// do not import verticalScroll and LazyColumn from Compose. They call the functions of this file
// because they are in the same package. Outside a sheet they do the same as the Compose versions.
//
// In the sheet the scroll area reaches the bottom screen edge, also under the gesture bar or navigation bar.
// The distance to the bar (LocalBlattUnten) is padding at the end of the content: the last line stays reachable, and the
// sheet's background runs down to the bottom when dragging, without a strip in which lines are cut off.

private fun Modifier.sheetBottomPadding(): Modifier = composed {
    val spur = LocalBlattSpur.current
    SideEffect { spur?.rollt = true }
    Modifier.padding(bottom = LocalBlattUnten.current)
}

fun Modifier.verticalScroll(
    state: ScrollState,
    enabled: Boolean = true,
    flingBehavior: FlingBehavior? = null,
    reverseScrolling: Boolean = false,
): Modifier = this.grundVerticalScroll(state, enabled, flingBehavior, reverseScrolling).sheetBottomPadding()

@Composable
fun LazyColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    verticalArrangement: Arrangement.Vertical = if (!reverseLayout) Arrangement.Top else Arrangement.Bottom,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: LazyListScope.() -> Unit,
) {
    val spur = LocalBlattSpur.current
    val unten = LocalBlattUnten.current
    SideEffect { spur?.rollt = true }
    val richtung = LocalLayoutDirection.current
    GrundLazyColumn(
        modifier = modifier,
        state = state,
        contentPadding = PaddingValues(
            start = contentPadding.calculateStartPadding(richtung),
            top = contentPadding.calculateTopPadding(),
            end = contentPadding.calculateEndPadding(richtung),
            bottom = contentPadding.calculateBottomPadding() + unten,
        ),
        reverseLayout = reverseLayout,
        verticalArrangement = verticalArrangement,
        horizontalAlignment = horizontalAlignment,
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        overscrollEffect = overscrollEffect,
        content = content,
    )
}
