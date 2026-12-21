package app.tryfolio.engine

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.Inflater

// Local PDF import for securities trade confirmations of German brokers (Trade Republic, Scalable Capital, ING, DKB, Comdirect,
// Consorsbank, Flatex, onvista, DAB, Baader Bank, Smartbroker). The fixed layouts are in BrokerPdfFormate.
// Extracts text directly from PDF byte arrays (standard text objects and FlateDecode streams via java.util.zip.Inflater),
// entirely without external PDF libraries. The file does not leave the device; if a WKN or ISIN is missing from the catalog,
// the matching (OpenFIGI, activated price sources) may send a request with exactly this id.
object BrokerPdfImport {

    enum class Broker(val anzeige: String, val praefix: String) {
        TRADE_REPUBLIC("Trade Republic PDF", "TRPDF"),
        SCALABLE("Scalable Capital PDF", "SCPDF"),
        ING("ING PDF", "INGPDF"),
        DKB("DKB PDF", "DKBPDF"),
        COMDIRECT("Comdirect PDF", "CDPDF"),
        CONSORS("Consorsbank PDF", "CBPDF"),
        FLATEX("Flatex PDF", "FXPDF"),
        ONVISTA("onvista PDF", "OVPDF"),
        DAB("DAB PDF", "DABPDF"),
        BAADER("Baader Bank PDF", "BBPDF"),
        SMARTBROKER("Smartbroker PDF", "SMBPDF"),
        SBROKER("S Broker PDF", "SBRPDF"),
        DIREKT1822("1822direkt PDF", "D1822PDF"),
        POSTBANK("Postbank PDF", "PBPDF"),
        DEUTSCHE_BANK("Deutsche Bank PDF", "DBPDF"),
        EBASE("ebase PDF", "EBPDF"),
        QUIRION("Quirin Bank PDF", "QBPDF"),
        FFB("FFB PDF", "FFBPDF"),
        FONDSDEPOT("Fondsdepot Bank PDF", "FDBPDF"),
        ERSTE("Erste Bank PDF", "ESTPDF"),
        DADAT("DADAT PDF", "DDTPDF"),
        COMMERZBANK("Commerzbank PDF", "CMZPDF"),
        DEGIRO("Degiro PDF", "DGPDF"),
        PEAKS("Peaks PDF", "PKPDF"),
        VOLKSBANK("Volksbanken und weitere Banken PDF", "VRPDF"),
        VANGUARD("Vanguard PDF", "VGPDF"),
        APOBANK("apoBank PDF", "APOPDF"),
        TARGOBANK("Targobank PDF", "TGBPDF"),
        TRADEGATE("Tradegate PDF", "TDGPDF"),
        FINANZEN_ZERO("Finanzen.net Zero PDF", "FNZPDF"),
        TRADERS_PLACE("Traders Place PDF", "TPPDF"),
        SMARTBROKER_PLUS("Smartbroker+ PDF", "SBPPDF"),
        INTERACTIVE_BROKERS("Interactive Brokers PDF", "IBKRPDF"),
    }

    // Names of the supported brokers for the UI, derived from the enum
    val unterstuetzteBroker: String get() = Broker.entries.joinToString(", ") { it.anzeige.removeSuffix(" PDF") }

    enum class Richtung { KAUF, VERKAUF }

    data class Abrechnung(
        val broker: Broker,
        val richtung: Richtung,
        val isin: String,
        val name: String,
        val stueck: Double,
        val kurs: Double,
        val gebuehr: Double,
        val datum: LocalDate,
        val waehrung: String = "EUR",
        // Fees the PDF states in foreign currency (currency to amount); gebuehr contains only the euro items.
        val gebuehrFremd: Map<String, Double> = emptyMap(),
        // Taxes withheld in euro (paid positive, refunded negative), only if the PDF states them.
        val steuer: Double = 0.0,
        // Market value per the PDF in the currency of the confirmation (without fees), otherwise null.
        val brutto: Double? = null,
    )

