package app.tryfolio.engine

import app.tryfolio.market.IpoKalender

// Information from the prospectus of an IPO (S-1, F-1, 424B4): shareholders before the offering from the table
// „Principal Stockholders“, the banks from the table under „Underwriting“ and the lock-up period of the existing shareholders.
// Pure functions on the HTML of the prospectus; what cannot be read reliably is missing from the result.
object IpoProspekt {

    // anteil in percent before the offering; gesellschaft: fund or company, not a person.
    data class Halter(val name: String, val anteil: Double, val gesellschaft: Boolean)

    // halter descending by share. stimmrechte: the table only states the share of the voting rights.
    // gruppe: executive and supervisory board together in percent.
    data class Eigner(val halter: List<Halter>, val stimmrechte: Boolean, val gruppe: Double?)

    // aktien: allocated share count according to the table, null in the prospectus before pricing.
    data class Bank(val name: String, val aktien: Long?)

    // Share of the shares under lock-up agreement in percent. nachAngebot: relative to all shares after the offering,
    // otherwise to the shares before the offering (as the prospectus states it).
    data class Gesperrt(val anteil: Double, val nachAngebot: Boolean)

    // Shares of a class (Class A, Class B) after the offering; name is the letter, stimmen the votes per share.
    data class Gattung(val name: String, val aktien: Long, val stimmen: Int?)

    // Information from the section „The Offering“, each in shares. angeboten without over-allotment, danach without
    // over-allotment. neu: shares from a capital increase (money to the company), verkauf: shares of the existing shareholders.
    // gattungen only with several classes. stimmenAnteil: share of the offered shares in all votes in percent.
    data class Angebot(
        val angeboten: Long?,
        val neu: Long?,
        val verkauf: Long?,
        val mehrzuteilung: Long?,
        val danach: Long?,
        val gattungen: List<Gattung> = emptyList(),
        val stimmenAnteil: Double? = null,
    ) {
        // Freely tradable share in percent: offered shares against all shares afterwards
        val frei: Double? get() {
            val a = angeboten ?: return null
            val d = danach ?: return null
            return if (a > 0 && a <= d) a * 100.0 / d else null
        }
    }

    // One stage of a staggered release: after this many days up to anteil percent of the locked shares become free.
    data class Stufe(val tage: Int, val anteil: Double)

    data class Auszug(
        val eigner: Eigner?, val banken: List<Bank>, val sperrfristTage: Int?, val gesperrt: Gesperrt? = null, val angebot: Angebot? = null,
        val stufen: List<Stufe> = emptyList(),
    ) {
        val leer get() = eigner == null && banken.isEmpty() && sperrfristTage == null && angebot == null && stufen.isEmpty()
    }

    // This many rows are shown, the rest is collapsed.
    const val HALTER_OFFEN = 5
    const val BANKEN_OFFEN = 3

    private val ENDGUELTIG = setOf("424B4", "424B1")
    private val VORLAEUFIG = setOf("S-1/A", "F-1/A", "S-1", "F-1")

    // Prospectus that is read from: the first final one (that of the IPO, later ones belong to follow-on offerings),
    // otherwise the newest filed one. HTML documents only.
    fun choiceOf(doks: List<IpoKalender.Dokument>): IpoKalender.Dokument? {
        val html = doks.filter { it.link.endsWith(".htm", true) || it.link.endsWith(".html", true) }
        return html.filter { it.formular in ENDGUELTIG }.minByOrNull { it.tag }
            ?: html.filter { it.formular in VORLAEUFIG }.maxByOrNull { it.tag }
    }

    fun readFrom(html: String): Auszug = Auszug(ownersTable(html), underwriterBanks(html), lockupDays(html), isBlocked(html), offerOf(html), lockupSteps(html))

    // ------------------------------------------------------------ Tables

    // Whitespace in the raw HTML
    private const val L = "(?:\\s|&nbsp;|&#160;|&#xa0;|&#xA0;)+"
    private const val L0 = "(?:\\s|&nbsp;|&#160;|&#xa0;|&#xA0;)*"

    private class Zelle(val spalte: Int, val breite: Int, val text: String)

    private val ZEILE = Regex("(?is)<tr\\b.*?</tr>")
    private val ZELLE = Regex("(?is)<t[dh]\\b([^>]*)>(.*?)</t[dh]>")
    private val COLSPAN = Regex("(?i)colspan\\s*=\\s*[\"']?(\\d+)")
    private val TAG = Regex("(?s)<[^>]*>")
    private val RAUM = Regex("\\s+")

    private fun toPlainText(html: String): String =
        Zahlenmitteilung.entitiesOf(html.replace(TAG, " ")).replace('\u00a0', ' ').replace(RAUM, " ").trim()

