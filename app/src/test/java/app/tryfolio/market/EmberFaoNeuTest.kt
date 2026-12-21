package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// New file formats from Ember (release_generation_yearly_global.csv) and FAO (food_price_indices_data.csv), excerpts
// of real responses of 26.11.2026. No network in the test.
class EmberFaoNeuTest {
    private fun datei(name: String): String {
        val f = listOf(File("src/test/resources/konflikte/$name"), File("app/src/test/resources/konflikte/$name"), File("../app/src/test/resources/konflikte/$name")).first { it.isFile }
        return f.readText(Charsets.UTF_8)
    }

    @Test
    fun emberNeuesFormatLiefertSudanUndWelt() {
        val alle = EmberFaoApi.parseEmberAlle(datei("ember-auszug.txt"))
        val sd = alle["SDN"]
        assertNotNull(sd)
        assertEquals(2024, sd!!.jahr)
        assertEquals(2.814, sd.solarPct!!, 1e-6)
        assertEquals(0.0, sd.windPct!!, 1e-6)
        assertEquals(152.398, sd.co2Intensitaet!!, 1e-6)
        assertTrue(alle["WORLD"] != null)
        assertEquals(sd, EmberFaoApi.parseEmberCsv(datei("ember-auszug.txt"), "SDN"))
    }

    @Test
    fun faoNeuesFormat() {
        val stand = EmberFaoApi.parseFaoStand(datei("fao-auszug.txt"))
        assertNotNull(stand)
        assertEquals("2026-10", stand!!.aktuell.monat)
        assertEquals(133.9, stand.aktuell.gesamt, 1e-6)
        assertEquals(199.2, stand.aktuell.oele!!, 1e-6)
        assertEquals(121.3, stand.aktuell.zucker!!, 1e-6)
    }

    @Test
    fun quellenAdressenSindDieNeuen() {
        assertTrue(EmberFaoApi.EMBER_CSV_URL.startsWith("https://files.ember-energy.org/"))
        assertTrue("wfs-library/food_price_indices_data.csv" in EmberFaoApi.FAO_CSV_URL)
    }
}
