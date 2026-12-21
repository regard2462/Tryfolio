package app.tryfolio.engine

import app.tryfolio.engine.BullBear.Thema
import app.tryfolio.market.Gleichwerte
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.84 edge cases of the scale: short forms, name collisions, bundled news, mixed and fended-off news, studies,
// authority measures, downgrade patterns and filling stations. Per case one headline that must match, and a counterexample that stays.
class Fassung084WaageGrenzfaelleTest {
    private fun topicsOf(t: String) = BullBear.topicsOf(t).toSet()
    private fun topicsOf(t: String, firma: String) = BullBear.topicsOf(t, Gleichwerte.stemOf(firma)).toSet()

    private fun aboutCompany(name: String, symbol: String, vararg titel: String): List<String> =
        BullBear.aboutCompany(titel.mapIndexed { i, t -> BullBear.Schlagzeile(t, 0L, "i$i") }, symbol, Gleichwerte.stemOf(name)).map { it.titel }

    // ---- 1. short forms

    private fun isShortForm(name: String, symbol: String, voll: String, kurz: String, fremd: String) {
        val r = aboutCompany(name, symbol, voll, kurz, fremd)
        assertTrue("$kurz gehoert zu $name: $r", kurz in r)
        assertTrue("$voll gehoert zu $name: $r", voll in r)
        assertFalse("$fremd gehoert nicht zu $name: $r", fremd in r)
    }

    @Test(timeout = 10000)
    fun shortFormsBelongToTheCompany() {
        isShortForm("Citigroup Inc.", "C", "Citigroup posts profit", "Citi cuts 20,000 jobs", "Rain delays harvest")
        isShortForm("Bank of America Corporation", "BAC", "Bank of America issues blunt warning", "BofA lifts dividend", "Bank of Japan raises rates")
        isShortForm("Taiwan Semiconductor Manufacturing Company Limited", "TSM", "Taiwan Semiconductor beats estimates", "TSMC raises outlook", "Rain delays harvest")
        isShortForm("Fresenius Medical Care AG", "FME.DE", "Fresenius Medical Care senkt Prognose", "ROUNDUP: FMC dämpft die Jahresziele", "Regen verzögert Ernte")
        isShortForm("Exxon Mobil Corporation", "XOM", "Exxon Mobil boosts output", "Exxon sues Venezuela", "Rain delays harvest")
        isShortForm("SÜSS MicroTec SE", "SMHN.DE", "SÜSS MicroTec erhält Auftrag", "AKTIE IM FOKUS: Suss nach Prognosesenkung im Minus", "Regen verzögert Ernte")
        isShortForm("Siemens Healthineers AG", "SHL.DE", "Siemens Healthineers hebt Prognose", "Healthineers meldet Rekordumsatz", "Siemens liefert Züge")
    }

    @Test(timeout = 10000)
    fun shortFormsWithCompanyRole() {
        // with the short-form pattern the scale also recognizes the company's role
        assertTrue(Thema.ABSTUFUNG in topicsOf("Barclays downgrades Citi", "Citigroup Inc."))
        assertTrue(Thema.UEBERNAHME in topicsOf("Takeover of Suss Microtec planned", "SÜSS MicroTec SE"))
        assertFalse(Thema.KLAGE in topicsOf("Exxon sues Venezuela", "Exxon Mobil Corporation"))
        assertTrue(Thema.KLAGE in topicsOf("Venezuela sues Exxon", "Exxon Mobil Corporation"))
    }

    @Test(timeout = 10000)
    fun shortFormMustNotMatchInsideWords() {
        // "Cities" and "Citizens" contain "citi" but do not belong to Citigroup
        val r = aboutCompany("Citigroup Inc.", "C", "Citigroup posts profit", "Cities face rising rents", "Citizens Financial raises dividend")
        assertFalse("Cities face rising rents" in r)
        assertFalse("Citizens Financial raises dividend" in r)
    }

    // ---- 2. name collisions

    @Test(timeout = 10000)
    fun visaFilingsAreNotVisaInc() {
        assertFalse(Thema.STELLENABBAU in topicsOf("Visa Filings Reveal Kroger Layoffs", "Visa Inc."))
        assertFalse(Thema.STELLENABBAU in topicsOf("H-1B visa applications drop as employers announce layoffs", "Visa Inc."))
        assertTrue(Thema.STELLENABBAU in topicsOf("Visa to lay off 1,400 workers", "Visa Inc."))
        val r = aboutCompany("Visa Inc.", "V", "Visa posts record revenue", "Visa Filings Reveal Kroger Layoffs", "Noise")
        assertFalse("Visa Filings Reveal Kroger Layoffs" in r)
        assertTrue("Visa posts record revenue" in r)
    }

