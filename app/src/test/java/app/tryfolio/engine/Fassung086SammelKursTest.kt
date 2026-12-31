package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// bundled notification "N neue Schlagzeilen" (N new headlines): per headline today's change of the assigned stock
class Fassung086SammelKursTest {
    private val kuerzel = mapOf("Alpha Corp steigt" to "ALPH", "Beta AG faellt" to "BETA.DE", "Gamma flach" to "GAMM", "Delta ohne Kurs" to "DELT")
    private val prozent = mapOf("ALPH" to 1.84, "BETA.DE" to -2.06, "GAMM" to 0.0)

    private fun linesFor(titel: List<String>, de: Boolean) = Kursmeldung.headlineList(titel, de, { kuerzel[it] }, { prozent[it] })

    @Test fun plusAndMinusGerman() {
        assertEquals(listOf("Alpha Corp steigt  ALPH +1,8 %", "Beta AG faellt  BETA −2,1 %"), linesFor(listOf("Alpha Corp steigt", "Beta AG faellt"), true))
    }

    @Test fun plusAndMinusEnglish() {
        assertEquals(listOf("Alpha Corp steigt  ALPH +1.8%", "Beta AG faellt  BETA −2.1%"), linesFor(listOf("Alpha Corp steigt", "Beta AG faellt"), false))
    }

    @Test fun zeroGetsNoSign() {
        assertEquals(listOf("Gamma flach  GAMM 0,0 %"), linesFor(listOf("Gamma flach"), true))
    }

    @Test fun missingPriceStaysWithoutPercent() {
        assertEquals(listOf("Delta ohne Kurs"), linesFor(listOf("Delta ohne Kurs"), true))
    }

    @Test fun titleOnlyWithoutAssignment() {
        assertEquals(listOf("Allgemeine Marktmeldung"), linesFor(listOf("Allgemeine Marktmeldung"), false))
    }

    @Test fun nonFinitePriceStaysWithoutPercent() {
        assertEquals("Titel", Kursmeldung.priceHeadline("Titel", "ALPH", Double.NaN, true))
        assertEquals("Titel", Kursmeldung.priceHeadline("Titel", " ", 1.0, true))
    }

    @Test fun firstAssignedStockApplies() {
        // the assignment yields exactly one stock per title (the first); a second named stock does not appear
        val z = Kursmeldung.headlineList(listOf("Alpha und Beta"), true, { "ALPH" }, { prozent[it] })
        assertEquals(listOf("Alpha und Beta  ALPH +1,8 %"), z)
    }

    @Test fun longTitleIsShortenedAndEndStays() {
        val z = Kursmeldung.priceHeadline("Nvidia CEO Was Due to See Several Lawmakers Before the Hearing", "NVDA", 1.84, true)
        assertEquals("Nvidia CEO Was Due to See…  NVDA +1,8 %", z)
        assertTrue(z.length <= Kursmeldung.ZEILE_MAX)
    }

    @Test fun shortVersionForCollapsedRow() {
        val z = Kursmeldung.priceHeadline("Nvidia CEO Was Due to See Several Lawmakers Before the Hearing", "NVDA", 1.84, true, Kursmeldung.ZEILE_KURZ)
        assertEquals("Nvidia CEO Was…  NVDA +1,8 %", z)
        assertTrue(z.length <= Kursmeldung.ZEILE_KURZ)
    }

    @Test fun shortTitleStaysWhole() {
        assertEquals("Kurz", Kursmeldung.trimDown("Kurz", 10))
        assertEquals("Eins zwei…", Kursmeldung.trimDown("Eins zwei drei vier", 12))
    }
}
