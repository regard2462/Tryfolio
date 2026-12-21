package app.tryfolio

import app.tryfolio.engine.Fruehwarnung
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Steckbriefe
import app.tryfolio.i18n.Steckbrief083Texte
import app.tryfolio.ui.SB_ALTMAN_ZONEN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.83: profiles of the analysis systems. Each of the 29 systems has name, developer, level, key figure or none, sources and
// complete texts in DE and EN. Portraits only with a free license. The figures of the graphics are tied to the calculation.
class Fassung083SteckbriefTest {

    private val ids = listOf(
        "levermann", "piotroski", "altman", "beneish", "dcf", "graham_zahl", "graham_formel", "netnet", "epv", "gordon", "residual",
        "lynch", "bewertung_eigen", "magicformula", "finder_graham", "accruals", "sharpe_sortino", "finder_neff", "finder_fisher",
        "finder_dreman", "finder_oshaughnessy", "finder_canslim", "finder_gallea", "rule40", "blasen_buffett", "blasen_cape", "sahm",
        "zinskurve", "bullbear",
    )

    // People with a free image according to research (CC license or public domain)
    private val mitPortrait = setOf(
        "Benjamin Graham", "John B. Neff", "James P. O'Shaughnessy", "William F. Sharpe", "Warren Buffett", "Robert J. Shiller",
        "John Y. Campbell", "Claudia Sahm", "Frederic S. Mishkin",
    )

    private fun t(deutsch: Boolean, k: String) = Steckbrief083Texte.text(deutsch, k)

    @Test
    fun jedesSystemIstVollstaendig() {
        assertEquals(ids.size, Steckbriefe.alle.size)
        assertEquals(ids.toSet(), Steckbriefe.alle.map { it.id }.toSet())
        for (de in listOf(true, false)) for (id in ids) {
            val e = Steckbriefe.von(id)!!
            for (k in listOf("name", "von", "wozu", "stufe")) assertTrue("$id.$k fehlt ($de)", t(de, "$id.$k").isNotBlank())
            assertTrue("$id ohne Quelle", e.quellen.isNotEmpty())
            assertTrue("$id: Quelle ohne Adresse", e.quellen.all { it.url.startsWith("http") && it.titel.isNotBlank() })
            assertTrue("$id: Grenzen 1 bis 3", e.grenzen in 1..3)
            for (i in 1..e.grenzen) assertTrue("$id.g$i fehlt ($de)", t(de, "$id.g$i").isNotBlank())
            if (e.hatKernzahl) for (k in listOf("zahl", "kern", "kernq")) assertTrue("$id.$k fehlt ($de)", t(de, "$id.$k").isNotBlank())
            else assertTrue("$id: Kernzahl ohne Flag", t(de, "$id.zahl").isEmpty())
            if (id != "bullbear") assertTrue("$id ohne Entwickler", e.personen.isNotEmpty())
        }
    }

    @Test
    fun kernzahlenWieInDerRecherche() {
        val mit = Steckbriefe.alle.filter { it.hatKernzahl }.map { it.id }.toSet()
        assertEquals(
            setOf("piotroski", "altman", "beneish", "dcf", "netnet", "residual", "magicformula", "finder_graham", "accruals", "sharpe_sortino",
                "finder_oshaughnessy", "blasen_cape", "sahm", "zinskurve"),
            mit,
        )
        assertEquals("23 %", t(true, "piotroski.zahl"))
        assertEquals("84 %", t(true, "altman.zahl"))
        assertEquals("36 %", t(true, "beneish.zahl"))
        assertEquals("6 von 6", t(true, "zinskurve.zahl"))
        assertEquals(Steckbriefe.Stufe.GUT, Steckbriefe.von("zinskurve")!!.stufe)
    }

    @Test
    fun deUndEnHabenDieselbenSchluessel() {
        assertEquals(Steckbrief083Texte.schluessel(true), Steckbrief083Texte.schluessel(false))
        for (de in listOf(true, false)) for (k in Steckbrief083Texte.schluessel(de)) assertTrue("$k leer ($de)", t(de, k).isNotBlank())
    }

    @Test
    fun keineGedankenstricheOderSemikolons() {
        for (de in listOf(true, false)) for (k in Steckbrief083Texte.schluessel(de)) {
            val s = t(de, k)
            assertFalse("$k: Geviertstrich", s.contains('—'))
            assertFalse("$k: Halbgeviertstrich", s.contains('–'))
            assertFalse("$k: Semikolon", s.contains(';'))
            assertFalse("$k: Strich mit Leerzeichen", s.contains(" - "))
            assertFalse("$k: Auslassung", s.contains('…'))
        }
    }

    @Test
    fun portraitNurBeiFreierLizenz() {
        val namen = Steckbriefe.alle.flatMap { it.personen }.distinctBy { it.name }
        for (p in namen) {
            val b = p.portrait
            if (p.name in mitPortrait) {
                assertTrue("${p.name} braucht ein Portrait", b != null)
                assertTrue("${p.name}: Lizenz", b!!.lizenz.startsWith("CC") || b.lizenz == "Public domain")
                assertTrue("${p.name}: Urheber", b.urheber.isNotBlank())
                assertTrue(b.adresse.contains("Special:FilePath"))
            } else assertTrue("${p.name} darf kein Portrait haben", b == null)
        }
        assertTrue(Steckbriefe.von("blasen_cape")!!.personen.all { it.portrait != null })
    }

    @Test
    fun initialenAusVorUndNachname() {
        assertEquals("JP", Steckbriefe.von("piotroski")!!.personen.first().initialen)
        assertEquals("SL", Steckbriefe.von("levermann")!!.personen.first().initialen)
    }

    // The figures of the graphics belong to the app's calculation
    @Test
    fun zonenDerGrafikenPassenZurRechnung() {
        val (u, o) = SB_ALTMAN_ZONEN[0]
        assertEquals(Qualitaet.Zone.GEFAEHRDET, Qualitaet.zone(u - 0.01))
        assertEquals(Qualitaet.Zone.GRAU, Qualitaet.zone(u))
        assertEquals(Qualitaet.Zone.GRAU, Qualitaet.zone(o))
        assertEquals(Qualitaet.Zone.SICHER, Qualitaet.zone(o + 0.01))
        val (u2, o2) = SB_ALTMAN_ZONEN[1]
        assertEquals(Qualitaet.Zone.GEFAEHRDET, Qualitaet.zone(u2 - 0.01, Qualitaet.Fassung.ANDERE))
        assertEquals(Qualitaet.Zone.GRAU, Qualitaet.zone(u2, Qualitaet.Fassung.ANDERE))
        assertEquals(Qualitaet.Zone.SICHER, Qualitaet.zone(o2 + 0.01, Qualitaet.Fassung.ANDERE))
        assertEquals(Fruehwarnung.Ampel.GRUEN, Fruehwarnung.sahmAmpel(0.29))
        assertEquals(Fruehwarnung.Ampel.GELB, Fruehwarnung.sahmAmpel(0.3))
        assertEquals(Fruehwarnung.Ampel.ROT, Fruehwarnung.sahmAmpel(0.5))
    }
}
