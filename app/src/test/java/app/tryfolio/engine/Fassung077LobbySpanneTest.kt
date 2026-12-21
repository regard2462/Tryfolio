package app.tryfolio.engine

import app.tryfolio.market.LobbyWelt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Lobbying in Europe (0.77): the range of the spending is shown briefly on one line next to the register.
class Fassung077LobbySpanneTest {
    @Test
    fun gleicheEinheitWirdZusammengezogen() {
        assertEquals("8,00–9,00 Mio. €", LobbyWelt.spanne("8,00 Mio. €", "9,00 Mio. €"))
        assertEquals("280,0–290,0 Tsd. €", LobbyWelt.spanne("280,0 Tsd. €", "290,0 Tsd. €"))
        assertEquals("8,00–9,00 Mio. €", LobbyWelt.spanne("8,00 Mio. €", "9,00 Mio. €"))
    }

    @Test
    fun verschiedeneEinheitBleibtGetrennt() {
        assertNull(LobbyWelt.spanne("900,0 Tsd. €", "1,00 Mio. €"))
        assertNull(LobbyWelt.spanne("500", "600"))
    }
}
