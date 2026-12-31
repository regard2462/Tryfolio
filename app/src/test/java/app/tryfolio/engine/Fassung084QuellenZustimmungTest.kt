package app.tryfolio.engine

import app.tryfolio.engine.Quellenrang.Q
import app.tryfolio.i18n.QuellenZustimmungTexte
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// B29: sources with unofficial interface or restricted terms are off without consent. Consenting switches on
// exactly this source, withdrawing switches it off again, other sources remain untouched.
class Fassung084QuellenZustimmungTest {

    @Before fun beforeState() { resetState() }

    @After fun afterState() { resetState() }

    private fun resetState() {
        Quellenwahl.setTo(emptySet())
        Quellenwahl.setConsents(emptySet())
        Quellenwahl.zustimmungSpeichern = { Quellenwahl.setConsents(it) }
    }

    private val pflicht = listOf(Q.YAHOO, Q.KRAKEN, Q.NASDAQ, Q.GOOGLENEWS, Q.CNNFG, Q.AAII, Q.CBOE, Q.STOOQ, Q.INDIENBOERSEN, Q.MOEX, Q.FMPLOGOS)

    @Test fun withoutConsentAllSuchSourcesAreOff() {
        assertEquals(pflicht.toSet(), Quellenwahl.consentSources().map { it.schluessel }.toSet())
        for (k in pflicht) {
            assertFalse("$k", Quellenwahl.allowed(k))
            assertTrue("$k", Quellenwahl.isDisabledByUser(k))
            assertTrue("$k", k in Quellenwahl.ausFlow.value)
        }
        assertTrue(Quellenwahl.isMainSourceOff())
    }

    @Test fun openSourcesNeedNoConsent() {
        for (k in listOf(Q.SEC, Q.BINANCE, Q.FRANKFURTER, Q.EZB, Q.COINGECKO, Q.OPENFIGI, Q.TREASURY, Q.BUNDESBANK, Q.LOKAL)) {
            assertFalse("$k", Quellenwahl.needsConsent(k))
            assertTrue("$k", Quellenwahl.allowed(k))
        }
    }

    @Test fun consentEnablesOnlyThisSource() {
        Quellenwahl.recordConsent(Q.YAHOO, true)
        assertTrue(Quellenwahl.allowed(Q.YAHOO))
        assertFalse(Quellenwahl.isMainSourceOff())
        assertFalse(Q.YAHOO in Quellenwahl.ausFlow.value)
        assertFalse(Quellenwahl.allowed(Q.NASDAQ))
        Quellenwahl.recordConsent(Q.YAHOO, false)
        assertFalse(Quellenwahl.allowed(Q.YAHOO))
        assertTrue(Quellenwahl.isMainSourceOff())
    }

    @Test fun userOffSwitchStaysEffectiveDespiteConsent() {
        Quellenwahl.recordConsent(Q.YAHOO, true)
        Quellenwahl.setTo(setOf(Q.YAHOO))
        assertFalse(Quellenwahl.allowed(Q.YAHOO))
    }

    @Test fun fetchHostsHitTheBlock() {
        // the interception aborts if the source of the host is isDisabledByUser
        val hosts = mapOf(
            "query1.finance.yahoo.com" to Q.YAHOO, "query2.finance.yahoo.com" to Q.YAHOO, "feeds.finance.yahoo.com" to Q.YAHOO,
            "api.nasdaq.com" to Q.NASDAQ, "news.google.com" to Q.GOOGLENEWS, "production.dataviz.cnn.io" to Q.CNNFG,
            "www.aaii.com" to Q.AAII, "cdn.cboe.com" to Q.CBOE, "stooq.com" to Q.STOOQ, "www.nseindia.com" to Q.INDIENBOERSEN,
            "www.bseindia.com" to Q.INDIENBOERSEN, "iss.moex.com" to Q.MOEX, "api.kraken.com" to Q.KRAKEN,
        )
        for ((h, k) in hosts) {
            assertEquals(h, k, Quellenwahl.sourceKeyForHost(h))
            assertTrue(h, Quellenwahl.isDisabledByUser(k))
        }
        Quellenwahl.recordConsent(Q.YAHOO, true)
        assertFalse(Quellenwahl.isDisabledByUser(Quellenwahl.sourceKeyForHost("query1.finance.yahoo.com")!!))
        assertTrue(Quellenwahl.isDisabledByUser(Quellenwahl.sourceKeyForHost("api.nasdaq.com")!!))
    }

    @Test fun textsInBothLanguagesWithSameKeys() {
        assertEquals(QuellenZustimmungTexte.keyOf(true), QuellenZustimmungTexte.keyOf(false))
        for (de in listOf(true, false)) {
            val t = QuellenZustimmungTexte.text(de, "dlg.zeile1") + QuellenZustimmungTexte.text(de, "dlg.zeile2") +
                QuellenZustimmungTexte.text(de, "dlg.zeile3") + QuellenZustimmungTexte.text(de, "dlg.zeile4") +
                QuellenZustimmungTexte.text(de, "dlg.zeile1b") + QuellenZustimmungTexte.text(de, "dlg.zeile5")
            assertFalse(t.contains('—') || t.contains('–') || t.contains(';'))
            assertTrue(t.isNotBlank())
        }
        assertTrue(QuellenZustimmungTexte.text(true, "dlg.zeile4").contains("Anlageberatung"))
        assertTrue(QuellenZustimmungTexte.text(false, "dlg.zeile4").contains("investment advice"))
    }

    @Test fun noticeKindPerSource() {
        for (k in listOf(Q.KRAKEN, Q.MOEX, Q.CBOE)) assertEquals(k, Quellenrang.Hinweis.BEDINGUNGEN, Quellenrang.quelle(k)!!.hinweis)
        for (k in listOf(Q.YAHOO, Q.NASDAQ, Q.GOOGLENEWS, Q.CNNFG, Q.AAII, Q.STOOQ, Q.INDIENBOERSEN)) assertEquals(k, Quellenrang.Hinweis.INOFFIZIELL, Quellenrang.quelle(k)!!.hinweis)
        for (de in listOf(true, false)) {
            assertTrue(QuellenZustimmungTexte.text(de, "dlg.zeile1b").isNotBlank())
            assertTrue(QuellenZustimmungTexte.text(de, "dlg.zeile5").isNotBlank())
        }
    }
}
