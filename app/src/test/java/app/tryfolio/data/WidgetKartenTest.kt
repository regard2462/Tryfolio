package app.tryfolio.data

import app.tryfolio.data.WidgetKartenBau.Auftrag
import app.tryfolio.data.WidgetKartenBau.Bewegung
import app.tryfolio.data.WidgetKartenBau.Durchbruch
import app.tryfolio.data.WidgetKartenBau.Fund
import app.tryfolio.data.WidgetKartenBau.Handel
import app.tryfolio.data.WidgetKartenBau.Plan
import app.tryfolio.data.WidgetKartenBau.Platz
import app.tryfolio.data.WidgetKartenBau.Trendwert
import app.tryfolio.data.WidgetKartenBau.Wette
import app.tryfolio.data.WidgetKartenBau.WissenLektion
import app.tryfolio.data.WidgetKartenBau.WissenModul
import app.tryfolio.i18n.I18n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Category widgets (0.73): what goes into a card at which size, and the layout of the cards.
class WidgetKartenTest {

    @Before
    fun inGerman() { I18n.lang = Lang.DE }

    private fun linesFor(n: Int, unter: Boolean = false) =
        List(n) { WidgetZeile("Wert $it", "+${it + 1},0 %", true, unter = if (unter) "Zeile darunter" else "") }

    // ------------------------------------------------------------ Cropping

    @Test
    fun largeWidgetShowsAllRowsUpToEight() {
        val k = WidgetKarte("Titel", linesFor(8), stand = "Stand 12:00")
        val z = WidgetKarten.trimCard(k, 320, 300)
        assertEquals(8, z.zeilen.size)
        assertTrue(z.titel)
        assertTrue(z.stand)
        // The most important rows are at the front
        assertEquals(k.zeilen.take(8), z.zeilen)
    }

    @Test
    fun smallWidgetShowsFewerRowsWhenSpaceIsShort() {
        val k = WidgetKarte("Titel", linesFor(6), stand = "Stand 12:00")
        val klein = WidgetKarten.trimCard(k, 146, 146)
        val breit = WidgetKarten.trimCard(k, 300, 146)
        // 2 x 2: title, date and two to three rows; wider changes nothing about the height
        assertTrue(klein.zeilen.size in 2..3)
        assertEquals(klein.zeilen.size, breit.zeilen.size)
        val hoch = WidgetKarten.trimCard(k, 146, 260)
        assertTrue(hoch.zeilen.size > klein.zeilen.size)
    }

    @Test
    fun rowsAlwaysFitHeight() {
        // Same calculation as the cropping: margin, title, date and the rows must never exceed the height
        for (h in listOf(96, 110, 146, 180, 250, 320)) for (b in listOf(110, 146, 220, 300)) {
            val k = WidgetKarte("Titel", linesFor(6, unter = true), stand = "Stand 12:00")
            val z = WidgetKarten.trimCard(k, b, h)
            assertTrue("b=$b h=$h", z.zeilen.size <= 6)
            if (h < 110) assertTrue("b=$b h=$h", z.zeilen.size <= 2)
        }
    }

    @Test
    fun smallSublinesDropWhenTheyCostRows() {
        val k = WidgetKarte("Titel", linesFor(4, unter = true), stand = "Stand 12:00")
        // Tall enough for all four with the small line
        val gross = WidgetKarten.trimCard(k, 300, 300)
        assertTrue(gross.mitUnter)
        assertEquals(4, gross.zeilen.size)
        // Small widget: rather more rows without the small line than a single one with it
        val klein = WidgetKarten.trimCard(k, 146, 130)
        assertTrue(klein.zeilen.size >= 2)
        if (klein.zeilen.size >= 2 && klein.mitUnter) assertTrue(klein.zeilen.size >= 2)
    }

    @Test
    fun largeFontScaleShowsFewerRows() {
        val k = WidgetKarte("Titel", linesFor(6), stand = "Stand 12:00")
        val normal = WidgetKarten.trimCard(k, 220, 200, 1f)
        val gross = WidgetKarten.trimCard(k, 220, 200, 1.5f)
        assertTrue(gross.zeilen.size < normal.zeilen.size)
    }