    // Rows of a table with the column of each cell (colspan counts).
    private fun weeklyGrid(tabelle: String): List<List<Zelle>> = ZEILE.findAllSparingly(tabelle).map { z ->
        var spalte = 0
        ZELLE.findAll(z.value).map { m ->
            val breite = COLSPAN.find(m.groupValues[1])?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 100) ?: 1
            Zelle(spalte, breite, toPlainText(m.groupValues[2])).also { spalte += breite }
        }.toList()
    }.toList()

    // The table in which the position lies; null outside a table.
    private fun tableAround(html: String, stelle: Int): String? {
        val von = html.lastIndexOf("<table", stelle, ignoreCase = true)
        if (von < 0) return null
        val zuVorher = html.lastIndexOf("</table", stelle, ignoreCase = true)
        if (zuVorher > von) return null
        val bis = html.indexOf("</table", stelle, ignoreCase = true)
        if (bis < 0 || bis - von > 1_500_000) return null
        return html.substring(von, bis)
    }

    // ------------------------------------------------------------ Shareholders

    private enum class Art { ZAHL, PROZENT, DEZIMAL, STERN, STRICH }
    private class Wert(val spalte: Int, var art: Art, val zahl: Double, val text: String)

    private val GANZ = Regex("^\\d{1,3}(,\\d{3})+$|^\\d+$")
    private val DEZIMAL = Regex("^\\d+\\.\\d+$")
    private val PROZENT = Regex("^(\\d+(?:\\.\\d+)?)\\s*%$")
    private val STERN = Regex("^\\*+\\s*%?$|^<\\s*1(\\.0)?\\s*%?$|^(?i:less than (1|one)\\s*%?)$")
    private val STRICH = Regex("^[-\u2010\u2011\u2012\u2013\u2014\u2212\uFFFD]+\\s*%?$")

    // Footnote marks after a value („1,415,826,462 (2)“, „9.63%(3)“, „*(4)“); the footnote alone stays
    private val FUSS_WERT = Regex("(?<=[\\d%*])\\s*(?:\\(\\d{1,3}\\)|\\([a-z]\\)|[†‡§])+$")

    // Values of a row after the name; a „%“ in its own cell belongs to the number before it.
    private fun valuesOf(zeile: List<Zelle>): List<Wert> {
        val aus = ArrayList<Wert>()
        for (z in zeile) {
            val t = FUSS_WERT.replace(z.text.removePrefix("$").trim(), "").trim()
            if (t.isEmpty()) continue
            if (t == "%") {
                aus.lastOrNull()?.takeIf { it.art == Art.ZAHL || it.art == Art.DEZIMAL }?.let { it.art = Art.PROZENT }
                continue
            }
            val p = PROZENT.matchEntire(t)
            when {
                p != null -> aus += Wert(z.spalte, Art.PROZENT, p.groupValues[1].toDoubleOrNull() ?: continue, t)
                GANZ.matches(t) -> aus += Wert(z.spalte, Art.ZAHL, t.replace(",", "").toDoubleOrNull() ?: continue, t)
                DEZIMAL.matches(t) -> aus += Wert(z.spalte, Art.DEZIMAL, t.toDoubleOrNull() ?: continue, t)
                STERN.matches(t) -> aus += Wert(z.spalte, Art.STERN, 0.0, t)
                STRICH.matches(t) -> aus += Wert(z.spalte, Art.STRICH, 0.0, t)
            }
        }
        return aus
    }

    private val FUSSNOTE = Regex("\\s*\\(\\s*\\d{1,3}\\s*\\)|[\u2020\u2021\u00a7*]+$")
    private val VERBUND = Regex("(?i)^(?:(?:entities|funds|persons|investment funds|funds and accounts|accounts)\\s+(?:affiliated|associated)\\s+with|funds\\s+(?:managed|advised)\\s+by)\\s+")
    private val FIRMA = Regex(
        "(?i)\\b(l\\.?p\\.?|l\\.?l\\.?c\\.?|llp|inc\\.?|incorporated|corp\\.?|corporation|ltd\\.?|limited|plc|gmbh|ag|s\\.?a\\.?|n\\.?v\\.?|b\\.?v\\.?|a/s|" +
            "fund|funds|capital|ventures?|partners|holdings?|trust|management|investments?|authority|company|co\\.|group|foundation|bank|advisors|associates|university)\\b",
    )
    private val KEIN_HALTER = Regex("(?i)^(total|shares\\s|all\\s+other|other\\s+selling|selling\\s+(stock|share)holders)|as\\s+a\\s+group")
    private val NUR_FUSSNOTE = Regex("^(\\(\\d{1,3}\\))+$")
    private val GRUPPE_ZEILE = Regex("(?i)as\\s+a\\s+group")

    private fun holderName(roh: String): Pair<String, Boolean> {
        var s = roh
        while (true) {
            val t = s.replace(FUSSNOTE, "").trim().trimEnd(':', ',', ' ')
            if (t == s) break
            s = t
        }
        val ohne = s.replace(VERBUND, "")
        return ohne to (ohne != s || FIRMA.containsMatchIn(ohne))
    }

    // Column range of the percentage before the offering: from the header rows. Preferably the share of all shares,
    // with several classes otherwise the voting rights. null if the header rows yield nothing.
    private class Ziel(val von: Int, val bis: Int, val stimmrechte: Boolean)

    private fun targetOf(kopf: List<List<Zelle>>, daten: List<List<Wert>>): Ziel? {
        fun headerText(spalte: Int) = kopf.joinToString(" ") { z -> z.firstOrNull { spalte >= it.spalte && spalte < it.spalte + it.breite }?.text.orEmpty() }.lowercase()
        // lowest labelled header cell above the column
        fun headerCell(spalte: Int): Zelle? = kopf.asReversed().firstNotNullOfOrNull { z -> z.firstOrNull { spalte >= it.spalte && spalte < it.spalte + it.breite && it.text.isNotBlank() } }
        val prozentSpalten = daten.flatMap { z -> z.filter { it.art == Art.PROZENT }.map { it.spalte } }.distinct().sorted()
        if (prozentSpalten.isEmpty()) return null
        val nachher = Regex("\\bafter\\b|\\boffered\\b|being sold|to be sold|following (this|the) offering")
        val grenze = prozentSpalten.firstOrNull { nachher.containsMatchIn(headerText(it)) } ?: Int.MAX_VALUE
        // Ranges: one per header cell, columns without a header cell individually
        val bereiche = LinkedHashMap<Pair<Int, Int>, String>()
        for (s in prozentSpalten) {
            if (s >= grenze) break
            val k = headerCell(s)
            val b = if (k == null) s to s else k.spalte to k.spalte + k.breite - 1
            bereiche.getOrPut(b) { headerText(s) }
        }
        if (bereiche.isEmpty()) return null
        val liste = bereiche.entries.toList()
        val gesamt = liste.firstOrNull { it.value.contains("total") && !it.value.contains("voting") && !it.value.contains("class") }
        val stimmen = liste.firstOrNull { it.value.contains("voting") }
        val wahl = gesamt ?: liste.singleOrNull() ?: stimmen ?: liste.first()
        return Ziel(wahl.key.first, wahl.key.second, wahl.value.contains("voting"))
    }

    private fun ownersFromTable(tabelle: String): Eigner? {
        val zeilen = weeklyGrid(tabelle)
        class Daten(val name: String, val werte: List<Wert>)
        val kopf = ArrayList<List<Zelle>>()
        val daten = ArrayList<Daten>()
        for (z in zeilen) {
            val erste = z.firstOrNull { it.text.isNotBlank() } ?: continue
            val rest = z.filter { it.spalte > erste.spalte }
            val w = valuesOf(rest)
            val gefuellt = rest.count { it.text.isNotBlank() && it.text != "%" && it.text != "$" && !NUR_FUSSNOTE.matches(it.text) }
            val istDaten = erste.text.any { it.isLetter() } && w.isNotEmpty() && w.size == gefuellt
            // Intermediate rows („5% Stockholders:“) with only one cell at the start of the row are not header rows
            if (istDaten) daten += Daten(erste.text, w) else if (daten.isEmpty() && !(gefuellt == 0 && erste.spalte == 0)) kopf += z
        }
        if (daten.size < 2) return null
        val ziel = targetOf(kopf, daten.map { it.werte })
        // Percent before the offering per row; without usable header rows the first percentage
        fun shareOf(w: List<Wert>): Double? {
            val v = if (ziel != null) w.firstOrNull { it.spalte >= ziel.von && it.spalte <= ziel.bis && it.art != Art.ZAHL }
            else w.firstOrNull { it.art == Art.PROZENT || it.art == Art.STERN }
            return v?.takeIf { it.art == Art.PROZENT || it.art == Art.DEZIMAL }?.zahl?.takeIf { it > 0 && it <= 100.0 }
        }
        class Roh(val halter: Halter, val aktien: String?)
        val roh = daten.filter { !KEIN_HALTER.containsMatchIn(it.name) }.mapNotNull { d ->
            val a = shareOf(d.werte) ?: return@mapNotNull null
            val (name, firma) = holderName(d.name)
            if (name.length < 2) return@mapNotNull null
            Roh(Halter(name, a, firma), d.werte.firstOrNull { it.art == Art.ZAHL }?.text)
        }
        // A supervisory board member to whom the shares of their fund are attributed appears once more with the same share count
        val firmenAktien = roh.filter { it.halter.gesellschaft && it.aktien != null }.map { it.aktien to it.halter.anteil }.toSet()
        val halter = roh.filter { it.halter.gesellschaft || (it.aktien to it.halter.anteil) !in firmenAktien }
            .map { it.halter }.distinctBy { it.name.lowercase() }.sortedWith(compareByDescending<Halter> { it.anteil }.thenBy { it.name })
        if (halter.isEmpty()) return null
        val gruppe = daten.firstOrNull { GRUPPE_ZEILE.containsMatchIn(it.name) }?.let { shareOf(it.werte) }
        return Eigner(halter, ziel?.stimmrechte == true, gruppe)
    }

    private val GRUPPE = Regex("(?i)as${L}a${L}group")
    private val UEBERSCHRIFT = Regex("(?i)principal$L(?:and${L}selling$L)?(?:stock|share)holders|security${L}ownership${L}of${L}certain${L}beneficial${L}owners")
    private val WIRTSCHAFTLICH = Regex("(?i)benefici")

    // Table of beneficial owners: the one with the row „as a group“, otherwise the first readable one after the
    // heading of the section.
    fun ownersTable(html: String): Eigner? {
        for (m in GRUPPE.findAllSparingly(html)) {
            val t = tableAround(html, m.range.first) ?: continue
            val davor = html.substring(maxOf(0, m.range.first - t.length - 20_000), m.range.first)
            if (!WIRTSCHAFTLICH.containsMatchIn(davor)) continue
            ownersFromTable(t)?.let { return it }
        }
        for (m in UEBERSCHRIFT.findAllSparingly(html).toList().asReversed()) {
            var ab = m.range.last
            val ende = minOf(html.length, ab + 300_000)
            repeat(6) {
                val von = html.indexOf("<table", ab, ignoreCase = true)
                if (von < 0 || von >= ende) return@repeat
                val bis = html.indexOf("</table", von, ignoreCase = true)
                if (bis < 0) return@repeat
                val t = html.substring(von, bis)
                if (WIRTSCHAFTLICH.containsMatchIn(t)) ownersFromTable(t)?.takeIf { it.halter.size >= 2 }?.let { return it }
                ab = bis + 1
            }
        }
        return null
    }

    // ------------------------------------------------------------ Shareholders with all percentage columns

    // A row of the table with every percentage and the header text of its column (lower-case, e.g.
    // "class a shares", "% of total voting power"). gruppe: the row "as a group".
    class SpaltenZeile(val name: String, val gesellschaft: Boolean, val gruppe: Boolean, val spalten: List<Pair<String, Double>>)

    private fun columnRowsFromTable(tabelle: String): List<SpaltenZeile>? {
        val zeilen = weeklyGrid(tabelle)
        class Daten(val name: String, val werte: List<Wert>)
        val kopf = ArrayList<List<Zelle>>()
        val daten = ArrayList<Daten>()
        for (z in zeilen) {
            val erste = z.firstOrNull { it.text.isNotBlank() } ?: continue
            val rest = z.filter { it.spalte > erste.spalte }
            val w = valuesOf(rest)
            val gefuellt = rest.count { it.text.isNotBlank() && it.text != "%" && it.text != "$" && !NUR_FUSSNOTE.matches(it.text) }
            val istDaten = erste.text.any { it.isLetter() } && w.isNotEmpty() && w.size == gefuellt
            if (istDaten) daten += Daten(erste.text, w) else if (daten.isEmpty() && !(gefuellt == 0 && erste.spalte == 0)) kopf += z
        }
        if (daten.size < 2) return null
        fun headerText(spalte: Int) = kopf.joinToString(" ") { z -> z.firstOrNull { spalte >= it.spalte && spalte < it.spalte + it.breite }?.text.orEmpty() }.lowercase()
        val aus = daten.mapNotNull { d ->
            val gruppe = GRUPPE_ZEILE.containsMatchIn(d.name)
            if (!gruppe && KEIN_HALTER.containsMatchIn(d.name)) return@mapNotNull null
            val (name, firma) = holderName(d.name)
            if (!gruppe && name.length < 2) return@mapNotNull null
            val sp = d.werte.filter { (it.art == Art.PROZENT || it.art == Art.DEZIMAL) && it.zahl > 0 && it.zahl <= 100.0 }.map { headerText(it.spalte) to it.zahl }
            if (sp.isEmpty()) null else SpaltenZeile(if (gruppe) "" else name, firma, gruppe, sp)
        }
        return aus.takeIf { it.any { z -> !z.gruppe } }
    }

    // Like eigner, but with all percentage columns per row (multi-class tables: share per class and of the votes)
    fun ownerColumns(html: String): List<SpaltenZeile>? {
        for (m in GRUPPE.findAllSparingly(html)) {
            val t = tableAround(html, m.range.first) ?: continue
            val davor = html.substring(maxOf(0, m.range.first - t.length - 20_000), m.range.first)
            if (!WIRTSCHAFTLICH.containsMatchIn(davor)) continue
            columnRowsFromTable(t)?.let { return it }
        }
        for (m in UEBERSCHRIFT.findAllSparingly(html).toList().asReversed()) {
            var ab = m.range.last
            val ende = minOf(html.length, ab + 300_000)
            repeat(6) {
                val von = html.indexOf("<table", ab, ignoreCase = true)
                if (von < 0 || von >= ende) return@repeat
                val bis = html.indexOf("</table", von, ignoreCase = true)
                if (bis < 0) return@repeat
                val t = html.substring(von, bis)
                if (WIRTSCHAFTLICH.containsMatchIn(t)) columnRowsFromTable(t)?.takeIf { it.size >= 2 }?.let { return it }
                ab = bis + 1
            }
        }
        return null
    }

    // ------------------------------------------------------------ Banks

    // Header cell „Underwriter“ in the table or the heading „Underwriting“ shortly before it
    private val BANK_KOPF = Regex("(?i)>$L0(?:(?:Name${L}of$L)?Underwriters?|Underwriting(?:$L\\([^)<]{0,60}\\))?)$L0<")
    private val BANK_SPALTE = Regex("(?i)^(name|(name of )?underwriters?)$")
    private val BANK_MENGE = Regex("(?i)number|shares|amount|units|ADSs")

    // The first table that starts at most weite characters after the position.
    private fun tableAfter(html: String, stelle: Int, weite: Int): String? {
        val von = html.indexOf("<table", stelle, ignoreCase = true)
        if (von < 0 || von - stelle > weite) return null
        val bis = html.indexOf("</table", von, ignoreCase = true)
        if (bis < 0 || bis - von > 1_500_000) return null
        return html.substring(von, bis)
    }

    private fun banksFromTable(tabelle: String): List<Bank>? {
        val aus = ArrayList<Bank>()
        var kopf = false
        var summe = false
        for (z in weeklyGrid(tabelle)) {
            val erste = z.firstOrNull { it.text.isNotBlank() } ?: continue
            val name = erste.text
            if (!kopf) {
                val spalte = name.trimEnd(':', ' ')
                kopf = BANK_SPALTE.matches(spalte) && (spalte.contains("underwriter", true) || z.any { it !== erste && BANK_MENGE.containsMatchIn(it.text) })
                if (!kopf) return null
                continue
            }
            if (name.startsWith("Total", true)) { summe = true; break }
            if (!name.any { it.isLetter() }) continue
            val aktien = valuesOf(z.filter { it.spalte > erste.spalte }).firstOrNull { it.art == Art.ZAHL }?.zahl?.toLong()?.takeIf { it > 0 }
            aus += Bank(holderName(name).first, aktien)
        }
        return aus.distinctBy { it.name.lowercase() }.takeIf { kopf && summe && it.size in 1..40 }
    }

    // Table under „Underwriting“: header „Underwriter“ or „Name“, one row per bank, „Total“ at the end. Order
    // as in the prospectus (the lead manager is at the top).
    fun underwriterBanks(html: String): List<Bank> {
        for (m in BANK_KOPF.findAllSparingly(html)) {
            val t = tableAround(html, m.range.first) ?: tableAfter(html, m.range.last, 30_000) ?: continue
            banksFromTable(t)?.let { return it }
        }
        return emptyList()
    }

    // ------------------------------------------------------------ Lock-up period

    private val FRIST = Regex("(?i)(\\d{2,3})${L}days$L(?:after|following|from)${L}the${L}date${L}of${L}this$L(?:final$L)?prospectus")
    private val SPERRE = Regex("(?i)lock-?\\s?up|market\\s+stand-?\\s?off|not to (offer|sell|transfer|dispose)|may not|will not")
    private val ANDERE_FRIST = Regex("(?i)rule\\s+144|rule\\s+701|over-?allotment|exercisable|option to purchase")
    private val VORBEHALT = Regex("(?i)earlier of|earliest of|later of|earlier to occur")
    // Partial releases: share („up to 20%“), date „on or after the date that is“, price threshold or results as a condition
    private val STAFFEL = Regex(
        "(?i)up\\s+to\\s+\\d{1,3}(?:\\.\\d+)?\\s?%|on\\s+or\\s+after\\s+the\\s+date\\s+that\\s+is|(?:closing|last\\s+reported)\\s+(?:sale\\s+)?price|earnings|" +
            "tranche|installment|staggered|early\\s+release|partial(?:ly)?\\s+releas",
    )
    private val STAFFEL_ANTEIL = Regex("(?i)up\\s+to\\s+(\\d{1,3}(?:\\.\\d+)?)\\s?%")

    // Periods from all places „N days after the date of this prospectus“ related to the lock-up: simple (fixed
    // number), staggered (partial release or condition, anteil null without a percentage) and whether a condition
    // („earlier of“) makes the value uncertain.
    private class Fristen(val einfach: List<Int>, val gestaffelt: List<Pair<Int, Double?>>, val unsicher: Boolean)

    private fun parseDeadlines(html: String): Fristen {
        val einfach = ArrayList<Int>()
        val staffel = ArrayList<Pair<Int, Double?>>()
        for (m in FRIST.findAllSparingly(html)) {
            val davor = toPlainText(html.substring(maxOf(0, m.range.first - 2_500), m.range.first)).takeLast(350)
            val danach = toPlainText(html.substring(m.range.last + 1, minOf(html.length, m.range.last + 800))).take(220)
            // Over-allotment and the periods of rules 144 and 701 are not lock-up periods
            if (ANDERE_FRIST.containsMatchIn(davor.takeLast(150) + " " + danach.take(60))) continue
            if (!SPERRE.containsMatchIn(davor + " " + danach)) continue
            if (VORBEHALT.containsMatchIn(davor.takeLast(300))) return Fristen(emptyList(), emptyList(), true)
            val tage = m.groupValues[1].toIntOrNull() ?: continue
            // Only the sentence of the hit: the partial release in the neighbouring sentence does not make this period a staggered one
            val fenster = davor.takeLast(300).substringAfterLast(". ") + " " + danach.substringBefore(". ")
            if (STAFFEL.containsMatchIn(fenster)) staffel += tage to STAFFEL_ANTEIL.find(fenster)?.groupValues?.get(1)?.toDoubleOrNull()
            else einfach += tage
        }
        return Fristen(einfach, staffel, false)
    }

    // Days of the lock-up period (lock-up or market standoff) from the date of the prospectus. Only if all places related
    // to the lock-up state the same fixed number; a period with a condition („earlier of“) or with partial releases counts
    // as not reliably readable (then there are at most sperrstufen).
    fun lockupDays(html: String): Int? {
        val f = parseDeadlines(html)
        if (f.unsicher || f.gestaffelt.isNotEmpty()) return null
        val t = f.einfach.distinct().singleOrNull() ?: return null
        return t.takeIf { it in 30..540 }
    }

    // Staggered release as points in time with a share: only if at least two different dates each state a
    // share and no place has a condition or a date without a share. Otherwise empty.
    fun lockupSteps(html: String): List<Stufe> {
        val f = parseDeadlines(html)
        if (f.unsicher || f.gestaffelt.isEmpty() || f.gestaffelt.any { it.second == null || it.second!! <= 0.0 || it.second!! > 100.0 }) return emptyList()
        val stufen = f.gestaffelt.map { Stufe(it.first, it.second!!) }.distinct().sortedBy { it.tage }
        if (stufen.map { it.tage }.distinct().size != stufen.size || stufen.size < 2 || stufen.any { it.tage !in 30..540 }) return emptyList()
        return stufen
    }

    // ------------------------------------------------------------ Locked shares

    private val SPERRWORT = Regex("(?i)lock-?\\s?up|market\\s+stand-?\\s?off")
    private const val STUECK = "(\\d{1,3}(?:,\\d{3})+)"
    private const val GATTUNG = "(?:shares\\s+of\\s+(?:our\\s+)?(?:Class\\s+A\\s+)?(?:common\\s+stock|ordinary\\s+shares|common\\s+shares)|(?:ordinary|common)\\s+shares)"

    // „holders of approximately 97% of our outstanding shares“ with a lock-up agreement in the same sentence. Only from 50 %:
    // smaller numbers mostly describe the group („holders of more than 5%“), not the locked share.
    private val HALTER_ANTEIL = Regex(
        "(?i)(?:holders|owners)\\s+of\\s+(?:approximately\\s+|more\\s+than\\s+|over\\s+|at\\s+least\\s+)?(\\d{2,3}(?:\\.\\d+)?)\\s?%\\s+of\\s+(?:our|the)\\s+(?:[A-Za-z,-]+\\s+){0,8}?" +
            "(?:shares|stock|securities)",
    )

    // Shares after the offering: „we will have 100,000,000 shares of common stock outstanding“
    private val AUSSTEHEND = listOf(
        Regex("(?i)$STUECK\\s+$GATTUNG[^.;]{0,60}?\\s(?:will\\s+be\\s+)?outstanding"),
        Regex("(?i)will\\s+have\\s+(?:outstanding\\s+)?(?:an\\s+aggregate\\s+of\\s+|a\\s+total\\s+of\\s+)?(?:approximately\\s+)?$STUECK\\s+(?:outstanding\\s+)?$GATTUNG"),
    )

    // „80,000,000 shares … are subject to lock-up agreements“ innerhalb eines Satzes
    private val STUECK_GESPERRT = Regex("(?i)$STUECK\\s+(?:additional\\s+|remaining\\s+)?shares[^.;]{0,200}?(?:subject\\s+to|covered\\s+by)\\s[^.;]{0,60}?lock-?\\s?up")

    private val FREI = Regex("(?i)freely|sold\\s+in\\s+this\\s+offering|except|\\bnot\\b")
    private val MEHR_GATTUNGEN = Regex("(?i)class\\s+[B-Z]\\b")
    private val BEDINGT = Regex("(?i)option|warrant|issuable|reserved|convertible")
    private val ABSCHNITT_VERKAUF = Regex("(?i)shares${L}eligible${L}for${L}future${L}sales?")

    private fun piecesOf(s: String): Double? = s.replace(",", "").toDoubleOrNull()?.takeIf { it > 0 }

    // From a piece of text of the section „Shares Eligible for Future Sale“; null without a clear statement.
    private fun lockedSharesFrom(text: String): Gesperrt? {
        val anteile = HALTER_ANTEIL.findAllSparingly(text).mapNotNull { m ->
            val satz = text.substring(m.range.first, minOf(text.length, m.range.last + 500)).substringBefore(". ")
            val davor = text.substring(maxOf(0, m.range.first - 300), m.range.first).substringAfterLast(". ")
            if (!SPERRWORT.containsMatchIn(davor + " " + satz)) return@mapNotNull null
            m.groupValues[1].toDoubleOrNull()?.takeIf { it >= 50.0 && it <= 100.0 }
        }.distinct().toList()
        if (anteile.size > 1) return null
        anteile.singleOrNull()?.let { return Gesperrt(it, nachAngebot = false) }
        // „20,000,000 shares sold in this offering will be freely tradable, except … subject to lock-up“ does not count
        val gesperrt = STUECK_GESPERRT.findAllSparingly(text).filter { !FREI.containsMatchIn(it.value) }.mapNotNull { piecesOf(it.groupValues[1]) }.distinct().toList().singleOrNull() ?: return null
        val alle = AUSSTEHEND.flatMap { r ->
            r.findAllSparingly(text).mapNotNull { m ->
                // Several classes in the same sentence: the sum is not there
                val satz = text.substring(m.range.first, minOf(text.length, m.range.last + 200)).substringBefore(". ")
                if (MEHR_GATTUNGEN.containsMatchIn(satz) || BEDINGT.containsMatchIn(m.value)) null else piecesOf(m.groupValues[1])
            }.toList()
        }.distinct().singleOrNull() ?: return null
        val anteil = gesperrt / alle * 100
        return if (anteil >= 20.0 && anteil <= 100.0) Gesperrt(anteil, nachAngebot = true) else null
    }

    // Share of the shares under lock-up agreement, as far as the section „Shares Eligible for Future Sale“ states it:
    // as a percentage of the holders or as a share count against the shares after the offering. If several places state
    // different things, the information counts as not reliably readable.
    fun isBlocked(html: String): Gesperrt? {
        val funde = ABSCHNITT_VERKAUF.findAllSparingly(html).mapNotNull { m ->
            lockedSharesFrom(toPlainText(html.substring(m.range.last + 1, minOf(html.length, m.range.last + 40_000))).take(12_000))
        }.distinct().toList()
        return funde.singleOrNull()
    }

    // ------------------------------------------------------------ Offering („The Offering“)

    // Share count: „10,000,000“, „10000000“ or „5.0 million shares“; never after a dollar sign („$ 150.0 million“)
    private const val ZAHL = "(?<![\\d\$.,])(?<!\\\$\\s)(?:\\d{1,3}(?:,\\d{3})+|\\d{6,}|\\d+(?:\\.\\d+)?\\s?million(?=\\s+(?:shares|ordinary|common|class|additional|ads)))(?!\\d)"
    private val ZAHL_RE = Regex(ZAHL)
    private val UP_TO = Regex("(?i)up\\s+to\\s+($ZAHL)")
    private val KLASSE = Regex("[Cc]lass\\s+([A-Z])\\b")
    private val KLASSE_ZAHL = Regex("($ZAHL)\\s+(?:[Aa]dditional\\s+)?[Ss]hares\\s+of\\s+(?:our\\s+)?[Cc]lass\\s+([A-Z])\\b")
    private val STIMMEN = Regex(
        "[Cc]lass\\s+([A-Z])\\b[^.;]{0,120}?\\b(one|two|three|four|five|ten|twenty|fifty|\\d{1,3})\\s+votes?\\s+per\\s+share", RegexOption.IGNORE_CASE,
    )
    private val STIMME_WORT = mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "ten" to 10, "twenty" to 20, "fifty" to 50)
    private val FUSSNOTE_ANGEBOT = Regex("\\(\\d{1,2}\\)|\\*+")

    private val OFFERING_KOPF = Regex("(?i)>$L0(?:Summary${L}of${L}the${L}|The${L})Offering$L0<")
    private val ANGEBOT_ZEILE = Regex("(?i)offered${L}by$L(?:us|the${L}company|the${L}selling)")
    private val ZEILENENDE = Regex("(?i)<br\\s*/?>|</p>|</div>|</tr>|</li>")

    private val NACH = Regex("\\b(?:after|following|upon)\\b")
    private val MEHRZUTEILUNG = Regex("(?:option|over-?allotment).*(?:additional|underwriters)|underwriters.{0,40}option|additional\\s+shares.*option")
    private val FREMD = Regex("proceeds|use of|directed\\s+share|reserved|dividend|lock-?up|symbol|listing|risk factors")
    private val ANGEBOTEN_VON = Regex("offered\\s+by\\b")
    private val ANGEBOTEN_BEIDE = Regex("by\\s+(?:us|the\\s+company)\\s+and\\s+(?:the\\s+)?selling")
    private val ADS = Regex("\\bads\\b|\\badss\\b|american\\s+depositary")

    private val KLEIN = Regex("(?<![\\d,.\$])(\\d{1,5})\\s+shares?\\b")
    private val KEINE = Regex("(?i)\\b(?:no|zero)\\s+shares?\\b|\\bnone\\b")
    private val FOLGE_ENDE = Regex("(?i)summary\\s+(?:consolidated|historical|financial|selected)|risk\\s+factors|use\\s+of\\s+proceeds|capitalization|dilution")

    private fun smallNumber(voll: String): Long? =
        KLEIN.find(voll)?.groupValues?.get(1)?.toLongOrNull() ?: if (KEINE.containsMatchIn(voll)) 0L else null

    // Table at the position (or the next one at most weite characters after it) together with the following tables: a page break
    // often splits „The Offering“ into two tables. A following table belongs to it if there is only short text in between
    // (page number, „Table of Contents“) and no new heading; at most four tables and 120,000 characters.
    private fun tablesAfter(html: String, stelle: Int, weite: Int): List<String> {
        var von = html.lastIndexOf("<table", stelle, ignoreCase = true)
        if (von >= 0 && html.lastIndexOf("</table", stelle, ignoreCase = true) > von) von = -1
        if (von < 0) {
            von = html.indexOf("<table", stelle, ignoreCase = true)
            if (von < 0 || von - stelle > weite) return emptyList()
        }
        val aus = ArrayList<String>()
        var summe = 0
        while (aus.size < 4) {
            val bis = html.indexOf("</table", von, ignoreCase = true)
            if (bis < 0 || bis - von > 1_500_000) break
            aus += html.substring(von, bis)
            summe += bis - von
            val naechste = html.indexOf("<table", bis, ignoreCase = true)
            if (naechste < 0 || summe > 120_000) break
            val dazwischen = toPlainText(html.substring(bis, naechste))
            if (dazwischen.length > 300 || FOLGE_ENDE.containsMatchIn(dazwischen)) break
            von = naechste
        }
        return aus
    }

    private class AngebotZeile(val label: String, val orig: String, val voll: String, val zahlen: List<Long>)

    private fun numericValue(s: String): Long? {
        val n = if (s.contains("million")) s.substringBefore("million").trim().toDoubleOrNull()?.let { Math.round(it * 1e6) } else s.replace(",", "").toLongOrNull()
        return n?.takeIf { it in 1..100_000_000_000L }
    }

    // A row of label and value; the label ends before the first share count.
    private fun offeringLine(flat: String): AngebotZeile? {
        val t = flat.replace(FUSSNOTE_ANGEBOT, " ").replace(RAUM, " ").trim()
        if (t.isEmpty()) return null
        val erste = ZAHL_RE.find(t)
        val label = (if (erste != null) t.substring(0, erste.range.first) else t).trim()
        return AngebotZeile(label.lowercase(), label, t, ZAHL_RE.findAll(t).mapNotNull { numericValue(it.value) }.toList())
    }

    private fun linesFromTable(t: String): List<String> =
        weeklyGrid(t).map { z -> z.map { it.text }.filter { it.isNotBlank() }.joinToString(" ") }.filter { it.isNotBlank() }

    private fun linesFromHtml(html: String): List<String> = ZEILENENDE.split(html).map { toPlainText(it) }.filter { it.isNotBlank() && it.length < 3_000 }

    private fun offeringFrom(zeilen: List<String>): Angebot? {
        var gesamt: Long? = null
        var neu: Long? = null
        var verkauf: Long? = null
        var mehr: Long? = null
        var danachTotal: Long? = null
        var danachGenerisch: Long? = null
        var firmaErwaehnt = false
        var verkaufErwaehnt = false
        val klassen = LinkedHashMap<String, Long>()
        val angebotKlassen = LinkedHashSet<String>()
        val stimmen = LinkedHashMap<String, Int>()
        zeilen@ for (flat in zeilen) {
            val z = offeringLine(flat) ?: continue
            // Votes per share are in the row „Voting rights“ or in the sentence about the class
            if (z.voll.length < 2_000 && z.voll.contains("vote", ignoreCase = true)) {
                for (m in STIMMEN.findAll(z.voll)) {
                    val w = m.groupValues[2].lowercase()
                    val n = STIMME_WORT[w] ?: w.toIntOrNull() ?: continue
                    if (n > 0) stimmen.putIfAbsent(m.groupValues[1].uppercase(), n)
                }
            }
            val l = z.label
            if (l.length > 300 || ADS.containsMatchIn(l) || FREMD.containsMatchIn(l)) continue
            val klasse = KLASSE.find(z.orig)?.groupValues?.get(1)
            when {
                MEHRZUTEILUNG.containsMatchIn(l) -> {
                    if (mehr == null) mehr = UP_TO.find(z.voll)?.let { numericValue(it.groupValues[1]) } ?: z.zahlen.firstOrNull()
                }
                l.contains("outstanding") -> {
                    // Before the offering does not count
                    if (!NACH.containsMatchIn(l)) continue@zeilen
                    val paare = KLASSE_ZAHL.findAll(z.voll).toList()
                    if (paare.isNotEmpty()) {
                        for (m in paare) numericValue(m.groupValues[1])?.let { klassen.putIfAbsent(m.groupValues[2], it) }
                    } else {
                        // „1 share“ or „no shares“ (classes with only one voting share) would otherwise fall through
                        val n = z.zahlen.firstOrNull() ?: (if (klasse != null) smallNumber(z.voll) else null) ?: continue@zeilen
                        val klassenImLabel = KLASSE.findAll(z.orig).map { it.groupValues[1] }.toSet()
                        when {
                            // „Class A, Class N and Class F common stock to be outstanding“ is the total
                            klassenImLabel.size >= 2 -> if (danachTotal == null) danachTotal = n
                            klasse != null -> klassen.putIfAbsent(klasse, n)
                            l.contains("total") -> if (danachTotal == null) danachTotal = n
                            danachGenerisch == null -> danachGenerisch = n
                        }
                    }
                }
                l.contains("offered") -> {
                    val n = z.zahlen.firstOrNull()
                    when {
                        ANGEBOTEN_BEIDE.containsMatchIn(l) -> if (n != null && gesamt == null) { gesamt = n; klasse?.let(angebotKlassen::add) }
                        l.contains("selling") -> {
                            verkaufErwaehnt = true
                            if (n != null && verkauf == null) { verkauf = n; klasse?.let(angebotKlassen::add) }
                        }
                        ANGEBOTEN_VON.containsMatchIn(l) -> {
                            firmaErwaehnt = true
                            if (n != null && neu == null) { neu = n; klasse?.let(angebotKlassen::add) }
                        }
                        n != null && gesamt == null -> { gesamt = n; klasse?.let(angebotKlassen::add) }
                    }
                }
            }
        }
        var angeboten = gesamt
        var n = neu
        var v = verkauf
        if (angeboten != null) {
            when {
                n != null && v != null -> if (n + v != angeboten) { n = null; v = null }
                n != null -> if (n <= angeboten) v = angeboten - n else n = null
                v != null -> if (v <= angeboten) n = angeboten - v else v = null
            }
        } else if (n != null || v != null) {
            if ((n != null && v == null && verkaufErwaehnt) || (v != null && n == null && firmaErwaehnt)) {
                n = null
                v = null
            } else {
                angeboten = (n ?: 0L) + (v ?: 0L)
                // Without a row for the existing shareholders (or for the company) this part does not exist
                if (n == null) n = 0L
                if (v == null) v = 0L
            }
        }
        if (mehr != null && angeboten != null && mehr > angeboten) mehr = null
        val summe = if (klassen.size >= 2) klassen.values.sum() else null
        val danach = danachTotal ?: summe ?: danachGenerisch
        val gattungen = if (klassen.size >= 2) klassen.map { Gattung(it.key, it.value, stimmen[it.key]) } else emptyList()
        val anteil = if (gattungen.size >= 2 && angeboten != null && angebotKlassen.size == 1 && gattungen.all { it.stimmen != null }) {
            val g = gattungen.firstOrNull { it.name == angebotKlassen.first() }
            val alle = gattungen.sumOf { it.aktien.toDouble() * (it.stimmen ?: 0) }
            if (g != null && alle > 0) angeboten.toDouble() * (g.stimmen ?: 0) / alle * 100.0 else null
        } else null
        if (angeboten == null && danach == null && mehr == null) return null
        return Angebot(angeboten, n, v, mehr, danach, gattungen, anteil)
    }

    // Section „The Offering“ (table next to the heading, otherwise table with „offered by us“, otherwise text lines):
    // offered shares, their split, over-allotment option, shares afterwards per class and votes per share.
    // What cannot be read reliably is missing.
    fun offerOf(html: String): Angebot? {
        val kandidaten = sequence<List<String>> {
            for (m in OFFERING_KOPF.findAllSparingly(html).take(8)) {
                val tabellen = tablesAfter(html, m.range.first, 30_000)
                if (tabellen.isNotEmpty()) yield(tabellen.flatMap { linesFromTable(it) })
                yield(linesFromHtml(html.substring(m.range.last, minOf(html.length, m.range.last + 40_000))))
            }
            val gesehen = HashSet<Int>()
            for (m in ANGEBOT_ZEILE.findAllSparingly(html).take(6)) {
                val tabellen = tablesAfter(html, m.range.first, 0)
                if (tabellen.isEmpty()) continue
                if (gesehen.add(tabellen.first().length * 31 + tabellen.first().hashCode())) yield(tabellen.flatMap { linesFromTable(it) })
            }
        }
        for (zeilen in kandidaten) offeringFrom(zeilen)?.let { return it }
        return null
    }

    // ------------------------------------------------------------ Reading large prospectuses

    // Places where the excerpts attach (headings and sentences), each with the characters before and after that the
    // respective excerpt needs: table „The Offering“ (also split), shareholders, banks, section on future
    // sales (locked share), sentences on the lock-up period.
    private val KOPF_HALTER = Regex(
        "(?i)>$L0(?:Principal(?:${L}and${L}Selling)?$L(?:Stock|Share)holders|Security${L}Ownership${L}of${L}Certain${L}Beneficial${L}Owners(?:${L}and${L}Management)?)$L0<",
    )
    private val ANGEBOTEN_ZELLE = Regex("(?i)>[^<>]{0,60}offered${L}by$L(?:us|the${L}company)$L0(?:\\(\\d{1,2}\\))?$L0<")

    private class Anker(val regex: Regex, val vor: Int, val nach: Int) { var letzte = -1L }
    private class Stueck(val start: Long, var ende: Long, var wunsch: Long, val text: StringBuilder = StringBuilder())

    // Number of bytes at the end that form a started UTF-8 character (0 if the block ends cleanly).
    private fun startedBytes(b: ByteArray, n: Int): Int {
        for (k in 1..3) {
            if (n - k < 0) return 0
            val x = b[n - k].toInt() and 0xFF
            if ((x and 0xC0) == 0x80) continue
            if (x < 0xC0) return 0
            val noetig = if (x >= 0xF0) 4 else if (x >= 0xE0) 3 else 2
            return if (noetig > k) k else 0
        }
        return 0
    }

    // Reads a prospectus as a stream and keeps only the places the excerpts read from (at the hits
    // some tens to hundreds of thousands of characters). There is never more than one block plus one look-back and
    // at most maxBehalten characters in memory; a prospectus of 15 MB (Anthropic) is thus searched completely. The result goes to lesen().
    fun densify(strom: java.io.InputStream, block: Int = 400_000, rueck: Int = 64_000, maxBytes: Long = 60_000_000L, maxBehalten: Int = 8_000_000): String {
        val anker = listOf(
            Anker(OFFERING_KOPF, 2_000, 150_000), Anker(KOPF_HALTER, 2_000, 400_000), Anker(BANK_KOPF, 60_000, 60_000),
            Anker(ABSCHNITT_VERKAUF, 0, 45_000), Anker(FRIST, 3_000, 1_500), Anker(ANGEBOTEN_ZELLE, 60_000, 60_000),
        )
        val stuecke = ArrayList<Stueck>()
        var behalten = 0
        val fenster = StringBuilder()
        var fs = 0L
        val puffer = ByteArray(block + 4)
        var uebrig = 0
        var gelesen = 0L
        var ende = false
        fun markForDownload(von0: Long, bis: Long) {
            val von = maxOf(von0, fs)
            val letztes = stuecke.lastOrNull()
            if (letztes != null && von <= letztes.wunsch) {
                if (bis > letztes.wunsch) letztes.wunsch = bis
            } else if (behalten < maxBehalten) stuecke += Stueck(von, von, bis)
        }
        while (!ende && gelesen < maxBytes) {
            var n = uebrig
            while (n < block) {
                val r = strom.read(puffer, n, block - n)
                if (r < 0) { ende = true; break }
                n += r
            }
            gelesen += n - uebrig
            if (n == 0) break
            val offen = if (ende) 0 else startedBytes(puffer, n)
            val gueltig = n - offen
            val neuAb = fs + fenster.length
            fenster.append(String(puffer, 0, gueltig, Charsets.UTF_8))
            for (i in 0 until offen) puffer[i] = puffer[gueltig + i]
            uebrig = offen
            val fe = fs + fenster.length
            val suchAb = (maxOf(fs, neuAb - 400) - fs).toInt()
            for (a in anker) {
                for (m in a.regex.findAllSparingly(fenster, suchAb)) {
                    val p = fs + m.range.first
                    if (p > a.letzte) {
                        a.letzte = p
                        markForDownload(p - a.vor, p + a.nach)
                    }
                }
            }
            for (s in stuecke) {
                if (s.ende >= s.wunsch) continue
                val von = maxOf(s.ende, s.start, fs)
                val bis = minOf(s.wunsch, fe)
                if (bis > von) {
                    s.text.append(fenster.substring((von - fs).toInt(), (bis - fs).toInt()))
                    behalten += (bis - von).toInt()
                    s.ende = bis
                }
            }
            if (fenster.length > rueck) {
                val ueber = fenster.length - rueck
                fenster.deleteRange(0, ueber)
                fs += ueber
            }
        }
        return stuecke.joinToString("\n") { it.text }
    }

    // Shares that become free with the end of the lock-up period: locked share times shares (afterwards, or, when relating to the
    // shares before the offering, without the new ones). null without a period share or numbers, or if more came out than
    // there are old shares at all.
    fun releasedShares(angebot: Angebot?, gesperrt: Gesperrt?): Long? {
        val a = angebot ?: return null
        val g = gesperrt ?: return null
        val danach = a.danach ?: return null
        val basis = if (g.nachAngebot) danach else danach - (a.neu ?: return null)
        if (basis <= 0) return null
        val n = Math.round(basis * g.anteil / 100.0)
        return n.takeIf { it > 0 && it <= danach - (a.angeboten ?: 0L) }
    }
}
