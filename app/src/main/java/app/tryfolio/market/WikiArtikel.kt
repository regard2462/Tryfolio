package app.tryfolio.market

import app.tryfolio.engine.Fehlerprotokoll
import app.tryfolio.engine.Lautschrift
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.replaceSparsam

// Ganzer Wikipedia-Artikel als lesbarer Text (Wertpapierseite, aufgeklappter Abschnitt Informationen). Quelle ist die
// Schnittstelle der Wikipedia (action=query, prop=extracts, explaintext): Text mit Zwischenueberschriften als "== Titel ==",
// ohne Bilder, Tabellen und Einzelnachweise. Der Abruf laeuft ueber den App-Client (Kennung, Sperren, Fehlerprotokoll).
// Text unter CC BY-SA 4.0: Titel, Lizenz, Link auf den Artikel und der Hinweis auf die Bearbeitung stehen im Quellenanhang.
object WikiArtikel {
    // ebene 0: Einleitung ohne Titel, sonst 1 (== Titel ==) bis 5
    class Abschnitt(val ebene: Int, val titel: String, val absaetze: List<String>)

    class Artikel(val sprache: String, val titel: String, val abschnitte: List<Abschnitt>)

    enum class Fehler { KEINER, GESPERRT, NETZ, LEER }

    class Ergebnis(val artikel: Artikel?, val fehler: Fehler)

    private val json = Json { ignoreUnknownKeys = true }
    private val SPRACHE = Regex("^[a-z]{2,3}$")
    private val KOPF = Regex("^(={2,6})\\s*(.+?)\\s*\\1$")
    private val LEER_KLAMMER = Regex("\\s*\\(\\s*[,;]?\\s*\\)")
    private val MEHRFACH = Regex("\\s+")
    private val ADRESSE = Regex("^https://([a-z]{2,3})\\.(?:m\\.)?wikipedia\\.org/")

    // Abschnitte am Ende eines Artikels, die nur Verweise oder Belege enthalten (deutsch und englisch, kleingeschrieben)
    private val BELEGE = setOf(
        "weblinks", "einzelnachweise", "literatur", "anmerkungen", "siehe auch", "fußnoten", "quellen", "belege", "nachweise",
        "references", "external links", "further reading", "notes", "see also", "sources", "citations", "bibliography", "footnotes",
        "dokumentation und rundfunkberichte", "dokumentationen", "rundfunkberichte", "videos", "documentaries",
    )
    private val BELEGE_ANFANG = listOf("weblinks", "einzelnachweise", "literatur", "anmerkungen", "external links", "further reading", "references")

    // Titel, die irgendwo Film-, Dokumentations- oder Rundfunklisten ankuendigen (Verweislisten statt Artikeltext)
    private val BELEGE_TEIL = listOf("dokumentar", "documentar", "dokumentation", "rundfunk", "künstlerische rezeption", "populärkultur", "popular culture")

    private fun beleg(titel: String): Boolean =
        titel.lowercase().let { t -> t in BELEGE || BELEGE_ANFANG.any { t.startsWith(it) } || BELEGE_TEIL.any { it in t } }

    // Klammern mit Aussprache- oder Sprachangabe im Artikelkopf: "(deutsche Aussprache, englisch)", "(anhoeren)"; nach dem
    // Entfernen der Lautschrift bleiben oft nur diese Hinweise stehen
    private val KLAMMER = Regex("""\s*\(([^()]*)\)""")
    private val AUSSPRACHE = Regex("""(?i)aussprache|anh[öo]ren|h[öo]rprobe|\bpronunciation\b|\bpronounced\b|\blisten\b|\baudio\b""")
    private val NUR_SPRACHE = Regex(
        """(?i)^[\s,;:/]*((auch|englisch|deutsch|franz[öo]sisch|spanisch|italienisch|lateinisch|britisch|amerikanisch|english|german|french|spanish|italian|latin|british|american|also)[\s,;:/]*)+$""",
    )
    private val LEER_VOR_ZEICHEN = Regex("""\s+([,.;:])""")

    private fun ohneAussprache(text: String): String {
        var t = KLAMMER.replaceSparsam(text) { m -> if (AUSSPRACHE.containsMatchIn(m.groupValues[1]) || NUR_SPRACHE.matches(m.groupValues[1])) "" else m.value }
        t = LEER_VOR_ZEICHEN.replace(t, "$1")
        return t
    }

    // Sprache aus der Adresse eines Artikels ("https://de.wikipedia.org/wiki/..."); null bei anderer Adresse
    fun sprache(url: String?): String? = ADRESSE.find(url.orEmpty())?.groupValues?.get(1)

    fun adresse(sprache: String, titel: String, enc: (String) -> String): String =
        "https://$sprache.wikipedia.org/w/api.php?action=query&prop=extracts&explaintext=1&exsectionformat=wiki&redirects=1" +
            "&format=json&formatversion=2&titles=" + enc(titel.replace('_', ' '))

    // Adresse der Versionsgeschichte (Autoren) eines Artikels
    fun verlauf(sprache: String, titel: String, enc: (String) -> String): String =
        "https://$sprache.wikipedia.org/w/index.php?title=" + enc(titel.replace(' ', '_')) + "&action=history"

    // [0.88] Englischer Titel zu einem Artikel ueber den Sprachlink (prop=langlinks); leer ohne Sprachlink
    fun englischAdresse(sprache: String, titel: String, enc: (String) -> String): String =
        "https://$sprache.wikipedia.org/w/api.php?action=query&prop=langlinks&lllang=en&lllimit=1&redirects=1&format=json&formatversion=2&titles=" +
            enc(titel.replace('_', ' '))

