package app.tryfolio.engine

import app.tryfolio.market.Rss
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Liveblogs zu Kriegen (0.89): Dauerblogs der Medien, als Zeile „Liveblog“ in den aktuellen Nachrichten je Konflikt. Dieses Objekt
// kennt kein Netz: Zuordnung der Konflikte, Lesen der Antworten von ZDFheute (JSON-Schnittstelle der Blogs) und Hilfen fuer Zeit
// und Text. Welche Quellen eine Fassung zeigt und wie weitere Quellen gelesen werden, steht in market/LiveblogFassung.
object Liveblog {
    // So viele Eintraege zeigt eine Quelle
    const val ANZAHL = 5

    // Laenge des Anrisses, wo eine Fassung ihn zeigt (hoechstens etwa drei Zeilen neben der Zeitspalte)
    const val ANRISS_ZEICHEN = 140

    const val ART_ZDF = "zdf"
    const val ART_GUARDIAN = "guardian"

    // Fester Link ohne Abruf: die Quelle zeigt nur die Adresse und den Titel des Blogs (kein Netz, keine Inhalte)
    const val ART_LINK = "link"

    // Blogs des Guardian gelten so lange als laufend
    const val GUARDIAN_ALTER_MS = 48 * 3_600_000L

    // BOERSE: Tagesblog der Boerse (Lage Zinsen und Konjunktur, Reiter Bewegungen). ZINSTAG: dasselbe am Tag eines Zinsentscheids von Fed
    // oder EZB im Kalender, mit Vorrang fuer einen eigenen Blog zur Sitzung.
    enum class Thema { UKRAINE, NAHOST, BOERSE, ZINSTAG }

    // uhr: nur gesetzt, wo die Quelle keine volle Zeit liefert (n-tv nennt nur „HH:MM“); sonst zeigt die Oberflaeche die Ortszeit zu zeit.
    class Eintrag(val zeit: Long, val uhr: String, val titel: String, val anriss: String, val link: String)

    // sofort: Quelle mit Verlauf, wird beim Aufklappen geladen; sonst erst auf Antippen ihres Kopfes (grosse Seiten). Quellen, die nur auf
    // Blogs verweisen (istVerweis), laden beim Aufklappen der Kachel, unabhaengig von sofort.
    // weitere: zusaetzliche Adressen derselben Art (Guardian: mehrere Themen-Feeds). titel: Titel der festen Verweise (ART_LINK); beginnt
    // er mit „liveblog.“, ist es ein Schluessel der Texte der Oberflaeche.
    // muster: welche Links eines Guardian-Feeds als Blog gelten (Regex); bevorzugt: Links, die vorn stehen (Blog zur Sitzung der Notenbank)
    class Quelle(
        val id: String, val name: String, val art: String, val adresse: String, val sofort: Boolean, val kanalFest: String = "",
        val weitere: List<String> = emptyList(), val titel: String = "", val muster: String = "/live/", val bevorzugt: String = "",
    )

    private val UKRAINE = Regex("ukrain")
    // Jemen und Huthi gehoeren dazu: der Blog zum Iran-Krieg fuehrt ihre Angriffe auf Saudi-Arabien und die Schifffahrt
    private val NAHOST = Regex("gaza|hamas|hezbollah|hisbollah|israel|nahost|middle east|palest|\\biran|yemen|jemen|houthi|huthi|hormuz|hormus|red sea|rotes meer")
    private val NICHT_NAHOST = Regex("jaish|baluch|belutsch")

    // Thema des Liveblogs zu einem Konflikt (Kennung der Nachrichten: „konflikt-<Paar>“ oder „wiki-<Name>“); null ohne passenden Blog.
    // Iran und Israel samt Gaza und Libanon gehoeren zum Blog zum Iran-Krieg und Nahost; der Aufstand in Belutschistan nicht.
    fun thema(kennung: String): Thema? {
        val k = kennung.lowercase()
        // Boerse: Lage Zinsen und Konjunktur, Reiter Bewegungen, Kalender am Zinstag
        when (k) {
            "lage-zinsen", "lage-konjunktur", "boerse-bewegungen" -> return Thema.BOERSE
            "boerse-kalender" -> return Thema.ZINSTAG
        }
        if (!k.startsWith("konflikt-") && !k.startsWith("wiki-")) return null
        return when {
            UKRAINE.containsMatchIn(k) -> Thema.UKRAINE
            NICHT_NAHOST.containsMatchIn(k) -> null
            NAHOST.containsMatchIn(k) -> Thema.NAHOST
            else -> null
        }
    }

