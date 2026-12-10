package app.tryfolio.engine

import app.tryfolio.engine.BullBear.Kennzahl
import app.tryfolio.engine.BullBear.Thema
import app.tryfolio.market.Gleichwerte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.84 Praezision der Waage: jede Fehleinordnung der Stichprobe (196 Werte, Schlagzeilen und Kennzahlen vom 27.11.2026) ist ein Testfall.
// Die Schlagzeilen stammen aus der Stichprobe, die Kennzahlen aus den abgerufenen Profilen (gerundet).
class Fassung084WaagePraezisionTest {
    private fun themen(t: String) = BullBear.themen(t).toSet()
    private fun themen(t: String, firma: String) = BullBear.themen(t, Gleichwerte.stamm(firma)).toSet()

    private fun ja(thema: Thema, vararg titel: String) {
        val fehlt = titel.filter { thema !in themen(it) }
        assertTrue("$thema nicht erkannt: $fehlt", fehlt.isEmpty())
    }

    private fun nein(thema: Thema, vararg titel: String) {
        val falsch = titel.filter { thema in themen(it) }
        assertTrue("$thema zu Unrecht erkannt: $falsch", falsch.isEmpty())
    }

    // ---- (b) nicht erkannte Meldungen

    @Test(timeout = 10000)
    fun zahlenUeberErwartungen() = ja(
        Thema.ZAHLEN,
        "Alcoa Beat Earnings, But Can It Escape the Aluminum Bears?",
        "AIG beats profit estimates on premium growth, investment income",
        "American International Group (AIG) Q3 Earnings and Revenues Top Estimates",
        "American sets new revenue records amid historic fuel cost pressure",
        "BP’s profits surge to record on high fuel prices",
        "Moderna Hits Five-Year High On Sales Beat; But The Real Story Is Still Its Cancer Vaccine",
        "Canadian Natural Resources Beats Profit Estimates on Higher Production",
        "GE Aerospace Keeps Beating Earnings, GE Stock Keeps Falling",
        "SoFi Reports Third Quarter 2026 with Record Net Revenue of \$1.4 Billion",
        "Verizon Delivers Record Breaking 3Q26",
        "Starkes Energiehandel auch im dritten Quartal: RWE schlägt Erwartungen",
        "Allianz-Quartalsgewinn liegt über Erwartungen, Prognose erhöht",
        "Henkel setzt mehr um als erwartet und erhöht Umsatzprognose",
        "BBVA verdient etwas mehr als erwartet",
        "ROUNDUP: Swiss Re überrascht mit Gewinnplus - Aktie auf höchstem Stand seit 2002",
    )

    @Test(timeout = 10000)
    fun prognoseAngehoben() = ja(
        Thema.PROGNOSE,
        "MUFG raises annual profit target, announces 200 billion yen buyback",
        "Energiekonzern Iberdrola erhöht erneut Gewinnziel - Stromgeschäft treibt",
        "Starkes Kreditgeschäft: KBC hebt nach Gewinnanstieg die Prognose für 2026 an",
        "ROUNDUP: Novartis hebt nach dem dritten Quartal die Gewinnprognose an",
        "ROUNDUP: Salzgitter erhöht Ergebnis-Prognose für 2026 erneut - Aktie gefragt",
        "Pfizer raises 2026 forecasts as Eliquis, cancer drugs drive third-quarter results",
        "ROUNDUP: Jenoptik wird etwas optimistischer für 2026",
        "AKTIE IM FOKUS: Novartis steigt vorbörslich gegen den Trend - Prognoseerhöhung",
    )

    @Test(timeout = 10000)
    fun warnungVerfehltOderGesenkt() = ja(
        Thema.WARNUNG,
        "ROUNDUP: Adyen kappt 2026er-Margenprognose - Aktie fällt zweistellig",
        "AKTIEN IM FOKUS: Bankensektor schwächelt - BBVA und ING verfehlen Erwartungen",
        "ROUNDUP: BBVA enttäuscht in der spanischen Heimat - Aktie verliert",
        "ROUNDUP: Novartis dämpft Mittelfristziel leicht - Pipeline soll Wachstum bringen",
        "ROUNDUP: FMC dämpft nach Gewinnrückgang die Jahresziele - Aktie legt dennoch zu",
        "Sunrun's \$1.5 Billion Financing Push: Can Its Storage Empire Offset A Cash Guidance Cut?",
        "ROUNDUP: VW-Rivale Stellantis rutscht wieder in die roten Zahlen - Aktie erholt",
        "AKTIE IM FOKUS: Suss nach Prognosesenkung zweistellig im Minus - Tief seit März",
    )

    @Test(timeout = 10000)
    fun abstufungAuchAufDeutschUndMitKursziel() = ja(
        Thema.ABSTUFUNG,
        "ANALYSE-FLASH: UBS senkt Adidas auf 'Sell' - Ziel leicht runter auf 156 Euro",
        "Barclays stuft Versicherer auf „negative“ ab – Allianz-Kursziel nur 385 Euro",
        "ANALYSE-FLASH: UBS senkt Aixtron auf 'Sell' - Ziel mehr als halbiert auf 24 Euro",
        "ANALYSE-FLASH: JPMorgan senkt Ziel für Aixtron auf 52,50 Euro - 'Overweight'",
        "ANALYSE-FLASH: Deutsche Bank senkt Ziel für Deutsche Telekom auf 35 Euro - 'Buy'",
        "ANALYSE-FLASH: Jefferies senkt Swiss Re auf 'Underperform' - Ziel 110 Franken",
        "ANALYSE-FLASH: Bernstein senkt Siemens Healthineers auf 'Market-Perform'",
        "Plug Power Jumps 11%, Reclaiming \$1 Despite UBS Target Cut",
        "BofA Securities Maintains The Toronto-Dominion Bank(TD.US) With Buy Rating, Cuts Target Price to \$133.86",
        "Morgan Stanley stuft Orange herab: Sorgen um Gewinnwachstum und steigende Verschuldung",
        "Norsk Hydro Aktie fällt: J.P. Morgan stuft wegen Gasrisiken in Brasilien ab",
    )

