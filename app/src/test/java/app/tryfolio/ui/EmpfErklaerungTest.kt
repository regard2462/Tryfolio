package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.engine.Abhaengigkeiten.Abschnitt
import app.tryfolio.engine.Einflussverzeichnis.Art
import app.tryfolio.engine.Abhaengigkeiten.Zeile
import app.tryfolio.engine.Abhaengigkeiten.Zeilentyp
import app.tryfolio.engine.Empfindlichkeit
import app.tryfolio.engine.Empfindlichkeit.Aussage
import app.tryfolio.engine.Empfindlichkeit.Faktor
import app.tryfolio.i18n.I18n
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Explanation on tapping the rows of the price sensitivity: values, sign, decimal separator per language.
class EmpfErklaerungTest {
    @After fun navigateBack() { I18n.lang = Lang.DE }

    private val stand = LocalDate.of(2026, 11, 14).toEpochDay()
    private val nb = ' '

    private fun zeile(f: Faktor, a: Aussage, b: Double, haelften: Pair<Double, Double>? = null) = Zeile(
        Abschnitt.EMPFINDLICHKEIT, if (f == Faktor.MARKT) Zeilentyp.EMPF_MARKT else Zeilentyp.EMPF_FAKTOR, Art.GEMESSEN, stand, f.name,
        zahl = b, zahl2 = 0.20, ganz = 6, aussage = a, haelften = haelften,
    )

    private val ohne = Zeile(
        Abschnitt.EMPFINDLICHKEIT, Zeilentyp.EMPF_OHNE, Art.GEMESSEN, stand, liste = listOf("MARKT", "OEL", "ZINS10J"), zahl2 = 0.20, ganz = 6,
    )

    @Test fun effectCopperGerman() {
        I18n.lang = Lang.DE
        val w = EmpfErklaerung.lookThroughImpact(Faktor.KUPFER, 0.4)
        assertEquals("10${nb}%", w.eingabe)
        assertEquals("4${nb}%", w.ausgabe)
        // Sign does not matter: the amount of the move stays the same
        assertEquals("4${nb}%", EmpfErklaerung.lookThroughImpact(Faktor.KUPFER, -0.4).ausgabe)
    }

    @Test fun effectSmallSlopeWithDecimalComma() {
        I18n.lang = Lang.DE
        assertEquals("1,0${nb}%", EmpfErklaerung.lookThroughImpact(Faktor.GOLD, 0.1).ausgabe)
        assertEquals("0,5${nb}%", EmpfErklaerung.lookThroughImpact(Faktor.GOLD, 0.05).ausgabe)
    }

    @Test fun effectEnglishWithDot() {
        I18n.lang = Lang.EN
        assertEquals("10%", EmpfErklaerung.lookThroughImpact(Faktor.KUPFER, 0.4).eingabe)
        assertEquals("4%", EmpfErklaerung.lookThroughImpact(Faktor.KUPFER, 0.4).ausgabe)
        assertEquals("0.5%", EmpfErklaerung.lookThroughImpact(Faktor.GOLD, 0.05).ausgabe)
    }

    @Test fun ratesInPercentagePoints() {
        I18n.lang = Lang.DE
        val w = EmpfErklaerung.lookThroughImpact(Faktor.ZINS10J, -0.05)
        assertEquals("1${nb}Prozentpunkt", w.eingabe)
        assertEquals("5${nb}%", w.ausgabe)
        I18n.lang = Lang.EN
        assertEquals("1${nb}percentage${nb}point", EmpfErklaerung.lookThroughImpact(Faktor.ZINS10J, -0.05).eingabe)
    }

    @Test fun movesWithGerman() {
        I18n.lang = Lang.DE
        val z = zeile(Faktor.KUPFER, Aussage.LAEUFT_MIT, 0.4)
        assertEquals("Kupfer läuft mit +0,4", EmpfErklaerung.titleOf(z))
        val t = EmpfErklaerung.text(z, false)
        assertTrue(t, t.contains("Bei einem Anstieg von Kupfer um 10${nb}% in einer Woche stieg die Aktie im gemessenen Zeitraum im Schnitt um etwa 4${nb}%."))
        assertTrue(t, t.contains("Bei einem Rückgang um 10${nb}% fiel sie um etwa 4${nb}%."))
        assertTrue(t, t.contains("zusätzlich zur Bewegung des Marktes (S&P${nb}500)"))
        assertTrue(t, t.contains("Ein Anstieg half der Aktie bisher, ein Rückgang belastete sie."))
        assertTrue(t, t.contains("der letzten 6 Jahre, Stand November 2026"))
        assertTrue(t, t.contains("keine Anlageberatung"))
    }