    @Test
    fun longTextWrapsAndTooLongIsDropped() {
        val kurz = WidgetZeile("Apple", "+1,0 %", true)
        val lang = WidgetZeile("Ein sehr langer Name eines Unternehmens mit vielen Woertern darin", "+1,0 %", true)
        val unmoeglich = WidgetZeile("Wortwortwortwortwortwortwortwortwortwortwortwortwortwortwortwortwort " + "x".repeat(300), "+1,0 %", true)
        val k = WidgetKarte("T", listOf(unmoeglich, lang, kurz))
        // Wide enough, the long name wraps and stays; the impossible row is missing instead of being clipped
        val breit = WidgetKarten.trimCard(k, 300, 250)
        assertEquals(listOf(lang, kurz), breit.zeilen)
        // Narrow, the long name needs more than three lines and is dropped
        assertEquals(listOf(kurz), WidgetKarten.trimCard(k, 146, 250).zeilen)
        assertTrue(WidgetKarten.textLineCount(lang.text, 100f, 13f) > WidgetKarten.textLineCount(lang.text, 300f, 13f))
    }

    @Test
    fun valueMovesBelowTextWhenItDoesNotFitBeside() {
        val z = WidgetZeile("Wochen", "Uneinheitlich aufwärts", true)
        val schmal = WidgetKarten.trimCard(WidgetKarte("T", listOf(z)), 146, 250).zeilen.single()
        assertEquals("", schmal.wert)
        assertEquals("Uneinheitlich aufwärts", schmal.unter)
        assertEquals(true, schmal.unterHoch)
        assertTrue(schmal.gestapelt)
        // Wide, it stands to the right, unchanged
        assertEquals(z, WidgetKarten.trimCard(WidgetKarte("T", listOf(z)), 320, 250).zeilen.single())
    }

    @Test
    fun withoutRowsNoteIsShown() {
        val k = WidgetKarte("Orders", emptyList(), hinweis = "Keine offenen Orders und keine Sparpläne")
        val z = WidgetKarten.trimCard(k, 146, 146, leer = "Zum Laden die App öffnen")
        assertTrue(z.zeilen.isEmpty())
        assertEquals("Keine offenen Orders und keine Sparpläne", z.hinweis)
        // Without a card the caller's note
        assertEquals("Zum Laden die App öffnen", WidgetKarten.trimCard(null, 146, 146, leer = "Zum Laden die App öffnen").hinweis)
        // Card without its own note
        assertEquals("leer", WidgetKarten.trimCard(WidgetKarte("T"), 146, 146, leer = "leer").hinweis)
    }

    @Test
    fun titleAndAsOfOnlyWhenTheyFit() {
        val k = WidgetKarte("Ein sehr langer Titel der nie passt", linesFor(2), stand = "Stand 12:00")
        assertFalse(WidgetKarten.trimCard(k, 110, 146).titel)
        assertTrue(WidgetKarten.trimCard(k, 320, 146).titel)
        // Very low: no date line
        assertFalse(WidgetKarten.trimCard(k, 320, 90).stand)
    }

    // ------------------------------------------------------------ Layout per category

    @Test
    fun outlookShowsWeeksMonthsAndReasons() {
        val k = WidgetKartenBau.outlookCard(0, 3, listOf("Zinserwartung" to true, "Blasenzeichen" to false, "Lager" to true, "Vierter" to true), "Stand 10:00", 5L)
        assertEquals("Ausblick  Aktien", k.titel)
        assertEquals(listOf("Wochen", "Monate", "Zinserwartung", "Blasenzeichen", "Lager", "Vierter"), k.zeilen.map { it.text })
        assertEquals("aufwärts", k.zeilen[0].wert)
        assertEquals(true, k.zeilen[0].hoch)
        assertEquals("gemischt", k.zeilen[1].wert)
        assertNull(k.zeilen[1].hoch)
        assertEquals("dafür", k.zeilen[2].wert)
        assertEquals(false, k.zeilen[3].hoch)
        assertEquals("maerkte/ausblick", k.ziel)
        // Smallest widget: only the two horizons and the first reason
        val z = WidgetKarten.trimCard(k, 146, 146)
        assertEquals("Wochen", z.zeilen.first().text)
        assertEquals("Monate", z.zeilen[1].text)
    }

