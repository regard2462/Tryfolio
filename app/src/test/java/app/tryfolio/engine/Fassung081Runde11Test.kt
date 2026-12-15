package app.tryfolio.engine

import app.tryfolio.i18n.Runde11Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 11: Erholung nach einem Netzausfall, abgeschaltete Quellen sichtbar, Einstiegskurse nach Splits.
class Fassung081Runde11Test {

    private val voll = mapOf("EUR" to 1.0, "USD" to 1.09, "GBP" to 0.85)

    // ---- 2548, 2549: Wechselkurse

    @Test fun tabelleOhneDollarGiltNichtAlsVollstaendig() {
        assertFalse(Runde11.fxVollstaendig(mapOf("EUR" to 1.0, "RUB" to 95.0)))
        assertTrue(Runde11.fxVollstaendig(voll))
    }

    @Test fun fehlenderDollarWirdNachEinerMinuteNeuGeholtNichtErstNachEinerStunde() {
        val ohneDollar = mapOf("EUR" to 1.0, "RUB" to 95.0)
        assertFalse(Runde11.fxNeuHolen(ohneDollar, emptySet(), letzterErfolg = 1_000L, letzterVersuch = 1_000L, jetzt = 30_000L))
        assertTrue(Runde11.fxNeuHolen(ohneDollar, emptySet(), 1_000L, 1_000L, 62_000L))
        assertTrue(Runde11.fxNeuHolen(mapOf("EUR" to 1.0), emptySet(), 0L, 0L, 60_000L))
    }

    @Test fun vollstaendigeTabelleBleibtEineStundeUndDauerbetriebHatKeineMehrAbrufe() {
        assertFalse(Runde11.fxNeuHolen(voll, emptySet(), 1_000L, 1_000L, 1_000L + 3_599_000L))
        assertTrue(Runde11.fxNeuHolen(voll, emptySet(), 1_000L, 1_000L, 1_000L + 3_600_000L))
    }

    @Test fun vermissteSeltenereWaehrungHoltNachZehnMinutenNeuAberNichtJedeMinute() {
        assertFalse(Runde11.fxNeuHolen(voll, setOf("TWD"), 1_000L, 1_000L, 1_000L + 120_000L))
        assertTrue(Runde11.fxNeuHolen(voll, setOf("TWD"), 1_000L, 1_000L, 1_000L + 600_000L))
        assertFalse(Runde11.fxNeuHolen(voll, setOf("USD", "EUR", "GBP"), 1_000L, 1_000L, 1_000L + 600_000L))
    }

    @Test fun uhrSprungRueckwaertsGiltAlsFaellig() {
        assertTrue(Runde11.fxNeuHolen(voll, emptySet(), 10_000_000L, 10_000_000L, 5_000L))
    }

    // ---- 2548: Netzrueckkehr

    @Test fun rueckkehrOhneAusfallLoestNichtsAus() {
        val r = Runde11.Rueckkehr()
        assertFalse(r.melden(10_000L, fehlerstand = false))
    }

    @Test fun rueckkehrNachAusfallLoestEinmalAusUndDannPause() {
        val r = Runde11.Rueckkehr(abstandMs = 3_000L)
        r.verloren()
        assertTrue(r.melden(10_000L, false))
        r.verloren()
        assertFalse(r.melden(11_000L, false))
        assertTrue(r.melden(13_500L, false))
    }

    @Test fun rueckkehrErkenntFehlerstandAuchOhneMeldungVerloren() {
        val r = Runde11.Rueckkehr()
        assertTrue(r.melden(10_000L, fehlerstand = true))
        assertFalse(r.melden(20_000L, fehlerstand = false))
    }

    @Test fun waechterMeldetAusfallUndRueckkehr() {
        val w = Runde10c.Waechter()
        var aus = 0
        var zurueck = 0
        w.beiAusfall = { aus++ }
        w.beiRueckkehr = { zurueck++ }
        w.fehlgeschlagen(1_000L, "a"); w.fehlgeschlagen(1_001L, "b")
        assertEquals(0, aus)
        w.fehlgeschlagen(1_002L, "c")
        assertEquals(1, aus)
        w.fehlgeschlagen(1_003L, "a")
        assertEquals(1, aus)
        w.antwort(7_000L)
        assertEquals(1, zurueck)
        w.antwort(8_000L)
        assertEquals(1, zurueck)
    }

