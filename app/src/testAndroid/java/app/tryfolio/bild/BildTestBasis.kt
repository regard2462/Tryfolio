package app.tryfolio.bild

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.TryfolioTheme
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.provideRoborazziContext
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/*
 * Bildvergleichs-Tests (visual regression) mit Roborazzi und Robolectric: laufen auf der JVM, ohne Emulator und ohne Netz.
 *
 * ANLEITUNG
 *  Vergleichen (Standard fuer jede Aenderung an der Oberflaeche):
 *    cd <Baum> && bash ../../gradle-sperre.sh bash ../../b36-bau.sh :app:verifyRoborazziDebug
 *    Einzelne Klasse: ... :app:verifyRoborazziDebug --tests 'app.tryfolio.bild.LeisteBildTest'
 *    Weicht ein Bild ab, scheitert der Lauf.
 *  Referenzen erneuern (nur nach Sichtpruefung der neuen Bilder, nie blind):
 *    cd <Baum> && bash ../../gradle-sperre.sh bash ../../b36-bau.sh :app:recordRoborazziDebug --tests 'app.tryfolio.bild.*'
 *    Danach alle geaenderten PNG unter app/src/test/screenshots/ ansehen und erst dann uebernehmen.
 *  Differenzbilder: app/build/outputs/roborazzi/ enthaelt je abweichendem Bild <name>_actual.png (neu), <name>_compare.png
 *    (Referenz, Neu und Differenz nebeneinander) und die Referenz selbst; die Liste steht in
 *    app/build/test-results/roborazzi/results-summary.json (Eintrag mit "outcome": "changed").
 *  Referenzbilder: app/src/test/screenshots/<Szene>/<Szene>_<de|en>_<hell|dunkel>_<100|130>.png (130 = Schriftgroesse 1,3).
 *  Bildbreite 360 dp bei 2 facher Dichte (720 px). Alle Daten sind erfunden und fest, kein Netz, kein Datum von heute.
 *  Die Klassen liegen in app/src/testAndroid (Android allein), weil der Desktop app/src/test mitkompiliert.
 *  Die Tests heissen *BildTest und nicht *Dauerregeln*, damit der Dauerregeln-Lauf der Umsetzer sie nicht mitstartet.
 *  Zustand, der ueber Tests hinweg bleibt (Sprache, Logo-Darstellung), setzt BildTestBasis vor und nach jedem Test zurueck.
 */

// Eine Darstellung: Sprache, hell oder dunkel, Schriftgroesse (1,0 oder 1,3)
data class Variante(val lang: Lang, val dunkel: Boolean, val fontScale: Float) {
    val dateiTeil: String
        get() = (if (lang == Lang.DE) "de" else "en") + "_" + (if (dunkel) "dunkel" else "hell") + "_" + Math.round(fontScale * 100)

    // Kennung der Anordnung (ohne hell oder dunkel) und der Farben (ohne Schriftgroesse) fuer die Befunde der Barrierefreiheitspruefung
    val anordnung: String get() = lang.code + "_" + Math.round(fontScale * 100)
    val farbe: String get() = lang.code + "_" + (if (dunkel) "dunkel" else "hell")
}

object Varianten {
    val alle: List<Variante> = buildList {
        for (f in listOf(1.0f, 1.3f)) for (d in listOf(false, true)) for (l in listOf(Lang.DE, Lang.EN)) add(Variante(l, d, f))
    }

    // Nur die normale Schriftgroesse (Logos und Chart haengen nicht von der Schrift ab)
    val ohneSchrift: List<Variante> = alle.filter { it.fontScale == 1.0f }

    // Barrierefreiheitspruefung: Deutsch und Englisch, hell und dunkel, Schriftgroesse 1,0 und 2,0 (WCAG 1.4.4, 200 Prozent)
    val barrierefrei: List<Variante> = buildList {
        for (f in listOf(1.0f, 2.0f)) for (d in listOf(false, true)) for (l in listOf(Lang.DE, Lang.EN)) add(Variante(l, d, f))
    }

    // Ganze Seiten und Blaetter: fuenf Darstellungen
    // Referenzbild nur fuer die ersten beiden, die uebrigen werden geprueft (Englisch, Schrift 1,3 und 2,0)
    val seiten: List<Variante> = listOf(
        Variante(Lang.DE, false, 1.0f), Variante(Lang.DE, true, 1.0f), Variante(Lang.EN, false, 1.0f),
        Variante(Lang.DE, false, 1.3f), Variante(Lang.DE, false, 2.0f),
    )
    val seitenMitBild: Set<Variante> = setOf(seiten[0], seiten[1])
}

