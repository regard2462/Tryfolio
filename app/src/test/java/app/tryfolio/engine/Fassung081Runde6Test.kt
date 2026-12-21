package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.Runde6Texte
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.SecInsider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// corrections from round 6 of the user test: forex pairs, factor certificates, insider ranking, comparison series, noted 13F filers.
class Fassung081Runde6Test {

    private fun nahe(soll: Double, ist: Double) = assertEquals(soll, ist, 1e-9)

    // ------------------------------------------------------------ 403 and 404: currency holding is foreign currency against euro

    @Test
    fun devisenBestandSteigtMitFallendemPaarkurs() {
        // pair EUR/USD falls from 1.10 to 1.00: the holding (dollars, valued in euros) gains 10 %
        val k = listOf(Candle(1L, 1.10, 1.12, 1.08, 1.10), Candle(2L, 1.0, 1.02, 0.98, 1.0))
        val g = Devisen.gekehrt(k)
        nahe(1.0 / 1.10, g[0].close)
        nahe(0.10, g[1].close / g[0].close - 1.0)
        // high and low swap
        nahe(1.0 / 1.08, g[0].high)
        nahe(1.0 / 1.12, g[0].low)
        // invalid candles are dropped
        assertEquals(1, Devisen.gekehrt(listOf(Candle(1L, 1.0, 1.0, 1.0, 1.0), Candle(2L, 0.0, 0.0, 0.0, 0.0))).size)
    }

    @Test
    fun devisenBestandIstDollarGegenEuroBeiFremdwaehrung() {
        // the holding is kept in dollars: for home dollar domestic, for home euro entirely foreign
        val v = Waehrungsschock.verteilung("EURUSD=X", "USD") { null }
        nahe(1.0, v.getValue("USD"))
        nahe(0.0, Waehrungsschock.fremdanteil(v, "USD"))
        nahe(1.0, Waehrungsschock.fremdanteil(v, "EUR"))
    }

    // ------------------------------------------------------------ 435: factor certificates move with the underlying

    @Test
    fun faktorZertifikateStehenNachTagesbewegungUnterschiedlich() {
        val l = Derivatives.factors("TSLA", "Tesla", spot = 101.0, vortag = 100.0).filter { it.factor > 0 }.associateBy { it.factor }
        // underlying +1 % since the previous day: 2x stands at 102, 9x at 109
        nahe(102.0, Pricing.price(l.getValue(2.0), 101.0))
        nahe(109.0, Pricing.price(l.getValue(9.0), 101.0))
        assertTrue(Pricing.price(l.getValue(9.0), 101.0) > Pricing.price(l.getValue(2.0), 101.0))
        // without previous day at 100 as before
        nahe(100.0, Derivatives.factors("TSLA", "Tesla", 101.0).first().factorPrice)
    }

    @Test
    fun faktorShortGewinntBeiFallendemBasiswert() {
        val s = Derivatives.factors("TSLA", "Tesla", spot = 99.0, vortag = 100.0).first { it.factor == -3.0 }
        nahe(103.0, Pricing.price(s, 99.0))
    }

    // ------------------------------------------------------------ 441: ranking of the management without major shareholders

    private fun meldung(rolle: String, wert: Double, person: String) = SecInsider.Geschaeft(
        a = "x-" + person, k = "RSG", e = "Republic Services", p = person, r = rolle, kauf = true, d = "2026-10-01", n = 1000.0, preis = wert / 1000.0, wert = wert,
    )

    @Test
    fun rangListeDerLeitungZaehltKeineGrossaktionaere() {
        val liste = listOf(meldung("N", 1_000_000_000.0, "Grossaktionaer"), meldung("F", 50_000.0, "Vorstand"), meldung("A", 25_000.0, "Aufsicht"))
        val alle = SecInsider.firmen(liste, "2026-09-01").single()
        nahe(1_000_075_000.0, alle.kaeufe)
        val leitung = SecInsider.firmen(liste, "2026-09-01", nurLeitung = true).single()
        nahe(75_000.0, leitung.kaeufe)
        assertEquals(2, leitung.anzahlKaeufe)
    }

    // ------------------------------------------------------------ 400: fine candles stay fine

