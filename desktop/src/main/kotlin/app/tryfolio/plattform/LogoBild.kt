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
import app.tryfolio.ui.LogoFeld
import app.tryfolio.ui.LogoPixel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections

// Bereits geladene Logos (und Adressen, die nichts lieferten), damit Listen nicht neu laden.
private object LogoSpeicher {
    val bilder: MutableMap<String, ImageBitmap> = Collections.synchronizedMap(object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 400
    })
    val fehler: MutableSet<String> = Collections.synchronizedSet(HashSet())
}

// Logo aus dem Netz: laden (mit Zwischenspeicher auf der Platte), mit Skia lesen, anzeigen.
@Composable
fun LogoBild(
    url: String,
    contentDescription: String?,
    modifier: Modifier,
    contentScale: ContentScale,
    onSuccess: (LogoPixel?) -> Unit,
    onError: () -> Unit,
) {
    var bild by remember(url) { mutableStateOf(LogoSpeicher.bilder[url]) }
    val ok by rememberUpdatedState(onSuccess)
    val fehler by rememberUpdatedState(onError)
    LaunchedEffect(url) {
        val geladen = bild ?: if (url in LogoSpeicher.fehler) null else withContext(Dispatchers.IO) {
            // asset: mitgelieferte Bilder
            (if (url.startsWith("asset:")) runCatching { Plattform.asset(url.removePrefix("asset:")) }.getOrNull()
            else logoBytes(url))?.let { bytes ->
                // Nur PNG und JPEG bis 2048 Pixel je Seite: Bildformate wie WebP waren schon Einfallstor fuer
                // Schadcode (libwebp 2023), riesige Abmessungen fuellen den Speicher. Alle Logo-Quellen liefern PNG oder JPEG.
                if (!sicheresBild(bytes)) return@let null
                runCatching {
                    val codec = org.jetbrains.skia.Codec.makeFromData(org.jetbrains.skia.Data.makeFromBytes(bytes))
                    if (codec.width !in 1..2048 || codec.height !in 1..2048) null
                    else org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
                }.getOrNull()
            }
        }
        if (geladen == null || geladen.width == 0 || geladen.height == 0) {
            LogoSpeicher.fehler += url
            fehler()
        } else {
            LogoSpeicher.bilder[url] = geladen
            bild = geladen
            ok(BildPixel(geladen))
        }
    }
    // Beim Verkleinern glatt statt treppig
    bild?.let { Image(it, contentDescription, modifier, contentScale = contentScale, filterQuality = FilterQuality.High) }
}

// Bytes eines Logos: erst die Platte (LogoAblage, auch ohne Netz), sonst das Netz und danach auf die Platte. Ein altes
// Logo wird gezeigt und im Hintergrund erneuert.
private fun logoBytes(url: String): ByteArray? {
    val platte = app.tryfolio.ui.LogoAblage.platte
    platte?.holen(url)?.let { t ->
        if (t.nachpruefen) Thread { Netz.bytes(url, max = 2 * 1024 * 1024)?.takeIf { sicheresBild(it) }?.let { platte.speichern(url, it) } }.apply { isDaemon = true; start() }
        return t.bytes
    }
    if (platte?.gesperrt(url) == true) return null
    return Netz.bytes(url, max = 2 * 1024 * 1024)?.also { if (sicheresBild(it)) platte?.speichern(url, it) }
}

// Logos der Liste im Voraus holen: nur die Platte fuellen. Wahr, wenn ein Bild da ist.
suspend fun logoVorladen(url: String): Boolean = withContext(Dispatchers.IO) { logoBytes(url)?.let { sicheresBild(it) } == true }

private class BildPixel(private val bild: ImageBitmap) : LogoPixel {
    override val breite: Int get() = bild.width
    override val hoehe: Int get() = bild.height

    override fun feld(maxKante: Int): LogoFeld? = runCatching {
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

    override fun verkleinert(n: Int): IntArray? = runCatching {
        val ziel = ImageBitmap(n, n)
        Canvas(ziel).drawImageRect(
            bild, srcSize = IntSize(bild.width, bild.height), dstSize = IntSize(n, n),
            paint = Paint().apply { filterQuality = FilterQuality.Low },
        )
        IntArray(n * n).also { ziel.readPixels(it) }
    }.getOrNull()
}

// PNG oder JPEG an den ersten Bytes erkannt.
internal fun sicheresBild(b: ByteArray): Boolean = b.size > 8 && (
    (b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte()) ||
        (b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte())
    )

// ARGB-Pixel eines Logos als Bild, zum Anzeigen des freigestellten Logos.
fun logoBildErzeugen(feld: LogoFeld): ImageBitmap? = runCatching {
    val bytes = ByteArray(feld.breite * feld.hoehe * 4)
    for (i in feld.px.indices) {
        val p = feld.px[i]
        bytes[i * 4] = p.toByte(); bytes[i * 4 + 1] = (p shr 8).toByte(); bytes[i * 4 + 2] = (p shr 16).toByte(); bytes[i * 4 + 3] = (p shr 24).toByte()
    }
    val info = org.jetbrains.skia.ImageInfo(feld.breite, feld.hoehe, org.jetbrains.skia.ColorType.BGRA_8888, org.jetbrains.skia.ColorAlphaType.UNPREMUL)
    org.jetbrains.skia.Image.makeRaster(info, bytes, feld.breite * 4).toComposeImageBitmap()
}.getOrNull()
