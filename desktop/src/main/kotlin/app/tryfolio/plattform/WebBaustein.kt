package app.tryfolio.plattform

import app.tryfolio.engine.WissenQuellen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.friwi.jcefmaven.CefAppBuilder
import me.friwi.jcefmaven.EnumProgress
import org.cef.CefApp
import org.cef.CefClient
import org.cef.CefSettings
import org.cef.browser.CefBrowser
import org.cef.handler.CefDisplayHandlerAdapter
import java.awt.BorderLayout
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.swing.JFrame
import javax.swing.WindowConstants

// Embedded browser for MarketWatch articles and the financial knowledge section on the computer. On the computer there is no web view
// as on Android, so the app downloads Chromium once on demand (JCEF via jcefmaven, version 152) from Maven
// Central into its data folder.
// A MarketWatch article opens as the original page in a visible window (openArticle); what the page shows
// there is seen and operated by the person themselves. Once the page is loaded, „Nur Text anzeigen“ (show text only) reads the visible
// text from this page on tap (articleParagraphs), without a new fetch.
// In the financial knowledge window the page reports tapped sources via the console (wissenQuelle).
object WebBaustein {

    // Maven Central only (no further mirrors); the file comes as jcefmaven publishes it.
    private const val SPIEGEL = "https://repo.maven.apache.org/maven2/me/friwi/jcef-natives-{platform}/{tag}/jcef-natives-{platform}-{tag}.jar"

    private val ordner: File get() = File(Plattform.daten, "browser")

    // About this much the app downloads the first time (megabytes, depending on the system).
    val groesseMb: Int
        get() {
            val os = System.getProperty("os.name").orEmpty()
            return if (os.startsWith("Windows")) 170 else if (os.startsWith("Mac")) 140 else 150
        }

    // Hosts on the network to which the embedded browser may navigate (MarketWatch and the hosts of its
    // confirmation page). The financial knowledge section runs via the app's local server (local).
    private val ERLAUBT = listOf("marketwatch.com", "captcha-delivery.com", "datadome.co")

    private fun host(link: String): String? = runCatching { java.net.URI(link.trim()).host?.lowercase() }.getOrNull()

    private fun allowed(link: String): Boolean {
        if (!link.startsWith("https://", ignoreCase = true)) return false
        val h = host(link) ?: return false
        return ERLAUBT.any { h == it || h.endsWith(".$it") }
    }

    // Financial knowledge from the app's web server, only on 127.0.0.1 (window since 5.93).
    private fun localTagName(link: String): Boolean = runCatching {
        val u = java.net.URI(link.trim())
        u.scheme == "http" && u.host == "127.0.0.1" && u.port == Finanzwissen.port && u.path.orEmpty().startsWith("/finanzwissen/")
    }.getOrDefault(false)

    // MarketWatch articles, which on the computer open in the window of the embedded browser.
    fun isNeeded(link: String): Boolean =
        allowed(link) && host(link)?.let { it == "marketwatch.com" || it.endsWith(".marketwatch.com") } == true

    val installiert: Boolean get() = File(ordner, "install.lock").isFile

    private fun cefBuilder(fortschritt: ((Float) -> Unit)? = null) = CefAppBuilder().apply {
        setInstallDir(ordner)
        setMirrors(listOf(SPIEGEL))
        // Drawing into the area of the app window (offscreen, see openBrowserWindow) and without sound; own storage for
        // cookies as in a browser
        cefSettings.windowless_rendering_enabled = true
        cefSettings.log_severity = CefSettings.LogSeverity.LOGSEVERITY_DISABLE
        cefSettings.root_cache_path = File(ordner, "profil").absolutePath
        cefSettings.cache_path = File(ordner, "profil/standard").absolutePath
        addJcefArgs("--mute-audio", "--autoplay-policy=user-gesture-required")
        if (fortschritt != null) {
            setProgressHandler { stufe, prozent ->
                if (stufe == EnumProgress.DOWNLOADING && prozent >= 0) fortschritt((prozent / 100f).coerceIn(0f, 1f))
                if (stufe == EnumProgress.EXTRACTING || stufe == EnumProgress.INSTALL) fortschritt(1f)
            }
        }
    }

    // Download and unpack Chromium; fortschritt from 0 to 1. States whether it worked.
    suspend fun installIt(fortschritt: (Float) -> Unit): Boolean = withContext(Dispatchers.IO) {
        runCatching { cefBuilder(fortschritt).install(); installiert }.getOrDefault(false)
    }

    private var app: CefApp? = null
    private var client: CefClient? = null

    // Last message per identifier: paragraphs of the page.
    private val meldungen = ConcurrentHashMap<String, List<String>>()

