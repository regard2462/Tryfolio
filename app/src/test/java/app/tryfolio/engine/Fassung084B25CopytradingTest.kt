package app.tryfolio.engine

import app.tryfolio.market.Investoren
import app.tryfolio.market.Politik
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Praesident
import app.tryfolio.ui.CopyRouten
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.investorGruppen
import app.tryfolio.ui.spanne
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Aufgabe B25: Copytrading-Werte bei Trump und JD Vance gegen die echten Asset-Daten,
// sowie Calls und Puts als Unterkategorie in Investoren-Bestaenden und Depotuebersicht.
class Fassung084B25CopytradingTest {

    private fun asset(name: String): String =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText()

    @Test
    fun vanceBestaendeUndSpannenStimmenMitRohdaten() {
        val reg = Politik.regierung(asset("copytrading/regierung.json"))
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

        // Formatierung der Wertspanne in USD und EUR ohne leere Ausgabe
        val altBasis = Fmt.basis
        val altUsd = Fmt.usdJeEuro
        val altBasisKurs = Fmt.basisJeEuro
        val altStufe = Fmt.stufe
        try {
            Fmt.stufe = 0
            Fmt.usdJeEuro = 1.08
            Fmt.basis = "USD"
            Fmt.basisJeEuro = 1.08
            val usdText = spanne(qqq.von, qqq.bis)
            assertTrue("USD-Spanne enthaelt $: $usdText", usdText.contains("$"))

            Fmt.basis = "EUR"
            Fmt.basisJeEuro = 1.0
            val eurText = spanne(qqq.von, qqq.bis)
            assertTrue("EUR-Spanne enthaelt €: $eurText", eurText.contains("€"))
        } finally {
            Fmt.basis = altBasis
            Fmt.usdJeEuro = altUsd
            Fmt.basisJeEuro = altBasisKurs
            Fmt.stufe = altStufe
        }
    }

    @Test
    fun trumpWerteAusPraesidentUndRegierungOhneAnleihenAufblaehung() {
        val reg = Politik.regierung(asset("copytrading/regierung.json"))!!
        val trump = reg.personen.first { it.id == "trump" }
        val pr = Praesident.lesen(asset("copytrading/praesident.json"))
        assertNotNull(pr)

        val alle = Politik.daten(trump).flatMap { it.second.orEmpty() }
        assertTrue("Trump hat zehntausende gemeldete Geschaefte", alle.size > 30_000)

        // Nettowert der Aktien/ETFs/Optionen schliesst Anleihen (MB/CS/GS) sauber aus
        val aktienNetto = Portfolioverlauf.aktienNettoUsd(alle)
        val gesamtNetto = alle.filter { it.kauf }.sumOf { it.mitte } - alle.filter { it.verkauf }.sumOf { it.mitte }
        assertTrue("Aktien-Netto ($aktienNetto) muss deutlich kleiner als Gesamt-Netto mit Anleihen ($gesamtNetto) sein", aktienNetto in 500_000_000.0..850_000_000.0)
        assertTrue("Anleihen machen bei Trump ueber die Haelfte aus", gesamtNetto > aktienNetto * 1.8)

        // Bestand aus praesident.json bekommt ueber werteAusBestand reale USD/EUR-Werte je Position
        val bestand = pr!!.bestand.map { it.k to it.g }
        assertEquals(1.0, bestand.sumOf { it.second }, 1e-4)
        val werte = Portfolioverlauf.werteAusBestand(bestand, aktienNetto)
        assertEquals(bestand.size, werte.size)
        assertTrue(werte.all { it.usd > 0.0 && it.einstand == 0.0 })

        // Apple ist groesste Position (~7,2 %) und liegt beim geschaetzten Wert nahe am rohen AAPL-Netto (~46 Mio. $)
        val aapl = werte.first()
        assertEquals("AAPL", aapl.kuerzel)
        val aaplAnteil = aapl.usd / werte.sumOf { it.usd }
        assertEquals(0.0722, aaplAnteil, 0.001)
        assertTrue("AAPL-Wert in sinnvoller Groessenordnung: ${aapl.usd}", aapl.usd in 40_000_000.0..60_000_000.0)

        // Formatierung fuer Anzeige in USD und EUR
        val altBasis = Fmt.basis
        val altUsd = Fmt.usdJeEuro
        val altBasisKurs = Fmt.basisJeEuro
        val altStufe = Fmt.stufe
        try {
            Fmt.stufe = 0
            Fmt.usdJeEuro = 1.08
            Fmt.basis = "USD"
            Fmt.basisJeEuro = 1.08
            assertTrue(Fmt.dollarKompakt(aapl.usd).contains("$"))
            Fmt.basis = "EUR"
            Fmt.basisJeEuro = 1.0
            assertTrue(Fmt.dollarKompakt(aapl.usd).contains("€"))
        } finally {
            Fmt.basis = altBasis
            Fmt.usdJeEuro = altUsd
            Fmt.basisJeEuro = altBasisKurs
            Fmt.stufe = altStufe
        }
    }

    @Test
    fun callsUndPutsWerdenInUebersichtUndInvestorGruppenAlsUnterkategorieGefuehrt() {
        val investoren = Investoren.lesen(asset("copytrading/investoren.json"))
        val optionen = CopyUebersicht.optionenAusInvestoren(investoren, CopyRouten::symbol)
        assertTrue("13F-Investoren enthalten Calls und Puts", optionen.isNotEmpty())
        assertTrue(optionen.values.flatten().any { it.art == "call" })
        assertTrue(optionen.values.flatten().any { it.art == "put" })

        // Innerhalb jedes Basiswerts stehen Calls vor Puts
        for ((sym, liste) in optionen) {
            if (liste.size >= 2) {
                assertEquals("Call vor Put bei $sym", "call", liste[0].art)
                assertEquals("Put nach Call bei $sym", "put", liste[1].art)
            }
            assertTrue(liste.all { it.wert > 0.0 && it.personen > 0 && it.halter.isNotEmpty() })
        }

        // CopyUebersicht.positionen haengt Calls und Puts direkt an die jeweilige Position an
        val (trades, bestaende) = CopyUebersicht.ausInvestoren(investoren, CopyRouten::symbol)
        val posMitOpt = CopyUebersicht.positionen(trades, bestaende, optionen = optionen)
        assertTrue("Mindestens eine Position der Depotuebersicht traegt Calls/Puts", posMitOpt.any { it.optionen.isNotEmpty() })
        val beispiel = posMitOpt.first { it.optionen.size == 2 }
        assertEquals("call", beispiel.optionen[0].art)
        assertEquals("put", beispiel.optionen[1].art)

        // InvestorScreen-Gruppierung: Aktie zuerst, dann Call, dann Put
        val citadel = investoren.first { it.id == "citadel" }
        val gruppen = investorGruppen(Investoren.zeilen(citadel).filter { it.wandel != Investoren.Wandel.VERKAUFT })
        val gemischt = gruppen.firstOrNull { g -> g.any { it.position.art == "aktie" } && g.any { it.position.art == "call" || it.position.art == "put" } }
        assertNotNull("Citadel hat Positionen mit Aktien und Optionen derselben CUSIP", gemischt)
        assertEquals("aktie", gemischt!!.first().position.art)
        assertFalse("Optionen stehen als Unterzweige hinter der Aktie", gemischt.drop(1).all { it.position.art == "aktie" })
    }
}
