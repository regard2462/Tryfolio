package app.tryfolio.engine

import app.tryfolio.engine.Laender083.Gruppe
import app.tryfolio.engine.Laender083.Kennzahl
import app.tryfolio.i18n.Laender083Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Weltbank-Zeilen im Laenderblatt (0.83): Parser und Auswahl gegen echte, gekuerzte Antworten der Weltbank-API
// (Abruf vom 24.11.2026 mit denselben Parametern wie die App, mrnev=1; src/test/resources/laender083). Die Zahlen der
// Stichprobe stammen aus der API und stimmen mit dem WDI-Download vom 23.11.2026 ueberein.
class Fassung083LaenderWeltbankTest {

    private val jetzt = 1_795_000_000_000L
    private val jetztJahr = 2026

    private fun fixture(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/laender083/$name.json")) { "Fixture fehlt: $name" }.readBytes().toString(Charsets.UTF_8)

    private fun reihe(kennung: String): Weltbank.Reihe = checkNotNull(Weltbank.lesen(kennung, fixture(kennung), jetzt)) { kennung }

    private val alle: Map<String, Weltbank.Reihe?> by lazy { Kennzahl.entries.associate { it.kennung to reihe(it.kennung) } }

    private fun wert(kennung: String, a3: String): Weltbank.Wert = checkNotNull(reihe(kennung).werte[a3]) { "$kennung $a3" }

    private fun prueft(kennung: String, a3: String, jahr: Int, erwartet: Double) {
        val w = wert(kennung, a3)
        assertEquals("$kennung $a3 Jahr", jahr, w.jahr)
        assertEquals("$kennung $a3 Wert", erwartet, w.wert, Math.abs(erwartet) * 1e-9)
    }

    @Test
    fun boersenwertInDollarFuerFuenfLaender() {
        val k = "CM.MKT.LCAP.CD"
        prueft(k, "USA", 2025, 68937866210000.0)
        prueft(k, "DEU", 2025, 2898631590000.0)
        prueft(k, "CHN", 2025, 15508858500000.0)
        prueft(k, "BRA", 2025, 871436530000.0)
        prueft(k, "ZAF", 2025, 1397929390000.0)
    }

    @Test
    fun fauleKrediteMitVerschiedenenJahren() {
        val k = "FB.AST.NPER.ZS"
        prueft(k, "USA", 2025, 0.960307384017485)
        prueft(k, "DEU", 2025, 1.89057945686605)
        // China und Suedafrika liefern 2024, die Weltbank fuehrt je Land das juengste Jahr
        prueft(k, "CHN", 2024, 1.50455245481593)
        prueft(k, "BRA", 2025, 3.87755027454783)
        prueft(k, "ZAF", 2024, 4.53555112448807)
    }

    @Test
    fun sparquoteFuerFuenfLaender() {
        val k = "NY.GNS.ICTR.ZS"
        prueft(k, "USA", 2024, 16.5919955049511)
        prueft(k, "DEU", 2025, 26.3281394613557)
        prueft(k, "CHN", 2024, 42.7150109198495)
        prueft(k, "BRA", 2025, 14.4155934935691)
        prueft(k, "ZAF", 2025, 12.9070529373513)
    }

    @Test
    fun negativerWertBleibtNegativ() {
        prueft("BX.PEF.TOTL.CD.WD", "DEU", 2025, -18321548527.2421)
        prueft("BX.PEF.TOTL.CD.WD", "BRA", 2025, -4950741337.67)
        prueft("BX.PEF.TOTL.CD.WD", "USA", 2025, 748760000000.0)
    }

    @Test
    fun landOhneWertBekommtKeineZeile() {
        // USA und Deutschland melden keine Auslandsschulden (die Weltbank fuehrt die Reihe nur fuer Laender mit niedrigem und mittlerem Einkommen)
        for (a3 in listOf("USA", "DEU")) {
            val z = Laender083.zeilen(Gruppe.SCHULDEN, a3, alle, jetztJahr).map { it.kennzahl }
            assertEquals(listOf(Kennzahl.FAULE_KREDITE, Kennzahl.BANKEIGENKAPITAL, Kennzahl.PRIVATKREDITE), z)
        }
        val za = Laender083.zeilen(Gruppe.SCHULDEN, "ZAF", alle, jetztJahr).map { it.kennzahl }
        assertEquals(Kennzahl.entries.filter { it.gruppe == Gruppe.SCHULDEN }, za)
        // Land, das in keiner Reihe vorkommt
        assertTrue(Laender083.zeilen(Gruppe.STRUKTUR, "XXX", alle, jetztJahr).isEmpty())
        // Reihe fehlt ganz (Abruf gescheitert)
        assertTrue(Laender083.zeilen(Gruppe.STRUKTUR, "USA", mapOf("CM.MKT.LCAP.CD" to null), jetztJahr).isEmpty())
        assertTrue(Laender083.zeilen(Gruppe.STRUKTUR, "USA", emptyMap(), jetztJahr).isEmpty())
    }

    @Test
    fun zusammenfassungenWieEuroraumErscheinenNie() {
        val lcap = reihe("CM.MKT.LCAP.CD")
        // Der Parser behaelt die Zusammenfassung (Euroraum mit Jahr 2018, Welt), die Zeilen lassen sie weg
        assertNotNull(lcap.werte["EMU"])
        assertEquals(2018, lcap.werte.getValue("EMU").jahr)
        assertNotNull(lcap.werte["WLD"])
        for (a3 in listOf("EMU", "WLD", "EUU", "OED", "HIC")) {
            assertTrue(a3, Laender083.zeilen(Gruppe.STRUKTUR, a3, alle, 2019).isEmpty())
            assertTrue(a3, Laender083.zeilen(Gruppe.SCHULDEN, a3, alle, 2019).isEmpty())
        }
        // Echte Laender stehen nicht in der Liste der Zusammenfassungen
        for (a3 in listOf("USA", "DEU", "CHN", "BRA", "ZAF", "HKG", "XKX", "TWN", "PSE", "ERI", "CAF", "CHI")) assertFalse(a3, a3 in Laender083.AGGREGATE)
    }

    @Test
    fun alteJahreFallenWeg() {
        // echte Antworten: Zentralafrikanische Republik Sparquote 1994, Eritrea Schuldendienst 2000, Afghanistan Aktienzufluss 1989
        assertEquals(1994, wert("NY.GNS.ICTR.ZS", "CAF").jahr)
        assertEquals(2000, wert("DT.TDS.DECT.EX.ZS", "ERI").jahr)
        assertEquals(1989, wert("BX.PEF.TOTL.CD.WD", "AFG").jahr)
        assertTrue(Laender083.zeilen(Gruppe.STRUKTUR, "CAF", alle, jetztJahr).none { it.kennzahl == Kennzahl.SPARQUOTE })
        assertTrue(Laender083.zeilen(Gruppe.SCHULDEN, "ERI", alle, jetztJahr).none { it.kennzahl == Kennzahl.AUSLANDSSCHULDENDIENST })
        assertTrue(Laender083.zeilen(Gruppe.STRUKTUR, "AFG", alle, jetztJahr).none { it.kennzahl == Kennzahl.AKTIENZUFLUSS })
        // Grenze: zehn Jahre alt bleibt, elf Jahre fallen weg
        fun mit(jahr: Int) = mapOf("NE.TRD.GNFS.ZS" to Weltbank.Reihe("NE.TRD.GNFS.ZS", jetzt, mapOf("AAA" to Weltbank.Wert(jahr, 55.0))))
        assertEquals(1, Laender083.zeilen(Gruppe.STRUKTUR, "AAA", mit(2016), jetztJahr).size)
        assertEquals(0, Laender083.zeilen(Gruppe.STRUKTUR, "AAA", mit(2015), jetztJahr).size)
    }

    @Test
    fun wertNullUndKeineZahlWerdenUebersprungen() {
        // Echte Antwort ohne mrnev (drei Jahre je Land): Deutschland und die USA liefern null, Suedafrika Werte
        val r = checkNotNull(Weltbank.lesen("DT.DOD.DECT.CD", fixture("DT.DOD.DECT.CD.mehrjahre"), jetzt))
        assertNull(r.werte["DEU"])
        assertNull(r.werte["USA"])
        assertEquals(2025, r.werte.getValue("ZAF").jahr)
        assertEquals(206342569071.8, r.werte.getValue("ZAF").wert, 1.0)
        // Nicht endliche Werte erreichen keine Zeile
        val nan = mapOf("NE.GDI.TOTL.ZS" to Weltbank.Reihe("NE.GDI.TOTL.ZS", jetzt, mapOf("AAA" to Weltbank.Wert(2025, Double.NaN))))
        assertTrue(Laender083.zeilen(Gruppe.STRUKTUR, "AAA", nan, jetztJahr).isEmpty())
        // Null als Zahl ist ein Wert (Handelsvolumen 0 gibt es, null als fehlender Wert nicht)
        val nullWert = mapOf("NE.GDI.TOTL.ZS" to Weltbank.Reihe("NE.GDI.TOTL.ZS", jetzt, mapOf("AAA" to Weltbank.Wert(2025, 0.0))))
        assertEquals(1, Laender083.zeilen(Gruppe.STRUKTUR, "AAA", nullWert, jetztJahr).size)
    }

    @Test
    fun zeilenInFesterReihenfolgeMitJahr() {
        val z = Laender083.zeilen(Gruppe.STRUKTUR, "DEU", alle, jetztJahr)
        assertEquals(Kennzahl.entries.filter { it.gruppe == Gruppe.STRUKTUR }, z.map { it.kennzahl })
        assertTrue(z.all { it.jahr in 2020..2025 })
        assertEquals(78.5128112199127, z.first { it.kennzahl == Kennzahl.HANDELSOFFENHEIT }.wert, 1e-9)
    }

    @Test
    fun keineDopplungMitVorhandenenKennzahlenUndAbrufzahl() {
        // Boersenwert zum BIP und Direktinvestitionen gibt es schon und kommen nicht noch einmal
        val vorhanden = LaenderMarkt.Kennzahl.entries.mapNotNull { it.weltbank }.toSet()
        for (k in Kennzahl.entries) assertFalse(k.kennung, k.kennung in vorhanden)
        assertEquals(11, Kennzahl.entries.size)
        // Je Abschnitt hoechstens sechs Abrufe, geladen erst, wenn der Abschnitt im Blatt erscheint
        assertEquals(6, Laender083.kennungen(Gruppe.STRUKTUR).size)
        assertEquals(5, Laender083.kennungen(Gruppe.SCHULDEN).size)
        assertEquals(Laender083.kennungen(Gruppe.STRUKTUR).size + Laender083.kennungen(Gruppe.SCHULDEN).size, Kennzahl.entries.map { it.kennung }.toSet().size)
    }

    @Test
    fun dollarBetraegeBleibenInDollar() {
        fun kompakt(v: Double) = if (v >= 1e12) String.format(java.util.Locale.US, "%.2f tn", v / 1e12) else String.format(java.util.Locale.US, "%.2f bn", v / 1e9)
        assertEquals("68.94 tn \$", Laender083.dollarText(68937866210000.0, true, ::kompakt))
        assertEquals("\$68.94 tn", Laender083.dollarText(68937866210000.0, false, ::kompakt))
        assertEquals("−18.32 bn \$", Laender083.dollarText(-18321548527.2421, true, ::kompakt))
        assertEquals("−\$18.32 bn", Laender083.dollarText(-18321548527.2421, false, ::kompakt))
        assertEquals("0.00 bn \$", Laender083.dollarText(-1.0, true, ::kompakt))
    }

    @Test
    fun jedeKennzahlHatTextInBeidenSprachen() {
        for (k in Kennzahl.entries) {
            for (deutsch in listOf(true, false)) {
                assertTrue("${k.name} lb $deutsch", Laender083Texte.text(deutsch, "lb." + k.name).isNotBlank())
                assertTrue("${k.name} info $deutsch", Laender083Texte.text(deutsch, "info." + k.name).isNotBlank())
            }
        }
        assertEquals(Laender083Texte.schluessel(true), Laender083Texte.schluessel(false))
        assertTrue(Laender083Texte.text(true, "sipri.hinweis").contains("SIPRI Military Expenditure Database"))
        assertTrue(Laender083Texte.text(false, "sipri.hinweis").contains("SIPRI Military Expenditure Database"))
        assertEquals("SIPRI Military Expenditure Database", Laender083Texte.text(true, "sipri.quelle"))
    }
}