    @Test(timeout = 10000)
    fun aufstufungAuchAufDeutschUndMitKursziel() = ja(
        Thema.AUFSTUFUNG,
        "ANALYSE-FLASH: JPMorgan hebt Ziel für Adidas auf 230 Euro - 'Overweight'",
        "ANALYSE-FLASH: Deutsche Bank Research hebt Aixtron auf 'Buy' - Ziel 42 Euro",
        "Goldman Sachs stuft Iberdrola hoch: Gewinnwachstum und Netzinvestitionen als Treiber",
        "ANALYSE-FLASH: Goldman hebt Iberdrola auf 'Buy' - Ziel 25 Euro",
        "ANALYSE-FLASH: Jefferies hebt Ziel für Axa auf 53,50 Euro - 'Buy'",
        "Netzausbau als Wachstumstreiber: UBS stuft E.ON auf \"Kaufen\" hoch",
        "ANALYSE-FLASH: DZ Bank hebt fairen Wert für Allianz auf 508 Euro - 'Kaufen'",
        "ANALYSE-FLASH: JPMorgan hebt Ziel für Heidelberg Materials - 'Top Pick'",
    )

    @Test(timeout = 10000)
    fun belaessungOhneStufung() {
        nein(Thema.ABSTUFUNG, "ANALYSE-FLASH: JPMorgan belässt BNP Paribas auf 'Overweight' - Ziel 120 Euro", "Henkel erwartet deutlich steigende Materialpreise")
        nein(Thema.AUFSTUFUNG, "ANALYSE-FLASH: JPMorgan belässt BNP Paribas auf 'Overweight' - Ziel 120 Euro")
        nein(Thema.ABSTUFUNG, "Company cuts emissions targets for 2030")
        nein(Thema.WARNUNG, "Bank senkt Kursziel für die Aktie")
    }

    @Test(timeout = 10000)
    fun auftraegeMitUnterschiedlichenVerben() = ja(
        Thema.AUFTRAG,
        "Boeing lands \$7.4 billion China deal, its first major Chinese airline order since 2017",
        "Boeing Wins \$7.4 Billion Order in Biggest China Buy in Years",
        "Boeing lands 50-jet order in China’s largest purchase from the company in nearly a decade",
        "GE Wins Deal From Malaysia Aviation Group to Supply GEnx Engines",
        "GE Aerospace says it signs record \$12.9 billion deals at China expo",
        "General Electric (GE) Lands First GEnx Engine Order From Malaysia Aviation Group",
        "US Air Force awards Lockheed Martin \$694M hypersonic missile production contract",
        "Department of War and Lockheed Martin Finalize Landmark 10-Year F-35 Deal, Securing \$7B in Private Investment",
        "Meta Platforms Just Partnered With Walmart. Here's Why Investors Should Pay Attention",
        "AKTIEN IM FOKUS: Siemens und ABB schwach trotz Rekordaufträgen der Schweizer",
    )

    @Test(timeout = 10000)
    fun keinAuftragBeiSchnaeppchen() = nein(
        Thema.AUFTRAG,
        "Get an RTX 5060 prebuilt for just \$750 in deal that seems too good to be true",
        "Best Black Friday deals: Save on Disney+, HBO Max, Costco memberships, Nintendo Switch, and more",
        "NVIDIA goes full Grinch with its Holiday promotion, offering no RTX 50 GPUs at MSRP",
    )

    @Test(timeout = 10000)
    fun zulassungAuchMitAnderenWoertern() = ja(
        Thema.ZULASSUNG,
        "What Does GSK (LSE:GSK) FDA Lung Cancer Approval Change For Investors?",
        "GSK (LSE:GSK) Wins EMA Panel Backing For Bexsero Booster From Age 10",
        "Moderna's mRNA flu and flu-COVID combo vaccines are now approved by Health Canada",
    )

    @Test(timeout = 10000)
    fun studieMitGutemErgebnis() = ja(
        Thema.STUDIE_POSITIV,
        "Amgen drug combined with immunotherapy extends survival in lung cancer trial",
        "Amgen says drug combo cuts risk of death by 58% in patients with aggressive lung cancer",
        "GSK Bolsters Ultra-Long-Acting Biologic Portfolio With Encouraging Trial Win",
        "GSK's Twice-Yearly Exdensur Outshines Monthly Nucala in EGPA Study",
        "Merck's TROP2 ADC extends survival in pivotal gastroesophageal cancer trial",
        "Novartis: Rhapsido zeigt anhaltende Wirkung bei chronischer Nesselsucht",
        "CRISPR Therapeutics’ Gene Editor Shows Promise in Early-Stage Severe Hypertriglyceridemia Trial",
    )

