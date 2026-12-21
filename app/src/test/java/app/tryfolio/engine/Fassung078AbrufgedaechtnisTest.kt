package app.tryfolio.engine

import app.tryfolio.data.CompanyInfo
import app.tryfolio.engine.Abrufgedaechtnis.MINUTE
import app.tryfolio.engine.Abrufgedaechtnis.Speicher
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NasdaqAbruf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Lock after rejected fetches: tiers, Retry-After, a rejection overwrites nothing, restore after restart
class Fassung078AbrufgedaechtnisTest {

    private val stunde = 60 * MINUTE

    @Test
    fun backoffSteps5Min30Min2Hours12Hours() {
        val s = Speicher()
        var jetzt = 1_000_000L
        val erwartet = listOf(5 * MINUTE, 30 * MINUTE, 2 * stunde, 12 * stunde, 12 * stunde)
        for (ms in erwartet) {
            val sp = s.rejectionOf("q:wikipedia", 429, null, jetzt)
            assertEquals(jetzt + ms, sp.bis)
            assertTrue(s.isBlocked("q:wikipedia", jetzt + ms - 1))
            assertFalse(s.isBlocked("q:wikipedia", jetzt + ms))
            jetzt += ms
        }
    }

    @Test
    fun levelDoesNotRiseDuringBlock() {
        val s = Speicher()
        val erste = s.rejectionOf("k", 429, null, 0L)
        val zweite = s.rejectionOf("k", 429, null, 60_000L)
        assertEquals(erste, zweite)
        assertEquals(1, s.blockEntry("k")!!.stufe)
    }

    @Test
    fun retryAfterIsHonored() {
        assertEquals(120_000L, Abrufgedaechtnis.retryAfterMs("120"))
        assertEquals(120_000L, Abrufgedaechtnis.retryAfterMs(" 120 "))
        assertEquals(1_000L, Abrufgedaechtnis.retryAfterMs("0"))
        assertEquals(12 * stunde, Abrufgedaechtnis.retryAfterMs("99999999"))
        assertNull(Abrufgedaechtnis.retryAfterMs("Wed, 21 Oct 2026 07:28:00 GMT"))
        assertNull(Abrufgedaechtnis.retryAfterMs(null))
        assertNull(Abrufgedaechtnis.retryAfterMs("-5"))
        val s = Speicher()
        assertEquals(10_000L + 90_000L, s.rejectionOf("k", 429, "90", 10_000L).bis)
        // A date counts as not stated: then the tier schedule
        assertEquals(5 * MINUTE, Speicher().rejectionOf("k", 429, "Wed, 21 Oct 2026 07:28:00 GMT", 0L).bis)
    }

    @Test
    fun sourceMinimumAppliesToBackoff() {
        assertEquals(10 * MINUTE, Speicher().rejectionOf("k", 429, null, 0L, mindestMs = 10 * MINUTE).bis)
        assertEquals(5 * MINUTE, Speicher().rejectionOf("k", 429, null, 0L, mindestMs = 60_000L).bis)
    }

    @Test
    fun forbiddenRisesOnlyToSecondLevel() {
        val s = Speicher()
        var jetzt = 0L
        var letzteWartezeit = 0L
        repeat(5) {
            val sp = s.rejectionOf("q:sec", 403, null, jetzt)
            letzteWartezeit = sp.bis - jetzt
            jetzt = sp.bis
        }
        assertEquals(2, s.blockEntry("q:sec")!!.stufe)
        assertEquals(30 * MINUTE, letzteWartezeit)
    }

    @Test
    fun successLiftsBlockAndBackoffRestarts() {
        val s = Speicher()
        s.rejectionOf("k", 429, null, 0L)
        assertTrue(s.markSuccess("k"))
        assertFalse(s.markSuccess("k"))
        assertNull(s.blockEntry("k"))
        assertEquals(5 * MINUTE, s.rejectionOf("k", 429, null, 10 * MINUTE).bis - 10 * MINUTE)
    }

    @Test
    fun backoffRestartsAfterOneDay() {
        val s = Speicher()
        val erste = s.rejectionOf("k", 429, null, 0L)
        s.rejectionOf("k", 429, null, erste.bis)
        assertEquals(2, s.blockEntry("k")!!.stufe)
        val spaeter = s.blockEntry("k")!!.bis + Abrufgedaechtnis.VERGESSEN_MS + 1
        assertEquals(1, s.rejectionOf("k", 429, null, spaeter).stufe)
    }

