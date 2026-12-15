package app.tryfolio.engine

import app.tryfolio.i18n.Runde15Texte
import app.tryfolio.market.AchtK
import app.tryfolio.market.KonzernQuellen
import app.tryfolio.market.SecInsider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 15: ETF-Bestand mit Kuerzel fuer jede Position (Gattungen), Abgaenge und Fuehrung (Intel-aehnlicher Datensatz),
// Einstiegskurse ohne pruefbaren Preis, Rest in Prozent, Namen aus Meldungen.
class Fassung081R15Test {

    // ------------------------------------------------------------ N-PORT: Kuerzel je Position

    private fun pos(name: String, titel: String, cusip: String, anteil: Double, isin: String = "") =
        NportBestand.Position(name, titel, isin, cusip, anteil, "EC", 1_000.0)

    @Test fun isinAusCusipRechnetDiePruefziffer() {
        assertEquals("US0378331005", NportBestand.isinAusCusip("037833100"))
        assertEquals("US02079K3059", NportBestand.isinAusCusip("02079K305"))
        assertEquals("US02079K1079", NportBestand.isinAusCusip("02079K107"))
        assertEquals("US0846707026", NportBestand.isinAusCusip("084670702"))
        assertNull(NportBestand.isinAusCusip("N/A"))
        assertNull(NportBestand.isinAusCusip("000000000"))
    }

    @Test fun alleGattungenBekommenEinKuerzelOhneIsinInDerMeldung() {
        // Meldung ohne ISIN: CUSIP oder Klasse im Titel entscheiden, der Name allein trifft in der App nichts Eindeutiges
        val e = NportBestand.Ergebnis(
            "Test Fund", "S1", "2026-06-30",
            listOf(
                pos("ALPHABET INC", "ALPHABET INC-CL A", "02079K305", 4.0),
                pos("ALPHABET INC", "ALPHABET INC-CL C", "02079K107", 3.0),
                // ohne CUSIP: Name und Klasse
                pos("BERKSHIRE HATHAWAY INC", "BERKSHIRE HATHAWAY INC-CL B", "", 2.0),
                pos("FOX CORP", "FOX CORP-CLASS A", "", 0.2),
                pos("FOX CORP", "FOX CORP-CLASS B", "", 0.1),
                pos("NEWS CORP", "NEWS CORP-CLASS A", "", 0.1),
                pos("NEWS CORP", "NEWS CORP-CLASS B", "", 0.05),
                pos("APPLE INC", "APPLE INC", "037833100", 6.0),
            ),
        )
        // Der Name allein ergibt fuer die Gattungen dasselbe Kuerzel: es darf nicht fuer beide gelten
        val symbole = mapOf("ALPHABET INC" to "GOOGL", "BERKSHIRE HATHAWAY INC" to "BRK-B", "FOX CORP" to "FOXA", "NEWS CORP" to "NWSA", "APPLE INC" to "AAPL")
        val k = NportBestand.komponenten(e, symbole, emptyMap())
        assertEquals(8, k.size)
        val nachTitel = NportBestand.aktien(e).zip(k)
        fun s(titel: String) = nachTitel.first { it.first.titel == titel }.second.symbol
        assertEquals("GOOGL", s("ALPHABET INC-CL A"))
        assertEquals("GOOG", s("ALPHABET INC-CL C"))
        assertEquals("BRK-B", s("BERKSHIRE HATHAWAY INC-CL B"))
        assertEquals("FOXA", s("FOX CORP-CLASS A"))
        assertEquals("FOX", s("FOX CORP-CLASS B"))
        assertEquals("NWSA", s("NEWS CORP-CLASS A"))
        assertEquals("NWS", s("NEWS CORP-CLASS B"))
        assertEquals("AAPL", s("APPLE INC"))
        // Jede Position hat ein Kuerzel
        assertTrue(k.all { it.symbol.isNotBlank() })
        // Die ISIN aus der CUSIP geht an die Komponente (spaetere Aufloesung ueber die ISIN)
        assertEquals("US02079K3059", k.first { it.name.endsWith("A") }.isin)
    }

