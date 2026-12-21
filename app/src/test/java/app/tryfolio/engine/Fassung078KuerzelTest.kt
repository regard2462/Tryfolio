package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Mentioned stocks (0.78): a symbol does not count if it appears as an ordinary word, as an authority or in a
// sentence written entirely in capitals.
class Fassung078KuerzelTest {
    private val katalog = listOf("ICE" to "Intercontinental Exchange", "NOW" to "ServiceNow", "NVDA" to "NVIDIA", "MSFT" to "Microsoft", "AMD" to "Advanced Micro Devices")

    @Test fun uppercaseTextNamesNoTickers() {
        val text = "MEXICO MUST STOP THEM, NOW, and if they do not do so, the Tariffs on Mexico will be IMMEDIATELY DOUBLED. OUR GREAT BORDER PATROL, & ICE, HAVE BEEN SO INFORMED."
        assertTrue(NachrichtEinordnung.mentionedSymbols(listOf(text), katalog).isEmpty())
        assertFalse(NachrichtEinordnung.isTickerMentioned("Buy NOW and save", "NOW"))
        assertFalse(NachrichtEinordnung.isTickerMentioned("ICE agents arrived", "ICE"))
        assertFalse(NachrichtEinordnung.isTickerMentioned("WE LOVE AMD CHIPS", "AMD"))
    }

    @Test fun markedAndUnambiguousTickersCount() {
        assertTrue(NachrichtEinordnung.isTickerMentioned("ServiceNow (NYSE: NOW) raised guidance", "NOW"))
        assertTrue(NachrichtEinordnung.isTickerMentioned("Shares of \$ICE rose", "ICE"))
        assertTrue(NachrichtEinordnung.isTickerMentioned("the exchange operator (ICE) said", "ICE"))
        assertTrue(NachrichtEinordnung.isTickerMentioned("Analysts lifted NVDA after the report", "NVDA"))
        assertEquals(listOf("ICE", "NOW"), NachrichtEinordnung.mentionedSymbols(listOf("Intercontinental Exchange and ServiceNow report today"), katalog).map { it.first })
        assertEquals(listOf("AMD"), NachrichtEinordnung.mentionedSymbols(listOf("Chipmaker AMD gains share"), katalog).map { it.first })
    }
}
