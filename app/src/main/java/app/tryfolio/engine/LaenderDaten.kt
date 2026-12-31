package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Country data from Wikidata (CC0), bundled in assets/globus/laenderdaten.json and checked by hand: capital,
// head of state, head of government, form of government, currency, memberships. Per field a text or [english, german].
// Plus wiki-wirtschaft.json: per country the titles of the Wikipedia articles "Wirtschaft von ..." and of the country article.
object LaenderDaten {
    data class Eintrag(
        val hauptstadt: String?, val waehrung: String?, val oberhaupt: String?, val regierungschef: String?,
        // Basic form of the form of government (see Strings), without the addition Bundesstaat
        val form: String?, val bundesstaat: Boolean, val mitglieder: List<String>,
    )

    data class Datei(val stand: String, val laender: Map<String, Eintrag>)

    // Memberships the sheet knows, in this order
    val ORGANISATIONEN = listOf("EU", "EURO", "NATO", "G7", "G20", "OPEC", "BRICS", "OECD", "ASEAN", "MERCOSUR", "GOLF", "AU")

    private val json = Json { ignoreUnknownKeys = true }

    private fun text(e: JsonElement?, de: Boolean): String? = when (e) {
        is JsonPrimitive -> e.contentOrNull
        is JsonArray -> (if (de) e.getOrNull(1) else e.getOrNull(0))?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: e.getOrNull(0)?.jsonPrimitive?.contentOrNull
        else -> null
    }?.takeIf { it.isNotBlank() }

    fun readFrom(text: String, de: Boolean): Datei? = runCatching {
        val w = json.parseToJsonElement(text).jsonObject
        val aus = HashMap<String, Eintrag>()
        for ((a2, v) in w["l"]!!.jsonObject) {
            val o = v as? JsonObject ?: continue
            val f = o["f"]?.jsonPrimitive?.contentOrNull
            aus[a2] = Eintrag(
                text(o["h"], de), text(o["w"], de), text(o["s"], de), text(o["r"], de),
                f?.substringBefore('+'), f?.endsWith("+B") == true,
                o["m"]?.jsonPrimitive?.contentOrNull?.split(',')?.filter { it in ORGANISATIONEN }.orEmpty(),
            )
        }
        Datei(w["stand"]?.jsonPrimitive?.contentOrNull.orEmpty(), aus)
    }.getOrNull()

    // Persons (head of state, head of government) age quickly: from six months after the state of the file they appear with the
    // state ("... (Stand 11/2026)") instead of as the present.
    fun agedContent(d: Datei, de: Boolean, jetzt: Long): Datei {
        val marke = Alter.markOf(d.stand)
        if (marke.isEmpty() || Alter.zustand(d.stand, Alter.LAENDER_PERSONEN, jetzt) == Alter.Zustand.FRISCH) return d
        val zusatz = " (" + (if (de) "Stand " else "as of ") + marke + ")"
        return Datei(d.stand, d.laender.mapValues { (_, e) -> e.copy(oberhaupt = e.oberhaupt?.plus(zusatz), regierungschef = e.regierungschef?.plus(zusatz)) })
    }

    // Wikipedia titles: language and title of the economy article (German, else English) and of the country article.
    data class Artikel(val sprache: String, val titel: String)
    data class WikiTitel(val wirtschaft: Artikel?, val land: Artikel?)

    fun parseWikiTitle(text: String, a2: String, de: Boolean): WikiTitel? = runCatching {
        val a = json.parseToJsonElement(text).jsonObject["t"]!!.jsonObject[a2] as? JsonArray ?: return null
        fun s(i: Int) = a.getOrNull(i)?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        fun choiceOf(d: String?, e: String?): Artikel? = when {
            de && d != null -> Artikel("de", d)
            e != null -> Artikel("en", e)
            d != null -> Artikel("de", d)
            else -> null
        }
        WikiTitel(choiceOf(s(0), s(1)), choiceOf(s(2), s(3)))
    }.getOrNull()

    // Summary of the Wikipedia REST interface: extract and address of the article.
    data class Auszug(val text: String, val adresse: String)

