package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 26: Auszug aus dem Text eines 10-K (Geschaeftsmodell, Segmente, Wettbewerber, Risikoueberschriften) mit kleinen Textproben.
class Fassung081R26BerichtTextTest {

    private val fuell = "Widgets are sold through distributors and direct channels around the world. ".repeat(8)

    private fun p(text: String) = "<div>$text</div>"
    private fun fett(text: String) = "<div><span style=\"font-weight:700\">$text</span></div>"
    private fun risiko(titel: String) = "<div><span style=\"font-weight:700\">$titel</span><span> $fuell</span></div>"

    private fun bericht(risiken: List<String>): String = buildString {
        append("<html><body><ix:header><div>Hidden Entity Text Item 1A. Risk Factors</div></ix:header>")
        append(p("Table of Contents"))
        append("<table><tr><td>Item 1.</td><td>Business</td><td>4</td></tr><tr><td>Item 1A.</td><td>Risk Factors</td><td>12</td></tr>")
        append("<tr><td>Item 1B.</td><td>Unresolved Staff Comments</td><td>20</td></tr></table>")
        append(fett("Item 1. Business"))
        append(p("This Annual Report on Form 10-K contains forward-looking statements that involve risks and uncertainties, and our actual results could differ materially from those expectations."))
        append(fett("Overview"))
        append(p("Acme designs and sells widgets to enterprises and consumers worldwide. The company was formed by Beta Inc. In 1999 it began selling widgets. Revenue comes from product sales, subscriptions and services. A fourth sentence follows here."))
        append(p(fuell))
        append(p("Our Compute &amp; Networking segment includes our data center platforms, networking products and software. Our Graphics segment includes gaming chips and design tools."))
        append(p(fuell))
        append(fett("Competition"))
        append(p("The market for our products is intensely competitive. Our competitors include suppliers of hardware and software for chips, such as AMD, Broadcom, Intel, and Qualcomm; and large cloud services providers with internal design teams."))
        append(fett("Intellectual Property"))
        append(p(fuell))
        append(fett("Item 1A. Risk Factors"))
        append(fett("Risks Related to Our Business"))
        for (r in risiken) append(risiko(r))
        append(fett("Item 1B. Unresolved Staff Comments"))
        append(p("None."))
        append("</body></html>")
    }

    private val drei = listOf(
        "Export controls could limit our sales to China and other markets.",
        "Our results depend on a small number of customers for most of our revenue.",
        "We rely on third parties for the supply and manufacturing of our products.",
    )

    @Test fun geschaeftsmodellNimmtDenBeschreibendenAbsatzOhneVorbehalt() {
        val f = BerichtText.auszug(bericht(drei), "10-K", "2026-02-26")
        assertNotNull(f)
        val g = f!!.geschaeft
        assertEquals(3, g.size)
        assertTrue(g[0].startsWith("Acme designs and sells widgets"))
        // Ein Punkt hinter einer Abkuerzung beendet keinen Satz
        assertTrue(g[1].contains("Beta Inc. In 1999"))
        assertFalse(g.joinToString(" ").contains("forward-looking"))
    }

    @Test fun inhaltsverzeichnisUndVersteckterKopfZaehlenNicht() {
        val z = BerichtText.zeilen(bericht(drei)).map { BerichtText.Z(it) }
        assertFalse(z.any { it.klar.contains("Hidden Entity") })
        // Das Inhaltsverzeichnis steht in einer Zeile mit Seitenzahl
        assertTrue(z.any { it.klar == "Item 1. Business 4" })
        assertTrue(z.any { it.klar == "Item 1. Business" })
    }

    @Test fun segmentePassenZuNamenAusDemBericht() {
        val f = BerichtText.auszug(bericht(drei), "10-K", "2026-02-26", listOf("Compute And Networking", "Graphics", "Unbekannt"))!!
        assertEquals(listOf("Compute And Networking", "Graphics"), f.segmente.map { it.first })
        assertTrue(f.segmente[0].second.startsWith("Our Compute & Networking segment includes our data center platforms"))
        assertTrue(f.segmente[1].second.endsWith("design tools."))
    }

    @Test fun wettbewerberNurMitSicherErkanntenNamen() {
        val f = BerichtText.auszug(bericht(drei), "10-K", "2026-02-26")!!
        assertEquals(listOf("AMD", "Broadcom", "Intel", "Qualcomm"), f.wettbewerber)
        assertEquals("", f.wettbewerbSatz)
        // Ohne Namen steht der Satz im Wortlaut
        val ohne = bericht(drei).replace("such as AMD, Broadcom, Intel, and Qualcomm", "such as other chip makers and software firms")
        val g = BerichtText.auszug(ohne, "10-K", "2026-02-26")!!
        assertTrue(g.wettbewerber.isEmpty())
        assertTrue(g.wettbewerbSatz.startsWith("The market for our products is intensely competitive."))
    }

