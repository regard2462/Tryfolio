package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Globe 0.69: response of the IMF DataMapper, classification and world overview.
class ImfTest {

    // Shortened response form: indicator ID, country, year; plus a group (EURO), the world, Kosovo (UVK) and an empty key
    private val antwort = """
        {"values":{
          "NGDP_RPCH":{"DEU":{"1999":0.9,"2019":1.1,"2025":0.2,"2026":1.3,"2027":1.1},"USA":{"2026":2.3,"2027":2.3},
            "EURO":{"2026":1.0},"WEOWORLD":{"2026":3.1,"2027":3.4,"2028":3.3},"UVK":{"2026":3.5,"2027":3.6},
            "ITA":{"2026":-0.4,"2027":0.5},"ARG":{"2026":-1.0,"2027":2.0}},
          "PCPIPCH":{"DEU":{"2026":2.7},"ARG":{"2026":30.5}},
          "LUR":{"DEU":{"2026":4.0}},
          "GGXWDG_NGDP":{"ITA":{"2026":140.0},"DEU":{"2026":64.6}},
          "BCA_NGDPD":{"DEU":{"2026":4.5}},
          "NGDPDPC":{"DEU":{"2025":60000,"2026":64000.5}},"PPPPC":{"DEU":{"2026":78000}},"GGXCNL_NGDP":{"DEU":{"2026":-3.2},"ITA":{"2026":-3.0}},
          "LP":{"DEU":{"2026":84.2}},"PPPSH":{"DEU":{"2026":2.7}},
          "NGDPD":{"DEU":{"2026":5471.3},"USA":{"2026":32642.4},"ITA":{"2026":2500.0},"ARG":{"2026":600.0}},
          "":null},
         "api":{"version":"1","output-method":"json"}}
    """.trimIndent()

    private val gueltig = setOf("DEU", "USA", "ITA", "ARG", "KOS")

    @Test
    fun parseResponse() {
        val d = Imf.readFrom(antwort, 5L, gueltig)!!
        assertEquals(5L, d.abgerufen)
        assertEquals(1.3, Imf.valueFor(d, Imf.WACHSTUM, "DEU", 2026)!!, 1e-9)
        // Years before 2000 drop out, groups too, the world stays, UVK is called KOS
        assertNull(Imf.valueFor(d, Imf.WACHSTUM, "DEU", 1999))
        assertEquals(1.1, Imf.valueFor(d, Imf.WACHSTUM, "DEU", 2019))
        assertNull(d.werte[Imf.WACHSTUM]!!["EURO"])
        assertEquals(3.4, Imf.valueFor(d, Imf.WACHSTUM, Imf.WELT, 2027)!!, 1e-9)
        assertEquals(3.5, Imf.valueFor(d, Imf.WACHSTUM, "KOS", 2026)!!, 1e-9)
        assertEquals(setOf("DEU", "USA", "ITA", "ARG", "KOS"), Imf.countryCodes(d))
        val l = Imf.countryOf(d, "DEU", 2026)
        assertEquals(1.3, l.wachstum!!, 1e-9)
        assertEquals(1.1, l.wachstumNaechstes!!, 1e-9)
        assertEquals(-0.2, l.ausblick!!, 1e-9)
        assertEquals(2.7, l.inflation!!, 1e-9)
        assertEquals(4.5, l.leistungsbilanz!!, 1e-9)
        assertTrue(Imf.countryOf(d, "FRA", 2026).leer)
        // Series of the country sheet (economy): per capita, purchasing power, budget, population, world share
        assertEquals(64000.5, l.bipKopf!!, 1e-9)
        assertEquals(78000.0, l.bipKopfKkp!!, 1e-9)
        assertEquals(-3.2, l.haushalt!!, 1e-9)
        assertEquals(84.2, l.bevoelkerung!!, 1e-9)
        assertEquals(2.7, l.weltAnteil!!, 1e-9)
        assertEquals(60000.0, Imf.valueFor(d, Imf.BIP_KOPF, "DEU", 2025)!!, 1e-9)
        assertNull(Imf.countryOf(d, "USA", 2026).bipKopf)
    }

    @Test
    fun oldStateWithoutNewSeries() {
        // Stored file from before the new series: no field stand, only the old IDs
        val alt = """{"abgerufen":1000,"werte":{"NGDP_RPCH":{"DEU":{"2026":1.3}}}}"""
        val d = Imf.parseStoredState(alt)!!
        assertEquals(1.3, Imf.countryOf(d, "DEU", 2026).wachstum!!, 1e-9)
        assertNull(Imf.countryOf(d, "DEU", 2026).bipKopf)
        assertTrue(Imf.isOutdated(d, 2_000L))
        assertFalse(Imf.isOutdated(Imf.readFrom(antwort, 1_000L, gueltig), 2_000L))
    }

