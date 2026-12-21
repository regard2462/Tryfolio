package app.tryfolio.engine

import app.tryfolio.i18n.IpoTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Offering according to the prospectus (section „The Offering“): shares offered, split, over-allotment, shares afterwards,
// share classes with votes and the release at the end of the lock-up period. The excerpts are phrased by ourselves in the style of such
// prospectuses, companies and numbers are made up.
class Fassung091AngebotTest {

    private fun zeile(label: String, wert: String) = "<tr><td><p>$label</p></td><td>&#160;</td><td><p>$wert</p></td></tr>"

    private fun pageFor(vararg zeilen: String, kopf: String = "<p><b>The Offering</b></p>") =
        "<html><body><p>Table of Contents</p>$kopf<table>" + zeilen.joinToString("") + "</table><p>Risk Factors</p></body></html>"

    @Test
    fun oneShareClassWithSplitAndOverallotment() {
        val html = pageFor(
            zeile("Issuer", "Acme Robotics, Inc."),
            zeile("Common stock offered by us", "10,000,000 shares"),
            zeile("Common stock offered by the selling stockholders", "5,000,000 shares"),
            zeile(
                "Option to purchase additional shares",
                "We have granted the underwriters a 30-day option to purchase up to 2,250,000 additional shares of common stock from us.",
            ),
            zeile("Common stock outstanding before this offering", "80,000,000 shares"),
            zeile("Common stock to be outstanding after this offering", "90,000,000 shares"),
            zeile("Use of proceeds", "We estimate net proceeds of approximately \$ 150.0 million."),
        )
        val a = IpoProspekt.offerOf(html)!!
        assertEquals(15_000_000L, a.angeboten)
        assertEquals(10_000_000L, a.neu)
        assertEquals(5_000_000L, a.verkauf)
        assertEquals(2_250_000L, a.mehrzuteilung)
        assertEquals(90_000_000L, a.danach)
        assertEquals(100.0 / 6.0, a.frei!!, 1e-9)
        assertTrue(a.gattungen.isEmpty())
        assertNull(a.stimmenAnteil)
        // In the overall result
        val aus = IpoProspekt.readFrom(html)
        assertEquals(a, aus.angebot)
        assertFalse(aus.leer)
    }

    @Test
    fun onlyNewSharesWithoutRowForExistingHolders() {
        val a = IpoProspekt.offerOf(
            pageFor(
                zeile("Common stock offered by us", "8,000,000 shares"),
                zeile("Common stock to be outstanding after this offering", "40,000,000 shares"),
            ),
        )!!
        assertEquals(8_000_000L, a.angeboten)
        assertEquals(8_000_000L, a.neu)
        assertEquals(0L, a.verkauf)
        assertNull(a.mehrzuteilung)
        assertEquals(20.0, a.frei!!, 1e-9)
    }

    @Test
    fun saleByExistingHoldersOnly() {
        val a = IpoProspekt.offerOf(
            pageFor(
                zeile("Common stock offered by the selling stockholders", "12,000,000 shares"),
                zeile("Total shares offered", "12,000,000 shares"),
                zeile("Common stock to be outstanding after this offering", "96,000,000 shares"),
            ),
        )!!
        assertEquals(12_000_000L, a.angeboten)
        assertEquals(0L, a.neu)
        assertEquals(12_000_000L, a.verkauf)
        assertEquals(12.5, a.frei!!, 1e-9)
    }

    @Test
    fun twoShareClassesWithVotes() {
        val a = IpoProspekt.offerOf(
            pageFor(
                zeile("Class A common stock offered by us", "20,000,000 shares"),
                zeile("Class A common stock to be outstanding after this offering", "50,000,000 shares"),
                zeile("Class B common stock to be outstanding after this offering", "150,000,000 shares"),
                zeile(
                    "Voting rights",
                    "Holders of Class A common stock are entitled to one vote per share and holders of Class B common stock are entitled to ten votes per share.",
                ),
            ),
        )!!
        assertEquals(200_000_000L, a.danach)
        assertEquals(10.0, a.frei!!, 1e-9)
        assertEquals(listOf("A", "B"), a.gattungen.map { it.name })
        assertEquals(listOf(50_000_000L, 150_000_000L), a.gattungen.map { it.aktien })
        assertEquals(listOf<Int?>(1, 10), a.gattungen.map { it.stimmen })
        // 20 million votes of 50 million + 1,500 million
        assertEquals(20.0 / 1550.0 * 100.0, a.stimmenAnteil!!, 1e-9)
    }

    @Test
    fun shareClassesInOneRow() {
        val a = IpoProspekt.offerOf(
            pageFor(
                zeile("Common stock offered by us", "10,000,000 shares of Class A common stock"),
                zeile(
                    "Common stock to be outstanding after this offering",
                    "40,000,000 shares of Class A common stock and 60,000,000 shares of Class B common stock",
                ),
            ),
        )!!
        assertEquals(100_000_000L, a.danach)
        assertEquals(2, a.gattungen.size)
        assertEquals(10.0, a.frei!!, 1e-9)
        // Without votes per share no data on the votes
        assertTrue(a.gattungen.all { it.stimmen == null })
        assertNull(a.stimmenAnteil)
    }

    @Test
    fun millionsNotation() {
        val a = IpoProspekt.offerOf(
            pageFor(
                zeile("Ordinary shares offered by us", "5.0 million shares"),
                zeile("Ordinary shares to be outstanding after this offering", "40.0 million shares"),
                zeile("Net proceeds", "approximately \$ 62.5 million"),
            ),
        )!!
        assertEquals(5_000_000L, a.angeboten)
        assertEquals(40_000_000L, a.danach)
        assertEquals(12.5, a.frei!!, 1e-9)
    }

