package app.tryfolio.engine

import app.tryfolio.market.IpoKalender
import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Lock-up periods ending soon (0.78): selection of the IPOs, end date from the period in the prospectus, storage and
// the locked share from the section „Shares Eligible for Future Sale“. The excerpts under resources/ipo are
// written after the usual wording of such prospectuses, companies and numbers are invented.
class Fassung078SperrfristTest {

    private fun prospectus(name: String): String = Rss.text(javaClass.classLoader!!.getResourceAsStream("ipo/$name.html")!!.readBytes())

    private fun offerOf(name: String, symbol: String?, tag: Long?, volumen: Double? = 100e6, status: IpoKalender.Status = IpoKalender.Status.PREIS) =
        IpoKalender.Angebot(name.lowercase(), symbol, name, "NASDAQ", "20.00", 5_000_000, volumen, tag, status)

    private val heute = 20_000L

    // ------------------------------------------------------------ Locked share

    @Test
    fun shareOfTheHolders() {
        val g = IpoProspekt.isBlocked(prospectus("sperre-anteil"))!!
        assertEquals(97.5, g.anteil, 1e-9)
        assertEquals(false, g.nachAngebot)
        // The period is in the same excerpt
        assertEquals(180, IpoProspekt.lockupDays(prospectus("sperre-anteil")))
    }

    @Test
    fun quantityAgainstAllShares() {
        val g = IpoProspekt.isBlocked(prospectus("sperre-stueck"))!!
        assertEquals(80.0, g.anteil, 1e-9)
        assertEquals(true, g.nachAngebot)
    }

    @Test
    fun contradictionOrNoInfoYieldsNothing() {
        assertNull(IpoProspekt.isBlocked(prospectus("sperre-uneinig")))
        // „substantially all“ is not a number
        assertNull(IpoProspekt.isBlocked(prospectus("prospekt-vorstand-zuerst")))
        assertNull(IpoProspekt.isBlocked("<html><body><p>Shares Eligible for Future Sale</p></body></html>"))
        // Outside the section nothing counts
        assertNull(IpoProspekt.isBlocked("<p>Holders of approximately 97% of our outstanding shares have signed lock-up agreements.</p>"))
        // The group „more than 5%“ is not a locked share
        assertNull(IpoProspekt.isBlocked("<h2>Shares Eligible for Future Sale</h2><p>Our officers and holders of more than 5% of our common stock have signed lock-up agreements.</p>"))
        // Freely tradable shares of the offering are not the locked ones
        assertNull(
            IpoProspekt.isBlocked(
                "<h2>Shares Eligible for Future Sale</h2><p>We will have 50,000,000 shares of common stock outstanding. All of the 18,000,000 shares " +
                    "sold in this offering will be freely tradable, except for shares subject to lock-up agreements.</p>",
            ),
        )
    }

    @Test
    fun excerptCarriesTheShare() {
        val a = IpoProspekt.readFrom(prospectus("sperre-anteil"))
        assertEquals(180, a.sperrfristTage)
        assertEquals(97.5, a.gesperrt!!.anteil, 1e-9)
        val g = IpoSperrfristen.lockupFromExcerpt(a, 5L)
        assertEquals(180, g.tage)
        assertEquals(97.5, g.anteil!!, 1e-9)
        // Without a period no share and no entry
        val ohne = IpoSperrfristen.lockupFromExcerpt(IpoProspekt.Auszug(null, emptyList(), null, IpoProspekt.Gesperrt(90.0, true)), 5L)
        assertNull(ohne.tage)
        assertNull(ohne.anteil)
        assertNull(IpoSperrfristen.lockupFromExcerpt(null, 5L).tage)
    }

    // ------------------------------------------------------------ List

    @Test
    fun candidatesWithoutShellCompaniesLargestFirst() {
        val liste = listOf(
            offerOf("Klein Corp", "KLN", heute - 100, 50e6),
            offerOf("Gross Corp", "GRS", heute - 150, 900e6),
            offerOf("Alpha Acquisition Corp", "ALPU", heute - 100, 2e9),
            offerOf("Ohne Kuerzel Inc", null, heute - 100),
            offerOf("Zu Alt Inc", "ALT", heute - IpoSperrfristen.ZURUECK_TAGE - 1),
            offerOf("Morgen Inc", "MRG", heute + 1),
            offerOf("Eingereicht Inc", "EIN", heute - 10, status = IpoKalender.Status.EINGEREICHT),
            offerOf("Gross Corp", "GRS", heute - 150, 900e6),
        )
        assertEquals(listOf("GRS", "KLN"), IpoSperrfristen.candidatesFor(liste, heute).map { it.symbol })
    }

