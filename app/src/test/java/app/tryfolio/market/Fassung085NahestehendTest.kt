package app.tryfolio.market

import app.tryfolio.data.Lang
import app.tryfolio.engine.InsiderTrend
import app.tryfolio.i18n.I18n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Angehoerige von Fuehrungskraeften erscheinen ohne Namen (Nahestehend): in gespeicherten Staenden beim Lesen und in neu
// geholten Meldungen. Die Kennung ist gesalzen. Gesellschaften behalten ihren Namen.
class Fassung085NahestehendTest {

    @Before fun salz() { Nahestehend.salzSetzen("testsalz") }

    private fun eu(land: String, p: String, r: String, fuer: String = "", t: String = "", isin: String = "XX0000000001") =
        EuInsider.Geschaeft(e = "Emittent", isin = isin, p = p, fuer = fuer, r = r, t = t, art = "K", d = "2026-11-20", n = 10.0, wert = 1000.0, w = "SEK", i = "Aktie")
            .let { Nahestehend.eu(land, it) }

    // ------------------------------------------------------------ Regeln

    @Test fun bafinPersonInEngerBeziehungWirdPlatzhalterGesellschaftBleibt() {
        fun g(p: String, r: String, isin: String = "DE0000000001") = Nahestehend.bafin(Bafin.Geschaeft(id = "1", isin = isin, e = "Firma AG", p = p, r = r, d = "2026-11-01"))
        val person = g("Muster, Erika", "in enger Beziehung")
        assertEquals(Nahestehend.PLATZHALTER, person.p)
        assertTrue(person.pk.isNotBlank())
        assertFalse(person.pk.contains("Muster", ignoreCase = true))
        assertEquals("Muster Beteiligungs GmbH & Co. KG", g("Muster Beteiligungs GmbH & Co. KG", "in enger Beziehung").p)
        assertEquals("Holding SE, Hamburg", g("Holding SE, Hamburg", "in enger Beziehung").p)
        assertEquals("Muster, Erika", g("Muster, Erika", "Vorstand").p)
        assertEquals("Fund Partners, L.P.", g("Fund Partners, L.P.", "in enger Beziehung").p)
    }

    @Test fun schwedenNaerstaendePersonWirdPlatzhalterFirmaBleibt() {
        val person = eu("SE", "Anna Svensson", "N", fuer = "Erik Svensson")
        assertEquals(Nahestehend.PLATZHALTER, person.p)
        // Die Fuehrungsperson steht nur als Kennung da
        assertEquals("", person.fuer)
        assertEquals(Nahestehend.fuehrungsKennung("Erik Svensson"), person.fk)
        assertEquals("Svensson Invest AB", eu("SE", "Svensson Invest AB", "N", fuer = "Erik Svensson").p)
        assertEquals("Svensson Aktiebolaget", eu("SE", "Svensson Aktiebolaget", "N").p)
        assertEquals("Stiftelsen Harriet och Olof", eu("SE", "Stiftelsen Harriet och Olof", "N").p)
        // Nur nahestehende Personen, nicht die Fuehrung selbst
        assertEquals("Erik Svensson", eu("SE", "Erik Svensson", "S").p)
    }

    @Test fun frankreichPersonneLieeWirdPlatzhalterMoraleBleibt() {
        val p = eu("FR", "PAUL VARNAY personne liée à Claire TESTOVA", "", fuer = "Claire TESTOVA", t = "PDG")
        assertEquals(Nahestehend.PLATZHALTER, p.p)
        assertEquals("", p.fuer)
        assertEquals(Nahestehend.fuehrungsKennung("CLAIRE testova"), p.fk)
        assertEquals("PDG", p.t)
        assertEquals("ALPHAFIRMA  personne morale liée à CLAIRE TESTOVA", eu("FR", "ALPHAFIRMA  personne morale liée à CLAIRE TESTOVA", "", fuer = "CLAIRE TESTOVA").p)
        // Fuehrungsperson selbst bleibt (Eigenmeldung)
        assertEquals("Anna Beispiel personne liée à Anna Beispiel", eu("FR", "Anna Beispiel personne liée à Anna Beispiel", "", fuer = "Anna Beispiel").p)
        // Person, die zu einer Gesellschaft der Fuehrungsperson gemeldet wird, ist eine Privatperson; die Gesellschaft bleibt als Bezug
        val zuHolding = eu("FR", "Denis Probe personne liée à Probe Investment Holding", "", fuer = "Probe Investment Holding", t = "Représentant légal")
        assertEquals(Nahestehend.PLATZHALTER, zuHolding.p)
        assertEquals("", zuHolding.fuer)
        assertEquals("Nahestehende Person zu Führungskraft von Emittent", Nahestehend.anzeige(zuHolding.p, zuHolding.e, de = true))
        // Der Bezug nur in der Funktion bleibt bei einer Gesellschaft als Bezug unveraendert
        assertEquals("Denis Probe", eu("FR", "Denis Probe", "", fuer = "Probe Investment Holding", t = "personne liée à Probe Investment Holding").p)
        // Der Bezug in der Funktion (Meldung der AMF) genuegt
        val b = eu("FR", "Jean Beispiel", "", fuer = "Marie Testfall", t = "personne liée à Marie Testfall, PDG")
        assertEquals(Nahestehend.PLATZHALTER, b.p)
    }

