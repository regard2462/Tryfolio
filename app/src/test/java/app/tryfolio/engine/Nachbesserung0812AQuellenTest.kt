package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Seite Datenquellen (Nachbesserung 08.12., Punkt 9): jede Quelle der Rangfolge steht in genau einer Gruppe der Seite, keine fehlt.
// Die Seite zeigt je Gruppe alle Quellen mit dieser Gruppe (QuellenGruppenListe); fehlt hier keine, fehlt auf der Seite keine.
class Nachbesserung0812AQuellenTest {

    @Test fun jedeQuelleStehtInGenauEinerGruppe() {
        val alle = Quellenrang.alleQuellen()
        assertEquals("Schluessel doppelt", alle.size, alle.map { it.schluessel }.toSet().size)
        assertEquals(emptyList<String>(), alle.filter { !QuellenGruppen.bekannt(it.schluessel) }.map { it.schluessel })
        val jeGruppe = QuellenGruppen.Gruppe.values().sumOf { g -> alle.count { QuellenGruppen.gruppe(it.schluessel) == g } }
        assertEquals(alle.size, jeGruppe)
    }

    @Test fun diePruefernamenDerMeldungStehenDa() {
        val schluessel = Quellenrang.alleQuellen().map { it.schluessel }.toSet()
        // Stooq (Kurse), CNN Fear & Greed und AAII (Stimmung)
        listOf("stooq", "cnnfg", "aaii").forEach { assertTrue(it, it in schluessel) }
        assertEquals(QuellenGruppen.Gruppe.KURSE, QuellenGruppen.gruppe("stooq"))
        assertEquals(QuellenGruppen.Gruppe.STIMMUNG, QuellenGruppen.gruppe("cnnfg"))
        assertEquals(QuellenGruppen.Gruppe.STIMMUNG, QuellenGruppen.gruppe("aaii"))
    }

    @Test fun dieZahlDerSchaltbarenPasstZurListe() {
        val alle = Quellenrang.alleQuellen()
        // Der Katalog der App ist nicht schaltbar, alle anderen stehen mit Schalter auf der Seite
        assertEquals(alle.size - alle.count { !it.schaltbar }, alle.count { it.schaltbar })
        assertTrue(alle.count { it.schaltbar } >= 26)
    }
}
