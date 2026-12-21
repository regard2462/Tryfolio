package app.tryfolio.engine

import app.tryfolio.engine.Historie078.Fakt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.90, sixth round: one tax rate for after-tax interest in the Yahoo path and SEC series, memory use of the SEC fetch (see FaktenFilterTest).
// All numbers and companies are made up.
class Fassung090Befunde6Test {
    private fun tag(iso: String) = Historie078.datum(iso)!!

    // ---------------------------------------------------------------- tax rate

    @Test fun effektiverSatzIstSteuerDurchVorsteuerergebnisBegrenztAufNullBisVierzigProzent() {
        assertEquals(0.20, Bewertungsmodelle085.effektiverSteuersatz(steuer = 20.0, vorSteuern = 100.0), 1e-12)
        // above 40 percent: capped
        assertEquals(0.40, Bewertungsmodelle085.effektiverSteuersatz(steuer = 70.0, vorSteuern = 100.0), 1e-12)
        // Tax benefit: not below zero
        assertEquals(0.0, Bewertungsmodelle085.effektiverSteuersatz(steuer = -5.0, vorSteuern = 100.0), 1e-12)
        // without positive pretax income or without data: 25 percent
        assertEquals(0.25, Bewertungsmodelle085.effektiverSteuersatz(steuer = 5.0, vorSteuern = -10.0), 1e-12)
        assertEquals(0.25, Bewertungsmodelle085.effektiverSteuersatz(), 1e-12)
        assertEquals(0.25, Bewertungsmodelle085.effektiverSteuersatz(steuer = Double.NaN, vorSteuern = 100.0), 1e-12)
        // an already computed rate (Yahoo) applies as is, also capped
        assertEquals(0.18, Bewertungsmodelle085.effektiverSteuersatz(satz = 0.18), 1e-12)
        assertEquals(0.40, Bewertungsmodelle085.effektiverSteuersatz(satz = 0.47), 1e-12)
    }

    @Test fun secUndYahooRechnenDieZinsenMitDemselbenSatzZurueck() {
        val satz = 0.30
        val b = Historie078.Basis(tag("2025-12-31"), 5.0, 1000.0, 200.0, 150.0, 10.0, 0.0, 0.0, null, 500.0, fcf = 100.0, zins = 20.0, steuersatz = satz)
        val sec = Bewertungsmodelle085.secFcf(b, false)!!
        val jahr = Qualitaet.Jahr("2025-12-31", freierCashflow = 100.0, zinsaufwand = 20.0, steuersatz = satz)
        val yahoo = Bewertungsmodelle085.fcfVorZinsen(jahr, false)!!
        assertEquals(114.0, sec, 1e-9)
        assertEquals(sec, yahoo, 1e-9)
        // both without a rate: 25 percent
        val ohne = Bewertungsmodelle085.secFcf(Historie078.Basis(tag("2025-12-31"), 5.0, 1000.0, 200.0, 150.0, 10.0, 0.0, 0.0, null, 500.0, fcf = 100.0, zins = 20.0), false)!!
        assertEquals(115.0, ohne, 1e-9)
        assertEquals(115.0, Bewertungsmodelle085.fcfVorZinsen(Qualitaet.Jahr("2025-12-31", freierCashflow = 100.0, zinsaufwand = 20.0), false)!!, 1e-9)
        // a rate above 40 percent is capped at 40 percent on both paths
        val hoch = Historie078.Basis(tag("2025-12-31"), 5.0, 1000.0, 200.0, 150.0, 10.0, 0.0, 0.0, null, 500.0, fcf = 100.0, zins = 20.0, steuersatz = 0.47)
        assertEquals(112.0, Bewertungsmodelle085.secFcf(hoch, false)!!, 1e-9)
        assertEquals(112.0, Bewertungsmodelle085.fcfVorZinsen(Qualitaet.Jahr("2025-12-31", freierCashflow = 100.0, zinsaufwand = 20.0, steuersatz = 0.47), false)!!, 1e-9)
    }

    private fun fy(j: Int, v: Double) = Fakt(tag("$j-01-01"), tag("$j-12-31"), v, tag("${j + 1}-02-20"), "10-K", "FY", "A$j")

