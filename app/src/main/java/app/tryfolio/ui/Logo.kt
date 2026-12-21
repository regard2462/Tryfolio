package app.tryfolio.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.ImageBitmap
import app.tryfolio.engine.LogoFreistellen
import app.tryfolio.plattform.createLogoImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.data.CompanyInfo
import app.tryfolio.engine.BildMasse
import app.tryfolio.engine.LogoAufloesung
import app.tryfolio.engine.LogoDarstellung
import app.tryfolio.market.Gleichwerte
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.LogoImage
import app.tryfolio.plattform.Plattform

// Source for company marks: the Wikidata logo (Wikimedia Commons), otherwise initials. The marks are only loaded,
// not shipped with the app.
object Logos {

    // Symbol to the source that actually loaded, so lists do not flicker.
    private val resolved = java.util.concurrent.ConcurrentHashMap<String, String>()

    // familie: other listings of the same stock (equivalents). Their already loaded logos come right after the
    // own one, their other sources last.
    fun urlsFor(symbol: String, info: CompanyInfo?, familie: Set<String> = Gleichwerte.familien.value[symbol].orEmpty()): List<String> {
        val out = mutableListOf<String>()
        resolved[symbol]?.let { out += it }
        val andere = familie.filter { it != symbol }
        andere.forEach { m -> resolved[m]?.let { out += it } }
        sourcesOf(symbol, info, out)
        andere.forEach { m -> sourcesOf(m, firmen.value[m], out) }
        val fmp = isFmpAllowed()
        return out.distinct().filter { (fmp || !isFmp(it)) && it !in breiteQuellen }
    }

    // Sources that turned out to be too wide a wordmark (index logos, see LogoAufloesung.isTooWide): do not load again
    private val breiteQuellen = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun rememberWideLogo(url: String) { if (breiteQuellen.size < 400) breiteQuellen.add(url) }

    // FMP logos only with the user's consent (data sources), off by default
    private const val FMP_BILDER = "https://images.financialmodelingprep.com/symbol/"
    // Tickers for which FMP delivers a foreign or broken image (sample of 44 non-US securities): do not use
    private val FMP_FALSCH = setOf("SHEL.L", "VOLV-B.ST")
    // Tickers with a wrong FMP image, but the same stock under another ticker: its FMP image (Shell London = Shell New York)
    private val FMP_ERSATZ = mapOf("SHEL.L" to "SHEL")
    private fun isFmp(url: String) = url.startsWith(FMP_BILDER)
    private fun isFmpAllowed() = app.tryfolio.engine.Quellenwahl.allowed(app.tryfolio.engine.Quellenrang.Q.FMPLOGOS)
    internal fun fmpUrl(symbol: String, type: AssetType): String? = when (type) {
        AssetType.CRYPTO -> symbol.substringBefore("-").uppercase().takeIf { it.isNotBlank() }?.let { FMP_BILDER + it + "USD.png" }
        AssetType.INDEX, AssetType.COMMODITY, AssetType.CURRENCY, AssetType.BOND -> null
        else -> (FMP_ERSATZ[symbol] ?: symbol.takeIf { it !in FMP_FALSCH })?.let { FMP_BILDER + java.net.URLEncoder.encode(it, "UTF-8") + ".png" }
    }

    private fun sourcesOf(symbol: String, info: CompanyInfo?, out: MutableList<String>) {
        val type = Symbols.typeOf(symbol)
        // Indices: mark of the index or of the provider from Commons (IndexLogos), without a file the flag in InstrumentAvatar
        app.tryfolio.engine.IndexLogos.url(symbol)?.let { out += it }
        when (type) {
            // Crypto: no free logo source, the initials remain
            AssetType.CRYPTO, AssetType.INDEX, AssetType.COMMODITY, AssetType.CURRENCY, AssetType.BOND -> {}
            else -> {
                info?.logoUrl?.takeIf { it.isNotBlank() }?.let { out += it }
                // Free additional sources (company website, fund providers), see LogoSuche
                extra[symbol]?.let { out += it }
            }
        }
        if (isFmpAllowed()) fmpUrl(symbol, type)?.let { out += it }
    }

    // Additional free sources per security (icons of the company page, logo of the fund provider), found and remembered by LogoSuche.
    // extraStand rises with every new find, so visible logos re-read their sources.
    private val extra = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    var extraStand by mutableStateOf(0)
        private set
    fun addLogoUrlsSilently(symbol: String, urls: List<String>) { extra[symbol] = urls }
    fun supplement(symbol: String, urls: List<String>) {
        if (extra[symbol] == urls) return
        extra[symbol] = urls
        extraStand += 1
    }
    // sucher reports whether the security is being searched (only securities in the portfolio, on the watchlist or with an open page, never search hits)
    @Volatile var sucher: (suspend (String, String) -> Boolean)? = null
    private val seitenGefragt = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    // Securities whose security page was opened in this session: their logo is searched for in the background
    private val geoeffnet = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun markLogoOpened(symbol: String) { if (geoeffnet.size < 400) geoeffnet.add(symbol) }
    fun wasLogoOpened(symbol: String) = symbol in geoeffnet
    // Have free additional sources searched once per session (call from the UI, result via extraStand).
    // A refusal does not count as asked: if the page is opened later, the security is still searched.
    suspend fun searchLogoPages(symbol: String, name: String) {
        val f = sucher ?: return
        if (symbol in seitenGefragt || seitenGefragt.size >= 400) return
        if (f(symbol, name)) seitenGefragt.add(symbol)
    }

    // Image edge (long side in pixels) per address, as measured on loading or preloading. This way a source that is too small
    // (16-pixel icon) is not reloaded and discarded in every row.
    private val kanten = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun rememberEdge(url: String, kante: Int) {
        if (kanten.size > 4000) kanten.clear()
        kanten[url] = kante
    }

    fun edgeOf(url: String): Int? = kanten[url]

    // Widest distance of the content from the centre (fraction of the image width), measured once per address. From it follows the
    // scale, so that wide lettering also lies within the circle with a margin.
    private val radien = java.util.concurrent.ConcurrentHashMap<String, Float>()
    fun radius(url: String): Float? = radien[url]
    fun rememberRadius(url: String, wert: Float) {
        if (radien.size > 4000) radien.clear()
        radien[url] = wert
    }

