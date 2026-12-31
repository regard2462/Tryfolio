package app.tryfolio.market

import app.tryfolio.engine.Levermann
import app.tryfolio.engine.LynchTyp
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.ui.levermannScaleFor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Translation of whole texts with DeepL (direction, remembering, nothing without key), Lynch types with the established
// English names, scales of the Levermann criteria.
class Fassung079UebersetzerLynchTest {
    @Test fun translatorRemembersEveryTextAndKnowsDirection() = runBlocking {
        val k = Abrufkontingent(null)
        val formulare = ArrayList<List<Pair<String, String>>>()
        val u = Uebersetzer({ _, _, formular ->
            formulare += formular
            MarketApi.Antwort(200, """{"translations":[{"text":"Übersetzt"}]}""")
        }, k, null)
        assertNull(u.translateText("Hello", "DE", ""))
        assertTrue(formulare.isEmpty())
        assertEquals("Übersetzt", u.translateText("Hello world", "DE", "abc:fx"))
        assertEquals("EN", formulare.single().first { it.first == "source_lang" }.second)
        assertEquals("DE", formulare.single().first { it.first == "target_lang" }.second)
        assertEquals("Hello world".length.toLong(), k.stateOf(Abrufkontingent.DEEPL).first)
        // The same text costs nothing and does not ask again
        assertEquals("Übersetzt", u.translateText("Hello world", "DE", "abc:fx"))
        assertEquals("Übersetzt", u.remembered("Hello world", "DE"))
        assertEquals(1, formulare.size)
        // Other direction: German text into English
        assertEquals("Übersetzt", u.translateText("Hallo Welt", "EN-US", "abc:fx"))
        assertEquals("DE", formulare.last().first { it.first == "source_lang" }.second)
        assertEquals("EN-US", formulare.last().first { it.first == "target_lang" }.second)
        assertNull(u.remembered("Hello world", "EN-US"))
    }

    @Test fun translatorReportsErrorsWithoutCrash() = runBlocking {
        val k = Abrufkontingent(null)
        assertNull(Uebersetzer({ _, _, _ -> MarketApi.Antwort(456, "{}") }, k, null).translateText("Text", "DE", "abc:fx"))
        assertNull(Uebersetzer({ _, _, _ -> MarketApi.Antwort(403, "{}") }, Abrufkontingent(null), null).translateText("Text", "DE", "abc:fx"))
        assertNull(Uebersetzer({ _, _, _ -> MarketApi.Antwort(200, "kaputt") }, Abrufkontingent(null), null).translateText("Text", "DE", "abc:fx"))
    }

    @Test fun lynchTypesWithEstablishedNames() {
        val erwartet = mapOf(
            "LANGSAM" to "Slow Grower", "STETIG" to "Stalwart", "SCHNELL" to "Fast Grower",
            "ZYKLIKER" to "Cyclical", "TURNAROUND" to "Turnaround", "SUBSTANZ" to "Asset Play",
        )
        LynchTyp.Typ.entries.forEach {
            // In German the cyclical type is called Zykliker (common word), otherwise the English names stay
            assertEquals(if (it.name == "ZYKLIKER") "Zykliker" else erwartet.getValue(it.name), De.lyType(it.name))
            assertEquals(erwartet.getValue(it.name), En.lyType(it.name))
        }
    }

    @Test fun scalesShowCalculationThresholds() {
        val rendite = levermannScaleFor(Levermann.Kriterium.EK_RENDITE, false)!!
        assertEquals(Levermann.EK_RENDITE_SCHLECHT, rendite.schlecht, 0.0)
        assertEquals(Levermann.EK_RENDITE_GUT, rendite.gut, 0.0)
        assertTrue(rendite.gutOben)
        // P/E: low is good
        assertFalse(levermannScaleFor(Levermann.Kriterium.KGV, false)!!.gutOben)
        // Analyst opinion: contrarian sign, reversed with few analysts
        assertTrue(levermannScaleFor(Levermann.Kriterium.ANALYSTEN, false)!!.gutOben)
        assertFalse(levermannScaleFor(Levermann.Kriterium.ANALYSTEN, true)!!.gutOben)
        // Financial stocks have lower limits for the equity ratio
        assertEquals(Levermann.EK_QUOTE_FINANZ_GUT, levermannScaleFor(Levermann.Kriterium.EK_QUOTE, true)!!.gut, 0.0)
        // Momentum and reversal have no scale, but a short description
        listOf(Levermann.Kriterium.MOMENTUM, Levermann.Kriterium.UMKEHR).forEach {
            assertNull(levermannScaleFor(it, false))
            assertTrue(De.levShort(it.name, false).isNotBlank())
            assertTrue(En.levShort(it.name, false).isNotBlank())
        }
        Levermann.Kriterium.entries.filter { it != Levermann.Kriterium.MOMENTUM && it != Levermann.Kriterium.UMKEHR }.forEach {
            assertNotNull(it.name, levermannScaleFor(it, false))
            // The analyst row explains the contrarian sign (a bad grade gives the point), all other scales need no addition
            if (it == Levermann.Kriterium.ANALYSTEN) assertTrue(De.levShort(it.name, false).isNotBlank()) else assertEquals("", De.levShort(it.name, false))
        }
        // The old text row is no longer there
        assertFalse(De.levShort("MOMENTUM", false).contains("Halbjahr gut und Jahr nicht"))
    }
}
