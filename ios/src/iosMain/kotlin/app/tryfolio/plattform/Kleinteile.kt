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
    fun lesen(): ByteArray = datei.readBytes()

    fun schreiben(bytes: ByteArray) = app.tryfolio.ios.Sperre.mit {
        datei.parentFile?.mkdirs()
        if (!Dateien.schreiben(datei.path, bytes)) throw IOException("${datei.path} (write failed)")
    }
}

// On iOS without widgets.
object Widgets {
    val verfuegbar: Boolean = false

    fun aktualisieren(daten: WidgetDaten) {}

    fun vorhanden(): Boolean = false

    fun einzelSymbole(): List<String> = emptyList()

    fun einzelAnheften(symbol: String): Boolean = false

    // Create a widget for a category of the app; never without widgets.
    fun anheften(art: String, einstellung: Map<String, String> = emptyMap()): Boolean = false

    fun kartenSchluessel(): Set<String> = emptySet()

    const val ART_DEPOT = "depot"
    const val ART_WERTE = "werte"
    const val ART_EINZEL = "einzelwert"
    const val ART_DIVIDENDEN = "dividenden"
    const val ART_MAERKTE = "maerkte"
    const val ART_STIMMUNG = "stimmung"
    const val ART_NEWS = "news"
    const val ART_HEATMAP = "heatmap"
    const val ART_GLOBUS = "globus"

    fun arten(): Set<String> = emptySet()

    fun listenSymbole(): List<String> = emptyList()

    // Sparklines of the securities widgets exist only on Android.
    fun sparlinieAn(): Boolean = false

    fun newsArten(): Set<String> = emptySet()

    fun barometerGewaehlt(schluessel: String): Boolean = false

    fun depotZeitraeume(): Set<String> = emptySet()

    fun heatmapAuswahl(): List<Pair<String, Int>> = emptyList()

    fun globusModi(): Set<String> = emptySet()
}

// The setting „Screenshots“ exists only on Android.
val bildschutzMoeglich: Boolean = false

@Composable
fun Bildschutz(aktiv: Boolean) {}

// On Android: no image in the app overview while active. No effect here.
@Composable
fun VorschauSchutz(aktiv: Boolean) {}

// PNG or JPEG data as an image; null if it cannot be read.
fun pngBild(daten: ByteArray): ImageBitmap? = runCatching { org.jetbrains.skia.Image.makeFromEncoded(daten).toComposeImageBitmap() }.getOrNull()

// On the phone the finger swipes. Counterparts for the mouse: MausScrollen.kt in the desktop module.
// Leftovers at the edge stay in the row (ZeileBehaelt), so that a swipe page behind it does not move along.
fun Modifier.horizontalScrollMaus(state: ScrollState, senkrechtesRad: Boolean = true): Modifier = composed {
    val behaelt = remember(state) { app.tryfolio.ui.ZeileBehaelt(state) }
    this.nestedScroll(behaelt).horizontalScroll(state)
}

// On the phone the finger swipes, the pager can do that itself. The mouse variant is in the desktop module.
@Suppress("UnusedReceiverParameter", "UNUSED_PARAMETER")
fun Modifier.mausWischen(pager: PagerState): Modifier = this

// Embedded browser for MarketWatch (on the computer). On iOS such pages open in Safari; there is
// nothing to download here.
object WebBaustein {
    val groesseMb: Int = 0
    fun noetig(link: String): Boolean = false
    val installiert: Boolean get() = true
    suspend fun installieren(fortschritt: (Float) -> Unit): Boolean = true
    suspend fun artikelOeffnen(link: String, titel: String): Boolean = false
    val artikelGeladen: Boolean = false
    val artikelOffen: Boolean = false
    suspend fun artikelText(): List<String>? = null
    fun beenden() {}
}
