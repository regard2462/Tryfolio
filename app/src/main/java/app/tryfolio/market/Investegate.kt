package app.tryfolio.market

import java.time.LocalDateTime
import java.time.ZoneId
import app.tryfolio.engine.findAllSparingly

// Investegate (www.investegate.co.uk, since 5.95): regulatory announcements of British companies, here the Director
// Dealings. Only addresses and pure readers, the fetches run later via MarketApi.anfrage. Times are
// in Europe/London, only links to its own announcement pages are accepted, entities are decoded.
object Investegate {

    const val BASIS = "https://www.investegate.co.uk"
    const val SEITE_LISTE = BASIS + "/category/directors-dealings"

    fun listingsUrl(seite: Int): String = if (seite <= 1) SEITE_LISTE else "$SEITE_LISTE?page=$seite"

    fun companyPageUrl(kuerzel: String): String = "$BASIS/company/$kuerzel"

    // Yahoo symbol to Investegate ticker: only .L and .IL, hyphen becomes dot, otherwise null.
    fun ticker(symbol: String): String? {
        val s = symbol.trim().uppercase()
        val rumpf = when {
            s.endsWith(".IL") -> s.dropLast(3)
            s.endsWith(".L") -> s.dropLast(2)
            else -> return null
        }
        if (rumpf.isEmpty()) return null
        return rumpf.replace('-', '.')
    }

    // An announcement with time in milliseconds, company, ticker, source reference (e.g. RNS) and link.
    data class Meldung(val zeit: Long, val firma: String, val kuerzel: String, val titel: String, val quelle: String, val link: String)

