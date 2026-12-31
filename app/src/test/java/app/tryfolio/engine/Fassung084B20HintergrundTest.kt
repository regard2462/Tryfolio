package app.tryfolio.engine

import app.tryfolio.ui.HintergrundReihenfolge
import app.tryfolio.ui.HintergrundSlot
import app.tryfolio.ui.SlotZustand
import app.tryfolio.ui.jumpTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// [0.84 B20 & B21] fixed, deterministic order of the background sections independent of the loading order
// and smaller font for subcategories everywhere.
class Fassung084B20HintergrundTest {

    private fun uiSourceFile(name: String): String {
        val f = listOf(
            File("src/main/java/app/tryfolio/ui/$name"),
            File("app/src/main/java/app/tryfolio/ui/$name"),
            File("../app/src/main/java/app/tryfolio/ui/$name"),
        ).first { it.exists() }
        return f.readText()
    }

    @Test
    fun orderIsIndependentOfLoadingOrder() {
        val erwartet = listOf("trends", "handelnde", "sec-eigen", "halter", "struktur")
        // item 5, then 3, then 1, then 4, then 2 loaded
        val ladeReihenfolgeA = linkedMapOf(
            "struktur" to "M5",
            "sec-eigen" to "M3",
            "trends" to "M1",
            "halter" to "M4",
            "handelnde" to "M2",
        )
        // loaded backwards
        val ladeReihenfolgeB = linkedMapOf(
            "struktur" to "M5",
            "halter" to "M4",
            "sec-eigen" to "M3",
            "handelnde" to "M2",
            "trends" to "M1",
        )
        // loaded forwards
        val ladeReihenfolgeC = linkedMapOf(
            "trends" to "M1",
            "handelnde" to "M2",
            "sec-eigen" to "M3",
            "halter" to "M4",
            "struktur" to "M5",
        )

        assertEquals(erwartet, HintergrundReihenfolge.sortModels(ladeReihenfolgeA).map { it.first })
        assertEquals(erwartet, HintergrundReihenfolge.sortModels(ladeReihenfolgeB).map { it.first })
        assertEquals(erwartet, HintergrundReihenfolge.sortModels(ladeReihenfolgeC).map { it.first })
        assertEquals(erwartet, HintergrundReihenfolge.sortIds(listOf("struktur", "sec-eigen", "trends", "halter", "handelnde")))
    }

    @Test
    fun incrementalLoadingWithLateFirstSectionKeepsSlots() {
        val aktiv = listOf("struktur", "halter", "sec-eigen", "handelnde", "trends")

        // step 1: item 5 (struktur) finishes first, items 1 to 4 are still loading
        val s1 = HintergrundReihenfolge.visibleSlots(
            aktiveIds = aktiv,
            geladen = setOf("struktur"),
            fertig = setOf("struktur"),
        )
        assertEquals(
            listOf(
                HintergrundSlot("trends", SlotZustand.LAEDT),
                HintergrundSlot("handelnde", SlotZustand.LAEDT),
                HintergrundSlot("sec-eigen", SlotZustand.LAEDT),
                HintergrundSlot("halter", SlotZustand.LAEDT),
                HintergrundSlot("struktur", SlotZustand.BEREIT),
            ),
            s1,
        )

        // step 2: item 3 (sec-eigen) done with data, item 2 (handelnde) done without data
        val s2 = HintergrundReihenfolge.visibleSlots(
            aktiveIds = aktiv,
            geladen = setOf("struktur", "sec-eigen"),
            fertig = setOf("struktur", "sec-eigen", "handelnde"),
        )
        assertEquals(
            listOf(
                HintergrundSlot("trends", SlotZustand.LAEDT),
                HintergrundSlot("sec-eigen", SlotZustand.BEREIT),
                HintergrundSlot("halter", SlotZustand.LAEDT),
                HintergrundSlot("struktur", SlotZustand.BEREIT),
            ),
            s2,
        )

        // step 3: item 1 (trends) finishes late and fills its fixed first slot
        val s3 = HintergrundReihenfolge.visibleSlots(
            aktiveIds = aktiv,
            geladen = setOf("struktur", "sec-eigen", "trends"),
            fertig = setOf("struktur", "sec-eigen", "handelnde", "trends"),
        )
        assertEquals(
            listOf(
                HintergrundSlot("trends", SlotZustand.BEREIT),
                HintergrundSlot("sec-eigen", SlotZustand.BEREIT),
                HintergrundSlot("halter", SlotZustand.LAEDT),
                HintergrundSlot("struktur", SlotZustand.BEREIT),
            ),
            s3,
        )

        // step 4: item 4 (halter) finishes last
        val s4 = HintergrundReihenfolge.visibleSlots(
            aktiveIds = aktiv,
            geladen = setOf("struktur", "sec-eigen", "trends", "halter"),
            fertig = setOf("struktur", "sec-eigen", "handelnde", "trends", "halter"),
        )
        assertEquals(
            listOf(
                HintergrundSlot("trends", SlotZustand.BEREIT),
                HintergrundSlot("sec-eigen", SlotZustand.BEREIT),
                HintergrundSlot("halter", SlotZustand.BEREIT),
                HintergrundSlot("struktur", SlotZustand.BEREIT),
            ),
            s4,
        )
    }

    @Test
    fun allJumpTargetIdsAreUniqueInCanonicalOrder() {
        val liste = HintergrundReihenfolge.HINTERGRUND_REIHENFOLGE
        assertEquals("Keine doppelten Abschnitts-IDs in HINTERGRUND_REIHENFOLGE", liste.size, liste.distinct().size)
        for (ziel in jumpTargets()) {
            for (id in ziel.ids) {
                assertTrue("ID '$id' aus jumpTargets fehlt in HINTERGRUND_REIHENFOLGE", id in liste)
            }
        }
    }

    @Test
    fun instrumentScreenUsesCanonicalOrderAndSubcategoryScope() {
        val screen = uiSourceFile("InstrumentScreen.kt")
        assertTrue(screen.contains("HintergrundReihenfolge.HINTERGRUND_REIHENFOLGE"))
        assertTrue(screen.contains("UnterkategorieScope(this).backgroundSections("))

        val components = uiSourceFile("Components.kt")
        assertTrue(components.contains("fun smallHeadingStyle()"))
        assertTrue(components.contains("fun SubcategoryContent("))

        val kern = uiSourceFile("KernAbschnitt.kt")
        assertTrue(kern.contains("if (gross) largeHeadingStyle() else smallHeadingStyle()"))

        val finanzen = uiSourceFile("FinancialsSheet.kt")
        assertTrue(finanzen.contains("SubcategoryContent"))

        val detail = uiSourceFile("BewertungKennzahlen.kt")
        assertTrue(detail.contains("SubcategoryContent"))

        val abh = uiSourceFile("AbhaengigkeitenKarte.kt")
        assertTrue(abh.contains("UnterkategorieScope(this).listSection(merker, \"abh\")"))

        val bullBear = uiSourceFile("BullBearKarte.kt")
        assertTrue(bullBear.contains("UnterkategorieScope(this).listSection(merker, \"chancen\")"))
    }
}
