package app.tryfolio.engine

import app.tryfolio.i18n.Runde9aTexte
import app.tryfolio.market.Politik
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

// round 9, part a (security page derivatives and background, copy trading): delta and sorting of derivatives, date windows,
// names, search, footer texts, shareholding chains, group management, study phases.
class Fassung081Runde9aTest {

    @Test fun textsHaveBothLanguagesAndNoDashes() {
        assertEquals(Runde9aTexte.keyOf(true), Runde9aTexte.keyOf(false))
        for (k in Runde9aTexte.keyOf(true)) for (de in listOf(true, false)) {
            val t = Runde9aTexte.text(de, k)
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Signale", t.contains("Signale"))
            assertFalse("$k: Semikolon", t.contains(";"))
        }
    }

    @Test fun pvNoteNamesTotalAndHistory() {
        val t = Runde9aTexte.pvNote(true, 129, 124, 1, 2)
        assertTrue(t.startsWith("Von 129 gemeldeten Geschäften stehen 124 im Verlauf"))
        assertTrue(t.contains("1 Geschäft ohne Kurs bleibt außen vor."))
        assertTrue(t.contains("2 Verkäufe betreffen"))
        assertFalse(Runde9aTexte.pvNote(false, 10, 10, 0, 0).contains("left out"))
    }

    @Test fun numberWithoutNegativeZeroAndWithRealMinus() {
        assertEquals("0,00", Runde9a.numberWithMinus(-0.0, 2, Locale.GERMANY))
        assertEquals("0,00", Runde9a.numberWithMinus(-0.004, 2, Locale.GERMANY))
        assertEquals("−0,45", Runde9a.numberWithMinus(-0.448, 2, Locale.GERMANY))
        assertEquals("−0,448", Runde9a.numberWithMinus(-0.448, 3, Locale.GERMANY))
        assertEquals("0.50", Runde9a.numberWithMinus(0.5, 2, Locale.US))
    }

    @Test fun deltaFromAppliesToRoundedDisplay() {
        // 0.996 appears as „1,00“ and belongs to „Delta ab 1,00“ (delta from 1.00)
        assertTrue(Runde9a.isDeltaRelevant(0.996, 1.0))
        assertTrue(Runde9a.isDeltaRelevant(-0.996, 1.0))
        assertFalse(Runde9a.isDeltaRelevant(0.994, 1.0))
        assertTrue(Runde9a.isDeltaRelevant(0.897, 0.90))
        // worthless warrants stay out
        assertFalse(Runde9a.isDeltaRelevant(0.001, 0.0))
        assertTrue(Runde9a.isDeltaRelevant(0.5, 0.0))
    }

    @Test fun sortingByExtraColumns() {
        // (name, delta) with strike, price and expiry per name
        val liste = listOf("a" to 0.3, "b" to 0.6, "c" to 0.1)
        val strike = mapOf("a" to 50.0, "b" to 40.0, "c" to 60.0)
        val preis = mapOf("a" to 2.0, "b" to 5.0, "c" to 0.5)
        val verfall = mapOf("a" to 3.0, "b" to 1.0, "c" to 2.0)
        fun s(sp: Runde9a.Spalte, auf: Boolean) = Runde9a.sortRows(liste, sp, auf, { verfall[it]!! }, { strike[it]!! }, { preis[it]!! }).map { it.first }
        assertEquals(listOf("b", "c", "a"), s(Runde9a.Spalte.ZWEIT, true))
        assertEquals(listOf("b", "a", "c"), s(Runde9a.Spalte.SCHWELLE, true))
        assertEquals(listOf("b", "a", "c"), s(Runde9a.Spalte.PREIS, false))
        assertEquals(listOf("c", "a", "b"), s(Runde9a.Spalte.HAUPT, true))
    }

