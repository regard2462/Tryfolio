package app.tryfolio.engine

import app.tryfolio.i18n.Fassung090RestTexte
import app.tryfolio.market.NasdaqKalender
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

// 0.90, remaining items: country sheet loads in parts, central bank dates December 2026, Yemen conflict and government.
class Fassung090RestTest {

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    // ---------- 1. country sheet ----------

    @Test
    fun stateWaitsForDeadlineAndMarksOutage() {
        val L = LaenderLaden090
        assertEquals(LaenderLaden090.Stand.LAEDT, L.stateOf(0, 23, 0))
        assertEquals(LaenderLaden090.Stand.LAEDT, L.stateOf(L.FRIST_MS - 1, 3, 0))
        assertEquals(LaenderLaden090.Stand.LANGSAM, L.stateOf(L.FRIST_MS, 3, 0))
        assertEquals(LaenderLaden090.Stand.LANGSAM, L.stateOf(60_000, 1, 2))
        assertEquals(LaenderLaden090.Stand.AUSGEFALLEN, L.stateOf(1_000, 0, 2))
        assertEquals(LaenderLaden090.Stand.FERTIG, L.stateOf(1_000, 0, 0))
        assertTrue("Frist kurz genug, um vor den frueheren 12 s zu warnen", L.FRIST_MS in 1_000L..6_000L)
    }

    @Test
    fun partialResultsArriveImmediatelyEvenIfOneSourceHangs() = runBlocking {
        val zeiten = java.util.concurrent.ConcurrentHashMap<String, Long>()
        val ergebnisse = java.util.Collections.synchronizedMap(HashMap<String, String?>())
        val t0 = System.nanoTime()
        val quellen = listOf<Pair<String, suspend () -> String?>>(
            "schnell" to { "a" },
            "mittel" to { delay(100); "b" },
            "haengt" to { delay(700); "c" },
            "fehler" to { throw IllegalStateException("Netz") },
            "leer" to { null },
        )
        LaenderLaden090.collectAll(quellen) { name, r ->
            zeiten[name] = (System.nanoTime() - t0) / 1_000_000
            ergebnisse[name] = r
        }
        assertEquals(5, zeiten.size)
        assertEquals("a", ergebnisse["schnell"])
        assertEquals("b", ergebnisse["mittel"])
        assertEquals("c", ergebnisse["haengt"])
        assertNull(ergebnisse["fehler"])
        assertNull(ergebnisse["leer"])
        // concurrently, not one after another: the fast source reports long before the hanging one, and everything together takes as long as the slowest
        assertTrue("schnell ${zeiten["schnell"]} ms", zeiten.getValue("schnell") < 300)
        assertTrue("haengt ${zeiten["haengt"]} ms", zeiten.getValue("haengt") >= 650)
        assertTrue("gesamt ${zeiten.values.max()} ms", zeiten.values.max() < 1_500)
        assertTrue(zeiten.getValue("schnell") < zeiten.getValue("haengt") - 400)
    }

    @Test
    fun loadingNoteTextsAreBilingualWithoutDashes() {
        assertEquals(Fassung090RestTexte.keyOf(true), Fassung090RestTexte.keyOf(false))
        for (de in listOf(true, false)) for (k in Fassung090RestTexte.keyOf(de)) {
            val t = Fassung090RestTexte.text(de, k, "5", "23")
            if (k.startsWith("lb.")) assertTrue(t.contains("5") && t.contains("23"))
            assertFalse(t.contains("{0}") || t.contains("{1}"))
            assertFalse(t.contains('–') || t.contains('—') || t.contains(';') || t.contains('?'))
        }
    }

    // ---------- 2. calendar: central bank dates December 2026 (sources see report, fetched 15.12.2026) ----------

