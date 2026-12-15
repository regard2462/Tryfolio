package app.tryfolio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Dauerregeln fuer die Wortwahl der App-Texte: keine Floskeln, kein "nicht X, sondern Y", keine abgeloesten oder erfundenen
// Begriffe, keine Personal-Finance-Begriffe (kein Haushaltsbuch, kein Budget). Geprueft werden String-Literale der
// i18n-Dateien und der Texte-Objekte. Bekannte Stellen stehen in der Basisliste, neue Stellen sind rot.
class DauerregelnWortwahlTest {

    @Test
    fun keineFloskelnInTexten() {
        val funde = DauerregelnHilfe.fundeIn(DauerregelnHilfe.textLiterale()) { DauerregelnHilfe.hatFloskel(it.text) }
        DauerregelnHilfe.pruefe("floskel", "Keine Floskeln wie schlicht, tatsaechlich, eigentlich, im Kern, bemerkenswert, entscheidend ist", funde)
    }

    @Test
    fun keinNichtXSondernYInTexten() {
        val funde = DauerregelnHilfe.fundeIn(DauerregelnHilfe.textLiterale()) { DauerregelnHilfe.hatNichtSondern(it.text) }
        DauerregelnHilfe.pruefe("nicht-sondern", "Nicht die Figur nicht X, sondern Y (hoechstens einmal bei echter Verwechslung)", funde)
    }

    @Test
    fun keineAbgeloestenOderErfundenenBegriffe() {
        val funde = DauerregelnHilfe.fundeIn(DauerregelnHilfe.textLiterale()) { DauerregelnHilfe.hatAbgeloestenBegriff(it.text) }
        DauerregelnHilfe.pruefe(
            "begriffe",
            "Keine eingedeutschten oder erfundenen Begriffe (Schneller Wachser, Burggraben, bullisch, Stillhalter), kein Fehlalarm, unwahrscheinlicher statt weniger wahrscheinlich",
            funde,
        )
    }

    @Test
    fun keinePersonalFinanceBegriffe() {
        val funde = DauerregelnHilfe.fundeIn(DauerregelnHilfe.anzeigeLiterale()) { DauerregelnHilfe.hatPersonalFinance(it.text) }
        DauerregelnHilfe.pruefe("personal-finance", "Kein Haushaltsbuch, keine Ausgabenkategorien, keine Ausgabenverwaltung in der App", funde)
    }

    @Test
    fun suchtestErkenntWendungenUndLaesstNormalesStehen() {
        assertTrue(DauerregelnHilfe.hatFloskel("Das ist schlicht falsch"))
        assertTrue(DauerregelnHilfe.hatFloskel("Tatsächlich zugeflossen"))
        assertFalse(DauerregelnHilfe.hatFloskel("Zahlen und Fachbegriffe"))
        assertTrue(DauerregelnHilfe.hatNichtSondern("Das ist nicht rot, sondern gruen"))
        assertFalse(DauerregelnHilfe.hatNichtSondern("Nicht jeder Wert. Sondern nur dieser"))
        assertTrue(DauerregelnHilfe.hatAbgeloestenBegriff("Schneller Wachser"))
        assertTrue(DauerregelnHilfe.hatAbgeloestenBegriff("bullisch"))
        assertFalse(DauerregelnHilfe.hatAbgeloestenBegriff("Fast Grower"))
        assertTrue(DauerregelnHilfe.hatPersonalFinance("Mein Haushaltsbuch"))
        assertFalse(DauerregelnHilfe.hatPersonalFinance("Haushaltsrechner"))
    }
}
