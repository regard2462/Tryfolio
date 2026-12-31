package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import org.junit.Assert.*
import org.junit.Test

// Markets: theme baskets, contribution to the index, movers, type of headline, sector table, Reddit, first trading day
class Fassung078MaerkteKoerbeMoverTest {
    @Test
    fun basketMedianBreadthAndBiggestMover() {
        val korb = Themenkoerbe.Korb("T", listOf("A", "B", "C", "D", "X"))
        val e = Themenkoerbe.evaluate(korb, mapOf("A" to 4.0, "B" to -1.0, "C" to 2.0, "D" to -6.0))
        assertEquals(4, e.anzahl)
        assertEquals(0.5, e.median!!, 1e-9)
        assertEquals(0.5, e.steigend!!, 1e-9)
        assertEquals(2, e.anzahlSteigend)
        assertEquals("D", e.groesster!!.first)
        assertEquals(listOf("A", "C", "B", "D"), e.werte.map { it.first })
    }

    @Test
    fun basketWithoutPricesIsEmpty() {
        val e = Themenkoerbe.evaluate(Themenkoerbe.KOERBE.first(), emptyMap())
        assertEquals(0, e.anzahl)
        assertNull(e.median)
        assertNull(e.steigend)
        assertNull(e.groesster)
    }

    @Test
    fun medianForEvenCount() {
        assertEquals(2.5, Themenkoerbe.median(listOf(1.0, 2.0, 3.0, 4.0))!!, 1e-9)
        assertNull(Themenkoerbe.median(emptyList()))
    }

    @Test
    fun basketSymbolsHaveNoDuplicates() {
        assertEquals(12, Themenkoerbe.KOERBE.size)
        assertEquals(Themenkoerbe.ALLE_SYMBOLE.size, Themenkoerbe.ALLE_SYMBOLE.toSet().size)
    }

    @Test
    fun indexContributionIsWeightTimesChange() {
        val e = IndexBeitrag.calculate(listOf(
            IndexBeitrag.Eingabe("A", "A", 60.0, 2.0),
            IndexBeitrag.Eingabe("B", "B", 30.0, -1.0),
            IndexBeitrag.Eingabe("C", "C", 10.0, 0.0),
            IndexBeitrag.Eingabe("D", "D", 100.0, null),
        ))!!
        assertEquals(1.2, e.hoch.single().punkte, 1e-9)
        assertEquals("A", e.hoch.single().symbol)
        assertEquals(-0.3, e.runter.single().punkte, 1e-9)
        assertEquals(0.9, e.gesamt, 1e-9)
    }

    @Test
    fun indexContributionTakesOnlyTheLargest() {
        val werte = (1..6).map { IndexBeitrag.Eingabe("S$it", "S$it", 10.0, it.toDouble()) }
        val e = IndexBeitrag.calculate(werte, 3)!!
        assertEquals(listOf("S6", "S5", "S4"), e.hoch.map { it.symbol })
        assertTrue(e.runter.isEmpty())
        assertNull(IndexBeitrag.calculate(listOf(IndexBeitrag.Eingabe("A", "A", 1.0, 1.0))))
    }

    private fun quote(preis: Double, hoch: Double = 0.0, tief: Double = 0.0, vol: Double = 0.0, schnitt: Double = 0.0) =
        Quote(symbol = "X", price = preis, weekHigh52 = hoch, weekLow52 = tief, volume = vol, avgVolume10 = schnitt)

    @Test
    fun rvolFromVolumeAndAverage() {
        assertEquals(2.5, MoverGrund.rvol(quote(10.0, vol = 5_000_000.0, schnitt = 2_000_000.0))!!, 1e-9)
        assertNull(MoverGrund.rvol(quote(10.0, vol = 5_000_000.0)))
        assertNull(MoverGrund.rvol(quote(10.0, schnitt = 2_000_000.0)))
    }

    @Test
    fun reasonOrderAndProximity() {
        val q = quote(100.0, hoch = 100.5, tief = 50.0)
        assertEquals(MoverGrund.Grund.ZAHLEN, MoverGrund.groundFor(q, zahlen = true, analyst = true))
        assertEquals(MoverGrund.Grund.ANALYST, MoverGrund.groundFor(q, zahlen = false, analyst = true))
        assertEquals(MoverGrund.Grund.HOCH, MoverGrund.groundFor(q, zahlen = false, analyst = false))
        assertEquals(MoverGrund.Grund.TIEF, MoverGrund.groundFor(quote(50.4, hoch = 100.0, tief = 50.0), false, false))
        assertNull(MoverGrund.groundFor(quote(70.0, hoch = 100.0, tief = 50.0), false, false))
    }

    @Test
    fun kindsInEnglish() {
        assertEquals(NachrichtArt.Art.ZAHLEN, NachrichtArt.kindsOf("Apple beats estimates as iPhone sales rise").first())
        assertTrue(NachrichtArt.Art.ANALYST in NachrichtArt.kindsOf("Morgan Stanley upgrades Tesla to overweight"))
        assertTrue(NachrichtArt.Art.UEBERNAHME in NachrichtArt.kindsOf("Chevron agrees to acquire rival in 50 billion deal"))
        assertTrue(NachrichtArt.Art.KAPITAL in NachrichtArt.kindsOf("Nvidia announces stock split and raises dividend"))
        assertTrue(NachrichtArt.Art.ZULASSUNG in NachrichtArt.kindsOf("FDA approves new obesity drug"))
        assertTrue(NachrichtArt.Art.AUFTRAG in NachrichtArt.kindsOf("Rheinmetall wins 2 billion contract from the army"))
        assertTrue(NachrichtArt.Art.SEKTOR in NachrichtArt.kindsOf("Chip stocks slide as export curbs loom"))
    }