    @Test
    fun ecbRateDecisionOn17December2026At1415Cet() {
        val ezb = KalenderTermine.MAKRO.filter { it.art == TradeCalendar.MakroArt.EZB && it.datum == LocalDate.of(2026, 12, 17) }
        assertEquals(1, ezb.size)
        val t = ezb.single().termin
        assertEquals("Euro Zone", t.land)
        assertEquals(LocalDate.of(2026, 12, 17).toEpochDay(), t.tag)
        // The calendar keeps minutes on the New York clock; in Central Europe it is 14:15 (ECB decision 14:15 CET, press conference 14:45)
        val ms = NasdaqKalender.instantOf(t)!!
        val berlin = java.time.Instant.ofEpochMilli(ms).atZone(ZoneId.of("Europe/Berlin"))
        assertEquals(LocalDate.of(2026, 12, 17), berlin.toLocalDate())
        assertEquals(14, berlin.hour)
        assertEquals(15, berlin.minute)
        // Rate decision type: recognized as ECB, also from the Nasdaq calendar
        assertEquals(TradeCalendar.MakroArt.EZB, TradeCalendar.macroKind(t))
    }

    @Test
    fun fedAndCpiInDecember2026() {
        // Fed: meeting 8 and 9 December, decision on the 9th (federalreserve.gov); there is no meeting on 15./16. in December
        val fed = KalenderTermine.FED.filter { it.year == 2026 && it.monthValue == 12 }
        assertEquals(listOf(LocalDate.of(2026, 12, 9)), fed)
        val fedZeit = KalenderTermine.MAKRO.first { it.art == TradeCalendar.MakroArt.FED && it.datum == LocalDate.of(2026, 12, 9) }.termin
        val fedBerlin = java.time.Instant.ofEpochMilli(NasdaqKalender.instantOf(fedZeit)!!).atZone(ZoneId.of("Europe/Berlin"))
        assertEquals(20, fedBerlin.hour)
        // CPI November: 10 December, 8:30 New York (bls.gov)
        assertTrue(KalenderTermine.CPI.contains(LocalDate.of(2026, 12, 10)))
        // ECB: meeting 16 and 17 December, decision on the 17th
        assertEquals(listOf(LocalDate.of(2026, 10, 29), LocalDate.of(2026, 12, 17)), KalenderTermine.EZB.filter { it.year == 2026 })
    }

    // ---------- 3. Yemen ----------

    @Test
    fun yemenPagesNameHouthiAndRecognizedGovernment() {
        val huthi = "Government of Yemen (North Yemen)"
        assertEquals("Huthi-Regierung in Sanaa", Konflikte.displayConflictSide(huthi, null, true))
        assertEquals("Houthi government in Sanaa", Konflikte.displayConflictSide(huthi, null, false))
        assertTrue(Konflikte.displayConflictSide("Forces of the Presidential Leadership Council", null, true).contains("anerkannte Regierung"))
        assertTrue(Konflikte.displayConflictSide("Forces of the Presidential Leadership Council", null, false).contains("recognised government"))
        assertEquals("Südlicher Übergangsrat (STC)", Konflikte.displayConflictSide("STC", null, true))
        // Even with a country map it stays this way: "Jemen" would be the state, not the Houthis
        val karte = GlobusKarte(listOf(GlobusLand("YE", "YEM", "Jemen", "Yemen", emptyArray(), IntArray(0))), emptyList())
        assertEquals("Huthi-Regierung in Sanaa", Konflikte.displayConflictSide(huthi, karte, true))
        // Several governments on one side remain country names
        assertEquals(
            "Regierung Vereinigtes Königreich und Regierung USA",
            Konflikte.displayConflictSide("Government of United Kingdom, Government of United States of America", null, true),
        )
        // other short forms untouched
        assertEquals("KNU", Konflikte.displayConflictSide("KNU", null, true))
    }

    @Test
    fun yemenDataInSheetMatchesUcdp() {
        val k = Konflikte.readFrom(asset("globus/konflikte.json").readText(Charsets.UTF_8))!!
        val jemen = k.nachLand.getValue("YEM")
        assertTrue(jemen.any { it.seiteA == "Government of Yemen (North Yemen)" && it.seiteB == "Forces of the Presidential Leadership Council" })
        assertTrue(jemen.any { it.seiteA.contains("United Kingdom") && it.seiteB == "Government of Yemen (North Yemen)" })
        assertTrue(jemen.any { it.seiteA == "Government of Israel" && it.seiteB == "Government of Yemen (North Yemen)" })
    }

