package app.tryfolio.market

// Texte aus dem Jahresbericht der SEC (Form 10-K), im Wortlaut der Firma (Englisch): Beschreibung des Geschaeftsmodells
// (Item 1, erster Absatz), Erklaerung der Segmente, wichtigste Wettbewerber (Abschnitt Competition) und die Ueberschriftsaetze
// der Risikofaktoren (Item 1A, fett gesetzt am Anfang jedes Risikos). Der Bericht wird zu Zeilen mit Fettmarken umgewandelt,
// alles Weitere sind reine Funktionen ohne Netz. Fehlt ein Teil im Text, bleibt das Ergebnis dort leer, es entsteht nie ein Platzhalter.
object BerichtText {
    // Ergebnis je Firma: Form und Einreichungsdatum (JJJJ-MM-TT) des Berichts, dann die Teile
    class Firmentext(
        val form: String,
        val eingang: String,
        val geschaeft: List<String> = emptyList(),
        // Name des Segments laut Jahresbericht und der Satz, der es beschreibt
        val segmente: List<Pair<String, String>> = emptyList(),
        val risiken: List<String> = emptyList(),
        // Firmennamen aus dem Abschnitt Competition, nur wenn sie sicher erkennbar sind; sonst ein Satz im Wortlaut
        val wettbewerber: List<String> = emptyList(),
        val wettbewerbSatz: String = "",
    ) {
        val leer: Boolean get() = geschaeft.isEmpty() && segmente.isEmpty() && risiken.isEmpty() && wettbewerber.isEmpty() && wettbewerbSatz.isEmpty()
    }

    // ------------------------------------------------------------ Lesen des Berichts aus dem Strom

    // Harte Obergrenze (entpackt) und Strecke, die nach dem Beginn von "Item 1A. Risk Factors" noch gelesen wird
    const val MAX_BERICHT_BYTES = 6_000_000L
    const val NACH_RISIKO_BYTES = 800_000
    private const val PRUEFSCHRITT = 192 * 1024

