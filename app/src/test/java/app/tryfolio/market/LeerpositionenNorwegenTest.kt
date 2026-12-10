package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Norwegen: Leser der Gesamtliste des Short Sale Register (Finanstilsynet). Die Beispiele sind Auszuege der echten Antwort
// vom 26.11.2026 (juengstes Ereignis zuerst), ohne Namen von Personen.
class LeerpositionenNorwegenTest {

    private val heute = LocalDate.parse("2026-11-26")

    private val probe = """
[
  {"isin":"NO0013036814","issuerName":"BRUTON LIMITED","events":[
    {"date":"2026-11-02","shortPercent":1.73,"shares":1073838,"activePositions":[
      {"date":"2026-11-02","shortPercent":0.5,"shares":313601,"positionHolder":"Trium Capital LLP"},
      {"date":"2026-11-02","shortPercent":1.23,"shares":760237,"positionHolder":"CMDC AS"}]},
    {"date":"2026-10-30","shortPercent":0.75,"shares":461500,"activePositions":[{"date":"2026-10-30","shortPercent":0.75,"shares":461500,"positionHolder":"CMDC AS"}]},
    {"date":"2026-10-29","shortPercent":0.6,"shares":371500,"activePositions":[{"date":"2026-10-29","shortPercent":0.6,"shares":371500,"positionHolder":"CMDC AS"}]},
    {"date":"2026-10-28","shortPercent":0.0,"shares":0,"activePositions":[]},
    {"date":"2026-10-26","shortPercent":0.75,"shares":461500,"activePositions":[{"date":"2026-10-26","shortPercent":0.75,"shares":461500,"positionHolder":"CMDC AS"}]},
    {"date":"2026-10-23","shortPercent":0.7,"shares":434730,"activePositions":[{"date":"2026-10-23","shortPercent":0.7,"shares":434730,"positionHolder":"CMDC AS"}]}]},
  {"isin":"BMG9156K1018","issuerName":"2020 BULKERS","events":[
    {"date":"2026-10-01","shortPercent":0.0,"shares":0,"activePositions":[]},
    {"date":"2026-09-30","shortPercent":1.8,"shares":413635,"activePositions":[{"date":"2026-09-30","shortPercent":1.8,"shares":413635,"positionHolder":"GSA CAPITAL PARTNERS LLP"}]},
    {"date":"2026-09-24","shortPercent":1.09,"shares":249963,"activePositions":[{"date":"2026-09-24","shortPercent":1.09,"shares":249963,"positionHolder":"GSA CAPITAL PARTNERS LLP"}]}]},
  {"isin":"NO0010215684","issuerName":"AKASTOR","events":[
    {"date":"2026-11-19","shortPercent":0.0,"shares":0,"activePositions":[]},
    {"date":"2026-11-13","shortPercent":0.53,"shares":1459043,"activePositions":[{"date":"2026-11-13","shortPercent":0.53,"shares":1459043,"positionHolder":"CITADEL SECURITIES (EUROPE) LIMITED"}]}]}
]"""

    @Test fun positionenSindDieDesJuengstenEreignissesGrossteZuerst() {
        val t = Leerpositionen.norwegen(probe, heute).getValue("NO0013036814")
        assertEquals("BRUTON LIMITED", t.e)
        assertEquals(listOf("CMDC AS", "Trium Capital LLP"), t.positionen.map { it.h })
        assertEquals(1.23, t.positionen[0].r, 1e-9)
        assertEquals("2026-11-02", t.positionen[0].d)
        assertEquals(1.73, t.summe, 1e-9)
    }

    @Test fun verlaufLiegtAufDemWochenrasterDerAndererListen() {
        val t = Leerpositionen.norwegen(probe, heute).getValue("NO0013036814")
        assertEquals(Leerpositionen.WOCHEN + 1, t.verlauf.size)
        assertEquals("2026-11-26", t.verlauf.last().t)
        assertEquals("2026-11-19", t.verlauf[t.verlauf.size - 2].t)
        // Die Summe gilt von der Meldung bis zur naechsten
        fun summe(tag: String) = t.verlauf.first { it.t == tag }.s
        assertEquals(0.0, summe("2026-10-22"), 1e-9)
        assertEquals(0.6, summe("2026-10-29"), 1e-9)
        assertEquals(1.73, summe("2026-11-05"), 1e-9)
        assertEquals(1.73, summe("2026-11-26"), 1e-9)
    }

    @Test fun geschlosseneAktieHatKeinePositionenAberDenVerlauf() {
        val t = Leerpositionen.norwegen(probe, heute).getValue("BMG9156K1018")
        assertTrue(t.positionen.isEmpty())
        assertEquals(0.0, t.summe, 1e-9)
        assertEquals(1.09, t.verlauf.first { it.t == "2026-09-24" }.s, 1e-9)
        assertEquals(0.0, t.verlauf.first { it.t == "2026-10-01" }.s, 1e-9)
    }

    @Test fun aktieOhneSummeAnEinemRasterTagFehlt() {
        // Akastor: 0,53 Prozent nur vom 13. bis zum 19.11., kein Wochentag des Rasters liegt dazwischen
        assertFalse("NO0010215684" in Leerpositionen.norwegen(probe, heute))
    }

    @Test fun unlesbaresErgibtLeereKarte() {
        assertTrue(Leerpositionen.norwegen("", heute).isEmpty())
        assertTrue(Leerpositionen.norwegen("<html>403</html>", heute).isEmpty())
        assertTrue(Leerpositionen.norwegen("{}", heute).isEmpty())
        assertTrue(Leerpositionen.norwegen("""[{"isin":"X","events":[]},{"issuerName":"A"},5]""", heute).isEmpty())
    }

    @Test fun ereignisseInBeliebigerReihenfolgeUndOhneHalterName() {
        val s = """[{"isin":"NO0000000001","issuerName":"X","events":[
            {"date":"2026-11-10","shortPercent":0.5,"activePositions":[{"date":"2026-11-10","shortPercent":0.5,"positionHolder":"  "}]},
            {"date":"2026-11-24","shortPercent":0.9,"activePositions":[{"date":"2026-11-24","shortPercent":0.9,"positionHolder":"A"}]}]}]"""
        val t = Leerpositionen.norwegen(s, heute).getValue("NO0000000001")
        assertEquals(listOf("A"), t.positionen.map { it.h })
        assertEquals(0.9, t.verlauf.last().s, 1e-9)
    }

    @Test fun norwegenIstEineListeUndFuehrtNorwegischeIsin() {
        assertTrue("NO" in Leerpositionen.LAENDER)
        assertEquals("NO", Leerpositionen.landFuerIsin("NO0010215684"))
        assertNull(Leerpositionen.landFuerIsin("US0378331005"))
        assertTrue(Leerpositionen.NO_AKTUELL.startsWith("https://ssr.finanstilsynet.no/"))
    }
}
