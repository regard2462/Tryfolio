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
 * Visual regression tests with Roborazzi and Robolectric: run on the JVM, without emulator and without network.
 *
 * INSTRUCTIONS
 *  Compare (default for every change to the UI):
 *    cd <Baum> && bash ../../gradle-sperre.sh bash ../../b36-bau.sh :app:verifyRoborazziDebug
 *    Single class: ... :app:verifyRoborazziDebug --tests 'app.tryfolio.bild.LeisteBildTest'
 *    If an image deviates, the run fails.
 *  Renew references (only after visual inspection of the new images, never blindly):
 *    cd <Baum> && bash ../../gradle-sperre.sh bash ../../b36-bau.sh :app:recordRoborazziDebug --tests 'app.tryfolio.bild.*'
 *    Afterwards view all changed PNGs under app/src/test/screenshots/ and only then accept them.
 *  Difference images: app/build/outputs/roborazzi/ contains for each deviating image <name>_actual.png (new), <name>_compare.png
 *    (reference, new and difference side by side) and the reference itself; the list is in
 *    app/build/test-results/roborazzi/results-summary.json (entry with "outcome": "changed").
 *  Reference images: app/src/test/screenshots/<Szene>/<Szene>_<de|en>_<hell|dunkel>_<100|130>.png (130 = font scale 1.3).
 *  Image width 360 dp at 2x density (720 px). All data is made up and fixed, no network, no date of today.
 *  The classes are in app/src/testAndroid (Android only) because the desktop also compiles app/src/test.
 *  The tests are named *BildTest and not *Dauerregeln so that the implementers' standing-rules run does not start them too.
 *  State that persists across tests (language, logo appearance) is reset by BildTestBasis before and after every test.
 */

// One appearance: language, light or dark, font scale (1.0 or 1.3)
data class Variante(val lang: Lang, val dunkel: Boolean, val fontScale: Float) {
    val dateiTeil: String
        get() = (if (lang == Lang.DE) "de" else "en") + "_" + (if (dunkel) "dunkel" else "hell") + "_" + Math.round(fontScale * 100)

    // Id of the arrangement (without light or dark) and of the colours (without font scale) for the findings of the accessibility check
    val anordnung: String get() = lang.code + "_" + Math.round(fontScale * 100)
    val farbe: String get() = lang.code + "_" + (if (dunkel) "dunkel" else "hell")
}

object Varianten {
    val alle: List<Variante> = buildList {
        for (f in listOf(1.0f, 1.3f)) for (d in listOf(false, true)) for (l in listOf(Lang.DE, Lang.EN)) add(Variante(l, d, f))
    }

    // Only the normal font scale (logos and chart do not depend on the font)
    val ohneSchrift: List<Variante> = alle.filter { it.fontScale == 1.0f }

    // Accessibility check: German and English, light and dark, font scale 1.0 and 2.0 (WCAG 1.4.4, 200 percent)
    val barrierefrei: List<Variante> = buildList {
        for (f in listOf(1.0f, 2.0f)) for (d in listOf(false, true)) for (l in listOf(Lang.DE, Lang.EN)) add(Variante(l, d, f))
    }

    // Whole pages and sheets: five appearances
    // Reference image only for the first two, the others are checked (English, font scale 1.3 and 2.0)
    val seiten: List<Variante> = listOf(
        Variante(Lang.DE, false, 1.0f), Variante(Lang.DE, true, 1.0f), Variante(Lang.EN, false, 1.0f),
        Variante(Lang.DE, false, 1.3f), Variante(Lang.DE, false, 2.0f),
    )
    val seitenMitBild: Set<Variante> = setOf(seiten[0], seiten[1])
}