    @Test
    fun vergleichsreiheBehaeltMinutenkerzen() {
        val tag = 86_400_000L * 20_000
        val kerzen = (0 until 6).map { Candle(tag + it * 1_800_000L, 10.0 + it, 10.0 + it, 10.0 + it, 10.0 + it) }
        assertEquals(1, Portfolioverlauf.ausKursen(kerzen).size)
        assertEquals(6, Portfolioverlauf.ausKerzen(kerzen).size)
        assertTrue(Portfolioverlauf.ausKerzen(kerzen + Candle(tag + 7_200_000L, -1.0, -1.0, -1.0, -1.0)).size == 6)
    }

    // ------------------------------------------------------------ politicians: trade date against reporting date

    @Test
    fun meldeAbstandVergleichtImGemeinsamenZeitraum() {
        val t = 86_400_000L
        val handel = listOf(0L to 100.0, 10 * t to 110.0, 20 * t to 132.0)
        // reporting date: entered ten days later, start at 110 and end 132 = +20 %
        val melde = listOf(10 * t to 100.0, 20 * t to 120.0)
        val a = Portfolioverlauf.meldeAbstand(handel, melde)!!
        assertEquals(10 * t, a.ab)
        nahe(0.2, a.handelstag)
        nahe(0.2, a.meldetag)
        nahe(0.0, a.abstandPunkte)
        // later series weaker: difference in percentage points
        val schwach = listOf(10 * t to 100.0, 20 * t to 110.0)
        nahe(10.0, Portfolioverlauf.meldeAbstand(handel, schwach)!!.abstandPunkte)
        assertEquals(null, Portfolioverlauf.meldeAbstand(handel, emptyList()))
    }

    // ------------------------------------------------------------ 414: initial value of the stock share

    @Test
    fun entnahmeplanStartetNichtMitFuenfProzent() {
        assertEquals(60f, Entnahmeplan.START_AKTIENANTEIL)
        assertTrue(Entnahmeplan.MIN_DEPOTANTEIL > 0.05)
    }

    // ------------------------------------------------------------ new 13F investors in the normal list

    private val neueIds = listOf("thiel", "renaissance", "citadel", "point72", "tudor", "coatue", "harris", "gamco", "gotham", "gmo", "nvidia", "norges", "pif", "dailyjournal", "scion")

    private fun investoren() = app.tryfolio.market.Investoren.lesen(
        listOf("src/main/assets/copytrading/investoren.json", "../app/src/main/assets/copytrading/investoren.json").map { File(it) }.first { it.exists() }.readText(),
    )

    @Test
    fun neueInvestorenHabenZehnstelligeEindeutigeCik() {
        val alle = investoren()
        val neue = alle.filter { it.id in neueIds }
        assertEquals(neueIds.size, neue.size)
        alle.forEach { assertTrue(it.id + " " + it.cik, it.cik.length == 10 && it.cik.all { c -> c.isDigit() }) }
        assertEquals(alle.size, alle.map { it.cik }.distinct().size)
        assertEquals(alle.size, alle.map { it.id }.distinct().size)
    }

    @Test
    fun jederNeueInvestorIstInBeidenSprachenVollstaendig() {
        investoren().filter { it.id in neueIds }.forEach { inv ->
            assertTrue(inv.id, inv.name.isNotBlank() && inv.firma.isNotBlank())
            assertTrue(inv.id, inv.stilDe.contains("13F") && inv.stilEn.contains("13F"))
            assertFalse(inv.id, inv.stilDe.contains("—") || inv.stilEn.contains("—"))
            assertTrue(inv.id, inv.aktuell != null && inv.aktuell!!.positionen.isNotEmpty() && inv.aktuell!!.summe > 0)
        }
        assertEquals(Runde6Texte.schluessel(true), Runde6Texte.schluessel(false))
    }

    @Test
    fun scionIstAlsAltGekennzeichnet() {
        val scion = investoren().first { it.id == "scion" }
        assertEquals("2025-09-30", scion.aktuell!!.stichtag)
        assertTrue(scion.stilDe.startsWith("Keine neuen Meldungen seit November 2025"))
        assertTrue(scion.stilEn.startsWith("No new filings since November 2025"))
    }

    @Test
    fun cdataNamenWerdenGelesen() {
        val xml = "<informationTable><infoTable><nameOfIssuer><![CDATA[ABBVIE INC]]></nameOfIssuer><cusip>00287Y109</cusip><value>633048</value>" +
            "<shrsOrPrnAmt><sshPrnamt>2420</sshPrnamt><sshPrnamtType>SH</sshPrnamtType></shrsOrPrnAmt></infoTable></informationTable>"
        val p = app.tryfolio.market.Edgar13f.positionen(xml, "2026-09-30") { "ABBV" }.single()
        assertEquals("ABBVIE INC", p.name)
        assertEquals(633048.0, p.wert, 0.0)
    }

