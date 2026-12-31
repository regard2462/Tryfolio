package app.tryfolio.engine

import app.tryfolio.i18n.ImportTexte
import app.tryfolio.market.EigeneImporte
import app.tryfolio.market.Transkripte
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

// Transcripts of own conference calls as TXT, Markdown or PDF. The text is split into speakers
// and paragraphs like the SEC filing (Transkripte.absaetze) and appears in the quarter sheet next to the SEC filing. The explainer assistant
// gets an excerpt as context (Erklaerer.transcriptContext).
object ImportTranskript {
    const val QUELLE = "eigen"
    const val MAX_TEXT = 400_000

    class Dokument(val symbol: String, val datum: String, val titel: String, val text: String)

    // Plain text from the file: PDF via ImportPdf (with fallback to the simple reader), Markdown without markup, otherwise text
    fun textFromBytes(name: String, daten: ByteArray): String {
        val ende = name.substringAfterLast('.', "").lowercase()
        val pdf = ende == "pdf" || (daten.size > 5 && String(daten, 0, 5, Charsets.ISO_8859_1) == "%PDF-")
        val roh = if (pdf) {
            ImportPdf.text(daten).ifBlank { BrokerPdfImport.extractPdfText(daten).takeIf { ImportPdf.isReadable(it) }.orEmpty() }
        } else KursDatei.decodeText(daten).replace("\r\n", "\n").replace('\r', '\n')
        val md = if (ende == "md" || ende == "markdown") stripMarkdown(roh) else roh
        return md.lines().joinToString("\n") { it.trimEnd() }.replace(Regex("\n{3,}"), "\n\n").trim().take(MAX_TEXT)
    }

