package app.tryfolio.engine

import app.tryfolio.market.Fda
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 0.80: shortening and summary of the FDA data for display.
class Fassung080FdaAnzeigeTest {
    private val wegovy1 = "Wegovy (semaglutide) Injection, 1 mg/0.5 mL, 4 Single-Dose Prefilled Pens, Manufactured by: Novo Nordisk A/S, NDC 0169-4524-14"
    private val wegovy05 = "Wegovy (semaglutide) Injection, 0.5 mg/0.5 mL, 4 Single-Dose Prefilled Pens, Manufactured by: Novo Nordisk A/S, NDC 0169-4505-14"
    private val grund = "Presence of Particulate Matter: visible particles were found in a small number of prefilled pens during routine inspection."

    private fun productRecall(nr: String, produkt: String, g: String = grund, tag: String = "2026-09-30", klasse: Int = 2, geraet: Boolean = false) =
        Fda.Rueckruf(nr, klasse, produkt, g, tag, true, geraet)

    @Test fun brandInNormalSpelling() {
        assertEquals("Awiqli FlexTouch", FdaAnzeige.brandName("AWIQLI FLEXTOUCH"))
        assertEquals("Wegovy", FdaAnzeige.brandName("WEGOVY"))
        assertEquals("Mounjaro KwikPen", FdaAnzeige.brandName("MOUNJARO KWIKPEN"))
        assertEquals("Zepbound XR", FdaAnzeige.brandName("ZEPBOUND XR"))
        // Mixed case stays
        assertEquals("iPhone Pen", FdaAnzeige.brandName("iPhone Pen"))
    }

    @Test fun activeIngredientOnlyCapitalized() {
        assertEquals("Insulin degludec", FdaAnzeige.ingredientName("INSULIN DEGLUDEC"))
    }

    @Test fun productNameUpToCommaWithStrength() {
        assertEquals("Wegovy", FdaAnzeige.fdaProductName(wegovy1))
        assertEquals("1 mg/0.5 mL", FdaAnzeige.strengthOf(wegovy1))
        assertEquals("0.5 mg/0.5 mL", FdaAnzeige.strengthOf(wegovy05))
    }

    @Test fun productNameWithoutStrengthAndDosageForm() {
        assertEquals("Insulin Aspart", FdaAnzeige.fdaProductName("Insulin Aspart Injection 100 units/mL"))
        assertEquals("Metformin", FdaAnzeige.fdaProductName("Metformin Hydrochloride Tablets USP, 500 mg, 100 count").substringBefore(' '))
        assertNull(FdaAnzeige.strengthOf("Blutzuckermessgeraet, Modell 5"))
    }

    @Test fun devicesKeepModelDesignation() {
        assertEquals("Medtronic 780G Insulin Pump", FdaAnzeige.fdaProductName("Medtronic 780G Insulin Pump, Model MMT-1895", geraet = true))
    }

    @Test fun longNameBreaksAtWordBoundaryWithoutEllipsis() {
        val n = FdaAnzeige.fdaProductName("Extended Release Combination Antiretroviral Therapy Kit Version, extra")
        assertTrue(n.length <= 40)
        assertFalse(n.contains("…") || n.contains("..."))
        assertTrue("Extended Release Combination Antiretroviral Therapy Kit Version".startsWith(n))
    }

    @Test fun reasonUpToTheColon() {
        assertEquals("Presence of Particulate Matter", FdaAnzeige.shortRecallReason(grund))
    }

    @Test fun reasonWithoutColonFirstSentenceShortened() {
        val g = "Product was mislabeled with the wrong strength on the carton. Other text follows here."
        assertEquals("Product was mislabeled with the wrong strength on the carton", FdaAnzeige.shortRecallReason(g))
        val lang = "Lack of assurance of sterility because the manufacturer failed to validate the sterilization cycle of the filling line used for several batches"
        val k = FdaAnzeige.shortRecallReason(lang)
        assertTrue(k.length <= 70)
        assertTrue(lang.startsWith(k))
        assertFalse(k.endsWith(" ") || k.endsWith(","))
        assertFalse(k.contains("…"))
    }

    @Test fun shorteningKeepsShortTextAndRemovesTrailingFiller() {
        assertEquals("Kurzer Text", FdaAnzeige.trimDown("Kurzer Text", 20))
        assertEquals("Kontamination", FdaAnzeige.trimDown("Kontamination der Fertigspritze", 20))
        assertEquals("Lack of sterility", FdaAnzeige.trimDown("Lack of sterility and the rest", 22))
    }

