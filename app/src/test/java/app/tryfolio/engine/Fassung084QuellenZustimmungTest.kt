package app.tryfolio.engine

import app.tryfolio.engine.Quellenrang.Q
import app.tryfolio.i18n.QuellenZustimmungTexte
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// B29: Quellen mit inoffizieller Schnittstelle oder eingeschraenkten Bedingungen sind ohne Zustimmung aus. Zustimmen schaltet
// genau diese Quelle ein, Entziehen schaltet sie wieder aus, andere Quellen bleiben unberuehrt.
class Fassung084QuellenZustimmungTest {

    @Before fun vorher() { zuruecksetzen() }

    @After fun nachher() { zuruecksetzen() }

    private fun zuruecksetzen() {
        Quellenwahl.setzen(emptySet())
        Quellenwahl.zustimmungSetzen(emptySet())
        Quellenwahl.zustimmungSpeichern = { Quellenwahl.zustimmungSetzen(it) }
    }

    private val pflicht = listOf(Q.YAHOO, Q.KRAKEN, Q.NASDAQ, Q.GOOGLENEWS, Q.CNNFG, Q.AAII, Q.CBOE, Q.STOOQ, Q.INDIENBOERSEN, Q.MOEX, Q.FMPLOGOS)

    @Test fun ohneZustimmungSindAlleQuellenDieserArtAus() {
        assertEquals(pflicht.toSet(), Quellenwahl.zustimmungsQuellen().map { it.schluessel }.toSet())
        for (k in pflicht) {
            assertFalse("$k", Quellenwahl.erlaubt(k))
            assertTrue("$k", Quellenwahl.nutzerAus(k))
            assertTrue("$k", k in Quellenwahl.ausFlow.value)
        }
        assertTrue(Quellenwahl.hauptquelleAus())
    }

    @Test fun offeneQuellenBrauchenKeineZustimmung() {
        for (k in listOf(Q.SEC, Q.BINANCE, Q.FRANKFURTER, Q.EZB, Q.COINGECKO, Q.OPENFIGI, Q.TREASURY, Q.BUNDESBANK, Q.LOKAL)) {
            assertFalse("$k", Quellenwahl.zustimmungNoetig(k))
            assertTrue("$k", Quellenwahl.erlaubt(k))
        }
    }

    @Test fun zustimmungSchaltetNurDieseQuelleEin() {
        Quellenwahl.zustimmen(Q.YAHOO, true)
        assertTrue(Quellenwahl.erlaubt(Q.YAHOO))
        assertFalse(Quellenwahl.hauptquelleAus())
        assertFalse(Q.YAHOO in Quellenwahl.ausFlow.value)
        assertFalse(Quellenwahl.erlaubt(Q.NASDAQ))
        Quellenwahl.zustimmen(Q.YAHOO, false)
        assertFalse(Quellenwahl.erlaubt(Q.YAHOO))
        assertTrue(Quellenwahl.hauptquelleAus())
    }

    @Test fun abschalterDesNutzersBleibtNebenDerZustimmungWirksam() {
        Quellenwahl.zustimmen(Q.YAHOO, true)
        Quellenwahl.setzen(setOf(Q.YAHOO))
        assertFalse(Quellenwahl.erlaubt(Q.YAHOO))
    }

    @Test fun abrufHostsLandenBeiDerSperre() {
        // Der Abfang bricht ab, wenn die Quelle des Hosts nutzerAus ist
        val hosts = mapOf(
            "query1.finance.yahoo.com" to Q.YAHOO, "query2.finance.yahoo.com" to Q.YAHOO, "feeds.finance.yahoo.com" to Q.YAHOO,
            "api.nasdaq.com" to Q.NASDAQ, "news.google.com" to Q.GOOGLENEWS, "production.dataviz.cnn.io" to Q.CNNFG,
            "www.aaii.com" to Q.AAII, "cdn.cboe.com" to Q.CBOE, "stooq.com" to Q.STOOQ, "www.nseindia.com" to Q.INDIENBOERSEN,
            "www.bseindia.com" to Q.INDIENBOERSEN, "iss.moex.com" to Q.MOEX, "api.kraken.com" to Q.KRAKEN,
        )
        for ((h, k) in hosts) {
            assertEquals(h, k, Quellenwahl.quelleZuHost(h))
            assertTrue(h, Quellenwahl.nutzerAus(k))
        }
        Quellenwahl.zustimmen(Q.YAHOO, true)
        assertFalse(Quellenwahl.nutzerAus(Quellenwahl.quelleZuHost("query1.finance.yahoo.com")!!))
        assertTrue(Quellenwahl.nutzerAus(Quellenwahl.quelleZuHost("api.nasdaq.com")!!))
    }

    @Test fun texteInBeidenSprachenMitGleichenSchluesseln() {
        assertEquals(QuellenZustimmungTexte.schluessel(true), QuellenZustimmungTexte.schluessel(false))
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

    @Test fun hinweisArtJeQuelle() {
        for (k in listOf(Q.KRAKEN, Q.MOEX, Q.CBOE)) assertEquals(k, Quellenrang.Hinweis.BEDINGUNGEN, Quellenrang.quelle(k)!!.hinweis)
        for (k in listOf(Q.YAHOO, Q.NASDAQ, Q.GOOGLENEWS, Q.CNNFG, Q.AAII, Q.STOOQ, Q.INDIENBOERSEN)) assertEquals(k, Quellenrang.Hinweis.INOFFIZIELL, Quellenrang.quelle(k)!!.hinweis)
        for (de in listOf(true, false)) {
            assertTrue(QuellenZustimmungTexte.text(de, "dlg.zeile1b").isNotBlank())
            assertTrue(QuellenZustimmungTexte.text(de, "dlg.zeile5").isNotBlank())
        }
    }
}
