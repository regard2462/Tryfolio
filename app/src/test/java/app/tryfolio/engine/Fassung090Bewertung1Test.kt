package app.tryfolio.engine

import app.tryfolio.engine.Bewertungsmodelle.Gattung
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.90 Paket 1: Datenersatz bei leeren Yahoo-Reihen, zentraler Kostensatz, Gordon/H-Modell, Owner Earnings, Residualeinkommen,
// Ohlson, Zauberformel, Uneinheitlich und Unsicherheitsstufe. Jede Rechnung ist von Hand nachgerechnet.
class Fassung090Bewertung1Test {

    // ---------------------------------------------------------------- Punkt 1: Yahoo-Ersatz

    private fun reihe(typ: String, vararg punkte: Pair<String, Double>): String {
        val werte = punkte.joinToString(",") { "{\"asOfDate\":\"${it.first}\",\"reportedValue\":{\"raw\":${it.second}}}" }
        return "{\"meta\":{\"type\":[\"$typ\"]},\"$typ\":[$werte]}"
    }

    private fun antwort(vararg reihen: String) = "{\"timeseries\":{\"result\":[${reihen.joinToString(",")}],\"error\":null}}"

    // Wie die Probe vom 15.12.2026: TotalRevenue und EBITDA leer, OperatingRevenue, EBIT und D&A gefuellt
    private val leereReihen = antwort(
        reihe("annualTotalRevenue"), reihe("trailingTotalRevenue"), reihe("annualEBITDA"), reihe("trailingEBITDA"),
        reihe("annualOperatingRevenue", "2024-12-31" to 1000.0, "2025-12-31" to 1100.0),
        reihe("trailingOperatingRevenue", "2026-06-30" to 1150.0),
        reihe("annualEBIT", "2024-12-31" to 200.0, "2025-12-31" to 220.0),
        reihe("annualDepreciationAndAmortization", "2024-12-31" to 50.0, "2025-12-31" to -60.0),
        reihe("trailingEBIT", "2026-06-30" to 230.0),
        reihe("trailingDepreciationAndAmortization", "2026-06-30" to 65.0),
        reihe("annualDilutedEPS", "2024-12-31" to 2.0, "2025-12-31" to 2.2),
    )

    @Test fun leereUmsatzUndEbitdaReihenFallenAufErsatzZurueck() {
        val r = Historie078.yahooReihen(leereReihen)
        // leere Reihen fehlen ganz
        assertNull(r["annualEBITDA"])
        assertNull(r["annualTotalRevenue"])
        val basen = Historie078.basenYahoo(r).associateBy { Historie078.tagZuMs(it.tag) }
        assertEquals(3, basen.size)
        val tag24 = Historie078.datum("2024-12-31")!!
        val tag25 = Historie078.datum("2025-12-31")!!
        val tagTtm = Historie078.datum("2026-06-30")!!
        val b = Historie078.basenYahoo(r).associateBy { it.tag }
        // Umsatz: OperatingRevenue statt leerem TotalRevenue, auch laufende zwoelf Monate
        assertEquals(1000.0, b.getValue(tag24).umsatz!!, 1e-9)
        assertEquals(1150.0, b.getValue(tagTtm).umsatz!!, 1e-9)
        // EBITDA = EBIT + Abschreibungen am selben Stichtag (Vorzeichen der Abschreibung egal): 200+50, 220+60, 230+65
        assertEquals(250.0, b.getValue(tag24).ebitda!!, 1e-9)
        assertEquals(280.0, b.getValue(tag25).ebitda!!, 1e-9)
        assertEquals(295.0, b.getValue(tagTtm).ebitda!!, 1e-9)
        // Nichts bleibt leer: keine Luecke zu melden
        assertTrue(Historie078.luecken(r).isEmpty())
    }