    @Test fun frankreichFunktionMitNamenDerNahestehendenPersonWirdGeleert() {
        val p = eu("FR", "Peter Heinrich VARNAY personne liée à Sophie VARNAY", "", fuer = "Sophie VARNAY", t = "Epouse Peter Varnay")
        assertEquals(Nahestehend.PLATZHALTER, p.p)
        assertEquals("", p.t)
        assertEquals("", p.fuer)
    }

    @Test fun niederlandeNachnameMitInitialenFuerAndereFuehrungsperson() {
        assertEquals(Nahestehend.PLATZHALTER, eu("NL", "Testmann J.", "", fuer = "Testmann P.", t = "Chief Legal Officer").p)
        assertEquals(Nahestehend.PLATZHALTER, eu("NL", "Brink, van den D.", "", fuer = "Brink, van den A.").p)
        assertEquals("Testmann P.", eu("NL", "Testmann P.", "", fuer = "Testmann P.").p)
        // Ohne erkennbare Rechtsform und nicht die Fuehrungsperson selbst: Konto oder Kuerzel eines Angehoerigen
        assertEquals(Nahestehend.PLATZHALTER, eu("NL", "Bankkonto re Anna und Karl Beispiel", "", fuer = "Beispiel K.").p)
        assertEquals(Nahestehend.PLATZHALTER, eu("NL", "ZX9", "", fuer = "Probe R.").p)
        assertEquals("", eu("NL", "Mevrouw Testfrau", "", fuer = "Beispiel K.", t = "Testfrau, adviseur").t)
        assertEquals("Falkenau Capital Sàrl", eu("NL", "Falkenau Capital Sàrl", "", fuer = "Probe R.").p)
        assertEquals("Beispiel Holding N.V.", eu("NL", "Beispiel Holding N.V.", "", fuer = "Probe H.").p)
        assertEquals("Muster Plastics Coöperatief U.A.", eu("NL", "Muster Plastics Coöperatief U.A.", "", fuer = "Probe J.W.").p)
        assertEquals("Lagrange S. C. A.", eu("NL", "Lagrange S. C. A.", "", fuer = "Probe L.").p)
    }

    @Test fun niederlandeGesellschaftenBleibenSichtbar() {
        // SPC ist eine Rechtsform (Segregated Portfolio Company); YB6 ist eine bekannte Zweckgesellschaft ohne Rechtsform im Namen
        assertEquals("Zeta Fonds SPC", eu("NL", "Zeta Fonds SPC", "", fuer = "Probe R.").p)
        assertEquals("QX SPC", eu("NL", "QX SPC", "", fuer = "Probe R.").p)
        assertEquals("YB6", eu("NL", "YB6", "", fuer = "Muster Y.").p)
        assertEquals("yb6", eu("NL", "yb6", "", fuer = "Muster Y.").p)
        // Andere Kuerzel ohne Rechtsform und Konten von Angehoerigen bleiben Platzhalter
        assertEquals(Nahestehend.PLATZHALTER, eu("NL", "ZX9", "", fuer = "Probe R.").p)
        assertEquals(Nahestehend.PLATZHALTER, eu("NL", "Bankkonto re Anna und Karl Beispiel", "", fuer = "Beispiel K.").p)
    }