    @Test fun waechterZuruecksetzenOeffnetSofort() {
        val w = Runde10c.Waechter()
        w.fehlgeschlagen(1_000L, "a"); w.fehlgeschlagen(1_001L, "b"); w.fehlgeschlagen(1_002L, "c")
        assertTrue(w.sperren(1_500L))
        w.zuruecksetzen(1_600L)
        assertFalse(w.ohneNetz(1_700L))
        assertFalse(w.sperren(1_700L))
    }

    // ---- 2550, Teil 3: abgeschaltete Quellen

    @Test fun krakenAusBetrifftKryptoEzbAusBetrifftDevisen() {
        val ohneKraken: (String) -> Boolean = { it != Quellenrang.Q.KRAKEN }
        assertEquals(listOf(Quellenrang.Q.KRAKEN), Runde11.betroffeneQuellen("CRYPTO", false, ohneKraken))
        assertTrue(Runde11.betroffeneQuellen("STOCK", false, ohneKraken).isEmpty())
        val ohneEzb: (String) -> Boolean = { it != Quellenrang.Q.EZB }
        assertEquals(listOf(Quellenrang.Q.EZB), Runde11.betroffeneQuellen("CURRENCY", true, ohneEzb))
        assertTrue(Runde11.betroffeneQuellen("COMMODITY", false, ohneEzb).isEmpty())
    }

    @Test fun yahooAusBetrifftNurSeitenMitGemerktemKurs() {
        val ohneYahoo: (String) -> Boolean = { it != Quellenrang.Q.YAHOO }
        assertEquals(listOf(Quellenrang.Q.YAHOO), Runde11.betroffeneQuellen("STOCK", true, ohneYahoo))
        assertTrue(Runde11.betroffeneQuellen("STOCK", false, ohneYahoo).isEmpty())
    }

    @Test fun reihenfolgeNenntErsteGefragteQuelle() {
        val stufen = listOf("yahoo", "finnhub", "massive", "tiingo")
        val ohneYahoo: (String) -> Boolean = { it != "yahoo" }
        assertEquals("finnhub" to 2, Runde11.hauptUndRest(stufen, ohneYahoo))
        assertEquals("yahoo" to 3, Runde11.hauptUndRest(stufen) { true })
        assertEquals(null to 0, Runde11.hauptUndRest(stufen) { false })
    }

    @Test fun beideSprachenHabenDieselbenSchluessel() {
        assertEquals(Runde11Texte.schluessel(true), Runde11Texte.schluessel(false))
        for (k in Runde11Texte.schluessel(true)) {
            assertTrue(k, Runde11Texte.text(true, k, "x").isNotBlank())
            assertTrue(k, Runde11Texte.text(false, k, "x").isNotBlank())
        }
    }

    @Test fun listeVerbindetNamenMitUnd() {
        assertEquals("Kraken", Runde11Texte.liste(listOf("Kraken"), true))
        assertEquals("Kraken und EZB", Runde11Texte.liste(listOf("Kraken", "EZB"), true))
        assertEquals("A, B and C", Runde11Texte.liste(listOf("A", "B", "C"), false))
    }

    @Test fun textenOhneGedankenstriche() {
        for (de in listOf(true, false)) for (k in Runde11Texte.schluessel(de)) {
            val t = Runde11Texte.text(de, k, "x")
            assertFalse(t, t.contains('—') || t.contains('–'))
        }
    }

    // ---- 2518: Einstiegskurse nach Splits

    private fun abschlag(s: String, abstand: Double) = CopyUebersicht.Abschlag(s, 10.0, 10.0 * (1 + abstand), abstand, 2, 1_000_000.0)

