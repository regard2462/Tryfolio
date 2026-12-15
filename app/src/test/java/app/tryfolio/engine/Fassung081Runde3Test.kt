package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Runde3Texte
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.KursFormat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Korrekturen nach der dritten Testrunde (0.81): Wechselkurse von Devisenpaaren, Wert eines Devisenbestands im Verlauf,
// Startguthaben beim Zuruecksetzen, Limit auf der passiven Seite, Optionsscheine nahe am Kurs, Dividendenlage, Texte.
class Fassung081Runde3Test {

    @After
    fun zurueck() {
        Fmt.stufe = 0
        Fmt.basis = "EUR"
        Fmt.basisJeEuro = 0.0
        Fmt.usdJeEuro = 0.0
        I18n.lang = Lang.DE
    }

    private fun dollar() {
        I18n.lang = Lang.DE
        Fmt.basis = "USD"
        Fmt.usdJeEuro = 1.1007
        Fmt.basisJeEuro = 1.1007
        Fmt.stufe = 0
    }

    // 162, 161, 124: ein Wechselkurs ist kein Geldbetrag

    @Test
    fun wechselkursHatVierStellenUndKeinWaehrungszeichen() {
        I18n.lang = Lang.DE
        assertEquals("1,1007", Fmt.paarKurs(1.1007))
        assertEquals("1,1015", Fmt.paarKurs(1.1015))
        assertEquals("163,46", Fmt.paarKurs(163.4567))
        assertEquals("25,123", Fmt.paarKurs(25.1234))
        assertEquals("0,85310", Fmt.paarKurs(0.8531))
        I18n.lang = Lang.EN
        assertEquals("1.1007", Fmt.paarKurs(1.1007))
    }

    @Test
    fun paarZeigtBeiDollarAnzeigeDenKursUndNichtEinsKommaZehn() {
        dollar()
        val eurusd = Quote(symbol = "EURUSD=X", price = 1.0, nativeCurrency = "USD", nativePrice = 1.1007)
        // Alle EUR-Paare liefen vorher mit price = 1,0 durch die Geldanzeige und zeigten „1,10 $“
        assertEquals("1,1007", Fmt.quotePreis(eurusd))
        val eurjpy = Quote(symbol = "EURJPY=X", price = 1.0, nativeCurrency = "JPY", nativePrice = 163.45)
        assertEquals("163,45", Fmt.quotePreis(eurjpy))
        val eurgbp = Quote(symbol = "EURGBP=X", price = 1.0, nativeCurrency = "GBP", nativePrice = 0.8731)
        assertEquals("0,87310", Fmt.quotePreis(eurgbp))
        // Andere Werte bleiben beim Preis in der Anzeigewaehrung
        val aapl = Quote(symbol = "AAPL", price = 100.0, nativeCurrency = "USD", nativePrice = 110.07)
        assertEquals(Fmt.price(100.0), Fmt.quotePreis(aapl))
    }

    @Test
    fun kursFormatRechnetDenEurokursZurueckInDenWechselkurs() {
        dollar()
        val faktor = 1.1007 / 1.0
        val kf = KursFormat(null, null, faktor)
        assertTrue(kf.paar)
        assertEquals("1,1007", kf.preis(1.0))
        // Hoch und Tief unterscheiden sich in der vierten Stelle (vorher beide „1,10 $“)
        assertEquals("1,1045", kf.preis(1.1045 / 1.1007))
        assertEquals("1,0980", kf.preis(1.0980 / 1.1007))
        assertEquals("0,00270", kf.aenderung(0.0027 / 1.1007))
        // Ohne Paar bleibt alles wie vorher
        val normal = KursFormat(null, null)
        assertFalse(normal.paar)
        assertEquals(Fmt.price(1.0), normal.preis(1.0))
    }

    @Test
    fun buchungenVonPaarenZeigenDenWechselkurs() {
        dollar()
        // Kauf zum Euro-Preis 1 / 1,1007 je Dollar: Buchung, Meldung und Marke zeigen 1,1007 statt „1,00 $“
        assertEquals("1,1007", Fmt.kursJe("EURUSD=X", 1.0 / 1.1007))
        assertEquals(Fmt.priceEuro(100.0), Fmt.kursJe("AAPL", 100.0))
        // ein Derivat auf einem Paar bleibt ein Preis
        assertEquals(Fmt.priceEuro(0.5), Fmt.kursJe("EURUSD=X", 0.5, abgeleitet = true))
        assertEquals(Fmt.priceEuro(0.0), Fmt.kursJe("EURUSD=X", 0.0))
    }

    @Test
    fun devisenKaufRechnetUnveraendertMitEuroJeEinheit() {
        // 1.000 Dollar zum Briefkurs: Der Wechselkurs ist der Kehrwert des Euro-Preises
        val q = mapOf("EURUSD=X" to Quote(symbol = "EURUSD=X", price = 1.0, nativeCurrency = "USD", nativePrice = 1.25))
        val brief = Trading.tradePrice("EURUSD=X", null, q, 0L, Trading.Spread(), true)
        val geld = Trading.tradePrice("EURUSD=X", null, q, 0L, Trading.Spread(), false)
        assertEquals(0.8, (brief + geld) / 2, 1e-9)
        // Brief und Geld als Wechselkurs: der Kehrwert, dabei tauschen die beiden die Plaetze
        assertTrue(1.0 / brief < 1.25 && 1.0 / geld > 1.25)
        assertEquals("1,2500", Fmt.paarKurs(1.0 / ((brief + geld) / 2)))
    }

    // 166: der Depotverlauf wertet einen Devisenbestand mit dem Kehrwert des Wechselkurses

