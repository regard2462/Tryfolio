package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Backup
import app.tryfolio.data.Lot
import app.tryfolio.data.Settings
import app.tryfolio.data.TaxState
import app.tryfolio.data.TxType
import app.tryfolio.i18n.SteuerTexte
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.Instant

// tax per country of residence (0.80): Germany unchanged, Austria, Switzerland, United Kingdom with allowance in pounds,
// holding period, generic country with own rate, old saved state without country, file and texts.
class Fassung080SteuerlandTest {

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)

    private val datei = Steuerland.lesen(asset(Steuerland.DATEI))!!
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()
    private val jetzt = ms("2026-06-15T10:00:00Z")

    private fun regel(code: String, eigen: Double? = null) = Steuerland.regel(code, eigen, 2026, datei)

    @Before fun vorher() { Steuerland.setzen(datei) }

    @After fun zurueck() {
        Steuerland.setzen(null)
        Steuerland.einstellen("DE", -1.0)
        Steuerland.fx = { if (it == "EUR") 1.0 else 0.0 }
    }

    @Test fun fassung080DeutschlandBleibtUnveraendert() {
        val r = Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt, Steuerland.DE)
        assertEquals(263.75, r.tax, 1e-9)
        // without a value the user's country applies, without a setting Germany
        assertEquals(263.75, Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt).tax, 1e-9)
        // in Germany dividends count as before toward the general pot with the tax allowance (Freistellungsauftrag)
        val d = Tax.apply(TaxState(), 500.0, Tax.Kind.ERTRAG, 1000.0, jetzt, Steuerland.DE)
        assertEquals(0.0, d.tax, 1e-9)
        assertEquals(500.0, d.state.allowanceGeneral, 1e-9)
    }

    @Test fun fassung080OesterreichKEStMitVerlustausgleichImJahr() {
        val at = regel("AT")
        assertEquals("KESt", at.begriff)
        val g = Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt, at)
        assertEquals(275.0, g.tax, 1e-9)
        assertEquals(725.0, g.net, 1e-9)
        // a loss in the same year brings the tax back
        val v = Tax.apply(g.state, -400.0, Tax.Kind.STOCK, 0.0, jetzt, at)
        assertEquals(-110.0, v.tax, 1e-9)
        assertEquals(165.0, v.state.taxPaid, 1e-9)
        // dividends at the same rate, no allowance
        assertEquals(27.5, Tax.apply(TaxState(), 100.0, Tax.Kind.ERTRAG, 1000.0, jetzt, at).tax, 1e-9)
        // a loss without gain goes into the year's loss pot and expires at the turn of the year
        val topf = Tax.apply(TaxState(), -300.0, Tax.Kind.STOCK, 0.0, jetzt, at).state
        assertEquals(300.0, topf.lossPotStocks, 1e-9)
        val naechstes = Tax.forYear(topf, ms("2027-02-01T10:00:00Z"), at)
        assertEquals(2027, naechstes.year)
        assertEquals(0.0, naechstes.lossPotStocks, 1e-9)
        // in Germany the pot stays
        assertEquals(300.0, Tax.forYear(topf.copy(year = 2026), ms("2027-02-01T10:00:00Z"), Steuerland.DE).lossPotStocks, 1e-9)
    }

    @Test fun fassung080SchweizKursgewinnFreiDividendeMitEigenemSatz() {
        val ch = regel("CH")
        assertEquals(0.0, Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt, ch).tax, 1e-9)
        assertTrue(ch.eigenerSatzMoeglich)
        assertEquals(35.0, ch.e.vorab!!, 1e-9)
        // default rate on dividends 30 percent, with own marginal tax rate 22 percent; price gains stay free
        assertEquals(30.0, Tax.apply(TaxState(), 100.0, Tax.Kind.ERTRAG, 0.0, jetzt, ch).tax, 1e-9)
        val eigen = regel("CH", 22.0)
        assertEquals(22.0, Tax.apply(TaxState(), 100.0, Tax.Kind.ERTRAG, 0.0, jetzt, eigen).tax, 1e-9)
        assertEquals(0.0, Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt, eigen).tax, 1e-9)
    }

    @Test fun fassung080GrossbritannienFreibetragInPfundUndSteuerjahrAbAprilSechs() {
        // 1 euro = 0.8 pounds: 3,000 pounds are 3,750 euros free, 24 percent on the rest
        Steuerland.fx = { if (it == "EUR") 1.0 else if (it == "GBP") 0.8 else 0.0 }
        val gb = regel("GB")
        val r = Tax.apply(TaxState(), 5000.0, Tax.Kind.STOCK, 0.0, jetzt, gb)
        assertEquals(300.0, r.tax, 1e-9)
        assertEquals(3750.0, r.state.allowanceStocks, 1e-9)
        // dividends have their own allowance of 500 pounds (625 euros)
        val d = Tax.apply(r.state, 1000.0, Tax.Kind.ERTRAG, 0.0, jetzt, gb)
        assertEquals((1000.0 - 625.0) * 0.3935, d.tax, 0.01)
        // without an exchange rate no invented allowance
        Steuerland.fx = { if (it == "EUR") 1.0 else 0.0 }
        assertEquals(1200.0, Tax.apply(TaxState(), 5000.0, Tax.Kind.STOCK, 0.0, jetzt, gb).tax, 1e-9)
        // tax year 2026 begins on 6 April 2026
        assertEquals(2025, Steuerland.jahrVon(ms("2026-04-05T10:00:00Z"), gb))
        assertEquals(2026, Steuerland.jahrVon(ms("2026-04-06T10:00:00Z"), gb))
        assertEquals(2026, Steuerland.jahrVon(ms("2026-12-31T10:00:00Z"), Steuerland.DE))
    }

    @Test fun fassung080HaltedauerGewichtetDenSatz() {
        val us = regel("US")
        val kurz = Lot(10.0, 100.0, ms("2026-03-15T10:00:00Z"))
        val lang = Lot(10.0, 100.0, ms("2025-04-15T10:00:00Z"))
        // both items 1,000 gain: 37 percent on the short one, 20 on the long one
        val anteil = Steuerland.verkaufsanteil(listOf(kurz, lang), 200.0, 0.0, 2000.0, false, jetzt, us)
        val r = Tax.apply(TaxState(), 2000.0, Tax.Kind.STOCK, 0.0, jetzt, us, anteil)
        assertEquals(570.0, r.tax, 1e-6)
        // Australia: after 12 months only half is taxable
        val au = regel("AU")
        assertEquals(0.5, Steuerland.verkaufsanteil(listOf(lang), 200.0, 0.0, 1000.0, false, jetzt, au), 1e-9)
        assertEquals(1.0, Steuerland.verkaufsanteil(listOf(kurz), 200.0, 0.0, 1000.0, false, jetzt, au), 1e-9)
        // Luxembourg: tax-free after 6 months
        assertEquals(0.0, Steuerland.verkaufsanteil(listOf(lang), 200.0, 0.0, 1000.0, false, jetzt, regel("LU")), 1e-9)
        // Italy: crypto at 33 instead of 26 percent
        assertEquals(33.0 / 26.0, Steuerland.verkaufsanteil(listOf(kurz), 200.0, 0.0, 1000.0, true, jetzt, regel("IT")), 1e-9)
        // Portugal: crypto tax-free after 12 months, stocks not
        assertEquals(0.0, Steuerland.verkaufsanteil(listOf(lang), 200.0, 0.0, 1000.0, true, jetzt, regel("PT")), 1e-9)
        assertEquals(1.0, Steuerland.verkaufsanteil(listOf(lang), 200.0, 0.0, 1000.0, false, jetzt, regel("PT")), 1e-9)
    }

    @Test fun fassung080GenerischesLandRechnetMitEigenemSatz() {
        val xx = regel("XX")
        assertTrue(xx.generisch)
        assertEquals("nein", xx.e.belegt)
        assertEquals(250.0, Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt, xx).tax, 1e-9)
        val eigen = regel("XX", 10.0)
        assertEquals(100.0, Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt, eigen).tax, 1e-9)
        assertEquals(10.0, Tax.apply(TaxState(), 100.0, Tax.Kind.ERTRAG, 0.0, jetzt, eigen).tax, 1e-9)
        // an invalid own rate is ignored
        assertEquals(250.0, Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt, regel("XX", 150.0)).tax, 1e-9)
    }

    @Test fun fassung080VerkaufImUebungsdepotNachLandUndWechselBehaeltDenStand() {
        val konto = Trading.buy(Account(cash = 10_000.0), "AAA", "A", "AAA", 10.0, 100.0, now = ms("2025-01-02T10:00:00Z"), fee = 0.0).account
            .copy(tax = TaxState(year = 2026))
        Steuerland.einstellen("AT", -1.0)
        val at = Trading.sell(konto, "AAA", 10.0, 200.0, jetzt, fee = 0.0, allowance = 1000.0)
        assertEquals(275.0, at.account.transactions.single { it.type == TxType.SELL }.tax, 1e-9)
        // Switzerland: nothing
        Steuerland.einstellen("CH", -1.0)
        assertEquals(0.0, Trading.sell(konto, "AAA", 10.0, 200.0, jetzt, fee = 0.0).account.transactions.single { it.type == TxType.SELL }.tax, 1e-9)
        // Germany: as before, the tax allowance (Freistellungsauftrag) applies
        Steuerland.einstellen("DE", -1.0)
        val de = Trading.sell(konto, "AAA", 10.0, 200.0, jetzt, fee = 0.0, allowance = 0.0)
        assertEquals(263.75, de.account.transactions.single { it.type == TxType.SELL }.tax, 1e-9)
        // the year's tax state is kept on switching: first Germany with a gain, then Austria with a loss
        val gewinn = Tax.apply(TaxState(year = 2026), 1000.0, Tax.Kind.STOCK, 0.0, jetzt, Steuerland.DE).state
        val wechsel = Tax.apply(gewinn, -200.0, Tax.Kind.STOCK, 0.0, jetzt, regel("AT"))
        assertEquals(2026, wechsel.state.year)
        assertEquals(263.75, gewinn.taxPaid, 1e-9)
        assertTrue(wechsel.tax < 0.0)
    }

    @Test fun fassung080DividendenvorschauNachLand() {
        val erwartet = listOf(
            PortfolioTools.ExpectedDividend("A", "A", jetzt + 86_400_000L, 100.0, jetzt + 2 * 86_400_000L),
        )
        val at = Dividendenerwartung.fuerKonto(erwartet, TaxState(year = 2026), 1000.0, jetzt, regel("AT"))
        assertEquals(72.5, at.single().netto, 1e-9)
        val hk = Dividendenerwartung.fuerKonto(erwartet, TaxState(year = 2026), 1000.0, jetzt, regel("HK"))
        assertEquals(100.0, hk.single().netto, 1e-9)
        val de = Dividendenerwartung.fuerKonto(erwartet, TaxState(year = 2026), 1000.0, jetzt, Steuerland.DE)
        assertEquals(100.0, de.single().netto, 1e-9)
    }

    @Test fun fassung080AlterSpeicherstandOhneLandRechnetDeutsch() {
        val s = Settings()
        assertEquals("", s.land)
        assertEquals(-1.0, s.steuerSatz, 0.0)
        // without country and without rate Germany applies, a stored tax state reads as before
        assertTrue(Steuerland.regel("".ifBlank { "DE" }, null, 2026, datei).istDe)
        val alt = Json { ignoreUnknownKeys = true }.decodeFromString(TaxState.serializer(), """{"year":2025,"lossPotStocks":12.5,"taxPaid":3.0}""")
        assertEquals(12.5, Tax.forYear(alt, jetzt, Steuerland.DE).lossPotStocks, 1e-9)
        // file from an older version without tax rate
        val ps = Json { ignoreUnknownKeys = true }.decodeFromString(Backup.PortableSettings.serializer(), """{"land":"AT"}""")
        assertEquals(-1.0, ps.steuerSatz, 0.0)
        // the own rate travels with the backup
        val text = Backup.export(Account(), Settings(land = "CH", steuerSatz = 22.0))
        assertEquals(22.0, (Backup.parse(text) as Backup.Outcome.Ok).payload.settings.steuerSatz, 0.0)
    }

    @Test fun fassung080NiederlandePauschalsteuerNurAlsAnzeige() {
        val nl = regel("NL")
        assertEquals(0.0, Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt, nl).tax, 1e-9)
        // 36 percent on 6 percent return: (100,000 - 59,357) * 0.06 * 0.36
        assertEquals((100_000.0 - 59_357.0) * 0.06 * 0.36, Steuerland.pauschalsteuer(nl, 100_000.0), 1e-6)
        assertEquals(0.0, Steuerland.pauschalsteuer(regel("AT"), 100_000.0), 0.0)
    }

    @Test fun fassung080DateiDeckt33LaenderMitQuelleUndStand() {
        val codes = Regionen.LAENDER.map { it.code }.filter { it != "DE" }
        val jahr = datei.jahre.getValue("2026")
        assertEquals(codes.toSet(), jahr.keys)
        jahr.forEach { (c, e) ->
            assertTrue("$c Quelle", e.quelle.isNotEmpty() && e.quelle.all { it.startsWith("https://") })
            assertTrue("$c Stand", e.stand.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
            assertTrue("$c Hinweis", e.de.isNotBlank() && e.en.isNotBlank())
            assertFalse("$c Satzzeichen", listOf(e.de, e.en).any { ";" in it || "—" in it || "–" in it })
        }
        // both copies of the file are identical
        val daten = listOf("daten/steuerlaender.json", "../daten/steuerlaender.json").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
        assertEquals(asset(Steuerland.DATEI), daten)
        // entry in the list of files of the bundle
        val liste = listOf("tools/daten/dateien.json", "../tools/daten/dateien.json").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(liste.contains("\"steuerlaender.json\""))
        assertNotNull(Steuerland.lesen(daten))
        // broken files are rejected
        assertTrue(Steuerland.lesen("""{"jahre":{"2026":{"AT":{"kurs":250}}}}""") == null)
        assertTrue(Steuerland.lesen("kaputt") == null)
    }

    @Test fun fassung080TexteInBeidenSprachenGleichUndOhneDeutschesSteuerwort() {
        assertEquals(SteuerTexte.schluessel(true), SteuerTexte.schluessel(false))
        for (k in SteuerTexte.schluessel(true)) {
            val de = SteuerTexte.text(true, k)
            val en = SteuerTexte.text(false, k)
            assertTrue(k, de.isNotBlank() && en.isNotBlank())
            assertFalse(k, listOf(de, en).any { ";" in it || "—" in it || "–" in it })
        }
    }

    @Test fun fassung080UngesicherteWerteSindMarkiertUndBelegteHabenAmtlicheQuelle() {
        // Switzerland: no uniform rate on dividends, the value is only a placeholder and marked as such
        val ch = regel("CH")
        assertEquals("teil", ch.e.belegt)
        assertTrue(ch.eigenerSatzMoeglich)
        assertTrue(ch.hinweis(true).contains("eigener Satz nötig", ignoreCase = true) || ch.hinweis(true).contains("Platzhalter"))
        assertTrue(ch.hinweis(false).contains("placeholder"))
        // backed by an official source: USA, Ireland, Canada, Luxembourg
        assertEquals("voll", regel("US").e.belegt)
        assertEquals(31.0, regel("IE").kurs, 1e-9)
        assertEquals(33.0, regel("CA").kurs, 1e-9)
        assertEquals(42.0, regel("LU").kurs, 1e-9)
        // countries not officially confirmed stay marked as partially verified
        for (c in listOf("BE", "HU", "IL", "TW", "KR", "IT")) assertEquals(c, "teil", regel(c).e.belegt)
    }

    @Test fun fassung080EigenerSatzGiltNurFuerDieVariablenSaetze() {
        // Austria has no income-dependent rate, an own rate changes nothing
        assertFalse(regel("AT").eigenerSatzMoeglich)
        assertEquals(27.5, regel("AT", 10.0).kurs, 1e-9)
        // USA: the short-term rate stays at least as high as the own one
        val us = regel("US", 40.0)
        assertEquals(40.0, us.kurs, 1e-9)
        assertEquals(40.0, us.kursKurz!!, 1e-9)
        assertEquals(37.0, regel("US", 15.0).kursKurz!!, 1e-9)
        // Canada: half of the gains count
        assertEquals(0.165, regel("CA").kursSatz, 1e-9)
        // Norway: 22 percent on 1.72 times the amount
        assertEquals(0.3784, regel("NO").kursSatz, 1e-9)
    }
}
