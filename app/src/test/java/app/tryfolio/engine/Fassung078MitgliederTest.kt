package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.FinderRueckblick.Abschnitt
import app.tryfolio.engine.FinderRueckblick.Aenderung
import app.tryfolio.engine.FinderRueckblickMessung.Stichtag
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Version 0.78: finder review with the S&P 500 members of the time (fja05680/sp500, MIT). Reading the
// member list, members on the reference date, renames (prices under today's symbol), check of the price series,
// coverage per reference date in the file and the text for it.
class Fassung078MitgliederTest {

    private fun t(d: String) = LocalDate.parse(d).toEpochDay()

    // Excerpt from sp500_ticker_start_end.csv (state 07.09.2026) and the column "Date added" from sp500.csv.
    private val csv = """
        ticker,start_date,end_date
        AAPL,1996-01-02,
        ALXN,2012-05-25,2021-07-21
        BRK.B,2010-02-16,
        CA,1996-01-02,2018-11-06
        COG,2008-06-23,2021-10-04
        CTRA,2021-10-04,2026-05-07
        EP,1999-10-26,2012-05-25
        FB,2013-12-23,2022-06-09
        FI,2023-06-07,2025-11-11
        FISV,2001-04-02,2023-06-07
        FISV,2025-11-11,
        KMI,2000-12-12,2007-05-31
        KMI,2012-05-25,
        LIN,2018-11-06,
        META,2022-06-09,
        PX,1996-01-02,2018-10-31
    """.trimIndent()
    private val aufgenommen = mapOf(
        "AAPL" to "1982-11-30", "BRK.B" to "2010-02-16", "FISV" to "2001-04-02", "KMI" to "2012-05-25", "LIN" to "1992-07-01", "META" to "2013-12-23",
    )

    // The same in the structure of indizes/sp500_mitglieder.json (as tools/indizes/sp500_mitglieder.py writes it).
    private val datei: String = run {
        val a = csv.lines().drop(1).joinToString(",") { z ->
            val p = z.split(',')
            """["${p[0]}",${t(p[1])}""" + (if (p[2].isNotBlank()) ",${t(p[2])}" else "") + "]"
        }
        val s = aufgenommen.entries.joinToString(",") { (k, v) -> """"$k":${t(v)}""" }
        """{"stand":"2026-08-18","quelle":"https://github.com/fja05680/sp500","lizenz":["MIT License"],"tage":"seit 1970-01-01","a":[$a],"seit":{$s}}"""
    }

    // Changes per Wikipedia around these days (excerpt of the table "changes").
    private val wiki = listOf(
        Aenderung(t("2026-05-07"), "VEEV", "CTRA"),
        Aenderung(t("2021-07-21"), "MRNA", "ALXN"),
        Aenderung(t("2018-11-06"), "KEYS", "CA"),
        Aenderung(t("2012-05-21"), "ALXN", "MMI"),
        Aenderung(t("2012-05-17"), "KMI", "EP"),
        Aenderung(t("2008-06-23"), "COG", "BC"),
    )

    private val liste = FinderRueckblick.parseMembers(datei)!!

    private fun sectionOf(k: String, ab: String) = liste.abschnitte.single { it.kuerzel == k && it.ab == t(ab) }

    @Test fun parseSanctionList() {
        assertEquals("2026-08-18", liste.stand)
        assertEquals(16, liste.abschnitte.size)
        assertEquals(t("1996-01-02"), liste.beginn)
        assertEquals(Abschnitt("FB", t("2013-12-23"), t("2022-06-09")), sectionOf("FB", "2013-12-23"))
        assertNull(sectionOf("META", "2022-06-09").bis)
        assertEquals(t("1992-07-01"), liste.seit["LIN"])
        // The exit day no longer counts: FB in the index on 08.06.2022, META on 09.06.2022
        assertEquals(listOf("FB"), liste.zum(t("2022-06-08")).map { it.kuerzel }.filter { it == "FB" || it == "META" })
        assertEquals(listOf("META"), liste.zum(t("2022-06-09")).map { it.kuerzel }.filter { it == "FB" || it == "META" })
        assertNull(FinderRueckblick.parseMembers("""{"a":[]}"""))
        assertNull(FinderRueckblick.parseMembers("kein JSON"))
    }

