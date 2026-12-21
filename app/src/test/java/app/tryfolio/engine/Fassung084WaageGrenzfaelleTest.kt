package app.tryfolio.engine

import app.tryfolio.engine.BullBear.Thema
import app.tryfolio.market.Gleichwerte
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.84 edge cases of the scale: short forms, name collisions, bundled news, mixed and fended-off news, studies,
// authority measures, downgrade patterns and filling stations. Per case one headline that must match, and a counterexample that stays.
class Fassung084WaageGrenzfaelleTest {
    private fun themen(t: String) = BullBear.themen(t).toSet()
    private fun themen(t: String, firma: String) = BullBear.themen(t, Gleichwerte.stamm(firma)).toSet()

    private fun zurFirma(name: String, symbol: String, vararg titel: String): List<String> =
        BullBear.zurFirma(titel.mapIndexed { i, t -> BullBear.Schlagzeile(t, 0L, "i$i") }, symbol, Gleichwerte.stamm(name)).map { it.titel }

    // ---- 1. short forms

    private fun kurzform(name: String, symbol: String, voll: String, kurz: String, fremd: String) {
        val r = zurFirma(name, symbol, voll, kurz, fremd)
        assertTrue("$kurz gehoert zu $name: $r", kurz in r)
        assertTrue("$voll gehoert zu $name: $r", voll in r)
        assertFalse("$fremd gehoert nicht zu $name: $r", fremd in r)
    }

    @Test(timeout = 10000)
    fun kurzformenGehoerenZurFirma() {
        kurzform("Citigroup Inc.", "C", "Citigroup posts profit", "Citi cuts 20,000 jobs", "Rain delays harvest")
        kurzform("Bank of America Corporation", "BAC", "Bank of America issues blunt warning", "BofA lifts dividend", "Bank of Japan raises rates")
        kurzform("Taiwan Semiconductor Manufacturing Company Limited", "TSM", "Taiwan Semiconductor beats estimates", "TSMC raises outlook", "Rain delays harvest")
        kurzform("Fresenius Medical Care AG", "FME.DE", "Fresenius Medical Care senkt Prognose", "ROUNDUP: FMC dämpft die Jahresziele", "Regen verzögert Ernte")
        kurzform("Exxon Mobil Corporation", "XOM", "Exxon Mobil boosts output", "Exxon sues Venezuela", "Rain delays harvest")
        kurzform("SÜSS MicroTec SE", "SMHN.DE", "SÜSS MicroTec erhält Auftrag", "AKTIE IM FOKUS: Suss nach Prognosesenkung im Minus", "Regen verzögert Ernte")
        kurzform("Siemens Healthineers AG", "SHL.DE", "Siemens Healthineers hebt Prognose", "Healthineers meldet Rekordumsatz", "Siemens liefert Züge")
    }

    @Test(timeout = 10000)
    fun kurzformenMitFirmenrolle() {
        // with the short-form pattern the scale also recognizes the company's role
        assertTrue(Thema.ABSTUFUNG in themen("Barclays downgrades Citi", "Citigroup Inc."))
        assertTrue(Thema.UEBERNAHME in themen("Takeover of Suss Microtec planned", "SÜSS MicroTec SE"))
        assertFalse(Thema.KLAGE in themen("Exxon sues Venezuela", "Exxon Mobil Corporation"))
        assertTrue(Thema.KLAGE in themen("Venezuela sues Exxon", "Exxon Mobil Corporation"))
    }

    @Test(timeout = 10000)
    fun kurzformDarfNichtInWoerternSteckenBleiben() {
        // "Cities" and "Citizens" contain "citi" but do not belong to Citigroup
        val r = zurFirma("Citigroup Inc.", "C", "Citigroup posts profit", "Cities face rising rents", "Citizens Financial raises dividend")
        assertFalse("Cities face rising rents" in r)
        assertFalse("Citizens Financial raises dividend" in r)
    }

    // ---- 2. name collisions

    @Test(timeout = 10000)
    fun visaFilingsSindKeineVisaInc() {
        assertFalse(Thema.STELLENABBAU in themen("Visa Filings Reveal Kroger Layoffs", "Visa Inc."))
        assertFalse(Thema.STELLENABBAU in themen("H-1B visa applications drop as employers announce layoffs", "Visa Inc."))
        assertTrue(Thema.STELLENABBAU in themen("Visa to lay off 1,400 workers", "Visa Inc."))
        val r = zurFirma("Visa Inc.", "V", "Visa posts record revenue", "Visa Filings Reveal Kroger Layoffs", "Noise")
        assertFalse("Visa Filings Reveal Kroger Layoffs" in r)
        assertTrue("Visa posts record revenue" in r)
    }

