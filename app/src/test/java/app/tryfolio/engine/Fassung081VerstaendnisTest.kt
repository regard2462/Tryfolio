package app.tryfolio.engine

import app.tryfolio.engine.SignalUeberblick.Lage
import app.tryfolio.engine.SignalUeberblick.Quelle
import app.tryfolio.i18n.Verstaendnis081Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// comprehensibility (0.81): block of assessments in the overview, sorting of warrants, texts.
class Fassung081VerstaendnisTest {

    private fun z(q: Quelle, l: Lage) = SignalUeberblick.Zeile(q, l)

    @Test
    fun contradictionNeedsGreenAndRed() {
        assertTrue(SignalUeberblick.hasContradiction(listOf(z(Quelle.MODELLE, Lage.NEGATIV), z(Quelle.ANALYSTEN, Lage.POSITIV))))
        // yellow contradicts nothing
        assertFalse(SignalUeberblick.hasContradiction(listOf(z(Quelle.MODELLE, Lage.GEMISCHT), z(Quelle.ANALYSTEN, Lage.POSITIV))))
        assertFalse(SignalUeberblick.hasContradiction(listOf(z(Quelle.MODELLE, Lage.NEGATIV), z(Quelle.WAAGE, Lage.NEGATIV))))
        assertFalse(SignalUeberblick.hasContradiction(emptyList()))
        // even with three sources one green and one red signal are enough
        assertTrue(SignalUeberblick.hasContradiction(listOf(z(Quelle.LEVERMANN, Lage.POSITIV), z(Quelle.INSIDER, Lage.GEMISCHT), z(Quelle.WAAGE, Lage.NEGATIV))))
    }

    @Test
    fun blockOnlyFromTwoRows() {
        assertFalse(SignalUeberblick.showIt(emptyList()))
        assertFalse(SignalUeberblick.showIt(listOf(z(Quelle.WAAGE, Lage.POSITIV))))
        assertTrue(SignalUeberblick.showIt(listOf(z(Quelle.WAAGE, Lage.POSITIV), z(Quelle.INSIDER, Lage.POSITIV))))
    }

    @Test
    fun ratingsOnOneColorScale() {
        assertEquals(Lage.POSITIV, SignalUeberblick.modelsOf(Bewertungsmodelle.Einordnung.UNTERBEWERTET))
        assertEquals(Lage.GEMISCHT, SignalUeberblick.modelsOf(Bewertungsmodelle.Einordnung.FAIR))
        assertEquals(Lage.NEGATIV, SignalUeberblick.modelsOf(Bewertungsmodelle.Einordnung.UEBERBEWERTET))
        assertNull(SignalUeberblick.modelsOf(null))
        // analysts: without number or without level no row
        assertEquals(Lage.POSITIV, SignalUeberblick.analystSituation(AnalystenAnzeige.directionOf("strong_buy"), 54))
        assertEquals(Lage.GEMISCHT, SignalUeberblick.analystSituation(AnalystenAnzeige.directionOf("hold"), 12))
        assertEquals(Lage.NEGATIV, SignalUeberblick.analystSituation(AnalystenAnzeige.directionOf("sell"), 1))
        assertNull(SignalUeberblick.analystSituation(AnalystenAnzeige.directionOf("buy"), 0))
        assertNull(SignalUeberblick.analystSituation(AnalystenAnzeige.directionOf("none"), 20))
        assertEquals(Lage.POSITIV, SignalUeberblick.levermannSituation(Bewertungsblick.Ampel.GRUEN))
        assertEquals(Lage.GEMISCHT, SignalUeberblick.levermannSituation(Bewertungsblick.Ampel.GELB))
        assertEquals(Lage.NEGATIV, SignalUeberblick.levermannSituation(Bewertungsblick.Ampel.ROT))
        assertNull(SignalUeberblick.levermannSituation(null))
        assertEquals(Lage.POSITIV, SignalUeberblick.insider(InsiderTrend.Stufe.EHER_KAUFEND))
        assertEquals(Lage.GEMISCHT, SignalUeberblick.insider(InsiderTrend.Stufe.GEMISCHT))
        assertEquals(Lage.NEGATIV, SignalUeberblick.insider(InsiderTrend.Stufe.KLAR_VERKAUFEND))
        assertEquals(Lage.POSITIV, SignalUeberblick.balanceScale(BullBear.Stufe.KLAR_DAFUER))
        assertEquals(Lage.GEMISCHT, SignalUeberblick.balanceScale(BullBear.Stufe.AUSGEWOGEN))
        assertEquals(Lage.NEGATIV, SignalUeberblick.balanceScale(BullBear.Stufe.EHER_DAGEGEN))
    }

