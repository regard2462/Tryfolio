package app.tryfolio.engine

import app.tryfolio.i18n.Isin0712Texte
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [07.12. 0.88] ISIN of the catalog stocks as a data package (assets/katalog-isin.csv), check digit, choice among several Wikidata statements.
class Fassung0712IsinTest {

    @After fun navigateBack() { IsinKatalog.setTo(null) }

    private fun assets(): File = listOf("src/main/assets", "../app/src/main/assets").map { File(it) }.first { it.isDirectory }

    @Test fun textKeysEqualInBothLanguages() {
        assertEquals(Isin0712Texte.keyOf(true), Isin0712Texte.keyOf(false))
        for (k in Isin0712Texte.keyOf(true)) assertTrue(k, Isin0712Texte.text(true, k, "x").isNotBlank() && Isin0712Texte.text(false, k, "x").isNotBlank())
    }

    @Test fun checkDigitSamples() {
        // Apple, SAP, Umicore (new ISIN), Nestle, Toyota, DroneShield
        for (i in listOf("US0378331005", "DE0007164600", "BE0974320526", "CH0038863350", "JP3633400001", "AU000000DRO2")) assertTrue(i, Wertsuche.isCheckDigitValid(i))
        for (i in listOf("US0378331006", "DE0007164601", "BE0974320527", "CH003886335", "us0378331005", "")) assertFalse(i, Wertsuche.isCheckDigitValid(i))
    }

    @Test fun parsingRejectsWrongCheckDigit() {
        val b = IsinKatalog.readFrom("# Kopf\nAAPL,US0378331005\nXXX,US0378331006\nSAP.DE, de0007164600 \nkaputt\n")
        assertEquals(setOf("AAPL", "SAP.DE"), b.nachKuerzel.keys)
        assertEquals("DE0007164600", b.nachKuerzel["SAP.DE"])
        assertEquals("AAPL", b.nachIsin["US0378331005"])
    }

    @Test fun forAndSymbolForReadHoldings() {
        IsinKatalog.setTo(IsinKatalog.readFrom("AAPL,US0378331005\n"))
        assertEquals("US0378331005", IsinKatalog.forItem("AAPL"))
        assertEquals("", IsinKatalog.forItem("MSFT"))
        assertEquals("AAPL", IsinKatalog.symbolForExchange(" us0378331005 "))
        assertNull(IsinKatalog.symbolForExchange("US5949181045"))
    }

    @Test fun wknOnlyFromGermanIsin() {
        assertEquals("716460", IsinKatalog.wkn("DE0007164600"))
        assertEquals("BASF11", IsinKatalog.wkn("DE000BASF111"))
        assertNull(IsinKatalog.wkn("US0378331005"))
        assertNull(IsinKatalog.wkn("DE0007164601"))
    }

    @Test fun choiceAmongSeveralStatements() {
        fun a(i: String, rang: Int = 1, ende: Boolean = false) = IsinKatalog.Aussage(i, rang, ende)
        // Deprecated, ended and wrong check digits are dropped
        assertEquals("BE0974320526", IsinKatalog.choiceOf(listOf(a("BE0003884047", 0), a("BE0003884047", 1, true), a("BE0974320527"), a("BE0974320526"))))
        // Preferred rank before normal
        assertEquals("BE0003884047", IsinKatalog.choiceOf(listOf(a("BE0974320526"), a("BE0003884047", 2))))
        // The searched ISIN takes precedence
        assertEquals("BE0003884047", IsinKatalog.choiceOf(listOf(a("BE0974320526"), a("BE0003884047")), gesucht = "be0003884047"))
        // Nestle: country of the exchange (.SW gives CH) puts the Swiss ISIN before the ADR ISIN
        val nestle = listOf(a("US6410694060"), a("CH0038863350"))
        assertEquals("CH0038863350", IsinKatalog.choiceOf(nestle, land = IsinKatalog.exchangeCountry("NESN.SW")))
        assertEquals(listOf("CH0038863350", "US6410694060"), IsinKatalog.candidatesFor(nestle, land = "CH"))
        assertEquals("", IsinKatalog.choiceOf(listOf(a("XX0000000000"))))
    }

    @Test fun exchangeCountryAndGleifResponse() {
        assertEquals("BE", IsinKatalog.exchangeCountry("UMI.BR"))
        assertEquals("JP", IsinKatalog.exchangeCountry("7203.T"))
        assertEquals("", IsinKatalog.exchangeCountry("AAPL"))
        assertEquals(1, IsinKatalog.gleifHitCount("""{"meta":{"pagination":{"currentPage":1,"total":1,"lastPage":1}}}"""))
        assertEquals(0, IsinKatalog.gleifHitCount("""{"meta":{"pagination":{"currentPage":1,"from":null,"total":0}}}"""))
        assertNull(IsinKatalog.gleifHitCount("<html>"))
    }

    // The shipped data package: every ISIN has a correct check digit, every ticker is in the catalog, the ISIN country
    // matches the country of domicile (field c) or is a domicile prefix with holding country, the samples are correct.
    @Test fun dataPackIsConsistent() {
        val text = File(assets(), IsinKatalog.DATEI).readText(Charsets.UTF_8)
        val b = IsinKatalog.readFrom(text)
        val zeilen = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals("Zeilen mit falscher Pruefziffer oder Form", zeilen.size, b.nachKuerzel.size)
        val katalog = kotlinx.serialization.json.Json.parseToJsonElement(File(assets(), "katalog.json").readText(Charsets.UTF_8)) as kotlinx.serialization.json.JsonObject
        val aktien = (katalog["aktien"] as kotlinx.serialization.json.JsonArray).map { it as kotlinx.serialization.json.JsonObject }
        val land = aktien.associate { (it["s"] as kotlinx.serialization.json.JsonPrimitive).content to ((it["c"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "") }
        val ipos = ((katalog["ipos"] as kotlinx.serialization.json.JsonObject)["abgeschlossen"] as kotlinx.serialization.json.JsonArray).map { (it as kotlinx.serialization.json.JsonObject)["s"]!!.toString().trim('"') }
        for ((k, isin) in b.nachKuerzel) {
            assertTrue("Kuerzel nicht im Katalog: $k", k in land || k in ipos)
            val c = land[k].orEmpty()
            if (c.isNotEmpty() && isin.take(2) != c) assertTrue("ISIN-Land $isin passt nicht zu $c bei $k", isin.take(2) in setOf("KY", "BM", "VG", "JE", "GG", "IM", "GI", "CW", "LR", "AN", "MH", "LU", "IE", "NL", "GB", "CH", "US", "CA"))
        }
        assertEquals("US0378331005", b.nachKuerzel["AAPL"])
        assertEquals("DE0007164600", b.nachKuerzel["SAP.DE"])
        assertEquals("CH0038863350", b.nachKuerzel["NESN.SW"])
        assertEquals("JP3633400001", b.nachKuerzel["7203.T"])
        assertTrue("mindestens die Haelfte der Aktien hat eine ISIN", b.nachKuerzel.size * 2 > aktien.size)
        assertNotNull(b.nachIsin["US0378331005"])
    }
}
