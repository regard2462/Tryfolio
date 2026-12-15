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
import app.tryfolio.plattform.logoBildErzeugen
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
import app.tryfolio.plattform.LogoBild
import app.tryfolio.plattform.Plattform

// Quelle fuer Firmenzeichen: das Wikidata-Logo (Wikimedia Commons), sonst Initialen. Die Zeichen werden nur geladen,
// nicht mitgeliefert.
object Logos {

    // Symbol zur Quelle, die tatsaechlich geladen hat, damit Listen nicht flackern.
    private val resolved = java.util.concurrent.ConcurrentHashMap<String, String>()

    // familie: andere Notierungen derselben Aktie (Gleichwerte). Deren schon geladene Logos kommen gleich nach dem
    // eigenen, ihre uebrigen Quellen zuletzt.
    fun urlsFor(symbol: String, info: CompanyInfo?, familie: Set<String> = Gleichwerte.familien.value[symbol].orEmpty()): List<String> {
        val out = mutableListOf<String>()
        resolved[symbol]?.let { out += it }
        val andere = familie.filter { it != symbol }
        andere.forEach { m -> resolved[m]?.let { out += it } }
        quellen(symbol, info, out)
        andere.forEach { m -> quellen(m, firmen.value[m], out) }
        val fmp = fmpErlaubt()
        return out.distinct().filter { (fmp || !istFmp(it)) && it !in breiteQuellen }
    }

    // Quellen, die sich als zu breite Wortmarke erwiesen haben (Index-Logos, siehe LogoAufloesung.zuBreit): nicht noch einmal laden
    private val breiteQuellen = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun breitMerken(url: String) { if (breiteQuellen.size < 400) breiteQuellen.add(url) }

    // FMP-Logos nur mit Zustimmung des Nutzers (Datenquellen), ab Werk aus
    private const val FMP_BILDER = "https://images.financialmodelingprep.com/symbol/"
    // Kuerzel, zu denen FMP ein fremdes oder zerstoertes Bild liefert (Stichprobe an 44 Nicht-US-Werten): nicht verwenden
    private val FMP_FALSCH = setOf("SHEL.L", "VOLV-B.ST")
    // Kuerzel mit falschem FMP-Bild, aber gleicher Aktie unter anderem Kuerzel: dessen FMP-Bild (Shell London = Shell New York)
    private val FMP_ERSATZ = mapOf("SHEL.L" to "SHEL")
    private fun istFmp(url: String) = url.startsWith(FMP_BILDER)
    private fun fmpErlaubt() = app.tryfolio.engine.Quellenwahl.erlaubt(app.tryfolio.engine.Quellenrang.Q.FMPLOGOS)
    internal fun fmpUrl(symbol: String, type: AssetType): String? = when (type) {
        AssetType.CRYPTO -> symbol.substringBefore("-").uppercase().takeIf { it.isNotBlank() }?.let { FMP_BILDER + it + "USD.png" }
        AssetType.INDEX, AssetType.COMMODITY, AssetType.CURRENCY, AssetType.BOND -> null
        else -> (FMP_ERSATZ[symbol] ?: symbol.takeIf { it !in FMP_FALSCH })?.let { FMP_BILDER + java.net.URLEncoder.encode(it, "UTF-8") + ".png" }
    }

    private fun quellen(symbol: String, info: CompanyInfo?, out: MutableList<String>) {
        val type = Symbols.typeOf(symbol)
        // Indizes: Zeichen des Index oder des Anbieters aus Commons (IndexLogos), ohne Datei die Flagge in InstrumentAvatar
        app.tryfolio.engine.IndexLogos.url(symbol)?.let { out += it }
        when (type) {
            // Krypto: keine freie Logoquelle, es bleiben die Initialen
            AssetType.CRYPTO, AssetType.INDEX, AssetType.COMMODITY, AssetType.CURRENCY, AssetType.BOND -> {}
            else -> {
                info?.logoUrl?.takeIf { it.isNotBlank() }?.let { out += it }
                // Freie Zusatzquellen (Webseite der Firma, Fondsanbieter), siehe LogoSuche
                extra[symbol]?.let { out += it }
            }
        }
        if (fmpErlaubt()) fmpUrl(symbol, type)?.let { out += it }
    }

    // Zusaetzliche freie Quellen je Wert (Symbole der Firmenseite, Logo des Fondsanbieters), von LogoSuche gefunden und gemerkt.
    // extraStand steigt mit jedem neuen Fund, damit sichtbare Logos ihre Quellen neu lesen.
    private val extra = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    var extraStand by mutableStateOf(0)
        private set
    fun ergaenzenStill(symbol: String, urls: List<String>) { extra[symbol] = urls }
    fun ergaenzen(symbol: String, urls: List<String>) {
        if (extra[symbol] == urls) return
        extra[symbol] = urls
        extraStand += 1
    }
    // sucher meldet, ob der Wert gesucht wird (nur Werte im Depot, auf der Merkliste oder mit geoeffneter Seite, nie Suchtreffer)
    @Volatile var sucher: (suspend (String, String) -> Boolean)? = null
    private val seitenGefragt = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    // Werte, deren Wertpapierseite in dieser Sitzung geoeffnet wurde: ihr Logo wird im Hintergrund gesucht
    private val geoeffnet = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun geoeffnet(symbol: String) { if (geoeffnet.size < 400) geoeffnet.add(symbol) }
    fun istGeoeffnet(symbol: String) = symbol in geoeffnet
    // Einmal je Sitzung nach freien Zusatzquellen suchen lassen (Aufruf aus der Oberflaeche, Ergebnis ueber extraStand).
    // Eine Ablehnung zaehlt nicht als gefragt: oeffnet sich spaeter die Seite, wird der Wert noch gesucht.
    suspend fun seitenSuchen(symbol: String, name: String) {
        val f = sucher ?: return
        if (symbol in seitenGefragt || seitenGefragt.size >= 400) return
        if (f(symbol, name)) seitenGefragt.add(symbol)
    }

    // Bildkante (lange Seite in Pixel) je Adresse, wie sie beim Laden oder Vorladen gemessen wurde. Damit wird eine zu kleine
    // Quelle (16-Pixel-Symbol) nicht in jeder Zeile neu geladen und verworfen.
    private val kanten = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun kanteMerken(url: String, kante: Int) {
        if (kanten.size > 4000) kanten.clear()
        kanten[url] = kante
    }

