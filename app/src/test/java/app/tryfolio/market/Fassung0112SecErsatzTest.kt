package app.tryfolio.market

import app.tryfolio.i18n.QuellenGruppenTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86: fallback path of the SEC filings when the daily index does not come (403): list per issuer at data.sec.gov
class Fassung0112SecErsatzTest {

    // Layout of submissions/CIK##########.json (invented values, only the block recent)
    private val liste = """
        {"cik":"0000123456","name":"Beispiel Holding Inc.","filings":{"recent":{
          "accessionNumber":["0001234567-26-000011","0001234567-26-000010","0001234567-26-000009","0001234567-26-000008","0001234567-26-000007"],
          "filingDate":["2026-11-30","2026-11-27","2026-11-25","2026-11-20","2026-11-02"],
          "form":["4","8-K","4","4/A","4"]
        }}}
    """.trimIndent()

    @Test fun form4NummernNurFormular4AbTag() {
        assertEquals(listOf("0001234567-26-000011", "0001234567-26-000009"), SecInsider.form4Nummern(liste, "2026-11-10"))
        assertEquals(listOf("0001234567-26-000011"), SecInsider.form4Nummern(liste, "2026-11-10", max = 1))
        assertEquals(3, SecInsider.form4Nummern(liste, "2026-01-01").size)
    }

    @Test fun form4NummernOhneLesbareListe() {
        assertTrue(SecInsider.form4Nummern("", "2026-01-01").isEmpty())
        assertTrue(SecInsider.form4Nummern("<html>Forbidden</html>", "2026-01-01").isEmpty())
        assertTrue(SecInsider.form4Nummern("{\"filings\":{}}", "2026-01-01").isEmpty())
    }

    @Test fun reihenfolgeGeoeffneterWertZuerstDannDepotDannKaeufer() {
        val r = SecInsider.ersatzReihenfolge("0000555", setOf("200", "0000100"), setOf("900", "100", "300"))
        assertEquals(listOf("555", "100", "200", "300", "900"), r)
        // Maximum number
        assertEquals(40, SecInsider.ersatzReihenfolge(null, emptySet(), (1..200).map { it.toString() }.toSet()).size)
        assertEquals(2, SecInsider.ersatzReihenfolge("1", setOf("2", "3"), emptySet(), max = 2).size)
    }

    @Test fun zufallsadresseErkennen() {
        assertTrue(SecInsider.istZufallsKontakt(SecInsider.zufallsKontakt()))
        assertFalse(SecInsider.istZufallsKontakt("name@example.org"))
        assertFalse(SecInsider.istZufallsKontakt("abcdefghij12@example.com"))
        assertFalse(SecInsider.istZufallsKontakt(""))
    }

    @Test fun hinweisTextZweisprachig() {
        val de = QuellenGruppenTexte.text(true, "sec403")
        val en = QuellenGruppenTexte.text(false, "sec403")
        assertTrue(de.contains("403") && de.contains("Kontaktadresse"))
        assertTrue(en.contains("403") && en.contains("contact address"))
    }
}
