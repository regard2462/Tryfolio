package app.tryfolio.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.ui.Fmt
import app.tryfolio.market.Prognose
import app.tryfolio.market.Rss
import app.tryfolio.plattform.Browser
import app.tryfolio.plattform.Plattform
import app.tryfolio.plattform.ZurueckVerteiler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URI
import javax.imageio.ImageIO
import kotlin.time.Duration.Companion.minutes

// The whole desktop app without a window: UI in an invisible image (420 x 900 dp, double density),
// real data from the network, fresh test folder under build/. The browser does not open (tryfolio.browser=aus).
// Screenshots and sequence log end up in build/testbilder. The test clock runs by hand with real time,
// because permanent animations such as the live dot would make a "wait until everything is idle" never end.
// From 0.84 Yahoo and other sources that require consent are off without consent; the tours need the prices
internal fun consentToAll(): String = app.tryfolio.engine.Quellenwahl.text(app.tryfolio.engine.Quellenwahl.consentSources().map { it.schluessel }.toSet())

@OptIn(ExperimentalTestApi::class)
abstract class RundgangBasis(protokollDatei: String) {
    protected val bilder = File(System.getProperty("tryfolio.bilder") ?: "build/testbilder").apply { mkdirs() }
    protected val protokoll = File(bilder, protokollDatei).apply { writeText("") }

    init {
        // If a tour hangs, all threads are in the log after 20 minutes. Without this the run only ends
        // with Gradle's time limit without a hint.
        Thread {
            try { Thread.sleep(20 * 60_000L) } catch (_: InterruptedException) { return@Thread }
            val sb = StringBuilder("Waechter: Test laeuft seit 20 Minuten, Threads:\n")
            Thread.getAllStackTraces().forEach { (th, st) ->
                sb.append("--- ").append(th.name).append(' ').append(th.state).append('\n')
                st.take(30).forEach { sb.append("    at ").append(it).append('\n') }
            }
            runCatching { protokoll.appendText(sb.toString()) }
        }.apply { isDaemon = true; name = "Waechter" }.start()
    }
    protected val start = System.currentTimeMillis()

    @org.junit.After fun resetConsent() { app.tryfolio.engine.Quellenwahl.setConsents(emptySet()) }

    protected fun jotDown(text: String) = protokoll.appendText("%6.1f s  %s\n".format((System.currentTimeMillis() - start) / 1000.0, text))

    protected fun DesktopComposeUiTest.timeOf(ms: Long) {
        var rest = ms
        while (rest > 0) {
            val t = minOf(rest, 50L)
            Thread.sleep(t)
            mainClock.advanceTimeBy(t)
            rest -= t
        }
    }

    protected fun DesktopComposeUiTest.takeShot(name: String) {
        timeOf(300)
        // Whole scene, including open sheets with their own root.
        ImageIO.write(captureToImage().toAwtImage(), "png", File(bilder, "$name.png"))
        jotDown("Foto $name")
    }

    protected fun DesktopComposeUiTest.da(text: String, teil: Boolean = false) =
        onAllNodesWithText(text, substring = teil).fetchSemanticsNodes().isNotEmpty()

