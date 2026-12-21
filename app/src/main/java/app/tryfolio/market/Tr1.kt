package app.tryfolio.market

import java.time.LocalDate
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import app.tryfolio.engine.findAllSparingly

// British mandatory notifications "Holding(s) in Company" (TR-1 under DTR 5): title recognition, splitting a
// form into lines and reading holder, reasons, reference dates and voting rights shares. The form does not name
// the threshold; it is derived from before and after.
object Tr1 {

    // One filing in a list: time in ms, title, source statement (e.g. RNS), link to the filing
    data class Eintrag(val zeit: Long, val titel: String, val quelle: String, val link: String)

    // Shares in percent; unter = value x, if instead of a number it says "below x%" / "under x%" / "less than x%" / "<x%"
    data class Stand(val aktien: Double?, val instrumente: Double?, val gesamt: Double?, val unter: Double? = null)

    enum class Grund { STIMMRECHTE, INSTRUMENTE, AUFTEILUNG, ANDERES }

    // Derived threshold in whole percent; steigend = reached or exceeded, otherwise fallen below
    data class Schwelle(val prozent: Int, val steigend: Boolean)

    data class Meldung(
        val halter: String,          // Section 3, name; empty if not readable
        val sitz: String,            // Section 3, city and country joined with ", "; may be empty
        val gruende: Set<Grund>,     // Section 2
        val hinweis: String,         // Section 2: "Comments" or text after "Other (please specify):"; otherwise empty
        val stichtag: Long?,         // Section 5 as ms (12:00 UTC of the day)
        val gemeldet: Long?,         // Section 6 as ms (12:00 UTC)
        val nachher: Stand,
        val vorher: Stand?,          // null if all values are missing
        val stimmrechte: Long?,      // Section 7, Total number of voting rights held in issuer
        val nichtUk: Boolean,        // Section 1: non-UK issuer
    ) {
        val schwelle: Schwelle? get() = quantileThreshold(vorher, nachher, nichtUk)
    }

    // Title of a voting rights filing; filings about voting rights totals and managers are excluded
    fun isVotingRightsNotice(titel: String): Boolean {
        val t = titel.lowercase()
        if (t.contains("total voting rights") || t.contains("director")) return false
        return t.contains("holding(s) in company") || t.contains("holdings in company") || t.contains("holding in company") ||
            t.contains("tr-1") || t.contains("tr1 ") || t.endsWith("tr1") || t.contains("major holding") ||
            t.contains("major interest") || t.contains("major shareholding") || t.contains("notification of major") ||
            t.contains("notification of significant")
    }

