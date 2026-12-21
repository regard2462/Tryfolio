package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.AppState
import app.tryfolio.i18n.WikiArtikelTexte
import app.tryfolio.market.WikiArtikel
import app.tryfolio.market.rethrowCancellation
import app.tryfolio.ui.umbruch.Text

// Whole Wikipedia article in the app: own sheet over the security page (swiping down closes it), text with
// subheadings, at the end the source appendix (title, license, article, authors, note on the editing) and
// "Im Browser lesen" (read in browser). The security page only shows the excerpt and the line "Ganzen Artikel lesen" (read the whole article).
// The text comes from Wikipedia's API in the language of the shown excerpt (market/WikiArtikel.kt).

internal sealed class ArtikelBlock {
    class Kopf(val ebene: Int, val titel: String) : ArtikelBlock()
    class Absatz(val text: String) : ArtikelBlock()
}

internal fun articleBlocks(a: WikiArtikel.Artikel): List<ArtikelBlock> = buildList {
    for (s in a.abschnitte) {
        if (s.ebene > 0 && s.titel.isNotBlank()) add(ArtikelBlock.Kopf(s.ebene, s.titel))
        for (p in s.absaetze) add(ArtikelBlock.Absatz(p.replace(Char(0x00AD).toString(), "")))
    }
}

// Sources of the sheet: only the read article with license and authors
internal fun wikiArticleSources(url: String, sprache: String, titel: String, deutsch: Boolean): List<QuelleLink> = listOf(
    QuelleLink(WikiArtikelTexte.text(deutsch, "quelle", titel), url),
    WikiQuellen.licenseText(deutsch),
    QuelleLink(
        WikiArtikelTexte.text(deutsch, "autoren"),
        WikiArtikel.historyOf(sprache, titel) { java.net.URLEncoder.encode(it, "UTF-8") },
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WikiArticleSheet(state: AppState, url: String, onDismiss: () -> Unit) {
    val links = externalLinks()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = localSheetState(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        WikiArticleContent(url, laden = { sprache, titel -> state.fetchWikiSummary(sprache, titel) }, onBrowser = { runCatching { links.openUri(url) } }, onBrowserUrl = { u -> runCatching { links.openUri(u) } })
    }
}

// Content of the sheet without window (screenshot tests): title, text or loading note and error, source appendix, "Im Browser lesen"
@Composable
internal fun WikiArticleContent(url: String, laden: suspend (String, String) -> WikiArtikel.Ergebnis, onBrowser: () -> Unit, onBrowserUrl: ((String) -> Unit)? = null) {
    val sprache = remember(url) { WikiArtikel.detectLanguage(url) }
    val titel = remember(url) { WikiQuellen.titleFromUrl(url) }
    var versuch by remember(url) { mutableStateOf(0) }
    var ergebnis by remember(url, versuch) { mutableStateOf<WikiArtikel.Ergebnis?>(null) }
    LaunchedEffect(url, versuch) {
        ergebnis = if (sprache == null || titel == null) WikiArtikel.Ergebnis(null, WikiArtikel.Fehler.LEER)
        else rethrowCancellation { laden(sprache, titel) }.getOrNull() ?: WikiArtikel.Ergebnis(null, WikiArtikel.Fehler.NETZ)
    }
    val deutsch = app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val e = ergebnis
    val artikel = e?.artikel
    // [0.88] If there was a fallback to the English article, its language and address apply (source appendix, browser)
    val lesesprache = artikel?.sprache ?: sprache
    val leseUrl = if (artikel != null && sprache != null && artikel.sprache != sprache) app.tryfolio.market.WikiRueckfall.countryArticleUrl(artikel.sprache, artikel.titel) else url
    val bloecke = remember(artikel) { artikel?.let { articleBlocks(it) }.orEmpty() }
    val liste = rememberLazyListState()
    LazyColumn(Modifier.fillMaxWidth(), state = liste, contentPadding = PaddingValues(bottom = 16.dp)) {
            item(key = "kopf", contentType = "kopf") {
                Text(
                    artikel?.titel?.takeIf { it.isNotBlank() } ?: titel.orEmpty(),
                    style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
                )
                if (artikel != null) WikiLanguageNote(artikel.sprache, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
            }
            when {
                e == null -> item(key = "laedt", contentType = "status") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurface, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        Text(WikiArtikelTexte.t("laedt"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                artikel == null -> item(key = "fehler", contentType = "status") {
                    Column(Modifier.fillMaxWidth()) {
                        val meldung = when (e.fehler) {
                            WikiArtikel.Fehler.GESPERRT -> "gesperrt"
                            WikiArtikel.Fehler.LEER -> "leer"
                            else -> "fehler"
                        }
                        Text(WikiArtikelTexte.t(meldung), style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                        if (e.fehler != WikiArtikel.Fehler.LEER) ActionLineWide(WikiArtikelTexte.t("erneut")) { versuch++ }
                    }
                }
                else -> items(
                    count = bloecke.size,
                    key = { i -> "b$i" },
                    contentType = { i -> if (bloecke[i] is ArtikelBlock.Kopf) "ueberschrift" else "absatz" },
                ) { i ->
                    val b = bloecke[i]
                    when (b) {
                        is ArtikelBlock.Kopf -> Text(
                            b.titel,
                            style = when (b.ebene) {
                                1 -> MaterialTheme.typography.titleLarge
                                2 -> MaterialTheme.typography.titleMedium
                                else -> MaterialTheme.typography.titleSmall
                            },
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp),
                        )
                        is ArtikelBlock.Absatz -> Text(
                            b.text, style = MaterialTheme.typography.bodyLarge, lineHeight = 26.sp,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            if (artikel != null && sprache != null) item(key = "quellen", contentType = "quellen") {
                SourcesAppendix(wikiArticleSources(leseUrl, lesesprache ?: sprache, artikel.titel.ifBlank { titel.orEmpty() }, deutsch), Modifier.padding(top = 16.dp))
            }
            item(key = "browser", contentType = "aktion") {
                ActionLineWide(WikiArtikelTexte.t("browser"), onClick = { if (onBrowserUrl != null) onBrowserUrl(leseUrl) else onBrowser() })
            }
        }
}
