package app.tryfolio.market

import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream

// Securities transactions of members of the US House of Representatives.
// The basis is the filings under the STOCK Act that the Clerk of the House makes publicly available: an
// annual index of all disclosures (ZIP with XML) and per transaction report (Periodic Transaction Report, PTR)
// a PDF. Members must report transactions above 1,000 dollars no later than 45 days after the transaction, with
// amount ranges instead of exact sums. The app reads the PDFs itself (see PdfText) and only shows the details;
// scanned paper filings contain no text layer and cannot be read.
// Use: under 5 U.S.C. § 13107 the reports may not be used for commercial purposes (except by
// news media for dissemination to the public); the app is not commercial and shows the notice.
object Kongress {
    private val DOC_ID = Regex("^\\d{5,12}$")


    const val QUELLE = "https://disclosures-clerk.house.gov/FinancialDisclosure"

    fun congressIndexUrl(jahr: Int) = "https://disclosures-clerk.house.gov/public_disc/financial-pdfs/${jahr}FD.zip"
    fun congressFilingUrl(jahr: Int, docId: String) = "https://disclosures-clerk.house.gov/public_disc/ptr-pdfs/$jahr/$docId.pdf"

    // A transaction report in the annual index.
    data class Meldung(
        val docId: String,
        val nachname: String,
        val vorname: String,
        val titel: String,
        // State and district, e.g. „CA11“.
        val wahlkreis: String,
        // Filing day (midnight UTC).
        val datum: Long,
        val jahr: Int,
    ) {
        // Filed electronically (with text); paper filings have other number ranges.
        val elektronisch: Boolean get() = docId.startsWith("2") && docId.length >= 8
        val name: String get() = listOf(vorname.substringBefore(' ').ifBlank { vorname }, nachname).joinToString(" ").trim()
        // Key of a person: last name, first name and district (identical names occur).
        val person: String get() = "$nachname|$vorname|${wahlkreis.take(2)}"
        val staat: String get() = wahlkreis.take(2)
    }

    // Reports, newest first; on the same day the identifier decides so that the order stays stable.
    fun newestFirst(l: List<Meldung>): List<Meldung> =
        l.sortedWith(compareByDescending<Meldung> { it.datum }.thenByDescending { it.docId.toLongOrNull() ?: 0L }.thenByDescending { it.docId })

    // New since the last seen report alt (list newest first): everything before it. If alt is no longer in the index
    // (only current and previous year), only the latest counts as new.
    fun newFilingsSince(neuesteZuerst: List<Meldung>, alt: String): List<Meldung> {
        val pos = neuesteZuerst.indexOfFirst { it.docId == alt }
        return if (pos >= 0) neuesteZuerst.take(pos) else neuesteZuerst.take(1)
    }

