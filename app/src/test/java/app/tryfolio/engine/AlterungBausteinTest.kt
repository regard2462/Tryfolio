package app.tryfolio.engine

import app.tryfolio.market.Catalog
import app.tryfolio.engine.Alter.Zustand
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate

// Honest aging: thresholds per profile, aged content (breakthroughs, country data, structures, IPO), gaps of the
// snapshots, manifest matches the built-in files, every maintained file has a profile.
class AlterungBausteinTest {

    @After fun navigateBack() { Uhr.advanceDays(0) }

    private fun dayOf(s: String): Long = LocalDate.parse(s).toEpochDay() * 86_400_000L + 3_600_000L
    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    // ------------------------------------------------------------ Thresholds

    @Test fun thresholdsPerProfile() {
        val p = Alter.LAGEBILD // 9 and 24 months
        assertEquals(Zustand.FRISCH, Alter.zustand("2026-11-09", p, dayOf("2027-08-08")))
        assertEquals(Zustand.ALT, Alter.zustand("2026-11-09", p, dayOf("2027-08-09")))
        assertEquals(Zustand.ALT, Alter.zustand("2026-11-09", p, dayOf("2028-11-08")))
        assertEquals(Zustand.VERALTET, Alter.zustand("2026-11-09", p, dayOf("2028-11-09")))
        assertTrue(Alter.isHiddenByAge("2026-11-09", p, dayOf("2029-01-01")))
        // Without a second threshold nothing is ever hidden
        assertEquals(Zustand.ALT, Alter.zustand("2026-11-09", Alter.REKORD, dayOf("2031-11-09")))
        assertFalse(Alter.isHiddenByAge("2020-01-01", Alter.REKORD, dayOf("2031-11-09")))
        assertFalse(Alter.isHiddenByAge("2020-01-01", Alter.LAENDER_PERSONEN, dayOf("2031-11-09")))
        // Unreadable date: old, but never hidden
        assertEquals(Zustand.ALT, Alter.zustand("", p, dayOf("2027-01-01")))
        assertFalse(Alter.isHiddenByAge("kaputt", p, dayOf("2031-01-01")))
        // Date in the future (misadjusted clock): fresh
        assertEquals(Zustand.FRISCH, Alter.zustand("2030-01-01", p, dayOf("2026-11-09")))
        assertEquals("11/2026", Alter.markOf("2026-11-09"))
        // Invalid days (31 February) are not a date and crash nothing
        assertNull(Alter.dayOf("2026-02-31"))
        assertEquals(Zustand.ALT, Alter.zustand("2026-02-31", p, dayOf("2027-01-01")))
        assertEquals("", Alter.markOf("x"))
        assertEquals("03/2027", Alter.markOf("2027-03"))
    }

    @Test fun everyFileHasProfile() {
        Datenbuendel.SCHEMA.keys.forEach { assertTrue(it, it in Alter.listedFiles()) }
        // The profile can never be missing
        assertEquals(Alter.STANDARD, Alter.ageProfileFor("unbekannt.json"))
    }

    // ------------------------------------------------------------ Manifest and maintained files

    @Test fun manifestMatchesBundledFiles() {
        // If this fails, a maintained file was changed: python tools/daten/manifest.py bauen, then sign
        // (tools/quellen/signieren.py daten-signieren) and daten-pruefen.
        val m = Datenbuendel.parseManifest(asset("daten/manifest.json").readText(Charsets.UTF_8))
        assertNotNull(m)
        m!!
        val sha = MessageDigest.getInstance("SHA-256")
        for ((name, d) in m.dateien) {
            val b = asset(name).readBytes()
            assertEquals("Pruefsumme $name (manifest.py bauen)", d.sha256, Datenbuendel.hexOf(sha.digest(b)))
            assertEquals(d.bytes, b.size.toLong())
            assertTrue("Stand $name", Alter.dayOf(d.stand) != null)
            assertTrue("Schema $name", d.schema <= (Datenbuendel.SCHEMA[name] ?: 0))
            // The file in the archive is the same
            val im = listOf(File("../daten/$name"), File("daten/$name")).first { it.exists() }
            assertEquals("Archiv $name", d.sha256, Datenbuendel.hexOf(sha.digest(im.readBytes())))
        }
        assertEquals(Datenbuendel.SCHEMA.keys, m.dateien.keys)
    }