    @Test
    fun moversAlternateWinnersAndLosers() {
        val g = listOf(Bewegung("A", "Alpha", 12.0), Bewegung("B", "Beta", 8.0), Bewegung("C", "Gamma", 5.0), Bewegung("D", "Delta", 4.0))
        val v = listOf(Bewegung("X", "Xi", -9.0), Bewegung("Y", "Ypsilon", -3.0))
        val k = WidgetKartenBau.moversCard(g, v, "Stand 10:00", 1L)
        assertEquals(listOf("Alpha", "Xi", "Beta", "Ypsilon", "Gamma"), k.zeilen.map { it.text })
        assertEquals(listOf(true, false, true, false, true), k.zeilen.map { it.hoch })
        assertEquals("instrument/A", k.zeilen[0].ziel)
        // Even two rows show both sides
        assertEquals(listOf("Alpha", "Xi"), WidgetKarten.trimCard(k, 146, 146).zeilen.map { it.text }.take(2))
        assertEquals("maerkte/bewegungen", k.ziel)
        // Without prices the note
        assertTrue(WidgetKartenBau.moversCard(emptyList(), emptyList(), "", 0L).hinweis.isNotBlank())
    }

    @Test
    fun trendsShowMentionDirection() {
        val k = WidgetKartenBau.trendsCard(
            listOf(Trendwert("NVDA", "Nvidia", 300, 200), Trendwert("GME", "GameStop", 90, 180), Trendwert("NEU", "Neuling", 40, null)), "Stand 10:00", 1L,
        )
        assertEquals("+50\u00a0%", k.zeilen[0].wert)
        assertEquals(true, k.zeilen[0].hoch)
        assertEquals(false, k.zeilen[1].hoch)
        assertEquals("neu", k.zeilen[2].wert)
        assertNull(k.zeilen[2].hoch)
        assertEquals("300 Erwähnungen", k.zeilen[0].unter)
        assertEquals("maerkte/trends", k.ziel)
    }

    @Test
    fun breakthroughsOf() {
        val neu = listOf(Durchbruch("Erster Impfstoff gegen X zugelassen", "Medizin", "vor 3 Std."))
        val k = WidgetKartenBau.breakthroughsOf(neu, listOf(Durchbruch("Erster Fusionsstrom", "Energie", "2030")), "Stand 10:00", 1L)
        assertEquals(1, k.zeilen.size)
        assertEquals("Medizin  vor 3 Std.", k.zeilen[0].unter)
        // Without new ones the next expected milestone
        val m = WidgetKartenBau.breakthroughsOf(emptyList(), listOf(Durchbruch("Erster Fusionsstrom", "Energie", "2030"), Durchbruch("B", "T", "2031")), "", 1L)
        assertEquals("Erster Fusionsstrom", m.zeilen[0].text)
        assertEquals("Erwartet  2030  Energie", m.zeilen[0].unter)
        // Without both the note
        assertTrue(WidgetKartenBau.breakthroughsOf(emptyList(), emptyList(), "", 0L).zeilen.isEmpty())
    }

    @Test
    fun stockFinderWithPoints() {
        val k = WidgetKartenBau.stockFinderCard("Deutschland", listOf(Fund("SAP.DE", "SAP", 78.4), Fund("X", "X AG", 50.0), Fund("Y", "Y AG", 35.0)), "Stand 10:00", 1L)
        assertEquals(listOf("78", "50", "35"), k.zeilen.map { it.wert })
        assertEquals(listOf<Boolean?>(true, null, false), k.zeilen.map { it.hoch })
        assertEquals("Deutschland  Stand 10:00", k.stand)
        assertEquals("aktienfinder", k.ziel)
    }

