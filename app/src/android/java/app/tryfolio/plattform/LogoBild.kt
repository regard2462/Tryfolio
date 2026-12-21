package app.tryfolio.plattform

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.content.Context
import coil.ImageLoader
import coil.intercept.Interceptor
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ErrorResult
import coil.request.ImageResult
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import java.nio.ByteBuffer
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import app.tryfolio.ui.LogoAblage
import coil.request.SuccessResult
import androidx.compose.ui.graphics.FilterQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.tryfolio.ui.LogoFeld
import app.tryfolio.ui.LogoPixel

// Own loader for logos (since 0.84): cache in memory (Coil) and permanently on disk (LogoAblage).
// - The disk comes before the network: a saved logo is shown without a fetch (also in airplane mode, also after restart).
// - A server response with an image is stored, a clear no (4xx) is remembered for a while, so that it is not asked again
//   on every image build. Network errors (no reception) are never remembered.
// - If an entry is older than the recheck period, it is shown and fetched again in the background.
private const val KOPF = "X-Logo-Url"

private object LogoLader {
    @Volatile private var lader: ImageLoader? = null

    fun holen(context: Context): ImageLoader = lader ?: synchronized(this) {
        lader ?: bauen(context.applicationContext).also { lader = it }
    }

    private fun bauen(context: Context): ImageLoader {
        val client = OkHttpClient.Builder()
            .addInterceptor(app.tryfolio.market.OhneGithub.sperre)
            .addNetworkInterceptor(app.tryfolio.market.OhneGithub.sperre)
            .addInterceptor { chain ->
                val aussen = chain.request()
                // The image address of the app is in the header X-Logo-Url (the address in OkHttp may be written differently)
                val schluessel = aussen.header(KOPF)
                val req = if (schluessel != null) aussen.newBuilder().removeHeader(KOPF).build() else aussen
                val resp = chain.proceed(req)
                val platte = LogoAblage.platte ?: return@addInterceptor resp
                val url = schluessel ?: req.url.toString()
                if (resp.code in 400..499) { platte.fehlschlag(url); return@addInterceptor resp }
                val body = resp.body
                if (!resp.isSuccessful || body.contentLength() > app.tryfolio.ui.LogoPlatte.MAX_EINZEL) return@addInterceptor resp
                val bytes = body.bytes()
                platte.speichern(url, bytes)
                resp.newBuilder().body(bytes.toResponseBody(body.contentType())).build()
            }
            .build()
        var self: ImageLoader? = null
        val vorPlatte = object : Interceptor {
            override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
                val req = chain.request
                val url = req.data as? String
                val platte = LogoAblage.platte
                if (url == null || platte == null || !url.startsWith("http")) return chain.proceed(req)
                // Already in memory: nothing to do
                if (self?.memoryCache?.get(MemoryCache.Key(app.tryfolio.engine.LogoAufloesung.schluessel(url))) != null) return chain.proceed(req)
                val frisch = req.parameters.value<Boolean>("frisch") == true
                // Coil interceptors run on the main thread: always move disk access to Dispatchers.IO
                val treffer = if (!frisch) withContext(Dispatchers.IO) { platte.holen(url) } else null
                if (treffer != null) {
                    val r = chain.proceed(req.newBuilder().data(ByteBuffer.wrap(treffer.bytes)).build())
                    if (r !is ErrorResult) {
                        if (treffer.nachpruefen) hintergrundHolen(context, url)
                        return r
                    }
                }
                if (!frisch && withContext(Dispatchers.IO) { platte.gesperrt(url) }) return ErrorResult(null, req, java.io.IOException("Logo gesperrt"))
                return chain.proceed(req)
            }
        }
        return ImageLoader.Builder(context)
            .okHttpClient(client)
            .diskCache(null)
            .respectCacheHeaders(false)
            .crossfade(false)
            .components { add(vorPlatte) }
            .build().also { self = it }
    }

    // Fetch again from the server, without disk and memory; the response ends up on disk through the OkHttp access
    private fun hintergrundHolen(context: Context, url: String) {
        val l = lader ?: return
        l.enqueue(anfrage(context, url).setParameter("frisch", true).size(32)
            .memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED).build())
    }
}

// Fetch the logos of the list in advance: fill only the disk, occupy nothing in memory. True if the address delivered an
// image (or it was already stored).
suspend fun logoVorladen(url: String): Boolean {
    val platte = LogoAblage.platte
    if (platte != null) {
        val lokal = withContext(Dispatchers.IO) {
            if (platte.holen(url) != null) true
            else if (platte.gesperrt(url)) false
            else null
        }
        if (lokal != null) return lokal
    }
    val context = Plattform.kontext
    val r = LogoLader.holen(context).execute(
        anfrage(context, url).size(32).memoryCachePolicy(CachePolicy.DISABLED).build()
    )
    return r is SuccessResult
}