    // Measured edge colour (ARGB) per address for logos with an opaque background
    private val raender = java.util.concurrent.ConcurrentHashMap<String, Int>()
    fun edgeColor(url: String): Int? = raender[url]
    private val saeume = java.util.concurrent.ConcurrentHashMap<String, Float>()
    fun logoBorderWidth(url: String): Float? = saeume[url]
    fun rememberBorderWidth(url: String, wert: Float) {
        if (saeume.size > 4000) saeume.clear()
        saeume[url] = wert
    }

    fun rememberBorderColor(url: String, wert: Int) {
        if (raender.size > 4000) raender.clear()
        raender[url] = wert
    }

    // Almost black area with non-coloured content (white lettering on black): in dark mode it is inverted
    private val umkehr = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    fun isLogoInverted(url: String): Boolean? = umkehr[url]
    fun rememberInversion(url: String, wert: Boolean) {
        if (umkehr.size > 4000) umkehr.clear()
        umkehr[url] = wert
    }

    // The source that was shown is remembered. An already remembered, larger image stays, so that list (small) and header
    // (large) do not take the source away from each other.
    fun remember(symbol: String, url: String) {
        val alt = resolved[symbol]
        if (alt != null && alt != url && (kanten[alt] ?: 0) > (kanten[url] ?: 0)) return
        resolved[symbol] = url
    }

    // Stored company data (website, Wikidata logo) for all logos, also in lists.
    @Volatile var firmen: kotlinx.coroutines.flow.StateFlow<Map<String, CompanyInfo>> = kotlinx.coroutines.flow.MutableStateFlow(emptyMap())
    // Account for the images of the bets in the activity list (bookings carry only the bet's id)
    @Volatile var konto: kotlinx.coroutines.flow.StateFlow<app.tryfolio.data.Account>? = null

    // Set by the app state, parameters are symbol and name.
    @Volatile var familieSuchen: ((String, String) -> Unit)? = null
    private val gefragt = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    // Have other listings of the same stock searched once per session.
    fun markNoLogo(symbol: String, name: String) {
        if (Symbols.typeOf(symbol) != AssetType.STOCK || name.isBlank() || name == symbol) return
        if (gefragt.size < 200 && gefragt.add(symbol)) familieSuchen?.invoke(symbol, name)
    }

    // Fetch the logos of the lists to disk in advance (since 0.84), so they are there when scrolling and after a restart without
    // network. Per symbol the sources in order until one delivers an image; at most three fetches at once.
    private val vorgeladen = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    suspend fun preloadFinder(eintraege: List<Pair<String, CompanyInfo?>>, hoechstens: Int = 150) {
        val offen = eintraege.filter { (s, _) -> s !in vorgeladen }.take(hoechstens)
        if (offen.isEmpty()) return
        val platz = kotlinx.coroutines.sync.Semaphore(3)
        kotlinx.coroutines.coroutineScope {
            offen.forEach { (symbol, info) ->
                launch {
                    platz.acquire()
                    try {
                        // Sources in order until one is large enough; if none delivers enough, the largest usable one applies
                        val geladen = mutableListOf<Pair<String, Int?>>()
                        for (url in urlsFor(symbol, info)) {
                            if (!app.tryfolio.plattform.preloadLogo(url)) continue
                            val kante = plateEdge(url)
                            if (kante != null) rememberEdge(url, kante)
                            geladen += url to kante
                            if (kante == null || LogoAufloesung.logoSuitability(kante, LogoAufloesung.LISTE_PIXEL) == LogoAufloesung.Eignung.GUT) break
                        }
                        LogoAufloesung.selectionOf(geladen, LogoAufloesung.LISTE_PIXEL)?.let { remember(symbol, it); vorgeladen += symbol }
                    } finally { platz.release() }
                }
            }
        }
    }

    // Image edge of a logo from the bytes on disk (only the file header is read), null without disk or for an unknown format
    private suspend fun plateEdge(url: String): Int? = withContext(Dispatchers.IO) {
        LogoAblage.platte?.fetchOrGet(url)?.bytes?.let { BildMasse.readFrom(it) }?.let { LogoAufloesung.edgeOf(it.first, it.second) }
    }

    // Remembered families under ~ plus the first ticker, the value is the tickers separated by commas. They are kept with the
    // logo representations because they only serve the logos.
    fun loadLogoFamilies() {
        runCatching {
            Plattform.loadLogoLooks().forEach { (k, v) ->
                if (k.startsWith("~") && !k.startsWith("~!")) Gleichwerte.connectStream(v.split(',').filter { it.isNotBlank() }.toSet(), merken = false)
            }
        }
        LogoSuche.loadFrom()
        Gleichwerte.ablage = { g -> runCatching { Plattform.saveLogoLook("~" + g.sorted().first(), g.sorted().joinToString(",")) } }
    }

    // Day of the last unsuccessful search, so not every launch searches again.
    fun wantedInstruments(symbol: String): Long? = runCatching { Plattform.loadLogoLooks()["~!$symbol"]?.toLongOrNull() }.getOrNull()

    fun rememberSearched(symbol: String, tag: Long) { runCatching { Plattform.saveLogoLook("~!$symbol", tag.toString()) } }
}

// Logos with their own background area are enlarged until they fill the rounded area, the
// area gets their edge colour. For free-standing marks background records whether the mark is dark (white) or light.
data class LogoLook(val fill: Boolean, val background: Color)

// Representation of the logos by the settings (AppState sets the values): colour or black-and-white, round or square,
// divider lines between list rows on or off.
object LogoAnzeige {
    var farbig by mutableStateOf(true)
    var rund by mutableStateOf(true)
    var trennlinien by mutableStateOf(false)
    // False: logos with their own single-colour area stay as they are (representation as in 0.78).
    var hintergrundEntfernen by mutableStateOf(false)
}

// Identification colours of free-standing marks: white = dark mark, ZEICHEN_HELL = almost white mark, ZEICHEN_BUNT = coloured mark.
internal val ZEICHEN_HELL = Color(0xFF1C1C1E)
internal val ZEICHEN_BUNT = Color(0xFF808081)

// Loaded logo of the platform (Android: bitmap from Coil, desktop: Skia image): size and a copy scaled down to n times
// n as ARGB values, row by row.
interface LogoPixel {
    val breite: Int
    val hoehe: Int
    fun downscaledPixels(n: Int): IntArray?
    // Pixels at original size or scaled down to at most maxKante per side (aspect ratio kept).
    fun fieldOf(maxKante: Int): LogoFeld?
}