    @Test(timeout = 10000)
    fun rtxAlsGrafikkarteIstNichtRtxCorp() {
        assertFalse(Thema.RUECKRUF in themen("Nvidia RTX 5090 recalled over melting power connectors", "RTX Corporation"))
        assertTrue(Thema.RUECKRUF in themen("Nvidia RTX 5090 recalled over melting power connectors", "NVIDIA Corporation"))
        assertTrue(Thema.RUECKRUF in themen("RTX recalls Pratt & Whitney engine parts", "RTX Corporation"))
        val r = zurFirma("RTX Corporation", "RTX", "RTX wins Patriot contract", "RTX 5090 supply remains tight for gamers", "Noise")
        assertFalse("RTX 5090 supply remains tight for gamers" in r)
        assertTrue("RTX wins Patriot contract" in r)
    }

    @Test(timeout = 10000)
    fun bradleyChubbIstNichtChubb() {
        assertFalse(Thema.KLAGE in themen("Broncos star Bradley Chubb sued over nightclub incident", "Chubb Limited"))
        assertTrue(Thema.KLAGE in themen("Chubb sued over wildfire claims", "Chubb Limited"))
        val r = zurFirma("Chubb Limited", "CB", "Chubb posts higher premiums", "Bradley Chubb sacks quarterback twice", "Noise")
        assertFalse("Bradley Chubb sacks quarterback twice" in r)
        assertTrue("Chubb posts higher premiums" in r)
    }

    // ---- 3. bundled news

    @Test(timeout = 10000)
    fun sammelmeldungOrdnetDieStufungDerRichtigenFirmaZu() {
        val t = "Micron downgraded, GameStop initiated"
        assertTrue(Thema.ABSTUFUNG in themen(t, "Micron Technology, Inc."))
        assertFalse(Thema.ABSTUFUNG in themen(t, "GameStop Corp."))
        // counterexamples: the company stands directly before the rating change
        assertTrue(Thema.ABSTUFUNG in themen("GameStop downgraded, Micron initiated", "GameStop Corp."))
        assertFalse(Thema.AUFSTUFUNG in themen("Micron upgraded to Buy, GameStop downgraded", "GameStop Corp."))
        assertTrue(Thema.AUFSTUFUNG in themen("Micron downgraded, GameStop upgraded to Buy", "GameStop Corp."))
        // a list without an own action of the second company stays
        assertTrue(Thema.AUFSTUFUNG in themen("UBS raises price target on Adidas, Puma and Nike", "Puma SE"))
    }

    // ---- 4. mixed, defense, leadership change

    @Test(timeout = 10000)
    fun gemischteMeldungIstKeinReinerStellenabbau() {
        assertFalse(Thema.STELLENABBAU in themen("Renault will 2.000 Jobs schaffen und 1.000 Stellen streichen"))
        assertFalse(Thema.STELLENABBAU in themen("Renault creates 2,000 jobs, cuts 1,000 positions"))
        assertTrue(Thema.STELLENABBAU in themen("Renault will 1.000 Stellen streichen"))
        assertTrue(Thema.STELLENABBAU in themen("Renault cuts 1,000 positions"))
    }

    @Test(timeout = 10000)
    fun abwehrVonWerksschliessungenIstKeinStellenabbau() {
        assertFalse(Thema.STELLENABBAU in themen("Stellantis: Abkommen gegen Werksschließungen in Italien"))
        assertFalse(Thema.STELLENABBAU in themen("Stellantis schließt Einigung ohne Werksschließungen und Entlassungen ab"))
        assertFalse(Thema.STELLENABBAU in themen("Stellantis agrees deal to avoid plant closures"))
        assertTrue(Thema.STELLENABBAU in themen("Stellantis kündigt Werksschließung in Italien an"))
        assertTrue(Thema.STELLENABBAU in themen("Stellantis to close plants in Italy"))
    }

    @Test(timeout = 10000)
    fun fuehrungswechselAuchOhneNamen() {
        assertTrue(Thema.PERSONAL in themen("American Airlines Group (AAL) SEC Form 8-K: Leadership"))
        assertTrue(Thema.PERSONAL in themen("Airline announces leadership shake-up"))
        assertTrue(Thema.PERSONAL in themen("Konzern: CEO resigns as chief executive after dispute"))
        assertFalse(Thema.PERSONAL in themen("Form 8-K: Earnings release"))
        assertFalse(Thema.PERSONAL in themen("Airline takes leadership in premium travel"))
    }

    // ---- 5. studies and buy recommendation

