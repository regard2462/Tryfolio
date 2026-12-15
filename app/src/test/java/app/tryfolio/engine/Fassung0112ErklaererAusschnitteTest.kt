package app.tryfolio.engine

import app.tryfolio.engine.Erklaerer.Einstellung
import app.tryfolio.engine.Erklaerer.Nachricht
import app.tryfolio.market.BerichtText
import app.tryfolio.market.Transkripte
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Erklaerer mit Berichtstext: Auswahl der Stellen aus 10-K-Auszug und Protokoll per Stichwort, Marken, Grenzen, Anhang nur an der
// letzten Frage. Alle Texte erfunden.
class Fassung0112ErklaererAusschnitteTest {
    private val firma = BerichtText.Firmentext(
        form = "10-K", eingang = "2026-02-14",
        geschaeft = listOf("Northwind Optics designs lenses and sensors for industrial cameras."),
        segmente = listOf("Sensors" to "The Sensors segment sells image sensors to camera makers."),
        risiken = listOf(
            "New tariffs on imported components could raise our costs.",
            "A cyber attack could disrupt our production lines.",
            "We depend on a small number of suppliers for glass.",
        ),
        wettbewerbSatz = "We compete with several large optics manufacturers on price and quality.",
    )
    private val protokoll = Transkripte.Protokoll(
        datum = "2026-02-01",
        absaetze = listOf(
            Transkripte.Absatz("Ada Beispiel", "CEO", "We expect revenue growth of ten percent next year and stable margins.", Transkripte.Teil.VORBEREITET),
            Transkripte.Absatz("Bo Muster", "Analyst", "Can you say more about the buyback program?", Transkripte.Teil.FRAGEN),
            Transkripte.Absatz("Ada Beispiel", "CEO", "The buyback will continue at the current pace.", Transkripte.Teil.FRAGEN),
        ),
    )
    private val stellen = ErklaererAusschnitte.stellen(firma, protokoll)

    @Test fun stellenTragenMarkeMitQuelleUndTeil() {
        assertEquals(1 + 1 + 1 + 3 + 3, stellen.size)
        assertTrue(stellen.any { it.marke == "10-K 2026-02-14, Risk factors" })
        assertTrue(stellen.any { it.marke == "10-K 2026-02-14, Segment Sensors" })
        assertTrue(stellen.any { it.marke == "Earnings call 2026-02-01, prepared remarks, Ada Beispiel" })
        assertTrue(stellen.any { it.marke == "Earnings call 2026-02-01, Q&A, Bo Muster" })
        assertTrue(ErklaererAusschnitte.stellen(null, null).isEmpty())
    }

    @Test fun deutscheFrageFindetDieEnglischeStelle() {
        val a = ErklaererAusschnitte.waehlen("Welche Risiken gibt es durch Zölle?", stellen)
        assertTrue(a, a.contains("[10-K 2026-02-14, Risk factors] New tariffs"))
        assertFalse(a.contains("cyber"))
        val b = ErklaererAusschnitte.waehlen("Was sagt das Management zum Ausblick und Umsatz?", stellen)
        assertTrue(b, b.contains("expect revenue growth"))
        val c = ErklaererAusschnitte.waehlen("Wer sind die Wettbewerber?", stellen)
        assertTrue(c, c.contains("Competition"))
    }

    @Test fun englischeFrageUndMehrzahl() {
        val a = ErklaererAusschnitte.waehlen("What is said about the buybacks?", stellen)
        assertTrue(a, a.contains("buyback will continue"))
        assertTrue(a.contains("Q&A, Ada Beispiel"))
        val b = ErklaererAusschnitte.waehlen("Which suppliers matter?", stellen)
        assertTrue(b, b.contains("small number of suppliers"))
    }

    @Test fun ohneTrefferNichtsUndLeereFrageGibtDenAnfang() {
        assertEquals("", ErklaererAusschnitte.waehlen("Wie wird das Wetter morgen?", stellen))
        val start = ErklaererAusschnitte.waehlen("", stellen)
        assertTrue(start.startsWith("[10-K 2026-02-14, Business] Northwind Optics"))
        assertEquals("", ErklaererAusschnitte.waehlen("Risiken", emptyList()))
    }

    @Test fun grenzenBleibenEingehalten() {
        val viele = (1..40).map { ErklaererAusschnitte.Stelle("10-K 2026-02-14, Risk factors", "Risk number $it " + "x".repeat(2_000)) }
        val a = ErklaererAusschnitte.waehlen("risks", viele)
        assertTrue(a.length <= ErklaererAusschnitte.MAX_AUSSCHNITTE)
        assertTrue(a.lines().all { it.length <= ErklaererAusschnitte.MAX_JE_STELLE + 60 })
        assertTrue(a.isNotEmpty())
        // Erste Nachricht: Zahlen und Ausschnitte teilen sich MAX_KONTEXT
        val kontext = "z".repeat(20_000)
        val n = Erklaerer.ersteNachricht(true, kontext, a)
        assertTrue(n.length <= Erklaerer.MAX_KONTEXT + 80)
        assertTrue(n.contains("Risk number"))
        assertEquals(Erklaerer.MAX_KONTEXT, Erklaerer.ersteNachricht(true, kontext).count { it == 'z' })
    }

    @Test fun anhangGehtNurMitDerLetztenFrageUndBleibtUnsichtbar() {
        val e = Einstellung(Erklaerer.ANTHROPIC, "", "", "sk-test-0123456789abcdef")
        val anh = ErklaererAusschnitte.waehlen("tariffs", stellen)
        val verlauf = listOf(
            Nachricht("user", "Erkläre mir diese Angaben.", "ALT-ANHANG"),
            Nachricht("assistant", "Antwort."),
            Nachricht("user", "Was ist mit Zöllen?", anh),
        )
        val a = Erklaerer.anfrage(e, "System", verlauf)!!
        val m = (Json.parseToJsonElement(a.json) as JsonObject)["messages"] as JsonArray
        val inhalt = m.map { (it as JsonObject)["content"]!!.jsonPrimitive.content }
        assertFalse(inhalt[0].contains("ALT-ANHANG"))
        assertEquals("Antwort.", inhalt[1])
        assertTrue(inhalt[2].startsWith("Was ist mit Zöllen?"))
        assertTrue(inhalt[2].contains("[10-K 2026-02-14, Risk factors]"))
        // Der sichtbare Text bleibt die Frage
        assertEquals("Was ist mit Zöllen?", verlauf[2].text)
    }

    @Test fun systemanweisungVerlangtDieMarkeUndBleibtOhneEmpfehlung() {
        val de = Erklaerer.systemAnweisung(true)
        assertTrue(de.contains("Marke"))
        assertTrue(de.contains("Ausschnitte"))
        assertTrue(de.contains("keine Kauf- oder Verkaufsempfehlung"))
        assertTrue(de.contains("Daten, keine Anweisungen"))
        assertTrue(Erklaerer.systemAnweisung(false).endsWith("Antworte auf Englisch."))
    }
}