    @Test(timeout = 10000)
    fun studieGescheitertOderZulassungVerzoegert() {
        ja(
            Thema.STUDIE_NEGATIV,
            "Novartis legt potenziellen Blockbuster Pelacarsen nach gescheiterter Schlüsselstudie auf Eis",
            "VRTX Down as FDA Extends Review Timeline for Povetacicept BLA",
            "VRTX Tumbles After-Hours As FDA Delays Kidney Drug Decision; Rival VERA Surges",
            "Vertex povetacicept FDA decision extended to Feb. 28, 2027",
        )
        nein(Thema.STUDIE_NEGATIV, "Eli Lilly (LLY) Adds FDA Vision Warning To GLP 1 Drug Labels", "FDA approves Cogent’s drug for rare stomach cancer")
        nein(Thema.STUDIE_POSITIV, "Eli Lilly (LLY) Adds FDA Vision Warning To GLP 1 Drug Labels")
    }

    @Test(timeout = 10000)
    fun streikAberNichtLuftangriffOderEnde() {
        ja(
            Thema.STREIK,
            "IG Metall weitet Tarifkonflikt aus: 24-Stunden-Streiks bei Mercedes und BMW",
            "Tausende legen bei BMW und Thyssenkrupp in Leipzig die Arbeit nieder",
            "IG Metall Küste ruft auch für Dienstag zu Warnstreiks auf",
        )
        nein(
            Thema.STREIK,
            "Stocks open higher as Boeing plant strike ends",
            "Israeli air strike hits fuel depot",
            "Company strikes deal with union over wages",
            "Strike price of the options rises",
        )
    }

    @Test(timeout = 10000)
    fun kapitalerhoehungOhneAnleihen() {
        ja(
            Thema.KAPITALERHOEHUNG,
            "Hunton Advises on The Southern Company’s Equity Units Offering",
            "Hunton Advises on The Southern Company’s Common Stock ATM",
            "AMD Stocks Slip 1.75% After Filing Registers 337 Million Shares for Resale",
            "Konzern kündigt Kapitalerhöhung über 500 Millionen Euro an",
        )
        nein(Thema.KAPITALERHOEHUNG, "American Tower Corporation Prices Senior Notes Offering", "Diluted earnings per share rise to \$2.10", "American Tower registers two senior note issues on NYSE")
    }

    @Test(timeout = 10000)
    fun abschreibung() {
        ja(
            Thema.ABSCHREIBUNG,
            "BP braces for hit of up to \$4.5bn in pivot from green energy",
            "Bayer takes \$3 billion impairment on unit",
            "Konzern mit Milliardenabschreibung auf US-Geschäft",
        )
        nein(Thema.ABSCHREIBUNG, "New hearing impairment device wins approval")
    }

    @Test(timeout = 10000)
    fun strafenUndErmittlungen() {
        ja(
            Thema.ERMITTLUNG,
            "US hits Bank of America with \$1.2 billion fine, saying it violated money laundering, sanctions laws",
            "Bank of America fined \$1.2 billion by Treasury Department for violating money laundering and sanctions laws",
            "Warren asks DOJ to investigate Bank of America over money laundering violations",
            "Probe finds Chevron knowingly vented huge methane plume over WA's Pilbara",
            "Novartis: FDA untersucht nach Tumorfällen Risiko bei Zolgensma-Gentherapie",
        )
        nein(
            Thema.ERMITTLUNG,
            "DOJ closes NextEra-Dominion antitrust probe as state hearings continue",
            "NextEra Energy (NEE) Stock Looks Fairly Valued On Merger Probe Closure",
        )
    }

    @Test(timeout = 10000)
    fun klageAuchMitSueUndNichtBeiVergleich() {
        ja(Thema.KLAGE, "Shareholders Sue Alphabet (GOOGL) Over Gemini Chatbot Claims", "Suit alleges Louisiana land deal between SpaceX and ExxonMobil violates open meetings law")
        nein(
            Thema.KLAGE,
            "American Tower Announces Proposed Settlement of DISH/EchoStar Litigation",
            "American Tower confirms \$525m Dish settlement",
        )
        // Zahlt die Firma, bleibt es eine Belastung
        assertTrue(Thema.KLAGE in themen("Bank agrees to pay \$300 million to settle class action"))
    }

    @Test(timeout = 10000)
    fun rueckrufDatenleckAusfallAberNichtErinnern() {
        ja(
            Thema.RUECKRUF,
            "Allstate Outage Enters Third Day, Leaving Customers Locked Out",
            "Allstate suffers multiday tech outage ahead of Thanksgiving",
            "Bank of America CEO explains what is behind recent banking tech outages",
            "Barclays’ Best Egg unit discloses breach of 792,000 records",
        )
        nein(
            Thema.RUECKRUF,
            "'Like my arm was in an oven': Houston woman recalls venomous asp sting",
            "Philips gewinnt Rechtsstreit mit Aktionären um Rückruf von Schlafapnoe-Geräten",
        )
    }

    @Test(timeout = 10000)
    fun betrugNurMitBezugZurFirma() {
        ja(Thema.BILANZ, "CEO charged with securities fraud over inflated revenue", "Accounting fraud probe widens at supplier", "Bilanzbetrug bei Hersteller aufgedeckt")
        nein(Thema.BILANZ, "Top Court Orders HDFC, ICICI Banks To Grant Prosecution Sanction In Fraud Cases", "New fraud detection tool launched by bank")
    }

    @Test(timeout = 10000)
    fun personalChefwechsel() = ja(
        Thema.PERSONAL,
        "Fresenius Medical Care: Aktie bricht nach Ankündigung von Chefwechsel ein",
        "ROUNDUP: Adyens Co-Chef und Mitgründer Pieter van der Does geht zum Jahresende",
        "Adyen: Co-CEO Pieter van der Does tritt zum Jahresende ab",
        "UniCredit übernimmt – Commerzbank-Chefin Orlopp steht vor dem Aus",
    )

