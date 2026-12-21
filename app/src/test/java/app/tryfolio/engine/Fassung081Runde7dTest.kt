package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.Runde7dTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// round 7 (markets, globe, country pages): German names, governing parties in the seat distribution, election dates, currency names,
// USA's withdrawal from the WHO, names of the heatmap, economic dates, conflicts, profile, headlines, texts of both languages.
class Fassung081Runde7dTest {
    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private val politik by lazy { LaenderPolitik.lesen(asset("globus/politik.json").readText(Charsets.UTF_8))!! }
    private val parteien by lazy { LaenderParteien.lesen(asset("globus/parteien.json").readText(Charsets.UTF_8))!! }
    private val institutionen by lazy { Institutionen.lesen(asset("globus/institutionen.json").readText(Charsets.UTF_8))!! }

    // ------------------------------------------------------------ Texts

    @Test fun texteHabenBeideSprachenUndKeineGedankenstriche() {
        assertEquals(Runde7dTexte.schluessel(true), Runde7dTexte.schluessel(false))
        for (k in Runde7dTexte.schluessel(true)) for (de in listOf(true, false)) {
            val t = Runde7dTexte.text(de, k)
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Signale", t.contains("Signale"))
        }
    }

    // ------------------------------------------------------------ Names

    @Test fun deutscheNamenFuerParteienGerichteBehoerden() {
        val de = NamenDe.land(politik.laender.getValue("DEU"), "DEU", "DE", "Germany", "Deutschland")
        val namen = de.parlament!!.parteien.map { it.name.je(true) }
        assertTrue("Alternative für Deutschland (AfD)" in namen)
        assertTrue("Christlich Demokratische Union (CDU)" in namen)
        assertTrue("Die Linke" in namen)
        assertEquals("Bundesverfassungsgericht", de.gericht!!.je(true))
        // the English name is kept as second text (search in the info sheet, display below the name)
        assertEquals("Alternative for Germany (AfD)", de.parlament!!.parteien.first { it.name.je(true).startsWith("Alternative") }.name.en)
        assertTrue(de.behoerden.any { it.name.je(true) == "Statistisches Bundesamt" })
        val us = NamenDe.land(politik.laender.getValue("USA"), "USA", "US", "United States", "Vereinigte Staaten")
        assertEquals("Oberster Gerichtshof der Vereinigten Staaten", us.gericht!!.je(true))
        assertTrue(us.behoerden.any { it.name.je(true) == "US-Börsenaufsicht" })
        val jp = NamenDe.land(politik.laender.getValue("JPN"), "JPN", "JP", "Japan", "Japan")
        assertTrue(jp.parlament!!.parteien.any { it.name.je(true) == "Liberaldemokratische Partei (LDP)" })
        assertTrue(jp.behoerden.any { it.name.je(true) == "Statistikamt Japans" })
        val na = NamenDe.land(politik.laender.getValue("NAM"), "NAM", "NA", "Namibia", "Namibia")
        assertEquals("Oberster Gerichtshof", na.gericht!!.je(true))
        assertTrue(na.behoerden.any { it.name.je(true) == "Zentrales Statistikbüro" })
    }

    @Test fun parlamentskammernIndiensUndJapans() {
        val ind = politik.laender.getValue("IND").parlament!!.kammern.map { it.name.je(true) }
        assertEquals(listOf("Lok Sabha", "Rajya Sabha"), ind)
        assertTrue("Sangiin" in politik.laender.getValue("JPN").parlament!!.kammern.map { it.name.je(true) })
    }

    @Test fun finanzministeriumFehltNirgendsBeiGrossenVolkswirtschaften() {
        for (a3 in listOf("USA", "JPN", "GBR", "CHN", "IND")) {
            val l = NamenDe.land(politik.laender.getValue(a3), a3, "XX", "", "")
            assertTrue(a3, l.behoerden.any { it.art == LaenderPolitik.Art.FINANZMINISTERIUM })
        }
        // where the file already names a finance ministry (Austria in the tax line), none is added
        val at = NamenDe.land(politik.laender.getValue("AUT"), "AUT", "AT", "Austria", "Österreich")
        assertTrue(at.behoerden.count { it.art == LaenderPolitik.Art.FINANZMINISTERIUM } <= 1)
    }

