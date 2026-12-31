package app.tryfolio.engine

import app.tryfolio.engine.BullBear.Schlagzeile
import app.tryfolio.engine.BullBear.Seite
import app.tryfolio.engine.BullBear.Thema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86 Mapping of headlines to the points (positive and negative points): guides, other roles, headwind instead of expansion,
// duplicates, weakening signals. Invented company: Nordlicht, invented headlines (German and English).
class Fassung0112NachrichtenPunkteTest {
    private val stamm = listOf("nordlicht")
    private val tag = 86_400_000L
    private val h = 3_600_000L
    private val jetzt = 1_792_800_000_000L

    private fun topicsOf(titel: String) = BullBear.topicsOf(titel, stamm)

    private fun pointsOf(vararg l: Schlagzeile) = BullBear.evaluate(BullBear.Fakten(stamm = stamm), l.toList(), jetzt)
    private fun s(titel: String, vorH: Long, id: String) = Schlagzeile(titel, jetzt - vorH * h, id)

    // Title, topic, belongs to it
    private val faelle = listOf(
        // Recall, data leak, cyber attack, outage
        Triple("Nordlicht ruft 40.000 Fahrzeuge zurück", Thema.RUECKRUF, true),
        Triple("Nordlicht recalls 50,000 scooters over fire risk", Thema.RUECKRUF, true),
        Triple("Rückruf bei Nordlicht: Akkus können überhitzen", Thema.RUECKRUF, true),
        Triple("Nordlicht bestätigt Datenleck bei Kundenkonten", Thema.RUECKRUF, true),
        Triple("Nordlicht hit by cyberattack, systems offline", Thema.RUECKRUF, true),
        Triple("Cloud outage at Nordlicht disrupts services", Thema.RUECKRUF, true),
        Triple("Nordlicht-Rückrufe: So finden Sie Warnungen zu gefährlichen Produkten", Thema.RUECKRUF, false),
        Triple("Rückrufe aktuell: Diese bei Nordlicht gekauften Produkte sind betroffen", Thema.RUECKRUF, false),
        Triple("Phishing-Welle: Fake-Mails im Namen von Nordlicht im Umlauf", Thema.RUECKRUF, false),
        Triple("How to check whether your Nordlicht order is part of a recall", Thema.RUECKRUF, false),
        Triple("Woman recalls the day her Nordlicht package arrived", Thema.RUECKRUF, false),
        Triple("Nordlicht data breach explained", Thema.RUECKRUF, false),
        // Expansion or investment
        Triple("Nordlicht baut neues Werk in Polen", Thema.AUSBAU, true),
        Triple("Nordlicht expands data center capacity in Ohio", Thema.AUSBAU, true),
        Triple("Nordlicht eröffnet neue Fabrik in Spanien", Thema.AUSBAU, true),
        Triple("Nordlicht to build a new plant in Texas", Thema.AUSBAU, true),
        Triple("Nordlicht läuft Sturm: Stadt plant neues Paketdienst-Gesetz", Thema.AUSBAU, false),
        Triple("Stadt plant neues Verbot für Lieferdienste, Nordlicht protestiert", Thema.AUSBAU, false),
        Triple("Nordlicht stoppt Bau des neuen Werks", Thema.AUSBAU, false),
        Triple("Anwohner klagen gegen neues Nordlicht-Werk", Thema.AUSBAU, false),
        Triple("Lawmakers move to block new Nordlicht warehouse plant", Thema.AUSBAU, false),
        // Strike
        Triple("Warnstreik bei Nordlicht: 500 Beschäftigte legen die Arbeit nieder", Thema.STREIK, true),
        Triple("Workers at Nordlicht warehouse go on strike", Thema.STREIK, true),
        Triple("Nordlicht-Lagerarbeiter streiken in Graben", Thema.STREIK, true),
        Triple("Nordlicht-Streik beendet nach Einigung", Thema.STREIK, false),
        Triple("Gutscheine bei Nordlicht: Gewerkschaft sieht Anreiz gegen Streiks", Thema.STREIK, false),
        Triple("Strike averted at Nordlicht after union deal", Thema.STREIK, false),
        Triple("Nordlicht strike guide: what to expect", Thema.STREIK, false),
        // Regulation (further point in the list of negative points)
        Triple("Stadt plant neues Paketdienst-Gesetz, Nordlicht läuft Sturm", Thema.REGULIERUNG, true),
        Triple("Nordlicht läuft Sturm gegen geplantes Gesetz", Thema.REGULIERUNG, true),
        Triple("Regierung plant Verbot von Nordlicht-Lieferrobotern", Thema.REGULIERUNG, true),
        Triple("Lawmakers target Nordlicht with new bill on delivery drivers", Thema.REGULIERUNG, true),
        Triple("EU commission proposes stricter rules on Nordlicht marketplace", Thema.REGULIERUNG, true),
        Triple("Regierung lockert Verbot für Nordlicht-Lieferdrohnen", Thema.REGULIERUNG, false),
        Triple("Government scraps ban on Nordlicht drones", Thema.REGULIERUNG, false),
        Triple("Nordlicht eröffnet neue Fabrik in Spanien", Thema.REGULIERUNG, false),
        // Lawsuit and investigation stay what they were
        Triple("Anleger reichen Sammelklage gegen Nordlicht ein", Thema.KLAGE, true),
        Triple("Nordlicht wins lawsuit over delivery contracts, case dismissed", Thema.KLAGE, false),
        // Guides and explainer articles are never an event
        Triple("Wie Sie bei Nordlicht Geld sparen und trotzdem streiken", Thema.STREIK, false),
        Triple("Tipps zum Nordlicht-Aktionstag: Rückruf und Umtausch", Thema.RUECKRUF, false),
        Triple("Was Sie über die Nordlicht-Aktie jetzt wissen müssen: Rekordzahlen", Thema.ZAHLEN, false),
        Triple("What to know before Nordlicht earnings: record revenue expected", Thema.ZAHLEN, false),
        Triple("Nordlicht price target raised to 120, explained", Thema.AUFSTUFUNG, false),
        Triple("Nordlicht hebt Prognose für 2026 an", Thema.PROGNOSE, true),
        // Question titles, valuation articles, collective reports, source attribution, third-party forecasts
        Triple("Did You Already Miss Nordlicht Stock?", Thema.WARNUNG, false),
        Triple("Can Nordlicht Deliver on Its Raised Sales Outlook?", Thema.PROGNOSE, false),
        Triple("Warum steht Nordlicht vor einer Klage von Aktionären?", Thema.KLAGE, false),
        Triple("Nordlicht (XTRA:NRDL) Stock Looks Reasonably Priced As Q3 Beat Lifts Outlook", Thema.PROGNOSE, false),
        Triple("Nordlicht Could Be 7% Undervalued After Job Cuts", Thema.STELLENABBAU, false),
        Triple("Nordlicht's Beat Expectations, Foo's New CEO, and the Bar Company Behind the Grounding", Thema.ZAHLEN, false),
        Triple("SpaceX baut Rechenzentren für ein Drittel weniger: Nordlicht", Thema.AUSBAU, false),
        Triple("Nordlicht cuts gold price forecasts to reflect a disappointing year", Thema.WARNUNG, false),
        Triple("Prediction: Nordlicht Stock Could Have 40% Upside as AI Demand Accelerates", Thema.KI, false),
        Triple("Neben Dividende und Rückkäufen: 3 Dinge, die ich bei der Nordlicht-Aktie beobachte", Thema.RUECKKAUF, false),
        Triple("Staatseinstieg bei Nordlicht? Minister könnte den Coup wiederholen", Thema.UEBERNAHME, false),
        Triple("Nordlicht (XTRA:NRDL) Sues New Jersey Over Dealer Repair Pay Rules", Thema.KLAGE, false),
        Triple("Bank hebt Nordlicht auf Buy as litigation risks ease", Thema.KLAGE, false),
        Triple("EU ermittelt gegen europäischen Nordlicht-Abfüller", Thema.ERMITTLUNG, false),
        Triple("Nordlicht misses margin estimates but beats on sales", Thema.WARNUNG, false),
        Triple("Nordlicht misses margin estimates but beats on sales", Thema.ZAHLEN, false),
        Triple("Nordlicht Q3 profit beats forecasts as sales climb", Thema.ZAHLEN, true),
        // Gaps from real items: struck, security incident, dividend, hearing, majority, rating, suing, higher forecast
        Triple("Gewerkschaft bestreikt elf Nordlicht-Standorte am Freitag", Thema.STREIK, true),
        Triple("Nordlicht Stocks Climb Despite Confirmed Cybersecurity Incident", Thema.RUECKRUF, true),
        Triple("Nordlicht raises quarterly dividend 33%", Thema.RUECKKAUF, true),
        Triple("Nordlicht cuts dividend after weak quarter", Thema.WARNUNG, true),
        Triple("Nordlicht-Chef im US-Kongress: Anhörung zu Sicherheitsrisiken", Thema.ERMITTLUNG, false),
        Triple("Nordlicht-Chef im US-Kongress: Anhörung zu Sicherheitsrisiken", Thema.ANHOERUNG, false),
        Triple("Nordlicht CEO to attend hearing next week", Thema.ANHOERUNG, false),
        Triple("Nordlicht CEO grilled by lawmakers at hearing", Thema.ANHOERUNG, true),
        Triple("Nordlicht-Chef in Kongress-Anhörung mit Vorwürfen zur Spionage konfrontiert", Thema.ANHOERUNG, true),
        Triple("Morgan Stanley Raises Nordlicht Price Target to $108 From $107, Maintains Equal Weight Rating", Thema.AUFSTUFUNG, false),
        Triple("Morgan Stanley Raises Nordlicht Price Target to $130 From $108, Maintains Equal Weight Rating", Thema.AUFSTUFUNG, true),
        Triple("Bank hebt Ziel für Nordlicht von 470 auf 475 Euro", Thema.AUFSTUFUNG, false),
        Triple("Bank senkt Ziel für Nordlicht auf 150 Kronen (148)", Thema.ABSTUFUNG, false),
        Triple("Bank hebt Ziel für Nordlicht von 4.390 auf 5.350 Pence", Thema.AUFSTUFUNG, true),
        Triple("Investor übernimmt bei Nordlicht die absolute Mehrheit", Thema.UEBERNAHME, true),
        Triple("S&P upgrades Nordlicht to 'BB' on stronger margins", Thema.AUFSTUFUNG, true),
        Triple("Anleger verklagen Nordlicht nach Kurssturz", Thema.KLAGE, true),
        Triple("Nordlicht: Starkes Jahr und höhere Prognose", Thema.PROGNOSE, true),
        Triple("Nordlicht-Aktie fällt nach vorsichtiger Wachstumsprognose", Thema.WARNUNG, true),
    )

