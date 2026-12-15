package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Historie078.Art
import app.tryfolio.engine.Historie078.Basis
import app.tryfolio.engine.Historie078.Fakt
import app.tryfolio.engine.Historie078.Punkt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 0.86: Die Bewertung gegen die eigene Geschichte uebernimmt alles, was die Baender aus 0.84 konnten: Kurs-Buchwert-Verhaeltnis,
// Zeitraumwahl, Rang, "heute nicht bewertbar", Kurse in der Berichtswaehrung und die Jahresabschluesse als Quelle. Alle Zahlen und
// Firmen sind erfunden.
class Fassung086VerlaufZusammenlegungTest {

    private fun tag(s: String) = LocalDate.parse(s).toEpochDay()

    private fun kurse(von: String, bis: String, wert: Double = 100.0): List<Candle> {
        var t = tag(von)
        val ende = tag(bis)
        val aus = ArrayList<Candle>()
        while (t <= ende) { aus += Candle(t * 86_400_000L, wert, wert, wert, wert); t++ }
        return aus
    }

    // ------------------------------------------------------------ KBV

    @Test fun kbvIstBoersenwertDurchEigenkapitalUndStehtAmEnde() {
        assertEquals(4, Art.KBV.ordinal)
        val b = Basis(tag("2024-12-31"), null, null, null, null, 10.0, null, null, null, 50.0)
        assertEquals(4.0, Historie078.vielfach(Art.KBV, b, 20.0)!!, 1e-9)
        // Negatives oder fehlendes Eigenkapital: kein Wert
        assertNull(Historie078.vielfach(Art.KBV, Basis(tag("2024-12-31"), null, null, null, null, 10.0, null, null, null, -5.0), 20.0))
        assertNull(Historie078.vielfach(Art.KBV, Basis(tag("2024-12-31"), null, null, null, null, 10.0, null, null), 20.0))
        assertEquals(100.0, Historie078.obergrenze(Art.KBV), 0.0)
    }

    @Test fun yahooEigenkapitalKommtInDieStichtage() {
        val r = mapOf(
            "annualDilutedEPS" to listOf(Punkt(tag("2023-12-31"), 2.0), Punkt(tag("2024-12-31"), 3.0)),
            "annualOrdinarySharesNumber" to listOf(Punkt(tag("2023-12-31"), 10.0), Punkt(tag("2024-12-31"), 10.0)),
            "annualStockholdersEquity" to listOf(Punkt(tag("2023-12-31"), 40.0)),
            "quarterlyStockholdersEquity" to listOf(Punkt(tag("2024-12-31"), 55.0)),
        )
        val basen = Historie078.basenYahoo(r)
        assertEquals(40.0, basen.first().eigenkapital!!, 0.0)
        assertEquals(55.0, basen.last().eigenkapital!!, 0.0)
        assertTrue("stockholders" in Historie078.YAHOO_TYPEN.joinToString().lowercase())
    }

    private fun fy(j: Int, v: Double, filed: String, form: String = "20-F", accn: String = "A$j") =
        Fakt(tag("$j-01-01"), tag("$j-12-31"), v, tag(filed), form, "FY", accn)

    private fun stand(j: Int, v: Double, filed: String, form: String = "20-F") =
        Fakt(null, tag("$j-12-31"), v, tag(filed), form, "FY", "E$j")

    @Test fun secLiestEigenkapitalNachUsGaapUndIfrs() {
        // US-GAAP: StockholdersEquity
        val us: suspend (String, String, String?) -> List<Fakt> = { ns, begriff, _ ->
            if (ns != "us-gaap") emptyList() else when (begriff) {
                "EarningsPerShareDiluted" -> listOf(fy(2023, 5.0, "2024-02-10", "10-K"))
                "StockholdersEquity" -> listOf(stand(2023, 300.0, "2024-02-10", "10-K"))
                else -> emptyList()
            }
        }
        val e = runBlocking { Historie078.secAufbauen(us, emptyList()) }!!
        assertEquals(300.0, e.basen.last().eigenkapital!!, 0.0)
        assertEquals("10-K", e.quellen.getValue("eigenkapital").form)
        // IFRS: der Begriff der Eigentuemer des Mutterunternehmens hat Vorrang, "Equity" gilt nur, wenn er fehlt
        fun ifrs(mitMutter: Boolean): suspend (String, String, String?) -> List<Fakt> = { ns, begriff, _ ->
            if (ns != "ifrs-full") emptyList() else when (begriff) {
                "DilutedEarningsLossPerShare" -> listOf(fy(2022, 4.0, "2023-02-15"), fy(2023, 5.0, "2024-02-15"))
                "EquityAttributableToOwnersOfParent" -> if (mitMutter) listOf(stand(2022, 180.0, "2023-02-15"), stand(2023, 200.0, "2024-02-15")) else emptyList()
                "Equity" -> listOf(stand(2022, 190.0, "2023-02-15"), stand(2023, 210.0, "2024-02-15"))
                else -> emptyList()
            }
        }
        val i = runBlocking { Historie078.secAufbauen(ifrs(true), emptyList()) }!!
        assertEquals(Rechnungslegung.Standard.IFRS, i.standard)
        assertEquals(200.0, i.basen.last().eigenkapital!!, 0.0)
        assertEquals(180.0, i.basen.first().eigenkapital!!, 0.0)
        assertNotNull(i.quellen["eigenkapital"])
        val ohneMutter = runBlocking { Historie078.secAufbauen(ifrs(false), emptyList()) }!!
        assertEquals(210.0, ohneMutter.basen.last().eigenkapital!!, 0.0)
        assertEquals(190.0, ohneMutter.basen.first().eigenkapital!!, 0.0)
    }