    fun kante(url: String): Int? = kanten[url]

    // Weitester Abstand des Inhalts vom Mittelpunkt (Bruchteil der Bildbreite), je Adresse einmal gemessen. Daraus folgt der
    // Massstab, damit auch breite Schriftzuege mit Rand im Kreis liegen.
    private val radien = java.util.concurrent.ConcurrentHashMap<String, Float>()
    fun radius(url: String): Float? = radien[url]
    fun radiusMerken(url: String, wert: Float) {
        if (radien.size > 4000) radien.clear()
        radien[url] = wert
    }

    // Gemessene Randfarbe (ARGB) je Adresse bei Logos mit deckendem Grund
    private val raender = java.util.concurrent.ConcurrentHashMap<String, Int>()
    fun randfarbe(url: String): Int? = raender[url]
    private val saeume = java.util.concurrent.ConcurrentHashMap<String, Float>()
    fun saum(url: String): Float? = saeume[url]
    fun saumMerken(url: String, wert: Float) {
        if (saeume.size > 4000) saeume.clear()
        saeume[url] = wert
    }

    fun randfarbeMerken(url: String, wert: Int) {
        if (raender.size > 4000) raender.clear()
        raender[url] = wert
    }

    // Fast schwarze Flaeche mit unbuntem Inhalt (weisse Schrift auf Schwarz): im dunklen Erscheinungsbild wird sie umgekehrt
    private val umkehr = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    fun umkehren(url: String): Boolean? = umkehr[url]
    fun umkehrenMerken(url: String, wert: Boolean) {
        if (umkehr.size > 4000) umkehr.clear()
        umkehr[url] = wert
    }

    // Gemerkt wird die Quelle, die gezeigt wurde. Ein schon gemerktes, groesseres Bild bleibt, damit Liste (klein) und Kopf
    // (gross) sich nicht gegenseitig die Quelle wegnehmen.
    fun remember(symbol: String, url: String) {
        val alt = resolved[symbol]
        if (alt != null && alt != url && (kanten[alt] ?: 0) > (kanten[url] ?: 0)) return
        resolved[symbol] = url
    }

    // Gespeicherte Firmendaten (Website, Wikidata-Logo) fuer alle Logos, auch in Listen.
    @Volatile var firmen: kotlinx.coroutines.flow.StateFlow<Map<String, CompanyInfo>> = kotlinx.coroutines.flow.MutableStateFlow(emptyMap())
    // Konto fuer die Bilder der Wetten in der Aktivitaetsliste (Buchungen tragen nur die Kennung der Wette)
    @Volatile var konto: kotlinx.coroutines.flow.StateFlow<app.tryfolio.data.Account>? = null

    // Setzt der App-Zustand, Parameter sind Symbol und Name.
    @Volatile var familieSuchen: ((String, String) -> Unit)? = null
    private val gefragt = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    // Einmal je Sitzung andere Notierungen derselben Aktie suchen lassen.
    fun ohneLogo(symbol: String, name: String) {
        if (Symbols.typeOf(symbol) != AssetType.STOCK || name.isBlank() || name == symbol) return
        if (gefragt.size < 200 && gefragt.add(symbol)) familieSuchen?.invoke(symbol, name)
    }

    // Logos der Listen im Voraus auf die Platte holen (seit 0.84), damit sie beim Scrollen und nach einem Neustart ohne Netz
    // da sind. Je Symbol die Quellen der Reihe nach, bis eine ein Bild liefert; hoechstens drei Abrufe zugleich.
    private val vorgeladen = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    suspend fun vorladen(eintraege: List<Pair<String, CompanyInfo?>>, hoechstens: Int = 150) {
        val offen = eintraege.filter { (s, _) -> s !in vorgeladen }.take(hoechstens)
        if (offen.isEmpty()) return
        val platz = kotlinx.coroutines.sync.Semaphore(3)
        kotlinx.coroutines.coroutineScope {
            offen.forEach { (symbol, info) ->
                launch {
                    platz.acquire()
                    try {
                        // Quellen der Reihe nach, bis eine gross genug ist; liefert keine genug, gilt die groesste brauchbare
                        val geladen = mutableListOf<Pair<String, Int?>>()
                        for (url in urlsFor(symbol, info)) {
                            if (!app.tryfolio.plattform.logoVorladen(url)) continue
                            val kante = plattenKante(url)
                            if (kante != null) kanteMerken(url, kante)
                            geladen += url to kante
                            if (kante == null || LogoAufloesung.eignung(kante, LogoAufloesung.LISTE_PIXEL) == LogoAufloesung.Eignung.GUT) break
                        }
                        LogoAufloesung.auswahl(geladen, LogoAufloesung.LISTE_PIXEL)?.let { remember(symbol, it); vorgeladen += symbol }
                    } finally { platz.release() }
                }
            }
        }
    }

    // Bildkante eines Logos aus den Bytes der Platte (nur der Kopf der Datei wird gelesen), null ohne Platte oder bei unbekanntem Format
    private suspend fun plattenKante(url: String): Int? = withContext(Dispatchers.IO) {
        LogoAblage.platte?.holen(url)?.bytes?.let { BildMasse.lesen(it) }?.let { LogoAufloesung.kante(it.first, it.second) }
    }

    // Gemerkte Familien unter ~ plus erstes Kuerzel, Wert sind die Kuerzel mit Komma. Sie liegen bei den
    // Logo-Darstellungen, weil sie nur den Logos dienen.
    fun familienLaden() {
        runCatching {
            Plattform.logoLooksLaden().forEach { (k, v) ->
                if (k.startsWith("~") && !k.startsWith("~!")) Gleichwerte.verbinden(v.split(',').filter { it.isNotBlank() }.toSet(), merken = false)
            }
        }
        LogoSuche.laden()
        Gleichwerte.ablage = { g -> runCatching { Plattform.logoLookSpeichern("~" + g.sorted().first(), g.sorted().joinToString(",")) } }
    }

    // Tag der letzten erfolglosen Suche, damit nicht jeder Start erneut sucht.
    fun gesucht(symbol: String): Long? = runCatching { Plattform.logoLooksLaden()["~!$symbol"]?.toLongOrNull() }.getOrNull()