    private fun lesen(steuer: Double, vor: Double): suspend (String, String, String?) -> List<Fakt> = { ns, begriff, _ ->
        if (ns != "us-gaap") emptyList() else when (begriff) {
            "EarningsPerShareDiluted" -> (2020..2025).map { fy(it, 6.0) }
            "Revenues" -> (2020..2025).map { fy(it, 330.0) }
            "OperatingIncomeLoss" -> (2020..2025).map { fy(it, 50.0) }
            "IncomeLossFromContinuingOperationsBeforeIncomeTaxesExtraordinaryItemsNoncontrollingInterest" -> (2020..2025).map { fy(it, vor) }
            "IncomeTaxExpenseBenefit" -> (2020..2025).map { fy(it, steuer) }
            "InterestExpense" -> (2020..2025).map { fy(it, 10.0) }
            "NetCashProvidedByUsedInOperatingActivities" -> (2020..2025).map { fy(it, 80.0) }
            "PaymentsToAcquirePropertyPlantAndEquipment" -> (2020..2025).map { fy(it, 30.0) }
            else -> emptyList()
        }
    }

    @Test fun dieSecReiheTraegtDenEffektivenSatzJeStichtag() {
        val e = runBlocking { Historie078.secAufbauen(lesen(12.0, 40.0), emptyList()) }!!
        assertEquals(0.30, e.basen.last().steuersatz!!, 1e-9)
        // Interest 10 times 0.7 back: 80 minus 30 plus 7
        assertEquals(57.0, Bewertungsmodelle085.secFcf(e.basen.last(), false)!!, 1e-9)
    }

    @Test fun ohneSteuerangabeOderBeiVerlustBleibtDerSatzLeerUndEsGelten25Prozent() {
        val verlust = runBlocking { Historie078.secAufbauen(lesen(2.0, -40.0), emptyList()) }!!
        assertNull(verlust.basen.last().steuersatz)
        assertEquals(10.0 * 0.75 + 50.0, Bewertungsmodelle085.secFcf(verlust.basen.last(), false)!!, 1e-9)
        val ohne = runBlocking {
            Historie078.secAufbauen({ ns, b, einheit -> if (b == "IncomeTaxExpenseBenefit") emptyList() else lesen(12.0, 40.0)(ns, b, einheit) }, emptyList())
        }!!
        assertNull(ohne.basen.last().steuersatz)
        assertTrue(Bewertungsmodelle085.secFcf(ohne.basen.last(), false)!! > 0.0)
    }

    // ---------------------------------------------------------------- extract from the companyfacts

    private fun eintrag(ende: String, wert: String, form: String = "10-K", start: String? = null) =
        "{" + (if (start != null) "\"start\":\"$start\"," else "") + "\"end\":\"$ende\",\"val\":$wert,\"accn\":\"0000320193-25-000079\",\"fy\":2025,\"fp\":\"FY\",\"form\":\"$form\",\"filed\":\"2025-10-31\"}"

    private fun konzept(label: String, einheit: String, vararg e: String) =
        "{\"label\":\"$label\",\"description\":\"Text mit } und ] und \\\"Anfuehrung\\\" darin\",\"units\":{\"$einheit\":[" + e.joinToString(",") + "]}}"

    private val datei = "{\"cik\":320193,\"entityName\":\"Beispiel \\\"facts\\\" {Inc}\",\"facts\":{" +
        "\"dei\":{\"EntityCommonStockSharesOutstanding\":" + konzept("Aktien", "shares", eintrag("2025-10-17", "1000")) + "}," +
        "\"us-gaap\":{" +
        "\"Unwichtig\":" + konzept("Unwichtig", "USD", eintrag("2025-09-27", "5", start = "2024-09-29")) + "," +
        "\"Revenues\":" + konzept("Umsatz", "USD", eintrag("2025-09-27", "400000", start = "2024-09-29")) + "," +
        "\"NetIncomeLoss\":" + konzept("Gewinn", "USD", eintrag("2025-09-27", "100000", start = "2024-09-29")) + "," +
        "\"StockholdersEquity\":" + konzept("Eigenkapital", "USD", eintrag("2025-09-27", "70000")) + "," +
        "\"AuchUnwichtig\":" + konzept("Anderes", "USD", eintrag("2025-09-27", "7")) +
        "},\"ifrs-full\":{}}}"