    @Test fun gattungMitMehrfachemNamenOhneKennungBleibtOhneKuerzelStattFalsch() {
        val e = NportBestand.Ergebnis("F", "S", "2026-06-30", listOf(pos("ACME CORP", "ACME CORP-CL A", "", 1.0), pos("ACME CORP", "ACME CORP-CL B", "", 1.0), pos("OTHER INC", "OTHER INC", "", 1.0)))
        val k = NportBestand.komponenten(e, mapOf("ACME CORP" to "ACM", "OTHER INC" to "OTH"), emptyMap())
        assertEquals(listOf("", "", "OTH"), k.map { it.symbol }.let { l -> l })
    }

    @Test fun namenAusMeldungenOhneHaengendenStrichUndGattungsrest() {
        assertEquals("Netskope", NportBestand.kurzname("Netskope Inc Ordinary Shares -"))
        assertEquals("Rubrik", NportBestand.kurzname("Rubrik Inc Class A Shares"))
        assertEquals("Eli Lilly", NportBestand.kurzname("Eli Lilly & Co"))
    }

    @Test fun anleihenListeHatKeineHeatmap() {
        assertTrue(NportBestand.anleihenListe(listOf("DE000F2HLQH2", "AB INBEV 16/28 MTN", "JPMORG.CHASE 22/30 FLR", "BNP 1.5% 2031")))
        assertFalse(NportBestand.anleihenListe(listOf("Apple", "Microsoft", "Nvidia", "Alphabet A")))
    }

    // ------------------------------------------------------------ Rest in Prozent

    @Test fun restRundetSoDassDieGezeigteSummeHundertErgibt() {
        val p = (1..10).map { Durchschau.Position("S$it", "Name $it", 0.00115) }
        val k = EtfStreuung.kennzahlen(p)!!
        // 10 mal 0,115 Prozent = 1,15 Prozent: gerundet 1,2; der Rest 98,8, nicht 98,9
        assertEquals(98.8, EtfStreuung.restProzent(k), 1e-9)
    }

    // ------------------------------------------------------------ Warnzeichen: Interims-Doppelspitze endet, die Person bleibt

    private fun html(vararg absaetze: String) = "<html><head><title>8-K</title></head><body>" + absaetze.joinToString("") { "<p>$it</p>" } + "</body></html>"

    @Test fun endeEinerInterimsDoppelspitzeIstKeinAbgangDesCeo() {
        val d = html(
            "<b>Item 5.02</b> Departure of Directors or Certain Officers; Election of Directors; Appointment of Certain Officers; Compensatory Arrangements of Certain Officers",
            "On March 12, 2025, Example Corp (the Company) announced that Tia Tester has been appointed Chief Executive Officer effective March 18, 2025. As a result, Fred Finanz and Bea Bereich will no longer serve as interim co-Chief Executive Officers of the Company. Mr. Finanz will continue to serve as Executive Vice President and Chief Financial Officer.",
            "<b>Item 9.01</b> Financial Statements and Exhibits",
        )
        assertEquals(AchtK.Rolle.KEINE, AchtK.rolleLesen(d, "Example Corp"))
        // Ein echter Abgang des Finanzchefs im selben Dokument bleibt ein Abgang
        val echt = html("<b>Item 5.02</b> Departure", "On May 1, 2025, Fred Finanz resigned as Chief Financial Officer of the Company.", "<b>Item 9.01</b>")
        assertEquals(AchtK.Rolle.CFO, AchtK.rolleLesen(echt, "Example Corp"))
    }

    // ------------------------------------------------------------ Fuehrung eines Intel-aehnlichen Werts

    private fun g(p: String, r: String, t: String, d: String) =
        SecInsider.Geschaeft(a = "0001-$p-$d", k = "XYZ", e = "Xyz Corp", p = p, r = r, t = t, kauf = false, d = d)

    private val meldungen = listOf(
        g("Nina Neu", "S", "Chief Executive Officer", "2026-05-02"),
        g("Bea Bereich", "F", "CEO, Foo Products", "2026-04-01"),
        g("Anton Alt", "A", "", "2024-09-01"),
    ) + listOf("Ede Eins", "Zoe Zwei", "Dan Drei", "Vic Vier", "Fay Fuenf", "Sam Sechs").map { g(it, "A", "", "2026-03-15") }

