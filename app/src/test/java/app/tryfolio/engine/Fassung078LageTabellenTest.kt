package app.tryfolio.engine

import app.tryfolio.engine.Lagebild.Thema
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.ui.LageOffenText
import app.tryfolio.ui.LageTipp
import app.tryfolio.ui.LageWege
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

// Situation 0.78: expandable tables below the cards, maintained explanations, paths (sheet over the situation instead of globe).
class Fassung078LageTabellenTest {
    private val jetzt = LocalDate.of(2026, 11, 12).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val tag = jetzt / 86_400_000L

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)

    private fun tableOf(a: List<Lagebild.Aussage>, t: Thema, s: String) = a.first { it.thema == t }.tabellen.first { it.schluessel == s }

    // Excerpt from globus/konflikte.json (UCDP 26.1): the same war under two countries, a smaller conflict
    private val konflikte = Konflikte.readFrom(
        """{"jahr": 2025, "v": "26.1", "k": {
        "UKR": [["Government of Russia (Soviet Union)", "Government of Ukraine", 2]],
        "RUS": [["Government of Russia (Soviet Union)", "Government of Ukraine", 2]],
        "PHL": [["Government of Philippines", "CPP", 1]],
        "THA": [["Government of Cambodia (Kampuchea)", "Government of Thailand", 1], ["Government of Thailand", "Patani insurgents", 1]],
        "KHM": [["Government of Cambodia (Kampuchea)", "Government of Thailand", 1]]}}""",
    )!!

    @Test(timeout = 20_000)
    fun countryTablesSortedWithPreviousYear() {
        val d = Imf.Datensatz(
            abgerufen = jetzt,
            werte = mapOf(
                Imf.WACHSTUM to mapOf(
                    Imf.WELT to mapOf(2025 to 3.3, 2026 to 3.1), "DEU" to mapOf(2025 to 0.2, 2026 to 0.9),
                    "ARG" to mapOf(2025 to -1.3, 2026 to 4.5), "RUS" to mapOf(2026 to Double.NaN), "IND" to mapOf(2026 to 6.4),
                ),
                Imf.INFLATION to mapOf(Imf.WELT to mapOf(2025 to 5.8, 2026 to 4.3), "ARG" to mapOf(2025 to 219.9, 2026 to 41.3), "DEU" to mapOf(2026 to 2.1)),
            ),
        )
        val a = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, imf = d, jahr = 2026))
        val w = tableOf(a, Thema.KONJUNKTUR, "WACHSTUM_LAND")
        // All countries with a value (not only the largest), highest first; without a number (NaN) the country is missing; the world is not included
        assertEquals(listOf("IND", "ARG", "DEU"), w.zeilen.map { it.id })
        assertEquals(2026, w.jahr)
        assertEquals(-1.3, w.zeilen[1].vorher!!, 1e-9)
        assertNull(w.zeilen[0].vorher)
        assertEquals(listOf("ARG", "DEU"), tableOf(a, Thema.KONJUNKTUR, "INFLATION_LAND").zeilen.map { it.id })
        // The state with tables can be written and read
        val s = Lagebild.parseSituation(Lagebild.serializeSituation(Lagebild.Stand(jetzt, a)))!!
        assertEquals(3, s.aussagen.single().tabellen.first().zeilen.size)
    }

    @Test(timeout = 20_000)
    fun warsAndConflictsEachOnce() {
        val a = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, konflikte = konflikte))
        val kriege = tableOf(a, Thema.GEOPOLITIK, "KRIEGE")
        assertEquals(1, kriege.zeilen.size)
        assertEquals("Government of Russia (Soviet Union)|Government of Ukraine", kriege.zeilen[0].id)
        assertEquals(listOf("RUS", "UKR"), kriege.zeilen[0].teile)
        assertEquals(2025, kriege.jahr)
        val weitere = tableOf(a, Thema.GEOPOLITIK, "KONFLIKTE")
        // The border conflict under two countries counts once and comes first; no war among the further conflicts
        assertEquals(3, weitere.zeilen.size)
        assertEquals("Government of Cambodia (Kampuchea)|Government of Thailand", weitere.zeilen[0].id)
        assertTrue(weitere.zeilen.none { it.id.contains("Ukraine") })
        // The number of wars on the map matches the table
        assertEquals(kriege.zeilen.size.toDouble(), a.first().kennzahlen.first { it.schluessel == "KRIEGE" }.wert, 0.0)
    }

    @Test(timeout = 20_000)
    fun tensionChokepointDisasterBreakthrough() {
        val sp = mapOf(
            "TWN" to Spannungen.Wert(jetzt, "TWN", 80, 2.0, tag.toInt()), "UKR" to Spannungen.Wert(jetzt, "UKR", 300, 1.1, tag.toInt()),
            "KOR" to Spannungen.Wert(jetzt, "KOR", 10, Double.NaN, tag.toInt()),
        )
        fun situationOf(abw: Double?, vn: Double = 100.0) = Engpaesse.Lage(if (abw == null) 50.0 else vn * (1 + abw / 100), 0.0, 0.0, if (abw == null) null else vn, null, null)
        val u = Engpaesse.Uebersicht(jetzt, tag.toInt(), mapOf("chokepoint6" to situationOf(-30.0), "chokepoint1" to situationOf(5.0), "chokepoint26" to situationOf(null)))
        val heute = LocalDate.ofEpochDay(tag)
        val kat = Katastrophen.Stand(
            jetzt,
            listOf(
                Katastrophen.Ereignis("FL", false, heute.minusDays(3).toString(), heute.toString(), listOf("PHL")),
                Katastrophen.Ereignis("TC", true, heute.minusDays(2).toString(), heute.toString(), listOf("PHL", "VNM")),
                Katastrophen.Ereignis("EQ", true, heute.minusDays(2).toString(), heute.toString(), listOf("JPN")),
            ),
        )
        val m = listOf(
            Durchbrueche.Meldung("ki", "a", "u", jetzt - 86_400_000L, "q1"), Durchbrueche.Meldung("ki", "b", "u", jetzt - 2 * 86_400_000L, "q2"),
            Durchbrueche.Meldung("fusion", "c", "u", jetzt - 20 * 86_400_000L, "q3"),
        )
        val a = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, spannungen = sp, engpaesse = u, katastrophen = kat, durchbrueche = m))
        // Tension areas: strongest rise first, without a number no entry, state of the newest day
        val s = tableOf(a, Thema.GEOPOLITIK, "SPANNUNG")
        assertEquals(listOf("TWN", "UKR"), s.zeilen.map { it.id })
        assertEquals(tag, s.stand)
        // Chokepoints: all, largest decline first, without a previous year's value at the end (with transits per day)
        val e = tableOf(a, Thema.ROHSTOFFE, "ENGPAESSE")
        assertEquals(listOf("chokepoint6", "chokepoint1", "chokepoint26"), e.zeilen.map { it.id })
        assertNull(e.zeilen[2].wert)
        assertEquals(50, e.zeilen[2].zahl)
        // Disasters per country: red first, types in a fixed order, earthquakes do not count
        val k = tableOf(a, Thema.KLIMA, "KATASTROPHEN_LAND")
        assertEquals(listOf("PHL", "VNM"), k.zeilen.map { it.id })
        assertEquals(listOf("TC", "FL"), k.zeilen[0].teile)
        assertEquals(2.0, k.zeilen[0].wert!!, 0.0)
        assertEquals(1, k.zeilen[0].zahl)
        // Breakthroughs per topic: new ones of the last seven days, newest headline with source
        val d = tableOf(a, Thema.TECHNIK, "DURCHBRUCH_THEMA")
        assertEquals(listOf("ki", "fusion"), d.zeilen.map { it.id })
        assertEquals(2.0, d.zeilen[0].wert!!, 0.0)
        assertEquals(listOf("a", "q1"), d.zeilen[0].teile)
        assertEquals(0.0, d.zeilen[1].wert!!, 0.0)
        // Without NaN in the state: writing succeeds
        assertNotNull(Lagebild.parseSituation(Lagebild.serializeSituation(Lagebild.Stand(jetzt, a))))
    }

    @Test(timeout = 20_000)
    fun ratePathAndMerging() {
        val pfad = listOf(Zinserwartung.Monat(2026, 11, 3.88), Zinserwartung.Monat(2026, 12, 3.70), Zinserwartung.Monat(2027, 11, 3.2))
        val a = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, zins = Zinserwartung.expectationOf(pfad)))
        // The rate per month is shown by the interest card in the outlook, the situation keeps no monthly table of its own
        assertTrue(a.first { it.thema == Thema.ZINSEN }.tabellen.isEmpty())
        // A new fetch without a table leaves the old one; a new table replaces the old one
        val alt = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, konflikte = konflikte))
        val ohne = listOf(Lagebild.Aussage(Thema.GEOPOLITIK, alt.first().kennzahlen, "globus/engpaesse"))
        assertEquals(2, Lagebild.mergeEntries(alt, ohne).first().tabellen.size)
        val neuK = Konflikte.Stand(2026, "x", mapOf("SDN" to listOf(Konflikte.Konflikt("Government of Sudan", "RSF, SFA, SPLM/A-North", 2))))
        val neu = Lagebild.statementsOf(Lagebild.Eingabe(jetzt, konflikte = neuK))
        val z = Lagebild.mergeEntries(alt, neu).first().tabellen.first { it.schluessel == "KRIEGE" }
        assertEquals(2026, z.jahr)
    }

    // ------------------------------------------------------------ Paths: everything stays in the situation, except the path at the end

    @Test(timeout = 20_000)
    fun tipsStayInTheSituation() {
        fun z(id: String, vararg teile: String) = Lagebild.Zeile(id, teile = teile.toList())
        assertEquals(LageTipp.Land("DEU"), LageWege.zeile("WACHSTUM_LAND", z("DEU")))
        assertEquals(LageTipp.Land("ARG"), LageWege.zeile("INFLATION_LAND", z("ARG")))
        assertEquals(LageTipp.Land("PHL"), LageWege.zeile("KATASTROPHEN_LAND", z("PHL")))
        assertEquals(LageTipp.Land("SOM"), LageWege.zeile("KRIEGE", z("Government of Somalia|Al-Shabaab", "SOM")))
        // Several countries: each name is its own tap target, the row itself opens nothing
        assertNull(LageWege.zeile("KRIEGE", z("A|B", "RUS", "UKR")))
        assertEquals(LageTipp.Spannung("TWN"), LageWege.zeile("SPANNUNG", z("TWN")))
        assertEquals(LageTipp.Engpass("chokepoint6"), LageWege.zeile("ENGPAESSE", z("chokepoint6")))
        assertEquals(LageTipp.Durchbruch("ki"), LageWege.zeile("DURCHBRUCH_THEMA", z("ki")))
        assertNull(LageWege.zeile("ZINS_PFAD", z("2026-12")))
        for (s in listOf("WACHSTUM_LAND", "INFLATION_LAND", "KATASTROPHEN_LAND", "KRIEGE", "KONFLIKTE", "SPANNUNG", "ENGPAESSE", "DURCHBRUCH_THEMA", "ZINS_PFAD")) {
            LageWege.zeile(s, z("X", "X"))?.let { assertTrue(s, LageWege.staysInSituation(it)) }
        }
        assertTrue(LageWege.staysInSituation(LageTipp.Abschnitt("KONJUNKTUR.WACHSTUM_LAND")))
        // Only the path at the end of the table changes the page, and exactly to the layer or the section
        assertEquals(LageTipp.Seite("globus/wachstum"), LageWege.pathOf(Thema.KONJUNKTUR))
        assertEquals(LageTipp.Seite("maerkte/ausblick/zins"), LageWege.pathOf(Thema.ZINSEN))
        assertEquals(LageTipp.Seite("globus/engpaesse/weltlage"), LageWege.pathOf(Thema.GEOPOLITIK))
        assertEquals(LageTipp.Seite("globus/engpaesse"), LageWege.pathOf(Thema.ROHSTOFFE))
        assertEquals(LageTipp.Seite("globus/engpaesse/weltlage"), LageWege.pathOf(Thema.KLIMA))
        assertEquals(LageTipp.Seite("maerkte/trends/durchbrueche"), LageWege.pathOf(Thema.TECHNIK))
        for (t in Thema.entries) assertFalse(LageWege.staysInSituation(LageWege.pathOf(t)))
    }

    @Test(timeout = 20_000)
    fun openSectionsStayRemembered() {
        var t = ""
        t = LageOffenText.switchTo(t, "KONJUNKTUR.WACHSTUM_LAND")
        t = LageOffenText.switchTo(t, "KLIMA.ENSO")
        assertTrue(LageOffenText.containsAny(t, "KONJUNKTUR.WACHSTUM_LAND"))
        assertTrue(LageOffenText.containsAny(t, "KLIMA.ENSO"))
        assertFalse(LageOffenText.containsAny(t, "KONJUNKTUR.WACHSTUM"))
        // The text is the remembered state: unchanged after closing a sheet
        val gemerkt = t
        assertEquals(gemerkt, LageOffenText.openResource(t, "KLIMA.ENSO"))
        t = LageOffenText.switchTo(t, "KONJUNKTUR.WACHSTUM_LAND")
        assertEquals("KLIMA.ENSO", t)
        assertEquals("", LageOffenText.switchTo(t, "KLIMA.ENSO"))
        assertEquals("KONJUNKTUR.WACHSTUM_LAND", LageWege.sectionOf(Thema.KONJUNKTUR, "WACHSTUM_LAND"))
    }

    // ------------------------------------------------------------ Explanations

    private val strich = Regex("[–—]| - ")

    @Test(timeout = 20_000)
    fun oneSentenceForEveryConflictAreaAndChokepoint() {
        val e = LageErklaerungen.readFrom(asset(LageErklaerungen.DATEI))!!
        assertNotNull(Alter.dayOf(e.stand))
        val k = Konflikte.readFrom(asset(Konflikte.DATEI))!!
        val alle = k.nachLand.values.flatten().map { Lagebild.conflictKey(it) }.toSet()
        assertTrue(alle.size >= 10)
        val fehlen = alle.filter { id -> e.konflikte[id]?.let { it.sentenceOrRate(true) == null || it.sentenceOrRate(false) == null || it.titleOf(true) == null || it.titleOf(false) == null } ?: true }
        assertTrue("Ohne Erklaerung: $fehlen", fehlen.isEmpty())
        for (g in Spannungen.GEBIETE) assertTrue(g.id, e.gebiete[g.id]?.let { it.sentenceOrRate(true) != null && it.sentenceOrRate(false) != null } == true)
        for (s in Engpaesse.STELLEN) assertTrue(s.id, e.engpaesse[s.id]?.let { it.sentenceOrRate(true) != null && it.sentenceOrRate(false) != null } == true)
        // No entries for unknown things (typo in the key)
        assertTrue((e.konflikte.keys - alle).isEmpty())
        assertTrue((e.gebiete.keys - Spannungen.GEBIETE.map { it.id }.toSet()).isEmpty())
        assertTrue((e.engpaesse.keys - Engpaesse.STELLEN.map { it.id }.toSet()).isEmpty())
        // No dashes, no questions, at most two sentences
        val texte = (e.konflikte.values + e.gebiete.values + e.engpaesse.values).flatMap { listOf(it.de, it.en, it.tde, it.ten) }.filter { it.isNotEmpty() }
        for (x in texte) {
            assertFalse(x, strich.containsMatchIn(x))
            assertFalse(x, x.contains('?'))
            assertTrue(x, Regex("[.;] [A-ZÄÖÜ]").findAll(x).count() <= 1)
        }
    }

    @Test(timeout = 20_000)
    fun tableExplanationsInGermanAndEnglish() {
        val schluessel = listOf("WACHSTUM_LAND", "INFLATION_LAND", "ZINS_PFAD", "KRIEGE", "KONFLIKTE", "SPANNUNG", "ENGPAESSE", "ENSO", "KATASTROPHEN_LAND", "DURCHBRUCH_THEMA", "BESCHLEUNIGT")
        for (s in schluessel) for (x in listOf(De, En)) {
            val text = x.lbExplain(s, "5 %")
            assertTrue(s, text.isNotBlank())
            assertFalse(text, strich.containsMatchIn(text))
            assertFalse(text, text.contains('?'))
            assertTrue(x.lbTab(s) != s)
        }
        for (t in Thema.entries) for (x in listOf(De, En)) assertTrue(x.lbPath(t.name).isNotBlank())
        assertEquals("Im Globus ansehen", De.lbPath("KONJUNKTUR"))
        assertEquals("Zu den Durchbrüchen", De.lbPath("TECHNIK"))
        assertEquals("Zum Ausblick", De.lbPath("ZINSEN"))
    }
}
