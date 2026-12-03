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

// Runde 7 (Maerkte, Globus, Laenderseiten): deutsche Namen, Regierungsparteien in der Sitzverteilung, Wahltermine, Waehrungsnamen,
// Austritt der USA aus der WHO, Namen der Heatmap, Wirtschaftstermine, Konflikte, Steckbrief, Schlagzeilen, Texte beider Sprachen.
class Fassung081Runde7dTest {
    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private val politik by lazy { LaenderPolitik.lesen(asset("globus/politik.json").readText(Charsets.UTF_8))!! }
    private val parteien by lazy { LaenderParteien.lesen(asset("globus/parteien.json").readText(Charsets.UTF_8))!! }
    private val institutionen by lazy { Institutionen.lesen(asset("globus/institutionen.json").readText(Charsets.UTF_8))!! }

    // ------------------------------------------------------------ Texte

    @Test fun texteHabenBeideSprachenUndKeineGedankenstriche() {
        assertEquals(Runde7dTexte.schluessel(true), Runde7dTexte.schluessel(false))
        for (k in Runde7dTexte.schluessel(true)) for (de in listOf(true, false)) {
            val t = Runde7dTexte.text(de, k)
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Signale", t.contains("Signale"))
        }
    }

    // ------------------------------------------------------------ Namen

    @Test fun deutscheNamenFuerParteienGerichteBehoerden() {
        val de = NamenDe.land(politik.laender.getValue("DEU"), "DEU", "DE", "Germany", "Deutschland")
        val namen = de.parlament!!.parteien.map { it.name.je(true) }
        assertTrue("Alternative für Deutschland (AfD)" in namen)
        assertTrue("Christlich Demokratische Union (CDU)" in namen)
        assertTrue("Die Linke" in namen)
        assertEquals("Bundesgerichtshof", de.gericht!!.je(true))
        // Der englische Name bleibt als zweiter Text erhalten (Suche im Infoblatt, Anzeige unter dem Namen)
        assertEquals("Alternative for Germany (AfD)", de.parlament!!.parteien.first { it.name.je(true).startsWith("Alternative") }.name.en)
        assertTrue(de.behoerden.any { it.name.je(true) == "Statistisches Bundesamt" })
        val us = NamenDe.land(politik.laender.getValue("USA"), "USA", "US", "United States", "Vereinigte Staaten")
        assertEquals("Oberster Gerichtshof der Vereinigten Staaten", us.gericht!!.je(true))
        assertTrue(us.behoerden.any { it.name.je(true) == "US-Börsenaufsicht" })
        val jp = NamenDe.land(politik.laender.getValue("JPN"), "JPN", "JP", "Japan", "Japan")
        assertTrue(jp.parlament!!.parteien.any { it.name.je(true) == "Konstitutionell-Demokratische Partei Japans" })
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
        // Wo die Datei schon ein Finanzministerium nennt (Oesterreich in der Steuerzeile), kommt keines dazu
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
        // Ein Teil der Behoerden hat einen deutschen Namen; der Rest bleibt, wie die Quelle ihn nennt
        assertTrue("uebersetzt=$uebersetzt von $zahl", uebersetzt > 50)
    }

    // ------------------------------------------------------------ Regierungsparteien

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
        // Auf alle Laender: nie mehr Regierungsparteien als Parteien, und die Zuordnung bricht nirgends ab
        var mit = 0
        for ((a3, p) in parteien.laender) {
            val l = politik.laender[a3]?.takeIf { it.parlament != null } ?: continue
            val neu = LaenderParteien.markieren(l, p)
            assertTrue(a3, neu.parlament!!.parteien.size == l.parlament!!.parteien.size)
            if (neu.parlament!!.parteien.any { it.regierung }) mit++
        }
        assertTrue("Laender mit markierter Regierung: $mit", mit >= 120)
    }

    // ------------------------------------------------------------ Wahltermine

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
        // Vor dem Wahltag bleibt es der naechste Termin, mit genauem Tag
        val vorher = NamenDe.wahl(LaenderPolitik.Wahl(name, "2026-11"), "USA", LocalDate.of(2026, 10, 20))
        assertEquals("2026-11-03", vorher.tag)
        assertNull(vorher.vorher)
        // Andere Laender: der Termin bleibt, ist aber als vergangen gekennzeichnet
        val de = NamenDe.wahl(LaenderPolitik.Wahl(name, "2025-02-23"), "DEU", heute)
        assertTrue(de.vorbei)
        assertEquals("2025-02-23", de.tag)
        val spaeter = NamenDe.wahl(LaenderPolitik.Wahl(name, "2029-02"), "DEU", heute)
        assertFalse(spaeter.vorbei)
        // Sitzverteilung: nach ihrem Tag hat eine Wahl stattgefunden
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
            // Ein Termin nach heute heisst nie "letzte Wahl"
            if (!neu.vorbei) assertFalse(a3, NamenDe.spaetestens(neu.tag)!!.isBefore(heute))
        }
    }

    // ------------------------------------------------------------ Waehrung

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
        // Unbekanntes Land: der Name der Quelle bleibt
        assertEquals("Etwas", WaehrungsNamen.anzeige("ZZ", "Etwas", true))
    }

    // ------------------------------------------------------------ Institutionen

    @Test fun usaSindNichtMehrInDerWhoUndDieFedIstKeineMitgliedschaft() {
        val who = institutionen.karten.first { it.id == "who" }
        assertFalse("USA" in who.mitglieder)
        assertEquals(who.mitglieder.size, who.anzahl)
        assertTrue("DEU" in who.mitglieder)
        assertFalse("fed" in Institutionen.vonLand(institutionen, "USA").map { it.id })
        assertFalse("who" in Institutionen.vonLand(institutionen, "USA").map { it.id })
    }

    // ------------------------------------------------------------ Heatmap, Termine, Konflikte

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

    // ------------------------------------------------------------ Steckbrief, Schlagzeilen, Durchbrueche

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
