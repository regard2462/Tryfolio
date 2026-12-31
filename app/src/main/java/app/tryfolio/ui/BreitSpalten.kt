package app.tryfolio.ui

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Wide screen on desktop: pages with many sections one below another split into two columns from ZWEI_SPALTEN_AB.
// On Android LocalFensterBreite stays at 0 dp, nothing changes there.

// Width of the content area next to the sidebar, set by the desktop frame (0 dp without a frame)
val LocalFensterBreite = staticCompositionLocalOf { 0.dp }

// From this content width on, width-capable pages show two columns
val ZWEI_SPALTEN_AB: Dp = 1200.dp

// The frame otherwise keeps the content at reading width. A page with two columns registers here as long as it is visible.
@Stable
class BreitAnspruch {
    var anzahl by mutableIntStateOf(0)
}

val LocalBreitAnspruch = staticCompositionLocalOf<BreitAnspruch?> { null }

// True if the page should show two columns. Also reports the width demand to the frame.
@Composable
fun isTwoColumnActive(): Boolean {
    val breit = LocalFensterBreite.current >= ZWEI_SPALTEN_AB
    val anspruch = LocalBreitAnspruch.current
    DisposableEffect(breit, anspruch) {
        if (breit && anspruch != null) anspruch.anzahl++
        onDispose { if (breit && anspruch != null) anspruch.anzahl-- }
    }
    return breit && anspruch != null
}

// Splits a list's entries into two columns: the list is built once for each column, the left one takes the entries
// up to before the first key from `ab`, the right one everything from there on. The order stays readable (left first, then right).
// The right column remembers the keys of its entries so that scroll jumps hit the right column.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal class SpaltenScope(
    private val d: LazyListScope,
    private val rechts: Boolean,
    private val ab: Set<Any>,
    private val rechteSchluessel: MutableSet<Any>,
) : LazyListScope by d {
    private var imRechten = false

    init {
        if (rechts) rechteSchluessel.clear()
    }

    private fun ownsColumnKey(key: Any?): Boolean {
        if (key != null && key in ab) imRechten = true
        val ja = imRechten == rechts
        if (ja && rechts && key != null) rechteSchluessel.add(key)
        return ja
    }

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        if (ownsColumnKey(key)) d.item(key, contentType, content)
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        if (ownsColumnKey(null)) d.items(count, key = key, contentType = contentType, itemContent = itemContent)
    }
}