class LogoFeld(val breite: Int, val hoehe: Int, val px: IntArray)

// Cache per image address with a memory budget instead of a fixed number of entries: the images are up to 384 pixels large, the
// least recently used one is dropped first. An entry without an image (not computable) costs almost nothing and still
// remembers the result. Access only on the main thread, computation happens before that off it.
internal class LogoLru<V : Any>(private val maxBytes: Long = 40L * 1024 * 1024, private val maxEintraege: Int = 400, private val bytes: (V) -> Long) {
    private class Eintrag<V>(val wert: V, val bytes: Long)
    private val karte = LinkedHashMap<String, Eintrag<V>>()
    private var summe = 0L

    fun fetchOrGet(url: String): V? = karte.remove(url)?.also { karte[url] = it }?.wert

    fun setTo(url: String, wert: V) {
        karte.remove(url)?.let { summe -= it.bytes }
        val e = Eintrag(wert, bytes(wert))
        karte[url] = e
        summe += e.bytes
        while ((summe > maxBytes || karte.size > maxEintraege) && karte.size > 1) {
            val aelteste = karte.keys.first()
            karte.remove(aelteste)?.let { summe -= it.bytes }
        }
    }
}

// Memory requirement of a logo image in bytes (RGBA), a small flat value without an image.
internal fun ImageBitmap?.bytes(): Long = if (this == null) 64L else width.toLong() * height * 4

// Cut-out logo with the representation of the free-standing mark.
// dunkleFassung: for multi-colour marks with dark parts, the version for dark areas (dark parts light, coloured ones stay).
class FreiLogo(val bild: ImageBitmap, val look: LogoLook, val dunkleFassung: ImageBitmap? = null)

// Results of the cut-outs per image address (memory budget, see LogoLru), the least recently used one is dropped first.
// Access only on the main thread. An empty result means: cannot be cut out.
object LogoFrei {
    private class Geprueft(val frei: FreiLogo?)
    private val speicher = LogoLru<Geprueft> { it.frei?.bild.bytes() + it.frei?.dunkleFassung.bytes() }

    fun remembered(url: String): FreiLogo? = speicher.fetchOrGet(url)?.frei

    suspend fun fetchOrGet(url: String, bild: LogoPixel): FreiLogo? {
        speicher.fetchOrGet(url)?.let { return it.frei }
        val erg = withContext(Dispatchers.Default) { calculateIt(bild) }
        speicher.setTo(url, Geprueft(erg))
        return erg
    }

    private fun calculateIt(bild: LogoPixel): FreiLogo? {
        val feld = bild.fieldOf(LogoFreistellen.AUFLOESUNG) ?: return null
        if (LogoFreistellen.edgeColor(feld.px, feld.breite, feld.hoehe) == null) return null
        val frei = LogoFreistellen.cutOutBackground(feld.px, feld.breite, feld.hoehe)
        if (frei === feld.px) return null
        // Crop the empty margin so the mark appears as large as other logos
        val (zu, zb, zh) = LogoFreistellen.trimCard(frei, feld.breite, feld.hoehe)
        val klein = LogoFreistellen.downscaleBitmap(zu, zb, zh, 48).first
        val look = LogoLooks.detectCutout(klein) ?: return null
        val img = createLogoImage(LogoFeld(zb, zh, zu)) ?: return null
        val dunkle = LogoFreistellen.brightenDarkPixels(zu)?.let { createLogoImage(LogoFeld(zb, zh, it)) }
        return FreiLogo(img, look, dunkle)
    }
}

// Logos with their own area and a small mark on it, cropped to the mark (LogoFreistellen.plateFrame),
// per image address. An empty result means: the image stays as it is. Access only on the main thread.
object LogoRahmen {
    private class Geprueft(val bild: ImageBitmap?)
    private val speicher = LogoLru<Geprueft> { it.bild.bytes() }

    fun remembered(url: String): ImageBitmap? = speicher.fetchOrGet(url)?.bild
    fun isLogoCached(url: String): Boolean = speicher.fetchOrGet(url) != null

    // Pixels of the logo, already cropped for a small mark (for the black-and-white version)
    internal fun fieldOf(bild: LogoPixel): LogoFeld? {
        val feld = bild.fieldOf(LogoFreistellen.AUFLOESUNG) ?: return null
        val r = LogoFreistellen.plateFrame(feld.px, feld.breite, feld.hoehe) ?: return feld
        return LogoFeld(r.second, r.third, r.first)
    }

    suspend fun fetchOrGet(url: String, bild: LogoPixel): ImageBitmap? {
        speicher.fetchOrGet(url)?.let { return it.bild }
        val erg = withContext(Dispatchers.Default) {
            val feld = bild.fieldOf(LogoFreistellen.AUFLOESUNG) ?: return@withContext null
            LogoFreistellen.plateFrame(feld.px, feld.breite, feld.hoehe)?.let { (px, b, h) -> createLogoImage(LogoFeld(b, h, px)) }
        }
        speicher.setTo(url, Geprueft(erg))
        return erg
    }
}

// Black-and-white version of logos with their own area per image address (background and mark by distance to the
// area colour), at most 200, access only on the main thread. An empty result means: not computable.
object LogoSw {
    private class Geprueft(val bild: ImageBitmap?)
    private val speicher = LogoLru<Geprueft> { it.bild.bytes() }

    fun remembered(url: String): ImageBitmap? = speicher.fetchOrGet(url)?.bild

    suspend fun fetchOrGet(url: String, bild: LogoPixel): ImageBitmap? {
        speicher.fetchOrGet(url)?.let { return it.bild }
        val erg = withContext(Dispatchers.Default) {
            val feld = LogoRahmen.fieldOf(bild) ?: return@withContext null
            // Without a uniform edge (gradient, two-colour edge) no area colour fits: mark by brightness groups
            val rand = LogoFreistellen.edgeColor(feld.px, feld.breite, feld.hoehe)
            val sw = if (rand != null) LogoFreistellen.blackAndWhite(feld.px, rand) else LogoFreistellen.monochromeByLightness(feld.px)
            createLogoImage(LogoFeld(feld.breite, feld.hoehe, sw))
        }
        speicher.setTo(url, Geprueft(erg))
        return erg
    }
}

