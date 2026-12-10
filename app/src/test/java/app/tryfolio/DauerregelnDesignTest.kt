package app.tryfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

// Billige statische Pruefung der Designregeln gegen den Quelltext. Ergaenzt die vorhandenen Dauerregel-Tests
// (Ellipsis, Info-Symbol, Blatt-Rahmen, maxLines ab 2) um Regeln der Barrierefreiheit und der Bedienung, die sich im Code zeigen.
// Wie dort: Bekannte Stellen stehen in dauerregeln-basis.txt, nur neue Verstoesse machen den Test rot.
// Was sich nur im gezeichneten Bild zeigt (Kontrast, Zielgroesse, Abschneiden), pruefen die Bildtests unter app.tryfolio.bild
// und ein Emulator-Durchlauf außerhalb des Repos.
class DauerregelnDesignTest {

    // Solange die Basisliste noch keine Zeilen fuer diese Regeln hat (Einrichtung), laeuft der Test nur mit TRYFOLIO_A11Y_NEU=1;
    // dann gibt der Lauf die Zeilen fuer dauerregeln-basis.txt aus. Mit dem Marker designregeln-eingerichtet in der Basisliste laeuft er immer.
    @Before
    fun eingerichtet() {
        val text = DauerregelnHilfe::class.java.classLoader!!.getResourceAsStream("dauerregeln-basis.txt")?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        assumeTrue(text.contains("designregeln-eingerichtet") || System.getenv("TRYFOLIO_A11Y_NEU") != null)
    }

    private val iconKnopf = Regex("""\bIconButton\s*\(""")
    private val iconAufruf = Regex("""\bIcon\s*\(""")
    private val keineBeschreibung = Regex("""contentDescription\s*=\s*null""")
    private val festeFarbe = Regex("""\bColor\s*\(\s*0x[0-9A-Fa-f]+""")
    private val eineZeile = Regex("""\bmaxLines\s*=\s*1\b""")
    private val endlos = Regex("""\b(?:infiniteRepeatable|rememberInfiniteTransition)\b""")
    private val kleineSchrift = Regex("""\bfontSize\s*=\s*(\d+(?:\.\d+)?)\.sp""")
    private val eingabefeld = Regex("""\b(?:OutlinedTextField|TextField|BasicTextField)\s*\(""")
    private val andereBeschreibung = Regex("""contentDescription\s*=\s*(?!null\b)\S""")
    private val klickZiel = Regex("""\.size\(\s*(\d+)\.dp\s*\)""")

    // Aufruf ab Klammer: Text bis zur passenden schliessenden Klammer, samt nachgestelltem Lambda { ... } (hoechstens 2500 Zeichen)
    private fun aufruf(code: String, von: Int): String {
        var tiefe = 0
        var i = code.indexOf('(', von)
        if (i < 0) return ""
        val start = i
        while (i < code.length && i - start < 2500) {
            when (code[i]) {
                '(' -> tiefe++
                ')' -> { tiefe--; if (tiefe == 0) return code.substring(start, lambdaEnde(code, i + 1)) }
            }
            i++
        }
        return code.substring(start, minOf(code.length, i))
    }

    // Folgt hinter dem Index (nach Leerraum) ein { ... }, ist das Ende die passende Klammer, sonst der Index selbst
    private fun lambdaEnde(code: String, ab: Int): Int {
        var k = ab
        while (k < code.length && code[k].isWhitespace()) k++
        if (k >= code.length || code[k] != '{') return ab
        var tiefe = 0
        val grenze = minOf(code.length, k + 2500)
        while (k < grenze) {
            when (code[k]) {
                '{' -> tiefe++
                '}' -> { tiefe--; if (tiefe == 0) return k + 1 }
            }
            k++
        }
        return grenze
    }

    private fun zeile(q: DauerregelnHilfe.Quelle, index: Int) = q.lex.zeilenNr[index]

    // A11Y-NAME im Code: Symbol als Bedienelement (IconButton oder Icon mit clickable) mit contentDescription = null
    private fun iconOhneBeschreibung(code: String): List<Int> {
        val treffer = ArrayList<Int>()
        for (m in iconKnopf.findAll(code)) {
            val a = aufruf(code, m.range.first)
            if (keineBeschreibung.containsMatchIn(a) && !andereBeschreibung.containsMatchIn(a)) treffer += m.range.first
        }
        for (m in iconAufruf.findAll(code)) {
            val a = aufruf(code, m.range.first)
            if (keineBeschreibung.containsMatchIn(a) && !andereBeschreibung.containsMatchIn(a) && (a.contains("clickable") || a.contains("toggleable"))) treffer += m.range.first
        }
        return treffer
    }

    private fun mitDatei(dateien: List<String>, bestimmer: (String) -> List<Int>): List<Pair<String, Int>> =
        dateien.flatMap { d ->
            val q = DauerregelnHilfe.quelle(d)
            bestimmer(q.lex.code).map { d to zeile(q, it) }
        }

    @Test
    fun symbolAlsBedienelementHatEineBeschreibung() {
        val funde = mitDatei(DauerregelnHilfe.uiDateien()) { iconOhneBeschreibung(it) }
        DauerregelnHilfe.pruefe("icon-ohne-beschreibung", "Symbol als Bedienelement (IconButton, Icon mit clickable) braucht eine contentDescription (WCAG 1.1.1, 4.1.2)", funde)
    }

    @Test
    fun festeFarbenNurInDerBasisliste() {
        val funde = DauerregelnHilfe.fundeImCode(DauerregelnHilfe.uiDateien(), festeFarbe)
        DauerregelnHilfe.pruefe("farbe-fest", "Keine neue fest verdrahtete Farbe Color(0x...) in ui. Farben kommen aus dem Theme (hell und dunkel, Kontrast geprueft). Eine neue feste Farbe braucht eine Kontrastpruefung im Bildtest (BarrierefreiBildTest) und einen Eintrag in der Basisliste", funde)
    }

