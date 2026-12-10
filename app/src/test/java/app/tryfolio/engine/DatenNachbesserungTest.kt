package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.MarketApi
import app.tryfolio.market.QuartalsXbrl
import app.tryfolio.market.TagesreihenDatei
import java.io.File
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Nachbesserungen vom 08.12.2026 im Bereich Daten und Rechner: Reaktionstag nach Zahlen, Sektorwoche, Umsatz gegen Vorjahresquartal,
// deutsche Segmentnamen, Zeitgrenzen und Datei der Rechner-Reihen, Umsatz aus Yahoo-Zeitreihen. Die Zahlen sind echte Schlusskurse.
class DatenNachbesserungTest {

    private val NY: ZoneId = ZoneId.of("America/New_York")

    // Tag seit 1970 und 14:30 UTC (Eröffnung in New York)
    private fun k(tag: Long, open: Double, close: Double, volumen: Double) = Candle(tag * 86_400_000L + 52_200_000L, open, maxOf(open, close), minOf(open, close), close, volumen)

    // Apple, 29.10. bis 5.11.2026 (Tag 20755 ist der 29.10.): Nasdaq meldet den 2.11., Apple meldet nach Börsenschluss.
    private fun apple(): List<Candle> {
        val a = 20755L
        val vorher = (1..30).map { k(a - 31 + it, 340.0, 340.0, 40_000_000.0) }
        return vorher + listOf(
            k(a, 348.0, 348.91, 42_582_100.0),          // 29.10.
            k(a + 1, 346.72, 344.63, 67_841_600.0),     // 30.10.
            k(a + 4, 342.67, 338.32, 64_757_700.0),     // 2.11. Termin
            k(a + 5, 325.58, 331.90, 63_160_000.0),     // 3.11. Reaktion: Lücke abwärts
            k(a + 6, 341.57, 349.51, 89_637_700.0),     // 4.11.
        )
    }

    @Test
    fun reaktionNachBoersenschlussAuchBeiAehnlichemUmsatz() {
        // Umsatz am 3.11. nur 2,5 % unter dem 2.11., die Öffnungslücke am 3.11. (−3,8 %) ist aber weit größer als die am 2.11. (−0,6 %)
        val r = Zahlenreaktion.reaktion(apple(), 20755L + 4, NY)!!
        assertEquals(20755L + 5, r.tag)
        assertEquals((331.90 / 338.32 - 1.0) * 100.0, r.schritt, 1e-9)
    }

    @Test
    fun deutlichHoehererUmsatzEntscheidetWeiterAllein() {
        val a = 20_000L
        val reihe = listOf(k(a - 1, 100.0, 100.0, 1_000.0), k(a, 100.0, 101.0, 1_000.0), k(a + 1, 101.0, 110.0, 3_000.0), k(a + 2, 110.0, 111.0, 1_000.0))
        assertEquals(a + 1, Zahlenreaktion.reaktion(reihe, a, NY)!!.tag)
        val davor = listOf(k(a - 1, 100.0, 100.0, 1_000.0), k(a, 105.0, 110.0, 3_000.0), k(a + 1, 110.0, 111.0, 1_000.0), k(a + 2, 111.0, 112.0, 1_000.0))
        assertEquals(a, Zahlenreaktion.reaktion(davor, a, NY)!!.tag)
    }

    @Test
    fun folgeNachBoersenschlussHatEigeneWerte() {
        // Reaktionstag 3.11.: Basis Schluss 2.11. (338,32). 7 Tage: 10.11. (348,51 in der echten Reihe) gibt es hier nicht, also nur die Lücke
        val f = KursNachZahlen.folge(apple(), 20755L + 5, 20755L + 6, NY)!!
        assertEquals((325.58 / 338.32 - 1.0) * 100.0, f.luecke!!, 1e-9)
    }