    // The XML from the annual ZIP; null if missing.
    fun xmlFromZip(zip: ByteArray): String? = runCatching {
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                // Unpack at most 64 MB: a crafted ZIP shall not fill up the memory
                if (e.name.endsWith(".xml", true)) {
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(65_536)
                    while (true) {
                        val n = z.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > 64_000_000) return@use null
                    }
                    return@use out.toByteArray().toString(Charsets.UTF_8).removePrefix("\uFEFF")
                }
            }
            null
        }
    }.getOrNull()

    private fun fieldOf(b: String, n: String) = Regex("<$n>(.*?)</$n>", RegexOption.DOT_MATCHES_ALL).find(b)?.groupValues?.get(1)?.trim().orEmpty()

    private val US_DATUM = DateTimeFormatter.ofPattern("M/d/yyyy")

    private fun dayOf(s: String, f: DateTimeFormatter): Long =
        runCatching { LocalDate.parse(s.trim(), f).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrDefault(0L)

    // Transaction reports (type P) from the annual index, newest first.
    // [0.90] With indexOf instead of Regex.findAll: findAll creates a new matcher per hit, and on Android every matcher (ICU) copies the whole text into
    // native memory. With the roughly 700 entries of an annual index (several MB of text) these were several hundred copies at once, on the 2 GB emulator
    // up to 1.3 GB, until garbage collection released them. Same hits as the pattern <Member>(.*?)</Member> with DOT_MATCHES_ALL.
    fun investorDirectory(xml: String): List<Meldung> {
        val aus = ArrayList<Meldung>()
        var i = 0
        while (true) {
            val von = xml.indexOf("<Member>", i)
            if (von < 0) break
            val start = von + "<Member>".length
            val ende = xml.indexOf("</Member>", start)
            if (ende < 0) break
            i = ende + "</Member>".length
            val b = xml.substring(start, ende)
            if (fieldOf(b, "FilingType") != "P") continue
            // Digits only: the identifier becomes part of a file name and an address
            val doc = fieldOf(b, "DocID").trim().takeIf { DOC_ID.matches(it) } ?: continue
            aus += Meldung(
                docId = doc, nachname = unescapeXmlText(fieldOf(b, "Last")), vorname = unescapeXmlText(fieldOf(b, "First")),
                titel = unescapeXmlText(fieldOf(b, "Prefix")), wahlkreis = fieldOf(b, "StateDst"),
                datum = dayOf(fieldOf(b, "FilingDate"), US_DATUM), jahr = fieldOf(b, "Year").toIntOrNull() ?: 0,
            )
        }
        return aus.sortedByDescending { it.datum }
    }

    private fun unescapeXmlText(s: String) = s.replace("&amp;", "&").replace("&apos;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")

    // Transactions from the report

    enum class Art { KAUF, VERKAUF, TEILVERKAUF, TAUSCH }

    // A reported transaction. Amounts in US dollars as a range; bis is missing if the range is open-ended upward.
    data class Geschaeft(
        // SP = spouse, JT = joint, DC = dependent child, empty = self.
        val inhaber: String,
        val wert: String,
        val kuerzel: String?,
        // Type of asset per report, e.g. ST stock, OP option, EF fund or ETF, GS government bond.
        val typ: String,
        val art: Art,
        val datum: Long,
        // In the House the Notification Date of the PTR row: the day on which the member learned of the
        // transaction, not the day of publication. In the Senate the receipt of the report.
        val gemeldet: Long,
        val von: Long,
        val bis: Long?,
        val beschreibung: String = "",
        // Day the report was filed (since 5.94), 0 if unknown.
        val eingereicht: Long = 0L,
    ) {
        // From when the transaction was public: filing, otherwise notified.
        val oeffentlich: Long get() = if (eingereicht > 0) eingereicht else gemeldet

        // Midpoint of the range as estimate, for an open range the lower bound.
        val mitte: Double get() = if (bis == null) von.toDouble() else (von + bis) / 2.0
        val kauf: Boolean get() = art == Art.KAUF
        val verkauf: Boolean get() = art == Art.VERKAUF || art == Art.TEILVERKAUF
    }

    private val TYP_RX = Regex("\\[([A-Z0-9]{2})]\\s*$")
    private val ART_ZEILE = Regex("^(P|S \\(partial\\)|S|E)$")
    private val DATUM_RX = Regex("\\d{2}/\\d{2}/\\d{4}")
    private val NUR_DATEN = Regex("\\d{2}/\\d{2}/\\d{4}(?:\\s+\\d{2}/\\d{2}/\\d{4})*")
    private val BUCHSTABE = Regex("[A-Za-z]")
    private val BETRAG_TEIL = Regex("^(?:Spouse/DC\\s+)?(?:Over\\s+)?\\$[\\d,]+(?:\\.\\d+)?\\s*(?:-\\s*(?:\\$[\\d,]+)?)?\\+?$|^-$")
    private val BETRAG_RX = Regex("(?:Spouse/DC\\s+)?(Over\\s+\\$[\\d,]+|\\$[\\d,]+\\s*-\\s*\\$[\\d,]+|\\$[\\d,]+(?:\\.\\d+)?\\s*\\+?)")
    private val TICKER_RX = Regex("\\(([A-Z][A-Z0-9.\\-/]{0,9})\\)")
    private val INHABER = setOf("SP", "JT", "DC")
    // The label is in small-caps characters („Dʇʕʅʔʋʒʖʋʑʐ:“), hence eleven arbitrary characters.
    private val BESCHREIBUNG = Regex("^(?:Description|D|\\S{11}):\\s*(.+)$")

    // Description in the lines after ab up to the next transaction, with the index of its last line. The own
    // PDF reader delivers it as justified-text snippets without spaces; they are joined without separator and end
    // before the first line with a space (name of the next security).
    private fun tradeDescription(zeilen: List<String>, ab: Int): Pair<String, Int>? {
        for (n in (ab + 1) until minOf(zeilen.size, ab + 12)) {
            val z = zeilen[n]
            if (z in INHABER || TYP_RX.containsMatchIn(z) || z.startsWith("Filing ID")) return null
            if (z == "D" && zeilen.getOrNull(n + 1) == ":") {
                val sb = StringBuilder()
                var e = n + 1
                while (e + 1 < zeilen.size && sb.length < 400) {
                    val s = zeilen[e + 1]
                    if (s.contains(' ') || s in INHABER || TYP_RX.containsMatchIn(s) || s.startsWith("Filing ID")) break
                    sb.append(s)
                    e++
                }
                return sb.toString() to e
            }
            val m = BESCHREIBUNG.matchEntire(z) ?: continue
            val text = m.groupValues[1].trim()
            val weiter = zeilen.getOrNull(n + 1)
            if (!text.endsWith(".") && weiter != null && weiter.length < 80 && weiter !in INHABER && !TYP_RX.containsMatchIn(weiter) && !weiter.contains(':')) {
                return "$text ${weiter.trim()}" to n + 1
            }
            return text to n
        }
        return null
    }

    private val MDY = DateTimeFormatter.ofPattern("MM/dd/yyyy")

    // Whole line of a table cell (no justified-text snippets, no headings). A date may be in the name
    // (for bonds e.g. „5.000% MAT 09/01/2028“); only lines of pure dates belong to the column next to it.
    private fun isCellLine(z: String): Boolean {
        if (z in INHABER) return false
        if (Regex("^\\(.{1,12}\\)$").matches(z)) return true
        return z.length >= 6 && !z.endsWith(":") && !z.startsWith("Filing ID") && !z.contains("$200?") && !ART_ZEILE.matches(z) &&
            !NUR_DATEN.matches(z) && !BETRAG_TEIL.matches(z)
    }

    // Short last line of a name („Bonds“, „Inc.“): two to five characters with letters, directly after a
    // whole cell line before it. Justified-text snippets come after other snippets and therefore do not count.
    private fun isShortContinuation(z: String, vorher: String?): Boolean =
        z.length in 2..5 && BUCHSTABE.containsMatchIn(z) && z !in INHABER && !ART_ZEILE.matches(z) && !z.endsWith(":") &&
            !BETRAG_TEIL.matches(z) && vorher != null && isCellLine(vorher)

    // Transactions from the text lines of a report (PdfText.zeilen). Per transaction there are owner, name of the security,
    // the type of the security in square brackets, then type of transaction, two dates and the amount range. If a
    // page break splits the row, type, dates and start of amount come before the header of the new page and the security type
    // only afterwards; then the search goes backwards from there.
    fun tradesOf(zeilen: List<String>): List<Geschaeft> {
        val aus = ArrayList<Geschaeft>()
        var verbraucht = -1   // Lines up to here already belong to a transaction
        for (i in zeilen.indices) {
            val typ = TYP_RX.find(zeilen[i])?.groupValues?.get(1) ?: continue
            // Line with the type of transaction: directly after, otherwise (page break) before
            val vorwaerts = i + 1 < zeilen.size && ART_ZEILE.matches(zeilen[i + 1])
            val k = if (vorwaerts) i + 1 else ((i - 1) downTo maxOf(verbraucht + 1, i - 90)).firstOrNull { j ->
                ART_ZEILE.matches(zeilen[j]) && j + 1 < zeilen.size && DATUM_RX.containsMatchIn(zeilen[j + 1])
            } ?: continue
            // Two dates in the following lines
            val daten = ArrayList<String>()
            var d = k + 1
            while (d < minOf(zeilen.size, k + 5) && daten.size < 2) {
                DATUM_RX.findAll(zeilen[d]).forEach { if (daten.size < 2) daten += it.value }
                d++
            }
            if (daten.size < 2) continue
            // Amount from its partial lines, also across header lines of a new page
            val betragText = StringBuilder()
            var b = d
            while (b < minOf(zeilen.size, d + 90)) {
                val z = zeilen[b]
                if (b != i && BETRAG_TEIL.matches(z)) {
                    if (betragText.isNotEmpty()) betragText.append(' ')
                    betragText.append(z)
                    val t = betragText.toString()
                    if (t.contains("Over") || Regex("\\$[\\d,]+\\s*-\\s*\\$[\\d,]+").containsMatchIn(t) || !t.trimEnd().endsWith("-")) break
                } else if (betragText.isEmpty() && b > d + 2 && vorwaerts) break
                b++
            }
            val betrag = BETRAG_RX.find(betragText)?.groupValues?.get(1) ?: continue
            // Name of the security: whole lines before the line with the type or before the type of transaction, plus the rest of the type line
            // up to the owner or to snippets
            val teile = ArrayList<String>()
            var j = (if (vorwaerts) i else k) - 1
            var inhaber = ""
            while (j > verbraucht && teile.size < 6) {
                val z = zeilen[j]
                if (z in INHABER) { inhaber = z; break }
                if (!isCellLine(z) && !isShortContinuation(z, zeilen.getOrNull(j - 1)?.takeIf { j - 1 > verbraucht })) break
                teile.add(0, z)
                j--
            }
            // After a page break: whole lines between the header of the new page and the type line („Stock (TEM)“)
            if (!vorwaerts) {
                val nach = ArrayList<String>()
                var n = i - 1
                while (n > k && (isCellLine(zeilen[n]) || isShortContinuation(zeilen[n], zeilen[n - 1].takeIf { n - 1 > k })) && nach.size < 4) {
                    nach.add(0, zeilen[n]); n--
                }
                teile += nach
            }
            zeilen[i].replace(TYP_RX, "").trim().takeIf { it.isNotEmpty() }?.let { teile += it }
            verbraucht = maxOf(i, b)
            val besch = tradeDescription(zeilen, verbraucht)
            if (besch != null) verbraucht = besch.second
            val name = teile.joinToString(" ").replace(Regex("\\s+"), " ").trim()
            val kuerzel = TICKER_RX.findAll(name).lastOrNull()?.groupValues?.get(1)
            val zahlen = Regex("[\\d,]+(?:\\.\\d+)?").findAll(betrag).map { it.value.replace(",", "").toDoubleOrNull()?.toLong() ?: 0L }.toList()
            aus += Geschaeft(
                inhaber = inhaber,
                wert = name.replace(TICKER_RX, "").replace(Regex("\\s+"), " ").trim().trimEnd('-', ' ').ifBlank { kuerzel ?: name },
                kuerzel = kuerzel,
                typ = typ,
                art = when (zeilen[k]) { "P" -> Art.KAUF; "S" -> Art.VERKAUF; "E" -> Art.TAUSCH; else -> Art.TEILVERKAUF },
                datum = dayOf(daten[0], MDY),
                gemeldet = dayOf(daten[1], MDY),
                von = zahlen.firstOrNull() ?: 0L,
                bis = if (betrag.startsWith("Over") || betrag.contains("Spouse") || zahlen.size < 2) null else zahlen[1],
                beschreibung = besch?.first.orEmpty(),
            )
        }
        return aus
    }

    // Evaluation

    // A person with their reports.
    data class Person(val schluessel: String, val name: String, val titel: String, val wahlkreis: String, val meldungen: List<Meldung>) {
        val letzte: Long get() = meldungen.maxOfOrNull { it.datum } ?: 0L
    }

    // Reports by person, most active first (number of reports, then the latest).
    fun personsOf(meldungen: List<Meldung>): List<Person> =
        meldungen.groupBy { it.person }.map { (k, l) ->
            val m = l.maxBy { it.datum }
            Person(k, m.name, m.titel, m.wahlkreis, l.sortedByDescending { it.datum })
        }.sortedWith(compareByDescending<Person> { it.meldungen.size }.thenByDescending { it.letzte })

    // A security with purchases and sales of one person (estimates from the ranges).
    data class Posten(val kuerzel: String, val name: String, val kaeufe: Double, val verkaeufe: Double, val anzahl: Int, val letztes: Long, val optionen: Boolean) {
        val netto: Double get() = kaeufe - verkaeufe
    }

    // Transactions summarized per security: shares and options on the same security count together (the option is
    // attributed to the underlying), securities without ticker (bonds, holdings) are dropped. Largest purchases first.
    // Bought puts are bets on falling prices and are therefore dropped (since 5.94).
    fun itemOf(geschaefte: List<Geschaeft>): List<Posten> =
        geschaefte.filter { it.kuerzel != null && it.typ in setOf("ST", "OP", "EF", "OT") && it.art != Art.TAUSCH && !(it.typ == "OP" && isPutTrade(it)) }
            .groupBy { it.kuerzel!! }
            .map { (k, l) ->
                Posten(
                    kuerzel = k,
                    name = l.first().wert,
                    kaeufe = l.filter { it.kauf }.sumOf { it.mitte },
                    verkaeufe = l.filter { it.verkauf }.sumOf { it.mitte },
                    anzahl = l.size,
                    letztes = l.maxOf { it.datum },
                    optionen = l.any { it.typ == "OP" },
                )
            }
            .sortedWith(compareByDescending<Posten> { it.kaeufe }.thenByDescending { it.verkaeufe })

    private val PUT = Regex("(?i)\\bputs?\\b")
    fun isPutTrade(g: Geschaeft): Boolean = PUT.containsMatchIn(g.wert + " " + g.beschreibung)

    // Weights for replicating: securities with more purchases than sales, weighted by the estimated net purchase,
    // at most anzahl securities. Sum 1.
    fun weightsOf(posten: List<Posten>, anzahl: Int): List<Pair<String, Double>> {
        val netto = posten.filter { it.netto > 0 }.sortedByDescending { it.netto }.take(anzahl)
        val summe = netto.sumOf { it.netto }
        if (summe <= 0) return emptyList()
        return netto.map { it.kuerzel to it.netto / summe }
    }
}
