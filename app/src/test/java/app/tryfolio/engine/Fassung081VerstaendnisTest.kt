package app.tryfolio.engine

import app.tryfolio.engine.SignalUeberblick.Lage
import app.tryfolio.engine.SignalUeberblick.Quelle
import app.tryfolio.i18n.Verstaendnis081Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Verstaendlichkeit (0.81): Block Einschätzungen im Überblick, Sortierung der Optionsscheine, Texte.
class Fassung081VerstaendnisTest {

    private fun z(q: Quelle, l: Lage) = SignalUeberblick.Zeile(q, l)

    @Test
    fun widerspruchBrauchtGruenUndRot() {
        assertTrue(SignalUeberblick.widerspruch(listOf(z(Quelle.MODELLE, Lage.NEGATIV), z(Quelle.ANALYSTEN, Lage.POSITIV))))
        // Gelb widerspricht nichts
        assertFalse(SignalUeberblick.widerspruch(listOf(z(Quelle.MODELLE, Lage.GEMISCHT), z(Quelle.ANALYSTEN, Lage.POSITIV))))
        assertFalse(SignalUeberblick.widerspruch(listOf(z(Quelle.MODELLE, Lage.NEGATIV), z(Quelle.WAAGE, Lage.NEGATIV))))
        assertFalse(SignalUeberblick.widerspruch(emptyList()))
        // Auch mit drei Quellen reichen ein gruenes und ein rotes Signal
        assertTrue(SignalUeberblick.widerspruch(listOf(z(Quelle.LEVERMANN, Lage.POSITIV), z(Quelle.INSIDER, Lage.GEMISCHT), z(Quelle.WAAGE, Lage.NEGATIV))))
    }

    @Test
    fun blockErstabZweiZeilen() {
        assertFalse(SignalUeberblick.zeigen(emptyList()))
        assertFalse(SignalUeberblick.zeigen(listOf(z(Quelle.WAAGE, Lage.POSITIV))))
        assertTrue(SignalUeberblick.zeigen(listOf(z(Quelle.WAAGE, Lage.POSITIV), z(Quelle.INSIDER, Lage.POSITIV))))
    }

    @Test
    fun einstufungenInEinerFarbskala() {
        assertEquals(Lage.POSITIV, SignalUeberblick.modelle(Bewertungsmodelle.Einordnung.UNTERBEWERTET))
        assertEquals(Lage.GEMISCHT, SignalUeberblick.modelle(Bewertungsmodelle.Einordnung.FAIR))
        assertEquals(Lage.NEGATIV, SignalUeberblick.modelle(Bewertungsmodelle.Einordnung.UEBERBEWERTET))
        assertNull(SignalUeberblick.modelle(null))
        // Analysten: ohne Zahl oder ohne Stufe keine Zeile
        assertEquals(Lage.POSITIV, SignalUeberblick.analysten(AnalystenAnzeige.richtung("strong_buy"), 54))
        assertEquals(Lage.GEMISCHT, SignalUeberblick.analysten(AnalystenAnzeige.richtung("hold"), 12))
        assertEquals(Lage.NEGATIV, SignalUeberblick.analysten(AnalystenAnzeige.richtung("sell"), 1))
        assertNull(SignalUeberblick.analysten(AnalystenAnzeige.richtung("buy"), 0))
        assertNull(SignalUeberblick.analysten(AnalystenAnzeige.richtung("none"), 20))
        assertEquals(Lage.POSITIV, SignalUeberblick.levermann(Bewertungsblick.Ampel.GRUEN))
        assertEquals(Lage.GEMISCHT, SignalUeberblick.levermann(Bewertungsblick.Ampel.GELB))
        assertEquals(Lage.NEGATIV, SignalUeberblick.levermann(Bewertungsblick.Ampel.ROT))
        assertNull(SignalUeberblick.levermann(null))
        assertEquals(Lage.POSITIV, SignalUeberblick.insider(InsiderTrend.Stufe.EHER_KAUFEND))
        assertEquals(Lage.GEMISCHT, SignalUeberblick.insider(InsiderTrend.Stufe.GEMISCHT))
        assertEquals(Lage.NEGATIV, SignalUeberblick.insider(InsiderTrend.Stufe.KLAR_VERKAUFEND))
        assertEquals(Lage.POSITIV, SignalUeberblick.waage(BullBear.Stufe.KLAR_DAFUER))
        assertEquals(Lage.GEMISCHT, SignalUeberblick.waage(BullBear.Stufe.AUSGEWOGEN))
        assertEquals(Lage.NEGATIV, SignalUeberblick.waage(BullBear.Stufe.EHER_DAGEGEN))
    }

