package app.tryfolio.engine

import app.tryfolio.i18n.UnternehmenTexte
import app.tryfolio.market.SecFormen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Block „Unternehmen“ (company, texts), share class name without par value suffix, votes in the org chart and major shareholders without 0 % report.
// Excerpts are short and worded ourselves.
class UnternehmenBlockTest {

    @Test
    fun textsEqualInBothLanguages() {
        assertEquals(UnternehmenTexte.keyOf(true), UnternehmenTexte.keyOf(false))
        for (k in UnternehmenTexte.keyOf(true)) {
            assertTrue(k, UnternehmenTexte.text(true, k).isNotBlank())
            assertTrue(k, UnternehmenTexte.text(false, k).isNotBlank())
            assertFalse(k, UnternehmenTexte.text(true, k).let { it.contains('—') || it.contains(';') })
        }
        // Every topic of the block has a name
        for (t in listOf("STANDORTE", "GESCHICHTE", "AUFTRAG", "PRUEFER", "RECHT", "ENTLASSUNGEN", "PATENTE", "EMISSIONEN")) {
            assertTrue(t, "t.$t" in UnternehmenTexte.keyOf(true))
        }
        assertEquals("Unternehmen", UnternehmenTexte.text(true, "titel"))
        assertEquals("Company", UnternehmenTexte.text(false, "titel"))
    }

    @Test
    fun summaryLine() {
        assertEquals("1 Thema: Standorte", UnternehmenTexte.unter(true, listOf("Standorte")))
        assertEquals("5 Themen: Standorte, Geschichte, Prüfer, Rechtsstreit, Emissionen", UnternehmenTexte.unter(true, listOf("Standorte", "Geschichte", "Prüfer", "Rechtsstreit", "Emissionen")))
        assertEquals("2 topics: Locations, History", UnternehmenTexte.unter(false, listOf("Locations", "History")))
        assertEquals("1 topic: Patents", UnternehmenTexte.unter(false, listOf("Patents")))
    }

    @Test
    fun classNameWithoutParValue() {
        assertEquals("Common Stock", StrukturRegeln.displayHeadline("Common Stock, \$0.00001 par value per share"))
        assertEquals("Common Stock", StrukturRegeln.displayHeadline("Common Stock, \$0.01 par value"))
        assertEquals("Class A Common Stock", StrukturRegeln.displayHeadline("Class A Common Stock, par value \$0.001 per share"))
        assertEquals("Common Stock", StrukturRegeln.displayHeadline("Common Stock, no par value"))
        assertEquals("Common Shares", StrukturRegeln.displayHeadline("Common Shares, without par value"))
        assertEquals("Ordinary Shares", StrukturRegeln.displayHeadline("Ordinary Shares, nominal value €0.01 each"))
        assertEquals("Common Stock", StrukturRegeln.displayHeadline("Common Stock (\$1.00 par value)"))
        // Without suffix the name stays as it is
        assertEquals("Class B Common Stock", StrukturRegeln.displayHeadline("Class B Common Stock"))
        assertEquals("American Depositary Shares", StrukturRegeln.displayHeadline("American Depositary Shares"))
    }

    @Test
    fun coverPageClassWithShortName() {
        val html = "<xbrli:context id=\"c-1\"><xbrli:entity></xbrli:entity></xbrli:context>" +
            "<ix:nonNumeric contextRef=\"c-1\" name=\"dei:Security12bTitle\">Common Stock, \$0.00001 par value per share</ix:nonNumeric>" +
            "<ix:nonNumeric contextRef=\"c-1\" name=\"dei:TradingSymbol\">XYZ</ix:nonNumeric>" +
            "<ix:nonFraction contextRef=\"c-1\" name=\"dei:EntityCommonStockSharesOutstanding\" scale=\"0\">100,000,000</ix:nonFraction>"
        val d = StrukturRegeln.coverPage(html)
        // The cover page keeps the title, the share class shows it shortened
        assertEquals("Common Stock, \$0.00001 par value per share", d.titel[0].titel)
        val g = StrukturRegeln.shareClasses(d, setOf(Struktur.Flag.EINE_STIMME))
        assertEquals("Common Stock", g[0].titel)
        assertEquals(1.0, g[0].stimmen!!, 1e-9)
    }

    @Test
    fun votesColumnOnlyOnDeviation() {
        // One class with one vote per share: voting share equals capital share, the column says nothing additional
        val g = Struktur.Gattung(id = "S0", titel = "Common Stock", aktien = 1e9, stimmen = 1.0)
        val v = StrukturRegeln.distributionOf(listOf(g))
        val h = Struktur.Halter("Vanguard Group", Struktur.Art.HOLDING, kapital = 9.4)
        val (k, s) = StrukturRegeln.holderShares(h, v)
        assertEquals(9.4, k!!, 1e-9)
        assertFalse(StrukturRegeln.doesDeviate(k, s))
        // Several classes with different numbers of votes: the shares differ
        assertTrue(StrukturRegeln.doesDeviate(10.0, 40.0))
    }

    @Test
    fun majorShareholderWithoutZeroPercentFiling() {
        fun h(name: String, anteil: Double, gemeldet: String) = SecFormen.Halter("a-$gemeldet", name, anteil, 0.0, false, true, "", gemeldet)
        val s = SecFormen.Stand(
            halter = listOf(
                h("The Vanguard Group", 8.1, "2025-02-10"),
                h("The Vanguard Group", 0.0, "2026-03-13"),
                h("BlackRock, Inc.", 6.4, "2026-01-30"),
            ),
        )
        val gross = SecFormen.majorShareholders(s)
        assertEquals(listOf("BlackRock, Inc."), gross.map { it.name })
        // A reporter below 5 % stays with its last state
        val s2 = SecFormen.Stand(halter = listOf(h("Fonds X", 4.2, "2026-02-01")))
        assertEquals(1, SecFormen.majorShareholders(s2).size)
    }
}
