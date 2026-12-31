package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Energy-Charts (Fraunhofer ISE) without token: reader of the response from /price, license check, zone list and address.
// The examples are excerpts of real responses of 26.11.2026 (zone DE-LU, 15-minute values, time slice 23:00 UTC = 00:00 CET).
class StromEnergyChartsTest {

    private val frei = "CC BY 4.0 (creativecommons.org/licenses/by/4.0) from Bundesnetzagentur | SMARD.de"
    private val privat = "The data provided herein is for private and internal use only. The utilization of any data, whether in its raw or derived form, for external or commercial purposes is expressly prohibited."

    private fun answerFor(lizenz: String, zeiten: String, preise: String) =
        """{"license_info":"$lizenz","unix_seconds":[$zeiten],"price":[$preise],"unit":"EUR / MWh","deprecated":false}"""

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()

    // First three slices of 20.11., last slice of 20.11. (22:45 UTC) and the first two of 21.11.
    private val auszug = answerFor(
        frei,
        "1795129200,1795130100,1795131000,1795214700,1795215600,1795216500",
        "171.1,171.09,168.97,182.65,193.09,190.0",
    )

    @Test fun dailyValuesByDeliveryDayInCentralEuropeanTime() {
        val tage = StromMarkt.parseEnergyCharts(auszug, StromMarkt.energyChartsZone("DE")!!)
        assertEquals(2, tage.size)
        assertEquals(dayOf("2026-11-20"), tage[0].tag)
        assertEquals((171.1 + 171.09 + 168.97 + 182.65) / 4, tage[0].mittel, 1e-9)
        assertEquals(168.97, tage[0].min, 1e-9)
        assertEquals(182.65, tage[0].max, 1e-9)
        assertEquals(dayOf("2026-11-21"), tage[1].tag)
        assertEquals((193.09 + 190.0) / 2, tage[1].mittel, 1e-9)
    }

    @Test fun gapsWithNullAndUnequalLengthsAreDropped() {
        val s = answerFor(frei, "1795129200,1795130100,1795131000,1795131900", "100.0,null,300.0")
        val tage = StromMarkt.parseEnergyCharts(s, StromMarkt.energyChartsZone("FR")!!)
        assertEquals(1, tage.size)
        assertEquals(200.0, tage[0].mittel, 1e-9)
        assertEquals(100.0, tage[0].min, 1e-9)
        assertEquals(300.0, tage[0].max, 1e-9)
    }

    @Test fun negativePricesAreKept() {
        val tage = StromMarkt.parseEnergyCharts(answerFor(frei, "1795129200,1795130100", "-12.5,-0.01"), StromMarkt.energyChartsZone("NL")!!)
        assertEquals(-12.5, tage[0].min, 1e-9)
        assertEquals(-0.01, tage[0].max, 1e-9)
    }

    @Test fun clockChangeBelongsToLocalDay() {
        // 25.10.2026 has 25 hours: midnight CEST is 22:00 UTC of 24.10., 26.10. begins at 23:00 UTC
        val zeiten = listOf(1792879200L, 1792879200L + 3600L * 24, 1792879200L + 3600L * 25).joinToString(",")
        val tage = StromMarkt.parseEnergyCharts(answerFor(frei, zeiten, "10.0,20.0,30.0"), StromMarkt.energyChartsZone("AT")!!)
        assertEquals(listOf(dayOf("2026-10-25"), dayOf("2026-10-25"), dayOf("2026-10-26")).distinct(), tage.map { it.tag })
        assertEquals(15.0, tage[0].mittel, 1e-9)
    }

    @Test fun responseWithoutFreeLicenceStaysUnused() {
        val s = answerFor(privat, "1795129200,1795130100", "50.0,60.0")
        assertTrue(StromMarkt.parseEnergyCharts(s, StromMarkt.energyChartsZone("DE")!!).isEmpty())
        assertTrue(StromMarkt.isLicenseFree(auszug))
        assertTrue(!StromMarkt.isLicenseFree(s))
        assertTrue(!StromMarkt.isLicenseFree("""{"unix_seconds":[1],"price":[1.0]}"""))
        // A zone with nurFrei = false reads it, with the zone's time zone
        val offen = StromMarkt.EcZone("RO", "Europe/Bucharest", nurFrei = false)
        val tage = StromMarkt.parseEnergyCharts(answerFor(privat, "1795557600,1795561200", "50.0,60.0"), offen)
        assertEquals(1, tage.size)
        assertEquals(55.0, tage[0].mittel, 1e-9)
    }

    @Test fun unreadableGivesEmptyList() {
        val z = StromMarkt.energyChartsZone("DE")!!
        assertTrue(StromMarkt.parseEnergyCharts("", z).isEmpty())
        assertTrue(StromMarkt.parseEnergyCharts("<html>429</html>", z).isEmpty())
        assertTrue(StromMarkt.parseEnergyCharts("[]", z).isEmpty())
        assertTrue(StromMarkt.parseEnergyCharts("""{"license_info":"CC BY 4.0","unix_seconds":"x","price":[1]}""", z).isEmpty())
        assertTrue(StromMarkt.parseEnergyCharts(answerFor(frei, "", ""), z).isEmpty())
    }

    @Test fun zoneListMatchesFreeZones() {
        val frei = listOf("DE", "FR", "NL", "BE", "AT", "CH", "IT", "PL", "CZ", "HU", "SI", "DK", "NO")
        for (a2 in frei) assertNotNull(a2, StromMarkt.energyChartsZone(a2))
        assertEquals("DE-LU", StromMarkt.energyChartsZone("de")!!.bzn)
        assertEquals("IT-North", StromMarkt.energyChartsZone("IT")!!.bzn)
        assertEquals("DK1", StromMarkt.energyChartsZone("DK")!!.bzn)
        assertEquals("NO2", StromMarkt.energyChartsZone("NO")!!.bzn)
        // Sweden: the app shows SE3, only SE4 is free there
        assertNull(StromMarkt.energyChartsZone("SE"))
        assertNull(StromMarkt.energyChartsZone("ES"))
        assertEquals(frei.size, frei.map { StromMarkt.energyChartsZone(it)!!.bzn }.distinct().size)
        // Every country with an Energy-Charts zone also has an ENTSO-E zone of the app
        for (a2 in frei) assertNotNull(a2, StromMarkt.zone(a2))
    }

    @Test fun urlWithDaysInZoneTime() {
        assertEquals(
            "https://api.energy-charts.info/price?bzn=DE-LU&start=2026-10-26&end=2026-11-27",
            StromMarkt.energyChartsUrl(StromMarkt.energyChartsZone("DE")!!, LocalDate.parse("2026-10-26"), LocalDate.parse("2026-11-27")),
        )
    }

    @Test fun sourceAppendixNamesEnergyCharts() {
        val name = app.tryfolio.i18n.StromTexte.text(true, "quelle.ec")
        val q = app.tryfolio.ui.requiredSource(name, StromMarkt.EC_SEITE)
        assertNotNull(q)
        assertEquals(name, q!!.name)
        assertTrue(name.contains("CC BY 4.0") && name.contains("SMARD.de"))
        assertTrue(app.tryfolio.i18n.StromTexte.text(false, "quelle.ec").contains("CC BY 4.0"))
    }

    @Test fun ownSourceWithOwnLock() {
        assertEquals("stromec", Quellenbuendel.sourceForHost("api.energy-charts.info"))
        assertEquals("strom", Quellenbuendel.sourceForHost("smard.de"))
        assertEquals("strom", Quellenbuendel.sourceForHost("web-api.tp.entsoe.eu"))
    }
}