    @Test
    fun yemenHasNoPartyGovernmentAnymore() {
        val d = LaenderParteien.readFrom(asset("globus/parteien.json").readText(Charsets.UTF_8))!!
        assertNull(d.laender["YEM"])
        assertTrue(d.laender.containsKey("DEU"))
        assertTrue("YEM" in LaenderParteien.OHNE_PARTEIREGIERUNG)
    }

    // ---------- 4. central bank dates BoE, BoJ, SNB (official calendars, fetched 15.12.2026) ----------

    private fun berlin(t: NasdaqKalender.Wirtschaftstermin, zone: String) =
        java.time.Instant.ofEpochMilli(NasdaqKalender.instantOf(t)!!).atZone(ZoneId.of(zone))

    @Test
    fun boeBojSnbAsFixedDates() {
        fun daysOf(a: TradeCalendar.MakroArt) = KalenderTermine.MAKRO.filter { it.art == a }
        assertEquals(16, daysOf(TradeCalendar.MakroArt.BOE).size)
        assertEquals(16, daysOf(TradeCalendar.MakroArt.BOJ).size)
        assertEquals(8, daysOf(TradeCalendar.MakroArt.SNB).size)
        // December 2026
        val boe = daysOf(TradeCalendar.MakroArt.BOE).single { it.datum == LocalDate.of(2026, 12, 17) }.termin
        assertEquals("United Kingdom", boe.land)
        val l = berlin(boe, "Europe/London")
        assertEquals(12, l.hour); assertEquals(0, l.minute); assertEquals(LocalDate.of(2026, 12, 17), l.toLocalDate())
        assertEquals(13, berlin(boe, "Europe/Berlin").hour)
        val snb = daysOf(TradeCalendar.MakroArt.SNB).single { it.datum == LocalDate.of(2026, 12, 10) }.termin
        assertEquals("Switzerland", snb.land)
        val z = berlin(snb, "Europe/Zurich")
        assertEquals(9, z.hour); assertEquals(30, z.minute); assertEquals(LocalDate.of(2026, 12, 10), z.toLocalDate())
        val boj = daysOf(TradeCalendar.MakroArt.BOJ).single { it.datum == LocalDate.of(2026, 12, 18) }.termin
        assertEquals("Japan", boj.land)
        assertNull(NasdaqKalender.instantOf(boj))
        // 2027 (BoE 16.12., BoJ 17.12., SNB 16.12.)
        assertTrue(KalenderTermine.BOE.contains(LocalDate.of(2027, 12, 16)))
        assertTrue(KalenderTermine.BOJ.contains(LocalDate.of(2027, 12, 17)))
        assertTrue(KalenderTermine.SNB.contains(LocalDate.of(2027, 12, 16)))
        // Thursday at the BoE
        assertTrue(KalenderTermine.BOE.all { it.dayOfWeek == java.time.DayOfWeek.THURSDAY })
        // Recognition from the Nasdaq calendar
        fun nq(land: String, name: String) = NasdaqKalender.Wirtschaftstermin(0, 0, land, name, null, null, null)
        assertEquals(TradeCalendar.MakroArt.BOE, TradeCalendar.macroKind(nq("United Kingdom", "BoE Interest Rate Decision")))
        assertEquals(TradeCalendar.MakroArt.BOJ, TradeCalendar.macroKind(nq("Japan", "BoJ Interest Rate Decision")))
        assertEquals(TradeCalendar.MakroArt.SNB, TradeCalendar.macroKind(nq("Switzerland", "SNB Interest Rate Decision")))
        assertNull(TradeCalendar.macroKind(nq("Japan", "BoJ Summary of Opinions")))
    }