    @Test fun derAuszugEnthaeltNurDieGenanntenBegriffeUndBleibtLesbar() {
        val a = FaktenFilter.filtern(datei, setOf("Revenues", "NetIncomeLoss", "StockholdersEquity", "EntityCommonStockSharesOutstanding"))!!
        assertTrue("Revenues" in a && "NetIncomeLoss" in a && "StockholdersEquity" in a && "EntityCommonStockSharesOutstanding" in a)
        assertTrue("Unwichtig" !in a && "AuchUnwichtig" !in a)
        // Namespaces stay, even without a concept
        assertTrue("\"ifrs-full\":{}" in a)
        assertTrue(a.length < datei.length)
    }

    @Test fun derSecRueckfallRechnetMitDemAuszugWieMitDerGanzenDatei() {
        val a = FaktenFilter.filtern(datei, app.tryfolio.market.SecRueckfall.BEGRIFFE)!!
        val voll = app.tryfolio.market.SecRueckfall.fakten(datei)!!
        val teil = app.tryfolio.market.SecRueckfall.fakten(a)!!
        assertEquals(voll.umsatz, teil.umsatz)
        assertEquals(voll.nettoergebnis, teil.nettoergebnis)
        assertEquals(voll.eigenkapital, teil.eigenkapital)
        assertEquals(voll.aktien, teil.aktien)
        assertEquals(400000.0, teil.umsatz!!, 1e-9)
        assertEquals(1000.0, teil.aktien!!, 1e-9)
    }

    @Test fun kapitalverwendungUndAbweichungLesenDenAuszugGleich() {
        val a = FaktenFilter.filtern(datei, Kapitalverwendung.BEGRIFFE + QuellenAbweichung.BEGRIFFE + VerwaesserungText.BEGRIFFE)!!
        assertEquals(QuellenAbweichung.secLesen(datei).map { it.feld to it.wert }, QuellenAbweichung.secLesen(a).map { it.feld to it.wert })
        assertTrue(QuellenAbweichung.secLesen(a).isNotEmpty())
        assertEquals(Kapitalverwendung.lesenMitStandard(datei)?.punkte?.keys, Kapitalverwendung.lesenMitStandard(a)?.punkte?.keys)
    }

    @Test fun unlesbareDateienGebenNull() {
        assertNull(FaktenFilter.filtern("", setOf("Revenues")))
        assertNull(FaktenFilter.filtern("{\"cik\":1}", setOf("Revenues")))
        assertNull(FaktenFilter.filtern("{\"facts\":{\"us-gaap\":{\"Revenues\":{\"units\":{", setOf("Revenues")))
        assertNull(FaktenFilter.filtern("<html>Request Rate Threshold Exceeded</html>", setOf("Revenues")))
    }

    @Test fun diesesVierLeserBrauchenKeinenBegriffMehr() {
        // Every concept that a reader queries is in the extract (otherwise it would be silently missing)
        val alle = app.tryfolio.market.FirmaFakten.BEGRIFFE
        for (b in Kapitalverwendung.ALLE) assertTrue(b, b in alle)
        for (f in QuellenAbweichung.FELDER) for (b in f.begriffe) assertTrue(b, b in alle)
        for (b in listOf("CommonStockSharesAuthorized", "CommonStockSharesOutstanding", "EntityCommonStockSharesOutstanding", "GrossProfit", "OperatingIncomeLoss")) assertTrue(b, b in alle)
    }

    // ---------------------------------------------------------------- annual index of the House of Representatives (memory peak from Regex.findAll)

    private fun mitglied(i: Int, typ: String, doc: String) =
        "<Member>\n  <Prefix>Hon.</Prefix>\n  <Last>Muster$i</Last>\n  <First>Anna &amp; Co $i</First>\n  <FilingType>$typ</FilingType>\n" +
            "  <StateDst>CA${i % 50}</StateDst>\n  <Year>2026</Year>\n  <FilingDate>${1 + i % 12}/${1 + i % 28}/2026</FilingDate>\n  <DocID>$doc</DocID>\n</Member>\n"

