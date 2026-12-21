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

// round 15: ETF holdings with ticker for every position (share classes), departures and leadership (Intel-like data set),
// entry prices without checkable price, rest in percent, names from filings.
class Fassung081R15Test {

    // ------------------------------------------------------------ N-PORT: ticker per position

    private fun positionOrValue(name: String, titel: String, cusip: String, anteil: Double, isin: String = "") =
        NportBestand.Position(name, titel, isin, cusip, anteil, "EC", 1_000.0)

    @Test fun isinFromCusipComputesCheckDigit() {
        assertEquals("US0378331005", NportBestand.isinFromCusip("037833100"))
        assertEquals("US02079K3059", NportBestand.isinFromCusip("02079K305"))
        assertEquals("US02079K1079", NportBestand.isinFromCusip("02079K107"))
        assertEquals("US0846707026", NportBestand.isinFromCusip("084670702"))
        assertNull(NportBestand.isinFromCusip("N/A"))
        assertNull(NportBestand.isinFromCusip("000000000"))
    }

    @Test fun allShareClassesGetTickerWithoutIsinInFiling() {
        // filing without ISIN: CUSIP or class in the title decide, the name alone matches nothing unambiguous in the app
        val e = NportBestand.Ergebnis(
            "Test Fund", "S1", "2026-06-30",
            listOf(
                positionOrValue("ALPHABET INC", "ALPHABET INC-CL A", "02079K305", 4.0),
                positionOrValue("ALPHABET INC", "ALPHABET INC-CL C", "02079K107", 3.0),
                // without CUSIP: name and class
                positionOrValue("BERKSHIRE HATHAWAY INC", "BERKSHIRE HATHAWAY INC-CL B", "", 2.0),
                positionOrValue("FOX CORP", "FOX CORP-CLASS A", "", 0.2),
                positionOrValue("FOX CORP", "FOX CORP-CLASS B", "", 0.1),
                positionOrValue("NEWS CORP", "NEWS CORP-CLASS A", "", 0.1),
                positionOrValue("NEWS CORP", "NEWS CORP-CLASS B", "", 0.05),
                positionOrValue("APPLE INC", "APPLE INC", "037833100", 6.0),
            ),
        )
        // the name alone yields the same ticker for the share classes: it must not apply to both
        val symbole = mapOf("ALPHABET INC" to "GOOGL", "BERKSHIRE HATHAWAY INC" to "BRK-B", "FOX CORP" to "FOXA", "NEWS CORP" to "NWSA", "APPLE INC" to "AAPL")
        val k = NportBestand.holdingComponents(e, symbole, emptyMap())
        assertEquals(8, k.size)
        val nachTitel = NportBestand.stocksOf(e).zip(k)
        fun s(titel: String) = nachTitel.first { it.first.titel == titel }.second.symbol
        assertEquals("GOOGL", s("ALPHABET INC-CL A"))
        assertEquals("GOOG", s("ALPHABET INC-CL C"))
        assertEquals("BRK-B", s("BERKSHIRE HATHAWAY INC-CL B"))
        assertEquals("FOXA", s("FOX CORP-CLASS A"))
        assertEquals("FOX", s("FOX CORP-CLASS B"))
        assertEquals("NWSA", s("NEWS CORP-CLASS A"))
        assertEquals("NWS", s("NEWS CORP-CLASS B"))
        assertEquals("AAPL", s("APPLE INC"))
        // every position has a ticker
        assertTrue(k.all { it.symbol.isNotBlank() })
        // the ISIN from the CUSIP goes to the component (later resolution via the ISIN)
        assertEquals("US02079K3059", k.first { it.name.endsWith("A") }.isin)
    }

    @Test fun ambiguousShareClassStaysWithoutTickerInsteadOfWrong() {
        val e = NportBestand.Ergebnis("F", "S", "2026-06-30", listOf(positionOrValue("ACME CORP", "ACME CORP-CL A", "", 1.0), positionOrValue("ACME CORP", "ACME CORP-CL B", "", 1.0), positionOrValue("OTHER INC", "OTHER INC", "", 1.0)))
        val k = NportBestand.holdingComponents(e, mapOf("ACME CORP" to "ACM", "OTHER INC" to "OTH"), emptyMap())
        assertEquals(listOf("", "", "OTH"), k.map { it.symbol }.let { l -> l })
    }