    // ZDFheute: feste Blogseiten, die Kennung des Blogs steht im HTML der Seite; kanalFest gilt, wenn die Seite nicht lesbar ist.
    fun zdf(t: Thema): Quelle = when (t) {
        Thema.UKRAINE -> Quelle("zdf-ukraine", "ZDFheute", ART_ZDF, "https://www.zdfheute.de/politik/ausland/ukraine-russland-konflikt-blog-102.html", true, "3gAe4KkgHuZ7g9EkU97bcQ")
        else -> Quelle("zdf-nahost", "ZDFheute", ART_ZDF, "https://www.zdfheute.de/politik/ausland/iran-israel-usa-angriff-liveblog-100.html", true, "dyHbPYWpjcfs3nkA2K5TQm")
    }

    // The Guardian: Blog des Tages aus den Themen-Feeds (Links mit /live/); Titel und Link wie im Feed. Ukraine: Feed Ukraine,
    // Nahost: Feeds Naher Osten und Israel.
    fun guardian(t: Thema): Quelle = when (t) {
        Thema.UKRAINE -> Quelle("guardian-ukraine", "The Guardian", ART_GUARDIAN, "https://www.theguardian.com/world/ukraine/rss", false)
        else -> Quelle(
            "guardian-nahost", "The Guardian", ART_GUARDIAN, "https://www.theguardian.com/world/middleeast/rss", false,
            weitere = listOf("https://www.theguardian.com/world/israel/rss"),
        )
    }

    // Blogs im Feed: Links mit /live/, nicht aelter als GUARDIAN_ALTER_MS (die Themen-Feeds fuehren auch Blogs von vor Wochen), neueste zuerst
    fun guardianLesen(rss: String, jetzt: Long, muster: Regex = Regex("/live/")): List<Eintrag> =
        Rss.lesen(rss, "The Guardian", Rss.Kategorie.KRIEG).filter { muster.containsMatchIn(it.link) && it.zeit > 0 && jetzt - it.zeit <= GUARDIAN_ALTER_MS }
            .sortedByDescending { it.zeit }.map { Eintrag(it.zeit, "", bereinigen(it.titel), "", it.link) }

    // Mehrere Feeds zusammen: ohne Doppelte, neueste zuerst, hoechstens zwei Blogs
    // bevorzugt: Blogs, deren Adresse passt (eigener Blog zur Sitzung der Notenbank), stehen vor den uebrigen
    fun guardianZusammen(listen: List<List<Eintrag>>, bevorzugt: Regex? = null): List<Eintrag> {
        val alle = listen.flatten().distinctBy { it.link.substringBefore('?') }.sortedByDescending { it.zeit }
        val vorn = if (bevorzugt == null) emptyList() else alle.filter { bevorzugt.containsMatchIn(it.link) }
        return (vorn + alle.filterNot { it in vorn }).take(2)
    }

    // Boerse: Business live des Guardian (Tagesblog, werktags) aus dem Business-Feed, den die App schon liest; nie die Seite selbst.
    // Am Zinstag zusaetzlich die Feeds zu Fed und Zinsen, ein eigener Blog zur Sitzung steht vorn.
    fun guardianBoerse(t: Thema): Quelle = if (t == Thema.ZINSTAG) Quelle(
        "guardian-zinstag", "The Guardian", ART_GUARDIAN, "https://www.theguardian.com/business/federal-reserve/rss", false,
        weitere = listOf("https://www.theguardian.com/business/interest-rates/rss", "https://www.theguardian.com/uk/business/rss"),
        muster = "/business/live/|/live/\\d{4}/[a-z]{3}/\\d{1,2}/[a-z-]*(federal-reserve|bank-of-england|ecb|interest-rate|central-bank)",
        bevorzugt = "federal-reserve|bank-of-england|ecb|interest-rate|central-bank|rate-decision",
    ) else Quelle(
        "guardian-boerse", "The Guardian", ART_GUARDIAN, "https://www.theguardian.com/uk/business/rss", true,
        muster = "/business/live/",
    )

    // n-tv Der Boersen-Tag: eigener Feed der Tageseintraege (Zeit, Ueberschrift, Link auf den Eintrag), nur Titel und Link wie bei allen Feeds;
    // der Vorsatz „Der Boersen-Tag:“ faellt weg, neueste zuerst, hoechstens ANZAHL
    const val ART_NTV_BOERSE = "ntv-boerse"

    fun ntvBoerse(): Quelle = Quelle("ntv-boerse", "n-tv", ART_NTV_BOERSE, "https://www.n-tv.de/wirtschaft/der_boersen_tag/rss", false)

    private val NTV_VORSATZ = Regex("^Der B(?:ö|oe)rsen-Tag:\\s*")

