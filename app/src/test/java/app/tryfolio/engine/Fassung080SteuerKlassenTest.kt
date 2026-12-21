package app.tryfolio.engine

import app.tryfolio.data.TaxState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

// own rates per class (devSatz, cfdSatz, anleiheKursSatz) for countries that do not tax price gains or tax them differently.
class Fassung080SteuerKlassenTest {

    @After fun zurueck() { Steuerland.setzen(null); Steuerland.einstellen("DE", -1.0) }

    private val now = java.time.LocalDate.of(2026, 6, 1).atStartOfDay(java.time.ZoneId.of("Europe/Berlin")).toInstant().toEpochMilli()

    private fun land(e: Steuerland.Eintrag): Steuerland.Regel {
        Steuerland.setzen(Steuerland.Datei(jahre = mapOf("2026" to mapOf("KR" to e))))
        return Steuerland.regel("KR", jahr = 2026)
    }

    @Test fun ohneSatzUnveraendert() {
        val r = land(Steuerland.Eintrag(kurs = 0.0, ertrag = 15.4, belegt = "voll"))
        assertSame(r, Steuerland.mitSatz(r, null))
        assertSame(Steuerland.DE, Steuerland.mitSatz(Steuerland.DE, 10.0))
    }

    @Test fun cfdSatzBeiKursgewinnNull() {
        val r = land(Steuerland.Eintrag(kurs = 0.0, ertrag = 15.4, cfdSatz = 10.0, belegt = "voll"))
        val m = Steuerland.mitSatz(r, r.e.cfdSatz)
        assertEquals(0.10, m.kursSatz, 1e-9)
        assertNull(m.e.frist)
        val res = Tax.apply(TaxState(year = 2026), 1_000.0, Tax.Kind.GENERAL, 0.0, now, m)
        assertEquals(100.0, res.tax, 0.001)
        // without an own rate the gain would be tax-free
        assertEquals(0.0, Tax.apply(TaxState(year = 2026), 1_000.0, Tax.Kind.GENERAL, 0.0, now, r).tax, 0.001)
    }

    @Test fun satzErsetztFristUndAnteil() {
        val r = land(Steuerland.Eintrag(kurs = 30.0, frist = 12, nachFrist = 50.0, kursAnteil = 50.0, ertrag = 30.0, anleiheKursSatz = 20.0))
        val m = Steuerland.mitSatz(r, r.e.anleiheKursSatz)
        assertEquals(0.20, m.kursSatz, 1e-9)
        assertEquals(0.20, m.kursSatzLang, 1e-9)
    }

    @Test fun ungueltigerSatzVerwirftDatei() {
        val text = """{"v":1,"jahre":{"2026":{"KR":{"kurs":0,"cfdSatz":120}}}}"""
        assertNull(Steuerland.lesen(text))
        val gut = """{"v":1,"jahre":{"2026":{"KR":{"kurs":0,"cfdSatz":10,"devSatz":0,"anleiheKursSatz":15.4}}}}"""
        assertEquals(10.0, Steuerland.lesen(gut)!!.jahre["2026"]!!["KR"]!!.cfdSatz!!, 1e-9)
    }
}