    @Test
    fun sektorWocheKleineBewegungIstKeineNull() {
        // XLC: 110,94 gegen 110,89 acht Tage davor: +0,045 %, das Bild zeigt es als „0,0 %“, die Rechnung ist nicht null
        val a = 20_000L
        val reihe = listOf(k(a, 110.0, 110.57, 1.0), k(a + 1, 110.0, 110.89, 1.0), k(a + 7, 110.0, 109.91, 1.0), k(a + 8, 110.0, 110.94, 1.0))
        val w = SektorUebersicht.wochenAenderung(reihe)!!
        assertEquals((110.94 / 110.89 - 1.0) * 100.0, w, 1e-9)
        assertTrue(w > 0.04 && w < 0.05)
        assertEquals("0,0", String.format(java.util.Locale.GERMANY, "%.1f", w))
    }

    private fun periode(label: String, ende: Long, umsatz: Double) = MarketApi.FinPeriod(label, ende, umsatz, 0.0)

    @Test
    fun umsatzVorjahrAusDemBerichtDerSec() {
        // Yahoo-Quartale tragen nur die Beschriftung nach dem Kalenderquartal ihres Endes, kein Datum (Apple, Quartal bis 27.06.2026 = „2Q2026“)
        val yahoo = listOf(periode("3Q2025", 0, 102.0e9), periode("4Q2025", 0, 143.7e9), periode("1Q2026", 0, 111.2e9), periode("2Q2026", 0, 109.4e9))
        val sec = QuartalsXbrl.Auswertung(form = "10-Q", stichtag = "2026-06-27", periode = "Q3", jahr = 2026, waehrung = "USD", umsatz = 109.4e9, umsatzVorjahr = 94.0e9)
        assertEquals((109.4 / 94.0 - 1.0) * 100.0, UmsatzVorjahr.prozent(yahoo, sec)!!, 1e-9)
        // Bericht eines anderen Quartals gilt nicht
        val anderes = QuartalsXbrl.Auswertung(form = "10-Q", stichtag = "2026-03-28", umsatz = 111.2e9, umsatzVorjahr = 95.0e9)
        assertNull(UmsatzVorjahr.prozent(yahoo, anderes))
        // Gleiches Quartal, aber anderer Umsatz (alter Stand im Speicher): keine Zahl
        val alt = QuartalsXbrl.Auswertung(form = "10-Q", stichtag = "2026-06-27", umsatz = 90.0e9, umsatzVorjahr = 80.0e9)
        assertNull(UmsatzVorjahr.prozent(yahoo, alt))
        assertNull(UmsatzVorjahr.prozent(yahoo, null))
        // Mit Datum: Quartalsende und Stichtag nah beieinander
        val tag = 86_400_000L
        val juni = java.time.LocalDate.of(2026, 6, 27).toEpochDay() * tag
        val mitDatum = listOf(periode("2025-12-27", juni - 182 * tag, 143.0e9), periode("2026-03-28", juni - 91 * tag, 111.0e9), periode("2026-06-27", juni, 109.4e9))
        assertEquals((109.4 / 94.0 - 1.0) * 100.0, UmsatzVorjahr.prozent(mitDatum, sec)!!, 1e-9)
    }

    @Test
    fun umsatzVorjahrDerQuelleYahooGehtVor() {
        val tag = 86_400_000L
        val ende = java.time.LocalDate.of(2026, 6, 30).toEpochDay() * tag
        val q = listOf(periode("2Q2025", 0, 100.0), periode("3Q2025", 0, 110.0), periode("4Q2025", 0, 120.0), periode("1Q2026", 0, 130.0), periode("2Q2026", ende, 150.0))
        assertEquals(50.0, UmsatzVorjahr.prozent(q, null)!!, 1e-9)
    }

    @Test
    fun segmentnamenAufDeutsch() {
        assertEquals("USA", QuartalsNamen.segment("United States", true))
        assertEquals("Übriges Ausland", QuartalsNamen.segment("Other International", true))
        assertEquals("Kanada", QuartalsNamen.segment("Canada", true))
        assertEquals("Japan", QuartalsNamen.segment("Japan", true))
        assertEquals("China", QuartalsNamen.segment("CN", true))
        assertEquals("Deutschland", QuartalsNamen.segment("DE", true))
        assertEquals("USA", QuartalsNamen.segment("US", true))
        assertEquals("Dienstleistungen", QuartalsNamen.segment("Services", true))
        assertEquals("Greater China", QuartalsNamen.segment("Greater China", true))
        assertEquals("United States", QuartalsNamen.segment("United States", false))
    }

