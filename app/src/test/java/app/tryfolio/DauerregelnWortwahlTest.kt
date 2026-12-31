package app.tryfolio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Standing rules for the wording of app texts: no filler phrases, no "not X but Y", no superseded or invented
// terms, no personal finance terms (no household book, no budget). String literals of the
// i18n files and the Texte objects are checked. Known places are in the baseline list, new places are red.
class DauerregelnWortwahlTest {

    @Test
    fun noStockPhrasesInTexts() {
        val funde = DauerregelnHilfe.findingsIn(DauerregelnHilfe.textFileLiterals()) { DauerregelnHilfe.hasStockPhrase(it.text) }
        DauerregelnHilfe.checkIt("floskel", "Keine Floskeln wie schlicht, tatsaechlich, eigentlich, im Kern, bemerkenswert, entscheidend ist", funde)
    }

    @Test
    fun noNotXButYInTexts() {
        val funde = DauerregelnHilfe.findingsIn(DauerregelnHilfe.textFileLiterals()) { DauerregelnHilfe.hasNotButPattern(it.text) }
        DauerregelnHilfe.checkIt("nicht-sondern", "Nicht die Figur nicht X, sondern Y (hoechstens einmal bei echter Verwechslung)", funde)
    }

    @Test
    fun noRetiredOrInventedTerms() {
        val funde = DauerregelnHilfe.findingsIn(DauerregelnHilfe.textFileLiterals()) { DauerregelnHilfe.hasRetiredTerm(it.text) }
        DauerregelnHilfe.checkIt(
            "begriffe",
            "Keine eingedeutschten oder erfundenen Begriffe (Schneller Wachser, Burggraben, bullisch, Stillhalter), kein Fehlalarm, unwahrscheinlicher statt weniger wahrscheinlich",
            funde,
        )
    }

    @Test
    fun noPersonalFinanceTerms() {
        val funde = DauerregelnHilfe.findingsIn(DauerregelnHilfe.displayLiterals()) { DauerregelnHilfe.hasPersonalFinanceTerm(it.text) }
        DauerregelnHilfe.checkIt("personal-finance", "Kein Haushaltsbuch, keine Ausgabenkategorien, keine Ausgabenverwaltung in der App", funde)
    }

    @Test
    fun scannerDetectsPhrasesAndKeepsNormalText() {
        assertTrue(DauerregelnHilfe.hasStockPhrase("Das ist schlicht falsch"))
        assertTrue(DauerregelnHilfe.hasStockPhrase("Tatsächlich zugeflossen"))
        assertFalse(DauerregelnHilfe.hasStockPhrase("Zahlen und Fachbegriffe"))
        assertTrue(DauerregelnHilfe.hasNotButPattern("Das ist nicht rot, sondern gruen"))
        assertFalse(DauerregelnHilfe.hasNotButPattern("Nicht jeder Wert. Sondern nur dieser"))
        assertTrue(DauerregelnHilfe.hasRetiredTerm("Schneller Wachser"))
        assertTrue(DauerregelnHilfe.hasRetiredTerm("bullisch"))
        assertFalse(DauerregelnHilfe.hasRetiredTerm("Fast Grower"))
        assertTrue(DauerregelnHilfe.hasPersonalFinanceTerm("Mein Haushaltsbuch"))
        assertFalse(DauerregelnHilfe.hasPersonalFinanceTerm("Haushaltsrechner"))
    }
}
