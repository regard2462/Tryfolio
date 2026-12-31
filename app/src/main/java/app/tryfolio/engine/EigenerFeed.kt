package app.tryfolio.engine

import app.tryfolio.data.MITTEILUNG_ALLE
import app.tryfolio.data.MITTEILUNG_AUS
import app.tryfolio.data.MITTEILUNG_EIGENE
import app.tryfolio.data.MITTEILUNG_EIGENE_WICHTIGE
import app.tryfolio.data.MITTEILUNG_QUELLEN
import app.tryfolio.market.Rss

// Own feeds of the news page (5.96): each feed combines selected sources of the app and own
// RSS or Atom feeds into its own category. Stored as text with one
// line per record, fields separated by tabs: F with identifier, name and notify flag begins a
// feed, Q names a selected source of the app, Z an own feed source of the last started feed.
object EigenerFeed {

    // Limits and lengths of the own feeds.
    const val MAX_FEEDS = 12
    const val MAX_ZUGAENGE = 20
    const val MAX_NAME = 40
    const val MAX_ADRESSE = 400

    // Key prefix of the own sources as Rss.Quelle
    const val PRAEFIX = "feed:"

    // Own source: address of an RSS or Atom feed with display name.
    data class Zugang(val titel: String, val adresse: String)

    // Own feed: identifier, name, selected sources of the app, own sources and notify flag for notifications.
    data class Feed(
        val kennung: String, val name: String, val quellen: List<String> = emptyList(),
        val zugaenge: List<Zugang> = emptyList(), val melden: Boolean = true,
    )

    // Replace tabs and line breaks with spaces so that the storage text stays line-based.
    private fun sanitized(s: String): String = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    // Storage text of the feeds: one record per line, fields separated by tabs.
    fun text(feeds: List<Feed>): String {
        val zeilen = mutableListOf<String>()
        for (f in feeds) {
            zeilen += "F\t" + sanitized(f.kennung) + "\t" + sanitized(f.name) + "\t" + if (f.melden) "1" else "0"
            for (q in f.quellen) zeilen += "Q\t" + sanitized(q)
            for (z in f.zugaenge) zeilen += "Z\t" + sanitized(z.titel) + "\t" + z.adresse
        }
        return zeilen.joinToString("\n")
    }

    // Read the storage text. Broken lines have no effect, invalid feeds and sources are dropped.
    fun readFrom(text: String): List<Feed> {
        val feeds = mutableListOf<Feed>()
        val kennungen = HashSet<String>()
        var aktuell: Feed? = null
        for (zeile in text.lines()) {
            val teile = zeile.split('\t')
            when (teile[0]) {
                "F" -> {
                    aktuell = null
                    if (feeds.size >= MAX_FEEDS || (teile.size != 3 && teile.size != 4)) continue
                    val kennung = teile[1]
                    val name = teile[2].take(MAX_NAME)
                    if (kennung.isEmpty() || name.isBlank() || kennung in kennungen) continue
                    val neu = Feed(kennung, name, emptyList(), emptyList(), teile.size < 4 || teile[3] != "0")
                    kennungen += kennung
                    feeds += neu
                    aktuell = neu
                }
                "Q" -> {
                    val f = aktuell ?: continue
                    if (teile.size == 2 && teile[1].isNotEmpty() && teile[1] !in f.quellen) {
                        val neu = f.copy(quellen = f.quellen + teile[1])
                        feeds[feeds.size - 1] = neu
                        aktuell = neu
                    }
                }
                "Z" -> {
                    val f = aktuell ?: continue
                    if (teile.size != 3) continue
                    val bereinigteAdresse = addressFrom(teile[2]).adresse ?: continue
                    if (f.zugaenge.any { it.adresse == bereinigteAdresse } || f.zugaenge.size >= MAX_ZUGAENGE) continue
                    val neu = f.copy(zugaenge = f.zugaenge + Zugang(teile[1], bereinigteAdresse))
                    feeds[feeds.size - 1] = neu
                    aktuell = neu
                }
            }
        }
        return feeds
    }

    // New identifier from the time in base 36, if necessary with a suffix until it is still free.
    fun newDeviceId(feeds: List<Feed>, jetzt: Long): String {
        val vergeben = feeds.mapTo(HashSet()) { it.kennung }
        var k = "f" + jetzt.toString(36)
        if (k in vergeben) {
            var n = 2
            while (k + "-" + n in vergeben) n++
            k += "-" + n
        }
        return k
    }

