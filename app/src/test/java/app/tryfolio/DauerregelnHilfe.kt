package app.tryfolio

import org.junit.Assert.fail
import java.io.File

// Gemeinsame Bausteine der Dauerregel-Tests. Die Tests lesen den Quelltext, rechnen nichts und brauchen keine App-Klassen,
// damit sie auch im Desktop-Modul laufen. Sie vergleichen gegen die Basisliste dauerregeln-basis.txt in den Testressourcen:
// Je Regel und Datei steht dort die Zahl der heute bekannten Verstoesse. Mehr als dort steht ist ein neuer Verstoss und
// macht den Test rot. Weniger ist erlaubt, die Basisliste darf dann verkleinert werden.
// Zeilenformat der Basisliste: Regel, Datei relativ zu app/tryfolio, Anzahl, getrennt durch je ein Leerzeichen.
internal object DauerregelnHilfe {

    class Literal(val datei: String, val zeile: Int, val text: String, val codeZeile: String)

    class Lex(val literale: List<Literal>, val code: String, val zeilenNr: IntArray)

    class Quelle(val datei: String, val inhalt: String, val lex: Lex)

    fun quellen(): File =
        listOf("src/main/java/app/tryfolio", "../app/src/main/java/app/tryfolio").map { File(it) }.first { it.isDirectory }

    fun assets(): File =
        listOf("src/main/assets", "../app/src/main/assets").map { File(it) }.first { it.isDirectory }

    fun ressourcen(): File =
        listOf("src/main/res", "../app/src/main/res").map { File(it) }.first { it.isDirectory }

    fun projektWurzel(): File =
        listOf("..", ".").map { File(it) }.first { File(it, "app/src/main").isDirectory || File(it, "src/main").isDirectory }

    // ---------------------------------------------------------------- Zerlegung des Quelltextes

    private fun zeilenNummern(q: String): IntArray {
        val nr = IntArray(q.length + 1)
        var z = 1
        for (i in q.indices) {
            nr[i] = z
            if (q[i] == '\n') z++
        }
        nr[q.length] = z
        return nr
    }

    // q[i] ist das einleitende Anfuehrungszeichen eines normalen Literals. Rueckgabe: Index hinter dem schliessenden.
    // Vorlagen mit ${...} werden als \u0000 in den Text uebernommen.
    private fun liesString(q: String, i: Int, sb: StringBuilder?): Int {
        var j = i + 1
        val n = q.length
        while (j < n) {
            val d = q[j]
            when {
                d == '\\' -> { sb?.append(q, j, minOf(j + 2, n)); j += 2 }
                d == '$' && j + 1 < n && q[j + 1] == '{' -> { j = ueberspringeVorlage(q, j + 2); sb?.append('\u0000') }
                d == '"' -> return j + 1
                d == '\n' -> return j
                else -> { sb?.append(d); j++ }
            }
        }
        return n
    }

    // k steht hinter "${". Rueckgabe: Index hinter der passenden schliessenden Klammer.
    private fun ueberspringeVorlage(q: String, k0: Int): Int {
        var k = k0
        var tiefe = 1
        val n = q.length
        while (k < n) {
            val c = q[k]
            when {
                c == '{' -> { tiefe++; k++ }
                c == '}' -> { tiefe--; k++; if (tiefe == 0) return k }
                q.startsWith("\"\"\"", k) -> { val e = q.indexOf("\"\"\"", k + 3); k = if (e < 0) n else e + 3 }
                c == '"' -> k = liesString(q, k, null)
                c == '\'' -> k = ueberspringeZeichen(q, k)
                else -> k++
            }
        }
        return n
    }

    private fun ueberspringeZeichen(q: String, i: Int): Int {
        var j = i + 1
        val n = q.length
        while (j < n && q[j] != '\'' && q[j] != '\n') j += if (q[j] == '\\') 2 else 1
        return minOf(j + 1, n)
    }

    private val unicodeEscape = Regex("\\\\u([0-9a-fA-F]{4})")

    fun entschluessele(s: String): String =
        unicodeEscape.replace(s) { it.groupValues[1].toInt(16).toChar().toString() }

