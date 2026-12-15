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

// Bilder fuer die README ohne Fenster: dieselben Motive in Deutsch und Englisch, Hoehe im Seitenverhaeltnis eines
// Telefons (9 : 20). Beispieldepot mit neutralem Namen, Kurse echt aus dem Netz. Fremde Inhalte erscheinen nicht:
// Die Vorfuehrung ersetzt Firmenlogos, Personenfotos und Marktbilder durch Buchstaben, und die Nachrichtenseite
// zeigt erfundene Beispielzeilen statt echter Schlagzeilen. Bilder und Ablauf (readmebilder.txt) unter
// build/testbilder, Namen readme-<sprache>-<motiv>.png. Nur mit -Ptryfolio.readme=alle.
@OptIn(ExperimentalTestApi::class)
class ReadmeBilderOberflaecheTest : RundgangBasis("readmebilder.txt") {

    private lateinit var sprache: String

    // Nur diese Motive aufnehmen, null fuer alle.
    private var nur: Set<String>? = null

    private fun DesktopComposeUiTest.bild(motiv: String) = foto("readme-$sprache-$motiv")

    // Frische App mit Beispieldepot: sieben bekannte Aktien seit einem Jahr, ein Sparplan, zwei Werte auf der Watchlist.
    private fun DesktopComposeUiTest.starteBeispieldepot(lang: Lang): DesktopContainer {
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
        assertTrue("Depot", warteText(S.investments, ms = 30_000))
        warte(30_000) { c.state.quotes.value.keys.containsAll(listOf("AAPL", "NVDA", "V")) }
        zeit(4000)
        c.state.clearToast()
        return c
    }

