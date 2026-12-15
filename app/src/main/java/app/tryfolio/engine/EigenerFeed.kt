package app.tryfolio.engine

import app.tryfolio.data.MITTEILUNG_ALLE
import app.tryfolio.data.MITTEILUNG_AUS
import app.tryfolio.data.MITTEILUNG_EIGENE
import app.tryfolio.data.MITTEILUNG_EIGENE_WICHTIGE
import app.tryfolio.data.MITTEILUNG_QUELLEN
import app.tryfolio.market.Rss

// Eigene Feeds der Nachrichtenseite (5.96): jeder Feed fasst gewaehlte Quellen der App und eigene
// RSS- oder Atom-Zugaenge zu einer eigenen Kategorie zusammen. Gespeichert wird als Text mit einer
// Zeile je Datensatz, Felder durch Tabulator: F mit Kennung, Name und Melden-Flag beginnt einen
// Feed, Q nennt eine gewaehlte Quelle der App, Z einen eigenen Zugang des zuletzt begonnenen Feeds.
object EigenerFeed {

    // Grenzen und Laengen der eigenen Feeds.
    const val MAX_FEEDS = 12
    const val MAX_ZUGAENGE = 20
    const val MAX_NAME = 40
    const val MAX_ADRESSE = 400

    // Schluesselpraefix der Zugaenge als Rss.Quelle
    const val PRAEFIX = "feed:"

    // Eigener Zugang: Adresse eines RSS- oder Atom-Feeds mit Anzeigename.
    data class Zugang(val titel: String, val adresse: String)

    // Eigener Feed: Kennung, Name, gewaehlte Quellen der App, eigene Zugaenge und Melden-Flag fuer Mitteilungen.
    data class Feed(
        val kennung: String, val name: String, val quellen: List<String> = emptyList(),
        val zugaenge: List<Zugang> = emptyList(), val melden: Boolean = true,
    )

    // Tabulator und Zeilenumbrueche durch Leerzeichen ersetzen, damit der Speichertext zeilenweise bleibt.
    private fun sauber(s: String): String = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    // Speichertext der Feeds: je Zeile ein Datensatz, Felder durch Tabulator.
    fun text(feeds: List<Feed>): String {
        val zeilen = mutableListOf<String>()
        for (f in feeds) {
            zeilen += "F\t" + sauber(f.kennung) + "\t" + sauber(f.name) + "\t" + if (f.melden) "1" else "0"
            for (q in f.quellen) zeilen += "Q\t" + sauber(q)
            for (z in f.zugaenge) zeilen += "Z\t" + sauber(z.titel) + "\t" + z.adresse
        }
        return zeilen.joinToString("\n")
    }

