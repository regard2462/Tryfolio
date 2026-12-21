package app.tryfolio.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.produceState
import app.tryfolio.engine.NachrichtEinordnung
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.background
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.engine.Lesemodus
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Rss
import app.tryfolio.market.Sonderleser
import app.tryfolio.plattform.ArticleReader
import app.tryfolio.plattform.Plattform
import app.tryfolio.plattform.WebBaustein
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Read news in the app: headline, date, source and the text extracted from the article page.
// Only for official bodies, central banks and Wikipedia (Rss.isAutoReadable) does the app read a page automatically
// (Lesemodus.automatisch), loads it invisibly in the background and becomes visible only with „Originalseite anzeigen“ (show original page).
// Extraction then happens already during loading and every half second, so that ads and late-loading parts need not be awaited.
// If it still fails after loading, e.g. because of a consent page, a hint appears.
// ArticleReader reads in the web view on Android, directly from the HTML on Windows and Linux.
// Press releases of the EU Commission come via its interface (Sonderleser.eu). If a page stays without
// text, the linked document is read (Sonderleser.dokument), otherwise even a short text is shown.
// Reader mode: the original page fills the whole sheet, with only a narrow bar above. „Nur Text
// anzeigen“ (show text only) appears after loading for all sources. If there is no text yet, the tap only reads the visible
// text from the already loaded page, without a new fetch. All pages outside the allowlist (newspapers, broadcasters, agencies,
// portals, custom feeds, unknown hosts) are read by the app only on this tap. Without a web view the app reads the text
// only on the tap „Nur Text anzeigen“.
// On desktop, MarketWatch opens in the window of the embedded browser (WebBaustein); „Nur Text anzeigen“ reads from this page
// on tap after loading.
// The app never extracts pages from Rss.isReaderModeBlocked (5.95): no text button and no
// extraction; only the original page in the embedded browser is visible.
// Pages from Rss.isHeadlineOnly (0.84) are not loaded by the app at all: only headline, source, time and „Im Browser oeffnen“ (open in browser).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewsSheet(
    item: MarketApi.NewsItem,
    onDismiss: () -> Unit,
    actionsTop: Boolean = false,
    wikipedia: Boolean = false,
    // Existing text is shown at once, the page loads only on request.
    text: List<String>? = null,
    // The existing text is still coming.
    textLaedt: Boolean = false,
    // Hint instead of „kein Text“ (no text).
    ohneText: String? = null,
    // Below the text.
    fuss: (@Composable () -> Unit)? = null,
    // Tickers the headline already carries, and the way to the security page (without it no row).
    symbole: List<String> = emptyList(),
    onOpenSymbol: ((String) -> Unit)? = null,
    // Security whose page the sheet is on; it is not in the row.
    ohneSymbol: String? = null,
) {
    // Open in browser always goes outside, even if the app shows links itself (AppLinks)
    val uriHandler = externalLinks()
    var paragraphs by remember(item.link, text) { mutableStateOf(text.orEmpty()) }
    // Short text that is not enough during loading but in the end is better than none.
    var kurz by remember(item.link) { mutableStateOf<List<String>>(emptyList()) }
    val scope = rememberCoroutineScope()
    // Background of the text view (white, paper, gray, black); default follows the app design
    var leseArt by remember { mutableStateOf(app.tryfolio.engine.LeseHintergrundHaken.wahl) }
    val ueberSchnittstelle = remember(item.link, text) { text == null && Sonderleser.euCasesUrl(item.link) != null }
    // 0.84: pages from Rss.isHeadlineOnly show only headline, source, time and „Im Browser oeffnen“, without teaser and without page
    val nurLink = remember(item.link, item.source) { Rss.isHeadlineOnly(item.link, item.source) }
    // 5.95: for pages from Rss.isReaderModeBlocked no extraction attempt is made (keinText)
    val keinText = remember(item.link, item.source) { nurLink || Rss.isReaderModeBlocked(item.link, item.source) }
    // MarketWatch articles open on desktop in the window of the embedded browser (WebBaustein).
    val mitBaustein = remember(item.link, text, item.source) { text == null && !keinText && WebBaustein.isNeeded(item.link) }
    val seiteZuerst = remember(item.link, text, wikipedia) {
        text == null && item.link.startsWith("http") && !wikipedia && !ueberSchnittstelle && !mitBaustein && !nurLink && !Rss.isTextAllowed(item.link)
    }
    // Automatic reading only for the allowlist (Rss.isAutoReadable); otherwise only on tap
    val lesemodus = remember(item.link, item.source) { Lesemodus.autoReaderMode(item.link, item.source) }
    // Without a web view: the tap „Nur Text anzeigen“ has started the reading
    var tippGelesen by remember(item.link) { mutableStateOf(false) }
    val liesAuto = !keinText && (lesemodus || tippGelesen)
    var showOriginal by remember(item.link) { mutableStateOf(seiteZuerst && Plattform.webAnsicht) }
    // Without a web view the app reads the text only when it is requested
    var textGewollt by remember(item.link) { mutableStateOf(!seiteZuerst || Plattform.webAnsicht) }
    // Without an address or reader mode there is nothing to read
    var loading by remember(item.link, textLaedt) { mutableStateOf((text == null && item.link.startsWith("http") && lesemodus && textGewollt) || textLaedt) }
    var bausteinDa by remember { mutableStateOf(WebBaustein.installiert) }
    var bausteinFortschritt by remember { mutableStateOf<Float?>(null) }
    var bausteinFehler by remember { mutableStateOf(false) }
    // Article window on desktop: open and finished loading.
    var imFenster by remember(item.link) { mutableStateOf(false) }
    var fensterGeladen by remember(item.link) { mutableStateOf(false) }
    // Reader mode on tap: loading state of the page, running and finished extraction of the visible text.
    var geladen by remember(item.link) { mutableStateOf(false) }
    var leseAnfrage by remember(item.link) { mutableStateOf(0) }
    var liest by remember(item.link) { mutableStateOf(false) }
    var gelesen by remember(item.link) { mutableStateOf(false) }
    // Rejected page: status 400 and up, 0 on load error; a new navigation resets it.
    var fehler by remember(item.link) { mutableStateOf<Int?>(null) }
    // The text of Google's consent page is never an article: instead there is a hint with the way to the browser
    val einwilligung = remember(paragraphs) { Lesemodus.isConsentWall(paragraphs) }
    // The page shows a bot check instead of the article: only report, never circumvent
    var bot by remember(item.link) { mutableStateOf(false) }
    val hasText = paragraphs.isNotEmpty() && !einwilligung
    LaunchedEffect(einwilligung) { if (einwilligung) { showOriginal = false; loading = false; liest = false } }
    // For Wikipedia the app loads the mobile page, the browser gets the address of the article.
    val ladeAdresse = remember(item.link, wikipedia) { if (wikipedia) mobileWikipedia(item.link) else item.link }
    // Google News often redirects to Google's consent page: after 12 seconds without text the loading state ends with a hint
    var haengt by remember(item.link) { mutableStateOf(false) }
    LaunchedEffect(item.link) {
        if (!Lesemodus.isInterstitial(ladeAdresse)) return@LaunchedEffect
        delay(12_000)
        if (paragraphs.isEmpty() && text == null) { haengt = true; loading = false; liest = false }
    }
    // Google's consent page: the web view is hidden, hint and button are stacked at full width
    val zustimmung = (einwilligung || haengt || bot) && !hasText
    LaunchedEffect(haengt) { if (haengt && !hasText) showOriginal = false }
    val textScroll = rememberScrollState()
    // Mentioned stocks from title, teaser and read text; the search runs off the UI thread.
    val erwaehnt by produceState(emptyList<Pair<String, String>>(), item.title, item.summary, paragraphs, symbole, onOpenSymbol == null) {
        value = if (onOpenSymbol == null) emptyList() else withContext(Dispatchers.Default) {
            NachrichtEinordnung.mentionedSymbols(listOf(item.title, item.summary) + paragraphs, katalogPaare, symbole).filter { it.first != ohneSymbol }
        }
    }
    // The web view does not pass its scrolling on to the sheet (ArticleReader), so the sheet may also be closed
    // by dragging on the bar while the original page is visible.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Accept only once it is enough text and more than before.
    fun capture(list: List<String>) {
        if (text != null || fehler != null) return
        if (Lesemodus.isBotCheck(list)) { bot = true; loading = false; return }
        if (list.size >= 2 && list.sumOf { it.length } > 300 && list.size > paragraphs.size) {
            paragraphs = list
            loading = false
        } else if (list.sumOf { it.length } > kurz.sumOf { it.length }) {
            kurz = list.filter { it.length >= 40 }
        }
    }

    // Page finished but too little text: read the linked document, otherwise show the short text.
    fun pageFinished() {
        if (paragraphs.isNotEmpty() || text != null || !liesAuto || fehler != null) { loading = false; return }
        scope.launch {
            // Google's intermediate page holds no article of the newspaper.
            val doku = if (Lesemodus.isInterstitial(ladeAdresse)) null
                else runCatching { Sonderleser.documentOf(ladeAdresse) }.getOrNull()
            if (paragraphs.isEmpty()) paragraphs = doku ?: kurz.takeIf { l -> l.sumOf { it.length } >= 80 }.orEmpty()
            loading = false
        }
    }

    // On desktop a MarketWatch article opens in a window; it is read only on tap.
    LaunchedEffect(item.link, mitBaustein, bausteinDa) {
        if (!mitBaustein) return@LaunchedEffect
        loading = false
        if (!bausteinDa) return@LaunchedEffect
        imFenster = runCatching { WebBaustein.openArticle(item.link, item.title) }.getOrDefault(false)
    }
    // Loading state of the window for the „Nur Text anzeigen“ button
    LaunchedEffect(item.link, imFenster) {
        if (!imFenster) return@LaunchedEffect
        while (true) {
            fensterGeladen = WebBaustein.artikelGeladen
            // Window closed: the button „Seite im Fenster oeffnen“ (open page in window) opens it again
            if (!WebBaustein.artikelOffen) { imFenster = false; fensterGeladen = false; break }
            delay(500)
        }
    }

    LaunchedEffect(item.link, ueberSchnittstelle) {
        if (!ueberSchnittstelle) return@LaunchedEffect
        val eu = runCatching { Sonderleser.eu(item.link) }.getOrNull()
        if (eu != null) { paragraphs = eu; loading = false } else pageFinished()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Drag handle always, also above the loading original page: the web view intercepts the swipe, the handle closes the sheet
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        // Reader mode button and open in browser, the same in the bar and in the actions.
        val knoepfe: @Composable () -> Unit = {
            // Rejected page without text: nothing to read, no toggling
            val knopfArt = if (nurLink || (fehler != null && !hasText)) Lesemodus.Knopf.KEINER
                else Lesemodus.readerButtonState(Plattform.webAnsicht, item.link.startsWith("http"), showOriginal, geladen, hasText, lesemodus, loading, liest, gelesen, erlaubt = !keinText)
            when (knopfArt) {
                Lesemodus.Knopf.NUR_TEXT -> {
                    Text(
                        S.showText, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                        modifier = Modifier.textClick(0.dp) {
                            if (Lesemodus.shouldReadFromPage(hasText, geladen)) { liest = true; leseAnfrage++ } else showOriginal = false
                        }.padding(vertical = 8.dp),
                    )
                    Spacer(Modifier.padding(horizontal = 10.dp))
                }
                Lesemodus.Knopf.ORIGINAL -> {
                    Text(
                        S.showOriginal, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                        modifier = Modifier.textClick(0.dp) { showOriginal = true }.padding(vertical = 8.dp),
                    )
                    Spacer(Modifier.padding(horizontal = 10.dp))
                }
                Lesemodus.Knopf.LAEDT -> {
                    // The page is visible, the text is still being read
                    Text(S.articleLoading, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                    Spacer(Modifier.padding(horizontal = 10.dp))
                }
                Lesemodus.Knopf.KEINER -> {}
            }
            if (!Plattform.webAnsicht && !keinText && seiteZuerst && !textGewollt && (wikipedia || lesemodus)) {
                Text(
                    S.showText, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                    modifier = Modifier.textClick(0.dp) { tippGelesen = true; textGewollt = true; loading = true }.padding(vertical = 8.dp),
                )
                Spacer(Modifier.padding(horizontal = 10.dp))
            }
            val nurBrowserDesktop = !Plattform.webAnsicht && !wikipedia && !lesemodus && !ueberSchnittstelle && !mitBaustein
            if (item.link.startsWith("http") && !(zustimmung && !showOriginal)) Text(
                S.openInBrowser, style = MaterialTheme.typography.labelMedium,
                color = if (nurBrowserDesktop) LocalSignal.current.link else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.textClick(0.dp) { runCatching { uriHandler.openUri(item.link) } }.padding(vertical = 8.dp),
            )
        }
        // Narrow bar above the original page: source and title (wraps), close, buttons below.
        val leiste: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp)) {
                // Source above the title, the title at full width next to close
                if (item.source.isNotBlank() && item.source != item.title) {
                    Text(item.source, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.title, style = MaterialTheme.typography.titleSmall.priceHeadline(), modifier = Modifier.weight(1f))
                    IconButton(onClick = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }) {
                        Icon(Icons.Filled.Close, contentDescription = S.close)
                    }
                }
                Row { knoepfe() }
                // Mentioned stocks also above the original page: a swipeable row, logo and name
                if (erwaehnt.isNotEmpty() && onOpenSymbol != null) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        erwaehnt.forEach { (s, n) ->
                            Row(
                                Modifier.textClick(0.dp, 14.dp) { onOpenSymbol(s) }.padding(end = 14.dp).padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                InstrumentLogo(s, n, 22)
                                Spacer(Modifier.width(6.dp))
                                Text(n, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
        // At the bottom for news, otherwise right below the heading.
        val aktionen: @Composable () -> Unit = {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) { knoepfe() }
        }
        Column(Modifier.fillMaxWidth().then(if (showOriginal) Modifier.fillMaxHeight() else Modifier)) {
            if (showOriginal) leiste()
            if (!showOriginal) ReadingTheme(if (hasText) leseArt else app.tryfolio.engine.LeseHintergrund.Art.STANDARD) { Column(
                Modifier.fillMaxWidth().weight(1f, fill = false)
                    .then(if (hasText && leseArt != app.tryfolio.engine.LeseHintergrund.Art.STANDARD) Modifier.background(androidx.compose.ui.graphics.Color(leseArt.grund)) else Modifier)
                    .verticalScroll(textScroll).keepScrollPosition(textScroll).padding(bottom = 30.dp),
            ) {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(item.title, style = MaterialTheme.typography.headlineMedium.priceHeadline(), lineHeight = 32.sp)
                    Spacer(Modifier.height(10.dp))
                    if (item.published > 0) Text(Fmt.weekdayDateTime(item.published), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (item.source.isNotBlank()) Text(S.newsSource(item.source), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (hasText) ReadingBackgroundChoice(leseArt) { leseArt = it; app.tryfolio.engine.LeseHintergrundHaken.speichern(it) }
                if (actionsTop) aktionen()
                Column(Modifier.padding(horizontal = 20.dp)) {
                    if (!nurLink && item.summary.isNotBlank() && paragraphs.none { it.contains(item.summary.take(40)) }) {
                        Spacer(Modifier.height(14.dp))
                        WithFade(item.summaryGekuerzt, klein = false) {
                            BulletText("• " + item.summary, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp), color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    if (loading && !hasText && !showOriginal && textGewollt) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurface, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        Text(S.articleLoading, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                    if (hasText && !showOriginal) {
                        Spacer(Modifier.height(12.dp))
                        paragraphs.forEach { p ->
                            Text(p, style = MaterialTheme.typography.bodyLarge, lineHeight = 26.sp, modifier = Modifier.padding(vertical = 8.dp))
                        }
                    }
                    // Embedded browser missing: load once.
                    if (mitBaustein && !bausteinDa && !hasText) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            if (bausteinFehler) S.webBausteinFehler else S.webModuleOffer(WebBaustein.groesseMb),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val f = bausteinFortschritt
                        if (f == null) {
                            Text(
                                S.webBausteinLaden, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                                modifier = Modifier.textClick(0.dp) {
                                    bausteinFortschritt = 0f
                                    bausteinFehler = false
                                    scope.launch {
                                        val ok = WebBaustein.installIt { bausteinFortschritt = it }
                                        bausteinFortschritt = null
                                        if (ok) bausteinDa = true else bausteinFehler = true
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
                    } else if (mitBaustein && !hasText) {
                        Spacer(Modifier.height(14.dp))
                        if (gelesen || imFenster) Text(if (gelesen) S.webBausteinLeer else S.webBausteinImFenster, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (liest) Text(S.articleLoading, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 10.dp))
                            else if (fensterGeladen) Text(
                                S.showText, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                                modifier = Modifier.textClick(0.dp) {
                                    liest = true
                                    scope.launch {
                                        val l = runCatching { WebBaustein.articleParagraphs() }.getOrNull()
                                        if (!l.isNullOrEmpty()) paragraphs = l
                                        if (l != null) gelesen = true
                                        liest = false
                                    }
                                }.padding(vertical = 10.dp),
                            )
                            if (liest || fensterGeladen) Spacer(Modifier.padding(horizontal = 10.dp))
                            Text(
                                S.webBausteinFenster, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                                modifier = Modifier.textClick(0.dp) {
                                    scope.launch { imFenster = runCatching { WebBaustein.openArticle(item.link, item.title) }.getOrDefault(false) }
                                }.padding(vertical = 10.dp),
                            )
                        }
                    } else if ((einwilligung || haengt || bot) && !hasText && !showOriginal) {
                        Spacer(Modifier.height(14.dp))
                        Text(if (bot) app.tryfolio.i18n.Nachrichten0812Texte.t("bot.meldung") else app.tryfolio.i18n.Runde7dTexte.t("news.zustimmung"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (item.link.startsWith("http")) Text(
                            S.openInBrowser, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                            modifier = Modifier.textClick(0.dp) { runCatching { uriHandler.openUri(item.link) } }.padding(vertical = 10.dp),
                        )
                    } else if (gelesen && !hasText && !showOriginal) {
                        Spacer(Modifier.height(14.dp))
                        Text(S.lesemodusLeer, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (!nurLink && !loading && !hasText && !showOriginal && (textGewollt || keinText || Plattform.webAnsicht || !seiteZuerst)) {
                        Spacer(Modifier.height(14.dp))
                        val f = fehler
                        if (f != null) PageErrorLines(f)
                        else Text(ohneText ?: if (!keinText) S.articleNoText else S.newsOhneLesemodus, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // MarketWatch shows only the beginning without a subscription; the text is what the page shows in the window.
                    if (mitBaustein && hasText && !showOriginal && paragraphs.sumOf { it.length } < 4000) {
                        Spacer(Modifier.height(12.dp))
                        Text(S.webBausteinNurAnfang, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (fuss != null && !showOriginal) {
                        Spacer(Modifier.height(12.dp))
                        fuss()
                    }
                    if (erwaehnt.isNotEmpty() && !showOriginal && onOpenSymbol != null) {
                        Spacer(Modifier.height(18.dp))
                        RowTitle(S.nwErwaehnt)
                        // One row per stock with logo and full name, so that no name is cut off
                        Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            erwaehnt.forEach { (s, n) ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).clickable { onOpenSymbol(s) }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    InstrumentLogo(s, n, 32)
                                    Spacer(Modifier.width(12.dp))
                                    NameText(n, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
                if (!actionsTop) aktionen()
            } }
            // The web view stays at the same place in the composition so the page does not reload when switching.
            Box(if (showOriginal) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth().height(1.dp).graphicsLayer { alpha = 0f }) {
                // With existing text the page loads only when it is to be shown.
                if (!nurLink && item.link.startsWith("http") && ((text == null && !ueberSchnittstelle && !mitBaustein && textGewollt) || showOriginal)) {
                    val f = fehler
                    ArticleReader(
                        adresse = ladeAdresse,
                        wikipedia = wikipedia,
                        auslesen = text == null && !ueberSchnittstelle && liesAuto,
                        // For a rejected page the calm state takes the place of the view; it does not reload.
                        modifier = if (f != null) Modifier.size(0.dp) else Modifier.fillMaxSize(),
                        textDa = { paragraphs.size >= 2 && !loading },
                        onAbsaetze = { capture(it) },
                        onEnde = { pageFinished() },
                        onGeladen = { geladen = it; if (!it) { liest = false; fehler = null } },
                        onFehler = { fehler = it; loading = false; liest = false },
                        leseAnfrage = leseAnfrage,
                        onLesemodus = { l ->
                            if (Lesemodus.isBotCheck(l)) bot = true
                            else if (paragraphs.isEmpty() && l.isNotEmpty() && fehler == null) paragraphs = l
                            liest = false
                            gelesen = true
                            loading = false
                            showOriginal = false
                        },
                    )
                    if (f != null && showOriginal) PageRejected(
                        f, item.summary,
                        if (item.link.startsWith("http")) { { runCatching { uriHandler.openUri(item.link) } } } else null,
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    )
                }
            }
        }
    }
}

// Catalog as (ticker, name), built once; the list stays the same so that NachrichtEinordnung keeps its patterns.
private val katalogPaare: List<Pair<String, String>> by lazy { app.tryfolio.market.Catalog.get().aktien.map { it.s to it.n } }

// de.wikipedia.org becomes de.m.wikipedia.org.
internal fun mobileWikipedia(url: String): String =
    url.replaceFirst(Regex("^(https?://[a-z]{2,3})\\.wikipedia\\.org/"), "$1.m.wikipedia.org/")