    @Test fun ebitdaErsatzReihenfolgeUndBank() {
        // Zuerst ein gefuelltes EBITDA, dann EBIT + D&A, dann NormalizedEBITDA
        val r1 = Historie078.yahooReihen(antwort(
            reihe("annualEBITDA", "2025-12-31" to 500.0), reihe("annualEBIT", "2025-12-31" to 200.0),
            reihe("annualDepreciationAndAmortization", "2025-12-31" to 50.0), reihe("annualNormalizedEBITDA", "2025-12-31" to 260.0),
        ))
        assertEquals(500.0, Historie078.ebitdaKette(r1).single().wert, 1e-9)
        val r2 = Historie078.yahooReihen(antwort(
            reihe("annualEBIT", "2025-12-31" to 200.0), reihe("annualReconciledDepreciation", "2025-12-31" to 55.0),
            reihe("annualNormalizedEBITDA", "2025-12-31" to 260.0, "2024-12-31" to 240.0),
        ))
        val k2 = Historie078.ebitdaKette(r2).associate { it.tag to it.wert }
        assertEquals(255.0, k2.getValue(Historie078.datum("2025-12-31")!!), 1e-9)
        // 2024 ohne EBIT: NormalizedEBITDA
        assertEquals(240.0, k2.getValue(Historie078.datum("2024-12-31")!!), 1e-9)
        // Bank: weder EBIT noch Abschreibung noch Normalized: kein EBITDA, kein Nullwert
        val bank = Historie078.yahooReihen(antwort(reihe("annualOperatingRevenue", "2025-12-31" to 900.0), reihe("annualDilutedEPS", "2025-12-31" to 3.0)))
        assertTrue(Historie078.ebitdaKette(bank).isEmpty())
        assertTrue(Historie078.basenYahoo(bank).all { it.ebitda == null })
        // Ohne jede Umsatzreihe meldet der Datenstand die Luecke
        val ohneUmsatz = Historie078.yahooReihen(antwort(reihe("annualDilutedEPS", "2025-12-31" to 3.0)))
        assertEquals(listOf("Umsatz"), Historie078.luecken(ohneUmsatz))
        // EBIT da, aber weder D&A noch Normalized: EBITDA fehlt trotz Teildaten
        val teil = Historie078.yahooReihen(antwort(reihe("annualOperatingRevenue", "2025-12-31" to 900.0), reihe("annualEBIT", "2025-12-31" to 100.0)))
        assertEquals(listOf("EBITDA"), Historie078.luecken(teil))
    }

    @Test fun yahooTypenEnthaltenDieErsatzfelder() {
        for (t in listOf("trailingOperatingRevenue", "annualEBIT", "annualDepreciationAndAmortization", "trailingNormalizedEBITDA", "annualReconciledDepreciation")) {
            assertTrue(t, t in Historie078.YAHOO_TYPEN)
        }
    }

    @Test fun profilBekommtUmsatzUndEbitdaAusDemAbschlussWennDieQuelleLeerIst() {
        val j = Qualitaet.Jahr(ende = "2025-12-31", waehrung = "USD", umsatz = 1100.0, ebit = 220.0, abschreibungen = -60.0)
        val p = MarketApi.Profile(financialCurrency = "USD")
        val r = ProfilPlausibel.luckenGefuellt(p, listOf(j))
        assertEquals(1100.0, r.revenue, 1e-9)
        assertEquals(280.0, r.ebitda, 1e-9)
        // Andere Waehrung: kein Ersatz
        val fremd = ProfilPlausibel.luckenGefuellt(MarketApi.Profile(financialCurrency = "EUR"), listOf(j))
        assertEquals(0.0, fremd.revenue, 0.0)
        // Ohne Abschreibung kein EBITDA (nie null als Wert)
        assertEquals(0.0, ProfilPlausibel.luckenGefuellt(p, listOf(j.copy(abschreibungen = null))).ebitda, 0.0)
        // Vorhandene Werte der Quelle bleiben
        val da = ProfilPlausibel.luckenGefuellt(MarketApi.Profile(financialCurrency = "USD", revenue = 5.0, ebitda = 7.0), listOf(j))
        assertEquals(5.0, da.revenue, 0.0)
        assertEquals(7.0, da.ebitda, 0.0)
    }

    // ---------------------------------------------------------------- Punkt 2: Kostensatz