    @Test(timeout = 10000)
    fun rtxAsGraphicsCardIsNotRtxCorp() {
        assertFalse(Thema.RUECKRUF in topicsOf("Nvidia RTX 5090 recalled over melting power connectors", "RTX Corporation"))
        assertTrue(Thema.RUECKRUF in topicsOf("Nvidia RTX 5090 recalled over melting power connectors", "NVIDIA Corporation"))
        assertTrue(Thema.RUECKRUF in topicsOf("RTX recalls Pratt & Whitney engine parts", "RTX Corporation"))
        val r = aboutCompany("RTX Corporation", "RTX", "RTX wins Patriot contract", "RTX 5090 supply remains tight for gamers", "Noise")
        assertFalse("RTX 5090 supply remains tight for gamers" in r)
        assertTrue("RTX wins Patriot contract" in r)
    }

    @Test(timeout = 10000)
    fun bradleyChubbIsNotChubb() {
        assertFalse(Thema.KLAGE in topicsOf("Broncos star Bradley Chubb sued over nightclub incident", "Chubb Limited"))
        assertTrue(Thema.KLAGE in topicsOf("Chubb sued over wildfire claims", "Chubb Limited"))
        val r = aboutCompany("Chubb Limited", "CB", "Chubb posts higher premiums", "Bradley Chubb sacks quarterback twice", "Noise")
        assertFalse("Bradley Chubb sacks quarterback twice" in r)
        assertTrue("Chubb posts higher premiums" in r)
    }

    // ---- 3. bundled news

    @Test(timeout = 10000)
    fun roundupAssignsRatingToRightCompany() {
        val t = "Micron downgraded, GameStop initiated"
        assertTrue(Thema.ABSTUFUNG in topicsOf(t, "Micron Technology, Inc."))
        assertFalse(Thema.ABSTUFUNG in topicsOf(t, "GameStop Corp."))
        // counterexamples: the company stands directly before the rating change
        assertTrue(Thema.ABSTUFUNG in topicsOf("GameStop downgraded, Micron initiated", "GameStop Corp."))
        assertFalse(Thema.AUFSTUFUNG in topicsOf("Micron upgraded to Buy, GameStop downgraded", "GameStop Corp."))
        assertTrue(Thema.AUFSTUFUNG in topicsOf("Micron downgraded, GameStop upgraded to Buy", "GameStop Corp."))
        // a list without an own action of the second company stays
        assertTrue(Thema.AUFSTUFUNG in topicsOf("UBS raises price target on Adidas, Puma and Nike", "Puma SE"))
    }

    // ---- 4. mixed, defense, leadership change

    @Test(timeout = 10000)
    fun mixedNewsIsNotPureJobCuts() {
        assertFalse(Thema.STELLENABBAU in topicsOf("Renault will 2.000 Jobs schaffen und 1.000 Stellen streichen"))
        assertFalse(Thema.STELLENABBAU in topicsOf("Renault creates 2,000 jobs, cuts 1,000 positions"))
        assertTrue(Thema.STELLENABBAU in topicsOf("Renault will 1.000 Stellen streichen"))
        assertTrue(Thema.STELLENABBAU in topicsOf("Renault cuts 1,000 positions"))
    }

    @Test(timeout = 10000)
    fun preventingPlantClosuresIsNoJobCut() {
        assertFalse(Thema.STELLENABBAU in topicsOf("Stellantis: Abkommen gegen Werksschließungen in Italien"))
        assertFalse(Thema.STELLENABBAU in topicsOf("Stellantis schließt Einigung ohne Werksschließungen und Entlassungen ab"))
        assertFalse(Thema.STELLENABBAU in topicsOf("Stellantis agrees deal to avoid plant closures"))
        assertTrue(Thema.STELLENABBAU in topicsOf("Stellantis kündigt Werksschließung in Italien an"))
        assertTrue(Thema.STELLENABBAU in topicsOf("Stellantis to close plants in Italy"))
    }

    @Test(timeout = 10000)
    fun leadershipChangeEvenWithoutNames() {
        assertTrue(Thema.PERSONAL in topicsOf("American Airlines Group (AAL) SEC Form 8-K: Leadership"))
        assertTrue(Thema.PERSONAL in topicsOf("Airline announces leadership shake-up"))
        assertTrue(Thema.PERSONAL in topicsOf("Konzern: CEO resigns as chief executive after dispute"))
        assertFalse(Thema.PERSONAL in topicsOf("Form 8-K: Earnings release"))
        assertFalse(Thema.PERSONAL in topicsOf("Airline takes leadership in premium travel"))
    }

    // ---- 5. studies and buy recommendation

