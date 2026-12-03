package app.tryfolio.engine

import app.tryfolio.i18n.ImportTexte
import app.tryfolio.market.EigeneImporte
import app.tryfolio.market.Transkripte
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

// Transkripte eigener Telefonkonferenzen als TXT, Markdown oder PDF. Der Text wird wie das SEC-Protokoll in Sprecher
// und Absaetze gegliedert (Transkripte.absaetze) und erscheint im Quartalsblatt neben dem Protokoll der SEC. Der Erklaer-Assistent
// bekommt einen Auszug als Kontext (Erklaerer.kontextTranskript).
object ImportTranskript {
    const val QUELLE = "eigen"
    const val MAX_TEXT = 400_000

    class Dokument(val symbol: String, val datum: String, val titel: String, val text: String)

    // Klartext aus der Datei: PDF ueber ImportPdf (mit Rueckfall auf den einfachen Leser), Markdown ohne Auszeichnung, sonst Text
    fun textAus(name: String, daten: ByteArray): String {
        val ende = name.substringAfterLast('.', "").lowercase()
        val pdf = ende == "pdf" || (daten.size > 5 && String(daten, 0, 5, Charsets.ISO_8859_1) == "%PDF-")
        val roh = if (pdf) {
            ImportPdf.text(daten).ifBlank { BrokerPdfImport.extrahiereText(daten).takeIf { ImportPdf.lesbar(it) }.orEmpty() }
        } else KursDatei.dekodieren(daten).replace("\r\n", "\n").replace('\r', '\n')
        val md = if (ende == "md" || ende == "markdown") markdownOhne(roh) else roh
        return md.lines().joinToString("\n") { it.trimEnd() }.replace(Regex("\n{3,}"), "\n\n").trim().take(MAX_TEXT)
    }