// Black-and-white without background: only the mark as a mask per image address, at most 200, access on the main thread.
// An empty result means: nothing usable left, then the black-and-white version with area remains.
object LogoTinte {
    private class Geprueft(val bild: ImageBitmap?)
    private val speicher = LogoLru<Geprueft> { it.bild.bytes() }

    fun remembered(url: String): ImageBitmap? = speicher.fetchOrGet(url)?.bild

    suspend fun fetchOrGet(url: String, bild: LogoPixel, look: LogoLook?): ImageBitmap? {
        speicher.fetchOrGet(url)?.let { return it.bild }
        val erg = withContext(Dispatchers.Default) { inkField(bild, look)?.let { createLogoImage(it) } }
        speicher.setTo(url, Geprueft(erg))
        return erg
    }
}

// Black-and-white versions of simple icons from external sources (prediction markets, copy trading) per image address,
// at most 200, access on the main thread. An empty result means: photo, flag or otherwise no simple icon.
object LogoSymbol {
    // sw: image with background (light: white background), maske: only the mark for tinting
    class Fassung(val sw: ImageBitmap, val hell: Boolean, val maske: ImageBitmap?)
    private class Geprueft(val f: Fassung?)
    private val speicher = LogoLru<Geprueft> { it.f?.let { f -> f.sw.bytes() + f.maske.bytes() } ?: 64L }

    fun remembered(url: String): Fassung? = speicher.fetchOrGet(url)?.f

    // immer: certainly a logo (the source's identifier), without checking for photo or flag
    suspend fun fetchOrGet(url: String, bild: LogoPixel, immer: Boolean): Fassung? {
        speicher.fetchOrGet(url)?.let { return it.f }
        val erg = withContext(Dispatchers.Default) { computeSymbolVariant(bild, immer) }
        speicher.setTo(url, Geprueft(erg))
        return erg
    }

    private fun computeSymbolVariant(bild: LogoPixel, immer: Boolean): Fassung? {
        val feld = bild.fieldOf(LogoFreistellen.AUFLOESUNG) ?: return null
        if (!immer && !LogoFreistellen.isSimpleSymbol(feld.px, feld.breite, feld.hoehe)) return null
        // A softly fading edge is dropped, the background is the area (null for a transparent edge)
        val t = LogoFreistellen.symbolParts(feld.px, feld.breite, feld.hoehe)
        // Transparent background: placed on white
        val px = if (t.grund != null) t.px else IntArray(t.px.size) { i ->
            val p = t.px[i]
            val a = (p ushr 24) and 0xFF
            fun k(v: Int) = (v * a + 255 * (255 - a)) / 255
            (0xFF shl 24) or (k((p shr 16) and 0xFF) shl 16) or (k((p shr 8) and 0xFF) shl 8) or k(p and 0xFF)
        }
        val grund = t.grund ?: -1
        val swPx = LogoFreistellen.blackAndWhite(px, grund)
        val sw = createLogoImage(LogoFeld(t.breite, t.hoehe, swPx)) ?: return null
        // Only the mark: the smaller of the two brightness groups (also for tiles with a gradient)
        val m = LogoFreistellen.glyphByLightness(t.px)
        val maske = if (m.none { (it ushr 24) > 24 }) null
            else LogoFreistellen.trimCard(m, t.breite, t.hoehe).let { (zu, zb, zh) -> createLogoImage(LogoFeld(zb, zh, zu)) }
        return Fassung(sw, LogoFreistellen.isLightBackground(grund), maske)
    }
}

// Image from an external source in a tile. Photos, flags and images with gradients always stay original. Only simple
// icons (such as party symbols) follow black-and-white: with background black-and-white, without background only the mark.
@Composable
internal fun SymbolImage(
    url: String,
    name: String?,
    groesse: androidx.compose.ui.unit.Dp,
    form: androidx.compose.ui.graphics.Shape,
    grund: Color,
    innen: androidx.compose.ui.unit.Dp,
    contentScale: ContentScale,
    immerSymbol: Boolean = false,
    onError: () -> Unit,
) {
    // Demo mode: neutral area without an image
    if (Vorfuehrung.aktiv) {
        Box(Modifier.size(groesse).clip(form).background(grund))
        return
    }
    val farbig = LogoAnzeige.farbig
    var fassung by remember(url, farbig) { mutableStateOf(if (!farbig) LogoSymbol.remembered(url) else null) }
    val scope = rememberCoroutineScope()
    val f = fassung
    if (f != null && LogoAnzeige.hintergrundEntfernen && f.maske != null) {
        Box(Modifier.size(groesse), contentAlignment = Alignment.Center) {
            Image(f.maske, name, Modifier.size(groesse * LogoDarstellung.glyphFraction(LogoAnzeige.rund, false)), contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface), filterQuality = FilterQuality.High)
        }
        return
    }
    Box(
        Modifier.size(groesse).clip(form).background(if (f == null) grund else if (f.hell) Color.White else Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        val bildModifier = Modifier.fillMaxSize().then(if (innen > 0.dp) Modifier.padding(innen) else Modifier)
        if (f != null) Image(f.sw, name, bildModifier, contentScale = contentScale, filterQuality = FilterQuality.High)
        else LogoImage(
            url = url,
            contentDescription = name,
            modifier = bildModifier,
            contentScale = contentScale,
            onSuccess = { bild -> if (!farbig && bild != null) scope.launch { LogoSymbol.fetchOrGet(url, bild, immerSymbol)?.let { fassung = it } } },
            onError = onError,
        )
    }
}

// Mask of the mark without any background, cropped to the content. With its own area the edge colour is the
// background (without a uniform edge the averaged area colour), otherwise LogoFreistellen.inkMask decides itself.
internal fun inkField(bild: LogoPixel, look: LogoLook?): LogoFeld? {
    val feld = bild.fieldOf(LogoFreistellen.AUFLOESUNG) ?: return null
    // An opaque, uniform edge means its own area, even if the remembered representation still says otherwise
    val rand = LogoFreistellen.edgeColor(feld.px, feld.breite, feld.hoehe)
    // Own area without a uniform edge (gradient, two-colour edge): the mark is the smaller brightness group
    val maske = if (look?.fill == true && rand == null) LogoFreistellen.glyphByLightness(feld.px)
        else LogoFreistellen.inkMask(feld.px, feld.breite, feld.hoehe, rand)
    // If the mask yields almost nothing (a single-colour full mark drops out as a plate), the image's own opacity counts:
    // a mark on a transparent background then appears as a light mark. An opaque image without transparency stays without a mask.
    var m = maske
    if (LogoAufloesung.visibleShare(m) < LogoAufloesung.MASKE_MIN) {
        val roh = IntArray(feld.px.size) { (feld.px[it] and (0xFF shl 24)) or 0xFFFFFF }
        val a = LogoAufloesung.visibleShare(roh)
        if (a < LogoAufloesung.MASKE_MIN || a > 0.9f) return null
        m = roh
    }
    val (zu, zb, zh) = LogoFreistellen.trimCard(m, feld.breite, feld.hoehe)
    return LogoFeld(zb, zh, zu)
}

