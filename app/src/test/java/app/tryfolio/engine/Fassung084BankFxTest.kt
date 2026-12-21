package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.BankFx084Texte
import app.tryfolio.market.FdicApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// tests for US bank quality metrics (FDIC), currency strength (8 majors) and 2Y rate differential (0.84).
class Fassung084BankFxTest {

    private val tagMs = 86_400_000L
    private val basisTag = LocalDate.of(2026, 11, 20).toEpochDay() * tagMs

    private fun kerze(tageVorHeute: Int, schluss: Double): Candle =
        Candle(basisTag - tageVorHeute * tagMs, schluss, schluss, schluss, schluss)

    private fun flacheReihe(wert: Double): List<Candle> =
        listOf(365, 90, 30, 7, 0).map { kerze(it, wert) }

    // ---- FDIC US banks ----

    @Test(timeout = 20_000)
    fun fdicErkenntNurUsBanken() {
        assertTrue(FdicApi.istUsBank("JPM", "United States", "USD", "Financial Services", "Banks - Diversified"))
        assertTrue(FdicApi.istUsBank("BAC", "", "USD", "Financial Services", "Banks - Diversified"))
        assertFalse(FdicApi.istUsBank("DBK.DE", "Germany", "EUR", "Financial Services", "Banks - Regional"))
        assertFalse(FdicApi.istUsBank("HSBA.L", "United Kingdom", "GBP", "Financial Services", "Banks - Diversified"))
        assertFalse(FdicApi.istUsBank("AAPL", "United States", "USD", "Technology", "Consumer Electronics"))
    }

    @Test(timeout = 20_000)
    fun fdicBautFeldsucheFuerInstitutionsAdresse() {
        val einzel = FdicApi.institutionsAdresse("CITIBANK")
        assertTrue(einzel.startsWith("https://api.fdic.gov/banks/institutions?"))
        assertTrue(einzel.contains("search=NAME%3ACITIBANK&"))

        val mehrteilig = FdicApi.institutionsAdresse(FdicApi.suchname("Bank of America Corp."))
        assertTrue(mehrteilig.contains("search=NAME%3A%22BANK+OF+AMERICA%22&"))

        val jpm = FdicApi.institutionsAdresse(FdicApi.suchname("JPMorgan Chase & Co."))
        assertTrue(jpm.contains("search=NAME%3A%22JPMORGAN+CHASE+BANK%22&"))
        assertTrue(jpm.contains("filters=ACTIVE:1"))
    }

    @Test(timeout = 20_000)
    fun fdicNormalisiertUndWaehltGroessteHauptbank() {
        assertEquals("JPMORGAN CHASE", FdicApi.normalisiereName("JPMorgan Chase & Co."))
        assertEquals("CITIBANK", FdicApi.suchname("Citigroup Inc."))

        val json = """
            {
              "data": [
                { "data": { "CERT": "99999", "NAME": "JPMORGAN CHASE BANK SMALL", "CITY": "NEWARK", "STALP": "DE", "ASSET": 1500000 } },
                { "data": { "CERT": "628", "NAME": "JPMORGAN CHASE BANK, NATIONAL ASSOCIATION", "CITY": "COLUMBUS", "STALP": "OH", "ASSET": 3500000000 } }
              ]
            }
        """.trimIndent()
        val treffer = FdicApi.institutionsLesen(json)
        assertEquals(2, treffer.size)
        val best = FdicApi.bestesInstitut("JPMorgan Chase & Co.", treffer)
        assertNotNull(best)
        assertEquals("628", best!!.cert)
        assertEquals("OH", best.staat)
    }

    @Test(timeout = 20_000)
    fun fdicLiestFinancialsMitFallbackUndQuartal() {
        assertEquals("Q3 2026", FdicApi.quartalText("20260930"))
        assertEquals("Q1 2025", FdicApi.quartalText("20250331"))

        val inst = FdicApi.Institut("628", "JPMORGAN CHASE BANK", "COLUMBUS", "OH", 3_500_000_000.0)
        // without NPERFV and without IDT1CER -> fallback to NCLNLS/LNLSNET and RBC1AAJ
        val finJson = """
            {
              "data": [
                {
                  "data": {
                    "CERT": "628",
                    "REPDTE": "20260930",
                    "NIMY": 2.74,
                    "NCLNLS": 8000000,
                    "LNLSNET": 1000000000,
                    "NTLNLS": 2500000,
                    "RBC1AAJ": 8.65,
                    "ASSET": 3600000000,
                    "ROA": 1.32
                  }
                }
              ]
            }
        """.trimIndent()
        val k = FdicApi.financialsLesen(finJson, inst)
        assertNotNull(k)
        assertEquals("Q3 2026", k!!.berichtQuartal)
        assertEquals(2.74, k.nimPct!!, 1e-6)
        assertEquals(0.80, k.nplPct!!, 1e-6)
        assertEquals(2_500_000.0, k.nettoAbschreibungenTsd!!, 1e-6)
        assertEquals(0.25, k.abschreibungsQuotePct!!, 1e-6)
        assertEquals(8.65, k.tier1LeveragePct!!, 1e-6)
        assertEquals(3_600_000_000.0, k.bilanzsummeTsd!!, 1e-6)
        assertEquals(1.32, k.roaPct!!, 1e-6)
    }

