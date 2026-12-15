package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class Fassung085KlammerUmbruchTest {
    private val satz = "Umsatz im Quartal um 97 % gewachsen (3. Quartal 2026, zum Vorjahresquartal)"

    @Test
    fun klammerRutschtGanzInDieNaechsteZeile() {
        val b = ExportSchrift.breite("Umsatz im Quartal um 97 % gewachsen (3. Quartal 2026, zum", 10f, false)
        val z = ExportSchrift.umbrechen(satz, 10f, false, b)
        assertEquals(listOf("Umsatz im Quartal um 97 % gewachsen", "(3. Quartal 2026, zum Vorjahresquartal)"), z)
    }

    @Test
    fun passtAllesBleibtEsEineZeile() {
        assertEquals(listOf(satz), ExportSchrift.umbrechen(satz, 10f, false, 10_000f))
    }

    @Test
    fun zuLangeKlammerBrichtWieBisher() {
        val lang = "Kurz (eine sehr lange Klammer mit vielen Worten, die nie in eine Zeile passt)"
        val b = ExportSchrift.breite("Kurz (eine sehr lange", 10f, false)
        assertEquals("Kurz (eine sehr lange", ExportSchrift.umbrechen(lang, 10f, false, b).first())
    }
}