    @Test
    fun textMitMaxLinesEinsNurInDerBasisliste() {
        val funde = DauerregelnHilfe.fundeImCode(DauerregelnHilfe.uiDateien(), eineZeile)
        DauerregelnHilfe.pruefe("maxlines-eins", "maxLines = 1 schneidet ab (Namen und Werte brechen um oder bekommen eine eigene Zeile). Neue Stellen nur, wenn der Text kurz und fest ist", funde)
    }

    @Test
    fun endlosAnimationenNurInDerBasisliste() {
        val funde = DauerregelnHilfe.fundeImCode(DauerregelnHilfe.uiDateien(), endlos)
        DauerregelnHilfe.pruefe("animation-endlos", "Keine neue endlose Animation (WCAG 2.2.2): Bewegung ueber fuenf Sekunden muss sich anhalten lassen oder enden", funde)
    }

    @Test
    fun kleineSchriftNurInDerBasisliste() {
        val funde = DauerregelnHilfe.uiDateien().flatMap { d ->
            val q = DauerregelnHilfe.quelle(d)
            kleineSchrift.findAll(q.lex.code).filter { it.groupValues[1].toDouble() < 11.0 }.map { d to zeile(q, it.range.first) }.toList()
        }
        DauerregelnHilfe.pruefe("schrift-klein", "Keine neue Schrift unter 11 sp (Lesbarkeit, WCAG 1.4.4). In dichten Grafiken nur bestehende Stellen", funde)
    }

    @Test
    fun klickbaresMitFesterGroesseUnter48dpNurInDerBasisliste() {
        // Eine Zeile mit clickable und einer festen Groesse unter 48 dp, ohne vergroesserte Beruehrungsflaeche
        val funde = DauerregelnHilfe.uiDateien().flatMap { d ->
            val q = DauerregelnHilfe.quelle(d)
            val zeilen = q.lex.code.lines()
            zeilen.mapIndexedNotNull { i, z ->
                val klein = klickZiel.findAll(z).any { it.groupValues[1].toInt() < 48 }
                if (klein && (z.contains("clickable") || z.contains("toggleable")) && !z.contains("minimumInteractiveComponentSize") && !z.contains("defaultMinSize")) d to (i + 1) else null
            }
        }
        DauerregelnHilfe.pruefe("ziel-klein", "Klickbares Element mit fester Groesse unter 48 dp (WCAG 2.5.8 verlangt mindestens 24 dp, die App 48 dp): Beruehrungsflaeche mit minimumInteractiveComponentSize oder padding vergroessern", funde)
    }

    @Test
    fun eingabefelderHabenEineBeschriftung() {
        val funde = mitDatei(DauerregelnHilfe.uiDateien()) { code ->
            eingabefeld.findAll(code).filter { m ->
                val a = aufruf(code, m.range.first)
                !(Regex("""\blabel\s*=""").containsMatchIn(a) || Regex("""\bplaceholder\s*=""").containsMatchIn(a) || a.contains("contentDescription") || a.contains("semantics"))
            }.map { it.range.first }.toList()
        }
        DauerregelnHilfe.pruefe("eingabe-ohne-label", "Eingabefeld ohne label, placeholder oder Beschreibung (WCAG 3.3.2, 4.1.2)", funde)
    }

    @Test
    fun appFolgtDemGeraetEdgeToEdgeUndSperrtDieAusrichtungNicht() {
        val wurzel = DauerregelnHilfe.projektWurzel()
        val aktivitaet = File(wurzel, "app/src/android/java/app/tryfolio/MainActivity.kt")
        val manifest = File(wurzel, "app/src/android/AndroidManifest.xml")
        if (!aktivitaet.isFile || !manifest.isFile) return
        assertTrue("MainActivity ruft enableEdgeToEdge (Android 15, Insets selbst behandeln)", aktivitaet.readText().contains("enableEdgeToEdge("))
        assertTrue("Manifest sperrt die Ausrichtung nicht (WCAG 1.3.4)", !Regex("""screenOrientation\s*=\s*"(portrait|landscape|sensorPortrait|sensorLandscape|reversePortrait|reverseLandscape)"""").containsMatchIn(manifest.readText()))
    }

    @Test
    fun suchtestErkenntDieMuster() {
        val probe = """
            // IconButton(onClick = {}) { Icon(x, contentDescription = null) } im Kommentar
            IconButton(onClick = {}) { Icon(Icons.Default.Add, contentDescription = null) }
            IconButton(onClick = {}) { Icon(Icons.Default.Add, contentDescription = "Hinzufuegen") }
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.clickable { })
            Icon(Icons.Default.Add, contentDescription = null)
            val f = Color(0xFF112233)
            Text(x, maxLines = 1)
            val a = infiniteRepeatable<Float>(tween(100))
            Text(x, fontSize = 9.sp)
            TextField(value = v, onValueChange = {})
        """.trimIndent()
        val code = DauerregelnHilfe.lex(probe, "probe.kt").code
        assertEquals(2, iconOhneBeschreibung(code).size)
        assertEquals(1, festeFarbe.findAll(code).count())
        assertEquals(1, eineZeile.findAll(code).count())
        assertEquals(1, endlos.findAll(code).count())
        assertEquals(1, kleineSchrift.findAll(code).count { it.groupValues[1].toDouble() < 11.0 })
        assertEquals(1, eingabefeld.findAll(code).count())
    }
}