    @Test fun everyDatedMaintainedFileIsInManifestOrExempt() {
        // Files with a top-level field "stand" in assets/: maintained, so in the manifest, except for the known exceptions
        // (snapshots with their own path, large government data, indicators).
        val ausnahmen = setOf(
            "copytrading/regierung.json", "copytrading/haus.json", "copytrading/senat.json",
            "copytrading/kongress.json", "copytrading/papier.json", "copytrading/praesident.json", "copytrading/vermoegen.json", "copytrading/verlauf.json",
            "copytrading/bilder.json",
            "copytrading/leerpositionen_fr.json", "copytrading/leerpositionen_se.json",
            "behoerden/lobbying.json", "behoerden/lobby_welt.json", "behoerden/entlassungen.json",
            "globus/laender.json", "indikatoren/allgemein.json", "indikatoren/finder_rueckblick.json", "indikatoren/tendenz_rueckblick.json", "indizes/sp500_mitglieder.json",
            // Averages from study and price data (0.78), built in, not delivered later via the data bundle
            "indikatoren/anomalien.json", "indikatoren/halbjahr.json", "indikatoren/weisheiten.json",
            "indikatoren/finder_rueckblick_ndx100.json", "indizes/ndx100_mitglieder.json",
            // Explanations of the situation: built in, not delivered later via the data bundle
            "welt/erklaerungen.json",
            "daten/manifest.json",
        )
        val wurzel = listOf(File("src/main/assets"), File("../app/src/main/assets")).first { it.exists() }
        val m = Datenbuendel.parseManifest(File(wurzel, "daten/manifest.json").readText(Charsets.UTF_8))!!
        val stand = Regex("^\\{\\s*\"(stand|Stand)\"\\s*:\\s*\"\\d{4}-\\d{2}")
        val fehlend = wurzel.walkTopDown().filter { it.isFile && it.extension == "json" && !it.path.replace('\\', '/').contains("/finanzwissen/") && !it.path.replace('\\', '/').contains("/anleitung/") }
            .filter { f -> f.inputStream().use { s -> val k = ByteArray(80); val n = s.read(k); String(k, 0, maxOf(n, 0)) }.let { stand.containsMatchIn(it) } }
            .map { it.relativeTo(wurzel).path.replace('\\', '/') }
            .filter { it !in m.dateien.keys && it !in ausnahmen }
            .toList()
        assertTrue("Gepflegte Dateien mit Stand ohne Eintrag im Manifest und ohne Ausnahme: $fehlend", fehlend.isEmpty())
    }

    @Test fun afterThresholdNoMaintainedContentIsFresh() {
        val m = Datenbuendel.parseManifest(asset("daten/manifest.json").readText(Charsets.UTF_8))!!
        for ((name, d) in m.dateien) {
            val p = Alter.ageProfileFor(name)
            val spaeter = LocalDate.parse(d.stand).plusMonths(p.warnenMonate.toLong() + 1).toEpochDay() * 86_400_000L
            assertTrue(name, Alter.zustand(d.stand, p, spaeter) != Zustand.FRISCH)
        }
    }

    // ------------------------------------------------------------ Breakthroughs

    private val inhalt = Durchbrueche.parseContent(
        """{"v":2,"stand":"2026-11-09","themen":[{"id":"krebs","e":[],"w":[{"s":"Phase 3","se":"Phase 3","de":"A","en":"A"},{"s":"Stand 05.08.2026","de":"B","en":"B"}],"r":[{"j":"2011","de":"R","en":"R"}]}]}""",
    )!!

    @Test fun situationOverviewsAge() {
        val t = inhalt.themen.single()
        assertEquals(2, Durchbrueche.agedContent(t, inhalt.stand, dayOf("2027-06-01")).w.size)
        assertEquals("Phase 3", Durchbrueche.agedContent(t, inhalt.stand, dayOf("2027-06-01")).w[0].s)
        // After nine months the date is on the mark, after 24 months they are dropped; the look back stays
        val alt = Durchbrueche.agedContent(t, inhalt.stand, dayOf("2027-09-01"))
        assertEquals("Phase 3  Stand 11/2026", alt.w[0].s)
        assertEquals("Phase 3  as of 11/2026", alt.w[0].se)
        assertEquals("Stand 05.08.2026", alt.w[1].s)
        val weg = Durchbrueche.agedContent(t, inhalt.stand, dayOf("2029-01-01"))
        assertTrue(weg.w.isEmpty())
        assertEquals(1, weg.r.size)
    }