    @Test fun ifrsBegriffeNachEchtenSecAntworten() {
        // Novartis nennt den Umsatz RevenueFromSaleOfGoods, Novo Nordisk den Begriff DepreciationAndAmortisationExpense erst seit 2022
        // und davor unter dem langen Begriff mit Wertminderungen: es gilt der mit den meisten Eintraegen
        val lesen: suspend (String, String, String?) -> List<Fakt> = { ns, begriff, _ ->
            if (ns != "ifrs-full") emptyList() else when (begriff) {
                "DilutedEarningsLossPerShare" -> (2020..2023).map { fy(it, 5.0, "${it + 1}-02-15") }
                "RevenueFromSaleOfGoods" -> (2020..2023).map { fy(it, 1000.0 + it, "${it + 1}-02-15") }
                "ProfitLossFromOperatingActivities" -> (2020..2023).map { fy(it, 200.0, "${it + 1}-02-15") }
                "DepreciationAndAmortisationExpense" -> listOf(fy(2023, 50.0, "2024-02-15"))
                "DepreciationAmortisationAndImpairmentLossReversalOfImpairmentLossRecognisedInProfitOrLoss" -> (2020..2023).map { fy(it, 40.0, "${it + 1}-02-15") }
                else -> emptyList()
            }
        }
        val e = runBlocking { Historie078.secAufbauen(lesen, emptyList()) }!!
        assertEquals(1000.0 + 2023, e.basen.last().umsatz!!, 0.0)
        // EBITDA aus Betriebsergebnis plus Abschreibungen, auch fuer die Jahre vor 2022
        assertEquals(240.0, e.basen.first().ebitda!!, 0.0)
        assertTrue(Historie078.BEGRIFFE_IFRS.umsatz.contains("RevenueFromSaleOfGoods"))
        assertTrue(Historie078.BEGRIFFE_IFRS.eigenkapital.containsAll(listOf("EquityAttributableToOwnersOfParent", "Equity")))
    }

    // ------------------------------------------------------------ Jahresabschluesse als Quelle

    private fun jahr(j: Int, gewinn: Double, umsatz: Double = 1000.0) = Qualitaet.Jahr(
        ende = "$j-12-31", waehrung = "EUR", nettogewinn = gewinn, bilanzsumme = 800.0, verbindlichkeiten = 500.0, aktien = 10.0, umsatz = umsatz,
        ebit = 120.0, abschreibungen = 30.0, kasse = 20.0, langfristSchulden = 100.0, cashflow = 90.0,
    )

    @Test fun jahresabschluesseWerdenZuStichtagen() {
        val b = Historie078.basenAusJahren(listOf(jahr(2022, 50.0), jahr(2023, 60.0)))
        assertEquals(2, b.size)
        val l = b.last()
        assertEquals(tag("2023-12-31"), l.tag)
        assertEquals(tag("2023-12-31") + Historie078.MELDE_VERZUG_JAHR, l.bekannt)
        assertEquals(6.0, l.eps!!, 1e-9)
        assertEquals(150.0, l.ebitda!!, 1e-9)
        assertEquals(300.0, l.eigenkapital!!, 1e-9)
        assertEquals(100.0, l.schulden!!, 1e-9)
        // Ohne Abschreibungen kein EBITDA, bei Verlust kein Gewinn je Aktie
        val ohne = Historie078.basenAusJahren(listOf(jahr(2023, -5.0).copy(abschreibungen = null))).single()
        assertNull(ohne.ebitda)
        assertNull(ohne.eps)
        assertTrue(Historie078.basenAusJahren(emptyList()).isEmpty())
    }

    // ------------------------------------------------------------ Zeitraum, Rang, heute nicht bewertbar

    private fun quartale(von: Int, bis: Int, eps: Double = 5.0): List<Basis> =
        (von..bis).flatMap { j -> listOf("03-31", "06-30", "09-30", "12-31").map { md ->
            val t = tag("$j-$md")
            Basis(t, eps, null, null, null, null, null, null, t + 30)
        } }

