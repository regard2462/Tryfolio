package app.tryfolio.engine

import app.tryfolio.engine.Lagebild.Thema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

// Lagebild (situation overview): statements from existing data, changes since the last opening.
class LagebildTest {
    private val jetzt = LocalDate.of(2026, 11, 10).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val tag = jetzt / 86_400_000L

    private fun imfFixture(wachstum: Pair<Double, Double>, inflation: Pair<Double, Double>) = Imf.Datensatz(
        abgerufen = jetzt,
        werte = mapOf(
            Imf.WACHSTUM to mapOf(Imf.WELT to mapOf(2025 to wachstum.first, 2026 to wachstum.second)),
            Imf.INFLATION to mapOf(Imf.WELT to mapOf(2025 to inflation.first, 2026 to inflation.second)),
        ),
    )

    private fun situationOf(abw: Double, vn: Double = 100.0) = Engpaesse.Lage(vn * (1 + abw / 100), 0.0, 0.0, vn, null, null)

    private fun statementOf(a: List<Lagebild.Aussage>, t: Thema) = a.firstOrNull { it.thema == t }
    private fun kz(a: List<Lagebild.Aussage>, t: Thema, k: String) = statementOf(a, t)!!.kennzahlen.first { it.schluessel == k }

    @Test(timeout = 20_000)
    fun noStatementsWithoutData() {
        assertTrue(Lagebild.statementsOf(Lagebild.Eingabe(jetzt)).isEmpty())
    }

