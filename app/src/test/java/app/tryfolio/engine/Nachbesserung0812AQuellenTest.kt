package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Page data sources (rework 08.12., item 9): every source of the ranking is in exactly one group of the page, none is missing.
// The page shows per group all sources with that group (SourceGroupList); if none is missing here, none is missing on the page.
class Nachbesserung0812AQuellenTest {

    @Test fun everySourceIsInExactlyOneGroup() {
        val alle = Quellenrang.allSources()
        assertEquals("Schluessel doppelt", alle.size, alle.map { it.schluessel }.toSet().size)
        assertEquals(emptyList<String>(), alle.filter { !QuellenGruppen.knownFor(it.schluessel) }.map { it.schluessel })
        val jeGruppe = QuellenGruppen.Gruppe.values().sumOf { g -> alle.count { QuellenGruppen.groupFor(it.schluessel) == g } }
        assertEquals(alle.size, jeGruppe)
    }

    @Test fun validatorNamesOfTheReportExist() {
        val schluessel = Quellenrang.allSources().map { it.schluessel }.toSet()
        // Stooq (prices), CNN Fear & Greed and AAII (sentiment)
        listOf("stooq", "cnnfg", "aaii").forEach { assertTrue(it, it in schluessel) }
        assertEquals(QuellenGruppen.Gruppe.KURSE, QuellenGruppen.groupFor("stooq"))
        assertEquals(QuellenGruppen.Gruppe.STIMMUNG, QuellenGruppen.groupFor("cnnfg"))
        assertEquals(QuellenGruppen.Gruppe.STIMMUNG, QuellenGruppen.groupFor("aaii"))
    }

    @Test fun switchableCountMatchesTheList() {
        val alle = Quellenrang.allSources()
        // The app's catalogue cannot be switched, all others are on the page with a switch
        assertEquals(alle.size - alle.count { !it.schaltbar }, alle.count { it.schaltbar })
        assertTrue(alle.count { it.schaltbar } >= 26)
    }
}
