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

// [0.86 Blatt-Rand] Rollbereiche in Blaettern. Die Dateien der Blaetter (alle mit ModalBottomSheet aus BlattRahmen.kt)
// fuehren die Einfuhr von verticalScroll und LazyColumn aus Compose nicht. Sie rufen die Funktionen dieser Datei,
// weil sie im selben Paket stehen. Ausserhalb eines Blatts tun sie dasselbe wie die Compose-Fassungen.
//
// Im Blatt reicht der Rollbereich bis an den unteren Bildschirmrand, auch unter die Gestenleiste oder die Navigationsleiste.
// Der Abstand zur Leiste (LocalBlattUnten) ist Innenabstand am Ende des Inhalts: Die letzte Zeile bleibt erreichbar, und der
// Hintergrund des Blatts laeuft beim Ziehen bis unten mit, ohne Streifen, in dem Zeilen abgeschnitten werden.

private fun Modifier.blattUnten(): Modifier = composed {
    val spur = LocalBlattSpur.current
    SideEffect { spur?.rollt = true }
    Modifier.padding(bottom = LocalBlattUnten.current)
}

fun Modifier.verticalScroll(
    state: ScrollState,
    enabled: Boolean = true,
    flingBehavior: FlingBehavior? = null,
    reverseScrolling: Boolean = false,
): Modifier = this.grundVerticalScroll(state, enabled, flingBehavior, reverseScrolling).blattUnten()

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