    // Rollt die Liste mit dem Anker, bis text hoechstens oben Pixel unter dem oberen Rand steht.
    private fun DesktopComposeUiTest.rolleBis(text: String, anker: String, oben: Float = 160f) {
        val liste = runCatching {
            onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasText(anker)))
                .fetchSemanticsNodes().maxByOrNull { it.size.height }!!.id
        }.getOrNull() ?: return
        repeat(40) {
            val top = onAllNodesWithText(text).fetchSemanticsNodes().map { it.boundsInRoot.top }.filter { it >= -1000f }.minOrNull()
            if (top != null && top <= oben) {
                // Zuruecknehmen, wenn die Zeile unter den Kopf gerutscht ist
                if (top < oben - 100f) runCatching { onAllNodes(SemanticsMatcher("Liste") { it.id == liste })[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, top - oben) } }
                zeit(600)
                return
            }
            val schritt = if (top != null) minOf(500f, top - oben + 10f) else 500f
            runCatching { onAllNodes(SemanticsMatcher("Liste") { it.id == liste })[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, schritt) } }
            zeit(250)
        }
        zeit(600)
    }

    // Kachel der Startseite oeffnen.
    private fun DesktopComposeUiTest.kachel(titel: String) {
        rolleZu(titel, S.investments)
        kachelZeigen(titel)
        tippe(titel)
        zeit(2000)
    }

    // Zurueck zur Startseite: so oft Escape, bis niemand es mehr nimmt.
    private fun DesktopComposeUiTest.heim() {
        repeat(8) { if (escape() == "niemand") return }
    }

    // Taste des Ziffernblocks: der unterste Knoten mit diesem Text.
    private fun DesktopComposeUiTest.taste(z: String) {
        val knoten = onAllNodesWithText(z)
        val i = knoten.fetchSemanticsNodes().withIndex().maxByOrNull { it.value.boundsInRoot.top }?.index ?: return
        knoten[i].performClick()
        zeit(400)
    }

    // Erfundene Beispielzeilen fuer die Nachrichtenseite: keine echten Firmen, Quellen oder Meldungen. Das Laden der Feeds
    // wartet auf die Sperre des Speichers, die der Test haelt, damit die echten Schlagzeilen sie nicht ersetzen.
    private fun beispielNachrichten(c: DesktopContainer, lang: Lang): () -> Unit {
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

    // Ein Motiv ohne Abbruch des ganzen Laufs: Fehler landen im Protokoll.
    private fun DesktopComposeUiTest.motiv(name: String, schritte: DesktopComposeUiTest.() -> Unit) {
        if (nur != null && name !in nur!!) return
        notiere("Motiv $name")
        runCatching { schritte() }.onFailure { notiere("Motiv $name fehlgeschlagen: $it") }
    }

    private fun DesktopComposeUiTest.motive(lang: Lang) {
        sprache = if (lang == Lang.DE) "de" else "en"
        val jahr = if (lang == Lang.DE) "1J" else "1Y"
        val c = starteBeispieldepot(lang)

        motiv("depot") {
            tippe(jahr)
            zeit(6000)
            bild("depot")
            rolleBis(S.investments, S.investments, oben = 120f)
            zeit(3000)
            bild("positionen")
            rolleZu(S.watchlist, S.investments)
            bild("kacheln")
        }

        motiv("aktie") {
            c.state.springeZu(WidgetZiel.instrument("AAPL"))
            assertTrue("Seite", warteText(S.sell, ms = 30_000))
            zeit(10_000)
            tippe(jahr)
            zeit(5000)
            bild("aktie")
            tippe(S.indButton)
            tippe(S.indName("macd"))
            warte(40_000) { da(S.p1BilanzWenig) || da(S.indName("macd"), teil = true) }
            zeit(4000)
            bild("indikatoren")
            rolleBis(S.indButton, S.indButton, oben = 300f)
            bild("indikatoren2")
            tippe(S.indName("macd"))
            tippe(S.indButton)
            zeit(1000)
        }

        motiv("kaufen") {
            tippe(S.buy)
            zeit(2500)
            listOf("5", "0", "0").forEach { taste(it) }
            zeit(1500)
            bild("kaufen")
            escape()
        }

        motiv("behoerden") {
            if (nur != null) {
                c.state.springeZu(WidgetZiel.instrument("AAPL"))
                assertTrue("Seite", warteText(S.sell, ms = 30_000))
                zeit(10_000)
            }
            // Der Abschnitt Hintergrund ist eingeklappt; die Karte steht als letztes Thema darin
            rolleZu(S.bwHintergrund, S.indButton)
            tippe(S.bwHintergrund)
            zeit(1500)
            rolleBis(S.bhTitel, S.bwHintergrund)
            warte(90_000) { da(S.bhTitel) && !da(S.loading) }
            zeit(5000)
            // Die Karte steht am Ende der Seite; weiter als bis zum Ende rollt die Liste nicht
            rolleBis(S.bhTitel, S.bhTitel, oben = 110f)
            bild("behoerden")
        }
        heim()

        motiv("copytrading") {
            kachel(S.copyTitle)
            assertTrue("Copytrading", warteText(S.copyLatestTrades, ms = 60_000))
            zeit(6000)
            bild("copytrading")
            rolleZu(S.rgTitel, S.copyLatestTrades)
            tippe(S.rgTitel)
            val fertig = warte(600_000) { da(S.rgPunkte("").trim(), teil = true) }
            notiere("Rangliste gerechnet: $fertig")
            zeit(4000)
            bild("rangliste")
            escape()
            rolleZu(S.kaTitel, S.copyLatestTrades)
            tippe(S.kaTitel)
            warte(180_000) { !da(S.pvLoading) && da("S&P 500", teil = true) }
            zeit(5000)
            bild("kongress")
        }
        heim()

        motiv("maerkte") {
            kachel(S.maerkteTitel)
            zeit(3000)
            listOf("stimmung" to S.widgetStimmung, "ausblick" to S.maerkteAusblick, "trends" to S.trendsTitel).forEach { (n, reiter) ->
                tippe(reiter)
                zeit(15_000)
                bild(n)
            }
            tippe(S.heatmap)
            // Kacheln laden (der fruehere Zaehler steigt/faellt ist entfallen)
            zeit(60_000)
            zeit(8000)
            bild("heatmap")
        }
        heim()

        motiv("prognose") {
            kachel(S.pmTitle)
            warte(60_000) { !da(S.pmLoading) && (da(" %", teil = true) || da("\u00A0%", teil = true)) }
            zeit(6000)
            bild("prognose")
            tippe(S.pmGross)
            zeit(1500)
            warte(90_000) { !da(S.pmLoading) }
            zeit(6000)
            bild("wetten")
        }
        heim()

        motiv("aktienfinder") {
            kachel(S.afTitel)
            warte(180_000) { !da(S.afLaedt) && AktienfinderSpeicher.daten.isNotEmpty() }
            warte(60_000) { !da(S.afDetailsLaedt) }
            zeit(3000)
            bild("aktienfinder")
        }
        heim()

        motiv("analytics") {
            kachel(S.analytics)
            zeit(3000)
            bild("analytics")
            tippe(S.toolsTitle)
            zeit(2000)
            bild("werkzeuge")
            tippe(S.ptTitle("PERFORMANCE"))
            zeit(12_000)
            bild("performance")
        }
        heim()

        motiv("news") {
            val freigeben = beispielNachrichten(c, lang)
            try {
                kachel(S.news)
                warte(30_000) { c.state.news.stand.value.eintraege.isNotEmpty() }
                zeit(3000)
                tippe(S.newsAnbieter(Rss.Anbieter.ALLE))
                zeit(3000)
                bild("news")
            } finally { freigeben() }
        }
        notiere("fertig $sprache")
        c.beenden()
    }

    // Laeuft nur auf Wunsch (-Ptryfolio.readme=alle oder Motive mit Komma), sonst uebersprungen: der Lauf dauert lange.
    private fun DesktopComposeUiTest.aufWunsch(lang: Lang) {
        val wahl = System.getProperty("tryfolio.readme")
        Assume.assumeTrue("ohne -Ptryfolio.readme", wahl != null)
        nur = wahl!!.takeIf { it != "alle" }?.split(',')?.map { it.trim() }?.toSet()
        // Wie im Fotolauf der Kurzanleitung: keine fremden Logos, Personenfotos und Marktbilder
        Vorfuehrung.aktiv = true
        try { motive(lang) } finally { Vorfuehrung.aktiv = false }
    }

    @Test
    fun readmeBilderDe() = runDesktopComposeUiTest(width = 840, height = 1867, testTimeout = 30.minutes) { aufWunsch(Lang.DE) }

    @Test
    fun readmeBilderEn() = runDesktopComposeUiTest(width = 840, height = 1867, testTimeout = 30.minutes) { aufWunsch(Lang.EN) }
}
