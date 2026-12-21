package app.tryfolio.plattform

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import app.tryfolio.market.Rss
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

// For approved sources of the allow list (Rss.isAutoReadable) and Wikipedia, loads the page and reads the paragraphs
// from the HTML with Jsoup. For all other publisher pages nothing is fetched directly; the user opens them in the system browser.
@Composable
fun ArticleReader(
    adresse: String,
    wikipedia: Boolean,
    auslesen: Boolean,
    modifier: Modifier,
    textDa: () -> Boolean,
    onAbsaetze: (List<String>) -> Unit,
    onEnde: () -> Unit,
    // Without a web view there is no loaded page to read from.
    onGeladen: (Boolean) -> Unit = {},
    leseAnfrage: Int = 0,
    onLesemodus: (List<String>) -> Unit = {},
    // Main document rejected or not loaded: HTTP status from 400, 0 on a load error (no network, timeout,
    // certificate). Unused here without a web view.
    onFehler: (Int) -> Unit = {},
) {
    val aufnehmen by rememberUpdatedState(onAbsaetze)
    val ende by rememberUpdatedState(onEnde)
    LaunchedEffect(adresse, auslesen) {
        if (!auslesen) return@LaunchedEffect
        if (!Artikel.allowed(adresse, wikipedia)) {
            ende()
            return@LaunchedEffect
        }
        val liste = withContext(Dispatchers.IO) { Artikel.readFrom(adresse, wikipedia) }
        if (liste != null) aufnehmen(liste)
        ende()
    }
    Box(modifier)
}

internal object Artikel {
    // Only hosts on the allow list (authorities, central banks, Wikipedia, approved full-text blogs) may be read directly
    // on the computer; all other pages point to the system browser.
    fun allowed(adresse: String, wikipedia: Boolean = false): Boolean =
        (wikipedia || Rss.isAutoReadable(adresse)) && !Rss.isHeadlineOnly(adresse) && !Rss.isReaderModeBlocked(adresse)

    fun readFrom(adresse: String, wikipedia: Boolean): List<String>? {
        if (!allowed(adresse, wikipedia)) return null
        val bytes = Netz.bytes(adresse, kennung = Netz.BROWSER) ?: return null
        val doc = runCatching { Jsoup.parse(bytes.inputStream(), null, adresse) }.getOrNull() ?: return null
        return if (wikipedia) wikipediaOf(doc) else paragraphsOf(doc)
    }

    // First the article area, otherwise the page, like EXTRACT_SCRIPT.
    fun paragraphsOf(doc: Document): List<String> {
        // Paywall: the page itself declares that it is not freely accessible, or the text is only hidden in the markup.
        // Then the app reads nothing (open in browser) and reads no hidden full text.
        if (isPaywalled(doc)) return emptyList()
        // If the page shows a bot check, the app only reports that (Lesemodus.isBotPage), it circumvents nothing
        if (app.tryfolio.engine.Lesemodus.isBotPage(doc.title(), doc.body().text())) return listOf(app.tryfolio.engine.Lesemodus.BOT_MARKER)
        doc.select(VERBORGEN).remove()
        val wurzeln = listOf("article", "[class*=caas-body]", "[class*=article-body]", "[class*=articleBody]", "[itemprop=articleBody]", "main")
        val root: Element = wurzeln.firstNotNullOfOrNull { sel -> doc.selectFirst(sel)?.takeIf { it.select("p, [data-testid^=paragraph-]").size >= 2 } } ?: doc.body()
        val stop = Regex("cookie|Cookies|consent|Einwilligung|privacy", RegexOption.IGNORE_CASE)
        return root.select("p, [data-testid^=paragraph-]").map { it.text().replace(Regex("\\s+"), " ").trim() }
            .filter { it.length > 50 && !stop.containsMatchIn(it) }
            .distinct().take(60)
    }

    private val VERBORGEN = "[hidden], [aria-hidden=true], [style*=display:none], [style*=\"display: none\"], [style*=visibility:hidden], [class*=paywall], [class*=premium-content]"
    private val NICHT_FREI = Regex("\"isAccessibleForFree\"\\s*:\\s*\"?false", RegexOption.IGNORE_CASE)

    // Structured statement of the page (JSON-LD) that the article is not freely accessible; its content is not read.
    fun isPaywalled(doc: Document): Boolean = doc.select("script[type=application/ld+json]").any { NICHT_FREI.containsMatchIn(it.data()) }

    // Article text without style, script, footnotes and edit links, like WIKI_SCRIPT.
    fun wikipediaOf(doc: Document): List<String> {
        val root = doc.selectFirst("#mw-content-text") ?: doc.body()
        return root.select("p, [data-testid^=paragraph-]").map { p ->
            val c = p.clone()
            c.select("style, script, sup, .mw-editsection, .noprint").remove()
            c.text().replace("­", "").replace(Regex("\\[\\d+\\]"), "").replace(Regex("\\s+"), " ").trim()
        }.filter { it.length > 50 }.distinct().take(80)
    }
}
