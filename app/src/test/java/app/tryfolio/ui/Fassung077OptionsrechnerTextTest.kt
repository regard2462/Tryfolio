package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.engine.Optionsrechner
import app.tryfolio.engine.Optionsrechner.Art
import app.tryfolio.engine.Optionsrechner.Bein
import app.tryfolio.engine.Optionsrechner.Vorlage
import app.tryfolio.i18n.I18n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Key message and plain-text row of the options calculator from fixed example numbers (long call, bull call spread, covered call).
class Fassung077OptionsrechnerTextTest {
    private val kurs = 30.33
    private fun asFixed(t: String) = t.replace(' ', ' ')
    private fun priceFor(v: Double) = asFixed(Fmt.price(v, "$"))
    private fun moneyText(v: Double) = asFixed(Fmt.moneyIn(v, "$", 0))

    private fun sentenceOrRate(beine: List<Bein>): Pair<Optionsrechner.Ergebnis, String> {
        val e = Optionsrechner.evaluate(beine, kurs, emptyList(), 1_800_000_000L, 1_797_000_000L)
        return e to strategySummarySentence("SMCI", "27. Nov.", kurs, e, beine)
    }

    private val longCall = listOf(Bein(Art.CALL, 1, 30.0, 2.08, 0.74))
    private val bull = listOf(Bein(Art.CALL, 1, 30.0, 2.08, 0.74), Bein(Art.CALL, -1, 35.0, 0.50, 0.70))
    private val covered = listOf(Bein(Art.AKTIE, 1, 0.0, 30.33, 0.0), Bein(Art.CALL, -1, 35.0, 2.10, 0.60))

    private fun forLanguage(l: Lang, block: () -> Unit) {
        val alt = I18n.lang
        I18n.lang = l
        try { block() } finally { I18n.lang = alt }
    }

    @Test
    fun longCall() = forLanguage(Lang.DE) {
        val (e, s) = sentenceOrRate(longCall)
        assertEquals("Call kaufen: Gewinn über ${priceFor(32.08)}", plainStrategyText(Vorlage.LONG_CALL, e, longCall))
        assertTrue(s, s.startsWith("Einsatz ${moneyText(208.0)}. Gewinn, wenn SMCI am 27. Nov. über ${priceFor(32.08)} steht ("))
        assertTrue(s, s.contains(Fmt.signedPct((32.08 / kurs - 1) * 100, 1).replace(' ', ' ')))
        assertTrue(s, s.endsWith("Größter Verlust ${moneyText(208.0)}."))
        assertFalse(s, s.contains("Größter Gewinn"))
    }

    @Test
    fun bullCallSpread() = forLanguage(Lang.DE) {
        val (e, s) = sentenceOrRate(bull)
        assertEquals("Call kaufen und höheren Call verkaufen: Gewinn über ${priceFor(31.58)}, höchstens ${moneyText(342.0)}", plainStrategyText(Vorlage.BULL_CALL_SPREAD, e, bull))
        assertTrue(s, s.startsWith("Einsatz ${moneyText(158.0)}. Gewinn, wenn SMCI am 27. Nov. über ${priceFor(31.58)} steht ("))
        assertTrue(s, s.endsWith("Größter Gewinn ${moneyText(342.0)}. Größter Verlust ${moneyText(158.0)}."))
    }

    @Test
    fun coveredCall() = forLanguage(Lang.DE) {
        val (e, s) = sentenceOrRate(covered)
        assertEquals("Aktie halten und Call verkaufen: ${moneyText(210.0)} Einnahme, Gewinn begrenzt ab ${priceFor(35.0)}", plainStrategyText(Vorlage.COVERED_CALL, e, covered))
        assertTrue(s, s.startsWith("Einnahme ${moneyText(210.0)}. Gewinn, wenn SMCI am 27. Nov. über ${priceFor(28.23)} steht ("))
        assertTrue(s, s.contains("Größter Gewinn ${moneyText(677.0)}."))
        assertTrue(s, s.endsWith("Größter Verlust ${moneyText(2823.0)}."))
    }

    @Test
    fun englishSentences() = forLanguage(Lang.EN) {
        val (e, s) = sentenceOrRate(longCall)
        assertEquals("Buy a call: profit above ${priceFor(32.08)}", plainStrategyText(Vorlage.LONG_CALL, e, longCall))
        assertTrue(s, s.startsWith("Cost ${moneyText(208.0)}. Profit if SMCI is above ${priceFor(32.08)} on 27. Nov. ("))
        assertTrue(s, s.endsWith("Largest loss ${moneyText(208.0)}."))
    }

    @Test
    fun unlimitedLossAndOwnOptions() = forLanguage(Lang.DE) {
        val shortCall = listOf(Bein(Art.CALL, -1, 30.0, 2.0, 0.5))
        val (e, s) = sentenceOrRate(shortCall)
        assertTrue(s, s.startsWith("Einnahme ${moneyText(200.0)}."))
        assertTrue(s, s.endsWith("Verlust unbegrenzt."))
        assertNull(plainStrategyText(Vorlage.EIGENE, e, shortCall))
    }

    @Test
    fun twoBreakEvenPoints() = forLanguage(Lang.DE) {
        val straddle = listOf(Bein(Art.CALL, 1, 30.0, 2.0, 0.5), Bein(Art.PUT, 1, 30.0, 1.5, 0.5))
        val (e, s) = sentenceOrRate(straddle)
        assertTrue(s, s.contains("außerhalb von ${priceFor(26.5)} und ${priceFor(33.5)} steht."))
        assertEquals("Call und Put kaufen: Gewinn über ${priceFor(33.5)} oder unter ${priceFor(26.5)}", plainStrategyText(Vorlage.STRADDLE, e, straddle))
    }
}
