package app.tryfolio.engine

import app.tryfolio.engine.NewsThemen.Thema
import app.tryfolio.engine.NewsThemen.Thema.CHIPS_KI
import app.tryfolio.engine.NewsThemen.Thema.FINANZIERUNG
import app.tryfolio.engine.NewsThemen.Thema.KRYPTO
import app.tryfolio.engine.NewsThemen.Thema.QUARTALSZAHLEN
import app.tryfolio.engine.NewsThemen.Thema.REGULIERUNG
import app.tryfolio.engine.NewsThemen.Thema.ROHSTOFFE
import app.tryfolio.engine.NewsThemen.Thema.UEBERNAHMEN
import app.tryfolio.engine.NewsThemen.Thema.ZINSEN
import app.tryfolio.i18n.NewsThemenTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 0.81: topic tags of the news (keywords in title and teaser, German and English).
class Fassung081NewsThemenTest {

    private fun checkIt(titel: String, vararg erwartet: Thema) =
        assertEquals(titel, erwartet.toList(), NewsThemen.topicsOf(titel))

    @Test fun quarterlyDates() {
        checkIt("Apple beats earnings estimates as iPhone sales climb", QUARTALSZAHLEN)
        checkIt("SAP hebt nach starkem Quartal die Prognose an", QUARTALSZAHLEN)
        checkIt("Siemens legt Quartalszahlen vor", QUARTALSZAHLEN)
        checkIt("Tesla Q3 results: revenue falls, profit beats estimates", QUARTALSZAHLEN)
        checkIt("Nvidia raises full-year guidance after record quarter", QUARTALSZAHLEN, CHIPS_KI)
    }

    @Test fun takeovers() {
        checkIt("Microsoft to acquire cybersecurity startup for \$2 billion", UEBERNAHMEN)
        checkIt("Siemens kündigt Übernahme eines Softwarehauses an", UEBERNAHMEN)
        checkIt("Bayer und Partner planen Fusion zweier Sparten", UEBERNAHMEN)
        checkIt("Samsung to merge with rival chipmaker in landmark merger deal", UEBERNAHMEN, CHIPS_KI)
    }

    @Test fun ratesStatement() {
        checkIt("Fed leaves interest rates unchanged", ZINSEN)
        checkIt("EZB senkt den Leitzins um 25 Basispunkte", ZINSEN)
        checkIt("Bank of England warns on inflation and rate cuts", ZINSEN)
        checkIt("Anleger warten auf die Fed-Entscheidung", ZINSEN)
    }

    @Test fun regulation() {
        checkIt("EU adopts new regulation on artificial intelligence", REGULIERUNG, CHIPS_KI)
        checkIt("Bundestag beschließt Gesetzentwurf zur Finanzaufsicht", REGULIERUNG)
        checkIt("US imposes new tariffs and sanctions on Chinese tech firms", REGULIERUNG)
    }

    @Test fun chipsAndAi() {
        checkIt("Nvidia unveils new AI chips for data centers", CHIPS_KI)
        checkIt("TSMC erweitert Produktion von Halbleitern", CHIPS_KI)
        checkIt("OpenAI launches new language model", CHIPS_KI)
        checkIt("Intel and AMD report results", CHIPS_KI)
    }

    @Test fun financingAndIpos() {
        checkIt("Startup raises \$50 million in Series B funding round", FINANZIERUNG)
        checkIt("Börsengang von Klarna: Aktie startet im Handel", FINANZIERUNG)
        checkIt("The company's IPO values it at \$5 billion", FINANZIERUNG)
    }

    @Test fun commoditiesAndEnergy() {
        checkIt("Oil prices jump as OPEC cuts output", ROHSTOFFE)
        checkIt("Ölpreis steigt nach Förderkürzung der Opec", ROHSTOFFE)
        checkIt("Gold price hits record high", ROHSTOFFE)
    }

    @Test fun cryptoOf() {
        checkIt("Bitcoin climbs above \$100,000", KRYPTO)
        checkIt("Coinbase shares rally as crypto market recovers", KRYPTO)
        checkIt("Kryptowährungen: Ethereum legt zu", KRYPTO)
        checkIt("Neuer Bitcoin-Fonds und Zinsentscheid der Fed bewegen die Märkte", ZINSEN, KRYPTO)
    }

    // counterexamples: same words in a different sense, no tag
    @Test fun counterExamplesWithoutTag() {
        checkIt("Frito-Lay chips recipe changes after customer complaints")
        checkIt("Kernfusion: Forscher melden neuen Rekord")
        checkIt("Machtübernahme im Land sorgt für Unruhe")
        checkIt("Median earnings of workers rose last year")
        checkIt("Regierung übernimmt die Kosten für den Ausbau")
        checkIt("I am fed up with this weather")
        checkIt("Fed up with long queues, travellers choose trains")
        checkIt("Cryptography researchers publish new encryption scheme")
        checkIt("Lithium-ion batteries power the new phone")
        checkIt("Olive oil recipe for summer salads")
        checkIt("Football club wins cup final")
        checkIt("Mobile World Congress opens in Barcelona")
        checkIt("Konfusion um neue Fahrpläne bei der Bahn")
        checkIt("Mortgage rates: what homebuyers need to know")
        checkIt("Jobs report beats expectations, unemployment falls")
        checkIt("Apple buys back shares worth \$10 billion")
    }

    // without a match in the title, the teaser decides only with two different features
    @Test fun teaserNeedsTwoFeatures() {
        assertEquals(
            listOf(QUARTALSZAHLEN),
            NewsThemen.topicsOf("Quarterly update released", "Das Unternehmen meldet Gewinn und Umsatz, der Gewinn sinkt und die Quartalszahlen liegen über den Erwartungen."),
        )
        assertEquals(
            listOf(CHIPS_KI),
            NewsThemen.topicsOf("Tech stocks slide", "The sell-off hit chipmakers, with Nvidia and TSMC among the biggest decliners as AI worries grew."),
        )
        assertEquals(listOf(KRYPTO), NewsThemen.topicsOf("Markets update", "Bitcoin and Ethereum rose while Coinbase gained."))
        // a single feature only in the teaser is not enough
        assertEquals(emptyList<Thema>(), NewsThemen.topicsOf("Markets update", "Gold price was flat."))
    }

    @Test fun atMostTwoTags() {
        val m = NewsThemen.topicsOf("Bitcoin, Nvidia AI chips, Fed interest rates, OPEC oil prices and new tariffs hit markets")
        assertEquals(NewsThemen.MAX_MARKEN, m.size)
        assertEquals(m.distinct(), m)
    }

    @Test fun emptyInputGivesNoTag() {
        assertEquals(emptyList<Thema>(), NewsThemen.topicsOf(""))
        assertEquals(emptyList<Thema>(), NewsThemen.topicsOf("", ""))
    }

    @Test fun everyTopicHasNamesInBothLanguages() {
        for (t in Thema.entries) for (de in listOf(true, false)) {
            assertTrue(NewsThemenTexte.markOf(de, t).isNotBlank())
            assertTrue(NewsThemenTexte.name(de, t).isNotBlank())
            assertTrue(!NewsThemenTexte.name(de, t).contains("—") && !NewsThemenTexte.name(de, t).contains(";"))
        }
        // eight topics of the text, plus banks and analyses (tag of the source)
        assertEquals(11, Thema.entries.size)
    }
}