    // Clean up a feed for saving: name shortened, sources and own sources without empties and duplicates.
    fun cleaned(feed: Feed): Feed {
        val zugaenge = mutableListOf<Zugang>()
        for (z in feed.zugaenge) {
            if (zugaenge.size >= MAX_ZUGAENGE) break
            if (zugaenge.any { it.adresse == z.adresse }) continue
            zugaenge += z
        }
        return feed.copy(
            name = sanitized(feed.name).trim().take(MAX_NAME),
            quellen = feed.quellen.map { sanitized(it).trim() }.filter { it.isNotEmpty() }.distinct(),
            zugaenge = zugaenge,
        )
    }

    // Whether the feed can be accepted: name present and at least one source or one own source.
    fun validated(feed: Feed): Boolean =
        feed.name.trim().isNotEmpty() && (feed.quellen.isNotEmpty() || feed.zugaenge.isNotEmpty())

    // Accept the feed cleaned up: replace the same identifier at the same position, otherwise append at the end.
    fun persist(feeds: List<Feed>, feed: Feed): List<Feed> {
        val b = cleaned(feed)
        if (!validated(b)) return feeds
        val stelle = feeds.indexOfFirst { it.kennung == b.kennung }
        if (stelle >= 0) {
            val ergebnis = feeds.toMutableList()
            ergebnis[stelle] = b
            return ergebnis
        }
        return if (feeds.size < MAX_FEEDS) feeds + b else feeds
    }

    // Remove the feed with this identifier.
    fun removeEntry(feeds: List<Feed>, kennung: String): List<Feed> = feeds.filter { it.kennung != kennung }

    // Length of the name of an own source
    const val MAX_ZUGANG_NAME = 80

    // Own source with a new name: cleaned and shortened, an empty name stays empty (the display then uses the host of the address).
    fun renamedAccess(z: Zugang, name: String): Zugang = z.copy(titel = sanitized(name).trim().take(MAX_ZUGANG_NAME))

    // Append an own source: the same address only once, title cleaned, at most MAX_ZUGAENGE sources.
    fun withAccess(feed: Feed, z: Zugang): Feed {
        if (feed.zugaenge.any { it.adresse == z.adresse } || feed.zugaenge.size >= MAX_ZUGAENGE) return feed
        return feed.copy(zugaenge = feed.zugaenge + Zugang(sanitized(z.titel).trim().take(80), z.adresse))
    }

    // Address check when adding an own source
    enum class Fehler { LEER, SCHEMA, ZUGANGSDATEN, UNGUELTIG }

    // Cleaned address or error, exactly one of the two is set.
    data class Adresse(val adresse: String?, val fehler: Fehler?)

    // Patterns for a scheme like javascript: at the start, whitespace and a single label of a host.
    private val SCHEMA_ANFANG = Regex("""^[A-Za-z][A-Za-z0-9+.-]*:""")
    private val LEERRAUM = Regex("""\s""")
    private val LABEL = Regex("""^[\p{L}0-9-]{1,63}$""")

    // Names of query parameters that contain credentials
    private val ZUGANGS_NAMEN = setOf(
        "password", "passwort", "pass", "pwd", "token", "access_token", "auth", "auth_token",
        "apikey", "api_key", "api-key", "key", "secret", "client_secret", "session", "sid",
    )