    private val ZEILEN = Regex("<tr\\b[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ZELLE = Regex("<t[dh]\\b[^>]*>(.*?)</t[dh]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ANKER = Regex("<a\\b([^>]*)>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val MERKMAL = Regex("([a-zA-Z-]+)\\s*=\\s*\"([^\"]*)\"")
    private val FIRMA = Regex("""/company/([A-Za-z0-9.-]+)/?${'$'}""")

    private val MONATE = mapOf("jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6, "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12)

    private class Verweis(val klasse: String, val ziel: String, val text: String)

    // Visible text: tags removed, entities resolved, non-breaking spaces to spaces, whitespace collapsed.
    private fun toPlainText(html: String): String =
        InsiderQuellen.entitiesOf(html.replace(Regex("<[^>]+>"), " "))
            .replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()

    private fun anchorLinks(html: String): List<Verweis> = ANKER.findAllSparingly(html).map {
        val merkmale = MERKMAL.findAll(it.groupValues[1]).associate { m -> m.groupValues[1].lowercase() to m.groupValues[2] }
        Verweis(merkmale["class"].orEmpty(), merkmale["href"].orEmpty(), toPlainText(it.groupValues[2]))
    }.toList()

    // Only links to its own announcement pages; relative links are completed, everything else discarded.
    private fun link(href: String): String {
        val l = if (href.startsWith("/")) BASIS + href else href
        return if (l.startsWith("$BASIS/announcement/")) l else ""
    }

    // "03 Nov 2026 03:31 PM" in Europe/London as milliseconds; 12:xx AM is 0 o'clock, 12:xx PM 12 o'clock.
    private fun timeOf(text: String): Long? {
        val m = Regex("""(\d{1,2}) ([A-Za-z]{3}) (\d{4}) (\d{1,2}):(\d{2}) (AM|PM)""", RegexOption.IGNORE_CASE).matchEntire(text.trim()) ?: return null
        val monat = MONATE[m.groupValues[2].lowercase()] ?: return null
        val stunde = m.groupValues[4].toIntOrNull() ?: return null
        val minute = m.groupValues[5].toIntOrNull() ?: return null
        if (stunde !in 1..12 || minute !in 0..59) return null
        val vormittag = m.groupValues[6].equals("AM", true)
        val h = when {
            vormittag && stunde == 12 -> 0
            !vormittag && stunde == 12 -> 12
            vormittag -> stunde
            else -> stunde + 12
        }
        return runCatching {
            LocalDateTime.of(m.groupValues[3].toInt(), monat, m.groupValues[1].toInt(), h, minute)
                .atZone(ZoneId.of("Europe/London")).toInstant().toEpochMilli()
        }.getOrNull()
    }

    // Category page Director Dealings: per row date with time, source, company with ticker
    // (company link with text; a link with only an image is skipped), title and link. No dealing filter, the
    // page only shows Director Dealings. Duplicate links are dropped.
    fun parseSanctionList(html: String): List<Meldung> {
        val aus = LinkedHashMap<String, Meldung>()
        for (z in ZEILEN.findAllSparingly(html)) {
            val zeile = z.groupValues[1]
            val zeitWert = timeOf(toPlainText(ZELLE.find(zeile)?.groupValues?.get(1).orEmpty())) ?: continue
            val menue = anchorLinks(zeile)
            val quelle = menue.firstOrNull { it.klasse.contains("regulatory") }?.text.orEmpty()
            val firma = menue.firstOrNull { FIRMA.containsMatchIn(it.ziel) && it.text.isNotBlank() } ?: continue
            val kuerzel = FIRMA.find(firma.ziel)!!.groupValues[1].uppercase()
            val meldung = menue.firstOrNull { it.klasse.contains("announcement-link") } ?: continue
            val l = link(meldung.ziel)
            if (l.isEmpty() || meldung.text.isBlank() || l in aus) continue
            val name = if (firma.text.endsWith("($kuerzel)")) firma.text.dropLast(kuerzel.length + 2).trim() else firma.text
            aus[l] = Meldung(zeitWert, name, kuerzel, meldung.text, quelle, l)
        }
        return aus.values.toList()
    }

    // Company page: columns date, time, source, title link. All announcements without filtering by type. Company from h1
    // or page title if easily available, otherwise the ticker. Duplicate links are dropped.
    fun parseAllCompanyFilings(html: String, kuerzel: String): List<Meldung> {
        val name = Regex("<h1\\b[^>]*>(.*?)</h1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)
            ?.let { toPlainText(it.groupValues[1]) }?.takeIf { it.isNotBlank() }
            ?: Regex("<title\\b[^>]*>(.*?)</title>", setOf(RegexOption.DOT_MATCHES_ALL)).find(html)
                ?.let { toPlainText(it.groupValues[1]) }?.takeIf { it.isNotBlank() }
            ?: kuerzel
        val aus = LinkedHashMap<String, Meldung>()
        for (z in ZEILEN.findAllSparingly(html)) {
            val zeile = z.groupValues[1]
            val zellen = ZELLE.findAll(zeile).map { toPlainText(it.groupValues[1]) }.toList()
            val menue = anchorLinks(zeile)
            val quelle = menue.firstOrNull { it.klasse.contains("regulatory") }?.text.orEmpty()
            val meldung = menue.firstOrNull { it.klasse.contains("announcement-link") } ?: continue
            val l = link(meldung.ziel)
            if (l.isEmpty() || l in aus || zellen.size < 2) continue
            val zeitWert = timeOf(zellen[0] + " " + zellen[1]) ?: continue
            aus[l] = Meldung(zeitWert, name, kuerzel, meldung.text, quelle, l)
        }
        return aus.values.toList()
    }

    // Only the announcements with a dealing title from the company page
    fun parseCompanyDealings(html: String, kuerzel: String): List<Meldung> = parseAllCompanyFilings(html, kuerzel).filter { isDealing(it.titel) }

    // Title of an announcement about managers' own transactions: PDMR, managerial responsibility or
    // Director together with Shareholding, Dealing, purchase or sale. Director Declaration, Directorate change,
    // Transaction in Own Shares, Total Voting Rights and Director appointments are excluded.
    fun isDealing(titel: String): Boolean {
        val t = titel.lowercase()
        if (t.contains("pdmr") || t.contains("managerial responsib") || t.contains("dealings in securities")) return true
        if (!t.contains("director")) return false
        return t.contains("shareholding") || t.contains("dealing") || t.contains("share purchase") ||
            t.contains("share sale") || t.contains("holding")
    }

    // A single announcement as lines.
    data class Bogen(val titel: String, val zeilen: List<List<String>>)

    // One table level while parsing the single announcement.
    private class Rahmen {
        val zellen = ArrayList<String>()
        var zelle: StringBuilder? = null
    }

    // Single announcement: title from the h1 with id main-title, text only from the template with shadowrootmode (if
    // it is missing, null). Inside it style, script, head and images disappear. Outside of tables p, br,
    // div, h1 to h6 and li end a text line; tables become rows of cells, if a table starts inside
    // a cell, the outer row already begun comes first. The text stays unchanged, only markup
    // is dropped.
    fun parseDealingForm(html: String): Bogen? {
        val titel = Regex("<h1\\b[^>]*id=\"main-title\"[^>]*>(.*?)</h1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.get(1)?.let { toPlainText(it) }.orEmpty()
        val koerper = Regex("<template\\b[^>]*shadowrootmode=\"open\"[^>]*>(.*?)</template>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.get(1) ?: return null
        val inhalt = koerper
            .replace(Regex("(?s)<!--.*?-->"), " ")
            .replace(Regex("(?is)<(style|script|head)\\b.*?</\\1>"), " ")
            .replace(Regex("(?i)<![^>]*>"), " ")
            .replace(Regex("(?i)<img\\b[^>]*>"), " ")

        fun cleanCompanyName(roh: String): String =
            InsiderQuellen.entitiesOf(roh).replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()

        val zeilen = ArrayList<List<String>>()
        val zeile = StringBuilder()
        val rahmen = ArrayList<Rahmen>()
        val tag = Regex("<(/?)([a-zA-Z][a-zA-Z0-9]*)\\b[^>]*>")

        fun emitLine() {
            val s = cleanCompanyName(zeile.toString())
            if (s.isNotEmpty()) zeilen.add(listOf(s))
            zeile.setLength(0)
        }

        fun frameCells(r: Rahmen): List<String> {
            val rohe = ArrayList(r.zellen)
            r.zelle?.let { rohe.add(it.toString()) }
            return rohe.map { cleanCompanyName(it) }.filter { it.isNotEmpty() }
        }

        var pos = 0
        val tagTreffer = tag.findAllSparingly(inhalt).iterator()
        while (true) {
            val naechster = if (tagTreffer.hasNext()) tagTreffer.next() else null
            val text = if (naechster == null) inhalt.substring(pos) else inhalt.substring(pos, naechster.range.first)
            val ziel = if (rahmen.isEmpty()) zeile else rahmen.last().zelle
            if (text.isNotEmpty()) ziel?.append(text)
            if (naechster == null) break
            ziel?.append(' ')
            val schliessend = naechster.groupValues[1] == "/"
            val name = naechster.groupValues[2].lowercase()
            when (name) {
                "table" -> {
                    if (!schliessend) {
                        rahmen.lastOrNull()?.let { aeusserer ->
                            val angefangen = frameCells(aeusserer)
                            if (angefangen.isNotEmpty()) zeilen.add(angefangen)
                            aeusserer.zellen.clear()
                            aeusserer.zelle = StringBuilder()
                        }
                        rahmen.add(Rahmen())
                    } else if (rahmen.isNotEmpty()) {
                        val r = rahmen.removeAt(rahmen.size - 1)
                        val rest = frameCells(r)
                        if (rest.isNotEmpty()) zeilen.add(rest)
                    }
                }
                "td", "th" -> {
                    val r = rahmen.lastOrNull()
                    if (r != null) {
                        if (schliessend) {
                            r.zelle?.let { r.zellen.add(it.toString()) }
                            r.zelle = null
                        } else {
                            r.zelle?.let { r.zellen.add(it.toString()) }
                            r.zelle = StringBuilder()
                        }
                    }
                }
                "tr" -> {
                    val r = rahmen.lastOrNull()
                    if (r != null && schliessend) {
                        r.zelle?.let { r.zellen.add(it.toString()) }
                        r.zelle = null
                        val voll = frameCells(r)
                        if (voll.isNotEmpty()) zeilen.add(voll)
                        r.zellen.clear()
                    }
                }
                else -> {
                    if (rahmen.isEmpty()) {
                        val ende = name == "br" || (schliessend && (name == "p" || name == "div" || name == "li" ||
                            (name.length == 2 && name[0] == 'h' && name[1] in '1'..'6')))
                        if (ende) emitLine()
                    } else if (name == "br" || (schliessend && (name == "p" || name == "div"))) {
                        rahmen.last().zelle?.append(' ')
                    }
                }
            }
            pos = naechster.range.last + 1
        }
        emitLine()
        return Bogen(titel, zeilen)
    }
}
