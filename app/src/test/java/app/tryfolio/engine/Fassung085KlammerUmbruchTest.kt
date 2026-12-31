package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class Fassung085KlammerUmbruchTest {
    private val satz = "Umsatz im Quartal um 97 % gewachsen (3. Quartal 2026, zum Vorjahresquartal)"

    @Test
    fun bracketMovesWholeToNextLine() {
        val b = ExportSchrift.breadthOf("Umsatz im Quartal um 97 % gewachsen (3. Quartal 2026, zum", 10f, false)
        val z = ExportSchrift.wrapText(satz, 10f, false, b)
        assertEquals(listOf("Umsatz im Quartal um 97 % gewachsen", "(3. Quartal 2026, zum Vorjahresquartal)"), z)
    }

    @Test
    fun staysOneLineIfEverythingFits() {
        assertEquals(listOf(satz), ExportSchrift.wrapText(satz, 10f, false, 10_000f))
    }

    @Test
    fun tooLongBracketBreaksAsBefore() {
        val lang = "Kurz (eine sehr lange Klammer mit vielen Worten, die nie in eine Zeile passt)"
        val b = ExportSchrift.breadthOf("Kurz (eine sehr lange", 10f, false)
        assertEquals("Kurz (eine sehr lange", ExportSchrift.wrapText(lang, 10f, false, b).first())
    }
}