    // Check and clean an address: only http and https, complete host, without credentials.
    fun addressFrom(eingabe: String): Adresse {
        val e = eingabe.trim()
        if (e.isEmpty() || e.equals("http://", true) || e.equals("https://", true)) return Adresse(null, Fehler.LEER)
        if (e.length > MAX_ADRESSE || LEERRAUM.containsMatchIn(e)) return Adresse(null, Fehler.UNGUELTIG)
        val schema: String
        var rest: String
        val trenner = e.indexOf("://")
        if (trenner >= 0) {
            schema = e.substring(0, trenner).lowercase()
            if (schema != "http" && schema != "https") return Adresse(null, Fehler.SCHEMA)
            rest = e.substring(trenner + 3)
        } else {
            val anfang = SCHEMA_ANFANG.find(e)
            if (anfang != null) {
                val danach = e.substring(anfang.value.length)
                if (danach.isNotEmpty() && !danach[0].isDigit()) return Adresse(null, Fehler.SCHEMA)
            }
            schema = "https"
            rest = e
        }
        var pfad = ""
        var autoritaet = rest
        val grenze = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        if (grenze >= 0) {
            autoritaet = rest.substring(0, grenze)
            pfad = rest.substring(grenze)
        }
        val raute = pfad.indexOf('#')
        if (raute >= 0) pfad = pfad.substring(0, raute)
        if (autoritaet.contains('@')) return Adresse(null, Fehler.ZUGANGSDATEN)
        var host = autoritaet
        var port = ""
        val doppelpunkt = autoritaet.lastIndexOf(':')
        if (doppelpunkt >= 0) {
            host = autoritaet.substring(0, doppelpunkt)
            port = autoritaet.substring(doppelpunkt + 1)
            if (port.isEmpty() || !port.all { it.isDigit() }) return Adresse(null, Fehler.UNGUELTIG)
            val nummer = port.toIntOrNull() ?: return Adresse(null, Fehler.UNGUELTIG)
            if (nummer < 1 || nummer > 65535) return Adresse(null, Fehler.UNGUELTIG)
        }
        val hostKlein = host.lowercase()
        val labels = hostKlein.split('.')
        if (labels.size < 2 || labels.any { it.startsWith("-") || it.endsWith("-") || !LABEL.matches(it) }) return Adresse(null, Fehler.UNGUELTIG)
        val frage = pfad.indexOf('?')
        if (frage >= 0) {
            for (teil in pfad.substring(frage + 1).split('&')) {
                if (teil.substringBefore('=').lowercase() in ZUGANGS_NAMEN) return Adresse(null, Fehler.ZUGANGSDATEN)
            }
        }
        return Adresse(schema + "://" + hostKlein + (if (port.isEmpty()) "" else ":$port") + pfad, null)
    }

