package app.tryfolio.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import app.tryfolio.AktienfinderSpeicher
import app.tryfolio.data.Lang
import app.tryfolio.data.WidgetZiel
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.NewsRepository
import app.tryfolio.market.Rss
import app.tryfolio.plattform.Plattform
import app.tryfolio.ui.Vorfuehrung
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File
import kotlin.time.Duration.Companion.minutes

// Images for the README without a window: the same subjects in German and English, height in the aspect ratio of a
// phone (9 : 20). Sample portfolio with a neutral name, real prices from the network. No third-party content appears:
// the demo replaces company logos, photos of people and market pictures with letters, and the news page
// shows made-up sample rows instead of real headlines. Images and sequence (readmebilder.txt) under
// build/testbilder, names readme-<sprache>-<motiv>.png. Only with -Ptryfolio.readme=alle.
@OptIn(ExperimentalTestApi::class)
class ReadmeBilderOberflaecheTest : RundgangBasis("readmebilder.txt") {

    private lateinit var sprache: String

    // Capture only these subjects, null for all.
    private var nur: Set<String>? = null

    private fun DesktopComposeUiTest.pictureOf(motiv: String) = takeShot("readme-$sprache-$motiv")

    // Fresh app with sample portfolio: seven well-known stocks held for a year, one savings plan, two stocks on the watchlist.
    private fun DesktopComposeUiTest.launchSamplePortfolio(lang: Lang): DesktopContainer {
        mainClock.autoAdvance = false
        val ordner = File(System.getProperty("tryfolio.daten") ?: "build/testdaten", "readme-$lang-" + System.currentTimeMillis())
        Plattform.init(ordner)
        val c = DesktopContainer(ordner)
        I18n.lang = lang
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) { DesktopApp(c) }
        }
        runBlocking { c.settings.update { it.copy(onboarded = true, guidePending = false, ok13107 = true, ownerName = "Alex", language = lang, languageAuto = false) } }
        c.state.reset(10_000.0, announce = false)
        val vorEinemJahr = System.currentTimeMillis() - 365L * 86_400_000
        listOf(
            Triple("AAPL", "Apple", 18.0 to 190.0), Triple("MSFT", "Microsoft", 10.0 to 380.0),
            Triple("NVDA", "NVIDIA", 45.0 to 105.0), Triple("AMZN", "Amazon", 12.0 to 175.0),
            Triple("GOOGL", "Alphabet", 25.0 to 150.0), Triple("ASML.AS", "ASML", 3.0 to 650.0),
            Triple("V", "Visa", 8.0 to 270.0),
        ).forEach { (s, n, mp) -> c.state.importPosition(s, n, mp.first, mp.second, vorEinemJahr) }
        c.state.addPlan("AAPL", "Apple", 100.0, 1)
        c.state.toggleWatch("SAP.DE")
        c.state.toggleWatch("TSLA")
        c.state.start()
        c.state.resume()
        assertTrue("Depot", awaitText(S.investments, ms = 30_000))
        sleepMillis(30_000) { c.state.quotes.value.keys.containsAll(listOf("AAPL", "NVDA", "V")) }
        timeOf(4000)
        c.state.clearToast()
        return c
    }

    // Scrolls the list with the anchor until text is at most oben pixels below the top edge.
    private fun DesktopComposeUiTest.scrollUntil(text: String, anker: String, oben: Float = 160f) {
        val liste = runCatching {
            onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasText(anker)))
                .fetchSemanticsNodes().maxByOrNull { it.size.height }!!.id
        }.getOrNull() ?: return
        repeat(40) {
            val top = onAllNodesWithText(text).fetchSemanticsNodes().map { it.boundsInRoot.top }.filter { it >= -1000f }.minOrNull()
            if (top != null && top <= oben) {
                // Take back if the row has slid under the header
                if (top < oben - 100f) runCatching { onAllNodes(SemanticsMatcher("Liste") { it.id == liste })[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, top - oben) } }
                timeOf(600)
                return
            }
            val schritt = if (top != null) minOf(500f, top - oben + 10f) else 500f
            runCatching { onAllNodes(SemanticsMatcher("Liste") { it.id == liste })[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, schritt) } }
            timeOf(250)
        }
        timeOf(600)
    }

    // Open a tile of the start page.
    private fun DesktopComposeUiTest.tileFor(titel: String) {
        scrollToNode(titel, S.investments)
        showTile(titel)
        tapText(titel)
        timeOf(2000)
    }

    // Back to the start page: Escape as often as until nobody takes it any more.
    private fun DesktopComposeUiTest.homeScreenStub() {
        repeat(8) { if (escape() == "niemand") return }
    }

    // Key of the number pad: the lowest node with this text.
    private fun DesktopComposeUiTest.pressKey(z: String) {
        val knoten = onAllNodesWithText(z)
        val i = knoten.fetchSemanticsNodes().withIndex().maxByOrNull { it.value.boundsInRoot.top }?.index ?: return
        knoten[i].performClick()
        timeOf(400)
    }

    // Made-up sample rows for the news page: no real companies, sources or reports. Loading the feeds
    // waits for the storage lock, which the test holds so that the real headlines do not replace them.
    private fun sampleNews(c: DesktopContainer, lang: Lang): () -> Unit {
        val de = lang == Lang.DE
        val zeilen = if (de) listOf(
            "Beispielbank senkt den Zins für Tagesgeld ab dem Quartalsende" to "Beispiel Kurier",
            "Musterwerke erwarten im Herbst mehr Aufträge aus dem Ausland" to "Muster Börsenblatt",
            "Notenbank im Beispielland lässt den Leitzins unverändert" to "Beispiel Kurier",
            "Ölpreis im Beispielhandel gibt zum Wochenschluss leicht nach" to "Demo Finanzen",
            "Testhandel AG hebt die Prognose für das laufende Jahr an" to "Muster Börsenblatt",
            "Beispielstadt plant neue Straßenbahnlinie, Bauzeit drei Jahre" to "Demo Finanzen",
            "Sparquote im Beispielland steigt auf den höchsten Stand seit Jahren" to "Beispiel Kurier",
            "Demo-Energie baut Ladenetz für Elektroautos weiter aus" to "Muster Börsenblatt",
            "Musterland meldet moderates Wachstum im zweiten Quartal" to "Demo Finanzen",
            "Beispielfonds startet mit Schwerpunkt auf nachhaltigen Anleihen" to "Beispiel Kurier",
        ) else listOf(
            "Example Bank lowers its savings rate from the end of the quarter" to "Example Courier",
            "Sample Works expects more export orders this autumn" to "Sample Ledger",
            "Central bank of Exampleland keeps its policy rate unchanged" to "Example Courier",
            "Oil price in sample trading eases at the end of the week" to "Demo Finance",
            "Test Retail Corp raises its outlook for the current year" to "Sample Ledger",
            "Example City plans a new tram line, three years of construction" to "Demo Finance",
            "Savings rate in Exampleland climbs to its highest level in years" to "Example Courier",
            "Demo Energy keeps expanding its charging network for electric cars" to "Sample Ledger",
            "Sampleland reports moderate growth in the second quarter" to "Demo Finance",
            "Example Fund launches with a focus on sustainable bonds" to "Example Courier",
        )
        val jetzt = System.currentTimeMillis()
        val eintraege = zeilen.mapIndexed { i, (titel, herausgeber) ->
            Rss.Eintrag(
                titel = titel, link = "https://example.org/beispiel/${lang.name.lowercase()}/$i", zeit = jetzt - (i + 1) * 17 * 60_000L,
                herausgeber = herausgeber, quelle = herausgeber, kategorien = setOf(Rss.Kategorie.MAERKTE),
            )
        }
        val repo = c.state.news
        val feld = NewsRepository::class.java.getDeclaredField("_stand").apply { isAccessible = true }
        val sperreFeld = NewsRepository::class.java.getDeclaredField("lock").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val fluss = feld.get(repo) as MutableStateFlow<NewsRepository.Stand>
        val sperre = sperreFeld.get(repo) as Mutex
        runBlocking { sperre.lock() }
        fluss.value = NewsRepository.Stand(eintraege, jetzt, false)
        return { runCatching { sperre.unlock() } }
    }

    // One subject without aborting the whole run: errors end up in the log.
    private fun DesktopComposeUiTest.motifImage(name: String, schritte: DesktopComposeUiTest.() -> Unit) {
        if (nur != null && name !in nur!!) return
        jotDown("Motiv $name")
        runCatching { schritte() }.onFailure { jotDown("Motiv $name fehlgeschlagen: $it") }
    }

    private fun DesktopComposeUiTest.motifs(lang: Lang) {
        sprache = if (lang == Lang.DE) "de" else "en"
        val jahr = if (lang == Lang.DE) "1J" else "1Y"
        val c = launchSamplePortfolio(lang)

        motifImage("depot") {
            tapText(jahr)
            timeOf(6000)
            pictureOf("depot")
            scrollUntil(S.investments, S.investments, oben = 120f)
            timeOf(3000)
            pictureOf("positionen")
            scrollToNode(S.watchlist, S.investments)
            pictureOf("kacheln")
        }

        motifImage("aktie") {
            c.state.jumpTo(WidgetZiel.instrumentLink("AAPL"))
            assertTrue("Seite", awaitText(S.sell, ms = 30_000))
            timeOf(10_000)
            tapText(jahr)
            timeOf(5000)
            pictureOf("aktie")
            tapText(S.indButton)
            tapText(S.indName("macd"))
            sleepMillis(40_000) { da(S.p1BilanzWenig) || da(S.indName("macd"), teil = true) }
            timeOf(4000)
            pictureOf("indikatoren")
            scrollUntil(S.indButton, S.indButton, oben = 300f)
            pictureOf("indikatoren2")
            tapText(S.indName("macd"))
            tapText(S.indButton)
            timeOf(1000)
        }

        motifImage("kaufen") {
            tapText(S.buy)
            timeOf(2500)
            listOf("5", "0", "0").forEach { pressKey(it) }
            timeOf(1500)
            pictureOf("kaufen")
            escape()
        }

        motifImage("behoerden") {
            if (nur != null) {
                c.state.jumpTo(WidgetZiel.instrumentLink("AAPL"))
                assertTrue("Seite", awaitText(S.sell, ms = 30_000))
                timeOf(10_000)
            }
            // The background section is collapsed; the card is the last topic in it
            scrollToNode(S.bwHintergrund, S.indButton)
            tapText(S.bwHintergrund)
            timeOf(1500)
            scrollUntil(S.bhTitel, S.bwHintergrund)
            sleepMillis(90_000) { da(S.bhTitel) && !da(S.loading) }
            timeOf(5000)
            // The card is at the end of the page; the list does not scroll further than the end
            scrollUntil(S.bhTitel, S.bhTitel, oben = 110f)
            pictureOf("behoerden")
        }
        homeScreenStub()

        motifImage("copytrading") {
            tileFor(S.copyTitle)
            assertTrue("Copytrading", awaitText(S.copyLatestTrades, ms = 60_000))
            timeOf(6000)
            pictureOf("copytrading")
            scrollToNode(S.rgTitel, S.copyLatestTrades)
            tapText(S.rgTitel)
            val fertig = sleepMillis(600_000) { da(S.rgPoints("").trim(), teil = true) }
            jotDown("Rangliste gerechnet: $fertig")
            timeOf(4000)
            pictureOf("rangliste")
            escape()
            scrollToNode(S.kaTitel, S.copyLatestTrades)
            tapText(S.kaTitel)
            sleepMillis(180_000) { !da(S.pvLoading) && da("S&P 500", teil = true) }
            timeOf(5000)
            pictureOf("kongress")
        }
        homeScreenStub()

        motifImage("maerkte") {
            tileFor(S.maerkteTitel)
            timeOf(3000)
            listOf("stimmung" to S.widgetStimmung, "ausblick" to S.maerkteAusblick, "trends" to S.trendsTitel).forEach { (n, reiter) ->
                tapText(reiter)
                timeOf(15_000)
                pictureOf(n)
            }
            tapText(S.heatmap)
            // Tiles load (the earlier rising/falling counter has been removed)
            timeOf(60_000)
            timeOf(8000)
            pictureOf("heatmap")
        }
        homeScreenStub()

        motifImage("prognose") {
            tileFor(S.pmTitle)
            sleepMillis(60_000) { !da(S.pmLoading) && (da(" %", teil = true) || da("\u00A0%", teil = true)) }
            timeOf(6000)
            pictureOf("prognose")
            tapText(S.pmGross)
            timeOf(1500)
            sleepMillis(90_000) { !da(S.pmLoading) }
            timeOf(6000)
            pictureOf("wetten")
        }
        homeScreenStub()

        motifImage("aktienfinder") {
            tileFor(S.afTitel)
            sleepMillis(180_000) { !da(S.afLaedt) && AktienfinderSpeicher.daten.isNotEmpty() }
            sleepMillis(60_000) { !da(S.afDetailsLaedt) }
            timeOf(3000)
            pictureOf("aktienfinder")
        }
        homeScreenStub()

        motifImage("analytics") {
            tileFor(S.analytics)
            timeOf(3000)
            pictureOf("analytics")
            tapText(S.toolsTitle)
            timeOf(2000)
            pictureOf("werkzeuge")
            tapText(S.ptTitle("PERFORMANCE"))
            timeOf(12_000)
            pictureOf("performance")
        }
        homeScreenStub()

        motifImage("news") {
            val freigeben = sampleNews(c, lang)
            try {
                tileFor(S.news)
                sleepMillis(30_000) { c.state.news.stand.value.eintraege.isNotEmpty() }
                timeOf(3000)
                tapText(S.newsProvider(Rss.Anbieter.ALLE))
                timeOf(3000)
                pictureOf("news")
            } finally { freigeben() }
        }
        jotDown("fertig $sprache")
        c.endIt()
    }

    // Runs only on request (-Ptryfolio.readme=alle or subjects with commas), otherwise skipped: the run takes a long time.
    private fun DesktopComposeUiTest.onRequest(lang: Lang) {
        val wahl = System.getProperty("tryfolio.readme")
        Assume.assumeTrue("ohne -Ptryfolio.readme", wahl != null)
        nur = wahl!!.takeIf { it != "alle" }?.split(',')?.map { it.trim() }?.toSet()
        // As in the photo run of the quick guide: no third-party logos, photos of people or market pictures
        Vorfuehrung.aktiv = true
        try { motifs(lang) } finally { Vorfuehrung.aktiv = false }
    }

    @Test
    fun readmeImagesDe() = runDesktopComposeUiTest(width = 840, height = 1867, testTimeout = 30.minutes) { onRequest(Lang.DE) }

    @Test
    fun readmeImagesEn() = runDesktopComposeUiTest(width = 840, height = 1867, testTimeout = 30.minutes) { onRequest(Lang.EN) }
}