    @Test fun identicalRecallsBecomeOneRow() {
        val z = FdaAnzeige.recallRows(listOf(productRecall("D-1", wegovy1), productRecall("D-2", wegovy05)))
        assertEquals(1, z.size)
        assertEquals("Wegovy", z[0].name)
        assertEquals(2, z[0].packungen)
        assertNull(z[0].staerke)
        assertEquals("Presence of Particulate Matter", z[0].grund)
        assertEquals(2, z[0].beschreibungen.size)
    }

    @Test fun singleRecallKeepsStrength() {
        val z = FdaAnzeige.recallRows(listOf(productRecall("D-1", wegovy1)))
        assertEquals("1 mg/0.5 mL", z.single().staerke)
        assertEquals(1, z.single().packungen)
    }

    @Test fun differentDayOrReasonStaysSeparate() {
        val z = FdaAnzeige.recallRows(listOf(
            productRecall("D-1", wegovy1),
            productRecall("D-2", wegovy05, tag = "2026-10-05"),
            productRecall("D-3", wegovy05, g = "CGMP Deviations: records missing"),
        ))
        assertEquals(3, z.size)
    }

    @Test fun sortedByClassThenNewestFirst() {
        val z = FdaAnzeige.recallRows(listOf(
            productRecall("D-1", "Alpha, 1 mg", klasse = 3, tag = "2026-10-01"),
            productRecall("D-2", "Beta, 1 mg", klasse = 1, tag = "2026-01-01"),
            productRecall("D-3", "Gamma, 1 mg", klasse = 2, tag = "2026-02-01"),
            productRecall("D-4", "Delta, 1 mg", klasse = 2, tag = "2026-05-01"),
            productRecall("D-5", "Eta, 1 mg", klasse = 0, tag = "2026-11-01"),
        ))
        assertEquals(listOf("Beta", "Delta", "Gamma", "Alpha", "Eta"), z.map { it.name })
    }

    @Test fun approvalsOfSameBrandInOneRow() {
        val l = listOf(
            Fda.Zulassung("BLA1", "AWIQLI FLEXTOUCH", "INSULIN ICODEC", Fda.Art.NEU, "2026-03-10", true),
            Fda.Zulassung("BLA1", "AWIQLI FLEXTOUCH", "INSULIN ICODEC", Fda.Art.ANWENDUNG, "2026-08-02", false),
            Fda.Zulassung("NDA2", "OZEMPIC", "SEMAGLUTIDE", Fda.Art.ANWENDUNG, "2026-06-01", false),
        )
        val z = FdaAnzeige.approvalRows(l)
        assertEquals(2, z.size)
        assertEquals("Awiqli FlexTouch", z[0].marke)
        assertEquals(2, z[0].anzahl)
        assertEquals("2026-08-02", z[0].tag)
        assertEquals(listOf(Fda.Art.NEU, Fda.Art.ANWENDUNG), z[0].arten)
        assertTrue(z[0].vorrang)
        assertEquals("Insulin icodec", z[0].wirkstoff)
        assertEquals("Ozempic", z[1].marke)
    }

    @Test fun approvalWithoutBrandUsesActiveIngredient() {
        val z = FdaAnzeige.approvalRows(listOf(Fda.Zulassung("NDA9", "", "SEMAGLUTIDE", Fda.Art.ORIGINAL, "2026-04-01", false)))
        assertEquals("Semaglutide", z.single().marke)
        assertEquals("", z.single().wirkstoff)
    }

    @Test fun axisTwelveCalendarMonths() {
        val a = FdaAnzeige.axisFor(LocalDate.of(2026, 11, 14))
        assertEquals(LocalDate.of(2025, 12, 1), a.von)
        assertEquals(365, a.tage)
        assertEquals(LocalDate.of(2026, 3, 1), a.monthOf(3))
    }

    @Test fun positionOnTheAxis() {
        val a = FdaAnzeige.axisFor(LocalDate.of(2026, 11, 14))
        val anfang = FdaAnzeige.position("2025-12-01", a)
        val ende = FdaAnzeige.position("2026-11-30", a)
        assertNotNull(anfang); assertNotNull(ende)
        assertTrue(anfang!! < 0.01f)
        assertTrue(ende!! > 0.99f)
        assertNull(FdaAnzeige.position("2025-11-30", a))
        assertNull(FdaAnzeige.position("2026-12-01", a))
        assertNull(FdaAnzeige.position("kein Datum", a))
        val mitte = FdaAnzeige.position("2026-06-01", a)!!
        assertTrue(mitte > 0.4f && mitte < 0.6f)
    }
}