    fun ntvBoerseLesen(rss: String): List<Eintrag> =
        Rss.lesen(rss, "n-tv", Rss.Kategorie.MAERKTE).filter { it.zeit > 0 }.sortedByDescending { it.zeit }.take(ANZAHL)
            .map { Eintrag(it.zeit, "", bereinigen(it.titel).replace(NTV_VORSATZ, ""), "", it.link) }

    // CNBC: Stock market today, nur als Verweis auf die Marktseite (die Adresse des Blogs wechselt mit dem Datum)
    const val CNBC_MAERKTE = "https://www.cnbc.com/markets/"

    fun cnbcLink(): Quelle = Quelle("cnbc-boerse", "CNBC", ART_LINK, CNBC_MAERKTE, false, titel = "liveblog.cnbc")

    // NZZ: ein fester Ukraine-Liveticker (Kennung ld.10021245), nur als Verweis
    fun nzz(): Quelle = Quelle(
        "nzz-ukraine", "NZZ", ART_LINK, "https://www.nzz.ch/international/ukraine-krieg-aktuelle-news-und-entwicklungen-im-live-ticker-ld.10021245", false,
        titel = "Ukraine-Krieg: Aktuelle News und Entwicklungen im Live-Ticker",
    )

    // Al Jazeera: Uebersicht der laufenden Liveblogs, nur als Verweis. Die Nutzungsbedingungen untersagen automatisiertes Auslesen,
    // deshalb ohne Abruf; die unzensierte Fassung sucht den Blog zum Konflikt (LiveblogMehr).
    const val ALJAZEERA_UEBERSICHT = "https://www.aljazeera.com/news/liveblog"

    fun aljazeeraLink(t: Thema): Quelle = Quelle("aljazeera-" + t.name.lowercase(), "Al Jazeera", ART_LINK, ALJAZEERA_UEBERSICHT, false, titel = "liveblog.aj")

    // Quellen, die nur auf Blogs verweisen (Titel und Link, kein Verlauf mit Uhrzeiten): feste Verweise, Guardian, Al Jazeera
    fun istVerweis(q: Quelle): Boolean = q.art == ART_LINK || q.art == ART_GUARDIAN || q.art == "aljazeera"

    // Verweis als Eintrag: Titel und Adresse der Quelle, keine Zeit
    fun verweis(q: Quelle): List<Eintrag> = listOf(Eintrag(0L, "", q.titel.ifBlank { q.name }, "", q.adresse))

    private val KANAL = Regex("liveblog\\.zdf\\.de/api/channels/([A-Za-z0-9_-]+)")

    // Kennung des Blogs aus dem HTML der Blogseite; null, wenn keine dasteht
    fun zdfKanal(seite: String): String? = KANAL.find(seite)?.groupValues?.get(1)

    fun zdfAdresse(kanal: String): String = "https://liveblog.zdf.de/api/channels/$kanal/blogitems/"