    fun excerptOf(antwort: String): Auszug? = runCatching {
        val o = json.parseToJsonElement(antwort).jsonObject
        val t = o["extract"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val url = o["content_urls"]?.jsonObject?.get("desktop")?.jsonObject?.get("page")?.jsonPrimitive?.contentOrNull.orEmpty()
        Auszug(Lautschrift.withoutFilter(t), url)
    }.getOrNull()

    fun extractUrl(sprache: String, titel: String): String =
        "https://$sprache.wikipedia.org/api/rest_v1/page/summary/" + java.net.URLEncoder.encode(titel.replace(' ', '_'), "UTF-8").replace("+", "%20")

    fun countryArticleUrl(sprache: String, titel: String): String =
        "https://$sprache.wikipedia.org/wiki/" + java.net.URLEncoder.encode(titel.replace(' ', '_'), "UTF-8").replace("+", "%20").replace("%3A", ":").replace("%2C", ",")

    // Shortens at the end of a sentence to at most max characters. A period after an abbreviation or number (e.g. "Mrd.", "5.") does not count
    // as end of sentence. If even the first sentence is longer, it is shortened at the last word end before max.
    fun trimDown(text: String, max: Int = 600): String {
        if (text.length <= max) return text
        var ende = -1
        var i = 0
        while (i < text.length && i < max) {
            val c = text[i]
            if ((c == '.' || c == '!' || c == '?') && i + 1 < text.length && text[i + 1] == ' ' && i + 2 < text.length && text[i + 2].isUpperCase()) {
                val wort = text.substring(0, i).substringAfterLast(' ')
                val abkuerzung = c == '.' && (wort.length <= 3 || wort.all { it.isDigit() } || wort.endsWith("Mrd") || wort.endsWith("Mio") || wort.endsWith("Bio"))
                if (!abkuerzung) ende = i
            }
            i++
        }
        if (ende > 0) return text.substring(0, ende + 1)
        val schnitt = text.lastIndexOf(' ', max - 1).takeIf { it > 0 } ?: (max - 1)
        return text.substring(0, schnitt).trimEnd(',', ';', ':', ' ') + "."
    }

    // [0.78] Titles for the economy part: the economy article only in the app's language, the country article in the
    // app's language and otherwise in the other. If the own economy article is missing, the section of the country article is shown.
    fun parseOwnWikiTitle(text: String, a2: String, de: Boolean): WikiTitel? = runCatching {
        val a = json.parseToJsonElement(text).jsonObject["t"]!!.jsonObject[a2] as? JsonArray ?: return null
        fun s(i: Int) = a.getOrNull(i)?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val sprache = if (de) "de" else "en"
        val eigen = s(if (de) 0 else 1)?.let { Artikel(sprache, it) }
        val land = s(if (de) 2 else 3)?.let { Artikel(sprache, it) } ?: s(if (de) 3 else 2)?.let { Artikel(if (de) "en" else "de", it) }
        WikiTitel(eigen, land)
    }.getOrNull()

    // Title and kind of the page the summary really delivers (after a redirect the target article).
    fun extractTitle(antwort: String): String? = runCatching {
        val o = json.parseToJsonElement(antwort).jsonObject
        if (o["type"]?.jsonPrimitive?.contentOrNull == "disambiguation") return null
        o["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun isSameAs(a: String, b: String) = a.replace('_', ' ').trim().equals(b.replace('_', ' ').trim(), ignoreCase = true)

    // Whether the delivered page is the economy article: the requested title itself or another economy article.
    // A redirect to the country article (whose introduction says nothing about the economy) does not count.
    fun isEconomyArticle(geliefert: String?, angefragt: String, land: String?): Boolean {
        if (geliefert == null) return false
        if (land != null && isSameAs(geliefert, land)) return false
        if (isSameAs(geliefert, angefragt)) return true
        val t = geliefert.lowercase()
        return "wirtschaft" in t || "economy" in t
    }

    // Whole text of an article without markup, headings as "== Title ==" (Wikimedia interface, TextExtracts).
    fun articleTextUrl(sprache: String, titel: String): String =
        "https://$sprache.wikipedia.org/w/api.php?action=query&prop=extracts&explaintext=1&exsectionformat=wiki&redirects=1&format=json&formatversion=2&titles=" +
            java.net.URLEncoder.encode(titel.replace(' ', '_'), "UTF-8")

    // Response to articleTextUrl: title of the page, its text and the section a redirect points to.
    data class Seite(val titel: String, val text: String, val abschnitt: String?)

    fun pageFor(antwort: String): Seite? = runCatching {
        val q = json.parseToJsonElement(antwort).jsonObject["query"]!!.jsonObject
        val p = (q["pages"] as JsonArray).firstOrNull() as? JsonObject ?: return null
        val text = p["extract"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val ziel = (q["redirects"] as? JsonArray)?.lastOrNull()?.jsonObject?.get("tofragment")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        Seite(p["title"]?.jsonPrimitive?.contentOrNull.orEmpty(), Lautschrift.withoutFilter(text), ziel)
    }.getOrNull()

    // Headings of the economy part in the country article, per language.
    fun economySectionNames(sprache: String): List<String> = if (sprache == "de") listOf("Wirtschaft") else listOf("Economy")

    private val KOPF = Regex("^(=+)\\s*(.*?)\\s*=+\\s*$")

    // Section of a country article: top-level heading that equals one of the names or begins with it
    // ("Wirtschaft und Infrastruktur"); the exact heading takes precedence. Delivers heading and running text without the
    // subheadings; null without such a section or without text in it.
    data class Abschnitt(val kopf: String, val text: String)

    fun sectionOf(text: String, namen: List<String>): Abschnitt? {
        val zeilen = text.split('\n')
        // Level 2 headings with line number
        val koepfe = zeilen.mapIndexedNotNull { i, z -> KOPF.find(z.trim())?.takeIf { it.groupValues[1].length == 2 }?.let { i to it.groupValues[2] } }
        val genau = koepfe.firstOrNull { (_, k) -> namen.any { it.isNotBlank() && k.equals(it, ignoreCase = true) } }
        val treffer = genau ?: koepfe.firstOrNull { (_, k) -> namen.any { it.isNotBlank() && k.startsWith(it, ignoreCase = true) } } ?: return null
        val ende = koepfe.firstOrNull { it.first > treffer.first }?.first ?: zeilen.size
        val absaetze = zeilen.subList(treffer.first + 1, ende).map { it.trim() }.filter { it.isNotEmpty() && KOPF.find(it) == null }
        if (absaetze.isEmpty()) return null
        return Abschnitt(treffer.second, absaetze.joinToString(" "))
    }

    // Address of the section in the article (anchor as on the page).
    fun sectionUrl(sprache: String, titel: String, kopf: String): String =
        countryArticleUrl(sprache, titel) + "#" + java.net.URLEncoder.encode(kopf.replace(' ', '_'), "UTF-8").replace("+", "_")

    // Wikipedia extracts stay stored for a week.
    const val GUELTIG_MS = 7 * 24 * 3_600_000L
}
