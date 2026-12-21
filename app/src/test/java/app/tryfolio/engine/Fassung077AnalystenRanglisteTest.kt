package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Ranking of the analyst houses [0.77]: reading the bundle file, order, name matching; the shipped asset.
class Fassung077AnalystenRanglisteTest {

    private val probe = """{"schema":1,"stand":"2026-11-11","von":"2012-09-04","bis":"2026-11-10","aktien":10,"urteile":300,"minUrteile":20,
        "haeuser":[
        {"h":"Beta Research","u":40,"hoch":25,"ab":15,"q":0.5,"q3":0.5,"q6":0.5,"q12":null,"v":0.4,"a":8,"z":"2026-10"},
        {"h":"Alpha Capital","u":30,"hoch":20,"ab":10,"q":0.6,"q3":0.6,"q6":0.6,"q12":0.6,"v":2.5,"a":6,"z":"2026-09"},
        {"h":"Gamma","u":50,"hoch":20,"ab":30,"q":0.5,"q3":0.5,"q6":0.5,"q12":0.5,"v":-0.8,"a":9,"z":"2026-08"},
        {"h":"","u":50,"q":0.9},
        {"h":"Kaputt","u":50,"q":1.7}
        ]}"""

    @Test
    fun parsingSortsByHitRateThenVerdicts() {
        val l = Haeuserliste.readFrom(probe)!!
        assertEquals(listOf("Alpha Capital", "Gamma", "Beta Research"), l.haeuser.map { it.name })
        assertEquals(20, l.minUrteile)
        assertEquals(300, l.urteile)
        assertNull(l.haeuser.last().q12)
        assertEquals(-0.8, l.haeuser[1].vorsprung, 1e-9)
    }

    @Test
    fun nameMatchingIgnoresSpelling() {
        val l = Haeuserliste.readFrom(probe)!!
        assertNotNull(l.findHits("ALPHA capital"))
        assertNotNull(l.findHits("beta-research"))
        assertNull(l.findHits("Delta"))
    }

    @Test
    fun wrongFormatGivesNull() {
        assertNull(Haeuserliste.readFrom("[]"))
        assertNull(Haeuserliste.readFrom("""{"haeuser":[]}"""))
        assertNull(Haeuserliste.readFrom("kein json"))
    }

    @Test
    fun timeFromDate() {
        assertEquals(1_794_355_200_000L, Haeuserliste.timeOf("2026-11-11"))
        assertNull(Haeuserliste.timeOf("morgen"))
    }

    private fun asset(): File = listOf(
        File("src/main/assets/analysten/haeuser.json"), File("app/src/main/assets/analysten/haeuser.json"), File("../app/src/main/assets/analysten/haeuser.json"),
    ).first { it.exists() }

    @Test
    fun bundledAssetHolds() {
        val f = asset()
        assertTrue(f.length() in 1000..1_000_000)
        val l = Haeuserliste.readFrom(f.readText())!!
        assertTrue(l.haeuser.size >= 10)
        assertTrue(l.haeuser.all { it.urteile >= l.minUrteile && it.quote in 0.0..1.0 })
        assertEquals(l.haeuser, l.haeuser.sortedWith(compareByDescending<Haeuserliste.Haus> { it.quote }.thenByDescending { it.urteile }.thenBy { it.name }))
        assertTrue(l.stand.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        // Copy under daten/ is the same file
        val kopie = listOf(File("../daten/analysten/haeuser.json"), File("daten/analysten/haeuser.json")).first { it.exists() }
        assertEquals(f.readText(), kopie.readText())
    }

    @Test
    fun fileIsInPlanAndProfiles() {
        assertTrue("analysten/haeuser.json" in Alter.listedFiles())
        assertEquals(1, Datenbuendel.SCHEMA["analysten/haeuser.json"])
    }
}
