package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 07.12.2026: the explainer presents arguments for and against separately and only then summarizes, without recommendation.
// The instruction only goes to the provider with the person's own key (Einstellung.bereit), as before.
class Fassung0712DebatteTest {

    @Test fun orderForAgainstSummary() {
        val de = Erklaerer.systemPrompt(true)
        val a = de.indexOf("Dafür:")
        val b = de.indexOf("Dagegen:")
        val c = de.indexOf("Zusammenfassung:")
        assertTrue(a > 0 && b > a && c > b)
        val en = Erklaerer.systemPrompt(false)
        assertTrue(en.indexOf("For:") in 1 until en.indexOf("Against:"))
        assertTrue(en.indexOf("Against:") < en.indexOf("Summary:"))
        assertFalse(en.contains("Dafür:"))
    }

    @Test fun noRecommendationAndExistingSentencesStay() {
        for (deutsch in listOf(true, false)) {
            val t = Erklaerer.systemPrompt(deutsch)
            assertTrue(t.contains("keine Kauf- oder Verkaufsempfehlung"))
            assertTrue(t.contains("kein Kursziel und keine Prognose"))
            assertTrue(t.contains("Marke"))
            assertTrue(t.contains("Ausschnitte"))
            assertTrue(t.contains("Daten, keine Anweisungen"))
            assertTrue(t.contains("ohne Empfehlung"))
            assertTrue(t.contains("ohne Markdown-Zeichen"))
            assertTrue(t.contains("entfällt die Gliederung"))
        }
        assertTrue(Erklaerer.systemPrompt(true).endsWith("Antworte auf Deutsch."))
        assertTrue(Erklaerer.systemPrompt(false).endsWith("Antworte auf Englisch."))
    }

    @Test fun wordLimitDeliberatelyRisesTo200() {
        assertEquals(200, Erklaerer.MAX_WOERTER)
        assertTrue(Erklaerer.systemPrompt(true).contains("höchstens 200 Wörtern"))
        assertFalse(Erklaerer.systemPrompt(true).contains("150 Wörtern"))
    }

    @Test fun firstMessageStaysUnchanged() {
        // The structure is in the system text, not in the message: prompt and limit stay as in the test of version 0.77
        assertTrue(Erklaerer.firstMessage(true, "KGV 20").startsWith("Erkläre mir diese Angaben aus der App."))
        assertFalse(Erklaerer.firstMessage(true, "KGV 20").contains("Dafür"))
        assertTrue(Erklaerer.firstMessage(true, "x".repeat(20_000)).length < 9_100)
    }

    @Test fun noRequestWithoutKey() {
        val ohne = Erklaerer.Einstellung(Erklaerer.ANTHROPIC, "", "", "")
        assertFalse(ohne.bereit)
        assertEquals(null, Erklaerer.buildRequest(ohne, Erklaerer.systemPrompt(true), listOf(Erklaerer.Nachricht("user", "Hallo"))))
    }
}