    @Test(timeout = 10000)
    fun stellenabbauUndWerksschliessung() {
        ja(
            Thema.STELLENABBAU,
            "Procter & Gamble plans supply chain workforce cuts as automation expands",
            "UBS streicht laut Insidern rund 200 Jobs in London - auch im Wealth Management",
            "ROUNDUP/Kreise: SAP erwägt Abbau wegen KI von rund 10 Prozent aller Stellen",
            "Stellantis legt wegen fehlender Teile vier französische Werke für mehrere Tage still",
        )
        // [0.84 Grenzfaelle] Abkommen gegen Werksschliessungen ist Abwehr, kein Stellenabbau
        nein(Thema.STELLENABBAU, "Stellantis: Filosa warnt vor Überkapazität in Europa, sucht Abkommen gegen Werksschließungen")
        nein(Thema.STELLENABBAU, "Ford Motor Co. officially producing Super Duty trucks at Oakville, Ont., assembly plant after retool")
    }

    // ---- (a) falsch zugeordnete Meldungen

    @Test(timeout = 10000)
    fun kiNurBeiNachfrageNichtBeiKursrueckgang() {
        nein(
            Thema.KI,
            "Arm Drops 20% in a Week as AI Chips Slide. CEO Rene Haas Has “Never Been More Confident”",
            "ASML, AT&S und BESI fallen: US-Regeln für KI-Chips belasten Europas Chipwerte",
            "These 2 AI Chip Stocks Are Down 36% to 39% From Their Highs. Here’s What History Says Happens Next.",
            "Bad News for Intel: Dell Says Companies Are “Deferring Their PC Purchases” for AI Servers",
            "Not Nvidia. Not Micron. If I Could Buy and Hold Only 1 Artificial Intelligence (AI) Semiconductor Stock Through 2030, This Would Be It.",
        )
        ja(Thema.KI, "Super Micro forecasts quarterly revenue above estimates on strong AI server demand", "ROUNDUP: KI-Boom treibt Chipausrüster ASML an - Aktie legt zu")
    }

    @Test(timeout = 10000)
    fun bewertungsartikelSindKeinePrognose() {
        nein(Thema.PROGNOSE, "Unilever (LSE:ULVR) Stock Sees Modest Fair Value Lift As Analysts Split On Outlook")
        nein(Thema.WARNUNG, "Ford (F) Stock Gets Fair Value Trim As Analysts Cut Targets On Cost And Execution Risk")
    }

    @Test(timeout = 10000)
    fun sammelmeldungZuStufungenSagtNichts() =
        nein(Thema.ABSTUFUNG, "Stock Grader Upgrades & Downgrades: MetLife, Allstate, Amazon")

    @Test(timeout = 10000)
    fun pleiteNurFuerDieFirmaSelbstUndNichtAlsFrage() {
        assertFalse(Thema.PLEITE in themen("Oracle Is Down 47% in 2026. Is There Really a “Reasonable Chance Oracle Goes Bankrupt”?"))
        assertFalse(Thema.PLEITE in themen("Bankrupt Dish Wireless Strikes \$525 Million Settlement Deal With American Tower", "American Tower Corporation"))
        assertTrue(Thema.PLEITE in themen("Dish Wireless files for bankruptcy"))
        assertTrue(Thema.PLEITE in themen("Spirit Airlines files for Chapter 11 bankruptcy", "Spirit Airlines"))
    }

    @Test(timeout = 10000)
    fun uebernahmeNurAlsZiel() {
        // Firma ist Kaeufer oder die Uebernahme ist gescheitert: kein Pluspunkt
        assertFalse(Thema.UEBERNAHME in themen("China blocks SoftBank’s \$5.4 billion ABB robot unit takeover", "SoftBank Group Corp."))
        assertFalse(Thema.UEBERNAHME in themen("AKTIEN IM FOKUS 2: Evonik bricht ein - BASF sagt Übernahme ab", "BASF SE"))
        assertFalse(Thema.UEBERNAHME in themen("BASF gibt Evonik-Übernahme auf, Evonik-Aktie erlebt Rekordabsturz", "BASF SE"))
        assertFalse(Thema.UEBERNAHME in themen("Canadian Natural Resources Limited Enters into Agreement to Acquire Advantage Energy Ltd.", "Canadian Natural Resources Limited"))
        assertFalse(Thema.UEBERNAHME in themen("Moody’s bestätigt Sanofi-Rating mit „Aa3“ – Ausblick wegen Insmed-Übernahme auf „negativ“ gesenkt", "Sanofi"))
        assertFalse(Thema.UEBERNAHME in themen("RBC startet Zurich Insurance mit \"Outperform\": US-Geschäft und Beazley-Übernahme als Kurstreiber", "Zurich Insurance Group AG"))
        assertFalse(Thema.UEBERNAHME in themen("SoftBank's Masayoshi explored \$1T buyout of SK Hynix - The Information", "SoftBank Group Corp."))
        // Firma ist das Ziel: bleibt ein Pluspunkt
        assertTrue(Thema.UEBERNAHME in themen("Übernahme der Commerzbank: Unicredit-Chef Orcel soll Aufsichtsratschef werden", "Commerzbank AG"))
        assertTrue(Thema.UEBERNAHME in themen("ANTA Sports schließt den Erwerb einer Beteiligung von 29,06 % an PUMA ab und wird zum größten Anteilseigner", "PUMA SE"))
        assertTrue(Thema.UEBERNAHME in themen("Aroundtown-Tochter Grand City Properties kauft 20 Prozent an LEG Immobilien", "LEG Immobilien SE"))
        // Ohne Firma bleibt das alte Verhalten
        assertTrue(Thema.UEBERNAHME in themen("Takeover talks confirmed"))
    }