    // Scroll a horizontal bar to an entry that is still outside the image.
    // If the anchor has already scrolled out of the bar (and is no longer built), all horizontal bars are tried in turn.
    protected fun DesktopComposeUiTest.closeBar(text: String, anker: String) {
        val waagerecht = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)
        val mitAnker = runCatching { onAllNodes(waagerecht and hasAnyDescendant(hasText(anker))).fetchSemanticsNodes().map { it.id } }.getOrDefault(emptyList())
        // Only innermost bars, a pager with bars inside stays put
        val alle = runCatching { onAllNodes(waagerecht and !hasAnyDescendant(waagerecht)).fetchSemanticsNodes().map { it.id } }.getOrDefault(emptyList())
        for (leiste in (mitAnker + alle).distinct()) {
            for (richtung in listOf(-250f, 250f)) repeat(12) {
                if (visibleHorizontally(text)) return
                runCatching { onAllNodes(SemanticsMatcher("Leiste") { it.id == leiste })[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(richtung, 0f) } }
                timeOf(250)
            }
        }
    }

    // In small steps like a real hand.
    protected fun DesktopComposeUiTest.dragMouse(von: Offset, dx: Float) {
        onAllNodes(isRoot())[0].performMouseInput {
            moveTo(von)
            press()
            repeat(20) { moveBy(Offset(dx / 20f, 0f)); advanceEventTime(16) }
            release()
        }
        jotDown("Maus gezogen ab $von um $dx")
        timeOf(1500)
    }

    protected fun DesktopComposeUiTest.visibleHorizontally(text: String) =
        onAllNodesWithText(text).fetchSemanticsNodes().any { n -> n.boundsInRoot.let { it.width > 0f && it.left >= 0f && it.right <= 840f } }

    protected fun DesktopComposeUiTest.isShown(text: String, teil: Boolean = false) =
        onAllNodesWithText(text, substring = teil).fetchSemanticsNodes().any { n -> n.boundsInRoot.let { it.width > 0f && it.top >= 0f && it.bottom <= 1700f } }

    protected fun DesktopComposeUiTest.sleepMillis(ms: Long = 30_000, bedingung: () -> Boolean): Boolean {
        val ende = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < ende) {
            if (runCatching(bedingung).getOrDefault(false)) return true
            timeOf(150)
        }
        return false
    }

    protected fun DesktopComposeUiTest.awaitText(text: String, teil: Boolean = false, ms: Long = 30_000): Boolean =
        sleepMillis(ms) { da(text, teil) }.also { jotDown("warte „$text“: $it") }

    // With several matches the first one in the image, because the pager keeps neighbouring pages ready.
    protected fun DesktopComposeUiTest.tapText(text: String, teil: Boolean = false) {
        val knoten = onAllNodesWithText(text, substring = teil)
        val i = knoten.fetchSemanticsNodes().indexOfFirst { n ->
            val b = n.boundsInRoot
            b.left >= 0f && b.right <= 840f && b.top >= 0f && b.bottom <= 1800f && b.width > 0f
        }.coerceAtLeast(0)
        jotDown("Treffer „$text“: " + knoten.fetchSemanticsNodes().joinToString { it.boundsInRoot.toString() } + " -> $i")
        // Outside the image (such as a tab that moves with the pager) no mouse click takes hold: then the click action itself
        val unsichtbar = knoten.fetchSemanticsNodes().getOrNull(i)?.boundsInRoot?.width?.let { it <= 0f } ?: false
        val klick = runCatching { if (unsichtbar) knoten[i].performSemanticsAction(SemanticsActions.OnClick) }.isSuccess && unsichtbar
        if (!klick) knoten[i].performClick()
        jotDown("tippe „$text“")
        timeOf(600)
    }

    // Tap a button without text via its description. False if it is not there.
    protected fun DesktopComposeUiTest.tapIcon(beschreibung: String): Boolean {
        val knoten = onAllNodesWithContentDescription(beschreibung)
        val i = knoten.fetchSemanticsNodes().indexOfFirst { n -> n.boundsInRoot.let { it.width > 0f && it.top >= 0f && it.bottom <= 1800f } }
        jotDown("Symbol „$beschreibung“: $i")
        if (i < 0) return false
        knoten[i].performClick()
        timeOf(600)
        return true
    }

    // Escape as in the real window: the key first goes to the UI, open sheets and dialogs close
    // themselves. If nobody takes it there, the window gets it (Main.kt, onKeyEvent) and thus the ZurueckVerteiler.
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    protected fun DesktopComposeUiTest.escape(): String {
        val ergebnis = when {
            scene.sendKeyEvent(KeyEvent(Key.Escape, KeyEventType.KeyDown)) -> "Oberflaeche"
            ZurueckVerteiler.navigateBack() -> "Fenster"
            else -> "niemand"
        }
        jotDown("Escape: $ergebnis")
        timeOf(900)
        return ergebnis
    }

    // Scrolls the list with the anchor until the entry is in the upper half of the image and stays there. Sections above it load
    // later (prices) and push it out of the image: then the list scrolls on. The result is in the log.
    protected fun DesktopComposeUiTest.scrollToNode(text: String, anker: String = S.pvTitle) {
        // Lists only build entries when scrolled to, so push the list with the anchor on step by step.
        val liste = runCatching {
            onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasText(anker)))
                .fetchSemanticsNodes().last().id
        }.getOrNull()
            // If the anchor has already scrolled out of the image (lists then dispose of it), the largest scrollable list is used
            ?: runCatching {
                onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
                    .fetchSemanticsNodes().maxByOrNull { it.boundsInRoot.height }?.id
            }.getOrNull()
        var lage = "nicht gefunden"
        var ruhig = 0
        if (liste != null) for (schritt in 0 until 80) {
            val knoten = onAllNodesWithText(text).fetchSemanticsNodes().map { it.boundsInRoot }.filter { it.width > 0f }
            if (knoten.any { it.top >= 0f && it.top <= 900f && it.bottom <= 1700f }) {
                lage = "im Bild nach $schritt Schritten"
                if (++ruhig >= 3) break
                timeOf(400)
                continue
            }
            if (ruhig > 0) jotDown("scrollToNode „$text“: war im Bild, jetzt " + if (knoten.isEmpty()) "nicht mehr zusammengesetzt" else knoten.joinToString { it.toString() })
            ruhig = 0
            lage = if (knoten.isEmpty()) "noch nicht zusammengesetzt nach $schritt Schritten" else "ausserhalb: " + knoten.joinToString { it.toString() }
            val dy = if (knoten.isNotEmpty() && knoten.all { it.bottom < 0f }) -500f else 500f
            runCatching {
                onAllNodes(SemanticsMatcher("Liste") { it.id == liste })[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dy) }
            }
            timeOf(250)
        }
        jotDown("scrollToNode „$text“: " + (if (liste == null) "Liste mit Anker „$anker“ fehlt" else lage))
        timeOf(600)
    }

    // Tap the first bet pill „Ja 63 %“. False if there is none.
    protected fun DesktopComposeUiTest.tapYesPill(): Boolean {
        val pille = SemanticsMatcher("Ja-Pille") { n ->
            n.config.getOrNull(SemanticsProperties.Text)?.any { Regex("^${S.pmYes} \\S.*%$").matches(it.text) } == true
        }
        val knoten = onAllNodes(pille)
        val n = knoten.fetchSemanticsNodes()
        jotDown("Ja-Pillen: ${n.size}")
        if (n.isEmpty()) return false
        knoten[0].performClick()
        timeOf(800)
        return true
    }

    protected fun DesktopComposeUiTest.escapeInSheet(textImBlatt: String, textDarunter: String): Boolean {
        escape()
        val ok = !da(textImBlatt) && da(textDarunter, teil = true)
        jotDown("Blatt zu, Seite darunter offen: $ok")
        return ok
    }

    // The visible width corresponds to the whole width of the element.
    protected fun DesktopComposeUiTest.fullyVisibleHorizontally(text: String) =
        onAllNodesWithText(text).fetchSemanticsNodes().any { n ->
            n.boundsInRoot.let { it.width > 0f && it.left >= 0f && it.right <= 840f && it.width >= n.size.width - 1f }
        }

    // Pushes the innermost horizontal bar with the tile step by step.
    protected fun DesktopComposeUiTest.showTile(titel: String) {
        // The tiles are stacked; the only horizontal list is then the switch between
        // portfolio, cash and profile, and pushing on it would open the profile.
        if (isShown(titel)) { timeOf(800); return }
        val kacheln = runCatching {
            onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange) and hasAnyDescendant(hasText(titel)))
                .fetchSemanticsNodes().last().id
        }.getOrNull()
        if (kacheln != null) repeat(10) {
            if (fullyVisibleHorizontally(titel)) return@repeat
            runCatching { onAllNodes(SemanticsMatcher("Kacheln") { it.id == kacheln })[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(300f, 0f) } }
            timeOf(250)
        }
        timeOf(800)
    }

    // Fresh app with test portfolio (SAP, Apple) on the start page.
    protected fun DesktopComposeUiTest.launchWithPortfolio(name: String): DesktopContainer {
        mainClock.autoAdvance = false
        val ordner = File(System.getProperty("tryfolio.daten") ?: "build/testdaten", "$name-" + System.currentTimeMillis())
        Plattform.init(ordner)
        val c = DesktopContainer(ordner)
        I18n.lang = Lang.DE
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) { DesktopApp(c) }
        }
        runBlocking { c.settings.update { it.copy(onboarded = true, guidePending = false, ok13107 = true, quellenZustimmung = consentToAll(), quellenHinweisGesehen = true, ownerName = "Alex", language = Lang.DE, languageAuto = false) } }
        c.state.reset(10_000.0, announce = false)
        val vorEinemJahr = System.currentTimeMillis() - 365L * 86_400_000
        c.state.importPosition("SAP.DE", "SAP", 10.0, 180.0, vorEinemJahr)
        c.state.importPosition("AAPL", "Apple", 5.0, 150.0, vorEinemJahr)
        c.state.start()
        c.state.resume()
        assertTrue("Depot", awaitText(S.investments, ms = 30_000))
        // US stocks need the dollar rate; if the first fetch of the exchange rates fails, the next follows after a minute
        jotDown("Kurse da: " + sleepMillis(90_000) { c.state.quotes.value.keys.containsAll(listOf("SAP.DE", "AAPL")) })
        timeOf(2000)
        c.state.clearToast()
        return c
    }

    protected fun DesktopComposeUiTest.forecastSteps(c: DesktopContainer) {
        // Polymarket list, an event with history, a bet with play money, my bets. The prediction markets
        // are a tile of their own.
        assertTrue("Kachel Prognosemaerkte", awaitText(S.pmTitle, ms = 10_000))
        scrollToNode(S.pmTitle, S.investments)
        showTile(S.pmTitle)
        takeShot("17c-start-kacheln")
        tapText(S.pmTitle)
        timeOf(1500)
        takeShot("17d-pm-geoeffnet")
        assertTrue("PM-Liste", sleepMillis(60_000) { !da(S.pmLoading) && (da(S.pmUnreachable) || da(S.pmNoResults) || (da(" %", teil = true) || da("\u00A0%", teil = true))) })
        timeOf(3000)
        takeShot("18-pm-polymarket")
        val ereignis = runBlocking { c.state.prognose.listOfItems(Prognose.Quelle.POLYMARKET, "") }?.ereignisse
            // Only an event that is currently shown, the list is live and can change between two fetches.
            ?.firstOrNull { e -> e.maerkte.firstOrNull()?.let { it.offen && it.seiten[0].kauf in 0.03..0.97 } == true && isShown(e.titel) }
        jotDown("PM-Ereignis: ${ereignis?.titel}")
        var gewettet = false
        if (ereignis != null) {
            tapText(ereignis.titel)
            sleepMillis(30_000) { da(S.pmRules) }
            timeOf(5000)
            takeShot("19-pm-ereignis")
            if (tapYesPill()) {
                assertTrue("Wettblatt", awaitText(S.pmPlaceBet, ms = 5_000))
                takeShot("20-pm-wettblatt")
                tapText(S.pmPlaceBet)
                gewettet = sleepMillis(30_000) { c.state.account.value.wetten.any { it.offen } }
                jotDown("Wette platziert: $gewettet")
                timeOf(1500)
                takeShot("20b-pm-gewettet")
                if (da(S.pmPlaceBet)) escape()
            }
            escape()
            takeShot("20c-pm-zurueck")
        }
        tapText(S.pmMyBets, teil = true)
        timeOf(2000)
        takeShot("21-pm-meine-wetten")
        if (gewettet) {
            scrollToNode(ereignis!!.titel, S.pmHistory)
            takeShot("21b-pm-meine-wetten-liste")
            assertTrue("Wette in Meine Wetten", sleepMillis(10_000) { da(ereignis.titel) })
        }
        tapText("Kalshi")
        sleepMillis(60_000) { !da(S.pmLoading) && (da(S.pmUnreachable) || da(S.pmNoResults) || (da(" %", teil = true) || da("\u00A0%", teil = true))) }
        timeOf(3000)
        takeShot("22-pm-kalshi")
        escape()
    }
}

