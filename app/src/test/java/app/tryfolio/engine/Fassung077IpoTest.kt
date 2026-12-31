package app.tryfolio.engine

import app.tryfolio.market.IpoKalender
import app.tryfolio.market.IpoKalender.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Overview of IPOs (0.77), names and amounts invented.
class Fassung077IpoTest {
    private val heute = LocalDate.of(2026, 11, 11).toEpochDay()

    private fun a(
        name: String, status: Status, volumen: Double? = null, preis: String? = null,
        tag: Long? = null, symbol: String? = null,
    ) = IpoKalender.Angebot(name.lowercase(), symbol, name, "NASDAQ", preis, null, volumen, tag, status)

    @Test
    fun searchTextWithoutLegalForm() {
        assertEquals("\"Acme\" IPO", IpoUebersicht.nameSearchText("Acme, PBC"))
        assertEquals("\"Bambusa Therapeutics\" IPO", IpoUebersicht.nameSearchText("Bambusa Therapeutics, Inc."))
        assertEquals("\"Nordlicht\" IPO", IpoUebersicht.nameSearchText("Nordlicht Holdings Ltd"))
        assertEquals("Acme", IpoUebersicht.companyCore("Acme PBC"))
    }

    @Test
    fun headlineNameMatching() {
        assertTrue(IpoUebersicht.doesNameMatch("Acme sets IPO price range at \$70 to \$78", "Acme, PBC"))
        assertTrue(IpoUebersicht.doesNameMatch("Börsengang: ACME peilt Bewertung an", "Acme, PBC"))
        assertFalse(IpoUebersicht.doesNameMatch("Acmeville opens new plant", "Acme, PBC"))
        assertFalse(IpoUebersicht.doesNameMatch("Tech IPOs return to the market", "Acme, PBC"))
        // a core that is too short gives no match
        assertFalse(IpoUebersicht.doesNameMatch("AB reports", "AB Inc."))
    }

    @Test
    fun latestHeadlineOnlyWithCompanyName() {
        val m = listOf(
            app.tryfolio.engine.LaenderZusatz.Meldung("Acme prices IPO", "https://x.test/1", 100L, "CNBC"),
            app.tryfolio.engine.LaenderZusatz.Meldung("Acme sets terms", "https://x.test/2", 300L, "UPI"),
            app.tryfolio.engine.LaenderZusatz.Meldung("Markets rally on IPO news", "https://x.test/3", 900L, "Yahoo"),
            app.tryfolio.engine.LaenderZusatz.Meldung("Acme without link", "", 800L, "Yahoo"),
        )
        assertEquals("Acme sets terms", IpoUebersicht.newestRows(m, "Acme, PBC")!!.titel)
        assertNull(IpoUebersicht.newestRows(m, "Zeta Corp"))
        assertNull(IpoUebersicht.newestRows(emptyList(), "Acme, PBC"))
    }

    @Test
    fun placeholderAmount() {
        assertTrue(IpoUebersicht.placeholderFiling(a("Acme, PBC", Status.EINGEREICHT, 1_000_000_000.0)))
        assertFalse(IpoUebersicht.placeholderFiling(a("Acme, PBC", Status.EINGEREICHT, null)))
        assertFalse(IpoUebersicht.placeholderFiling(a("Acme, PBC", Status.EINGEREICHT, 1_000_000_000.0, preis = "14.00-16.00")))
        assertFalse(IpoUebersicht.placeholderFiling(a("Acme, PBC", Status.ANGEKUENDIGT, 500_000_000.0, preis = "70.00-78.00")))
    }

    @Test
    fun largeListingsWithoutShellsAndSmallOnes() {
        val liste = listOf(
            a("Acme, PBC", Status.EINGEREICHT, 1_000_000_000.0),
            a("Beta Robotics Inc.", Status.ANGEKUENDIGT, 600_000_000.0, "20.00-22.00", heute + 3),
            a("Gamma Acquisition Corp.", Status.EINGEREICHT, 2_000_000_000.0),
            a("Delta Bio Inc.", Status.ANGEKUENDIGT, 80_000_000.0, "10.00", heute + 2),
            a("Epsilon Energy Inc.", Status.PREIS, 900_000_000.0, "30.00", heute - 2),
            a("Zeta Labs Inc.", Status.EINGEREICHT, 300_000_000.0),
            a("Eta Mining Inc.", Status.ZURUECK, 700_000_000.0),
        )
        assertEquals(listOf("Acme, PBC", "Beta Robotics Inc.", "Zeta Labs Inc."), IpoUebersicht.largestOfferings(liste).map { it.name })
        assertEquals(listOf("Acme, PBC"), IpoUebersicht.largestOfferings(liste, 1).map { it.name })
    }

