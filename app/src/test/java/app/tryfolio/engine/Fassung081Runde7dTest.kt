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

    private val politik by lazy { LaenderPolitik.readFrom(asset("globus/politik.json").readText(Charsets.UTF_8))!! }
    private val parteien by lazy { LaenderParteien.readFrom(asset("globus/parteien.json").readText(Charsets.UTF_8))!! }
    private val institutionen by lazy { Institutionen.readFrom(asset("globus/institutionen.json").readText(Charsets.UTF_8))!! }

    // ------------------------------------------------------------ Texts

    @Test fun textsHaveBothLanguagesAndNoDashes() {
        assertEquals(Runde7dTexte.keyOf(true), Runde7dTexte.keyOf(false))
        for (k in Runde7dTexte.keyOf(true)) for (de in listOf(true, false)) {
            val t = Runde7dTexte.text(de, k)
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Signale", t.contains("Signale"))
        }
    }

    // ------------------------------------------------------------ Names

    @Test fun germanNamesForPartiesCourtsAuthorities() {
        val de = NamenDe.countryOf(politik.laender.getValue("DEU"), "DEU", "DE", "Germany", "Deutschland")
        val namen = de.parlament!!.parteien.map { it.name.je(true) }
        assertTrue("Alternative für Deutschland (AfD)" in namen)
        assertTrue("Christlich Demokratische Union (CDU)" in namen)
        assertTrue("Die Linke" in namen)
        assertEquals("Bundesverfassungsgericht", de.gericht!!.je(true))
        // the English name is kept as second text (search in the info sheet, display below the name)
        assertEquals("Alternative for Germany (AfD)", de.parlament!!.parteien.first { it.name.je(true).startsWith("Alternative") }.name.en)
        assertTrue(de.behoerden.any { it.name.je(true) == "Statistisches Bundesamt" })
        val us = NamenDe.countryOf(politik.laender.getValue("USA"), "USA", "US", "United States", "Vereinigte Staaten")
        assertEquals("Oberster Gerichtshof der Vereinigten Staaten", us.gericht!!.je(true))
        assertTrue(us.behoerden.any { it.name.je(true) == "US-Börsenaufsicht" })
        val jp = NamenDe.countryOf(politik.laender.getValue("JPN"), "JPN", "JP", "Japan", "Japan")
        assertTrue(jp.parlament!!.parteien.any { it.name.je(true) == "Liberaldemokratische Partei (LDP)" })
        assertTrue(jp.behoerden.any { it.name.je(true) == "Statistikamt Japans" })
        val na = NamenDe.countryOf(politik.laender.getValue("NAM"), "NAM", "NA", "Namibia", "Namibia")
        assertEquals("Oberster Gerichtshof", na.gericht!!.je(true))
        assertTrue(na.behoerden.any { it.name.je(true) == "Zentrales Statistikbüro" })
    }

    @Test fun parliamentChambersOfIndiaAndJapan() {
        val ind = politik.laender.getValue("IND").parlament!!.kammern.map { it.name.je(true) }
        assertEquals(listOf("Lok Sabha", "Rajya Sabha"), ind)
        assertTrue("Sangiin" in politik.laender.getValue("JPN").parlament!!.kammern.map { it.name.je(true) })
    }

    @Test fun financeMinistryNeverMissingForMajorEconomies() {
        for (a3 in listOf("USA", "JPN", "GBR", "CHN", "IND")) {
            val l = NamenDe.countryOf(politik.laender.getValue(a3), a3, "XX", "", "")
            assertTrue(a3, l.behoerden.any { it.art == LaenderPolitik.Art.FINANZMINISTERIUM })
        }
        // where the file already names a finance ministry (Austria in the tax line), none is added
        val at = NamenDe.countryOf(politik.laender.getValue("AUT"), "AUT", "AT", "Austria", "Österreich")
        assertTrue(at.behoerden.count { it.art == LaenderPolitik.Art.FINANZMINISTERIUM } <= 1)
    }

    @Test fun translationRunsForAllCountriesWithoutError() {
        var zahl = 0
        var uebersetzt = 0
        for ((a3, l) in politik.laender) {
            val x = NamenDe.countryOf(l, a3, "", "", "")
            assertTrue(a3, x.behoerden.size >= l.behoerden.size)
            for ((alt, neu) in l.behoerden.zip(x.behoerden)) { zahl++; if (neu.name.je(true) != alt.name.je(true)) uebersetzt++ }
        }
        assertTrue(zahl > 400)
        // some of the authorities have a German name; the rest stays as the source names it
        assertTrue("uebersetzt=$uebersetzt von $zahl", uebersetzt > 50)
    }

    // ------------------------------------------------------------ governing parties

    @Test fun governingPartiesAreMarkedInSeatDistribution() {
        fun parseGovernment(a3: String): List<String> {
            val l = politik.laender.getValue(a3)
            val neu = LaenderParteien.markCountry(l, parteien.laender.getValue(a3))
            return neu.parlament!!.parteien.filter { it.regierung }.map { it.name.en }
        }
        assertEquals(listOf("SWAPO Party"), parseGovernment("NAM"))
        val jp = parseGovernment("JPN")
        assertTrue(jp.toString(), "Liberal Democratic Party (LDP)" in jp && "Nippon Ishin (Japan Innovation Party)" in jp)
        assertFalse("Komeito" in jp)
        assertEquals(setOf("Bharatiya Janata Party (BJP)"), parseGovernment("IND").toSet())
    }

    @Test fun governsChecksNameAbbreviationAndFalseHits() {
        assertTrue(NamenDe.isInGovernment("SWAPO Party", "SWAPO"))
        assertTrue(NamenDe.isInGovernment("Bharatiya Janata Party (BJP)", "NDA (BJP, AIADMK, TDP)"))
        assertTrue(NamenDe.isInGovernment("Christian Social Union of Bavaria (CSU)", "Union (CDU, CSU)"))
        assertFalse(NamenDe.isInGovernment("Democratic Party", "Republican Party"))
        assertFalse(NamenDe.isInGovernment("Komeito", "X"))
        // across all countries: never more governing parties than parties, and the mapping breaks off nowhere
        var mit = 0
        for ((a3, p) in parteien.laender) {
            val l = politik.laender[a3]?.takeIf { it.parlament != null } ?: continue
            val neu = LaenderParteien.markCountry(l, p)
            assertTrue(a3, neu.parlament!!.parteien.size == l.parlament!!.parteien.size)
            if (neu.parlament!!.parteien.any { it.regierung }) mit++
        }
        assertTrue("Laender mit markierter Regierung: $mit", mit >= 120)
    }

    // ------------------------------------------------------------ Election dates

    @Test fun usElectionDayIsTuesdayAfterFirstMondayOfNovember() {
        assertEquals(LocalDate.of(2026, 11, 3), NamenDe.usElectionDay(2026))
        assertEquals(LocalDate.of(2028, 11, 7), NamenDe.usElectionDay(2028))
        assertEquals(LocalDate.of(2024, 11, 5), NamenDe.usElectionDay(2024))
    }

    @Test fun pastDateIsCalledLastElectionAndUsRollsForward() {
        val name = LaenderPolitik.Text("Parlamentswahl", "Parliamentary election")
        val heute = LocalDate.of(2026, 11, 18)
        val us = NamenDe.choiceOf(LaenderPolitik.Wahl(name, "2026-11"), "USA", heute)
        assertEquals("2028-11-07", us.tag)
        assertEquals("2026-11-03", us.vorher)
        assertFalse(us.vorbei)
        // before election day it stays the next date, with exact day
        val vorher = NamenDe.choiceOf(LaenderPolitik.Wahl(name, "2026-11"), "USA", LocalDate.of(2026, 10, 20))
        assertEquals("2026-11-03", vorher.tag)
        assertNull(vorher.vorher)
        // other countries: the date stays but is marked as past
        val de = NamenDe.choiceOf(LaenderPolitik.Wahl(name, "2025-02-23"), "DEU", heute)
        assertTrue(de.vorbei)
        assertEquals("2025-02-23", de.tag)
        val spaeter = NamenDe.choiceOf(LaenderPolitik.Wahl(name, "2029-02"), "DEU", heute)
        assertFalse(spaeter.vorbei)
        // seat distribution: after its day an election has taken place
        assertEquals("2026-11-03", NamenDe.newerElection(us, "2024-11-05"))
        assertNull(NamenDe.newerElection(spaeter, "2025-02-23"))
        assertEquals("2025-02-23", NamenDe.newerElection(de, "2021-09-26"))
    }

    @Test fun everyCountryWithElectionDayStaysReadable() {
        val heute = LocalDate.of(2026, 11, 18)
        for ((a3, l) in politik.laender) {
            val w = l.wahl ?: continue
            val neu = NamenDe.choiceOf(w, a3, heute)
            assertNotNull(a3, NamenDe.latestElectionDate(neu.tag))
            // a date after today is never called "letzte Wahl" (last election)
            if (!neu.vorbei) assertFalse(a3, NamenDe.latestElectionDate(neu.tag)!!.isBefore(heute))
        }
    }

    // ------------------------------------------------------------ currency

    @Test fun everyNationalCurrencyHasAName() {
        val codes = HashSet<String>()
        for (a in 'A'..'Z') for (b in 'A'..'Z') LaenderMarkt.currencyCodeFor("$a$b")?.let { codes += it }
        assertTrue(codes.size > 100)
        for (c in codes) {
            assertNotNull(c, WaehrungsNamen.name(c, true))
            assertNotNull(c, WaehrungsNamen.name(c, false))
        }
        assertEquals("Namibia-Dollar (NAD)", WaehrungsNamen.displayOf("NA", "Südafrikanischer Rand", true))
        assertEquals("Namibian dollar (NAD)", WaehrungsNamen.displayOf("NA", "Rand", false))
        assertEquals("Euro", WaehrungsNamen.displayOf("DE", "Euro", true))
        // unknown country: the source's name stays
        assertEquals("Etwas", WaehrungsNamen.displayOf("ZZ", "Etwas", true))
    }

    // ------------------------------------------------------------ institutions

    @Test fun usNoLongerInWhoAndFedIsNoMembership() {
        val who = institutionen.karten.first { it.id == "who" }
        assertFalse("USA" in who.mitglieder)
        assertEquals(who.mitglieder.size, who.anzahl)
        assertTrue("DEU" in who.mitglieder)
        assertFalse("fed" in Institutionen.cardsOfCountry(institutionen, "USA").map { it.id })
        assertFalse("who" in Institutionen.cardsOfCountry(institutionen, "USA").map { it.id })
    }

    // ------------------------------------------------------------ heatmap, dates, conflicts

    @Test fun heatmapUsesOnlyUnambiguousShortNames() {
        assertEquals(listOf("Tokyo Electron"), HeatmapBeschriftung.candidatesFor("8035.T", "Tokyo Electron"))
        assertEquals(listOf("Toyota Motor", "Toyota"), HeatmapBeschriftung.candidatesFor("7203.T", "Toyota Motor"))
        assertEquals(listOf("Mitsubishi Corp"), HeatmapBeschriftung.candidatesFor("8058.T", "Mitsubishi Corp", setOf("mitsubishi")))
        assertEquals(listOf("Fast Retailing"), HeatmapBeschriftung.candidatesFor("9983.T", "Fast Retailing"))
        assertEquals(setOf("mitsubishi"), HeatmapBeschriftung.ambiguousFirstWords(listOf("Mitsubishi Corp", "Mitsubishi UFJ Financial Group", "Sony Group", null)))
    }

    @Test fun economicDatesInGermanWithSpaceBeforePercent() {
        assertEquals("Durchschnittsverdienst ohne Boni", WirtschaftNamen.inGerman("Average Earnings ex Bonus"))
        assertEquals("Änderung der Arbeitslosenanträge", WirtschaftNamen.inGerman("Claimant Count Change"))
        assertEquals("ZEW-Konjunkturerwartungen", WirtschaftNamen.inGerman("ZEW Economic Sentiment"))
        assertEquals("Verbraucherpreise (CPI) zum Vorjahr", WirtschaftNamen.inGerman("CPI YoY"))
        assertEquals("Kernverbraucherpreise (Core CPI) zum Vormonat", WirtschaftNamen.inGerman("Core CPI MoM"))
        assertEquals("Etwas Unbekanntes", WirtschaftNamen.inGerman("Etwas Unbekanntes"))
        assertEquals("0,5 %", app.tryfolio.market.NasdaqKalender.economicValueText("0.5%", true))
        assertEquals("0,5 %", app.tryfolio.market.NasdaqKalender.economicValueText("0.5 %", true))
        assertEquals("0.5%", app.tryfolio.market.NasdaqKalender.economicValueText("0.5%", false))
    }

    @Test fun conflictPartiesWithMultipleGovernments() {
        assertEquals(
            "Regierung Vereinigtes Königreich und Regierung USA",
            Konflikte.displayConflictSide("Government of United Kingdom, Government of United States of America", null, true),
        )
        assertEquals("Hamas, PIJ", Konflikte.displayConflictSide("Hamas, PIJ", null, true))
    }

    // ------------------------------------------------------------ profile, headlines, breakthroughs

    @Test fun usProfileNamesEnglishFirst() {
        val s = LaenderZusatz.parseCountryFacts(asset("globus/steckbrief.json").readText(Charsets.UTF_8))
        assertEquals("English", s.getValue("US").sprachen.first().first)
        assertEquals("Englisch", s.getValue("US").sprachen.first().second)
        assertEquals(1, s.getValue("US").sprachen.count { it.first == "English" })
        assertEquals("Japanese", s.getValue("JP").sprachen.first().first)
    }

    @Test fun headlinesNameTheCountry() {
        fun m(t: String) = LaenderZusatz.Meldung(t, "https://example.org/a", 1L, "Q")
        val l = listOf(m("US-Wirtschaft wächst langsamer"), m("Energiepreise belasten Japans Wirtschaft"), m("Amerikanische Industrie zieht an"), m("Deutschland und die USA einigen sich"))
        val us = LaenderZusatz.fittingOnes(l, "Vereinigte Staaten", "US").map { it.titel }
        assertEquals(listOf("US-Wirtschaft wächst langsamer", "Amerikanische Industrie zieht an", "Deutschland und die USA einigen sich"), us)
        assertEquals(listOf("Energiepreise belasten Japans Wirtschaft"), LaenderZusatz.fittingOnes(l, "Japan", "JP").map { it.titel })
    }

    @Test fun minusSignInsteadOfHyphenBeforeNumbers() {
        val e = Durchbrueche.Eintrag(de = "Änderung -20,3 ml (-5 %) in 2016-2018 bei Ost-West", en = "Change -20.3 ml")
        assertEquals("Änderung −20,3 ml (−5 %) in 2016-2018 bei Ost-West", e.text(true))
        assertEquals("Change −20.3 ml", e.text(false))
    }

    @Test fun rotationStatesStrengthPerIndustry() {
        val tag = 86_400_000L
        fun seriesOf(start: Double, ende: Double) = (0..100).map { i -> Candle(i * tag, start, start, start, start + (ende - start) * i / 100.0) }
        val kurse = Branchentrends.BRANCHEN.associate { it.symbol to seriesOf(100.0, 100.0) }.toMutableMap()
        val r = Branchentrends.computeRotation(kurse)
        assertNotNull(r)
        assertEquals(Branchentrends.BRANCHEN.map { it.symbol }.toSet().size, r!!.staerke.size)
        assertTrue(r.staerke.values.all { kotlin.math.abs(it) < 1e-9 })
    }
}