    @Test fun namesFromFilingsWithoutTrailingDashAndClassRemnant() {
        assertEquals("Netskope", NportBestand.shortSecurityName("Netskope Inc Ordinary Shares -"))
        assertEquals("Rubrik", NportBestand.shortSecurityName("Rubrik Inc Class A Shares"))
        assertEquals("Eli Lilly", NportBestand.shortSecurityName("Eli Lilly & Co"))
    }

    @Test fun bondListHasNoHeatmap() {
        assertTrue(NportBestand.isBondList(listOf("DE000F2HLQH2", "AB INBEV 16/28 MTN", "JPMORG.CHASE 22/30 FLR", "BNP 1.5% 2031")))
        assertFalse(NportBestand.isBondList(listOf("Apple", "Microsoft", "Nvidia", "Alphabet A")))
    }

    // ------------------------------------------------------------ rest in percent

    @Test fun remainderRoundsSoShownSumIsHundred() {
        val p = (1..10).map { Durchschau.Position("S$it", "Name $it", 0.00115) }
        val k = EtfStreuung.metricsFor(p)!!
        // 10 times 0.115 percent = 1.15 percent: rounded 1.2; the rest 98.8, not 98.9
        assertEquals(98.8, EtfStreuung.remainderPercent(k), 1e-9)
    }

    // ------------------------------------------------------------ warning signs: interim dual leadership ends, the person stays

    private fun html(vararg absaetze: String) = "<html><head><title>8-K</title></head><body>" + absaetze.joinToString("") { "<p>$it</p>" } + "</body></html>"

    @Test fun endOfInterimDualLeadershipIsNoCeoDeparture() {
        val d = html(
            "<b>Item 5.02</b> Departure of Directors or Certain Officers; Election of Directors; Appointment of Certain Officers; Compensatory Arrangements of Certain Officers",
            "On March 12, 2025, Example Corp (the Company) announced that Tia Tester has been appointed Chief Executive Officer effective March 18, 2025. As a result, Fred Finanz and Bea Bereich will no longer serve as interim co-Chief Executive Officers of the Company. Mr. Finanz will continue to serve as Executive Vice President and Chief Financial Officer.",
            "<b>Item 9.01</b> Financial Statements and Exhibits",
        )
        assertEquals(AchtK.Rolle.KEINE, AchtK.parseRole(d, "Example Corp"))
        // a real departure of the CFO in the same document stays a departure
        val echt = html("<b>Item 5.02</b> Departure", "On May 1, 2025, Fred Finanz resigned as Chief Financial Officer of the Company.", "<b>Item 9.01</b>")
        assertEquals(AchtK.Rolle.CFO, AchtK.parseRole(echt, "Example Corp"))
    }

    // ------------------------------------------------------------ leadership of an Intel-like stock

    private fun g(p: String, r: String, t: String, d: String) =
        SecInsider.Geschaeft(a = "0001-$p-$d", k = "XYZ", e = "Xyz Corp", p = p, r = r, t = t, kauf = false, d = d)

    private val meldungen = listOf(
        g("Nina Neu", "S", "Chief Executive Officer", "2026-05-02"),
        g("Bea Bereich", "F", "CEO, Foo Products", "2026-04-01"),
        g("Anton Alt", "A", "", "2024-09-01"),
    ) + listOf("Ede Eins", "Zoe Zwei", "Dan Drei", "Vic Vier", "Fay Fuenf", "Sam Sechs").map { g(it, "A", "", "2026-03-15") }

