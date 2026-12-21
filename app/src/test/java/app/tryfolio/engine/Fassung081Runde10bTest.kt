package app.tryfolio.engine

import app.tryfolio.ui.OptionsrechnerMerk
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// round 10b: Finanzwissen (findings 3000 to 3016) and retests (one-way street, options calculator, reallocation rules).
class Fassung081Runde10bTest {

    private fun datei(pfad: String): File = listOf(
        File("src/main/assets/$pfad"), File("app/src/main/assets/$pfad"), File("../app/src/main/assets/$pfad"),
    ).first { it.exists() }

    private fun text(pfad: String) = datei(pfad).readText(Charsets.UTF_8)
    private fun json(pfad: String) = Json.parseToJsonElement(text(pfad))

    // 3002: "Siehe auch" (see also) was stored as a list of single characters, every letter became a button
    @Test fun siehe_auchIstEineListeVonBegriffenInBeidenSprachen() {
        for (pfad in listOf("finanzwissen/data/glossar.json", "finanzwissen/data/en/glossar.json")) {
            val eintraege = json(pfad).jsonArray.map { it.jsonObject }
            val namen = eintraege.flatMap { e -> listOf(e["begriff"]!!.jsonPrimitive.content) + (e["alias"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()) }.map { it.lowercase() }.toSet()
            var verweise = 0
            var aufgeloest = 0
            for (e in eintraege) {
                val s = e["siehe"] ?: continue
                val liste = (s as? JsonArray)?.map { it.jsonPrimitive.content } ?: listOf(s.jsonPrimitive.content)
                assertTrue("$pfad ${e["begriff"]}: leere Verweise", liste.isNotEmpty())
                for (v in liste) {
                    assertTrue("$pfad ${e["begriff"]}: Verweis '$v' ist ein einzelnes Zeichen", v.length >= 2)
                    assertFalse("$pfad ${e["begriff"]}: Verweis '$v' enthaelt ein Komma", v.contains(", "))
                    verweise++
                    if (v.lowercase() in namen) aufgeloest++
                }
            }
            assertTrue("$pfad: zu wenige Verweise", verweise > 500)
            assertTrue("$pfad: die meisten Verweise haben einen eigenen Eintrag", aufgeloest * 10 > verweise * 9)
        }
        val de = json("finanzwissen/data/glossar.json").jsonArray.map { it.jsonObject }.first { it["begriff"]!!.jsonPrimitive.content == "Dividende" }
        assertEquals(listOf("Ex-Tag", "Performanceindex", "Kursindex"), de["siehe"]!!.jsonArray.map { it.jsonPrimitive.content })
        val en = json("finanzwissen/data/en/glossar.json").jsonArray.map { it.jsonObject }.first { it["begriff"]!!.jsonPrimitive.content == "Capital asset pricing model (CAPM)" }
        assertTrue(en["siehe"]!!.jsonArray.map { it.jsonPrimitive.content }.contains("Beta"))
    }

    // 3012: figures of the Shiller CAPE are only in the card, not outdated in the glossary
    @Test fun capeGlossarNenntKeineVeralteteZahl() {
        for (pfad in listOf("finanzwissen/data/glossar.json", "finanzwissen/data/en/glossar.json")) {
            val t = json(pfad).jsonArray.map { it.jsonObject }.first { it["begriff"]!!.jsonPrimitive.content.contains("CAPE") && !it["begriff"]!!.jsonPrimitive.content.contains("Buffett") }["text"]!!.jsonPrimitive.content
            assertFalse(t.contains("40,9") || t.contains("40.9"))
            assertFalse(t.contains("17,4") || t.contains("17.4"))
            assertTrue(t.contains("44,2") || t.contains("44.2"))
        }
    }

    // 3001: one status for base version, English version and USA
    @Test fun standDerInhalteIstEinheitlich() {
        val de = json("finanzwissen/data/kurs.json").jsonObject["stand"]!!.jsonPrimitive.content
        val en = json("finanzwissen/data/en/kurs.json").jsonObject["stand"]!!.jsonPrimitive.content
        val us = json("finanzwissen/data/regional.json").jsonObject["us"]!!.jsonObject["stand"]!!.jsonPrimitive.content
        assertEquals(de, en)
        assertEquals(de, us)
    }

    // 3004: every entry of the chronicle refers to an existing lesson from topic 13
    @Test fun chronikVerweistInDieLektion() {
        val kurs = json("finanzwissen/data/kurs.json").jsonObject["module"]!!.jsonArray.flatMap { m -> m.jsonObject["lektionen"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content } }.toSet()
        for (pfad in listOf("finanzwissen/data/chronik.json", "finanzwissen/data/en/chronik.json")) {
            val ev = json(pfad).jsonArray.map { it.jsonObject }
            assertEquals(35, ev.size)
            for (e in ev) {
                val id = e["lektion"]?.jsonPrimitive?.content
                assertNotNull("$pfad ${e["titel"]}: Lektion fehlt", id)
                assertTrue("$id", id!! in kurs && id.startsWith("m13-"))
            }
        }
        val tulpen = json("finanzwissen/data/chronik.json").jsonArray.first().jsonObject
        assertEquals("m13-l02", tulpen["lektion"]!!.jsonPrimitive.content)
    }

    // 3007: understandable term, consistent dollar sign
    @Test fun usLektionIraNenntBetriebsplanUndEinheitlichDollar() {
        val de = text("finanzwissen/data/us/lektionen/m17-l03.json")
        assertFalse(de.contains("im Betrieb erfasst"))
        assertFalse(de.contains("US-Dollar"))
        assertTrue(de.contains("Betriebsplan"))
    }

    // 3000: the quick guide does not promise exam questions that do not exist
    @Test fun finanzwissenDerAnleitungNenntKeinePruefFragen() {
        val dir = listOf(File("src/main/java/app/tryfolio/i18n"), File("app/src/main/java/app/tryfolio/i18n"), File("../app/src/main/java/app/tryfolio/i18n")).first { it.exists() }
        for (n in listOf("De.kt", "En.kt")) {
            val z = File(dir, n).readLines(Charsets.UTF_8).first { it.contains("\"Finanzwissen\" to") || it.contains("\"Financial knowledge\" to") }
            assertFalse(n, z.contains("Prüffragen") || z.contains("test questions"))
        }
    }

    // 3014 and 3016: main currency follows the country as long as it was that of the previous country
    @Test fun landwechselNimmtDieWaehrungDesLandesMit() {
        assertEquals("USD", Landwechsel.waehrung("DE", "US", "EUR"))
        assertEquals("EUR", Landwechsel.waehrung("US", "DE", "USD"))
        // own choice stays
        assertEquals("CHF", Landwechsel.waehrung("DE", "US", "CHF"))
        assertEquals("EUR", Landwechsel.waehrung("US", "DE", "EUR"))
        // without previous country Germany applies
        assertEquals("USD", Landwechsel.waehrung("", "US", "EUR"))
        // the trading hours of the profile come from the settings, not from the global state
        val us = MarketHours.zeitenFuer("US", MarketHours.LAND, 450, 1380).aktien?.label
        val de = MarketHours.zeitenFuer("DE", MarketHours.LAND, 450, 1380).aktien?.label
        assertEquals("9:30 bis 16:00", us)
        assertEquals("7:30 bis 23:00", de)
    }

    // 3005: calculators follow the display currency (dollar), not only the home currency of the setting
    @Test fun finanzwissenBekommtDieAnzeigewaehrung() {
        assertEquals("region=us&waehrung=USD&heim=USD", Regionen.wissenParameter("USD", "US"))
        for (pfad in listOf("app/src/android/java/app/tryfolio/plattform/KnowledgeScreen.kt", "../app/src/android/java/app/tryfolio/plattform/KnowledgeScreen.kt", "src/android/java/app/tryfolio/plattform/KnowledgeScreen.kt")) {
            val f = File(pfad)
            if (f.exists()) assertTrue(f.readText().contains("wissenParameter(app.tryfolio.ui.Fmt.anzeigeWaehrung)"))
        }
    }

    // 3010, 3011, 3003, 3015 and 3012 (UI of the web app): source texts of the page
    @Test fun webAppAenderungenStehenImQuelltext() {
        val an = text("finanzwissen/js/ansichten.js")
        val app = text("finanzwissen/js/app.js")
        val wz = text("finanzwissen/js/werkzeuge2.js")
        val viz = text("finanzwissen/js/viz.js")
        val en = text("finanzwissen/js/texte-en.js")
        // rebalancing: unit and reference in the tiles, red only outside the band
        assertTrue(wz.contains("Endwert mit Rebalancing, Start 100"))
        assertTrue(wz.contains("> band.wert() ? 'rot' : undefined"))
        // back after next leads to the lesson before
        assertTrue(app.contains("App.gehe('lektion', { id: id });"))
        assertFalse(app.contains("stapel[stapel.length - 2] = { ansicht: 'modul'"))
        // typo tolerance in the glossary
        assertTrue(an.contains("abstandZu") && an.contains("Ähnliche Begriffe"))
        // value on the bar, German thousands separators in charts too
        assertTrue(viz.contains("wertAmBalken"))
        assertTrue(viz.contains("(K.en ? 'k' : ' Tsd.')"))
        // reference from the chronicle into the lesson
        assertTrue(an.contains("Lektion: {0}"))
        // region without adapted version: all lessons describe Germany
        assertTrue(an.contains("Alle Lektionen beschreiben Deutschland"))
        // English versions of the new texts
        for (k in listOf("Ähnliche Begriffe", "Lektion: {0}", "Endwert mit Rebalancing, Start 100", "Endwert ohne Rebalancing, Start 100", "Aktienquote nach 30 J. ohne Rebalancing, Ziel {0}", "Alle Lektionen beschreiben Deutschland und sind mit „Deutschland“ gekennzeichnet.")) {
            assertTrue(k, en.contains("\"$k\":"))
        }
    }

    // rank in the glossary search: the term itself before a short form of another entry ("Roth": Roth IRA before 401(k))
    @Test fun glossarSucheRangBevorzugtDenBegriffSelbst() {
        val an = text("finanzwissen/js/ansichten.js")
        assertTrue(an.contains("if (k === 0 && p > 0) p += 5;"))
    }

    // retest 1005 (one-way street): the series draws every loss year red, as many as the text counts; the card is computed
    // by the app from the price series (invented series: waves around a slight rise)
    @Test fun einbahnstrasseZeichnetSoVieleVerlusteWieDerTextZaehlt() {
        val tage = ArrayList<Long>()
        val kurs = ArrayList<Double>()
        var d = java.time.LocalDate.of(1985, 1, 1)
        var p = 100.0
        var i = 0
        while (d.year < 2025) {
            if (d.dayOfWeek.value < 6) { tage.add(d.toEpochDay()); kurs.add(p); p *= 1.0 + 0.0003 + 0.02 * Math.sin(i / 53.0) * Math.cos(i / 700.0); i++ }
            d = d.plusDays(1)
        }
        val karte = Weisheiten.einbahnLaufzeit(tage.toLongArray(), kurs.toDoubleArray())!!
        assertEquals("EINBAHN", karte.id)
        assertEquals(karte.z[1].toInt(), karte.reihe.size)
        assertEquals(karte.z[0].toInt(), karte.reihe.count { it < 0.0 })
        assertTrue(karte.z[0] > 0.0)
        // series too short: no card
        assertNull(Weisheiten.einbahnLaufzeit(LongArray(500) { it.toLong() }, DoubleArray(500) { 100.0 + it }))
    }

    // retest 1020: the calculator remembers date, expectation, strategy and legs per stock
    @Test fun optionsrechnerMerktDenStandJeWert() {
        assertNull(OptionsrechnerMerk.fuer("ZZZT"))
        OptionsrechnerMerk.merken("ZZZT", OptionsrechnerMerk.Stand(1_813_000_000L, OptionsrechnerPlan.Erwartung.STEIGT, Optionsrechner.Vorlage.LONG_CALL, emptyList()))
        assertEquals(1_813_000_000L, OptionsrechnerMerk.fuer("ZZZT")!!.verfall)
        assertNull(OptionsrechnerMerk.fuer("ANDERER"))
    }

    // retest 1011 and 1012: English questions of the prediction markets are translated
    @Test fun prognoseFragenMitDoppelpunktUndKlammerWerdenUebersetzt() {
        assertEquals("EZB-Zinsentscheidung im Dezember 2026?", PmRegeln.deutsch("ECB Interest Rates: December 2026"))
        assertEquals("EZB-Zinsentscheidung im Dezember?", PmRegeln.deutsch("ECB interest rates in December"))
        assertEquals("Welchen Preis erreicht WTI-Rohöl im November 2026?", PmRegeln.deutsch("What will WTI Crude Oil (WTI) hit in November 2026?"))
        assertEquals("Welchen Preis erreicht WTI-Rohöl im November?", PmRegeln.deutsch("What will WTI crude oil hit in November?"))
    }

    // markers of all languages: no dash in the new JS texts
    @Test fun neueTexteOhneGedankenstrich() {
        val en = text("finanzwissen/js/texte-en.js")
        for (k in listOf("Ähnliche Begriffe", "Lektion: {0}", "Endwert mit Rebalancing, Start 100")) {
            val z = en.lines().first { it.startsWith("\"$k\"") }
            assertFalse(z, z.contains("—"))
        }
    }
}