    fun gesuchtMerken(symbol: String, tag: Long) { runCatching { Plattform.logoLookSpeichern("~!$symbol", tag.toString()) } }
}

// Logos mit eigener Hintergrundflaeche werden so weit vergroessert, dass sie die abgerundete Flaeche ausfuellen, die
// Flaeche bekommt ihre Randfarbe. Bei freistehenden Zeichen merkt background, ob das Zeichen dunkel (Weiss) oder hell ist.
data class LogoLook(val fill: Boolean, val background: Color)

// Darstellung der Logos nach den Einstellungen (AppState setzt die Werte): farbig oder schwarz-weiss, rund oder eckig,
// Trennlinien zwischen Listenzeilen an oder aus.
object LogoAnzeige {
    var farbig by mutableStateOf(true)
    var rund by mutableStateOf(true)
    var trennlinien by mutableStateOf(false)
    // Falsch: Logos mit eigener einfarbiger Flaeche bleiben, wie sie sind (Darstellung wie in 0.78).
    var hintergrundEntfernen by mutableStateOf(false)
}

// Kennfarben freistehender Zeichen: Weiss = dunkles Zeichen, ZEICHEN_HELL = fast weisses Zeichen, ZEICHEN_BUNT = farbiges Zeichen.
internal val ZEICHEN_HELL = Color(0xFF1C1C1E)
internal val ZEICHEN_BUNT = Color(0xFF808081)

// Geladenes Logo der Plattform (Android: Bitmap aus Coil, Desktop: Skia-Bild): Groesse und eine auf n mal n
// verkleinerte Kopie als ARGB-Werte, Zeile fuer Zeile.
interface LogoPixel {
    val breite: Int
    val hoehe: Int
    fun verkleinert(n: Int): IntArray?
    // Pixel in Originalgroesse oder auf hoechstens maxKante je Seite verkleinert (Seitenverhaeltnis bleibt).
    fun feld(maxKante: Int): LogoFeld?
}

class LogoFeld(val breite: Int, val hoehe: Int, val px: IntArray)

// Zwischenspeicher je Bildadresse mit Speicherbudget statt fester Eintragszahl: Die Bilder sind bis zu 384 Pixel gross, das
// am laengsten ungenutzte faellt zuerst heraus. Ein Eintrag ohne Bild (nicht berechenbar) kostet fast nichts und merkt
// sich das Ergebnis trotzdem. Zugriff nur im Hauptthread, gerechnet wird davor abseits davon.
internal class LogoLru<V : Any>(private val maxBytes: Long = 40L * 1024 * 1024, private val maxEintraege: Int = 400, private val bytes: (V) -> Long) {
    private class Eintrag<V>(val wert: V, val bytes: Long)
    private val karte = LinkedHashMap<String, Eintrag<V>>()
    private var summe = 0L

    fun holen(url: String): V? = karte.remove(url)?.also { karte[url] = it }?.wert

