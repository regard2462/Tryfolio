package app.tryfolio.engine

import app.tryfolio.engine.HausGegenlauf.Aenderung
import app.tryfolio.engine.HausGegenlauf.Bestand
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Analyst house against its own 13F holdings: direction, quarter assignment, thresholds, splits and the reconciliation of house against filer.
class Fassung0712HausGegenlaufTest {

    private fun ms(s: String) = LocalDate.parse(s).toEpochDay() * 86_400_000L
    private val jetzt = ms("2026-12-07")

    private fun verdictOf(haus: String, tag: String, nach: String, von: String = "", aktion: String = "main") =
        Analystenbilanz.Urteil(haus, ms(tag), nach, von, aktion)

    // 10 million shares at 100 dollars: a position of one billion
    private fun holdingChangeFixture(stichtag: String, vorher: Double, nachher: Double, kurs: Double = 100.0, kursVorher: Double = 100.0) =
        Aenderung(stichtag, vorher, nachher, kurs, kursVorher)

    private fun holdingFixture(name: String, vararg a: Aenderung) = listOf(Bestand(name, a.toList()))

    @Test
    fun directionOfRating() {
        for (s in listOf("Buy", "Strong Buy", "Overweight", "Outperform", "Market Outperform", "Positive")) assertEquals(s, 1, HausGegenlauf.directionOf(s))
        for (s in listOf("Sell", "Underweight", "Underperform", "Strong Sell", "Reduce")) assertEquals(s, -1, HausGegenlauf.directionOf(s))
        for (s in listOf("Hold", "Neutral", "Equal-Weight", "Market Perform", "", "Quatsch")) assertEquals(s, 0, HausGegenlauf.directionOf(s))
    }

    @Test
    fun quarterEndDates() {
        assertEquals(LocalDate.parse("2026-09-30"), HausGegenlauf.quarterEnd(LocalDate.parse("2026-08-12")))
        assertEquals(LocalDate.parse("2026-09-30"), HausGegenlauf.quarterEnd(LocalDate.parse("2026-09-30")))
        assertEquals(LocalDate.parse("2026-12-31"), HausGegenlauf.quarterEnd(LocalDate.parse("2026-10-01")))
        assertEquals(LocalDate.parse("2026-03-31"), HausGegenlauf.quarterEnd(LocalDate.parse("2026-01-01")))
        assertEquals(LocalDate.parse("2026-06-30"), HausGegenlauf.quarterEnd(LocalDate.parse("2026-04-15")))
        assertEquals(LocalDate.parse("2026-12-31"), HausGegenlauf.followingQuarterEnd(LocalDate.parse("2026-09-30")))
        assertEquals(LocalDate.parse("2027-03-31"), HausGegenlauf.followingQuarterEnd(LocalDate.parse("2026-12-31")))
        assertEquals("Q3 2026", HausGegenlauf.quarterName("2026-09-30"))
        assertNull(HausGegenlauf.quarterName("kaputt"))
    }

    @Test
    fun ratingInQuarterAgainstReductionInSameQuarter() {
        val u = listOf(verdictOf("Goldman Sachs", "2026-08-12", "Buy", "Neutral", "up"))
        val f = HausGegenlauf.counterMoveCases(u, holdingFixture("Goldman Sachs Group, Inc.", holdingChangeFixture("2026-09-30", 10e6, 6e6)), jetzt)
        assertEquals(1, f.size)
        assertTrue(f[0].kauft)
        assertEquals("2026-09-30", f[0].stichtag)
        assertEquals(-40.0, f[0].prozent!!, 1e-9)
        assertEquals(ms("2026-08-12"), f[0].zeit)
        assertEquals("Goldman Sachs", f[0].haus)
    }

    @Test
    fun quarterBeforeRatingDoesNotCount() {
        val u = listOf(verdictOf("Goldman Sachs", "2026-08-12", "Buy"))
        val f = HausGegenlauf.counterMoveCases(u, holdingFixture("Goldman Sachs", holdingChangeFixture("2026-06-30", 10e6, 6e6)), jetzt)
        assertTrue(f.isEmpty())
    }

    @Test
    fun followingQuarterCountsButNotTheOneAfter() {
        val u = listOf(verdictOf("Goldman Sachs", "2026-06-20", "Buy"))
        // Q2 is the same, Q3 the following quarter, Q4 no longer counts
        assertEquals(1, HausGegenlauf.counterMoveCases(u, holdingFixture("Goldman Sachs", holdingChangeFixture("2026-06-30", 10e6, 6e6)), jetzt).size)
        assertEquals(1, HausGegenlauf.counterMoveCases(u, holdingFixture("Goldman Sachs", holdingChangeFixture("2026-09-30", 10e6, 6e6)), jetzt).size)
        assertTrue(HausGegenlauf.counterMoveCases(u, holdingFixture("Goldman Sachs", holdingChangeFixture("2026-12-31", 10e6, 6e6)), jetzt).isEmpty())
        // Previous quarter (Q1) does not count
        assertTrue(HausGegenlauf.counterMoveCases(u, holdingFixture("Goldman Sachs", holdingChangeFixture("2026-03-31", 10e6, 6e6)), jetzt).isEmpty())
    }