    @Test fun altstandMitStufeEinsWirdMitDerErweitertenRegelNeuGelesen() {
        // Stand der ersten Fassung (Kennzeichen 1): Personen waren noch nicht alle umgestellt
        val alt = """{"land":"NL","geschaefte":[
            |{"e":"X","isin":"NL0000000001","p":"Testmann J.","fuer":"Testmann P.","art":"K","d":"2026-11-20","id":"B1"},
            |{"e":"X","isin":"NL0000000001","p":"Zeta Fonds SPC","fuer":"Testmann P.","art":"K","d":"2026-11-20","id":"B2"}],"namen":1}""".trimMargin()
        assertFalse(Nahestehend.gekennzeichnet(alt))
        val d = EuInsider.lesen(alt)!!
        assertEquals(listOf(Nahestehend.PLATZHALTER, "Zeta Fonds SPC"), d.geschaefte.map { it.p })
        // Geschrieben tragen sie die aktuelle Stufe; ein zweites Lesen aendert nichts
        val neu = EuInsider.schreiben(d)
        assertTrue(Nahestehend.gekennzeichnet(neu))
        assertTrue(neu.contains("\"namen\":${Nahestehend.STUFE}"))
        assertEquals(d, EuInsider.lesen(neu))
        val ba = """{"stand":"2026-10-28","eigengeschaefte":[{"id":"1","pid":"9","e":"Firma AG","isin":"DE0000000001","p":"Muster, Erika","r":"in enger Beziehung","i":"Aktie","art":"Kauf","d":"2026-10-27"}],"namen":1}"""
        assertEquals(Nahestehend.PLATZHALTER, Bafin.lesen(ba)!!.eigengeschaefte[0].p)
        val se = """{"land":"SE","geschaefte":[{"e":"Bolag AB","isin":"SE0000000001","p":"Anna Svensson","fuer":"Erik Svensson","r":"N","art":"K","d":"2026-11-20"}],"namen":1}"""
        assertEquals(Nahestehend.PLATZHALTER, EuInsider.lesen(se)!!.geschaefte[0].p)
        val fr = """{"land":"FR","geschaefte":[{"e":"X","isin":"FR0000000001","p":"JEAN VARNAY personne liée à Marie TESTOVA","fuer":"Marie TESTOVA","art":"K","d":"2026-11-20","id":"A1"}],"namen":1}"""
        assertEquals(Nahestehend.PLATZHALTER, EuInsider.lesen(fr)!!.geschaefte[0].p)
    }

    @Test fun andereLaenderBleibenUnveraendert() {
        assertEquals("Anna Svensson", eu("GB", "Anna Svensson", "N", fuer = "Erik Svensson").p)
        assertEquals("Anna Svensson", eu("CH", "Anna Svensson", "N").p)
    }

    @Test fun schluesselIstStabilVerraetKeinenNamenUndTrenntPersonen() {
        val a = Nahestehend.schluessel("Anna Svensson", "SE0000000001")
        assertEquals(a, Nahestehend.schluessel("ANNA  svensson", "SE0000000001"))
        assertNotEquals(a, Nahestehend.schluessel("Anna Svensson", "SE0000000002"))
        assertNotEquals(a, Nahestehend.schluessel("Anders Svensson", "SE0000000001"))
        assertEquals(32, a.length)
        assertTrue(a.all { it in "0123456789abcdef" })
        // Mit einem anderen Salz entsteht eine andere Kennung: ohne das Salz des Geraets laesst sich der Name nicht pruefen
        Nahestehend.salzSetzen("anderes salz")
        assertNotEquals(a, Nahestehend.schluessel("Anna Svensson", "SE0000000001"))
        assertNotEquals(Nahestehend.fuehrungsKennung("Erik Svensson"), Nahestehend.schluessel("Erik Svensson", ""))
        Nahestehend.salzSetzen("testsalz")
        assertEquals(a, Nahestehend.schluessel("Anna Svensson", "SE0000000001"))
        // Die Fuehrungsperson und ihre Angehoerigen tragen dieselbe Kennung der Fuehrungsperson
        assertEquals(Nahestehend.fuehrungsKennung("Erik Svensson"), Nahestehend.fuehrungsKennung("ERIK  svensson"))
    }

    @Test fun neuesSalzIstZufaellig() {
        assertEquals(32, Nahestehend.neuesSalz().length)
        assertNotEquals(Nahestehend.neuesSalz(), Nahestehend.neuesSalz())
    }

