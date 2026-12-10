package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 16, 1802: Je-Aktie-Zahlen gegen die Gesamtgroessen (Nettogewinn, Eigenkapital).
class Fassung081R16Test {

    private fun profil(
        eps: Double, kgv: Double, kurs: Double, boersenwert: Double, aktien: Double, nettoQuartal: Double,
        eigenkapital: Double, buchwert: Double, waehrung: String = "EUR", dividende: Double = 0.0, quartale: Int = 4,
    ) = MarketApi.Profile(
        financialCurrency = waehrung, eps = eps, trailingPe = kgv, currentPrice = kurs, marketCap = boersenwert,
        equity = eigenkapital, priceToBook = 2.0, dividendRate = dividende, dividendYield = if (kurs > 0) dividende / kurs * 100.0 else 0.0,
        netIncome = nettoQuartal * 4,
        quarterly = List(quartale) { MarketApi.FinPeriod("q$it", 0L, 0.0, nettoQuartal) },
        mehr = MarketApi.MehrKennzahlen(aktien = aktien, buchwertJeAktie = buchwert),
    )

    // Michelin-aehnlich: 712 Mio. Aktien zu 32 Euro, Nettogewinn 1,9 Mrd., Eigenkapital 11,5 Mrd.; die Quelle nennt 10,24 Euro Gewinn je Aktie
    private fun michelin(eps: Double = 10.24, buchwert: Double = 16.15, dividende: Double = 0.0) =
        profil(eps, 3.1, 32.0, 22.8e9, 712e6, 475e6, 11.5e9, buchwert, dividende = dividende)

    @Test fun michelinAehnlichWirdGesperrtUndAusGesamtgroessenGerechnet() {
        val p = ProfilPlausibel.bereinigt(michelin(), kurs = 32.0, boersenwert = 22.8e9, handelsWaehrung = "EUR")
        assertTrue(p.jeAktieGesperrt)
        assertEquals(0.0, p.eps, 0.0)
        assertEquals(0.0, p.mehr.buchwertJeAktie, 0.0)
        assertEquals(22.8e9 / 1.9e9, p.trailingPe, 1e-9)
        assertEquals(22.8e9 / 11.5e9, p.priceToBook, 1e-9)
    }

    @Test fun nurDerBuchwertFalschSperrtAuchDenGewinn() {
        val p = ProfilPlausibel.bereinigt(michelin(eps = 2.67, buchwert = 64.0), handelsWaehrung = "EUR")
        assertTrue(p.jeAktieGesperrt)
        assertEquals(0.0, p.eps, 0.0)
    }

    @Test fun dividendeBleibtNurWennDieGesamtsummeZumGewinnPasst() {
        val klein = ProfilPlausibel.bereinigt(michelin(dividende = 1.38), handelsWaehrung = "EUR")
        assertEquals(1.38, klein.dividendRate, 1e-9)
        val gross = ProfilPlausibel.bereinigt(michelin(dividende = 4.0), handelsWaehrung = "EUR")
        assertEquals(0.0, gross.dividendRate, 0.0)
        assertEquals(0.0, gross.dividendYield, 0.0)
    }

    @Test fun apfelAehnlichBleibtUnveraendert() {
        val p = profil(6.4, 31.0, 200.0, 3.0e12, 15e9, 24e9, 66e9, 4.4, waehrung = "USD")
        assertSame(p, ProfilPlausibel.bereinigt(p, handelsWaehrung = "USD"))
    }

    @Test fun bankBleibtUnveraendert() {
        val p = profil(19.7, 12.7, 250.0, 700e9, 2.8e9, 13.8e9, 330e9, 116.0, waehrung = "USD")
        assertSame(p, ProfilPlausibel.bereinigt(p, handelsWaehrung = "USD"))
    }

    @Test fun verlustfirmaWirdNichtGeprueft() {
        val p = profil(-2.0, 0.0, 10.0, 1e9, 100e6, -125e6, 1e9, 5.0, waehrung = "USD")
        assertSame(p, ProfilPlausibel.bereinigt(p, handelsWaehrung = "USD"))
        // negatives Eigenkapital
        val q = profil(3.0, 10.0, 30.0, 3e9, 100e6, 75e6, -2e9, -20.0, waehrung = "USD")
        assertSame(q, ProfilPlausibel.bereinigt(q, handelsWaehrung = "USD"))
    }

    @Test fun andereBerichtswaehrungOderUnbekannteHandelswaehrungSindKeinFall() {
        val adr = michelin().copy(financialCurrency = "TWD")
        assertSame(adr, ProfilPlausibel.bereinigt(adr, handelsWaehrung = "USD"))
        val m = michelin()
        assertSame(m, ProfilPlausibel.bereinigt(m))
    }

    @Test fun pencekursPasstZumBoersenwertInPfund() {
        // Kurs 3200 Pence, Boersenwert 22,8 Mrd. Pfund, 712 Mio. Aktien, Gewinn je Aktie 2,67 Pfund, Bericht in Pfund
        val p = profil(2.67, 12.0, 3200.0, 22.8e9, 712e6, 475e6, 11.5e9, 16.15, waehrung = "GBP")
        assertSame(p, ProfilPlausibel.bereinigt(p, kurs = 3200.0, boersenwert = 22.8e9, handelsWaehrung = "GBp"))
        // derselbe Wert mit falschem Gewinn je Aktie wird auch in Pence erkannt
        assertTrue(ProfilPlausibel.bereinigt(p.copy(eps = 10.24), kurs = 3200.0, boersenwert = 22.8e9, handelsWaehrung = "GBp").jeAktieGesperrt)
    }

    @Test fun ohneVierQuartaleGiltDasLetzteGeschaeftsjahr() {
        val p = michelin().copy(quarterly = emptyList(), netIncome = 1.9e9)
        assertEquals(1.9e9, ProfilPlausibel.nettogewinn(p), 1.0)
        assertTrue(ProfilPlausibel.bereinigt(p, handelsWaehrung = "EUR").jeAktieGesperrt)
    }

    @Test fun unpassenderBoersenwertLiefertKeinNeuesKgv() {
        // Aktienzahl der Quelle 2 Mrd., Boersenwert durch Kurs nur 712 Mio.: beide Zahlen widersprechen sich
        val r = Runde16.pruefen(10.24, 16.15, 32.0, 22.8e9, 2e9, 1.9e9, 11.5e9, true)
        assertTrue(r.unbrauchbar)
        assertNull(r.kgv)
        assertNull(r.kbv)
    }

    @Test fun faktorZweiIstDieGrenze() {
        // Gewinn gesamt 1,9 Mrd. gegen 3,7 Mrd. (Faktor 1,95): passt; gegen 4,0 Mrd. (Faktor 2,1): unbrauchbar
        assertFalse(Runde16.pruefen(5.2, 0.0, 32.0, 22.8e9, 712e6, 1.9e9, 0.0, true).unbrauchbar)
        assertTrue(Runde16.pruefen(5.6, 0.0, 32.0, 22.8e9, 712e6, 1.9e9, 0.0, true).unbrauchbar)
    }
}