    // Speichertext lesen. Kaputte Zeilen bleiben wirkungslos, ungueltige Feeds und Zugaenge fallen weg.
    fun lesen(text: String): List<Feed> {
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
                    val bereinigteAdresse = adresse(teile[2]).adresse ?: continue
                    if (f.zugaenge.any { it.adresse == bereinigteAdresse } || f.zugaenge.size >= MAX_ZUGAENGE) continue
                    val neu = f.copy(zugaenge = f.zugaenge + Zugang(teile[1], bereinigteAdresse))
                    feeds[feeds.size - 1] = neu
                    aktuell = neu
                }
            }
        }
        return feeds
    }

    // Neue Kennung aus der Zeit in Basis 36, noetigenfalls mit Anhang bis sie noch frei ist.
    fun neueKennung(feeds: List<Feed>, jetzt: Long): String {
        val vergeben = feeds.mapTo(HashSet()) { it.kennung }
        var k = "f" + jetzt.toString(36)
        if (k in vergeben) {
            var n = 2
            while (k + "-" + n in vergeben) n++
            k += "-" + n
        }
        return k
    }

    // Feed fuer das Speichern bereinigen: Name gekuerzt, Quellen und Zugaenge ohne Leere und Dubletten.
    fun bereinigt(feed: Feed): Feed {
        val zugaenge = mutableListOf<Zugang>()
        for (z in feed.zugaenge) {
            if (zugaenge.size >= MAX_ZUGAENGE) break
            if (zugaenge.any { it.adresse == z.adresse }) continue
            zugaenge += z
        }
        return feed.copy(
            name = sauber(feed.name).trim().take(MAX_NAME),
            quellen = feed.quellen.map { sauber(it).trim() }.filter { it.isNotEmpty() }.distinct(),
            zugaenge = zugaenge,
        )
    }

    // Ob der Feed uebernommen werden kann: Name vorhanden und mindestens eine Quelle oder ein Zugang.
    fun gueltig(feed: Feed): Boolean =
        feed.name.trim().isNotEmpty() && (feed.quellen.isNotEmpty() || feed.zugaenge.isNotEmpty())

    // Feed bereinigt uebernehmen: gleiche Kennung an derselben Stelle ersetzen, sonst hinten anhaengen.
    fun speichern(feeds: List<Feed>, feed: Feed): List<Feed> {
        val b = bereinigt(feed)
        if (!gueltig(b)) return feeds
        val stelle = feeds.indexOfFirst { it.kennung == b.kennung }
        if (stelle >= 0) {
            val ergebnis = feeds.toMutableList()
            ergebnis[stelle] = b
            return ergebnis
        }
        return if (feeds.size < MAX_FEEDS) feeds + b else feeds
    }

    // Feed mit dieser Kennung wegnehmen.
    fun entfernen(feeds: List<Feed>, kennung: String): List<Feed> = feeds.filter { it.kennung != kennung }

    // Laenge des Namens eines Zugangs
    const val MAX_ZUGANG_NAME = 80

    // Zugang mit neuem Namen: bereinigt und gekuerzt, ein leerer Name bleibt leer (die Anzeige nimmt dann den Rechner der Adresse).
    fun umbenannt(z: Zugang, name: String): Zugang = z.copy(titel = sauber(name).trim().take(MAX_ZUGANG_NAME))

    // Zugang anhaengen: gleiche Adresse nur einmal, Titel bereinigt, hoechstens MAX_ZUGAENGE Zugaenge.
    fun mitZugang(feed: Feed, z: Zugang): Feed {
        if (feed.zugaenge.any { it.adresse == z.adresse } || feed.zugaenge.size >= MAX_ZUGAENGE) return feed
        return feed.copy(zugaenge = feed.zugaenge + Zugang(sauber(z.titel).trim().take(80), z.adresse))
    }

    // Adresspruefung beim Hinzufuegen eines Zugangs
    enum class Fehler { LEER, SCHEMA, ZUGANGSDATEN, UNGUELTIG }

    // Bereinigte Adresse oder Fehler, genau eins von beiden ist gesetzt.
    data class Adresse(val adresse: String?, val fehler: Fehler?)

    // Muster fuer ein Schema wie javascript: am Anfang, Leerraum und ein einzelnes Label eines Hosts.
    private val SCHEMA_ANFANG = Regex("""^[A-Za-z][A-Za-z0-9+.-]*:""")
    private val LEERRAUM = Regex("""\s""")
    private val LABEL = Regex("""^[\p{L}0-9-]{1,63}$""")

    // Namen von Anfrageparametern, die Zugangsdaten enthalten
    private val ZUGANGS_NAMEN = setOf(
        "password", "passwort", "pass", "pwd", "token", "access_token", "auth", "auth_token",
        "apikey", "api_key", "api-key", "key", "secret", "client_secret", "session", "sid",
    )

    // Adresse pruefen und bereinigen: nur http und https, vollstaendiger Host, ohne Zugangsdaten.
    fun adresse(eingabe: String): Adresse {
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

    // Muster fuer das Ende des Feedkopfes, den Bildblock und den Titel darin.
    private val EINTRAG_ANFANG = Regex("<item|<entry", RegexOption.IGNORE_CASE)
    private val BILD_BLOCK = Regex("""<image[^>]*>[\s\S]*?</image>""", RegexOption.IGNORE_CASE)
    private val TITEL_BLOCK = Regex("""<title[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)

    // Titel des Feeds: erstes title-Element vor dem ersten Eintrag, ohne den Titel des Bilds.
    fun feedTitel(xml: String): String {
        val grenze = EINTRAG_ANFANG.find(xml)?.range?.first ?: xml.length
        val kopf = xml.substring(0, grenze)
        val ohneBild = BILD_BLOCK.replace(kopf, "")
        val titel = TITEL_BLOCK.find(ohneBild)?.groupValues?.get(1) ?: return ""
        return Rss.klartext(titel).trim().take(80)
    }

    // Wurzelelement eines Feeds: rss, feed (Atom) oder rdf:RDF am Anfang des Textes, ohne Kopf und Kommentare davor
    private val FEED_WURZEL = Regex("""^\s*(<\?xml[^>]*\?>\s*|<!--[\s\S]*?-->\s*|<!DOCTYPE[^>]*>\s*|<\?xml-stylesheet[^>]*\?>\s*)*<(rss|feed|rdf:RDF)[\s>]""", RegexOption.IGNORE_CASE)

    // Ob der Text ein RSS- oder Atom-Feed ist, auch ohne Eintraege (ein leerer Feed ist ein gueltiger Feed).
    fun istFeedText(xml: String): Boolean = FEED_WURZEL.containsMatchIn(xml.trimStart('\uFEFF').take(4000))

    // Entdeckung (0.88): Gibt es unter der Eingabe keinen Feed, sucht die App auf der Seite selbst. Zuerst die Verweise im Kopf der
    // Seite (link rel=alternate mit Typ RSS, Atom oder XML), danach ein paar gebraeuchliche Pfade, hoechstens MAX_KANDIDATEN
    // Adressen. Adressen auf einem anderen Rechner zaehlen nur mit https. Reine Rechnung, der Abruf steht in NewsRepository.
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

    // href gegen die Seite aufloesen: absolut, ohne Schema (//host/pfad), ab Wurzel (/pfad) oder relativ zum Pfad der Seite.
    internal fun aufgeloest(basis: String, href: String): String? {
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

    // Adressen, unter denen ein Feed liegen koennte, in der Reihenfolge des Abrufs. eingabe ist die gepruefte Adresse der Seite,
    // html ihr Text (hoechstens MAX_HTML Zeichen werden gelesen).
    fun kandidaten(eingabe: String, html: String): List<String> {
        val seite = adresse(eingabe).adresse ?: return emptyList()
        val host = hostVon(seite)
        val verweise = LINK_TAG.findAllSparsam(html.take(MAX_HTML)).mapNotNull { m ->
            val a = attribute(m.value)
            val rel = a["rel"].orEmpty().lowercase()
            val typ = a["type"].orEmpty().lowercase()
            if ("alternate" !in rel || !(typ.contains("rss") || typ.contains("atom") || typ.contains("xml"))) return@mapNotNull null
            aufgeloest(seite, a["href"].orEmpty())
        }.toList()
        val schema = seite.substringBefore("://")
        val pfade = GEBRAEUCHLICHE_PFADE.map { "$schema://${seite.substringAfter("://").substringBefore('/').substringBefore('?')}$it" }
        val aus = ArrayList<String>()
        val gesehen = HashSet<String>()
        gesehen += normal(seite)
        for (k in verweise + pfade) {
            val sauber = adresse(k).adresse ?: continue
            // Anderer Rechner nur ueber https
            if (hostVon(sauber) != host && !sauber.startsWith("https://")) continue
            if (!gesehen.add(normal(sauber))) continue
            aus += sauber
            if (aus.size >= MAX_KANDIDATEN) break
        }
        return aus
    }

    private fun hostVon(adresse: String): String =
        adresse.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').lowercase().removePrefix("www.")

    // Ob die Antwort eine Webseite ist (und nicht Feed oder Fehlertext): nur dort lohnt die Suche nach Verweisen.
    fun istSeite(text: String): Boolean {
        val kopf = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').take(2000).lowercase()
        return kopf.startsWith("<!doctype html") || kopf.contains("<html")
    }

    // Ob die Antwort eine Sperre gegen automatische Abrufe ist (HTTP 401, 403, 429). Die App umgeht sie nie.
    fun abgewiesen(status: Int): Boolean = status == 401 || status == 403 || status == 429

    // Ob die Quelle ein eigener Zugang ist.
    fun istZugang(q: Rss.Quelle): Boolean = q.schluessel.startsWith(PRAEFIX)

    // Adresse zum Vergleich: ohne Schema, Host klein ohne fuehrendes www., ohne abschliessenden Schraegstrich.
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

    // Erste feste Quelle, die diese Adresse abruft: Schema, www. und abschliessender Schraegstrich sind egal.
    fun eingebautZu(adresse: String, quellen: List<Rss.Quelle>): Rss.Quelle? {
        val gesucht = normal(adresse)
        return quellen.firstOrNull { !istZugang(it) && normal(it.adresse) == gesucht }
    }

    // Zugaenge aller Feeds als Abrufquellen: jede Adresse nur einmal und nur, wenn es sie nicht schon gibt.
    fun quellen(feeds: List<Feed>, vorhandene: List<Rss.Quelle>): List<Rss.Quelle> {
        val ergebnis = mutableListOf<Rss.Quelle>()
        val gesehen = HashSet<String>()
        for (f in feeds) {
            for (z in f.zugaenge) {
                if (z.adresse in gesehen) continue
                if (vorhandene.any { it.adresse == z.adresse }) continue
                if (eingebautZu(z.adresse, vorhandene) != null) continue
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

    // Schluessel, deren Eintraege der Feed anzeigt: die gewaehlten plus je Zugang die passende Quelle.
    fun schluessel(feed: Feed, quellen: List<Rss.Quelle>): Set<String> {
        val ergebnis = HashSet<String>()
        ergebnis.addAll(feed.quellen)
        for (z in feed.zugaenge) {
            val quelle = quellen.firstOrNull { it.adresse == z.adresse } ?: eingebautZu(z.adresse, quellen)
            ergebnis += quelle?.schluessel ?: PRAEFIX + z.adresse
        }
        return ergebnis
    }

    // Meldungen des Feeds: Eintraege seiner Schluessel, ohne Dubletten, neueste zuerst, ohne Zeit am Ende.
    fun eintraege(alle: List<Rss.Eintrag>, feed: Feed, quellen: List<Rss.Quelle>): List<Rss.Eintrag> {
        val gesucht = schluessel(feed, quellen)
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

    // Gewaehlte Schluessel ohne Quelle: unter Quellen ausgeschaltet oder nicht mehr dabei.
    fun fehlend(feed: Feed, quellen: List<Rss.Quelle>): List<String> {
        val da = quellen.mapTo(HashSet()) { it.schluessel }
        return feed.quellen.filter { it !in da }
    }

    // Fuer Mitteilungen gewaehlte Schluessel aus dem Speichertext, je Zeile einer.
    fun meldeQuellen(text: String): Set<String> =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }.toCollection(LinkedHashSet())

    // Speichertext der gewaehlten Schluessel: sortiert, je Zeile einer, ohne Umbrueche im Schluessel.
    fun meldeQuellenText(schluessel: Collection<String>): String =
        schluessel.map { sauber(it).trim() }.filter { it.isNotEmpty() }.distinct().sorted().joinToString("\n")

    // Ob die Stufe die wichtigen Meldungen benoetigt: wichtige, eigene_wichtige und unbekannte Stufen.
    fun brauchtWichtige(stufe: String): Boolean =
        stufe != MITTEILUNG_AUS && stufe != MITTEILUNG_ALLE && stufe != MITTEILUNG_EIGENE && stufe != MITTEILUNG_QUELLEN

    // Welche frischen Schlagzeilen eine Mitteilung ausloese (5.96). frisch: neue Schlagzeilen in ihrer Reihenfolge,
    // wichtige: Kennungen der wichtigen, feeds/quellen: eigene Feeds und die abgerufenen Quellen, gewaehlt: Schluessel
    // fuer MITTEILUNG_QUELLEN. Die Reihenfolge von frisch bleibt.
    fun zuMelden(frisch: List<Rss.Eintrag>, stufe: String, wichtige: Set<String>, feeds: List<Feed>, quellen: List<Rss.Quelle>, gewaehlt: Set<String>): List<Rss.Eintrag> {
        val eigeneSchluessel = feeds.filter { it.melden }.flatMap { schluessel(it, quellen) }.toHashSet()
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