    // Markdown ohne Zeichen der Auszeichnung: Ueberschriften, Hervorhebung, Links, Zitate, Listenpunkte, Codezaeune
    internal fun markdownOhne(s: String): String = s.lines().filterNot { it.trim().startsWith("```") }.joinToString("\n") { z ->
        var t = z.replace(Regex("^\\s{0,3}#{1,6}\\s*"), "").replace(Regex("^\\s*>\\s?"), "").replace(Regex("^\\s*[-*+]\\s+"), "")
        t = t.replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1").replace(Regex("(\\*\\*|__)(.+?)\\1"), "$2").replace(Regex("(?<![\\w*])[*_]([^*_\\n]+)[*_](?![\\w*])"), "$1").replace("`", "")
        if (Regex("^\\s*([-*_]\\s*){3,}$").matches(t)) "" else t
    }

    // Kuerzel aus dem Dateinamen: AAPL_2026-Q3.txt oder aapl-call-20261120.pdf wird AAPL
    fun symbolAusName(name: String): String {
        val s = ImportKern.kuerzelAusName(name, ersatz = false)
        return if (s.isNotEmpty() && s.any { it.isLetter() }) s else ""
    }

    // Datum aus Dateiname, sonst aus dem Kopf des Textes ("November 20, 2026", "2026-11-20", "20.11.2026"); JJJJ-MM-TT oder leer
    fun datumFinden(name: String, text: String): String {
        val n = ImportFormate.dateiname(name)
        Regex("""(20\d{2})[-_.]?([01]\d)[-_.]?([0-3]\d)""").find(n)?.let { m ->
            KursDatei.tageSeit1970(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())?.let { return ImportKern.tagText(it) }
        }
        val kopf = text.take(3000)
        Regex("""(20\d{2})-([01]\d)-([0-3]\d)""").find(kopf)?.let { m ->
            KursDatei.tageSeit1970(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())?.let { return ImportKern.tagText(it) }
        }
        Regex("""\b([A-Z][a-z]{2,8})\.?\s+([0-3]?\d),?\s+(20\d{2})\b""").find(kopf)?.let { m ->
            KursDatei.datumTage("${m.groupValues[1]} ${m.groupValues[2]} ${m.groupValues[3]}", false)?.let { return ImportKern.tagText(it) }
        }
        Regex("""\b([0-3]?\d)\.([01]?\d)\.(20\d{2})\b""").find(kopf)?.let { m ->
            KursDatei.tageSeit1970(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt())?.let { return ImportKern.tagText(it) }
        }
        return ""
    }

    // Zeilenumbrueche mitten im Absatz (PDF, hart umbrochene Textdateien) werden zu Leerzeichen, der Umbruch richtet sich nach dem Blatt
    fun protokoll(d: Dokument): Transkripte.Protokoll =
        Transkripte.Protokoll(d.datum, Transkripte.absaetze(d.text).map { Transkripte.Absatz(it.sprecher, it.rolle, it.text.replace('\n', ' '), it.teil) }, QUELLE)

    // ------------------------------------------------------------ Speicherform

    fun kodieren(d: Dokument): String = buildJsonObject { put("symbol", d.symbol); put("datum", d.datum); put("titel", d.titel); put("text", d.text) }.toString()

    fun dekodieren(text: String): Dokument? = runCatching {
        val o: JsonObject = ImportKern.json.parseToJsonElement(text).jsonObject
        fun s(k: String) = (o[k] as? JsonPrimitive)?.content.orEmpty()
        Dokument(s("symbol"), s("datum"), s("titel"), s("text"))
    }.getOrNull()

    fun id(symbol: String, datum: String, titel: String) = "t-" + symbol + "-" + datum.ifBlank { ImportKern.norm(titel).take(30) }

    // Eigene Transkripte eines Symbols (auch ohne Boersenendung), neueste zuerst
    fun fuer(symbol: String): List<Dokument> {
        val s = ImportKern.kennung(symbol)
        val basis = s.substringBefore('.')
        return EigeneImporte.eintraegeDer(EigeneImporte.Art.TRANSKRIPT)
            .filter { it.kennung == s || it.kennung == basis || it.kennung.substringBefore('.') == basis }
            .mapNotNull { e -> EigeneImporte.lesen(e.art, e.id)?.let { dekodieren(it) } }
            .sortedByDescending { it.datum }
    }

    // ------------------------------------------------------------ Sitzung

    fun sitzung(dateiname: String, daten: ByteArray): ImportFormate.Sitzung? {
        val text = textAus(dateiname, daten)
        if (text.length < 40) return null
        return object : ImportFormate.Sitzung {
            override val format = ImportFormate.TRANSKRIPT
            var symbol = symbolAusName(dateiname)
            var datum = datumFinden(dateiname, text)
            var titel = ImportFormate.dateiname(dateiname).substringBeforeLast('.')
            override fun spalte(feld: String, spalte: Int?) {}
            override fun parameter(id: String, wert: String) {
                when (id) {
                    "symbol" -> symbol = ImportKern.kennung(wert, 16)
                    "datum" -> datum = wert.trim().take(10)
                    else -> titel = wert.take(80)
                }
            }
            private fun datumOk() = datum.isEmpty() || (Regex("""\d{4}-\d{2}-\d{2}""").matches(datum) && ImportKern.tag(datum) != null)
            override fun modell(): ImportFormate.Modell {
                val p = Transkripte.absaetze(text)
                val sprecher = p.map { it.sprecher }.filter { it.isNotEmpty() }.distinct()
                val summe = ArrayList<String>()
                summe += ImportTexte.t("tr.absaetze", p.size.toString())
                summe += ImportTexte.t("tr.sprecher", sprecher.size.toString())
                summe += ImportTexte.t("tr.zeichen", text.length.toString())
                val fehler = if (datumOk()) emptyList() else listOf(ImportKern.Fehler(0, "datum", datum))
                return ImportFormate.Modell(
                    ImportFormate.TRANSKRIPT, "", emptyList(), emptyList(),
                    listOf(ImportFormate.Param("symbol", symbol, true), ImportFormate.Param("datum", datum, false), ImportFormate.Param("titel", titel, false)),
                    emptyList(), text.lines().filter { it.isNotBlank() }.take(5).map { listOf(it) }, summe, fehler, fehler.size,
                    symbol.isNotEmpty() && datumOk() && p.isNotEmpty(),
                )
            }
            override fun speichern(): Int {
                if (symbol.isEmpty() || !datumOk()) return 0
                val d = Dokument(symbol, datum, titel, text)
                val ok = EigeneImporte.speichern(EigeneImporte.Art.TRANSKRIPT, id(symbol, datum, titel), titel.ifBlank { symbol }, symbol, 1, datum, kodieren(d))
                return if (ok) 1 else 0
            }
        }
    }
}