    // Receiver for tapped sources in the financial knowledge window (link, title); without a receiver the default browser opens.
    @Volatile var wissenQuelle: ((String, String) -> Unit)? = null

    @Synchronized
    private fun client(): CefClient {
        client?.let { return it }
        val a = cefBuilder().build()
        val c = a.createClient()
        c.addDisplayHandler(object : CefDisplayHandlerAdapter() {
            override fun onConsoleMessage(browser: CefBrowser?, level: CefSettings.LogSeverity?, message: String?, source: String?, line: Int): Boolean {
                val m = message ?: return false
                if (DIAGNOSE) System.err.println("[WebBaustein] " + m.take(400))
                if (m.startsWith(QUELLE)) {
                    if (browser != null && browser === wissen?.second) {
                        val o = runCatching { Json.parseToJsonElement(m.removePrefix(QUELLE)) as JsonObject }.getOrNull()
                        val u = (o?.get("u") as? JsonPrimitive)?.content
                        val t = (o?.get("t") as? JsonPrimitive)?.content
                        val link = WissenQuellen.addressFrom(u)
                        if (link != null) {
                            val ziel = wissenQuelle
                            if (ziel != null) javax.swing.SwingUtilities.invokeLater { ziel(link, WissenQuellen.titleOf(t)) } else Thread { Browser.openResource(link) }.start()
                        }
                    }
                    return true
                }
                val i = m.indexOf(':')
                if (!m.startsWith(KENNUNG) || i < 0) return false
                runCatching {
                    val o = Json.parseToJsonElement(m.substring(i + 1)) as JsonObject
                    val p = (o["p"] as JsonArray).mapNotNull { (it as? JsonPrimitive)?.content }
                    meldungen[m.substring(0, i)] = p
                }
                return true
            }
        })
        // Loading state of the article window for artikelGeladen
        c.addLoadHandler(object : org.cef.handler.CefLoadHandlerAdapter() {
            override fun onLoadingStateChange(browser: CefBrowser?, isLoading: Boolean, canGoBack: Boolean, canGoForward: Boolean) {
                // The financial knowledge window does not count; while artikel is not yet set, the message applies to the
                // article window that is just being created.
                if (browser == null || browser === wissen?.second) return
                if (artikel == null || browser === artikel?.second) artikelLaedt = isLoading
            }
        })
        // Only the allowed pages: no navigation elsewhere, no new windows, no downloads. A click on
        // a link to another page opens it in the default browser.
        c.addRequestHandler(object : org.cef.handler.CefRequestHandlerAdapter() {
            override fun onBeforeBrowse(browser: CefBrowser?, frame: org.cef.browser.CefFrame?, request: org.cef.network.CefRequest?, userGesture: Boolean, isRedirect: Boolean): Boolean {
                val url = request?.url ?: return true
                if (frame?.isMain != true) return !(url.startsWith("https://", true) || url.startsWith("about:", true) || localTagName(url))
                if (allowed(url) || localTagName(url)) return false
                if (userGesture && url.startsWith("https://", true)) Thread { Browser.openResource(url) }.start()
                return true
            }
        })
        c.addLifeSpanHandler(object : org.cef.handler.CefLifeSpanHandlerAdapter() {
            // Links with a new window (target="_blank", such as YouTube in the financial knowledge section) open in the default browser
            override fun onBeforePopup(browser: CefBrowser?, frame: org.cef.browser.CefFrame?, targetUrl: String?, targetFrameName: String?): Boolean {
                val u = targetUrl ?: return true
                if (u.startsWith("https://", true) && !allowed(u) && !localTagName(u)) Thread { Browser.openResource(u) }.start()
                return true
            }
        })
        c.addDownloadHandler(object : org.cef.handler.CefDownloadHandlerAdapter() {
            override fun onBeforeDownload(browser: CefBrowser?, item: org.cef.callback.CefDownloadItem?, suggestedName: String?, callback: org.cef.callback.CefBeforeDownloadCallback?): Boolean = true
        })
        app = a
        client = c
        return c
    }

    // The open financial knowledge window with its browser; null if none is open.
    @Volatile private var wissen: Pair<JFrame, CefBrowser>? = null

    // Page link in a window of the app (financial knowledge, since 5.93); returns as soon as the window is open.
    // If it is already open, it comes to the front and reloads the address (for example after a theme change).
    suspend fun windowOf(link: String, titel: String): Boolean {
        if (!installiert) return false
        val c = withContext(Dispatchers.IO) { runCatching { client() }.getOrNull() } ?: return false
        withContext(Dispatchers.Swing) {
            val offen = wissen
            if (offen != null) {
                offen.second.loadURL(link)
                offen.first.toFront()
            } else {
                wissen = openBrowserWindow(c, link, titel) { wissen = null }
            }
        }
        return true
    }