    @Test fun casesGermanAndEnglish() {
        assertTrue(faelle.size >= 40)
        val fehler = faelle.filter { (titel, thema, soll) -> (thema in topicsOf(titel)) != soll }.map { it.first + " -> " + it.second }
        assertEquals(emptyList<String>(), fehler)
    }

    @Test fun threeCasesFromScreenshot() {
        // Headwind is no expansion, a guide no recall, voucher and weak warning strike no strike point
        val p = pointsOf(
            s("Nordlicht läuft Sturm - Stadt plant neues Paketdienst-Gesetz", 240, "1"),
            s("Nordlicht-Rückrufe: So finden Sie Warnungen zu gefährlichen Produkten", 2, "2"),
            s("30-Euro-Gutscheine bei Nordlicht: Gewerkschaft sieht Anreiz gegen Streiks", 4, "3"),
            s("ROUNDUP: Kaum Beteiligung am ersten Nordlicht-Warnstreik in Graben", 96, "4"),
            s("Kaum Beteiligung am ersten Nordlicht-Warnstreik in Graben", 96, "5"),
        ).mapNotNull { it.thema }
        assertFalse(Thema.AUSBAU in p)
        assertFalse(Thema.RUECKRUF in p)
        assertFalse(Thema.STREIK in p)
        assertTrue(Thema.REGULIERUNG in p)
        assertEquals(Seite.BEAR, Thema.REGULIERUNG.seite)
    }