// Registriert ComponentActivity beim (simulierten) Paketmanager, damit createComposeRule ohne ui-test-manifest startet
// (debugImplementation daran wuerde die gesperrte Laufzeitliste von app/gradle.lockfile veraendern).
class ComposeAktivitaetRegistrieren : ExternalResource() {
    override fun before() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w420dp-h6000dp-xhdpi")
abstract class BildTestBasis {
    private val aktivitaet = ComposeAktivitaetRegistrieren()
    private val composeRegel = createComposeRule()

    @get:Rule
    val kette: RuleChain = RuleChain.outerRule(aktivitaet).around(composeRegel)

    protected val compose: ComposeContentTestRule get() = composeRegel

    protected val bildBreite: Dp = 360.dp

    private var zeitzoneVorher: java.util.TimeZone? = null
    private var proxyVorher: java.net.ProxySelector? = null

    @org.junit.Before
    fun zustandZuruecksetzen() {
        I18n.lang = Lang.DE
        app.tryfolio.ui.Vorfuehrung.aktiv = false
        // Feste Zeitzone, damit Uhrzeiten in den Bildern auf jedem Rechner gleich sind
        zeitzoneVorher = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Berlin"))
        // Kein Netz: Jeder Abruf (etwa ein Logo-Lader, der erst Datendienste fragt) geht an einen
        // Proxy, der die Verbindung sofort ablehnt, und faellt damit auf das lokale Bild zurueck
        proxyVorher = java.net.ProxySelector.getDefault()
        java.net.ProxySelector.setDefault(object : java.net.ProxySelector() {
            override fun select(uri: java.net.URI?): List<java.net.Proxy> =
                listOf(java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", 9)))

            override fun connectFailed(uri: java.net.URI?, sa: java.net.SocketAddress?, ioe: java.io.IOException?) {}
        })
    }

    @org.junit.After
    fun zustandAufraeumen() {
        I18n.lang = Lang.DE
        zeitzoneVorher?.let { java.util.TimeZone.setDefault(it) }
        proxyVorher?.let { java.net.ProxySelector.setDefault(it) }
    }

    // Huelle jeder Aufnahme: Theme der App, Schriftgroesse der Variante, feste Breite, Hintergrund der App
    @Composable
    protected fun Huelle(v: Variante, breite: Dp, inhalt: @Composable () -> Unit) {
        TryfolioTheme(dark = v.dunkel) {
            val dichte = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(dichte.density, fontScale = v.fontScale),
                app.tryfolio.ui.LokaleJetzt provides FESTE_ZEIT_MS,
            ) {
                // Surface liefert wie in der App die Schriftfarbe (LocalContentColor); ohne sie waere Text im dunklen Modus schwarz
                Surface(
                    modifier = Modifier.testTag(BILD_TAG).width(breite),
                    color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground,
                ) { inhalt() }
            }
        }
    }

