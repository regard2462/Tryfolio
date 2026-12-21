package app.tryfolio.engine

import app.tryfolio.i18n.Runde2Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// corrections after the second test round (0.81): limit warning, quantity rounding, threshold of the metrics, fuzzy search,
// order of the hits, bonds in the search, dates and texts.
class Fassung081Runde2Test {

    @Test
    fun limitWarnungNurAufDerUngünstigenSeite() {
        // buy clearly above the ask: 8.00 at 5.83 is about 37 %
        val p = Runde2Logik.limitAbweichung(true, 8.0, 5.83)!!
        assertEquals(37.2, p, 0.1)
        // just above and below: no warning
        assertNull(Runde2Logik.limitAbweichung(true, 5.9, 5.83))
        assertNull(Runde2Logik.limitAbweichung(true, 5.0, 5.83))
        // sell clearly below the bid
        assertEquals(20.0, Runde2Logik.limitAbweichung(false, 80.0, 100.0)!!, 1e-9)
        assertNull(Runde2Logik.limitAbweichung(false, 120.0, 100.0))
        // invalid inputs
        assertNull(Runde2Logik.limitAbweichung(true, 0.0, 5.0))
        assertNull(Runde2Logik.limitAbweichung(true, Double.NaN, 5.0))
        assertNull(Runde2Logik.limitAbweichung(true, 5.0, 0.0))
    }

    @Test
    fun mengeWirdGerundet() {
        // Bitcoin: 19 decimals become four significant ones
        assertEquals("0,001685", Runde2Logik.mengeText(0.0016851976351943796))
        assertEquals("12", Runde2Logik.mengeText(12.0))
        assertEquals("12,3457", Runde2Logik.mengeText(12.34567))
        assertEquals("0,5", Runde2Logik.mengeText(0.5))
        assertEquals("", Runde2Logik.mengeText(0.0))
        assertEquals("", Runde2Logik.mengeText(Double.NaN))
        // very small quantities keep four significant digits, at most ten decimals
        assertEquals(10, Runde2Logik.mengeStellen(0.00000000012))
        assertEquals(4, Runde2Logik.mengeStellen(3.0))
    }

    @Test
    fun kennzahlenErstAbGenugTagen() {
        val tag = 86_400_000L
        val kurz = listOf(0L to 100.0, 3 * tag to 101.0)
        val lang = listOf(0L to 100.0, 25 * tag to 101.0)
        assertFalse(Runde2Logik.kennzahlGenug(kurz))
        assertTrue(Runde2Logik.kennzahlGenug(lang))
        assertFalse(Runde2Logik.kennzahlGenug(emptyList()))
        assertEquals(25.0, Runde2Logik.spanneTage(lang), 1e-9)
    }

    @Test
    fun abstandKenntTippfehlerUndVertauschung() {
        assertEquals(0, Runde2Logik.abstand("tesla", "tesla"))
        assertEquals(1, Runde2Logik.abstand("teslla", "tesla"))
        assertEquals(1, Runde2Logik.abstand("tesal", "tesla"))
        assertEquals(1, Runde2Logik.abstand("tesl", "tesla"))
        assertTrue(Runde2Logik.abstand("apple", "tesla") > 2)
    }

    @Test
    fun unscharfeSucheFindetTesla() {
        val namen = listOf("TSLA" to "Tesla", "AAPL" to "Apple", "NVDA" to "NVIDIA", "MSFT" to "Microsoft", "BMW.DE" to "BMW")
        assertEquals(listOf("Tesla"), Runde2Logik.unscharf("Teslla", namen).map { it.second })
        // whole words that do not end with the name: „Tesla Motors“ leads to „Tesla“
        assertEquals("Tesla", Runde2Logik.unscharf("Tesla Motors", namen).first().second)
        assertEquals("Microsoft", Runde2Logik.unscharf("Micrsoft", namen).first().second)
        // words that are too short and foreign names return nothing
        assertTrue(Runde2Logik.unscharf("tes", namen).isEmpty())
        assertTrue(Runde2Logik.unscharf("Zalando", namen).isEmpty())
        assertTrue(Runde2Logik.unscharf("", namen).isEmpty())
    }