    // Single filing as lines: content of the template with shadowrootmode, otherwise body, otherwise everything. Outside
    // tables every closing p ends the line (even if empty), br, div, li and h1 to h6 only with
    // text. In tables each tr becomes one line of all cells, empty ones too; completely empty lines
    // are dropped. A table inside a cell first outputs the outer line begun so far, after which the
    // outer line continues with a new cell.
    fun linesFor(html: String): List<List<String>> {
        val koerper = TEMPLATE.find(html)?.groupValues?.get(1)
            ?: BODY.find(html)?.groupValues?.get(1)
            ?: html
        val inhalt = koerper
            .replace(Regex("(?s)<!--.*?-->"), " ")
            .replace(Regex("(?is)<(style|script|head)\\b.*?</\\1>"), " ")
            .replace(Regex("(?i)<![^>]*>"), " ")
            .replace(Regex("(?i)<img\\b[^>]*>"), " ")

        // Whitespace before comma, semicolon and closing parenthesis comes from tag boundaries and is dropped
        fun cleanCompanyName(roh: String): String =
            InsiderQuellen.entitiesOf(roh).replace('\u00A0', ' ').replace(Regex("\\s+"), " ")
                .replace(Regex(" (?=[,;)])"), "").trim()

        val aus = ArrayList<List<String>>()
        val zeile = StringBuilder()
        val rahmen = ArrayList<Rahmen>()

        fun addTextLine(immer: Boolean) {
            val s = cleanCompanyName(zeile.toString())
            if (immer || s.isNotEmpty()) aus.add(listOf(s))
            zeile.setLength(0)
        }

        fun seriesOf(r: Rahmen) {
            val rohe = ArrayList(r.zellen)
            r.zelle?.let { rohe.add(it.toString()) }
            val voll = rohe.map { cleanCompanyName(it) }
            if (voll.isNotEmpty() && voll.any { it.isNotEmpty() }) aus.add(voll)
            r.zellen.clear()
            r.zelle = null
        }

        var pos = 0
        val markenTreffer = TAG_MUSTER.findAllSparingly(inhalt).iterator()
        while (true) {
            val marke = if (markenTreffer.hasNext()) markenTreffer.next() else null
            val text = if (marke == null) inhalt.substring(pos) else inhalt.substring(pos, marke.range.first)
            val ziel = if (rahmen.isEmpty()) zeile else rahmen.last().zelle
            if (text.isNotEmpty()) ziel?.append(text)
            if (marke == null) break
            ziel?.append(' ')
            val schliessend = marke.groupValues[1] == "/"
            val name = marke.groupValues[2].lowercase()
            when (name) {
                "table" -> {
                    if (!schliessend) {
                        if (rahmen.isEmpty()) addTextLine(false) else seriesOf(rahmen.last())
                        rahmen.add(Rahmen())
                    } else if (rahmen.isNotEmpty()) {
                        seriesOf(rahmen.removeAt(rahmen.size - 1))
                        rahmen.lastOrNull()?.let { it.zelle = StringBuilder() }
                    }
                }
                "td", "th" -> {
                    val r = rahmen.lastOrNull()
                    if (r != null) {
                        r.zelle?.let { r.zellen.add(it.toString()) }
                        r.zelle = if (schliessend) null else StringBuilder()
                    }
                }
                "tr" -> {
                    val r = rahmen.lastOrNull()
                    if (r != null && (schliessend || r.zellen.isNotEmpty() || r.zelle != null)) seriesOf(r)
                }
                else -> {
                    if (rahmen.isEmpty()) {
                        if (name == "p" && schliessend) addTextLine(true)
                        else if (name == "br" || (schliessend && (name == "div" || name == "li" ||
                                (name.length == 2 && name[0] == 'h' && name[1] in '1'..'6')))) addTextLine(false)
                    } else if (name == "p" || name == "br" || name == "div") {
                        rahmen.last().zelle?.append(' ')
                    }
                }
            }
            pos = marke.range.last + 1
        }
        addTextLine(false)
        while (rahmen.isNotEmpty()) seriesOf(rahmen.removeAt(rahmen.size - 1))
        return aus
    }

    // Read a form; null if neither holder nor total share could be read or something went wrong
    fun readFrom(html: String): Meldung? = runCatching {
        val z = linesFor(html)
        val halterName = holdersOf(z)
        var nachherPaar: Pair<Stand, Long?> = Pair(Stand(null, null, null), null)
        var vorherPaar: Pair<Stand, Long?>? = null
        val bereich = sectionRange(z, 7)
        if (bereich != null) {
            for (i in bereich.first + 1..bereich.last) {
                val b = displayLabel(z[i])
                if (b.startsWith("resulting situation")) nachherPaar = position(z, i)
                else if (b.startsWith("position of previous notification")) vorherPaar = position(z, i)
            }
        }
        var vorherStand = vorherPaar?.first
        if (vorherStand != null && vorherStand.aktien == null && vorherStand.instrumente == null && vorherStand.gesamt == null && vorherStand.unter == null)
            vorherStand = null
        if (halterName.isEmpty() && nachherPaar.first.gesamt == null) return@runCatching null
        Meldung(
            halterName,
            domicile(z),
            moveReasons(z),
            noteFor(z),
            sectionDate(z, 5),
            sectionDate(z, 6),
            nachherPaar.first,
            vorherStand,
            nachherPaar.second,
            isNonUkIssuer(z))
    }.getOrNull()