    @Test fun viewAfterOneThreeAndFiveYearsWithoutCrash() {
        for (j in listOf(1, 3, 5)) {
            val jetzt = dayOf("2026-11-10") + 365L * j * 86_400_000L
            val b = Durchbrueche.viewFor(inhalt, emptyList(), jetzt)
            // The look back stays, so the topic stays; the situation pictures are gone after three years
            assertEquals(1, b.size)
            if (j >= 3) assertTrue(b.single().inhalt!!.w.isEmpty())
            assertEquals(1, b.single().inhalt!!.r.size)
        }
    }

    // ------------------------------------------------------------ Country data and structures

    private val ld = LaenderDaten.readFrom("""{"stand":"2026-11-06","l":{"DE":{"h":"Berlin","w":"Euro","s":"A","r":"B","f":"PARL_REP+B","m":"EU"}}}""", true)!!

    @Test fun datedPersonsAfterSixMonths() {
        assertEquals("A", LaenderDaten.agedContent(ld, true, dayOf("2027-04-30")).laender.getValue("DE").oberhaupt)
        val alt = LaenderDaten.agedContent(ld, true, dayOf("2027-05-06")).laender.getValue("DE")
        assertEquals("A (Stand 11/2026)", alt.oberhaupt)
        assertEquals("B (Stand 11/2026)", alt.regierungschef)
        assertEquals("Berlin", alt.hauptstadt)
        assertEquals("A (as of 11/2026)", LaenderDaten.agedContent(ld, false, dayOf("2029-01-01")).laender.getValue("DE").oberhaupt)
        // Without a date nothing
        val ohne = LaenderDaten.readFrom("""{"l":{"DE":{"s":"A"}}}""", true)!!
        assertEquals("A", LaenderDaten.agedContent(ohne, true, dayOf("2031-01-01")).laender.getValue("DE").oberhaupt)
    }

    @Test fun structuresAge() {
        val s = LaenderStrukturen.readFrom("""{"v":1,"l":{"ETH":[{"t":{"de":"T","en":"T"},"d":{"de":"Text","en":"Text"}}]}}""")!!
        fun d(x: LaenderStrukturen.Stand) = x.l.getValue("ETH").single().d
        assertEquals("Text", d(LaenderStrukturen.agedContent(s, "2026-11-09", dayOf("2027-10-01"))).de)
        assertEquals("Text (Stand 11/2026)", d(LaenderStrukturen.agedContent(s, "2026-11-09", dayOf("2027-11-10"))).de)
        assertEquals("Text (as of 11/2026)", d(LaenderStrukturen.agedContent(s, "2026-11-09", dayOf("2027-11-10"))).en)
        assertEquals("Veraltet (Stand 11/2026): Text", d(LaenderStrukturen.agedContent(s, "2026-11-09", dayOf("2029-11-10"))).de)
        // No readable date: unchanged
        assertEquals("Text", d(LaenderStrukturen.agedContent(s, "", dayOf("2031-01-01"))).de)
    }

    // ------------------------------------------------------------ Catalog

    @Test fun upcomingListingsDisappear() {
        // Only the rule: catalog date 2026-09-24, from six months on the list is dropped
        assertFalse(Alter.isHiddenByAge("2026-09-24", Alter.IPO_BEVORSTEHEND, dayOf("2027-03-23")))
        assertTrue(Alter.isHiddenByAge("2026-09-24", Alter.IPO_BEVORSTEHEND, dayOf("2027-03-24")))
        assertEquals(Zustand.ALT, Alter.zustand("2026-09-24", Alter.IPO_BEVORSTEHEND, dayOf("2026-12-24")))
    }

    // ------------------------------------------------------------ Health of the content