    @Test fun duplicatesWithPrefixCountOnce() {
        val p = pointsOf(
            s("ROUNDUP: Warnstreik bei Nordlicht in Graben: 500 Beschäftigte legen die Arbeit nieder", 5, "1"),
            s("Warnstreik bei Nordlicht in Graben: 500 Beschäftigte legen die Arbeit nieder", 6, "2"),
            s("dpa-AFX: Warnstreik bei Nordlicht in Graben: 500 Beschäftigte legen die Arbeit nieder", 7, "3"),
        ).single { it.thema == Thema.STREIK }
        assertEquals(listOf("1"), p.belege.map { it.id })
        // English prefixes and suffixes
        val q = pointsOf(
            s("UPDATE 2-Workers at Nordlicht warehouse go on strike", 5, "1"),
            s("Workers at Nordlicht warehouse go on strike", 9, "2"),
        ).single { it.thema == Thema.STREIK }
        assertEquals(1, q.belege.size)
        assertEquals("1", q.belege.single().id)
    }

    @Test fun differentNewsStaySeparate() {
        val l = listOf(
            s("Warnstreik bei Nordlicht in Leipzig", 3, "1"),
            s("Beschäftigte von Nordlicht in Bad Hersfeld treten in den Streik", 5, "2"),
        )
        assertEquals(2, BullBear.deduplicateHeatmap(l).size)
    }