object LogoLooks {
    val looks = mutableStateMapOf<String, LogoLook>()
    // Source (image address) from which the symbol's representation was computed in this session
    val quelle = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile private var geladen = false

    // Load remembered representations so logos sit correctly from the first frame.
    fun ensure() {
        if (geladen) return
        geladen = true
        Plattform.loadLogoLooks().forEach { (symbol, s) ->
            if (symbol.startsWith("~")) return@forEach
            val parts = s.split('|')
            if (parts.size == 2) parts[1].toLongOrNull(16)?.let { looks[symbol] = LogoLook(parts[0] == "F", Color(it.toInt())) }
        }
    }

    fun store(symbol: String, look: LogoLook) {
        if (looks[symbol] == look) return
        looks[symbol] = look
        Plattform.saveLogoLook(symbol, (if (look.fill) "F" else "M") + "|" + Integer.toHexString(look.background.toArgbInt()))
    }

    private fun Color.toArgbInt(): Int =
        ((alpha * 255).toInt() shl 24) or ((red * 255).toInt() shl 16) or ((green * 255).toInt() shl 8) or (blue * 255).toInt()

    // An opaque and uniform edge means own area, otherwise a free-standing mark.
    fun analyze(bild: LogoPixel?): LogoLook? {
        if (bild == null || bild.breite < 8 || bild.hoehe < 8) return null
        val n = 48
        val small = bild.downscaledPixels(n) ?: return null
        val inset = 3
        val points = mutableListOf<Pair<Int, Int>>()
        for (f in listOf(0.25, 0.5, 0.75)) {
            val k = (f * (n - 1)).toInt()
            points += k to inset; points += k to (n - 1 - inset); points += inset to k; points += (n - 1 - inset) to k
        }
        val opaque = points.map { (x, y) -> small[y * n + x] }.filter { ((it ushr 24) and 0xFF) > 200 }
        if (opaque.size >= 9) {
            val r = opaque.sumOf { (it shr 16) and 0xFF } / opaque.size
            val g = opaque.sumOf { (it shr 8) and 0xFF } / opaque.size
            val b = opaque.sumOf { it and 0xFF } / opaque.size
            return LogoLook(true, Color(r, g, b))
        }
        return detectCutout(small)
    }

    // Free-standing mark: light area for dark or coloured marks, dark for light ones
    // Only an almost white, non-coloured mark counts as light. Coloured marks (green, orange) stay as they are.
    fun detectCutout(small: IntArray): LogoLook? {
        var lum = 0.0; var saett = 0.0; var count = 0; var weiss = 0
        for (p in small) {
            if (((p ushr 24) and 0xFF) < 128) continue
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            val l = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0
            lum += l
            val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
            val s = if (mx == 0) 0.0 else (mx - mn).toDouble() / mx
            saett += s
            if (l >= 0.85 && s < 0.2) weiss++
            count++
        }
        if (count == 0) return null
        // A mark with a large white part (white a with an orange arc) needs the dark area, otherwise the white disappears
        val hell = (lum / count >= 0.75 && saett / count < 0.2) || weiss >= count * 0.3
        val dunkel = lum / count < 0.3
        return LogoLook(false, if (hell) ZEICHEN_HELL else if (dunkel) Color.White else ZEICHEN_BUNT)
    }
}

// Brand colour per symbol from the loaded logo, for the accents in the derivatives sheet.
object LogoColors {
    val colors = mutableStateMapOf<String, Color>()

    // Most frequent strong colour: skip pixels with little saturation or opacity, quantise colours coarsely
    // and average the largest group.
    fun dominant(bild: LogoPixel?): Color? {
        if (bild == null || bild.breite == 0 || bild.hoehe == 0) return null
        val n = 32
        val small = bild.downscaledPixels(n) ?: return null
        val bins = HashMap<Int, IntArray>()   // key to count, rSum, gSum, bSum
        for (y in 0 until n) for (x in 0 until n) {
            val p = small[y * n + x]
            val a = (p ushr 24) and 0xFF
            if (a < 128) continue
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            val max = maxOf(r, g, b); val min = minOf(r, g, b)
            val sat = if (max == 0) 0f else (max - min) / max.toFloat()
            if (sat < 0.25f || max < 40 || (max > 240 && min > 200)) continue
            val key = ((r shr 5) shl 6) or ((g shr 5) shl 3) or (b shr 5)
            val e = bins.getOrPut(key) { IntArray(4) }
            e[0]++; e[1] += r; e[2] += g; e[3] += b
        }
        val best = bins.values.maxByOrNull { it[0] } ?: return null
        if (best[0] < 6) return null
        return Color(best[1] / best[0], best[2] / best[0], best[3] / best[0])
    }
}

// Background of black-and-white logos with their own area: white for a light area, otherwise black (as LogoFreistellen.blackAndWhite)
private fun monochromeBackground(c: Color): Color =
    if (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue >= 0.6f) Color.White else Color.Black

// Colour of an area by the same rule as inkMatrix
private fun inkColor(c: Color, dunkel: Boolean): Color {
    val l = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
    val v = (1f - 8f * (0.97f - l)).coerceIn(0f, 1f)
    val w = if (dunkel) 1f - v else v
    return Color(w, w, w)
}

private fun toGray(c: Color): Color {
    val l = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
    return Color(l, l, l)
}

