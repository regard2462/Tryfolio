package app.tryfolio.plattform

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import app.tryfolio.ui.umbruch.Text
import app.tryfolio.ui.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import app.tryfolio.engine.SelbstabrufDatei
import app.tryfolio.engine.SeitenFehler
import app.tryfolio.ui.SeiteAbgewiesen
import app.tryfolio.ui.externeLinks
import app.tryfolio.i18n.S
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.json.JSONObject

// Page of a source in the own browser: the user operates the page themselves, a download
// listener passes loaded files unchanged to the register data import. blob: addresses are read by a bridge in the
// page context, data: addresses are decoded by the engine. The session cookies belong to the download.

// On Android the app has its own browser for the sources.
fun quellenImBrowser(): Boolean = true

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun QuellenBrowser(
    adresse: String,
    endungen: List<String>,
    muster: String,
    modifier: Modifier,
    onDatei: (name: String, daten: ByteArray) -> Unit,
    onFehler: () -> Unit,
    onSchliessen: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val datei by rememberUpdatedState(onDatei)
    val fehler by rememberUpdatedState(onFehler)
    val schliessen by rememberUpdatedState(onSchliessen)
    val json = remember { Json { ignoreUnknownKeys = true } }
    // Callbacks of the bridge come from a side thread and go to the main thread first
    val handler = remember { Handler(Looper.getMainLooper()) }
    var web by remember(adresse) { mutableStateOf<WebView?>(null) }
    // Page rejected (status from 400) or not loaded (0); a new navigation resets it.
    var seitenFehler by remember(adresse) { mutableStateOf<Int?>(null) }
    val uriHandler = externeLinks()

    // Back first goes one level back in the page, only then the screen closes.
    BackHandler(enabled = true) {
        val w = web
        if (w != null && w.canGoBack()) w.goBack() else schliessen()
    }

    Column(modifier) {
        val sf = seitenFehler
        if (sf != null) SeiteAbgewiesen(sf, "", { runCatching { uriHandler.openUri(web?.url ?: adresse) } }, Modifier.weight(1f))
        AndroidView(
            modifier = if (sf != null) Modifier.size(0.dp) else Modifier.weight(1f).fillMaxWidth(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    // Third-party pages: no access to files and content of the device, no location
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.setGeolocationEnabled(false)
                    // Generic browser identifier, no information about device or user
                    settings.userAgentString = QUELLEN_KENNUNG
                    // Allow cookies, so that checks of the page can be solved and go along with the download
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    val bruecke = BlobBruecke(
                        UUID.randomUUID().toString(),
                        { name, daten -> handler.post { datei(name, daten) } },
                        { handler.post { fehler() } },
                    )
                    addJavascriptInterface(bruecke, "TryfolioDatei")
                    webViewClient = object : WebViewClient() {
                        // Open only web pages, no schemes like intent:, market:, file: or javascript:
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val schema = request.url.scheme?.lowercase()
                            return schema != "https" && schema != "http"
                        }

                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { seitenFehler = null }

                        // Errors of the main document show the calm state instead of the bare error page
                        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                            val st = errorResponse.statusCode
                            if (request.isForMainFrame && SeitenFehler.melden(st, request.url.toString())) seitenFehler = st
                        }

                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame && SeitenFehler.melden(0, request.url.toString())) seitenFehler = 0
                        }

                        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                            handler.cancel()
                            val u = view.url
                            if (u == null || u == error.url) seitenFehler = 0
                        }

                        // If the page process crashes, only the view ends, not the app
                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                            (view.parent as? ViewGroup)?.removeView(view)
                            view.destroy()
                            web = null
                            fehler()
                            return true
                        }
                    }
                    setDownloadListener { url, _, inhalt, _, _ ->
                        val name = SelbstabrufDatei.dateiname(inhalt, url)
                        when {
                            url.startsWith("data:", true) -> {
                                val bytes = SelbstabrufDatei.dataUrl(url)
                                if (bytes != null) datei(name, bytes) else fehler()
                            }
                            // blob: lives in the page context; the script reads the address and reports the bytes Base64-encoded
                            url.startsWith("blob:", true) -> {
                                bruecke.wartet = true
                                evaluateJavascript(blobSkript(url, bruecke.token, name), null)
                            }
                            url.startsWith("http", true) -> {
                                val referer = this.url
                                scope.launch {
                                    try {
                                        val bytes = withContext(Dispatchers.IO) { quelldateiLaden(url, referer) }
                                        datei(name, bytes)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        fehler()
                                    }
                                }
                            }
                            // all other schemes stay untouched
                        }
                    }
                    loadUrl(adresse)
                    web = this
                }
            },
        )
        // HTML sources: the web view cannot save its page, so the button reads the current HTML
        if ("html" in endungen) TextButton(onClick = {
            val w = web ?: run { fehler(); return@TextButton }
            w.evaluateJavascript("document.documentElement.outerHTML") { v ->
                val text = if (v == null || v == "null") null else runCatching { json.decodeFromString<String>(v) }.getOrNull()
                if (text.isNullOrBlank()) fehler() else datei("seite.html", text.toByteArray(Charsets.UTF_8))
            }
        }) { Text(S.saSeiteUebernehmen) }
    }

    DisposableEffect(adresse) {
        onDispose {
            val w = web
            web = null
            w?.stopLoading()
            (w?.parent as? ViewGroup)?.removeView(w)
            w?.destroy()
        }
    }
}