    // Stand der Stufe 3: Angehoerige tragen den Platzhalter und die ungesalzene Kennung. Beim Lesen wird sie gesalzen, immer gleich
    // (derselbe Altstand kann mehrmals gelesen werden, bevor er geschrieben wird), und der Name der Fuehrungsperson faellt weg.
    @Test fun altstandStufeDreiBekommtGesalzeneKennungen() {
        val alt = """{"land":"SE","geschaefte":[
            |{"e":"Bolag AB","isin":"SE0000000001","p":"~nahestehend","pk":"0123456789abcdef","fuer":"Erik Svensson","r":"N","art":"K","d":"2026-11-20","id":"1"},
            |{"e":"Bolag AB","isin":"SE0000000001","p":"~nahestehend","pk":"0123456789abcdef","fuer":"Erik Svensson","r":"N","art":"V","d":"2026-11-21","id":"2"},
            |{"e":"Bolag AB","isin":"SE0000000001","p":"~nahestehend","pk":"fedcba9876543210","fuer":"Erik Svensson","r":"N","art":"K","d":"2026-11-22","id":"3"}],"namen":3}""".trimMargin()
        assertFalse(Nahestehend.gekennzeichnet(alt))
        val d = EuInsider.lesen(alt)!!
        assertEquals(3, d.geschaefte.size)
        assertTrue(d.geschaefte.all { it.fuer.isEmpty() && it.fk == Nahestehend.fuehrungsKennung("Erik Svensson") })
        assertTrue(d.geschaefte.none { it.pk == "0123456789abcdef" || it.pk == "fedcba9876543210" })
        assertTrue(d.geschaefte.all { it.pk.length == 32 })
        // Dieselbe Person bleibt eine Person, die andere eine andere
        assertEquals(d.geschaefte[0].pk, d.geschaefte[1].pk)
        assertNotEquals(d.geschaefte[0].pk, d.geschaefte[2].pk)
        assertEquals(d, EuInsider.lesen(alt))
        // Ein Schluessel, der danach aus dem Namen entsteht, gleicht einer umgestellten Kennung nicht, ausser sie stammt aus derselben Rechnung
        val neu = EuInsider.schreiben(d)
        assertTrue(Nahestehend.gekennzeichnet(neu))
        assertEquals(d, EuInsider.lesen(neu))
        // Alle drei zaehlen als Kaeufer und Verkaeufer einer Fuehrungsperson und ihrer Angehoerigen: eine Entscheidung je Kennung
        assertEquals(setOf(d.geschaefte[0].fuehrung), d.geschaefte.map { it.fuehrung }.toSet())
        val ba = """{"stand":"2026-10-28","eigengeschaefte":[{"id":"1","pid":"9","e":"Firma AG","isin":"DE0000000001","p":"~nahestehend","pk":"0123456789abcdef","r":"in enger Beziehung","i":"Aktie","art":"Kauf","d":"2026-10-27"}],"namen":3}"""
        val b = Bafin.lesen(ba)!!.eigengeschaefte[0]
        assertEquals(32, b.pk.length)
        assertNotEquals("0123456789abcdef", b.pk)
        assertEquals(b.pk, Bafin.lesen(ba)!!.eigengeschaefte[0].pk)
    }

    // Eine neu geholte Meldung und der gespeicherte Altstand derselben Person tragen dieselbe Kennung
    @Test fun neueMeldungUndAltstandDerselbenPersonGruppierenZusammen() {
        val neu = eu("SE", "Anna Svensson", "N", fuer = "Erik Svensson")
        // Altstand: ungesalzene Kennung, wie sie die Stufe 3 aus Name und Emittent bildete (FNV-1a ueber "name|emittent")
        val z = "annasvensson|xx0000000001"
        var h = 0xCBF29CE484222325UL.toLong()
        for (b in z.toByteArray(Charsets.UTF_8)) { h = h xor (b.toLong() and 0xFF); h *= 0x100000001B3L }
        val roh = h.toULong().toString(16).padStart(16, '0')
        val alt = """{"land":"SE","geschaefte":[{"e":"Emittent","isin":"XX0000000001","p":"~nahestehend","pk":"$roh","fuer":"Erik Svensson","r":"N","art":"K","d":"2026-11-19","id":"9"}],"namen":3}"""
        assertEquals(neu.pk, EuInsider.lesen(alt)!!.geschaefte[0].pk)
    }

    // ------------------------------------------------------------ Gruppierung