    @Test(timeout = 20_000)
    fun economyWithPreviousYear() {
        val a = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, imf = imfFixture(3.3 to 3.2, 5.8 to 4.1), jahr = 2026))
        assertEquals(1, a.size)
        val w = kz(a, Thema.KONJUNKTUR, "WACHSTUM")
        assertEquals(3.2, w.wert, 1e-9)
        assertEquals(3.3, w.vorher!!, 1e-9)
        assertEquals("2026", w.zusatz)
        assertEquals(4.1, kz(a, Thema.KONJUNKTUR, "INFLATION").wert, 1e-9)
        assertEquals("globus", statementOf(a, Thema.KONJUNKTUR)!!.ziel)
        assertEquals(2, statementOf(a, Thema.KONJUNKTUR)!!.signale)
        // If the current year is missing, the last one with a number applies
        val alt = Imf.Datensatz(jetzt, mapOf(Imf.WACHSTUM to mapOf(Imf.WELT to mapOf(2024 to 3.0))))
        assertEquals(3.0, kz(Lagebild.statementsOf(Lagebild.Eingabe(jetzt, imf = alt, jahr = 2026)), Thema.KONJUNKTUR, "WACHSTUM").wert, 1e-9)
    }

    @Test(timeout = 20_000)
    fun ratesWithSteps() {
        val pfad = listOf(Zinserwartung.Monat(2026, 11, 4.0), Zinserwartung.Monat(2027, 11, 3.5))
        val z = Zinserwartung.expectationOf(pfad)!!
        val a = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, zins = z))
        assertEquals(4.0, kz(a, Thema.ZINSEN, "ZINS_HEUTE").wert, 1e-9)
        assertEquals(-2.0, kz(a, Thema.ZINSEN, "ZINS_SCHRITTE").wert, 1e-9)
        // Two steps or more count as notable
        assertTrue(kz(a, Thema.ZINSEN, "ZINS_SCHRITTE").auffaellig)
        assertEquals("maerkte/ausblick", statementOf(a, Thema.ZINSEN)!!.ziel)
    }

    @Test(timeout = 20_000)
    fun geopoliticsFromWarsAndTensions() {
        val k = Konflikte.Stand(
            2025, "x",
            mapOf(
                "UKR" to listOf(Konflikte.Konflikt("Government of Russia", "Government of Ukraine", 2), Konflikte.Konflikt("A", "B", 1)),
                "RUS" to listOf(Konflikte.Konflikt("Government of Russia", "Government of Ukraine", 2)),
            ),
        )
        val sp = mapOf(
            "TWN" to Spannungen.Wert(jetzt, "TWN", 80, 2.0, tag.toInt()),
            "UKR" to Spannungen.Wert(jetzt, "UKR", 300, 1.0, tag.toInt()),
        )
        val a = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, konflikte = k, spannungen = sp))
        // The same war in two countries counts once
        assertEquals(1.0, kz(a, Thema.GEOPOLITIK, "KRIEGE").wert, 0.0)
        assertEquals("2025", kz(a, Thema.GEOPOLITIK, "KRIEGE").zusatz)
        val s = kz(a, Thema.GEOPOLITIK, "SPANNUNG")
        assertEquals(1.0, s.wert, 0.0)
        assertEquals("2", s.zusatz)
        assertTrue(s.auffaellig)
        assertEquals(tag, s.stand)
    }

    @Test(timeout = 20_000)
    fun commoditiesFromChokepoints() {
        val u = Engpaesse.Uebersicht(
            jetzt, tag.toInt(),
            mapOf("chokepoint6" to situationOf(-30.0), "chokepoint1" to situationOf(-25.0), "chokepoint2" to situationOf(5.0), "chokepoint3" to situationOf(-60.0, vn = 4.0)),
        )
        val a = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, engpaesse = u))
        val g = kz(a, Thema.ROHSTOFFE, "ENGPASS_GESTOERT")
        // Two chokepoints with a decline of over 20 %; the Bosporus has too little traffic for a comparison
        assertEquals(2.0, g.wert, 0.0)
        assertEquals("4", g.zusatz)
        assertTrue(g.auffaellig)
        val s = kz(a, Thema.ROHSTOFFE, "ENGPASS_SCHLECHTESTER")
        assertEquals("chokepoint6", s.zusatz)
        assertEquals(-30.0, s.wert, 1e-9)
    }

    @Test(timeout = 20_000)
    fun climateFromEnsoAndDisasters() {
        val index = Enso.Index(jetzt, listOf(Enso.Punkt("ASO", 2026, 0.4), Enso.Punkt("SON", 2026, 0.9)))
        val heute = LocalDate.ofEpochDay(tag)
        val kat = Katastrophen.Stand(
            jetzt,
            listOf(
                Katastrophen.Ereignis("TC", true, heute.minusDays(3).toString(), heute.toString(), listOf("PHL")),
                Katastrophen.Ereignis("EQ", true, heute.minusDays(3).toString(), heute.toString(), listOf("JPN")),
                Katastrophen.Ereignis("DR", false, heute.minusDays(90).toString(), heute.minusDays(60).toString(), listOf("BRA")),
                Katastrophen.Ereignis("FL", false, heute.minusDays(5).toString(), heute.toString(), listOf("IND")),
            ),
        )
        val a = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, ensoStatus = Enso.Status(jetzt, "EL_NINO_ADVISORY"), ensoIndex = index, katastrophen = kat))
        assertTrue(kz(a, Thema.KLIMA, "ENSO_ZUSTAND").auffaellig)
        assertEquals("EL_NINO_ADVISORY", kz(a, Thema.KLIMA, "ENSO_ZUSTAND").zusatz)
        assertEquals(0.9, kz(a, Thema.KLIMA, "ENSO_INDEX").wert, 1e-9)
        assertEquals(0.4, kz(a, Thema.KLIMA, "ENSO_INDEX").vorher!!, 1e-9)
        // Weather only (storm, flood), only the ongoing ones of the last 30 days; earthquakes do not count
        val k = kz(a, Thema.KLIMA, "KATASTROPHEN")
        assertEquals(2.0, k.wert, 0.0)
        assertEquals("1", k.zusatz)
        // Unknown state: no ENSO row
        val u = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, ensoStatus = Enso.Status(jetzt, "UNBEKANNT")))
        assertNull(statementOf(u, Thema.KLIMA))
    }

    @Test(timeout = 20_000)
    fun technologyFromBreakthroughNews() {
        val m = listOf(
            Durchbrueche.Meldung("ki", "a", "u", jetzt - 86_400_000L, "q"),
            Durchbrueche.Meldung("ki", "b", "u", jetzt - 2 * 86_400_000L, "q"),
            Durchbrueche.Meldung("krebs", "c", "u", jetzt - 3 * 86_400_000L, "q"),
            Durchbrueche.Meldung("fusion", "d", "u", jetzt - 20 * 86_400_000L, "q"),
        )
        val a = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, durchbrueche = m))
        assertEquals(3.0, kz(a, Thema.TECHNIK, "DURCHBRUCH_NEU").wert, 0.0)
        assertEquals(2.0, kz(a, Thema.TECHNIK, "DURCHBRUCH_THEMEN").wert, 0.0)
        assertEquals("maerkte/trends", statementOf(a, Thema.TECHNIK)!!.ziel)
    }

    @Test(timeout = 20_000)
    fun changesAgainstStoredState() {
        val alt = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, imf = imfFixture(3.3 to 3.3, 5.8 to 4.1), jahr = 2026))
        val gemerkt = Lagebild.Gemerkt(jetzt - 86_400_000L, Lagebild.rememberIt(alt))
        assertEquals(setOf("KONJUNKTUR.WACHSTUM", "KONJUNKTUR.INFLATION"), Lagebild.rememberIt(alt).keys)
        // Unchanged: no change
        assertTrue(Lagebild.changesOf(gemerkt, alt).isEmpty())
        // Growth 3.3 -> 3.0 (above the threshold of 0.1), inflation 4.1 -> 4.1
        val neu = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, imf = imfFixture(3.3 to 3.0, 5.8 to 4.1), jahr = 2026))
        val a = Lagebild.changesOf(gemerkt, neu)
        assertEquals(1, a.size)
        assertEquals("WACHSTUM", a[0].schluessel)
        assertEquals(3.3, a[0].von, 1e-9)
        assertEquals(3.0, a[0].nach, 1e-9)
        // Smaller than the threshold does not count
        val klein = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, imf = imfFixture(3.3 to 3.25, 5.8 to 4.1), jahr = 2026))
        assertTrue(Lagebild.changesOf(gemerkt, klein).isEmpty())
        // First opening or empty state: nothing
        assertTrue(Lagebild.changesOf(null, neu).isEmpty())
        assertTrue(Lagebild.changesOf(Lagebild.Gemerkt(), neu).isEmpty())
    }

    @Test(timeout = 20_000)
    fun chokepointSwitchIsNotReportedAsChange() {
        fun u(id: String, abw: Double) = Engpaesse.Uebersicht(jetzt, tag.toInt(), mapOf(id to situationOf(abw)))
        val alt = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, engpaesse = u("chokepoint6", -30.0)))
        val neu = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, engpaesse = u("chokepoint1", -50.0)))
        val a = Lagebild.changesOf(Lagebild.Gemerkt(1L, Lagebild.rememberIt(alt)), neu)
        assertTrue(a.none { it.schluessel == "ENGPASS_SCHLECHTESTER" })
    }

    @Test(timeout = 20_000)
    fun atMostFiveChanges() {
        val reich = Lagebild.Eingabe(
            jetzt, imf = imfFixture(3.3 to 3.3, 5.8 to 4.1), jahr = 2026,
            engpaesse = Engpaesse.Uebersicht(jetzt, tag.toInt(), mapOf("chokepoint6" to situationOf(-30.0))),
            spannungen = mapOf("TWN" to Spannungen.Wert(jetzt, "TWN", 80, 2.0, tag.toInt())),
            durchbrueche = listOf(Durchbrueche.Meldung("ki", "a", "u", jetzt, "q")),
            ensoIndex = Enso.Index(jetzt, listOf(Enso.Punkt("ASO", 2026, 0.4))),
        )
        val alt = Lagebild.Gemerkt(1L, Lagebild.rememberIt(Lagebild.statementsOf(reich)).mapValues { it.value + 5.0 })
        val a = Lagebild.changesOf(alt, Lagebild.statementsOf(reich))
        assertEquals(Lagebild.MAX_AENDERUNGEN, a.size)
    }

    @Test(timeout = 20_000)
    fun writeAndReadStoredState() {
        val g = Lagebild.Gemerkt(123L, mapOf("KONJUNKTUR.WACHSTUM" to 3.2))
        val l = Lagebild.readFrom(Lagebild.writeOut(g))!!
        assertEquals(123L, l.zeit)
        assertEquals(3.2, l.werte["KONJUNKTUR.WACHSTUM"]!!, 1e-9)
        assertNull(Lagebild.readFrom("kein json"))
        assertNotNull(Lagebild.readFrom("{}"))
        assertFalse(Lagebild.readFrom("{}")!!.werte.isNotEmpty())
    }
}
