package app.tryfolio.engine

import app.tryfolio.i18n.Verflechtung083Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// customers and suppliers according to 10-K (SAMPOQ): parser, edges from the view of the reporting company and backwards, counterparty without
// ticker, duplicate names, several reports of one company, empty file, names with special characters, link to the filing, merging
// of the same connection, built-in file.
class Fassung083LieferkettenTest {

    private val text = """
        {"schema":1,"stand":"2026-10-31","zeilen":[
        ["1","AAA","Alpha Inc","2025-03-01","0000000001-25-000001",[["c","Beta Corp","BETA"],["c","Gamma Ltd"],["s","Delta Foreign","2317"],["s","Ada’s Naturals & Söhne «Ü»"],["c","Customer A (13% of 2025 net sales)"]]],
        ["1","AAA","Alpha Inc","2024-03-01","0000000001-24-000001",[["c","Alter Kunde"]]],
        ["0000000002","BETA","BETA CORP","2026-02-25","0000000002-26-000002",[["s","Alpha Inc","AAA"],["c","Customer A (20% of revenue)"],["c","Gamma Ltd"]]],
        ["3","","NO TICKER CO","2026-01-10","0000000003-26-000003",[["c","Beta Corp","BETA"],["s","Beta Corp","BETA"],["s","Gamma Ltd"]]],
        ["4","WMT","Walmart Inc.","2026-03-20","0000000004-26-000004",[["s","Customer A"]]],
        ["abc","X","BAD CIK","2026-01-01","0000000005-26-000005",[["c","Nobody"]]],
        ["6","X","BAD DATE","31.12.2025","0000000006-26-000006",[["c","Nobody"]]],
        ["7","X","BAD ADSH","2026-01-01","kein-adsh",[["c","Nobody"]]],
        ["8","X","","2026-01-01","0000000008-26-000008",[["c","Nobody"]]],
        ["9","X","EMPTY","2026-01-01","0000000009-26-000009",[]],
        ["10","X","BAD TYPE","2026-01-01","0000000010-26-000010",[["x","Nobody"],["c",""],["c"]]],
        "kein Array"
        ]}
    """.trimIndent()

    private val daten = Lieferketten.lesen(text)!!
    private val katalog = mapOf("AAA" to "Alpha Inc.", "BETA" to "Beta Corporation", "WMT" to "Walmart")
    private val alpha = Netz.Knoten("AAA", Netz.Typ.FIRMA, "Alpha Inc.", symbole = listOf("AAA"))
    private val beta = Netz.Knoten("BETA", Netz.Typ.FIRMA, "Beta Corporation", symbole = listOf("BETA"))
    private val ohneDaten = Netz.Knoten("ZZZ", Netz.Typ.FIRMA, "Zett", symbole = listOf("ZZZ"))
    private fun graph(vararg k: Netz.Knoten) = Netz.Graph(k.associateBy { it.id }, emptyList())

    private fun Netz.Graph.mitZusatz(z: app.tryfolio.market.NetzAuto.Zusatz) = mit(z.knoten, z.kanten)

    // ------------------------------------------------------------ Parser

    @Test fun parserNimmtNurGanzeZeilenUndDieJuengsteEinreichung() {
        assertEquals("2026-10-31", daten.stand)
        // AAA (two filings, the latest applies), BETA, NO TICKER CO, WMT
        assertEquals(setOf("1", "2", "3", "4"), daten.berichte.map { it.cik }.toSet())
        val a = daten.nachCik.getValue("1")
        assertEquals("0000000001-25-000001", a.adsh)
        assertEquals("2025-03-01", a.datum)
        assertEquals("AAA", a.ticker)
        // the old customer of the older filing is missing
        assertTrue(a.beziehungen.none { it.name == "Alter Kunde" })
        // leading zeros of the CIK are dropped
        assertNotNull(daten.nachCik["2"])
        assertEquals(5, a.beziehungen.size)
    }

    @Test fun parserBehaeltNamenMitSonderzeichenUnveraendert() {
        val n = daten.nachCik.getValue("1").beziehungen.map { it.name }
        assertTrue(n.contains("Ada’s Naturals & Söhne «Ü»"))
        assertTrue(n.contains("Customer A (13% of 2025 net sales)"))
    }

    @Test fun leereOderKaputteDateiGibtNull() {
        assertNull(Lieferketten.lesen(""))
        assertNull(Lieferketten.lesen("kein json"))
        assertNull(Lieferketten.lesen("[]"))
        assertNull(Lieferketten.lesen("""{"schema":1,"stand":"2026-10-31","zeilen":[]}"""))
        assertNull(Lieferketten.lesen("""{"schema":1,"stand":"2026-10-31"}"""))
        assertNull(Lieferketten.lesen("""{"zeilen":[["1","A","B","2026-01-01","0000000001-26-000001",[]]]}"""))
    }

