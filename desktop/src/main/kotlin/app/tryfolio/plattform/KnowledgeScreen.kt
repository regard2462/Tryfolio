package app.tryfolio.plattform

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.rememberCoroutineScope
import app.tryfolio.ui.Chip
import app.tryfolio.ui.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sun.net.httpserver.HttpServer
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.ui.ActionLine
import app.tryfolio.ui.LocalSignal
import app.tryfolio.ui.ScreenHeader
import app.tryfolio.ui.KnowledgeSourceSheet
import app.tryfolio.ui.rememberSwipeDownDismiss
import app.tryfolio.ui.sheetDismiss
import java.net.InetAddress
import java.net.InetSocketAddress

// Financial knowledge on the desktop: the learning library is a web app (assets/finanzwissen) that a web server serves from the app
// only on 127.0.0.1. Selectable since 5.93: in the default browser or in a window of the app with the
// embedded browser (Chromium, to be downloaded once). The choice stays saved.
// Sources tapped in the window are shown by the app in the main window in the NewsSheet (KnowledgeSourceSheet).
@Composable
fun KnowledgeScreen(onBack: () -> Unit) {
    val dark = LocalSignal.current.dark
    val sepia = LocalSignal.current.sepia
    val adresse = remember(dark, sepia, I18n.lang) {
        Finanzwissen.addressFrom(theme = if (dark) "dunkel" else if (sepia) "sepia" else "hell", lang = I18n.lang.code)
    }
    var inApp by remember { mutableStateOf(Finanzwissen.inApp) }
    // null: not opened yet
    var geoeffnet by remember { mutableStateOf<Boolean?>(null) }
    var bausteinDa by remember { mutableStateOf(WebBaustein.installiert) }
    var fortschritt by remember { mutableStateOf<Float?>(null) }
    var ladeFehler by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    suspend fun openResource() {
        val a = adresse ?: run { geoeffnet = false; return }
        geoeffnet = if (inApp) WebBaustein.windowOf("$a&fenster=1", S.knowledge) else withContext(Dispatchers.IO) { Browser.openResource(a) }
    }
    // On entering, as last chosen; inside the app only if the embedded browser is already there
    LaunchedEffect(Unit) { if (!inApp || bausteinDa) openResource() }
    val down = rememberSwipeDownDismiss(onBack)
    // Source tapped in the window: link and title; the main window comes to the front for it.
    var quelle by remember { mutableStateOf<Pair<String, String>?>(null) }
    DisposableEffect(Unit) {
        WebBaustein.wissenQuelle = { link, titel -> quelle = link to titel; hauptfenster?.toFront() }
        onDispose { WebBaustein.wissenQuelle = null }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(down)) {
        ScreenHeader(S.knowledge, null, onBack)
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text(S.knowledgeOeffnenIn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(S.knowledgeImBrowser, !inApp) {
                    inApp = false; Finanzwissen.inApp = false; geoeffnet = null
                    scope.launch { openResource() }
                }
                Chip(S.knowledgeInApp, inApp) {
                    inApp = true; Finanzwissen.inApp = true; geoeffnet = null
                    if (bausteinDa) scope.launch { openResource() }
                }
            }
            Spacer(Modifier.height(16.dp))
            if (inApp && !bausteinDa) {
                // Embedded browser missing: download only after a tap
                Text(if (ladeFehler) S.webBausteinFehler else S.knowledgeBausteinAngebot(WebBaustein.groesseMb),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val f = fortschritt
                if (f == null) {
                    Text(
                        S.webBausteinLaden, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                        modifier = Modifier.clickable {
                            fortschritt = 0f
                            ladeFehler = false
                            scope.launch {
                                val ok = WebBaustein.installIt { fortschritt = it }
                                fortschritt = null
                                if (ok) { bausteinDa = true; openResource() } else ladeFehler = true
                            }
                        }.padding(vertical = 10.dp),
                    )
                } else {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurface,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                    Text(S.webModuleLoading(Fmt.pct(f * 100.0, 0)), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
            } else when (geoeffnet) {
                true -> Text(if (inApp) S.knowledgeInAppOffen else S.knowledgeInBrowser, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                false -> Text(if (inApp) S.webBausteinFehler else S.knowledgeBrowserFailed(adresse ?: "-"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                null -> {}
            }
        }
        if (adresse != null && (!inApp || bausteinDa)) ActionLine(if (inApp) S.knowledgeInAppNochmal else S.knowledgeOpenAgain) { scope.launch { openResource() } }
    }

    quelle?.let { (link, titel) -> KnowledgeSourceSheet(link, titel) { quelle = null } }
}

// Web server for the learning library, started on first opening.
internal object Finanzwissen {
    private var server: HttpServer? = null

    // Port of the running web server, null without a server.
    val port: Int? get() = server?.address?.port

    // Saved choice: in a window of the app instead of the default browser.
    private val wahlDatei get() = java.io.File(Plattform.daten, "finanzwissen-ansicht.txt")
    var inApp: Boolean
        get() = runCatching { wahlDatei.readText().trim() == "app" }.getOrDefault(false)
        set(v) { runCatching { wahlDatei.writeText(if (v) "app" else "browser") } }

    private val typen = mapOf(
        "html" to "text/html; charset=utf-8", "js" to "text/javascript; charset=utf-8", "css" to "text/css; charset=utf-8",
        "json" to "application/json; charset=utf-8", "svg" to "image/svg+xml", "png" to "image/png", "jpg" to "image/jpeg",
        "woff2" to "font/woff2", "woff" to "font/woff", "ico" to "image/x-icon", "txt" to "text/plain; charset=utf-8",
    )

    @Synchronized
    fun addressFrom(theme: String, lang: String): String? {
        val s = server ?: runCatching { startUp() }.getOrNull() ?: return null
        val region = app.tryfolio.engine.Regionen.knowledgeParameter(app.tryfolio.ui.Fmt.anzeigeWaehrung)
        return "http://127.0.0.1:${s.address.port}/finanzwissen/index.html?theme=$theme&lang=$lang&$region&umgebung=browser"
    }

    private fun startUp(): HttpServer {
        val s = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        s.createContext("/finanzwissen/") { ex ->
            try {
                val pfad = ex.requestURI.path.removePrefix("/")
                val bytes = if (ex.requestMethod != "GET" || pfad.contains("..") || pfad.contains('\\')) null
                    // Tax values from the data bundle (checked by the device, otherwise built in)
                    else if (pfad == app.tryfolio.engine.Steuerwerte.WEB_PFAD) app.tryfolio.engine.Steuerwerte.bytesForWebView()
                    else if (pfad == app.tryfolio.engine.Lernbeispiele.WEB_PFAD) app.tryfolio.engine.Lernbeispiele.bytesForWebView()
                    else javaClass.classLoader.getResourceAsStream(pfad)?.use { it.readBytes() }
                if (bytes == null) {
                    ex.sendResponseHeaders(404, -1)
                } else {
                    ex.responseHeaders.add("Content-Type", typen[pfad.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream")
                    ex.responseHeaders.add("Cache-Control", "no-cache")
                    ex.sendResponseHeaders(200, bytes.size.toLong())
                    ex.responseBody.write(bytes)
                }
            } finally {
                ex.close()
            }
        }
        s.executor = null
        s.start()
        server = s
        return s
    }

    fun stopSpeaking() {
        server?.stop(0)
        server = null
    }
}
