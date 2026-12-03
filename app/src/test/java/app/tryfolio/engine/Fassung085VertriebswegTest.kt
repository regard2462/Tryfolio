package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class Fassung085VertriebswegTest {
    private fun z(cik: String, kunde: String, adsh: String = "0000000001-26-000001") =
        NetzZulieferer.Zeile(cik, "Firma $cik", "", kunde, 20.0, "2025-12-31", adsh, "10-K", 2025)

    @Test fun appStoresUndZahlungsdienstSindKeineKunden() {
        val zeilen = listOf(z("1", "Apple"), z("1", "Google"), z("1", "Stripe"), z("1", "Walmart"))
        assertEquals(listOf("Walmart"), NetzZulieferer.ohneVertriebswege(zeilen).map { it.kunde })
    }

    @Test fun beideStoresOhneZahlungsdienstGeltenAuchAlsVertrieb() {
        val zeilen = listOf(z("2", "Apple Inc."), z("2", "Google LLC"))
        assertEquals(emptyList<String>(), NetzZulieferer.ohneVertriebswege(zeilen).map { it.kunde })
    }

    @Test fun einzelnerGrosskundeAppleBleibt() {
        val zeilen = listOf(z("3", "Apple Inc"), z("4", "Google Inc"), z("4", "Google Services Agreement"))
        assertEquals(3, NetzZulieferer.ohneVertriebswege(zeilen).size)
    }
}