    @Test
    fun warrantsNearThePrice() {
        // calls and puts: delta closest to 0.5 (absolute value) first, worthless warrants last
        val calls = listOf("a" to 0.01, "b" to 0.9, "c" to 0.5, "d" to 0.45)
        assertEquals(listOf("c", "d", "b", "a"), DerivateListe.sortedByMoneyness(calls).map { it.first })
        val puts = listOf("a" to -0.02, "b" to -0.55, "c" to -0.95)
        assertEquals(listOf("b", "c", "a"), DerivateListe.sortedByMoneyness(puts).map { it.first })
        assertEquals(0.0, DerivateListe.distanceFromMoney(0.5), 1e-12)
        assertEquals(0.0, DerivateListe.distanceFromMoney(-0.5), 1e-12)
    }

    @Test
    fun textKeysInBothLanguages() {
        assertEquals(Verstaendnis081Texte.keyOf(true), Verstaendnis081Texte.keyOf(false))
        for (k in Verstaendnis081Texte.keyOf(true)) {
            val de = Verstaendnis081Texte.text(true, k, "x", "y")
            val en = Verstaendnis081Texte.text(false, k, "x", "y")
            assertTrue("$k (de)", de.isNotBlank())
            assertTrue("$k (en)", en.isNotBlank())
            for (t in listOf(de, en)) {
                assertFalse("Platzhalterrest in $k", t.contains('{'))
                assertFalse("Gedankenstrich in $k", '—' in t || '–' in t)
                assertFalse("Strichpunkt in $k", ';' in t)
            }
            // same placeholders in both languages
            val platz = Regex("\\{(\\d)\\}")
            val rohDe = Verstaendnis081Texte.text(true, k).let { platz.findAll(it).map { m -> m.value }.toSet() }
            val rohEn = Verstaendnis081Texte.text(false, k).let { platz.findAll(it).map { m -> m.value }.toSet() }
            assertEquals("Platzhalter in $k", rohDe, rohEn)
        }
    }

    @Test
    fun sentencesWithoutFillerAndWithNotice() {
        // the block names the contradiction and stands with the note next to it
        assertEquals("Die Einschätzungen widersprechen sich.", Verstaendnis081Texte.text(true, "sb.widerspruch"))
        assertEquals("Keine Anlageberatung", Verstaendnis081Texte.text(true, "sb.keine"))
        assertEquals("Not investment advice", Verstaendnis081Texte.text(false, "sb.keine"))
        // analysts advise, they do not instruct
        assertEquals("Raten zum Verkauf", Verstaendnis081Texte.text(true, "sb.an.verkaufen"))
        // no placeholders in the key sentence on total loss, no operating hints
        assertTrue(Verstaendnis081Texte.text(true, "dv.total").startsWith("Totalverlust"))
        assertFalse(Verstaendnis081Texte.text(true, "dv.total").contains("Ex-ante"))
        assertEquals("Raten zum Kauf", Verstaendnis081Texte.text(true, "sb.an.kaufen"))
        assertEquals("Verfall 17.04.2026", Verstaendnis081Texte.text(true, "dv.verfall", "17.04.2026"))
        assertEquals("Expiry 04/17/2026", Verstaendnis081Texte.text(false, "dv.verfall", "04/17/2026"))
    }
}