    @Test
    fun restartRestoresBlocksFromText() {
        val a = Speicher()
        val jetzt = 5_000_000L
        val s1 = a.rejectionOf("q:wikipedia", 429, "600", jetzt)
        val s2 = a.rejectionOf("firma:NVDA", 0, null, jetzt)
        val text = a.text(jetzt)
        val b = Speicher()
        b.loadFrom(text, jetzt + 1_000L)
        assertEquals(s1, b.blockEntry("q:wikipedia"))
        assertEquals(s2, b.blockEntry("firma:NVDA"))
        assertTrue(b.isBlocked("q:wikipedia", jetzt + 599_000L))
        assertFalse(b.isBlocked("q:wikipedia", jetzt + 600_000L))
        // Damaged lines are dropped individually
        val c = Speicher()
        c.loadFrom("kaputt\nk\tabc\t1\n\t5\t1\nok\t${jetzt + 1000}\t3\nzuwenig\t5", jetzt)
        assertEquals(1, c.countOf())
        assertEquals(3, c.blockEntry("ok")!!.stufe)
        // Long expired entries are not loaded
        val d = Speicher()
        d.loadFrom("alt\t0\t2", Abrufgedaechtnis.VERGESSEN_MS + 1)
        assertEquals(0, d.countOf())
        // Tab and line break in the key do not destroy the store
        val e = Speicher()
        e.rejectionOf("a\tb\nc", 429, null, jetzt)
        val f = Speicher()
        f.loadFrom(e.text(jetzt), jetzt)
        assertEquals(1, f.countOf())
    }

    @Test
    fun sizeIsBoundedOlderDrops() {
        val s = Speicher(maxEintraege = 3)
        for (i in 1..5) s.rejectionOf("k$i", 429, null, i * 1_000L)
        assertEquals(3, s.countOf())
        assertNull(s.blockEntry("k1"))
        assertNull(s.blockEntry("k2"))
        assertNotNull(s.blockEntry("k5"))
    }

    @Test
    fun errorPageInsteadOfDataIsDetected() {
        assertTrue(Abrufgedaechtnis.isHtmlInsteadOfData("<!DOCTYPE html><html><body>Too many requests</body></html>"))
        assertTrue(Abrufgedaechtnis.isHtmlInsteadOfData("﻿  \n<html lang=\"en\">"))
        assertFalse(Abrufgedaechtnis.isHtmlInsteadOfData("{\"query\":{\"search\":[]}}"))
        assertFalse(Abrufgedaechtnis.isHtmlInsteadOfData("<?xml version=\"1.0\"?><rss></rss>"))
        assertFalse(Abrufgedaechtnis.isHtmlInsteadOfData(null))
        assertTrue(Abrufgedaechtnis.isRejected(429))
        assertTrue(Abrufgedaechtnis.isRejected(403))
        assertTrue(Abrufgedaechtnis.isRejected(503))
        assertFalse(Abrufgedaechtnis.isRejected(404))
        assertFalse(Abrufgedaechtnis.isRejected(200))
        assertFalse(Abrufgedaechtnis.isRejected(0))
    }

    @Test
    fun rejectionOverwritesNoDescription() {
        val alt = CompanyInfo(
            "NVDA", "US67066G1040", "logo", "https://www.nvidia.com", "Beschreibung de", "Description en", fetchedAt = 1L,
            missing = false, articleDe = "https://de.wikipedia.org/wiki/Nvidia", articleEn = "https://en.wikipedia.org/wiki/Nvidia",
        )
        // Search found nothing despite responses: the earlier match stays, only the fetch time advances
        val keinFund = Abrufgedaechtnis.keepCompanyInfo(CompanyInfo("NVDA", fetchedAt = 99L, missing = true), alt)
        assertEquals(alt.copy(fetchedAt = 99L), keinFund)
        assertFalse(keinFund.missing)
        // Summary did not arrive: descriptions stay, new fields are added
        val teilweise = Abrufgedaechtnis.keepCompanyInfo(CompanyInfo("NVDA", "", "", "", "", "", fetchedAt = 50L, articleDe = "https://de.wikipedia.org/wiki/Neu"), alt)
        assertEquals("Beschreibung de", teilweise.descriptionDe)
        assertEquals("Description en", teilweise.descriptionEn)
        assertEquals("logo", teilweise.logoUrl)
        assertEquals("https://de.wikipedia.org/wiki/Neu", teilweise.articleDe)
        assertEquals(50L, teilweise.fetchedAt)
        // Without earlier data the new state applies, even without a find
        val leer = CompanyInfo("X", fetchedAt = 5L, missing = true)
        assertEquals(leer, Abrufgedaechtnis.keepCompanyInfo(leer, null))
        assertEquals(leer, Abrufgedaechtnis.keepCompanyInfo(leer, CompanyInfo("X", fetchedAt = 1L, missing = true)))
        // A new match replaces an earlier non-find
        val treffer = CompanyInfo("X", descriptionEn = "Hit", fetchedAt = 7L)
        assertEquals(treffer, Abrufgedaechtnis.keepCompanyInfo(treffer, CompanyInfo("X", fetchedAt = 1L, missing = true)))
    }

