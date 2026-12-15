package app.tryfolio.engine

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.Inflater

// Lokaler PDF-Import fuer Wertpapierabrechnungen deutscher Broker (Trade Republic, Scalable Capital, ING, DKB, Comdirect,
// Consorsbank, Flatex, onvista, DAB, Baader Bank, Smartbroker). Die festen Layouts stehen in BrokerPdfFormate.
// Extrahiert Text direkt aus PDF-Bytearrays (Standard-Textobjekte und FlateDecode-Streams via java.util.zip.Inflater),
// ganz ohne externe PDF-Bibliotheken. Die Datei verlaesst das Geraet nicht; fehlt eine WKN oder ISIN im Katalog, kann
// die Zuordnung (OpenFIGI, aktivierte Kursquellen) eine Anfrage mit genau dieser Kennung stellen.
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

    // Namen der unterstuetzten Broker fuer die Oberflaeche, aus der Aufzaehlung abgeleitet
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
        // Gebuehren, die das PDF in Fremdwaehrung nennt (Waehrung zu Betrag); gebuehr enthaelt nur die Euro-Posten.
        val gebuehrFremd: Map<String, Double> = emptyMap(),
        // Einbehaltene Steuern in Euro (gezahlt positiv, erstattet negativ), nur wenn das PDF sie ausweist.
        val steuer: Double = 0.0,
        // Kurswert laut PDF in der Waehrung der Abrechnung (ohne Gebuehren), sonst null.
        val brutto: Double? = null,
    )

    // Extrahiert lesbaren Text aus einem PDF-Bytearray (uncompressed und FlateDecode-Streams).
    fun extrahiereText(pdf: ByteArray): String {
        if (pdf.isEmpty()) return ""
        val roh = String(pdf, Charsets.ISO_8859_1)
        val teile = ArrayList<String>()

        var pos = 0
        while (pos < pdf.size) {
            val streamIdx = findeToken(roh, "stream", pos)
            if (streamIdx < 0) break
            // Nach "stream" folgt CRLF oder LF
            var start = streamIdx + 6
            if (start < pdf.size && pdf[start] == '\r'.code.toByte()) start++
            if (start < pdf.size && pdf[start] == '\n'.code.toByte()) start++
            val endIdx = findeToken(roh, "endstream", start)
            if (endIdx < 0) break
            var ende = endIdx
            while (ende > start && (pdf[ende - 1] == '\n'.code.toByte() || pdf[ende - 1] == '\r'.code.toByte())) ende--

            val kopfStart = (streamIdx - 512).coerceAtLeast(0)
            val kopf = roh.substring(kopfStart, streamIdx)
            // Nur das Woerterbuch dieses Stroms (hinter dem letzten "obj"), damit Filter des Vorgaengers nicht zaehlen
            val eigenerKopf = kopf.substring((kopf.lastIndexOf(" obj").takeIf { it >= 0 } ?: 0))
            val istFlate = eigenerKopf.contains("/FlateDecode")
            val roheBytes = pdf.copyOfRange(start, ende)
            // ASCII85 (z. B. ReportLab) steht vor Flate in der Filterliste und wird zuerst entpackt
            val streamBytes = if (eigenerKopf.contains("/ASCII85Decode")) app.tryfolio.market.PdfText.ascii85(roheBytes) ?: roheBytes else roheBytes
            val entpackt = if (istFlate) entpackeFlate(streamBytes) ?: streamBytes else streamBytes
            val inhalt = String(entpackt, Charsets.ISO_8859_1)
            val extrahiert = extrahiereTextAusContentStream(inhalt)
            if (extrahiert.isNotBlank()) teile += extrahiert

            pos = endIdx + 9
        }

        // Fallback fuer minimale/unkomprimierte PDFs ohne stream-Block oder direkt uebergebene Text-Streams
        if (teile.isEmpty()) {
            val direkt = extrahiereTextAusContentStream(roh)
            if (direkt.isNotBlank()) teile += direkt
        }

        return teile.joinToString("\n").trim()
    }

    private fun findeToken(text: String, token: String, ab: Int): Int {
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

    private fun entpackeFlate(daten: ByteArray): ByteArray? {
        if (daten.isEmpty()) return null
        return entpackeMitInflater(daten, nowrap = false) ?: entpackeMitInflater(daten, nowrap = true)
    }

    private fun entpackeMitInflater(daten: ByteArray, nowrap: Boolean): ByteArray? {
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

    // Parst PDF-Textoperatoren (BT/ET, Tj, TJ, ', ", Td, TD, Tm, T*) aus einem Content-Stream.
    internal fun extrahiereTextAusContentStream(stream: String): String {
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
                    val (str, next) = leseLiteralString(stream, i)
                    zeilenToken.append(str)
                    i = next
                }
                c == '<' && i + 1 < n && stream[i + 1] != '<' -> {
                    val (str, next) = leseHexString(stream, i)
                    zeilenToken.append(str)
                    i = next
                }
                c == '[' -> {
                    val (str, next) = leseTjArray(stream, i)
                    zeilenToken.append(str)
                    i = next
                }
                c == '%' -> {
                    // PDF-Kommentar bis Zeilenende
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
                            // Unbekannte Operatoren leeren keinen gesammelten Text fuer Tj/TJ,
                            // sondern setzen nur bei Grafikoperatoren sauber ab.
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
            .map { entsperren(it.trim()).replace(Regex("\\s{2,}"), " ") }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    // Gesperrter Satz (Commerzbank): Buchstaben mit einem Leerzeichen, Woerter mit mehreren. Daraus wird normaler Text
    // ("S A P   S E" -> "SAP SE"), damit Wortgrenzen das Zusammenfassen der Leerzeichen ueberstehen. Nur wenn jedes Wort
    // so gesetzt ist und mindestens eines drei Buchstaben hat; normale Zeilen bleiben unberuehrt.
    // Deutsche ISIN aus der WKN: "DE000" + WKN + Pruefziffer nach dem ISIN-Verfahren (Buchstaben als 10 bis 35, Luhn).
    // 840400 (Allianz) -> DE0008404005, BASF11 -> DE000BASF111. null, wenn es keine gueltige WKN ist.
    fun isinAusWkn(wkn: String): String? {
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

    internal fun entsperren(z: String): String {
        if (!z.contains("  ")) return z
        val woerter = z.split(Regex("\\s{2,}"))
        if (woerter.any { w -> w.split(' ').any { it.length != 1 } }) return z
        if (woerter.none { it.split(' ').size >= 3 }) return z
        return woerter.joinToString(" ") { it.replace(" ", "") }
    }

    private fun leseLiteralString(s: String, start: Int): Pair<String, Int> {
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

    private fun leseHexString(s: String, start: Int): Pair<String, Int> {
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

    private fun leseTjArray(s: String, start: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var i = start + 1
        val n = s.length
        while (i < n && s[i] != ']') {
            when {
                s[i] == '(' -> {
                    val (str, next) = leseLiteralString(s, i)
                    sb.append(str)
                    i = next
                }
                s[i] == '<' && i + 1 < n && s[i + 1] != '<' -> {
                    val (str, next) = leseHexString(s, i)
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

    // Erkennt den Broker anhand typischer Merkmale im extrahierten PDF-Text. Die Reihenfolge ist wichtig:
    // onvista nennt in der Fusszeile comdirect, Smartbroker und Scalable nennen Baader Bank.
    // Interactive-Brokers-Belege zuerst: ihr Text enthaelt Woerter anderer Broker (zum Beispiel "ING" in Beschreibungen)
    fun erkenneBroker(text: String): Broker? =
        if (BrokerPdfFormate085.istIbkr(text)) Broker.INTERACTIVE_BROKERS else erkenneAlt(text) ?: BrokerPdfFormate085.erkenne(text)

    // Die Erkennung der Fassungen bis 0.84; sie hat Vorrang, damit ein bisher gelesener Beleg gleich bleibt.
    private fun erkenneAlt(text: String): Broker? {
        val low = text.lowercase()
        return when {
            "trade republic" in low -> Broker.TRADE_REPUBLIC
            // ebase nennt in der Fusszeile die Commerzbank (Treuhandkonto); als Wort, weil "database" den Namen enthaelt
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
            // Belege im Layout der DAB-Gruppe ohne Markennamen: onvista nennt in der Fusszeile comdirect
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
            // Banken im Layout "Wertpapier Abrechnung" der DKB, die sich beim Namen nennen
            VOLKSBANK_WORT.containsMatchIn(low) && "nominale wertpapierbezeichnung" in low -> Broker.VOLKSBANK
            // Postbank nutzt das Layout der DKB, nennt sich aber selbst; vor DKB pruefen
            "postbank" in low || "pbnkdeff" in low -> Broker.POSTBANK
            "deutsche kreditbank" in low || "dkb ag" in low || "byladem1001" in low || DKB_WORT.containsMatchIn(text) -> Broker.DKB
            "comdirect" in low -> Broker.COMDIRECT
            "baader bank" in low || "baaderbank" in low -> Broker.BAADER
            // Commerzbank-Belege setzen Leerzeichen zwischen die Buchstaben; die Bank steht in der Fusszeile vieler fremder Belege
            COMMERZBANK_KOPF.containsMatchIn(low.filter { !it.isWhitespace() }) -> Broker.COMMERZBANK
            "ecetra" in low || "ectratww" in low || "erste bank" in low || ("ihr auftrag vom" in low && "auftragsnummer" in low && " stk" in low) -> Broker.ERSTE
            // zuletzt, weil andere Belege die Deutsche Bank in der Fusszeile nennen koennen
            "deutsche bank privat- und gesch" in low || "abrechnung: kauf von wertpapieren" in low || "abrechnung: verkauf von wertpapieren" in low -> Broker.DEUTSCHE_BANK
            // Layout "Wertpapier Abrechnung" der DKB ohne erkennbaren Namen (Volks- und Raiffeisenbanken, GLS, MLP und weitere): eigene Gruppe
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
        val text = extrahiereText(pdf)
        if (text.isBlank()) return null
        return parseText(text)
    }

    // Liest eine Kauf- oder Verkaufsabrechnung. Zuerst das feste Layout des erkannten Brokers; nur wenn der Text weder ein
    // bekanntes Layout noch ein erkennbares Nicht-Geschaeft (Dividende, Steuer, Kontoauszug) ist, greift die einfache
    // Beschriftungssuche (Zeilen wie "Kurs: 10,00 EUR").
    fun parseText(text: String): Abrechnung? {
        val broker = erkenneBroker(text) ?: return null
        val doc = BrokerPdfFormate.Doc(text)
        if (broker in BrokerPdfFormate085.NEUE_085) return BrokerPdfFormate085.lies(broker, doc)
        lesenTeil(broker, doc, text)?.let { return it }
        if (BrokerPdfFormate.istKeinGeschaeft(doc)) return null
        // Neue Layouts ohne die einfache Beschriftungssuche: sie greift Kopfdaten statt Belegwerte auf
        if (broker == Broker.POSTBANK || broker == Broker.DEUTSCHE_BANK || broker == Broker.SBROKER || broker == Broker.DIREKT1822 || broker in BrokerPdfFormateWeitere.NEUE) return null
        return parseGenerisch(text, broker)
    }

    // Ergebnis fuer Texte mit einer oder mehreren Abrechnungen: die sicher gelesenen und die Zahl der Belege, die der Text
    // enthaelt, aber nicht sicher gelesen wurden (nicht im Ergebnis, nie geschaetzt).
    data class Gelesen(val abrechnungen: List<Abrechnung>, val nichtErkannt: Int)

    // Liest alle Kauf- und Verkaufsabrechnungen eines Textes (Sammelabrechnungen, mehrere Seiten mit je einem Beleg, mehrere
    // Papiere). Der Text wird an den Belegkoepfen des Brokers zerlegt und jeder Teil mit dem festen Layout gelesen, ohne die
    // einfache Beschriftungssuche. Ein Teil, den das Layout nicht sicher liest, zaehlt als nicht erkannt. Enthaelt der Text
    // hoechstens einen Beleg, gilt parseText wie bisher.
    fun lesenAlle(text: String): Gelesen {
        val broker = erkenneBroker(text) ?: return Gelesen(emptyList(), 0)
        if (broker == Broker.INTERACTIVE_BROKERS) return BrokerPdfFormate085.ibkrAlle(BrokerPdfFormate.Doc(text))
        val teile = BrokerPdfFormate.teile(broker, BrokerPdfFormate.Doc(text))
            ?: return Gelesen(listOfNotNull(parseText(text)), 0)
        val gelesen = teile.map { t -> lesenTeil(broker, BrokerPdfFormate.Doc(t), t) }
        return Gelesen(gelesen.filterNotNull(), gelesen.count { it == null })
    }

    // Ein Beleg: zuerst das feste Layout des erkannten Brokers (alte Regeln), nur bei null (nicht erkannt) die Layouts ab 0.85
    // (Finanzen.net Zero, Traders Place, Smartbroker+). Nennt der Beleg sich selbst so, steht dessen Name im Ergebnis, auch wenn
    // die alte Regel die Zahlen las (das Layout ist das der Baader Bank).
    private fun lesenTeil(broker: Broker, doc: BrokerPdfFormate.Doc, text: String): Abrechnung? {
        val neu = BrokerPdfFormate085.erkenne(text)
        val alt = BrokerPdfFormate.lies(broker, doc)
        if (alt != null) return if (neu != null && (broker == Broker.BAADER || broker == Broker.SMARTBROKER)) alt.copy(broker = neu) else alt
        return neu?.let { BrokerPdfFormate085.lies(it, doc) }
    }

    fun parseAlle(text: String): List<Abrechnung> = lesenAlle(text).abrechnungen

    fun lesenAllePdf(pdf: ByteArray): Gelesen {
        val text = extrahiereText(pdf)
        return if (text.isBlank()) Gelesen(emptyList(), 0) else lesenAlle(text)
    }

    // Liest mehrere PDFs nacheinander und fuehrt die Abrechnungen zusammen. Dieselbe Datei zweimal (gleiche Bytes) zaehlt einmal.
    // Eine Datei ohne einen einzigen Beleg zaehlt als ein nicht erkannter Beleg, sobald mehr als eine Datei gewaehlt ist.
    fun lesenMehrere(pdfs: List<ByteArray>, lesen: (ByteArray) -> Gelesen = ::lesenAllePdf): Gelesen {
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

    private fun parseGenerisch(text: String, broker: Broker): Abrechnung? {
        val isin = findeIsin(text) ?: return null
        val richtung = findeRichtung(text) ?: return null
        val datum = findeDatum(text) ?: return null
        val stueck = findeStueck(text) ?: return null
        val (kurs, waehrung) = findeKurs(text) ?: return null
        if (stueck <= 0.0 || kurs <= 0.0) return null
        val (gebuehr, gebuehrFremd) = findeGebuehr(text)
        val name = findeName(text, isin)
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

    private fun findeIsin(text: String): String? {
        val nachLabel = Regex("ISIN[:\\s/]*([A-Z]{2}[A-Z0-9]{9}[0-9])", RegexOption.IGNORE_CASE).find(text)
        if (nachLabel != null) return nachLabel.groupValues[1].uppercase()
        return ISIN_REGEX.find(text)?.groupValues?.get(1)?.uppercase()
    }

    private val VERKAUF_SIGNAL = Regex("\\b(wertpapierabrechnung\\s+verkauf|orderabrechnung\\s+verkauf|verkauf|sell)\\b")
    private val KAUF_SIGNAL = Regex("\\b(wertpapierabrechnung\\s+kauf|orderabrechnung\\s+kauf|wertpapierkauf|sparplanausführung|sparplan|kauf|buy)\\b")
    private const val KOPF_ZEILEN = 15

    // Richtung aus den Signalwoerter des Textes. Stehen beide Richtungen im Text (Fusstexte nennen oft "Verkauf" oder "Kauf"),
    // zaehlt nur der Kopf der Abrechnung (erste Zeilen). Sagt der Kopf nicht eindeutig eine Richtung, bleibt sie offen (null),
    // dann meldet die Vorschau die Abrechnung als nicht erkannt.
    private fun findeRichtung(text: String): Richtung? {
        val low = text.lowercase()
        val verkauf = VERKAUF_SIGNAL.findAllSparsam(low).map { it.range.first }.toList()
        val kauf = KAUF_SIGNAL.findAllSparsam(low).map { it.range.first }.toList()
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

    private fun findeDatum(text: String): LocalDate? {
        val mitLabel = Regex(
            "(?:Datum|Ausf(?:ue|ü)hrungstag|Schlusstag|Handelstag|Valuta|vom|am)\\s*[:\\s]*([0-3]?[0-9]\\.[0-1]?[0-9]\\.[0-9]{4}|[0-9]{4}-[0-1][0-9]-[0-3][0-9])",
            RegexOption.IGNORE_CASE,
        ).find(text)
        if (mitLabel != null) parseDatum(mitLabel.groupValues[1])?.let { return it }

        val deDatum = Regex("\\b([0-3]?[0-9]\\.[0-1]?[0-9]\\.[12][0-9]{3})\\b").find(text)
        if (deDatum != null) parseDatum(deDatum.groupValues[1])?.let { return it }

        val isoDatum = Regex("\\b([12][0-9]{3}-[0-1][0-9]-[0-3][0-9])\\b").find(text)
        if (isoDatum != null) parseDatum(isoDatum.groupValues[1])?.let { return it }
        return null
    }

    private fun parseDatum(raw: String): LocalDate? = runCatching {
        if ('-' in raw) {
            LocalDate.parse(raw)
        } else {
            val p = raw.split('.')
            LocalDate.of(p[2].toInt(), p[1].toInt(), p[0].toInt())
        }
    }.getOrNull()

    private fun findeStueck(text: String): Double? {
        val muster = listOf(
            Regex("(?:St(?:ue|ü)ck|Stk\\.?|Anzahl|Anteile|Nominale)\\s*[:\\s]*$ZAHL_PATTERN", RegexOption.IGNORE_CASE),
            Regex("$ZAHL_PATTERN\\s*(?:St(?:ue|ü)ck|Stk\\.?|Anteile)\\b", RegexOption.IGNORE_CASE),
        )
        for (r in muster) {
            val m = r.find(text) ?: continue
            val v = parseZahl(m.groupValues[1])
            if (v != null && v > 0.0) return v
        }
        return null
    }

    private fun findeKurs(text: String): Pair<Double, String>? {
        val muster = listOf(
            Regex("(?<![\\p{L}])(?:Ausf(?:ue|ü)hrungskurs|Kurs|Preis)\\s*[:\\s]*(EUR|USD|CHF|GBP)?\\s*$ZAHL_PATTERN\\s*(EUR|USD|CHF|GBP)?", RegexOption.IGNORE_CASE),
        )
        for (r in muster) {
            val m = r.find(text) ?: continue
            val v = parseZahl(m.groupValues[2])
            if (v != null && v > 0.0) {
                val waehrung = (m.groupValues[1].ifBlank { m.groupValues[3] }).ifBlank { "EUR" }.uppercase()
                return v to waehrung
            }
        }
        return null
    }

    // Euro-Posten (oder ohne Waehrungsangabe) als Summe, Fremdwaehrungsposten je Waehrung getrennt.
    private fun findeGebuehr(text: String): Pair<Double, Map<String, Double>> {
        val muster = Regex(
            "(?:Fremdkostenzuschlag|Ordergeb(?:ue|ü)hr|Orderprovision|Provision|Transaktionskosten|Handelsplatzgeb(?:ue|ü)hr|Entgelt|Geb(?:ue|ü)hren|Courtage)\\s*[:\\s]*(EUR|USD|CHF|GBP)?\\s*-?$ZAHL_PATTERN\\s*(EUR|USD|CHF|GBP)?",
            RegexOption.IGNORE_CASE,
        )
        var summe = 0.0
        val fremd = LinkedHashMap<String, Double>()
        for (m in muster.findAllSparsam(text)) {
            val v = parseZahl(m.groupValues[2]) ?: continue
            if (v !in 0.0..500.0) continue
            val w = m.groupValues[1].ifBlank { m.groupValues[3] }.uppercase()
            if (w.isBlank() || w == "EUR") summe += v else fremd[w] = (fremd[w] ?: 0.0) + v
        }
        return summe to fremd
    }

    private fun findeName(text: String, isin: String): String {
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

    internal fun parseZahl(raw: String): Double? {
        val s = raw.trim().replace(" ", "")
        if (s.isEmpty()) return null
        val norm = when {
            ',' in s && '.' in s -> s.replace(".", "").replace(',', '.')
            ',' in s -> s.replace(',', '.')
            // Nur Punkte in Dreiergruppen (1.000, 10.000, 1.234.567) sind Tausendertrenner, 0.5 und 12.25 bleiben Dezimalzahlen
            TAUSENDER_PUNKT.matches(s) -> s.replace(".", "")
            else -> s
        }
        return norm.toDoubleOrNull()
    }

    private val TAUSENDER_PUNKT = Regex("[0-9]{1,3}(\\.[0-9]{3})+")

    // Wandelt eine erkannte PDF-Abrechnung in eine Zeile fuer die bestehende Broker-Import-Vorschau um.
    // Kurs und Gebuehren in Fremdwaehrung werden mit den uebergebenen Kursen (Einheiten je Euro) in Euro gerechnet.
    // Fehlt der Kurs, bleiben die Betraege unveraendert, dann meldet fehlenderKurs die Zeile.
    fun zuZeile(a: Abrechnung, kurse: Map<String, Double> = emptyMap()): TradeRepublicImport.Zeile {
        val zeit = a.datum.atTime(12, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toEpochMilli()
        val istKauf = a.richtung == Richtung.KAUF
        val stueck = if (istKauf) a.stueck else -a.stueck
        val kursEuro = inEuro(a.kurs, a.waehrung, kurse) ?: a.kurs
        val bruttoEuro = a.brutto?.let { inEuro(it, a.waehrung, kurse) ?: it } ?: (a.stueck * kursEuro)
        val betrag = if (istKauf) -bruttoEuro else bruttoEuro
        val gebuehrEuro = a.gebuehr + a.gebuehrFremd.entries.sumOf { inEuro(it.value, it.key, kurse) ?: it.value }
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

    // Wahr, wenn Kurs oder Gebuehr in einer Waehrung stehen, fuer die kein Wechselkurs vorliegt.
    fun fehlenderKurs(a: Abrechnung, kurse: Map<String, Double>): Boolean =
        inEuro(a.kurs, a.waehrung, kurse) == null || a.gebuehrFremd.any { inEuro(it.value, it.key, kurse) == null }

    private fun inEuro(betrag: Double, waehrung: String, kurse: Map<String, Double>): Double? {
        if (waehrung.isBlank() || waehrung == "EUR") return betrag
        return ExchangeRates.rate(waehrung, kurse)?.let { betrag / it }
    }
}
