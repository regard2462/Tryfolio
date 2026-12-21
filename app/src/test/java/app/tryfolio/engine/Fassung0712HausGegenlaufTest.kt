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

    private fun urteil(haus: String, tag: String, nach: String, von: String = "", aktion: String = "main") =
        Analystenbilanz.Urteil(haus, ms(tag), nach, von, aktion)

    // 10 million shares at 100 dollars: a position of one billion
    private fun aend(stichtag: String, vorher: Double, nachher: Double, kurs: Double = 100.0, kursVorher: Double = 100.0) =
        Aenderung(stichtag, vorher, nachher, kurs, kursVorher)

    private fun best(name: String, vararg a: Aenderung) = listOf(Bestand(name, a.toList()))

    @Test
    fun richtungDerEinstufung() {
        for (s in listOf("Buy", "Strong Buy", "Overweight", "Outperform", "Market Outperform", "Positive")) assertEquals(s, 1, HausGegenlauf.richtung(s))
        for (s in listOf("Sell", "Underweight", "Underperform", "Strong Sell", "Reduce")) assertEquals(s, -1, HausGegenlauf.richtung(s))
        for (s in listOf("Hold", "Neutral", "Equal-Weight", "Market Perform", "", "Quatsch")) assertEquals(s, 0, HausGegenlauf.richtung(s))
    }

    @Test
    fun quartalsenden() {
        assertEquals(LocalDate.parse("2026-09-30"), HausGegenlauf.quartalsende(LocalDate.parse("2026-08-12")))
        assertEquals(LocalDate.parse("2026-09-30"), HausGegenlauf.quartalsende(LocalDate.parse("2026-09-30")))
        assertEquals(LocalDate.parse("2026-12-31"), HausGegenlauf.quartalsende(LocalDate.parse("2026-10-01")))
        assertEquals(LocalDate.parse("2026-03-31"), HausGegenlauf.quartalsende(LocalDate.parse("2026-01-01")))
        assertEquals(LocalDate.parse("2026-06-30"), HausGegenlauf.quartalsende(LocalDate.parse("2026-04-15")))
        assertEquals(LocalDate.parse("2026-12-31"), HausGegenlauf.folgendes(LocalDate.parse("2026-09-30")))
        assertEquals(LocalDate.parse("2027-03-31"), HausGegenlauf.folgendes(LocalDate.parse("2026-12-31")))
        assertEquals("Q3 2026", HausGegenlauf.quartalName("2026-09-30"))
        assertNull(HausGegenlauf.quartalName("kaputt"))
    }

    @Test
    fun einstufungImQuartalGegenAbbauImSelbenQuartal() {
        val u = listOf(urteil("Goldman Sachs", "2026-08-12", "Buy", "Neutral", "up"))
        val f = HausGegenlauf.faelle(u, best("Goldman Sachs Group, Inc.", aend("2026-09-30", 10e6, 6e6)), jetzt)
        assertEquals(1, f.size)
        assertTrue(f[0].kauft)
        assertEquals("2026-09-30", f[0].stichtag)
        assertEquals(-40.0, f[0].prozent!!, 1e-9)
        assertEquals(ms("2026-08-12"), f[0].zeit)
        assertEquals("Goldman Sachs", f[0].haus)
    }

    @Test
    fun quartalVorDerEinstufungZaehltNicht() {
        val u = listOf(urteil("Goldman Sachs", "2026-08-12", "Buy"))
        val f = HausGegenlauf.faelle(u, best("Goldman Sachs", aend("2026-06-30", 10e6, 6e6)), jetzt)
        assertTrue(f.isEmpty())
    }

    @Test
    fun folgendesQuartalZaehltAberNichtDasUebernaechste() {
        val u = listOf(urteil("Goldman Sachs", "2026-06-20", "Buy"))
        // Q2 is the same, Q3 the following quarter, Q4 no longer counts
        assertEquals(1, HausGegenlauf.faelle(u, best("Goldman Sachs", aend("2026-06-30", 10e6, 6e6)), jetzt).size)
        assertEquals(1, HausGegenlauf.faelle(u, best("Goldman Sachs", aend("2026-09-30", 10e6, 6e6)), jetzt).size)
        assertTrue(HausGegenlauf.faelle(u, best("Goldman Sachs", aend("2026-12-31", 10e6, 6e6)), jetzt).isEmpty())
        // Previous quarter (Q1) does not count
        assertTrue(HausGegenlauf.faelle(u, best("Goldman Sachs", aend("2026-03-31", 10e6, 6e6)), jetzt).isEmpty())
    }

    @Test
    fun einstufungNachDemLetztenGemeldetenQuartalSagtNichts() {
        // Today 07.12.2026: quarter Q4 is not reported. The rating from November cannot be assessed.
        val u = listOf(urteil("Goldman Sachs", "2026-11-10", "Buy"))
        assertTrue(HausGegenlauf.faelle(u, best("Goldman Sachs", aend("2026-09-30", 10e6, 6e6)), jetzt).isEmpty())
    }

    @Test
    fun schwellenProzentBetragUndAusstieg() {
        val u = listOf(urteil("Morgan Stanley", "2026-08-12", "Overweight"))
        fun n(a: Aenderung) = HausGegenlauf.faelle(u, best("Morgan Stanley", a), jetzt)
        // 19 % too little, 20 % enough
        assertTrue(n(aend("2026-09-30", 10e6, 8.1e6)).isEmpty())
        assertEquals(1, n(aend("2026-09-30", 10e6, 8e6)).size)
        // Amount below 10 million dollars: 100 000 shares at 50 dollars = 5 million
        assertTrue(n(aend("2026-09-30", 100_000.0, 20_000.0, kurs = 50.0, kursVorher = 50.0)).isEmpty())
        // without a price no statement
        assertTrue(n(Aenderung("2026-09-30", 10e6, 5e6)).isEmpty())
        // Exit: minus 100 %
        val aus = n(aend("2026-09-30", 10e6, 0.0))
        assertEquals(1, aus.size)
        assertTrue(aus[0].ausgestiegen)
        assertEquals(-100.0, aus[0].prozent!!, 1e-9)
        // no holdings in either quarter: no statement
        assertTrue(n(aend("2026-09-30", 0.0, 0.0)).isEmpty())
    }

    @Test
    fun verkaufsempfehlungGegenZukauf() {
        val u = listOf(urteil("UBS", "2026-07-02", "Sell", "Neutral", "down"))
        fun n(a: Aenderung) = HausGegenlauf.faelle(u, best("UBS Group AG", a), jetzt)
        val zu = n(aend("2026-09-30", 10e6, 14e6))
        assertEquals(1, zu.size)
        assertFalse(zu[0].kauft)
        assertEquals(40.0, zu[0].prozent!!, 1e-9)
        // new holding without a percentage
        val neu = n(aend("2026-09-30", 0.0, 5e6))
        assertEquals(1, neu.size)
        assertNull(neu[0].prozent)
        // Sell and also reduced: no contradiction
        assertTrue(n(aend("2026-09-30", 10e6, 5e6)).isEmpty())
        // Additional purchase below 20 %: too little
        assertTrue(n(aend("2026-09-30", 10e6, 11.5e6)).isEmpty())
    }

    @Test
    fun kaufenUndAufgestocktIstKeinFall() {
        val u = listOf(urteil("Citigroup", "2026-08-12", "Buy"))
        assertTrue(HausGegenlauf.faelle(u, best("Citigroup Inc", aend("2026-09-30", 10e6, 15e6)), jetzt).isEmpty())
    }

    @Test
    fun haltenOderHaltenAlsJuengsteEinstufungSagtNichts() {
        val u = listOf(urteil("Barclays", "2026-08-12", "Overweight"), urteil("Barclays", "2026-10-20", "Equal-Weight", "Overweight", "down"))
        assertTrue(HausGegenlauf.faelle(u, best("Barclays PLC", aend("2026-09-30", 10e6, 5e6)), jetzt).isEmpty())
        assertTrue(HausGegenlauf.haltungen(u, jetzt).isEmpty())
    }

    @Test
    fun bestaetigungZaehltAlsEmpfehlung() {
        // main and reit carry the stance, even if Analystenbilanz.richtung returns null for them
        val u = listOf(urteil("Wells Fargo", "2026-08-12", "Overweight", "Overweight", "main"), urteil("Wells Fargo", "2026-08-20", "Overweight", "Overweight", "reit"))
        val f = HausGegenlauf.faelle(u, best("Wells Fargo & Company/MN", aend("2026-09-30", 10e6, 5e6)), jetzt)
        assertEquals(1, f.size)
        // the later confirmation is the last in the run, both belong to the run
        assertEquals(2, HausGegenlauf.haltungen(u, jetzt).single().einstufungen.size)
    }

    @Test
    fun unterbrochenerLaufZaehltNurDenJuengsten() {
        // Buy in May, hold in July, buy again in November: the run consists only of the rating from November
        val u = listOf(
            urteil("Jefferies", "2026-05-12", "Buy"), urteil("Jefferies", "2026-07-05", "Hold", "Buy", "down"),
            urteil("Jefferies", "2026-11-03", "Buy", "Hold", "up"),
        )
        val h = HausGegenlauf.haltungen(u, jetzt).single()
        assertEquals(1, h.einstufungen.size)
        assertTrue(HausGegenlauf.faelle(u, best("Jefferies Financial Group Inc.", aend("2026-06-30", 10e6, 5e6)), jetzt).isEmpty())
    }

    @Test
    fun einstufungenAelterAlsEinHalbesJahrZaehlenNicht() {
        val u = listOf(urteil("Jefferies", "2026-05-01", "Buy"))
        // 07.12. minus 183 days = 07.06.
        assertTrue(HausGegenlauf.haltungen(u, jetzt).isEmpty())
    }

    @Test
    fun einstufungenInDerZukunftWerdenUebergangen() {
        val u = listOf(urteil("Jefferies", "2026-12-20", "Sell"), urteil("Jefferies", "2026-08-20", "Buy"))
        assertEquals(1, HausGegenlauf.haltungen(u, jetzt).single().richtung)
    }

    @Test
    fun splitImVergleichszeitraumBleibtDraussen() {
        val u = listOf(urteil("Goldman Sachs", "2026-08-12", "Buy"))
        // Stock split 2:1 on 15.08.: 10 million shares become 20 million (additional purchase), reversed 10 million would become 5 million (reverse 1:2)
        val split = ms("2026-08-15")
        assertTrue(HausGegenlauf.faelle(u, best("Goldman Sachs", aend("2026-09-30", 10e6, 4e6)), jetzt, listOf(split)).isEmpty())
        // without a split in the period: case
        assertEquals(1, HausGegenlauf.faelle(u, best("Goldman Sachs", aend("2026-09-30", 10e6, 4e6)), jetzt, listOf(ms("2026-02-01"))).size)
    }

    @Test
    fun umgekehrterSplitOhneBekanntenSplitErkanntAmKurs() {
        val u = listOf(urteil("Goldman Sachs", "2026-08-12", "Buy"))
        // Reverse split 1:4: share count a quarter, price quadrupled, value of the position the same
        val a = aend("2026-09-30", 40e6, 10e6, kurs = 400.0, kursVorher = 100.0)
        assertTrue(HausGegenlauf.splitVerdacht(a, emptyList()))
        assertTrue(HausGegenlauf.faelle(u, best("Goldman Sachs", a), jetzt).isEmpty())
        // genuine reduction: share count a quarter, price the same
        val echt = aend("2026-09-30", 40e6, 10e6, kurs = 100.0, kursVorher = 100.0)
        assertFalse(HausGegenlauf.splitVerdacht(echt, emptyList()))
        assertEquals(1, HausGegenlauf.faelle(u, best("Goldman Sachs", echt), jetzt).size)
    }

    @Test
    fun einHausEinFallDerGroesste() {
        val u = listOf(urteil("Goldman Sachs", "2026-05-12", "Buy"), urteil("Goldman Sachs", "2026-08-12", "Buy"))
        val f = HausGegenlauf.faelle(
            u, best("Goldman Sachs", aend("2026-06-30", 10e6, 7e6), aend("2026-09-30", 7e6, 2e6)), jetzt,
        )
        assertEquals(1, f.size)
        assertEquals("2026-09-30", f[0].stichtag)
    }

    @Test
    fun faelleNachBetragSortiert() {
        val u = listOf(urteil("Goldman Sachs", "2026-08-12", "Buy"), urteil("Barclays", "2026-08-12", "Buy"))
        val b = best("Goldman Sachs", aend("2026-09-30", 10e6, 5e6)) + best("Barclays", aend("2026-09-30", 10e6, 2e6))
        val f = HausGegenlauf.faelle(u, b, jetzt)
        assertEquals(listOf("Barclays", "Goldman Sachs"), f.map { it.haus })
    }

    @Test
    fun quellenVorrang() {
        val e = Aenderung("2026-09-30", 10e6, 5e6, 100.0, 100.0, HausGegenlauf.Quelle.EDGAR)
        val y = Aenderung("2026-09-30", 10e6, 9e6, 100.0, 100.0, HausGegenlauf.Quelle.YAHOO)
        val z = HausGegenlauf.zusammen(listOf(y, e))
        assertEquals(1, z.size)
        assertEquals(HausGegenlauf.Quelle.EDGAR, z[0].quelle)
    }

    @Test
    fun faktorWaechstMaessig() {
        assertEquals(0.0, HausGegenlauf.faktor(0), 0.0)
        assertEquals(0.75, HausGegenlauf.faktor(1), 0.0)
        assertEquals(1.0, HausGegenlauf.faktor(2), 0.0)
        assertEquals(1.25, HausGegenlauf.faktor(3), 0.0)
        assertEquals(1.25, HausGegenlauf.faktor(9), 0.0)
    }

    // --- Reconciliation of house and filer

    @Test
    fun hausUndMelderGehoerenZusammen() {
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
        for ((a, b) in paare) assertTrue("$a ~ $b", HausListe.gleich(a, b))
    }

    @Test
    fun forschungshausNichtMitGleichnamigemVermoegensverwalter() {
        val nein = listOf(
            "Oppenheimer" to "Oppenheimer Asset Management Inc.", "TD Cowen" to "TD Asset Management Inc", "Citizens JMP" to "Citigroup Inc",
            "Morgan Keegan" to "MORGAN STANLEY", "Needham & Company" to "Needham Investment Management LLC",
            "Evercore ISI" to "Evercore Wealth Management LLC", "Bernstein" to "AllianceBernstein L.P.", "Morningstar" to "Morningstar Investment Management",
            "Goldman Sachs" to "Goldman Sachs Bank USA Trust", "UBS" to "UBS Asset Management Americas", "Baird" to "Baird Financial Group",
            "Mitsubishi UFJ Morgan Stanley" to "MORGAN STANLEY", "BNP Paribas" to "BNP Paribas Asset Management Holding",
        )
        for ((a, b) in nein) assertFalse("$a !~ $b", HausListe.gleich(a, b))
    }

    @Test
    fun hausOhneEintragVergleichtNamenskern() {
        assertTrue(HausListe.gleich("Mizuho Securities", "Mizuho Securities Co Ltd"))
        assertFalse(HausListe.gleich("Mizuho", "Mizuho Markets Americas"))
        assertFalse(HausListe.gleich("", ""))
    }

    @Test
    fun listeHatEindeutigeCiksUndNamen() {
        assertEquals(HausListe.LISTE.size, HausListe.LISTE.map { it.cik }.toSet().size)
        val namen = HausListe.LISTE.flatMap { it.namen }
        assertEquals(namen.size, namen.toSet().size)
        // every name is already a name core
        for (h in HausListe.LISTE) for (n in h.namen) assertEquals("$n in ${h.name}", n, AnalystenHalter.kern(n))
        assertNotNull(HausListe.nachCik("0000886982"))
    }
}
