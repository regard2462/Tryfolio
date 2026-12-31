package app.tryfolio

import org.junit.Assert.fail
import java.io.File

// Common building blocks of the standing rule tests. The tests read the source code, compute nothing and need no app classes,
// so that they also run in the desktop module. They compare against the baseline list dauerregeln-basis.txt in the test resources:
// per rule and file it holds the number of violations known today. More than that is a new violation and
// turns the test red. Fewer is allowed, the baseline list may then be reduced.
// Line format of the baseline list: rule, file relative to app/tryfolio, count, each separated by one space.
internal object DauerregelnHilfe {

    class Literal(val datei: String, val zeile: Int, val text: String, val codeZeile: String)

    class Lex(val literale: List<Literal>, val code: String, val zeilenNr: IntArray)

    class Quelle(val datei: String, val inhalt: String, val lex: Lex)

    fun sourcesOf(): File =
        listOf("src/main/java/app/tryfolio", "../app/src/main/java/app/tryfolio").map { File(it) }.first { it.isDirectory }

    fun assets(): File =
        listOf("src/main/assets", "../app/src/main/assets").map { File(it) }.first { it.isDirectory }

    fun parseResources(): File =
        listOf("src/main/res", "../app/src/main/res").map { File(it) }.first { it.isDirectory }

    fun projectRootDir(): File =
        listOf("..", ".").map { File(it) }.first { File(it, "app/src/main").isDirectory || File(it, "src/main").isDirectory }

    // ---------------------------------------------------------------- Splitting the source code

    private fun lineNumbersOf(q: String): IntArray {
        val nr = IntArray(q.length + 1)
        var z = 1
        for (i in q.indices) {
            nr[i] = z
            if (q[i] == '\n') z++
        }
        nr[q.length] = z
        return nr
    }

    // q[i] is the opening quote of a normal literal. Returns: index after the closing one.
    // Templates with ${...} are taken into the text as \u0000.
    private fun readStringLiteral(q: String, i: Int, sb: StringBuilder?): Int {
        var j = i + 1
        val n = q.length
        while (j < n) {
            val d = q[j]
            when {
                d == '\\' -> { sb?.append(q, j, minOf(j + 2, n)); j += 2 }
                d == '$' && j + 1 < n && q[j + 1] == '{' -> { j = skipTemplateExpression(q, j + 2); sb?.append('\u0000') }
                d == '"' -> return j + 1
                d == '\n' -> return j
                else -> { sb?.append(d); j++ }
            }
        }
        return n
    }

    // k stands after "${". Returns: index after the matching closing brace.
    private fun skipTemplateExpression(q: String, k0: Int): Int {
        var k = k0
        var tiefe = 1
        val n = q.length
        while (k < n) {
            val c = q[k]
            when {
                c == '{' -> { tiefe++; k++ }
                c == '}' -> { tiefe--; k++; if (tiefe == 0) return k }
                q.startsWith("\"\"\"", k) -> { val e = q.indexOf("\"\"\"", k + 3); k = if (e < 0) n else e + 3 }
                c == '"' -> k = readStringLiteral(q, k, null)
                c == '\'' -> k = skipCharLiteral(q, k)
                else -> k++
            }
        }
        return n
    }

    private fun skipCharLiteral(q: String, i: Int): Int {
        var j = i + 1
        val n = q.length
        while (j < n && q[j] != '\'' && q[j] != '\n') j += if (q[j] == '\\') 2 else 1
        return minOf(j + 1, n)
    }

    private val unicodeEscape = Regex("\\\\u([0-9a-fA-F]{4})")

    fun unescapeLiteral(s: String): String =
        unicodeEscape.replace(s) { it.groupValues[1].toInt(16).toChar().toString() }

    // Returns the string literals (without comments) and the code with comments and literals blanked.
    fun lex(q: String, datei: String): Lex {
        val code = q.toCharArray()
        fun blankedSource(von: Int, bis: Int) {
            for (k in von until minOf(bis, code.size)) if (code[k] != '\n') code[k] = ' '
        }
        val nr = lineNumbersOf(q)
        val zeilen = q.split('\n')
        val out = ArrayList<Literal>()
        val n = q.length
        var i = 0
        while (i < n) {
            val c = q[i]
            when {
                q.startsWith("//", i) -> { val j = q.indexOf('\n', i); val e = if (j < 0) n else j; blankedSource(i, e); i = e }
                q.startsWith("/*", i) -> { val j = q.indexOf("*/", i + 2); val e = if (j < 0) n else j + 2; blankedSource(i, e); i = e }
                q.startsWith("\"\"\"", i) -> {
                    val j = q.indexOf("\"\"\"", i + 3)
                    val e = if (j < 0) n else j
                    val z = nr[i]
                    out += Literal(datei, z, unescapeLiteral(q.substring(i + 3, e)), zeilen.getOrElse(z - 1) { "" })
                    blankedSource(i + 3, e)
                    i = minOf(e + 3, n)
                }
                c == '"' -> {
                    val sb = StringBuilder()
                    val e = readStringLiteral(q, i, sb)
                    val z = nr[i]
                    out += Literal(datei, z, unescapeLiteral(sb.toString()), zeilen.getOrElse(z - 1) { "" })
                    blankedSource(i + 1, e - 1)
                    i = e
                }
                c == '\'' -> { val e = skipCharLiteral(q, i); blankedSource(i + 1, e - 1); i = e }
                else -> i++
            }
        }
        return Lex(out, String(code), nr)
    }

    private val zeigerZeile = Regex("""Regex\(|toRegex|Pattern\.compile|\.split\(""")

    // Literals in lines with pattern calls are search patterns and not display texts.
    fun isDisplayText(l: Literal): Boolean = !zeigerZeile.containsMatchIn(l.codeZeile)

