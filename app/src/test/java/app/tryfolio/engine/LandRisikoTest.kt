package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.73] Score of the political and structural country risk for the stock finder
class LandRisikoTest {

    @Test
    fun nullWithoutAnything() {
        assertNull(LandRisiko.pointsOf(LandRisiko.Fakten()))
    }

    @Test
    fun onlyWgi() {
        assertEquals(90.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 90.0))!!, 1e-9)
        assertEquals(12.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 12.0))!!, 1e-9)
        // Without a World Bank number, but with one indication: base 50
        assertEquals(50.0, LandRisiko.pointsOf(LandRisiko.Fakten(reise = 2))!!, 1e-9)
    }

    @Test
    fun deductions() {
        // Sanctions of both lists: 50 - 12
        assertEquals(38.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, sanktionenEu = 2, sanktionenUs = 1))!!, 1e-9)
        // War -15, armed conflict -8
        assertEquals(35.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, konflikt = 2))!!, 1e-9)
        assertEquals(42.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, konflikt = 1))!!, 1e-9)
        // Travel advisory level 4 -8, level 3 -4, level 2 nothing
        assertEquals(42.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, reise = 4))!!, 1e-9)
        assertEquals(46.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, reise = 3))!!, 1e-9)
        assertEquals(50.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, reise = 2))!!, 1e-9)
        // [RM-25] OpenSanctions counts only with a sanctions regime: without a regime no deduction (seat of intermediaries, not a country risk)
        assertEquals(50.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, openSanctions = 7))!!, 1e-9)
        assertEquals(50.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, openSanctions = 120))!!, 1e-9)
        // with a regime: few hits -3, many -5, in addition to -6 for the regime
        assertEquals(41.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, sanktionenEu = 1, openSanctions = 7))!!, 1e-9)
        assertEquals(39.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, sanktionenEu = 1, openSanctions = 120))!!, 1e-9)
        // Structural problems: 3 each, at most three
        assertEquals(41.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, strukturen = 3))!!, 1e-9)
        assertEquals(41.0, LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, strukturen = 5))!!, 1e-9)
    }

    // [RM-28] Political deductions at most 30 together; structural problems count in addition
    @Test
    fun politicalDeductionsAreCapped() {
        // Before: 58 - 69 = below 0. Now: base (300 - 10) / 5 = 58, political raw 15 + 12 + 5 + 8 = 40, capped at 30, plus -9
        val f = LandRisiko.Fakten(wgi = 50.0, stabilitaet = 10.0, sanktionenEu = 1, sanktionenUs = 1, openSanctions = 400, konflikt = 2, reise = 4, strukturen = 3)
        assertEquals(19.0, LandRisiko.pointsOf(f)!!, 1e-9)
        val a = LandRisiko.politicalDeductions(f)
        assertEquals(30.0, a.sumOf { it.second }, 1e-9)
        // Conflict first, travel advisory last: war 15, sanctions 6 + 6, register 3 of 5, travel is dropped
        assertEquals(listOf("SANKTIONEN_EU" to 6.0, "SANKTIONEN_US" to 6.0, "REGISTER" to 3.0, "KRIEG" to 15.0), a)
        // Below the cap everything stays as calculated: 8 + 6 + 4 = 18
        assertEquals(18.0, LandRisiko.politicalDeductions(LandRisiko.Fakten(wgi = 50.0, konflikt = 1, sanktionenEu = 1, reise = 3)).sumOf { it.second }, 1e-9)
    }

    @Test
    fun cappedAtBottom() {
        // Everything bad: stops at 0
        val p = LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 3.0, sanktionenEu = 1, sanktionenUs = 1, openSanctions = 99, konflikt = 2, reise = 4, strukturen = 4))!!
        assertEquals(0.0, p, 1e-9)
    }

    @Test
    fun countryDoesNotCountByDefault() {
        // Standard: country 0, price trend 20, insider 10, sum 100; country points then do not change the total score
        assertEquals(0, Aktienfinder.Bereich.LAND.gewicht)
        assertEquals(15, Aktienfinder.Bereich.TREND.gewicht)
        assertEquals(10, Aktienfinder.Bereich.INSIDER.gewicht)
        assertEquals(100, Aktienfinder.Bereich.entries.sumOf { it.gewicht })
        val mit = Aktienfinder.assess(listOf(Aktienfinder.Daten(symbol = "A", name = "A", kgv = 10.0, landPunkte = 100.0))).single()
        val ohne = Aktienfinder.assess(listOf(Aktienfinder.Daten(symbol = "A", name = "A", kgv = 10.0, landPunkte = 0.0))).single()
        assertEquals(ohne.gesamt, mit.gesamt, 1e-9)
        // The section is computed anyway
        assertEquals(100.0, mit.bereiche.getValue(Aktienfinder.Bereich.LAND)!!, 1e-9)
    }

    private fun namesOf(vararg n: String) = n.map { Laenderrisiken.norm(it) }

    @Test
    fun coalitionParticipationIsNoConflictInCountry() {
        val jemen = Konflikte.Konflikt("Government of United Kingdom, Government of United States of America", "Government of Yemen (North Yemen)", 1)
        // USA and United Kingdom are only part of the coalition, Yemen is being attacked
        assertNull(LandRisiko.conflictLevel(listOf(jemen), namesOf("United States", "USA", "United States of America")))
        assertNull(LandRisiko.conflictLevel(listOf(jemen), namesOf("United Kingdom")))
        assertEquals(1, LandRisiko.conflictLevel(listOf(jemen), namesOf("Yemen")))
    }

    @Test
    fun interstateWar2CountsForBothSides() {
        val krieg = Konflikte.Konflikt("Government of Russia (Soviet Union)", "Government of Ukraine", 2)
        assertEquals(2, LandRisiko.conflictLevel(listOf(krieg), namesOf("Russia")))
        assertEquals(2, LandRisiko.conflictLevel(listOf(krieg), namesOf("Ukraine")))
        // Several conflicts: the most severe counts, a foreign name has no effect on the choice
        val rebellen = Konflikte.Konflikt("Government of Ukraine", "Gruppe", 1)
        assertEquals(2, LandRisiko.conflictLevel(listOf(rebellen, krieg), namesOf("Ukraine")))
        assertNull(LandRisiko.conflictLevel(emptyList(), namesOf("Ukraine")))
    }

    @Test
    fun conflictAndStabilityNotCountedTwice() {
        // WGI mean 60 with stability 0: without conflict the mean of six counts, with conflict that of the other five
        val ohne = LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, stabilitaet = 5.0))!!
        assertEquals(50.0, ohne, 1e-9)
        val mit = LandRisiko.pointsOf(LandRisiko.Fakten(wgi = 50.0, stabilitaet = 5.0, konflikt = 1))!!
        // Mean of the other five: (300 - 5) / 5 = 59, plus -8 for the conflict
        assertEquals(51.0, mit, 1e-9)
    }

    @Test
    fun countryAreaCounts() {
        // The section country affects the total score; without country points it counts as neutral with 50
        val mit = Aktienfinder.Daten(symbol = "A", name = "A", landPunkte = 100.0)
        val ohne = Aktienfinder.Daten(symbol = "A", name = "A")
        val g = mapOf(Aktienfinder.Bereich.LAND to 100.0)
        val a = Aktienfinder.assess(listOf(mit), g).single()
        val b = Aktienfinder.assess(listOf(ohne), g).single()
        assertEquals(100.0, a.gesamt, 1e-9)
        assertEquals(50.0, b.gesamt, 1e-9)
        assertEquals(100.0, a.bereiche.getValue(Aktienfinder.Bereich.LAND)!!, 1e-9)
        assertTrue(a.gruende.first().kennzahl == Aktienfinder.Kennzahl.LAND)
    }

    @Test
    fun highRiskOnlyWithHardFindings() {
        fun f(wgi: Double?, konflikt: Int? = null, reise: Int? = null, eu: Int = 0, us: Int = 0) =
            LandRisiko.Fakten(wgi = wgi, konflikt = konflikt, reise = reise, sanktionenEu = eu, sanktionenUs = us, openSanctions = 400, strukturen = 4)
        // Emerging markets with medium governance and travel advisory 2 or conflict of level 1
        assertEquals(false, LandRisiko.highOf(f(46.0, konflikt = 1, reise = 2)))
        assertEquals(false, LandRisiko.highOf(f(31.0, reise = 2)))
        assertEquals(false, LandRisiko.highOf(f(45.0, eu = 1, reise = 2)))
        // War with high governance and travel advisory 3 does not count
        assertEquals(false, LandRisiko.highOf(f(68.0, konflikt = 2, reise = 3)))
        // Bottom quarter, war with weak government, travel advisory 4, three sanctions regimes
        assertEquals(true, LandRisiko.highOf(f(20.0)))
        assertEquals(true, LandRisiko.highOf(f(35.0, konflikt = 2)))
        assertEquals(true, LandRisiko.highOf(f(60.0, reise = 4)))
        assertEquals(true, LandRisiko.highOf(f(60.0, eu = 2, us = 1)))
        assertEquals(false, LandRisiko.highOf(f(60.0, eu = 1, us = 1)))
        assertNull(LandRisiko.highOf(LandRisiko.Fakten()))
    }
}
