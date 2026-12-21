package app.tryfolio.engine

import app.tryfolio.i18n.W25Texte
import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// watchlist tab News: only headlines of the stocks of the respective list.
class Fassung084W25WatchNewsTest {
    private val jetzt = 1_800_000_000_000L
    private fun e(titel: String, minuten: Int = 5) = Rss.Eintrag(titel = titel, link = "https://x.test/" + titel.hashCode(), zeit = jetzt - minuten * 60_000L, quelle = "Test")

    private val alle = listOf(
        e("Apple stellt neues iPhone vor"), e("Microsoft meldet Rekordumsatz", 10), e("Tesla ruft Fahrzeuge zurueck", 20),
        e("Ölpreis steigt", 30), e("Nvidia und Microsoft kooperieren", 40),
    )

    @Test
    fun every_list_shows_only_its_stocks() {
        val a = NachrichtenListe.listForSymbols(alle, emptyList(), listOf("AAPL", "MSFT"), listOf("Apple Inc.", "Microsoft Corporation"), jetzt)
        assertEquals(listOf("Apple stellt neues iPhone vor", "Microsoft meldet Rekordumsatz", "Nvidia und Microsoft kooperieren"), a.map { it.titel })
        val b = NachrichtenListe.listForSymbols(alle, emptyList(), listOf("TSLA"), listOf("Tesla, Inc."), jetzt)
        assertEquals(listOf("Tesla ruft Fahrzeuge zurueck"), b.map { it.titel })
        assertTrue(NachrichtenListe.listForSymbols(alle, emptyList(), emptyList(), emptyList(), jetzt).isEmpty())
    }

    @Test
    fun news_per_stock_are_added_without_duplicates() {
        val je = listOf(e("Apple stellt neues iPhone vor"), e("Apple Aktie fällt nach Zahlen", 3))
        val l = NachrichtenListe.listForSymbols(alle, je, listOf("AAPL"), listOf("Apple Inc."), jetzt)
        assertEquals(listOf("Apple Aktie fällt nach Zahlen", "Apple stellt neues iPhone vor"), l.map { it.titel })
    }

    @Test
    fun mentioned_stocks_in_list_order() {
        val g = NachrichtenListe.mentionedHoldings("Nvidia und Microsoft kooperieren", listOf("AAPL", "MSFT", "NVDA"), listOf("Apple Inc.", "Microsoft Corporation", "NVIDIA Corporation"))
        assertEquals(listOf("MSFT", "NVDA"), g)
    }

    @Test
    fun texts_in_both_languages_without_dash() {
        assertEquals(W25Texte.keyOf(true), W25Texte.keyOf(false))
        for (de in listOf(true, false)) for (k in W25Texte.keyOf(de)) {
            val t = W25Texte.text(de, k)
            assertTrue(t.isNotBlank())
            assertTrue(k, !t.contains('\u2013') && !t.contains('\u2014') && !t.contains(';'))
        }
    }
}