    @Test
    fun ecbTimeFollowsDaylightSavingOfBothSides() {
        // 29.10.2026: Europe has already changed its clocks, the USA not yet; 18.3.2027 the other way round. Always 14:15 in Frankfurt.
        for (tag in listOf(LocalDate.of(2026, 10, 29), LocalDate.of(2027, 3, 18), LocalDate.of(2026, 12, 17), LocalDate.of(2027, 7, 22))) {
            val t = KalenderTermine.MAKRO.single { it.art == TradeCalendar.MakroArt.EZB && it.datum == tag }.termin
            val b = berlin(t, "Europe/Berlin")
            assertEquals(tag.toString(), 14, b.hour); assertEquals(15, b.minute)
        }
    }

    @Test
    fun reportsAndAlertsKnowAllCentralBanks() {
        val neu = listOf(TradeCalendar.MakroArt.BOE, TradeCalendar.MakroArt.BOJ, TradeCalendar.MakroArt.SNB)
        for (deutsch in listOf(true, false)) for (a in neu) {
            val k = a.name.lowercase()
            for (t in listOf(
                app.tryfolio.i18n.Funktionen0812Texte.text(deutsch, "bericht.$k"), app.tryfolio.i18n.Nachrichten0812Texte.text(deutsch, "morgen.$k"),
                app.tryfolio.i18n.AlarmRadar0812Texte.text(deutsch, "makro.$k"),
            )) {
                assertTrue("$k $deutsch", t.isNotBlank())
                assertFalse(t.contains('–') || t.contains('—') || t.contains(';'))
            }
            // Morning and evening report supply one row for each type
            val zeile = MorgenBericht.morningLines(emptyList(), listOf(AbendBericht.Termin.Makro(a)), { "" }, { key, w -> app.tryfolio.i18n.Nachrichten0812Texte.text(deutsch, key, *w.toTypedArray()) })
            assertTrue(zeile.single().contains(if (a == TradeCalendar.MakroArt.BOE) "BoE" else if (a == TradeCalendar.MakroArt.BOJ) "BoJ" else "SNB"))
            val abend = AbendBericht.linesFor(
                AbendBericht.Paar(null, null), listOf(AbendBericht.Termin.Makro(a)), true, { "" }, { "" },
                { key, w -> app.tryfolio.i18n.Funktionen0812Texte.text(deutsch, key, *w.toTypedArray()) },
            )
            assertTrue(abend.single().contains(a.name.let { if (it == "BOE") "BoE" else if (it == "BOJ") "BoJ" else "SNB" }))
        }
        // Alarm radar: a reminder per type on the day of the event
        val an = AlarmEinstellung(makroErinnerung = true, erinnerungMin = 9 * 60)
        val tag = LocalDate.of(2026, 12, 17)
        val jetzt = java.time.Instant.parse("2026-12-17T07:00:00Z").toEpochMilli()
        val arten = TerminErinnerungen.macroOf(KalenderTermine.MAKRO, tag, jetzt, 9 * 60, an).map { it.art }.toSet()
        assertTrue(arten.containsAll(listOf(TradeCalendar.MakroArt.EZB, TradeCalendar.MakroArt.BOE)))
        assertTrue(TerminErinnerungen.macroOf(KalenderTermine.MAKRO, LocalDate.of(2026, 12, 18), jetzt, 9 * 60, an).any { it.art == TradeCalendar.MakroArt.BOJ })
    }

    // ---------- 5. stability in the overall picture (BU-10) ----------

    private fun countryOf(code: String, inflation: Double, schulden: Double, saldo: Double, arbeitslos: Double, leistung: Double): Imf.Datensatz {
        val w = HashMap<String, HashMap<String, Map<Int, Double>>>()
        fun e(k: String, v: Double) { w.getOrPut(k) { HashMap() }[code] = mapOf(2026 to v) }
        e(Imf.INFLATION, inflation); e(Imf.SCHULDEN, schulden); e(Imf.HAUSHALT, saldo); e(Imf.ARBEITSLOS, arbeitslos); e(Imf.LEISTUNG, leistung)
        return Imf.Datensatz(0L, w, 3)
    }

    private fun stab(d: Imf.Datensatz, code: String, pv: Double?, konflikt: Int): GlobusGesamt.BereichErgebnis {
        val z = GlobusGesamt.Zusatz(wgi = if (pv != null) mapOf("PV" to pv) else emptyMap(), sicherheit = GlobusGesamt.Sicherheit(konflikt, 0, 0, 0))
        return GlobusGesamt.countryCategories(d, code, 2026, z).single { it.bereich == GlobusGesamt.Bereich.STABILITAET }
    }

