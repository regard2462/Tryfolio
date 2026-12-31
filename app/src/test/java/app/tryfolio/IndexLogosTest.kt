package app.tryfolio

import app.tryfolio.engine.IndexLogos
import app.tryfolio.engine.Suchgruppen
import app.tryfolio.market.GlobusIndizes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Every index the app knows has a symbol from Commons or a flag (IndexLogos).
class IndexLogosTest {

    private fun catalogIndices(): List<String> {
        val text = java.io.File(DauerregelnHilfe.assets(), "katalog.json").readText()
        return Regex(""""s":"([^"]+)","n_de":"[^"]*","n_en":"[^"]*","k":"INDEX"""").findAll(text).map { it.groupValues[1] }.toList()
    }

    private fun allIndexSymbols(): Set<String> {
        val s = linkedSetOf<String>()
        s += catalogIndices()
        s += Suchgruppen.INDIZES.map { it.symbol }
        s += GlobusIndizes.NACH_LAND.values.filter { !it.etf }.map { it.symbol }
        s += app.tryfolio.engine.Marktphase.INDIZES.map { it.second }.filter { it.startsWith("^") }
        s += app.tryfolio.engine.Marktkurven.VIX_INDIZES.map { it.first }
        // Symbols with ^ in the app's source code (yields, volatility, further indices)
        DauerregelnHilfe.sourcesOf().walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            Regex(""""(\^[A-Za-z0-9._-]+)"""").findAll(f.readText()).forEach { s += it.groupValues[1] }
        }
        return s
    }

    @Test
    fun everyIndexHasLogoOrFlag() {
        val symbole = allIndexSymbols()
        assertTrue("Katalog liefert Indizes", catalogIndices().size >= 14)
        val ohne = symbole.filter { IndexLogos.url(it) == null && IndexLogos.countryOf(it) == null && !IndexLogos.isWorldwide(it) }
        assertTrue("Ohne Logo und Flagge: $ohne", ohne.isEmpty())
    }

    @Test
    fun flagCodesAreKnown() {
        IndexLogos.TABELLE.forEach { (symbol, e) ->
            if (e.land.isNotBlank() && e.art == IndexLogos.Art.FLAGGE) assertNotNull("Flagge fehlt fuer $symbol (${e.land})", app.tryfolio.ui.flagCode(e.land))
        }
    }

    @Test
    fun urlForDax() {
        assertEquals("https://commons.wikimedia.org/wiki/Special:FilePath/DAX-logo.svg?width=256", IndexLogos.url("^GDAXI"))
        assertTrue(IndexLogos.url("^MDAXI")!!.contains("Deutsche_B%C3%B6rse_MDAX_logo.svg"))
        assertTrue(IndexLogos.url("^GSPC")!!.contains("Standard_and_Poor%27s_500_logo.svg"))
    }
}
