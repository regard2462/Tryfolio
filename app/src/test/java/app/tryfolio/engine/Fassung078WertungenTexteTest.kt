package app.tryfolio.engine

import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.ForschungTexte
import app.tryfolio.i18n.Strings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Version 0.78: the app's own assessments worded descriptively, the note about no investment advice reachable,
// long series unchanged as in the source.
class Fassung078WertungenTexteTest {

    private fun hasChanged(s: Strings): Map<String, String> = buildMap {
        for (i in 0..4) {
            put("bbLevel$i", s.bbLevel(i))
            put("bbBalanceSentence$i", s.bbBalanceSentence(i))
        }
        put("bbDafuer", s.bbDafuer)
        put("bbDagegen", s.bbDagegen)
        put("anBereinigt", s.anBereinigt)
        put("rdSentence", s.rdSentence("5 %"))
        put("rdSatzRand1", s.rdSentenceEdge("5 %", true))
        put("rdSatzRand0", s.rdSentenceEdge("5 %", false))
        for (art in listOf(1, -1, 2, 0)) put("bkValuationSentence$art", s.bkValuationSentence("5 %", art, "3 %"))
        for (e in listOf("GUENSTIG", "FAIR", "TEUER")) put("afClassification$e", s.afClassification(e))
        for (r in listOf(1, -1, 0)) put("epTendency$r", s.epTendency(r, "Öl"))
        for (u in listOf(1, 2)) for (l in listOf(1, -1)) for (gas in listOf(true, false)) put("epInventorySentence$u$l$gas", s.epInventorySentence(u, l, gas, false))
    }

    private val verbotenDe = listOf(
        "dafür", "dagegen", "lohnt", "Empfehl", "empfehl", "eher long", "eher short", "Eher zu", "günstig bewertet", "teuer bewertet", "fair bewertet", "bullish",
    )
    private val verbotenEn = listOf(
        "rather for", "rather against", "clearly for", "clearly against", "pay off", "pays off", "rather long", "rather short", "too cheap", "too expensive",
        "cheaply valued", "expensively valued", "bullish",
    )

    @Test
    fun noCallToActionAndNoDashes() {
        for ((s, verboten) in listOf<Pair<Strings, List<String>>>(De to verbotenDe, En to verbotenEn)) {
            for ((k, t) in hasChanged(s)) {
                assertTrue(k, t.isNotBlank())
                verboten.forEach { assertFalse("$k: $it", t.contains(it)) }
                listOf("—", "–", "…").forEach { assertFalse("$k: $it", t.contains(it)) }
            }
        }
    }

    @Test
    fun everyLevelHasItsOwnText() {
        for (s in listOf<Strings>(De, En)) {
            assertEquals(5, (0..4).map { s.bbLevel(it) }.toSet().size)
            assertEquals(5, (0..4).map { s.bbBalanceSentence(it) }.toSet().size)
        }
    }

    @Test
    fun noInvestmentAdviceNoteReachable() {
        assertTrue(De.bbHinweis.contains("Keine Anlageberatung"))
        assertTrue(En.bbHinweis.contains("Not investment advice"))
        assertTrue(De.dcNote.contains("Keine Anlageberatung"))
        assertTrue(En.dcNote.contains("Not investment advice"))
        assertTrue(De.afHinweis.contains("Keine Anlageberatung"))
        assertTrue(En.afHinweis.contains("Not investment advice"))
        assertTrue(De.anNote("10 %").contains("Keine Anlageberatung"))
        assertTrue(En.anNote("10 %").contains("Not investment advice"))
    }

    @Test
    fun longSeriesUnchangedFromTheSource() {
        val f = listOf("src/main/assets/globus/langreihen.json", "../app/src/main/assets/globus/langreihen.json").map { File(it) }.first { it.exists() }
        val datei = Langreihen.readFrom(f.readText(Charsets.UTF_8))!!
        // Norges Bank: price series with more than five significant digits, interest rates with more than two decimal places
        val preise = datei.laender.getValue("NOR").reihen.getValue(Langreihen.Art.PREISE)
        assertTrue(preise.werte.filterNotNull().any { Math.abs(it * 1e4 - Math.rint(it * 1e4)) > 1e-6 })
        val zins = datei.laender.getValue("NOR").reihen.getValue(Langreihen.Art.ZINS)
        assertTrue(zins.werte.filterNotNull().any { Math.abs(it * 100 - Math.rint(it * 100)) > 1e-6 })
        assertFalse(ForschungTexte.text(true, "lr.gerundet", emptyList()).contains("gerundet"))
        assertFalse(ForschungTexte.text(false, "lr.gerundet", emptyList()).contains("rounded"))
    }
}
