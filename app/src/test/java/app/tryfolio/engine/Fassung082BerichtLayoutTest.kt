package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte
import app.tryfolio.market.UmsatzAnteil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.82, check of the exported reports (NVIDIA, Apple, ASR Nederland): page breaks (paragraphs, lists, table header), selection of the
// news (ads, memes, quarterly figures), industry revenue share.
class Fassung082BerichtLayoutTest {

    private fun linesFor(n: Int, ende: Set<Int> = emptySet()) = List(n) { if (it in ende) "Satz $it endet hier." else "Zeile $it laeuft weiter" }

    // ---- paragraphs

    @Test fun shortParagraphNeverSplits() {
        assertEquals(6, SeitenRegeln.paragraphSplit(linesFor(6), 6))
        for (frei in 0..5) assertEquals(0, SeitenRegeln.paragraphSplit(linesFor(6), frei))
        // eight lines are still short, nine are not
        assertEquals(0, SeitenRegeln.paragraphSplit(linesFor(8), 7))
        assertTrue(SeitenRegeln.paragraphSplit(linesFor(9), 7) > 0)
    }

    @Test fun longParagraphKeepsTwoLinesPerPage() {
        val z = linesFor(14)
        assertEquals(14, SeitenRegeln.paragraphSplit(z, 14))
        // room for one line: the whole paragraph moves
        assertEquals(0, SeitenRegeln.paragraphSplit(z, 1))
        assertEquals(0, SeitenRegeln.paragraphSplit(z, 0))
        for (frei in 2..13) {
            val k = SeitenRegeln.paragraphSplit(z, frei)
            assertTrue("frei $frei k $k", k >= 2 && k <= frei && 14 - k >= 2)
        }
        // one line short: two lines remain for the next page
        assertEquals(12, SeitenRegeln.paragraphSplit(z, 13))
    }

    @Test fun sentenceEndIsPreferred() {
        val z = linesFor(14, setOf(8))
        // room for ten lines: a sentence ends after the ninth line (index 8), which is within three lines before the page end
        assertEquals(9, SeitenRegeln.paragraphSplit(z, 10))
        // without a sentence end in reach the page is filled
        assertEquals(10, SeitenRegeln.paragraphSplit(linesFor(14), 10))
    }

    // ---- lists and tables

    @Test fun shortListStaysTogether() {
        val h = List(5) { 23f }
        assertEquals(5, SeitenRegeln.listSplit(h, 120f))
        assertEquals(0, SeitenRegeln.listSplit(h, 100f))
        assertEquals(0, SeitenRegeln.listSplit(h, 20f))
    }

    @Test fun longListKeepsTwoEntriesPerPage() {
        val h = List(12) { 23f }
        assertEquals(12, SeitenRegeln.listSplit(h, 300f))
        // room for exactly one entry: everything moves
        assertEquals(0, SeitenRegeln.listSplit(h, 30f))
        assertEquals(3, SeitenRegeln.listSplit(h, 75f))
        // room for eleven entries: two remain for the next page
        assertEquals(10, SeitenRegeln.listSplit(h, 11 * 23f + 1f))
    }

    @Test fun tableStartsWithHeaderAndTwoRows() {
        assertEquals(14f + 100f, SeitenRegeln.tableStart(14f, 100f, 13.5f), 0.01f)
        assertEquals(14f + 2 * 13.5f, SeitenRegeln.tableStart(14f, 400f, 13.5f), 0.01f)
        assertEquals(14f + 2 * 13.5f, SeitenRegeln.tableStart(14f, 0f, 13.5f), 0.01f)
    }

    // ---- page layout on the whole report

    private fun basisOf(fueller: Int, beschreibung: String = "", krisen: Int = 0, nachrichten: Int = 0): ExportDaten = ExportDaten(
        symbol = "TST", name = "Test", stand = "23.11.2026 00:00 (UTC)", beschreibung = beschreibung, sektor = "Technologie", branche = "Software", land = "USA",
        aktuell = ExportDaten.Aktuell(emptyList(), List(fueller) { "Fuellsatz $it steht hier als kurzer Absatz mit einigen Woertern." }, emptyList(), ""),
        szenarien = if (krisen > 0) ExportDaten.SzenarienDaten(emptyList(), List(krisen) { ExportDaten.Krise("Krise $it", "2020", -0.3, -0.2) }, null) else null,
        nachrichten = List(nachrichten) { ExportDaten.Nachricht("Nachricht Nummer $it zur Firma", "Quelle", "22.11.2026") },
    )

    private fun pageTexts(d: ExportDaten): List<List<String>> =
        ExportBericht.reportOf(d, true).map { s -> s.befehle.filterIsInstance<SeitenText>().map { it.text } }

    // number of hits per page (pages without hits are missing)
    private fun linesByPage(seiten: List<List<String>>, muster: Regex): List<Int> = seiten.map { s -> s.count { muster.containsMatchIn(it) } }.filter { it > 0 }

