package app.tryfolio.engine

import app.tryfolio.FinderBewertungSpeicher
import app.tryfolio.data.Quote
import app.tryfolio.i18n.Fassung090Befunde2Texte
import app.tryfolio.market.MarketApi
import app.tryfolio.ui.ModellLage
import app.tryfolio.ui.ModellStand
import app.tryfolio.ui.SpannenSpeicher
import app.tryfolio.ui.kurzeReihen
import app.tryfolio.ui.bewertungslage
import app.tryfolio.ui.seitenKgv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.90, second round: base year, history models with too short a series, known since the first filing, finder vs. page, P/TBV with quarterly value,
// payout ratio, interest source Japan, Ohlson in dollars, one P/E per page, trading venue. One hand calculation per finding.
class Fassung090Befunde2Test {

    private val tag = 86_400_000L

    private fun ein(
        jahre: List<Qualitaet.Jahr> = emptyList(), kurs: Double? = 100.0, kgv: Double? = 20.0, historie: Map<Historie078.Art, Historie078.Spanne> = emptyMap(),
        gattung: Bewertungsmodelle.Gattung = Bewertungsmodelle.Gattung.NORMAL, aktien: Double = 100.0, ausschuettung: Double = 0.0,
        dividendenWachstumSeite: Double? = null, branche: String = "",
    ) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = kurs, kgv = kgv, verlust = false, jahre = jahre, aktien = aktien, kasse = null, schulden = null, ekRendite = null,
        buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = ausschuettung, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 5.0,
        anleihezins = null, lynch = null, branche = branche, historie = historie, dividendenWachstumSeite = dividendenWachstumSeite,
    )

    // Band that covers this many years from day 0 on
    private fun band(median: Double, jahre: Int, n: Int = 4 * jahre) =
        Historie078.Spanne(median * 0.7, median * 1.3, median, median, n, 0L, (jahre * 365.25).toLong(), median * 0.5, median * 2.0)

    // ---------------------------------------------------------------- A17: known since the first filing

    @Test fun eineStichtagsReiheIstBekanntSeitDerErstenEinreichungNichtSeitDerLetzten() {
        // Apple, fiscal year 2010: first reported in 2010, repeated in 2012 as comparative value. The value from the newest report applies, it is known since 2010.
        val json = """{"units":{"USD/shares":[
            {"end":"2010-09-25","start":"2009-09-27","val":15.15,"filed":"2010-10-27","form":"10-K","fp":"FY","accn":"a"},
            {"end":"2010-09-25","start":"2009-09-27","val":15.2,"filed":"2012-10-31","form":"10-K","fp":"FY","accn":"b"}]}}"""
        val f = Historie078.faktenLesen(json, "USD/shares")
        assertEquals(1, f.size)
        assertEquals(15.2, f[0].wert, 1e-9)
        assertEquals(Historie078.datum("2012-10-31")!!, f[0].eingereicht)
        assertEquals(Historie078.datum("2010-10-27")!!, f[0].erst)
        val bekannt = Historie078.bekanntJeTag(listOf(Historie078.TtmPunkt(f[0].ende, f[0].wert, f[0])))
        assertEquals(Historie078.datum("2010-10-27")!!, bekannt[f[0].ende])
        // With the date of the first filing the basis applies in the following week; with that of the last there would be no point before 2012
        val b = Historie078.Basis(f[0].ende, f[0].wert, null, null, null, null, null, null, bekannt[f[0].ende])
        assertNotNull(Historie078.basisZum(listOf(b), Historie078.datum("2011-03-01")!!))
        assertNull(Historie078.basisZum(listOf(Historie078.Basis(f[0].ende, f[0].wert, null, null, null, null, null, null, f[0].eingereicht)), Historie078.datum("2011-03-01")!!))
    }

    @Test fun splitAngepasstBehaeltDieErsteEinreichung() {
        val f = Historie078.Fakt(0L, 100L, 8.0, 500L, "10-K", "FY", "a", 300L)
        val splits = listOf(Splits.Split(400L * tag, 4.0, 1.0))
        val g = Historie078.splitAngepasst(listOf(f), splits, true)
        assertEquals(300L, g[0].erst)
    }

    // ---------------------------------------------------------------- SAP: history models need six years

    @Test fun einBandAusDreiJahrenZaehltNichtInDerSpanne() {
        val kurz = ein(historie = mapOf(Historie078.Art.KGV to band(58.2, 3, 4)))
        val r = Bewertungsmodelle.kgvHistorie(kurz)
        assertEquals(58.2 * 5.0, r.wertJeAktie!!, 1e-9)
        val jahre = r.annahmen.first { it.art == Bewertungsmodelle.Art.JAHRE }.wert
        assertEquals(3.0, jahre, 0.01)
        assertTrue(Bewertungsrouter.historieZuKurz(jahre))
        val stand = Bewertungsmodelle085.alle(kurz)
        assertTrue(Bewertungsmodelle.Modell.KGV_HISTORIE in stand.kurzeHistorie)
        assertTrue(Bewertungsmodelle.Modell.KGV_HISTORIE in Bewertungsmodelle085.ersetzt(stand, Bewertungsmodelle.Gattung.NORMAL))
        // The row stays visible as a secondary value, it is missing from the values of the range
        val basis = Bewertungsmodelle.alle(kurz)
        assertTrue(Bewertungsmodelle085.zaehlendeBasis(basis, stand, Bewertungsmodelle.Gattung.NORMAL).none { it.modell == Bewertungsmodelle.Modell.KGV_HISTORIE })
    }

    @Test fun dieSeiteNenntDieKurzenReihenStattNurKeineDaten() {
        val e = ein(historie = mapOf(Historie078.Art.KGV to band(58.2, 3, 4)))
        val aus = Bewertungsmodelle085.auswerten(e, null, false)
        val stand = ModellStand(ModellLage(e, "USD"), aus.basis, aus.gesamt, null, e.jahre, aus.erweitert)
        val z = kurzeReihen(stand)
        assertEquals(1, z.size)
        assertEquals(3.0, z[0].second, 0.01)
    }

    @Test fun einBandAusZehnJahrenZaehlt() {
        val lang = ein(historie = mapOf(Historie078.Art.KGV to band(20.0, 10)))
        val stand = Bewertungsmodelle085.alle(lang)
        assertFalse(Bewertungsmodelle.Modell.KGV_HISTORIE in stand.kurzeHistorie)
        assertEquals(10.0, Bewertungsmodelle.kgvHistorie(lang).annahmen.first { it.art == Bewertungsmodelle.Art.JAHRE }.wert, 0.01)
    }

    @Test fun diesesKuvBandMitFuenfJahrenZaehltNichtMitSechsSchon() {
        fun kuv(jahre: Int) = ein(historie = mapOf(Historie078.Art.KUV to band(5.0, jahre)), jahre = listOf(Qualitaet.Jahr("2025-12-31", umsatz = 1000.0))).let {
            Bewertungsmodelle.kuvHistorie(it).annahmen.first { a -> a.art == Bewertungsmodelle.Art.JAHRE }.wert
        }
        assertTrue(Bewertungsrouter.historieZuKurz(kuv(5)))
        assertFalse(Bewertungsrouter.historieZuKurz(kuv(6)))
    }

    @Test fun jedesHistorienmodellDesRoutersStehtInDerTabelle() {
        for (n in Bewertungsrouter.HISTORIE_MODELLE) assertTrue(n, n in Bewertungsrouter.NAMEN)
    }

    // ---------------------------------------------------------------- finder vs. page

    @Test fun finderNenntDenMedianDerSeiteWennDieBaenderImSpeicherLiegen() {
        SpannenSpeicher.leeren()
        assertNull(SpannenSpeicher.holen("SAP.DE"))
        val b = FinderScores.Bewertung(null, 0, 0, 12.0, 6, vereinfacht = true)
        FinderBewertungSpeicher.eintraege["SAP.DE"] = System.currentTimeMillis() to b
        // Without bands in memory the simplified entry stays valid
        assertTrue(FinderBewertungSpeicher.vorhanden("SAP.DE"))
        // Once the page has loaded the bands, the finder recalculates with them
        SpannenSpeicher.merken("SAP.DE", mapOf(Historie078.Art.KGV to band(20.0, 10)))
        assertFalse(FinderBewertungSpeicher.vorhanden("SAP.DE"))
        // An entry already calculated with the bands stays
        FinderBewertungSpeicher.eintraege["SAP.DE"] = System.currentTimeMillis() to b.copy(vereinfacht = false)
        assertTrue(FinderBewertungSpeicher.vorhanden("SAP.DE"))
        FinderBewertungSpeicher.eintraege.remove("SAP.DE")
        SpannenSpeicher.leeren()
    }

    @Test fun vereinfachtGiltNurMitModellen() {
        assertFalse(FinderScores.bewertung(null, null, true)?.vereinfacht ?: false)
    }

    // ---------------------------------------------------------------- B19: payout ratio

    @Test fun ausschuettungsquoteUeberDerGrenzeNimmtDenMedianDerAbschluesse() {
        fun j(ende: String, d: Double, n: Double) = Qualitaet.Jahr(ende, dividenden = d, nettogewinn = n)
        // Nestle: source 107, statements 86.9 %, 82 %, 70 %: median 82
        val jahre = listOf(j("2023-12-31", 70.0, 100.0), j("2024-12-31", 82.0, 100.0), j("2025-12-31", 86.9, 100.0))
        assertEquals(82.0, Bewertungsmodelle.ausschuettungStabil(107.3, jahre), 1e-9)
        // Below the limit the ratio of the source stays
        assertEquals(60.0, Bewertungsmodelle.ausschuettungStabil(60.0, jahre), 1e-9)
        // Statements above the limit too: the ratio of the source
        val hoch = listOf(j("2024-12-31", 95.0, 100.0), j("2025-12-31", 99.0, 100.0))
        assertEquals(107.3, Bewertungsmodelle.ausschuettungStabil(107.3, hoch), 1e-9)
        // Only one statement: too few
        assertEquals(107.3, Bewertungsmodelle.ausschuettungStabil(107.3, jahre.takeLast(1)), 1e-9)
    }

    // ---------------------------------------------------------------- B11: P/TBV with quarterly value

    @Test fun ptbvNimmtDenTangibleBookValueDesJuengstenQuartals() {
        val j = Qualitaet.Jahr(
            "2025-12-31", sachBuchwert = 44.1, sachBuchwertQuartal = 41.6, nettogewinnStamm = 10.6, nettogewinn = 10.6,
            bilanzsumme = 900.0, verbindlichkeiten = 800.0,
        )
        // Market value 4 times 41.6 equals 166.4: price 1.664 times 100 shares
        val k = Bewertungsmodelle090.bankKennzahlen(ein(jahre = listOf(j), kurs = 1.664, gattung = Bewertungsmodelle.Gattung.BANK, branche = "Insurance - Diversified"))!!
        assertEquals(4.0, k.ptbv!!, 1e-6)
        assertEquals(10.6 / 41.6 * 100.0, k.rotce!!, 1e-6)
    }

    @Test fun derQuartalswertKommtAusDerTimeseries() {
        val text = """{"timeseries":{"result":[
            {"meta":{"type":["annualTangibleBookValue"]},"annualTangibleBookValue":[{"asOfDate":"2025-12-31","reportedValue":{"raw":44.1}}]},
            {"meta":{"type":["quarterlyTangibleBookValue"]},"quarterlyTangibleBookValue":[
              {"asOfDate":"2026-06-30","reportedValue":{"raw":42.0}},{"asOfDate":"2026-09-30","reportedValue":{"raw":41.6}}]}]}}"""
        val j = Qualitaet.lesen(text)
        assertEquals(1, j.size)
        assertEquals(44.1, j[0].sachBuchwert!!, 1e-9)
        assertEquals(41.6, j[0].sachBuchwertQuartal!!, 1e-9)
        assertEquals("2026-09-30", j[0].sachBuchwertQuartalAm)
        assertTrue("quarterlyTangibleBookValue" in Qualitaet.FELDER)
    }


    // ---------------------------------------------------------------- A27: Altman Z with the latest quarter

    private fun reihe(typ: String, datum: String, wert: Double) =
        """{"meta":{"type":["$typ"]},"$typ":[{"asOfDate":"$datum","reportedValue":{"raw":$wert}}]}"""

    @Test fun altmanRechnetMitDerBilanzDesJuengstenQuartals() {
        val jahr = listOf(
            "annualTotalAssets" to 100.0, "annualTotalLiabilitiesNetMinorityInterest" to 60.0, "annualCurrentAssets" to 40.0, "annualCurrentLiabilities" to 20.0,
            "annualRetainedEarnings" to 30.0, "annualEBIT" to 10.0, "annualTotalRevenue" to 80.0,
        ).map { (t, w) -> reihe(t, "2025-12-31", w) }
        val quartal = listOf(
            "quarterlyTotalAssets" to 200.0, "quarterlyTotalLiabilitiesNetMinorityInterest" to 100.0, "quarterlyCurrentAssets" to 80.0, "quarterlyCurrentLiabilities" to 40.0,
            "quarterlyRetainedEarnings" to 70.0, "trailingEBIT" to 30.0, "trailingTotalRevenue" to 160.0,
        ).map { (t, w) -> reihe(t, "2026-09-30", w) }
        val text = """{"timeseries":{"result":[""" + (jahr + quartal).joinToString(",") + "]}}"
        val j = Qualitaet.lesen(text)
        assertEquals(1, j.size)
        assertEquals("2026-09-30", j[0].quartal!!.ende)
        // With the quarter: 1.2 times 40/200 plus 1.4 times 70/200 plus 3.3 times 30/200 plus 0.6 times 150/100 plus 160/200 equals 2.925
        val z = Qualitaet.altman(j[0], 150.0)!!
        assertEquals(0.24 + 0.49 + 0.495 + 0.9 + 0.8, z.z, 1e-9)
        // Without the quarter: the figures of the fiscal year
        val alt = Qualitaet.altman(j[0].copy(quartal = null), 150.0)!!
        assertEquals(1.2 * 20.0 / 100.0 + 1.4 * 30.0 / 100.0 + 3.3 * 10.0 / 100.0 + 0.6 * 150.0 / 60.0 + 80.0 / 100.0, alt.z, 1e-9)
        // If an item of the quarter is missing, it does not apply
        val ohneRe = Qualitaet.lesen("""{"timeseries":{"result":[""" + (jahr + quartal.filterNot { it.contains("RetainedEarnings") }).joinToString(",") + "]}}")
        assertNull(ohneRe[0].quartal)
    }

    // ---------------------------------------------------------------- B29: interest rate Japan

    @Test fun diePendeRenditeDesFinanzministeriumsIstDerLetzteWertDerZehnjaehrigen() {
        val csv = "Interest Rate (December 2026),,,,,,,,,,,,,,,(Unit : %)\nDate,1Y,2Y,3Y,4Y,5Y,6Y,7Y,8Y,9Y,10Y,15Y,20Y,25Y,30Y,40Y\n" +
            "2026/12/1,1.678,1.81,1.871,2.012,2.117,2.2,2.311,2.446,2.581,2.724,3.3,3.625,3.935,3.937,4.035\n" +
            "2026/12/2,1.7,1.82,1.88,2.02,2.13,2.21,2.32,2.45,2.59,2.73,3.31,3.63,3.94,3.94,4.04\n,,,,,,,,,,,,,,,\n" +
            "\"  If you cannot download the latest csv data, please clear the cache.\",,,,,,,,,,,,,,,\n"
        val r = LaenderMarkt.mofLesen(csv)!!
        assertEquals(2.73, r.wert, 1e-9)
        assertEquals(java.time.YearMonth.of(2026, 12), r.monat)
        assertNull(LaenderMarkt.mofLesen("kein Inhalt"))
        // Shortened and read again: the same value
        assertEquals(2.73, LaenderMarkt.mofLesen(LaenderMarkt.mofKuerzen(csv)!!)!!.wert, 1e-9)
    }

    @Test fun dieAmtlicheQuelleStehtMitIhrerHerkunftDa() {
        val amt = Kapitalkosten.sichererZins("JPY", Kapitalkosten.Zinsen(null, null, 2.73, 0.5, landAmtlich = true))
        assertEquals(Kapitalkosten.ZinsQuelle.LAND_AMT, amt.quelle)
        val oecd = Kapitalkosten.sichererZins("JPY", Kapitalkosten.Zinsen(null, null, 2.8, 0.5))
        assertEquals(Kapitalkosten.ZinsQuelle.LAND_RENDITE, oecd.quelle)
        // Without any source (franc) the fallback, marked as deposit rate
        assertEquals(Kapitalkosten.ZinsQuelle.EINSTELLUNG, Kapitalkosten.sichererZins("CHF", Kapitalkosten.Zinsen(null, null, null, 0.5)).quelle)
    }

    // ---------------------------------------------------------------- Ohlson in dollars

    @Test fun ohlsonZeigtFuerGesundeGrosskonzerneEineKleineWahrscheinlichkeit() {
        fun jahr(ende: String, ni: Double) = Qualitaet.Jahr(
            ende, nettogewinn = ni, bilanzsumme = 80e9, verbindlichkeiten = 36e9, umlaufvermoegen = 30e9, kurzfristSchulden = 17e9,
            cashflow = 9e9, betriebskapital = 13e9,
        )
        val sap = Bewertungsmodelle085.ohlsonOScore(listOf(jahr("2024-12-31", 3e9), jahr("2025-12-31", 8e9)), 1.0)!!
        assertTrue("P=" + sap.wahrscheinlichkeit, sap.wahrscheinlichkeit < 0.01)
        assertEquals(Bewertungsmodelle085.OhlsonZone.SICHER, sap.zone)
        // SIZE: 80 bn dollars divided by index 700
        val ohneSize = sap.oScore + 0.407 * Math.log(80e9 / 700.0)
        assertEquals(-1.32 + 6.03 * 0.45 - 1.43 * (13.0 / 80.0) + 0.0757 * (17.0 / 30.0) - 2.37 * (8.0 / 80.0) - 1.83 * (9.0 / 36.0) - 0.521 * ((8.0 - 3.0) / 11.0), ohneSize, 1e-9)
    }

    // ---------------------------------------------------------------- A26: one dividend growth rate

    @Test fun dasDividendenwachstumDerSeiteGehtVorDerRechnungAusDenAbschluessen() {
        val jahre = listOf(100.0, 150.0, 300.0).mapIndexed { i, d -> Qualitaet.Jahr("${2023 + i}-12-31", dividenden = d) }
        val ohne = Bewertungsmodelle085.dividendenWachstum(ein(jahre = jahre))
        assertNotNull(ohne)
        assertEquals(5.0, Bewertungsmodelle085.dividendenWachstum(ein(jahre = jahre, dividendenWachstumSeite = 5.0))!!, 1e-9)
    }

    // ---------------------------------------------------------------- K10: one P/E per page

    private fun quote(np: Double, w: String = "USD") = Quote("AAPL", price = np, nativePrice = np, nativeCurrency = w, peRatio = 37.72)

    @Test fun dasKgvDerSeiteIstKursDurchGewinnJeAktieDesProfils() {
        val p = MarketApi.Profile(eps = 8.98, financialCurrency = "USD", trailingPe = 37.72)
        assertEquals(332.67 / 8.98, seitenKgv(p, quote(332.67))!!, 1e-9)
        // Price and earnings in different currencies: the P/E of the source (profile before price fetch)
        assertEquals(37.72, seitenKgv(p.copy(financialCurrency = "EUR"), quote(332.67))!!, 1e-9)
        // Without earnings: the P/E of the source
        assertEquals(37.72, seitenKgv(MarketApi.Profile(trailingPe = 37.72), quote(332.67))!!, 1e-9)
        assertNull(seitenKgv(null, Quote("X")))
    }

    // ---------------------------------------------------------------- A16: base year

    private fun profilMitGewinnen(vararg g: Double) = MarketApi.Profile(
        eps = 5.0, trailingPe = 30.0, yearly = g.mapIndexed { i, e -> MarketApi.FinPeriod("${2023 + i}", 0L, 100.0, e) },
    )

    @Test fun ausEinemSchwachenStartjahrWirdEinBasisjahrHinweis() {
        // Salesforce: 0.2 bn to 7.5 bn in three years; the other years themselves grow at 35 %, the Lynch type sees no base effect in that, the note does
        val crm = bewertungslage(profilMitGewinnen(0.2, 4.1, 6.2, 7.5), Quote("CRM", nativePrice = 150.0), null)!!
        assertEquals("2023", crm.basisJahr)
        assertFalse(LynchTyp.basiseffekt(listOf(0.2, 4.1, 6.2, 7.5)))
        assertTrue(LynchTyp.startjahrSchwach(listOf(0.2, 4.1, 6.2, 7.5)))
        val stetig = bewertungslage(profilMitGewinnen(5.0, 5.5, 6.0, 6.6), Quote("X", nativePrice = 150.0), null)!!
        assertNull(stetig.basisJahr)
    }

    // ---------------------------------------------------------------- B23: trading venue

    @Test fun diesesKuerzelBekommtDenNamenDerBoerse() {
        assertEquals("SIX Swiss Exchange", Handelsplatz.anzeige("Swiss"))
        assertEquals("Xetra", Handelsplatz.anzeige("XETRA"))
        assertEquals("Nasdaq", Handelsplatz.anzeige("NasdaqGS"))
        assertEquals("Irgendeine Boerse", Handelsplatz.anzeige("Irgendeine Boerse"))
    }

    // ---------------------------------------------------------------- Texts

    @Test fun dieNeuenTexteHabenBeideSprachen() {
        assertEquals(Fassung090Befunde2Texte.schluessel(true), Fassung090Befunde2Texte.schluessel(false))
        assertTrue(Fassung090Befunde2Texte.text(true, "rd.basisjahr", "2023").contains("2023"))
        assertTrue(Fassung090Befunde2Texte.text(false, "z.basisjahr", "2023").contains("2023"))
    }
}