    fun englischerTitel(antwort: String): String? = runCatching {
        val seiten = json.parseToJsonElement(antwort).jsonObject["query"]?.jsonObject?.get("pages") as? JsonArray ?: return null
        val seite = seiten.firstOrNull() as? JsonObject ?: return null
        (seite["langlinks"] as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonObject)?.get("title")?.jsonPrimitive?.contentOrNull?.takeIf { t -> t.isNotBlank() } }
    }.getOrNull()

    private class Roh(val ebene: Int, val titel: String) { val absaetze = ArrayList<String>() }

    private fun bereinigt(zeile: String): String =
        MEHRFACH.replace(ohneAussprache(LEER_KLAMMER.replace(Lautschrift.ohne(zeile), "")), " ").trim()

    // Text der Schnittstelle in Abschnitte: Einleitung, Zwischenueberschriften mit Absaetzen. Abschnitte mit Belegen und
    // Verweisen (samt Unterabschnitten) fallen weg, ebenso Ueberschriften ohne Text darunter.
    fun aufbereiten(text: String): List<Abschnitt> {
        val roh = ArrayList<Roh>()
        var aktuell = Roh(0, "").also { roh += it }
        for (zeile in text.replace("\r", "").lines()) {
            val z = zeile.trim()
            if (z.isEmpty()) continue
            val kopf = KOPF.matchEntire(z)
            if (kopf != null) {
                aktuell = Roh((kopf.groupValues[1].length - 1).coerceIn(1, 5), bereinigt(kopf.groupValues[2])).also { roh += it }
                continue
            }
            val p = bereinigt(z)
            if (p.length >= 2) aktuell.absaetze += p
        }
        // Belege samt Unterabschnitten weglassen
        val behalten = ArrayList<Roh>()
        var sperreEbene = 0
        for (r in roh) {
            if (sperreEbene > 0) { if (r.ebene > sperreEbene) continue else sperreEbene = 0 }
            if (r.ebene > 0 && beleg(r.titel)) { sperreEbene = r.ebene; continue }
            behalten += r
        }
        // Ueberschrift ohne Text nur, wenn gleich darunter ein tieferer Abschnitt folgt
        val aus = ArrayList<Abschnitt>()
        behalten.forEachIndexed { i, r ->
            val folgt = behalten.getOrNull(i + 1)
            if (r.absaetze.isEmpty() && !(r.ebene > 0 && folgt != null && folgt.ebene > r.ebene)) return@forEachIndexed
            aus += Abschnitt(r.ebene, r.titel, r.absaetze.toList())
        }
        return aus
    }

    // Antwort der Schnittstelle (formatversion 2). null: unlesbar, Seite fehlt oder zu wenig Text (Begriffsklaerung).
    fun lesen(antwort: String, sprache: String): Artikel? = runCatching {
        val seiten = json.parseToJsonElement(antwort).jsonObject["query"]?.jsonObject?.get("pages") as? JsonArray ?: return null
        val seite = seiten.firstOrNull() as? JsonObject ?: return null
        if (seite.containsKey("missing") || seite.containsKey("invalid")) return null
        val text = seite["extract"]?.jsonPrimitive?.contentOrNull ?: return null
        val titel = seite["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val abschnitte = aufbereiten(text)
        if (abschnitte.sumOf { a -> a.absaetze.sumOf { it.length } } < 300) return null
        Artikel(sprache, titel, abschnitte)
    }.getOrNull()

    private val gemerkt = LinkedHashMap<String, Artikel>()
    private const val GEMERKT_MAX = 6

    // Schon geladener Artikel aus dem Speicher (ohne Abruf); null, wenn noch keiner geladen wurde
    fun imSpeicher(sprache: String, titel: String): Artikel? = synchronized(gemerkt) { gemerkt["$sprache:$titel"] }

    // Ganzer Weg: gemerkter Artikel, sonst Abruf und Aufbereitung. Fehler gehen ins Fehlerprotokoll (ohne Titel und Adresse).
    suspend fun laden(
        sprache: String, titel: String, enc: (String) -> String, gesperrt: () -> Boolean, holen: suspend (String) -> MarketApi.Antwort,
    ): Ergebnis {
        if (!SPRACHE.matches(sprache) || titel.isBlank()) return Ergebnis(null, Fehler.LEER)
        val schluessel = "$sprache:$titel"
        synchronized(gemerkt) { gemerkt[schluessel] }?.let { return Ergebnis(it, Fehler.KEINER) }
        if (gesperrt()) return Ergebnis(null, Fehler.GESPERRT)
        val a = holen(adresse(sprache, titel, enc))
        if (!a.ok) {
            Fehlerprotokoll.melden("wiki", "artikel " + a.code)
            return Ergebnis(null, if (a.code == 429) Fehler.GESPERRT else Fehler.NETZ)
        }
        val artikel = lesen(a.text.orEmpty(), sprache)
        if (artikel == null) {
            Fehlerprotokoll.melden("wiki", "artikel unlesbar")
            return Ergebnis(null, Fehler.LEER)
        }
        synchronized(gemerkt) {
            gemerkt[schluessel] = artikel
            while (gemerkt.size > GEMERKT_MAX) gemerkt.remove(gemerkt.keys.first())
        }
        return Ergebnis(artikel, Fehler.KEINER)
    }
}