    @Test fun contentsWithCounter() {
        app.tryfolio.market.Quellen.resetForTest(null)
        val q = app.tryfolio.market.Quellen
        assertNull(q.readFrom<String>("wikipedia", "wahlen") { null })
        assertEquals(1, q.gesundheit.value.getValue("wikipedia").fehler)
        assertEquals(0L, q.inhalte.value.getValue("wahlen").gueltig)
        assertEquals(1, q.inhalte.value.getValue("wahlen").inFolge)
        // An empty list despite a response counts as a change of format
        assertTrue(q.readFrom("wikipedia", "wahlen") { emptyList<String>() }!!.isEmpty())
        assertEquals(2, q.gesundheit.value.getValue("wikipedia").fehler)
        assertEquals(2, q.inhalte.value.getValue("wahlen").inFolge)
        // A readable result remembers the time
        assertEquals(listOf(1), q.readFrom("wikipedia", "wahlen") { listOf(1) })
        val s = q.inhalte.value.getValue("wahlen")
        assertTrue(s.gueltig > 0)
        assertEquals(0, s.inFolge)
        assertEquals(2, q.gesundheit.value.getValue("wikipedia").fehler)
        // An error while reading itself (exception) counts like null
        assertNull(q.readFrom<String>("wikipedia", "wahlen") { error("kaputt") })
        assertEquals(3, q.gesundheit.value.getValue("wikipedia").fehler)
        // Saving and reading
        val text = Quellenbuendel.serializeContentStates(q.inhalte.value)
        assertEquals(q.inhalte.value, Quellenbuendel.parseContentStates(text))
        assertTrue(Quellenbuendel.parseContentStates("unsinn\nx\ty").isEmpty())
        q.resetForTest(null)
    }

    // ------------------------------------------------------------ Gaps

    @Test fun gapOpensAndCloses() {
        // Date 28.10.2026, first fetch on 03.04.2028 only gets the last month (from 03.03.2028)
        val (stand, luecke) = Luecke.rangeAfterFetch("2026-10-28", null, "2028-03-03", "2028-04-03")
        assertEquals("2028-04-03", stand)
        assertEquals(Luecke.Spanne("2026-10-28", "2028-03-03"), luecke)
        // Next fetch, continues steadily: the gap stays
        val (s2, l2) = Luecke.rangeAfterFetch(stand, luecke, "2028-04-01", "2028-04-04")
        assertEquals("2028-04-04", s2)
        assertEquals(luecke, l2)
        // A fetch that reaches back to before the gap closes it
        assertNull(Luecke.rangeAfterFetch(s2, l2, "2026-10-25", "2028-04-05").second)
        // Connected steadily: no gap
        assertNull(Luecke.rangeAfterFetch("2026-10-28", null, "2026-10-26", "2026-11-10").second)
        assertNull(Luecke.rangeAfterFetch("2026-10-28", null, "2026-11-01", "2026-11-10").second)
        // Without a readable date no gap can be quantified
        assertNull(Luecke.rangeAfterFetch("", null, "2028-03-03", "2028-04-03").second)
    }

    @Test fun fetchStartAndDisplay() {
        assertEquals("2026-11-07", Luecke.fetchStart("2026-11-10", "2026-11-12", 60, 30))
        assertEquals("2026-09-13", Luecke.fetchStart("2026-01-01", "2026-11-12", 60, 30))
        assertEquals("2026-10-13", Luecke.fetchStart("", "2026-11-12", 60, 30))
        val a = Luecke.displayOf("2028-04-03", Luecke.Spanne("2026-10-28", "2028-03-03"))!!
        assertEquals("2028-04-03", a.bis)
        assertNotNull(a.luecke)
        assertNull(Luecke.displayOf("kaputt", null))
        assertNull(Luecke.displayOf("2026-10-28", Luecke.Spanne("", ""))!!.luecke)
    }

    @Test fun windowCasesAfterOneThreeAndFiveYears() {
        // SEC (550 days), BaFin (400 days) and EU (60 days): after this time the date of the packages lies outside the window, but the
        // gap is shown instead of a silent empty page
        for (j in listOf(1, 3, 5)) {
            Uhr.advanceDays(365L * j)
            val heute = Uhr.heute()
            val abSec = heute.minusDays(550).toString()
            val (_, l) = Luecke.rangeAfterFetch("2026-09-30", null, Luecke.fetchStart("2026-09-30", heute.toString(), 60, 30), heute.toString())
            if (abSec > "2026-09-30") assertNotNull("Luecke nach $j Jahren", l)
            assertNotNull(Luecke.displayOf("2026-09-30", l))
        }
    }
}
