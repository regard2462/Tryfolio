package app.tryfolio.plattform

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import app.tryfolio.engine.Steuerwerte
import app.tryfolio.engine.WissenQuellen
import java.io.ByteArrayInputStream
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.LocalSignal
import app.tryfolio.ui.SwipeDownDismiss
import app.tryfolio.ui.KnowledgeSourceSheet
import app.tryfolio.ui.rememberSwipeDownDismiss
import kotlin.math.abs

// Financial knowledge as an offline web app from assets/finanzwissen, the app sets language and appearance.
// A swipe down on the topic overview closes the area as long as it is at the top.
// The page itself handles the way back in deeper levels, it reports its state via Tryfolio.zustand().
// The app shows tapped sources in the NewsSheet (KnowledgeSourceSheet).
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun KnowledgeScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val dark = LocalSignal.current.dark
    val sepia = LocalSignal.current.sepia
    val back by rememberUpdatedState(onBack)
    val theme = if (dark) "dunkel" else if (sepia) "sepia" else "hell"
    val down = rememberSwipeDownDismiss(onBack)

    // Tapped source of a lesson: link and title.
    val quelle = remember { mutableStateOf<Pair<String, String>?>(null) }

    val rahmen = remember {
        val zustand = WebZustand()
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
        val web = WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.setSupportZoom(false)
            settings.textZoom = 100
            isVerticalScrollBarEnabled = false
            overScrollMode = WebView.OVER_SCROLL_NEVER
            setBackgroundColor(if (dark) Color.BLACK else if (sepia) app.tryfolio.engine.Erscheinung.SEPIA_GRUND else Color.WHITE)
            addJavascriptInterface(
                KnowledgeBridge(zustand, { post { back() } }, { link, titel -> post { quelle.value = link to titel } }) { zuletzt, fertig ->
                    Widgets.recordKnowledgeProgress(context.applicationContext, zuletzt, fertig)
                },
                "Tryfolio",
            )
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val u = request.url
                    // Tax values from the data bundle (verified by the device, otherwise built in) instead of from the app package
                    if (u.host == "appassets.androidplatform.net" && u.path == "/assets/" + Steuerwerte.WEB_PFAD) {
                        Steuerwerte.bytesForWebView()?.let {
                            return WebResourceResponse("application/json", "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(it))
                        }
                    }
                    // Today's values of a stock for the example lines of the lessons
                    if (u.host == "appassets.androidplatform.net" && u.path == "/assets/" + app.tryfolio.engine.Lernbeispiele.WEB_PFAD) {
                        return WebResourceResponse("application/json", "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(app.tryfolio.engine.Lernbeispiele.bytesForWebView()))
                    }
                    return loader.shouldInterceptRequest(u)
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    if (u.host == "appassets.androidplatform.net") return false
                    // Open other links only as http or https in the browser, the area itself needs no network; sources of the lessons come via Tryfolio.quelle.
                    val schema = u.scheme?.lowercase()
                    if (schema == "https" || schema == "http") runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE))
                    }
                    return true
                }
            }
            // For the USA the financial knowledge shows adapted lessons.
            loadUrl("https://appassets.androidplatform.net/assets/finanzwissen/index.html?theme=$theme&lang=${I18n.lang.code}&${app.tryfolio.engine.Regionen.knowledgeParameter(app.tryfolio.ui.Fmt.anzeigeWaehrung)}")
        }
        GestenRahmen(context, web, zustand)
    }
    SideEffect { rahmen.down = down }

    LaunchedEffect(theme) {
        rahmen.web.setBackgroundColor(if (dark) Color.BLACK else if (sepia) app.tryfolio.engine.Erscheinung.SEPIA_GRUND else Color.WHITE)
        rahmen.web.evaluateJavascript("window.setzeTheme && window.setzeTheme('$theme')", null)
    }

    // Back first goes one level back in the page. During a closing gesture this is off,
    // so that the gesture controls the back animation.
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val webBack = remember {
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                rahmen.web.evaluateJavascript("(window.appBack&&window.appBack())?'1':'0'") { v ->
                    if (v == null || !v.contains("1")) back()
                }
            }
        }
    }
    DisposableEffect(dispatcher) {
        dispatcher?.addCallback(webBack)
        rahmen.webBack = webBack
        onDispose { webBack.remove() }
    }

    AndroidView(
        factory = { rahmen },
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding(),
    )

    quelle.value?.let { (link, titel) -> KnowledgeSourceSheet(link, titel) { quelle.value = null } }

    DisposableEffect(Unit) { onDispose { rahmen.web.destroy() } }
}