    @Test fun verschiedeneAngehoerigeVerschmelzenNichtZuEinerPerson() {
        fun e(name: String) = Nahestehend.eu("SE", EuInsider.Geschaeft(e = "Emittent", isin = "SE0000000001", p = name, r = "N", art = "K", d = "2026-11-20", n = 10.0, wert = 50_000.0, w = "SEK", i = "Aktie"))
        val a = e("Anna Svensson")
        val b = e("Berit Svensson")
        assertEquals(Nahestehend.PLATZHALTER, a.p)
        assertEquals(Nahestehend.PLATZHALTER, b.p)
        // gleicher Emittent, Tag und Art: der Schluessel bleibt je Person verschieden
        assertNotEquals(a.schluessel, b.schluessel)
        assertEquals(2, EuInsider.vereinen(listOf(a), listOf(b), "2026-01-01").size)
        assertEquals(1, EuInsider.vereinen(listOf(a), listOf(a.copy(n = 11.0)), "2026-01-01").size)
        // Trend: zwei Personen, nicht eine
        val t = EuInsider.trend(listOf(a, b), "2026-01-01")
        assertNotNull(t)
        assertEquals(2, t!!.kaeufer)
    }

    @Test fun bafinTrendZaehltAngehoerigeEinzeln() {
        fun g(name: String, id: String) = Nahestehend.bafin(
            Bafin.Geschaeft(id = id, pid = id, isin = "DE0000000001", e = "Firma AG", p = name, r = "in enger Beziehung", i = "Aktie", art = "Kauf", d = "2026-11-10", vol = 50_000.0, w = "EUR"),
        )
        val t = Bafin.trend(listOf(g("Muster, Erika", "1"), g("Muster, Max", "2"), g("Muster, Erika", "3")), "2026-01-01")
        assertNotNull(t)
        assertEquals(2, t!!.kaeufer)
        assertEquals(InsiderTrend.Rolle.NAHE, t.nachRolle.keys.single())
    }

    // ------------------------------------------------------------ Anzeige

    @Test fun anzeigeNenntNahestehendePersonMitRolleUndEmittent() {
        assertEquals("Nahestehende Person", Nahestehend.anzeige(Nahestehend.PLATZHALTER, "", de = true))
        assertEquals("Nahestehende Person zu Führungskraft von Bolag AB", Nahestehend.anzeige(Nahestehend.PLATZHALTER, "Bolag AB", de = true))
        assertEquals("Closely associated person", Nahestehend.anzeige(Nahestehend.PLATZHALTER, "", de = false))
        assertEquals("Closely associated person of a manager at Bolag AB", Nahestehend.anzeige(Nahestehend.PLATZHALTER, " Bolag AB ", de = false))
        assertEquals("Svensson Invest AB", Nahestehend.anzeige("Svensson Invest AB", "Bolag AB", de = true))
        val alt = I18n.lang
        try {
            I18n.lang = Lang.EN
            assertEquals("Closely associated person of a manager at X", EuInsider.Geschaeft(e = "X", isin = "", p = Nahestehend.PLATZHALTER, d = "").anzeigeName)
            I18n.lang = Lang.DE
            assertEquals("Nahestehende Person", Bafin.Geschaeft(id = "1", e = "", p = Nahestehend.PLATZHALTER, d = "").anzeigeName)
        } finally {
            I18n.lang = alt
        }
    }

    // ------------------------------------------------------------ Altstaende werden beim Lesen umgestellt

    @Test fun bafinAltstandOhneKennzeichenWirdBeimLesenUmgestellt() {
        val alt = """{"stand":"2026-10-28","eigengeschaefte":[
            |{"id":"1","pid":"9","e":"Firma AG","isin":"DE0000000001","p":"Muster, Erika","r":"in enger Beziehung","i":"Aktie","art":"Kauf","d":"2026-10-27"},
            |{"id":"2","pid":"8","e":"Firma AG","isin":"DE0000000001","p":"Muster Holding GmbH","r":"in enger Beziehung","i":"Aktie","art":"Kauf","d":"2026-10-27"},
            |{"id":"3","pid":"7","e":"Firma AG","isin":"DE0000000001","p":"Vorstand, Vera","r":"Vorstand","i":"Aktie","art":"Kauf","d":"2026-10-27"}]}""".trimMargin()
        val d = Bafin.lesen(alt)!!
        assertEquals(listOf(Nahestehend.PLATZHALTER, "Muster Holding GmbH", "Vorstand, Vera"), d.eigengeschaefte.map { it.p })
        assertTrue(d.eigengeschaefte[0].pk.isNotBlank())
        assertFalse(Bafin.schreiben(d).contains("Erika"))
        // Geschrieben tragen sie das Kennzeichen; ein zweites Lesen aendert nichts mehr
        val neu = Bafin.schreiben(d)
        assertTrue(neu.contains("\"namen\""))
        assertEquals(d, Bafin.lesen(neu))
        // Mit Kennzeichen wird nichts umgestellt
        val mit = Nahestehend.kennzeichnen(alt)
        assertEquals("Muster, Erika", Bafin.lesen(mit)!!.eigengeschaefte[0].p)
    }