// Loads the sources in order and finally shows the letter field. The brand colour is determined along the way.
@Composable
fun InstrumentLogo(
    symbol: String,
    name: String,
    size: Int = 36,
    info: CompanyInfo? = null,
    farbig: Boolean = LogoAnzeige.farbig,
    rund: Boolean = LogoAnzeige.rund,
    ohneHintergrund: Boolean = LogoAnzeige.hintergrundEntfernen,
    onBild: ((LogoPixel?) -> Unit)? = null,
) {
    // Observe only entries of this symbol, otherwise every visible row rebuilds when other companies are updated
    val firmaAusListe by remember(symbol, info != null) {
        if (info != null) flowOf(null) else Logos.firmen.map { it[symbol] }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = initialCompany(symbol, info))
    val familie by remember(symbol) {
        Gleichwerte.familien.map { it[symbol].orEmpty() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = initialFamily(symbol))
    val firma = info ?: firmaAusListe
    val extraStand = Logos.extraStand
    val urls = remember(symbol, name, firma?.logoUrl, firma?.website, familie, extraStand) { if (LogoDarstellung.isLogoMatch(symbol, name)) Logos.urlsFor(symbol, firma, familie) else emptyList() }
    // Sources that are too small (for example a 16-pixel icon) are not upscaled: the next source follows, at the end the
    // largest usable one, otherwise the letter field. gesehen: image edge per source number of the too-small sources.
    val noetig = LogoAufloesung.requiredPixels(size, LocalDensity.current.density)
    val gesehen = remember(symbol, urls, noetig) {
        mutableStateMapOf<Int, Int>().also { m ->
            urls.forEachIndexed { i, u -> Logos.edgeOf(u)?.let { k -> if (LogoAufloesung.logoSuitability(k, noetig) != LogoAufloesung.Eignung.GUT) m[i] = k } }
        }
    }
    var index by remember(symbol, urls) { mutableStateOf(urls.indices.firstOrNull { it !in gesehen } ?: 0) }
    var failed by remember(symbol, urls) { mutableStateOf(false) }
    var fest by remember(symbol, urls) { mutableStateOf(-1) }

    if (urls.isEmpty() || failed || index > urls.lastIndex || Vorfuehrung.aktiv) {
        // Maybe another listing of the same stock has a logo
        androidx.compose.runtime.LaunchedEffect(symbol) {
            if (!Vorfuehrung.aktiv) {
                Logos.markNoLogo(symbol, name)
                Logos.searchLogoPages(symbol, name)
            }
        }
        InstrumentAvatar(symbol, name, size, farbig = farbig, rund = rund)
        return
    }

    LogoLooks.ensure()
    val url = urls[index]
    // Next source; after the last one the largest too-small one if it works as a stopgap, otherwise the letter field
    fun advance() {
        if (index < urls.lastIndex) { index += 1; return }
        val wahl = LogoAufloesung.selectionOf(gesehen.entries.sortedBy { it.key }.map { urls[it.key] to it.value }, noetig)
        val i = wahl?.let { urls.indexOf(it) } ?: -1
        if (i >= 0) { fest = i; index = i } else failed = true
    }
    var angenommen by remember(url, fest, noetig) {
        mutableStateOf(fest == index || Logos.edgeOf(url)?.let { LogoAufloesung.logoSuitability(it, noetig) == LogoAufloesung.Eignung.GUT } == true)
    }
    // True if the loaded image is large enough (or was chosen as the best stopgap); otherwise on to the next source
    fun verify(bild: LogoPixel?): Boolean {
        val kante = bild?.let { LogoAufloesung.edgeOf(it.breite, it.hoehe) } ?: return true
        // Index with a very wide wordmark (from 3:1): in the tile it would be tiny, the flag or the globe icon follows
        if (bild != null && app.tryfolio.engine.IndexLogos.hasIndexLogo(symbol) && LogoAufloesung.isTooWide(bild.breite, bild.hoehe)) {
            Logos.rememberWideLogo(url)
            failed = true
            return false
        }
        Logos.rememberEdge(url, kante)
        if (fest == index || LogoAufloesung.logoSuitability(kante, noetig) == LogoAufloesung.Eignung.GUT) { angenommen = true; return true }
        gesehen[index] = kante
        advance()
        return false
    }
    // Cut-out image (only when removing background): immediately from the cache, otherwise after the computation
    var frei by remember(url, ohneHintergrund) { mutableStateOf(if (ohneHintergrund) LogoFrei.remembered(url) else null) }
    // Black-and-white version for logos with their own area (only without colour)
    var swBild by remember(url, farbig) { mutableStateOf(if (!farbig) LogoSw.remembered(url) else null) }
    // Own area with a small mark: cropped to the mark
    var rahmen by remember(url) { mutableStateOf(LogoRahmen.remembered(url)) }
    val scope = rememberCoroutineScope()
    val dunkel = MaterialTheme.colorScheme.background.luminance() < 0.5f
    // Pixel analysis (scaling + colour evaluation) off the main thread and only if nothing is remembered yet for the symbol
    suspend fun analyzeLogo(bild: LogoPixel?): LogoLook? {
        var look = LogoLooks.looks[symbol]
        // The remembered representation belongs to the source it was computed from. If the logo now comes from another
        // source (for example after switching from a 16-pixel icon to a large image), it is recomputed.
        val brauchtLook = (look == null || LogoLooks.quelle[symbol] != url) && bild != null
        val brauchtFarbe = !LogoColors.colors.containsKey(symbol) && bild != null
        if (brauchtLook || brauchtFarbe) {
            val (neuLook, neuFarbe) = withContext(Dispatchers.Default) {
                (if (brauchtLook) LogoLooks.analyze(bild) else null) to (if (brauchtFarbe) LogoColors.dominant(bild) else null)
            }
            neuLook?.let { LogoLooks.store(symbol, it); look = it; LogoLooks.quelle[symbol] = url }
            neuFarbe?.let { LogoColors.colors[symbol] = it }
        }
        return look
    }

    // Black-and-white without background: only the mark, black (white in dark mode), without area or plate
    val nurZeichen = ohneHintergrund && !farbig
    var maske by remember(url, nurZeichen) { mutableStateOf(if (nurZeichen) LogoTinte.remembered(url) else null) }
    var maskeFehlt by remember(url, nurZeichen) { mutableStateOf(false) }
    if (nurZeichen && !maskeFehlt) {
        val zm = Modifier.size((size * LogoDarstellung.glyphFraction(rund, false)).dp)
        Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
            val m = maske
            if (m != null) {
                Image(m, name, zm, contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(if (dunkel) Color.White else Color.Black), filterQuality = FilterQuality.High)
            } else LogoImage(
                url = url,
                contentDescription = name,
                // load invisibly until the mask is computed
                modifier = zm.graphicsLayer { alpha = 0f },
                contentScale = ContentScale.Fit,
                onSuccess = { bild ->
                    if (!verify(bild)) return@LogoImage
                    onBild?.invoke(bild)
                    Logos.remember(symbol, url)
                    if (bild == null) maskeFehlt = true
                    else scope.launch {
                        val l = analyzeLogo(bild)
                        LogoTinte.fetchOrGet(url, bild, l).let { if (it != null) maske = it else maskeFehlt = true }
                    }
                },
                onError = { advance() },
            )
        }
        return
    }

    var radius by remember(url) { mutableStateOf(Logos.radius(url)) }
    var umkehren by remember(url) { mutableStateOf(Logos.isLogoInverted(url) == true) }
    var randfarbe by remember(url) { mutableStateOf(Logos.edgeColor(url)) }
    var saum by remember(url) { mutableStateOf(Logos.logoBorderWidth(url) ?: 0f) }
    val vergroesserung = LogoAufloesung.scaleRatio(radius, 1f, LogoDarstellung.FLAECHE_VERGROESSERUNG)
    val look = (if (ohneHintergrund) frei?.look else null) ?: LogoLooks.looks[symbol]
    val eigeneFlaeche = look != null && look.fill
    val form = RoundedCornerShape((size * LogoDarstellung.cornerFraction(rund)).dp)
    val flaeche: Color?
    val faerbung: Color?
    val graustufen: Boolean
    val zeichenAnteil: Float
    if (!ohneHintergrund) {
        // Keep: representation as in 0.78. Always an area (edge colour, light or dark for free-standing marks),
        // logos with their own area fill it, free-standing marks sit on it at 0.68.
        val grund = look?.background?.let { if (it == ZEICHEN_BUNT) Color.White else it } ?: MaterialTheme.colorScheme.surfaceContainerHigh
        graustufen = !farbig
        flaeche = if (!graustufen) grund else if (look == null) toGray(grund) else if (look.fill) monochromeBackground(grund) else inkColor(grund, false)
        // Light mark on a dark plate: in black-and-white white as a whole shape
        faerbung = if (!farbig && look != null && !look.fill && look.background == ZEICHEN_HELL) Color.White else null
        zeichenAnteil = LogoDarstellung.ZEICHEN_AUF_FLAECHE
    } else {
        // Remove: marks without their own area stand free on the page. Only a dark mark in dark mode
        // gets a subtle light area; a light mark in light mode is tinted dark.
        val freistehend = look != null && !look.fill
        val art = LogoDarstellung.kindFor(farbig, eigeneFlaeche, freistehend)
        val zeichenDunkel = freistehend && look!!.background == Color.White
        val zeichenHell = freistehend && look!!.background == ZEICHEN_HELL
        // Black-and-white without background: greyscale, so cut-outs in the mark are preserved. Fully tinted is
        // only a mark that would otherwise disappear on the background (light on light, dark on dark).
        graustufen = art == LogoDarstellung.Art.GRAUSTUFEN || art == LogoDarstellung.Art.EINFARBIG
        flaeche = when {
            look != null && look.fill -> if (!farbig) monochromeBackground(look.background) else look.background
            else -> null
        }
        faerbung = when {
            zeichenHell && (!dunkel || !farbig) -> MaterialTheme.colorScheme.onSurface
            // Without background: a dark mark is tinted light in dark mode instead of being backed
            zeichenDunkel && dunkel -> MaterialTheme.colorScheme.onSurface
            // A mark whose main colour would disappear on the background (dark on dark, light on light) takes the text colour (916)
            freistehend && flaeche == null -> LogoColors.colors[symbol]?.let { d ->
                val l = d.luminance()
                if ((dunkel && l < 0.2f) || (!dunkel && l > 0.85f)) MaterialTheme.colorScheme.onSurface else null
            }
            else -> null
        }
        zeichenAnteil = LogoDarstellung.glyphFraction(rund, flaeche != null)
    }
    // Black-and-white: all logos become ink. Coloured parts black, light cut-outs stay light. Only free-standing
    // marks without background are inverted (white) in dark mode, plates and own areas stay black-and-white.
    val tinte = !farbig && look?.fill != true
    val tinteUmgekehrt = ohneHintergrund && dunkel && look?.fill != true
    // Dark area, dark multi-colour mark: dark parts light, coloured parts stay, instead of tinting everything one colour
    val aufgehellt = ohneHintergrund && dunkel && faerbung != null && frei?.dunkleFassung != null
    // Almost black area with white lettering: in dark mode a light area with a dark mark, otherwise an invisible circle
    val invertiert = umkehren && dunkel && farbig && !ohneHintergrund && eigeneFlaeche
    // Opaque background up to the image edge (not white): cut off the edge fringe and fill the circle with the measured edge colour,
    // so the scaled-down image lies seamlessly in the circle
    val nahtlos: Color? = randfarbe?.let { Color(it) }?.takeIf { eigeneFlaeche && farbig && !ohneHintergrund && !invertiert && it.luminance() < 0.9f }
    val bildFilter: Modifier = when {
        invertiert -> Modifier.graphicsLayer {
            colorFilter = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)))
            compositingStrategy = CompositingStrategy.Offscreen
        }
        aufgehellt -> Modifier
        faerbung != null -> Modifier.graphicsLayer { colorFilter = ColorFilter.tint(faerbung); compositingStrategy = CompositingStrategy.Offscreen }
        tinte -> Modifier.graphicsLayer {
            colorFilter = ColorFilter.colorMatrix(inkMatrix(tinteUmgekehrt)); compositingStrategy = CompositingStrategy.Offscreen
        }
        graustufen -> Modifier.graphicsLayer {
            colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }); compositingStrategy = CompositingStrategy.Offscreen
        }
        else -> Modifier
    }
    Box(
        Modifier
            .size(size.dp)
            .clip(form)
            .then(if (invertiert) Modifier.background(Color.White) else if (nahtlos != null) Modifier.background(nahtlos) else if (flaeche != null) Modifier.background(flaeche) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        // Slightly enlarged so no corners remain. Free-standing marks sit in the middle with a margin.
        val bildModifier = (if (eigeneFlaeche) Modifier.fillMaxSize().graphicsLayer { scaleX = vergroesserung; scaleY = vergroesserung }
                .then(if (nahtlos != null) Modifier.drawWithContent {
                    val b = this@drawWithContent.size.width
                    val h = this@drawWithContent.size.height
                    val d = b * saum
                    clipRect(d, d, b - d, h - d) { this@drawWithContent.drawContent() }
                } else Modifier)
            else {
                // Free-standing mark: wide lettering shrinks until the content lies within the circle with a margin
                val frei = LogoAufloesung.scaleRatio(radius, zeichenAnteil, 1f)
                Modifier.size((size * zeichenAnteil).dp).then(if (frei < 1f) Modifier.graphicsLayer { scaleX = frei; scaleY = frei } else Modifier)
            }).then(bildFilter)
        val freigestellt = frei
        val sw = swBild
        val gerahmt = rahmen
        if (ohneHintergrund && freigestellt != null) {
            Image(if (aufgehellt) freigestellt.dunkleFassung ?: freigestellt.bild else freigestellt.bild, name, bildModifier, contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
        } else if (!farbig && eigeneFlaeche && sw != null) {
            Image(sw, name, Modifier.fillMaxSize().graphicsLayer { scaleX = vergroesserung; scaleY = vergroesserung },
                contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
        } else if (farbig && eigeneFlaeche && gerahmt != null) {
            Image(gerahmt, name, bildModifier, contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
        } else LogoImage(
            url = url,
            contentDescription = name,
            // Invisible until the resolution is checked (a too-small image never flashes up)
            modifier = if (angenommen) bildModifier else bildModifier.graphicsLayer { alpha = 0f },
            contentScale = if (eigeneFlaeche) ContentScale.Crop else ContentScale.Fit,
            onSuccess = { bild ->
                if (!verify(bild)) return@LogoImage
                onBild?.invoke(bild)
                Logos.remember(symbol, url)
                if (bild != null) {
                    val lookBekannt = LogoLooks.looks[symbol]
                    val brauchtArbeit = lookBekannt == null || LogoLooks.quelle[symbol] != url || !LogoColors.colors.containsKey(symbol) ||
                        (ohneHintergrund && lookBekannt.fill) || (!farbig && lookBekannt.fill) ||
                        (lookBekannt.fill && !LogoRahmen.isLogoCached(url)) || Logos.radius(url) == null || Logos.isLogoInverted(url) == null || (lookBekannt.fill && Logos.edgeColor(url) == null)
                    if (brauchtArbeit) scope.launch {
                        val l = analyzeLogo(bild)
                        if (l != null && Logos.radius(url) == null) {
                            val r = withContext(Dispatchers.Default) { bild.downscaledPixels(48)?.let { LogoAufloesung.contentRadius(it, 48, if (l.fill) l.background.toArgb() else null) } }
                            if (r != null) { Logos.rememberRadius(url, r); radius = r }
                        }
                        if (l?.fill == true && Logos.edgeColor(url) == null) {
                            val vor = withContext(Dispatchers.Default) { bild.downscaledPixels(48) }
                            val rf = vor?.let { LogoAufloesung.edgeColor(it, 48) }
                            if (rf != null) {
                                val sa = LogoAufloesung.paddingFor(vor, 48, rf)
                                Logos.rememberBorderWidth(url, sa); Logos.rememberBorderColor(url, rf); saum = sa; randfarbe = rf
                            }
                        }
                        if (l != null && Logos.isLogoInverted(url) == null) {
                            val u = l.fill && withContext(Dispatchers.Default) {
                                val g = l.background.toArgb()
                                LogoAufloesung.isNearlyBlack(g) && bild.downscaledPixels(48)?.let { LogoAufloesung.isContentGrayscale(it, 48, g) } == true
                            }
                            Logos.rememberInversion(url, u); umkehren = u
                        }
                        if (l?.fill == true && !ohneHintergrund) LogoRahmen.fetchOrGet(url, bild)?.let { rahmen = it }
                        if (ohneHintergrund && l?.fill == true) {
                            LogoFrei.fetchOrGet(url, bild)?.let { frei = it }
                        }
                        if (!farbig && l?.fill == true) {
                            LogoSw.fetchOrGet(url, bild)?.let { swBild = it }
                        }
                    }
                }
            },
            onError = { advance() },
        )
    }
}

// Logo with the master data from the state (ISIN, Wikidata logo).
@Composable
fun InstrumentLogo(state: AppState, symbol: String, name: String, size: Int = 36) {
    val firma by remember(state, symbol) {
        state.companies.map { it[symbol] }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = initialMasterData(state, symbol))
    InstrumentLogo(symbol, name, size, firma)
}

// Brightness steeply to black or white: everything below almost white becomes ink, white stays background (hell = 1 - 8 * (0.97 - L)).
// Inverted in dark mode. Opacity stays so edges are soft.
internal fun inkMatrix(dunkel: Boolean): ColorMatrix {
    val k = if (dunkel) -8f else 8f
    val e = (if (dunkel) 1f + 8f * 0.97f else 1f - 8f * 0.97f) * 255f
    val r = 0.299f * k; val g = 0.587f * k; val b = 0.114f * k
    return ColorMatrix(floatArrayOf(
        r, g, b, 0f, e,
        r, g, b, 0f, e,
        r, g, b, 0f, e,
        0f, 0f, 0f, 1f, 0f,
    ))
}

// Warm tint for coloured logos in sepia mode (full sepia matrix).
internal fun sepiaMatrix(staerke: Float = 1f): ColorMatrix {
    val a = staerke.coerceIn(0f, 1f); val o = 1f - a
    return ColorMatrix(floatArrayOf(
        o + a * 0.393f, a * 0.769f, a * 0.189f, 0f, 0f,
        a * 0.349f, o + a * 0.686f, a * 0.168f, 0f, 0f,
        a * 0.272f, a * 0.534f, o + a * 0.131f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    ))
}

// Initial values of the observation; reading .value happens here outside the composition
private fun initialCompany(symbol: String, info: Any?) = if (info != null) null else Logos.firmen.value[symbol]
private fun initialFamily(symbol: String) = Gleichwerte.familien.value[symbol].orEmpty()
private fun initialMasterData(state: AppState, symbol: String) = state.companies.value[symbol]