    @Test
    fun onlyLockupsEndingWithinNinetyDays() {
        val a = offerOf("Bald Corp", "BLD", heute - 170)
        val b = offerOf("Heute Corp", "HTE", heute - 180)
        val c = offerOf("Vorbei Corp", "VRB", heute - 181)
        val d = offerOf("Spaet Corp", "SPT", heute - 89)
        val e = offerOf("Kurz Corp", "KRZ", heute - 60)
        val f = offerOf("Ohne Frist Corp", "OHN", heute - 170)
        val g = offerOf("Ungelesen Corp", "UNG", heute - 170)
        val gelesen = mapOf(
            IpoSperrfristen.keyOf(a) to IpoSperrfristen.Gelesen(180, 95.0, false, 1L),
            IpoSperrfristen.keyOf(b) to IpoSperrfristen.Gelesen(180, null, false, 1L),
            IpoSperrfristen.keyOf(c) to IpoSperrfristen.Gelesen(180, null, false, 1L),
            IpoSperrfristen.keyOf(d) to IpoSperrfristen.Gelesen(180, null, false, 1L),
            IpoSperrfristen.keyOf(e) to IpoSperrfristen.Gelesen(90, 80.0, true, 1L),
            IpoSperrfristen.keyOf(f) to IpoSperrfristen.Gelesen(null, null, false, 1L),
        )
        val liste = IpoSperrfristen.listEntries(listOf(a, b, c, d, e, f, g), gelesen, heute)
        // End today, in 10 and in 30 days; past, in 91 days, without a period and unread are missing
        assertEquals(listOf("HTE", "BLD", "KRZ"), liste.map { it.angebot.symbol })
        assertEquals(listOf(0L, 10L, 30L), liste.map { it.inTagen })
        assertEquals(heute + 10, liste[1].ende)
        assertEquals(95.0, liste[1].anteil!!, 1e-9)
        assertTrue(liste[2].nachAngebot)
        assertEquals(90, liste[2].tage)
    }

    @Test
    fun openOnlyUnreadAndOldFailures() {
        val tagMs = 86_400_000L
        val jetzt = 100 * tagMs
        val a = offerOf("A Corp", "AAA", heute - 10)
        val b = offerOf("B Corp", "BBB", heute - 10)
        val c = offerOf("C Corp", "CCC", heute - 10)
        val d = offerOf("D Corp", "DDD", heute - 10)
        val gelesen = mapOf(
            IpoSperrfristen.keyOf(a) to IpoSperrfristen.Gelesen(180, null, false, 1L),
            IpoSperrfristen.keyOf(b) to IpoSperrfristen.Gelesen(null, null, false, jetzt - tagMs),
            IpoSperrfristen.keyOf(c) to IpoSperrfristen.Gelesen(null, null, false, jetzt - IpoSperrfristen.ERNEUT_TAGE * tagMs),
        )
        assertEquals(listOf("CCC", "DDD"), IpoSperrfristen.openOnes(listOf(a, b, c, d), gelesen, jetzt).map { it.symbol })
        assertEquals(listOf("CCC"), IpoSperrfristen.openOnes(listOf(a, b, c, d), gelesen, jetzt, max = 1).map { it.symbol })
    }

    @Test
    fun storageThereAndBack() {
        val gelesen = mapOf(
            "AAA:19990" to IpoSperrfristen.Gelesen(180, 97.5, false, 123L),
            "BBB:19900" to IpoSperrfristen.Gelesen(90, null, true, 456L),
            "CCC:19800" to IpoSperrfristen.Gelesen(null, null, false, 789L),
        )
        assertEquals(gelesen, IpoSperrfristen.readFrom(IpoSperrfristen.writeOut(gelesen)))
        assertTrue(IpoSperrfristen.readFrom("").isEmpty())
        assertTrue(IpoSperrfristen.readFrom("kaputt\nAAA:1\t180").isEmpty())
        // Implausible values are dropped on reading
        assertNull(IpoSperrfristen.readFrom("AAA:1\t9999\t250\t0\t5").getValue("AAA:1").tage)
        assertNull(IpoSperrfristen.readFrom("AAA:1\t180\t250\t0\t5").getValue("AAA:1").anteil)
    }
}