    // Extracts readable text from a PDF byte array (uncompressed and FlateDecode streams).
    fun extractPdfText(pdf: ByteArray): String {
        if (pdf.isEmpty()) return ""
        val roh = String(pdf, Charsets.ISO_8859_1)
        val teile = ArrayList<String>()

        var pos = 0
        while (pos < pdf.size) {
            val streamIdx = findToken(roh, "stream", pos)
            if (streamIdx < 0) break
            // After "stream" follows CRLF or LF
            var start = streamIdx + 6
            if (start < pdf.size && pdf[start] == '\r'.code.toByte()) start++
            if (start < pdf.size && pdf[start] == '\n'.code.toByte()) start++
            val endIdx = findToken(roh, "endstream", start)
            if (endIdx < 0) break
            var ende = endIdx
            while (ende > start && (pdf[ende - 1] == '\n'.code.toByte() || pdf[ende - 1] == '\r'.code.toByte())) ende--

            val kopfStart = (streamIdx - 512).coerceAtLeast(0)
            val kopf = roh.substring(kopfStart, streamIdx)
            // Only the dictionary of this stream (after the last "obj"), so that filters of the predecessor do not count
            val eigenerKopf = kopf.substring((kopf.lastIndexOf(" obj").takeIf { it >= 0 } ?: 0))
            val istFlate = eigenerKopf.contains("/FlateDecode")
            val roheBytes = pdf.copyOfRange(start, ende)
            // ASCII85 (e.g. ReportLab) comes before Flate in the filter list and is unpacked first
            val streamBytes = if (eigenerKopf.contains("/ASCII85Decode")) app.tryfolio.market.PdfText.ascii85(roheBytes) ?: roheBytes else roheBytes
            val entpackt = if (istFlate) inflateFlate(streamBytes) ?: streamBytes else streamBytes
            val inhalt = String(entpackt, Charsets.ISO_8859_1)
            val extrahiert = extractTextFromContentStream(inhalt)
            if (extrahiert.isNotBlank()) teile += extrahiert

            pos = endIdx + 9
        }

        // Fallback for minimal/uncompressed PDFs without a stream block or directly passed text streams
        if (teile.isEmpty()) {
            val direkt = extractTextFromContentStream(roh)
            if (direkt.isNotBlank()) teile += direkt
        }

        return teile.joinToString("\n").trim()
    }

    private fun findToken(text: String, token: String, ab: Int): Int {
        var idx = text.indexOf(token, ab)
        while (idx >= 0) {
            val davorOk = idx == 0 || !text[idx - 1].isLetterOrDigit()
            val danachIdx = idx + token.length
            val danachOk = danachIdx >= text.length || !text[danachIdx].isLetterOrDigit()
            if (davorOk && danachOk) return idx
            idx = text.indexOf(token, idx + 1)
        }
        return -1
    }

    private fun inflateFlate(daten: ByteArray): ByteArray? {
        if (daten.isEmpty()) return null
        return inflateWithInflater(daten, nowrap = false) ?: inflateWithInflater(daten, nowrap = true)
    }

