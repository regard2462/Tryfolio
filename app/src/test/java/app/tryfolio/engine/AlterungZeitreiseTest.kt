package app.tryfolio.engine

import app.tryfolio.market.Aktualisierung
import app.tryfolio.market.Daten
import app.tryfolio.market.Quellen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

// Time travel with the real bundled files: clock set forward by one, three and five years. Nothing crashes, no list
// runs silently empty, every maintained content shows its date or disappears, and the app reports its age.
class AlterungZeitreiseTest {

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    @Before fun vorbereiten() {
        Daten.assetLeser = { asset(it).readBytes() }
        Daten.fuerTest()
    }

    @After fun zurueck() {
        Daten.assetLeser = { error("kein Asset") }
        Daten.fuerTest()
        Uhr.vorstellenTage(0)
        Quellen.fuerTest(null)
    }

    private val jahre = listOf(1, 3, 5)

    @Test fun appMeldetIhrAlter() {
        for (j in jahre) {
            Uhr.vorstellenTage(365L * j)
            val stufe = Aktualisierung.alterStufe(Aktualisierung.alterMonate(Uhr.jetzt()))
            assertEquals("Nach $j Jahren", if (j == 1) 12 else 24, stufe)
        }
    }

    @Test fun strukturenBleibenMitStandOderKennzeichnung() {
        val frisch = Daten.strukturen()!!
        assertTrue(frisch.l.size > 150)
        for (j in jahre) {
            Uhr.vorstellenTage(365L * j)
            val s = Daten.strukturen()!!
            // The same countries with the same problems, only marked
            assertEquals(frisch.l.keys, s.l.keys)
            assertEquals(frisch.l.values.sumOf { it.size }, s.l.values.sumOf { it.size })
            val text = s.l.values.first().first().d.de
            assertTrue("Nach $j Jahren: $text", text.contains("Stand") || text.startsWith("Veraltet"))
        }
    }

    @Test fun laenderdatenTragenIhrenStand() {
        val roh = LaenderDaten.lesen(Daten.text("globus/laenderdaten.json"), true)!!
        assertTrue(roh.laender.size > 150)
        for (j in jahre) {
            Uhr.vorstellenTage(365L * j)
            val d = LaenderDaten.gealtert(roh, true, Uhr.jetzt())
            assertEquals(roh.laender.size, d.laender.size)
            val de = d.laender.getValue("DE")
            assertTrue(de.oberhaupt.orEmpty(), de.oberhaupt.orEmpty().contains("(Stand "))
            assertNotNull(de.hauptstadt)
        }
    }

    @Test fun durchbruecheBehaltenRueckblickUndLassenLagebilderAuslaufen() {
        val inh = Durchbrueche.lesenInhalt(Daten.text(Durchbrueche.INHALT_DATEI))!!
        val lagen = inh.themen.sumOf { it.w.size }
        val rueck = inh.themen.sumOf { it.r.size }
        assertTrue(lagen > 0 && rueck > 0)
        for (j in jahre) {
            Uhr.vorstellenTage(365L * j)
            val jetzt = Uhr.jetzt()
            val blocks = Durchbrueche.ansicht(inh, emptyList(), jetzt)
            // The look back keeps the topics alive, nothing is empty without explanation
            assertTrue(blocks.isNotEmpty())
            val l = blocks.sumOf { it.inhalt?.w?.size ?: 0 }
            if (j >= 3) assertEquals("Lagebilder nach $j Jahren", 0, l) else assertEquals(lagen, l)
            assertTrue(blocks.sumOf { it.inhalt?.r?.size ?: 0 } == rueck)
            // Expected items end via the expiry month
            assertTrue(blocks.sumOf { it.erwartet(jetzt).size } <= inh.themen.sumOf { it.e.size })
        }
    }

    @Test fun jederGepflegteInhaltHatNachDerSchwelleStandOderIstWeg() {
        val m = Datenbuendel.manifestLesen(Daten.text("daten/manifest.json"))!!
        for (j in jahre) {
            Uhr.vorstellenTage(365L * j)
            for ((name, d) in m.dateien) {
                assertEquals(d.stand, Daten.stand(name))
                val z = Daten.alter(name)
                val p = Alter.profilFuer(name)
                val monate = Alter.monate(d.stand, Uhr.jetzt())
                if (monate >= p.warnenMonate) assertFalse("$name nach $j Jahren", z == Alter.Zustand.FRISCH)
            }
        }
    }

    @Test fun regierungUndKongressNachJahren() {
        for (j in jahre) {
            Uhr.vorstellenTage(365L * j)
            val heute = Uhr.heute().toString()
            // Office: after the end of the term (20.01.2029) it counts as over, after three years always
            if (j >= 3) assertTrue(app.tryfolio.market.RegierungOge.Amt().vorbei(heute))
            assertTrue(app.tryfolio.market.RegierungOge.ogeVermoegenSuchen(Uhr.heute().year).size >= 3)
            assertTrue(app.tryfolio.market.Behoerden.gesetzAdresse("S. 1", Uhr.heute().year)!!.contains("-congress/"))
        }
    }
}