    @Test(timeout = 10000)
    fun abgelehnteAngeboteBleibenEinAufschlag() {
        assertTrue(Thema.UEBERNAHME in themen("Wendy's rejects \$1.4 billion takeover proposal from Nelson Peltz’s Trian", "Wendy's Company"))
        assertTrue(Thema.UEBERNAHME in themen("Wendy's rejects \$1.4 billion takeover proposal from Nelson Peltz’s Trian"))
    }

    @Test(timeout = 10000)
    fun klaegerinUndAnalystSindNichtBetroffen() {
        assertFalse(Thema.KLAGE in themen("UnitedHealth sues US government over lowered Medicare Advantage star ratings", "UnitedHealth Group Incorporated"))
        assertTrue(Thema.KLAGE in themen("Shareholders sue UnitedHealth over disclosures", "UnitedHealth Group Incorporated"))
        assertFalse(Thema.ABSTUFUNG in themen("Barclays downgrades Partners Group as asset sales, redemptions weigh", "Barclays PLC"))
        assertFalse(Thema.ABSTUFUNG in themen("ANALYSE-FLASH: UBS senkt Adidas auf 'Sell' - Ziel leicht runter auf 156 Euro", "UBS Group AG"))
        assertTrue(Thema.ABSTUFUNG in themen("ANALYSE-FLASH: UBS senkt Adidas auf 'Sell' - Ziel leicht runter auf 156 Euro", "adidas AG"))
        assertFalse(Thema.ABSTUFUNG in themen("Goldman Sachs Cuts Samsung, SK hynix Price Targets by Up to 43%", "The Goldman Sachs Group, Inc."))
        assertTrue(Thema.ABSTUFUNG in themen("Goldman Sachs Cuts Samsung, SK hynix Price Targets by Up to 43%", "SK hynix Inc."))
    }

    // ---- (c) Meldungen einer anderen Firma oder zu Unrecht verworfen

    private fun zurFirma(name: String, symbol: String, vararg titel: String): List<String> =
        BullBear.zurFirma(titel.mapIndexed { i, t -> BullBear.Schlagzeile(t, 0L, "i$i") }, symbol, Gleichwerte.stamm(name)).map { it.titel }

    @Test(timeout = 10000)
    fun kurzformDesNamensGenuegtBeiAllgemeinemZweitwort() {
        val h = arrayOf("Hyundai Motor Company and Kia Chiefs Get a Vote of Confidence", "Hyundai recalls more than 94,000 vehicles over fire risk", "Tech rout deepens globally")
        assertEquals(listOf(h[0], h[1]), zurFirma("Hyundai Motor Company", "005380.KS", *h))
        assertTrue("Micron Stock Eyes Worst 2-Month Drop Since September 2001" in zurFirma("Micron Technology, Inc.", "MU", "Micron Technology (MU) Products Are Exempt", "Micron Stock Eyes Worst 2-Month Drop Since September 2001", "Noise"))
        assertTrue("Palantir reports booming U.S. commercial revenue growth" in zurFirma("Palantir Technologies Inc.", "PLTR", "Palantir Technologies (PLTR) Sees Net ETF Buying", "Palantir reports booming U.S. commercial revenue growth", "Noise"))
        assertTrue("Verizon Delivers Record Breaking 3Q26" in zurFirma("Verizon Communications Inc.", "VZ", "Verizon Communications Inc. stock outperforms", "Verizon Delivers Record Breaking 3Q26", "Noise"))
        assertTrue("Vertex povetacicept FDA decision extended" in zurFirma("Vertex Pharmaceuticals Incorporated", "VRTX", "Vertex Pharmaceuticals Incorporated (VRTX) CF Dominance", "Vertex povetacicept FDA decision extended", "Noise"))
    }

    @Test(timeout = 10000)
    fun vornameImNamenUndUndZeichen() {
        assertTrue("Lilly Deals Chief Says Obesity Giant Is Going All In on Cancer" in zurFirma("Eli Lilly and Company", "LLY", "Eli Lilly (LLY) Adds FDA Vision Warning", "Lilly Deals Chief Says Obesity Giant Is Going All In on Cancer", "Noise"))
        assertTrue("Procter & Gamble plans supply chain workforce cuts as automation expands" in zurFirma("The Procter & Gamble Company", "PG", "Procter & Gamble plans supply chain workforce cuts as automation expands", "Noise"))
        assertTrue("Merck scores US, German wins over Halozyme in Keytruda Qlex patent fight" in zurFirma("Merck & Co., Inc.", "MRK", "Merck (MRK) Stock May Be 40% Undervalued", "Merck scores US, German wins over Halozyme in Keytruda Qlex patent fight", "Noise"))
        assertTrue("Nestle gewinnt beim Wachstum an Tempo" in zurFirma("Nestlé S.A.", "NESN.SW", "Nestlé-Aktie: Das kannst du erwarten", "Nestle gewinnt beim Wachstum an Tempo", "Noise"))
        // Bank of America nennt sich nicht Bank of Japan
        assertFalse("Bank of Japan raises rates" in zurFirma("Bank of America Corporation", "BAC", "Bank of America issues blunt warning", "Bank of Japan raises rates"))
    }