    @Test fun dateWindowStaysOrdered() {
        // start behind the end: the end follows
        assertEquals(30L to 30L, Runde9a.dateRangeLimits(10L, 20L, true, 30L))
        // end before the start: the start follows
        assertEquals(5L to 5L, Runde9a.dateRangeLimits(10L, 20L, false, 5L))
        // valid windows stay, also without limit
        assertEquals(15L to 20L, Runde9a.dateRangeLimits(10L, 20L, true, 15L))
        assertEquals(10L to 25L, Runde9a.dateRangeLimits(10L, 0L, false, 25L))
        assertEquals(15L to 0L, Runde9a.dateRangeLimits(0L, 0L, true, 15L))
    }

    @Test fun factorBarJumpsFromAllToSmallestFactor() {
        assertEquals(2, Runde9a.nextFactor(0, 2, 20))
        assertEquals(3, Runde9a.nextFactor(2, 2, 20))
        assertEquals(20, Runde9a.nextFactor(20, 2, 20))
    }

    @Test fun gammaPerUnderlyingInTradingCurrency() {
        // 0.0575 per euro at 0.912 euro per dollar are 0.0524 per dollar
        assertEquals(0.0524, Runde9a.gammaPerUnderlying(0.0575, 0.912), 0.0001)
        assertEquals(0.0575, Runde9a.gammaPerUnderlying(0.0575, 0.0), 1e-12)
    }

    @Test fun openBracketIsClosed() {
        assertEquals("Levoxyl (levothyroxine sodium)", Runde9a.closeParenthesis("Levoxyl (levothyroxine sodium"))
        assertEquals("Dopamine (HCl)", Runde9a.closeParenthesis("Dopamine (HCl)"))
    }

    @Test fun namesFromFilingsWithLegalForm() {
        assertEquals("Novartis AG ADR", Runde9a.capitalizeLegalForm("Novartis Ag ADR"))
        assertEquals("Reof XXV, LLC", Runde9a.capitalizeLegalForm("Reof Xxv, LLC"))
        assertEquals("Spa Holdings", Runde9a.capitalizeLegalForm("Spa Holdings"))
        assertEquals("Intel Corp", Runde9a.capitalizeLegalForm("Intel Corp"))
        assertEquals("John Fetterman", Runde9a.nameCasing("JOHN FETTERMAN"))
        assertEquals("Jean-Luc Picard", Runde9a.nameCasing("JEAN-LUC PICARD"))
        assertEquals("McCaul", Runde9a.nameCasing("McCaul"))
    }

    @Test fun ownCompanyIsNoMajorShareholder() {
        assertTrue(Runde9a.isOwnCompany("INTEL CORP", "Intel Corporation"))
        assertTrue(Runde9a.isOwnCompany("Alphabet Inc.", "Alphabet Inc. Class A"))
        assertFalse(Runde9a.isOwnCompany("Vanguard Group Inc", "Intel Corporation"))
        assertFalse(Runde9a.isOwnCompany("BlackRock, Inc.", "Intel Corporation"))
        assertFalse(Runde9a.isOwnCompany("", "Intel Corporation"))
    }

    @Test fun searchAlsoMatchesNicknames() {
        assertTrue(Runde9a.isSeriesNameMatch("Rafael Cruz", "ted"))
        assertTrue(Runde9a.isSeriesNameMatch("Rafael Cruz", "Ted Cruz"))
        assertTrue(Runde9a.isSeriesNameMatch("Thomas Tuberville", "tommy"))
        assertTrue(Runde9a.isSeriesNameMatch("Daniel Sullivan", "dan"))
        assertTrue(Runde9a.isSeriesNameMatch("John Ricketts", "pete"))
        assertTrue(Runde9a.isSeriesNameMatch("William Hagerty", "bill"))
        assertFalse(Runde9a.isSeriesNameMatch("Thomas Tuberville", "bob"))
        assertFalse(Runde9a.isSeriesNameMatch("Rafael Cruz", "pete"))
        assertTrue(Runde9a.isSeriesNameMatch("Nancy Pelosi", "pelo"))
    }