// Generic browser identifier as when downloading, no information about device or user.
private val QUELLEN_KENNUNG: String get() = app.tryfolio.market.Browserkennung.android()

// Maximum size of a file, as with the folder watching of the desktop.
private const val MAX_DATEI = 40L * 1024 * 1024

// Load the file of the source with the browser identifier, the session cookies and the page as referer.
private fun quelldateiLaden(url: String, referer: String?): ByteArray {
    val kennung = app.tryfolio.market.Browserkennung.kennungFuerAdresse(url, QUELLEN_KENNUNG) ?: throw IOException("SEC ohne Kontakt")
    val verb = URL(url).openConnection() as HttpURLConnection
    verb.connectTimeout = 30_000
    verb.readTimeout = 30_000
    verb.setRequestProperty("User-Agent", kennung)
    CookieManager.getInstance().getCookie(url)?.let { verb.setRequestProperty("Cookie", it) }
    if (referer != null) verb.setRequestProperty("Referer", referer)
    try {
        if (verb.responseCode !in 200..299) throw IOException("HTTP " + verb.responseCode)
        val aus = ByteArrayOutputStream()
        verb.inputStream.use { eingang ->
            val puffer = ByteArray(64 * 1024)
            while (true) {
                val n = eingang.read(puffer)
                if (n < 0) break
                aus.write(puffer, 0, n)
                if (aus.size() > MAX_DATEI) throw IOException("Datei zu gross")
            }
        }
        return aus.toByteArray()
    } finally {
        verb.disconnect()
    }
}

// Script for blob: addresses: reads the address like the page itself and reports the result as a data: URL to the bridge.
private fun blobSkript(url: String, token: String, name: String): String =
    "(function(){var x=new XMLHttpRequest();x.open('GET'," + JSONObject.quote(url) + ",true);x.responseType='blob';" +
        "x.onload=function(){var r=new FileReader();r.onloadend=function(){var s=String(r.result);" +
        "TryfolioDatei.daten(" + JSONObject.quote(token) + "," + JSONObject.quote(name) + ",s.substring(s.indexOf(',')+1))};" +
        "r.readAsDataURL(x.response)};x.onerror=function(){TryfolioDatei.fehler(" + JSONObject.quote(token) + ")};x.send()})()"

// Bridge for blob: downloads. Token and wartet flag accept calls only while a fetch is running; this way a third-party
// page cannot foist files on the app.
private class BlobBruecke(
    val token: String,
    private val an: (String, ByteArray) -> Unit,
    private val fehl: () -> Unit,
) {
    @Volatile var wartet = false

    @JavascriptInterface
    fun daten(t: String, name: String, base64: String) {
        if (t != token || !wartet) return
        wartet = false
        val bytes = runCatching { java.util.Base64.getMimeDecoder().decode(base64) }.getOrNull()
        if (bytes == null || bytes.isEmpty()) fehl() else an(name, bytes)
    }

    @JavascriptInterface
    fun fehler(t: String) {
        if (t != token || !wartet) return
        wartet = false
        fehl()
    }
}
