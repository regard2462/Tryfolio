package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Mentioned stocks at the end of the article (0.77).
class Fassung077NachrichtenArtikelTest {
    private val katalog = listOf(
        "AAPL" to "Apple Inc.",
        "MSFT" to "Microsoft Corporation",
        "NVDA" to "NVIDIA Corporation",
        "GOOGL" to "Alphabet Inc. Class A",
        "GOOG" to "Alphabet Inc. Class C",
        "TSLA" to "Tesla, Inc.",
    )

    @Test
    fun nameInTitleAndText() {
        val r = NachrichtEinordnung.mentionedSymbols(listOf("Microsoft steigt", "Nvidia liefert mehr Chips"), katalog)
        assertEquals(listOf("MSFT", "NVDA"), r.map { it.first })
    }

    @Test
    fun knownTickerComesFirst() {
        val r = NachrichtEinordnung.mentionedSymbols(listOf("Microsoft steigt"), katalog, bekannt = listOf("TSLA"))
        assertEquals(listOf("TSLA", "MSFT"), r.map { it.first })
    }

    @Test
    fun sameCompanyOnlyOnceAndEmptyWithoutHits() {
        val r = NachrichtEinordnung.mentionedSymbols(listOf("Alphabet hebt Prognose, Alphabet kauft zu"), katalog)
        assertEquals(1, r.size)
        assertTrue(NachrichtEinordnung.mentionedSymbols(listOf("Wetter bleibt mild"), katalog).isEmpty())
    }

    @Test
    fun maximumCountApplies() {
        val r = NachrichtEinordnung.mentionedSymbols(listOf("Apple Microsoft Nvidia Tesla"), katalog, hoechstens = 2)
        assertEquals(2, r.size)
    }
}