    @Test fun verlustUeberFuenfundneunzigProzentGiltAlsNichtVergleichbar() {
        assertTrue(Runde11.nichtVergleichbar(-1.0))
        assertTrue(Runde11.nichtVergleichbar(-0.999))
        assertTrue(Runde11.nichtVergleichbar(-0.961))
        assertTrue(Runde11.nichtVergleichbar(-0.95))
        assertFalse(Runde11.nichtVergleichbar(-0.94))
        assertFalse(Runde11.nichtVergleichbar(-0.3))
        assertTrue(Runde11.nichtVergleichbar(Double.NaN))
    }

    @Test fun aufteilenTrenntNichtVergleichbareVonDerRangliste() {
        val l = listOf(abschlag("YYAI", -1.0), abschlag("CABO", -0.977), abschlag("AAA", -0.6), abschlag("BBB", -0.2))
        val a = Runde11.aufteilen(l)
        assertEquals(listOf("AAA", "BBB"), a.rangliste.map { it.symbol })
        assertEquals(listOf("YYAI", "CABO"), a.nichtVergleichbar.map { it.symbol })
    }

    private fun einstand(person: String, symbol: String, einstieg: Double, jetzt: Double) = CopyUebersicht.Einstand(
        person = person, name = person, symbol = symbol, einstieg = einstieg, aktuell = jetzt, abstand = jetzt / einstieg - 1,
        erstes = 0L, letztes = 0L, kaeufe = 1, betrag = 100_000.0,
    )

    @Test fun abschlaegeLiefertAlleZeilenUndDieAufteilungTrennt() {
        val e = listOf(einstand("p1", "YYAI", 1.0, 0.0008), einstand("p2", "YYAI", 1.2, 0.0008), einstand("p1", "ZZZ", 10.0, 8.0))
        val ab = CopyUebersicht.abschlaege(e)
        assertEquals(2, ab.size)
        val a = Runde11.aufteilen(ab)
        assertEquals(listOf("ZZZ"), a.rangliste.map { it.symbol })
        assertEquals(listOf("YYAI"), a.nichtVergleichbar.map { it.symbol })
    }

    @Test fun leereListeBleibtLeer() {
        val a = Runde11.aufteilen(emptyList())
        assertTrue(a.rangliste.isEmpty() && a.nichtVergleichbar.isEmpty())
    }

    // ---- Quartalszahlen: fehlende Verbindung ist kein Fehler der Quelle

    @Test fun nasdaqOhneVerbindungPausiertNurKurzUndMerktNichts() = kotlinx.coroutines.runBlocking {
        var zeit = 1_000_000L
        var antwort = app.tryfolio.market.MarketApi.Antwort(0, null)
        val a = app.tryfolio.market.NasdaqAbruf(netz = { _ -> antwort }, uhr = { zeit }, abstandMs = 0)
        assertEquals(null, a.holen("x", { 60_000L }) { it })
        assertTrue(a.pausiert())
        // nach zehn Sekunden (statt 15 Minuten) geht der naechste Abruf wieder durch
        zeit += 11_000L
        assertFalse(a.pausiert())
        antwort = app.tryfolio.market.MarketApi.Antwort(200, "abc")
        assertEquals("abc", a.holen("x", { 60_000L }) { it })
    }

    @Test fun nasdaqNetzNeuHebtDieKurzePauseAufEineAblehnungBleibt() = kotlinx.coroutines.runBlocking {
        val zeit = 1_000_000L
        val kurz = app.tryfolio.market.NasdaqAbruf(netz = { _ -> app.tryfolio.market.MarketApi.Antwort(0, null) }, uhr = { zeit }, abstandMs = 0)
        kurz.holen("x", { 60_000L }) { it }
        kurz.netzNeu()
        assertFalse(kurz.pausiert())
        val abgelehnt = app.tryfolio.market.NasdaqAbruf(netz = { _ -> app.tryfolio.market.MarketApi.Antwort(503, null) }, uhr = { zeit }, abstandMs = 0)
        abgelehnt.holen("x", { 60_000L }) { it }
        abgelehnt.netzNeu()
        assertTrue(abgelehnt.pausiert())
    }
}
