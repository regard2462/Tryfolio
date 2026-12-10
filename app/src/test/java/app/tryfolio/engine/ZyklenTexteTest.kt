package app.tryfolio.engine

import app.tryfolio.i18n.ZyklenTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Texte der Zyklen: beide Sprachen, alles vorhanden, was die Oberflaeche nachschlaegt
class ZyklenTexteTest {

    private fun de(k: String) = ZyklenTexte.text(true, k)
    private fun en(k: String) = ZyklenTexte.text(false, k)

    @Test
    fun beideSprachenHabenDieselbenSchluessel() {
        assertEquals(ZyklenTexte.schluessel(true), ZyklenTexte.schluessel(false))
    }

    @Test
    fun jederZyklusHatNamenRegelUndPhasen() {
        for (d in ZyklenKatalog.ALLE) {
            for (k in listOf("z.${d.id}.name", "z.${d.id}.kurz", "z.${d.id}.regel")) {
                assertTrue(k, de(k).isNotBlank() && en(k).isNotBlank())
            }
            val arten = if (d.quelle == ZyklenKatalog.Quelle.CLI) ZyklenKatalog.CLI_PHASEN else listOf(d.steigend, d.fallend)
            for (a in arten) assertTrue("ph.$a", de("ph.$a").isNotBlank() && en("ph.$a").isNotBlank())
            for (a in d.anzeichen) assertTrue("a.${a.id}", de("a.${a.id}").isNotBlank() && en("a.${a.id}").isNotBlank())
            for (e in d.ereignisse) {
                assertTrue("ev.$e.t", de("ev.$e.t").isNotBlank() && en("ev.$e.t").isNotBlank())
                assertTrue("ev.$e.w", de("ev.$e.w").isNotBlank() && en("ev.$e.w").isNotBlank())
            }
        }
        for (k in listOf("abstand", "monat", "quartal")) {
            assertTrue(de("a.$k").isNotBlank() && de("a.$k.regel").isNotBlank() && en("a.$k.regel").isNotBlank())
        }
        // Die Schwellen im Text stimmen mit dem Katalog ueberein
        assertTrue(de("z.zins.regel").contains("1,5 Prozentpunkte"))
        assertTrue(de("z.bau.regel").contains("35 %"))
        assertTrue(de("z.ruestung.regel").contains("0,3 Prozentpunkten"))
        assertTrue(de("z.halbleiter.regel").contains("10 Prozentpunkten"))
        assertTrue(de("z.kredit.regel").contains("20 Prozentpunkten"))
        assertTrue(de("z.lager.regel").contains("4 %"))
        assertTrue(de("z.investition.regel").contains("10 %"))
        assertTrue(de("z.rohstoffe.regel").contains("25 %"))
    }

    @Test
    fun platzhalterWerdenErsetzt() {
        assertEquals("länger als 8 von 12 bisherigen", ZyklenTexte.text(true, "e.teil", "8", "12"))
        assertEquals("longer than 8 of 12 past ones", ZyklenTexte.text(false, "e.teil", "8", "12"))
        assertEquals("Zyklus: Halbleiter, Abschwung seit 7 Monaten (Schnitt 11)", ZyklenTexte.text(true, "ly.zeile", "Halbleiter", "Abschwung", "7 Monaten", "11"))
        assertTrue(!de("kopf.hint").contains("{3}"))
    }
}