    // First number in the text as percent; below and similar texts and values outside 0 to 100 are not a number
    fun percentOf(text: String): Double? {
        val t = text.lowercase()
        if (t.contains("below") || t.contains("under") || t.contains("less than") || t.contains("<")) return null
        val m = ZAHL.find(t) ?: return null
        val wert = numberFrom(m.value) ?: return null
        return if (wert in 0.0..100.0) wert else null
    }

    // Number after below, under, less than or "<"; otherwise null
    fun parseCellNumber(text: String): Double? {
        val t = text.lowercase()
        if (!(t.contains("below") || t.contains("under") || t.contains("less than") || t.contains("<"))) return null
        val m = ZAHL.find(t) ?: return null
        val wert = numberFrom(m.value) ?: return null
        return if (wert in 0.0..100.0) wert else null
    }

    // First number in the text as number of voting rights; thousands commas and decimal places are dropped
    fun countOf(text: String): Long? {
        val m = ZAHL.find(text) ?: return null
        val w = m.value.replace(",", "")
        return if (w.contains('.')) w.toDoubleOrNull()?.roundToLong() else w.toLongOrNull()
    }

    // Date as ms at 12:00 UTC; English month names (before and after the day), numeric and ISO notation
    fun dayOf(text: String): Long? {
        fun dateOf(tagWert: Int?, monat: Int?, jahr: Int?): Long? {
            if (tagWert == null || monat == null || jahr == null) return null
            return runCatching {
                LocalDate.of(jahr, monat, tagWert).toEpochDay() * 86_400_000L + 43_200_000L
            }.getOrNull()
        }
        DATUM_NAMEN.find(text)?.let {
            return dateOf(it.groupValues[1].toIntOrNull(), MONATE[it.groupValues[2].lowercase().take(3)], it.groupValues[3].toIntOrNull())
        }
        DATUM_NAME_VORNE.find(text)?.let {
            return dateOf(it.groupValues[2].toIntOrNull(), MONATE[it.groupValues[1].lowercase().take(3)], it.groupValues[3].toIntOrNull())
        }
        DATUM_ISO.find(text)?.let {
            return dateOf(it.groupValues[3].toIntOrNull(), it.groupValues[2].toIntOrNull(), it.groupValues[1].toIntOrNull())
        }
        DATUM_ZAHLEN.find(text)?.let {
            return dateOf(it.groupValues[1].toIntOrNull(), it.groupValues[2].toIntOrNull(), it.groupValues[3].toIntOrNull())
        }
        return null
    }

    // Notification levels: UK every full percent threshold from 3, non-UK only 5, 10, 15, 20, 25, 30, 50 and 75
    fun reportingThresholds(nichtUk: Boolean): List<Int> =
        if (nichtUk) listOf(5, 10, 15, 20, 25, 30, 50, 75) else (3..100).toList()

    // Derive the threshold from before and after; a "below" statement counts as falling below
    fun quantileThreshold(vorher: Stand?, nachher: Stand, nichtUk: Boolean): Schwelle? {
        if (nachher.unter != null) return Schwelle(nachher.unter.roundToInt(), false)
        val stufen = reportingThresholds(nichtUk)
        val kleinste = stufen.first()
        val nullAlsNull = vorher != null && vorher.aktien == null && vorher.instrumente == null &&
            vorher.gesamt == null && vorher.unter != null
        val paare = listOf(nachher.gesamt to vorher?.gesamt, nachher.aktien to vorher?.aktien, nachher.instrumente to vorher?.instrumente)
        for ((x, y) in paare) {
            if (x == null) continue
            val xx = roundValue(x)
            val yy = when {
                y != null -> roundValue(y)
                nullAlsNull -> 0.0
                else -> null
            }
            if (yy == null) {
                if (xx >= kleinste) return Schwelle(stufen.last { it <= xx }, true)
                return Schwelle(kleinste, false)
            }
            if (xx > yy) {
                val t = stufen.lastOrNull { it > yy && it <= xx }
                if (t != null) return Schwelle(t, true)
            } else if (xx < yy) {
                val t = stufen.firstOrNull { it > xx && it <= yy }
                if (t != null) return Schwelle(t, false)
            }
        }
        return null
    }