    @Test
    fun optionsscheineNaheAmKurs() {
        // Calls und Puts: Delta am naechsten an 0,5 (Betrag) zuerst, wertlose Scheine zuletzt
        val calls = listOf("a" to 0.01, "b" to 0.9, "c" to 0.5, "d" to 0.45)
        assertEquals(listOf("c", "d", "b", "a"), DerivateListe.amGeld(calls).map { it.first })
        val puts = listOf("a" to -0.02, "b" to -0.55, "c" to -0.95)
        assertEquals(listOf("b", "c", "a"), DerivateListe.amGeld(puts).map { it.first })
        assertEquals(0.0, DerivateListe.abstandAmGeld(0.5), 1e-12)
        assertEquals(0.0, DerivateListe.abstandAmGeld(-0.5), 1e-12)
    }

    @Test
    fun textSchluesselInBeidenSprachen() {
        assertEquals(Verstaendnis081Texte.schluessel(true), Verstaendnis081Texte.schluessel(false))
        for (k in Verstaendnis081Texte.schluessel(true)) {
            val de = Verstaendnis081Texte.text(true, k, "x", "y")
            val en = Verstaendnis081Texte.text(false, k, "x", "y")
            assertTrue("$k (de)", de.isNotBlank())
            assertTrue("$k (en)", en.isNotBlank())
            for (t in listOf(de, en)) {
                assertFalse("Platzhalterrest in $k", t.contains('{'))
                assertFalse("Gedankenstrich in $k", '—' in t || '–' in t)
                assertFalse("Strichpunkt in $k", ';' in t)
            }
            // Dieselben Platzhalter in beiden Sprachen
            val platz = Regex("\\{(\\d)\\}")
            val rohDe = Verstaendnis081Texte.text(true, k).let { platz.findAll(it).map { m -> m.value }.toSet() }
            val rohEn = Verstaendnis081Texte.text(false, k).let { platz.findAll(it).map { m -> m.value }.toSet() }
            assertEquals("Platzhalter in $k", rohDe, rohEn)
        }
    }

    @Test
    fun saetzeOhneSlopUndMitHinweis() {
        // Der Block nennt den Widerspruch und steht mit dem Hinweis daneben
        assertEquals("Die Einschätzungen widersprechen sich.", Verstaendnis081Texte.text(true, "sb.widerspruch"))
        assertEquals("Keine Anlageberatung", Verstaendnis081Texte.text(true, "sb.keine"))
        assertEquals("Not investment advice", Verstaendnis081Texte.text(false, "sb.keine"))
        // Analysten raten, sie weisen nicht an
        assertEquals("Raten zum Verkauf", Verstaendnis081Texte.text(true, "sb.an.verkaufen"))
        // Keine Platzhalter im Kernsatz zum Totalverlust, keine Bedienhinweise
        assertTrue(Verstaendnis081Texte.text(true, "dv.total").startsWith("Totalverlust"))
        assertFalse(Verstaendnis081Texte.text(true, "dv.total").contains("Ex-ante"))
        assertEquals("Raten zum Kauf", Verstaendnis081Texte.text(true, "sb.an.kaufen"))
        assertEquals("Verfall 17.04.2026", Verstaendnis081Texte.text(true, "dv.verfall", "17.04.2026"))
        assertEquals("Expiry 04/17/2026", Verstaendnis081Texte.text(false, "dv.verfall", "04/17/2026"))
    }
}