    @Test fun leereDatenGebenKeineKanten() {
        val z = Lieferketten.zusatz(alpha, daten, graph(), emptyMap())
        // without catalog no company with a page, the names still remain nodes
        assertTrue(z.kanten.isNotEmpty())
        val z2 = Lieferketten.zusatz(ohneDaten, daten, graph(), katalog)
        assertTrue(z2.leer)
        assertTrue(z2.knoten.isEmpty())
        // no company: no edges
        val person = Netz.Knoten("p", Netz.Typ.PERSON, "Person", symbole = listOf("AAA"))
        assertTrue(Lieferketten.zusatz(person, daten, graph(), katalog).leer)
    }

    // ------------------------------------------------------------ own mention

    @Test fun eigeneNennungKundeVonDerFirmaZurGegenseite() {
        val z = Lieferketten.zusatz(alpha, daten, graph(alpha), katalog)
        val zuBeta = z.kanten.single { it.von == "AAA" && it.nach == "BETA" }
        assertEquals(Netz.Art.LIEFERT, zuBeta.art)
        assertEquals(Netz.Guete.C, zuBeta.guete)
        assertEquals(Netz.Herkunft.GEMELDET, zuBeta.herkunft)
        // Beta also names Alpha (newer report): both reports are on the same edge
        assertEquals("2026-02-25", zuBeta.stand)
        assertEquals(1, zuBeta.weitere.size)
        assertEquals("10k:AAA:BETA", zuBeta.id)
        assertNull(zuBeta.umfang)
        // customer: the company supplies (from), the buyer is the counterparty
        assertEquals("BETA", zuBeta.abnehmer)
        assertEquals("AAA", zuBeta.lieferant)
        // supplier: the counterparty supplies the company
        val vonDelta = z.kanten.single { it.nach == "AAA" && it.von.startsWith("name:delta") }
        assertEquals("AAA", vonDelta.abnehmer)
    }

    @Test fun linkZeigtAufDieEinreichungDerMeldendenFirma() {
        val z = Lieferketten.zusatz(alpha, daten, graph(alpha), katalog)
        val k = z.kanten.single { it.von == "AAA" && it.nach == "BETA" }
        assertEquals("https://www.sec.gov/Archives/edgar/data/1/000000000125000001/0000000001-25-000001-index.htm", k.quelle.url)
        assertEquals("https://www.sec.gov/Archives/edgar/data/2/000000000226000002/0000000002-26-000002-index.htm", k.weitere.single().url)
        assertTrue(k.quelle.primaer)
        assertTrue(k.quelle.name.contains("Alpha Inc."))
        assertTrue(k.quelle.name.contains("2025"))
        assertEquals(
            "https://www.sec.gov/Archives/edgar/data/320193/000032019325000079/0000320193-25-000079-index.htm",
            Lieferketten.adresse("0000320193", "0000320193-25-000079"),
        )
        assertTrue(Netz.einzeldokument(k.quelle.url))
    }

    @Test fun gegenseiteOhneTickerHatNurDenNamenUndKeineSeite() {
        val z = Lieferketten.zusatz(alpha, daten, graph(alpha), katalog)
        val gamma = z.knoten.single { it.name == "Gamma Ltd" }
        assertEquals(Netz.Typ.FIRMA, gamma.typ)
        assertTrue(gamma.symbole.isEmpty())
        assertNull(gamma.symbol)
        assertTrue(gamma.id.startsWith("name:"))
        // ticker the app does not know ("2317"): also only the name
        val fremd = z.knoten.single { it.name == "Delta Foreign" }
        assertNull(fremd.symbol)
        // ticker from the catalog: company with page
        val b = z.knoten.single { it.id == "BETA" }
        assertEquals("BETA", b.symbol)
        assertEquals("Beta Corporation", b.name)
    }

    @Test fun bekannteFirmaAusDemNetzWirdWiederverwendet() {
        val z = Lieferketten.zusatz(alpha, daten, graph(alpha, beta), katalog)
        assertTrue(z.knoten.none { it.id == "BETA" })
        assertTrue(z.kanten.any { it.von == "AAA" && it.nach == "BETA" })
    }

    @Test fun namenMitSonderzeichenBleibenImKnotenErhalten() {
        val z = Lieferketten.zusatz(alpha, daten, graph(alpha), katalog)
        val k = z.knoten.single { it.name == "Ada’s Naturals & Söhne «Ü»" }
        assertTrue(k.id.startsWith("name:"))
        assertTrue(z.kanten.any { it.von == k.id && it.nach == "AAA" })
    }

