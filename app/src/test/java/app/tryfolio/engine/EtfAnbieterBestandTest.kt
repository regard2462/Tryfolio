package app.tryfolio.engine

import app.tryfolio.engine.EtfAnbieterBestand.Anbieter
import app.tryfolio.i18n.EtfAnbieterTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Bestandslisten der Anbieter und Zwillingstabelle: Leser an gekuerzten Proben der echten Antworten (iShares, SPDR, Invesco, Amundi),
// Einheiten der Gewichte (Prozent), Abweisung von Swap-Listen, Anleihelisten und Teillisten, Namen und Gattungen, Zwillinge, Texte.
class EtfAnbieterBestandTest {

    private fun bytes(name: String): ByteArray = javaClass.classLoader!!.getResourceAsStream("etfanbieter/$name")!!.readBytes()
    private fun text(name: String): String = bytes(name).decodeToString()

    // ------------------------------------------------------------ Anbieter erkennen

    @Test
    fun anbieterNachNameOderKatalog() {
        assertEquals(Anbieter.ISHARES, EtfAnbieterBestand.erkennen("iShares Core MSCI World UCITS ETF USD (Acc)"))
        assertEquals(Anbieter.SPDR, EtfAnbieterBestand.erkennen("SPDR MSCI World UCITS ETF"))
        assertEquals(Anbieter.SPDR, EtfAnbieterBestand.erkennen("State Street SPDR S&P 500 UCITS ETF"))
        assertEquals(Anbieter.INVESCO, EtfAnbieterBestand.erkennen("Invesco EQQQ NASDAQ-100 UCITS ETF"))
        assertEquals(Anbieter.AMUNDI, EtfAnbieterBestand.erkennen("Lyxor Core STOXX Europe 600"))
        assertEquals(Anbieter.AMUNDI, EtfAnbieterBestand.erkennen("", "Amundi"))
        assertNull(EtfAnbieterBestand.erkennen("Vanguard FTSE All-World UCITS ETF"))
        assertNull(EtfAnbieterBestand.erkennen("Xtrackers MSCI World UCITS ETF 1C", "Xtrackers"))
        assertNull(EtfAnbieterBestand.erkennen("JPMorgan Global Equity ETF"))
    }

    // ------------------------------------------------------------ iShares

    @Test
    fun isharesKarteLiestIsinZuKennung() {
        val k = EtfAnbieterBestand.isharesKarte(text("ishares_screener.json"))
        assertEquals(mapOf("DE0005933931" to "251464", "IE00BFG1TN78" to "296964"), k)
        assertTrue(EtfAnbieterBestand.isharesKarte("kein json").isEmpty())
    }

    @Test
    fun isharesAdressenJeSeite() {
        val uk = EtfAnbieterBestand.isharesAdresse("251882", EtfAnbieterBestand.ISHARES_UK)
        assertTrue(uk.contains("portfolioId=251882") && uk.contains("targetSite=ishares-uk") && uk.contains("component=holdings.all"))
        val de = EtfAnbieterBestand.isharesAdresse("251464", EtfAnbieterBestand.ISHARES_DE)
        assertTrue(de.contains("portfolioId=251464") && de.contains("targetSite=de-ishares-v2") && de.contains("locale=de_DE"))
        assertTrue(EtfAnbieterBestand.isharesKarteAdresse(EtfAnbieterBestand.ISHARES_UK).contains("siteName=ishares-uk"))
        assertTrue(EtfAnbieterBestand.isharesKarteAdresse(EtfAnbieterBestand.ISHARES_DE).contains("siteName=de-ishares-v2"))
    }

    @Test
    fun isharesListeInProzentOhneGeldzeile() {
        val b = EtfAnbieterBestand.isharesLesen(text("ishares_holdings_de.json"))!!
        assertEquals(Anbieter.ISHARES, b.anbieter)
        assertEquals("2026-11-27", b.stand)
        assertEquals(8, b.positionen.size)
        val erste = b.positionen.maxByOrNull { it.anteil }!!
        assertEquals("SAP", erste.name)
        assertEquals("DE0007164600", erste.isin)
        assertEquals(11.27232, erste.anteil, 1e-9)
        assertTrue(b.positionen.all { it.art == "EC" })
        val e = b.ergebnis()
        assertEquals(8, NportBestand.aktien(e).size)
        assertEquals(0.1127232, NportBestand.komponenten(e, emptyMap(), emptyMap()).maxOf { it.anteil }, 1e-9)
    }

