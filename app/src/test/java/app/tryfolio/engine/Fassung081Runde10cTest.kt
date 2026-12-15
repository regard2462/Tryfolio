package app.tryfolio.engine

import app.tryfolio.i18n.Runde10cTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 10, Teil c: Verbindungswaechter, Stand gemerkter Kurse, Rendite aus Zahlungen, Namen und Zeichen, Stufen ohne Doppelte,
// Kurs-Buchwert, Dividende der Liste, faellige Quartale, Beteiligungskette.
class Fassung081Runde10cTest {

    @Test fun texteHabenBeideSprachenUndKeineGedankenstriche() {
        assertEquals(Runde10cTexte.schluessel(true), Runde10cTexte.schluessel(false))
        for (k in Runde10cTexte.schluessel(true)) for (de in listOf(true, false)) {
            val t = Runde10cTexte.text(de, k)
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Signale", t.contains("Signale"))
            assertFalse("$k: Semikolon", t.contains(";"))
        }
        assertEquals("Letzter gemerkter Kurs 363,10 $, Stand 17:54.", Runde10cTexte.text(true, "tk.letzter", "363,10 $", "Stand 17:54"))
    }

    @Test fun einzelnerToterHostLoestKeinenAusfallAus() {
        val w = Runde10c.Waechter()
        for (i in 0 until 10) w.fehlgeschlagen(1_000L + i, "query1.finance.yahoo.com")
        assertFalse(w.ohneNetz(2_000L))
        assertFalse(w.sperren(2_000L))
    }

    @Test fun ohneNetzScheitertSofortUndEineProbeDarfDurch() {
        val w = Runde10c.Waechter()
        w.fehlgeschlagen(1_000L, "a.example")
        w.fehlgeschlagen(1_100L, "b.example")
        assertFalse(w.ohneNetz(1_200L))
        w.fehlgeschlagen(1_200L, "c.example")
        assertTrue(w.ohneNetz(1_300L))
        // gleich danach scheitern Abrufe sofort
        assertTrue(w.sperren(1_300L))
        assertTrue(w.sperren(3_000L))
        // nach fuenf Sekunden darf einer als Probe durch, die anderen scheitern weiter
        assertFalse(w.sperren(6_300L))
        assertTrue(w.sperren(6_400L))
        // kommt die Probe an, ist das Netz wieder da
        w.antwort(6_500L)
        assertFalse(w.ohneNetz(6_600L))
        assertFalse(w.sperren(6_600L))
    }

    @Test fun misslungeneProbeSperrtErneutFuerFuenfSekunden() {
        val w = Runde10c.Waechter()
        w.fehlgeschlagen(1_000L, "a"); w.fehlgeschlagen(1_001L, "b"); w.fehlgeschlagen(1_002L, "c")
        assertFalse(w.sperren(7_000L))
        w.fehlgeschlagen(7_500L, "a")
        assertTrue(w.sperren(8_000L))
        assertFalse(w.sperren(12_600L))
    }

    @Test fun alteFehlerVerfallen() {
        val w = Runde10c.Waechter()
        w.fehlgeschlagen(1_000L, "a"); w.fehlgeschlagen(1_001L, "b"); w.fehlgeschlagen(1_002L, "c")
        assertTrue(w.ohneNetz(2_000L))
        assertFalse(w.ohneNetz(70_000L))
    }

    @Test fun standDerStartseiteNennetDenAeltestenGemerktenKurs() {
        val alt = mapOf("A" to 500L, "B" to 300L, "C" to 900L)
        assertEquals(300L, Runde10c.aeltesterStand(listOf("A", "B", "C"), { it == "C" }, { alt[it] }))
        assertNull(Runde10c.aeltesterStand(listOf("A", "B"), { true }, { alt[it] }))
        assertNull(Runde10c.aeltesterStand(listOf("X"), { false }, { null }))
    }