    @Test
    fun zeitgrenzen() {
        val h = 3_600_000L
        assertTrue(Zeitgrenzen.frisch(0L, 6 * h, 5 * h))
        assertFalse(Zeitgrenzen.frisch(0L, 6 * h, 7 * h))
        assertFalse(Zeitgrenzen.frisch(10 * h, 6 * h, 5 * h))
        // abgelaufen: nur bei erlaubtem veraltetem Stand, und nicht über 30 Tage
        assertFalse(Zeitgrenzen.gilt(0L, 6 * h, 7 * h, false))
        assertTrue(Zeitgrenzen.gilt(0L, 6 * h, 7 * h, true))
        assertFalse(Zeitgrenzen.gilt(0L, 6 * h, 31 * 24 * h, true))
    }

    @Test
    fun reihenDateiBehaeltDenStand() {
        val ordner = File(System.getProperty("java.io.tmpdir"), "tf-reihen-" + System.nanoTime())
        try {
            val d = TagesreihenDatei(ordner)
            assertNull(d.lesen("AAPL|GESAMT"))
            val kerzen = (0 until 50).map { Candle(it * 86_400_000L, 1.0 + it, 2.0 + it, 0.5 + it, 1.5 + it, 10.0 * it) }
            d.schreiben("AAPL|GESAMT", 1234L, kerzen)
            val s = d.lesen("AAPL|GESAMT")!!
            assertEquals(1234L, s.abgerufen)
            assertEquals(kerzen, s.kerzen)
            // anderer Schlüssel gleicher Datei oder ohne Eintrag liefert nichts
            assertNull(d.lesen("MSFT|GESAMT"))
            // zu kurze Reihen werden nicht abgelegt
            d.schreiben("X|GESAMT", 1L, kerzen.take(1))
            assertNull(d.lesen("X|GESAMT"))
        } finally { ordner.deleteRecursively() }
    }

    @Test
    fun umsatzAusDemOperativenUmsatzWennGesamtumsatzFehlt() {
        // Yahoo führt bei Apple und Nvidia annualTotalRevenue leer, annualOperatingRevenue gefüllt
        fun reihe(typ: String, a: Double, b: Double) =
            """{"meta":{"type":["$typ"]},"$typ":[{"asOfDate":"2025-09-30","reportedValue":{"raw":$a}},{"asOfDate":"2026-09-30","reportedValue":{"raw":$b}}]}"""
        val text = """{"timeseries":{"result":[""" + listOf(
            """{"meta":{"type":["annualTotalRevenue"]}}""", reihe("annualOperatingRevenue", 416161e6, 478834e6),
            reihe("annualOperatingIncome", 133050e6, 158063e6), reihe("annualEBIT", 133050e6, 160000e6),
        ).joinToString(",") + """]}}"""
        val jahre = Qualitaet.lesen(text)
        assertEquals(2, jahre.size)
        assertEquals(478834e6, jahre.last().umsatz!!, 1.0)
        assertEquals(158063e6, jahre.last().betriebsergebnis!!, 1.0)
        assertNotNull(jahre.first().ebit)
    }

    @Test
    fun vanguardVolumenGiltFuerDenGanzenFonds() {
        assertTrue(EtfProdukte.volumenIstGanzerFonds("Vanguard"))
        assertFalse(EtfProdukte.volumenIstGanzerFonds("iShares"))
        val p = EtfProdukte.Produkt("VOO", "Vanguard S&P 500 ETF", "Vanguard", 100.0)
        val pr = EtfProdukte.Profil("Vanguard", "Large Blend", "Exchange Traded Fund", 0.03, 1.4e12, "USD", 1.2)
        assertTrue(EtfProdukte.mitProfil(p, pr).volumenGanz)
        assertFalse(EtfProdukte.mitProfil(p.copy(anbieter = "iShares"), pr.copy(familie = "iShares")).volumenGanz)
    }

    private fun ctx(id: String, von: String, bis: String) =
        "<context id=\"$id\"><entity><identifier scheme=\"x\">1</identifier></entity><period><startDate>$von</startDate><endDate>$bis</endDate></period></context>\n"