    private fun isharesJson(klasse: String, namen: List<String>, isin: List<String>, anteil: List<Double>): String {
        fun l(v: List<String>) = v.joinToString(",", "[", "]") { "\"$it\"" }
        return "{\"fundName\":\"Test\",\"componentsByNameMap\":{\"holdings\":{\"containersByNameMap\":{\"all\":{\"dataPointsByNameMap\":{" +
            "\"asOfDate\":{\"value\":20261127},\"assetClass\":{\"value\":${l(namen.map { klasse })}}," +
            "\"issueName\":{\"value\":${l(namen)}},\"isin\":{\"value\":${l(isin)}}," +
            "\"holdingPercent\":{\"value\":${anteil.joinToString(",", "[", "]")}}}}}}}}"
    }

    @Test
    fun isharesAnlageklasseInJederSpracheUndSchwelle() {
        val n = listOf("AAA INC", "BBB INC", "CCC INC")
        val i = listOf("US0000000001", "US0000000019", "US0000000027")
        // Englische und deutsche Anlageklasse gelten gleich, Summe 60 Prozent genuegt
        assertNotNull(EtfAnbieterBestand.isharesLesen(isharesJson("Equity", n, i, listOf(30.0, 20.0, 10.0))))
        assertNotNull(EtfAnbieterBestand.isharesLesen(isharesJson("Aktien", n, i, listOf(30.0, 20.0, 10.0))))
        // Teilliste unter 50 Prozent: kein Bestand
        assertNull(EtfAnbieterBestand.isharesLesen(isharesJson("Equity", n, i, listOf(10.0, 5.0, 5.0))))
        // Anleihen: kein Bestand
        assertNull(EtfAnbieterBestand.isharesLesen(isharesJson("Fixed Income", n, i, listOf(30.0, 20.0, 10.0))))
        assertNull(EtfAnbieterBestand.isharesLesen("{}"))
        assertNull(EtfAnbieterBestand.isharesLesen("kein json"))
    }

    // ------------------------------------------------------------ SPDR

    @Test
    fun spdrKarteLiestIsinZuKuerzel() {
        val k = EtfAnbieterBestand.spdrKarte(text("spdr_finder.json"))
        assertEquals(mapOf("IE00BFY0GT14" to "sppw-gy", "IE00B6YX5D40" to "spyd-gy"), k)
        assertEquals("https://www.ssga.com/library-content/products/fund-data/etfs/emea/holdings-daily-emea-en-sppw-gy.xlsx", EtfAnbieterBestand.spdrAdresse("sppw-gy"))
    }

    @Test
    fun spdrExcelInProzentOhneGeldzeileUndHinweis() {
        val b = EtfAnbieterBestand.spdrLesen(bytes("spdr_holdings.xlsx"))!!
        assertEquals(Anbieter.SPDR, b.anbieter)
        assertEquals("2026-11-26", b.stand)
        assertTrue(b.fonds.contains("Dividend Aristocrats"))
        assertEquals(42, b.positionen.size)
        val erste = b.positionen.maxByOrNull { it.anteil }!!
        assertEquals("Verizon Communications Inc.", erste.name)
        assertEquals(2.897649, erste.anteil, 1e-9)
        assertTrue(b.positionen.all { EtfAnbieterBestand.istIsin(it.isin) })
        assertNull(EtfAnbieterBestand.spdrLesen(ByteArray(10)))
    }

    // ------------------------------------------------------------ Invesco

    @Test
    fun invescoListeInProzentMitBereinigtenNamen() {
        val b = EtfAnbieterBestand.invescoLesen(text("invesco_holdings.json"))!!
        assertEquals(Anbieter.INVESCO, b.anbieter)
        assertEquals("2026-11-26", b.stand)
        assertEquals(14, b.positionen.size)
        val erste = b.positionen.first()
        assertEquals("APPLE INC", erste.name)
        assertEquals(9.1581, erste.anteil, 1e-9)
        assertTrue(b.positionen.none { it.name.contains("USD") || it.name.endsWith("NPV") })
        val alphabet = b.positionen.filter { it.name == "ALPHABET INC" }
        assertEquals(setOf("Class A", "Class C"), alphabet.map { it.titel }.toSet())
        assertEquals(listOf("ALPHABET A", "ALPHABET C"), NportBestand.anzeigeNamen(alphabet.sortedBy { it.titel }))
        assertTrue(b.positionen.any { it.name == "SPACE EXPLORATION TECHN" && it.titel == "Class A" })
    }

