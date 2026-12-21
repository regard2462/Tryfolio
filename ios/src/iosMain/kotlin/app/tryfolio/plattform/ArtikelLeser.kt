package app.tryfolio.plattform

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import kotlinx.coroutines.withContext

// Loads the article page and reads the paragraphs from the HTML, by the same rules as on the desktop (there with Jsoup),
// here simplified via patterns. Pages that load their text by script or first require consent
// deliver nothing, then open in browser remains.
@Composable
fun ArtikelLeser(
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
        val liste = withContext(app.tryfolio.ios.ioDispatcher) { Artikel.lesen(adresse, wikipedia) }
        if (liste != null) aufnehmen(liste)
        ende()
    }
    Box(modifier)
}

internal object Artikel {
    private val OHNE = Regex("<(script|style|noscript|template|svg)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ABSATZ = Regex("<p(\\s[^>]*)?>(.*?)</p>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val MARKE = Regex("<[^>]+>")
    private val LEER = Regex("\\s+")
    private val STOP = Regex("cookie|Cookies|consent|Einwilligung|privacy", RegexOption.IGNORE_CASE)
    private val FUSSNOTE = Regex("\\[\\d+\\]")
    private val SUP = Regex("<sup[^>]*>.*?</sup>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ENTITAET = Regex("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z]+);")

    fun lesen(adresse: String, wikipedia: Boolean): List<String>? {
        val bytes = Netz.bytes(adresse, kennung = Netz.BROWSER) ?: return null
        val html = OHNE.replace(bytes.decodeToString(), " ")
        // If the page shows a bot check, the app only reports that (Lesemodus.botSeite), it circumvents nothing
        val seitenTitel = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)?.groupValues?.get(1).orEmpty()
        if (!wikipedia && app.tryfolio.engine.Lesemodus.botSeite(seitenTitel, text(html))) return listOf(app.tryfolio.engine.Lesemodus.BOT_MARKER)
        return if (wikipedia) wikipedia(html) else absaetze(html)
    }

    // First the article area, otherwise the whole page.
    fun absaetze(html: String): List<String> {
        val start = listOf("<article", "caas-body", "article-body", "articleBody", "<main").map { html.indexOf(it, ignoreCase = true) }
            .firstOrNull { it >= 0 } ?: 0
        val bereich = html.substring(start).let { b -> if (absaetzeIn(b).size >= 2) b else html }
        return absaetzeIn(bereich).filter { it.length > 50 && !STOP.containsMatchIn(it) }.distinct().take(60)
    }

    // Article text without footnotes, as on the desktop.
    fun wikipedia(html: String): List<String> {
        val start = html.indexOf("mw-content-text").takeIf { it >= 0 } ?: 0
        return absaetzeIn(SUP.replace(html.substring(start), "")).map { it.replace("­", "").replace(FUSSNOTE, "").trim() }
            .filter { it.length > 50 }.distinct().take(80)
    }

    private fun absaetzeIn(html: String): List<String> =
        ABSATZ.findAll(html).map { text(it.groupValues[2]) }.toList()

    private fun text(teil: String): String = entitaeten(MARKE.replace(teil, " ")).replace(LEER, " ").trim()

    private fun entitaeten(s: String): String = ENTITAET.replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)?.let { zeichen(it) } ?: m.value
            e.startsWith("#") -> e.substring(1).toIntOrNull()?.let { zeichen(it) } ?: m.value
            else -> when (e.lowercase()) {
                "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "
                "auml" -> if (e[0] == 'A') "Ä" else "ä"
                "ouml" -> if (e[0] == 'O') "Ö" else "ö"
                "uuml" -> if (e[0] == 'U') "Ü" else "ü"
                "szlig" -> "ß"; "euro" -> "€"; "ndash" -> "–"; "mdash" -> "—"; "hellip" -> "…"
                "lsquo" -> "‘"; "rsquo" -> "’"; "ldquo" -> "“"; "rdquo" -> "”"; "bdquo" -> "„"
                else -> m.value
            }
        }
    }

    private fun zeichen(c: Int): String =
        if (c in 1..0xFFFF) c.toChar().toString()
        else if (c in 0x10000..0x10FFFF) (c - 0x10000).let { charArrayOf((0xD800 + (it shr 10)).toChar(), (0xDC00 + (it and 0x3FF)).toChar()).concatToString() }
        else ""
}