    @Test fun renditeAusZahlungenFuerEtfOhneRenditeInDerKursantwort() {
        assertEquals(3.0, Runde10c.renditeAusZahlungen(1.2, 40.0)!!, 1e-9)
        assertNull(Runde10c.renditeAusZahlungen(0.0, 40.0))
        assertNull(Runde10c.renditeAusZahlungen(1.0, 0.0))
        assertFalse(Runde10c.hatRendite(mapOf("yield" to 0.0)))
        assertTrue(Runde10c.hatRendite(mapOf("trailingAnnualDividendYield" to 0.03)))
        assertFalse(Runde10c.hatRendite(null))
    }

    @Test fun dividendeDerListeSpringtNichtAufEineFalscheQuellenzahl() {
        // gleiche Zahlen: Rendite der Quelle
        assertEquals(4.0, Runde10c.dividendeStimmig(0.041, 4.0)!!, 1e-9)
        // falsche Quellenzahl weit ueber den Zahlungen: der kleinere Wert
        assertEquals(4.1, Runde10c.dividendeStimmig(0.041, 11.7)!!, 1e-9)
        // Dividende in Landeswaehrung gegen Dollarkurs: die fertige Rendite bleibt
        assertEquals(8.09, Runde10c.dividendeStimmig(0.5366, 8.09)!!, 1e-9)
        assertEquals(3.2, Runde10c.dividendeStimmig(0.032, null)!!, 1e-9)
        assertNull(Runde10c.dividendeStimmig(null, null))
        assertNull(Runde10c.dividendeStimmig(194.39, null))
    }

    @Test fun kursBuchwertAusserhalbDerUsaPasstZuKgvUndRendite() {
        // HDFC Bank: KBV 10,42 bei KGV 16,88 und 11,0 % Eigenkapitalrendite, gerechnet 1,86
        assertEquals(1.8568, Runde10c.kbvStimmig(10.42, 16.88, 11.0, "IN"), 1e-3)
        // stimmige Zahl bleibt
        assertEquals(1.9, Runde10c.kbvStimmig(1.9, 16.88, 11.0, "IN"), 1e-9)
        // US-Werte und fehlende Zahlen bleiben unberuehrt
        assertEquals(10.42, Runde10c.kbvStimmig(10.42, 16.88, 11.0, "US"), 1e-9)
        assertEquals(10.42, Runde10c.kbvStimmig(10.42, 0.0, 11.0, "IN"), 1e-9)
        assertEquals(10.42, Runde10c.kbvStimmig(10.42, 16.88, 0.0, "IN"), 1e-9)
    }

    @Test fun trendnamenOhneKuerzelMonatUndRechtsform() {
        assertEquals("Gold", Runde10c.yahooKurzname("Gold Dec 26 (GC=F)"))
        assertEquals("Silver", Runde10c.yahooKurzname("Silver Dec 26 (SI=F)"))
        assertEquals("TJX Companies", Runde10c.yahooKurzname("The TJX Companies, Inc."))
        assertEquals("lululemon athletica", Runde10c.yahooKurzname("lululemon athletica inc."))
        assertEquals("UnitedHealth Group", Runde10c.yahooKurzname("UnitedHealth Group Incorporated"))
        assertEquals("Apple", Runde10c.yahooKurzname("Apple"))
    }

    @Test fun versorgerUndVersicherungenBekommenVerschiedeneZeichen() {
        val m = Initialen.eindeutig(listOf("Versorger", "Versicherungen", "Banken"))
        assertNotEquals(m["Versorger"], m["Versicherungen"])
        assertEquals(m.values.size, m.values.toSet().size)
    }