    // The open article window with its browser; null if none is open.
    @Volatile private var artikel: Pair<JFrame, CefBrowser>? = null

    // True while the page in the article window is loading (load handler in client()).
    @Volatile
    private var artikelLaedt = false

    // The page in the article window has finished loading.
    val artikelGeladen: Boolean get() = artikel != null && !artikelLaedt

    // The article window is open.
    val artikelOffen: Boolean get() = artikel != null

    // MarketWatch article link in a visible window; if it is already open, it loads the address and comes to the front.
    // Returns as soon as the window is open; false without Chromium.
    suspend fun openArticle(link: String, titel: String): Boolean {
        if (!installiert) return false
        val c = withContext(Dispatchers.IO) { runCatching { client() }.getOrNull() } ?: return false
        withContext(Dispatchers.Swing) {
            artikelLaedt = true
            val offen = artikel
            if (offen != null) {
                offen.second.loadURL(link)
                offen.first.toFront()
            } else {
                artikel = openBrowserWindow(c, link, titel) { artikel = null; artikelLaedt = false }
            }
        }
        return true
    }

    // Paragraphs of the page in the article window, read on tap from the loaded page; null without a window or while it
    // is loading, empty if it shows no text.
    suspend fun articleParagraphs(): List<String>? {
        val b = artikel?.second ?: return null
        if (artikelLaedt) return null
        val kennung = KENNUNG + System.nanoTime()
        withContext(Dispatchers.Swing) { b.executeJavaScript(SKRIPT.replace("KENNUNG", kennung), b.url, 0) }
        try {
            repeat(25) {
                delay(200)
                meldungen.remove(kennung)?.let { return it }
            }
            return emptyList()
        } finally {
            meldungen.remove(kennung)
        }
    }

    private fun openBrowserWindow(c: CefClient, link: String, titel: String, onZu: () -> Unit): Pair<JFrame, CefBrowser> {
        // Offscreen: the drawing surface passes mouse and keyboard on to Chromium, because JCEF's
        // windowed browser does not accept clicks in the app.
        val b = c.createBrowser(link, true, false)
        val f = JFrame(titel)
        f.defaultCloseOperation = WindowConstants.DISPOSE_ON_CLOSE
        f.contentPane.add(b.uiComponent, BorderLayout.CENTER)
        f.setSize(1100, 900)
        f.setLocationRelativeTo(runCatching { hauptfenster }.getOrNull())
        f.addWindowListener(object : WindowAdapter() {
            override fun windowClosed(e: WindowEvent?) {
                runCatching { b.close(true) }
                onZu()
            }
        })
        f.isVisible = true
        return f to b
    }

    // On app exit: close Chromium cleanly.
    fun endIt() {
        runCatching { client?.dispose() }
        runCatching { app?.dispose() }
        client = null
        app = null
    }

    private const val KENNUNG = "TRYFOLIO_TEXT_"

    // Message of the page on a tap on a source.
    private const val QUELLE = "TRYFOLIO_QUELLE:"


    // Record console messages of the pages (only for troubleshooting, environment variable TRYFOLIO_WEBDIAG).
    private val DIAGNOSE = !System.getenv("TRYFOLIO_WEBDIAG").isNullOrBlank()

    // Paragraphs of the loaded page as on Android (EXTRACT_SCRIPT), reported as „Kennung:JSON“ via the console.
    private const val SKRIPT = """
(function(){
  function txt(el){ return (el.innerText || '').replace(/\s+/g,' ').trim(); }
  var roots = ['article', '[class*="caas-body"]', '[class*="article-body"]', '[class*="article__body"]', '[class*="articleBody"]', '[itemprop="articleBody"]', 'main'];
  var root = null; var best = 1;
  for (var i = 0; i < roots.length; i++) {
    var els = document.querySelectorAll(roots[i]);
    for (var k = 0; k < els.length; k++) { var n = els[k].querySelectorAll('p, [data-testid^="paragraph-"]').length; if (n > best) { best = n; root = els[k]; } }
  }
  if (!root) root = document.body;
  var out = [];
  if (root) {
    var ps = Array.prototype.slice.call(root.querySelectorAll('p, [data-testid^="paragraph-"]')).map(txt).filter(function(t){ return t.length > 50 && !/cookie|Cookies|consent|Einwilligung|privacy|Our Standards:|opens new tab|newsletter keeps you informed|Sign up here/i.test(t); });
    var seen = {};
    for (var j = 0; j < ps.length && out.length < 60; j++) { if (!seen[ps[j]]) { seen[ps[j]] = 1; out.push(ps[j]); } }
  }
  console.log('KENNUNG:' + JSON.stringify({p: out}));
})()
"""
}