    @Test fun uebersetzungLaeuftFuerAlleLaenderOhneFehler() {
        var zahl = 0
        var uebersetzt = 0
        for ((a3, l) in politik.laender) {
            val x = NamenDe.land(l, a3, "", "", "")
            assertTrue(a3, x.behoerden.size >= l.behoerden.size)
            for ((alt, neu) in l.behoerden.zip(x.behoerden)) { zahl++; if (neu.name.je(true) != alt.name.je(true)) uebersetzt++ }
        }
        assertTrue(zahl > 400)
        // some of the authorities have a German name; the rest stays as the source names it
        assertTrue("uebersetzt=$uebersetzt von $zahl", uebersetzt > 50)
    }

    // ------------------------------------------------------------ governing parties

    @Test fun regierungsparteienWerdenInDerSitzverteilungMarkiert() {
        fun regierung(a3: String): List<String> {
            val l = politik.laender.getValue(a3)
            val neu = LaenderParteien.markieren(l, parteien.laender.getValue(a3))
            return neu.parlament!!.parteien.filter { it.regierung }.map { it.name.en }
        }
        assertEquals(listOf("SWAPO Party"), regierung("NAM"))
        val jp = regierung("JPN")
        assertTrue(jp.toString(), "Liberal Democratic Party (LDP)" in jp && "Nippon Ishin (Japan Innovation Party)" in jp)
        assertFalse("Komeito" in jp)
        assertEquals(setOf("Bharatiya Janata Party (BJP)"), regierung("IND").toSet())
    }

    @Test fun regiertPrueftNameKuerzelUndFalschtreffer() {
        assertTrue(NamenDe.regiert("SWAPO Party", "SWAPO"))
        assertTrue(NamenDe.regiert("Bharatiya Janata Party (BJP)", "NDA (BJP, AIADMK, TDP)"))
        assertTrue(NamenDe.regiert("Christian Social Union of Bavaria (CSU)", "Union (CDU, CSU)"))
        assertFalse(NamenDe.regiert("Democratic Party", "Republican Party"))
        assertFalse(NamenDe.regiert("Komeito", "X"))
        // across all countries: never more governing parties than parties, and the mapping breaks off nowhere
        var mit = 0
        for ((a3, p) in parteien.laender) {
            val l = politik.laender[a3]?.takeIf { it.parlament != null } ?: continue
            val neu = LaenderParteien.markieren(l, p)
            assertTrue(a3, neu.parlament!!.parteien.size == l.parlament!!.parteien.size)
            if (neu.parlament!!.parteien.any { it.regierung }) mit++
        }
        assertTrue("Laender mit markierter Regierung: $mit", mit >= 120)
    }

    // ------------------------------------------------------------ Election dates

    @Test fun usWahltagIstDerDienstagNachDemErstenMontagImNovember() {
        assertEquals(LocalDate.of(2026, 11, 3), NamenDe.usWahltag(2026))
        assertEquals(LocalDate.of(2028, 11, 7), NamenDe.usWahltag(2028))
        assertEquals(LocalDate.of(2024, 11, 5), NamenDe.usWahltag(2024))
    }

