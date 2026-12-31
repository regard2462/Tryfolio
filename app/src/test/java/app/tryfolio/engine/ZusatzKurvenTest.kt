package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Yield curves of Sweden and Brazil (0.88): readers with rows from the real responses of 07.12.2026.
class ZusatzKurvenTest {

    @Test
    fun riksbankSeriesToCurves() {
        val zehn = ZusatzKurven.parseRiksbank("""[{"date":"2026-11-30","value":2.974},{"date":"2026-12-01","value":3.03},{"date":"2026-12-02","value":null}]""")
        assertEquals(setOf(LocalDate.of(2026, 11, 30).toEpochDay(), LocalDate.of(2026, 12, 1).toEpochDay()), zehn.keys)
        val zwei = ZusatzKurven.parseRiksbank("""[{"date":"2026-12-01","value":2.1}]""")
        val k = ZusatzKurven.riksbankCurves(mapOf("SEGVB10YC" to zehn, "SEGVB2YC" to zwei))
        // only the day with two maturities gives a curve
        assertEquals(1, k.size)
        assertEquals(2.1, k[0].valueFor(730)!!, 1e-9)
        assertEquals(3.03, k[0].valueFor(Marktkurven.ZEHN_JAHRE)!!, 1e-9)
        assertTrue(ZusatzKurven.parseRiksbank("kaputt").isEmpty())
        assertEquals("https://api.riksbank.se/swea/v1/Observations/SEGVB10YC/2026-11-01/2026-12-07",
            ZusatzKurven.riksbankUrl("SEGVB10YC", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 7)))
    }

    private val kopf = "Tipo Titulo;Data Vencimento;Data Base;Taxa Compra Manha;Taxa Venda Manha;PU Compra Manha;PU Venda Manha;PU Base Manha"
    private val tagA = listOf(
        "Tesouro Selic;01/03/2031;04/12/2026;0,12;0,13;20345,49;20326,46;20326,46",
        "Tesouro Prefixado;01/01/2032;04/12/2026;14,52;14,64;504,95;502,02;502,02",
        "Tesouro Prefixado;01/01/2027;04/12/2026;13,53;13,65;990,97;990,39;990,39",
        "Tesouro Prefixado;01/01/2028;04/12/2026;13,77;13,89;871,34;869,92;869,92",
        "Tesouro Prefixado;01/01/2029;04/12/2026;14,03;14,15;763,87;761,82;761,82",
        "Tesouro Prefixado;01/01/2031;04/12/2026;14,41;14,53;580,52;577,76;577,76",
        "Tesouro Prefixado com Juros Semestrais;01/01/2037;04/12/2026;14,61;14,73;815,71;810,36;810,36",
    )
    private val tagB = listOf(
        "Tesouro Prefixado;01/01/2027;03/12/2026;13,50;13,65;990,97;990,39;990,39",
        "Tesouro Prefixado;01/01/2028;03/12/2026;13,80;13,89;871,34;869,92;869,92",
        "Tesouro Prefixado;01/01/2029;03/12/2026;14,00;14,15;763,87;761,82;761,82",
    )
    private val alt = listOf("Tesouro Prefixado;01/01/2027;01/01/2025;12,00;12,10;1;1;1", "Tesouro Prefixado;01/01/2028;01/01/2025;12,50;12,60;1;1;1")

    @Test
    fun brazilCurveOnFullYears() {
        val ab = LocalDate.of(2026, 1, 1).toEpochDay()
        val k = ZusatzKurven.brazilCurves((listOf(kopf) + tagA + tagB + alt).asSequence(), ab)
        // Selic does not count, the rows before ab are not read, oldest curve first
        assertEquals(listOf(LocalDate.of(2026, 12, 3).toEpochDay(), LocalDate.of(2026, 12, 4).toEpochDay()), k.map { it.tag })
        val heute = k.last()
        assertEquals(13.7516, heute.valueFor(365)!!, 1e-3)
        assertEquals(14.5113, heute.valueFor(1825)!!, 1e-3)
        assertEquals(14.6085, heute.valueFor(3650)!!, 1e-3)
        // the previous day only reaches to 2029 (about 759 days): one and two years, no third
        assertEquals(listOf(365, 730), k.first().punkte.map { it.tage })
        assertNull(k.first().valueFor(1095))
    }

    @Test
    fun brazilTooFewPoints() {
        assertNull(ZusatzKurven.brazilCurve(1, mapOf(100 to 10.0)))
        assertTrue(ZusatzKurven.brazilCurves(sequenceOf(kopf, "Tesouro Selic;01/03/2031;04/12/2026;0,12;0,13;1;1;1"), 0).isEmpty())
    }
}