    @Test
    fun kindsInGerman() {
        assertTrue(NachrichtArt.Art.ZAHLEN in NachrichtArt.kindsOf("SAP legt Quartalszahlen vor und hebt die Prognose"))
        assertTrue(NachrichtArt.Art.ANALYST in NachrichtArt.kindsOf("Goldman hebt Kursziel für Siemens an"))
        assertTrue(NachrichtArt.Art.UEBERNAHME in NachrichtArt.kindsOf("Konzern kündigt Übernahme an"))
        assertTrue(NachrichtArt.Art.KAPITAL in NachrichtArt.kindsOf("Bayer beschließt Aktienrückkauf"))
        assertTrue(NachrichtArt.Art.ZULASSUNG in NachrichtArt.kindsOf("EU erteilt Zulassung für Impfstoff"))
        // 0.77: record profit counts as earnings, a product upgrade not as an analyst rating
        assertTrue(NachrichtArt.Art.ZAHLEN in NachrichtArt.kindsOf("Energietechnik: 4,1 Milliarden Euro: Rekordgewinn bei Siemens Energy"))
        assertTrue(NachrichtArt.Art.ZAHLEN in NachrichtArt.kindsOf("Taisei Earnings Up In H1; Raises FY26 Guidance"))
        assertTrue(NachrichtArt.Art.ANALYST !in NachrichtArt.kindsOf("Rivian's Vans Got a Serious Upgrade. Could Another Major Fleet Deal Finally Follow?"))
        assertTrue(NachrichtArt.Art.ANALYST in NachrichtArt.kindsOf("Tesla upgraded to buy at Jefferies"))
        assertTrue(NachrichtArt.Art.AUFTRAG in NachrichtArt.kindsOf("Hensoldt erhält Großauftrag der Bundeswehr"))
        assertTrue(NachrichtArt.Art.SEKTOR in NachrichtArt.kindsOf("Rüstungswerte legen kräftig zu"))
    }

    @Test
    fun harmlessHeadlineHasNoKind() {
        assertTrue(NachrichtArt.kindsOf("Das Wetter bleibt am Wochenende wechselhaft").isEmpty())
        assertTrue(NachrichtArt.kindsOf("In order to continue, the committee met on Tuesday").isEmpty())
    }

    @Test
    fun sectorRowWithFallbackFields() {
        val z = Sektortabelle.zeile("XLK", 0.8, mapOf("trailingPE" to 24.0, "trailingAnnualDividendYield" to 0.009, "netAssets" to 5e10))
        assertEquals(24.0, z.kgv!!, 1e-9)
        assertEquals(0.9, z.rendite!!, 1e-9)
        assertEquals(5e10, z.marktwert!!, 1.0)
        val f = Sektortabelle.zeile("XLK", null, mapOf("forwardPE" to 20.0, "trailingPE" to 24.0, "yield" to 1.2, "marketCap" to 7e10, "netAssets" to 5e10))
        assertEquals(20.0, f.kgv!!, 1e-9)
        assertEquals(1.2, f.rendite!!, 1e-9)
        assertEquals(7e10, f.marktwert!!, 1.0)
        val leer = Sektortabelle.zeile("XLK", null, null)
        assertNull(leer.kgv); assertNull(leer.rendite); assertNull(leer.marktwert)
    }

    private fun optionArchive(vararg tage: Pair<Long, Int>) = Trendverlauf.Archiv(
        tage = mapOf("q" to tage.associate { (t, n) -> t to mapOf("AAA" to n) }),
    )

    @Test
    fun redditChangeToPreviousPeriod() {
        // 20 days of history, period 7 days: before 7 times 2, now 7 times 3
        val a = optionArchive(*(1L..20L).map { it to (if (it > 13L) 3 else 2) }.toTypedArray())
        assertEquals(50.0, RedditVorperiode.changeOf(a, "q", "AAA", 7, 20)!!, 1e-9)
    }

    @Test
    fun redditChangeOnlyWithFullPreviousPeriod() {
        val a = optionArchive(*(10L..20L).map { it to 3 }.toTypedArray())
        assertNull(RedditVorperiode.changeOf(a, "q", "AAA", 7, 20))
    }

    @Test
    fun firstDayAgainstOfferPrice() {
        val tag = 20_000L
        val ms = 86_400_000L
        val k = listOf(
            Candle((tag - 1) * ms + 1, 1.0, 1.0, 1.0, 5.0),
            Candle(tag * ms + 14 * 3_600_000L, 12.0, 12.0, 12.0, 12.0),
            Candle((tag + 1) * ms + 14 * 3_600_000L, 15.0, 15.0, 15.0, 15.0),
        )
        assertEquals(20.0, ErsterTag.resultOf(k, tag, 10.0)!!, 1e-9)
        assertNull(ErsterTag.resultOf(k, tag, null))
        assertNull(ErsterTag.resultOf(emptyList(), tag, 10.0))
        // First price only days after the start of trading: the day is missing
        assertNull(ErsterTag.resultOf(listOf(Candle((tag + 9) * ms, 1.0, 1.0, 1.0, 1.0)), tag, 10.0))
    }
}