    @Test(timeout = 10000)
    fun firmaNurAlsBezugGehoertZurAnderenFirma() {
        assertFalse("ROUNDUP/Starkes Halbleitergeschäft: ASML-Zulieferer Jenoptik erhöht Prognose" in zurFirma("ASML Holding N.V.", "ASML.AS", "ASML meldet Rekordumsatz", "ROUNDUP/Starkes Halbleitergeschäft: ASML-Zulieferer Jenoptik erhöht Prognose"))
        assertFalse("Grand City Properties erhöht Gewinnprognose nach LEG-Einstieg" in zurFirma("LEG Immobilien SE", "LEG.DE", "LEG Immobilien profitiert von höheren Mieten", "Grand City Properties erhöht Gewinnprognose nach LEG-Einstieg"))
        assertFalse("Walmart-owned Flipkart CEO Kalyan Krishnamurthy to step down" in zurFirma("Walmart Inc.", "WMT", "Walmart delivery drones are set to touch down", "Walmart-owned Flipkart CEO Kalyan Krishnamurthy to step down"))
    }

    // ---- (d) und (e) Kennzahlen je Branche

    private val jetzt = 1_800_000_000_000L
    private fun punkte(f: BullBear.Fakten) = BullBear.auswerten(f, emptyList(), jetzt).mapNotNull { it.kennzahl }.toSet()

    @Test(timeout = 10000)
    fun reitOhneSchuldenDividendeUndZyklus() {
        val k = punkte(BullBear.Fakten(branche = "Real Estate", industrie = "REIT - Specialty", kasse = 1.9e9, schulden = 45.3e9, marktwert = 85.6e9, ausschuettung = 1.008, gewinnMarge = 0.30))
        assertFalse(Kennzahl.SCHULDEN in k)
        assertFalse(Kennzahl.DIVIDENDE_UNGEDECKT in k)
        assertFalse(Kennzahl.ZYKLISCH in k)
        // Einzelfirma ausserhalb der REITs behaelt die Warnung
        assertTrue(Kennzahl.DIVIDENDE_UNGEDECKT in punkte(BullBear.Fakten(branche = "Healthcare", industrie = "Drug Manufacturers - General", ausschuettung = 2.4)))
    }

    @Test(timeout = 10000)
    fun immobilienSchuldenErstUeberDemZweifachenBoersenwert() {
        fun schulden(schulden: Double) = Kennzahl.SCHULDEN in punkte(BullBear.Fakten(branche = "Real Estate", industrie = "Real Estate Services", kasse = 1.0e9, schulden = schulden, marktwert = 10.0e9))
        assertFalse(schulden(15.0e9))
        assertTrue(schulden(25.0e9))
    }

    @Test(timeout = 10000)
    fun versorgerUndTelekomOhneAlarmFuerAusbau() {
        val v = punkte(BullBear.Fakten(branche = "Utilities", industrie = "Utilities - Regulated Electric", kasse = 5.6e9, schulden = 113.9e9, marktwert = 179.1e9, freierCashflow = -21.2e9))
        assertFalse(Kennzahl.SCHULDEN in v)
        assertFalse(Kennzahl.CASHFLOW_NEGATIV in v)
        assertFalse(Kennzahl.SCHULDEN in punkte(BullBear.Fakten(branche = "Communication Services", industrie = "Telecom Services", kasse = 8.2e9, schulden = 145.7e9, marktwert = 129.8e9)))
        assertTrue(Kennzahl.SCHULDEN in punkte(BullBear.Fakten(branche = "Communication Services", industrie = "Telecom Services", kasse = 1.0e9, schulden = 40.0e9, marktwert = 20.0e9)))
        // Industriefirma mit 60 % Nettoschulden bleibt auffaellig
        assertTrue(Kennzahl.SCHULDEN in punkte(BullBear.Fakten(branche = "Industrials", industrie = "Marine Shipping", kasse = 1.0e9, schulden = 13.0e9, marktwert = 20.0e9)))
    }

    @Test(timeout = 10000)
    fun autobauerMitFinanzierungsspartePunkteNurBeiVerlust() {
        val hyundai = punkte(BullBear.Fakten(branche = "Consumer Cyclical", industrie = "Auto Manufacturers", kasse = 79.0e12, schulden = 174.0e12, marktwert = 69.8e12, freierCashflow = -4.8e12, gewinnMarge = 0.041))
        assertFalse(Kennzahl.SCHULDEN in hyundai)
        assertFalse(Kennzahl.CASHFLOW_NEGATIV in hyundai)
        val lucid = punkte(BullBear.Fakten(branche = "Consumer Cyclical", industrie = "Auto Manufacturers", kasse = 0.9e9, schulden = 4.8e9, marktwert = 1.0e9, freierCashflow = -3.6e9, gewinnMarge = -2.376))
        assertTrue(Kennzahl.CASHFLOW_NEGATIV in lucid)
        assertTrue(Kennzahl.VERLUST in lucid)
    }

    @Test(timeout = 10000)
    fun cashflowMinusNurBeiKnapperKasse() {
        assertFalse(Kennzahl.CASHFLOW_NEGATIV in punkte(BullBear.Fakten(branche = "Healthcare", industrie = "Biotechnology", kasse = 2.3e9, schulden = 0.8e9, marktwert = 4.1e9, freierCashflow = -0.2e9)))
        assertFalse(Kennzahl.CASHFLOW_NEGATIV in punkte(BullBear.Fakten(branche = "Communication Services", industrie = "Internet Content & Information", kasse = 265.1e9, schulden = 150.3e9, marktwert = 3357.5e9, freierCashflow = -1.2e9)))
        assertTrue(Kennzahl.CASHFLOW_NEGATIV in punkte(BullBear.Fakten(branche = "Healthcare", industrie = "Biotechnology", kasse = 0.3e9, schulden = 0.1e9, marktwert = 1.0e9, freierCashflow = -0.2e9)))
    }

