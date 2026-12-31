package app.tryfolio.engine

import app.tryfolio.engine.Abhaengigkeiten.Abschnitt
import app.tryfolio.engine.Abhaengigkeiten.Eingabe
import app.tryfolio.engine.Abhaengigkeiten.Zeilentyp
import app.tryfolio.engine.Einflussverzeichnis.Wertbild
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// [0.77 D] Influences on the security page: path, direction and strength per line, nothing vague.
class Fassung077EinfluesseWertpapierseiteTest {
    private fun fileOf(name: String): String =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText()

    private val index by lazy { Einflussverzeichnis.buildIndex(fileOf(WeltDaten.EINFLUSS), fileOf(WeltDaten.ROHSTOFFE)) }
    private val heute = LocalDate.of(2026, 11, 10).toEpochDay()

    private val xom = Wertbild("XOM", "OEL_GAS", "US", "US")
    private val delta = Wertbild("DAL", "LUFTFAHRT", "US", "US")
    private val nvidia = Wertbild("NVDA", "HALBLEITER", "US", "US")
    private val frontline = Wertbild("FRO.OL", null, "NO", "NO")

    private fun situationOf(abw: Double) = Engpaesse.Lage(100.0 * (1 + abw / 100), 0.0, 0.0, 100.0, null, null)

    private fun coefficientOf(f: Empfindlichkeit.Faktor, wert: Double, u: Empfindlichkeit.Urteil) =
        Empfindlichkeit.Koeffizient(f, wert, 4.0, wert to wert, 3.0 to 3.0, u)

    private fun recommendationsFor(vararg k: Empfindlichkeit.Koeffizient) =
        Empfindlichkeit.Ergebnis(553, 16800, 17400, 0.28, 0.22, 0.34 to 0.19, k.toList(), emptyList())

    private fun influenceFactors(e: Eingabe) = Abhaengigkeiten.cardOf(index, e, heute).filter { it.typ == Zeilentyp.GROESSE }

    @Test(timeout = 20_000)
    fun chokepointNamesPathViaIndustry() {
        val z = influenceFactors(Eingabe(xom, engpaesse = mapOf("chokepoint6" to situationOf(-95.0)))).first { it.schluessel == "engpass:chokepoint6" }
        // The list evidence (hand-curated list) is not a path; the sector link names it
        val weg = z.weg!!
        assertEquals(Einflussverzeichnis.ZielArt.BRANCHE, weg.ziel.art)
        assertTrue(weg.beleg.startsWith("Güterströme der Route (Energie)"))
        assertEquals(-95.0, z.zahl!!, 1e-6)
        // Without a direction in the data none is shown
        assertEquals(0, z.richtung)
    }

    @Test(timeout = 20_000)
    fun directionComesFromDataOrMeasurement() {
        val oel = influenceFactors(Eingabe(delta)).first { it.schluessel == "oel" }
        // Airlines: fuel as a cost block, the link proves the direction
        assertEquals(-1, oel.richtung)
        assertEquals("Treibstoff als Kostenblock der Fluglinien", oel.weg!!.beleg)
        // Measured on the price takes precedence over the link
        val mit = influenceFactors(Eingabe(delta, empfindlichkeit = recommendationsFor(coefficientOf(Empfindlichkeit.Faktor.OEL, 0.3, Empfindlichkeit.Urteil.BELEGT))))
            .first { it.schluessel == "oel" }
        assertEquals(1, mit.richtung)
        // An unproven measurement does not change the direction of the link
        val nicht = influenceFactors(Eingabe(delta, empfindlichkeit = recommendationsFor(coefficientOf(Empfindlichkeit.Faktor.OEL, 0.3, Empfindlichkeit.Urteil.NICHT_BELEGT))))
            .first { it.schluessel == "oel" }
        assertEquals(-1, nicht.richtung)
        assertEquals(0, Abhaengigkeiten.edgeDirection(null, null, null))
    }

    @Test(timeout = 20_000)
    fun rowsWithoutPathDirectionOrNumberAreDropped() {
        // Frontline is only in hand-curated lists (chokepoint, area): without live data no line
        assertTrue(influenceFactors(Eingabe(frontline)).none { it.schluessel.startsWith("engpass:") || it.schluessel.startsWith("spannung:") })
        // With live data the figure is shown, without an invented path
        val z = influenceFactors(Eingabe(frontline, engpaesse = mapOf("chokepoint6" to situationOf(-30.0)))).first { it.schluessel == "engpass:chokepoint6" }
        assertNull(z.weg)
        assertEquals(-30.0, z.zahl!!, 1e-6)
    }

    @Test(timeout = 20_000)
    fun programNamesIndustryAsPath() {
        val p = Abhaengigkeiten.cardOf(index, Eingabe(nvidia), heute).first { it.schluessel == "programm:chips-us" }
        assertEquals(Abschnitt.POLITIK, p.abschnitt)
        assertEquals(Einflussverzeichnis.ZielArt.BRANCHE, p.weg!!.ziel.art)
        assertEquals("HALBLEITER", p.weg!!.ziel.schluessel)
        assertEquals(setOf("US"), p.weg!!.im)
    }

    @Test(timeout = 20_000)
    fun noStructureRowAndNoSupplierGap() {
        val z = Abhaengigkeiten.cardOf(index, Eingabe(xom, landPunkte = 70.0, gesamtbild = 60.0, gesamtbildJahr = 2026), heute)
        assertTrue(z.none { it.abschnitt == Abschnitt.LUECKEN })
        assertTrue(Zeilentyp.entries.none { it.name == "STRUKTUR" || it.name == "LUECKE_LIEFERER" })
    }

    @Test(timeout = 20_000)
    fun evidenceAlsoExistsInEnglish() {
        val k = Einflussverzeichnis.pathEdge(index, delta, "oel", heute)
        assertNotNull(k)
        assertNotEquals(k!!.evidenceOf(true), k.evidenceOf(false))
        assertEquals("Fuel as a cost block of airlines", k.evidenceOf(false))
        // All evidence of the file that can appear in the UI has an English version (standards and proper names unchanged)
        val ohne = index.kanten.filter { it.ziel.art != Einflussverzeichnis.ZielArt.LAND && !it.groesse.startsWith("rohstoff:") && !Einflussverzeichnis.isListReference(it.beleg) && it.belegEn.isBlank() }.map { it.beleg }.distinct()
        assertTrue("ohne englischen Beleg: $ohne", ohne.all { it.startsWith("Verordnung") || it.contains("Act") || it.startsWith("U.S.") })
    }
}
