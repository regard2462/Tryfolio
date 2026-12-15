package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Energy-Charts (Fraunhofer ISE) ohne Token: Leser der Antwort von /price, Lizenzpruefung, Zonenliste und Adresse.
// Die Beispiele sind Auszuege echter Antworten vom 26.11.2026 (Zone DE-LU, 15-Minuten-Werte, Zeitscheibe 23:00 UTC = 00:00 MEZ).
class StromEnergyChartsTest {

    private val frei = "CC BY 4.0 (creativecommons.org/licenses/by/4.0) from Bundesnetzagentur | SMARD.de"
    private val privat = "The data provided herein is for private and internal use only. The utilization of any data, whether in its raw or derived form, for external or commercial purposes is expressly prohibited."

    private fun antwort(lizenz: String, zeiten: String, preise: String) =
        """{"license_info":"$lizenz","unix_seconds":[$zeiten],"price":[$preise],"unit":"EUR / MWh","deprecated":false}"""

    private fun tag(s: String) = LocalDate.parse(s).toEpochDay()

    // Erste drei Scheiben des 20.11., letzte Scheibe des 20.11. (22:45 UTC) und die ersten zwei des 21.11.
    private val auszug = antwort(
        frei,
        "1795129200,1795130100,1795131000,1795214700,1795215600,1795216500",
        "171.1,171.09,168.97,182.65,193.09,190.0",
    )

    @Test fun tageswerteNachLiefertagInMitteleuropaeischerZeit() {
        val tage = StromMarkt.ecLesen(auszug, StromMarkt.ecZone("DE")!!)
        assertEquals(2, tage.size)
        assertEquals(tag("2026-11-20"), tage[0].tag)
        assertEquals((171.1 + 171.09 + 168.97 + 182.65) / 4, tage[0].mittel, 1e-9)
        assertEquals(168.97, tage[0].min, 1e-9)
        assertEquals(182.65, tage[0].max, 1e-9)
        assertEquals(tag("2026-11-21"), tage[1].tag)
        assertEquals((193.09 + 190.0) / 2, tage[1].mittel, 1e-9)
    }

    @Test fun luckenMitNullUndUngleicheLaengenFallenWeg() {
        val s = antwort(frei, "1795129200,1795130100,1795131000,1795131900", "100.0,null,300.0")
        val tage = StromMarkt.ecLesen(s, StromMarkt.ecZone("FR")!!)
        assertEquals(1, tage.size)
        assertEquals(200.0, tage[0].mittel, 1e-9)
        assertEquals(100.0, tage[0].min, 1e-9)
        assertEquals(300.0, tage[0].max, 1e-9)
    }

    @Test fun negativePreiseBleibenErhalten() {
        val tage = StromMarkt.ecLesen(antwort(frei, "1795129200,1795130100", "-12.5,-0.01"), StromMarkt.ecZone("NL")!!)
        assertEquals(-12.5, tage[0].min, 1e-9)
        assertEquals(-0.01, tage[0].max, 1e-9)
    }

    @Test fun zeitumstellungGehoertZumLokalenTag() {
        // 25.10.2026 hat 25 Stunden: Mitternacht MESZ ist 22:00 UTC des 24.10., der 26.10. beginnt um 23:00 UTC
        val zeiten = listOf(1792879200L, 1792879200L + 3600L * 24, 1792879200L + 3600L * 25).joinToString(",")
        val tage = StromMarkt.ecLesen(antwort(frei, zeiten, "10.0,20.0,30.0"), StromMarkt.ecZone("AT")!!)
        assertEquals(listOf(tag("2026-10-25"), tag("2026-10-25"), tag("2026-10-26")).distinct(), tage.map { it.tag })
        assertEquals(15.0, tage[0].mittel, 1e-9)
    }