    @Test
    fun ratingAfterLastReportedQuarterSaysNothing() {
        // Today 07.12.2026: quarter Q4 is not reported. The rating from November cannot be assessed.
        val u = listOf(verdictOf("Goldman Sachs", "2026-11-10", "Buy"))
        assertTrue(HausGegenlauf.counterMoveCases(u, holdingFixture("Goldman Sachs", holdingChangeFixture("2026-09-30", 10e6, 6e6)), jetzt).isEmpty())
    }

    @Test
    fun thresholdsPercentAmountAndExit() {
        val u = listOf(verdictOf("Morgan Stanley", "2026-08-12", "Overweight"))
        fun n(a: Aenderung) = HausGegenlauf.counterMoveCases(u, holdingFixture("Morgan Stanley", a), jetzt)
        // 19 % too little, 20 % enough
        assertTrue(n(holdingChangeFixture("2026-09-30", 10e6, 8.1e6)).isEmpty())
        assertEquals(1, n(holdingChangeFixture("2026-09-30", 10e6, 8e6)).size)
        // Amount below 10 million dollars: 100 000 shares at 50 dollars = 5 million
        assertTrue(n(holdingChangeFixture("2026-09-30", 100_000.0, 20_000.0, kurs = 50.0, kursVorher = 50.0)).isEmpty())
        // without a price no statement
        assertTrue(n(Aenderung("2026-09-30", 10e6, 5e6)).isEmpty())
        // Exit: minus 100 %
        val aus = n(holdingChangeFixture("2026-09-30", 10e6, 0.0))
        assertEquals(1, aus.size)
        assertTrue(aus[0].ausgestiegen)
        assertEquals(-100.0, aus[0].prozent!!, 1e-9)
        // no holdings in either quarter: no statement
        assertTrue(n(holdingChangeFixture("2026-09-30", 0.0, 0.0)).isEmpty())
    }

    @Test
    fun sellRecommendationAgainstAddOnBuy() {
        val u = listOf(verdictOf("UBS", "2026-07-02", "Sell", "Neutral", "down"))
        fun n(a: Aenderung) = HausGegenlauf.counterMoveCases(u, holdingFixture("UBS Group AG", a), jetzt)
        val zu = n(holdingChangeFixture("2026-09-30", 10e6, 14e6))
        assertEquals(1, zu.size)
        assertFalse(zu[0].kauft)
        assertEquals(40.0, zu[0].prozent!!, 1e-9)
        // new holding without a percentage
        val neu = n(holdingChangeFixture("2026-09-30", 0.0, 5e6))
        assertEquals(1, neu.size)
        assertNull(neu[0].prozent)
        // Sell and also reduced: no contradiction
        assertTrue(n(holdingChangeFixture("2026-09-30", 10e6, 5e6)).isEmpty())
        // Additional purchase below 20 %: too little
        assertTrue(n(holdingChangeFixture("2026-09-30", 10e6, 11.5e6)).isEmpty())
    }

    @Test
    fun buyAndIncreasedIsNoCase() {
        val u = listOf(verdictOf("Citigroup", "2026-08-12", "Buy"))
        assertTrue(HausGegenlauf.counterMoveCases(u, holdingFixture("Citigroup Inc", holdingChangeFixture("2026-09-30", 10e6, 15e6)), jetzt).isEmpty())
    }

    @Test
    fun holdAsLatestRatingSaysNothing() {
        val u = listOf(verdictOf("Barclays", "2026-08-12", "Overweight"), verdictOf("Barclays", "2026-10-20", "Equal-Weight", "Overweight", "down"))
        assertTrue(HausGegenlauf.counterMoveCases(u, holdingFixture("Barclays PLC", holdingChangeFixture("2026-09-30", 10e6, 5e6)), jetzt).isEmpty())
        assertTrue(HausGegenlauf.analystStances(u, jetzt).isEmpty())
    }