    private fun rev(ctx: String, w: Long) =
        "<us-gaap:RevenueFromContractWithCustomerExcludingAssessedTax contextRef=\"$ctx\" unitRef=\"usd\">$w</us-gaap:RevenueFromContractWithCustomerExcludingAssessedTax>\n"

    @Test
    fun umsatzSeitJahresbeginnAusDemDrittenQuartal() {
        val xml = "<xbrl>\n<dei:DocumentType contextRef=\"j\">10-Q</dei:DocumentType>\n<dei:DocumentPeriodEndDate contextRef=\"j\">2026-06-27</dei:DocumentPeriodEndDate>\n" +
            "<dei:DocumentFiscalPeriodFocus contextRef=\"j\">Q3</dei:DocumentFiscalPeriodFocus>\n<dei:DocumentFiscalYearFocus contextRef=\"j\">2026</dei:DocumentFiscalYearFocus>\n" +
            "<unit id=\"usd\"><measure>iso4217:USD</measure></unit>\n" +
            ctx("j", "2026-03-29", "2026-06-27") + ctx("v", "2025-03-30", "2025-06-28") + ctx("y", "2025-09-28", "2026-06-27") + ctx("yv", "2024-09-29", "2025-06-28") +
            rev("j", 94_000L) + rev("v", 85_000L) + rev("y", 380_000L) + rev("yv", 325_000L) + "</xbrl>"
        val a = QuartalsXbrl.auswerten(xml)!!
        assertEquals(94_000.0, a.umsatz!!, 0.0)
        assertEquals(85_000.0, a.umsatzVorjahr!!, 0.0)
        assertEquals(380_000.0, a.umsatzYtd!!, 0.0)
        assertEquals(325_000.0, a.umsatzYtdVorjahr!!, 0.0)
    }

    @Test
    fun viertesQuartalAusJahresumsatzMinusNeunMonate() {
        // Echte Yahoo-Beschriftung: 4Q2025 bis 3Q2026, Jahre als „2025“ und „2026“. Jahr 2026: 478.000, neun Monate 380.000, also Q4 = 98.000.
        // Jahr 2025: 416.000, neun Monate 325.000, also Q4 = 91.000.
        val jahre = listOf(periode("2025", 0, 416_000.0), periode("2026", 0, 478_000.0))
        val quartale = listOf(periode("4Q2025", 0, 140_000.0), periode("1Q2026", 0, 110_000.0), periode("2Q2026", 0, 94_000.0), periode("3Q2026", 0, 98_100.0))
        val sec = QuartalsXbrl.Auswertung(form = "10-Q", stichtag = "2026-06-27", periode = "Q3", jahr = 2026, umsatz = 94_000.0, umsatzVorjahr = 85_000.0, umsatzYtd = 380_000.0, umsatzYtdVorjahr = 325_000.0)
        assertEquals((98_000.0 / 91_000.0 - 1.0) * 100.0, UmsatzVorjahr.prozent(quartale, sec, jahre)!!, 1e-9)
        // Quartal der Liste weicht mehr als 3 % von der Rechnung ab: keine Zahl
        val falsch = quartale.dropLast(1) + periode("3Q2026", 0, 120_000.0)
        assertNull(UmsatzVorjahr.prozent(falsch, sec, jahre))
        // Das letzte Quartal der Liste ist nicht das auf den Bericht folgende: keine Zahl
        val zuFrueh = listOf(periode("1Q2026", 0, 110_000.0), periode("2Q2026", 0, 94_000.0), periode("4Q2026", 0, 98_100.0))
        assertNull(UmsatzVorjahr.prozent(zuFrueh, sec, jahre))
        // ohne Jahresumsätze keine Zahl
        assertNull(UmsatzVorjahr.prozent(quartale, sec, emptyList()))
        assertEquals("3Q2026", UmsatzVorjahr.kalenderQuartal(java.time.LocalDate.of(2026, 9, 26).toEpochDay()))
        assertEquals("2Q2026", UmsatzVorjahr.kalenderQuartal(java.time.LocalDate.of(2026, 5, 10).toEpochDay()))
    }
}