    @Test fun ausgeschiedeneNachAltemUndNachAbgangsmeldung() {
        val aus = KonzernQuellen.ausgeschiedene(meldungen, "XYZ", listOf("Gus Gone" to "2025-03-01", "Nina Neu" to "2026-01-01", "Ede Eins" to "2025-01-01"))
        // Alt Anton: juengste Meldung mehr als 18 Monate vor der juengsten des Werts
        assertTrue(aus.any { Konzern.gleichePerson(it, "Anton Alt") })
        // Gus Gone: Abgangsmeldung, nie ein Form 4
        assertTrue(aus.any { Konzern.gleichePerson(it, "Gus Gone") })
        // Nina Neu und Ede Eins haben nach dem Tag der Abgangsmeldung noch gemeldet: sie bleiben
        assertFalse(aus.any { Konzern.gleichePerson(it, "Nina Neu") })
        assertFalse(aus.any { Konzern.gleichePerson(it, "Ede Eins") })
    }

    @Test fun nachWikidataUndMeldungenGibtEsGenauEinenCeoUndKeinenAusgeschiedenen() {
        val sec = Runde9a.sekCeoBereinigt(KonzernQuellen.fuehrungAusMeldungen(meldungen, "XYZ"))
        val aus = KonzernQuellen.ausgeschiedene(meldungen, "XYZ")
        // Wikidata fuehrt den frueheren Chef als CEO und Mitglied ohne Enddatum, dazu die neue Chefin
        val wd = listOf(
            Konzern.Person("Anton Alt", rollen = listOf(Konzern.Rolle.CEO, Konzern.Rolle.MITGLIED), seit = "2021"),
            Konzern.Person("Nina Neu", rollen = listOf(Konzern.Rolle.CEO, Konzern.Rolle.MITGLIED), seit = "2022"),
        )
        val leitung = Runde9a.genauEinCeo(Konzern.personenZusammen(Runde9a.leitungAbgleich(wd, sec, aus), sec))
        assertEquals(listOf("Nina Neu"), leitung.filter { Konzern.Rolle.CEO in it.rollen }.map { it.name })
        assertTrue(leitung.none { Konzern.gleichePerson(it.name, "Anton Alt") })
        // Bea Bereich bleibt als Mitglied der Fuehrung, nicht als CEO
        assertTrue(leitung.any { Konzern.gleichePerson(it.name, "Bea Bereich") && Konzern.Rolle.CEO !in it.rollen })
        // Der Kopf nennt die Chefin
        assertEquals("Nina Neu", Konzern.ceo(leitung)?.name)
    }

    @Test fun ohneReinenChefInDenMeldungenGewinntDerCeoAusWikidataGegenDenBereichschef() {
        val sec = Runde9a.sekCeoBereinigt(listOf(Konzern.Person("Bea Bereich", rollen = listOf(Konzern.Rolle.CEO), titel = "CEO, Foo Products")))
        val wd = listOf(Konzern.Person("Tia Tester", rollen = listOf(Konzern.Rolle.CEO, Konzern.Rolle.MITGLIED), seit = "2025"))
        val leitung = Runde9a.genauEinCeo(Konzern.personenZusammen(Runde9a.leitungAbgleich(wd, sec), sec))
        assertEquals(listOf("Tia Tester"), leitung.filter { Konzern.Rolle.CEO in it.rollen }.map { it.name })
        // Co-CEOs (alle nur mit Teilbezeichnung) bleiben beide
        val co = listOf(
            Konzern.Person("Ann Alpha", rollen = listOf(Konzern.Rolle.CEO), titel = "Co-CEO"),
            Konzern.Person("Ben Beta", rollen = listOf(Konzern.Rolle.CEO), titel = "Co-CEO"),
        )
        assertEquals(2, Runde9a.genauEinCeo(co).count { Konzern.Rolle.CEO in it.rollen })
    }

    // ------------------------------------------------------------ Einstiegskurse: nichts verschwindet