    @Test
    fun reaffirmationCountsAsRecommendation() {
        // main and reit carry the stance, even if Analystenbilanz.richtung returns null for them
        val u = listOf(verdictOf("Wells Fargo", "2026-08-12", "Overweight", "Overweight", "main"), verdictOf("Wells Fargo", "2026-08-20", "Overweight", "Overweight", "reit"))
        val f = HausGegenlauf.counterMoveCases(u, holdingFixture("Wells Fargo & Company/MN", holdingChangeFixture("2026-09-30", 10e6, 5e6)), jetzt)
        assertEquals(1, f.size)
        // the later confirmation is the last in the run, both belong to the run
        assertEquals(2, HausGegenlauf.analystStances(u, jetzt).single().einstufungen.size)
    }

    @Test
    fun interruptedStreakCountsOnlyLatest() {
        // Buy in May, hold in July, buy again in November: the run consists only of the rating from November
        val u = listOf(
            verdictOf("Jefferies", "2026-05-12", "Buy"), verdictOf("Jefferies", "2026-07-05", "Hold", "Buy", "down"),
            verdictOf("Jefferies", "2026-11-03", "Buy", "Hold", "up"),
        )
        val h = HausGegenlauf.analystStances(u, jetzt).single()
        assertEquals(1, h.einstufungen.size)
        assertTrue(HausGegenlauf.counterMoveCases(u, holdingFixture("Jefferies Financial Group Inc.", holdingChangeFixture("2026-06-30", 10e6, 5e6)), jetzt).isEmpty())
    }

    @Test
    fun ratingsOlderThanHalfYearDoNotCount() {
        val u = listOf(verdictOf("Jefferies", "2026-05-01", "Buy"))
        // 07.12. minus 183 days = 07.06.
        assertTrue(HausGegenlauf.analystStances(u, jetzt).isEmpty())
    }

    @Test
    fun futureRatingsAreSkipped() {
        val u = listOf(verdictOf("Jefferies", "2026-12-20", "Sell"), verdictOf("Jefferies", "2026-08-20", "Buy"))
        assertEquals(1, HausGegenlauf.analystStances(u, jetzt).single().richtung)
    }

    @Test
    fun splitInComparisonPeriodStaysOut() {
        val u = listOf(verdictOf("Goldman Sachs", "2026-08-12", "Buy"))
        // Stock split 2:1 on 15.08.: 10 million shares become 20 million (additional purchase), reversed 10 million would become 5 million (reverse 1:2)
        val split = ms("2026-08-15")
        assertTrue(HausGegenlauf.counterMoveCases(u, holdingFixture("Goldman Sachs", holdingChangeFixture("2026-09-30", 10e6, 4e6)), jetzt, listOf(split)).isEmpty())
        // without a split in the period: case
        assertEquals(1, HausGegenlauf.counterMoveCases(u, holdingFixture("Goldman Sachs", holdingChangeFixture("2026-09-30", 10e6, 4e6)), jetzt, listOf(ms("2026-02-01"))).size)
    }

    @Test
    fun reverseSplitWithoutKnownSplitDetectedByPrice() {
        val u = listOf(verdictOf("Goldman Sachs", "2026-08-12", "Buy"))
        // Reverse split 1:4: share count a quarter, price quadrupled, value of the position the same
        val a = holdingChangeFixture("2026-09-30", 40e6, 10e6, kurs = 400.0, kursVorher = 100.0)
        assertTrue(HausGegenlauf.isSplitSuspected(a, emptyList()))
        assertTrue(HausGegenlauf.counterMoveCases(u, holdingFixture("Goldman Sachs", a), jetzt).isEmpty())
        // genuine reduction: share count a quarter, price the same
        val echt = holdingChangeFixture("2026-09-30", 40e6, 10e6, kurs = 100.0, kursVorher = 100.0)
        assertFalse(HausGegenlauf.isSplitSuspected(echt, emptyList()))
        assertEquals(1, HausGegenlauf.counterMoveCases(u, holdingFixture("Goldman Sachs", echt), jetzt).size)
    }

    @Test
    fun oneFirmOneCaseTheLargest() {
        val u = listOf(verdictOf("Goldman Sachs", "2026-05-12", "Buy"), verdictOf("Goldman Sachs", "2026-08-12", "Buy"))
        val f = HausGegenlauf.counterMoveCases(
            u, holdingFixture("Goldman Sachs", holdingChangeFixture("2026-06-30", 10e6, 7e6), holdingChangeFixture("2026-09-30", 7e6, 2e6)), jetzt,
        )
        assertEquals(1, f.size)
        assertEquals("2026-09-30", f[0].stichtag)
    }

    @Test
    fun casesSortedByAmount() {
        val u = listOf(verdictOf("Goldman Sachs", "2026-08-12", "Buy"), verdictOf("Barclays", "2026-08-12", "Buy"))
        val b = holdingFixture("Goldman Sachs", holdingChangeFixture("2026-09-30", 10e6, 5e6)) + holdingFixture("Barclays", holdingChangeFixture("2026-09-30", 10e6, 2e6))
        val f = HausGegenlauf.counterMoveCases(u, b, jetzt)
        assertEquals(listOf("Barclays", "Goldman Sachs"), f.map { it.haus })
    }