    @Test fun departedByAgeAndByDepartureFiling() {
        val aus = KonzernQuellen.departedPersons(meldungen, "XYZ", listOf("Gus Gone" to "2025-03-01", "Nina Neu" to "2026-01-01", "Ede Eins" to "2025-01-01"))
        // Alt Anton: latest filing more than 18 months before the stock's latest
        assertTrue(aus.any { Konzern.isSamePerson(it, "Anton Alt") })
        // Gus Gone: departure filing, never a Form 4
        assertTrue(aus.any { Konzern.isSamePerson(it, "Gus Gone") })
        // Nina Neu and Ede Eins have still filed after the day of the departure notice: they stay
        assertFalse(aus.any { Konzern.isSamePerson(it, "Nina Neu") })
        assertFalse(aus.any { Konzern.isSamePerson(it, "Ede Eins") })
    }

    @Test fun exactlyOneCeoAndNoDepartedAfterWikidataAndFilings() {
        val sec = Runde9a.cleanedSecCeo(KonzernQuellen.managementFromFilings(meldungen, "XYZ"))
        val aus = KonzernQuellen.departedPersons(meldungen, "XYZ")
        // Wikidata lists the former chief as CEO and member without end date, plus the new chief
        val wd = listOf(
            Konzern.Person("Anton Alt", rollen = listOf(Konzern.Rolle.CEO, Konzern.Rolle.MITGLIED), seit = "2021"),
            Konzern.Person("Nina Neu", rollen = listOf(Konzern.Rolle.CEO, Konzern.Rolle.MITGLIED), seit = "2022"),
        )
        val leitung = Runde9a.exactlyOneCeo(Konzern.mergePeople(Runde9a.reconcileLeadership(wd, sec, aus), sec))
        assertEquals(listOf("Nina Neu"), leitung.filter { Konzern.Rolle.CEO in it.rollen }.map { it.name })
        assertTrue(leitung.none { Konzern.isSamePerson(it.name, "Anton Alt") })
        // Bea Bereich stays as a member of the leadership, not as CEO
        assertTrue(leitung.any { Konzern.isSamePerson(it.name, "Bea Bereich") && Konzern.Rolle.CEO !in it.rollen })
        // the header names the female chief
        assertEquals("Nina Neu", Konzern.ceo(leitung)?.name)
    }

    @Test fun withoutPlainCeoInFilingsWikidataCeoBeatsDivisionHead() {
        val sec = Runde9a.cleanedSecCeo(listOf(Konzern.Person("Bea Bereich", rollen = listOf(Konzern.Rolle.CEO), titel = "CEO, Foo Products")))
        val wd = listOf(Konzern.Person("Tia Tester", rollen = listOf(Konzern.Rolle.CEO, Konzern.Rolle.MITGLIED), seit = "2025"))
        val leitung = Runde9a.exactlyOneCeo(Konzern.mergePeople(Runde9a.reconcileLeadership(wd, sec), sec))
        assertEquals(listOf("Tia Tester"), leitung.filter { Konzern.Rolle.CEO in it.rollen }.map { it.name })
        // co-CEOs (all only with partial title) both stay
        val co = listOf(
            Konzern.Person("Ann Alpha", rollen = listOf(Konzern.Rolle.CEO), titel = "Co-CEO"),
            Konzern.Person("Ben Beta", rollen = listOf(Konzern.Rolle.CEO), titel = "Co-CEO"),
        )
        assertEquals(2, Runde9a.exactlyOneCeo(co).count { Konzern.Rolle.CEO in it.rollen })
    }

    // ------------------------------------------------------------ entry prices: nothing disappears