    // ------------------------------------------------------------ links on events of a stock

    @Test
    fun ereignisLinkNimmtZuerstDieInvestorRelationsSeite() {
        val l = EreignisLink.links("https://investor.example.com/events", "https://www.example.com", "320193")
        assertEquals(listOf(EreignisLink.Art.IR, EreignisLink.Art.SEC), l.map { it.art })
        assertEquals("investor.example.com", l[0].host)
        assertTrue(l[1].adresse.contains("CIK=0000320193"))
    }

    @Test
    fun ereignisLinkFaelltAufDieFirmenwebseiteZurueckUndLaesstSonstWeg() {
        val web = EreignisLink.links("", "www.example.de", null)
        assertEquals(listOf(EreignisLink.Art.FIRMA), web.map { it.art })
        assertEquals("https://www.example.de", web[0].adresse)
        assertEquals("example.de", web[0].host)
        assertTrue(EreignisLink.links("", "", null).isEmpty())
        assertTrue(EreignisLink.links(null, null, "").isEmpty())
    }

    @Test
    fun ereignisLinkLehntUnbrauchbareAdressenAb() {
        assertEquals(null, EreignisLink.adresse("javascript:alert(1)"))
        assertEquals(null, EreignisLink.adresse("ftp://example.com"))
        assertEquals(null, EreignisLink.adresse("keine adresse"))
        assertEquals(null, EreignisLink.adresse("localhost"))
        assertEquals("https://example.com/ir", EreignisLink.adresse(" http://example.com/ir "))
        // a CIK with letters gives no SEC link
        assertTrue(EreignisLink.links(null, null, "12ab").isEmpty())
    }

    @Test
    fun ereignisTexteSindInBeidenSprachenDa() {
        for (k in listOf("ev.ir", "ev.firma", "ev.sec")) {
            assertTrue(k, Runde6Texte.text(true, k).isNotBlank() && Runde6Texte.text(false, k).isNotBlank())
        }
    }

    // ------------------------------------------------------------ second pass

    @Test
    fun haeuserMitWenigUrteilenStehenAmEndeOhneRang() {
        fun haus(n: String, u: Int, q: Double) = Haeuserliste.Haus(n, u, 0, 0, q, null, null, null, 0.0, 1, "2026-10")
        val l = Haeuserliste.belastbarZuerst(listOf(haus("Klein", 39, 0.65), haus("Gross", 200, 0.55), haus("Mittel", 60, 0.50)))
        assertEquals(listOf("Gross", "Mittel", "Klein"), l.map { it.name })
    }

    @Test
    fun auffaelligeKontrakteLassenTiefImGeldWeg() {
        val jetzt = 1_800_000_000L
        val tag = 86_400L
        fun k(strike: Double) = Optionsanalyse.Kontrakt(true, strike, jetzt + 20 * tag, 2.0, 1.95, 2.05, 3000L, 500L, 0.3)
        val w = AuffaelligeKontrakte.auswerten(25.0, listOf(k(9.0), k(10.0), k(26.0)), 100L, AuffaelligeKontrakte.Art.ALLE, jetzt)!!
        assertEquals(listOf(26.0), w.zeilen.map { it.kontrakt.strike })
        assertEquals(null, AuffaelligeKontrakte.auswerten(25.0, listOf(k(9.0)), 100L, AuffaelligeKontrakte.Art.ALLE, jetzt))
    }

    @Test
    fun alphabetBeiderGattungenIstEinKauf() {
        fun p(n: String, k: String, c: String, w: Double) = app.tryfolio.market.Investoren.Position(n, k, c, w, 1.0)
        val inv = app.tryfolio.market.Investoren.Investor(
            "x", "X", "X", "0000000001", "a", "b",
            listOf(app.tryfolio.market.Investoren.Quartal("2026-06-30", "2026-08-14", 100.0, listOf(p("Alphabet A", "GOOGL", "1", 60.0), p("Alphabet C", "GOOG", "2", 20.0), p("Apple", "AAPL", "3", 20.0)))),
        )
        val w = app.tryfolio.market.Investoren.gewichte(inv, 10).toMap()
        assertEquals(2, w.size)
        nahe(0.8, w.getValue("GOOGL"))
    }
}
