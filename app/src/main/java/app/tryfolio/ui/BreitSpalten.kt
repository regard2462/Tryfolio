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

// Breitbild auf dem Desktop: Seiten mit vielen Abschnitten untereinander teilen sich ab ZWEI_SPALTEN_AB in zwei Spalten.
// Auf Android bleibt LocalFensterBreite bei 0 dp, dort aendert sich nichts.

// Breite des Inhaltsbereichs neben der Seitenleiste, gesetzt vom Desktop-Rahmen (0 dp ohne Rahmen)
val LocalFensterBreite = staticCompositionLocalOf { 0.dp }

// Ab dieser Inhaltsbreite zeigen breitenfaehige Seiten zwei Spalten
val ZWEI_SPALTEN_AB: Dp = 1200.dp

// Der Rahmen haelt den Inhalt sonst auf Lesebreite. Eine Seite mit zwei Spalten meldet sich hier an, solange sie im Bild ist.
@Stable
class BreitAnspruch {
    var anzahl by mutableIntStateOf(0)
}

val LocalBreitAnspruch = staticCompositionLocalOf<BreitAnspruch?> { null }

// Wahr, wenn die Seite zwei Spalten zeigen soll. Meldet dabei den Breitenbedarf an den Rahmen.
@Composable
fun zweiSpaltenAktiv(): Boolean {
    val breit = LocalFensterBreite.current >= ZWEI_SPALTEN_AB
    val anspruch = LocalBreitAnspruch.current
    DisposableEffect(breit, anspruch) {
        if (breit && anspruch != null) anspruch.anzahl++
        onDispose { if (breit && anspruch != null) anspruch.anzahl-- }
    }
    return breit && anspruch != null
}

// Teilt die Eintraege einer Liste in zwei Spalten: Die Liste wird fuer jede Spalte einmal aufgebaut, die linke nimmt die Eintraege
// bis vor den ersten Schluessel aus `ab`, die rechte alles ab dort. Die Reihenfolge bleibt lesbar (links zuerst, dann rechts).
// Die rechte Spalte merkt sich die Schluessel ihrer Eintraege, damit Rollsprunge die richtige Spalte treffen.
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

    private fun mein(key: Any?): Boolean {
        if (key != null && key in ab) imRechten = true
        val ja = imRechten == rechts
        if (ja && rechts && key != null) rechteSchluessel.add(key)
        return ja
    }

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        if (mein(key)) d.item(key, contentType, content)
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        if (mein(null)) d.items(count, key = key, contentType = contentType, itemContent = itemContent)
    }
}
