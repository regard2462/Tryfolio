package app.tryfolio.engine

import app.tryfolio.i18n.ZyklenWirkung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Gut für und schlecht für: jede Phase jedes Zyklus hat beide Zeilen in beiden Sprachen
class ZyklenWirkungTest {

    @Test
    fun jedePhaseHatGutUndSchlecht() {
        var n = 0
        for (d in ZyklenKatalog.ALLE) {
            val arten = if (d.quelle == ZyklenKatalog.Quelle.CLI) ZyklenKatalog.CLI_PHASEN else listOf(d.steigend, d.fallend)
            for (a in arten) for (de in listOf(true, false)) {
                val p = ZyklenWirkung.paar(de, d.id, a)
                assertTrue("${d.id}.$a $de", p != null && p.gut.isNotBlank() && p.schlecht.isNotBlank())
                assertFalse("${d.id}.$a Mittelpunkt", (p!!.gut + p.schlecht).contains('·') || (p.gut + p.schlecht).contains('—'))
                n++
            }
        }
        assertEquals(n / 2, ZyklenWirkung.schluessel(true).size)
        assertEquals(ZyklenWirkung.schluessel(true), ZyklenWirkung.schluessel(false))
    }
}