    // ---------------------------------------------------------------- Files

    private val cache = HashMap<String, Quelle>()

    fun quelle(rel: String): Quelle = synchronized(cache) {
        cache.getOrPut(rel) {
            val text = File(sourcesOf(), rel).readText()
            Quelle(rel, text, lex(text, rel))
        }
    }

    fun allSourceFiles(): List<String> =
        sourcesOf().walkTopDown().filter { it.isFile && it.extension == "kt" }
            .map { it.relativeTo(sourcesOf()).path.replace('\\', '/') }.sorted().toList()

    fun uiSourceFiles(): List<String> = allSourceFiles().filter { it.startsWith("ui/") }

    private val textObjekt = Regex("""\bobject\s+\w*Texte\b""")

    // i18n and every file with a Texte object
    fun textSourceFiles(): List<String> =
        allSourceFiles().filter { it.startsWith("i18n/") || textObjekt.containsMatchIn(File(sourcesOf(), it).readText()) }

    fun checkFindingCount(was: String, ist: Int, mindestens: Int) {
        if (ist < mindestens) fail("Suche zu klein ($was: $ist Dateien, erwartet mindestens $mindestens), der Quelltext wurde wohl nicht gefunden")
    }

    fun textFileLiterals(): List<Literal> {
        val d = textSourceFiles()
        checkFindingCount("Textdateien", d.size, 100)
        return d.flatMap { quelle(it).lex.literale }.filter { isDisplayText(it) }
    }

    fun uiFileLiterals(): List<Literal> {
        val d = uiSourceFiles()
        checkFindingCount("ui-Dateien", d.size, 300)
        return d.flatMap { quelle(it).lex.literale }.filter { isDisplayText(it) }
    }

    // Literals of the UI and the texts, without duplicate files
    fun displayLiterals(): List<Literal> = (uiFileLiterals() + textFileLiterals()).distinctBy { it.datei + ":" + it.zeile + ":" + it.text }

    // ---------------------------------------------------------------- Baseline list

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

    fun basisOf(regel: String): Map<String, Int> = basisCache[regel] ?: emptyMap()

    // funde: file and line per violation. Red as soon as a file has more violations than the baseline list knows.
    fun checkIt(regel: String, beschreibung: String, funde: List<Pair<String, Int>>) {
        val basis = basisOf(regel)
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

    fun findingsIn(literale: List<Literal>, bedingung: (Literal) -> Boolean): List<Pair<String, Int>> =
        literale.filter(bedingung).map { it.datei to it.zeile }

    // Matches of a pattern in the code (comments and literals are empty) of a file
    fun findingsInCode(dateien: List<String>, muster: Regex): List<Pair<String, Int>> =
        dateien.flatMap { d ->
            val q = quelle(d)
            muster.findAll(q.lex.code).map { d to q.lex.zeilenNr[it.range.first] }.toList()
        }

    // ---------------------------------------------------------------- Detection of characters and phrases

    // Emojis and pictograms (without the info characters, which have their own rule)
    private val emoji = Regex("[\\x{1F000}-\\x{1FAFF}\\u2300-\\u23FF\\u2600-\\u27BF\\u2B00-\\u2BFF\\uFE0F]")
    fun hasEmoji(s: String) = emoji.containsMatchIn(s)

    private val infoZeichen = Regex("[\\u2139\\u24D8\\x{1F6C8}]")
    fun hasInfoCharacter(s: String) = infoZeichen.containsMatchIn(s)

    // Em dash
    fun hasEmDash(s: String) = s.contains('—')

    // En dash, except as the only character (placeholder for a missing value)
    fun hasEnDash(s: String) = s.contains('–') && s.trim() != "–"

    // Dash made of a hyphen: space, hyphen, space between word parts
    private val bindestrichGedanke = Regex("[\\p{L}\\d)\\u0000] - [\\p{L}\\d(\\u0000]")
    fun hasHyphenAsDash(s: String) = bindestrichGedanke.containsMatchIn(s)

    // Semicolon in body text (not in character references such as &amp;)
    private val zeichenReferenz = Regex("&#?\\w+;")
    private val semikolon = Regex(";(\\s|$)")
    fun hasSemicolonInText(s: String): Boolean {
        val t = zeichenReferenz.replace(s, "")
        return semikolon.containsMatchIn(t) && t.contains(' ') && Regex("\\p{L}{3}").containsMatchIn(t)
    }

    private val floskel = Regex(
        "(?iU)\\b(schlicht\\w*|tats\\u00E4chlich\\w*|eigentlich\\w*|im kern|bemerkenswert\\w*|entscheidend ist|frisst|brutal\\w*)"
    )
    fun hasStockPhrase(s: String) = floskel.containsMatchIn(s)

    private val nichtSondern = Regex("(?iU)\\bnicht\\b[^.;\\n]{0,80}\\bsondern\\b")
    fun hasNotButPattern(s: String) = nichtSondern.containsMatchIn(s)

    val abgeloesteBegriffe = listOf(
        "Schneller Wachser", "Burggraben", "ullisch", "Stillhalter", "Fehlalarm", "weniger wahrscheinlich"
    )
    fun hasRetiredTerm(s: String) = abgeloesteBegriffe.any { s.contains(it) }

    val personalFinance = listOf("Haushaltsbuch", "Ausgabenkategorie", "Ausgabenverwaltung")
    fun hasPersonalFinanceTerm(s: String) = personalFinance.any { s.contains(it, ignoreCase = true) }

    // Ellipsis character or three dots at the end
    fun hasEllipsisInText(s: String) = s.contains('…') || s.trimEnd().endsWith("...")
    fun isLoadingText(s: String) = s.trimEnd().endsWith(" …")
}
