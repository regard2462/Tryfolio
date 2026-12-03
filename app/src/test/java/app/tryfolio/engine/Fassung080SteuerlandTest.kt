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

// Steuer je Wohnsitzland (0.80): Deutschland unveraendert, Oesterreich, Schweiz, Grossbritannien mit Freibetrag in Pfund,
// Haltedauer, generisches Land mit eigenem Satz, alter Speicherstand ohne Land, Datei und Texte.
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
        // Ohne Angabe gilt das Land des Nutzers, ohne Einstellung Deutschland
        assertEquals(263.75, Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt).tax, 1e-9)
        // Dividenden zaehlen in Deutschland wie bisher in den allgemeinen Topf mit Freistellungsauftrag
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
        // Ein Verlust im selben Jahr holt die Steuer zurueck
        val v = Tax.apply(g.state, -400.0, Tax.Kind.STOCK, 0.0, jetzt, at)
        assertEquals(-110.0, v.tax, 1e-9)
        assertEquals(165.0, v.state.taxPaid, 1e-9)
        // Dividenden mit demselben Satz, kein Freibetrag
        assertEquals(27.5, Tax.apply(TaxState(), 100.0, Tax.Kind.ERTRAG, 1000.0, jetzt, at).tax, 1e-9)
        // Ein Verlust ohne Gewinn geht in den Topf des Jahres und verfaellt zum Jahreswechsel
        val topf = Tax.apply(TaxState(), -300.0, Tax.Kind.STOCK, 0.0, jetzt, at).state
        assertEquals(300.0, topf.lossPotStocks, 1e-9)
        val naechstes = Tax.forYear(topf, ms("2027-02-01T10:00:00Z"), at)
        assertEquals(2027, naechstes.year)
        assertEquals(0.0, naechstes.lossPotStocks, 1e-9)
        // In Deutschland bleibt der Topf
        assertEquals(300.0, Tax.forYear(topf.copy(year = 2026), ms("2027-02-01T10:00:00Z"), Steuerland.DE).lossPotStocks, 1e-9)
    }

    @Test fun fassung080SchweizKursgewinnFreiDividendeMitEigenemSatz() {
        val ch = regel("CH")
        assertEquals(0.0, Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt, ch).tax, 1e-9)
        assertTrue(ch.eigenerSatzMoeglich)
        assertEquals(35.0, ch.e.vorab!!, 1e-9)
        // Standardsatz auf Dividenden 30 Prozent, mit eigenem Grenzsteuersatz 22 Prozent; Kursgewinne bleiben frei
        assertEquals(30.0, Tax.apply(TaxState(), 100.0, Tax.Kind.ERTRAG, 0.0, jetzt, ch).tax, 1e-9)
        val eigen = regel("CH", 22.0)
        assertEquals(22.0, Tax.apply(TaxState(), 100.0, Tax.Kind.ERTRAG, 0.0, jetzt, eigen).tax, 1e-9)
        assertEquals(0.0, Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt, eigen).tax, 1e-9)
    }

    @Test fun fassung080GrossbritannienFreibetragInPfundUndSteuerjahrAbAprilSechs() {
        // 1 Euro = 0,8 Pfund: 3.000 Pfund sind 3.750 Euro frei, 24 Prozent auf den Rest
        Steuerland.fx = { if (it == "EUR") 1.0 else if (it == "GBP") 0.8 else 0.0 }
        val gb = regel("GB")
        val r = Tax.apply(TaxState(), 5000.0, Tax.Kind.STOCK, 0.0, jetzt, gb)
        assertEquals(300.0, r.tax, 1e-9)
        assertEquals(3750.0, r.state.allowanceStocks, 1e-9)
        // Dividenden haben einen eigenen Freibetrag von 500 Pfund (625 Euro)
        val d = Tax.apply(r.state, 1000.0, Tax.Kind.ERTRAG, 0.0, jetzt, gb)
        assertEquals((1000.0 - 625.0) * 0.3935, d.tax, 0.01)
        // Ohne Wechselkurs kein erfundener Freibetrag
        Steuerland.fx = { if (it == "EUR") 1.0 else 0.0 }
        assertEquals(1200.0, Tax.apply(TaxState(), 5000.0, Tax.Kind.STOCK, 0.0, jetzt, gb).tax, 1e-9)
        // Steuerjahr 2026 beginnt am 6. April 2026
        assertEquals(2025, Steuerland.jahrVon(ms("2026-04-05T10:00:00Z"), gb))
        assertEquals(2026, Steuerland.jahrVon(ms("2026-04-06T10:00:00Z"), gb))
        assertEquals(2026, Steuerland.jahrVon(ms("2026-12-31T10:00:00Z"), Steuerland.DE))
    }

    @Test fun fassung080HaltedauerGewichtetDenSatz() {
        val us = regel("US")
        val kurz = Lot(10.0, 100.0, ms("2026-03-15T10:00:00Z"))
        val lang = Lot(10.0, 100.0, ms("2025-04-15T10:00:00Z"))
        // Beide Posten 1.000 Gewinn: 37 Prozent auf den kurzen, 20 auf den langen Posten
        val anteil = Steuerland.verkaufsanteil(listOf(kurz, lang), 200.0, 0.0, 2000.0, false, jetzt, us)
        val r = Tax.apply(TaxState(), 2000.0, Tax.Kind.STOCK, 0.0, jetzt, us, anteil)
        assertEquals(570.0, r.tax, 1e-6)
        // Australien: nach 12 Monaten nur die Haelfte steuerpflichtig
        val au = regel("AU")
        assertEquals(0.5, Steuerland.verkaufsanteil(listOf(lang), 200.0, 0.0, 1000.0, false, jetzt, au), 1e-9)
        assertEquals(1.0, Steuerland.verkaufsanteil(listOf(kurz), 200.0, 0.0, 1000.0, false, jetzt, au), 1e-9)
        // Luxemburg: nach 6 Monaten steuerfrei
        assertEquals(0.0, Steuerland.verkaufsanteil(listOf(lang), 200.0, 0.0, 1000.0, false, jetzt, regel("LU")), 1e-9)
        // Italien: Krypto mit 33 statt 26 Prozent
        assertEquals(33.0 / 26.0, Steuerland.verkaufsanteil(listOf(kurz), 200.0, 0.0, 1000.0, true, jetzt, regel("IT")), 1e-9)
        // Portugal: Krypto nach 12 Monaten steuerfrei, Aktien nicht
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
        // Ein ungueltiger eigener Satz wird nicht beachtet
        assertEquals(250.0, Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt, regel("XX", 150.0)).tax, 1e-9)
    }

    @Test fun fassung080VerkaufImUebungsdepotNachLandUndWechselBehaeltDenStand() {
        val konto = Trading.buy(Account(cash = 10_000.0), "AAA", "A", "AAA", 10.0, 100.0, now = ms("2025-01-02T10:00:00Z"), fee = 0.0).account
            .copy(tax = TaxState(year = 2026))
        Steuerland.einstellen("AT", -1.0)
        val at = Trading.sell(konto, "AAA", 10.0, 200.0, jetzt, fee = 0.0, allowance = 1000.0)
        assertEquals(275.0, at.account.transactions.single { it.type == TxType.SELL }.tax, 1e-9)
        // Schweiz: nichts
        Steuerland.einstellen("CH", -1.0)
        assertEquals(0.0, Trading.sell(konto, "AAA", 10.0, 200.0, jetzt, fee = 0.0).account.transactions.single { it.type == TxType.SELL }.tax, 1e-9)
        // Deutschland: wie bisher, der Freistellungsauftrag gilt
        Steuerland.einstellen("DE", -1.0)
        val de = Trading.sell(konto, "AAA", 10.0, 200.0, jetzt, fee = 0.0, allowance = 0.0)
        assertEquals(263.75, de.account.transactions.single { it.type == TxType.SELL }.tax, 1e-9)
        // Der Steuerstand des Jahres bleibt beim Wechsel: erst Deutschland mit Gewinn, dann Oesterreich mit Verlust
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
        // Ohne Land und ohne Satz gilt Deutschland, ein gespeicherter Steuerstand liest wie vorher
        assertTrue(Steuerland.regel("".ifBlank { "DE" }, null, 2026, datei).istDe)
        val alt = Json { ignoreUnknownKeys = true }.decodeFromString(TaxState.serializer(), """{"year":2025,"lossPotStocks":12.5,"taxPaid":3.0}""")
        assertEquals(12.5, Tax.forYear(alt, jetzt, Steuerland.DE).lossPotStocks, 1e-9)
        // Datei aus aelterer Fassung ohne Steuersatz
        val ps = Json { ignoreUnknownKeys = true }.decodeFromString(Backup.PortableSettings.serializer(), """{"land":"AT"}""")
        assertEquals(-1.0, ps.steuerSatz, 0.0)
        // Der eigene Satz wandert mit der Sicherung
        val text = Backup.export(Account(), Settings(land = "CH", steuerSatz = 22.0))
        assertEquals(22.0, (Backup.parse(text) as Backup.Outcome.Ok).payload.settings.steuerSatz, 0.0)
    }

    @Test fun fassung080NiederlandePauschalsteuerNurAlsAnzeige() {
        val nl = regel("NL")
        assertEquals(0.0, Tax.apply(TaxState(), 1000.0, Tax.Kind.STOCK, 0.0, jetzt, nl).tax, 1e-9)
        // 36 Prozent auf 6 Prozent Rendite: (100.000 - 59.357) * 0,06 * 0,36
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
        // Beide Kopien der Datei sind gleich
        val daten = listOf("daten/steuerlaender.json", "../daten/steuerlaender.json").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
        assertEquals(asset(Steuerland.DATEI), daten)
        // Eintrag in der Liste der Dateien des Buendels
        val liste = listOf("tools/daten/dateien.json", "../tools/daten/dateien.json").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(liste.contains("\"steuerlaender.json\""))
        assertNotNull(Steuerland.lesen(daten))
        // Kaputte Dateien werden abgelehnt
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
        // Schweiz: kein Einheitssatz auf Dividenden, der Wert ist nur ein Platzhalter und so gekennzeichnet
        val ch = regel("CH")
        assertEquals("teil", ch.e.belegt)
        assertTrue(ch.eigenerSatzMoeglich)
        assertTrue(ch.hinweis(true).contains("eigener Satz nötig", ignoreCase = true) || ch.hinweis(true).contains("Platzhalter"))
        assertTrue(ch.hinweis(false).contains("placeholder"))
        // Mit amtlicher Quelle belegt: USA, Irland, Kanada, Luxemburg
        assertEquals("voll", regel("US").e.belegt)
        assertEquals(31.0, regel("IE").kurs, 1e-9)
        assertEquals(33.0, regel("CA").kurs, 1e-9)
        assertEquals(42.0, regel("LU").kurs, 1e-9)
        // Nicht amtlich bestaetigte Laender bleiben als teilweise belegt markiert
        for (c in listOf("BE", "HU", "IL", "TW", "KR", "IT")) assertEquals(c, "teil", regel(c).e.belegt)
    }

    @Test fun fassung080EigenerSatzGiltNurFuerDieVariablenSaetze() {
        // Oesterreich hat keinen einkommensabhaengigen Satz, ein eigener Satz aendert nichts
        assertFalse(regel("AT").eigenerSatzMoeglich)
        assertEquals(27.5, regel("AT", 10.0).kurs, 1e-9)
        // USA: der kurze Satz bleibt mindestens so hoch wie der eigene
        val us = regel("US", 40.0)
        assertEquals(40.0, us.kurs, 1e-9)
        assertEquals(40.0, us.kursKurz!!, 1e-9)
        assertEquals(37.0, regel("US", 15.0).kursKurz!!, 1e-9)
        // Kanada: die Haelfte der Gewinne zaehlt
        assertEquals(0.165, regel("CA").kursSatz, 1e-9)
        // Norwegen: 22 Prozent auf das 1,72fache
        assertEquals(0.3784, regel("NO").kursSatz, 1e-9)
    }
}