    // Patterns for the end of the feed header, the image block and the title inside it.
    private val EINTRAG_ANFANG = Regex("<item|<entry", RegexOption.IGNORE_CASE)
    private val BILD_BLOCK = Regex("""<image[^>]*>[\s\S]*?</image>""", RegexOption.IGNORE_CASE)
    private val TITEL_BLOCK = Regex("""<title[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)

    // Title of the feed: first title element before the first entry, without the title of the image.
    fun feedTitle(xml: String): String {
        val grenze = EINTRAG_ANFANG.find(xml)?.range?.first ?: xml.length
        val kopf = xml.substring(0, grenze)
        val ohneBild = BILD_BLOCK.replace(kopf, "")
        val titel = TITEL_BLOCK.find(ohneBild)?.groupValues?.get(1) ?: return ""
        return Rss.toPlainText(titel).trim().take(80)
    }

    // Root element of a feed: rss, feed (Atom) or rdf:RDF at the start of the text, without prolog and comments before it
    private val FEED_WURZEL = Regex("""^\s*(<\?xml[^>]*\?>\s*|<!--[\s\S]*?-->\s*|<!DOCTYPE[^>]*>\s*|<\?xml-stylesheet[^>]*\?>\s*)*<(rss|feed|rdf:RDF)[\s>]""", RegexOption.IGNORE_CASE)

    // Whether the text is an RSS or Atom feed, even without entries (an empty feed is a valid feed).
    fun isFeedText(xml: String): Boolean = FEED_WURZEL.containsMatchIn(xml.trimStart('\uFEFF').take(4000))

    // Discovery (0.88): if there is no feed under the input, the app searches on the page itself. First the links in the head of the
    // page (link rel=alternate with type RSS, Atom or XML), then a few common paths, at most MAX_KANDIDATEN
    // addresses. Addresses on another host only count with https. Pure computation, the fetch is in NewsRepository.
    const val MAX_KANDIDATEN = 6
    const val MAX_HTML = 200_000
    private val GEBRAEUCHLICHE_PFADE = listOf("/feed/", "/feed", "/rss.xml", "/rss", "/feed.xml", "/atom.xml")
    private val LINK_TAG = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val ATTRIBUT = Regex("([a-zA-Z:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>\"']+))")

    private fun attribute(tag: String): Map<String, String> {
        val aus = HashMap<String, String>()
        for (m in ATTRIBUT.findAll(tag)) {
            val wert = m.groupValues[2].ifEmpty { m.groupValues[3] }.ifEmpty { m.groupValues[4] }
            aus.putIfAbsent(m.groupValues[1].lowercase(), wert.trim())
        }
        return aus
    }

    // Resolve href against the page: absolute, without scheme (//host/pfad), from the root (/pfad) or relative to the page's path.
    internal fun resolvedUrl(basis: String, href: String): String? {
        val h = href.trim().replace("&amp;", "&")
        if (h.isEmpty()) return null
        val trenner = basis.indexOf("://")
        if (trenner < 0) return null
        val schema = basis.substring(0, trenner)
        val rest = basis.substring(trenner + 3)
        val ende = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val hostTeil = if (ende < 0) rest else rest.substring(0, ende)
        val pfad = (if (ende < 0) "" else rest.substring(ende)).substringBefore('#').substringBefore('?')
        return when {
            h.startsWith("http://", true) || h.startsWith("https://", true) -> h
            h.startsWith("//") -> "$schema:$h"
            h.startsWith("/") -> "$schema://$hostTeil$h"
            h.contains(":") && !h.startsWith(".") -> null
            else -> "$schema://$hostTeil" + pfad.substringBeforeLast('/', "") + "/" + h
        }
    }

    // Addresses under which a feed could be, in fetch order. eingabe is the checked address of the page,
    // html its text (at most MAX_HTML characters are read).
    fun candidatesFor(eingabe: String, html: String): List<String> {
        val seite = addressFrom(eingabe).adresse ?: return emptyList()
        val host = hostOf(seite)
        val verweise = LINK_TAG.findAllSparingly(html.take(MAX_HTML)).mapNotNull { m ->
            val a = attribute(m.value)
            val rel = a["rel"].orEmpty().lowercase()
            val typ = a["type"].orEmpty().lowercase()
            if ("alternate" !in rel || !(typ.contains("rss") || typ.contains("atom") || typ.contains("xml"))) return@mapNotNull null
            resolvedUrl(seite, a["href"].orEmpty())
        }.toList()
        val schema = seite.substringBefore("://")
        val pfade = GEBRAEUCHLICHE_PFADE.map { "$schema://${seite.substringAfter("://").substringBefore('/').substringBefore('?')}$it" }
        val aus = ArrayList<String>()
        val gesehen = HashSet<String>()
        gesehen += normal(seite)
        for (k in verweise + pfade) {
            val sauber = addressFrom(k).adresse ?: continue
            // Another host only via https
            if (hostOf(sauber) != host && !sauber.startsWith("https://")) continue
            if (!gesehen.add(normal(sauber))) continue
            aus += sauber
            if (aus.size >= MAX_KANDIDATEN) break
        }
        return aus
    }

    private fun hostOf(adresse: String): String =
        adresse.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').lowercase().removePrefix("www.")

    // Whether the response is a web page (and not a feed or error text): only there is searching for links worthwhile.
    fun isWebPage(text: String): Boolean {
        val kopf = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').take(2000).lowercase()
        return kopf.startsWith("<!doctype html") || kopf.contains("<html")
    }

    // Whether the response is a block against automated requests (HTTP 401, 403, 429). The app never circumvents it.
    fun isAccessDenied(status: Int): Boolean = status == 401 || status == 403 || status == 429

    // Whether the source is an own source.
    fun isCustomAccess(q: Rss.Quelle): Boolean = q.schluessel.startsWith(PRAEFIX)

    // Address for comparison: without scheme, host lowercase without leading www., without trailing slash.
    private fun normal(adresse: String): String {
        var a = adresse
        val trenner = a.indexOf("://")
        if (trenner >= 0) a = a.substring(trenner + 3)
        val grenze = a.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val hostTeil = if (grenze < 0) a else a.substring(0, grenze)
        val rest = if (grenze < 0) "" else a.substring(grenze)
        var host = hostTeil.substringBefore(':').lowercase()
        if (host.startsWith("www.")) host = host.substring(4)
        val ganz = host + rest
        return if (ganz.endsWith("/")) ganz.dropLast(1) else ganz
    }

    // First fixed source that fetches this address: scheme, www. and trailing slash do not matter.
    fun builtInFor(adresse: String, quellen: List<Rss.Quelle>): Rss.Quelle? {
        val gesucht = normal(adresse)
        return quellen.firstOrNull { !isCustomAccess(it) && normal(it.adresse) == gesucht }
    }

    // Own sources of all feeds as fetch sources: each address only once and only if it does not already exist.
    fun sourcesOf(feeds: List<Feed>, vorhandene: List<Rss.Quelle>): List<Rss.Quelle> {
        val ergebnis = mutableListOf<Rss.Quelle>()
        val gesehen = HashSet<String>()
        for (f in feeds) {
            for (z in f.zugaenge) {
                if (z.adresse in gesehen) continue
                if (vorhandene.any { it.adresse == z.adresse }) continue
                if (builtInFor(z.adresse, vorhandene) != null) continue
                gesehen += z.adresse
                ergebnis += Rss.Quelle(
                    schluessel = PRAEFIX + z.adresse,
                    name = z.titel.ifBlank { Rss.domain(z.adresse) },
                    adresse = z.adresse,
                    kategorie = Rss.Kategorie.EIGENE,
                    anbieter = Rss.Anbieter.EIGENE,
                    abstandMs = 5 * 60_000L,
                )
            }
        }
        return ergebnis
    }

    // Keys whose entries the feed displays: the selected ones plus the matching source per own source.
    fun keyOf(feed: Feed, quellen: List<Rss.Quelle>): Set<String> {
        val ergebnis = HashSet<String>()
        ergebnis.addAll(feed.quellen)
        for (z in feed.zugaenge) {
            val quelle = quellen.firstOrNull { it.adresse == z.adresse } ?: builtInFor(z.adresse, quellen)
            ergebnis += quelle?.schluessel ?: PRAEFIX + z.adresse
        }
        return ergebnis
    }

    // Items of the feed: entries of its keys, without duplicates, newest first, without time at the end.
    fun listEntries(alle: List<Rss.Eintrag>, feed: Feed, quellen: List<Rss.Quelle>): List<Rss.Eintrag> {
        val gesucht = keyOf(feed, quellen)
        val ids = HashSet<String>()
        val titel = HashSet<String>()
        val eigene = mutableListOf<Rss.Eintrag>()
        for (e in alle) {
            if (e.quellen.none { it in gesucht }) continue
            val t = e.titel.trim().lowercase()
            if (e.id in ids || t in titel) continue
            ids += e.id
            titel += t
            eigene += e
        }
        return eigene.filter { it.zeit > 0 }.sortedByDescending { it.zeit } + eigene.filter { it.zeit <= 0 }
    }

    // Selected keys without a source: switched off under sources or no longer included.
    fun missingSources(feed: Feed, quellen: List<Rss.Quelle>): List<String> {
        val da = quellen.mapTo(HashSet()) { it.schluessel }
        return feed.quellen.filter { it !in da }
    }

    // Keys selected for notifications from the storage text, one per line.
    fun notifySources(text: String): Set<String> =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }.toCollection(LinkedHashSet())

    // Storage text of the selected keys: sorted, one per line, without line breaks in the key.
    fun notifySourcesText(schluessel: Collection<String>): String =
        schluessel.map { sanitized(it).trim() }.filter { it.isNotEmpty() }.distinct().sorted().joinToString("\n")

    // Whether the level needs the important items: wichtige, eigene_wichtige and unknown levels.
    fun needsImportantSet(stufe: String): Boolean =
        stufe != MITTEILUNG_AUS && stufe != MITTEILUNG_ALLE && stufe != MITTEILUNG_EIGENE && stufe != MITTEILUNG_QUELLEN

    // Which fresh headlines would trigger a notification (5.96). frisch: new headlines in their order,
    // wichtige: identifiers of the important ones, feeds/quellen: own feeds and the fetched sources, gewaehlt: keys
    // for MITTEILUNG_QUELLEN. The order of frisch is kept.
    fun toNotify(frisch: List<Rss.Eintrag>, stufe: String, wichtige: Set<String>, feeds: List<Feed>, quellen: List<Rss.Quelle>, gewaehlt: Set<String>): List<Rss.Eintrag> {
        val eigeneSchluessel = feeds.filter { it.melden }.flatMap { keyOf(it, quellen) }.toHashSet()
        return frisch.filter { e ->
            when (stufe) {
                MITTEILUNG_AUS -> false
                MITTEILUNG_ALLE -> true
                MITTEILUNG_QUELLEN -> e.quellen.any { it in gewaehlt }
                MITTEILUNG_EIGENE -> e.quellen.any { it in eigeneSchluessel }
                MITTEILUNG_EIGENE_WICHTIGE -> e.quellen.any { it in eigeneSchluessel } || e.id in wichtige
                else -> e.id in wichtige
            }
        }
    }
}