    @Test
    fun invescoSwapFondsLiefernKeinenBestand() {
        assertTrue(EtfAnbieterBestand.invescoSynthetisch("IE00B3YCGJ38", "S&P 500 USD (Acc)"))
        assertTrue(EtfAnbieterBestand.invescoSynthetisch("IE0000000001", "Invesco Example UCITS ETF (Swap)"))
        assertTrue(EtfAnbieterBestand.invescoSynthetisch("IE0000000001", "Invesco Synthetic Example"))
        assertFalse(EtfAnbieterBestand.invescoSynthetisch("IE0032077012", "Invesco EQQQ NASDAQ-100 UCITS ETF"))
        // Liste mit Summe ueber 100 Prozent (Indexliste statt Fondsbestand): kein Bestand
        val zeilen = (1..20).joinToString(",") { """{"name":"FIRMA $it ORD","isin":"US00000000${"%02d".format(it)}","weight":6.0}""" }
        assertNull(EtfAnbieterBestand.invescoLesen("""{"effectiveDate":"2026-10-14","holdings":[$zeilen]}"""))
        val ok = (1..20).joinToString(",") { """{"name":"FIRMA $it ORD","isin":"US00000000${"%02d".format(it)}","weight":5.0}""" }
        assertNotNull(EtfAnbieterBestand.invescoLesen("""{"effectiveDate":"2026-10-14","holdings":[$ok,{"name":"X","isin":"","weight":0.5}]}"""))
    }

    // ------------------------------------------------------------ Amundi

    @Test
    fun amundiNurPhysischeFonds() {
        val swap = text("amundi_swap.json")
        assertNull(EtfAnbieterBestand.amundiLesen(swap))
        val physisch = swap.replace("Indirect (Unfunded swap)", "Direct (Physical)")
        val b = EtfAnbieterBestand.amundiLesen(physisch)!!
        assertEquals(Anbieter.AMUNDI, b.anbieter)
        assertEquals("2026-11-25", b.stand)
        assertEquals(14, b.positionen.size)
        val erste = b.positionen.maxByOrNull { it.anteil }!!
        assertEquals("ASML HOLDING NV", erste.name)
        assertEquals(8.424706345933425, erste.anteil, 1e-9)
        assertNull(EtfAnbieterBestand.amundiLesen(swap.replace("Indirect (Unfunded swap)", "")))
        assertNull(EtfAnbieterBestand.amundiLesen("{\"products\":[]}"))
    }

    @Test
    fun amundiMerkmalDerReplikation() {
        assertTrue(EtfAnbieterBestand.amundiPhysisch("Direct (Physical)"))
        assertFalse(EtfAnbieterBestand.amundiPhysisch("Indirect (Unfunded swap)"))
        assertFalse(EtfAnbieterBestand.amundiPhysisch("Indirect (Funded swap)"))
        assertFalse(EtfAnbieterBestand.amundiPhysisch(""))
        assertFalse(EtfAnbieterBestand.amundiPhysisch(null))
    }

    @Test
    fun amundiAnfrageIstGueltigesJsonMitIsin() {
        val a = EtfAnbieterBestand.amundiAnfrage("IE000BI8OT95")
        val o = kotlinx.serialization.json.Json.parseToJsonElement(a) as kotlinx.serialization.json.JsonObject
        assertEquals("[\"IE000BI8OT95\"]", o["productIds"].toString())
        assertTrue(a.contains("REPLICATION_METHODOLOGY") && a.contains("compositionFields"))
    }

    // ------------------------------------------------------------ Namen, Tage, Ablage

    @Test
    fun namenOhneNennwertUndMitGattung() {
        assertEquals("BROADCOM INC" to "", EtfAnbieterBestand.namenZerlegen("BROADCOM INC NPV"))
        assertEquals("ROCKET LAB CORP" to "", EtfAnbieterBestand.namenZerlegen("ROCKET LAB CORP USD NPV"))
        assertEquals("COREWEAVE INC" to "", EtfAnbieterBestand.namenZerlegen("COREWEAVE INC- USD 0.000100000"))
        assertEquals("ALPHABET INC" to "Class A", EtfAnbieterBestand.namenZerlegen("ALPHABET INC CL A"))
        assertEquals("META PLATFORMS INC" to "Class A", EtfAnbieterBestand.namenZerlegen("META PLATFORMS INC-CLASS A"))
        assertEquals("BERKSHIRE HATHAWAY INC" to "Class B", EtfAnbieterBestand.namenZerlegen("BERKSHIRE HATHAWAY INC CLASS B"))
        assertEquals("Nebius Group NV" to "", EtfAnbieterBestand.namenZerlegen("Nebius Group NV EUR0.01"))
        assertEquals("SIEMENS N AG" to "", EtfAnbieterBestand.namenZerlegen("SIEMENS N AG"))
    }

