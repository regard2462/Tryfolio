package app.tryfolio.engine

import app.tryfolio.market.Investoren
import app.tryfolio.market.Politik
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Praesident
import app.tryfolio.ui.CopyRouten
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.investorGroups
import app.tryfolio.ui.spreadOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// task B25: copy trading values for Trump and JD Vance against the real asset data,
// and calls and puts as subcategory in investor holdings and portfolio overview.
class Fassung084B25CopytradingTest {

    private fun asset(name: String): String =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText()

    @Test
    fun vanceHoldingsAndRangesMatchRawData() {
        val reg = Politik.parseGovernment(asset("copytrading/regierung.json"))
        assertNotNull(reg)
        val vance = reg!!.personen.first { it.id == "vance" }
        val bestand = vance.bestand
        assertNotNull("JD Vance hat einen Jahresbericht-Bestand", bestand)
        assertEquals(8, bestand!!.positionen.size)

        val mitteSumme = bestand.positionen.sumOf { it.mitte }
        assertEquals(10_132_504.0, mitteSumme, 1.0)
        val anteileSumme = bestand.positionen.sumOf { it.mitte / mitteSumme }
        assertEquals(1.0, anteileSumme, 1e-9)

        val qqq = bestand.positionen.first { it.k == "QQQ" }
        assertEquals(1_000_001L, qqq.von)
        assertEquals(5_000_000L, qqq.bis)
        assertEquals(0.296, qqq.mitte / mitteSumme, 0.001)

        // formatting of the value range in USD and EUR without empty output
        val altBasis = Fmt.basis
        val altUsd = Fmt.usdJeEuro
        val altBasisKurs = Fmt.basisJeEuro
        val altStufe = Fmt.stufe
        try {
            Fmt.stufe = 0
            Fmt.usdJeEuro = 1.08
            Fmt.basis = "USD"
            Fmt.basisJeEuro = 1.08
            val usdText = spreadOf(qqq.von, qqq.bis)
            assertTrue("USD-Spanne enthaelt $: $usdText", usdText.contains("$"))

            Fmt.basis = "EUR"
            Fmt.basisJeEuro = 1.0
            val eurText = spreadOf(qqq.von, qqq.bis)
            assertTrue("EUR-Spanne enthaelt €: $eurText", eurText.contains("€"))
        } finally {
            Fmt.basis = altBasis
            Fmt.usdJeEuro = altUsd
            Fmt.basisJeEuro = altBasisKurs
            Fmt.stufe = altStufe
        }
    }