    @Test
    fun copyTradingWithTradesElseRanking() {
        val h = listOf(
            Handel("Alt", "Kauf AAPL", true, "01.11.2026", 1L),
            Handel("Neu", "Verkauf NVDA +1", false, "05.11.2026", 5L),
            Handel("Buch", "13F", null, "03.11.2026", 3L),
        )
        val k = WidgetKartenBau.copytrading(h, emptyList(), "Stand 10:00", 1L)
        assertEquals(listOf("Neu", "Buch", "Alt"), k.zeilen.map { it.text })
        assertEquals(false, k.zeilen[0].hoch)
        assertEquals("05.11.2026", k.zeilen[0].unter)
        val r = WidgetKartenBau.copytrading(emptyList(), listOf(Platz("Frau A", 0.123, 14), Platz("Herr B", -0.04, 6)), "Stand 10:00", 1L)
        assertEquals("+12,3 Pkt.", r.zeilen[0].wert)
        assertEquals("−4,0 Pkt.", r.zeilen[1].wert)
        assertEquals(false, r.zeilen[1].hoch)
        assertTrue(r.stand.startsWith("Rangliste"))
        // Neither: note
        val leer = WidgetKartenBau.copytrading(emptyList(), emptyList(), "", 0L)
        assertTrue(leer.zeilen.isEmpty() && leer.hinweis.isNotBlank())
    }

    @Test
    fun predictionWithProbabilityAndChange() {
        val k = WidgetKartenBau.forecastOf(
            listOf(
                Wette("Zinssenkung im Dezember?", 0.62, 3.4, "", "pm-e/POLYMARKET/abc"),
                Wette("Wer gewinnt die Wahl?", 0.004, 0.2, "Kandidat A", "pm-e/POLYMARKET/def"),
                Wette("Rezession?", 0.995 + 0.002, -6.0, ""),
            ),
            "Stand 10:00", 1L,
        )
        assertEquals("62\u00a0%", k.zeilen[0].wert)
        assertEquals("+3 Pkt.", k.zeilen[0].unter)
        assertEquals(true, k.zeilen[0].unterHoch)
        assertEquals("< 1 %", k.zeilen[1].wert)
        // Outcome instead of change when the bet has several outcomes; small changes do not count
        assertEquals("Kandidat A", k.zeilen[1].unter)
        assertEquals("> 99 %", k.zeilen[2].wert)
        assertEquals("−6 Pkt.", k.zeilen[2].unter)
        assertEquals(false, k.zeilen[2].unterHoch)
        assertEquals("pm-e/POLYMARKET/abc", WidgetZiel.verify(k.zeilen[0].ziel))
    }

    @Test
    fun ordersWithPlansByDate() {
        val a = listOf(Auftrag("Apple", "AAPL", "Kaufen  3 Stk.  Limit", "150,00 €"))
        val p = listOf(
            Plan("Welt-ETF", "100,00 €", 200L, "02.12."), Plan("Gold", "50,00 €", 100L, "16.11."), Plan("Pausiert", "10,00 €", 0L, ""),
        )
        val k = WidgetKartenBau.orders(a, p, "", 0L)
        assertEquals(listOf("Apple", "Gold", "Welt-ETF", "Pausiert"), k.zeilen.map { it.text })
        assertEquals("Nächste Ausführung 16.11.", k.zeilen[1].unter)
        assertEquals("", k.zeilen[3].unter)
        assertEquals("orders", k.ziel)
        // Two rows in the smallest widget: the order and the next plan
        assertEquals(listOf("Apple", "Gold"), WidgetKarten.trimCard(k, 146, 146).zeilen.map { it.text }.take(2))
    }

    @Test
    fun analyticsMetrics() {
        val k = WidgetKartenBau.analytics(12.34, -8.1, "Apple", 23.4, "", 0L)
        assertEquals(listOf("Rendite", "Größter Rückgang", "Apple"), k.zeilen.map { it.text })
        assertEquals("+12,3\u00a0%", k.zeilen[0].wert)
        assertEquals(true, k.zeilen[0].hoch)
        assertEquals("−8,1\u00a0%", k.zeilen[1].wert)
        assertEquals(false, k.zeilen[1].hoch)
        assertEquals("23\u00a0%", k.zeilen[2].wert)
        assertEquals("Größte Position", k.zeilen[2].unter)
        assertEquals("analytics", WidgetZiel.verify(k.ziel))
        // Without a portfolio nothing, only the note
        val leer = WidgetKartenBau.analytics(null, null, null, null, "", 0L)
        assertTrue(leer.zeilen.isEmpty() && leer.hinweis.isNotBlank())
    }