    @Test fun antwortOhneFreieLizenzBleibtUnbenutzt() {
        val s = antwort(privat, "1795129200,1795130100", "50.0,60.0")
        assertTrue(StromMarkt.ecLesen(s, StromMarkt.ecZone("DE")!!).isEmpty())
        assertTrue(StromMarkt.ecLizenzFrei(auszug))
        assertTrue(!StromMarkt.ecLizenzFrei(s))
        assertTrue(!StromMarkt.ecLizenzFrei("""{"unix_seconds":[1],"price":[1.0]}"""))
        // Eine Zone mit nurFrei = false liest sie, mit der Zeitzone der Zone
        val offen = StromMarkt.EcZone("RO", "Europe/Bucharest", nurFrei = false)
        val tage = StromMarkt.ecLesen(antwort(privat, "1795557600,1795561200", "50.0,60.0"), offen)
        assertEquals(1, tage.size)
        assertEquals(55.0, tage[0].mittel, 1e-9)
    }

    @Test fun unlesbaresErgibtLeereListe() {
        val z = StromMarkt.ecZone("DE")!!
        assertTrue(StromMarkt.ecLesen("", z).isEmpty())
        assertTrue(StromMarkt.ecLesen("<html>429</html>", z).isEmpty())
        assertTrue(StromMarkt.ecLesen("[]", z).isEmpty())
        assertTrue(StromMarkt.ecLesen("""{"license_info":"CC BY 4.0","unix_seconds":"x","price":[1]}""", z).isEmpty())
        assertTrue(StromMarkt.ecLesen(antwort(frei, "", ""), z).isEmpty())
    }

    @Test fun zonenListeEntsprichtDenFreienZonen() {
        val frei = listOf("DE", "FR", "NL", "BE", "AT", "CH", "IT", "PL", "CZ", "HU", "SI", "DK", "NO")
        for (a2 in frei) assertNotNull(a2, StromMarkt.ecZone(a2))
        assertEquals("DE-LU", StromMarkt.ecZone("de")!!.bzn)
        assertEquals("IT-North", StromMarkt.ecZone("IT")!!.bzn)
        assertEquals("DK1", StromMarkt.ecZone("DK")!!.bzn)
        assertEquals("NO2", StromMarkt.ecZone("NO")!!.bzn)
        // Schweden: die App zeigt SE3, frei ist dort nur SE4
        assertNull(StromMarkt.ecZone("SE"))
        assertNull(StromMarkt.ecZone("ES"))
        assertEquals(frei.size, frei.map { StromMarkt.ecZone(it)!!.bzn }.distinct().size)
        // Jedes Land mit Energy-Charts-Zone hat auch eine ENTSO-E-Zone der App
        for (a2 in frei) assertNotNull(a2, StromMarkt.zone(a2))
    }

    @Test fun adresseMitTagenInDerZeitDerZone() {
        assertEquals(
            "https://api.energy-charts.info/price?bzn=DE-LU&start=2026-10-26&end=2026-11-27",
            StromMarkt.ecAdresse(StromMarkt.ecZone("DE")!!, LocalDate.parse("2026-10-26"), LocalDate.parse("2026-11-27")),
        )
    }

    @Test fun quellenanhangNenntEnergyCharts() {
        val name = app.tryfolio.i18n.StromTexte.text(true, "quelle.ec")
        val q = app.tryfolio.ui.pflichtQuelle(name, StromMarkt.EC_SEITE)
        assertNotNull(q)
        assertEquals(name, q!!.name)
        assertTrue(name.contains("CC BY 4.0") && name.contains("SMARD.de"))
        assertTrue(app.tryfolio.i18n.StromTexte.text(false, "quelle.ec").contains("CC BY 4.0"))
    }

    @Test fun eigeneQuelleMitEigenerSperre() {
        assertEquals("stromec", Quellenbuendel.quelleZu("api.energy-charts.info"))
        assertEquals("strom", Quellenbuendel.quelleZu("smard.de"))
        assertEquals("strom", Quellenbuendel.quelleZu("web-api.tp.entsoe.eu"))
    }
}