    // Antwort der Schnittstelle: results mit start (UTC), title, text (HTML), sharing_url, guid. Neueste zuerst, hoechstens ANZAHL.
    fun zdfLesen(text: String, quelle: Quelle, mitAnriss: Boolean): List<Eintrag> {
        val liste: JsonArray = runCatching { Json.parseToJsonElement(text).jsonObject["results"]?.jsonArray }.getOrNull() ?: return emptyList()
        return liste.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val titel = bereinigen(o["title"]?.jsonPrimitive?.contentOrNull.orEmpty())
            if (titel.isBlank()) return@mapNotNull null
            val zeit = iso(o["start"]?.jsonPrimitive?.contentOrNull.orEmpty()) ?: return@mapNotNull null
            val geteilt = o["sharing_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val guid = o["guid"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val link = when {
                geteilt.startsWith("//") -> "https:$geteilt"
                geteilt.startsWith("http") -> geteilt
                guid.isNotBlank() -> quelle.adresse + "#liveblog-" + guid
                else -> quelle.adresse
            }
            Eintrag(zeit, "", titel, if (mitAnriss) anriss(htmlText(o["text"]?.jsonPrimitive?.contentOrNull.orEmpty()), titel) else "", link)
        }.sortedByDescending { it.zeit }.take(ANZAHL)
    }

    // Anriss: ganze Saetze bis ANRISS_ZEICHEN; ist schon der erste Satz laenger, wird am letzten Wort davor geschnitten.
    // Beginnt der Text mit der Ueberschrift, wird sie nicht wiederholt.
    fun anriss(text: String, titel: String = ""): String {
        var t = bereinigen(text)
        if (titel.isNotBlank() && t.startsWith(titel)) t = t.removePrefix(titel).trim()
        if (t.isEmpty()) return ""
        if (t.length <= ANRISS_ZEICHEN) return t
        var ende = 0
        val satzEnde = Regex("[.!?](?=\\s|$)")
        for (m in satzEnde.findAll(t)) {
            if (m.range.last + 1 > ANRISS_ZEICHEN) break
            ende = m.range.last + 1
        }
        if (ende > 0) return t.substring(0, ende).trim()
        val schnitt = t.lastIndexOf(' ', ANRISS_ZEICHEN - 1).takeIf { it > 0 } ?: (ANRISS_ZEICHEN - 1)
        return t.substring(0, schnitt).trimEnd(',', ';', ':', ' ') + "\u2026"
    }

    // Einzeiliger Text: Leerraum zusammengezogen, unsichtbare Zeichen (Breite null, weiche Trennung) entfernt
    fun bereinigen(s: String): String =
        s.replace(Regex("[\\u200b\\u200c\\u200d\\u2060\\u00ad\\ufeff]"), "").replace(' ', ' ').replace(Regex("\\s+"), " ").trim()

    private val TAG = Regex("<[^>]*>")
    private val ABSATZ = Regex("</p>|<br\\s*/?>|</li>|</div>", RegexOption.IGNORE_CASE)
    private val NAMEN = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "auml" to "ä", "ouml" to "ö", "uuml" to "ü",
        "Auml" to "Ä", "Ouml" to "Ö", "Uuml" to "Ü", "szlig" to "ß", "ndash" to "\u2013", "mdash" to "\u2014", "hellip" to "\u2026", "bdquo" to "„",
        "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’", "laquo" to "«", "raquo" to "»", "eacute" to "é", "egrave" to "è",
        "agrave" to "à", "ccedil" to "ç", "euro" to "€", "sect" to "§", "deg" to "°",
    )
    private val ENTITAET = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[A-Za-z]+);")

    // HTML zu Text: Absaetze werden Leerzeichen, Tags fallen weg, Entitaeten werden aufgeloest
    fun htmlText(html: String): String {
        val ohne = TAG.replace(ABSATZ.replace(html, " "), "")
        val aufgeloest = ENTITAET.replace(ohne) { m ->
            val k = m.groupValues[1]
            when {
                k.startsWith("#x") -> k.substring(2).toIntOrNull(16)?.let { zeichen(it) }
                k.startsWith("#") -> k.substring(1).toIntOrNull()?.let { zeichen(it) }
                else -> NAMEN[k]
            } ?: m.value
        }
        return bereinigen(aufgeloest)
    }

    private fun zeichen(code: Int): String? = if (code in 1..0xFFFF && code !in 0xD800..0xDFFF) code.toChar().toString() else null

    private val ISO = Regex("(\\d{4})-(\\d\\d)-(\\d\\d)[T ](\\d\\d):(\\d\\d)(?::(\\d\\d))?(?:[.,]\\d+)?\\s*(Z|[+-]\\d\\d(?::?\\d\\d)?)?")

    // ISO 8601 („2026-12-10T22:55:01Z“, auch mit Versatz oder Bruchteil) als Millisekunden seit 1970; ohne Angabe gilt UTC; null bei Unlesbarem
    fun iso(s: String): Long? {
        val m = ISO.find(s.trim()) ?: return null
        val g = m.groupValues
        val j = g[1].toInt(); val mo = g[2].toInt(); val tg = g[3].toInt()
        if (mo !in 1..12 || tg !in 1..31) return null
        val tage = tageSeit1970(j, mo, tg)
        var sek = tage * 86_400L + g[4].toInt() * 3600L + g[5].toInt() * 60L + (g[6].toIntOrNull() ?: 0)
        val z = g[7]
        if (z.isNotEmpty() && z != "Z") {
            val vz = if (z[0] == '-') -1 else 1
            val ziffern = z.substring(1).replace(":", "")
            val h = ziffern.take(2).toInt(); val mi = ziffern.drop(2).toIntOrNull() ?: 0
            sek -= vz * (h * 3600L + mi * 60L)
        }
        return sek * 1000L
    }

    // Tage seit 1970-01-01 zu einem Datum (proleptischer gregorianischer Kalender)
    private fun tageSeit1970(jahr: Int, monat: Int, tag: Int): Long {
        val y = (if (monat <= 2) jahr - 1 else jahr).toLong()
        val era = y.floorDiv(400L)
        val yoe = y - era * 400
        val doy = (153 * (if (monat > 2) monat - 3 else monat + 9) + 2) / 5 + tag - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }
}
