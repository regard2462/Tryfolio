package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class Fassung078AnstossenTest {

    private val datum = { ms: Long -> LocalDate.ofEpochDay(ms / 86_400_000L).toString() }

    @Before fun inGerman() { I18n.lang = Lang.DE }

    @Test fun entriesPerGroup() {
        assertEquals(5, Anstossen.listEntries(Anstossen.Gruppe.LADEN).size)
        assertEquals(5, Anstossen.listEntries(Anstossen.Gruppe.DATEIEN).size)
        assertEquals(1, Anstossen.listEntries(Anstossen.Gruppe.BROWSER).size)
        assertEquals(Anstossen.Eintrag.entries.size, Anstossen.Gruppe.entries.sumOf { Anstossen.listEntries(it).size })
    }

    @Test fun textsPerStateGerman() {
        assertEquals("noch nicht geladen", Anstossen.text(Anstossen.Stand.Nie, datum))
        assertEquals("läuft 40 %", Anstossen.text(Anstossen.Stand.Laeuft(40), datum))
        assertEquals("läuft", Anstossen.text(Anstossen.Stand.Laeuft(null), datum))
        assertEquals("geladen am 2026-11-11", Anstossen.text(Anstossen.Stand.Am(LocalDate.of(2026, 11, 11).toEpochDay() * 86_400_000L), datum))
        assertEquals("geladen bis 2026-11-11", Anstossen.text(Anstossen.Stand.Bis(LocalDate.of(2026, 11, 11).toEpochDay() * 86_400_000L), datum))
        assertEquals("3 Monate eingelesen", Anstossen.text(Anstossen.Stand.Monate(3), datum))
        assertEquals("1 Monat eingelesen", Anstossen.text(Anstossen.Stand.Monate(1), datum))
        assertEquals("1.234 offen", Anstossen.text(Anstossen.Stand.Offen(1234), datum))
        assertEquals("alle gelesen", Anstossen.text(Anstossen.Stand.Alle, datum))
        assertEquals("noch keine Datei eingelesen", Anstossen.text(Anstossen.Stand.KeineDatei, datum))
        assertEquals("heute erstellt", Anstossen.text(Anstossen.Stand.Heute, datum))
        assertEquals("heute noch nicht erstellt", Anstossen.text(Anstossen.Stand.HeuteNie, datum))
        assertEquals("", Anstossen.text(Anstossen.Stand.Keiner, datum))
    }

    @Test fun textsEnglish() {
        I18n.lang = Lang.EN
        assertEquals("not loaded yet", Anstossen.text(Anstossen.Stand.Nie, datum))
        assertEquals("running 5 %", Anstossen.text(Anstossen.Stand.Laeuft(5), datum))
        assertEquals("3 months read", Anstossen.text(Anstossen.Stand.Monate(3), datum))
    }

    @Test fun messagesOf() {
        assertEquals(Anstossen.Stand.Nie, Anstossen.messagesOf(false, 0, 0, null))
        assertEquals(Anstossen.Stand.Alle, Anstossen.messagesOf(false, 0, 0, 0))
        assertEquals(Anstossen.Stand.Offen(12), Anstossen.messagesOf(false, 0, 0, 12))
        assertEquals(Anstossen.Stand.Laeuft(40), Anstossen.messagesOf(true, 40, 100, 12))
        assertEquals(Anstossen.Stand.Laeuft(null), Anstossen.messagesOf(true, 0, 0, null))
        assertEquals(Anstossen.Stand.Laeuft(100), Anstossen.messagesOf(true, 130, 100, null))
    }

    @Test fun isStageLoaded() {
        assertEquals(Anstossen.Stand.Nie, Anstossen.isStageLoaded(null, null))
        assertEquals(Anstossen.Stand.Nie, Anstossen.isStageLoaded(null, 0L))
        assertEquals(Anstossen.Stand.Am(5L), Anstossen.isStageLoaded(null, 5L))
        assertEquals(Anstossen.Stand.Laeuft(40), Anstossen.isStageLoaded(0.4f, 5L))
        assertEquals(Anstossen.Stand.Laeuft(null), Anstossen.isStageLoaded(2f, 5L))
    }

    @Test fun storageOf() {
        val tag = LocalDate.of(2026, 9, 30).toEpochDay()
        val tage = listOf(tag, tag + 1, tag + 2, tag + 40, tag + 75)
        assertEquals(4, Anstossen.monthsOf(tage))
        assertEquals(Anstossen.Stand.Monate(4), Anstossen.lmeState(tage))
        assertEquals(Anstossen.Stand.KeineDatei, Anstossen.lmeState(emptyList()))
        assertEquals(Anstossen.Stand.KeineDatei, Anstossen.comexState(null))
        assertEquals(Anstossen.Stand.Bis(tag * 86_400_000L), Anstossen.comexState(tag))
    }

    @Test fun lookBack() {
        assertEquals(Anstossen.Stand.Laeuft(null), Anstossen.lookBack(true, false))
        assertEquals(Anstossen.Stand.Heute, Anstossen.lookBack(false, true))
        assertTrue(Anstossen.lookBack(false, false) == Anstossen.Stand.HeuteNie)
    }
}
