package app.tryfolio.engine

import app.tryfolio.i18n.BranchenPeerTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [08.12. 0.88] peer band: absurd distances as "far above", direction of the rank, bundled SIC mapping instead of the SEC's industry list.
class Fassung0812PeerKleinfehlerTest {

    @Test fun gapBelowLimitStaysNumber() {
        assertEquals(BranchenPeer.Lage.UEBER, BranchenPeer.situationOf(299.0))
        assertEquals(BranchenPeer.Lage.UEBER, BranchenPeer.situationOf(300.0))
        assertEquals(BranchenPeer.Lage.UNTER, BranchenPeer.situationOf(-80.0))
        assertEquals(BranchenPeer.Lage.GLEICH, BranchenPeer.situationOf(0.2))
    }

    @Test fun gapAboveLimitIsFar() {
        assertEquals(BranchenPeer.Lage.WEIT_UEBER, BranchenPeer.situationOf(2520.0))
        assertEquals(BranchenPeer.Lage.WEIT_UEBER, BranchenPeer.situationOf(300.1))
        assertEquals(BranchenPeer.Lage.WEIT_UNTER, BranchenPeer.situationOf(-700.0))
    }

    @Test fun newTextsInBothLanguagesWithSameKeys() {
        assertEquals(BranchenPeerTexte.keyOf(true), BranchenPeerTexte.keyOf(false))
        for (k in listOf("peer.lage.weit.ueber", "peer.lage.weit.unter", "rang.richtung.niedrig", "rang.richtung.hoch")) {
            assertTrue(k, BranchenPeerTexte.text(true, k).isNotBlank())
            assertTrue(k, BranchenPeerTexte.text(false, k).isNotBlank())
        }
        assertFalse(BranchenPeerTexte.text(true, "peer.lage.weit.ueber", listOf("2025")).contains("%"))
        assertEquals("Platz 1 = günstigste", BranchenPeerTexte.text(true, "rang.richtung.niedrig"))
        assertEquals("Rank 1 = highest", BranchenPeerTexte.text(false, "rang.richtung.hoch"))
        assertTrue(BranchenPeerTexte.text(true, "rang.eigen", listOf("12,3", "2025", "Platz 1 = höchste")).endsWith("Platz 1 = höchste"))
    }

    private val datei = """
        # Zuordnung
        # vollstaendig: ja
        320193,3571
        1067983,6022
        70858,6021
        789019,7372
        kaputt
        5,12
    """.trimIndent()

    @Test fun parsingAssignmentOnlyWithCompleteFlag() {
        val z = BranchenPeer.parseSicMapping(datei)
        assertNotNull(z)
        assertEquals(4, z!!.sic.size)
        assertEquals("3571", z.sic[320193L])
        assertNull(BranchenPeer.parseSicMapping(datei.replace("ja", "nein")))
        assertNull(BranchenPeer.parseSicMapping(""))
    }

    @Test fun assignmentBySicPrefix() {
        val z = BranchenPeer.parseSicMapping(datei)!!
        assertEquals(listOf(320193L), BranchenPeer.ciksFromMapping(z, "3571"))
        assertEquals(listOf(70858L, 1067983L), BranchenPeer.ciksFromMapping(z, "602"))
        assertEquals(listOf(70858L, 1067983L), BranchenPeer.ciksFromMapping(z, "60"))
        assertEquals(emptyList<Long>(), BranchenPeer.ciksFromMapping(z, "9999"))
        assertEquals(emptyList<Long>(), BranchenPeer.ciksFromMapping(z, ""))
    }
}
