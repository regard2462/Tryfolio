package app.tryfolio.engine

import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.engine.EigenesHebelprodukt.Art
import app.tryfolio.engine.EigenesHebelprodukt.Eingabe
import app.tryfolio.engine.EigenesHebelprodukt.Fehler
import app.tryfolio.i18n.EigenesHebel0912Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Agent J, 09.12.: own leveraged product by ISIN with master data from the key information document.
class Fassung0912JEigenesHebelTest {
    private val jetzt = 1_800_000_000_000L
    private val isin = "DE000BAY0017"

    private fun e(art: Art, basispreis: Double = 0.0, schwelle: Double = 0.0, bezug: Double = 0.1, faktor: Double = 0.0, verfallTag: Long = 0L, kaufkurs: Double = 0.0, isin: String = this.isin) =
        Eingabe(isin, art, "Testbank", "TST", "Test AG", "USD", basispreis, schwelle, bezug, faktor, verfallTag, kaufkurs)

    @Test fun checkDigitOfTheIsin() {
        assertTrue(EigenesHebelprodukt.isValidIsin("DE000BAY0017"))
        assertTrue(EigenesHebelprodukt.isValidIsin("us0378331005"))
        assertFalse(EigenesHebelprodukt.isValidIsin("DE000BAY0018"))
        assertFalse(EigenesHebelprodukt.isValidIsin("DE000BAY001"))
        assertFalse(EigenesHebelprodukt.isValidIsin("1E000BAY0017"))
        // The app's ISINs also count as well-formed
        assertTrue(EigenesHebelprodukt.isValidIsin(Derivatives.isin("x")))
    }

    @Test fun parsesNumbersAndDates() {
        assertEquals(1234.5, EigenesHebelprodukt.parseNumberInput("1.234,5", ',')!!, 1e-9)
        assertEquals(0.1, EigenesHebelprodukt.parseNumberInput("0,1", ',')!!, 1e-9)
        assertEquals(12.5, EigenesHebelprodukt.parseNumberInput("12.5", ',')!!, 1e-9)
        assertEquals(0.0, EigenesHebelprodukt.parseNumberInput("")!!, 0.0)
        assertNull(EigenesHebelprodukt.parseNumberInput("abc"))
        // Thousands separator without decimals: a strike of 18.500 is not 18,5
        assertEquals(18_500.0, EigenesHebelprodukt.parseNumberInput("18.500", ',')!!, 1e-9)
        assertEquals(18_500.0, EigenesHebelprodukt.parseNumberInput("18,500", '.')!!, 1e-9)
        assertEquals(1234.5, EigenesHebelprodukt.parseNumberInput("1,234.50", '.')!!, 1e-9)
        assertEquals(EigenesHebelprodukt.parseExpiryDay("31.12.2027"), EigenesHebelprodukt.parseExpiryDay("2027-12-31"))
        assertEquals(0L, EigenesHebelprodukt.parseExpiryDay(""))
        assertNull(EigenesHebelprodukt.parseExpiryDay("31.02.2027"))
        assertNull(EigenesHebelprodukt.parseExpiryDay("morgen"))
    }

    @Test fun knockOutCallUsesCurrencyAndRatio() {
        // Underlying 100 USD = 90 EUR (fx 0.9), strike 80 USD, ratio factor 0.1 -> ratio 10
        val r = EigenesHebelprodukt.buildFrom(e(Art.KO_CALL, basispreis = 80.0, schwelle = 82.0), spotNative = 100.0, spot = 90.0, vol = 0.3, now = jetzt)
        val d = r.produkt!!
        assertEquals(DerivativeKind.KO_LONG, d.kind)
        assertEquals(10.0, d.ratio, 1e-9)
        assertEquals(isin, d.eigeneIsin)
        assertEquals(isin, Derivatives.isinFor(d))
        assertFalse(r.ausgeknockt)
        // (90 - 80 * 0.9) / 10 = 1.8 EUR
        assertEquals(1.8, Pricing.price(d, 90.0, jetzt, 0.9), 1e-9)
    }

    @Test fun turboWithoutBarrierUsesStrike() {
        val d = EigenesHebelprodukt.buildFrom(e(Art.KO_PUT, basispreis = 120.0), 100.0, 100.0, 0.3, jetzt).produkt!!
        assertEquals(120.0, d.barrier, 1e-9)
        assertEquals(DerivativeKind.KO_SHORT, d.kind)
        assertEquals(2.0, Pricing.price(d, 100.0, jetzt, 1.0), 1e-9)
    }

    @Test fun reachedBarrierCountsAsKnockedOut() {
        val r = EigenesHebelprodukt.buildFrom(e(Art.KO_CALL, basispreis = 95.0, schwelle = 96.0), 95.5, 95.5, 0.3, jetzt)
        assertTrue(r.ausgeknockt)
        assertTrue(r.produkt!!.isKnockedOut)
        assertEquals(jetzt, r.produkt!!.knockedOutAt)
    }

    @Test fun barrierMustMatchDirection() {
        assertEquals(Fehler.SCHWELLE, EigenesHebelprodukt.buildFrom(e(Art.KO_CALL, basispreis = 80.0, schwelle = 70.0), 100.0, 100.0, 0.3, jetzt).fehler)
        assertEquals(Fehler.SCHWELLE, EigenesHebelprodukt.buildFrom(e(Art.KO_PUT, basispreis = 120.0, schwelle = 130.0), 100.0, 100.0, 0.3, jetzt).fehler)
    }