// Tour through the whole UI. Prediction Markets run in PrognoseOberflaecheTest.
@OptIn(ExperimentalTestApi::class)
class DesktopOberflaecheTest : RundgangBasis("ablauf.txt") {
    @Test
    fun tourThroughScreens() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        mainClock.autoAdvance = false
        val ordner = File(System.getProperty("tryfolio.daten") ?: "build/testdaten", "lauf-" + System.currentTimeMillis())
        Plattform.init(ordner)
        val c = DesktopContainer(ordner)
        I18n.lang = Lang.DE
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) { DesktopApp(c) }
        }

        // New installation: setup
        assertTrue("Einrichtung", awaitText(S.welcome, teil = true, ms = 30_000))
        takeShot("01-einrichtung")

        // Test portfolio without setup: two positions, one stock on the watchlist.
        runBlocking { c.settings.update { it.copy(onboarded = true, guidePending = false, ok13107 = true, quellenZustimmung = consentToAll(), quellenHinweisGesehen = true, ownerName = "Alex", language = Lang.DE, languageAuto = false) } }
        c.state.reset(10_000.0, announce = false)
        val vorEinemJahr = System.currentTimeMillis() - 365L * 86_400_000
        c.state.importPosition("SAP.DE", "SAP", 10.0, 180.0, vorEinemJahr)
        c.state.importPosition("AAPL", "Apple", 5.0, 150.0, vorEinemJahr)
        c.state.toggleWatch("NVDA")
        c.state.start()
        c.state.resume()
        assertTrue("Depot", awaitText("Watchlist"))
        sleepMillis(20_000) { c.state.quotes.value.containsKey("SAP.DE") }
        // US stocks need the dollar rate; if the first fetch of the exchange rates fails, the next follows after a minute
        sleepMillis(90_000) { c.state.quotes.value.containsKey("AAPL") }
        timeOf(2000)
        c.state.clearToast()
        timeOf(500)
        takeShot("02-depot")

        // Drag below the chart, the chart drags itself.
        dragMouse(von = Offset(700f, 1290f), dx = -500f)
        takeShot("02b-cash-per-maus")
        val aufCash = isShown(S.statistics, teil = true) || isShown(S.transactions, teil = true)
        jotDown("Cash per Maus: $aufCash")
        dragMouse(von = Offset(140f, 240f), dx = 500f)
        assertTrue("Zurueck auf Portfolio", sleepMillis(5_000) { da(S.handeln) }) // Pill is below the visibility limit of isShown()

        // Tapping the portfolio value switches to US dollars, tapping again back to euros.
        val wechsel = SemanticsMatcher("Waehrungswechsel") { SemanticsActions.OnClick in it.config && it.config[SemanticsActions.OnClick].label == S.switchCurrency }
        onAllNodes(wechsel)[0].performClick()
        assertTrue("Dollar", sleepMillis(20_000) { Fmt.inUsd && da(" $", teil = true) })
        timeOf(1500)
        takeShot("02c-depot-dollar")
        tapText("Cash")
        timeOf(1000)
        takeShot("02d-cash-dollar")
        tapText(S.portfolio)
        timeOf(800)
        onAllNodes(wechsel)[0].performClick()
        assertTrue("Euro", sleepMillis(10_000) { !Fmt.inUsd })
        timeOf(800)

        // News: tile next to the watchlist, categories, back with Escape.
        tapText("News")
        assertTrue("News-Seite", awaitText("tagesschau"))
        closeBar("Notenbanken", "tagesschau")
        assertTrue("Reiter Notenbanken", awaitText("Notenbanken", ms = 5_000))
        sleepMillis(45_000) { c.state.news.stand.value.eintraege.size > 20 }
        timeOf(1000)
        takeShot("03-news")
        val schlagzeilen = c.state.news.stand.value.eintraege.size
        jotDown("Schlagzeilen: $schlagzeilen")
        val wichtige = Rss.selectImportantNews(c.state.news.stand.value.eintraege)
        jotDown("Wichtige Meldungen: ${wichtige.size} von $schlagzeilen: " +
            c.state.news.stand.value.eintraege.filter { it.link in wichtige }.take(8).joinToString(" | ") { it.titel })
        // Swipe with the mouse from „Alle“ to Yahoo Finance, the pill moves along.
        dragMouse(von = Offset(600f, 1000f), dx = -420f)
        takeShot("03b-news-gewischt")
        closeBar("Notenbanken", "tagesschau")
        tapText("Notenbanken")
        takeShot("04-news-notenbanken")
        tapText("EZB")
        takeShot("04b-news-notenbanken-ezb")
        closeBar("Yahoo Finance", "Notenbanken")
        tapText("Yahoo Finance")
        takeShot("04c-news-yahoo")
        // Services with own key: without a key the way to the access page is there.
        closeBar("The Guardian", "Yahoo Finance")
        tapText("The Guardian")
        assertTrue("Guardian ohne Schluessel", awaitText(S.newsKeyEnter, ms = 5_000))
        takeShot("04d-news-guardian-ohne-schluessel")
        tapText(S.newsKeyEnter)
        assertTrue("Zugaenge", awaitText(S.zgTitle, ms = 5_000))
        timeOf(800)
        takeShot("04e-zugaenge")
        escape()
        timeOf(600)
        closeBar("Notenbanken", "Yahoo Finance")
        tapText("Notenbanken")

        // Text read directly from the page, otherwise the note with „Im Browser öffnen“.
        val erste = c.state.news.stand.value.eintraege.firstOrNull { "ezb" in it.quellen && runCatching { isShown(it.titel) }.getOrDefault(false) }
        jotDown("Meldung: ${erste?.titel}")
        if (erste != null) {
            tapText(erste.titel)
            awaitText("Im Browser öffnen", ms = 20_000)
            timeOf(5000)
            takeShot("05-news-artikel")
            assertTrue("Escape schliesst nur das Artikelblatt", escapeInSheet(S.openInBrowser, "Notenbanken"))
        }
        escape()

        // Copytrading: Congress with real filings, person, investors, strategies. Own tile.
        // The tiles are below the positions: scroll there first, otherwise the tile is below the edge of the image
        scrollToNode(S.copyTitle, S.investments)
        showTile(S.copyTitle)
        assertTrue("Kachel Copytrading", awaitText(S.copyTitle, ms = 10_000))
        tapText(S.copyTitle)
        timeOf(4000)
        takeShot("10-copy-start")
        assertTrue("Copytrading", awaitText(S.copyLatestTrades, ms = 60_000))
        timeOf(3000)
        takeShot("11-copy-kongress")
        onAllNodes(hasSetTextAction())[0].performTextInput("Pelosi")
        timeOf(1500)
        takeShot("11b-copy-suche")
        val pelosi = sleepMillis(20_000) { da("Nancy Pelosi") }
        jotDown("Pelosi im Verzeichnis: $pelosi")
        if (pelosi) {
            tapText("Nancy Pelosi")
            sleepMillis(60_000) { da(S.copyMostTraded) }
            timeOf(5000)
            takeShot("12-copy-pelosi")
            scrollToNode(S.pvTitle, "Nancy Pelosi")
            sleepMillis(120_000) { da(S.pvTitle) && !da(S.pvLoading) }
            timeOf(3000)
            takeShot("12b-copy-pelosi-verlauf")
            jotDown("Pelosi-Verlauf: " + listOf(S.pvNone, S.pvCongressNoBuys).firstOrNull { da(it) }.let { it ?: "Graph" })
            if (tapIcon(S.calToggle)) {
                assertTrue("Kalender der Geschaefte", awaitText(S.ptBuys, ms = 10_000))
                timeOf(1500)
                takeShot("12c-copy-pelosi-kalender")
                tapIcon(S.calToggle)
            }
            tapText(S.copyReplicate)
            timeOf(1500)
            takeShot("13-copy-nachbilden")
            escape()
            // Options as sub-branches of the current positions.
            scrollToNode(S.copyPositionsTitle, "Nancy Pelosi")
            jotDown("Pelosi-Positionen: " + da(S.copyPositionsTitle))
            if (da(S.copyPositionsTitle) && tapIcon(S.copyPartsToggle(false))) {
                jotDown("Pelosi-Unterzweige: " + da(S.copyPartShares))
                timeOf(1500)
                takeShot("12d-copy-pelosi-positionen")
            }
            escape()
        }
        // Senate and government: bundled snapshots, person pages with history, the Vice President's holdings.
        val senatDaten = app.tryfolio.market.Politik.senatorHit(app.tryfolio.plattform.Plattform.asset("copytrading/senat.json").decodeToString())
        assertTrue("Senatsdaten", senatDaten != null)
        tapText(S.copySenate)
        // The introduction is at the end of the list, the newest trades at the top.
        assertTrue("Senat", awaitText(S.copyLatestTrades, ms = 10_000))
        timeOf(1500)
        takeShot("13b-copy-senat")
        val senator = app.tryfolio.market.Politik.personsOf(senatDaten!!, System.currentTimeMillis()).first().name
        jotDown("Senat, aktivste Person: $senator")
        scrollToNode(senator, S.copyLatestTrades)
        tapText(senator)
        sleepMillis(30_000) { da(S.copyMostTraded) }
        scrollToNode(S.pvTitle, senator)
        sleepMillis(120_000) { da(S.pvTitle) && !da(S.pvLoading) }
        timeOf(3000)
        takeShot("13c-copy-senator")
        escape()
        tapText(S.copyGovernment)
        timeOf(1500)
        takeShot("13d-copy-regierung")
        if (sleepMillis(5_000) { da("Donald J. Trump") }) {
            tapText("Donald J. Trump")
            // With photo and long note „Meistgehandelt“ (most traded) is below the image: first metrics, then scroll there.
            assertTrue("Trump", awaitText(S.copyBuysEst, ms = 30_000))
            timeOf(3000)
            takeShot("13e-copy-trump")
            // Truth Social: page with the posts from the archive „Trump's Truth“.
            assertTrue("Truth Social", awaitText(S.truthTitle, ms = 10_000))
            tapText(S.truthTitle)
            // Posts are recognised by their time. „Aeltere Beitraege“ (older posts) is only at the end of the list.
            val beitrag = SemanticsMatcher("Beitragszeit") { n ->
                n.config.getOrNull(SemanticsProperties.Text)?.any { Regex("^\\d{2}\\.\\d{2}\\.\\d{4}, \\d{2}:\\d{2}").containsMatchIn(it.text) } == true
            }
            assertTrue("Archiv", sleepMillis(45_000) { onAllNodes(beitrag).fetchSemanticsNodes().isNotEmpty() || da(S.truthNone) })
            jotDown("Truth Social: " + if (da(S.truthNone)) "Archiv nicht erreichbar" else "${onAllNodes(beitrag).fetchSemanticsNodes().size} Beitraege sichtbar")
            timeOf(3000)
            takeShot("13e2-copy-truth")
            escape()
            assertTrue("zurueck bei Trump", awaitText(S.copyBuysEst, ms = 10_000))
            scrollToNode(S.pvTitle, S.copyBuysEst)
            sleepMillis(180_000) { da(S.pvTitle) && !da(S.pvLoading) }
            timeOf(3000)
            takeShot("13f-copy-trump-verlauf")
            // Precomputed history from annual disclosure and individual filings.
            assertTrue("Hinweis zum Praesidentenverlauf", da("aus der Jahresmeldung, ", teil = true))
            if (tapIcon(S.calToggle)) {
                assertTrue("Kalender beim Praesidenten", awaitText(S.ptBuys, ms = 10_000))
                timeOf(1500)
                takeShot("13f2-copy-trump-kalender")
                tapIcon(S.calToggle)
            }
            // The anchor is the portfolio history: after scrolling there, the metrics („Kaeufe (geschaetzt)“) lie outside the
            // composed entries, then scrollToNode would not find the list and would never scroll.
            // The history is still computing and pushes the list on; if the row does not stay put, the next attempt scrolls again
            var meistgehandelt = false
            for (versuch in 0 until 4) {
                scrollToNode(S.copyMostTraded, S.pvTitle)
                if (awaitText(S.copyMostTraded, ms = 8_000)) { meistgehandelt = true; break }
            }
            assertTrue("Trump meistgehandelt", meistgehandelt)
            jotDown("Trump: Meistgehandelt sichtbar")
            escape()
        }
        if (sleepMillis(3_000) { da("JD Vance") }) {
            tapText("JD Vance")
            assertTrue("Vance", awaitText(S.copyHoldings, ms = 10_000))
            timeOf(3000)
            takeShot("13g-copy-vance")
            escape()
        }
        tapText(S.copyInvestors)
        timeOf(1500)
        takeShot("14-copy-investoren")
        tapText("Warren Buffett")
        assertTrue("Buffett", awaitText(S.copyHoldings, ms = 10_000))
        timeOf(5000)
        takeShot("15-copy-buffett")
        scrollToNode(S.pvTitle, "Warren Buffett")
        sleepMillis(60_000) { !da(S.pvLoading) }
        timeOf(3000)
        takeShot("15b-copy-buffett-verlauf")
        tapText("+ " + S.pvCompare)
        timeOf(1200)
        takeShot("15c-vergleich-auswahl")
        tapText("S&P 500")
        timeOf(600)
        escape()
        sleepMillis(30_000) { da("S&P 500") && !da("S&P 500 …", teil = true) }
        timeOf(3000)
        takeShot("15d-buffett-mit-sp500")
        // Return per risk (Sharpe ratio) and others per line, beta against the S&P 500.
        scrollToNode(S.pvMoreStats, "Warren Buffett")
        tapText(S.pvMoreStats)
        assertTrue("Kennzahlen", awaitText("Rendite je Risiko", teil = true, ms = 10_000))
        assertTrue("Beta gegen S&P 500", awaitText("Beta", teil = true, ms = 10_000))
        timeOf(1000)
        takeShot("15d2-buffett-kennzahlen")
        scrollToNode(S.pvMoves, "Warren Buffett")
        timeOf(800)
        takeShot("15e-buffett-quartale")
        escape()
        // The row is at the end of the investors' list and is only built when scrolled to
        scrollToNode(S.pvCompareInvestors, "Warren Buffett")
        tapText(S.pvCompareInvestors)
        sleepMillis(60_000) { da(S.pvCompareScreen) && !da(S.pvLoading) }
        timeOf(4000)
        takeShot("15f-investoren-vergleich")
        escape()
        tapText(S.copyStrategies)
        timeOf(1000)
        takeShot("16-copy-strategien")
        scrollToNode(S.pvCompareStrategies, S.copyStrategies)
        tapText(S.pvCompareStrategies)
        sleepMillis(60_000) { da(S.pvCompareScreen) && !da(S.pvLoading) }
        timeOf(6000)
        takeShot("16b-strategien-vergleich")
        escape()
        // After the comparison the list is at the bottom (the row for it is at the end): first go back up
        runCatching {
            val liste = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).fetchSemanticsNodes().maxByOrNull { it.boundsInRoot.height }?.id
            if (liste != null) onAllNodes(SemanticsMatcher("Liste") { it.id == liste })[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -8000f) }
        }
        timeOf(800)
        tapText("Permanent Portfolio")
        sleepMillis(60_000) { da(S.ptPerYear) || da(S.copyNoHistory) }
        timeOf(2000)
        takeShot("17-copy-permanent")
        scrollToNode(S.pvTitle, "Permanent Portfolio")
        timeOf(3000)
        takeShot("17b-copy-permanent-verlauf")
        escape()
        escape()

        // Stock: SAP from the portfolio, logo and chart.
        tapText("SAP")
        assertTrue("Aktienseite", awaitText("Kaufen", teil = true))
        timeOf(6000)
        takeShot("06-aktie-sap")

        // Company description with source Wikipedia or Yahoo.
        val quelle = listOf("Quelle: Yahoo Finance", "Quelle: Wikipedia").firstOrNull { q -> sleepMillis(15_000) { da(q) } }
        jotDown("Quelle: $quelle")
        if (quelle != null) {
            // Scroll step by step until the row is in the upper half. performScrollTo waits with a
            // paused test clock for a scroll that never ends.
            scrollToNode(quelle, quelle)
            timeOf(800)
            tapText(quelle)
            timeOf(6000)
            takeShot("07-quelle")
            assertTrue("Escape schliesst nur das Quellenblatt", escapeInSheet(S.openInBrowser, "Kaufen"))
        }
        escape()

        // Financial knowledge opens in the browser, the built-in web server delivers the page.
        Browser.zuletzt.clear()
        // Profile: access, language.
        tapText("A")
        assertTrue("Profil", awaitText("Alex", ms = 10_000))
        timeOf(500)
        takeShot("08-profil")
        escape()
        timeOf(800)
        assertTrue("Finanzwissen-Kachel", awaitText(S.knowledge, ms = 5_000))
        scrollToNode(S.knowledge, S.investments)
        showTile(S.knowledge)
        tapText(S.knowledge)
        assertTrue("Finanzwissen-Seite", awaitText("in deinem Browser", teil = true, ms = 10_000))
        takeShot("09-finanzwissen")
        val adresse = Browser.zuletzt.lastOrNull { "/finanzwissen/" in it }
        jotDown("Finanzwissen: $adresse")
        assertTrue("Finanzwissen-Adresse", adresse != null)
        val html = URI(adresse!!).toURL().readText()
        assertTrue("Finanzwissen-HTML", "<html" in html.lowercase())
        escape()

        c.state.setLanguage(Lang.EN)
        // The bar at the bottom is called „Handeln“ or „Trade“
        assertTrue("Englisch", awaitText(S.handeln))
        takeShot("10-englisch")

        jotDown("fertig")
        assertTrue("Schlagzeilen geladen ($schlagzeilen)", schlagzeilen > 20)
        c.endIt()
    }
}