    @Test
    fun listLargeFirstShellsLast() {
        val l = IpoUebersicht.largestFirst(
            listOf(
                a("Gamma Acquisition Corp.", Status.EINGEREICHT, 2_000_000_000.0),
                a("Zeta Labs Inc.", Status.EINGEREICHT, 300_000_000.0),
                a("Acme, PBC", Status.EINGEREICHT, 1_000_000_000.0),
            ),
        )
        assertEquals(listOf("Acme, PBC", "Zeta Labs Inc.", "Gamma Acquisition Corp."), l.map { it.name })
    }

    @Test
    fun headerNumbers() {
        val k = IpoUebersicht.headerOf(
            listOf(
                a("A", Status.ANGEKUENDIGT, tag = heute + 1),
                a("B", Status.ANGEKUENDIGT, tag = heute + 5),
                a("C", Status.EINGEREICHT, tag = heute - 3),
                a("D", Status.PREIS, tag = heute - 5),
                a("E", Status.PREIS, tag = heute - 30),
                a("F", Status.PREIS, tag = heute - 31),
                a("F2", Status.PREIS, tag = heute - 76),
                a("G", Status.PREIS, tag = null),
                a("H", Status.ZURUECK, tag = heute - 2),
            ),
            heute,
        )
        assertEquals(IpoUebersicht.Kopf(2, 1, 3), k)
    }

    @Test
    fun volumeSumWithoutPlaceholders() {
        val s = IpoUebersicht.totalVolume(
            listOf(
                a("A", Status.EINGEREICHT, 1_000_000_000.0),
                a("B", Status.ANGEKUENDIGT, 100.0, "5.00"),
                a("C", Status.PREIS, 50.0, "5.00"),
                a("D", Status.PREIS, null),
            ),
        )
        assertEquals(150.0, s, 1e-9)
    }

    @Test
    fun fetchMonthsWithFollowingMonth() {
        val m = IpoUebersicht.fetchMonths(LocalDate.of(2026, 11, 11))
        assertEquals(listOf(12, 11, 10, 9), m.map { it.monthValue })
        assertEquals(2026, m.first().year)
        val jahr = IpoUebersicht.fetchMonths(LocalDate.of(2026, 12, 31))
        assertEquals(LocalDate.of(2027, 1, 31), jahr.first())
        assertEquals(listOf(1, 12, 11, 10), jahr.map { it.monthValue })
    }
    // Report: headlines on date and price take precedence if they are not much older than the newest one
    @Test
    fun reportPrefersDateAndPrice() {
        val tag = 86_400_000L
        fun m(titel: String, zeit: Long) = LaenderZusatz.Meldung(titel, "https://beispiel.test/" + zeit, zeit, "Quelle")
        val allgemein = m("Acme erwaegt hoehere Bewertung beim IPO", 20 * tag)
        val termin = m("Acme: Preisspanne steht, Erstnotiz am Donnerstag", 18 * tag)
        val alt = m("Acme nennt Preisspanne", 2 * tag)
        assertEquals(termin, IpoUebersicht.newestRows(listOf(allgemein, termin), "Acme, Inc."))
        // too old: the newest one wins
        assertEquals(allgemein, IpoUebersicht.newestRows(listOf(allgemein, alt), "Acme, Inc."))
        assertEquals(allgemein, IpoUebersicht.newestRows(listOf(allgemein), "Acme, Inc."))
        assertTrue(IpoUebersicht.mentionsDate("Acme sets price range for IPO"))
        assertFalse(IpoUebersicht.mentionsDate("Acme waechst schneller"))
    }
    // Shell companies: also recognised when filed without a price, so that they are not listed among the large offerings
    @Test
    fun shellCompanyWithoutPrice() {
        assertTrue(a("Nordkap Capital Corp XIV", Status.EINGEREICHT, 345e6, symbol = "NKXIU").spac)
        assertTrue(a("Seeadler Acquisition II", Status.EINGEREICHT, 172e6, symbol = "SEAA").spac)
        assertTrue(a("Lower Fjord Acquisitions", Status.EINGEREICHT, 230e6).spac)
        // a four-letter symbol ending in U without a price is not a shell company
        assertFalse(a("Bambusa Search Inc", Status.EINGEREICHT, 500e6, symbol = "BAMU").spac)
        assertTrue(a("Bambusa Units", Status.ANGEKUENDIGT, 100e6, preis = "10.00", symbol = "BAMU").spac)
        assertFalse(a("Acme, PBC", Status.EINGEREICHT, 1e9, symbol = "ACM").spac)
        val gross = IpoUebersicht.largestOfferings(listOf(a("Nordkap Capital Corp XIV", Status.EINGEREICHT, 345e6, symbol = "NKXIU"), a("Acme, PBC", Status.EINGEREICHT, 1e9, symbol = "ACM")))
        assertEquals(listOf("Acme, PBC"), gross.map { it.name })
    }
}