    @Test
    fun foreignResponsesAreNull() {
        assertNull(Imf.readFrom("<HTML>Access Denied</HTML>", 0L, gueltig))
        assertNull(Imf.readFrom("{\"values\":{}}", 0L, gueltig))
        assertNull(Imf.readFrom("{\"values\":{\"NGDP_RPCH\":{\"XXX\":{\"2026\":1.0}}}}", 0L, gueltig))
    }

    @Test
    fun saveAndAge() {
        val d = Imf.readFrom(antwort, 1_000L, gueltig)!!
        val zurueck = Imf.parseStoredState(Imf.writeOut(d))
        assertNotNull(zurueck)
        assertEquals(d, zurueck)
        assertFalse(Imf.isOutdated(d, 1_000L + 3_600_000L))
        assertTrue(Imf.isOutdated(d, 1_000L + Imf.GUELTIG_MS))
        assertTrue(Imf.isOutdated(null, 0L))
        assertNull(Imf.parseStoredState("kaputt"))
    }

    @Test
    fun findingClassification() {
        val d = Imf.readFrom(antwort, 0L, gueltig)!!
        val arg = Imf.classify(Imf.countryOf(d, "ARG", 2026))
        assertEquals(Imf.Art.REZESSION, arg[0].art)
        assertTrue(arg.any { it.art == Imf.Art.HOHE_INFLATION })
        val ita = Imf.classify(Imf.countryOf(d, "ITA", 2026)).map { it.art }
        assertTrue(Imf.Art.REZESSION in ita && Imf.Art.HOHE_SCHULDEN in ita)
        val anziehend = Imf.classify(Imf.Land(2.1, 2.6, 2.0, null, null, null, null))
        assertEquals(Imf.Art.ZIEHT_AN, anziehend[0].art)
        assertEquals(2.1, anziehend[0].a, 1e-9)
        assertEquals(2.6, anziehend[0].b, 1e-9)
        assertEquals(Imf.Art.SCHWAECHT_AB, Imf.classify(Imf.Land(3.0, 1.5, null, null, null, null, null))[0].art)
        assertTrue(Imf.classify(Imf.Land(2.0, 2.1, 2.0, 5.0, 60.0, 1.0, null)).isEmpty())
    }

    @Test
    fun worldOverview() {
        val d = Imf.readFrom(antwort, 0L, gueltig)!!
        val u = Imf.economyOverview(d, 2026)
        assertEquals(3.1, u.welt!!, 1e-9)
        assertEquals(3.4, u.weltNaechstes!!, 1e-9)
        assertEquals(listOf(3.1, 3.4, 3.3), u.pfad)
        // ITA and ARG negative of five countries with growth (DEU, USA, ITA, ARG, KOS)
        assertEquals(5, u.laender)
        assertEquals(2, u.rezession)
        assertEquals((2500.0 + 600.0) / (5471.3 + 32642.4 + 2500.0 + 600.0), u.rezessionAnteil!!, 1e-6)
        assertEquals("ARG", u.aufsteiger[0].code)
        assertEquals(3.0, u.aufsteiger[0].wert, 1e-9)
        assertEquals("DEU", u.abschwaecher[0].code)
        assertEquals(1, u.hoheInflationAnzahl)
        assertEquals("ITA", u.schuldenSchwach[0].code)
    }

    @Test
    fun missingSeriesMakesStateIncomplete() {
        val voll = Imf.Datensatz(0, Imf.INDIKATOREN.associateWith { mapOf("DEU" to mapOf(2026 to 1.0)) }, Imf.STAND)
        assertEquals(false, Imf.isDatasetIncomplete(voll))
        assertEquals(true, Imf.isDatasetIncomplete(voll.copy(werte = voll.werte - Imf.SCHULDEN)))
        assertEquals(true, Imf.isDatasetIncomplete(Imf.Datensatz()))
    }

    @Test
    fun pauseAfterFailureGetsLonger() {
        assertEquals(60_000L, Imf.retryDelay(1))
        assertEquals(300_000L, Imf.retryDelay(2))
        assertEquals(900_000L, Imf.retryDelay(3))
        assertEquals(900_000L, Imf.retryDelay(20))
    }
}