    @Test
    fun stabilityCappedForWarAndLowPoliticalStability() {
        // Economic figures like Yemen (mean 61 points): without war and PV the mean applies
        val d = countryOf("YEM", inflation = 5.0, schulden = 50.0, saldo = -0.4, arbeitslos = 17.3, leistung = -3.3)
        val ohne = stab(d, "YEM", null, 0)
        assertTrue("Mittel ${ohne.punkte}", ohne.punkte in 55.0..70.0)
        // Conflict in the country: at most 50; war: at most 25; PV percentile 0: at most 30; the lowest limit applies
        assertEquals(50.0, stab(d, "YEM", null, 1).punkte, 1e-9)
        assertEquals(25.0, stab(d, "YEM", null, 2).punkte, 1e-9)
        assertEquals(30.0, stab(d, "YEM", 0.0, 0).punkte, 1e-9)
        assertEquals(30.0, stab(d, "YEM", 0.0, 1).punkte, 1e-9)
        assertEquals(25.0, stab(d, "YEM", 0.0, 2).punkte, 1e-9)
        // PV linear: percentile 25 gives 65 points, from 50 no limit
        assertEquals(minOf(ohne.punkte, 65.0), stab(d, "YEM", 25.0, 0).punkte, 1e-9)
        assertEquals(ohne.punkte, stab(d, "YEM", 50.0, 0).punkte, 1e-9)
        // A country with a good mean under war is capped too (Ukraine, Sudan, Myanmar apply alike)
        val gut = countryOf("UKR", inflation = 2.0, schulden = 30.0, saldo = 0.0, arbeitslos = 3.0, leistung = 0.0)
        assertEquals(100.0, stab(gut, "UKR", null, 0).punkte, 1e-9)
        assertEquals(25.0, stab(gut, "UKR", 5.0, 2).punkte, 1e-9)
        // Peaceful country with high PV stays unchanged, ingredients name the limit only where it applies
        assertEquals(100.0, stab(gut, "UKR", 80.0, 0).punkte, 1e-9)
        assertTrue(stab(gut, "UKR", 80.0, 0).zutaten.none { it.art.name.startsWith("DECKEL") })
        assertTrue(stab(gut, "UKR", 5.0, 2).zutaten.any { it.art == GlobusGesamt.Art.DECKEL_KRIEG && it.wert == 25.0 })
        assertTrue(stab(gut, "UKR", 5.0, 2).zutaten.any { it.art == GlobusGesamt.Art.DECKEL_PV })
        // Involvement abroad (konfliktAusland) does not lower stability
        val z = GlobusGesamt.Zusatz(wgi = emptyMap(), sicherheit = GlobusGesamt.Sicherheit(0, 0, 0, 0, konfliktAusland = 1))
        assertEquals(100.0, GlobusGesamt.countryCategories(gut, "UKR", 2026, z).single { it.bereich == GlobusGesamt.Bereich.STABILITAET }.punkte, 1e-9)
    }

    // ---------- 6. divided rule ----------

    @Test
    fun dividedRuleIsNamedWithSource() {
        for (a3 in listOf("YEM", "LBY", "SDN", "MMR")) {
            for (de in listOf(true, false)) {
                val t = Fassung090RestTexte.text(de, "geteilt.$a3")
                assertTrue(a3, t.startsWith(if (de) "Geteilte Herrschaft" else "Divided rule"))
                assertTrue(t.contains(if (de) "Quelle: " else "Source: "))
                assertFalse(t.contains('–') || t.contains('—') || t.contains(';') || t.contains('?'))
            }
        }
        assertNull(Fassung090RestTexte.sharedNote("DEU"))
        assertTrue(Fassung090RestTexte.sharedNote("YEM")!!.contains("Huthi"))
        assertEquals(Fassung090RestTexte.keyOf(true), Fassung090RestTexte.keyOf(false))
    }
}
