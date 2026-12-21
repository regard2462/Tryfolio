package app.tryfolio.plattform

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.MotionEvent
import android.view.ViewGroup
import android.net.http.SslError
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import app.tryfolio.engine.Lesemodus
import app.tryfolio.engine.SeitenFehler
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json

// Loads the article page in a web view and reads out the paragraphs (see NewsSheet). Reading already happens
// during loading and then every half second until textDa holds, after loading briefly more for lazily loaded parts.
// Then onEnde reports the end. With auslesen = false the view only shows the page.
// onGeladen reports the load state, leseAnfrage reads on tap only the visible text from the loaded page.
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun ArticleReader(
    adresse: String,
    wikipedia: Boolean,
    auslesen: Boolean,
    modifier: Modifier,
    textDa: () -> Boolean,
    onAbsaetze: (List<String>) -> Unit,
    onEnde: () -> Unit,
    // Load state of the page: false when a navigation starts, true when loading ends (only with a web view).
    onGeladen: (Boolean) -> Unit = {},
    // Each increment reads the visible text from the already loaded page once (no new fetch).
    leseAnfrage: Int = 0,
    // Result of a leseAnfrage, empty if nothing readable is visible.
    onLesemodus: (List<String>) -> Unit = {},
    // Main document rejected or not loaded: HTTP status from 400, 0 on load error (no network, timeout,
    // certificate). Only Android reports; the views on the computer and on iOS do not have the status.
    onFehler: (Int) -> Unit = {},
) {
    val json = remember { Json { ignoreUnknownKeys = true } }
    var web by remember(adresse) { mutableStateOf<WebView?>(null) }
    var pageDone by remember(adresse) { mutableStateOf(false) }
    // Counter of navigations, so that a running extraction discards its result on a new navigation.
    var navigation by remember(adresse) { mutableStateOf(0) }
    // The main document was rejected: extract nothing, the text of an error page is not article text.
    var abgewiesen by remember(adresse) { mutableStateOf(false) }
    // Last processed leseAnfrage: on re-entering the composition the old one does not run again; on a new
    // address counting starts at the current value.
    var erledigt by remember(adresse) { mutableStateOf(leseAnfrage) }
    val aufnehmen by rememberUpdatedState(onAbsaetze)
    val ende by rememberUpdatedState(onEnde)
    val fertig by rememberUpdatedState(textDa)
    val geladenMelden by rememberUpdatedState(onGeladen)
    val lesemodusMelden by rememberUpdatedState(onLesemodus)
    val fehlerMelden by rememberUpdatedState(onFehler)

    fun extract(view: WebView) {
        if (!auslesen || abgewiesen) return
        val ziel = view.url.orEmpty()
        // Interstitial page of Google News or redirect to blocked publisher pages: no article text
        if (Lesemodus.isInterstitial(view.url) || app.tryfolio.market.Rss.isHeadlineOnly(ziel) || app.tryfolio.market.Rss.isReaderModeBlocked(ziel)) return
        view.evaluateJavascript(if (wikipedia) WIKI_SCRIPT else EXTRACT_SCRIPT) { value ->
            if (abgewiesen) return@evaluateJavascript
            runCatching {
                val inner = json.decodeFromString<String>(value)
                aufnehmen(json.decodeFromString<List<String>>(inner))
            }
        }
    }

    // Only the visible text of the loaded page, independent of auslesen and without a new fetch.
    LaunchedEffect(leseAnfrage) {
        if (leseAnfrage <= erledigt) return@LaunchedEffect
        erledigt = leseAnfrage
        val view = web
        if (view == null) { lesemodusMelden(emptyList()); return@LaunchedEffect }
        val ziel = view.url.orEmpty()
        if (abgewiesen || app.tryfolio.market.Rss.isHeadlineOnly(ziel) || app.tryfolio.market.Rss.isReaderModeBlocked(ziel)) {
            lesemodusMelden(emptyList())
            return@LaunchedEffect
        }
        val stand = navigation
        view.evaluateJavascript(if (wikipedia) WIKI_SCRIPT else SICHTBAR_SCRIPT) { value ->
            // New navigation in the meantime: discard the result, report nothing.
            if (stand != navigation) return@evaluateJavascript
            if (abgewiesen) { lesemodusMelden(emptyList()); return@evaluateJavascript }
            runCatching {
                val inner = json.decodeFromString<String>(value)
                lesemodusMelden(json.decodeFromString<List<String>>(inner))
            }.onFailure { lesemodusMelden(emptyList()) }
        }
    }

    // If the view leaves the composition, no page is loaded any more.
    DisposableEffect(Unit) {
        onDispose { geladenMelden(false) }
    }

    LaunchedEffect(web, adresse) {
        val view = web ?: return@LaunchedEffect
        if (!auslesen) return@LaunchedEffect
        var nachEnde = 0
        repeat(60) {
            delay(500)
            if (fertig()) return@LaunchedEffect
            if (abgewiesen) { ende(); return@LaunchedEffect }
            extract(view)
            if (pageDone && ++nachEnde >= 4) {
                ende()
                return@LaunchedEffect
            }
        }
        ende()
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                // Third-party pages: no access to files and content of the device, no location
                settings.allowContentAccess = false
                settings.allowFileAccess = false
                settings.setGeolocationEnabled(false)
                // Vertical scrolling in the page should not drag the sheet along: no nested scrolling to
                // the sheet (at the top of the page it would pull against the scrolling of the page) and no overscroll
                isNestedScrollingEnabled = false
                overScrollMode = android.view.View.OVER_SCROLL_NEVER
                setOnTouchListener { v, e ->
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
                    false
                }
                webViewClient = object : WebViewClient() {
                    // Open only web pages, no schemes like intent:, market:, file:, content: or javascript:
                    // Ad and tracking services get no response (engine/LeserWerbeSperre) while the block is on
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                        if (app.tryfolio.engine.LeserWerbeSperre.blocksRequest(request.url?.host))
                            WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                        else super.shouldInterceptRequest(view, request)

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val schema = request.url.scheme?.lowercase()
                        return schema != "https" && schema != "http"
                    }

                    // If the page process crashes, only the view ends, not the app; running extraction and
                    // load state are discarded.
                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        (view.parent as? ViewGroup)?.removeView(view)
                        view.destroy()
                        web = null
                        navigation++
                        geladenMelden(false)
                        ende()
                        return true
                    }

                    // New navigation: discard the running extraction, the page is readable again only when loading ends.
                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                        navigation++
                        abgewiesen = false
                        geladenMelden(false)
                    }

                    // Report errors of the main document (not of images, scripts or frames); the block stays
                    // untouched, there is neither a new fetch nor different headers.
                    private fun reportIt(status: Int, adresse: String?) {
                        if (!SeitenFehler.reportIt(status, adresse)) return
                        abgewiesen = true
                        fehlerMelden(status)
                    }

                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                        if (request.isForMainFrame) reportIt(errorResponse.statusCode, request.url.toString())
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) reportIt(0, request.url.toString())
                    }

                    // Invalid certificate: the page is not loaded (as before), only the main frame reports.
                    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                        handler.cancel()
                        val u = view.url
                        if (u == null || u == error.url) reportIt(0, error.url)
                    }

                    override fun onPageCommitVisible(view: WebView, url: String?) {
                        extract(view)
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        // Google News links first load an interstitial page (news.google.com, in the EU often
                        // consent.google.com); only the target page counts as loaded.
                        if (!Lesemodus.isInterstitial(url)) { pageDone = true; geladenMelden(true) }
                        extract(view)
                    }
                }
                loadUrl(adresse)
                web = this
            }
        },
        // After closing, scripts, network and sound of the page do not keep running. runCatching because
        // onRenderProcessGone may already have destroyed the view.
        onRelease = { v -> runCatching { v.stopLoading(); v.destroy() } },
    )
}

