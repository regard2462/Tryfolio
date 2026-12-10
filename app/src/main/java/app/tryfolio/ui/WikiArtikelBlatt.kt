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
import app.tryfolio.market.ohneAbbruch
import app.tryfolio.ui.umbruch.Text

// Ganzer Wikipedia-Artikel in der App: eigenes Blatt ueber die Wertpapierseite (Wischen nach unten schliesst es), Text mit
// Zwischenueberschriften, am Ende der Quellenanhang (Titel, Lizenz, Artikel, Autoren, Hinweis auf die Bearbeitung) und
// "Im Browser lesen". Die Wertpapierseite zeigt nur den Auszug und die Zeile "Ganzen Artikel lesen".
// Der Text kommt aus der Schnittstelle der Wikipedia in der Sprache des gezeigten Auszugs (market/WikiArtikel.kt).

internal sealed class ArtikelBlock {
    class Kopf(val ebene: Int, val titel: String) : ArtikelBlock()
    class Absatz(val text: String) : ArtikelBlock()
}

internal fun artikelBloecke(a: WikiArtikel.Artikel): List<ArtikelBlock> = buildList {
    for (s in a.abschnitte) {
        if (s.ebene > 0 && s.titel.isNotBlank()) add(ArtikelBlock.Kopf(s.ebene, s.titel))
        for (p in s.absaetze) add(ArtikelBlock.Absatz(p.replace(Char(0x00AD).toString(), "")))
    }
}

// Quellen des Blatts: nur der gelesene Artikel mit Lizenz und Autoren
internal fun wikiArtikelQuellen(url: String, sprache: String, titel: String, deutsch: Boolean): List<QuelleLink> = listOf(
    QuelleLink(WikiArtikelTexte.text(deutsch, "quelle", titel), url),
    WikiQuellen.lizenz(deutsch),
    QuelleLink(
        WikiArtikelTexte.text(deutsch, "autoren"),
        WikiArtikel.verlauf(sprache, titel) { java.net.URLEncoder.encode(it, "UTF-8") },
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WikiArtikelBlatt(state: AppState, url: String, onDismiss: () -> Unit) {
    val links = externeLinks()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        WikiArtikelInhalt(url, laden = { sprache, titel -> state.wikiArtikel(sprache, titel) }, onBrowser = { runCatching { links.openUri(url) } }, onBrowserUrl = { u -> runCatching { links.openUri(u) } })
    }
}

// Inhalt des Blatts ohne Fenster (Bildtests): Titel, Text oder Ladehinweis und Fehler, Quellenanhang, "Im Browser lesen"
@Composable
internal fun WikiArtikelInhalt(url: String, laden: suspend (String, String) -> WikiArtikel.Ergebnis, onBrowser: () -> Unit, onBrowserUrl: ((String) -> Unit)? = null) {
    val sprache = remember(url) { WikiArtikel.sprache(url) }
    val titel = remember(url) { WikiQuellen.titelAusAdresse(url) }
    var versuch by remember(url) { mutableStateOf(0) }
    var ergebnis by remember(url, versuch) { mutableStateOf<WikiArtikel.Ergebnis?>(null) }
    LaunchedEffect(url, versuch) {
        ergebnis = if (sprache == null || titel == null) WikiArtikel.Ergebnis(null, WikiArtikel.Fehler.LEER)
        else ohneAbbruch { laden(sprache, titel) }.getOrNull() ?: WikiArtikel.Ergebnis(null, WikiArtikel.Fehler.NETZ)
    }
    val deutsch = app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val e = ergebnis
    val artikel = e?.artikel
    // [0.88] Wurde auf den englischen Artikel zurueckgefallen, gelten dessen Sprache und Adresse (Quellenanhang, Browser)
    val lesesprache = artikel?.sprache ?: sprache
    val leseUrl = if (artikel != null && sprache != null && artikel.sprache != sprache) app.tryfolio.market.WikiRueckfall.artikelAdresse(artikel.sprache, artikel.titel) else url
    val bloecke = remember(artikel) { artikel?.let { artikelBloecke(it) }.orEmpty() }
    val liste = rememberLazyListState()
    LazyColumn(Modifier.fillMaxWidth(), state = liste, contentPadding = PaddingValues(bottom = 16.dp)) {
            item(key = "kopf", contentType = "kopf") {
                Text(
                    artikel?.titel?.takeIf { it.isNotBlank() } ?: titel.orEmpty(),
                    style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
                )
                if (artikel != null) WikiSprachHinweis(artikel.sprache, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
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
                QuellenAnhang(wikiArtikelQuellen(leseUrl, lesesprache ?: sprache, artikel.titel.ifBlank { titel.orEmpty() }, deutsch), Modifier.padding(top = 16.dp))
            }
            item(key = "browser", contentType = "aktion") {
                ActionLineWide(WikiArtikelTexte.t("browser"), onClick = { if (onBrowserUrl != null) onBrowserUrl(leseUrl) else onBrowser() })
            }
        }
}
