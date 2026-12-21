package app.tryfolio.engine

import app.tryfolio.i18n.EntnahmeTexte
import app.tryfolio.i18n.FaktorTexte
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Withdrawal plan, factors and finance knowledge: rounded target assets, texts in both languages, topic list without questions.
class Fassung078EntnahmeplanTexteTest {
    private fun datei(vararg orte: String) = orte.map { File(it) }.first { it.exists() }
    private fun asset(name: String) = datei("src/main/assets/$name", "app/src/main/assets/$name", "../app/src/main/assets/$name").readText(Charsets.UTF_8)

    @Test fun zielvermoegenGerundet() {
        assertEquals(755_000.0, Entnahmeplan.zielAnzeige(754_881.0), 0.0)
        assertEquals(1_250_000.0, Entnahmeplan.zielAnzeige(1_249_600.0), 0.0)
        assertEquals(10_000.0, Entnahmeplan.zielAnzeige(10_499.0), 0.0)
        assertEquals(11_000.0, Entnahmeplan.zielAnzeige(10_501.0), 0.0)
        // below 10,000 to 100
        assertEquals(9_400.0, Entnahmeplan.zielAnzeige(9_449.0), 0.0)
        assertEquals(0.0, Entnahmeplan.zielAnzeige(0.0), 0.0)
    }

    @Test fun texteInBeidenSprachen() {
        assertEquals(EntnahmeTexte.schluessel(true), EntnahmeTexte.schluessel(false))
        assertEquals(FaktorTexte.schluessel(true), FaktorTexte.schluessel(false))
        for (k in listOf("start.wertpapiere", "start.gesamt", "start.ziel", "start.eigen", "ziel.gewinn", "ziel.gewinnHint")) {
            assertTrue(k, k in EntnahmeTexte.schluessel(true))
            for (d in listOf(true, false)) assertTrue("$k $d", EntnahmeTexte.text(d, k).isNotBlank())
        }
        assertEquals("Davon Kursgewinn", EntnahmeTexte.text(true, "ziel.gewinn"))
        assertEquals("Of which price gain", EntnahmeTexte.text(false, "ziel.gewinn"))
        for (k in listOf("alpha.titel", "alpha.ueber", "alpha.unter", "alpha.belegt", "alpha.offen", "erklaert", "beitrag.rest", "hinweis")) {
            for (d in listOf(true, false)) {
                val t = FaktorTexte.text(d, k)
                assertTrue("$k $d", t.isNotBlank())
                listOf("—", "–", "…").forEach { assertFalse("$k: $it", t.contains(it)) }
            }
        }
        // Technical term only behind the info icon
        assertFalse(FaktorTexte.text(true, "alpha.titel").contains("Alpha"))
        assertTrue(FaktorTexte.text(true, "alpha.info").contains("Alpha"))
    }

    private fun module(roh: String) = Json.parseToJsonElement(roh).jsonObject.getValue("module").jsonArray.map { it.jsonObject }

    // The topic list and the quiz use the same index: title per topic present in both languages, same identifiers
    @Test fun themenlisteDeEn() {
        val de = module(asset("finanzwissen/data/kurs.json"))
        val en = module(asset("finanzwissen/data/en/kurs.json"))
        assertEquals(de.map { it.getValue("id").jsonPrimitive.content }, en.map { it.getValue("id").jsonPrimitive.content })
        for (m in de + en) assertTrue(m.getValue("titel").jsonPrimitive.content.isNotBlank())
        assertEquals("Geld, Zins und Zeit", de.first().getValue("titel").jsonPrimitive.content)
    }

    // Finance knowledge does without questions: no more question files in the package
    @Test fun ohneFragen() {
        for (sprache in listOf("", "en/")) assertTrue(datei("src/main/assets/finanzwissen/data", "app/src/main/assets/finanzwissen/data", "../app/src/main/assets/finanzwissen/data").let { !java.io.File(it, "${sprache}fragen.json").exists() })
        assertFalse(asset("finanzwissen/js/ansichten.js").contains("K.t('Frage {0} von {1}'"))
    }
}
