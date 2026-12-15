package app.tryfolio.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs
import kotlin.math.max

// Wischen mit Reitern ineinander (Maerkte: aeussere Reiter, darin die Reddit-Seiten der Trends):
//  1. Richtung: Eine Geste, die schon bei den ersten Millimetern mehr senkrecht als waagerecht verlaeuft, gehoert dem
//     senkrechten Scrollen. Solange der Finger unten ist, sind die waagerechten Pager gesperrt, ein Zittern oder eine
//     schraege Bewegung verschiebt dann weder die innere noch die aeussere Seite.
//  2. Uebergreifen: Eine Geste, die eine innere Seite bewegt hat, geht nie an die aeusseren Reiter weiter, auch nicht,
//     wenn die innere Ansicht am Rand ankommt. Erst eine neue Geste, die am Rand beginnt, blaettert die aeusseren Reiter.
internal class WischRichtung {
    var senkrecht by mutableStateOf(false)
}

internal val LocalWischRichtung = staticCompositionLocalOf<WischRichtung?> { null }

// Ab diesem Verhaeltnis (Weg senkrecht zu Weg waagerecht) zaehlt eine Geste als senkrecht (etwa 37 Grad zur Waagerechten)
internal const val SENKRECHT_AB = 0.75f

internal fun istSenkrecht(dx: Float, dy: Float): Boolean = abs(dy) > abs(dx) * SENKRECHT_AB

// Am aeusseren Behaelter der Pager: beobachtet jede Geste im Anfangsdurchlauf, ohne etwas zu verbrauchen.
internal fun Modifier.richtungErkennen(r: WischRichtung): Modifier = pointerInput(r) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        r.senkrecht = false
        val start = down.position
        val schwelle = viewConfiguration.touchSlop * 0.5f
        var entschieden = false
        while (true) {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            val c = ev.changes.firstOrNull { it.id == down.id }
            if (c == null || !c.pressed) break
            if (!entschieden) {
                val d = c.position - start
                if (max(abs(d.x), abs(d.y)) >= schwelle) {
                    entschieden = true
                    r.senkrecht = istSenkrecht(d.x, d.y)
                }
            }
        }
        r.senkrecht = false
    }
}

// An einem inneren Pager: eine Geste, die ihn bewegt hat, reicht keinen Rest (Zug oder Schwung) an aeussere Pager weiter.
@Composable
internal fun Modifier.innenPagerBegrenzen(): Modifier {
    val bewegt = remember { booleanArrayOf(false) }
    val verbindung = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (consumed.x != 0f) bewegt[0] = true
                return if (bewegt[0]) Offset(available.x, 0f) else Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
                if (bewegt[0]) Velocity(available.x, 0f) else Velocity.Zero
        }
    }
    return this.nestedScroll(verbindung).pointerInput(bewegt) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            bewegt[0] = false
        }
    }
}