    // One table level while splitting
    private class Rahmen {
        val zellen = ArrayList<String>()
        var zelle: StringBuilder? = null
    }

    private val TEMPLATE = Regex("<template\\b[^>]*shadowrootmode=\"open\"[^>]*>(.*?)</template>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val BODY = Regex("<body\\b[^>]*>(.*?)</body>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val TAG_MUSTER = Regex("<(/?)([a-zA-Z][a-zA-Z0-9]*)\\b[^>]*>")
    private val ZAHL = Regex("\\d+(?:[.,]\\d+)*")
    private val KOPF = Regex("^(\\d{1,2})[a-z]?\\.\\s")
    private val DATUM_NAMEN = Regex("(\\d{1,2})(?:st|nd|rd|th)?[ -]([A-Za-z]{3,9})[ -](\\d{4})", RegexOption.IGNORE_CASE)
    private val DATUM_NAME_VORNE = Regex("([A-Za-z]{3,9}) (\\d{1,2})(?:st|nd|rd|th)?,? (\\d{4})", RegexOption.IGNORE_CASE)
    private val PLATZHALTER = Regex("^(n/?a|nil|none|-)$")
    private val DATUM_ISO = Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})")
    private val DATUM_ZAHLEN = Regex("(\\d{1,2})[./](\\d{1,2})[./](\\d{4})")
    private val MONATE = mapOf("jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6, "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12)

    // Labels after which no value follows in the next line
    private val BEKANNT = listOf("name", "city", "country", "full name", "isin", "issuer name", "uk or non-uk", "comments")

    // Number with a point as decimal mark; a single comma counts as decimal mark, several as separators
    private fun numberFrom(wert: String): Double? = when {
        wert.contains('.') -> wert.replace(",", "").toDoubleOrNull()
        wert.count { it == ',' } == 1 -> wert.replace(',', '.').toDoubleOrNull()
        else -> wert.replace(",", "").toDoubleOrNull()
    }

    // Round to four decimal places so that rounding residues do not disturb the comparison
    private fun roundValue(wert: Double): Double = round(wert * 10_000.0) / 10_000.0

    // First non-empty cell of a line as index
    private fun firstCellIndex(zeile: List<String>): Int = zeile.indexOfFirst { it.isNotBlank() }

    // First non-empty cell of a line, lower case and without repeated whitespace
    private fun displayLabel(zeile: List<String>): String =
        zeile.firstOrNull { it.isNotBlank() }?.lowercase()?.replace(Regex("\\s+"), " ")?.trim() ?: ""

    // Number of a section header, otherwise null
    private fun numberInHeader(zeile: List<String>): Int? =
        KOPF.find(displayLabel(zeile))?.groupValues?.get(1)?.toIntOrNull()

    // Range of a section: header up to before the next header with a higher number
    private fun sectionRange(z: List<List<String>>, nr: Int): IntRange? {
        val anfang = z.indices.firstOrNull { numberInHeader(z[it]) == nr } ?: return null
        var ende = z.size
        for (j in anfang + 1 until z.size) {
            val n = numberInHeader(z[j])
            if (n != null && n > nr) {
                ende = j
                break
            }
        }
        return anfang until ende
    }

    // Value for a label: part after the colon, first non-empty following cell or the
    // next line, if both are single-cell and the following line is neither a header nor a label
    private fun valueFor(z: List<List<String>>, i: Int, k: Int): String {
        val zelle = z[i].getOrNull(k).orEmpty()
        val doppelpunkt = zelle.indexOf(':')
        if (doppelpunkt >= 0) {
            val teil = zelle.substring(doppelpunkt + 1).trim()
            if (teil.isNotEmpty()) return teil
        }
        for (j in k + 1 until z[i].size) {
            val teil = z[i][j].trim()
            if (teil.isNotEmpty()) return teil
        }
        if (z[i].size == 1 && i + 1 < z.size) {
            val folge = z[i + 1]
            val b = displayLabel(folge)
            if (folge.size == 1 && numberInHeader(folge) == null && BEKANNT.none { b.startsWith(it) })
                return folge.firstOrNull().orEmpty()
        }
        return ""
    }

    // Section 3: name of the notifying person, alternatively the header itself
    private fun holdersOf(z: List<List<String>>): String {
        val bereich = sectionRange(z, 3) ?: return ""
        for (i in bereich.first + 1..bereich.last) {
            val k = firstCellIndex(z[i])
            val b = displayLabel(z[i])
            if (k >= 0 && b.startsWith("name") && !b.startsWith("name of the proxy")) return valueFor(z, i, k)
        }
        val kopfText = displayLabel(z[bereich.first])
        return if (KOPF.replace(kopfText, "").startsWith("full name of person"))
            valueFor(z, bereich.first, maxOf(0, firstCellIndex(z[bereich.first]))) else ""
    }

    // Section 3: city and country, joined with ", "
    private fun domicile(z: List<List<String>>): String {
        val bereich = sectionRange(z, 3) ?: return ""
        var ort = ""
        var land = ""
        for (i in bereich.first + 1..bereich.last) {
            val k = firstCellIndex(z[i])
            if (k < 0) continue
            val b = displayLabel(z[i])
            when {
                b.startsWith("city and country") -> return valueFor(z, i, k)
                b.startsWith("city of registered office") -> ort = valueFor(z, i, k)
                b.startsWith("country of registered office") -> land = valueFor(z, i, k)
            }
        }
        return listOf(ort, land).filter { it.isNotEmpty() }.joinToString(", ")
    }

    // Section 2: tick-box lines with X count, otherwise all single-cell lines up to the Comments line; a
    // tick-box table without X yields no reasons. Assignment per semicolon piece
    private fun moveReasons(z: List<List<String>>): Set<Grund> {
        val bereich = sectionRange(z, 2) ?: return emptySet()
        val bisKommentar = (bereich.first + 1..bereich.last).map { z[it] }.takeWhile { !displayLabel(it).startsWith("comments") }
        val kreuz = { zeile: List<String> -> zeile.any { it.trim().equals("x", true) } }
        val nutzbare = when {
            bisKommentar.any(kreuz) -> bisKommentar.filter(kreuz)
            bisKommentar.any { zeile -> zeile.size > 1 } -> emptyList()
            else -> bisKommentar
        }
        val aus = LinkedHashSet<Grund>()
        for (zeile in nutzbare) {
            for (stueck in zeile.joinToString(" ").lowercase().split(";")) {
                val s = stueck.trim()
                when {
                    s.contains("disposal of voting rights") -> aus.add(Grund.STIMMRECHTE)
                    s.contains("disposal of financial instruments") -> aus.add(Grund.INSTRUMENTE)
                    s.contains("changing the breakdown") -> aus.add(Grund.AUFTEILUNG)
                    s.startsWith("other") -> aus.add(Grund.ANDERES)
                }
            }
        }
        return aus
    }

    // Section 2: value of the Comments line or text after "Other (please specify):"
    private fun noteFor(z: List<List<String>>): String {
        val bereich = sectionRange(z, 2) ?: return ""
        for (i in bereich.first + 1..bereich.last) {
            val k = firstCellIndex(z[i])
            if (k >= 0 && displayLabel(z[i]).startsWith("comments")) return valueFor(z, i, k)
        }
        for (i in bereich.first + 1..bereich.last) {
            val k = firstCellIndex(z[i])
            if (k >= 0 && displayLabel(z[i]).startsWith("other (please specify)")) {
                val zelle = z[i][k]
                val p = zelle.indexOf(':')
                return if (p >= 0) zelle.substring(p + 1).trim() else ""
            }
        }
        return ""
    }

    // Date after the header of a section (5 = reference date, 6 = notification date)
    private fun sectionDate(z: List<List<String>>, nr: Int): Long? {
        val i = z.indices.firstOrNull { numberInHeader(z[it]) == nr } ?: return null
        val k = firstCellIndex(z[i])
        return if (k >= 0) dayOf(valueFor(z, i, k)) else null
    }

    // Section 7: one position (after or before) with number of voting rights; columns via the header line with
    // "attached to shares" at most three lines before it, otherwise by position
    private fun position(z: List<List<String>>, i: Int): Pair<Stand, Long?> {
        val zeile = z[i]
        val b = firstCellIndex(zeile)
        var aktienText: String? = null
        var instrumenteText: String? = null
        var gesamtText: String? = null
        var stimmenText: String? = null
        var kopfZeile: List<String>? = null
        for (j in i - 1 downTo maxOf(0, i - 3)) {
            if (z[j].any { it.lowercase().contains("attached to shares") }) {
                kopfZeile = z[j]
                break
            }
        }
        if (zeile.size > 1 && kopfZeile != null && kopfZeile.size == zeile.size) {
            for (k in kopfZeile.indices) {
                val t = kopfZeile[k].lowercase()
                when {
                    t.contains("attached to shares") -> aktienText = zeile.getOrNull(k)
                    t.contains("financial instruments") -> instrumenteText = zeile.getOrNull(k)
                    t.contains("total of both") -> gesamtText = zeile.getOrNull(k)
                    t.contains("total number") -> stimmenText = zeile.getOrNull(k)
                }
            }
        } else if (zeile.size > 1) {
            aktienText = zeile.getOrNull(b + 1)
            instrumenteText = zeile.getOrNull(b + 2)
            gesamtText = zeile.getOrNull(b + 3)
            stimmenText = zeile.getOrNull(b + 4)
        } else {
            val werte = ArrayList<String>()
            for (j in i + 1 until z.size) {
                if (werte.size >= 4 || z[j].size != 1) break
                val text = z[j][0]
                val b = displayLabel(z[j])
                // A section header or the next position ends the values; placeholders such as N/A count as empty
                if (numberInHeader(z[j]) != null || b.startsWith("resulting situation") || b.startsWith("position of previous")) break
                if (PLATZHALTER.matches(b)) { werte.add(""); continue }
                if (text.isNotEmpty() && text.none { it.isDigit() }) break
                werte.add(text)
            }
            aktienText = werte.getOrNull(0)
            instrumenteText = werte.getOrNull(1)
            gesamtText = werte.getOrNull(2)
            stimmenText = werte.getOrNull(3)
        }
        val aktien = aktienText?.let { percentOf(it) }
        val instrumente = instrumenteText?.let { percentOf(it) }
        var gesamt = gesamtText?.let { percentOf(it) }
        if (gesamt == null && (aktien != null || instrumente != null)) gesamt = (aktien ?: 0.0) + (instrumente ?: 0.0)
        val unter = listOfNotNull(gesamtText, aktienText).firstNotNullOfOrNull { t -> if (percentOf(t) == null) parseCellNumber(t) else null }
        val stimmen = stimmenText?.let { countOf(it) }
        return Pair(Stand(aktien, instrumente, gesamt, unter), stimmen)
    }

    // Section 1: non-UK issuer via the value of the UK line or a ticked box
    private fun isNonUkIssuer(z: List<List<String>>): Boolean {
        val bereich = sectionRange(z, 1) ?: return false
        for (i in bereich) {
            val k = firstCellIndex(z[i])
            if (k < 0) continue
            val b = displayLabel(z[i])
            if (b == "uk or non-uk issuer" && valueFor(z, i, k).lowercase().contains("non")) return true
            if (b.startsWith("non-uk issuer") && z[i].any { it.trim().equals("x", true) }) return true
        }
        return false
    }
}