    @Test
    fun priorityOfSource() {
        val e = Aenderung("2026-09-30", 10e6, 5e6, 100.0, 100.0, HausGegenlauf.Quelle.EDGAR)
        val y = Aenderung("2026-09-30", 10e6, 9e6, 100.0, 100.0, HausGegenlauf.Quelle.YAHOO)
        val z = HausGegenlauf.joinTogether(listOf(y, e))
        assertEquals(1, z.size)
        assertEquals(HausGegenlauf.Quelle.EDGAR, z[0].quelle)
    }

    @Test
    fun factorGrowsModerately() {
        assertEquals(0.0, HausGegenlauf.factorOf(0), 0.0)
        assertEquals(0.75, HausGegenlauf.factorOf(1), 0.0)
        assertEquals(1.0, HausGegenlauf.factorOf(2), 0.0)
        assertEquals(1.25, HausGegenlauf.factorOf(3), 0.0)
        assertEquals(1.25, HausGegenlauf.factorOf(9), 0.0)
    }

    // --- Reconciliation of house and filer

    @Test
    fun firmAndFilerBelongTogether() {
        val paare = listOf(
            "Goldman Sachs" to "Goldman Sachs Group, Inc.", "Goldman Sachs" to "GOLDMAN SACHS GROUP INC",
            "JP Morgan" to "JPMORGAN CHASE & CO", "J.P. Morgan" to "JPMorgan Chase & Co",
            "B of A Securities" to "BANK OF AMERICA CORP /DE/", "BofA Securities" to "Bank of America Corporation",
            "Morgan Stanley" to "MORGAN STANLEY", "Citigroup" to "CITIGROUP INC", "Citi" to "Citigroup Inc.",
            "UBS" to "UBS Group AG", "Deutsche Bank" to "DEUTSCHE BANK AG", "Wells Fargo" to "WELLS FARGO & COMPANY/MN",
            "RBC Capital" to "ROYAL BANK OF CANADA", "BMO Capital" to "BANK OF MONTREAL /CAN/", "TD Cowen" to "TORONTO DOMINION BANK",
            "Jefferies" to "Jefferies Financial Group Inc.", "Raymond James" to "RAYMOND JAMES FINANCIAL INC",
            "Piper Sandler" to "PIPER SANDLER & CO.", "Stifel Nicolaus" to "STIFEL FINANCIAL CORP",
            "Barclays" to "BARCLAYS PLC", "Oppenheimer" to "OPPENHEIMER & CO INC",
        )
        for ((a, b) in paare) assertTrue("$a ~ $b", HausListe.isSameAs(a, b))
    }

    @Test
    fun researchFirmNotWithSameNamedAssetManager() {
        val nein = listOf(
            "Oppenheimer" to "Oppenheimer Asset Management Inc.", "TD Cowen" to "TD Asset Management Inc", "Citizens JMP" to "Citigroup Inc",
            "Morgan Keegan" to "MORGAN STANLEY", "Needham & Company" to "Needham Investment Management LLC",
            "Evercore ISI" to "Evercore Wealth Management LLC", "Bernstein" to "AllianceBernstein L.P.", "Morningstar" to "Morningstar Investment Management",
            "Goldman Sachs" to "Goldman Sachs Bank USA Trust", "UBS" to "UBS Asset Management Americas", "Baird" to "Baird Financial Group",
            "Mitsubishi UFJ Morgan Stanley" to "MORGAN STANLEY", "BNP Paribas" to "BNP Paribas Asset Management Holding",
        )
        for ((a, b) in nein) assertFalse("$a !~ $b", HausListe.isSameAs(a, b))
    }

    @Test
    fun firmWithoutEntryComparesNameCore() {
        assertTrue(HausListe.isSameAs("Mizuho Securities", "Mizuho Securities Co Ltd"))
        assertFalse(HausListe.isSameAs("Mizuho", "Mizuho Markets Americas"))
        assertFalse(HausListe.isSameAs("", ""))
    }

    @Test
    fun listHasUniqueCiksAndNames() {
        assertEquals(HausListe.LISTE.size, HausListe.LISTE.map { it.cik }.toSet().size)
        val namen = HausListe.LISTE.flatMap { it.namen }
        assertEquals(namen.size, namen.toSet().size)
        // every name is already a name core
        for (h in HausListe.LISTE) for (n in h.namen) assertEquals("$n in ${h.name}", n, AnalystenHalter.coreOf(n))
        assertNotNull(HausListe.firmByCik("0000886982"))
    }
}