    @Test fun leserBrauchtTextHinterDemTreffer() {
        // Ein Treffer ganz am Ende des gelesenen Stuecks (hier fast am Ende) beendet das Lesen nicht vorzeitig
        // Die Ueberschrift endet etwa 120 Bytes vor der ersten Pruefstelle (196 608 Bytes): dahinter steht dort noch kaum Text
        val kopf = "<div>x</div>".repeat(16_371) + "<div>Item 1A. Risk Factors</div>"
        val roh = (kopf + "<div>y</div>".repeat(40_000)).toByteArray()
        val text = BerichtText.lesenBericht(java.io.ByteArrayInputStream(roh), max = roh.size.toLong() * 2, nachRisiko = 30_000)
        assertTrue(text.length.toString(), text.length > 300_000)
    }

    @Test fun aufzaehlungOhneNamenZaehltNicht() {
        assertEquals(emptyList<String>(), BerichtText.wettbewerber("Competitors include cloud providers, large suppliers and many others.").namen)
        assertEquals(listOf("Amazon AWS", "Google Cloud"), BerichtText.wettbewerber("Competitors such as Amazon AWS, Google Cloud or smaller firms. Later text.").namen)
        assertEquals(emptyList<String>(), BerichtText.wettbewerber("Competitors, including Linux. That is one name only.").namen)
        // Nur Saetze, die von Wettbewerb sprechen
        assertEquals(emptyList<String>(), BerichtText.wettbewerber("We buy parts from suppliers such as Foo, Bar and Baz.").namen)
    }

    @Test fun rechtsformenBeendenDieAufzaehlungNicht() {
        val n = BerichtText.wettbewerber("Our competitors include firms such as Foo, Inc., Bar Corp., and Baz Ltd. Other text follows here.")
        assertEquals(listOf("Foo", "Bar", "Baz"), n.namen)
        assertFalse(n.auffaellig)
        assertEquals(listOf("Alphabet", "Google"), BerichtText.wettbewerber("Competitors such as Alphabet Inc., or Google, are strong.").namen.take(2))
    }

    @Test fun zuLangerNameFuehrtZumSatzImWortlaut() {
        val lang = "Competitors such as Foo, Bar, and Taiwan Semiconductor Manufacturing Company Limited Group Holdings Worldwide are strong."
        assertTrue(BerichtText.wettbewerber(lang).auffaellig)
        val html = bericht(drei).replace("such as AMD, Broadcom, Intel, and Qualcomm", "such as Foo, Bar, and Taiwan Semiconductor Manufacturing Company Limited Group Holdings Worldwide")
        val f = BerichtText.auszug(html, "10-K", "2026-02-26")!!
        assertTrue(f.wettbewerber.isEmpty())
        assertTrue(f.wettbewerbSatz.startsWith("The market for our products is intensely competitive."))
    }

    @Test fun risikoUeberschriftenAusFettemSatzAmAnfang() {
        val f = BerichtText.auszug(bericht(drei), "10-K", "2026-02-26")!!
        assertEquals(drei, f.risiken)
        // Kategorie-Ueberschriften ohne Satzende und Verweise zaehlen nicht
        assertFalse(f.risiken.any { it.startsWith("Risks Related") || it.startsWith("Item 1A") })
    }

    @Test fun hoechstensFuenfRisikenMitSchluesselwoertern() {
        val viele = (1..7).map { "Customer concentration number $it could harm our business and our results." }
        val f = BerichtText.auszug(bericht(viele), "10-K", "2026-02-26")!!
        assertEquals(viele.take(5), f.risiken)
        // Ohne Schluesselwort die ersten drei
        val neutral = (1..6).map { "Something unrelated happens in scenario number $it of the report." }
        val g = BerichtText.auszug(bericht(neutral), "10-K", "2026-02-26")!!
        assertEquals(neutral.take(3), g.risiken)
    }

    @Test fun zuWenigUeberschriftenErgebenKeineRisiken() {
        val f = BerichtText.auszug(bericht(drei.take(1)), "10-K", "2026-02-26")!!
        assertTrue(f.risiken.isEmpty())
        assertTrue(f.geschaeft.isNotEmpty())
    }

    @Test fun andereFormenAlsZehnKBleibenLeer() {
        assertNull(BerichtText.auszug(bericht(drei), "20-F", "2026-02-26"))
        assertNull(BerichtText.auszug("<html><body><div>Kein Bericht</div></body></html>", "10-K", "2026-02-26"))
    }

    @Test fun saetzeTrennenNichtHinterAbkuerzungen() {
        val s = BerichtText.saetze("We sell in the U.S. Our partner Gamma Corp. Sells parts. Next one starts here.")
        assertEquals(listOf("We sell in the U.S. Our partner Gamma Corp. Sells parts.", "Next one starts here."), s)
    }

    @Test fun leserStopptHinterDemBeginnDerRisikofaktoren() {
        val html = bericht(drei)
        val gross = html.replace(fuell, fuell.repeat(300))
        val roh = gross.toByteArray()
        val text = BerichtText.lesenBericht(java.io.ByteArrayInputStream(roh), max = roh.size.toLong() * 2, nachRisiko = 50_000)
        assertTrue(text.length < roh.size)
        assertTrue(text.contains("Item 1A. Risk Factors"))
        // Ohne Risikoabschnitt wird bis zur Grenze gelesen
        val ohne = BerichtText.lesenBericht(java.io.ByteArrayInputStream("<p>x</p>".repeat(1000).toByteArray()), max = 2_000)
        assertEquals(2_000, ohne.length)
    }
}