    @Test fun atMostTwoSourcesNewestFirst() {
        val p = pointsOf(
            s("Nordlicht-Lagerarbeiter streiken in Graben", 70, "alt"),
            s("Warnstreik bei Nordlicht in Leipzig", 3, "neu"),
            s("Beschäftigte von Nordlicht in Bad Hersfeld treten in den Streik", 30, "mittel"),
        ).single { it.thema == Thema.STREIK }
        assertEquals(listOf("neu", "mittel"), p.belege.map { it.id })
    }

    @Test fun weakeningSignalsLowerWeight() {
        assertEquals(1.0, BullBear.strengthOf("Nordlicht streikt in Graben", Thema.STREIK), 1e-9)
        assertTrue(BullBear.strengthOf("Kaum Beteiligung am Nordlicht-Streik", Thema.STREIK) < BullBear.STAERKE_MIN)
        assertTrue(BullBear.strengthOf("Gerüchte um Sammelklage gegen Nordlicht", Thema.KLAGE) < BullBear.STAERKE_MIN)
        assertTrue(BullBear.strengthOf("Nordlicht could face lawsuit, report says", Thema.KLAGE) in BullBear.STAERKE_MIN..0.99)
        // Takeover rumors are the topic itself
        assertEquals(1.0, BullBear.strengthOf("Gerüchte: Übernahme von Nordlicht im Gespräch", Thema.UEBERNAHME), 1e-9)
        // Only weak items: no point. A strong one alongside: point, the weak one is no evidence
        assertTrue(pointsOf(s("Gerüchte um Sammelklage gegen Nordlicht", 5, "1")).none { it.thema == Thema.KLAGE })
        val p = pointsOf(
            s("Gerüchte um Sammelklage gegen Nordlicht", 1, "schwach"),
            s("Anleger reichen Sammelklage gegen Nordlicht ein", 20, "stark"),
        ).single { it.thema == Thema.KLAGE }
        assertEquals(listOf("stark"), p.belege.map { it.id })
        val konjunktiv = pointsOf(s("Nordlicht could face lawsuit, report says", 5, "1")).single { it.thema == Thema.KLAGE }
        assertTrue(konjunktiv.gewicht < Thema.KLAGE.gewicht)
    }