    @Test fun euAltstandWirdJeLandUmgestellt() {
        val se = """{"stand":"2026-11-23","land":"SE","geschaefte":[
            |{"e":"Bolag AB","isin":"SE0000000001","p":"Anna Svensson","fuer":"Erik Svensson","r":"N","art":"K","d":"2026-11-20","n":5.0,"wert":50.0,"w":"SEK"},
            |{"e":"Bolag AB","isin":"SE0000000001","p":"Svensson Invest AB","fuer":"Erik Svensson","r":"N","art":"K","d":"2026-11-20","n":5.0,"wert":50.0,"w":"SEK"}]}""".trimMargin()
        val d = EuInsider.lesen(se)!!
        assertEquals(listOf(Nahestehend.PLATZHALTER, "Svensson Invest AB"), d.geschaefte.map { it.p })
        assertEquals("", d.geschaefte[0].fuer)
        assertFalse(EuInsider.schreiben(d).contains("Anna"))
        assertEquals(d, EuInsider.lesen(EuInsider.schreiben(d)))
        val fr = """{"land":"FR","geschaefte":[{"e":"X","isin":"FR0000000001","p":"JEAN VARNAY personne liée à Marie TESTOVA","fuer":"Marie TESTOVA","art":"K","d":"2026-11-20","id":"A1"}]}"""
        assertEquals(Nahestehend.PLATZHALTER, EuInsider.lesen(fr)!!.geschaefte[0].p)
        val nl = """{"land":"NL","geschaefte":[{"e":"X","isin":"NL0000000001","p":"Testmann J.","fuer":"Testmann P.","art":"K","d":"2026-11-20","id":"B1"}]}"""
        assertEquals(Nahestehend.PLATZHALTER, EuInsider.lesen(nl)!!.geschaefte[0].p)
        // Land ohne Regel (GB): unveraendert
        val gb = """{"land":"GB","geschaefte":[{"e":"X","isin":"GB0000000001","p":"Anna Svensson","fuer":"Erik","r":"N","art":"K","d":"2026-11-20"}]}"""
        assertEquals("Anna Svensson", EuInsider.lesen(gb)!!.geschaefte[0].p)
    }

    @Test fun neuGeholteSchwedenMeldungenKommenOhneNamen() {
        val kopf = "Publiceringsdatum;Emittent;LEI-kod;Anmälningsskyldig;Person i ledande ställning;Befattning;Närstående;Karaktär;ISIN;Instrumentnamn;Instrumenttyp;Transaktionsdatum;Volym;Volymsenhet;Pris;Valuta;Handelsplats;Status"
        val a = "2026-11-21;Bolag AB;X;Anna Svensson;Erik Svensson;Styrelseledamot;Ja;Förvärv;SE0000000001;Bolag;Aktie;2026-11-20;100;Antal;10,5;SEK;NASDAQ;Aktuell"
        val b = "2026-11-21;Bolag AB;X;Berit Svensson;Erik Svensson;Styrelseledamot;Ja;Förvärv;SE0000000001;Bolag;Aktie;2026-11-20;50;Antal;10,5;SEK;NASDAQ;Aktuell"
        val c = "2026-11-21;Bolag AB;X;Svensson Invest AB;Erik Svensson;Styrelseledamot;Ja;Förvärv;SE0000000001;Bolag;Aktie;2026-11-20;50;Antal;10,5;SEK;NASDAQ;Aktuell"
        val l = EuInsider.schwedenLesen(listOf(kopf, a, b, c).joinToString("\n"))
        assertEquals(3, l.size)
        assertEquals(2, l.count { it.p == Nahestehend.PLATZHALTER })
        assertTrue(l.any { it.p == "Svensson Invest AB" })
        assertTrue(l.none { it.p.contains("Anna") || it.p.contains("Berit") })
        assertEquals(2, l.filter { it.p == Nahestehend.PLATZHALTER }.map { it.pk }.distinct().size)
    }
}