    // Zeigt den Inhalt nacheinander in allen Varianten und speichert (record) oder vergleicht (verify) je ein Bild.
    // vorher: stellt Zustand ausserhalb von Compose ein und wartet, bis asynchrone Teile (Logos, Kurse) fertig sind.
    protected fun aufnehmen(
        szene: String,
        varianten: List<Variante> = Varianten.alle,
        breite: Dp = bildBreite,
        vorher: (Variante) -> Unit = {},
        nachher: (Variante) -> Unit = {},
        bereit: (Variante) -> Boolean = { true },
        stabil: Boolean = false,
        // Hoechstdauer des Wartens auf ein stabiles Bild (stabil = true)
        stabilMs: Long = 25_000,
        // Anteil abweichender Pixel, bis zu dem ein Bild als gleich gilt (null: Vorgabe von Roborazzi)
        toleranz: Float? = null,
        // Sammelt zusaetzlich die Befunde der Barrierefreiheitspruefung (Name der Szene als Stelle)
        befunde: MutableList<String>? = null,
        // false: kein Referenzbild (Szene mit Datum von heute), nur Pruefung; das Bild landet unter app/build/a11y
        bild: Boolean = true,
        // Nur fuer diese Varianten ein Referenzbild, die anderen werden nur geprueft (Bild unter app/build/a11y)
        bildFuer: (Variante) -> Boolean = { true },
        // true: die Szene zeigt Urteile, der Hinweis "Keine Anlageberatung" muss dastehen (D-12)
        mitUrteilen: Boolean = false,
        inhalt: @Composable (Variante) -> Unit,
    ) {
        var aktuell by mutableStateOf(varianten.first())
        I18n.lang = aktuell.lang
        compose.setContent { key(aktuell) { Huelle(aktuell, breite) { inhalt(aktuell) } } }
        for (v in varianten) {
            I18n.lang = v.lang
            vorher(v)
            aktuell = v
            compose.waitForIdle()
            if (!bereit(v)) compose.waitUntil(timeoutMillis = 20_000) { bereit(v) }
            nachher(v)
            // Nach einem Tipp klingt die Druckanzeige (Aufhellen der Zeile) erst nach einer Weile ab
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            if (stabil) bisStabil(stabilMs)
            if (befunde != null) {
                befunde += barrierefreiheit(szene, v)
                if (mitUrteilen) befunde += hinweisKeineAnlageberatung(szene, v)
            }
            if (bild && bildFuer(v)) {
                val optionen = if (toleranz == null) provideRoborazziContext().options
                    else RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = toleranz))
                compose.onNodeWithTag(BILD_TAG).captureRoboImage(bildPfad(szene, v), optionen)
            } else {
                pruefBildSpeichern(szene, v)
            }
        }
    }

    // ------------------------------------------------------------------ Barrierefreiheit (siehe BarrierefreiPruefer)

    internal fun pruefEingabe(): BarrierefreiPruefer.Eingabe {
        val (px, b, h) = knotenPixel()
        val wurzelKnoten = compose.onNodeWithTag(BILD_TAG, useUnmergedTree = false).fetchSemanticsNode()
        val ungemergt = compose.onNodeWithTag(BILD_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val dichte = ApplicationProvider.getApplicationContext<Application>().resources.displayMetrics.density
        return BarrierefreiPruefer.Eingabe(wurzelKnoten, ungemergt, dichte, px, b, h)
    }

    // Alle Pruefungen fuer die gezeigte Variante. Bedienelemente, Beschriftungen und Farben haengen nicht von der Schriftgroesse ab
    // und werden nur bei 1,0 gemessen; Texte (Abschneiden, Wortbruch, Waise) in jeder Groesse.
    protected fun barrierefreiheit(szene: String, v: Variante): List<String> {
        val e = pruefEingabe()
        val aus = ArrayList<String>()
        aus += BarrierefreiPruefer.textDarstellung(e, szene, v.anordnung)
        if (v.fontScale == 1.0f) {
            aus += BarrierefreiPruefer.zielGroessen(e, szene, v.lang.code)
            aus += BarrierefreiPruefer.beschriftungen(e, szene, v.lang.code)
            aus += BarrierefreiPruefer.textKontrast(e, szene, v.farbe)
            aus += BarrierefreiPruefer.symbolKontrast(e, szene, v.farbe)
        } else if (v.fontScale >= 1.9f) {
            aus += BarrierefreiPruefer.zielGroessen(e, szene, v.anordnung)
        }
        return aus
    }

    // D-12: In einer Szene mit Urteilen steht der Hinweis "Keine Anlageberatung" (EN "Not investment advice") sichtbar im Baum
    protected fun hinweisKeineAnlageberatung(szene: String, v: Variante): List<String> {
        val vorhanden = compose.onAllNodes(
            SemanticsMatcher("Hinweis Keine Anlageberatung") { n ->
                n.config.getOrNull(SemanticsProperties.Text)?.any {
                    it.text.contains("Keine Anlageberatung", true) || it.text.contains("Not investment advice", true)
                } == true
            },
            useUnmergedTree = true,
        ).fetchSemanticsNodes().isNotEmpty()
        return if (vorhanden) emptyList() else listOf("$szene D-12 ${v.lang.code}: Hinweis Keine Anlageberatung fehlt | Schwere=hoch, kein Text mit dem Hinweis in der Szene")
    }

    // Bild der Wurzel ohne Roborazzi nach app/build/a11y/<Szene>/<Szene>_<Variante>.png (fuer Befundlisten und Berichte)
    protected fun pruefBildSpeichern(szene: String, v: Variante) {
        val (px, b, h) = knotenPixel()
        val bm = android.graphics.Bitmap.createBitmap(px, b, h, android.graphics.Bitmap.Config.ARGB_8888)
        val datei = File(File(pruefAusgabe(), szene), szene + "_" + v.dateiTeil + ".png")
        datei.parentFile?.mkdirs()
        datei.outputStream().use { bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    // Schreibt die Befunde einer Szene nach app/build/a11y/befunde/<Name>.txt (Grundlage der Berichte)
    protected fun befundeSchreiben(name: String, befunde: List<String>) {
        val datei = File(File(pruefAusgabe(), "befunde"), "$name.txt")
        datei.parentFile?.mkdirs()
        datei.writeText(befunde.distinct().sorted().joinToString("\n") + "\n")
    }

    private fun pruefAusgabe(): File = File(System.getProperty("tryfolio.a11y.dir") ?: "build/a11y")

    // Bekannte Befunde (Stand der Einrichtung, siehe Bericht): app/src/test/resources/barrierefrei-bekannt.txt, je Zeile ein Schluessel
    // (Text vor " | "), Kommentare mit #. Neue Befunde und behobene bekannte Befunde lassen den Test scheitern (wie EinzeiligBildTest).
    // Mit der Umgebungsvariablen TRYFOLIO_A11Y_NEU=1 scheitert nichts, die Befunde stehen dann nur in build/a11y/befunde
    // (pruefgang/bekannt-uebernehmen.py macht daraus die Liste).
    private fun bekannteListe(): String =
        BildTestBasis::class.java.classLoader!!.getResourceAsStream("barrierefrei-bekannt.txt")?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()

    private fun bekannteBefunde(): Set<String> =
        bekannteListe().lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()

    // szenen: Namen, mit denen die Schluessel dieses Tests beginnen (erstes Wort)
    protected fun barrierefreiAbschliessen(name: String, szenen: Collection<String>, gefunden: List<String>, vergleichen: Boolean = true) {
        befundeSchreiben(name, gefunden)
        if (!vergleichen) return
        if (System.getenv("TRYFOLIO_A11Y_NEU") != null) return
        // Solange die Liste nicht eingerichtet ist (Marker "barrierefrei-eingerichtet" im Kopf), wird nur geschrieben, nicht verglichen
        if (!bekannteListe().contains("barrierefrei-eingerichtet")) return
        val bekannt = bekannteBefunde().filter { b -> szenen.any { b.startsWith("$it ") } }.toSet()
        befundeAbgleichen(gefunden, bekannt)
    }

    // Wie aufnehmen, aber ohne Bild: der Inhalt steht in allen Varianten da, pruefen darf der Test danach in pruefung
    protected fun pruefen(
        varianten: List<Variante> = Varianten.alle,
        breite: Dp = bildBreite,
        inhalt: @Composable (Variante) -> Unit,
        pruefung: (Variante) -> Unit,
    ) {
        var aktuell by mutableStateOf(varianten.first())
        I18n.lang = aktuell.lang
        compose.setContent { key(aktuell) { Huelle(aktuell, breite) { inhalt(aktuell) } } }
        for (v in varianten) {
            I18n.lang = v.lang
            aktuell = v
            compose.waitForIdle()
            pruefung(v)
        }
    }

    protected fun wurzel(): SemanticsNodeInteraction = compose.onNodeWithTag(BILD_TAG)

    // Wartet, bis sich das Bild dreimal hintereinander nicht mehr aendert (asynchron geladene Logos, Auswertungen)
    private fun bisStabil(hoechstensMs: Long = 25_000) {
        val ende = System.currentTimeMillis() + hoechstensMs
        var letzter: Int? = null
        var gleich = 0
        while (System.currentTimeMillis() < ende) {
            compose.waitForIdle()
            val h = knotenPixel().first.contentHashCode()
            if (h == letzter) {
                gleich++
                if (gleich >= 3) return
            } else {
                gleich = 0
                letzter = h
            }
            Thread.sleep(200)
        }
    }

    // Pixel des Bildes der Wurzel (Breite, Hoehe, ARGB je Pixel), gezeichnet aus der Fensteransicht. Compose captureToImage geht
    // hier nicht (PixelCopy gibt es in Robolectric nicht), Roborazzi zeichnet ebenfalls die Ansicht.
    protected fun knotenPixel(): Triple<IntArray, Int, Int> {
        @Suppress("UNCHECKED_CAST")
        val regel = compose as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, ComponentActivity>
        val ansicht = regel.activity.window.decorView
        val grenzen = wurzel().fetchSemanticsNode().boundsInWindow
        val bm = android.graphics.Bitmap.createBitmap(ansicht.width, ansicht.height, android.graphics.Bitmap.Config.ARGB_8888)
        ansicht.draw(android.graphics.Canvas(bm))
        val x = grenzen.left.toInt().coerceAtLeast(0)
        val y = grenzen.top.toInt().coerceAtLeast(0)
        val b = grenzen.width.toInt().coerceAtMost(bm.width - x)
        val h = grenzen.height.toInt().coerceAtMost(bm.height - y)
        val px = IntArray(b * h)
        bm.getPixels(px, 0, b, x, y, b, h)
        return Triple(px, b, h)
    }

    // Alle Texte im Baum (ohne Zusammenfassen) mit ihrem Layout; geschuetzte Leerzeichen gelten als Leerzeichen
    private fun textKnoten(): List<Triple<String, TextLayoutResult, androidx.compose.ui.unit.IntSize>> =
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes().mapNotNull { n ->
                val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: return@mapNotNull null
                val ergebnisse = ArrayList<TextLayoutResult>()
                n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(ergebnisse)
                ergebnisse.firstOrNull()?.let { Triple(text.replace(' ', ' '), it, n.size) }
            }

    // Befunde fuer Texte, die nicht einzeilig sind oder im Baum fehlen, als "Schluessel | Einzelheiten" (Schluessel: Stelle,
    // Sprache, Schriftgroesse und Text, ohne hell oder dunkel); leer, wenn alles einzeilig ist.
    // Die Zeilenzahl kommt aus der Hoehe des gezeichneten Textfeldes geteilt durch die Zeilenhoehe, nicht allein aus
    // lineCount: Beim Messen der Breite (IntrinsicSize, weight) merkt sich Compose auch Zwischenergebnisse.
    // Ueberlauf: die Zeile ist breiter als das Textfeld (abgeschnitten).
    protected fun einzeilig(erwartet: Collection<String>, wo: String, v: Variante): List<String> {
        val knoten = textKnoten()
        val befunde = ArrayList<String>()
        for (e in erwartet.toSet()) {
            val schluessel = "$wo ${v.lang.code}_${Math.round(v.fontScale * 100)}: $e"
            val treffer = knoten.filter { it.first == e.replace(' ', ' ') }
            if (treffer.isEmpty()) befunde += "$schluessel | Text nicht gefunden"
            for ((_, r, groesse) in treffer) {
                val zeilenHoehe = r.getLineBottom(0) - r.getLineTop(0)
                val zeilen = Math.round(groesse.height / zeilenHoehe).coerceAtLeast(1)
                val inhaltBreite = r.getLineRight(0) - r.getLineLeft(0)
                val ueberlauf = zeilen == 1 && inhaltBreite > groesse.width + 1f
                if (zeilen != 1 || ueberlauf) {
                    befunde += "$schluessel | $zeilen Zeilen (lineCount ${r.lineCount}), abgeschnitten=$ueberlauf, Feld ${groesse.width} x ${groesse.height} px"
                }
            }
        }
        return befunde
    }

    // Vergleicht die gefundenen Befunde mit den bekannten (Stand der Einrichtung dieser Tests, im Bericht genannt): Neue Befunde
    // und behobene bekannte Befunde lassen den Test scheitern. Ein behobener Eintrag wird aus der Liste gestrichen.
    protected fun befundeAbgleichen(gefunden: List<String>, bekannt: Set<String> = emptySet()) {
        val schluessel = gefunden.map { it.substringBefore(" | ") }.toSet()
        val neu = gefunden.filter { it.substringBefore(" | ") !in bekannt }.distinct()
        val behoben = bekannt - schluessel
        val meldung = buildString {
            if (neu.isNotEmpty()) append("Neue Befunde:\n").append(neu.joinToString("\n"))
            if (behoben.isNotEmpty()) append("\nBehoben (aus der Liste bekannter Befunde streichen):\n").append(behoben.sorted().joinToString("\n"))
        }
        org.junit.Assert.assertTrue(meldung, neu.isEmpty() && behoben.isEmpty())
    }

    companion object {
        const val BILD_TAG = "bild"

        // Fester Zeitpunkt der Bildtests: 30.11.2026 21:03 Europe/Berlin (LokaleJetzt), damit kein Bild vom Tag abhaengt
        const val FESTE_ZEIT_MS = 1_796_068_980_000L

        fun bildPfad(szene: String, v: Variante): String = bildPfad(szene, v.dateiTeil)

        fun bildPfad(szene: String, teil: String): String {
            val basis = System.getProperty("roborazzi.output.dir") ?: "src/test/screenshots"
            return File(File(basis, szene), szene + "_" + teil + ".png").path
        }
    }
}