    private fun verzeichnisAlt(xml: String): List<app.tryfolio.market.Kongress.Meldung> =
        Regex("<Member>(.*?)</Member>", RegexOption.DOT_MATCHES_ALL).findAll(xml).mapNotNull { m ->
            val b = m.groupValues[1]
            fun feld(n: String) = Regex("<$n>(.*?)</$n>", RegexOption.DOT_MATCHES_ALL).find(b)?.groupValues?.get(1)?.trim().orEmpty()
            if (feld("FilingType") != "P") return@mapNotNull null
            val doc = feld("DocID").takeIf { Regex("^\\d{5,12}$").matches(it) } ?: return@mapNotNull null
            app.tryfolio.market.Kongress.Meldung(doc, feld("Last"), feld("First").replace("&amp;", "&"), feld("Prefix"), feld("StateDst"), 0L, feld("Year").toIntOrNull() ?: 0)
        }.toList()

    @Test fun dasVerzeichnisLiestDieselbenMitgliederWieMitDemMuster() {
        val xml = "<?xml version=\"1.0\"?><FinancialDisclosure>" +
            (1..900).joinToString("") { i -> mitglied(i, if (i % 3 == 0) "A" else "P", if (i % 7 == 0) "x$i" else (20030000 + i).toString()) } + "</FinancialDisclosure>"
        val neu = app.tryfolio.market.Kongress.verzeichnis(xml)
        val alt = verzeichnisAlt(xml)
        assertEquals(alt.map { it.docId }.toSet(), neu.map { it.docId }.toSet())
        assertEquals(alt.size, neu.size)
        assertTrue(neu.isNotEmpty())
        assertEquals("Anna & Co 1", neu.first { it.docId == "20030001" }.vorname)
        assertEquals("CA1", neu.first { it.docId == "20030001" }.wahlkreis)
        // newest first
        assertEquals(neu.map { it.datum }.sortedDescending(), neu.map { it.datum })
    }

    @Test fun einAbgeschnittenesVerzeichnisLiefertDieVollstaendigenEintraege() {
        val ganz = mitglied(1, "P", "20030001") + mitglied(2, "P", "20030002")
        val xml = ganz + "<Member><FilingType>P</FilingType><DocID>20030003</DocID>"
        assertEquals(2, app.tryfolio.market.Kongress.verzeichnis(xml).size)
        assertEquals(0, app.tryfolio.market.Kongress.verzeichnis("").size)
    }

    // ---------------------------------------------------------------- price series of the SEC histories (Exxon: EV/EBIT as secondary value)

    private fun secEingabe(ab: Int) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 20.0, verlust = false, jahre = emptyList(), aktien = 10.0, kasse = 0.0, schulden = 0.0, ekRendite = null,
        buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 4.0, anleihezins = null, lynch = null,
        kursHistorie = (ab..2026).flatMap { y -> listOf(3, 6, 9, 12).map { m -> app.tryfolio.data.Candle(Historie078.tagZuMs(tag("$y-%02d-28".format(m))), 100.0, 100.0, 100.0, 100.0) } },
        ebitdaBasen = (2009..2025).flatMap { y -> listOf("03-31", "06-30", "09-30", "12-31").map { md ->
            Historie078.Basis(tag("$y-$md"), 5.0, 1000.0, 200.0, 150.0, 10.0, 0.0, 0.0, null, 500.0, ebit = 50.0, fcf = 100.0, ffo = 200.0)
        } },
        ebitdaBasenSec = true,
    )

    @Test fun mitDerGanzenKursreiheReichtDieSecHistorieSoWeitWieDieSecDaten() {
        val kurz = Bewertungsmodelle.secHistorie(secEingabe(2021), true, { it.ebit }, Bewertungsmodelle.EV_EBIT_OBERGRENZE)!!
        val lang = Bewertungsmodelle.secHistorie(secEingabe(2008), true, { it.ebit }, Bewertungsmodelle.EV_EBIT_OBERGRENZE)!!
        // Prices only since 2021: just under five years, does not count (under six); with the whole series the whole history since 2009
        assertTrue(kurz.jahre < 6.0)
        assertTrue(Bewertungsmodelle.EV_EBIT_OBERGRENZE > 0.0)
        assertTrue(lang.jahre > 16.0)
        assertTrue(Bewertungsrouter.historieZuKurz(kurz.jahre))
        assertTrue(!Bewertungsrouter.historieZuKurz(lang.jahre))
    }
}