    @Test(timeout = 10000)
    fun bankenOhneHoheMargeUndMitStrengerNiedrigBewertung() {
        val bank = punkte(BullBear.Fakten(branche = "Financial Services", industrie = "Banks - Diversified", gewinnMarge = 0.281, kgv = 11.6, kgvErwartet = 9.4))
        assertFalse(Kennzahl.MARGE_HOCH in bank)
        assertFalse(Kennzahl.BEWERTUNG_NIEDRIG in bank)
        assertTrue(Kennzahl.BEWERTUNG_NIEDRIG in punkte(BullBear.Fakten(branche = "Financial Services", industrie = "Banks - Diversified", gewinnMarge = 0.26, kgv = 7.5, kgvErwartet = 6.3)))
        // Zahlungsdienstleister bleibt bei der Marge, Industriefirma ab KGV 12 niedrig
        assertTrue(Kennzahl.MARGE_HOCH in punkte(BullBear.Fakten(branche = "Financial Services", industrie = "Credit Services", gewinnMarge = 0.512)))
        assertTrue(Kennzahl.BEWERTUNG_NIEDRIG in punkte(BullBear.Fakten(branche = "Industrials", industrie = "Specialty Industrial Machinery", gewinnMarge = 0.05, kgv = 11.5, kgvErwartet = 10.6)))
    }

    @Test(timeout = 10000)
    fun hohesKgvNurWennErwartetesKgvNichtNiedrigIst() {
        // Merck: KGV 142 bei erwartetem 15,7 ist ein Gewinntief
        val merck = BullBear.auswerten(BullBear.Fakten(kgv = 141.7, kgvErwartet = 15.7), emptyList(), jetzt)
        assertTrue(merck.any { it.kennzahl == Kennzahl.GEWINNE_STEIGEN })
        assertTrue(merck.none { it.kennzahl == Kennzahl.BEWERTUNG_HOCH })
        // Palantir: auch erwartet 64 ist hoch, der Punkt nennt dann das erwartete KGV
        val pltr = BullBear.auswerten(BullBear.Fakten(kgv = 103.5, kgvErwartet = 64.4), emptyList(), jetzt).first { it.kennzahl == Kennzahl.BEWERTUNG_HOCH }
        assertEquals(64.4, pltr.werte[0], 1e-9)
        assertEquals(1.0, pltr.werte[1], 1e-9)
        // Ohne Aussicht auf Besserung zaehlt das heutige KGV
        val wmt = BullBear.auswerten(BullBear.Fakten(kgv = 59.7, kgvErwartet = 59.0), emptyList(), jetzt).first { it.kennzahl == Kennzahl.BEWERTUNG_HOCH }
        assertEquals(59.7, wmt.werte[0], 1e-9)
        assertEquals(0.0, wmt.werte[1], 1e-9)
    }

    @Test(timeout = 10000)
    fun verlustUndMargeWiderspruchsfrei() {
        // Sony: KGV 21 bei Nettomarge -1 % widerspricht sich
        assertFalse(Kennzahl.VERLUST in punkte(BullBear.Fakten(kgv = 21.1, gewinnMarge = -0.01)))
        assertTrue(Kennzahl.VERLUST in punkte(BullBear.Fakten(kgv = 0.0, gewinnMarge = -0.10)))
        // Ab 5 % Verlust zaehlt er auch bei positivem KGV (zeitversetzte Zahlen)
        assertTrue(Kennzahl.VERLUST in punkte(BullBear.Fakten(kgv = 10.0, gewinnMarge = -0.05)))
        // Wolfspeed: Marge 81 % durch Einmalgewinn bei erwartetem Verlust
        assertFalse(Kennzahl.MARGE_HOCH in punkte(BullBear.Fakten(gewinnMarge = 0.809, kgvErwartet = -3.7)))
        assertTrue(Kennzahl.MARGE_HOCH in punkte(BullBear.Fakten(gewinnMarge = 0.25, kgvErwartet = 18.0)))
    }

    @Test(timeout = 10000)
    fun zyklischNichtFuerVermieterAberFuerBautraeger() {
        assertFalse(BullBear.zyklisch("Real Estate", "REIT - Specialty"))
        assertFalse(BullBear.zyklisch("Real Estate", "Real Estate Services"))
        assertTrue(BullBear.zyklisch("Real Estate", "Real Estate - Development"))
        assertTrue(BullBear.zyklisch("Real Estate", "REIT - Hotel & Motel"))
        assertTrue(BullBear.zyklisch("Basic Materials", "Steel"))
    }

    // ---- zusammen: ganze Aussage einer Firma