    @Test fun renamesResolved() {
        val y = FinderRueckblick.yahooTickerPerStint(liste, wiki)
        // (a) Today's members: chain up to the day of admission
        assertEquals("META", y[sectionOf("FB", "2013-12-23")])
        assertEquals("FISV", y[sectionOf("FI", "2023-06-07")])
        assertEquals("FISV", y[sectionOf("FISV", "2001-04-02")])
        // (b) Renamed and later removed: COG became CTRA (on that day only COG ends, only CTRA begins)
        assertEquals("CTRA", y[sectionOf("COG", "2008-06-23")])
        // Replaced, not renamed: per Wikipedia CA left on the day LIN was admitted; EP ends on the day on which
        // KMI and ALXN begin
        assertEquals("CA", y[sectionOf("CA", "1996-01-02")])
        assertEquals("EP", y[sectionOf("EP", "1999-10-26")])
        assertEquals("PX", y[sectionOf("PX", "1996-01-02")])
        assertEquals("BRK-B", y[sectionOf("BRK.B", "2010-02-16")])
        assertEquals("KMI", y[sectionOf("KMI", "2000-12-12")])
        // Without the cross-check CA would be wrongly assigned to LIN
        assertEquals("LIN", FinderRueckblick.yahooTickerPerStint(liste)[sectionOf("CA", "1996-01-02")])
    }

    // Daily prices from a to b.
    private fun pricesOf(von: String, bis: String): List<Candle> =
        (t(von)..t(bis)).map { d -> Candle(d * FinderRueckblick.TAG_MS, 10.0, 10.0, 10.0, 10.0) }

    @Test fun priceSeriesMustMatchCompanyOfThatTime() {
        val stichtag = t("2012-01-31")
        // LIN prices begin 2018: for CA's section from 2012 they belong to a different company
        assertFalse(FinderRueckblick.hasPricesFor(pricesOf("2018-10-31", "2025-10-31"), stichtag))
        assertTrue(FinderRueckblick.hasPricesFor(pricesOf("2008-01-02", "2025-10-31"), stichtag))
        // Start up to 31 days after the first reference date still counts (admission shortly after the IPO)
        assertTrue(FinderRueckblick.hasPricesFor(pricesOf("2012-02-20", "2025-10-31"), stichtag))
        assertFalse(FinderRueckblick.hasPricesFor(pricesOf("2012-01-02", "2012-02-01"), stichtag))
    }

    @Test fun membersAtReferenceDateWithDeparted() {
        val y = FinderRueckblick.yahooTickerPerStint(liste, wiki)
        // End of January 2020 per the list: AAPL, ALXN, BRK.B, COG, FB, FISV, KMI, LIN; ALXN without matching prices
        val (soll, messbar) = FinderRueckblick.membersOnDate(liste, y, { it.kuerzel != "ALXN" }, t("2020-01-31"))
        assertEquals(8, soll)
        assertEquals(setOf("AAPL", "BRK-B", "CTRA", "META", "FISV", "KMI", "LIN"), messbar)
        // Start of 2012: EP still a member (today without prices at Yahoo), KMI not yet, COG under CTRA
        val (soll2012, messbar2012) = FinderRueckblick.membersOnDate(liste, y, { true }, t("2012-01-31"))
        assertEquals(7, soll2012)
        assertEquals(setOf("AAPL", "BRK-B", "CA", "CTRA", "EP", "FISV", "PX"), messbar2012)
    }

    private fun referenceDay(tag: String, soll: Int, gemessen: Int): Stichtag {
        val werte = (0 until gemessen).map { i ->
            FinderRueckblickMessung.Wert("S$i", mapOf(Aktienfinder.Bereich.TREND to i.toDouble()), listOf(1, 3, 6, 12).associateWith { 0.01 * i })
        }
        val m = listOf(1, 3, 6, 12).associateWith { 0.0 }
        return Stichtag(t(tag), werte, m, m, soll)
    }

