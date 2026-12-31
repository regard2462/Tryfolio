package app.tryfolio.plattform

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntSize
import app.tryfolio.ios.Sperre
import app.tryfolio.ui.LogoFeld
import app.tryfolio.ui.LogoPixel
import kotlinx.coroutines.withContext

// Logos already loaded (and addresses that delivered nothing) so that lists do not reload. At most 400 images,
// the least recently used one is dropped first.
private object LogoSpeicher {
    private val bilder = LinkedHashMap<String, ImageBitmap>()
    private val fehler = HashSet<String>()

    fun pictureOf(url: String): ImageBitmap? = Sperre.mit { bilder.remove(url)?.also { bilder[url] = it } }
    fun rememberIt(url: String, b: ImageBitmap) = Sperre.mit {
        bilder.remove(url)
        bilder[url] = b
        while (bilder.size > 400) bilder.remove(bilder.keys.first())
    }
    fun missingText(url: String): Boolean = Sperre.mit { url in fehler }
    fun fehler(url: String) = Sperre.mit { fehler += url }
}

// Logo from the network: load, read with Skia, display.
@Composable
fun LogoImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier,
    contentScale: ContentScale,
    onSuccess: (LogoPixel?) -> Unit,
    onError: () -> Unit,
) {
    var bild by remember(url) { mutableStateOf(LogoSpeicher.pictureOf(url)) }
    val ok by rememberUpdatedState(onSuccess)
    val fehler by rememberUpdatedState(onError)
    LaunchedEffect(url) {
        val geladen = bild ?: if (LogoSpeicher.missingText(url)) null else withContext(app.tryfolio.ios.ioDispatcher) {
            // asset: bundled images
            (if (url.startsWith("asset:")) runCatching { Plattform.asset(url.removePrefix("asset:")) }.getOrNull()
            else Netz.bytes(url, max = 2 * 1024 * 1024))?.let { bytes ->
                // Only PNG and JPEG up to 2048 pixels per side, as on the other platforms
                if (!isSafeImage(bytes)) return@let null
                runCatching {
                    val codec = org.jetbrains.skia.Codec.makeFromData(org.jetbrains.skia.Data.makeFromBytes(bytes))
                    if (codec.width !in 1..2048 || codec.height !in 1..2048) null
                    else org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
                }.getOrNull()
            }
        }
        if (geladen == null || geladen.width == 0 || geladen.height == 0) {
            LogoSpeicher.fehler(url)
            fehler()
        } else {
            LogoSpeicher.rememberIt(url, geladen)
            bild = geladen
            ok(BildPixel(geladen))
        }
    }
    // Smooth instead of jagged when downscaling
    bild?.let { Image(it, contentDescription, modifier, contentScale = contentScale, filterQuality = FilterQuality.High) }
}

// Preloading of logos is not yet built in on iOS (the logo disk storage is not read there).
suspend fun preloadLogo(url: String): Boolean = false

private class BildPixel(private val bild: ImageBitmap) : LogoPixel {
    override val breite: Int get() = bild.width
    override val hoehe: Int get() = bild.height

    override fun fieldOf(maxKante: Int): LogoFeld? = runCatching {
        val f = maxOf(bild.width, bild.height).toDouble() / maxKante
        val b = (bild.width / maxOf(f, 1.0)).toInt().coerceAtLeast(1)
        val h = (bild.height / maxOf(f, 1.0)).toInt().coerceAtLeast(1)
        val quelle = if (f <= 1.0) bild else ImageBitmap(b, h).also { ziel ->
            Canvas(ziel).drawImageRect(
                bild, srcSize = IntSize(bild.width, bild.height), dstSize = IntSize(b, h),
                paint = Paint().apply { filterQuality = FilterQuality.Medium },
            )
        }
        LogoFeld(b, h, IntArray(b * h).also { quelle.readPixels(it) })
    }.getOrNull()

    override fun downscaledPixels(n: Int): IntArray? = runCatching {
        val ziel = ImageBitmap(n, n)
        Canvas(ziel).drawImageRect(
            bild, srcSize = IntSize(bild.width, bild.height), dstSize = IntSize(n, n),
            paint = Paint().apply { filterQuality = FilterQuality.Low },
        )
        IntArray(n * n).also { ziel.readPixels(it) }
    }.getOrNull()
}

// PNG or JPEG recognised by the first bytes.
internal fun isSafeImage(b: ByteArray): Boolean = b.size > 8 && (
    (b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte()) ||
        (b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte())
    )

// ARGB pixels of a logo as an image, for showing the cut-out logo.
fun createLogoImage(feld: LogoFeld): ImageBitmap? = runCatching {
    val bytes = ByteArray(feld.breite * feld.hoehe * 4)
    for (i in feld.px.indices) {
        val p = feld.px[i]
        bytes[i * 4] = p.toByte(); bytes[i * 4 + 1] = (p shr 8).toByte(); bytes[i * 4 + 2] = (p shr 16).toByte(); bytes[i * 4 + 3] = (p shr 24).toByte()
    }
    val info = org.jetbrains.skia.ImageInfo(feld.breite, feld.hoehe, org.jetbrains.skia.ColorType.BGRA_8888, org.jetbrains.skia.ColorAlphaType.UNPREMUL)
    org.jetbrains.skia.Image.makeRaster(info, bytes, feld.breite * 4).toComposeImageBitmap()
}.getOrNull()