    @Test
    fun devisenbestandImVerlaufZumKehrwert() {
        // heute 1,25 Dollar je Euro, Reihe in Euro-Umrechnung zum heutigen Kurs
        assertEquals(0.8, Devisen.einheitswert(1.0, 1.25), 1e-12)
        // vor einem Jahr 1,20: Reihenwert 1,20 / 1,25 = 0,96, Wert je Dollar 1 / 1,20
        assertEquals(1.0 / 1.2, Devisen.einheitswert(0.96, 1.25), 1e-12)
        // 1.000 Dollar waren heute 800 Euro wert, nicht 1.000 (das waren die falschen minus 9 Prozent bei 1,10)
        assertEquals(1000.0 / 1.1, 1000.0 * Devisen.einheitswert(1.0, 1.1), 1e-9)
        // ohne Kurs oder mit unbrauchbarem Wert 0
        assertEquals(0.0, Devisen.einheitswert(0.0, 1.25), 0.0)
        assertEquals(0.0, Devisen.einheitswert(1.0, 0.0), 0.0)
        assertEquals(0.0, Devisen.einheitswert(Double.NaN, 1.25), 0.0)
    }

    // 186, 180: Startguthaben beim Zuruecksetzen

    @Test
    fun zuruecksetzenBringtDasEroeffnungsguthabenZurueck() {
        val eigenes = Trading.fresh(now = 1_000L, capital = 54_511.0)
        assertEquals(54_511.0, Trading.startkapital(eigenes), 1e-9)
        // spaetere Einzahlungen aendern es nicht
        val mehr = Trading.deposit(eigenes, 5_000.0, now = 2_000L)
        assertEquals(54_511.0, Trading.startkapital(mehr), 1e-9)
        // ohne Eroeffnungsbuchung der Standard
        assertEquals(Trading.START_CASH, Trading.startkapital(app.tryfolio.data.Account()), 0.0)
        assertEquals(Trading.START_CASH, Trading.startkapital(Trading.fresh(now = 1L)), 0.0)
    }

    // 144: Limit weit auf der passiven Seite

    @Test
    fun limitDasErstSpaeterLaeuftBekommtEinenHinweis() {
        // Kauf-Limit 50 bei Kurs 155,69: 68 Prozent darunter
        assertEquals(67.9, Runde2Logik.limitWartet(true, 50.0, 155.69)!!, 0.1)
        // knapp darunter und darueber: kein Hinweis
        assertNull(Runde2Logik.limitWartet(true, 150.0, 155.69))
        assertNull(Runde2Logik.limitWartet(true, 160.0, 155.69))
        // Verkauf deutlich ueber dem Geldkurs
        assertEquals(100.0, Runde2Logik.limitWartet(false, 200.0, 100.0)!!, 1e-9)
        assertNull(Runde2Logik.limitWartet(false, 90.0, 100.0))
        // die Warnung der ungeuenstigen Seite bleibt eine andere
        assertNull(Runde2Logik.limitAbweichung(true, 50.0, 155.69))
        assertNull(Runde2Logik.limitWartet(true, 0.0, 10.0))
        assertNull(Runde2Logik.limitWartet(true, Double.NaN, 10.0))
    }

    // 156: Nahe am Kurs heisst Basispreis nahe am Kurs

    @Test
    fun optionsscheineNaheAmKursNachBasispreisSortiert() {
        data class S(val id: String, val strike: Double, val expiry: Long)
        val liste = listOf(
            S("a485", 485.0, 3L) to 0.50,
            S("b390", 390.0, 3L) to 0.56,
            S("c377spaet", 377.0, 3L) to 0.55,
            S("c377frueh", 377.0, 1L) to 0.51,
            S("d360", 360.0, 3L) to 0.45,
        )
        val r = DerivateListe.amKurs(liste, 377.0, { it.strike }, { it.expiry }).map { it.first.id }
        assertEquals(listOf("c377frueh", "c377spaet", "b390", "d360", "a485"), r)
        assertEquals(0.0, DerivateListe.abstandBasis(377.0, 377.0), 1e-12)
        assertEquals(28.65, DerivateListe.abstandBasis(485.0, 377.0), 0.01)
        assertEquals(Double.MAX_VALUE, DerivateListe.abstandBasis(100.0, 0.0), 0.0)
    }

    // 131: keine alten Dividendenangaben ohne laufende Dividende

    @Test
    fun alteDividendeBleibtOhneLaufendeDividendeWeg() {
        assertFalse(Dividendenlage.zahlt(0.0, 0.0))
        assertFalse(Dividendenlage.zahlt(Double.NaN, Double.NaN))
        assertTrue(Dividendenlage.zahlt(1.2, 0.0))
        assertTrue(Dividendenlage.zahlt(0.0, 0.5))
    }

    // Datum: nach dem Tag steht ein Punkt

    @Test
    fun kurzesDatumHatDenPunktNachDemTag() {
        I18n.lang = Lang.DE
        val s = Fmt.shortDate(1_800_000_000_000L)
        assertTrue(s, s.matches(Regex("^[0-9]{2}\\. .+ [0-9]{2}$")))
    }

    // Texte

    @Test
    fun texteInBeidenSprachen() {
        assertEquals(Runde3Texte.schluessel(true), Runde3Texte.schluessel(false))
        for (k in Runde3Texte.schluessel(true)) {
            val de = Runde3Texte.text(true, k, "1", "2", "3")
            val en = Runde3Texte.text(false, k, "1", "2", "3")
            assertTrue(k, de.isNotBlank() && en.isNotBlank())
            for (t in listOf(de, en)) {
                assertFalse(k, t.contains("—") || t.contains("–") || t.contains(";"))
                assertFalse(k, t.contains("{"))
            }
            assertFalse(k, de.contains("?"))
        }
        assertNotNull(Runde3Texte.text(true, "su.derivate"))
    }
}
