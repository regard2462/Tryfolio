package app.tryfolio.engine

import app.tryfolio.data.Sperre
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.market.Rss
import app.tryfolio.ui.firstSentence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Truncating the bookings, first sentence of the expandable notes, character codes in feeds, swap and failed attempts.
class Fassung48Test {

    private fun tx(i: Int, typ: TxType) = Transaction("t$i", i * 1000L, typ, "Buchung $i", amount = 1.0)

    @Test
    fun trimmingKeepsDividends() {
        // Two bookings over the limit, the oldest and the third are dividends: both stay, instead the two oldest of the rest drop out
        val liste = (0 until Trading.MAX_BUCHUNGEN + 2).map { i -> tx(i, if (i == 0 || i == 2) TxType.DIVIDEND else TxType.DEPOSIT) }
        val gekuerzt = Trading.trimDown(liste.shuffled())
        assertEquals(Trading.MAX_BUCHUNGEN, gekuerzt.size)
        assertTrue(gekuerzt.any { it.id == "t0" })
        assertTrue(gekuerzt.any { it.id == "t2" })
        assertFalse(gekuerzt.any { it.id == "t1" })
        assertFalse(gekuerzt.any { it.id == "t3" })
        assertEquals(gekuerzt.sortedBy { it.ts }, gekuerzt)
        // Under the limit everything stays, only sorted
        assertEquals(3, Trading.trimDown(listOf(tx(2, TxType.BUY), tx(1, TxType.SELL), tx(3, TxType.DIVIDEND))).size)
    }

    @Test
    fun firstSentenceSplitsOnlyRealSentences() {
        // Since 0.68 (MEHR_AB = 160) it is only split when enough remains for expanding; the examples are long accordingly
        val text = "Die Gründe sind Vermutungen, die aus den Schlagzeilen des Tages entstehen. Ohne passende Schlagzeile steht da, ob der Wert mit seinem Markt lief, und der Rest des Satzes ist lang genug, damit sich das Aufklappen lohnt und der Aufwand den Platz rechtfertigt. Keine Empfehlung."
        val (kurz, rest) = firstSentence(text)
        assertEquals("Die Gründe sind Vermutungen, die aus den Schlagzeilen des Tages entstehen.", kurz)
        assertTrue(rest.startsWith("Ohne passende"))
        // Abbreviations and short texts stay whole
        assertEquals("" , firstSentence("Zinsen von 2 % p. a. gelten ab heute.").second)
        assertEquals("", firstSentence("Kurz. Und noch kürzer.").second)
        val lang = "Das ist z. B. ein Satz mit einer Abkürzung mitten im Text und genug Länge. Danach folgt ein zweiter Satz, der auch lang genug ist, damit der gekürzte Teil allein stehen kann und der Rest erst nach dem Aufklappen erscheint, ohne dass eine Zeile leer wirkt."
        assertEquals("Das ist z. B. ein Satz mit einer Abkürzung mitten im Text und genug Länge.", firstSentence(lang).first)
    }

    @Test
    fun rssIgnoresInvalidCharacterCodes() {
        assertEquals("A&#1114112;B", Rss.toPlainText("A&#1114112;B"))
        assertEquals("AäB", Rss.toPlainText("A&#228;B"))
        assertEquals("AäB", Rss.toPlainText("A&#xE4;B"))
    }

    @Test
    fun exchangeIsNoExternalMoney() {
        val tausch = Transaction("x", 1L, TxType.BUY, "Neu", amount = 0.0, qty = 10.0, price = 5.0, tag = "EXCHANGE_IN")
        assertEquals(0.0, Performanceanalyse.externalFlow(tausch), 1e-9)
        val uebernommen = tausch.copy(tag = "TRANSFER_IN")
        assertEquals(50.0, Performanceanalyse.externalFlow(uebernommen), 1e-9)
    }

    @Test
    fun failedAttemptsSurviveRestart() {
        val dir = File(System.getProperty("java.io.tmpdir"), "tryfolio-sperre-" + System.nanoTime()).apply { mkdirs() }
        try {
            val s = Sperre(dir)
            s.setTo("1234", Sperre.PIN, ByteArray(32) { it.toByte() })
            s.recordFailedAttempts(3, 123_456L)
            val neu = Sperre(dir)
            assertEquals(3, neu.fehlversuche)
            assertEquals(123_456L, neu.wartenBis)
            assertNotNull(neu.openResource("1234"))
            neu.recordFailedAttempts(0, 0L)
            assertEquals(0, Sperre(dir).fehlversuche)
        } finally {
            dir.deleteRecursively()
        }
    }
}