    // ------------------------------------------------------------ duplicate names

    @Test fun gleicherNameOhneTickerVonZweiFirmenIstEinKnoten() {
        val g = graph(alpha, beta)
        val a = Lieferketten.zusatz(alpha, daten, g, katalog)
        val b = Lieferketten.zusatz(beta, daten, g, katalog)
        val gammaA = a.knoten.single { it.name == "Gamma Ltd" }
        val gammaB = b.knoten.single { it.name == "Gamma Ltd" }
        assertEquals(gammaA.id, gammaB.id)
    }

    @Test fun namenlosesProFirmaAlsSammelknoten() {
        // "Customer A" never means the same company for two firms
        val a = Lieferketten.zusatz(alpha, daten, graph(alpha), katalog)
        val b = Lieferketten.zusatz(beta, daten, graph(beta), katalog)
        val ka = a.knoten.single { it.name.startsWith("Customer A") }
        val kb = b.knoten.single { it.name.startsWith("Customer A") }
        assertEquals(Netz.Typ.SAMMEL, ka.typ)
        assertEquals(Netz.Typ.SAMMEL, kb.typ)
        assertTrue(ka.id != kb.id)
        assertTrue(Lieferketten.anonym("Unnamed Supplier 1 (56% of 2025 purchases)"))
        assertTrue(Lieferketten.anonym("Suppliers in China"))
        assertFalse(Lieferketten.anonym("Walmart Inc."))
    }

    @Test fun gleicheVerbindungDesselbenBerichtsWirdNichtDoppeltGezaehlt() {
        val z = Lieferketten.zusatz(alpha, daten, graph(alpha), katalog)
        assertEquals(z.kanten.size, z.kanten.map { it.id }.toSet().size)
        assertEquals(z.kanten.size, z.kanten.map { it.paar() }.toSet().size)
    }

    // ------------------------------------------------------------ backwards and merging

    @Test fun andereFirmenNennenDieseAlsKundeOderLieferant() {
        // NO TICKER CO names Beta as customer and as supplier, Alpha names Beta as customer
        val z = Lieferketten.zusatz(beta, daten, graph(beta), katalog)
        val vonOhneTicker = z.kanten.filter { it.von == "cik:3" || it.nach == "cik:3" }
        assertEquals(2, vonOhneTicker.size)
        // customer: NO TICKER CO supplies Beta
        assertTrue(vonOhneTicker.any { it.von == "cik:3" && it.nach == "BETA" })
        // supplier: Beta supplies NO TICKER CO
        assertTrue(vonOhneTicker.any { it.von == "BETA" && it.nach == "cik:3" })
        // link to the filing of the reporting company, not of the company of the page
        val k = vonOhneTicker.first { it.von == "cik:3" }
        assertEquals("https://www.sec.gov/Archives/edgar/data/3/000000000326000003/0000000003-26-000003-index.htm", k.quelle.url)
        // name of the reporting company readable instead of capital letters
        val melder = z.knoten.single { it.id == "cik:3" }
        assertEquals(Netz.Typ.FIRMA, melder.typ)
        assertNull(melder.symbol)
        assertEquals("3", melder.cik)
    }

    @Test fun meldendeFirmaMitKatalogTickerWirdFirmaMitSeite() {
        // Alpha (AAA) names Beta as customer: on Beta's page Alpha is a supplier with a page
        val z = Lieferketten.zusatz(beta, daten, graph(beta), katalog)
        val a = z.knoten.single { it.id == "AAA" }
        assertEquals("AAA", a.symbol)
        assertEquals("Alpha Inc.", a.name)
        assertTrue(z.kanten.any { it.von == "AAA" && it.nach == "BETA" })
    }

    @Test fun dieselbeVerbindungVonBeidenSeitenWirdZusammengelegt() {
        // Alpha: customer Beta. Beta: supplier Alpha. same direction, one edge with two sources
        val z = Lieferketten.zusatz(beta, daten, graph(beta), katalog)
        val kanten = z.kanten.filter { it.von == "AAA" && it.nach == "BETA" }
        assertEquals(1, kanten.size)
        val k = kanten.single()
        assertEquals(1, k.weitere.size)
        assertEquals(setOf("1", "2"), (listOf(k.quelle) + k.weitere).map { it.url.substringAfter("data/").substringBefore('/') }.toSet())
        // status: the newer report
        assertEquals("2026-02-25", k.stand)
        // both notes are shown
        assertTrue(k.hinweis!!.contains("Alpha Inc.") && k.hinweis!!.contains("Beta Corporation"))
        assertEquals(1, z.kanten.count { it.paar() == Triple("AAA", "BETA", Netz.Art.LIEFERT) })
    }