    @Test fun shortParagraphNeverSpansTwoReportPages() {
        val worte = (1..90).joinToString(" ") { "wort$it" }
        for (fueller in 0..60) {
            val n = linesByPage(pageTexts(basisOf(fueller, worte)), Regex("wort\\d+"))
            assertEquals("Fueller $fueller", 1, n.size)
        }
    }

    @Test fun longParagraphHasAtLeastTwoLinesPerPage() {
        val worte = (1..300).joinToString(" ") { "wort$it" }
        var geteilt = 0
        for (fueller in 0..60) {
            val n = linesByPage(pageTexts(basisOf(fueller, worte)), Regex("wort\\d+"))
            assertTrue("Fueller $fueller: $n", n.all { it >= 2 })
            if (n.size > 1) geteilt++
        }
        assertTrue("der lange Absatz muss in manchen Faellen geteilt werden", geteilt > 0)
    }

    @Test fun crisisTableRepeatsHeaderOnEveryPage() {
        val kopf = ExportSchrift.tidyUp(ExportTexte.text(true, "sz.aktie", emptyList()))
        var geteilt = 0
        for (fueller in 0..60) {
            val seiten = pageTexts(basisOf(fueller, krisen = 12))
            val mitZeilen = seiten.filter { s -> s.any { it.matches(Regex("Krise \\d+")) } }
            assertTrue(mitZeilen.isNotEmpty())
            for (s in mitZeilen) assertTrue("Fueller $fueller: Kopfzeile fehlt", s.any { it == kopf })
            if (mitZeilen.size > 1) geteilt++
        }
        assertTrue("die Tabelle muss in manchen Faellen auf zwei Seiten laufen", geteilt > 0)
    }

    @Test fun newsStayTogetherOrKeepTwoPerPage() {
        for (n in listOf(4, 5, 12)) for (fueller in 0..60) {
            val s = linesByPage(pageTexts(basisOf(fueller, nachrichten = n)), Regex("Nachricht Nummer \\d+ zur Firma"))
            assertTrue("n $n Fueller $fueller: $s", s.all { it >= 2 })
        }
    }

    // ---- news selection

    @Test fun adsAndDiscountNewsAreDropped() {
        val werbung = listOf(
            "Apple-Kracher! Amazon haut zum Black Friday AirPods Pro 3 günstig raus",
            "Seit heute günstig wie nie bei Amazon: Neuer Apple Mac Mini mit M6-Chip",
            "Apple zum Black Friday: Starke Angebote gibt es hier",
            "Black Week bei Amazon: Apple Watch Series 12 so günstig wie selten",
            "Black Friday für Apple-Fans: Bis zu 57 % Rabatt auf MacBooks, iPads, Apple Watch & Co.",
            "Cyber Monday: Die besten Apple Deals im Überblick",
            "iPhone 17 Angebote: Jetzt zuschlagen",
            "Apple Gutschein: 20 Euro sparen",
            "Apple Preisvergleich: iPhone 17 ab 799 Euro",
            "Black Friday deals: Apple AirPods at lowest price ever",
            "Apple iPhone 17 Rabatt bei Telekom",
            "Apple deals: save up to 30% on iPad",
        )
        for (t in werbung) assertTrue(t, NachrichtenRegeln.isAdvertisement(t))
    }

    @Test fun companyNewsRemain() {
        val echt = listOf(
            "Apple knackt 5-Billionen-Marke, doch Analysten bremsen",
            "Nvidia schließt Milliarden-Deal mit OpenAI",
            "Amazon Deal mit Nvidia über Rechenzentren",
            "Übernahme-Angebot für Firma X abgelehnt",
            "Kaufangebot für ASR Nederland",
            "Aktie jetzt günstig bewertet? Das sagen Analysten",
            "Apple Quartalszahlen: Umsatz steigt um 8 Prozent",
            "Schutz vor KI-Agenten: Das ändert Apple beim Festplattenzugriff am Mac",
            "ASR Nederland: JPMorgan hebt Rating auf Overweight",
        )
        for (t in echt) assertFalse(t, NachrichtenRegeln.isAdvertisement(t))
        for (t in echt) assertTrue(t, NachrichtenRegeln.usableUrl(t))
    }

    @Test fun memesAndTruncatedItemsAreDropped() {
        assertTrue(NachrichtenRegeln.isEntertainment("Nvidia: Wie KI-Memes den Ex-Chef Jensen Huang zum Gespött machen"))
        assertFalse(NachrichtenRegeln.usableUrl("Nvidia: Wie KI-Memes den Ex-Chef Jensen Huang zum Gespött machen"))
        assertTrue(NachrichtenRegeln.isCutOff("BOTSI-Advisor Hochstufung ASR Nederland von Rang 323 auf ..."))
        assertTrue(NachrichtenRegeln.isCutOff("Hochstufung von Rang 323 auf…"))
        assertFalse(NachrichtenRegeln.usableUrl("BOTSI-Advisor Hochstufung ASR Nederland von Rang 323 auf ..."))
        assertTrue(NachrichtenRegeln.usableUrl("ASR Nederland-Aktie mit neuem All-Time-High"))
    }

