package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung078SelbstabrufTest {

    // The browser pages from „Selbst anstoßen“ (trigger yourself) are under „Nur zum Ansehen“ (view only), with name and content in both languages.
    @Test fun browserSeitenStehenUnterNurAnsehen() {
        val neu = listOf("lme", "comex", "fbx", "baltic", "finra")
        val liste = NUR_ANSEHEN.associateBy { it.id }
        // Trinidad and Tobago is an index source (912), no longer twice under Nur zum Ansehen
        assertEquals(17, NUR_ANSEHEN.size)
        assertEquals(NUR_ANSEHEN.size, liste.size)
        assertEquals(Anstossen.LME_BERICHT, liste.getValue("lme").url)
        assertEquals(Anstossen.FBX, liste.getValue("fbx").url)
        assertEquals(Anstossen.BALTIC, liste.getValue("baltic").url)
        assertEquals(Anstossen.FINRA_MARGIN, liste.getValue("finra").url)
        // Warehouse, freight and margin open as before in the default browser
        assertTrue(neu.all { liste.getValue(it).extern })
        assertTrue(NUR_ANSEHEN.filter { it.id !in neu }.none { it.extern })
        for (sprache in listOf(Lang.DE, Lang.EN)) {
            I18n.lang = sprache
            for (q in NUR_ANSEHEN) {
                assertTrue(q.id, S.saAnsehenName(q.id) != q.id)
                assertTrue(q.id, S.saAnsehenInhalt(q.id).isNotBlank())
            }
        }
        I18n.lang = Lang.DE
    }

    // In „Selbst anstoßen“ the one row for self-fetch remains in the group browser.
    @Test fun selbstAnstossenBehaeltEineZeile() {
        assertEquals(listOf(Anstossen.Eintrag.SELBSTABRUF), Anstossen.eintraege(Anstossen.Gruppe.BROWSER))
    }
}