    @Test fun coveragePerReferenceDateInTheFile() {
        val st = listOf(referenceDay("2012-01-31", 500, 350), referenceDay("2012-02-29", 500, 400), referenceDay("2025-10-31", 503, 503))
        val d = FinderRueckblickMessung.summarize(st, mapOf(Aktienfinder.Bereich.TREND to 1.0), "2026-11-12", false, mitgliederStand = "2026-08-18")
        assertEquals(listOf("2012-01-31", "2012-02-29", "2025-10-31"), d.abdeckung.map { it.tag })
        assertEquals(350, d.abdeckung[0].gemessen)
        assertEquals(0.7, d.abdeckung[0].anteil, 1e-12)
        // Average over the reference dates: (0.7 + 0.8 + 1.0) / 3
        assertEquals(2.5 / 3, d.averageCoverage()!!, 1e-12)
        assertEquals(1.0 - 2.5 / 3, d.fehlend, 1e-12)
        assertEquals(listOf(2012, 2025), d.coveragePerYear().map { it.first })
        assertEquals(0.75, d.coveragePerYear()[0].second, 1e-12)
        assertEquals(1.0, d.coveragePerYear()[1].second, 1e-12)
        assertEquals("2026-08-18", d.mitgliederStand)
        assertEquals(d, FinderRueckblickMessung.readFrom(FinderRueckblickMessung.writeOut(d)))
        // Older file without coverage: no average, the display keeps the old note
        val alt = FinderRueckblickMessung.readFrom("""{"stand":"2026-11-12","stichtage":166,"werte":429,"fehlend":0.144}""")!!
        assertNull(alt.averageCoverage())
        assertTrue(alt.coveragePerYear().isEmpty())
    }

    @Test fun textStatesCoverageAndDropsBeautifiesOnlyAtFullCoverage() {
        val teil = De.afReviewCoverage("86 %", listOf("2012" to "71 %", "2025" to "98 %"), false)
        assertEquals("• Gemessen je Stichtag: im Schnitt 86 % der damaligen Mitglieder (2012: 71 %, 2025: 98 %). Zu den übrigen fehlen Kurse, das schönt das Ergebnis.", teil)
        val voll = De.afReviewCoverage("100 %", emptyList(), true)
        assertEquals("• Gemessen je Stichtag: im Schnitt 100 % der damaligen Mitglieder.", voll)
        assertTrue(En.afReviewCoverage("86%", listOf("2012" to "71%"), false).endsWith("which flatters the result."))
        // Within the limits the coverage replaces the blanket sentence, dividends stay
        val g = De.afReviewLimits(null, false, 0.01, 0.01, null, teil)
        assertTrue(g.contains(teil) && g.endsWith("• Kurse ohne Dividenden."))
        assertFalse(g.contains("Fehlende Firmen"))
        assertTrue(De.afReviewLimits(null, false, 0.01, 0.01, null, null).contains("Fehlende Firmen schönen das Ergebnis."))
        assertFalse(En.afReviewLimits(null, false, 0.01, 0.01, null, "x").contains("Missing firms"))
    }

    @Test fun bundledList() {
        val f = listOf("src/main/assets/indizes/sp500_mitglieder.json", "../app/src/main/assets/indizes/sp500_mitglieder.json").map { File(it) }.first { it.exists() }
        val text = f.readText(Charsets.UTF_8)
        // MIT: copyright line and permission text are included with the file
        assertTrue(text.contains("Copyright (c) 2019-2020 Farrell J. Aultman"))
        assertTrue(text.contains("The above copyright notice and this permission notice shall be included"))
        assertTrue("Datei zu gross: ${f.length()}", f.length() < 300_000)
        val m = FinderRueckblick.parseMembers(text)!!
        assertEquals(t("1996-01-02"), m.beginn)
        // About 500 members per reference date
        for (d in listOf("2001-06-29", "2012-01-31", "2020-03-31", "2025-10-31")) {
            assertTrue(d, m.zum(t(d)).size in 490..510)
        }
        val y = FinderRueckblick.yahooTickerPerStint(m)
        assertEquals("META", y[m.abschnitte.single { it.kuerzel == "FB" }])
        assertNotNull(m.seit["AAPL"])
    }
}
