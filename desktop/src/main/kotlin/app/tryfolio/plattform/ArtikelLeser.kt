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

// Laedt fuer freigegebene Quellen der Positivliste (Rss.automatischLesen) und Wikipedia die Seite und liest die Absaetze
// mit Jsoup aus dem HTML. Fuer alle anderen Verlagsseiten wird nichts direkt abgerufen; der Nutzer oeffnet sie im Systembrowser.
@Composable
fun ArtikelLeser(
    adresse: String,
    wikipedia: Boolean,
    auslesen: Boolean,
    modifier: Modifier,
    textDa: () -> Boolean,
    onAbsaetze: (List<String>) -> Unit,
    onEnde: () -> Unit,
    // Ohne Web-Ansicht gibt es keine geladene Seite, aus der sich lesen liesse.
    onGeladen: (Boolean) -> Unit = {},
    leseAnfrage: Int = 0,
    onLesemodus: (List<String>) -> Unit = {},
    // Hauptdokument abgewiesen oder nicht geladen: HTTP-Status ab 400, 0 bei Ladefehler (kein Netz, Zeitueberschreitung,
    // Zertifikat). Hier ohne Web-Ansicht unbenutzt.
    onFehler: (Int) -> Unit = {},
) {
    val aufnehmen by rememberUpdatedState(onAbsaetze)
    val ende by rememberUpdatedState(onEnde)
    LaunchedEffect(adresse, auslesen) {
        if (!auslesen) return@LaunchedEffect
        if (!Artikel.erlaubt(adresse, wikipedia)) {
            ende()
            return@LaunchedEffect
        }
        val liste = withContext(Dispatchers.IO) { Artikel.lesen(adresse, wikipedia) }
        if (liste != null) aufnehmen(liste)
        ende()
    }
    Box(modifier)
}

internal object Artikel {
    // Nur Hosts der Positivliste (Behoerden, Notenbanken, Wikipedia, freigegebene Volltext-Blogs) duerfen am Rechner direkt
    // gelesen werden; alle anderen Seiten verweisen auf den Systembrowser.
    fun erlaubt(adresse: String, wikipedia: Boolean = false): Boolean =
        (wikipedia || Rss.automatischLesen(adresse)) && !Rss.nurSchlagzeile(adresse) && !Rss.keinLesemodus(adresse)

    fun lesen(adresse: String, wikipedia: Boolean): List<String>? {
        if (!erlaubt(adresse, wikipedia)) return null
        val bytes = Netz.bytes(adresse, kennung = Netz.BROWSER) ?: return null
        val doc = runCatching { Jsoup.parse(bytes.inputStream(), null, adresse) }.getOrNull() ?: return null
        return if (wikipedia) wikipedia(doc) else absaetze(doc)
    }

    // Zuerst der Artikelbereich, sonst die Seite, wie EXTRACT_SCRIPT.
    fun absaetze(doc: Document): List<String> {
        // Bezahlschranke: Die Seite meldet sich selbst als nicht frei zugaenglich, oder der Text steht nur versteckt im Markup.
        // Dann liest die App nichts (Im Browser oeffnen) und liest keinen verborgenen Volltext.
        if (bezahlt(doc)) return emptyList()
        // Zeigt die Seite eine Bot-Pruefung, meldet die App nur das (Lesemodus.botSeite), sie umgeht nichts
        if (app.tryfolio.engine.Lesemodus.botSeite(doc.title(), doc.body().text())) return listOf(app.tryfolio.engine.Lesemodus.BOT_MARKER)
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

    // Strukturierte Angabe der Seite (JSON-LD), dass der Artikel nicht frei zugaenglich ist; ihr Inhalt wird nicht gelesen.
    fun bezahlt(doc: Document): Boolean = doc.select("script[type=application/ld+json]").any { NICHT_FREI.containsMatchIn(it.data()) }

    // Artikeltext ohne style, script, Fussnoten und Bearbeiten-Links, wie WIKI_SCRIPT.
    fun wikipedia(doc: Document): List<String> {
        val root = doc.selectFirst("#mw-content-text") ?: doc.body()
        return root.select("p, [data-testid^=paragraph-]").map { p ->
            val c = p.clone()
            c.select("style, script, sup, .mw-editsection, .noprint").remove()
            c.text().replace("­", "").replace(Regex("\\[\\d+\\]"), "").replace(Regex("\\s+"), " ").trim()
        }.filter { it.length > 50 }.distinct().take(80)
    }
}