    @Test fun dieselbeAktieAnZweiPlaetzenStehtEinmalInDenStufen() {
        val jetzt = 1_800_000_000_000L
        val u = listOf(Analystenbilanz.Urteil("Haus A", jetzt - 86_400_000L, "Buy", "Hold", "up", 185.0, 170.0))
        val andere = listOf(Analystenbilanz.Urteil("Haus B", jetzt - 2 * 86_400_000L, "Sell", "Hold", "down", 90.0, 100.0))
        val karte = mapOf("NVD.DE" to u, "NVDA" to u, "KO" to andere)
        val g = AnalystenStufen.buendeln(karte, jetzt, 30, gleich = { _, _ -> false }, bekannt = { it != "NVD.DE" })
        assertEquals(listOf("NVDA", "KO"), g.map { it.symbol })
        assertEquals(1 to 1, AnalystenStufen.zaehler(g))
        // mit bekannter Familie genauso
        val g2 = AnalystenStufen.buendeln(karte, jetzt, 30, gleich = { a, b -> setOf(a, b) == setOf("NVD.DE", "NVDA") }, bekannt = { it != "NVD.DE" })
        assertEquals(listOf("NVDA", "KO"), g2.map { it.symbol })
    }

    @Test fun gesuchterWertBleibtNurMitFokusAlsLeereZeile() {
        val jetzt = 1_800_000_000_000L
        val g = AnalystenStufen.buendeln(mapOf("AAPL" to emptyList()), jetzt, 7, null, emptyList())
        assertTrue(g.isEmpty())
        val mit = AnalystenStufen.buendeln(mapOf("AAPL" to emptyList()), jetzt, 7, null, listOf("AAPL"))
        assertEquals(1, mit.size)
    }

    @Test fun faelligesQuartalUndZahlDerAelterenMeldungen() {
        val jetzt = java.time.LocalDate.of(2026, 11, 18).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val r = Runde10c.faelligeQuartale(listOf("2026-06-30", "2026-06-30", "2026-09-30", null), jetzt)
        assertNotNull(r)
        assertEquals("Q3 2026", r!!.first)
        assertEquals(2, r.second)
        // vor Ablauf der Frist ist Q2 das juengste faellige Quartal
        val vorFrist = java.time.LocalDate.of(2026, 11, 10).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        assertNull(Runde10c.faelligeQuartale(listOf("2026-06-30"), vorFrist))
        assertNull(Runde10c.faelligeQuartale(listOf("2026-09-30"), jetzt))
    }

    @Test fun dieselbeGeschichteInZweiSprachenIstEineDublette() {
        val en = "Voyager 1 Is Back Online After Thruster Switch"
        val de = "Voyager 1 meldet sich nach Wechsel der Schubdüsen zurück"
        assertEquals("en", Durchbrueche.sprache(en))
        assertEquals("de", Durchbrueche.sprache(de))
        assertTrue(Durchbrueche.gleicheGeschichte(en, de))
        // andere Geschichte: nur ein gemeinsames Wort
        assertFalse(Durchbrueche.gleicheGeschichte(en, "Starship wird von den Greifarmen des Turms gefangen, Voyager erwähnt"))
        // gleiche Sprache gilt allein aehnlich(), nicht die Namen
        assertFalse(Durchbrueche.gleicheGeschichte(en, "Voyager 1 Gets New Software From The Team"))
        // Jahreszahlen sind keine Namen
        assertFalse(Durchbrueche.namen("Tesla 2026 plan").contains("2026"))
    }

    @Test fun beteiligungsketteZaehltJeAktieNurEinmal() {
        data class B(val symbol: String, val name: String, val wert: Double)
        val liste = listOf(
            B("TMUS", "Deutsche Telekom AG", 151.0), B("TMUS", "T-Mobile Global Zwischenholding GmbH", 144.0),
            B("TMUS", "Deutsche Telekom Holding B.V.", 128.0), B("TMUS", "Marcelo Claure", 1.0), B("TMUS", "Srini Gopalan", 0.5),
        )
        val r = Runde9a.ketteBereinigt(liste, { it.symbol }, { it.name }, { it.wert })
        assertEquals(151.0 + 1.0 + 0.5, r.sumOf { it.wert }, 1e-9)
    }
}