    @Test
    fun depositaryRowsDoNotCount() {
        // Offering in ADSs: ratio to the shares is unknown
        val html = pageFor(
            zeile("ADSs offered by us", "10,000,000 ADSs"),
            zeile("Ordinary shares to be outstanding after this offering", "120,000,000 ordinary shares"),
        )
        val a = IpoProspekt.offerOf(html)!!
        assertNull(a.angeboten)
        assertNull(a.frei)
        assertEquals(120_000_000L, a.danach)
        assertNull(IpoProspekt.offerOf(pageFor(zeile("ADSs offered by us", "10,000,000 ADSs"))))
    }

    @Test
    fun inconsistentSumOmitsTheSplit() {
        val a = IpoProspekt.offerOf(
            pageFor(
                zeile("Common stock offered by us", "10,000,000 shares"),
                zeile("Common stock offered by the selling stockholders", "5,000,000 shares"),
                zeile("Total shares offered", "16,000,000 shares"),
                zeile("Common stock to be outstanding after this offering", "64,000,000 shares"),
            ),
        )!!
        assertEquals(16_000_000L, a.angeboten)
        assertNull(a.neu)
        assertNull(a.verkauf)
        assertEquals(25.0, a.frei!!, 1e-9)
    }

    @Test
    fun withoutHeadingAndAsTextLines() {
        // Table without heading: found via „offered by us“
        val ohne = "<html><body><table>" +
            zeile("Common stock offered by us", "6,000,000 shares") +
            zeile("Common stock to be outstanding after this offering", "30,000,000 shares") +
            "</table></body></html>"
        assertEquals(20.0, IpoProspekt.offerOf(ohne)!!.frei!!, 1e-9)
        // Paragraphs instead of table
        val text = "<html><body><p>The Offering</p><p>Common stock offered by us 10,000,000 shares</p>" +
            "<p>Common stock to be outstanding after this offering 60,000,000 shares</p><p>Risk Factors</p></body></html>"
        val a = IpoProspekt.offerOf(text)!!
        assertEquals(10_000_000L, a.angeboten)
        assertEquals(60_000_000L, a.danach)
        // A table of contents with the same heading before it does not interfere
        val mitInhalt = "<html><body><table><tr><td><a href=\"#o\">The Offering</a></td><td>12</td></tr></table>" +
            pageFor(zeile("Common stock offered by us", "1,000,000 shares"), zeile("Common stock to be outstanding after this offering", "5,000,000 shares")).substringAfter("<body>")
        assertEquals(20.0, IpoProspekt.offerOf(mitInhalt)!!.frei!!, 1e-9)
    }

    @Test
    fun missingStaysEmpty() {
        assertNull(IpoProspekt.offerOf(""))
        assertNull(IpoProspekt.offerOf(pageFor(zeile("Issuer", "Acme"), zeile("Use of proceeds", "General corporate purposes"))))
        assertTrue(IpoProspekt.readFrom("").leer)
        // Shares before the offering do not count as shares afterwards
        val nurVorher = IpoProspekt.offerOf(pageFor(zeile("Common stock outstanding before this offering", "80,000,000 shares")))
        assertNull(nurVorher)
        // More shares offered than exist afterwards: no share
        val unsinn = IpoProspekt.offerOf(pageFor(zeile("Common stock offered by us", "50,000,000 shares"), zeile("Common stock to be outstanding after this offering", "10,000,000 shares")))!!
        assertNull(unsinn.frei)
    }

    @Test
    fun releaseAtEndOfLockup() {
        val a = IpoProspekt.Angebot(15_000_000L, 10_000_000L, 5_000_000L, null, 90_000_000L)
        // Referring to shares before the offering: 80 million times 90 %
        assertEquals(72_000_000L, IpoProspekt.releasedShares(a, IpoProspekt.Gesperrt(90.0, nachAngebot = false)))
        // Referring to all shares afterwards: 90 million times 80 %
        assertEquals(72_000_000L, IpoProspekt.releasedShares(a, IpoProspekt.Gesperrt(80.0, nachAngebot = true)))
        // More locked than there are old shares
        assertNull(IpoProspekt.releasedShares(a, IpoProspekt.Gesperrt(95.0, nachAngebot = true)))
        assertNull(IpoProspekt.releasedShares(a, null))
        assertNull(IpoProspekt.releasedShares(null, IpoProspekt.Gesperrt(90.0, nachAngebot = true)))
        // Without the new shares no basis for referring to the shares before
        assertNull(IpoProspekt.releasedShares(IpoProspekt.Angebot(15_000_000L, null, null, null, 90_000_000L), IpoProspekt.Gesperrt(90.0, nachAngebot = false)))
    }

    @Test
    fun textsInBothLanguages() {
        val schluessel = IpoTexte.keyOf(true).filter { it.startsWith("angebot.") || it.startsWith("freigabe") }
        assertNotNull(schluessel.firstOrNull())
        for (k in schluessel) assertTrue(k, k in IpoTexte.keyOf(false))
        assertEquals("Klasse B, 10 Stimmen je Aktie", IpoTexte.text(true, "angebot.klasseMit", listOf("B", IpoTexte.text(true, "angebot.stimmen", listOf("10")))))
        assertEquals("Class A, 1 vote per share", IpoTexte.text(false, "angebot.klasseMit", listOf("A", IpoTexte.text(false, "angebot.stimme1"))))
    }
}
