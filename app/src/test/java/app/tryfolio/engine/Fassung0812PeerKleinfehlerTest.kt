package app.tryfolio.engine

import app.tryfolio.i18n.BranchenPeerTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [08.12. 0.88] Peer-Band: absurde Abstaende als "weit darueber", Richtung des Rangs, mitgelieferte SIC-Zuordnung statt Branchenliste der SEC.
class Fassung0812PeerKleinfehlerTest {

    @Test fun abstandUnterGrenzeBleibtZahl() {
        assertEquals(BranchenPeer.Lage.UEBER, BranchenPeer.lage(299.0))
        assertEquals(BranchenPeer.Lage.UEBER, BranchenPeer.lage(300.0))
        assertEquals(BranchenPeer.Lage.UNTER, BranchenPeer.lage(-80.0))
        assertEquals(BranchenPeer.Lage.GLEICH, BranchenPeer.lage(0.2))
    }

    @Test fun abstandUeberGrenzeIstWeit() {
        assertEquals(BranchenPeer.Lage.WEIT_UEBER, BranchenPeer.lage(2520.0))
        assertEquals(BranchenPeer.Lage.WEIT_UEBER, BranchenPeer.lage(300.1))
        assertEquals(BranchenPeer.Lage.WEIT_UNTER, BranchenPeer.lage(-700.0))
    }

    @Test fun neueTexteInBeidenSprachenMitGleichenSchluesseln() {
        assertEquals(BranchenPeerTexte.schluessel(true), BranchenPeerTexte.schluessel(false))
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

    @Test fun zuordnungLesenNurMitVollstaendigKennzeichen() {
        val z = BranchenPeer.sicZuordnungLesen(datei)
        assertNotNull(z)
        assertEquals(4, z!!.sic.size)
        assertEquals("3571", z.sic[320193L])
        assertNull(BranchenPeer.sicZuordnungLesen(datei.replace("ja", "nein")))
        assertNull(BranchenPeer.sicZuordnungLesen(""))
    }

    @Test fun zuordnungNachSicAnfang() {
        val z = BranchenPeer.sicZuordnungLesen(datei)!!
        assertEquals(listOf(320193L), BranchenPeer.ciksAusZuordnung(z, "3571"))
        assertEquals(listOf(70858L, 1067983L), BranchenPeer.ciksAusZuordnung(z, "602"))
        assertEquals(listOf(70858L, 1067983L), BranchenPeer.ciksAusZuordnung(z, "60"))
        assertEquals(emptyList<Long>(), BranchenPeer.ciksAusZuordnung(z, "9999"))
        assertEquals(emptyList<Long>(), BranchenPeer.ciksAusZuordnung(z, ""))
    }
}
