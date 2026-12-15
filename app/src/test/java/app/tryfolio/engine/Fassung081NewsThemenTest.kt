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

// Fassung 0.81: Themen-Marken der Nachrichten (Schlagwoerter in Titel und Anriss, Deutsch und Englisch).
class Fassung081NewsThemenTest {

    private fun pruefe(titel: String, vararg erwartet: Thema) =
        assertEquals(titel, erwartet.toList(), NewsThemen.themen(titel))

    @Test fun quartalszahlen() {
        pruefe("Apple beats earnings estimates as iPhone sales climb", QUARTALSZAHLEN)
        pruefe("SAP hebt nach starkem Quartal die Prognose an", QUARTALSZAHLEN)
        pruefe("Siemens legt Quartalszahlen vor", QUARTALSZAHLEN)
        pruefe("Tesla Q3 results: revenue falls, profit beats estimates", QUARTALSZAHLEN)
        pruefe("Nvidia raises full-year guidance after record quarter", QUARTALSZAHLEN, CHIPS_KI)
    }

    @Test fun uebernahmen() {
        pruefe("Microsoft to acquire cybersecurity startup for \$2 billion", UEBERNAHMEN)
        pruefe("Siemens kündigt Übernahme eines Softwarehauses an", UEBERNAHMEN)
        pruefe("Bayer und Partner planen Fusion zweier Sparten", UEBERNAHMEN)
        pruefe("Samsung to merge with rival chipmaker in landmark merger deal", UEBERNAHMEN, CHIPS_KI)
    }

    @Test fun zinsen() {
        pruefe("Fed leaves interest rates unchanged", ZINSEN)
        pruefe("EZB senkt den Leitzins um 25 Basispunkte", ZINSEN)
        pruefe("Bank of England warns on inflation and rate cuts", ZINSEN)
        pruefe("Anleger warten auf die Fed-Entscheidung", ZINSEN)
    }

    @Test fun regulierung() {
        pruefe("EU adopts new regulation on artificial intelligence", REGULIERUNG, CHIPS_KI)
        pruefe("Bundestag beschließt Gesetzentwurf zur Finanzaufsicht", REGULIERUNG)
        pruefe("US imposes new tariffs and sanctions on Chinese tech firms", REGULIERUNG)
    }

    @Test fun chipsUndKi() {
        pruefe("Nvidia unveils new AI chips for data centers", CHIPS_KI)
        pruefe("TSMC erweitert Produktion von Halbleitern", CHIPS_KI)
        pruefe("OpenAI launches new language model", CHIPS_KI)
        pruefe("Intel and AMD report results", CHIPS_KI)
    }

    @Test fun finanzierungUndBoersengaenge() {
        pruefe("Startup raises \$50 million in Series B funding round", FINANZIERUNG)
        pruefe("Börsengang von Klarna: Aktie startet im Handel", FINANZIERUNG)
        pruefe("The company's IPO values it at \$5 billion", FINANZIERUNG)
    }

    @Test fun rohstoffeUndEnergie() {
        pruefe("Oil prices jump as OPEC cuts output", ROHSTOFFE)
        pruefe("Ölpreis steigt nach Förderkürzung der Opec", ROHSTOFFE)
        pruefe("Gold price hits record high", ROHSTOFFE)
    }

    @Test fun krypto() {
        pruefe("Bitcoin climbs above \$100,000", KRYPTO)
        pruefe("Coinbase shares rally as crypto market recovers", KRYPTO)
        pruefe("Kryptowährungen: Ethereum legt zu", KRYPTO)
        pruefe("Neuer Bitcoin-Fonds und Zinsentscheid der Fed bewegen die Märkte", ZINSEN, KRYPTO)
    }

    // Gegenbeispiele: gleiche Woerter in anderem Sinn, keine Marke
    @Test fun gegenbeispieleOhneMarke() {
        pruefe("Frito-Lay chips recipe changes after customer complaints")
        pruefe("Kernfusion: Forscher melden neuen Rekord")
        pruefe("Machtübernahme im Land sorgt für Unruhe")
        pruefe("Median earnings of workers rose last year")
        pruefe("Regierung übernimmt die Kosten für den Ausbau")
        pruefe("I am fed up with this weather")
        pruefe("Fed up with long queues, travellers choose trains")
        pruefe("Cryptography researchers publish new encryption scheme")
        pruefe("Lithium-ion batteries power the new phone")
        pruefe("Olive oil recipe for summer salads")
        pruefe("Football club wins cup final")
        pruefe("Mobile World Congress opens in Barcelona")
        pruefe("Konfusion um neue Fahrpläne bei der Bahn")
        pruefe("Mortgage rates: what homebuyers need to know")
        pruefe("Jobs report beats expectations, unemployment falls")
        pruefe("Apple buys back shares worth \$10 billion")
    }

    // Ohne Treffer im Titel entscheidet der Anriss erst bei zwei verschiedenen Merkmalen
    @Test fun anrissBrauchtZweiMerkmale() {
        assertEquals(
            listOf(QUARTALSZAHLEN),
            NewsThemen.themen("Quarterly update released", "Das Unternehmen meldet Gewinn und Umsatz, der Gewinn sinkt und die Quartalszahlen liegen über den Erwartungen."),
        )
        assertEquals(
            listOf(CHIPS_KI),
            NewsThemen.themen("Tech stocks slide", "The sell-off hit chipmakers, with Nvidia and TSMC among the biggest decliners as AI worries grew."),
        )
        assertEquals(listOf(KRYPTO), NewsThemen.themen("Markets update", "Bitcoin and Ethereum rose while Coinbase gained."))
        // Ein einzelnes Merkmal nur im Anriss reicht nicht
        assertEquals(emptyList<Thema>(), NewsThemen.themen("Markets update", "Gold price was flat."))
    }

    @Test fun hoechstensZweiMarken() {
        val m = NewsThemen.themen("Bitcoin, Nvidia AI chips, Fed interest rates, OPEC oil prices and new tariffs hit markets")
        assertEquals(NewsThemen.MAX_MARKEN, m.size)
        assertEquals(m.distinct(), m)
    }

    @Test fun leereEingabeGibtKeineMarke() {
        assertEquals(emptyList<Thema>(), NewsThemen.themen(""))
        assertEquals(emptyList<Thema>(), NewsThemen.themen("", ""))
    }

    @Test fun jedesThemaHatNamenInBeidenSprachen() {
        for (t in Thema.entries) for (de in listOf(true, false)) {
            assertTrue(NewsThemenTexte.marke(de, t).isNotBlank())
            assertTrue(NewsThemenTexte.name(de, t).isNotBlank())
            assertTrue(!NewsThemenTexte.name(de, t).contains("—") && !NewsThemenTexte.name(de, t).contains(";"))
        }
        // Acht Themen des Textes, dazu Banken und Analysen (Marke der Quelle)
        assertEquals(11, Thema.entries.size)
    }
}