    // Liefert die String-Literale (ohne Kommentare) und den Code mit geleerten Kommentaren und Literalen.
    fun lex(q: String, datei: String): Lex {
        val code = q.toCharArray()
        fun leere(von: Int, bis: Int) {
            for (k in von until minOf(bis, code.size)) if (code[k] != '\n') code[k] = ' '
        }
        val nr = zeilenNummern(q)
        val zeilen = q.split('\n')
        val out = ArrayList<Literal>()
        val n = q.length
        var i = 0
        while (i < n) {
            val c = q[i]
            when {
                q.startsWith("//", i) -> { val j = q.indexOf('\n', i); val e = if (j < 0) n else j; leere(i, e); i = e }
                q.startsWith("/*", i) -> { val j = q.indexOf("*/", i + 2); val e = if (j < 0) n else j + 2; leere(i, e); i = e }
                q.startsWith("\"\"\"", i) -> {
                    val j = q.indexOf("\"\"\"", i + 3)
                    val e = if (j < 0) n else j
                    val z = nr[i]
                    out += Literal(datei, z, entschluessele(q.substring(i + 3, e)), zeilen.getOrElse(z - 1) { "" })
                    leere(i + 3, e)
                    i = minOf(e + 3, n)
                }
                c == '"' -> {
                    val sb = StringBuilder()
                    val e = liesString(q, i, sb)
                    val z = nr[i]
                    out += Literal(datei, z, entschluessele(sb.toString()), zeilen.getOrElse(z - 1) { "" })
                    leere(i + 1, e - 1)
                    i = e
                }
                c == '\'' -> { val e = ueberspringeZeichen(q, i); leere(i + 1, e - 1); i = e }
                else -> i++
            }
        }
        return Lex(out, String(code), nr)
    }

    private val zeigerZeile = Regex("""Regex\(|toRegex|Pattern\.compile|\.split\(""")

    // Literale in Zeilen mit Muster-Aufrufen sind Suchmuster und keine Anzeigetexte.
    fun istAnzeigetext(l: Literal): Boolean = !zeigerZeile.containsMatchIn(l.codeZeile)

    // ---------------------------------------------------------------- Dateien

    private val cache = HashMap<String, Quelle>()

    fun quelle(rel: String): Quelle = synchronized(cache) {
        cache.getOrPut(rel) {
            val text = File(quellen(), rel).readText()
            Quelle(rel, text, lex(text, rel))
        }
    }

    fun alleDateien(): List<String> =
        quellen().walkTopDown().filter { it.isFile && it.extension == "kt" }
            .map { it.relativeTo(quellen()).path.replace('\\', '/') }.sorted().toList()

    fun uiDateien(): List<String> = alleDateien().filter { it.startsWith("ui/") }

    private val textObjekt = Regex("""\bobject\s+\w*Texte\b""")

    // i18n und jede Datei mit einem Texte-Objekt
    fun textDateien(): List<String> =
        alleDateien().filter { it.startsWith("i18n/") || textObjekt.containsMatchIn(File(quellen(), it).readText()) }

    fun pruefeAnzahl(was: String, ist: Int, mindestens: Int) {
        if (ist < mindestens) fail("Suche zu klein ($was: $ist Dateien, erwartet mindestens $mindestens), der Quelltext wurde wohl nicht gefunden")
    }

    fun textLiterale(): List<Literal> {
        val d = textDateien()
        pruefeAnzahl("Textdateien", d.size, 100)
        return d.flatMap { quelle(it).lex.literale }.filter { istAnzeigetext(it) }
    }

    fun uiLiterale(): List<Literal> {
        val d = uiDateien()
        pruefeAnzahl("ui-Dateien", d.size, 300)
        return d.flatMap { quelle(it).lex.literale }.filter { istAnzeigetext(it) }
    }

    // Literale der Oberflaeche und der Texte, ohne doppelte Dateien
    fun anzeigeLiterale(): List<Literal> = (uiLiterale() + textLiterale()).distinctBy { it.datei + ":" + it.zeile + ":" + it.text }

    // ---------------------------------------------------------------- Basisliste

    private val basisCache: Map<String, Map<String, Int>> by lazy {
        val strom = DauerregelnHilfe::class.java.classLoader!!.getResourceAsStream("dauerregeln-basis.txt")
            ?: throw AssertionError("Basisliste dauerregeln-basis.txt fehlt in den Testressourcen")
        val m = HashMap<String, MutableMap<String, Int>>()
        strom.readBytes().toString(Charsets.UTF_8).lines().forEach { z ->
            val t = z.trim()
            if (t.isEmpty() || t.startsWith("#")) return@forEach
            val p = t.split(' ')
            require(p.size == 3) { "Basisliste, Zeile nicht lesbar: $z" }
            m.getOrPut(p[0]) { HashMap() }[p[1]] = p[2].toInt()
        }
        m
    }

    fun basis(regel: String): Map<String, Int> = basisCache[regel] ?: emptyMap()

