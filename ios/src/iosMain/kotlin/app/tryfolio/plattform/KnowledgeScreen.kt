package app.tryfolio.plattform

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.ios.Dateien
import app.tryfolio.ios.toNSData
import app.tryfolio.ui.LocalSignal
import app.tryfolio.ui.ScreenHeader
import kotlinx.cinterop.ObjCSignatureOverride
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSBundle
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.UIKit.UIColor
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKURLSchemeHandlerProtocol
import platform.WebKit.WKURLSchemeTaskProtocol
import platform.WebKit.WKUserContentController
import platform.WebKit.WKUserScript
import platform.WebKit.WKUserScriptInjectionTime
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.darwin.NSObject

// Financial knowledge on iOS: the learning library (assets/finanzwissen) runs in a WKWebView. The files come via
// a custom scheme (tryfolio-assets) from the app bundle, as on Android via the WebViewAssetLoader; this way the
// page's data requests (fetch) load too. Source links open in Safari. Close via the arrow at the top or Tryfolio.close().
@Composable
fun KnowledgeScreen(onBack: () -> Unit) {
    val dark = LocalSignal.current.dark
    val sepia = LocalSignal.current.sepia
    val back by rememberUpdatedState(onBack)
    val theme = if (dark) "dunkel" else if (sepia) "sepia" else "hell"
    val ansicht = remember { Finanzwissen.viewFor(theme) { back() } }

    LaunchedEffect(theme) {
        ansicht.web.backgroundColor = if (dark) UIColor.blackColor else if (sepia) UIColor(red = 0.957, green = 0.925, blue = 0.847, alpha = 1.0) else UIColor.whiteColor
        ansicht.web.evaluateJavaScript("window.setzeTheme && window.setzeTheme('$theme')", completionHandler = null)
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScreenHeader(S.knowledge, null, onBack = {
            // First go back one level within the page, on the start page close
            ansicht.web.evaluateJavaScript("(window.appBack&&window.appBack())?'1':'0'") { v, _ ->
                if (v?.toString() != "1") back()
            }
        })
        UIKitView(factory = { ansicht.web }, modifier = Modifier.fillMaxWidth().weight(1f))
    }
    BackButtonHandler { back() }
}

internal object Finanzwissen {
    const val SCHEMA = "tryfolio-assets"

    class Ansicht(val web: WKWebView, val halter: List<NSObject>)

    private val typen = mapOf(
        "html" to "text/html", "js" to "text/javascript", "css" to "text/css", "json" to "application/json", "svg" to "image/svg+xml",
        "png" to "image/png", "jpg" to "image/jpeg", "woff2" to "font/woff2", "woff" to "font/woff", "ico" to "image/x-icon", "txt" to "text/plain",
    )

    // Delivers files from the folder assets in the app bundle.
    private class Lieferant : NSObject(), WKURLSchemeHandlerProtocol {
        @ObjCSignatureOverride
        override fun webView(webView: WKWebView, startURLSchemeTask: WKURLSchemeTaskProtocol) {
            val url = startURLSchemeTask.request.URL
            val pfad = url?.path.orEmpty().removePrefix("/")
            val wurzel = NSBundle.mainBundle.resourcePath
            val bytes = if (url == null || wurzel == null || pfad.contains("..")) null
                // Tax values from the data bundle (checked by the device, otherwise built in)
                else if (pfad == app.tryfolio.engine.Steuerwerte.WEB_PFAD) app.tryfolio.engine.Steuerwerte.bytesForWebView()
                else if (pfad == app.tryfolio.engine.Lernbeispiele.WEB_PFAD) app.tryfolio.engine.Lernbeispiele.bytesForWebView()
                else Dateien.readFrom("$wurzel/assets/$pfad")
            val typ = typen[pfad.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"
            val antwort = NSHTTPURLResponse(
                uRL = url ?: NSURL.URLWithString("$SCHEMA://app/")!!,
                statusCode = if (bytes == null) 404 else 200,
                HTTPVersion = "HTTP/1.1",
                headerFields = mapOf<Any?, Any?>("Content-Type" to typ, "Cache-Control" to "no-cache"),
            )
            startURLSchemeTask.didReceiveResponse(antwort!!)
            if (bytes != null) startURLSchemeTask.didReceiveData(bytes.toNSData())
            startURLSchemeTask.didFinish()
        }

        @ObjCSignatureOverride
        override fun webView(webView: WKWebView, stopURLSchemeTask: WKURLSchemeTaskProtocol) {}
    }

    // Receives Tryfolio.close() and Tryfolio.zustand(...) of the page.
    private class Bruecke(private val schliessen: () -> Unit) : NSObject(), WKScriptMessageHandlerProtocol {
        override fun userContentController(userContentController: WKUserContentController, didReceiveScriptMessage: WKScriptMessage) {
            if (didReceiveScriptMessage.body?.toString() == "close") schliessen()
        }
    }

    // Pages of the library stay in the view, links to the outside go to Safari.
    private class Wegweiser : NSObject(), WKNavigationDelegateProtocol {
        override fun webView(webView: WKWebView, decidePolicyForNavigationAction: WKNavigationAction, decisionHandler: (WKNavigationActionPolicy) -> Unit) {
            val u = decidePolicyForNavigationAction.request.URL
            val schema = u?.scheme?.lowercase()
            if (schema == SCHEMA || schema == "about") {
                decisionHandler(WKNavigationActionPolicy.WKNavigationActionPolicyAllow)
                return
            }
            if (schema == "https" || schema == "http") u?.absoluteString?.let { Browser.openResource(it) }
            decisionHandler(WKNavigationActionPolicy.WKNavigationActionPolicyCancel)
        }
    }

    fun viewFor(theme: String, schliessen: () -> Unit): Ansicht {
        val lieferant = Lieferant()
        val bruecke = Bruecke(schliessen)
        val wegweiser = Wegweiser()
        val konfiguration = WKWebViewConfiguration().apply {
            setURLSchemeHandler(lieferant, forURLScheme = SCHEMA)
            userContentController.addScriptMessageHandler(bruecke, name = "tryfolio")
            userContentController.addUserScript(
                WKUserScript(
                    source = "window.Tryfolio={close:function(){window.webkit.messageHandlers.tryfolio.postMessage('close')},zustand:function(){}};",
                    injectionTime = WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentStart,
                    forMainFrameOnly = true,
                ),
            )
        }
        val web = WKWebView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0), configuration = konfiguration)
        web.navigationDelegate = wegweiser
        web.opaque = false
        val region = app.tryfolio.engine.Regionen.knowledgeParameter(app.tryfolio.ui.Fmt.anzeigeWaehrung)
        NSURL.URLWithString("$SCHEMA://app/finanzwissen/index.html?theme=$theme&lang=${I18n.lang.code}&$region")?.let {
            web.loadRequest(NSURLRequest.requestWithURL(it))
        }
        return Ansicht(web, listOf(lieferant, bruecke, wegweiser))
    }
}