    private val tag = 86_400_000L
    private val jetzt = 1_800_000_000_000L
    private fun m(t: String, vorTagen: Int) = ExportHilfen.Meldung(t, "Quelle", jetzt - vorTagen * tag)

    @Test fun earningsNewsHavePriority() {
        val liste = (1..10).map { m("Apple Thema $it im Ueberblick", it) } + m("Apple Quartalszahlen: Rekordumsatz im September-Quartal", 40) + m("Apple hebt Ausblick an", 60)
        val a = NachrichtenRegeln.selectItems(liste, 8, jetzt)
        assertEquals(8, a.size)
        assertTrue(a.any { it.titel.contains("Quartalszahlen") })
        assertTrue(a.any { it.titel.contains("Ausblick") })
        // display newest first
        assertEquals(a.sortedByDescending { it.ms }.map { it.titel }, a.map { it.titel })
        // too old figure news (over 100 days) get no priority
        val alt = (1..10).map { m("Apple Thema $it im Ueberblick", it) } + m("Apple Quartalszahlen", 150)
        assertFalse(NachrichtenRegeln.selectItems(alt, 8, jetzt).any { it.titel.contains("Quartalszahlen") })
        // without figure news the newest remain
        assertEquals((1..8).map { "Apple Thema $it im Ueberblick" }, NachrichtenRegeln.selectItems((1..10).map { m("Apple Thema $it im Ueberblick", it) }, 8, jetzt).map { it.titel })
    }

    @Test fun reportSelectionFiltersOutAds() {
        val liste = listOf(
            ExportHilfen.Meldung("Apple knackt 5-Billionen-Marke", "FOCUS", jetzt - tag),
            ExportHilfen.Meldung("Apple zum Black Friday: Starke Angebote gibt es hier", "CHIP", jetzt - tag),
            ExportHilfen.Meldung("Black Week bei Amazon: Apple Watch Series 12 so günstig wie selten", "T-Online", jetzt - tag),
            ExportHilfen.Meldung("Apple Quartalszahlen übertreffen die Erwartungen", "Reuters", jetzt - 20 * tag),
            ExportHilfen.Meldung("Apple lanciert neues Modell mit KI", "t3n", jetzt - 2 * tag),
        )
        val a = ExportHilfen.messagesFor(liste, "Apple Inc.", "AAPL", jetzt)
        assertEquals(3, a.behalten.size)
        assertTrue(a.behalten.none { it.titel.contains("Black") })
        assertNotNull(a.behalten.firstOrNull { it.titel.contains("Quartalszahlen") })
        assertEquals(5, a.gesamt)
    }

    // ---- industry revenue share

    @Test fun industryShareIsOmittedForApple() {
        // Apple 100 % next to two small companies (Sonos, Universal Electronics)
        fun f(s: String, u: Double) = UmsatzAnteil.Firma(s, s, u, "USD", "2025-12-31")
        assertNull(UmsatzAnteil.calculate(f("AAPL", 435e9), listOf(f("SONO", 1.5e9), f("UEIC", 0.4e9))))
        // the same with more small companies: over 70 % alone
        assertNull(UmsatzAnteil.calculate(f("AAPL", 435e9), listOf(f("SONO", 1.5e9), f("UEIC", 0.4e9), f("KOSS", 0.01e9), f("GPRO", 0.6e9))))
        // an industry with several large companies stays
        assertNotNull(UmsatzAnteil.calculate(f("A", 100e9), listOf(f("B", 80e9), f("C", 60e9), f("D", 40e9))))
    }

    @Test fun industryShareLimits() {
        assertTrue(UmsatzAnteil.isMeaningfulRatio(0.70, listOf(0.70, 0.20, 0.10)))
        assertFalse(UmsatzAnteil.isMeaningfulRatio(0.71, listOf(0.71, 0.20, 0.09)))
        // rest below 10 %
        assertFalse(UmsatzAnteil.isMeaningfulRatio(0.92, listOf(0.92, 0.05, 0.03)))
        // fewer than three companies with at least 2 %
        assertFalse(UmsatzAnteil.isMeaningfulRatio(0.50, listOf(0.50, 0.49, 0.01)))
        assertTrue(UmsatzAnteil.isMeaningfulRatio(0.50, listOf(0.50, 0.30, 0.03, 0.0)))
        assertFalse(UmsatzAnteil.isMeaningfulRatio(0.40, listOf(0.40, 0.59, 0.01, 0.0)))
    }
}
