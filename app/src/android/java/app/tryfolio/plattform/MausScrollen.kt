package app.tryfolio.plattform

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.nestedscroll.nestedScroll

// On the phone the finger swipes. Counterparts for the mouse: MausScrollen.kt in desktop and web.
// Remainders at the edge stay in the row (ZeileBehaelt), so that a swipe page behind it does not move along.
fun Modifier.horizontalMouseScroll(state: ScrollState, senkrechtesRad: Boolean = true): Modifier = composed {
    val behaelt = remember(state) { app.tryfolio.ui.ZeileBehaelt(state) }
    this.nestedScroll(behaelt).horizontalScroll(state)
}