    @Test fun preisOhnePruefungStehtUnterKursNichtVergleichbarStattZuVerschwinden() {
        val tag = 20_000L
        fun kauf(person: String, symbol: String, preis: Double) = CopyUebersicht.Geschaeft(person, symbol, symbol, true, tag, 10_000.0, preis)
        val geschaefte = listOf(
            kauf("p1", "NOSPLIT", 10_000.0),   // kein Schlusskurs, keine Splitdaten, Preis gegen heute minus 99 Prozent
            kauf("p1", "PRUEFBAR", 100.0),     // Schlusskurs da und gleich dem Preis
            kauf("p1", "NURLEICHT", 130.0),    // kein Schlusskurs, keine Splitdaten, nur 23 Prozent im Minus
        )
        val e = CopyUebersicht.einstiege(
            geschaefte, kurs = { s, _ -> if (s == "PRUEFBAR") 100.0 else null }, aktuell = { 100.0 },
            faktor = { _, _, _ -> 1.0 }, splitBekannt = { it == "PRUEFBAR" },
        )
        val ab = CopyUebersicht.abschlaege(e.gehalten)
        val aufteilung = Runde11.aufteilen(ab)
        // Nichts verschwindet: jeder Wert steht in der Rangliste oder im Abschnitt "nicht vergleichbar"
        assertEquals(setOf("NOSPLIT", "NURLEICHT"), aufteilung.nichtVergleichbar.map { it.symbol }.toSet())
        assertTrue(aufteilung.rangliste.none { it.ungeprueft })
        // PRUEFBAR: Preis gleich Kurs, kein Abschlag, steht in keiner Liste (kein Verlust gegen den Einstieg)
        assertTrue(ab.none { it.symbol == "PRUEFBAR" })
    }

    @Test fun anzahlImAbschnittKennztEinzahl() {
        assertEquals("1 Wert", app.tryfolio.i18n.Runde11Texte.t("nv.anzahlEins"))
        assertEquals("2 Werte", app.tryfolio.i18n.Runde11Texte.t("nv.anzahl", "2"))
    }

    // ------------------------------------------------------------ Order: der getippte Preis bleibt

    @Test fun orderBehaeltDenGetipptenPreisBeiMengenAenderungUndVerliertIhnBeiNeuemPreis() {
        val now = 1_772_600_000_000L
        val o = app.tryfolio.data.Order(
            "o", "K", "Kfirma", "K", app.tryfolio.data.Side.BUY, app.tryfolio.data.OrderType.LIMIT, 1.0, 273.5, createdAt = now,
            limitAnzeige = 300.0, limitWaehrung = "USD",
        )
        val acc = Trading.placeOrder(app.tryfolio.data.Account(cash = 1000.0), o)
        val gleich = Trading.orderAendern(acc, "o", 2.0, 273.5, 0.0, app.tryfolio.data.Validity.GTC, now).account.orders.single()
        assertEquals(300.0, gleich.limitAnzeige, 1e-9)
        assertEquals("USD", gleich.limitWaehrung)
        val neu = Trading.orderAendern(acc, "o", 1.0, 270.0, 0.0, app.tryfolio.data.Validity.GTC, now).account.orders.single()
        assertEquals(0.0, neu.limitAnzeige, 1e-9)
        assertEquals("", neu.limitWaehrung)
    }

    // ------------------------------------------------------------ Texte

    @Test fun texteDerRunde15SindInBeidenSprachenVorhanden() {
        assertEquals(Runde15Texte.schluessel(true), Runde15Texte.schluessel(false))
        assertEquals(app.tryfolio.i18n.Runde11Texte.schluessel(true), app.tryfolio.i18n.Runde11Texte.schluessel(false))
    }

    // ------------------------------------------------------------ Kette der Nasdaq allein

    @Test fun nasdaqKetteAlsErsatzFuerDieErsteQuelle() {
        val jetzt = 1_800_000_000L
        val tag = 86_400L
        val verfall = (jetzt / tag + 10) * tag
        val m = mapOf(
            NasdaqGriechen.Schluessel(verfall, 10_000L, true) to NasdaqKette.Zeile(5.0, 4.9, 5.1, 120L, 900L),
            NasdaqGriechen.Schluessel(verfall, 10_000L, false) to NasdaqKette.Zeile(4.0, 3.9, 4.1, 80L, 700L),
            NasdaqGriechen.Schluessel(verfall, 20_000L, true) to NasdaqKette.Zeile(0.0, 0.0, 0.0, 0L, 0L),
        )
        val k = NasdaqKette.alsKontrakte(100.0, m, jetzt)
        assertEquals(2, k.size)
        assertEquals(100.0, k[0].strike, 1e-9)
        assertTrue(k.any { it.call && it.umsatz == 120L && it.offen == 900L })
        val u = Optionsanalyse.umsatz(k, jetzt)
        assertEquals(120L, u.calls)
        assertEquals(80L, u.puts)
    }
}