    @Test fun olderThanTimeLimitStaysOut() {
        val p = pointsOf(s("Warnstreik bei Nordlicht in Leipzig", 61 * 24, "alt"))
        assertTrue(p.none { it.thema == Thema.STREIK })
    }

    // Ambiguous short name: invented company "Kiribo Holdings" shares the name with an anime, a drum group and a footballer
    @Test fun ambiguousShortNameNeedsCompanyContext() {
        val name = "Kiribo Holdings"
        assertEquals("Kiribo Holdings", WertNachrichten.fullName("Kiribo Holdings Co., Ltd."))
        assertTrue(WertNachrichten.isAmbiguousShortName(name))
        assertFalse(WertNachrichten.isAmbiguousShortName("SAP SE"))
        assertEquals("\"Kiribo Holdings\"", WertNachrichten.googleQuery(name, true))
        assertTrue(WertNachrichten.googleQuery("Nordlicht", true).contains("Aktie OR"))
        assertTrue(WertNachrichten.googleQuery("Nordlicht", false).contains("stock OR"))
        assertEquals("\"SAP\"", WertNachrichten.googleQuery("SAP SE", true))
        fun plausibleValue(t: String, suche: Boolean = true) = WertNachrichten.isCompanyNews(t, "", name, "9999.T", suche)
        assertFalse(plausibleValue("Kiribo in der Oper Graben: Japanische Wundertrommler begeistern Publikum"))
        assertFalse(plausibleValue("Anime Kiribo Staffel 2: Bilder und Poster"))
        assertFalse(plausibleValue("Kiribo Sato wechselt zum Fußballverein", true))
        assertFalse(plausibleValue("Kiribo Sato", true))
        assertFalse(plausibleValue("Kiribo Museum öffnet nach Renovierung seine Türen"))
        assertTrue(plausibleValue("Kiribo Holdings steigert Umsatz im Quartal"))
        assertTrue(plausibleValue("Kiribo-Aktie: Gewinn steigt, Konzern hebt Prognose"))
        // From the price source (not from the name search) only the exclusion of entertainment and sport counts
        assertTrue(plausibleValue("Kiribo Sato", false))
        assertFalse(plausibleValue("Anime Kiribo Staffel 2: Bilder und Poster", false))
        // Tickers and multi-word names stay as before
        assertTrue(WertNachrichten.isCompanyNews("Anime über Nordlicht Technologies", "", "Nordlicht Technologies", "NRDL", true))
    }

    @Test fun displayWithoutPrefixAndNewDuplicates() {
        val p = pointsOf(s("ROUNDUP: Warnstreik bei Nordlicht in Graben: 500 Beschäftigte legen die Arbeit nieder", 5, "1")).single { it.thema == Thema.STREIK }
        assertEquals("Warnstreik bei Nordlicht in Graben: 500 Beschäftigte legen die Arbeit nieder", p.belege.single().titel)
        assertEquals("Nordlicht cuts jobs", BullBear.displayHeadline("UPDATE 2-Nordlicht cuts jobs"))
        assertEquals("Nordlicht baut Werk", BullBear.displayHeadline("WDH 2/ROUNDUP/Bayern: Nordlicht baut Werk"))
        assertEquals("Nordlicht hebt Ziel", BullBear.displayHeadline("ANALYSE-FLASH: Nordlicht hebt Ziel"))
        assertEquals("Nordlicht startet", BullBear.displayHeadline("AKTIE IM FOKUS 2: Nordlicht startet"))
        // the same story, worded differently (shared long words)
        val l = listOf(
            s("Nordlicht Bank: Datenschützer prüft Umgang mit Kundendaten infolge des Datenlecks", 3, "1"),
            s("Nordlicht Bank: Datenschützer prüft Mega-Datenleck mit 15 Millionen Dateien", 4, "2"),
        )
        assertEquals(listOf("1"), BullBear.deduplicateHeatmap(l).map { it.id })
        val verschieden = listOf(
            s("Nordlicht Bank: Neue Details aus Leaks verstärken Druck auf den Chef", 3, "1"),
            s("Nordlicht Bank: Verbraucherzentralen scheitern mit Klage gegen Überziehungszinsen", 4, "2"),
        )
        assertEquals(2, BullBear.deduplicateHeatmap(verschieden).size)
    }

