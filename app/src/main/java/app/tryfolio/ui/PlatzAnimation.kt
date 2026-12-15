package app.tryfolio.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Gleitet ein Element von seinem alten Platz in der Spalte an den neuen, statt zu springen (für Zeilen in einer Column, die ihre
// Reihenfolge ändern; in einer LazyColumn leistet das animateItem). Kurz und dezent.
fun Modifier.platzAnimation(): Modifier = composed {
    val versatz = remember { Animatable(IntOffset.Zero, IntOffset.VectorConverter) }
    var letzte by remember { mutableStateOf<IntOffset?>(null) }
    val scope = rememberCoroutineScope()
    this
        .onPlaced { k ->
            val p = k.positionInParent()
            val neu = IntOffset(p.x.roundToInt(), p.y.roundToInt())
            val alt = letzte
            letzte = neu
            if (alt != null && alt != neu) {
                scope.launch {
                    versatz.snapTo(versatz.value + (alt - neu))
                    versatz.animateTo(IntOffset.Zero, tween(300))
                }
            }
        }
        .offset { versatz.value }
}