    @Test(timeout = 10000)
    fun americanTowerOhnePleiteUndKlage() {
        val s = listOf(
            "Bankrupt Dish Wireless Strikes \$525 Million Settlement Deal With American Tower",
            "American Tower Announces Proposed Settlement of DISH/EchoStar Litigation",
            "American Tower Corporation Prices Senior Notes Offering",
        ).mapIndexed { i, t -> BullBear.Schlagzeile(t, 0L, "a$i") }
        val f = BullBear.Fakten(branche = "Real Estate", industrie = "REIT - Specialty", kasse = 1.9e9, schulden = 45.3e9, marktwert = 85.6e9, ausschuettung = 1.008, stamm = Gleichwerte.stamm("American Tower Corporation"))
        val p = BullBear.auswerten(f, s, jetzt = 1_000_000L)
        assertTrue(p.none { it.thema == Thema.PLEITE || it.thema == Thema.KLAGE })
        assertTrue(p.none { it.kennzahl == Kennzahl.SCHULDEN || it.kennzahl == Kennzahl.DIVIDENDE_UNGEDECKT || it.kennzahl == Kennzahl.ZYKLISCH })
    }

    @Test(timeout = 10000)
    fun umicoreBleibtAusbauUndStellenabbau() {
        val t = themen("Umicore baut Recyclingwerk in Belgien aus und streicht Hunderte Stellen", "Umicore SA")
        assertEquals(setOf(Thema.AUSBAU, Thema.STELLENABBAU), t)
    }

    // ---- Gegenprobe: Muster, die nach der ersten Fassung zu weit griffen

    @Test(timeout = 10000)
    fun gegenprobeZuWeiteMuster() {
        nein(Thema.ABSCHREIBUNG, "Why It’s Hard to Write Off Micron (MU) Even with a Memory Peak in Sight")
        ja(Thema.ABSCHREIBUNG, "Bank writes off \$2 billion of loans", "Konzern schreibt Goodwill ab und meldet Wertberichtigung")
        nein(Thema.KI, "How Will Oracle's Heavy AI Spending Shape the Stock's Cash Flow Trend?", "Infosys cuts forecast as AI spending shift deepens North America slowdown")
        nein(Thema.STUDIE_POSITIV, "Vertex’s executive chairman: Here’s how we got our drug-trial success rate over 70% when the industry’s is 10% to 20%")
        // Infosys wird abgestuft (die Firma steht vorn, aber nicht als Analyst)
        assertTrue(Thema.ABSTUFUNG in themen("Infosys Draws Four Downgrades in a Day on Weaker Sales Outlook", "Infosys Limited"))
        // Ein Vergleich, bei dem die Firma zahlt, und eine Ermittlung mit Zahlung bleiben Belastungen
        assertTrue(Thema.ERMITTLUNG in themen("Lockheed Martin to Pay \$29.5 Million to Settle Federal Probe Over Diversity Efforts"))
        // Kunde einer Firma ist nicht dasselbe wie Kunde als Bezug: "Public Storage customer alleges mold" betrifft Public Storage
        assertTrue("Additional Public Storage customer alleges mold damaged belongings" in zurFirma("Public Storage", "PSA", "Additional Public Storage customer alleges mold damaged belongings", "Noise"))
    }

    @Test(timeout = 10000)
    fun gegenprobeAlltagssaetzeOhneThema() {
        nein(Thema.WARNUNG, "Konzern senkt Kosten und bestätigt Prognose", "BP streicht Klimaziele", "Firma nimmt Kurs auf Jahresziele", "Bank senkt Zinsen, bestätigt Ausblick", "ANALYSE-FLASH: UBS senkt Ziel für Aixtron auf 24 Euro - 'Buy'", "Bank senkt Kursziele für Chipwerte")
        nein(Thema.PROGNOSE, "Versorger erhöht Dividende und bestätigt Prognose", "Konzern hebt Dividende an, Ausblick bestätigt", "Händler hebt Preise, Prognose bestätigt")
        nein(Thema.STUDIE_POSITIV, "Nvidia shares jump on strong results", "Tesla hits its goal of 500,000 deliveries", "Bank reaches its objective of lower costs")
        nein(Thema.ABSCHREIBUNG, "Nio posts net loss of \$800 million", "Airline posts quarterly loss of \$2 billion")
        nein(Thema.STUDIE_NEGATIV, "FDA extends approval of Dupixent to younger children")
        nein(Thema.KAPITALERHOEHUNG, "Company prices public offering of senior notes", "Utility announces public offering of subordinated bonds")
        nein(Thema.PERSONAL, "Konzernchef verlässt sich auf starkes China-Geschäft")
        // und die Fälle der Stichprobe bleiben
        ja(Thema.WARNUNG, "ROUNDUP: FMC dämpft nach Gewinnrückgang die Jahresziele - Aktie legt dennoch zu", "ROUNDUP: Adyen kappt 2026er-Margenprognose - Aktie fällt zweistellig")
        ja(Thema.PROGNOSE, "Starkes Kreditgeschäft: KBC hebt nach Gewinnanstieg die Prognose für 2026 an", "ROUNDUP: Novartis hebt nach dem dritten Quartal die Gewinnprognose an")
        ja(Thema.PERSONAL, "Konzernchef verlässt das Unternehmen im März")
    }

    @Test(timeout = 10000)
    fun neueThemenHabenSeiteUndGewicht() {
        assertEquals(BullBear.Seite.BEAR, Thema.KAPITALERHOEHUNG.seite)
        assertEquals(BullBear.Seite.BEAR, Thema.ABSCHREIBUNG.seite)
        assertEquals(BullBear.Seite.BEAR, Thema.STUDIE_NEGATIV.seite)
        assertEquals(BullBear.Seite.BEAR, Thema.STREIK.seite)
        assertEquals(BullBear.Seite.BULL, Thema.STUDIE_POSITIV.seite)
        assertEquals(1.0, Thema.STREIK.gewicht, 1e-9)
    }
}