    private fun inflateWithInflater(daten: ByteArray, nowrap: Boolean): ByteArray? {
        val inflater = Inflater(nowrap)
        return try {
            inflater.setInput(daten)
            val out = ByteArrayOutputStream(daten.size * 2)
            val buf = ByteArray(8192)
            var sicherheit = 0
            while (!inflater.finished() && sicherheit++ < 4096) {
                val n = inflater.inflate(buf)
                if (n > 0) out.write(buf, 0, n)
                else if (inflater.needsInput() || inflater.needsDictionary()) break
            }
            val erg = out.toByteArray()
            if (erg.isNotEmpty()) erg else null
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    // Parses PDF text operators (BT/ET, Tj, TJ, ', ", Td, TD, Tm, T*) from a content stream.
    internal fun extractTextFromContentStream(stream: String): String {
        val sb = StringBuilder()
        var i = 0
        val n = stream.length
        val zeilenToken = StringBuilder()

        fun flushSpace() {
            if (sb.isNotEmpty() && sb.last() != '\n' && sb.last() != ' ') sb.append(' ')
        }

        fun flushNewline() {
            if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
        }

        while (i < n) {
            val c = stream[i]
            when {
                c == '(' -> {
                    val (str, next) = readLiteralString(stream, i)
                    zeilenToken.append(str)
                    i = next
                }
                c == '<' && i + 1 < n && stream[i + 1] != '<' -> {
                    val (str, next) = readHexString(stream, i)
                    zeilenToken.append(str)
                    i = next
                }
                c == '[' -> {
                    val (str, next) = readTjArray(stream, i)
                    zeilenToken.append(str)
                    i = next
                }
                c == '%' -> {
                    // PDF comment up to end of line
                    while (i < n && stream[i] != '\n' && stream[i] != '\r') i++
                }
                c == '\'' || c == '"' -> {
                    if (zeilenToken.isNotEmpty()) {
                        flushNewline()
                        sb.append(zeilenToken)
                        zeilenToken.clear()
                    }
                    i++
                }
                c.isLetter() || c == '*' -> {
                    val start = i
                    while (i < n && (stream[i].isLetterOrDigit() || stream[i] == '*')) i++
                    when (stream.substring(start, i)) {
                        "Tj", "TJ" -> {
                            if (zeilenToken.isNotEmpty()) {
                                sb.append(zeilenToken)
                                zeilenToken.clear()
                            }
                        }
                        "T*", "Td", "TD", "Tm", "ET" -> {
                            if (zeilenToken.isNotEmpty()) {
                                sb.append(zeilenToken)
                                zeilenToken.clear()
                            }
                            flushNewline()
                        }
                        "BT" -> {
                            zeilenToken.clear()
                        }
                        else -> {
                            // Unknown operators do not clear collected text for Tj/TJ,
                            // but only break cleanly at graphics operators.
                            if (zeilenToken.isNotEmpty()) flushSpace()
                        }
                    }
                }
                else -> i++
            }
        }
        if (zeilenToken.isNotEmpty()) sb.append(zeilenToken)
        return sb.toString()
            .lines()
            .map { unlockApp(it.trim()).replace(Regex("\\s{2,}"), " ") }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    // Letter-spaced text (Commerzbank): letters with one space, words with several. This becomes normal text
    // ("S A P   S E" -> "SAP SE"), so that word boundaries survive the collapsing of spaces. Only if every word
    // is set this way and at least one has three letters; normal lines remain untouched.
    // German ISIN from the WKN: "DE000" + WKN + check digit by the ISIN method (letters as 10 to 35, Luhn).
    // 840400 (Allianz) -> DE0008404005, BASF11 -> DE000BASF111. null if it is not a valid WKN.
    fun isinFromWkn(wkn: String): String? {
        val w = wkn.trim().uppercase()
        if (w.length != 6 || !w.all { it in '0'..'9' || it in 'A'..'Z' }) return null
        val ohne = "DE000$w"
        val ziffern = ohne.map { c -> if (c.isDigit()) c.toString() else (c - 'A' + 10).toString() }.joinToString("")
        var summe = 0
        ziffern.reversed().forEachIndexed { i, c ->
            var d = c - '0'
            if (i % 2 == 0) { d *= 2; if (d > 9) d -= 9 }
            summe += d
        }
        return ohne + ((10 - summe % 10) % 10)
    }

    internal fun unlockApp(z: String): String {
        if (!z.contains("  ")) return z
        val woerter = z.split(Regex("\\s{2,}"))
        if (woerter.any { w -> w.split(' ').any { it.length != 1 } }) return z
        if (woerter.none { it.split(' ').size >= 3 }) return z
        return woerter.joinToString(" ") { it.replace(" ", "") }
    }

    private fun readLiteralString(s: String, start: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var i = start + 1
        var tiefe = 1
        val n = s.length
        while (i < n && tiefe > 0) {
            val c = s[i]
            when {
                c == '\\' && i + 1 < n -> {
                    i++
                    when (val next = s[i]) {
                        'n' -> { sb.append('\n'); i++ }
                        'r' -> { sb.append('\r'); i++ }
                        't' -> { sb.append('\t'); i++ }
                        'b' -> { sb.append('\b'); i++ }
                        'f' -> { sb.append('\u000C'); i++ }
                        '(', ')', '\\' -> { sb.append(next); i++ }
                        '\r' -> { i++; if (i < n && s[i] == '\n') i++ }
                        '\n' -> i++
                        in '0'..'7' -> {
                            var oct = next - '0'
                            i++
                            repeat(2) {
                                if (i < n && s[i] in '0'..'7') {
                                    oct = oct * 8 + (s[i] - '0')
                                    i++
                                }
                            }
                            sb.append(oct.toChar())
                        }
                        else -> { sb.append(next); i++ }
                    }
                }
                c == '(' -> { tiefe++; sb.append(c); i++ }
                c == ')' -> { tiefe--; if (tiefe > 0) sb.append(c); i++ }
                else -> { sb.append(c); i++ }
            }
        }
        return sb.toString() to i
    }

    private fun readHexString(s: String, start: Int): Pair<String, Int> {
        var i = start + 1
        val hex = StringBuilder()
        while (i < s.length && s[i] != '>') {
            val c = s[i]
            if (c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F') hex.append(c)
            i++
        }
        if (i < s.length && s[i] == '>') i++
        if (hex.length % 2 == 1) hex.append('0')
        val bytes = ByteArray(hex.length / 2)
        for (k in bytes.indices) {
            bytes[k] = hex.substring(k * 2, k * 2 + 2).toInt(16).toByte()
        }
        val text = if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        } else {
            String(bytes, Charsets.ISO_8859_1)
        }
        return text to i
    }

    private fun readTjArray(s: String, start: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var i = start + 1
        val n = s.length
        while (i < n && s[i] != ']') {
            when {
                s[i] == '(' -> {
                    val (str, next) = readLiteralString(s, i)
                    sb.append(str)
                    i = next
                }
                s[i] == '<' && i + 1 < n && s[i + 1] != '<' -> {
                    val (str, next) = readHexString(s, i)
                    sb.append(str)
                    i = next
                }
                s[i] == '-' || s[i].isDigit() -> {
                    val zStart = i
                    if (s[i] == '-') i++
                    while (i < n && (s[i].isDigit() || s[i] == '.')) i++
                    val kern = s.substring(zStart, i).toDoubleOrNull() ?: 0.0
                    if (kern < -150.0 && sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                }
                else -> i++
            }
        }
        if (i < n && s[i] == ']') i++
        return sb.toString() to i
    }

    // Recognizes the broker by typical features in the extracted PDF text. The order matters:
    // onvista names comdirect in the footer, Smartbroker and Scalable name Baader Bank.
    // Interactive Brokers documents first: their text contains words of other brokers (for example "ING" in descriptions)
    fun detectBroker(text: String): Broker? =
        if (BrokerPdfFormate085.isIbkr(text)) Broker.INTERACTIVE_BROKERS else detectBrokerLegacy(text) ?: BrokerPdfFormate085.recognizeBroker(text)

    // The recognition of the versions up to 0.84; it takes precedence so that a previously read document stays the same.
    private fun detectBrokerLegacy(text: String): Broker? {
        val low = text.lowercase()
        return when {
            "trade republic" in low -> Broker.TRADE_REPUBLIC
            // ebase names Commerzbank in the footer (trust account); matched as a word because "database" contains the name
            PEAKS_WORT.containsMatchIn(low.replace(Regex("""\s+"""), " ")) -> Broker.PEAKS
            "fondsdepot bank" in low || "fondsdepotbank" in low -> Broker.FONDSDEPOT
            "dadat" in low -> Broker.DADAT
            EBASE_WORT.containsMatchIn(low) -> Broker.EBASE
            "quirin" in low -> Broker.QUIRION
            "fil fondsbank" in low || FFB_WORT.containsMatchIn(low) -> Broker.FFB
            "smartbroker" in low -> Broker.SMARTBROKER
            "s broker ag" in low || "sbroker" in low -> Broker.SBROKER
            "1822direkt" in low -> Broker.DIREKT1822
            "scalable capital" in low -> Broker.SCALABLE
            "onvista" in low -> Broker.ONVISTA
            // Documents in the layout of the DAB group without brand names: onvista names comdirect in the footer
            "belegdruck=" in low && "gattungsbezeichnung" in low -> if ("comdirect" in low) Broker.ONVISTA else Broker.DAB
            "consorsbank" in low || "cortal consors" in low -> Broker.CONSORS
            "dab bnp" in low || "dab bank" in low || "directanlage" in low -> Broker.DAB
            "degiro" in low && DEGIRO_ZEILE.containsMatchIn(text.replace(Regex("""\s+"""), " ")) -> Broker.DEGIRO
            "flatex" in low || "fintech group bank" in low -> Broker.FLATEX
            "ing-diba" in low || "ing diba" in low || "ingddeff" in low || ING_WORT.containsMatchIn(text) -> Broker.ING
            "vanguard group europe" in low -> Broker.VANGUARD
            "apobank" in low || "deutsche apotheker- und ärztebank" in low -> Broker.APOBANK
            "targobank" in low -> Broker.TARGOBANK
            TRADEGATE_WORT.containsMatchIn(low) -> Broker.TRADEGATE
            // Banks in the DKB layout "Wertpapier Abrechnung" that call themselves by name
            VOLKSBANK_WORT.containsMatchIn(low) && "nominale wertpapierbezeichnung" in low -> Broker.VOLKSBANK
            // Postbank uses the DKB layout but names itself; check before DKB
            "postbank" in low || "pbnkdeff" in low -> Broker.POSTBANK
            "deutsche kreditbank" in low || "dkb ag" in low || "byladem1001" in low || DKB_WORT.containsMatchIn(text) -> Broker.DKB
            "comdirect" in low -> Broker.COMDIRECT
            "baader bank" in low || "baaderbank" in low -> Broker.BAADER
            // Commerzbank documents put spaces between the letters; the bank appears in the footer of many other banks' documents
            COMMERZBANK_KOPF.containsMatchIn(low.filter { !it.isWhitespace() }) -> Broker.COMMERZBANK
            "ecetra" in low || "ectratww" in low || "erste bank" in low || ("ihr auftrag vom" in low && "auftragsnummer" in low && " stk" in low) -> Broker.ERSTE
            // last, because other documents may name Deutsche Bank in the footer
            "deutsche bank privat- und gesch" in low || "abrechnung: kauf von wertpapieren" in low || "abrechnung: verkauf von wertpapieren" in low -> Broker.DEUTSCHE_BANK
            // DKB layout "Wertpapier Abrechnung" without a recognizable name (Volks- und Raiffeisenbanken, GLS, MLP and others): a group of its own
            "nominale wertpapierbezeichnung" in low && Regex("""wertpapier\s*abrechnung""").containsMatchIn(low) -> Broker.VOLKSBANK
            else -> null
        }
    }

    private val ING_WORT = Regex("""\bING\b(?!-?[a-z])""")
    private val DKB_WORT = Regex("""\bDKB\b""")
    private val FFB_WORT = Regex("\\bffb\\b")
    private val COMMERZBANK_KOPF = Regex("commerzbank.*(?:geschäftsabrechnungvom|wertpapierkauf|wertpapierverkauf)|(?:geschäftsabrechnungvom|wertpapierkauf|wertpapierverkauf).*commerzbank", RegexOption.DOT_MATCHES_ALL)
    private val DEGIRO_ZEILE = Regex("""\d{2}-\d{2}-\d{4} \d{2}:\d{2} .+? [A-Z]{2}[A-Z0-9]{9}\d (?:[A-Z][A-Z0-9]{1,4} ){1,3}-?\d+(?:[.,]\d+)? """)
    private val PEAKS_WORT = Regex("""\bpeaks\b.*isin nummer|deine transaktionen in dieser periode""", RegexOption.DOT_MATCHES_ALL)
    private val TRADEGATE_WORT = Regex("""tradegate ?ag ?wertpapierhandelsbank|tradegate\.direct""")
    private val VOLKSBANK_WORT = Regex("""volksbank|raiffeisenbank|\bvr[ -]?bank|genobroker|\bdz bank|\bgls bank|weberbank|mlp banking|merkur privatbank|umweltbank|justtrade|sutor bank""")
    private val EBASE_WORT = Regex("""\bebase\b|european bank for financial services|\bfinvesto\b|\bfnz bank\b""")

    fun parsePdf(pdf: ByteArray): Abrechnung? {
        val text = extractPdfText(pdf)
        if (text.isBlank()) return null
        return parseText(text)
    }

    // Reads a buy or sell confirmation. First the fixed layout of the recognized broker; only if the text is neither a
    // known layout nor a recognizable non-trade (dividend, tax, account statement) does the simple
    // label search apply (lines such as "Kurs: 10,00 EUR").
    fun parseText(text: String): Abrechnung? {
        val broker = detectBroker(text) ?: return null
        val doc = BrokerPdfFormate.Doc(text)
        if (broker in BrokerPdfFormate085.NEUE_085) return BrokerPdfFormate085.lies(broker, doc)
        parsePart(broker, doc, text)?.let { return it }
        if (BrokerPdfFormate.isNotATrade(doc)) return null
        // New layouts without the simple label search: it picks up header data instead of document values
        if (broker == Broker.POSTBANK || broker == Broker.DEUTSCHE_BANK || broker == Broker.SBROKER || broker == Broker.DIREKT1822 || broker in BrokerPdfFormateWeitere.NEUE) return null
        return parseGeneric(text, broker)
    }

    // Result for texts with one or more confirmations: the reliably read ones and the number of documents the text
    // contains but that were not read reliably (not in the result, never estimated).
    data class Gelesen(val abrechnungen: List<Abrechnung>, val nichtErkannt: Int)

    // Reads all buy and sell confirmations of a text (collective confirmations, several pages with one document each, several
    // securities). The text is split at the broker's document headers and each part read with the fixed layout, without the
    // simple label search. A part that the layout does not read reliably counts as not recognized. If the text contains
    // at most one document, parseText applies as before.
    fun parseAllStatements(text: String): Gelesen {
        val broker = detectBroker(text) ?: return Gelesen(emptyList(), 0)
        if (broker == Broker.INTERACTIVE_BROKERS) return BrokerPdfFormate085.allIbkr(BrokerPdfFormate.Doc(text))
        val teile = BrokerPdfFormate.partsOf(broker, BrokerPdfFormate.Doc(text))
            ?: return Gelesen(listOfNotNull(parseText(text)), 0)
        val gelesen = teile.map { t -> parsePart(broker, BrokerPdfFormate.Doc(t), t) }
        return Gelesen(gelesen.filterNotNull(), gelesen.count { it == null })
    }

    // One document: first the fixed layout of the recognized broker (old rules), only on null (not recognized) the layouts from 0.85
    // (Finanzen.net Zero, Traders Place, Smartbroker+). If the document calls itself that, that name is in the result, even if
    // the old rule read the numbers (the layout is that of Baader Bank).
    private fun parsePart(broker: Broker, doc: BrokerPdfFormate.Doc, text: String): Abrechnung? {
        val neu = BrokerPdfFormate085.recognizeBroker(text)
        val alt = BrokerPdfFormate.lies(broker, doc)
        if (alt != null) return if (neu != null && (broker == Broker.BAADER || broker == Broker.SMARTBROKER)) alt.copy(broker = neu) else alt
        return neu?.let { BrokerPdfFormate085.lies(it, doc) }
    }

    fun parseEveryStatement(text: String): List<Abrechnung> = parseAllStatements(text).abrechnungen

    fun parseAllFromPdf(pdf: ByteArray): Gelesen {
        val text = extractPdfText(pdf)
        return if (text.isBlank()) Gelesen(emptyList(), 0) else parseAllStatements(text)
    }

    // Reads several PDFs one after another and merges the confirmations. The same file twice (same bytes) counts once.
    // A file without a single document counts as one unrecognized document as soon as more than one file is selected.
    fun parseMultiplePdfs(pdfs: List<ByteArray>, lesen: (ByteArray) -> Gelesen = ::parseAllFromPdf): Gelesen {
        val eindeutig = ArrayList<ByteArray>()
        for (p in pdfs) if (eindeutig.none { it.contentEquals(p) }) eindeutig.add(p)
        val abrechnungen = ArrayList<Abrechnung>()
        var offen = 0
        for (p in eindeutig) {
            val g = lesen(p)
            abrechnungen += g.abrechnungen
            offen += g.nichtErkannt
            if (eindeutig.size > 1 && g.abrechnungen.isEmpty() && g.nichtErkannt == 0) offen++
        }
        return Gelesen(abrechnungen, offen)
    }

    private fun parseGeneric(text: String, broker: Broker): Abrechnung? {
        val isin = findIsin(text) ?: return null
        val richtung = findDirection(text) ?: return null
        val datum = locateDate(text) ?: return null
        val stueck = findShares(text) ?: return null
        val (kurs, waehrung) = findPrice(text) ?: return null
        if (stueck <= 0.0 || kurs <= 0.0) return null
        val (gebuehr, gebuehrFremd) = findFees(text)
        val name = findSecurityName(text, isin)
        return Abrechnung(
            broker = broker,
            richtung = richtung,
            isin = isin,
            name = name,
            stueck = stueck,
            kurs = kurs,
            gebuehr = gebuehr,
            datum = datum,
            waehrung = waehrung,
            gebuehrFremd = gebuehrFremd,
        )
    }

    private val ISIN_REGEX = Regex("\\b([A-Z]{2}[A-Z0-9]{9}[0-9])\\b")
    private val ZAHL_PATTERN = "([0-9]{1,3}(?:\\.[0-9]{3})*,[0-9]+|[0-9]+,[0-9]+|[0-9]{1,3}(?:\\.[0-9]{3})+(?![0-9])|[0-9]+(?:\\.[0-9]+)?)"

    private fun findIsin(text: String): String? {
        val nachLabel = Regex("ISIN[:\\s/]*([A-Z]{2}[A-Z0-9]{9}[0-9])", RegexOption.IGNORE_CASE).find(text)
        if (nachLabel != null) return nachLabel.groupValues[1].uppercase()
        return ISIN_REGEX.find(text)?.groupValues?.get(1)?.uppercase()
    }

    private val VERKAUF_SIGNAL = Regex("\\b(wertpapierabrechnung\\s+verkauf|orderabrechnung\\s+verkauf|verkauf|sell)\\b")
    private val KAUF_SIGNAL = Regex("\\b(wertpapierabrechnung\\s+kauf|orderabrechnung\\s+kauf|wertpapierkauf|sparplanausführung|sparplan|kauf|buy)\\b")
    private const val KOPF_ZEILEN = 15

    // Direction from the signal words of the text. If both directions are in the text (footers often mention "Verkauf" or "Kauf"),
    // only the header of the confirmation counts (first lines). If the header does not state a direction unambiguously, it stays open (null),
    // then the preview reports the confirmation as not recognized.
    private fun findDirection(text: String): Richtung? {
        val low = text.lowercase()
        val verkauf = VERKAUF_SIGNAL.findAllSparingly(low).map { it.range.first }.toList()
        val kauf = KAUF_SIGNAL.findAllSparingly(low).map { it.range.first }.toList()
        if (verkauf.isEmpty() && kauf.isEmpty()) return null
        if (kauf.isEmpty()) return Richtung.VERKAUF
        if (verkauf.isEmpty()) return Richtung.KAUF
        var kopfEnde = 0
        repeat(KOPF_ZEILEN) {
            val n = low.indexOf('\n', kopfEnde)
            kopfEnde = if (n < 0) low.length else n + 1
        }
        val kopfVerkauf = verkauf.any { it < kopfEnde }
        val kopfKauf = kauf.any { it < kopfEnde }
        return when {
            kopfVerkauf && !kopfKauf -> Richtung.VERKAUF
            kopfKauf && !kopfVerkauf -> Richtung.KAUF
            else -> null
        }
    }

    private fun locateDate(text: String): LocalDate? {
        val mitLabel = Regex(
            "(?:Datum|Ausf(?:ue|ü)hrungstag|Schlusstag|Handelstag|Valuta|vom|am)\\s*[:\\s]*([0-3]?[0-9]\\.[0-1]?[0-9]\\.[0-9]{4}|[0-9]{4}-[0-1][0-9]-[0-3][0-9])",
            RegexOption.IGNORE_CASE,
        ).find(text)
        if (mitLabel != null) parseReceiptDate(mitLabel.groupValues[1])?.let { return it }

        val deDatum = Regex("\\b([0-3]?[0-9]\\.[0-1]?[0-9]\\.[12][0-9]{3})\\b").find(text)
        if (deDatum != null) parseReceiptDate(deDatum.groupValues[1])?.let { return it }

        val isoDatum = Regex("\\b([12][0-9]{3}-[0-1][0-9]-[0-3][0-9])\\b").find(text)
        if (isoDatum != null) parseReceiptDate(isoDatum.groupValues[1])?.let { return it }
        return null
    }

    private fun parseReceiptDate(raw: String): LocalDate? = runCatching {
        if ('-' in raw) {
            LocalDate.parse(raw)
        } else {
            val p = raw.split('.')
            LocalDate.of(p[2].toInt(), p[1].toInt(), p[0].toInt())
        }
    }.getOrNull()

    private fun findShares(text: String): Double? {
        val muster = listOf(
            Regex("(?:St(?:ue|ü)ck|Stk\\.?|Anzahl|Anteile|Nominale)\\s*[:\\s]*$ZAHL_PATTERN", RegexOption.IGNORE_CASE),
            Regex("$ZAHL_PATTERN\\s*(?:St(?:ue|ü)ck|Stk\\.?|Anteile)\\b", RegexOption.IGNORE_CASE),
        )
        for (r in muster) {
            val m = r.find(text) ?: continue
            val v = parsePdfAmount(m.groupValues[1])
            if (v != null && v > 0.0) return v
        }
        return null
    }

    private fun findPrice(text: String): Pair<Double, String>? {
        val muster = listOf(
            Regex("(?<![\\p{L}])(?:Ausf(?:ue|ü)hrungskurs|Kurs|Preis)\\s*[:\\s]*(EUR|USD|CHF|GBP)?\\s*$ZAHL_PATTERN\\s*(EUR|USD|CHF|GBP)?", RegexOption.IGNORE_CASE),
        )
        for (r in muster) {
            val m = r.find(text) ?: continue
            val v = parsePdfAmount(m.groupValues[2])
            if (v != null && v > 0.0) {
                val waehrung = (m.groupValues[1].ifBlank { m.groupValues[3] }).ifBlank { "EUR" }.uppercase()
                return v to waehrung
            }
        }
        return null
    }

    // Euro items (or without a currency) as a sum, foreign currency items separately per currency.
    private fun findFees(text: String): Pair<Double, Map<String, Double>> {
        val muster = Regex(
            "(?:Fremdkostenzuschlag|Ordergeb(?:ue|ü)hr|Orderprovision|Provision|Transaktionskosten|Handelsplatzgeb(?:ue|ü)hr|Entgelt|Geb(?:ue|ü)hren|Courtage)\\s*[:\\s]*(EUR|USD|CHF|GBP)?\\s*-?$ZAHL_PATTERN\\s*(EUR|USD|CHF|GBP)?",
            RegexOption.IGNORE_CASE,
        )
        var summe = 0.0
        val fremd = LinkedHashMap<String, Double>()
        for (m in muster.findAllSparingly(text)) {
            val v = parsePdfAmount(m.groupValues[2]) ?: continue
            if (v !in 0.0..500.0) continue
            val w = m.groupValues[1].ifBlank { m.groupValues[3] }.uppercase()
            if (w.isBlank() || w == "EUR") summe += v else fremd[w] = (fremd[w] ?: 0.0) + v
        }
        return summe to fremd
    }

    private fun findSecurityName(text: String, isin: String): String {
        val label = Regex("(?:Wertpapierbezeichnung|Bezeichnung|Wertpapier)\\s*[:\\s]+([^\\n]{2,60})", RegexOption.IGNORE_CASE).find(text)
        if (label != null) {
            val kandidat = label.groupValues[1].replace(isin, "").trim(' ', '-', ':', '|')
            if (kandidat.length >= 2) return kandidat
        }
        val zeilen = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val isinIdx = zeilen.indexOfFirst { isin in it }
        if (isinIdx > 0) {
            val davor = zeilen[isinIdx - 1]
            if (davor.length in 3..60 && !davor.lowercase().contains("abrechnung") && !davor.lowercase().contains("isin")) {
                return davor
            }
        }
        return isin
    }

    internal fun parsePdfAmount(raw: String): Double? {
        val s = raw.trim().replace(" ", "")
        if (s.isEmpty()) return null
        val norm = when {
            ',' in s && '.' in s -> s.replace(".", "").replace(',', '.')
            ',' in s -> s.replace(',', '.')
            // Only dots in groups of three (1.000, 10.000, 1.234.567) are thousands separators, 0.5 and 12.25 remain decimal numbers
            TAUSENDER_PUNKT.matches(s) -> s.replace(".", "")
            else -> s
        }
        return norm.toDoubleOrNull()
    }

    private val TAUSENDER_PUNKT = Regex("[0-9]{1,3}(\\.[0-9]{3})+")

    // Converts a recognized PDF confirmation into a row for the existing broker import preview.
    // Price and fees in foreign currency are converted to euro with the given rates (units per euro).
    // If the rate is missing, the amounts remain unchanged, then isRateMissing reports the row.
    fun toImportRow(a: Abrechnung, kurse: Map<String, Double> = emptyMap()): TradeRepublicImport.Zeile {
        val zeit = a.datum.atTime(12, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toEpochMilli()
        val istKauf = a.richtung == Richtung.KAUF
        val stueck = if (istKauf) a.stueck else -a.stueck
        val kursEuro = amountInEuro(a.kurs, a.waehrung, kurse) ?: a.kurs
        val bruttoEuro = a.brutto?.let { amountInEuro(it, a.waehrung, kurse) ?: it } ?: (a.stueck * kursEuro)
        val betrag = if (istKauf) -bruttoEuro else bruttoEuro
        val gebuehrEuro = a.gebuehr + a.gebuehrFremd.entries.sumOf { amountInEuro(it.value, it.key, kurse) ?: it.value }
        return TradeRepublicImport.Zeile(
            zeit = zeit,
            kategorie = "TRADE",
            typ = if (istKauf) "BUY" else "SELL",
            klasse = "STOCK",
            name = a.name,
            symbol = a.isin,
            stueck = stueck,
            preis = kursEuro,
            betrag = betrag,
            gebuehr = -kotlin.math.abs(gebuehrEuro),
            steuer = -a.steuer,
            text = "${a.broker.anzeige} ${a.isin}",
            id = "${a.broker.praefix}-${a.isin}-${a.datum}-${a.richtung.name}-${a.stueck}-${a.kurs}",
        )
    }

    // True if price or fee are in a currency for which there is no exchange rate.
    fun isRateMissing(a: Abrechnung, kurse: Map<String, Double>): Boolean =
        amountInEuro(a.kurs, a.waehrung, kurse) == null || a.gebuehrFremd.any { amountInEuro(it.value, it.key, kurse) == null }

    private fun amountInEuro(betrag: Double, waehrung: String, kurse: Map<String, Double>): Double? {
        if (waehrung.isBlank() || waehrung == "EUR") return betrag
        return ExchangeRates.rate(waehrung, kurse)?.let { betrag / it }
    }
}