    @Test
    fun trumpStocksFromPresidentAndGovernmentWithoutBondInflation() {
        val reg = Politik.parseGovernment(asset("copytrading/regierung.json"))!!
        val trump = reg.personen.first { it.id == "trump" }
        val pr = Praesident.readFrom(asset("copytrading/praesident.json"))
        assertNotNull(pr)

        val alle = Politik.daten(trump).flatMap { it.second.orEmpty() }
        assertTrue("Trump hat zehntausende gemeldete Geschaefte", alle.size > 30_000)

        // net value of stocks/ETFs/options cleanly excludes bonds (MB/CS/GS)
        val aktienNetto = Portfolioverlauf.stockNetUsd(alle)
        val gesamtNetto = alle.filter { it.kauf }.sumOf { it.mitte } - alle.filter { it.verkauf }.sumOf { it.mitte }
        assertTrue("Aktien-Netto ($aktienNetto) muss deutlich kleiner als Gesamt-Netto mit Anleihen ($gesamtNetto) sein", aktienNetto in 500_000_000.0..850_000_000.0)
        assertTrue("Anleihen machen bei Trump ueber die Haelfte aus", gesamtNetto > aktienNetto * 1.8)

        // holding from praesident.json gets real USD/EUR values per position via valuesFromHoldings
        val bestand = pr!!.bestand.map { it.k to it.g }
        assertEquals(1.0, bestand.sumOf { it.second }, 1e-4)
        val werte = Portfolioverlauf.valuesFromHoldings(bestand, aktienNetto)
        assertEquals(bestand.size, werte.size)
        assertTrue(werte.all { it.usd > 0.0 && it.einstand == 0.0 })

        // Apple is the largest position (~7.2 %) and its estimated value is close to the raw AAPL net (~46 million $)
        val aapl = werte.first()
        assertEquals("AAPL", aapl.kuerzel)
        val aaplAnteil = aapl.usd / werte.sumOf { it.usd }
        assertEquals(0.0722, aaplAnteil, 0.001)
        assertTrue("AAPL-Wert in sinnvoller Groessenordnung: ${aapl.usd}", aapl.usd in 40_000_000.0..60_000_000.0)

        // formatting for display in USD and EUR
        val altBasis = Fmt.basis
        val altUsd = Fmt.usdJeEuro
        val altBasisKurs = Fmt.basisJeEuro
        val altStufe = Fmt.stufe
        try {
            Fmt.stufe = 0
            Fmt.usdJeEuro = 1.08
            Fmt.basis = "USD"
            Fmt.basisJeEuro = 1.08
            assertTrue(Fmt.compactDollar(aapl.usd).contains("$"))
            Fmt.basis = "EUR"
            Fmt.basisJeEuro = 1.0
            assertTrue(Fmt.compactDollar(aapl.usd).contains("€"))
        } finally {
            Fmt.basis = altBasis
            Fmt.usdJeEuro = altUsd
            Fmt.basisJeEuro = altBasisKurs
            Fmt.stufe = altStufe
        }
    }

    @Test
    fun callsAndPutsAreSubcategoryInOverviewAndInvestorGroups() {
        val investoren = Investoren.readFrom(asset("copytrading/investoren.json"))
        val optionen = CopyUebersicht.optionsFromInvestors(investoren, CopyRouten::symbolFor)
        assertTrue("13F-Investoren enthalten Calls und Puts", optionen.isNotEmpty())
        assertTrue(optionen.values.flatten().any { it.art == "call" })
        assertTrue(optionen.values.flatten().any { it.art == "put" })

        // within each underlying, calls come before puts
        for ((sym, liste) in optionen) {
            if (liste.size >= 2) {
                assertEquals("Call vor Put bei $sym", "call", liste[0].art)
                assertEquals("Put nach Call bei $sym", "put", liste[1].art)
            }
            assertTrue(liste.all { it.wert > 0.0 && it.personen > 0 && it.halter.isNotEmpty() })
        }

        // CopyUebersicht.positionen attaches calls and puts directly to the respective position
        val (trades, bestaende) = CopyUebersicht.fromInvestors(investoren, CopyRouten::symbolFor)
        val posMitOpt = CopyUebersicht.copyPositions(trades, bestaende, optionen = optionen)
        assertTrue("Mindestens eine Position der Depotuebersicht traegt Calls/Puts", posMitOpt.any { it.optionen.isNotEmpty() })
        val beispiel = posMitOpt.first { it.optionen.size == 2 }
        assertEquals("call", beispiel.optionen[0].art)
        assertEquals("put", beispiel.optionen[1].art)

        // InvestorScreen grouping: stock first, then call, then put
        val citadel = investoren.first { it.id == "citadel" }
        val gruppen = investorGroups(Investoren.linesFor(citadel).filter { it.wandel != Investoren.Wandel.VERKAUFT })
        val gemischt = gruppen.firstOrNull { g -> g.any { it.position.art == "aktie" } && g.any { it.position.art == "call" || it.position.art == "put" } }
        assertNotNull("Citadel hat Positionen mit Aktien und Optionen derselben CUSIP", gemischt)
        assertEquals("aktie", gemischt!!.first().position.art)
        assertFalse("Optionen stehen als Unterzweige hinter der Aktie", gemischt.drop(1).all { it.position.art == "aktie" })
    }
}