// Registers ComponentActivity with the (simulated) package manager so that createComposeRule starts without ui-test-manifest
// (a debugImplementation of it would change the locked runtime list of app/gradle.lockfile).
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
    fun resetAppTestState() {
        I18n.lang = Lang.DE
        app.tryfolio.ui.Vorfuehrung.aktiv = false
        // Fixed time zone so that times of day in the images are the same on every machine
        zeitzoneVorher = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Berlin"))
        // No network: every fetch (such as a logo loader that asks data services first) goes to a
        // proxy that refuses the connection immediately, and so falls back to the local image
        proxyVorher = java.net.ProxySelector.getDefault()
        java.net.ProxySelector.setDefault(object : java.net.ProxySelector() {
            override fun select(uri: java.net.URI?): List<java.net.Proxy> =
                listOf(java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", 9)))

            override fun connectFailed(uri: java.net.URI?, sa: java.net.SocketAddress?, ioe: java.io.IOException?) {}
        })
    }

    @org.junit.After
    fun cleanUpTestState() {
        I18n.lang = Lang.DE
        zeitzoneVorher?.let { java.util.TimeZone.setDefault(it) }
        proxyVorher?.let { java.net.ProxySelector.setDefault(it) }
    }

    // Wrapper of every capture: the app's theme, the variant's font scale, fixed width, the app's background
    @Composable
    protected fun Huelle(v: Variante, breite: Dp, inhalt: @Composable () -> Unit) {
        TryfolioTheme(dark = v.dunkel) {
            val dichte = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(dichte.density, fontScale = v.fontScale),
                app.tryfolio.ui.LokaleJetzt provides FESTE_ZEIT_MS,
            ) {
                // Surface provides the text colour as in the app (LocalContentColor); without it text would be black in dark mode
                Surface(
                    modifier = Modifier.testTag(BILD_TAG).width(breite),
                    color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground,
                ) { inhalt() }
            }
        }
    }

    // Shows the content in all variants one after another and saves (record) or compares (verify) one image each.
    // vorher: sets up state outside Compose and waits until asynchronous parts (logos, prices) are done.
    protected fun capture(
        szene: String,
        varianten: List<Variante> = Varianten.alle,
        breite: Dp = bildBreite,
        vorher: (Variante) -> Unit = {},
        nachher: (Variante) -> Unit = {},
        bereit: (Variante) -> Boolean = { true },
        stabil: Boolean = false,
        // Maximum time to wait for a stable image (stabil = true)
        stabilMs: Long = 25_000,
        // Share of deviating pixels up to which an image counts as equal (null: Roborazzi default)
        toleranz: Float? = null,
        // Additionally collects the findings of the accessibility check (name of the scene as location)
        befunde: MutableList<String>? = null,
        // false: no reference image (scene with today's date), only checking; the image goes under app/build/a11y
        bild: Boolean = true,
        // A reference image only for these variants, the others are only checked (image under app/build/a11y)
        bildFuer: (Variante) -> Boolean = { true },
        // true: the scene shows verdicts, the note "Keine Anlageberatung" (no investment advice) must be there (D-12)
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
            // After a tap the press indication (row highlighting) only fades after a while
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            if (stabil) waitUntilStable(stabilMs)
            if (befunde != null) {
                befunde += accessibilityFindings(szene, v)
                if (mitUrteilen) befunde += noInvestmentAdviceFindings(szene, v)
            }
            if (bild && bildFuer(v)) {
                val optionen = if (toleranz == null) provideRoborazziContext().options
                    else RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = toleranz))
                compose.onNodeWithTag(BILD_TAG).captureRoboImage(screenshotPath(szene, v), optionen)
            } else {
                saveCheckImage(szene, v)
            }
        }
    }

    // ------------------------------------------------------------------ Accessibility (see BarrierefreiPruefer)

    internal fun accessibilityInput(): BarrierefreiPruefer.Eingabe {
        val (px, b, h) = nodePixels()
        val wurzelKnoten = compose.onNodeWithTag(BILD_TAG, useUnmergedTree = false).fetchSemanticsNode()
        val ungemergt = compose.onNodeWithTag(BILD_TAG, useUnmergedTree = true).fetchSemanticsNode()
        val dichte = ApplicationProvider.getApplicationContext<Application>().resources.displayMetrics.density
        return BarrierefreiPruefer.Eingabe(wurzelKnoten, ungemergt, dichte, px, b, h)
    }

    // All checks for the variant shown. Controls, labels and colours do not depend on the font scale
    // and are measured only at 1.0; texts (clipping, broken words, orphans) at every size.
    protected fun accessibilityFindings(szene: String, v: Variante): List<String> {
        val e = accessibilityInput()
        val aus = ArrayList<String>()
        aus += BarrierefreiPruefer.textRendering(e, szene, v.anordnung)
        if (v.fontScale == 1.0f) {
            aus += BarrierefreiPruefer.touchTargetSizes(e, szene, v.lang.code)
            aus += BarrierefreiPruefer.placeLabels(e, szene, v.lang.code)
            aus += BarrierefreiPruefer.textContrast(e, szene, v.farbe)
            aus += BarrierefreiPruefer.iconContrast(e, szene, v.farbe)
        } else if (v.fontScale >= 1.9f) {
            aus += BarrierefreiPruefer.touchTargetSizes(e, szene, v.anordnung)
        }
        return aus
    }

    // D-12: in a scene with verdicts the note "Keine Anlageberatung" (EN "Not investment advice") is visible in the tree
    protected fun noInvestmentAdviceFindings(szene: String, v: Variante): List<String> {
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

    // Image of the root without Roborazzi to app/build/a11y/<Szene>/<Szene>_<Variante>.png (for finding lists and reports)
    protected fun saveCheckImage(szene: String, v: Variante) {
        val (px, b, h) = nodePixels()
        val bm = android.graphics.Bitmap.createBitmap(px, b, h, android.graphics.Bitmap.Config.ARGB_8888)
        val datei = File(File(checkOutputDir(), szene), szene + "_" + v.dateiTeil + ".png")
        datei.parentFile?.mkdirs()
        datei.outputStream().use { bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    // Writes a scene's findings to app/build/a11y/befunde/<Name>.txt (basis of the reports)
    protected fun writeFindings(name: String, befunde: List<String>) {
        val datei = File(File(checkOutputDir(), "befunde"), "$name.txt")
        datei.parentFile?.mkdirs()
        datei.writeText(befunde.distinct().sorted().joinToString("\n") + "\n")
    }

    private fun checkOutputDir(): File = File(System.getProperty("tryfolio.a11y.dir") ?: "build/a11y")

    // Known findings (state at setup, see report): app/src/test/resources/barrierefrei-bekannt.txt, one key per line
    // (text before " | "), comments with #. New findings and fixed known findings make the test fail (like EinzeiligBildTest).
    // With the environment variable TRYFOLIO_A11Y_NEU=1 nothing fails, the findings are then only in build/a11y/befunde
    // (pruefgang/bekannt-uebernehmen.py turns them into the list).
    private fun knownFindingsText(): String =
        BildTestBasis::class.java.classLoader!!.getResourceAsStream("barrierefrei-bekannt.txt")?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()

    private fun knownFindings(): Set<String> =
        knownFindingsText().lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()

    // szenen: names that the keys of this test begin with (first word)
    protected fun finishAccessibilityRun(name: String, szenen: Collection<String>, gefunden: List<String>, vergleichen: Boolean = true) {
        writeFindings(name, gefunden)
        if (!vergleichen) return
        if (System.getenv("TRYFOLIO_A11Y_NEU") != null) return
        // As long as the list is not set up (marker "barrierefrei-eingerichtet" in the header), it is only written, not compared
        if (!knownFindingsText().contains("barrierefrei-eingerichtet")) return
        val bekannt = knownFindings().filter { b -> szenen.any { b.startsWith("$it ") } }.toSet()
        reconcileFindings(gefunden, bekannt)
    }

    // Like aufnehmen, but without an image: the content is there in all variants, the test may then check it in pruefung
    protected fun verify(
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

    protected fun rootOf(): SemanticsNodeInteraction = compose.onNodeWithTag(BILD_TAG)

    // Waits until the image no longer changes three times in a row (asynchronously loaded logos, evaluations)
    private fun waitUntilStable(hoechstensMs: Long = 25_000) {
        val ende = System.currentTimeMillis() + hoechstensMs
        var letzter: Int? = null
        var gleich = 0
        while (System.currentTimeMillis() < ende) {
            compose.waitForIdle()
            val h = nodePixels().first.contentHashCode()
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

    // Pixels of the image of the root (width, height, ARGB per pixel), drawn from the window view. Compose captureToImage does not work
    // here (PixelCopy does not exist in Robolectric), Roborazzi draws the view as well.
    protected fun nodePixels(): Triple<IntArray, Int, Int> {
        @Suppress("UNCHECKED_CAST")
        val regel = compose as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, ComponentActivity>
        val ansicht = regel.activity.window.decorView
        val grenzen = rootOf().fetchSemanticsNode().boundsInWindow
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

    // All texts in the tree (without merging) with their layout; non-breaking spaces count as spaces
    private fun textNodes(): List<Triple<String, TextLayoutResult, androidx.compose.ui.unit.IntSize>> =
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes().mapNotNull { n ->
                val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: return@mapNotNull null
                val ergebnisse = ArrayList<TextLayoutResult>()
                n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(ergebnisse)
                ergebnisse.firstOrNull()?.let { Triple(text.replace(' ', ' '), it, n.size) }
            }

    // Findings for texts that are not single-line or missing from the tree, as "Schluessel | Einzelheiten" (key: location,
    // language, font scale and text, without light or dark); empty if everything is single-line.
    // The line count comes from the height of the drawn text box divided by the line height, not from
    // lineCount alone: when measuring the width (IntrinsicSize, weight) Compose also remembers intermediate results.
    // Overflow: the line is wider than the text box (cut off).
    protected fun fitsOneLine(erwartet: Collection<String>, wo: String, v: Variante): List<String> {
        val knoten = textNodes()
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

    // Compares the findings with the known ones (state when these tests were set up, named in the report): new findings
    // and fixed known findings make the test fail. A fixed entry is removed from the list.
    protected fun reconcileFindings(gefunden: List<String>, bekannt: Set<String> = emptySet()) {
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

        // Fixed point in time of the image tests: 30.11.2026 21:03 Europe/Berlin (LokaleJetzt) so that no image depends on the day
        const val FESTE_ZEIT_MS = 1_796_068_980_000L

        fun screenshotPath(szene: String, v: Variante): String = screenshotPath(szene, v.dateiTeil)

        fun screenshotPath(szene: String, teil: String): String {
            val basis = System.getProperty("roborazzi.output.dir") ?: "src/test/screenshots"
            return File(File(basis, szene), szene + "_" + teil + ".png").path
        }
    }
}