    // funde: Datei und Zeile je Verstoss. Rot, sobald eine Datei mehr Verstoesse hat als die Basisliste kennt.
    fun pruefe(regel: String, beschreibung: String, funde: List<Pair<String, Int>>) {
        val basis = basis(regel)
        val je = funde.groupBy({ it.first }, { it.second })
        val neu = je.filter { (d, z) -> z.size > (basis[d] ?: 0) }
        if (neu.isEmpty()) return
        val m = StringBuilder()
        m.append("Dauerregel verletzt [").append(regel).append("]: ").append(beschreibung).append('\n')
        m.append("Neue Verstoesse ueber der Basisliste (Datei, Zeilen):\n")
        neu.toSortedMap().forEach { (d, z) ->
            m.append("  ").append(d).append(" Zeilen ").append(z.sorted().take(15).joinToString(","))
                .append(" (jetzt ").append(z.size).append(", Basis ").append(basis[d] ?: 0).append(")\n")
        }
        m.append("Nur wenn der Verstoss bewusst bleibt, in dauerregeln-basis.txt eintragen:\n")
        neu.toSortedMap().forEach { (d, z) -> m.append("BASIS ").append(regel).append(' ').append(d).append(' ').append(z.size).append('\n') }
        fail(m.toString())
    }

    fun fundeIn(literale: List<Literal>, bedingung: (Literal) -> Boolean): List<Pair<String, Int>> =
        literale.filter(bedingung).map { it.datei to it.zeile }

    // Treffer eines Musters im Code (Kommentare und Literale sind leer) einer Datei
    fun fundeImCode(dateien: List<String>, muster: Regex): List<Pair<String, Int>> =
        dateien.flatMap { d ->
            val q = quelle(d)
            muster.findAll(q.lex.code).map { d to q.lex.zeilenNr[it.range.first] }.toList()
        }

    // ---------------------------------------------------------------- Erkennung der Zeichen und Wendungen

    // Emojis und Piktogramme (ohne die Info-Zeichen, die eigene Regel haben)
    private val emoji = Regex("[\\x{1F000}-\\x{1FAFF}\\u2300-\\u23FF\\u2600-\\u27BF\\u2B00-\\u2BFF\\uFE0F]")
    fun hatEmoji(s: String) = emoji.containsMatchIn(s)

    private val infoZeichen = Regex("[\\u2139\\u24D8\\x{1F6C8}]")
    fun hatInfoZeichen(s: String) = infoZeichen.containsMatchIn(s)

    // Geviertstrich
    fun hatGeviertstrich(s: String) = s.contains('—')

    // Halbgeviertstrich, ausser als einziges Zeichen (Platzhalter fuer einen fehlenden Wert)
    fun hatHalbgeviertstrich(s: String) = s.contains('–') && s.trim() != "–"

    // Gedankenstrich aus Bindestrich: Leerzeichen, Strich, Leerzeichen zwischen Wortteilen
    private val bindestrichGedanke = Regex("[\\p{L}\\d)\\u0000] - [\\p{L}\\d(\\u0000]")
    fun hatStrichAlsGedankenstrich(s: String) = bindestrichGedanke.containsMatchIn(s)

    // Semikolon im Fliesstext (nicht in Zeichenreferenzen wie &amp;)
    private val zeichenReferenz = Regex("&#?\\w+;")
    private val semikolon = Regex(";(\\s|$)")
    fun hatSemikolon(s: String): Boolean {
        val t = zeichenReferenz.replace(s, "")
        return semikolon.containsMatchIn(t) && t.contains(' ') && Regex("\\p{L}{3}").containsMatchIn(t)
    }

    private val floskel = Regex(
        "(?iU)\\b(schlicht\\w*|tats\\u00E4chlich\\w*|eigentlich\\w*|im kern|bemerkenswert\\w*|entscheidend ist|frisst|brutal\\w*)"
    )
    fun hatFloskel(s: String) = floskel.containsMatchIn(s)

    private val nichtSondern = Regex("(?iU)\\bnicht\\b[^.;\\n]{0,80}\\bsondern\\b")
    fun hatNichtSondern(s: String) = nichtSondern.containsMatchIn(s)

    val abgeloesteBegriffe = listOf(
        "Schneller Wachser", "Burggraben", "ullisch", "Stillhalter", "Fehlalarm", "weniger wahrscheinlich"
    )
    fun hatAbgeloestenBegriff(s: String) = abgeloesteBegriffe.any { s.contains(it) }

    val personalFinance = listOf("Haushaltsbuch", "Ausgabenkategorie", "Ausgabenverwaltung")
    fun hatPersonalFinance(s: String) = personalFinance.any { s.contains(it, ignoreCase = true) }

    // Auslassungszeichen oder drei Punkte am Ende
    fun hatAuslassung(s: String) = s.contains('…') || s.trimEnd().endsWith("...")
    fun istLadetext(s: String) = s.trimEnd().endsWith(" …")
}