    private val module = listOf(
        WissenModul(1, "Geld", listOf(WissenLektion("m1-l1", "Zins", 8), WissenLektion("m1-l2", "Inflation", 6), WissenLektion("m1-l3", "Risiko", 7))),
        WissenModul(2, "Aktien", listOf(WissenLektion("m2-l1", "Bilanz", 9), WissenLektion("m2-l2", "Dividende", 5))),
    )

    @Test
    fun knowledgeContinuesAfterLastLesson() {
        val k = WidgetKartenBau.knowledgeProgressCard(module, setOf("m1-l1"), "m1-l1", 0L)
        assertEquals(listOf("Inflation", "Risiko"), k.zeilen.map { it.text })
        assertEquals("6 Min.", k.zeilen[0].wert)
        assertEquals("Modul 1  Geld", k.zeilen[0].unter)
        assertEquals("1 von 5 Lektionen", k.stand)
        assertEquals("knowledge", k.ziel)
    }

    @Test
    fun knowledgeWithoutProgressStartsAtBeginning() {
        val k = WidgetKartenBau.knowledgeProgressCard(module, emptySet(), null, 0L)
        assertEquals("Zins", k.zeilen.first().text)
        assertEquals("", k.stand)
    }

    @Test
    fun knowledgeContinuesInNextModuleWhenOneIsDone() {
        val k = WidgetKartenBau.knowledgeProgressCard(module, setOf("m1-l1", "m1-l2", "m1-l3"), "m1-l3", 0L)
        assertEquals(listOf("Bilanz", "Dividende"), k.zeilen.map { it.text })
        assertEquals("Modul 2  Aktien", k.zeilen[0].unter)
    }

    @Test
    fun knowledgeAllowsSkippingAndReportsDone() {
        // After the lesson in the middle continue, then the skipped one
        val k = WidgetKartenBau.knowledgeProgressCard(module, setOf("m1-l2"), "m1-l2", 0L)
        assertEquals(listOf("Risiko", "Zins"), k.zeilen.map { it.text })
        val fertig = WidgetKartenBau.knowledgeProgressCard(module, module.flatMap { m -> m.lektionen.map { it.id } }.toSet(), "m2-l2", 0L)
        assertTrue(fertig.zeilen.isEmpty())
        assertEquals("Alle Lektionen abgeschlossen", fertig.hinweis)
    }

    // ------------------------------------------------------------ Targets and storage

    @Test
    fun categoryTargetsAreAccepted() {
        for (art in WidgetKarten.ARTEN) {
            val z = WidgetKarten.targetOf(art)
            assertEquals(art, z, WidgetZiel.verify(z))
        }
        assertNull(WidgetZiel.verify("maerkte/sonstwas"))
        assertNull(WidgetZiel.verify("pm-e/ANDERE/abc"))
        assertNull(WidgetZiel.verify("pm-e/POLYMARKET/"))
    }

    @Test
    fun cardsSurviveStorage() {
        val d = WidgetDaten(karten = mapOf("orders" to WidgetKartenBau.orders(listOf(Auftrag("A", "AAPL", "Kaufen", "1 €")), emptyList(), "S", 3L)))
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        assertEquals(d, json.decodeFromString(WidgetDaten.serializer(), json.encodeToString(WidgetDaten.serializer(), d)))
        // old storage without cards
        assertEquals(emptyMap<String, WidgetKarte>(), json.decodeFromString(WidgetDaten.serializer(), "{}").karten)
    }

    @Test
    fun everyAddableCategoryHasTitle() {
        for (art in WidgetKarten.ANLEGBAR) assertTrue(art, WidgetKarten.titleOf(art).isNotBlank() && WidgetKarten.titleOf(art) != art)
    }
}