    @Test fun zeitraumAngebotNurWasKuerzerIstAlsDieReihe() {
        assertEquals(listOf(3, 5, 10), Historie078.fensterAngebot(12 * 365L))
        assertEquals(listOf(3), Historie078.fensterAngebot(4 * 365L))
        assertTrue(Historie078.fensterAngebot(3 * 365L).isEmpty())
    }

    @Test fun zeitraumSchneidetDieWochenreiheUndRechnetDieSpanneNeu() {
        // Acht Jahre Kurs, der im letzten Jahr von 100 auf 200 springt: das letzte Jahr hat ein ganz anderes Vielfaches als alles davor
        val k = kurse("2016-01-01", "2023-11-30").map { c -> if (c.t >= tag("2023-01-01") * 86_400_000L) c.copy(close = 200.0) else c }
        val b = quartale(2016, 2023)
        val alle = Historie078.verlauf(Art.KGV, b, k, 1.0, 200.0, 40.0)!!
        val eins = Historie078.verlauf(Art.KGV, b, k, 1.0, 200.0, 40.0, jahre = 1)!!
        assertTrue(eins.raster.size < alle.raster.size)
        assertTrue(eins.raster.first().tag >= eins.raster.last().tag - 365L)
        assertTrue(eins.spanne!!.median > alle.spanne!!.median)
        assertEquals(40.0, eins.spanne!!.median, 1.0)
        // Rang: Anteil der Wochen, in denen das Vielfache nicht ueber dem heutigen lag. Heute 40, davor 20 und 40
        assertEquals(100.0, eins.rang!!, 0.0)
        assertTrue(alle.rang!! in 90.0..100.0)
        assertEquals(50.0, Historie078.rang(listOf(Historie078.RasterPunkt(1, 10.0, 1), Historie078.RasterPunkt(2, 30.0, 1)), 20.0)!!, 0.0)
        assertNull(Historie078.rang(emptyList(), 20.0))
    }

    @Test fun heuteNichtBewertbarWennDasLetzteJahrVerlustWar() {
        val k = kurse("2019-01-01", "2023-12-31")
        val gut = quartale(2019, 2023)
        assertFalse(Historie078.verlauf(Art.KGV, gut, k, 1.0, 100.0, 20.0)!!.veraltet)
        // Die juengsten Berichte weisen Verlust aus: das letzte Vielfache liegt Monate zurueck
        val verlust = gut.dropLast(3) + gut.takeLast(3).map { Basis(it.tag, -1.0, null, null, null, null, null, null, it.bekannt) }
        val v = Historie078.verlauf(Art.KGV, verlust, k, 1.0, 100.0, 20.0)!!
        assertTrue(v.veraltet)
        assertTrue(v.raster.last().tag < tag("2023-12-31"))
    }

    // ------------------------------------------------------------ Berichtswaehrung

    @Test fun waehrungspaarUndUmrechnungJeTag() {
        val p = Historie078.fxPaare("USD", "EUR")
        assertEquals(listOf("USDEUR=X", "EURUSD=X"), p.map { it.symbol })
        assertFalse(p[0].invers)
        assertTrue(p[1].invers)
        assertTrue(Historie078.fxPaare("EUR", "EUR").isEmpty())
        // Unterwaehrung: Pence gegen Dollar rechnet ueber Pfund mal 0,01
        assertEquals("GBPUSD=X", Historie078.fxPaare("GBp", "USD")[0].symbol)
        assertEquals(0.01, Historie078.fxPaare("GBp", "USD")[0].malKurs, 0.0)
        val k = kurse("2024-01-01", "2024-01-10", 100.0)
        val fx = kurse("2024-01-01", "2024-01-10", 0.9)
        val e = Historie078.inBerichtswaehrung(k, fx, p[0])
        assertEquals(k.size, e.size)
        assertEquals(90.0, e.last().close, 1e-9)
        // Das Paar in Gegenrichtung: Dollar je Euro 1,25 ergibt 0,8 Euro je Dollar
        val inv = Historie078.inBerichtswaehrung(k, kurse("2024-01-01", "2024-01-10", 1.25), p[1])
        assertEquals(80.0, inv.last().close, 1e-9)
        assertEquals(0.8, Historie078.fxJetzt(kurse("2024-01-01", "2024-01-10", 1.25), p[1])!!, 1e-9)
        assertTrue(Historie078.inBerichtswaehrung(k, emptyList(), p[0]).isEmpty())
    }

    @Test fun hinterlegungsscheinMitAndererStueckelungWirdErkannt() {
        assertTrue(Historie078.adsStimmig(25.0, 24.0))
        assertTrue(Historie078.adsStimmig(null, 24.0))
        assertTrue(Historie078.adsStimmig(25.0, null))
        // Ein Schein auf fuenf Aktien: der Kurs ist fuenfmal so hoch wie das Ergebnis je Aktie hergibt
        assertFalse(Historie078.adsStimmig(120.0, 24.0))
        assertFalse(Historie078.adsStimmig(12.0, 24.0))
    }
}