    @Test fun seitenfirmaNenntSichNichtSelbst() {
        val selbst = Lieferketten.lesen(
            """{"zeilen":[["1","AAA","Alpha","2026-01-01","0000000001-26-000001",[["c","Alpha","AAA"],["c","Eigene Tochter"]]]]}""",
        )!!
        val z = Lieferketten.zusatz(alpha, selbst, graph(alpha), katalog)
        assertEquals(1, z.kanten.size)
        assertTrue(z.kanten.none { it.von == it.nach })
    }

    @Test fun mehrereBerichteEinerFirmaNurDerJuengste() {
        // the file has two reports of CIK 1: only the one of 2025 applies
        val k = Lieferketten.zusatz(alpha, daten, graph(alpha), katalog)
        assertTrue(k.knoten.none { it.name == "Alter Kunde" })
        // the filing of 2024 does not appear in any link
        assertTrue(k.kanten.none { e -> (listOf(e.quelle) + e.weitere).any { it.url.contains("000000000124000001") } })
        assertTrue(k.kanten.any { it.quelle.url.contains("000000000125000001") })
    }

    // ------------------------------------------------------------ labeling and interplay with the network

    @Test fun beschriftungKommtAusSichtDerZeile() {
        val z = Lieferketten.zusatz(alpha, daten, graph(alpha), katalog)
        val k = z.kanten.single { it.von == "AAA" && it.nach == "BETA" }
        // on Alpha's page Beta is a customer, on Beta's page Alpha is a supplier
        assertEquals("Kunde laut 10-K, automatisch erkannt", Lieferketten.beschriftung(k, "AAA", true))
        assertEquals("Lieferant laut 10-K, automatisch erkannt", Lieferketten.beschriftung(k, "BETA", true))
        assertEquals("Customer per 10-K, automatically detected", Lieferketten.beschriftung(k, "AAA", false))
        assertEquals("Supplier per 10-K, automatically detected", Lieferketten.beschriftung(k, "BETA", false))
        assertEquals("2026", Lieferketten.jahr(k))
        val fremd = Netz.Kante(
            "sec:AAA:BETA", "AAA", "BETA", Netz.Art.LIEFERT, null, null, null, Netz.Status.DEFINITIV, Netz.Guete.A, k.quelle, emptyList(), "2025-01-01", null,
            null, null, false, null, false,
        )
        assertNull(Lieferketten.beschriftung(fremd, "AAA", true))
        assertFalse(Lieferketten.istZehnK(fremd))
    }

    @Test fun zehnKKanteFehltWennDieselbeVerbindungSchonSteht() {
        val z = Lieferketten.zusatz(alpha, daten, graph(alpha), katalog)
        val zehn = z.kanten.single { it.von == "AAA" && it.nach == "BETA" }
        val grosskunde = Netz.Kante(
            "sec:AAA:BETA", "AAA", "BETA", Netz.Art.LIEFERT, Netz.Umfang(22.0, Netz.Einheit.PCT, Netz.Bezug.UMSATZ), null, null, Netz.Status.DEFINITIV,
            Netz.Guete.A, zehn.quelle, emptyList(), "2025-01-01", null, null, null, false, null, false, Netz.Herkunft.GEMELDET,
        )
        val g = graph(alpha, beta).mit(emptyList(), listOf(grosskunde)).mitZusatz(z)
        // only the edge with share remains between the two, the other 10-K edges are added
        assertEquals(1, g.kanten.count { it.von == "AAA" && it.nach == "BETA" })
        assertEquals("sec:AAA:BETA", g.kanten.single { it.von == "AAA" && it.nach == "BETA" }.id)
        assertTrue(g.kanten.any { Lieferketten.istZehnK(it) })
        // without the edge with share the 10-K edge is shown
        val g2 = graph(alpha, beta).mitZusatz(z)
        assertTrue(g2.kanten.any { it.id == zehn.id })
    }

    @Test fun kantenGeltenAlsZuliefererUndAbnehmer() {
        val z = Lieferketten.zusatz(beta, daten, graph(beta), katalog)
        val g = graph(beta).mitZusatz(z)
        // Beta has as suppliers Alpha and the company without ticker (according to reports they supply Beta)
        val zul = g.zulieferer("BETA").map { it.andere("BETA") }
        assertTrue("AAA" in zul)
        assertTrue("cik:3" in zul)
        assertTrue(g.abnehmer("BETA").map { it.andere("BETA") }.contains("cik:3"))
    }