    @Test fun vergangenerTerminHeisstLetzteWahlUndDieUsaRechnenWeiter() {
        val name = LaenderPolitik.Text("Parlamentswahl", "Parliamentary election")
        val heute = LocalDate.of(2026, 11, 18)
        val us = NamenDe.wahl(LaenderPolitik.Wahl(name, "2026-11"), "USA", heute)
        assertEquals("2028-11-07", us.tag)
        assertEquals("2026-11-03", us.vorher)
        assertFalse(us.vorbei)
        // before election day it stays the next date, with exact day
        val vorher = NamenDe.wahl(LaenderPolitik.Wahl(name, "2026-11"), "USA", LocalDate.of(2026, 10, 20))
        assertEquals("2026-11-03", vorher.tag)
        assertNull(vorher.vorher)
        // other countries: the date stays but is marked as past
        val de = NamenDe.wahl(LaenderPolitik.Wahl(name, "2025-02-23"), "DEU", heute)
        assertTrue(de.vorbei)
        assertEquals("2025-02-23", de.tag)
        val spaeter = NamenDe.wahl(LaenderPolitik.Wahl(name, "2029-02"), "DEU", heute)
        assertFalse(spaeter.vorbei)
        // seat distribution: after its day an election has taken place
        assertEquals("2026-11-03", NamenDe.neuereWahl(us, "2024-11-05"))
        assertNull(NamenDe.neuereWahl(spaeter, "2025-02-23"))
        assertEquals("2025-02-23", NamenDe.neuereWahl(de, "2021-09-26"))
    }

    @Test fun jedesLandMitWahltagBleibtLesbar() {
        val heute = LocalDate.of(2026, 11, 18)
        for ((a3, l) in politik.laender) {
            val w = l.wahl ?: continue
            val neu = NamenDe.wahl(w, a3, heute)
            assertNotNull(a3, NamenDe.spaetestens(neu.tag))
            // a date after today is never called "letzte Wahl" (last election)
            if (!neu.vorbei) assertFalse(a3, NamenDe.spaetestens(neu.tag)!!.isBefore(heute))
        }
    }

    // ------------------------------------------------------------ currency

    @Test fun jedeLandeswaehrungHatEinenNamen() {
        val codes = HashSet<String>()
        for (a in 'A'..'Z') for (b in 'A'..'Z') LaenderMarkt.waehrungsCode("$a$b")?.let { codes += it }
        assertTrue(codes.size > 100)
        for (c in codes) {
            assertNotNull(c, WaehrungsNamen.name(c, true))
            assertNotNull(c, WaehrungsNamen.name(c, false))
        }
        assertEquals("Namibia-Dollar (NAD)", WaehrungsNamen.anzeige("NA", "Südafrikanischer Rand", true))
        assertEquals("Namibian dollar (NAD)", WaehrungsNamen.anzeige("NA", "Rand", false))
        assertEquals("Euro", WaehrungsNamen.anzeige("DE", "Euro", true))
        // unknown country: the source's name stays
        assertEquals("Etwas", WaehrungsNamen.anzeige("ZZ", "Etwas", true))
    }

    // ------------------------------------------------------------ institutions

    @Test fun usaSindNichtMehrInDerWhoUndDieFedIstKeineMitgliedschaft() {
        val who = institutionen.karten.first { it.id == "who" }
        assertFalse("USA" in who.mitglieder)
        assertEquals(who.mitglieder.size, who.anzahl)
        assertTrue("DEU" in who.mitglieder)
        assertFalse("fed" in Institutionen.vonLand(institutionen, "USA").map { it.id })
        assertFalse("who" in Institutionen.vonLand(institutionen, "USA").map { it.id })
    }

    // ------------------------------------------------------------ heatmap, dates, conflicts

    @Test fun heatmapNennenNurEindeutigeKurznamen() {
        assertEquals(listOf("Tokyo Electron"), HeatmapBeschriftung.kandidaten("8035.T", "Tokyo Electron"))
        assertEquals(listOf("Toyota Motor", "Toyota"), HeatmapBeschriftung.kandidaten("7203.T", "Toyota Motor"))
        assertEquals(listOf("Mitsubishi Corp"), HeatmapBeschriftung.kandidaten("8058.T", "Mitsubishi Corp", setOf("mitsubishi")))
        assertEquals(listOf("Fast Retailing"), HeatmapBeschriftung.kandidaten("9983.T", "Fast Retailing"))
        assertEquals(setOf("mitsubishi"), HeatmapBeschriftung.mehrdeutigeErste(listOf("Mitsubishi Corp", "Mitsubishi UFJ Financial Group", "Sony Group", null)))
    }