    @Test(timeout = 20_000)
    fun fdicLiestFailuresUndFiltertNachDatum() {
        val failJson = """
            {
              "data": [
                { "data": { "NAME": "REPUBLIC FIRST BANK", "CERT": "27332", "CITY": "PHILADELPHIA", "ST": "PA", "FAILDATE": "2024-04-26", "QBFASSET": 6000000, "COST": 667000, "ACQINST": "FULTON BANK" } },
                { "data": { "NAME": "OLD BANK", "CERT": "12345", "CITY": "OMAHA", "ST": "NE", "FAILDATE": "05/12/2018", "QBFASSET": 100000, "COST": 10000, "ACQINST": "NO ACQUIRER" } }
              ]
            }
        """.trimIndent()
        val ab = LocalDate.of(2021, 11, 20)
        val pleiten = FdicApi.failuresLesen(failJson, ab)
        assertEquals(1, pleiten.size)
        assertEquals("REPUBLIC FIRST BANK", pleiten[0].name)
        assertEquals("2024-04-26", pleiten[0].datum)
        assertEquals("FULTON BANK", pleiten[0].uebernehmer)

        // faulty JSON quietly yields null / empty
        assertTrue(FdicApi.institutionsLesen("kein json").isEmpty())
        assertNull(FdicApi.financialsLesen("{}", FdicApi.Institut("1", "X", "", "", null)))
        assertTrue(FdicApi.failuresLesen("kaputt", ab).isEmpty())
    }

    // ---- currency strength (8 majors) & 2Y rate differential ----

    @Test(timeout = 20_000)
    fun waehrungsStaerkeSortiert8MajorsKorrekt() {
        // EUR rises +4 % against USD, JPY falls (USDJPY rises +10 %), all others flat
        val reihen = mapOf(
            "EURUSD=X" to listOf(kerze(30, 1.00), kerze(0, 1.04)),
            "USDJPY=X" to listOf(kerze(30, 150.0), kerze(0, 165.0)),
            "GBPUSD=X" to flacheReihe(1.25),
            "USDCHF=X" to flacheReihe(0.88),
            "USDCAD=X" to flacheReihe(1.36),
            "AUDUSD=X" to flacheReihe(0.66),
            "NZDUSD=X" to flacheReihe(0.60),
        )
        val res = WaehrungsStaerke084.berechneStaerke(reihen, WaehrungsStaerke084.Zeitraum.MONAT_1)
        assertEquals(8, res.size)
        assertEquals("EUR", res.first().waehrung)
        assertEquals("JPY", res.last().waehrung)
        assertTrue(res.first().prozent > 4.0)
        assertTrue(res.last().prozent < -8.0)
        // sorting strictly descending
        assertEquals(res.map { it.prozent }.sortedDescending(), res.map { it.prozent })
    }

    @Test(timeout = 20_000)
    fun zinsDifferenzGegen3mFxSpotRechnetKorrekt() {
        val tag = LocalDate.of(2026, 11, 20).toEpochDay()
        fun kurve(vararg p: Pair<Int, Double>) = Marktkurven.Vergleich(
            Marktkurven.Kurve(tag, p.map { Marktkurven.Punkt(Marktkurven.jahre(it.first), it.second) })
        )
        val zinskurven = Marktkurven.Zinskurven(
            usa = kurve(2 to 4.25, 10 to 4.40),
            euro = kurve(2 to 2.15, 10 to 2.45),
            laender = mapOf(
                // UK without 2Y -> checks 5Y fallback
                "GB" to kurve(5 to 4.10, 10 to 4.35),
                "CA" to kurve(2 to 3.10, 10 to 3.30),
                "JP" to kurve(2 to 0.55, 10 to 1.05),
            ),
        )
        val reihen = mapOf(
            "EURUSD=X" to listOf(kerze(90, 1.10), kerze(0, 1.06)),
            "USDJPY=X" to listOf(kerze(90, 145.0), kerze(0, 154.0)),
            "GBPUSD=X" to listOf(kerze(90, 1.30), kerze(0, 1.27)),
            "USDCAD=X" to listOf(kerze(90, 1.35), kerze(0, 1.39)),
        )
        val diff = WaehrungsStaerke084.berechneZinsDifferenzen(zinskurven, reihen)
        assertEquals(4, diff.size)

        val eurUsd = diff.first { it.paarLabel == "EUR/USD" }
        assertEquals(-2.10, eurUsd.differenzPp, 1e-6)
        assertEquals(2, eurUsd.laufzeitJahre)
        assertTrue(eurUsd.fx3mPct!! < 0.0)
        assertEquals(true, eurUsd.gleichlauf)

        val usdJpy = diff.first { it.paarLabel == "USD/JPY" }
        assertEquals(3.70, usdJpy.differenzPp, 1e-6)
        assertTrue(usdJpy.fx3mPct!! > 0.0)
        assertEquals(true, usdJpy.gleichlauf)

        val gbpUsd = diff.first { it.paarLabel == "GBP/USD" }
        assertEquals(5, gbpUsd.laufzeitJahre)
        assertEquals(-0.15, gbpUsd.differenzPp, 1e-6)
    }

    // ---- i18n & style rules ----

    @Test(timeout = 20_000)
    fun texteVollstaendigUndStilkonform() {
        val deKeys = BankFx084Texte.schluessel(true)
        val enKeys = BankFx084Texte.schluessel(false)
        assertEquals(deKeys, enKeys)
        assertTrue(deKeys.isNotEmpty())
        for (k in deKeys) {
            for (deutsch in listOf(true, false)) {
                val t = BankFx084Texte.text(deutsch, k)
                assertTrue("Leer: $k", t.isNotBlank())
                assertFalse("Kein (i): $k", t.contains("(i)"))
                assertFalse("Kein Gedankenstrich: $k", t.contains('\u2014') || t.contains('\u2013'))
                assertFalse("Kein Semikolon: $k", t.contains(';'))
            }
        }
    }
}