    @Test(timeout = 10000)
    fun studiesWithReductionsArePositive() {
        assertTrue(Thema.STUDIE_POSITIV in topicsOf("Biotech Presents Phase 1b Data in Patients Demonstrating Reductions in Disease Markers"))
        assertTrue(Thema.STUDIE_POSITIV in topicsOf("New Drug Cut Sleep Apnea Severity by Up to 60%"))
        assertTrue(Thema.STUDIE_POSITIV in topicsOf("Pill Reduces Sleep Apnea Events by 45%"))
        // counterexamples without clinical reference or without effect
        assertFalse(Thema.STUDIE_POSITIV in topicsOf("Retailer Presents Sales Data Demonstrating Reductions in Churn"))
        assertFalse(Thema.STUDIE_POSITIV in topicsOf("Company cuts staff by 60%"))
        // existing patterns stay
        assertTrue(Thema.STUDIE_POSITIV in topicsOf("Drugmaker meets primary endpoint in Phase 3 trial"))
    }

    @Test(timeout = 10000)
    fun buyRecommendationWithInsertion() {
        assertTrue(Thema.AUFSTUFUNG in topicsOf("Analyst rät weiterhin zum Kauf der Allianz-Aktie"))
        assertTrue(Thema.AUFSTUFUNG in topicsOf("Berenberg rät Anlegern zum Kauf von Siemens"))
        assertTrue(Thema.AUFSTUFUNG in topicsOf("Bank rät zum Kauf"))
        assertTrue(Thema.ABSTUFUNG in topicsOf("Analyst rät Anlegern weiterhin zum Verkauf von Bayer"))
        assertFalse(Thema.AUFSTUFUNG in topicsOf("Analyst rät nicht zum Kauf von Bayer"))
        assertFalse(Thema.AUFSTUFUNG in topicsOf("Verbraucherschützer rät zum Abwarten"))
    }

    // ---- 6. authority measure

    @Test(timeout = 10000)
    fun regulatoryActionWithoutKeyword() {
        assertTrue(Thema.ERMITTLUNG in topicsOf("US suspends Infosys from Green Card programme"))
        assertTrue(Thema.ERMITTLUNG in topicsOf("Regulator bans supplier from government contracts"))
        assertTrue(Thema.ERMITTLUNG in topicsOf("Agency bars Huawei from federal procurement"))
        assertTrue(Thema.ERMITTLUNG in topicsOf("Regulator revokes bank's licence"))
        assertTrue(Thema.ERMITTLUNG in topicsOf("Behörde suspendiert Anbieter von der Ausschreibung"))
        // counterexamples: ban without authority and without program, easing
        assertFalse(Thema.ERMITTLUNG in topicsOf("School bans smartphones from classrooms"))
        assertFalse(Thema.ERMITTLUNG in topicsOf("US suspends tariffs on imports"))
        assertFalse(Thema.ERMITTLUNG in topicsOf("Club suspends fan from stadium"))
    }

    // ---- 7. Abstufung (downgrade) only as analyst and rating downgrade

    @Test(timeout = 10000)
    fun downgradeOnlyForAnalystsAndRatings() {
        assertFalse(Thema.ABSTUFUNG in topicsOf("Abstufungen beim Mieterschutz: Das ändert sich für Mieter"))
        assertFalse(Thema.ABSTUFUNG in topicsOf("Länder beschließen Abstufung der Grundsteuer"))
        assertTrue(Thema.ABSTUFUNG in topicsOf("Moody's droht mit Abstufung der Deutschen Bank"))
        assertTrue(Thema.ABSTUFUNG in topicsOf("Analysten erwarten Abstufung der Aktie"))
        assertTrue(Thema.ABSTUFUNG in topicsOf("S&P: Abstufung von Bayer auf BBB"))
        assertTrue(Thema.ABSTUFUNG in topicsOf("Bonität von Thyssenkrupp: Abstufung durch Ratingagentur"))
        assertTrue(Thema.ABSTUFUNG in topicsOf("Siemens: Herabstufung durch Berenberg"))
    }

    // ---- 8. filling stations and dealers are not the group

    @Test(timeout = 10000)
    fun petrolStationIsNotTheGroup() {
        assertFalse(Thema.KLAGE in topicsOf("Michigan sues BP station", "BP p.l.c."))
        assertFalse(Thema.KLAGE in topicsOf("Michigan verklagt BP-Tankstelle", "BP p.l.c."))
        assertFalse(Thema.KLAGE in topicsOf("State sues Toyota dealership over fees", "Toyota Motor Corporation"))
        assertTrue(Thema.KLAGE in topicsOf("Michigan sues BP over spill", "BP p.l.c."))
        assertTrue(Thema.KLAGE in topicsOf("State sues Toyota over defects", "Toyota Motor Corporation"))
        val r = aboutCompany("BP p.l.c.", "BP.L", "BP lifts dividend", "Michigan sues BP station", "Noise")
        assertFalse("Michigan sues BP station" in r)
        assertTrue("BP lifts dividend" in r)
    }
}