    @Test fun warrantNeedsExpiryAndRatio() {
        val zukunft = (jetzt / 86_400_000L + 200) * 86_400_000L
        val d = EigenesHebelprodukt.buildFrom(e(Art.SCHEIN_CALL, basispreis = 100.0, verfallTag = zukunft), 100.0, 100.0, 0.3, jetzt).produkt!!
        assertEquals(DerivativeKind.CALL, d.kind)
        assertTrue(d.expiry > jetzt)
        assertTrue(Pricing.price(d, 100.0, jetzt, 1.0) > 0.0)
        assertEquals(Fehler.LAUFZEIT, EigenesHebelprodukt.buildFrom(e(Art.SCHEIN_CALL, basispreis = 100.0), 100.0, 100.0, 0.3, jetzt).fehler)
        assertEquals(Fehler.LAUFZEIT, EigenesHebelprodukt.buildFrom(e(Art.SCHEIN_PUT, basispreis = 100.0, verfallTag = (jetzt / 86_400_000L - 5) * 86_400_000L), 100.0, 100.0, 0.3, jetzt).fehler)
        assertEquals(Fehler.BEZUG, EigenesHebelprodukt.buildFrom(e(Art.SCHEIN_PUT, basispreis = 100.0, bezug = 0.0, verfallTag = zukunft), 100.0, 100.0, 0.3, jetzt).fehler)
    }

    @Test fun factorCertificateUsesBuyPriceAsReference() {
        val d = EigenesHebelprodukt.buildFrom(e(Art.FAKTOR_SHORT, faktor = 5.0, kaufkurs = 12.0), 100.0, 90.0, 0.3, jetzt).produkt!!
        assertEquals(DerivativeKind.FACTOR_SHORT, d.kind)
        assertEquals(-5.0, d.factor, 1e-9)
        assertEquals(12.0, d.factorPrice, 1e-9)
        assertEquals(12.0, Pricing.price(d, 90.0, jetzt, 1.0), 1e-9)
        // Underlying falls by 2 %: short 5x gains 10 %
        assertEquals(12.0 * 1.10, Pricing.price(d, 90.0 * 0.98, jetzt, 1.0), 1e-9)
        assertEquals(Fehler.FAKTOR, EigenesHebelprodukt.buildFrom(e(Art.FAKTOR_LONG, faktor = 0.0), 100.0, 90.0, 0.3, jetzt).fehler)
    }

    @Test fun invalidInputsGiveErrors() {
        assertEquals(Fehler.ISIN, EigenesHebelprodukt.buildFrom(e(Art.KO_CALL, 80.0, isin = "DE000BAY0018"), 100.0, 100.0, 0.3, jetzt).fehler)
        assertEquals(Fehler.KURS, EigenesHebelprodukt.buildFrom(e(Art.KO_CALL, 80.0), 0.0, 0.0, 0.3, jetzt).fehler)
        assertEquals(Fehler.BASISPREIS, EigenesHebelprodukt.buildFrom(e(Art.KO_CALL, 0.0), 100.0, 100.0, 0.3, jetzt).fehler)
    }

    @Test fun idDiffersPerIsin() {
        val a = EigenesHebelprodukt.buildFrom(e(Art.KO_CALL, 80.0), 100.0, 100.0, 0.3, jetzt).produkt!!
        val b = EigenesHebelprodukt.buildFrom(e(Art.KO_CALL, 80.0, isin = "US0378331005"), 100.0, 100.0, 0.3, jetzt).produkt!!
        assertTrue(a.id != b.id)
        assertTrue(Derivatives.isDerivativeId(a.id))
    }

    @Test fun deviationFromBuyPrice() {
        assertEquals(10.0, EigenesHebelprodukt.deviationPercent(1.1, 1.0)!!, 1e-9)
        assertNull(EigenesHebelprodukt.deviationPercent(1.1, 0.0))
    }

    @Test fun oldStatesLoadWithoutOwnIsin() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val alt = """{"id":"KO_LONG|X|1|0|1","underlying":"X","underlyingName":"X","kind":"KO_LONG","strike":1.0,"barrier":1.1,"ratio":1.0}"""
        val d = json.decodeFromString(Derivative.serializer(), alt)
        assertEquals("", d.eigeneIsin)
        assertEquals(Derivatives.isin(d.id), Derivatives.isinFor(d))
        // Round trip with set ISIN
        val neu = d.copy(eigeneIsin = isin)
        assertEquals(isin, json.decodeFromString(Derivative.serializer(), json.encodeToString(Derivative.serializer(), neu)).eigeneIsin)
    }

    @Test fun textsFitInBothLanguages() {
        assertEquals(EigenesHebel0912Texte.keyOf(true), EigenesHebel0912Texte.keyOf(false))
        for (de in listOf(true, false)) for (k in EigenesHebel0912Texte.keyOf(de)) {
            val t = EigenesHebel0912Texte.text(de, k, "x")!!
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('—') || t.contains('–') || t.contains("..."))
        }
        assertNotNull(Fehler.entries.map { EigenesHebel0912Texte.text(true, "f." + it.name) })
        Fehler.entries.forEach { assertNotNull(it.name, EigenesHebel0912Texte.text(false, "f." + it.name)) }
        Art.entries.forEach { assertNotNull(it.name, EigenesHebel0912Texte.text(true, "art." + it.name)) }
    }
}