    @Test fun wirtschaftstermineDeutschUndMitLeerzeichenVorProzent() {
        assertEquals("Durchschnittsverdienst ohne Boni", WirtschaftNamen.deutsch("Average Earnings ex Bonus"))
        assertEquals("Änderung der Arbeitslosenanträge", WirtschaftNamen.deutsch("Claimant Count Change"))
        assertEquals("ZEW-Konjunkturerwartungen", WirtschaftNamen.deutsch("ZEW Economic Sentiment"))
        assertEquals("Verbraucherpreise (CPI) zum Vorjahr", WirtschaftNamen.deutsch("CPI YoY"))
        assertEquals("Kernverbraucherpreise (Core CPI) zum Vormonat", WirtschaftNamen.deutsch("Core CPI MoM"))
        assertEquals("Etwas Unbekanntes", WirtschaftNamen.deutsch("Etwas Unbekanntes"))
        assertEquals("0,5 %", app.tryfolio.market.NasdaqKalender.wertText("0.5%", true))
        assertEquals("0,5 %", app.tryfolio.market.NasdaqKalender.wertText("0.5 %", true))
        assertEquals("0.5%", app.tryfolio.market.NasdaqKalender.wertText("0.5%", false))
    }

    @Test fun konfliktseitenMitMehrerenRegierungen() {
        assertEquals(
            "Regierung Vereinigtes Königreich und Regierung USA",
            Konflikte.seiteAnzeige("Government of United Kingdom, Government of United States of America", null, true),
        )
        assertEquals("Hamas, PIJ", Konflikte.seiteAnzeige("Hamas, PIJ", null, true))
    }

    // ------------------------------------------------------------ profile, headlines, breakthroughs

    @Test fun steckbriefDerUsaNenntEnglischZuerst() {
        val s = LaenderZusatz.steckbriefLesen(asset("globus/steckbrief.json").readText(Charsets.UTF_8))
        assertEquals("English", s.getValue("US").sprachen.first().first)
        assertEquals("Englisch", s.getValue("US").sprachen.first().second)
        assertEquals(1, s.getValue("US").sprachen.count { it.first == "English" })
        assertEquals("Japanese", s.getValue("JP").sprachen.first().first)
    }

    @Test fun schlagzeilenNennenDasLand() {
        fun m(t: String) = LaenderZusatz.Meldung(t, "https://example.org/a", 1L, "Q")
        val l = listOf(m("US-Wirtschaft wächst langsamer"), m("Energiepreise belasten Japans Wirtschaft"), m("Amerikanische Industrie zieht an"), m("Deutschland und die USA einigen sich"))
        val us = LaenderZusatz.passend(l, "Vereinigte Staaten", "US").map { it.titel }
        assertEquals(listOf("US-Wirtschaft wächst langsamer", "Amerikanische Industrie zieht an", "Deutschland und die USA einigen sich"), us)
        assertEquals(listOf("Energiepreise belasten Japans Wirtschaft"), LaenderZusatz.passend(l, "Japan", "JP").map { it.titel })
    }

    @Test fun minusZeichenStattBindestrichVorZahlen() {
        val e = Durchbrueche.Eintrag(de = "Änderung -20,3 ml (-5 %) in 2016-2018 bei Ost-West", en = "Change -20.3 ml")
        assertEquals("Änderung −20,3 ml (−5 %) in 2016-2018 bei Ost-West", e.text(true))
        assertEquals("Change −20.3 ml", e.text(false))
    }

    @Test fun rotationNenntDieStaerkeJeBranche() {
        val tag = 86_400_000L
        fun reihe(start: Double, ende: Double) = (0..100).map { i -> Candle(i * tag, start, start, start, start + (ende - start) * i / 100.0) }
        val kurse = Branchentrends.BRANCHEN.associate { it.symbol to reihe(100.0, 100.0) }.toMutableMap()
        val r = Branchentrends.rotation(kurse)
        assertNotNull(r)
        assertEquals(Branchentrends.BRANCHEN.map { it.symbol }.toSet().size, r!!.staerke.size)
        assertTrue(r.staerke.values.all { kotlin.math.abs(it) < 1e-9 })
    }
}