    // Liest das Hauptdokument, bis hinter dem Beginn der Risikofaktoren genug da ist oder die Grenze erreicht ist. Geprueft wird nur
    // das jeweils neue Stueck, nie der ganze Puffer. Der Rest des Stroms wird nicht abgenommen.
    fun lesenBericht(ein: java.io.InputStream, max: Long = MAX_BERICHT_BYTES, nachRisiko: Int = NACH_RISIKO_BYTES): String {
        var buf = ByteArray(1 shl 20)
        var len = 0
        val puffer = ByteArray(16_384)
        var ende = max
        var naechste = PRUEFSCHRITT
        var gefunden = false
        while (len < ende) {
            val n = ein.read(puffer, 0, minOf(puffer.size.toLong(), ende - len).toInt())
            if (n < 0) break
            if (len + n > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, len + n))
            puffer.copyInto(buf, len, 0, n)
            len += n
            if (!gefunden && len >= naechste) {
                naechste = len + PRUEFSCHRITT
                val von = maxOf(0, len - PRUEFSCHRITT - 8_192)
                val fenster = app.tryfolio.engine.Rohstoffprofil.klartext(buf.decodeToString(von, len))
                val beginn = app.tryfolio.engine.Rohstoffprofil.risikoBeginn(fenster)
                // Ein Treffer ganz am Ende des Fensters (etwa im Inhaltsverzeichnis) zaehlt erst, wenn Text dahinter steht
                if (beginn >= 0 && fenster.length - beginn > 600) {
                    gefunden = true
                    ende = minOf(max, len.toLong() + nachRisiko)
                }
            }
        }
        return buf.decodeToString(0, len)
    }

    // ------------------------------------------------------------ HTML zu Zeilen mit Fettmarken

    private const val FETT_AN = '\u0001'
    private const val FETT_AUS = '\u0002'
    private val LEERE_TAGS = setOf("br", "hr", "img", "meta", "link", "input", "col", "area", "base", "wbr")
    private val BLOCK = setOf("p", "div", "tr", "li", "h1", "h2", "h3", "h4", "h5", "h6", "table", "ul", "ol", "br", "hr", "section", "article", "center", "blockquote", "body")
    private val VERWERFEN = setOf("ix:header", "script", "style", "head")
    private val RAUM = Regex("[ \t]+")
    private val FETT_STIL = Regex("(?i)font-weight\\s*:\\s*(bold|[6-9]00)")
    private val ENTITAETEN = mapOf(
        "amp" to '&', "lt" to '<', "gt" to '>', "quot" to '"', "apos" to '\'', "nbsp" to ' ', "ensp" to ' ', "emsp" to ' ', "thinsp" to ' ',
        "ndash" to '-', "mdash" to '-', "rsquo" to '\'', "lsquo" to '\'', "ldquo" to '"', "rdquo" to '"', "bull" to '•', "reg" to '®', "trade" to '™',
    )

    private fun zeichen(c: Char): Char = when (c) {
        ' ', ' ', ' ', ' ', ' ', ' ', '​' -> ' '
        '‘', '’' -> '\''
        '“', '”' -> '"'
        '–', '—', '−', '�' -> '-'
        else -> c
    }

    // Eine Zeile je Block; Fettes steht zwischen FETT_AN und FETT_AUS, Zeilenumbrueche im Quelltext zaehlen nicht
    internal fun zeilen(html: String): List<String> {
        class Offen(val name: String, val fett: Boolean)
        val n = html.length
        val aus = StringBuilder(minOf(n, 4_000_000) / 3 + 16)
        val stapel = ArrayList<Offen>()
        var fettTiefe = 0
        var markeOffen = false
        var skip: String? = null

        fun leer() { if (aus.isNotEmpty() && aus[aus.length - 1] != ' ' && aus[aus.length - 1] != '\n') aus.append(' ') }
        fun zeileEnde() {
            if (markeOffen) { aus.append(FETT_AUS); markeOffen = false }
            while (aus.isNotEmpty() && aus[aus.length - 1] == ' ') aus.setLength(aus.length - 1)
            if (aus.isNotEmpty() && aus[aus.length - 1] != '\n') aus.append('\n')
        }
        fun text(c0: Char) {
            val c = zeichen(c0)
            if (c == '\n' || c == '\r' || c.isWhitespace()) { leer(); return }
            if (c < ' ') return
            if (fettTiefe > 0 && !markeOffen) { aus.append(FETT_AN); markeOffen = true }
            else if (fettTiefe == 0 && markeOffen) { aus.append(FETT_AUS); markeOffen = false }
            aus.append(c)
        }
        fun tag(inhalt: String) {
            if (inhalt.isEmpty()) return
            val c0 = inhalt[0]
            if (c0 == '!' || c0 == '?') return
            val zu = c0 == '/'
            val p = if (zu) 1 else 0
            var q = p
            while (q < inhalt.length && !inhalt[q].isWhitespace() && inhalt[q] != '/') q++
            val name = inhalt.substring(p, q).lowercase()
            val selbst = inhalt.endsWith("/")
            val sk = skip
            if (sk != null) { if (zu && name == sk) skip = null; return }
            if (!zu && name in VERWERFEN && !selbst) { skip = name; return }
            if (zu) {
                val i = stapel.indexOfLast { it.name == name }
                if (i >= 0) while (stapel.size > i) { if (stapel.removeAt(stapel.size - 1).fett) fettTiefe-- }
                if (fettTiefe <= 0) { fettTiefe = 0; if (markeOffen) { aus.append(FETT_AUS); markeOffen = false } }
                if (name in BLOCK) zeileEnde() else if (name == "td" || name == "th") leer()
            } else {
                if (name in BLOCK) zeileEnde()
                if (name in LEERE_TAGS || selbst) return
                val fett = name == "b" || name == "strong" || (inhalt.contains("font-weight") && FETT_STIL.containsMatchIn(inhalt))
                stapel += Offen(name, fett)
                if (fett) fettTiefe++
            }
        }

        var i = 0
        while (i < n) {
            val c = html[i]
            if (c == '<') {
                var j = i + 1
                var anf = ' '
                while (j < n) {
                    val d = html[j]
                    if (anf != ' ') { if (d == anf) anf = ' ' } else if (d == '"' || d == '\'') anf = d else if (d == '>') break
                    j++
                }
                if (j >= n) break
                tag(html.substring(i + 1, j))
                i = j + 1
                continue
            }
            if (skip != null) {
                val k = html.indexOf('<', i)
                i = if (k < 0) n else k
                continue
            }
            if (c == '&') {
                val k = html.indexOf(';', i + 1)
                if (k in (i + 2)..(i + 10)) {
                    val e = html.substring(i + 1, k)
                    val z: Char? = if (e[0] == '#') {
                        val num = if (e.length > 1 && (e[1] == 'x' || e[1] == 'X')) e.substring(2).toIntOrNull(16) else e.substring(1).toIntOrNull()
                        num?.takeIf { it in 1..0xFFFF }?.toChar()
                    } else ENTITAETEN[e.lowercase()]
                    if (z != null) { text(z); i = k + 1; continue }
                }
            }
            text(c)
            i++
        }
        zeileEnde()
        return aus.toString().split('\n').map { it.replace(RAUM, " ").trim() }.filter { z -> z.any { it != FETT_AN && it != FETT_AUS && !it.isWhitespace() } }
    }

    // Eine Zeile mit und ohne Fettmarken
    internal class Z(val roh: String) {
        val klar: String = roh.filter { it != FETT_AN && it != FETT_AUS }.trim()
    }

    // ------------------------------------------------------------ Abschnitte (Items)

    private val KOPF = Regex("^item\\s*(\\d{1,2}[a-c]?)\\s*[.:]?\\s*(.*)$", RegexOption.IGNORE_CASE)

    // Nummer des Items, wenn die Zeile eine Ueberschrift ist (nicht das Inhaltsverzeichnis mit Seitenzahl, nicht ein Verweis im Text)
    private fun kopfNr(z: Z, naechste: Z?): String? {
        val m = KOPF.find(z.klar) ?: return null
        val rest = m.groupValues[2].trim().trimStart('-', ':', '.', ' ').trim()
        if (rest.length > 90 || rest.contains(". ")) return null
        if (rest.isNotEmpty() && rest.last().isDigit()) return null
        if (rest.isEmpty() && (naechste == null || naechste.klar.length > 60)) return null
        return m.groupValues[1].lowercase()
    }

    private class Kopf(val idx: Int, val nr: String)

    private fun koepfe(z: List<Z>): List<Kopf> = z.indices.mapNotNull { i -> kopfNr(z[i], z.getOrNull(i + 1))?.let { Kopf(i, it) } }

    // Zeilen eines Items: von der Ueberschrift bis zur naechsten Ueberschrift eines anderen Items; bei mehreren Treffern (Inhalts-
    // verzeichnis, Verweise) zaehlt der laengste Abschnitt. Unter 1500 Zeichen ist es keiner.
    private fun bereich(z: List<Z>, koepfe: List<Kopf>, nr: String): IntRange? {
        var beste: IntRange? = null
        var laenge = 0
        for ((k, h) in koepfe.withIndex()) {
            if (h.nr != nr) continue
            val ende = koepfe.drop(k + 1).firstOrNull { it.nr != nr }?.idx ?: z.size
            val von = h.idx + 1
            val l = (von until ende).sumOf { z[it].klar.length }
            if (l > laenge) { beste = von until ende; laenge = l }
        }
        return beste?.takeIf { laenge > 1_500 }
    }

    // ------------------------------------------------------------ Saetze

    private val ABKUERZUNG = Regex("(?:\\b(?:Inc|Corp|Co|Ltd|Mr|Mrs|Ms|Dr|St|No|vs|etc|Jr|Sr)|\\bU\\.S|\\be\\.g|\\bi\\.e|\\bU\\.K|\\bp\\.m|\\ba\\.m)\\.$")
    private val SATZENDE = Regex("(?<=[.!?])\\s+(?=[\"'(]?[\\p{Lu}\\d])")

    // Saetze eines Absatzes; ein Punkt hinter einer Abkuerzung (Inc., U.S.) beendet keinen Satz
    internal fun saetze(text: String): List<String> {
        val aus = ArrayList<String>()
        for (t in text.split(SATZENDE)) {
            if (aus.isNotEmpty() && ABKUERZUNG.containsMatchIn(aus.last())) aus[aus.size - 1] = aus.last() + " " + t else aus += t
        }
        return aus.map { it.trim() }.filter { it.isNotEmpty() }
    }

    // ------------------------------------------------------------ Geschaeftsmodell

    private val VORBEHALT = Regex(
        "(?i)forward-looking|this annual report|this report|annual report on form|all references to|unless the context|table of contents|" +
            "except for historical|as used in this|\"we,\"|\"us,\"|\"our\" refer|fiscal year (?:20|19)\\d\\d (?:is|was|ended)|safe harbor|incorporated by reference",
    )

    // Die ersten Saetze des ersten beschreibenden Absatzes von Item 1 (hoechstens drei, hoechstens etwa 650 Zeichen, nur ganze Saetze)
    internal fun geschaeftsmodell(z: List<Z>, bereich: IntRange): List<String> {
        for (i in bereich) {
            val l = z[i].klar
            if (l.length < 150 || l.length > 5_000) continue
            if (l.first() == '•' || VORBEHALT.containsMatchIn(l.take(200))) continue
            val s = saetze(l)
            if (s.isEmpty() || s[0].length > 600 || s[0].length < 40) continue
            val aus = ArrayList<String>()
            var summe = 0
            for (x in s) {
                if (aus.size >= 3 || (aus.isNotEmpty() && summe + x.length > 650)) break
                aus += x
                summe += x.length
            }
            return aus
        }
        return emptyList()
    }

    // ------------------------------------------------------------ Segmente

    private fun segmentMuster(name: String): Regex? {
        val w = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (w.isEmpty() || w.joinToString(" ").length < 3) return null
        val teile = w.joinToString("\\s+") { if (it.equals("and", true) || it == "&") "(?:and|&)" else Regex.escape(it) }
        return Regex(
            "(?i)\\b$teile\\b(?:\\s+(?:reportable\\s+|operating\\s+)?(?:segment|business))?\\s+" +
                "(?:includes?|comprises?|consists?\\s+of|encompasses|offers|provides|is\\s+comprised\\s+of|is\\s+composed\\s+of|represents|contains)\\b",
        )
    }

    // Der Satz in Item 1, der das Segment beschreibt ("Our X segment includes ..."), je Name aus der Segmentangabe des Berichts
    internal fun segmentBeschreibungen(z: List<Z>, bereich: IntRange, namen: List<String>): List<Pair<String, String>> {
        val aus = ArrayList<Pair<String, String>>()
        for (name in namen.distinct().take(8)) {
            val re = segmentMuster(name) ?: continue
            for (i in bereich) {
                val l = z[i].klar
                val m = re.find(l) ?: continue
                val s = saetze(l).firstOrNull { it.contains(m.value) } ?: continue
                if (s.length in 40..420) { aus += name to s; break }
            }
        }
        return aus
    }

    // ------------------------------------------------------------ Risiken

    private val RISIKO_SCHLUESSEL = Regex("(?i)export|suppl|customer|competi|regulat|tariff|sanction|manufactur|foundr|concentrat|depend|cyber|litigation")

    // Text, der die Zeile in Fett beginnt (Fettlaeufe mit nur Leerraum dazwischen zusammen); null, wenn die Zeile nicht fett beginnt
    private fun fettAnfang(roh: String): String? {
        val s = roh.trimStart()
        if (s.isEmpty() || s[0] != FETT_AN) return null
        val sb = StringBuilder()
        var an = false
        loop@ for (c in s) {
            when {
                c == FETT_AN -> an = true
                c == FETT_AUS -> an = false
                an -> sb.append(c)
                c.isWhitespace() -> sb.append(' ')
                else -> break@loop
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private val RISIKO_KEIN_TITEL = Regex("(?i)^(item\\s*1a|risks? (related|relating) to|risk factors|summary of)")

    // Alle Ueberschriftsaetze der Risiken in der Reihenfolge des Berichts (fett am Zeilenanfang, Satz mit Punkt am Ende)
    internal fun risikoUeberschriften(z: List<Z>, bereich: IntRange): List<String> {
        val aus = ArrayList<String>()
        for (i in bereich) {
            val t = fettAnfang(z[i].roh) ?: continue
            if (t.length !in 40..380 || !(t.endsWith(".") || t.endsWith(".\"")) || !t[0].isUpperCase()) continue
            if (t.split(' ').size < 6 || RISIKO_KEIN_TITEL.containsMatchIn(t)) continue
            if (t !in aus) aus += t
        }
        return aus
    }

    // Drei bis fuenf Punkte: bevorzugt die mit Schluesselwoerten (Export, Lieferkette, Kunden, Wettbewerb, Regulierung), sonst die ersten;
    // in der Reihenfolge des Berichts. Weniger als zwei Ueberschriften ergeben nichts.
    internal fun risiken(z: List<Z>, bereich: IntRange): List<String> {
        val alle = risikoUeberschriften(z, bereich)
        if (alle.size < 2) return emptyList()
        val wahl = alle.filter { RISIKO_SCHLUESSEL.containsMatchIn(it) }.take(5).toMutableList()
        for (t in alle) { if (wahl.size >= 3) break; if (t !in wahl) wahl += t }
        return alle.filter { it in wahl }
    }

    // ------------------------------------------------------------ Wettbewerb

    private val WETTBEWERB_KOPF = Regex("(?i)^competition(?: and [a-z ]{3,30})?$")
    private val AUFZAEHLUNG = Regex("(?i)\\b(?:such as|including|includes?|like|e\\.g\\.,?)[:\\s]+")
    private val NAME = Regex("^\\p{Lu}[\\p{L}\\p{N}&'.\\-]*(?: \\p{Lu}[\\p{L}\\p{N}&'.\\-]*){0,3}$")
    private const val RECHTSFORM = "Inc|Incorporated|Corp|Corporation|Co|Company|Ltd|Limited|LLC|plc|PLC"
    // Rechtsform mitten in der Aufzaehlung ("Foo, Inc., Bar Corp., and Baz") faellt weg, damit ihr Punkt die Liste nicht beendet; am Ende eines Eintrags ebenso
    private val RECHTSFORM_MITTEN = Regex(",?\\s+(?:$RECHTSFORM)\\b\\.?(?=\\s*,|\\s+and\\b|\\s+or\\b)")
    private val RECHTSFORM_ENDE = Regex("\\s+(?:$RECHTSFORM)\\.?$")
    private val GENERISCH = setOf(
        "the", "our", "we", "in", "as", "some", "many", "other", "others", "these", "those", "this", "that", "their", "certain", "it", "if", "for",
        "with", "and", "or", "but", "a", "an", "all", "any", "both", "such", "several", "various", "new", "existing", "large", "small",
    )

    private fun istName(t: String): Boolean = NAME.matches(t) && t.substringBefore(' ').lowercase().trim('.', ',') !in GENERISCH

    // Ergebnis der Namenssuche: auffaellig, wenn ein Eintrag gross beginnt, aber kein Name sein kann (zu lang, Sonderzeichen); dann gilt der Satz im Wortlaut
    internal class Namen(val namen: List<String>, val auffaellig: Boolean)

    // Firmennamen aus Aufzaehlungen in Saetzen, die von Wettbewerb sprechen ("such as AMD, Broadcom, Intel, and Qualcomm"). Eine Aufzaehlung zaehlt
    // nur mit mindestens zwei Namen, sie endet am ersten Eintrag, der kein Name ist (klein geschrieben: "other firms").
    internal fun wettbewerber(text: String): Namen {
        val namen = LinkedHashSet<String>()
        var auffaellig = false
        for (satz in saetze(text)) {
            if (!satz.contains("compet", ignoreCase = true)) continue
            for (m in AUFZAEHLUNG.findAll(satz)) {
                // Jedes Stichwort fuer sich (ein "includes" davor darf ein spaeteres "such as" nicht verschlucken); die Aufzaehlung endet am Satzzeichen
                val rest = RECHTSFORM_MITTEN.replace(satz.substring(m.range.last + 1, minOf(satz.length, m.range.last + 262)), "")
                val ende = rest.indexOfFirst { it == '.' || it == ';' || it == ':' || it == '(' || it == ')' }
                val liste = if (ende >= 0) rest.substring(0, ende) else rest
                val teile = liste.split(Regex(",\\s*(?:and\\s+|or\\s+)?|\\s+and\\s+|\\s+or\\s+")).map { RECHTSFORM_ENDE.replace(it.trim().trim(','), "") }.filter { it.isNotEmpty() }
                val ok = ArrayList<String>()
                for (t in teile) {
                    if (istName(t)) ok += t
                    else { if (t[0].isUpperCase()) auffaellig = true; break }
                }
                if (ok.size >= 2) namen += ok
            }
        }
        return Namen(namen.take(8), auffaellig)
    }

    // Namen der Wettbewerber, sonst der erste Satz mit "compet" im Wortlaut (40 bis 320 Zeichen)
    internal fun wettbewerb(z: List<Z>, bereich: IntRange): Pair<List<String>, String> {
        var start = -1
        for (i in bereich) {
            if (WETTBEWERB_KOPF.matches(z[i].klar) && (z.getOrNull(i + 1)?.klar?.length ?: 0) >= 60) { start = i; break }
        }
        if (start < 0) return emptyList<String>() to ""
        val sb = StringBuilder()
        for (i in start + 1..bereich.last) {
            val l = z[i].klar
            val kopfartig = l.length <= 50 && l.last() !in ".:;," && l[0] != '•' && l[0].isUpperCase() && (z.getOrNull(i + 1)?.klar?.length ?: 0) >= 60
            if (kopfartig && sb.length > 100) break
            sb.append(l).append(' ')
            if (sb.length > 6_000) break
        }
        val text = sb.toString()
        val n = wettbewerber(text)
        if (n.namen.size >= 2 && !n.auffaellig) return n.namen to ""
        val satz = saetze(text).firstOrNull { it.contains("compet", ignoreCase = true) && it.length in 40..320 }.orEmpty()
        return emptyList<String>() to satz
    }

    // ------------------------------------------------------------ Risikofaktoren fuer den Vergleich mit dem Vorjahr

    // Alle Ueberschriftsaetze der Risiken (Item 1A) in der Reihenfolge des Berichts. vollstaendig: der Abschnitt endet vor der
    // naechsten Ueberschrift (Item 1B oder 2); sonst war der Text vorher zu Ende (abgeschnitten) und die Liste ist unvollstaendig.
    class Risikoliste(val ueberschriften: List<String>, val vollstaendig: Boolean)

    fun risikoliste(html: String): Risikoliste? {
        val z = zeilen(html).map { Z(it) }
        val b = bereich(z, koepfe(z), "1a") ?: return null
        return Risikoliste(risikoUeberschriften(z, b), b.last + 1 < z.size)
    }

    // ------------------------------------------------------------ Alles

    // Auszug aus dem Hauptdokument eines 10-K (HTML); null bei anderen Formen (20-F und 40-F haben andere Abschnitte) oder ohne Treffer.
    // segmentNamen: Namen der Segmente aus der XBRL-Auswertung desselben Berichts.
    fun auszug(html: String, form: String, eingang: String, segmentNamen: List<String> = emptyList()): Firmentext? {
        if (!form.startsWith("10-K")) return null
        val z = zeilen(html).map { Z(it) }
        val kopf = koepfe(z)
        val i1 = bereich(z, kopf, "1")
        val i1a = bereich(z, kopf, "1a")
        val wb = i1?.let { wettbewerb(z, it) } ?: (emptyList<String>() to "")
        val f = Firmentext(
            form = form, eingang = eingang,
            geschaeft = i1?.let { geschaeftsmodell(z, it) }.orEmpty(),
            segmente = i1?.let { segmentBeschreibungen(z, it, segmentNamen) }.orEmpty(),
            risiken = i1a?.let { risiken(z, it) }.orEmpty(),
            wettbewerber = wb.first, wettbewerbSatz = wb.second,
        )
        return f.takeIf { !it.leer }
    }
}