    @Test fun hitsInTheStateComeFirst() {
        val l = listOf("McCaul" to "TX10", "Khanna" to "CA17", "Case" to "HI1", "Pelosi" to "CA11")
        assertEquals(listOf("Khanna", "Pelosi", "McCaul", "Case"), Runde9a.placeMatchesFirst(l, "CA") { it.second }.map { it.first })
        assertEquals(l, Runde9a.placeMatchesFirst(l, "") { it.second })
    }

    @Test fun senatorWithTwoSpellingsIsOneEntry() {
        fun m(id: String, v: String, n: String, tag: String) = Politik.SenatMeldung(id, v, n, eingang = tag)
        val d = Politik.SenatDatei(
            stand = "2026-11-01",
            meldungen = listOf(m("1", "John", "Fetterman", "2026-10-07"), m("2", "JOHN", "FETTERMAN", "2024-07-12"), m("3", "Sheldon", "Whitehouse", "2026-09-01")),
        )
        val p = Politik.personsOf(d, 1_790_000_000_000L)
        assertEquals(2, p.size)
        val f = p.first { it.name.contains("Fetterman") }
        assertEquals("John Fetterman", f.name)
        assertEquals(2, f.meldungen.size)
        assertEquals("Fetterman|John", f.schluessel)
    }

    @Test fun committeesInGerman() {
        assertEquals("Umwelt und öffentliche Arbeiten", Runde9a.committeeName("Environment and Public Works", true))
        assertEquals("Justiz", Runde9a.committeeName("Senate Committee on the Judiciary", true))
        assertEquals("Haushalt", Runde9a.committeeName("Budget", true))
        assertEquals("Budget", Runde9a.committeeName("Budget", false))
        assertEquals("United States Senate Caucus on International Narcotics Control", Runde9a.committeeName("United States Senate Caucus on International Narcotics Control", true))
        assertFalse(Runde9a.hasOnlyCommittees(listOf("Budget", "United States Senate Caucus on International Narcotics Control")))
        assertTrue(Runde9a.hasOnlyCommittees(listOf("Budget", "Judiciary")))
    }

    @Test fun footerListGetsBulletsForTheNote() {
        val hinweis = "Geschäfte von US-Senatoren.\n• Der Betrag steht als Spanne\n• Neueste Meldung vom 04.11.2026"
        val t = Runde9a.footerText(hinweis, "Beträge sind Spannen. Papiermeldungen fehlen. Mitglieder werden täglich abgeglichen.")
        assertTrue(t.contains("• Neueste Meldung vom 04.11.2026\n• Beträge sind Spannen.\n• Papiermeldungen fehlen.\n• Mitglieder werden täglich abgeglichen."))
        assertEquals("Hinweis. Notiz.", Runde9a.footerText("Hinweis.", "Notiz."))
        assertEquals("Hinweis", Runde9a.footerText("Hinweis", ""))
    }

    @Test fun brokenUrlAfterWwwIsRepaired() {
        assertEquals("Siehe https://www.youtube.com/watch", Runde9a.repairedLinks("Siehe https://www. youtube.com/watch"))
        assertEquals("kein Link www. test", Runde9a.repairedLinks("kein Link www. test"))
    }

    @Test fun trialPhasesAddUpToTotal() {
        val v = Runde9a.phaseDistribution(listOf(1, 1, 2, 3, 3, 3, 4, 0, 0))
        assertEquals(listOf(1 to 2, 2 to 1, 3 to 3, 4 to 1, 0 to 2), v)
        assertEquals(9, v.sumOf { it.second })
        assertEquals(emptyList<Pair<Int, Int>>(), Runde9a.phaseDistribution(emptyList()))
    }

