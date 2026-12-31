package app.tryfolio

import app.tryfolio.data.WidgetSpalten
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Widget rows: separators only between parts with content, large amount with currency symbol without wrapping, names without
// clipping, the price column drops out before the names.
class Fassung078WidgetZeilenTest {

    private val res = listOf("src/main/res", "../app/src/main/res").map { File(it) }.first { it.exists() }
    private val nbsp = 160.toChar().toString()

    private fun layout(name: String) = File(res, "layout/$name.xml").readText()

    // All TextView blocks of a layout file
    private fun textViews(xml: String) = Regex("<TextView.*?/>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { it.value }.toList()

    @Test
    fun separatorOnlyBetweenPartsWithContent() {
        assertEquals("−127,00 €  −0,76 %", WidgetSpalten.joinWithSeparator("−127,00 €", "−0,76 %"))
        assertEquals("−127,00 €", WidgetSpalten.joinWithSeparator("−127,00 €", ""))
        assertEquals("−0,76 %", WidgetSpalten.joinWithSeparator("", "−0,76 %"))
        assertEquals("a  c", WidgetSpalten.joinWithSeparator("a", "  ", "c"))
        assertEquals("", WidgetSpalten.joinWithSeparator("", " "))
    }

    @Test
    fun changeWithoutDanglingSeparator() {
        for (breite in listOf(0, 90, 104, 160, 300)) {
            val a = WidgetSpalten.changeOf("−127,00 €", "−0,76 %", breite)
            for (z in listOf(a.erste, a.zweite)) {
                assertFalse("loser Trenner bei $breite: $z", z != z.trim())
            }
            // Both details are always there: on one line or one below the other
            val alles = a.erste + a.zweite
            assertTrue(alles.contains("127,00")); assertTrue(alles.contains("0,76"))
        }
        // If one part is missing, the other stands alone
        assertEquals("−0,76 %".replace(" ", nbsp), WidgetSpalten.changeOf("", "−0,76 %", 104).erste)
        assertEquals("", WidgetSpalten.changeOf("", "−0,76 %", 104).zweite)
        assertEquals("−127,00 €".replace(" ", nbsp), WidgetSpalten.changeOf("−127,00 €", " ", 104).erste)
    }

    @Test
    fun changeStacksWhenNarrowAndSharesLineWhenWide() {
        val schmal = WidgetSpalten.changeOf("−127,00 €", "−0,76 %", 104)
        assertTrue(schmal.zweite.isNotEmpty())
        assertFalse(schmal.erste.contains("  "))
        val breit = WidgetSpalten.changeOf("−127,00 €", "−0,76 %", 300)
        assertEquals("", breit.zweite)
        assertTrue(breit.erste.contains("  "))
    }

    @Test
    fun largeAmountWithCurrencySymbolDoesNotWrap() {
        val voll = "16.607,77 €"
        val kurz = "16.608 €"
        // Narrow: the notation without decimals, never shrunk and never without symbol
        val schmal = WidgetSpalten.chooseAmountLabel(listOf(voll, kurz), 104, 22f)
        assertEquals(kurz.replace(" ", nbsp), schmal)
        assertTrue(schmal.endsWith("€"))
        // Wide: with decimals
        assertEquals(voll.replace(" ", nbsp), WidgetSpalten.chooseAmountLabel(listOf(voll, kurz), 220, 22f))
        // Not an ordinary space, so no break point
        assertFalse(schmal.contains(' '))
        // Unknown width: the detailed notation
        assertEquals(voll.replace(" ", nbsp), WidgetSpalten.chooseAmountLabel(listOf(voll, kurz), 0, 22f))
        assertEquals("", WidgetSpalten.chooseAmountLabel(listOf("", " "), 104, 22f))
    }

    @Test
    fun priceColumnDropsBeforeNames() {
        val namen = listOf("Nasdaq", "Bitcoin", "Dow Jones")
        val kurse = listOf("19.234,56 $", "88.100,00 €", "41.000,12 $")
        val proz = listOf("+1,23 %", "−0,45 %", "+0,05 %")
        // Narrow: price gone, so that the names stand in full
        assertFalse(WidgetSpalten.isPriceVisible(namen, kurse, proz, 132, 1f))
        // Wide: price stays
        assertTrue(WidgetSpalten.isPriceVisible(namen, kurse, proz, 300, 1f))
        // Unknown width: remove nothing
        assertTrue(WidgetSpalten.isPriceVisible(namen, kurse, proz, 0, 1f))
        // A large system font needs more room
        assertFalse(WidgetSpalten.isPriceVisible(namen, kurse, proz, 300, 2f))
        // Without prices there is nothing to remove
        assertTrue(WidgetSpalten.isPriceVisible(namen, listOf("", "", ""), proz, 132, 1f))
    }

    @Test
    fun noLayoutTruncatesNamesWithEllipsis() {
        val dateien = File(res, "layout").listFiles { f -> f.name.startsWith("widget_") && f.name.endsWith(".xml") }!!
        assertTrue(dateien.isNotEmpty())
        dateien.forEach { assertFalse("ellipsize in ${it.name}", it.readText().contains("ellipsize")) }
    }

    @Test
    fun nameColumnsMayWrap() {
        val namen = mapOf(
            "widget_listenzeile" to listOf("zeile_name"),
            "widget_werte" to (1..6).map { "name$it" },
            "widget_mover" to (1..6).map { "name$it" },
            "widget_dividenden" to listOf("div_erhalten_text"),
            "widget_stimmung_zeile" to listOf("alle_name"),
            "widget_einzel" to listOf("widget_titel"),
        )
        for ((datei, ids) in namen) {
            val bloecke = textViews(layout(datei))
            for (id in ids) {
                val b = bloecke.firstOrNull { it.contains("android:id=\"@+id/$id\"") } ?: continue
                assertFalse("$datei/$id einzeilig", b.contains("android:maxLines=\"1\""))
            }
        }
    }

    @Test
    fun listRowHasPriceAndValueColumnsWithoutForcedWrap() {
        val xml = layout("widget_listenzeile")
        val bloecke = textViews(xml)
        // The name takes the rest (weight), price and value only their width
        val name = bloecke.first { it.contains("zeile_name") }
        assertTrue(name.contains("android:layout_weight=\"1\""))
        assertTrue(bloecke.first { it.contains("zeile_kurs") }.contains("wrap_content"))
        assertTrue(bloecke.first { it.contains("zeile_proz") }.contains("wrap_content"))
    }

    @Test
    fun portfolioLayoutHasSecondChangeRow() {
        val xml = layout("widget_depot")
        assertTrue(xml.contains("@+id/widget_aenderung2"))
        val zweite = textViews(xml).first { it.contains("widget_aenderung2") }
        assertTrue(zweite.contains("android:visibility=\"gone\""))
        assertTrue(zweite.contains("android:maxLines=\"1\""))
    }
}
