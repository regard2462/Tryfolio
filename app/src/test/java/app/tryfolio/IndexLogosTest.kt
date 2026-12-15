package app.tryfolio

import app.tryfolio.engine.IndexLogos
import app.tryfolio.engine.Suchgruppen
import app.tryfolio.market.GlobusIndizes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Jeder Index, den die App kennt, hat ein Zeichen aus Commons oder eine Flagge (IndexLogos).
class IndexLogosTest {

    private fun katalogIndizes(): List<String> {
        val text = java.io.File(DauerregelnHilfe.assets(), "katalog.json").readText()
        return Regex(""""s":"([^"]+)","n_de":"[^"]*","n_en":"[^"]*","k":"INDEX"""").findAll(text).map { it.groupValues[1] }.toList()
    }

    private fun alleIndexSymbole(): Set<String> {
        val s = linkedSetOf<String>()
        s += katalogIndizes()
        s += Suchgruppen.INDIZES.map { it.symbol }
        s += GlobusIndizes.NACH_LAND.values.filter { !it.etf }.map { it.symbol }
        s += app.tryfolio.engine.Marktphase.INDIZES.map { it.second }.filter { it.startsWith("^") }
        s += app.tryfolio.engine.Marktkurven.VIX_INDIZES.map { it.first }
        // Symbole mit ^ im Quelltext der App (Renditen, Volatilitaet, weitere Indizes)
        DauerregelnHilfe.quellen().walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            Regex(""""(\^[A-Za-z0-9._-]+)"""").findAll(f.readText()).forEach { s += it.groupValues[1] }
        }
        return s
    }

    @Test
    fun jederIndexHatLogoOderFlagge() {
        val symbole = alleIndexSymbole()
        assertTrue("Katalog liefert Indizes", katalogIndizes().size >= 14)
        val ohne = symbole.filter { IndexLogos.url(it) == null && IndexLogos.land(it) == null && !IndexLogos.weltweit(it) }
        assertTrue("Ohne Logo und Flagge: $ohne", ohne.isEmpty())
    }

    @Test
    fun flaggenCodesSindBekannt() {
        IndexLogos.TABELLE.forEach { (symbol, e) ->
            if (e.land.isNotBlank() && e.art == IndexLogos.Art.FLAGGE) assertNotNull("Flagge fehlt fuer $symbol (${e.land})", app.tryfolio.ui.flaggenCode(e.land))
        }
    }

    @Test
    fun adresseFuerDax() {
        assertEquals("https://commons.wikimedia.org/wiki/Special:FilePath/DAX-logo.svg?width=256", IndexLogos.url("^GDAXI"))
        assertTrue(IndexLogos.url("^MDAXI")!!.contains("Deutsche_B%C3%B6rse_MDAX_logo.svg"))
        assertTrue(IndexLogos.url("^GSPC")!!.contains("Standard_and_Poor%27s_500_logo.svg"))
    }
}