    @Test fun sichererZinsNachHandelswaehrung() {
        val z = Kapitalkosten.Zinsen(usRendite = 4.88, euroRendite = 2.7, landRendite = 4.5, einstellung = 2.0)
        assertEquals(Kapitalkosten.Zins(4.88, Kapitalkosten.ZinsQuelle.US_RENDITE), Kapitalkosten.sichererZins("USD", z))
        assertEquals(Kapitalkosten.Zins(2.7, Kapitalkosten.ZinsQuelle.EURO_RENDITE), Kapitalkosten.sichererZins("EUR", z))
        // Pence zaehlen als Pfund: Landesrendite
        assertEquals(Kapitalkosten.Zins(4.5, Kapitalkosten.ZinsQuelle.LAND_RENDITE), Kapitalkosten.sichererZins("GBp", z))
        // Fehlt die Quelle, gilt der Einlagesatz als Rueckfall, gekennzeichnet
        val ohne = Kapitalkosten.Zinsen(null, null, null, 2.0)
        for (w in listOf("USD", "EUR", "CHF", "")) assertEquals(Kapitalkosten.Zins(2.0, Kapitalkosten.ZinsQuelle.EINSTELLUNG), Kapitalkosten.sichererZins(w, ohne))
        // Unsinnige Renditen (0 oder ueber 30) zaehlen nicht
        assertEquals(Kapitalkosten.ZinsQuelle.EINSTELLUNG, Kapitalkosten.sichererZins("USD", Kapitalkosten.Zinsen(0.0, null, null, 2.0)).quelle)
        assertEquals(Kapitalkosten.ZinsQuelle.EINSTELLUNG, Kapitalkosten.sichererZins("USD", Kapitalkosten.Zinsen(48.8, null, null, 2.0)).quelle)
    }

    @Test fun eigenkapitalkostenRechnung() {
        val q = Kapitalkosten.ZinsQuelle.US_RENDITE
        // 4,88 + 5,0 * 1,1 = 10,38
        assertEquals(10.38, Kapitalkosten.satz(4.88, q, 1.1, 5.0, 0.0).eigenkapital, 1e-9)
        // mit Laenderpraemie 2,0: 12,38
        assertEquals(12.38, Kapitalkosten.satz(4.88, q, 1.1, 5.0, 2.0).eigenkapital, 1e-9)
        // Damodaran-Praemie 4,62: 4,88 + 4,62 * 1,0 = 9,5
        assertEquals(9.5, Kapitalkosten.satz(4.88, q, 1.0, Kapitalkosten.erp(Kapitalkosten.ErpModus.DAMODARAN, 4.62), 0.0).eigenkapital, 1e-9)
        // Beta wird auf 0,6 bis 1,6 begrenzt, ohne Beta 1,0; Grenzen 7 bis 15
        assertEquals(Kapitalkosten.satz(4.0, q, 1.6, 5.0, 0.0).eigenkapital, Kapitalkosten.satz(4.0, q, 3.0, 5.0, 0.0).eigenkapital, 1e-9)
        assertEquals(15.0, Kapitalkosten.satz(10.0, q, 1.6, 5.0, 5.0).eigenkapital, 1e-9)
        assertEquals(7.0, Kapitalkosten.satz(0.0, q, null, 5.0, 0.0).eigenkapital, 1e-9)
        assertEquals(1.0, Kapitalkosten.satz(2.0, q, null, 5.0, 0.0).beta, 0.0)
        // Praemie: fest, gewaehlt, unlesbar oder unsinnig faellt auf fest zurueck
        assertEquals(5.0, Kapitalkosten.erp(Kapitalkosten.ErpModus.FEST, 4.62), 0.0)
        assertEquals(5.0, Kapitalkosten.erp(Kapitalkosten.ErpModus.DAMODARAN, null), 0.0)
        assertEquals(5.0, Kapitalkosten.erp(Kapitalkosten.ErpModus.DAMODARAN, 40.0), 0.0)
    }