// Paragraphs of a Wikipedia article, also from collapsed sections of the mobile page (hence textContent
// instead of innerText). Without style elements (the phonetic transcription in the first paragraph carries one), footnotes and soft hyphens.
private const val WIKI_SCRIPT = """
(function(){
  var root = document.querySelector('#mw-content-text') || document.body;
  var ps = Array.prototype.slice.call(root.querySelectorAll('p, [data-testid^="paragraph-"]')).map(function(el){
    var c = el.cloneNode(true);
    Array.prototype.slice.call(c.querySelectorAll('style, script, sup, .mw-editsection, .noprint')).forEach(function(x){ x.parentNode.removeChild(x); });
    return (c.textContent || '').replace(/­/g, '').replace(/\[\d+\]/g, '').replace(/\s+/g, ' ').trim();
  }).filter(function(t){ return t.length > 50; });
  var seen = {}; var out = [];
  for (var j = 0; j < ps.length && out.length < 80; j++) { if (!seen[ps[j]]) { seen[ps[j]] = 1; out.push(ps[j]); } }
  return JSON.stringify(out);
})()
"""

// Paragraphs from the loaded page: first the article area, otherwise the whole page.
private const val EXTRACT_SCRIPT = """
(function(){
  function bot(){
    var t = (document.title || '').toLowerCase();
    var titel = /just a moment|attention required|access denied|are you a robot|verify you are human|security check|pardon our interruption|bot verification|robot or human|checking your browser|human verification/.test(t);
    var marke = !!document.querySelector('#challenge-form, #cf-challenge-running, #px-captcha, iframe[src*="captcha-delivery.com"], iframe[src*="challenges.cloudflare.com"]');
    return (titel && document.querySelectorAll('p').length < 6) || (marke && document.querySelectorAll('p').length < 4);
  }
  if (bot()) return JSON.stringify(['#bot-pruefung#']);
  function txt(el){ return (el.innerText || '').replace(/\s+/g,' ').trim(); }
  var roots = ['article', '[class*="caas-body"]', '[class*="article-body"]', '[class*="article__body"]', '[class*="articleBody"]', '[itemprop="articleBody"]', 'main'];
  var root = null; var best = 1;
  for (var i = 0; i < roots.length; i++) {
    var els = document.querySelectorAll(roots[i]);
    for (var k = 0; k < els.length; k++) { var n = els[k].querySelectorAll('p, [data-testid^="paragraph-"]').length; if (n > best) { best = n; root = els[k]; } }
  }
  if (!root) root = document.body;
  var ps = Array.prototype.slice.call(root.querySelectorAll('p, [data-testid^="paragraph-"]')).map(txt).filter(function(t){ return t.length > 50 && !/cookie|Cookies|consent|Einwilligung|privacy|Our Standards:|opens new tab|newsletter keeps you informed|Sign up here/i.test(t); });
  if (ps.length === 0) { ps = Array.prototype.slice.call(root.querySelectorAll('div, li, td, font, pre')).filter(function(el){ return !el.querySelector('div, li, td, table, p, pre'); }).map(txt).filter(function(t){ return t.length > 50 && !/cookie|Cookies|consent|Einwilligung|Our Standards:|opens new tab|newsletter keeps you informed|Sign up here/i.test(t); }); }
  var seen = {}; var out = [];
  for (var j = 0; j < ps.length && out.length < 60; j++) { if (!seen[ps[j]]) { seen[ps[j]] = 1; out.push(ps[j]); } }
  return JSON.stringify(out);
})()
"""

