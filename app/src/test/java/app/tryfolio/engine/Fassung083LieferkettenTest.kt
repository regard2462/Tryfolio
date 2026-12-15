package app.tryfolio.engine

import app.tryfolio.i18n.Verflechtung083Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Kunden und Lieferanten laut 10-K (SAMPOQ): Parser, Kanten aus Sicht der meldenden Firma und rueckwaerts, Gegenseite ohne Ticker,
// doppelte Namen, mehrere Berichte einer Firma, leere Datei, Namen mit Sonderzeichen, Link auf die Einreichung, Zusammenlegen
// derselben Verbindung, eingebaute Datei.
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
        // AAA (zwei Einreichungen, die juengste gilt), BETA, NO TICKER CO, WMT
        assertEquals(setOf("1", "2", "3", "4"), daten.berichte.map { it.cik }.toSet())
        val a = daten.nachCik.getValue("1")
        assertEquals("0000000001-25-000001", a.adsh)
        assertEquals("2025-03-01", a.datum)
        assertEquals("AAA", a.ticker)
        // Der alte Kunde der aelteren Einreichung fehlt
        assertTrue(a.beziehungen.none { it.name == "Alter Kunde" })
        // Fuehrende Nullen der CIK fallen weg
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
        // Ohne Katalog keine Firma mit Seite, die Namen bleiben trotzdem Knoten
        assertTrue(z.kanten.isNotEmpty())
        val z2 = Lieferketten.zusatz(ohneDaten, daten, graph(), katalog)
        assertTrue(z2.leer)
        assertTrue(z2.knoten.isEmpty())
        // Keine Firma: keine Kanten
        val person = Netz.Knoten("p", Netz.Typ.PERSON, "Person", symbole = listOf("AAA"))
        assertTrue(Lieferketten.zusatz(person, daten, graph(), katalog).leer)
    }

    // ------------------------------------------------------------ Eigene Nennung

    @Test fun eigeneNennungKundeVonDerFirmaZurGegenseite() {
        val z = Lieferketten.zusatz(alpha, daten, graph(alpha), katalog)
        val zuBeta = z.kanten.single { it.von == "AAA" && it.nach == "BETA" }
        assertEquals(Netz.Art.LIEFERT, zuBeta.art)
        assertEquals(Netz.Guete.C, zuBeta.guete)
        assertEquals(Netz.Herkunft.GEMELDET, zuBeta.herkunft)
        // Beta nennt Alpha ebenfalls (juengerer Bericht): beide Berichte stehen an derselben Kante
        assertEquals("2026-02-25", zuBeta.stand)
        assertEquals(1, zuBeta.weitere.size)
        assertEquals("10k:AAA:BETA", zuBeta.id)
        assertNull(zuBeta.umfang)
        // Kunde: die Firma liefert (von), der Abnehmer ist die Gegenseite
        assertEquals("BETA", zuBeta.abnehmer)
        assertEquals("AAA", zuBeta.lieferant)
        // Lieferant: die Gegenseite liefert an die Firma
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
        // Ticker, den die App nicht kennt ("2317"): ebenfalls nur der Name
        val fremd = z.knoten.single { it.name == "Delta Foreign" }
        assertNull(fremd.symbol)
        // Ticker aus dem Katalog: Firma mit Seite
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

    // ------------------------------------------------------------ Doppelte Namen

    @Test fun gleicherNameOhneTickerVonZweiFirmenIstEinKnoten() {
        val g = graph(alpha, beta)
        val a = Lieferketten.zusatz(alpha, daten, g, katalog)
        val b = Lieferketten.zusatz(beta, daten, g, katalog)
        val gammaA = a.knoten.single { it.name == "Gamma Ltd" }
        val gammaB = b.knoten.single { it.name == "Gamma Ltd" }
        assertEquals(gammaA.id, gammaB.id)
    }

    @Test fun namenlosesProFirmaAlsSammelknoten() {
        // "Customer A" meinen zwei Firmen nie dasselbe Unternehmen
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

    // ------------------------------------------------------------ Rueckwaerts und Zusammenlegen

    @Test fun andereFirmenNennenDieseAlsKundeOderLieferant() {
        // NO TICKER CO nennt Beta als Kunden und als Lieferanten, Alpha nennt Beta als Kunden
        val z = Lieferketten.zusatz(beta, daten, graph(beta), katalog)
        val vonOhneTicker = z.kanten.filter { it.von == "cik:3" || it.nach == "cik:3" }
        assertEquals(2, vonOhneTicker.size)
        // Kunde: NO TICKER CO liefert an Beta
        assertTrue(vonOhneTicker.any { it.von == "cik:3" && it.nach == "BETA" })
        // Lieferant: Beta liefert an NO TICKER CO
        assertTrue(vonOhneTicker.any { it.von == "BETA" && it.nach == "cik:3" })
        // Link auf die Einreichung der meldenden Firma, nicht der Firma der Seite
        val k = vonOhneTicker.first { it.von == "cik:3" }
        assertEquals("https://www.sec.gov/Archives/edgar/data/3/000000000326000003/0000000003-26-000003-index.htm", k.quelle.url)
        // Name der meldenden Firma lesbar statt Grossbuchstaben
        val melder = z.knoten.single { it.id == "cik:3" }
        assertEquals(Netz.Typ.FIRMA, melder.typ)
        assertNull(melder.symbol)
        assertEquals("3", melder.cik)
    }

    @Test fun meldendeFirmaMitKatalogTickerWirdFirmaMitSeite() {
        // Alpha (AAA) nennt Beta als Kunden: auf Betas Seite steht Alpha als Lieferant mit Seite
        val z = Lieferketten.zusatz(beta, daten, graph(beta), katalog)
        val a = z.knoten.single { it.id == "AAA" }
        assertEquals("AAA", a.symbol)
        assertEquals("Alpha Inc.", a.name)
        assertTrue(z.kanten.any { it.von == "AAA" && it.nach == "BETA" })
    }

    @Test fun dieselbeVerbindungVonBeidenSeitenWirdZusammengelegt() {
        // Alpha: Kunde Beta. Beta: Lieferant Alpha. Dieselbe Richtung, eine Kante mit zwei Quellen
        val z = Lieferketten.zusatz(beta, daten, graph(beta), katalog)
        val kanten = z.kanten.filter { it.von == "AAA" && it.nach == "BETA" }
        assertEquals(1, kanten.size)
        val k = kanten.single()
        assertEquals(1, k.weitere.size)
        assertEquals(setOf("1", "2"), (listOf(k.quelle) + k.weitere).map { it.url.substringAfter("data/").substringBefore('/') }.toSet())
        // Stand: der juengere Bericht
        assertEquals("2026-02-25", k.stand)
        // Beide Hinweise stehen da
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
        // Die Datei hat zwei Berichte der CIK 1: gilt nur der von 2025
        val k = Lieferketten.zusatz(alpha, daten, graph(alpha), katalog)
        assertTrue(k.knoten.none { it.name == "Alter Kunde" })
        // Die Einreichung von 2024 taucht in keinem Link auf
        assertTrue(k.kanten.none { e -> (listOf(e.quelle) + e.weitere).any { it.url.contains("000000000124000001") } })
        assertTrue(k.kanten.any { it.quelle.url.contains("000000000125000001") })
    }

    // ------------------------------------------------------------ Beschriftung und Zusammenspiel mit dem Netz

    @Test fun beschriftungKommtAusSichtDerZeile() {
        val z = Lieferketten.zusatz(alpha, daten, graph(alpha), katalog)
        val k = z.kanten.single { it.von == "AAA" && it.nach == "BETA" }
        // Auf Alphas Seite ist Beta Kunde, auf Betas Seite ist Alpha Lieferant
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
        // Nur die Kante mit Anteil bleibt zwischen den beiden, die uebrigen 10-K-Kanten kommen dazu
        assertEquals(1, g.kanten.count { it.von == "AAA" && it.nach == "BETA" })
        assertEquals("sec:AAA:BETA", g.kanten.single { it.von == "AAA" && it.nach == "BETA" }.id)
        assertTrue(g.kanten.any { Lieferketten.istZehnK(it) })
        // Ohne die Kante mit Anteil steht die 10-K-Kante
        val g2 = graph(alpha, beta).mitZusatz(z)
        assertTrue(g2.kanten.any { it.id == zehn.id })
    }

    @Test fun kantenGeltenAlsZuliefererUndAbnehmer() {
        val z = Lieferketten.zusatz(beta, daten, graph(beta), katalog)
        val g = graph(beta).mitZusatz(z)
        // Beta hat als Zulieferer Alpha und die Firma ohne Ticker (sie liefern laut Berichten an Beta)
        val zul = g.zulieferer("BETA").map { it.andere("BETA") }
        assertTrue("AAA" in zul)
        assertTrue("cik:3" in zul)
        assertTrue(g.abnehmer("BETA").map { it.andere("BETA") }.contains("cik:3"))
    }

    // ------------------------------------------------------------ Texte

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

    // ------------------------------------------------------------ Eingebaute Datei

    @Test fun eingebauteDateiIstLesbarUndSauber() {
        val roh = NetzTestHilfe.asset(Lieferketten.DATEI).readText(Charsets.UTF_8)
        assertTrue("Datei zu gross", roh.toByteArray(Charsets.UTF_8).size <= 2_000_000)
        val d = Lieferketten.lesen(roh)
        assertNotNull(d)
        d!!
        assertTrue(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$").matches(d.stand))
        assertTrue(d.berichte.size >= 2000)
        assertTrue(d.beziehungen >= 10_000)
        // Eine Einreichung je Firma, Link zeigt auf ein einzelnes Dokument
        assertEquals(d.berichte.size, d.berichte.map { it.cik }.toSet().size)
        for (b in d.berichte) {
            assertTrue(b.datum.take(4).toInt() in 2000..2027)
            assertTrue(Netz.einzeldokument(Lieferketten.adresse(b.cik, b.adsh)))
        }
        // Rohdatei: Stand, Quelle und Lizenz stehen drin
        assertTrue(roh.contains("\"lizenz\":\"CC BY 4.0\"") && roh.contains("SAMPOQ"))
        // Stichprobe: NVIDIA nennt TSMC als Lieferanten
        val nvda = d.nachTicker.getValue("NVDA").single()
        assertTrue(nvda.beziehungen.any { it.typ == Lieferketten.Typ.LIEFERANT && it.ticker == "TSM" })
    }

    @Test fun eingebauteDateiEnthaeltKeineGefiltertenFehlklassifikationen() {
        val d = Lieferketten.lesen(NetzTestHilfe.asset(Lieferketten.DATEI).readText(Charsets.UTF_8))!!
        // Keine Selbstkanten ueber identisches Kuerzel
        for (b in d.berichte) {
            if (b.ticker.isNotEmpty()) {
                assertTrue(b.beziehungen.none { it.ticker.equals(b.ticker, ignoreCase = true) })
            }
        }
        // Eigene Konzerntochter / eigene Sparten sind herausgefiltert
        val clbk = d.nachCik.getValue("1723596")
        assertTrue(clbk.beziehungen.none { it.name == "Columbia Insurance Services, Inc." })
        assertTrue(d.nachTicker["UBER"].orEmpty().flatMap { it.beziehungen }.none { it.name.startsWith("Uber ") })
        // Behoerden, Zertifizierer und generische Sammelbegriffe sind herausgefiltert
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
        // Echte 10-K-Treffer und echte Staatskunden bleiben erhalten
        assertTrue(d.nachCik.getValue("1041859").beziehungen.any { it.typ == Lieferketten.Typ.KUNDE && it.name == "Amazon" })
        assertTrue(d.nachCik.getValue("1769628").beziehungen.any { it.typ == Lieferketten.Typ.KUNDE && it.name == "Meta" })
        assertTrue(d.nachTicker.getValue("LDOS").single().beziehungen.any { it.typ == Lieferketten.Typ.KUNDE && it.name == "U.S. Government" })
    }
}