    @Test fun currentCeoFromSecApplies() {
        val wd = listOf(
            Konzern.Person("Michelle Holthaus", rollen = listOf(Konzern.Rolle.CEO)),
            Konzern.Person("Pat Gelsinger", rollen = listOf(Konzern.Rolle.MITGLIED), seit = "2021"),
            Konzern.Person("Lip-Bu Tan", rollen = listOf(Konzern.Rolle.MITGLIED), seit = "2022"),
        )
        val sec = listOf(Konzern.Person("Lip-Bu Tan", rollen = listOf(Konzern.Rolle.CEO, Konzern.Rolle.MITGLIED)))
        val bereinigt = Runde9a.reconcileCeo(wd, sec)
        assertEquals(listOf("Pat Gelsinger", "Lip-Bu Tan"), bereinigt.map { it.name })
        // without CEO in the SEC data Wikidata stays as it is
        assertEquals(wd.size, Runde9a.reconcileCeo(wd, emptyList()).size)
        // the year of the board does not apply to the new role of CEO
        val zusammen = Konzern.mergePeople(bereinigt, sec)
        val tan = zusammen.first { it.name == "Lip-Bu Tan" }
        assertTrue(Konzern.Rolle.CEO in tan.rollen)
        assertEquals("", tan.seit)
        assertEquals("2021", zusammen.first { it.name == "Pat Gelsinger" }.seit)
    }

    @Test fun ownershipChainDoesNotCountRepeatedly() {
        data class B(val sym: String, val name: String, val wert: Double)
        val l = listOf(
            B("TMUS", "Deutsche Telekom AG", 151.0), B("TMUS", "T-Mobile Global Zwischenholding GmbH", 144.0),
            B("TMUS", "Deutsche Telekom Holding B.V.", 128.0), B("TMUS", "Srini Gopalan", 1.0), B("AAPL", "Tim Cook", 3.0),
        )
        val r = Runde9a.cleanedChain(l, { it.sym }, { it.name }, { it.wert })
        assertEquals(3, r.size)
        assertEquals(152.0, r.filter { it.sym == "TMUS" }.sumOf { it.wert }, 1e-9)
        assertTrue(Runde9a.isCorporateEntity("Deutsche Telekom Holding B.V."))
        assertFalse(Runde9a.isCorporateEntity("Tim Cook"))
    }

    @Test fun filingsOfLastTwelveMonths() {
        val tag = 86_400_000L
        val jetzt = 1_000L * tag
        assertEquals(2, Runde9a.filingsLast12Months(listOf(jetzt - 10 * tag, jetzt - 364 * tag, jetzt - 400 * tag), jetzt))
    }

    @Test fun boardWithoutSecIsCleaned() {
        fun p(n: String, vararg r: String) = Konzern.Person(n, rollen = r.toList())
        val sec = listOf("Anna Alt", "Ben Bauer", "Cora Conrad", "Dirk Dorn", "Eva Eich", "Fritz Falk").map { p(it, Konzern.Rolle.MITGLIED) }
        val wd = listOf(p("Pat Gelsinger", Konzern.Rolle.MITGLIED), p("Anna Alt", Konzern.Rolle.MITGLIED), p("Gina Gast", Konzern.Rolle.VORSITZ, Konzern.Rolle.MITGLIED))
        val r = Runde9a.reconcileBoard(wd, sec)
        assertEquals(listOf("Anna Alt", "Gina Gast"), r.map { it.name })
        assertEquals(listOf(Konzern.Rolle.VORSITZ), r.last().rollen)
        // too few directors at the SEC: nothing is removed
        assertEquals(3, Runde9a.reconcileBoard(wd, sec.take(3)).size)
    }

    @Test fun secFilersInUsualOrder() {
        assertEquals("Thomas M Siebel", Runde9a.displayPerson("Siebel Thomas M"))
        assertEquals("Vanguard Group Inc", Runde9a.displayPerson("Vanguard Group Inc"))
        assertEquals("", Runde9a.displayPerson(""))
    }

    @Test fun reportingServiceOnlyWhereCertain() {
        assertEquals("Regulatory News Service", Runde9a.reportingService("RNS"))
        assertEquals("PR Newswire", Runde9a.reportingService("PRN"))
        assertEquals("BZW", Runde9a.reportingService("BZW"))
    }
}