    fun setzen(url: String, wert: V) {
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

// Speicherbedarf eines Logo-Bildes in Byte (RGBA), ohne Bild ein kleiner Pauschalwert.
internal fun ImageBitmap?.bytes(): Long = if (this == null) 64L else width.toLong() * height * 4

// Freigestelltes Logo mit der Darstellung des freistehenden Zeichens.
// dunkleFassung: bei mehrfarbigen Zeichen mit dunklen Teilen die Fassung fuer dunkle Flaechen (dunkle Teile hell, bunte bleiben).
class FreiLogo(val bild: ImageBitmap, val look: LogoLook, val dunkleFassung: ImageBitmap? = null)

// Ergebnisse des Freistellens je Bildadresse (Speicherbudget, siehe LogoLru), das am laengsten ungenutzte faellt zuerst heraus.
// Zugriff nur im Hauptthread. Ein leeres Ergebnis heisst: nicht freistellbar.
object LogoFrei {
    private class Geprueft(val frei: FreiLogo?)
    private val speicher = LogoLru<Geprueft> { it.frei?.bild.bytes() + it.frei?.dunkleFassung.bytes() }

    fun gemerkt(url: String): FreiLogo? = speicher.holen(url)?.frei

    suspend fun holen(url: String, bild: LogoPixel): FreiLogo? {
        speicher.holen(url)?.let { return it.frei }
        val erg = withContext(Dispatchers.Default) { rechnen(bild) }
        speicher.setzen(url, Geprueft(erg))
        return erg
    }

    private fun rechnen(bild: LogoPixel): FreiLogo? {
        val feld = bild.feld(LogoFreistellen.AUFLOESUNG) ?: return null
        if (LogoFreistellen.randfarbe(feld.px, feld.breite, feld.hoehe) == null) return null
        val frei = LogoFreistellen.freistellen(feld.px, feld.breite, feld.hoehe)
        if (frei === feld.px) return null
        // Leeren Rand abschneiden, damit das Zeichen so gross wie andere Logos erscheint
        val (zu, zb, zh) = LogoFreistellen.zuschneiden(frei, feld.breite, feld.hoehe)
        val klein = LogoFreistellen.verkleinern(zu, zb, zh, 48).first
        val look = LogoLooks.freistehend(klein) ?: return null
        val img = logoBildErzeugen(LogoFeld(zb, zh, zu)) ?: return null
        val dunkle = LogoFreistellen.dunkleAufhellen(zu)?.let { logoBildErzeugen(LogoFeld(zb, zh, it)) }
        return FreiLogo(img, look, dunkle)
    }
}

// Logos mit eigener Flaeche und kleinem Zeichen darauf, auf das Zeichen zugeschnitten (LogoFreistellen.plattenRahmen),
// je Bildadresse. Ein leeres Ergebnis heisst: Bild bleibt, wie es ist. Zugriff nur im Hauptthread.
object LogoRahmen {
    private class Geprueft(val bild: ImageBitmap?)
    private val speicher = LogoLru<Geprueft> { it.bild.bytes() }

    fun gemerkt(url: String): ImageBitmap? = speicher.holen(url)?.bild
    fun geprueft(url: String): Boolean = speicher.holen(url) != null

    // Pixel des Logos, bei kleinem Zeichen schon zugeschnitten (fuer die schwarz-weisse Fassung)
    internal fun feld(bild: LogoPixel): LogoFeld? {
        val feld = bild.feld(LogoFreistellen.AUFLOESUNG) ?: return null
        val r = LogoFreistellen.plattenRahmen(feld.px, feld.breite, feld.hoehe) ?: return feld
        return LogoFeld(r.second, r.third, r.first)
    }

    suspend fun holen(url: String, bild: LogoPixel): ImageBitmap? {
        speicher.holen(url)?.let { return it.bild }
        val erg = withContext(Dispatchers.Default) {
            val feld = bild.feld(LogoFreistellen.AUFLOESUNG) ?: return@withContext null
            LogoFreistellen.plattenRahmen(feld.px, feld.breite, feld.hoehe)?.let { (px, b, h) -> logoBildErzeugen(LogoFeld(b, h, px)) }
        }
        speicher.setzen(url, Geprueft(erg))
        return erg
    }
}

// Schwarz-weisse Fassung von Logos mit eigener Flaeche je Bildadresse (Grund und Zeichen nach Abstand zur
// Flaechenfarbe), hoechstens 200, Zugriff nur im Hauptthread. Ein leeres Ergebnis heisst: nicht berechenbar.
object LogoSw {
    private class Geprueft(val bild: ImageBitmap?)
    private val speicher = LogoLru<Geprueft> { it.bild.bytes() }

    fun gemerkt(url: String): ImageBitmap? = speicher.holen(url)?.bild

    suspend fun holen(url: String, bild: LogoPixel): ImageBitmap? {
        speicher.holen(url)?.let { return it.bild }
        val erg = withContext(Dispatchers.Default) {
            val feld = LogoRahmen.feld(bild) ?: return@withContext null
            // Ohne einheitlichen Rand (Verlauf, zweifarbiger Rand) trifft keine Flaechenfarbe: Zeichen nach Helligkeitsgruppen
            val rand = LogoFreistellen.randfarbe(feld.px, feld.breite, feld.hoehe)
            val sw = if (rand != null) LogoFreistellen.schwarzWeiss(feld.px, rand) else LogoFreistellen.schwarzWeissNachHelligkeit(feld.px)
            logoBildErzeugen(LogoFeld(feld.breite, feld.hoehe, sw))
        }
        speicher.setzen(url, Geprueft(erg))
        return erg
    }
}

// Schwarz-weiss ohne Hintergrund: nur das Zeichen als Maske je Bildadresse, hoechstens 200, Zugriff im Hauptthread.
// Ein leeres Ergebnis heisst: nichts Brauchbares uebrig, dann bleibt die schwarz-weisse Fassung mit Flaeche.
object LogoTinte {
    private class Geprueft(val bild: ImageBitmap?)
    private val speicher = LogoLru<Geprueft> { it.bild.bytes() }

    fun gemerkt(url: String): ImageBitmap? = speicher.holen(url)?.bild

    suspend fun holen(url: String, bild: LogoPixel, look: LogoLook?): ImageBitmap? {
        speicher.holen(url)?.let { return it.bild }
        val erg = withContext(Dispatchers.Default) { tinteFeld(bild, look)?.let { logoBildErzeugen(it) } }
        speicher.setzen(url, Geprueft(erg))
        return erg
    }
}

// Schwarz-weisse Fassungen einfacher Symbole aus fremden Quellen (Prognosemaerkte, Copytrading) je Bildadresse,
// hoechstens 200, Zugriff im Hauptthread. Ein leeres Ergebnis heisst: Foto, Flagge oder sonst kein einfaches Symbol.
object LogoSymbol {
    // sw: Bild mit Grund (hell: weisser Grund), maske: nur das Zeichen zum Einfaerben
    class Fassung(val sw: ImageBitmap, val hell: Boolean, val maske: ImageBitmap?)
    private class Geprueft(val f: Fassung?)
    private val speicher = LogoLru<Geprueft> { it.f?.let { f -> f.sw.bytes() + f.maske.bytes() } ?: 64L }

    fun gemerkt(url: String): Fassung? = speicher.holen(url)?.f

    // immer: sicher ein Logo (Kennzeichen der Quelle), ohne Pruefung auf Foto oder Flagge
    suspend fun holen(url: String, bild: LogoPixel, immer: Boolean): Fassung? {
        speicher.holen(url)?.let { return it.f }
        val erg = withContext(Dispatchers.Default) { symbolRechnen(bild, immer) }
        speicher.setzen(url, Geprueft(erg))
        return erg
    }

    private fun symbolRechnen(bild: LogoPixel, immer: Boolean): Fassung? {
        val feld = bild.feld(LogoFreistellen.AUFLOESUNG) ?: return null
        if (!immer && !LogoFreistellen.einfachesSymbol(feld.px, feld.breite, feld.hoehe)) return null
        // Weich auslaufender Rand faellt weg, Grund ist die Flaeche (bei durchsichtigem Rand null)
        val t = LogoFreistellen.symbolTeile(feld.px, feld.breite, feld.hoehe)
        // Durchsichtiger Grund: auf Weiss gelegt
        val px = if (t.grund != null) t.px else IntArray(t.px.size) { i ->
            val p = t.px[i]
            val a = (p ushr 24) and 0xFF
            fun k(v: Int) = (v * a + 255 * (255 - a)) / 255
            (0xFF shl 24) or (k((p shr 16) and 0xFF) shl 16) or (k((p shr 8) and 0xFF) shl 8) or k(p and 0xFF)
        }
        val grund = t.grund ?: -1
        val swPx = LogoFreistellen.schwarzWeiss(px, grund)
        val sw = logoBildErzeugen(LogoFeld(t.breite, t.hoehe, swPx)) ?: return null
        // Nur das Zeichen: die kleinere der beiden Helligkeitsgruppen (auch bei Kacheln mit Verlauf)
        val m = LogoFreistellen.zeichenNachHelligkeit(t.px)
        val maske = if (m.none { (it ushr 24) > 24 }) null
            else LogoFreistellen.zuschneiden(m, t.breite, t.hoehe).let { (zu, zb, zh) -> logoBildErzeugen(LogoFeld(zb, zh, zu)) }
        return Fassung(sw, LogoFreistellen.grundHell(grund), maske)
    }
}

// Bild aus fremder Quelle in einer Kachel. Fotos, Flaggen und Bilder mit Verlauf bleiben immer im Original. Nur einfache
// Symbole (etwa Parteizeichen) folgen Schwarz-weiss: mit Hintergrund schwarz-weiss, ohne Hintergrund nur das Zeichen.
@Composable
internal fun SymbolBild(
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
    // Vorfuehrung: neutrale Flaeche ohne Bild
    if (Vorfuehrung.aktiv) {
        Box(Modifier.size(groesse).clip(form).background(grund))
        return
    }
    val farbig = LogoAnzeige.farbig
    var fassung by remember(url, farbig) { mutableStateOf(if (!farbig) LogoSymbol.gemerkt(url) else null) }
    val scope = rememberCoroutineScope()
    val f = fassung
    if (f != null && LogoAnzeige.hintergrundEntfernen && f.maske != null) {
        Box(Modifier.size(groesse), contentAlignment = Alignment.Center) {
            Image(f.maske, name, Modifier.size(groesse * LogoDarstellung.zeichenAnteil(LogoAnzeige.rund, false)), contentScale = ContentScale.Fit,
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
        else LogoBild(
            url = url,
            contentDescription = name,
            modifier = bildModifier,
            contentScale = contentScale,
            onSuccess = { bild -> if (!farbig && bild != null) scope.launch { LogoSymbol.holen(url, bild, immerSymbol)?.let { fassung = it } } },
            onError = onError,
        )
    }
}

// Maske des Zeichens ohne jeden Hintergrund, auf den Inhalt zugeschnitten. Bei eigener Flaeche ist die Randfarbe der
// Grund (ohne einheitlichen Rand die gemittelte Flaechenfarbe), sonst entscheidet LogoFreistellen.tinteMaske selbst.
internal fun tinteFeld(bild: LogoPixel, look: LogoLook?): LogoFeld? {
    val feld = bild.feld(LogoFreistellen.AUFLOESUNG) ?: return null
    // Deckender, einheitlicher Rand heisst eigene Flaeche, auch wenn die gemerkte Darstellung noch etwas anderes sagt
    val rand = LogoFreistellen.randfarbe(feld.px, feld.breite, feld.hoehe)
    // Eigene Flaeche ohne einheitlichen Rand (Verlauf, zweifarbiger Rand): das Zeichen ist die kleinere Helligkeitsgruppe
    val maske = if (look?.fill == true && rand == null) LogoFreistellen.zeichenNachHelligkeit(feld.px)
        else LogoFreistellen.tinteMaske(feld.px, feld.breite, feld.hoehe, rand)
    // Ergibt die Maske fast nichts (ein einfarbiges Vollzeichen faellt als Platte weg), zaehlt die Deckkraft des Bildes selbst:
    // ein Zeichen auf durchsichtigem Grund steht dann als helles Zeichen. Ein deckendes Bild ohne Durchsicht bleibt ohne Maske.
    var m = maske
    if (LogoAufloesung.sichtbarerAnteil(m) < LogoAufloesung.MASKE_MIN) {
        val roh = IntArray(feld.px.size) { (feld.px[it] and (0xFF shl 24)) or 0xFFFFFF }
        val a = LogoAufloesung.sichtbarerAnteil(roh)
        if (a < LogoAufloesung.MASKE_MIN || a > 0.9f) return null
        m = roh
    }
    val (zu, zb, zh) = LogoFreistellen.zuschneiden(m, feld.breite, feld.hoehe)
    return LogoFeld(zb, zh, zu)
}

object LogoLooks {
    val looks = mutableStateMapOf<String, LogoLook>()
    // Quelle (Bildadresse), aus der die Darstellung des Symbols in dieser Sitzung berechnet wurde
    val quelle = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile private var geladen = false

    // Gemerkte Darstellungen laden, damit Logos schon beim ersten Bild richtig sitzen.
    fun ensure() {
        if (geladen) return
        geladen = true
        Plattform.logoLooksLaden().forEach { (symbol, s) ->
            if (symbol.startsWith("~")) return@forEach
            val parts = s.split('|')
            if (parts.size == 2) parts[1].toLongOrNull(16)?.let { looks[symbol] = LogoLook(parts[0] == "F", Color(it.toInt())) }
        }
    }

    fun store(symbol: String, look: LogoLook) {
        if (looks[symbol] == look) return
        looks[symbol] = look
        Plattform.logoLookSpeichern(symbol, (if (look.fill) "F" else "M") + "|" + Integer.toHexString(look.background.toArgbInt()))
    }

    private fun Color.toArgbInt(): Int =
        ((alpha * 255).toInt() shl 24) or ((red * 255).toInt() shl 16) or ((green * 255).toInt() shl 8) or (blue * 255).toInt()

    // Rand deckend und einheitlich heisst eigene Flaeche, sonst freistehendes Zeichen.
    fun analyze(bild: LogoPixel?): LogoLook? {
        if (bild == null || bild.breite < 8 || bild.hoehe < 8) return null
        val n = 48
        val small = bild.verkleinert(n) ?: return null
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
        return freistehend(small)
    }

    // Freistehendes Zeichen: helle Flaeche fuer dunkle oder bunte Zeichen, dunkle fuer helle
    // Als hell gilt nur ein fast weisses, unbuntes Zeichen. Bunte Zeichen (gruen, orange) bleiben, wie sie sind.
    fun freistehend(small: IntArray): LogoLook? {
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
        // Ein Zeichen mit grossem weissem Teil (weisses a mit orangem Bogen) braucht die dunkle Flaeche, sonst verschwindet das Weiss
        val hell = (lum / count >= 0.75 && saett / count < 0.2) || weiss >= count * 0.3
        val dunkel = lum / count < 0.3
        return LogoLook(false, if (hell) ZEICHEN_HELL else if (dunkel) Color.White else ZEICHEN_BUNT)
    }
}

// Markenfarbe je Symbol aus dem geladenen Logo, fuer die Akzente im Derivate-Blatt.
object LogoColors {
    val colors = mutableStateMapOf<String, Color>()

    // Haeufigste kraeftige Farbe: Pixel mit wenig Saettigung oder Deckkraft auslassen, Farben grob quantisieren
    // und die groesste Gruppe mitteln.
    fun dominant(bild: LogoPixel?): Color? {
        if (bild == null || bild.breite == 0 || bild.hoehe == 0) return null
        val n = 32
        val small = bild.verkleinert(n) ?: return null
        val bins = HashMap<Int, IntArray>()   // key zu count, rSum, gSum, bSum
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

// Grund schwarz-weisser Logos mit eigener Flaeche: weiss bei heller Flaeche, sonst schwarz (wie LogoFreistellen.schwarzWeiss)
private fun swGrund(c: Color): Color =
    if (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue >= 0.6f) Color.White else Color.Black

// Farbe einer Flaeche nach derselben Regel wie tintenMatrix
private fun tinteFarbe(c: Color, dunkel: Boolean): Color {
    val l = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
    val v = (1f - 8f * (0.97f - l)).coerceIn(0f, 1f)
    val w = if (dunkel) 1f - v else v
    return Color(w, w, w)
}

private fun grau(c: Color): Color {
    val l = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
    return Color(l, l, l)
}

// Laedt die Quellen der Reihe nach und zeigt zuletzt das Buchstabenfeld. Nebenbei wird die Markenfarbe bestimmt.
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
    // Nur Eintraege dieses Symbols beobachten, sonst baut sich beim Aktualisieren anderer Firmen jede sichtbare Zeile neu auf
    val firmaAusListe by remember(symbol, info != null) {
        if (info != null) flowOf(null) else Logos.firmen.map { it[symbol] }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = startFirma(symbol, info))
    val familie by remember(symbol) {
        Gleichwerte.familien.map { it[symbol].orEmpty() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = startFamilie(symbol))
    val firma = info ?: firmaAusListe
    val extraStand = Logos.extraStand
    val urls = remember(symbol, name, firma?.logoUrl, firma?.website, familie, extraStand) { if (LogoDarstellung.logoPasst(symbol, name)) Logos.urlsFor(symbol, firma, familie) else emptyList() }
    // Zu kleine Quellen (zum Beispiel ein 16-Pixel-Symbol) werden nicht hochgezogen: es folgt die naechste Quelle, am Ende die
    // groesste brauchbare, sonst das Buchstabenfeld. gesehen: Bildkante je Quellen-Nummer der zu kleinen Quellen.
    val noetig = LogoAufloesung.noetigePixel(size, LocalDensity.current.density)
    val gesehen = remember(symbol, urls, noetig) {
        mutableStateMapOf<Int, Int>().also { m ->
            urls.forEachIndexed { i, u -> Logos.kante(u)?.let { k -> if (LogoAufloesung.eignung(k, noetig) != LogoAufloesung.Eignung.GUT) m[i] = k } }
        }
    }
    var index by remember(symbol, urls) { mutableStateOf(urls.indices.firstOrNull { it !in gesehen } ?: 0) }
    var failed by remember(symbol, urls) { mutableStateOf(false) }
    var fest by remember(symbol, urls) { mutableStateOf(-1) }

    if (urls.isEmpty() || failed || index > urls.lastIndex || Vorfuehrung.aktiv) {
        // Vielleicht hat eine andere Notierung derselben Aktie ein Logo
        androidx.compose.runtime.LaunchedEffect(symbol) {
            if (!Vorfuehrung.aktiv) {
                Logos.ohneLogo(symbol, name)
                Logos.seitenSuchen(symbol, name)
            }
        }
        InstrumentAvatar(symbol, name, size, farbig = farbig, rund = rund)
        return
    }

    LogoLooks.ensure()
    val url = urls[index]
    // Naechste Quelle; nach der letzten die groesste zu kleine, wenn sie als Notloesung taugt, sonst Buchstabenfeld
    fun weiter() {
        if (index < urls.lastIndex) { index += 1; return }
        val wahl = LogoAufloesung.auswahl(gesehen.entries.sortedBy { it.key }.map { urls[it.key] to it.value }, noetig)
        val i = wahl?.let { urls.indexOf(it) } ?: -1
        if (i >= 0) { fest = i; index = i } else failed = true
    }
    var angenommen by remember(url, fest, noetig) {
        mutableStateOf(fest == index || Logos.kante(url)?.let { LogoAufloesung.eignung(it, noetig) == LogoAufloesung.Eignung.GUT } == true)
    }
    // Wahr, wenn das geladene Bild gross genug ist (oder als beste Notloesung gewaehlt wurde); sonst geht es zur naechsten Quelle
    fun pruefen(bild: LogoPixel?): Boolean {
        val kante = bild?.let { LogoAufloesung.kante(it.breite, it.hoehe) } ?: return true
        // Index mit einer sehr breiten Wortmarke (ab 3:1): in der Kachel waere sie winzig, es folgt die Flagge oder das Globus-Zeichen
        if (bild != null && app.tryfolio.engine.IndexLogos.kennt(symbol) && LogoAufloesung.zuBreit(bild.breite, bild.hoehe)) {
            Logos.breitMerken(url)
            failed = true
            return false
        }
        Logos.kanteMerken(url, kante)
        if (fest == index || LogoAufloesung.eignung(kante, noetig) == LogoAufloesung.Eignung.GUT) { angenommen = true; return true }
        gesehen[index] = kante
        weiter()
        return false
    }
    // Freigestelltes Bild (nur bei Hintergrund entfernen): sofort aus dem Zwischenspeicher, sonst nach der Rechnung
    var frei by remember(url, ohneHintergrund) { mutableStateOf(if (ohneHintergrund) LogoFrei.gemerkt(url) else null) }
    // Schwarz-weisse Fassung bei Logos mit eigener Flaeche (nur ohne Farbe)
    var swBild by remember(url, farbig) { mutableStateOf(if (!farbig) LogoSw.gemerkt(url) else null) }
    // Eigene Flaeche mit kleinem Zeichen: auf das Zeichen zugeschnitten
    var rahmen by remember(url) { mutableStateOf(LogoRahmen.gemerkt(url)) }
    val scope = rememberCoroutineScope()
    val dunkel = MaterialTheme.colorScheme.background.luminance() < 0.5f
    // Pixel-Analyse (Skalieren + Farbauswertung) abseits des Hauptthreads und nur, wenn fuer das Symbol noch nichts gemerkt ist
    suspend fun analysieren(bild: LogoPixel?): LogoLook? {
        var look = LogoLooks.looks[symbol]
        // Die gemerkte Darstellung gehoert zur Quelle, aus der sie berechnet wurde. Kommt das Logo jetzt von einer anderen
        // Quelle (zum Beispiel nach dem Wechsel von einem 16-Pixel-Symbol zu einem grossen Bild), wird neu gerechnet.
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

    // Schwarz-weiss ohne Hintergrund: nur das Zeichen, schwarz (im dunklen Modus weiss), ohne Flaeche oder Plaettchen
    val nurZeichen = ohneHintergrund && !farbig
    var maske by remember(url, nurZeichen) { mutableStateOf(if (nurZeichen) LogoTinte.gemerkt(url) else null) }
    var maskeFehlt by remember(url, nurZeichen) { mutableStateOf(false) }
    if (nurZeichen && !maskeFehlt) {
        val zm = Modifier.size((size * LogoDarstellung.zeichenAnteil(rund, false)).dp)
        Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
            val m = maske
            if (m != null) {
                Image(m, name, zm, contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(if (dunkel) Color.White else Color.Black), filterQuality = FilterQuality.High)
            } else LogoBild(
                url = url,
                contentDescription = name,
                // unsichtbar laden, bis die Maske gerechnet ist
                modifier = zm.graphicsLayer { alpha = 0f },
                contentScale = ContentScale.Fit,
                onSuccess = { bild ->
                    if (!pruefen(bild)) return@LogoBild
                    onBild?.invoke(bild)
                    Logos.remember(symbol, url)
                    if (bild == null) maskeFehlt = true
                    else scope.launch {
                        val l = analysieren(bild)
                        LogoTinte.holen(url, bild, l).let { if (it != null) maske = it else maskeFehlt = true }
                    }
                },
                onError = { weiter() },
            )
        }
        return
    }

    var radius by remember(url) { mutableStateOf(Logos.radius(url)) }
    var umkehren by remember(url) { mutableStateOf(Logos.umkehren(url) == true) }
    var randfarbe by remember(url) { mutableStateOf(Logos.randfarbe(url)) }
    var saum by remember(url) { mutableStateOf(Logos.saum(url) ?: 0f) }
    val vergroesserung = LogoAufloesung.massstab(radius, 1f, LogoDarstellung.FLAECHE_VERGROESSERUNG)
    val look = (if (ohneHintergrund) frei?.look else null) ?: LogoLooks.looks[symbol]
    val eigeneFlaeche = look != null && look.fill
    val form = RoundedCornerShape((size * LogoDarstellung.eckenAnteil(rund)).dp)
    val flaeche: Color?
    val faerbung: Color?
    val graustufen: Boolean
    val zeichenAnteil: Float
    if (!ohneHintergrund) {
        // Behalten: Darstellung wie in 0.78. Immer eine Flaeche (Randfarbe, bei freistehenden Zeichen hell oder dunkel),
        // Logos mit eigener Flaeche fuellen sie aus, freistehende Zeichen sitzen mit 0.68 darauf.
        val grund = look?.background?.let { if (it == ZEICHEN_BUNT) Color.White else it } ?: MaterialTheme.colorScheme.surfaceContainerHigh
        graustufen = !farbig
        flaeche = if (!graustufen) grund else if (look == null) grau(grund) else if (look.fill) swGrund(grund) else tinteFarbe(grund, false)
        // Helles Zeichen auf dunklem Plaettchen: in Schwarz-weiss als ganze Form weiss
        faerbung = if (!farbig && look != null && !look.fill && look.background == ZEICHEN_HELL) Color.White else null
        zeichenAnteil = LogoDarstellung.ZEICHEN_AUF_FLAECHE
    } else {
        // Entfernen: Zeichen ohne eigene Flaeche stehen frei auf der Seite. Nur ein dunkles Zeichen im dunklen Modus
        // bekommt eine dezente helle Flaeche; ein helles Zeichen im hellen Modus wird dunkel eingefaerbt.
        val freistehend = look != null && !look.fill
        val art = LogoDarstellung.art(farbig, eigeneFlaeche, freistehend)
        val zeichenDunkel = freistehend && look!!.background == Color.White
        val zeichenHell = freistehend && look!!.background == ZEICHEN_HELL
        // Schwarz-weiss ohne Hintergrund: Graustufen, damit Aussparungen im Zeichen erhalten bleiben. Ganz eingefaerbt wird
        // nur ein Zeichen, das sonst auf dem Grund verschwinden wuerde (hell auf hell, dunkel auf dunkel).
        graustufen = art == LogoDarstellung.Art.GRAUSTUFEN || art == LogoDarstellung.Art.EINFARBIG
        flaeche = when {
            look != null && look.fill -> if (!farbig) swGrund(look.background) else look.background
            else -> null
        }
        faerbung = when {
            zeichenHell && (!dunkel || !farbig) -> MaterialTheme.colorScheme.onSurface
            // Ohne Hintergrund: ein dunkles Zeichen wird im dunklen Modus hell eingefaerbt statt hinterlegt
            zeichenDunkel && dunkel -> MaterialTheme.colorScheme.onSurface
            // Zeichen, dessen Hauptfarbe auf dem Grund verschwände (dunkel auf dunkel, hell auf hell), nimmt die Schriftfarbe (916)
            freistehend && flaeche == null -> LogoColors.colors[symbol]?.let { d ->
                val l = d.luminance()
                if ((dunkel && l < 0.2f) || (!dunkel && l > 0.85f)) MaterialTheme.colorScheme.onSurface else null
            }
            else -> null
        }
        zeichenAnteil = LogoDarstellung.zeichenAnteil(rund, flaeche != null)
    }
    // Schwarz-weiss: alle Logos werden Tinte. Farbige Teile schwarz, helle Aussparungen bleiben hell. Nur freistehende
    // Zeichen ohne Hintergrund im dunklen Modus umgekehrt (weiss), Plaettchen und eigene Flaechen bleiben schwarz-weiss.
    val tinte = !farbig && look?.fill != true
    val tinteUmgekehrt = ohneHintergrund && dunkel && look?.fill != true
    // Dunkle Flaeche, dunkles mehrfarbiges Zeichen: dunkle Teile hell, bunte Teile bleiben, statt alles einfarbig zu faerben
    val aufgehellt = ohneHintergrund && dunkel && faerbung != null && frei?.dunkleFassung != null
    // Fast schwarze Flaeche mit weisser Schrift: im dunklen Modus helle Flaeche mit dunklem Zeichen, sonst unsichtbarer Kreis
    val invertiert = umkehren && dunkel && farbig && !ohneHintergrund && eigeneFlaeche
    // Deckender Grund bis an den Bildrand (nicht weiss): Randsaum abschneiden und den Kreis mit der gemessenen Randfarbe fuellen,
    // damit das verkleinerte Bild nahtlos im Kreis liegt
    val nahtlos: Color? = randfarbe?.let { Color(it) }?.takeIf { eigeneFlaeche && farbig && !ohneHintergrund && !invertiert && it.luminance() < 0.9f }
    val bildFilter: Modifier = when {
        invertiert -> Modifier.graphicsLayer {
            colorFilter = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)))
            compositingStrategy = CompositingStrategy.Offscreen
        }
        aufgehellt -> Modifier
        faerbung != null -> Modifier.graphicsLayer { colorFilter = ColorFilter.tint(faerbung); compositingStrategy = CompositingStrategy.Offscreen }
        tinte -> Modifier.graphicsLayer {
            colorFilter = ColorFilter.colorMatrix(tintenMatrix(tinteUmgekehrt)); compositingStrategy = CompositingStrategy.Offscreen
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
        // Leicht vergroessert, damit keine Ecken bleiben. Freistehende Zeichen sitzen mit Rand in der Mitte.
        val bildModifier = (if (eigeneFlaeche) Modifier.fillMaxSize().graphicsLayer { scaleX = vergroesserung; scaleY = vergroesserung }
                .then(if (nahtlos != null) Modifier.drawWithContent {
                    val b = this@drawWithContent.size.width
                    val h = this@drawWithContent.size.height
                    val d = b * saum
                    clipRect(d, d, b - d, h - d) { this@drawWithContent.drawContent() }
                } else Modifier)
            else {
                // Freistehendes Zeichen: breite Schriftzuege schrumpfen, bis der Inhalt mit Rand im Kreis liegt
                val frei = LogoAufloesung.massstab(radius, zeichenAnteil, 1f)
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
        } else LogoBild(
            url = url,
            contentDescription = name,
            // Unsichtbar, bis die Aufloesung geprueft ist (ein zu kleines Bild blitzt nie auf)
            modifier = if (angenommen) bildModifier else bildModifier.graphicsLayer { alpha = 0f },
            contentScale = if (eigeneFlaeche) ContentScale.Crop else ContentScale.Fit,
            onSuccess = { bild ->
                if (!pruefen(bild)) return@LogoBild
                onBild?.invoke(bild)
                Logos.remember(symbol, url)
                if (bild != null) {
                    val lookBekannt = LogoLooks.looks[symbol]
                    val brauchtArbeit = lookBekannt == null || LogoLooks.quelle[symbol] != url || !LogoColors.colors.containsKey(symbol) ||
                        (ohneHintergrund && lookBekannt.fill) || (!farbig && lookBekannt.fill) ||
                        (lookBekannt.fill && !LogoRahmen.geprueft(url)) || Logos.radius(url) == null || Logos.umkehren(url) == null || (lookBekannt.fill && Logos.randfarbe(url) == null)
                    if (brauchtArbeit) scope.launch {
                        val l = analysieren(bild)
                        if (l != null && Logos.radius(url) == null) {
                            val r = withContext(Dispatchers.Default) { bild.verkleinert(48)?.let { LogoAufloesung.inhaltsRadius(it, 48, if (l.fill) l.background.toArgb() else null) } }
                            if (r != null) { Logos.radiusMerken(url, r); radius = r }
                        }
                        if (l?.fill == true && Logos.randfarbe(url) == null) {
                            val vor = withContext(Dispatchers.Default) { bild.verkleinert(48) }
                            val rf = vor?.let { LogoAufloesung.randfarbe(it, 48) }
                            if (rf != null) {
                                val sa = LogoAufloesung.saumFuer(vor, 48, rf)
                                Logos.saumMerken(url, sa); Logos.randfarbeMerken(url, rf); saum = sa; randfarbe = rf
                            }
                        }
                        if (l != null && Logos.umkehren(url) == null) {
                            val u = l.fill && withContext(Dispatchers.Default) {
                                val g = l.background.toArgb()
                                LogoAufloesung.fastSchwarz(g) && bild.verkleinert(48)?.let { LogoAufloesung.inhaltUnbunt(it, 48, g) } == true
                            }
                            Logos.umkehrenMerken(url, u); umkehren = u
                        }
                        if (l?.fill == true && !ohneHintergrund) LogoRahmen.holen(url, bild)?.let { rahmen = it }
                        if (ohneHintergrund && l?.fill == true) {
                            LogoFrei.holen(url, bild)?.let { frei = it }
                        }
                        if (!farbig && l?.fill == true) {
                            LogoSw.holen(url, bild)?.let { swBild = it }
                        }
                    }
                }
            },
            onError = { weiter() },
        )
    }
}

// Logo mit den Stammdaten aus dem Zustand (ISIN, Wikidata-Logo).
@Composable
fun InstrumentLogo(state: AppState, symbol: String, name: String, size: Int = 36) {
    val firma by remember(state, symbol) {
        state.companies.map { it[symbol] }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = startStamm(state, symbol))
    InstrumentLogo(symbol, name, size, firma)
}

// Helligkeit steil auf Schwarz oder Weiss: alles unter fast Weiss wird Tinte, Weiss bleibt Grund (hell = 1 - 8 * (0.97 - L)).
// Im dunklen Modus umgekehrt. Deckkraft bleibt, damit Kanten weich sind.
internal fun tintenMatrix(dunkel: Boolean): ColorMatrix {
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

// Warme Toenung fuer farbige Logos im Sepia-Modus (volle Sepia-Matrix).
internal fun sepiaMatrix(staerke: Float = 1f): ColorMatrix {
    val a = staerke.coerceIn(0f, 1f); val o = 1f - a
    return ColorMatrix(floatArrayOf(
        o + a * 0.393f, a * 0.769f, a * 0.189f, 0f, 0f,
        a * 0.349f, o + a * 0.686f, a * 0.168f, 0f, 0f,
        a * 0.272f, a * 0.534f, o + a * 0.131f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    ))
}

// Startwerte der Beobachtung; das Auslesen von .value geschieht hier ausserhalb der Komposition
private fun startFirma(symbol: String, info: Any?) = if (info != null) null else Logos.firmen.value[symbol]
private fun startFamilie(symbol: String) = Gleichwerte.familien.value[symbol].orEmpty()
private fun startStamm(state: AppState, symbol: String) = state.companies.value[symbol]