    // Markdown without markup characters: headings, emphasis, links, quotes, list bullets, code fences
    internal fun stripMarkdown(s: String): String = s.lines().filterNot { it.trim().startsWith("```") }.joinToString("\n") { z ->
        var t = z.replace(Regex("^\\s{0,3}#{1,6}\\s*"), "").replace(Regex("^\\s*>\\s?"), "").replace(Regex("^\\s*[-*+]\\s+"), "")
        t = t.replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1").replace(Regex("(\\*\\*|__)(.+?)\\1"), "$2").replace(Regex("(?<![\\w*])[*_]([^*_\\n]+)[*_](?![\\w*])"), "$1").replace("`", "")
        if (Regex("^\\s*([-*_]\\s*){3,}$").matches(t)) "" else t
    }

    // Symbol from the file name: AAPL_2026-Q3.txt or aapl-call-20261120.pdf becomes AAPL
    fun symbolFromName(name: String): String {
        val s = ImportKern.tickerFromFileName(name, ersatz = false)
        return if (s.isNotEmpty() && s.any { it.isLetter() }) s else ""
    }

    // Date from file name, otherwise from the head of the text ("November 20, 2026", "2026-11-20", "20.11.2026"); JJJJ-MM-TT or empty
    fun findDate(name: String, text: String): String {
        val n = ImportFormate.fileNameFor(name)
        Regex("""(20\d{2})[-_.]?([01]\d)[-_.]?([0-3]\d)""").find(n)?.let { m ->
            KursDatei.daysSince1970(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())?.let { return ImportKern.dayText(it) }
        }
        val kopf = text.take(3000)
        Regex("""(20\d{2})-([01]\d)-([0-3]\d)""").find(kopf)?.let { m ->
            KursDatei.daysSince1970(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())?.let { return ImportKern.dayText(it) }
        }
        Regex("""\b([A-Z][a-z]{2,8})\.?\s+([0-3]?\d),?\s+(20\d{2})\b""").find(kopf)?.let { m ->
            KursDatei.epochDaysFromText("${m.groupValues[1]} ${m.groupValues[2]} ${m.groupValues[3]}", false)?.let { return ImportKern.dayText(it) }
        }
        Regex("""\b([0-3]?\d)\.([01]?\d)\.(20\d{2})\b""").find(kopf)?.let { m ->
            KursDatei.daysSince1970(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt())?.let { return ImportKern.dayText(it) }
        }
        return ""
    }

    // Line breaks in the middle of a paragraph (PDF, hard-wrapped text files) become spaces, the wrapping follows the sheet
    fun toTranscript(d: Dokument): Transkripte.Protokoll =
        Transkripte.Protokoll(d.datum, Transkripte.paragraphsOf(d.text).map { Transkripte.Absatz(it.sprecher, it.rolle, it.text.replace('\n', ' '), it.teil) }, QUELLE)

    // ------------------------------------------------------------ Storage form

    fun encodeText(d: Dokument): String = buildJsonObject { put("symbol", d.symbol); put("datum", d.datum); put("titel", d.titel); put("text", d.text) }.toString()

    fun decodeText(text: String): Dokument? = runCatching {
        val o: JsonObject = ImportKern.json.parseToJsonElement(text).jsonObject
        fun s(k: String) = (o[k] as? JsonPrimitive)?.content.orEmpty()
        Dokument(s("symbol"), s("datum"), s("titel"), s("text"))
    }.getOrNull()

    fun id(symbol: String, datum: String, titel: String) = "t-" + symbol + "-" + datum.ifBlank { ImportKern.norm(titel).take(30) }

    // Own transcripts of a symbol (also without exchange suffix), newest first
    fun forItem(symbol: String): List<Dokument> {
        val s = ImportKern.identifierOf(symbol)
        val basis = s.substringBefore('.')
        return EigeneImporte.entriesOfKind(EigeneImporte.Art.TRANSKRIPT)
            .filter { it.kennung == s || it.kennung == basis || it.kennung.substringBefore('.') == basis }
            .mapNotNull { e -> EigeneImporte.readFrom(e.art, e.id)?.let { decodeText(it) } }
            .sortedByDescending { it.datum }
    }

    // ------------------------------------------------------------ Session

    fun sessionOf(dateiname: String, daten: ByteArray): ImportFormate.Sitzung? {
        val text = textFromBytes(dateiname, daten)
        if (text.length < 40) return null
        return object : ImportFormate.Sitzung {
            override val format = ImportFormate.TRANSKRIPT
            var symbol = symbolFromName(dateiname)
            var datum = findDate(dateiname, text)
            var titel = ImportFormate.fileNameFor(dateiname).substringBeforeLast('.')
            override fun columnOf(feld: String, spalte: Int?) {}
            override fun parameter(id: String, wert: String) {
                when (id) {
                    "symbol" -> symbol = ImportKern.identifierOf(wert, 16)
                    "datum" -> datum = wert.trim().take(10)
                    else -> titel = wert.take(80)
                }
            }
            private fun isDateValid() = datum.isEmpty() || (Regex("""\d{4}-\d{2}-\d{2}""").matches(datum) && ImportKern.dayOf(datum) != null)
            override fun modelOf(): ImportFormate.Modell {
                val p = Transkripte.paragraphsOf(text)
                val sprecher = p.map { it.sprecher }.filter { it.isNotEmpty() }.distinct()
                val summe = ArrayList<String>()
                summe += ImportTexte.t("tr.absaetze", p.size.toString())
                summe += ImportTexte.t("tr.sprecher", sprecher.size.toString())
                summe += ImportTexte.t("tr.zeichen", text.length.toString())
                val fehler = if (isDateValid()) emptyList() else listOf(ImportKern.Fehler(0, "datum", datum))
                return ImportFormate.Modell(
                    ImportFormate.TRANSKRIPT, "", emptyList(), emptyList(),
                    listOf(ImportFormate.Param("symbol", symbol, true), ImportFormate.Param("datum", datum, false), ImportFormate.Param("titel", titel, false)),
                    emptyList(), text.lines().filter { it.isNotBlank() }.take(5).map { listOf(it) }, summe, fehler, fehler.size,
                    symbol.isNotEmpty() && isDateValid() && p.isNotEmpty(),
                )
            }
            override fun persist(): Int {
                if (symbol.isEmpty() || !isDateValid()) return 0
                val d = Dokument(symbol, datum, titel, text)
                val ok = EigeneImporte.persist(EigeneImporte.Art.TRANSKRIPT, id(symbol, datum, titel), titel.ifBlank { symbol }, symbol, 1, datum, encodeText(d))
                return if (ok) 1 else 0
            }
        }
    }
}