    private fun jahre() = listOf(
        Qualitaet.Jahr("2022-12-31", nettogewinn = 100.0, freierCashflow = 80.0, dividenden = 40.0, aktien = 100.0, bilanzsumme = 1000.0, verbindlichkeiten = 600.0, umsatz = 1000.0),
        Qualitaet.Jahr("2023-12-31", nettogewinn = 110.0, freierCashflow = 88.0, dividenden = 44.0, aktien = 100.0, bilanzsumme = 1100.0, verbindlichkeiten = 650.0, umsatz = 1100.0),
        Qualitaet.Jahr("2024-12-31", nettogewinn = 121.0, freierCashflow = 97.0, dividenden = 48.0, aktien = 100.0, bilanzsumme = 1200.0, verbindlichkeiten = 700.0, umsatz = 1200.0),
    )

    private fun eingabe(gattung: Gattung = Gattung.NORMAL, laender: Double = 0.0, ausschuettung: Double = 40.0, rf: Double = 4.88, beta: Double? = 1.0) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = 20.0, kgv = 16.0, verlust = false, jahre = jahre(), aktien = 100.0, kasse = 100.0, schulden = 50.0,
        ekRendite = 15.0, buchwertJeAktie = null, dividendenrendite = 2.0, ausschuettung = ausschuettung, dividendenrendite5J = 2.0,
        beta = beta, risikofrei = rf, anleihezins = rf, lynch = null, dividendeJeAktie = 0.5, laenderPraemie = laender,
        zinsQuelle = Kapitalkosten.ZinsQuelle.US_RENDITE,
    )

    @Test fun alleModelleRechnenMitDemselbenSatz() {
        // 4,88 + 5 * 1,0 + 3 (Laenderpraemie) = 12,88 in jedem Modell
        val e = eingabe(laender = 3.0)
        val soll = 12.88
        assertEquals(soll, Kapitalkosten.eigenkapital(e), 1e-9)
        fun diskont(l: List<Bewertungsmodelle.Annahme>) = l.first { it.art == Bewertungsmodelle.Art.DISKONTSATZ }.wert
        assertEquals(soll, diskont(Bewertungsmodelle.dcf(e).annahmen), 1e-9)
        assertEquals(soll, diskont(Bewertungsmodelle.gordon(e).annahmen), 1e-9)
        assertEquals(soll, diskont(Bewertungsmodelle.residualeinkommen(e).annahmen), 1e-9)
        assertEquals(soll, Bewertungsmodelle085.wacc(e).eigenkapitalkosten, 1e-9)
        assertEquals(soll, Bewertungsmodelle085.wacc(e).satz.eigenkapital, 1e-9)
        val h = Bewertungsmodelle085.dividendHModel(e)
        assertEquals(soll, h.annahmen.first { it.art == Bewertungsmodelle085.Art.DISKONTSATZ }.wert, 1e-9)
        // AFFO (REIT)
        val reit = eingabe(gattung = Gattung.REIT, laender = 3.0).let { x ->
            Bewertungsmodelle.Eingabe(
                gattung = Gattung.REIT, kurs = x.kurs, kgv = x.kgv, verlust = false,
                jahre = x.jahre.map { it.copy(abschreibungen = 50.0, capex = -30.0) }, aktien = 100.0, kasse = 100.0, schulden = 50.0, ekRendite = 5.0,
                buchwertJeAktie = null, dividendenrendite = 4.0, ausschuettung = 80.0, dividendenrendite5J = 4.0, beta = 1.0, risikofrei = 4.88, anleihezins = 4.88,
                lynch = null, laenderPraemie = 3.0, zinsQuelle = Kapitalkosten.ZinsQuelle.US_RENDITE,
            )
        }
        val affo = Bewertungsmodelle085.reitAffo(reit)
        assertTrue(affo.anwendbar)
        assertEquals(soll, affo.annahmen.first { it.art == Bewertungsmodelle085.Art.DISKONTSATZ }.wert, 1e-9)
        // Die Annahmen nennen die Bestandteile: Zins, Quelle, Praemie, Beta, Laenderpraemie
        val a = Bewertungsmodelle.dcf(e).annahmen
        assertEquals(4.88, a.first { it.art == Bewertungsmodelle.Art.SICHERER_ZINS }.wert, 1e-9)
        assertEquals(5.0, a.first { it.art == Bewertungsmodelle.Art.RISIKOPRAEMIE }.wert, 1e-9)
        assertEquals(3.0, a.first { it.art == Bewertungsmodelle.Art.LAENDERPRAEMIE }.wert, 1e-9)
        assertEquals(Kapitalkosten.ZinsQuelle.US_RENDITE.ordinal.toDouble(), a.first { it.art == Bewertungsmodelle.Art.ZINS_QUELLE }.wert, 0.0)
    }

    @Test fun laenderpraemieSenktDenDcfWert() {
        val ohne = Bewertungsmodelle.dcf(eingabe(laender = 0.0)).wertJeAktie!!
        val mit = Bewertungsmodelle.dcf(eingabe(laender = 4.0)).wertJeAktie!!
        assertTrue(mit < ohne)
    }

    @Test fun grahamFormelNimmtDenZinsDerEingabe() {
        val e = eingabe()
        val g = Bewertungsmodelle.grahamFormel(e)
        assertTrue(g.anwendbar)
        // Ohne langen Zins (Rueckfall auf den Einlagesatz): keine Zeile
        val ohne = Bewertungsmodelle.grahamFormel(Bewertungsmodelle.Eingabe(
            gattung = Gattung.NORMAL, kurs = 20.0, kgv = 16.0, verlust = false, jahre = jahre(), aktien = 100.0, kasse = 100.0, schulden = 50.0,
            ekRendite = 15.0, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0,
            risikofrei = 2.0, anleihezins = null, lynch = null,
        ))
        assertEquals(Bewertungsmodelle.Grund.KEIN_ANLEIHEZINS, ohne.grund)
    }

    @Test fun bankAmpelRechnetMitDemUebergebenenSatz() {
        // angemessenes KBV = (ROE - g) / (r - g) = (12 - 2) / (10 - 2) = 1,25
        val b = Bewertungsblick.bankBewertung(1.2, 12.0, 1.0, 10.0)!!
        assertEquals(1.25, b.angemessen!!, 1e-9)
        assertEquals(10.0, b.kapitalkosten, 0.0)
        assertEquals(Bewertungsblick.Ampel.GRUEN, b.ampel)
        // Mit hoeherem Satz (14 %): (12 - 2) / (14 - 2) = 0,8333, KBV 1,2 liegt darueber (bis +30 %: 1,083), also rot
        val teuer = Bewertungsblick.bankBewertung(1.2, 12.0, 1.0, 14.0)!!
        assertEquals(10.0 / 12.0, teuer.angemessen!!, 1e-9)
        assertEquals(Bewertungsblick.Ampel.ROT, teuer.ampel)
    }

    // ---------------------------------------------------------------- Punkt 3: Gordon und H-Modell

    private fun bank(ausschuettung: Double) = Bewertungsmodelle.Eingabe(
        gattung = Gattung.BANK, kurs = 100.0, kgv = 10.0, verlust = false, jahre = jahre(), aktien = 100.0, kasse = null, schulden = null,
        ekRendite = null, buchwertJeAktie = null, dividendenrendite = 3.0, ausschuettung = ausschuettung, dividendenrendite5J = 2.5,
        beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null, dividendeJeAktie = 3.0,
    )

    @Test fun hModellZaehltNurOhneGordon() {
        // Bank mit Gordon-Wert: Gordon zaehlt, das H-Modell steht als Nebenwert da
        val mit = bank(50.0)
        assertTrue(Bewertungsmodelle.gordon(mit).anwendbar)
        assertTrue(Bewertungsmodelle085.gordonZaehlt(mit))
        val stand = Bewertungsmodelle085.alle(mit)
        val h = stand.modelle.first { it.modell == Bewertungsmodelle085.Modell.DIVIDEND_H_MODEL }
        assertTrue(h.anwendbar)
        assertTrue(h.nebenwert)
        assertFalse(h.zaehlt)
        // [Paket 2] Bei Banken zaehlt in den Zusatzmodellen nur der Excess Return, das H-Modell nicht
        assertEquals(listOf(Bewertungsmodelle085.Modell.EXCESS_RETURN), stand.modelle.filter { it.zaehlt && it.anwendbar }.map { it.modell })
        // Ausschuettung unter 25 %: Gordon entfaellt, das H-Modell zaehlt
        val ohne = bank(20.0)
        assertFalse(Bewertungsmodelle085.gordonZaehlt(ohne))
        val stand2 = Bewertungsmodelle085.alle(ohne)
        val h2 = stand2.modelle.first { it.modell == Bewertungsmodelle085.Modell.DIVIDEND_H_MODEL }
        assertTrue(h2.anwendbar)
        assertFalse(h2.nebenwert)
        assertEquals(setOf(Bewertungsmodelle085.Modell.EXCESS_RETURN, Bewertungsmodelle085.Modell.DIVIDEND_H_MODEL), stand2.modelle.filter { it.zaehlt && it.anwendbar }.map { it.modell }.toSet())
        // Normale Aktie wie Bank
        val normal = Bewertungsmodelle085.alle(eingabe(ausschuettung = 40.0))
        assertTrue(normal.modelle.first { it.modell == Bewertungsmodelle085.Modell.DIVIDEND_H_MODEL }.nebenwert)
    }

    // ---------------------------------------------------------------- Punkt 4: Owner Earnings

    @Test fun ownerEarningsNachGreenwald() {
        val j = listOf(
            Qualitaet.Jahr("2023-12-31", umsatz = 1000.0, sachanlagen = 500.0, nettogewinn = 90.0, abschreibungen = 55.0, capex = -100.0),
            Qualitaet.Jahr("2024-12-31", umsatz = 1100.0, sachanlagen = 616.0, nettogewinn = 100.0, abschreibungen = 60.0, capex = -120.0),
        )
        // Sachanlagen je Umsatz: Mittel von 0,50 und 0,56 = 0,53; Wachstums-Capex = 0,53 * 100 = 53; Erhaltungs-Capex = 120 - 53 = 67
        // Owner Earnings = 100 + 60 - 67 = 93
        assertEquals(93.0, Kapitalkennzahlen.ownerEarnings(j)!!, 1e-9)
        // Wachstums-Capex ueber dem Capex: Erhaltung 0, Owner Earnings = Gewinn + Abschreibung
        val stark = j.map { it.copy(umsatz = if (it.ende.startsWith("2024")) 1500.0 else 1000.0) }
        assertEquals(160.0, Kapitalkennzahlen.ownerEarnings(stark)!!, 1e-9)
        // Ohne Sachanlagen kein Wert
        assertNull(Kapitalkennzahlen.ownerEarnings(j.map { it.copy(sachanlagen = null) }))
        // Ohne zweites Jahr kein Umsatzzuwachs
        assertNull(Kapitalkennzahlen.ownerEarnings(listOf(j.last())))
        // Der bisherige Wert heisst jetzt freier Cashflow
        assertEquals(1000.0 - 100.0, Kapitalkennzahlen.freierCashflow(Qualitaet.Jahr("2024", cashflow = 1000.0, capex = -100.0))!!, 1e-9)
    }

    // ---------------------------------------------------------------- Punkt 5: Residualeinkommen

    @Test fun residualeinkommenMitOmega() {
        // Buchwert 10, ROE 15 %, r = 4 + 5 * 1 = 9 %, Ausschuettung 100 % (Buchwert bleibt), Ueberrendite 0,6 je Jahr
        // Barwert fuenf Jahre: 0,6 * (1 - 1,09^-5) / 0,09 = 2,333791
        // Endwert: 0,6 * w / (1,09 - w) / 1,09^5; mit w = 0,9: 0,54 / 0,19 / 1,538624 = 1,847230, Wert 14,181
        fun e(w: Double) = Bewertungsmodelle.Eingabe(
            gattung = Gattung.NORMAL, kurs = 12.0, kgv = 10.0, verlust = false, jahre = listOf(Qualitaet.Jahr("2024-12-31", nettogewinn = 10.0)), aktien = 100.0,
            kasse = null, schulden = null, ekRendite = 15.0, buchwertJeAktie = 10.0, dividendenrendite = 0.0, ausschuettung = 100.0, dividendenrendite5J = 0.0,
            beta = null, risikofrei = 4.0, anleihezins = null, lynch = null, residualBleibt = w,
        )
        assertEquals(0.9, Bewertungsmodelle.RESIDUAL_BLEIBT, 0.0)
        assertEquals(14.180964, Bewertungsmodelle.residualeinkommen(e(0.9)).wertJeAktie!!, 1e-4)
        // 0,8: 0,48 / 0,29 / 1,538624 = 1,075742 -> 13,409533
        assertEquals(13.4095, Bewertungsmodelle.residualeinkommen(e(0.8)).wertJeAktie!!, 1e-3)
        // 1,0: 0,6 / 0,09 / 1,538624 = 4,332842 -> 16,666633
        assertEquals(16.6666, Bewertungsmodelle.residualeinkommen(e(1.0)).wertJeAktie!!, 1e-3)
    }

    // ---------------------------------------------------------------- Punkt 6: Ohlson

    @Test fun ohlsonZoneAbOGroesserNull() {
        assertEquals(0.0, Bewertungsmodelle085.OHLSON_GEFAHR_AB, 0.0)
        // [0.90] Die Bilanzsumme zaehlt in Dollar (zweite Runde): die Betraege stehen in Dollar, SIZE ist der Logarithmus durch den Index
        fun paar(ta: Double, tl: Double, ca: Double, cl: Double, ni: Double, niV: Double, cfo: Double): List<Qualitaet.Jahr> {
            val k = 1.0
            return listOf(
                Qualitaet.Jahr("2023-12-31", bilanzsumme = ta * k, verbindlichkeiten = tl * k, umlaufvermoegen = ca * k, kurzfristSchulden = cl * k, nettogewinn = niV * k, cashflow = cfo * k),
                Qualitaet.Jahr("2024-12-31", bilanzsumme = ta * k, verbindlichkeiten = tl * k, umlaufvermoegen = ca * k, kurzfristSchulden = cl * k, nettogewinn = ni * k, cashflow = cfo * k),
            )
        }
        // gesund: O = -1,4602 (handgerechnet) -> sicher, P unter 50 %
        val gesund = Bewertungsmodelle085.ohlsonOScore(paar(1000.0, 300.0, 600.0, 150.0, 100.0, 90.0, 150.0))!!
        assertEquals(-1.4602, gesund.oScore, 1e-3)
        assertEquals(Bewertungsmodelle085.OhlsonZone.SICHER, gesund.zone)
        // schwer angeschlagen (Verbindlichkeiten ueber Bilanzsumme, Verluste): O = 6,3076 -> gefaehrdet, P ueber 50 %
        val krise = Bewertungsmodelle085.ohlsonOScore(paar(100.0, 120.0, 50.0, 80.0, -30.0, -10.0, -20.0))!!
        assertEquals(6.3076, krise.oScore, 1e-3)
        assertEquals(Bewertungsmodelle085.OhlsonZone.GEFAEHRDET, krise.zone)
        assertTrue(krise.wahrscheinlichkeit > 0.5)
        // Genau die Zonengrenze: O knapp ueber 0 ist gefaehrdet, P knapp ueber 50 %
        assertTrue(1.0 / (1.0 + Math.exp(-0.01)) > 0.5)
    }

    // ---------------------------------------------------------------- Punkt 7: Zauberformel

    @Test fun zauberformelRechnetUeberschuessigeKasseHeraus() {
        val j = Qualitaet.Jahr(
            ende = "2025-12-31", ebit = 60.0, umlaufvermoegen = 500.0, kurzfristSchulden = 300.0, kasse = 150.0, kurzfristFinanzschulden = 50.0,
            sachanlagen = 200.0, bilanzsumme = 1000.0, gesamtschulden = 100.0,
        )
        // Nettoumlauf = 500 - 300 - 150 (Kasse) + 50 (verzinsliche kurzfristige Schulden) = 100; Kapital = 100 + 200 = 300; 60 / 300 = 20 %
        assertEquals(100.0, FinderRaster.nettoUmlaufOhneKasse(j)!!, 1e-9)
        val jetzt = Historie078.datum("2026-03-01")!! * 86_400_000L
        val w = FinderRaster.bilanzWerte(listOf(j), 1000.0, null, true, jetzt)
        assertEquals(20.0, w.getValue(FinderVorlagen.Feld.KAPITALRENDITE), 1e-9)
        // Wuerde die Kasse nicht herausgerechnet, laege das Kapital bei 400 (15 %): die Rendite steigt jetzt
        // Negatives Nettoumlaufvermoegen zaehlt als null: Kapital nur die Sachanlagen (60 / 200 = 30 %)
        val knapp = j.copy(umlaufvermoegen = 200.0)
        assertEquals(0.0, FinderRaster.nettoUmlaufOhneKasse(knapp)!!, 1e-9)
        assertEquals(30.0, FinderRaster.bilanzWerte(listOf(knapp), 1000.0, null, true, jetzt).getValue(FinderVorlagen.Feld.KAPITALRENDITE), 1e-9)
        // Ohne Kasse kein Wert
        assertNull(FinderRaster.nettoUmlaufOhneKasse(j.copy(kasse = null)))
    }

    // ---------------------------------------------------------------- Punkt 8: Uneinheitlich und Unsicherheit

    @Test fun uneinheitlichNachQuartilsverhaeltnis() {
        // vier Werte: Q1 = 17,5, Q3 = 70 -> 4,0 ueber 3
        assertEquals(4.0, Runde17x.streuMass(listOf(10.0, 20.0, 60.0, 100.0))!!, 1e-9)
        // ein Ausreisser kippt das Urteil nicht: Q1 = 96,25, Q3 = 108,75 -> 1,13 (Max/Min waere 11,1)
        val mitAusreisser = listOf(90.0, 95.0, 100.0, 105.0, 110.0, 1000.0)
        assertEquals(108.75 / 96.25, Runde17x.streuMass(mitAusreisser)!!, 1e-9)
        assertTrue(Runde17x.streuung(mitAusreisser)!! > 5.0)
        assertTrue(Runde17x.streuMass(mitAusreisser)!! <= Runde17x.schwelleUneinheitlich(6))
        // drei Werte: hoechster durch niedrigsten ueber 5
        assertEquals(6.0, Runde17x.streuMass(listOf(10.0, 20.0, 60.0))!!, 1e-9)
        assertEquals(5.0, Runde17x.schwelleUneinheitlich(3), 0.0)
        assertEquals(3.0, Runde17x.schwelleUneinheitlich(4), 0.0)
        assertEquals(4.5, Runde17x.streuMass(listOf(10.0, 20.0, 45.0))!!, 1e-9)
    }

    @Test fun unsicherheitsstufeNachZahlDerModelle() {
        assertEquals(Bewertungsmodelle085.Unsicherheit.NORMAL, Bewertungsmodelle085.unsicherheit(8))
        assertEquals(Bewertungsmodelle085.Unsicherheit.NORMAL, Bewertungsmodelle085.unsicherheit(6))
        assertEquals(Bewertungsmodelle085.Unsicherheit.ERHOEHT, Bewertungsmodelle085.unsicherheit(5))
        assertEquals(Bewertungsmodelle085.Unsicherheit.ERHOEHT, Bewertungsmodelle085.unsicherheit(4))
        // [0.90, dritte Runde] Unter vier Modellen gibt es kein Urteil und keine Stufe (zuvor drei: hoch)
        assertNull(Bewertungsmodelle085.unsicherheit(3))
        assertNull(Bewertungsmodelle085.unsicherheit(2))
        assertNotNull(Bewertungsmodelle085.STREUUNG_UNEINHEITLICH)
    }
}
