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
    fun jede_liste_zeigt_nur_ihre_werte() {
        val a = NachrichtenListe.listeFuerWerte(alle, emptyList(), listOf("AAPL", "MSFT"), listOf("Apple Inc.", "Microsoft Corporation"), jetzt)
        assertEquals(listOf("Apple stellt neues iPhone vor", "Microsoft meldet Rekordumsatz", "Nvidia und Microsoft kooperieren"), a.map { it.titel })
        val b = NachrichtenListe.listeFuerWerte(alle, emptyList(), listOf("TSLA"), listOf("Tesla, Inc."), jetzt)
        assertEquals(listOf("Tesla ruft Fahrzeuge zurueck"), b.map { it.titel })
        assertTrue(NachrichtenListe.listeFuerWerte(alle, emptyList(), emptyList(), emptyList(), jetzt).isEmpty())
    }

    @Test
    fun nachrichten_je_wert_kommen_dazu_ohne_doppelte() {
        val je = listOf(e("Apple stellt neues iPhone vor"), e("Apple Aktie fällt nach Zahlen", 3))
        val l = NachrichtenListe.listeFuerWerte(alle, je, listOf("AAPL"), listOf("Apple Inc."), jetzt)
        assertEquals(listOf("Apple Aktie fällt nach Zahlen", "Apple stellt neues iPhone vor"), l.map { it.titel })
    }

    @Test
    fun genannte_werte_in_reihenfolge_der_liste() {
        val g = NachrichtenListe.genannteWerte("Nvidia und Microsoft kooperieren", listOf("AAPL", "MSFT", "NVDA"), listOf("Apple Inc.", "Microsoft Corporation", "NVIDIA Corporation"))
        assertEquals(listOf("MSFT", "NVDA"), g)
    }

    @Test
    fun texte_in_beiden_sprachen_ohne_gedankenstrich() {
        assertEquals(W25Texte.schluessel(true), W25Texte.schluessel(false))
        for (de in listOf(true, false)) for (k in W25Texte.schluessel(de)) {
            val t = W25Texte.text(de, k)
            assertTrue(t.isNotBlank())
            assertTrue(k, !t.contains('\u2013') && !t.contains('\u2014') && !t.contains(';'))
        }
    }
}