    @Test fun cyclicalNamesWhatFell() {
        fun text(gewinn: Double, umsatz: Double): String {
            val p = BullBear.evaluate(BullBear.Fakten(branche = "Consumer Cyclical", industrie = "Internet Retail", gewinnWachstum = gewinn, umsatzWachstum = umsatz), emptyList(), jetzt)
                .single { it.kennzahl == BullBear.Kennzahl.ZYKLISCH }
            return app.tryfolio.i18n.De.bbMetric("ZYKLISCH", listOf(p.werte.first().toInt().toString()))
        }
        assertTrue(text(-0.2, 0.12).contains("fallendem Gewinn"))
        assertFalse(text(-0.2, 0.12).contains("Umsatz"))
        assertTrue(text(0.1, -0.1).contains("fallendem Umsatz"))
        assertFalse(text(0.1, -0.1).contains("fallendem Gewinn"))
        assertTrue(text(-0.1, -0.1).contains("Umsatz und Gewinn"))
    }

    @Test fun nameWithTitleWords() {
        // "Dr. Ing. h.c. F. Nordlicht AG": titles and initials do not count as a name word
        val stammTitel = listOf("dr", "ing", "nordlicht")
        val l = listOf(s("Nordlicht baut neues Werk in Polen", 3, "1"), s("Anderefirma baut neues Werk in Polen", 4, "2"))
        assertEquals(listOf("1"), BullBear.aboutCompany(l, "NRDL", stammTitel).map { it.id })
        // Name with hyphen: "Nordlicht Kaffee" finds "Nordlicht-Kaffee"
        val h = listOf(s("Nordlicht-Kaffee baut neues Werk in Polen", 3, "1"), s("Anderefirma baut neues Werk in Polen", 4, "2"))
        assertEquals(listOf("1"), BullBear.aboutCompany(h, "NRDL", listOf("nordlicht", "kaffee")).map { it.id })
    }

    @Test fun sameBeginningIsSameNews() {
        val l = listOf(
            s("ROUNDUP: Nordlicht schließt Geschäftsjahr mit Rekordumsatz ab - Aktie im Minus", 3, "1"),
            s("Nordlicht schließt Geschäftsjahr mit Rekordumsatz ab - Aktie dennoch unter Druck", 4, "2"),
            s("ROUNDUP/Kreise: Nordlicht erwägt Abbau von zehn Prozent aller Stellen", 5, "3"),
            s("Nordlicht erwägt Abbau von zehn Prozent aller Stellen", 6, "4"),
        )
        assertEquals(listOf("1", "3"), BullBear.deduplicateHeatmap(l).map { it.id })
    }

    @Test fun routineNewsDoNotCountAsPoint() {
        assertTrue(pointsOf(s("Nordlicht reports transactions under its current share buyback program", 2, "1")).none { it.thema == Thema.RUECKKAUF })
    }

    @Test fun prefixesAndSimilarity() {
        assertEquals(BullBear.titleWords("Kaum Beteiligung am Warnstreik"), BullBear.titleWords("ROUNDUP: Kaum Beteiligung am Warnstreik"))
        assertEquals(BullBear.titleWords("Nordlicht cuts jobs"), BullBear.titleWords("UPDATE 1-Nordlicht cuts jobs"))
        assertEquals(BullBear.titleWords("Nordlicht cuts jobs"), BullBear.titleWords("KORREKTUR: Nordlicht cuts jobs"))
        assertFalse(BullBear.isSimilar(BullBear.titleWords("Nordlicht baut neues Werk in Polen"), BullBear.titleWords("Nordlicht streicht Stellen in Polen")))
    }
}