    @Test fun movesAgainstReverses() {
        I18n.lang = Lang.DE
        val z = zeile(Faktor.OEL, Aussage.LAEUFT_GEGEN, -0.3)
        assertEquals("Öl läuft gegen −0,3", EmpfErklaerung.titleOf(z))
        val t = EmpfErklaerung.text(z, false)
        assertTrue(t, t.contains("Bei einem Anstieg von Öl um 10${nb}% in einer Woche fiel die Aktie im gemessenen Zeitraum im Schnitt um etwa 3${nb}%."))
        assertTrue(t, t.contains("Bei einem Rückgang um 10${nb}% stieg sie um etwa 3${nb}%."))
        assertTrue(t, t.contains("belastete die Aktie bisher, ein Rückgang half ihr"))
    }

    @Test fun marketLineNamesMoreOnlyIfPresent() {
        I18n.lang = Lang.DE
        val z = zeile(Faktor.MARKT, Aussage.LAEUFT_MIT, 1.2)
        assertFalse(EmpfErklaerung.text(z, false).contains("herausgerechnet"))
        assertTrue(EmpfErklaerung.text(z, true).contains("weiteren Größen der Rechnung sind herausgerechnet"))
        assertEquals("Markt (S&P 500) läuft mit +1,2", EmpfErklaerung.titleOf(z))
    }

    @Test fun movesWithEnglish() {
        I18n.lang = Lang.EN
        val z = zeile(Faktor.KUPFER, Aussage.LAEUFT_MIT, 0.4)
        assertEquals("Copper moves with +0.4", EmpfErklaerung.titleOf(z))
        val t = EmpfErklaerung.text(z, false)
        assertTrue(t, t.contains("When Copper rose by 10% in a week, the stock rose by about 4% on average over the measured period."))
        assertTrue(t, t.contains("When it fell by 10%, the stock fell by about 4%."))
        assertTrue(t, t.contains("on top of the market move (S&P${nb}500)"))
        assertTrue(t, t.contains("last 6 years"))
        val gegen = EmpfErklaerung.text(zeile(Faktor.KUPFER, Aussage.LAEUFT_GEGEN, -0.4), false)
        assertTrue(gegen, gegen.contains("When it fell by 10%, the stock rose by about 4%."))
        assertTrue(gegen, gegen.contains("the stock fell by about 4% on average"))
    }

    @Test fun changingNamesBothHalves() {
        I18n.lang = Lang.DE
        val z = zeile(Faktor.GOLD, Aussage.WECHSELT, 0.1, 0.3 to -0.2)
        assertEquals("Gold wechselt", EmpfErklaerung.titleOf(z))
        val t = EmpfErklaerung.text(z, false)
        assertTrue(t, t.contains("Erste Hälfte +0,3"))
        assertTrue(t, t.contains("zweite Hälfte −0,2"))
        assertTrue(t, t.contains("nicht verlässlich"))
    }

    @Test fun noEvidenceNamesTheVariables() {
        I18n.lang = Lang.DE
        assertEquals("Weitere Größen", EmpfErklaerung.titleOf(ohne))
        val t = EmpfErklaerung.text(ohne, true)
        assertTrue(t, t.contains("keinen stabilen Zusammenhang"))
        assertTrue(t, t.contains("Markt${nb}(S&P${nb}500), Öl, Zinsen${nb}(10${nb}Jahre)"))
        I18n.lang = Lang.EN
        val e = EmpfErklaerung.text(ohne, true)
        assertTrue(e, e.contains("no stable link"))
        assertTrue(e, e.contains("Market${nb}(S&P${nb}500), Oil, Interest${nb}rates${nb}(10-year)"))
    }

    @Test fun headerExplainsR2() {
        I18n.lang = Lang.DE
        val t = EmpfErklaerung.headerText(ohne)
        assertTrue(t, t.contains("R² 0,20 heißt"))
        assertTrue(t, t.contains("etwa 20${nb}% der Kursschwankung"))
        assertTrue(t, t.contains("Die übrigen 80${nb}% kommen von der Firma selbst"))
        I18n.lang = Lang.EN
        val e = EmpfErklaerung.headerText(ohne)
        assertTrue(e, e.contains("R² 0.20 means"))
        assertTrue(e, e.contains("about 20% of the price movement"))
        assertTrue(e, e.contains("remaining 80% comes"))
    }

    @Test fun bulletTextsWithoutColon() {
        // A colon after a few words would make the explainer text read as a highlighted term
        for (lang in listOf(Lang.DE, Lang.EN)) {
            I18n.lang = lang
            val alle = listOf(
                EmpfErklaerung.text(zeile(Faktor.KUPFER, Aussage.LAEUFT_MIT, 0.4), true),
                EmpfErklaerung.text(zeile(Faktor.OEL, Aussage.LAEUFT_GEGEN, -0.4), false),
                EmpfErklaerung.text(zeile(Faktor.GOLD, Aussage.WECHSELT, 0.1, 0.3 to -0.2), false),
                EmpfErklaerung.text(ohne, false), EmpfErklaerung.headerText(ohne),
            )
            for (t in alle) assertFalse(t, t.contains(':') || t.contains(';') || t.contains('—') || t.contains('–'))
        }
    }
}