    @Test
    fun bekannteEtfsStehenBeiGenauemKuerzel() {
        assertEquals("SPY", Runde2Logik.bekannterEtf("spy")!!.first)
        assertEquals("QQQ", Runde2Logik.bekannterEtf(" QQQ ")!!.first)
        assertNull(Runde2Logik.bekannterEtf("SP"))
        assertNull(Runde2Logik.bekannterEtf("SAP"))
    }

    @Test
    fun euroPaareNachBedeutung() {
        val liste = listOf("EURAUD=X", "EURBRL=X", "EURCHF=X", "EURGBP=X", "EURUSD=X", "EURJPY=X", "AAPL")
        val geordnet = Runde2Logik.ordneWaehrungen("EUR", liste) { it }
        assertEquals(listOf("EURUSD=X", "EURGBP=X", "EURCHF=X", "EURJPY=X", "EURAUD=X", "EURBRL=X", "AAPL"), geordnet)
        // other inputs change nothing
        assertEquals(liste, Runde2Logik.ordneWaehrungen("EURO", liste) { it })
        assertEquals(liste, Runde2Logik.ordneWaehrungen("EU", liste) { it })
    }

    @Test
    fun anleihenInDerSuche() {
        assertNotNull(Runde2Logik.anleiheFrage("Treasury"))
        assertNotNull(Runde2Logik.anleiheFrage("Bundesanleihe"))
        assertNotNull(Runde2Logik.anleiheFrage("Anleihe"))
        assertNotNull(Runde2Logik.anleiheFrage("Staatsanleihen"))
        val us = Runde2Logik.anleiheFrage("US 10Y")!!
        assertEquals(setOf("US"), us.aussteller)
        assertEquals(10, us.laufzeit)
        val bund = Runde2Logik.anleiheFrage("Bundesanleihe 30 Jahre")!!
        assertEquals(setOf("DE"), bund.aussteller)
        assertEquals(30, bund.laufzeit)
        // names of companies are not a bond question
        assertNull(Runde2Logik.anleiheFrage("Tesla"))
        assertNull(Runde2Logik.anleiheFrage("US Steel"))
        assertNull(Runde2Logik.anleiheFrage("Bond Street Capital"))
        assertNull(Runde2Logik.anleiheFrage("US"))
        assertNull(Runde2Logik.anleiheFrage(""))
    }

    @Test
    fun englischeDatumInMarkttiteln() {
        assertEquals("31.12.2027", Runde2Logik.datumDeutsch("December 31, 2027"))
        assertEquals("Vor dem 05.03.2026?", Runde2Logik.datumDeutsch("Vor dem March 5, 2026?"))
        assertEquals("15.03.", Runde2Logik.datumDeutsch("March 15"))
        assertEquals("Before 01.04.2027", Runde2Logik.datumDeutsch("Before Apr 1, 2027"))
        assertEquals("30.09.2026", Runde2Logik.datumDeutsch("Sept. 30, 2026"))
        assertEquals("Mayor", Runde2Logik.datumDeutsch("Mayor"))
        assertEquals("Biden", Runde2Logik.datumDeutsch("Biden"))
    }

    @Test
    fun devisenpaarLiefertWaehrung() {
        assertEquals("USD", Runde2Logik.devisenWaehrung("EURUSD=X"))
        assertEquals("CHF", Runde2Logik.devisenWaehrung("eurchf=x"))
        assertNull(Runde2Logik.devisenWaehrung("USDJPY=X"))
        assertNull(Runde2Logik.devisenWaehrung("AAPL"))
        assertNull(Runde2Logik.devisenWaehrung("EUR=X"))
    }

    @Test
    fun texteInBeidenSprachen() {
        assertEquals(Runde2Texte.schluessel(true), Runde2Texte.schluessel(false))
        for (k in Runde2Texte.schluessel(true)) {
            val de = Runde2Texte.text(true, k, "1", "2", "3", "4")
            val en = Runde2Texte.text(false, k, "1", "2", "3", "4")
            assertTrue(k, de.isNotBlank() && en.isNotBlank())
            for (t in listOf(de, en)) {
                assertFalse(k, t.contains("—") || t.contains("–") || t.contains(";"))
                assertFalse(k, t.contains("{"))
            }
            assertFalse(k, de.contains("?"))
        }
        assertEquals("Börse zu: Markt-Order erst nach Öffnung. Limit, Stopp und Trailing warten und laufen ab Öffnung um 9:30 (Ortszeit der Börse).", Runde2Texte.text(true, "tk.zu", "9:30"))
    }
}