    @Test
    fun standTageInAllenFormen() {
        assertEquals("2026-11-27", EtfAnbieterBestand.standTag("20261127"))
        assertEquals("2026-11-27", EtfAnbieterBestand.standTag("2026-11-27"))
        assertEquals("2026-11-26", EtfAnbieterBestand.standTag("26-Nov-2026"))
        assertEquals("2026-09-30", EtfAnbieterBestand.standTag("30/Sept/2026"))
        assertEquals("", EtfAnbieterBestand.standTag("gestern"))
        assertEquals("", EtfAnbieterBestand.standTag(null))
    }

    @Test
    fun zuordnungInDerAblage() {
        val k = mapOf("IE00B4L5Y983" to "251882", "DE0005933931" to "251464")
        assertEquals(k, EtfAnbieterBestand.karteAusText(EtfAnbieterBestand.karteZuText(k)))
        assertTrue(EtfAnbieterBestand.karteAusText("Unsinn\nIE00B4L5Y983\t\n").isEmpty())
    }

    // ------------------------------------------------------------ Zwillinge

    @Test
    fun zwillingeNachIsin() {
        // Ticker XDEW, EWSP und SPEQ gehoeren zu RSP; EQWS ist kein Eintrag
        for (isin in listOf("IE00BLNMYC90", "IE000MLMNYS0", "IE00BNGJJT35")) {
            val z = EtfZwillinge.finde(isin, "X.DE")!!
            assertEquals("RSP", z.ticker)
            assertTrue(z.gleicherIndex)
        }
        assertTrue(EtfZwillinge.zeilen().none { it.second == "EQWS" })
        assertEquals("SCHE", EtfZwillinge.finde("IE00B3VVMM84", "VFEM.L")!!.ticker)
        assertTrue(EtfZwillinge.finde("IE00B3VVMM84", "VFEM.L")!!.gleicherIndex)
        // Nur als Naeherung: Korea, Vanguard-Weltindizes, Europa, Sektoren
        val aehnlich = mapOf(
            "IE00B0M63391" to "EWY", "IE00B3RBWM25" to "VT", "IE00BK5BQT80" to "VT", "IE00B1YZSC51" to "IEUR",
            "IE00B3WJKG14" to "XLK", "IE00B43HR379" to "XLV", "IE00B4JNQZ49" to "XLF", "IE00B42NKQ00" to "XLE",
        )
        for ((isin, us) in aehnlich) {
            val z = EtfZwillinge.finde(isin, "X.L")!!
            assertEquals(isin, us, z.ticker)
            assertFalse(isin, z.gleicherIndex)
        }
        assertEquals("IVV", EtfZwillinge.finde("IE00B5BMR087", "CSPX.L")!!.ticker)
        assertEquals("URTH", EtfZwillinge.finde("IE00B4L5Y983", "IWDA.AS")!!.ticker)
        assertNull(EtfZwillinge.finde("IE00B945VV12", "VEUR.L"))
    }

    @Test
    fun zwillingeNachKuerzelNurOhneIsinUndMitBoersenendung() {
        assertEquals("VT", EtfZwillinge.finde("", "VWCE.DE")!!.ticker)
        assertEquals("RSP", EtfZwillinge.finde("", "XDEW.DE")!!.ticker)
        assertEquals("EWY", EtfZwillinge.finde("", "ikor.L")!!.ticker)
        // Ohne Endung gilt das Kuerzel eines US-Fonds, kein Zwilling; mit fremder ISIN zaehlt das Kuerzel nicht
        assertNull(EtfZwillinge.finde("", "VT"))
        assertNull(EtfZwillinge.finde("IE00B945VV12", "VWCE.DE"))
    }

    @Test
    fun tabelleIstEindeutigUndGueltig() {
        val z = EtfZwillinge.zeilen()
        assertEquals(z.size, z.map { it.first }.toSet().size)
        assertTrue(z.all { EtfAnbieterBestand.istIsin(it.first) && it.second.matches(Regex("[A-Z]{2,5}")) })
    }

    // ------------------------------------------------------------ Texte

    @Test
    fun texteInBeidenSprachen() {
        assertEquals(EtfAnbieterTexte.schluessel(true), EtfAnbieterTexte.schluessel(false))
        assertEquals("Näherung über VT (ähnlicher Index)", EtfAnbieterTexte.text(true, "hm.naeherung", "VT", EtfAnbieterTexte.text(true, "hm.indexAehnlich")))
        assertEquals("Approximation via RSP (same index)", EtfAnbieterTexte.text(false, "hm.naeherung", "RSP", EtfAnbieterTexte.text(false, "hm.indexGleich")))
        assertEquals("Bestand laut iShares, Stand 27.11.2026", EtfAnbieterTexte.text(true, "hm.standAnbieter", "iShares", "27.11.2026"))
        assertFalse(EtfAnbieterTexte.schluessel(true).any { EtfAnbieterTexte.text(true, it, "a", "b", "c").contains('{') })
    }
}