    // ------------------------------------------------------------ Texts

    @Test fun texteZweisprachigOhneGedankenstrichUndSemikolon() {
        assertEquals(Verflechtung083Texte.schluessel(true), Verflechtung083Texte.schluessel(false))
        for (de in listOf(true, false)) for (k in Verflechtung083Texte.schluessel(de)) {
            val t = Verflechtung083Texte.text(de, k, "A", "B", "2026")
            assertTrue("$k ($de)", t.isNotBlank())
            assertFalse(k, t.contains("—") || t.contains("–") || t.contains(";"))
        }
        assertEquals(
            "Alpha nennt Beta im 10-K 2025, automatisch als Kunde erkannt.",
            Verflechtung083Texte.text(true, "hinweis.kunde", "Alpha", "Beta", "2025"),
        )
        assertEquals(
            "Alpha names Beta in its 2025 10-K, automatically detected as a supplier.",
            Verflechtung083Texte.text(false, "hinweis.lieferant", "Alpha", "Beta", "2025"),
        )
        assertEquals(Lieferketten.NAME, Verflechtung083Texte.text(true, "namensnennung"))
        assertTrue(Lieferketten.NAME.contains("CC BY 4.0") && Lieferketten.NAME.contains("SAMPOQ, 10-K Supply-Chain Graph"))
    }

    // ------------------------------------------------------------ built-in file

    @Test fun eingebauteDateiIstLesbarUndSauber() {
        val roh = NetzTestHilfe.asset(Lieferketten.DATEI).readText(Charsets.UTF_8)
        assertTrue("Datei zu gross", roh.toByteArray(Charsets.UTF_8).size <= 2_000_000)
        val d = Lieferketten.lesen(roh)
        assertNotNull(d)
        d!!
        assertTrue(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$").matches(d.stand))
        assertTrue(d.berichte.size >= 2000)
        assertTrue(d.beziehungen >= 10_000)
        // one filing per company, link points to a single document
        assertEquals(d.berichte.size, d.berichte.map { it.cik }.toSet().size)
        for (b in d.berichte) {
            assertTrue(b.datum.take(4).toInt() in 2000..2027)
            assertTrue(Netz.einzeldokument(Lieferketten.adresse(b.cik, b.adsh)))
        }
        // raw file: status, source and license are in it
        assertTrue(roh.contains("\"lizenz\":\"CC BY 4.0\"") && roh.contains("SAMPOQ"))
        // spot check: NVIDIA names TSMC as supplier
        val nvda = d.nachTicker.getValue("NVDA").single()
        assertTrue(nvda.beziehungen.any { it.typ == Lieferketten.Typ.LIEFERANT && it.ticker == "TSM" })
    }

    @Test fun eingebauteDateiEnthaeltKeineGefiltertenFehlklassifikationen() {
        val d = Lieferketten.lesen(NetzTestHilfe.asset(Lieferketten.DATEI).readText(Charsets.UTF_8))!!
        // no self-edges via identical ticker
        for (b in d.berichte) {
            if (b.ticker.isNotEmpty()) {
                assertTrue(b.beziehungen.none { it.ticker.equals(b.ticker, ignoreCase = true) })
            }
        }
        // own group subsidiaries / own divisions are filtered out
        val clbk = d.nachCik.getValue("1723596")
        assertTrue(clbk.beziehungen.none { it.name == "Columbia Insurance Services, Inc." })
        assertTrue(d.nachTicker["UBER"].orEmpty().flatMap { it.beziehungen }.none { it.name.startsWith("Uber ") })
        // authorities, certifiers and generic collective terms are filtered out
        val alleNamen = d.berichte.flatMap { it.beziehungen }.map { it.name }.toSet()
        for (raus in listOf(
            "Customer A",
            "Hospitals",
            "Suppliers in China",
            "Underwriters Laboratories (UL)",
            "Securities and Exchange Commission",
            "Internal Revenue Service",
        )) {
            assertFalse("Sollte gefiltert sein: $raus", raus in alleNamen)
        }
        // real 10-K hits and real government customers are preserved
        assertTrue(d.nachCik.getValue("1041859").beziehungen.any { it.typ == Lieferketten.Typ.KUNDE && it.name == "Amazon" })
        assertTrue(d.nachCik.getValue("1769628").beziehungen.any { it.typ == Lieferketten.Typ.KUNDE && it.name == "Meta" })
        assertTrue(d.nachTicker.getValue("LDOS").single().beziehungen.any { it.typ == Lieferketten.Typ.KUNDE && it.name == "U.S. Government" })
    }
}