// Loads a logo with Coil. onSuccess receives the pixels for display and brand color. If the image is already in
// memory, it is drawn in the first frame, without an intermediate state.
@Composable
fun LogoBild(
    url: String,
    contentDescription: String?,
    modifier: Modifier,
    contentScale: ContentScale,
    onSuccess: (LogoPixel?) -> Unit,
    onError: () -> Unit,
) {
    val context = LocalContext.current
    val lader = remember { LogoLader.holen(context) }
    val gemerkt = remember(url) { lader.memoryCache?.get(MemoryCache.Key(app.tryfolio.engine.LogoAufloesung.schluessel(url)))?.bitmap }
    val gemerktBild = remember(gemerkt) { gemerkt?.asImageBitmap() }
    if (gemerkt != null && gemerktBild != null) {
        val ok by rememberUpdatedState(onSuccess)
        LaunchedEffect(url) { ok(BitmapPixel(context, url, gemerkt)) }
        Image(gemerktBild, contentDescription, modifier, contentScale = contentScale, filterQuality = FilterQuality.High)
        return
    }
    // Decode at least 256 pixels: otherwise Coil takes half the resolution of a 256 logo for a display of 88 pixels
    // (inSampleSize skips pixels), lettering and frames become blurry. The display does the downscaling with a filter.
    val request = remember(url) { anfrage(context, url).size(256).build() }
    AsyncImage(
        model = request,
        imageLoader = lader,
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        // Smooth instead of jagged when downscaling
        filterQuality = FilterQuality.High,
        onSuccess = { state -> onSuccess((state.result.drawable as? BitmapDrawable)?.bitmap?.let { BitmapPixel(context, url, it) }) },
        onError = { onError() },
    )
}

// asset: stands for bundled images. Wikimedia (Wikidata logos): fetch with the app's identifier and project address
// (requirement of Wikimedia).
private fun anfrage(context: Context, url: String): ImageRequest.Builder = ImageRequest.Builder(context)
    .data(if (url.startsWith("asset:")) "file:///android_asset/" + url.removePrefix("asset:") else url)
    .addHeader("User-Agent", app.tryfolio.market.Browserkennung.kennungFuerAdresse(url, app.tryfolio.market.Ersatzabrufe.KENNUNG) ?: app.tryfolio.market.Browserkennung.appKennung())
    .memoryCacheKey(app.tryfolio.engine.LogoAufloesung.schluessel(url))
    .apply { if (url.all { it.code in 0x21..0x7e }) addHeader(KOPF, url) }
    .allowHardware(false)


private class BitmapPixel(private val context: Context, private val url: String, private val bitmap: Bitmap) : LogoPixel {
    override val breite: Int get() = bitmap.width
    override val hoehe: Int get() = bitmap.height

    // Coil decodes an image only as large as the display (often only 100 pixels). For cutting out and decoloring, the
    // source is read again, up to maxKante, never upscaled. The disk already has it, the network is not asked again.
    // Call off the main thread (Dispatchers.Default of the caches).
    private fun gross(maxKante: Int): Bitmap {
        if (maxOf(bitmap.width, bitmap.height) >= maxKante) return bitmap
        return runCatching {
            val r = runBlocking {
                LogoLader.holen(context).execute(
                    anfrage(context, url).size(maxKante).memoryCachePolicy(CachePolicy.DISABLED).build()
                )
            }
            ((r as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap?.takeIf { it.width * it.height > bitmap.width * bitmap.height } ?: bitmap
        }.getOrDefault(bitmap)
    }

    // Downscale to at most ziel pixels per side, in halving steps (one large jump with bilinear blows up pixels).
    // [0.90] The intermediate stages are released immediately (recycle): bitmaps are in native memory and would otherwise stay until the
    // next garbage collection, with many logos at once (markets, movers) hundreds of megabytes.
    private fun verkleinern(quelle: Bitmap, ziel: Int): Bitmap {
        var b = quelle
        fun weiter(breite: Int, hoehe: Int) {
            val n = Bitmap.createScaledBitmap(b, breite.coerceAtLeast(1), hoehe.coerceAtLeast(1), true)
            if (n !== b && b !== quelle) b.recycle()
            b = n
        }
        while (maxOf(b.width, b.height) > ziel * 2) weiter(b.width / 2, b.height / 2)
        val f = maxOf(b.width, b.height).toDouble() / ziel
        if (f > 1.0) weiter((b.width / f).toInt(), (b.height / f).toInt())
        return b
    }

    override fun feld(maxKante: Int): LogoFeld? = runCatching {
        val g = gross(maxKante)
        val eigen = g !== bitmap
        val b = try { verkleinern(g, maxKante) } catch (e: Throwable) { if (eigen) g.recycle(); throw e }
        try {
            val px = IntArray(b.width * b.height)
            b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
            LogoFeld(b.width, b.height, px)
        } finally {
            if (b !== g && b !== bitmap) b.recycle()
            if (eigen) g.recycle()
        }
    }.getOrNull()

    override fun verkleinert(n: Int): IntArray? {
        val small = runCatching { Bitmap.createScaledBitmap(bitmap, n, n, true) }.getOrNull() ?: return null
        return try {
            val px = IntArray(n * n)
            small.getPixels(px, 0, n, 0, 0, n, n)
            px
        } finally {
            if (small !== bitmap) small.recycle()
        }
    }
}

// ARGB pixels of a logo as an image, for showing the cut-out logo.
fun logoBildErzeugen(feld: LogoFeld): ImageBitmap? = runCatching {
    // With mip levels, so that downscaling in the display stays smooth
    Bitmap.createBitmap(feld.px, feld.breite, feld.hoehe, Bitmap.Config.ARGB_8888).also { it.setHasMipMap(true) }.asImageBitmap()
}.getOrNull()
