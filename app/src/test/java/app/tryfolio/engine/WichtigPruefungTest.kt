package app.tryfolio.engine

import app.tryfolio.market.Rss
import app.tryfolio.market.Wichtig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Misjudgements of the classification from a check on real titles (29.11.2026), per rule with examples from both directions.
class WichtigPruefungTest {

    private val t = 1_790_000_000_000L
    private fun e(titel: String, her: String = "cnbc.com") = Rss.Eintrag(titel, titel, t, herausgeber = her, quelle = her)
    private fun p(titel: String, her: String = "cnbc.com") = Wichtig.assess(e(titel, her)).punkte

    private fun isImportant(vararg titel: String, min: Int = 5) {
        for (s in titel) assertTrue("$s -> ${Wichtig.assess(e(s))}", p(s) >= min)
    }

    private fun unimportant(vararg titel: String, her: String = "cnbc.com") {
        for (s in titel) assertEquals("$s -> ${Wichtig.assess(e(s, her))}", 0, p(s, her))
    }

    @Test
    fun centralBankLeadersAndRateOutlook() {
        isImportant("Spanier Hernández de Cos soll Nachfolger von EZB-Chefin Lagarde werden", "Deutscher Ökonom Brunnermeier als EZB-Chefvolkswirt nominiert", min = 6)
        isImportant("Spain's Pablo Hernández de Cos set to lead European Central Bank", min = 6)
        isImportant("St. Louis Fed's Musalem says four more rate hikes may be needed in coming months")
    }

    @Test
    fun electionsAndSummits() {
        isImportant("Spanish Right-Wing Bloc Set to Win Majority in General Election", "Vorgezogene Parlamentswahl - Spanien: Rechtsbündnis laut Prognosen vorn",
            "ROUNDUP/Prognosen: Rechte Opposition gewinnt Neuwahl in Spanien")
        isImportant("Merz verkündet vorzeitiges Ende des EU-Sondergipfels", "EU-Haushalt: Kampf um bis zu zwei Billionen Euro")
        // Regional referendums and elections in everyday use do not count
        assertEquals(0, p("Ministerpräsidentenwahl in Sachsen-Anhalt: BSW will sich enthalten"))
        assertEquals(0, p("Local election results in the village council vote"))
    }

    @Test
    fun warHeadlines() {
        isImportant("Straße von Hormus - Zwei Tanker laut iranischen Angaben auf Seeminen gefahren und in Brand geraten", min = 6)
        isImportant("Yemen's Houthis say they struck two Saudi gas plants in eastern province", min = 6)
        isImportant("Myanmar air raids kill at least 70 civilians, including children", min = 6)
        isImportant("Russische Drohnen treffen erneut Tabakfabrik", min = 6)
        isImportant("Nahost - Pakistan entsendet Truppen nach Saudi-Arabien", min = 6)
        isImportant("Mehr als 6.000 Tote durch Ebola-Epidemie in der Demokratischen Republik Kongo")
        // Idioms with war (Krieg) do not count
        unimportant("Guitar wars - the transatlantic battle over the Stratocaster", "War of words: Israel's debate over a label")
    }

    @Test
    fun economyAndTrade() {
        isImportant("Fed's preferred inflation gauge accelerated to 3.8% in October", "Japan's economy unexpectedly contracts in third-quarter as energy costs bite",
            "Wholesale prices rose 0.3% in October, putting annual rate at 6.5%", "Record diesel prices drive UK inflation to 1-year high of 3.6%",
            "Reallöhne sind im Sommer langsamer gewachsen", "Einigung im Tarifstreit der Metall- und Elektroindustrie", "Konjunktur: Inflation in Spanien und Frankreich lässt überraschend nach")
        isImportant("Trump Administration Unveils New Tariffs for China, EU and More, Citing Unfair Practices")
        isImportant("Nvidia Halts Sales to Southeast Asia as U.S. Tightens China Restrictions", min = 6)
    }

    @Test
    fun marketAndCompanies() {
        isImportant("US stocks fall further as fears over AI intensify", "Nvidia-Affäre lässt Aktie einbrechen", "Bitcoin Heads for Its Worst Month Since June 2022",
            "AMD dives on short seller report of alleged China exposure")
        isImportant("SAP erwägt offenbar Abbau von Tausenden Stellen", "Märkte: EU erlaubt Deutscher Börse Milliarden-Übernahme von Allfunds",
            "Federal regulators close United Fidelity in biggest U.S. bank closure since 2024")
    }

    @Test
    fun guidesOffersAndBlogs() {
        unimportant("Billionaire Investor Bill Ackman Has Invested 32% of Pershing Square's Stock Portfolio in Just 3 AI Stocks", her = "The Motley Fool")
        unimportant("What Jensen Huang's Return Means for Nvidia Investors", her = "The Motley Fool")
        unimportant("Anlagedepot-Update: Bester DAX-Wert der Woche: Mein Einstieg bei Rheinmetall", her = "wallstreet-online")
        unimportant("The best Cyber Monday deals you can already shop", her = "The Verge")
        unimportant("How Energy Drinks Found a \$4 Billion Untapped Market in Women", her = "WSJ")
        // typographic apostrophe counts like the straight one
        assertEquals("Ratgeber", Wichtig.isExcludedTerm(e("\$7 Billion in Bitcoin Options Just Expired: Here’s What It Means", "decrypt.co")))
    }

    @Test
    fun miscellaneousStaysMiscellaneous() {
        unimportant("Bier-Rückruf in Bayern: Auf der Flasche steht „Alkoholfrei“ – doch der Inhalt hat es in sich", her = "Rosenheim24")
        unimportant("Former colonel arrested for alleged atrocities during Guatemala's civil war", her = "Al Jazeera")
        // „bayer“ is not Bavaria, Bundesbank warnings are not consumer warnings
        assertFalse(Wichtig.mentionsMajorCompany("Rückruf in Bayern"))
        assertTrue(Wichtig.mentionsMajorCompany("Bayer-Aktie fällt nach Urteil"))
        assertFalse(Wichtig.isShowBusiness("Bundesbank warnt vor erhöhten Risiken für das deutsche Finanzsystem"))
    }
}
