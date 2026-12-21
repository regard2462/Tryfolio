package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Note "Gerechnet ab" (calculated from) for the maximum drawdown: only if the oldest bookings are missing.
class RueckgangUnvollstaendigTest {
    private fun tx(ts: Long, type: TxType, tag: String = "", via: String = "") = Transaction(id = "t$ts", ts = ts, type = type, title = "", tag = tag, via = via)

    @Test(timeout = 20_000)
    fun vollstaendigerBeginnZeigtNichts() {
        val acc = Account(transactions = listOf(tx(200, TxType.BUY), tx(100, TxType.DEPOSIT)))
        assertNull(Rueckgang.unvollstaendigAb(acc))
        assertNull(Rueckgang.unvollstaendigAb(Account()))
    }

    @Test(timeout = 20_000)
    fun ersterVerkaufUndUebertragFehlenDenBeginn() {
        assertEquals(100L, Rueckgang.unvollstaendigAb(Account(transactions = listOf(tx(300, TxType.DEPOSIT), tx(100, TxType.SELL)))))
        assertEquals(50L, Rueckgang.unvollstaendigAb(Account(transactions = listOf(tx(50, TxType.BUY, tag = "TRANSFER_IN", via = "IMPORT"), tx(100, TxType.BUY)))))
        assertEquals(70L, Rueckgang.unvollstaendigAb(Account(transactions = listOf(tx(70, TxType.BUY, via = "IMPORT_X"), tx(100, TxType.SELL)))))
    }
}