    @Test fun unverifiedPriceIsListedAsNotComparable() {
        val tag = 20_000L
        fun purchaseOf(person: String, symbol: String, preis: Double) = CopyUebersicht.Geschaeft(person, symbol, symbol, true, tag, 10_000.0, preis)
        val geschaefte = listOf(
            purchaseOf("p1", "NOSPLIT", 10_000.0),   // no closing price, no split data, price against today minus 99 percent
            purchaseOf("p1", "PRUEFBAR", 100.0),     // closing price there and equal to the price
            purchaseOf("p1", "NURLEICHT", 130.0),    // no closing price, no split data, only 23 percent down
        )
        val e = CopyUebersicht.entryPoints(
            geschaefte, kurs = { s, _ -> if (s == "PRUEFBAR") 100.0 else null }, aktuell = { 100.0 },
            faktor = { _, _, _ -> 1.0 }, splitBekannt = { it == "PRUEFBAR" },
        )
        val ab = CopyUebersicht.discounts(e.gehalten)
        val aufteilung = Runde11.splitByActivity(ab)
        // nothing disappears: every stock is in the ranking or in the section "nicht vergleichbar" (not comparable)
        assertEquals(setOf("NOSPLIT", "NURLEICHT"), aufteilung.nichtVergleichbar.map { it.symbol }.toSet())
        assertTrue(aufteilung.rangliste.none { it.ungeprueft })
        // PRUEFBAR: price equals quote, no discount, is in no list (no loss against the entry)
        assertTrue(ab.none { it.symbol == "PRUEFBAR" })
    }

    @Test fun sectionCountKnowsSingular() {
        assertEquals("1 Wert", app.tryfolio.i18n.Runde11Texte.t("nv.anzahlEins"))
        assertEquals("2 Werte", app.tryfolio.i18n.Runde11Texte.t("nv.anzahl", "2"))
    }

    // ------------------------------------------------------------ order: the typed price stays

    @Test fun orderKeepsTypedPriceOnQuantityChangeAndLosesItOnNewPrice() {
        val now = 1_772_600_000_000L
        val o = app.tryfolio.data.Order(
            "o", "K", "Kfirma", "K", app.tryfolio.data.Side.BUY, app.tryfolio.data.OrderType.LIMIT, 1.0, 273.5, createdAt = now,
            limitAnzeige = 300.0, limitWaehrung = "USD",
        )
        val acc = Trading.placeOrder(app.tryfolio.data.Account(cash = 1000.0), o)
        val gleich = Trading.modifyOrder(acc, "o", 2.0, 273.5, 0.0, app.tryfolio.data.Validity.GTC, now).account.orders.single()
        assertEquals(300.0, gleich.limitAnzeige, 1e-9)
        assertEquals("USD", gleich.limitWaehrung)
        val neu = Trading.modifyOrder(acc, "o", 1.0, 270.0, 0.0, app.tryfolio.data.Validity.GTC, now).account.orders.single()
        assertEquals(0.0, neu.limitAnzeige, 1e-9)
        assertEquals("", neu.limitWaehrung)
    }

    // ------------------------------------------------------------ Texts

    @Test fun round15TextsExistInBothLanguages() {
        assertEquals(Runde15Texte.keyOf(true), Runde15Texte.keyOf(false))
        assertEquals(app.tryfolio.i18n.Runde11Texte.keyOf(true), app.tryfolio.i18n.Runde11Texte.keyOf(false))
    }

    // ------------------------------------------------------------ Nasdaq chain alone

    @Test fun nasdaqChainAsFallbackForFirstSource() {
        val jetzt = 1_800_000_000L
        val tag = 86_400L
        val verfall = (jetzt / tag + 10) * tag
        val m = mapOf(
            NasdaqGriechen.Schluessel(verfall, 10_000L, true) to NasdaqKette.Zeile(5.0, 4.9, 5.1, 120L, 900L),
            NasdaqGriechen.Schluessel(verfall, 10_000L, false) to NasdaqKette.Zeile(4.0, 3.9, 4.1, 80L, 700L),
            NasdaqGriechen.Schluessel(verfall, 20_000L, true) to NasdaqKette.Zeile(0.0, 0.0, 0.0, 0L, 0L),
        )
        val k = NasdaqKette.toContracts(100.0, m, jetzt)
        assertEquals(2, k.size)
        assertEquals(100.0, k[0].strike, 1e-9)
        assertTrue(k.any { it.call && it.umsatz == 120L && it.offen == 900L })
        val u = Optionsanalyse.revenueOf(k, jetzt)
        assertEquals(120L, u.calls)
        assertEquals(80L, u.puts)
    }
}