    // Store with a controllable clock, as the app uses it across a restart
    private class Ablage(val speicher: Speicher, val zeit: () -> Long) : Abrufgedaechtnis.Dienst {
        override fun blockedUntil(schluessel: String) = speicher.untilFor(schluessel, zeit())
        override fun rejectionOf(schluessel: String, code: Int, retryAfter: String?, mindestMs: Long) =
            speicher.rejectionOf(schluessel, code, retryAfter, zeit(), mindestMs).bis
        override fun markSuccess(schluessel: String) { speicher.markSuccess(schluessel) }
    }

    @Test
    fun nasdaqPauseSurvivesRestart() = runBlocking {
        var zeit = 10_000_000L
        var abrufe = 0
        var antwort = MarketApi.Antwort(429, null, mapOf("retry-after" to "3600"))
        val ablage1 = Ablage(Speicher()) { zeit }
        val a = NasdaqAbruf(netz = { _ -> abrufe += 1; antwort }, uhr = { zeit }, abstandMs = 0, sperre = ablage1)
        val lesen: (String) -> List<Int>? = { listOf(it.length) }
        assertNull(a.fetchOrGet("adr", { 60_000L }, lesen))
        assertEquals(1, abrufe)
        assertTrue(a.isPaused())
        // Restart: new instance, locks from the stored text
        val text = ablage1.speicher.text(zeit)
        val geladen = Speicher().also { it.loadFrom(text, zeit) }
        val b = NasdaqAbruf(netz = { _ -> abrufe += 1; antwort }, uhr = { zeit }, abstandMs = 0, sperre = Ablage(geladen) { zeit })
        assertTrue(b.isPaused())
        assertNull(b.fetchOrGet("adr", { 60_000L }, lesen))
        assertEquals(1, abrufe)
        // Retry-After (one hour) determines the end
        zeit += 3_600_000L - 1
        assertTrue(b.isPaused())
        zeit += 1
        assertFalse(b.isPaused())
        antwort = MarketApi.Antwort(200, "abc")
        assertEquals(listOf(3), b.fetchOrGet("adr", { 60_000L }, lesen))
        assertEquals(2, abrufe)
        // Success lifts the remembered lock
        assertNull(geladen.blockEntry("nasdaq"))
    }

    @Test
    fun nasdaqErrorPageIsRememberedAsRejection() = runBlocking {
        var zeit = 0L
        val speicher = Speicher()
        val a = NasdaqAbruf(netz = { _ -> MarketApi.Antwort(200, "<html><body>Access denied</body></html>") }, uhr = { zeit }, abstandMs = 0, sperre = Ablage(speicher) { zeit })
        assertNull(a.fetchOrGet("adr", { 60_000L }) { _: String -> null as List<Int>? })
        assertNotNull(speicher.blockEntry("nasdaq"))
        assertTrue(speicher.isBlocked("nasdaq", 1_000L))
    }

    @Test
    fun nasdaqNoDataWithoutRejectionPausesOnlyForSession() = runBlocking {
        var zeit = 0L
        val speicher = Speicher()
        val a = NasdaqAbruf(netz = { _ -> MarketApi.Antwort(404, null) }, uhr = { zeit }, abstandMs = 0, sperre = Ablage(speicher) { zeit })
        assertNull(a.fetchOrGet("adr", { 60_000L }) { _: String -> null as List<Int>? })
        assertTrue(a.isPaused())
        assertNull(speicher.blockEntry("nasdaq"))
    }
}