private class WebZustand {
    @Volatile var tiefe = 1
    @Volatile var oben = true
    @Volatile var blatt = false
}

// Called by the web page: close, state for the gestures and tapped sources.
private class KnowledgeBridge(
    private val zustand: WebZustand,
    private val onClose: () -> Unit,
    private val onQuelle: (String, String) -> Unit,
    private val onFortschritt: (String, String) -> Unit,
) {
    @JavascriptInterface
    fun close() { onClose() }

    // Progress for the widget „Finanzwissen“: last completed lesson and all completed ones, separated by commas.
    @JavascriptInterface
    fun fortschritt(zuletzt: String?, fertig: String?) { onFortschritt(zuletzt.orEmpty(), fertig.orEmpty()) }

    // Source of a lesson: pass on only valid web addresses.
    @JavascriptInterface
    fun quelle(link: String?, titel: String?) {
        val a = WissenQuellen.addressFrom(link) ?: return
        onQuelle(a, WissenQuellen.titleOf(titel))
    }

    @JavascriptInterface
    fun zustand(tiefe: Int, oben: Boolean, blatt: Boolean) {
        zustand.tiefe = tiefe
        zustand.oben = oben
        zustand.blatt = blatt
    }
}

// Detects the closing gesture before the page receives it. Everything else goes to the page unchanged.
// Screen coordinates, because the view moves along while swiping.
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
private class GestenRahmen(context: Context, val web: WebView, private val zustand: WebZustand) : FrameLayout(context) {
    var down: SwipeDownDismiss? = null
    var webBack: OnBackPressedCallback? = null

    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var x0 = 0f
    private var y0 = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var tracker: VelocityTracker? = null

    // 0 = open, 1 = close, -1 = belongs to the web page.
    private var modus = 0

    init {
        addView(web, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // The decision is already made at dispatch: the web view forbids its parents to intercept
    // as soon as the page has its own touch handlers.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = ev.rawX; y0 = ev.rawY; lastX = x0; lastY = y0
                modus = 0
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
                touchTrail(ev)
            }
            MotionEvent.ACTION_MOVE -> {
                if (modus > 0) {
                    touchTrail(ev)
                    down?.drag(ev.rawY - lastY)
                    lastX = ev.rawX; lastY = ev.rawY
                    return true
                }
                if (modus == 0) {
                    touchTrail(ev)
                    val dx = ev.rawX - x0
                    val dy = ev.rawY - y0
                    if (abs(dx) >= slop || abs(dy) >= slop) {
                        // Only on the start page and only at the very top
                        modus = when {
                            zustand.blatt || ev.pointerCount > 1 -> -1
                            zustand.tiefe <= 1 && dy > 0 && dy > abs(dx) * 1.2f && zustand.oben && !web.canScrollVertically(-1) -> 1
                            else -> -1
                        }
                        if (modus > 0) {
                            webBack?.isEnabled = false
                            // The page receives a cancel, from now on the gesture belongs to the frame.
                            val abbruch = MotionEvent.obtain(ev)
                            abbruch.action = MotionEvent.ACTION_CANCEL
                            super.dispatchTouchEvent(abbruch)
                            abbruch.recycle()
                            lastX = ev.rawX; lastY = ev.rawY
                            return true
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (modus > 0) {
                    touchTrail(ev)
                    val t = tracker
                    val oben = ev.actionMasked == MotionEvent.ACTION_UP
                    t?.computeCurrentVelocity(1000)
                    // The own back path rests until the page has finished moving out, otherwise it would receive the back.
                    val d = down
                    if (d != null) d.release(if (oben) t?.yVelocity ?: 0f else 0f) { webBack?.isEnabled = true }
                    else webBack?.isEnabled = true
                    modus = 0
                    return true
                }
                modus = 0
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    // Screen coordinates, so that the co-moving view does not distort the velocity.
    private fun touchTrail(ev: MotionEvent) {
        val kopie = MotionEvent.obtain(ev)
        kopie.setLocation(ev.rawX, ev.rawY)
        tracker?.addMovement(kopie)
        kopie.recycle()
    }

    override fun onDetachedFromWindow() {
        tracker?.recycle()
        tracker = null
        super.onDetachedFromWindow()
    }
}