    @Test(timeout = 10000)
    fun studienMitReduktionenSindPositiv() {
        assertTrue(Thema.STUDIE_POSITIV in themen("Biotech Presents Phase 1b Data in Patients Demonstrating Reductions in Disease Markers"))
        assertTrue(Thema.STUDIE_POSITIV in themen("New Drug Cut Sleep Apnea Severity by Up to 60%"))
        assertTrue(Thema.STUDIE_POSITIV in themen("Pill Reduces Sleep Apnea Events by 45%"))
        // counterexamples without clinical reference or without effect
        assertFalse(Thema.STUDIE_POSITIV in themen("Retailer Presents Sales Data Demonstrating Reductions in Churn"))
        assertFalse(Thema.STUDIE_POSITIV in themen("Company cuts staff by 60%"))
        // existing patterns stay
        assertTrue(Thema.STUDIE_POSITIV in themen("Drugmaker meets primary endpoint in Phase 3 trial"))
    }

    @Test(timeout = 10000)
    fun kaufempfehlungMitEinschub() {
        assertTrue(Thema.AUFSTUFUNG in themen("Analyst rät weiterhin zum Kauf der Allianz-Aktie"))
        assertTrue(Thema.AUFSTUFUNG in themen("Berenberg rät Anlegern zum Kauf von Siemens"))
        assertTrue(Thema.AUFSTUFUNG in themen("Bank rät zum Kauf"))
        assertTrue(Thema.ABSTUFUNG in themen("Analyst rät Anlegern weiterhin zum Verkauf von Bayer"))
        assertFalse(Thema.AUFSTUFUNG in themen("Analyst rät nicht zum Kauf von Bayer"))
        assertFalse(Thema.AUFSTUFUNG in themen("Verbraucherschützer rät zum Abwarten"))
    }

    // ---- 6. authority measure

    @Test(timeout = 10000)
    fun behoerdenmassnahmeOhneSchluesselwort() {
        assertTrue(Thema.ERMITTLUNG in themen("US suspends Infosys from Green Card programme"))
        assertTrue(Thema.ERMITTLUNG in themen("Regulator bans supplier from government contracts"))
        assertTrue(Thema.ERMITTLUNG in themen("Agency bars Huawei from federal procurement"))
        assertTrue(Thema.ERMITTLUNG in themen("Regulator revokes bank's licence"))
        assertTrue(Thema.ERMITTLUNG in themen("Behörde suspendiert Anbieter von der Ausschreibung"))
        // counterexamples: ban without authority and without program, easing
        assertFalse(Thema.ERMITTLUNG in themen("School bans smartphones from classrooms"))
        assertFalse(Thema.ERMITTLUNG in themen("US suspends tariffs on imports"))
        assertFalse(Thema.ERMITTLUNG in themen("Club suspends fan from stadium"))
    }

    // ---- 7. Abstufung (downgrade) only as analyst and rating downgrade

    @Test(timeout = 10000)
    fun abstufungNurFuerAnalystenUndRatings() {
        assertFalse(Thema.ABSTUFUNG in themen("Abstufungen beim Mieterschutz: Das ändert sich für Mieter"))
        assertFalse(Thema.ABSTUFUNG in themen("Länder beschließen Abstufung der Grundsteuer"))
        assertTrue(Thema.ABSTUFUNG in themen("Moody's droht mit Abstufung der Deutschen Bank"))
        assertTrue(Thema.ABSTUFUNG in themen("Analysten erwarten Abstufung der Aktie"))
        assertTrue(Thema.ABSTUFUNG in themen("S&P: Abstufung von Bayer auf BBB"))
        assertTrue(Thema.ABSTUFUNG in themen("Bonität von Thyssenkrupp: Abstufung durch Ratingagentur"))
        assertTrue(Thema.ABSTUFUNG in themen("Siemens: Herabstufung durch Berenberg"))
    }

    // ---- 8. filling stations and dealers are not the group

    @Test(timeout = 10000)
    fun tankstelleIstNichtDerKonzern() {
        assertFalse(Thema.KLAGE in themen("Michigan sues BP station", "BP p.l.c."))
        assertFalse(Thema.KLAGE in themen("Michigan verklagt BP-Tankstelle", "BP p.l.c."))
        assertFalse(Thema.KLAGE in themen("State sues Toyota dealership over fees", "Toyota Motor Corporation"))
        assertTrue(Thema.KLAGE in themen("Michigan sues BP over spill", "BP p.l.c."))
        assertTrue(Thema.KLAGE in themen("State sues Toyota over defects", "Toyota Motor Corporation"))
        val r = zurFirma("BP p.l.c.", "BP.L", "BP lifts dividend", "Michigan sues BP station", "Noise")
        assertFalse("Michigan sues BP station" in r)
        assertTrue("BP lifts dividend" in r)
    }
}