// Only paragraphs that are really visible on the page; if a large fixed element lies over the page and
// scrolling is locked (paywall, consent), it returns nothing. What the page hides stays hidden.
private const val SICHTBAR_SCRIPT = """
(function(){
  function bot(){
    var t = (document.title || '').toLowerCase();
    var titel = /just a moment|attention required|access denied|are you a robot|verify you are human|security check|pardon our interruption|bot verification|robot or human|checking your browser|human verification/.test(t);
    var marke = !!document.querySelector('#challenge-form, #cf-challenge-running, #px-captcha, iframe[src*="captcha-delivery.com"], iframe[src*="challenges.cloudflare.com"]');
    return (titel && document.querySelectorAll('p').length < 6) || (marke && document.querySelectorAll('p').length < 4);
  }
  if (bot()) return JSON.stringify(['#bot-pruefung#']);
  if (!document.body) return JSON.stringify([]);
  var bw = document.documentElement.clientWidth, bh = document.documentElement.clientHeight;
  var flaeche = bw * bh;
  function gesperrt(root){
    var ds = getComputedStyle(document.documentElement).overflowY;
    var bs = getComputedStyle(document.body).overflowY;
    if ((ds !== 'hidden' && ds !== 'clip') && (bs !== 'hidden' && bs !== 'clip')) return false;
    var alle = document.querySelectorAll('body *');
    for (var i = 0; i < alle.length; i++) {
      var s = getComputedStyle(alle[i]);
      if (s.position !== 'fixed' && s.position !== 'sticky') continue;
      // Fester Container um den Artikel selbst: der Scrollbereich der Seite, kein Overlay.
      if (root !== document.body && alle[i].contains(root)) continue;
      if (s.display === 'none' || s.visibility === 'hidden' || parseFloat(s.opacity) === 0) continue;
      var b = alle[i].getBoundingClientRect();
      var w = Math.max(0, Math.min(b.right, bw) - Math.max(b.left, 0));
      var h = Math.max(0, Math.min(b.bottom, bh) - Math.max(b.top, 0));
      if (w * h > flaeche * 0.4) return true;
    }
    return false;
  }
  function verdeckt(el, r){
    var x = Math.max(0, Math.min(r.left + r.width / 2, bw - 1));
    var y = r.top + Math.min(r.height / 2, 10);
    if (y < 0 || y >= bh) return false;
    var t = document.elementFromPoint(x, y);
    if (!t) return true;
    if (t === el || el.contains(t) || t.contains(el)) return false;
    // Feste oder klebende Leiste: nur grosse zaehlen, kleine laesst die Seite wegscrollen
    for (var o = t; o && o !== document.body; o = o.parentElement) {
      var s = getComputedStyle(o);
      if (s.position === 'fixed' || s.position === 'sticky') {
        var b = o.getBoundingClientRect();
        return b.width * b.height > flaeche * 0.4;
      }
    }
    return true;
  }
  function sichtbar(el){
    if (typeof el.checkVisibility === 'function') { if (!el.checkVisibility({checkOpacity: true, checkVisibilityCSS: true})) return false; }
    else if (el.getClientRects().length === 0) return false;
    var r = el.getBoundingClientRect();
    if (r.width < 1 || r.height < 1) return false;
    if (r.right <= 0 || r.left >= bw) return false;
    if (verdeckt(el, r)) return false;
    // Scrollt der Artikel im eigenen Behaelter, verdeckt body mit overflow hidden keinen Text.
    var scrollbar = false;
    var k = el;
    while (k) {
      var s = getComputedStyle(k);
      if (s.visibility === 'hidden' || s.visibility === 'collapse' || s.display === 'none' || parseFloat(s.opacity) === 0) return false;
      if (s.filter.indexOf('blur') >= 0) return false;
      if ((s.maskImage || s.webkitMaskImage || 'none') !== 'none') return false;
      var cp = (s.clipPath || 'none').split(' ').join('');
      if (cp !== 'none' && cp !== 'inset(0px)' && cp !== 'inset(0)' && cp !== 'inset(0%)') return false;
      if (k === el && (s.color === 'rgba(0, 0, 0, 0)' || s.color === 'transparent')) return false;
      if ((s.overflowY === 'auto' || s.overflowY === 'scroll') && k.scrollHeight > k.clientHeight + 1) scrollbar = true;
      var aussen = (k === document.body || k === document.documentElement);
      if (k !== el && !(aussen && scrollbar) && (s.overflowY === 'hidden' || s.overflowY === 'clip')) {
        var b = k.getBoundingClientRect();
        if (r.top < b.top - 1 || r.bottom > b.bottom + 1) return false;
      }
      k = k.parentElement;
    }
    return true;
  }
  var roots = ['article', '[class*="caas-body"]', '[class*="article-body"]', '[class*="article__body"]', '[class*="articleBody"]', '[itemprop="articleBody"]', 'main'];
  var root = null; var best = 1;
  for (var i = 0; i < roots.length; i++) {
    var els = document.querySelectorAll(roots[i]);
    for (var k = 0; k < els.length; k++) { var n = els[k].querySelectorAll('p, [data-testid^="paragraph-"]').length; if (n > best) { best = n; root = els[k]; } }
  }
  if (!root) root = document.body;
  if (gesperrt(root)) return JSON.stringify([]);
  var ps = Array.prototype.slice.call(root.querySelectorAll('p, [data-testid^="paragraph-"]')).filter(function(el){ return sichtbar(el); }).map(function(el){ return (el.innerText || '').replace(/\s+/g,' ').trim(); }).filter(function(t){ return t.length > 50 && !/cookie|Cookies|consent|Einwilligung|privacy|Our Standards:|opens new tab|newsletter keeps you informed|Sign up here/i.test(t); });
  if (ps.length === 0) { ps = Array.prototype.slice.call(root.querySelectorAll('div, li, td, font, pre')).filter(function(el){ return !el.querySelector('div, li, td, table, p, pre') && sichtbar(el); }).map(function(el){ return (el.innerText || '').replace(/\s+/g,' ').trim(); }).filter(function(t){ return t.length > 50 && !/cookie|Cookies|consent|Einwilligung|Our Standards:|opens new tab|newsletter keeps you informed|Sign up here/i.test(t); }); }
  var seen = {}; var out = [];
  for (var j = 0; j < ps.length && out.length < 60; j++) { if (!seen[ps[j]]) { seen[ps[j]] = 1; out.push(ps[j]); } }
  return JSON.stringify(out);
})()
"""
