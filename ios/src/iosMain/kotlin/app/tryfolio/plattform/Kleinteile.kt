package app.tryfolio.plattform

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.tryfolio.data.WidgetDaten
import app.tryfolio.ios.Dateien
import java.io.File
import java.io.IOException

// Small platform parts for iPhone and iPad. Same names and public parts as on Android and on the desktop.

// File that is never left half finished while being written: iOS writes to a neighbouring file and then renames it.
class SichereDatei(private val datei: File) {
    fun readFrom(): ByteArray = datei.readBytes()

    fun writeOut(bytes: ByteArray) = app.tryfolio.ios.Sperre.mit {
        datei.parentFile?.mkdirs()
        if (!Dateien.writeOut(datei.path, bytes)) throw IOException("${datei.path} (write failed)")
    }
}

// On iOS without widgets.
object Widgets {
    val verfuegbar: Boolean = false

    fun refreshIt(daten: WidgetDaten) {}

    fun isAvailableNow(): Boolean = false

    fun singleWidgetSymbols(): List<String> = emptyList()

    fun pinSingleStock(symbol: String): Boolean = false

    // Create a widget for a category of the app; never without widgets.
    fun pinWidget(art: String, einstellung: Map<String, String> = emptyMap()): Boolean = false

    fun cardKeys(): Set<String> = emptySet()

    const val ART_DEPOT = "depot"
    const val ART_WERTE = "werte"
    const val ART_EINZEL = "einzelwert"
    const val ART_DIVIDENDEN = "dividenden"
    const val ART_MAERKTE = "maerkte"
    const val ART_STIMMUNG = "stimmung"
    const val ART_NEWS = "news"
    const val ART_HEATMAP = "heatmap"
    const val ART_GLOBUS = "globus"

    fun kindsOf(): Set<String> = emptySet()

    fun listWidgetSymbols(): List<String> = emptyList()

    // Sparklines of the securities widgets exist only on Android.
    fun isSparklineOn(): Boolean = false

    fun newsKinds(): Set<String> = emptySet()

    fun isBarometerChosen(schluessel: String): Boolean = false

    fun portfolioPeriods(): Set<String> = emptySet()

    fun heatmapSelection(): List<Pair<String, Int>> = emptyList()

    fun globeModes(): Set<String> = emptySet()
}

// The setting „Screenshots“ exists only on Android.
val bildschutzMoeglich: Boolean = false

@Composable
fun ScreenshotProtection(aktiv: Boolean) {}

// On Android: no image in the app overview while active. No effect here.
@Composable
fun PreviewProtection(aktiv: Boolean) {}

// PNG or JPEG data as an image; null if it cannot be read.
fun decodePngImage(daten: ByteArray): ImageBitmap? = runCatching { org.jetbrains.skia.Image.makeFromEncoded(daten).toComposeImageBitmap() }.getOrNull()

// On the phone the finger swipes. Counterparts for the mouse: MausScrollen.kt in the desktop module.
// Leftovers at the edge stay in the row (ZeileBehaelt), so that a swipe page behind it does not move along.
fun Modifier.horizontalMouseScroll(state: ScrollState, senkrechtesRad: Boolean = true): Modifier = composed {
    val behaelt = remember(state) { app.tryfolio.ui.ZeileBehaelt(state) }
    this.nestedScroll(behaelt).horizontalScroll(state)
}

// On the phone the finger swipes, the pager can do that itself. The mouse variant is in the desktop module.
@Suppress("UnusedReceiverParameter", "UNUSED_PARAMETER")
fun Modifier.mouseSwipe(pager: PagerState): Modifier = this

// Embedded browser for MarketWatch (on the computer). On iOS such pages open in Safari; there is
// nothing to download here.
object WebBaustein {
    val groesseMb: Int = 0
    fun isNeeded(link: String): Boolean = false
    val installiert: Boolean get() = true
    suspend fun installIt(fortschritt: (Float) -> Unit): Boolean = true
    suspend fun openArticle(link: String, titel: String): Boolean = false
    val artikelGeladen: Boolean = false
    val artikelOffen: Boolean = false
    suspend fun articleParagraphs(): List<String>? = null
    fun endIt() {}
}
