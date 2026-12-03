package app.tryfolio.engine

import app.tryfolio.engine.TradeCalendar.AnleiheArt
import app.tryfolio.i18n.KalenderTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

// [30.11.] Faelligkeit und naechster Kupon der Anleihen im Depot und auf der Watchlist stehen im Handelskalender.
class Fassung3011AnleiheKalenderTest {

    private fun d(j: Int, m: Int, t: Int) = LocalDate.of(j, m, t)
    private val heute = d(2026, 11, 30)

    private fun bund(ausgabe: LocalDate, laufzeit: Int = 10) = Anleihen.Anleihe(Anleihen.Aussteller.DE, laufzeit, ausgabe, 2600).id
    private fun treasury(ausgabe: LocalDate, laufzeit: Int = 10) = Anleihen.Anleihe(Anleihen.Aussteller.US, laufzeit, ausgabe, 4125).id

    @Test
    fun faelligkeitUndNaechsterKuponDerGehaltenenAnleihe() {
        val b = bund(d(2026, 2, 15))
        val t = TradeCalendar.anleihen(listOf(b), emptyList(), heute)
        assertEquals(listOf(d(2027, 2, 15), d(2036, 2, 15)), t.map { it.datum })
        assertEquals(listOf(AnleiheArt.KUPON, AnleiheArt.FAELLIG), t.map { it.art })
        assertTrue(t.all { it.gehalten && it.symbol == b })
    }

    @Test
    fun halbjaehrlicherKuponUndWatchlist() {
        val us = treasury(d(2026, 6, 10))
        val t = TradeCalendar.anleihen(emptyList(), listOf(us), heute)
        assertEquals(d(2026, 12, 10), t.first { it.art == AnleiheArt.KUPON }.datum)
        assertEquals(d(2036, 6, 10), t.first { it.art == AnleiheArt.FAELLIG }.datum)
        assertTrue(t.none { it.gehalten })
        assertEquals(2, t.size)
    }

    @Test
    fun letzterKuponFaelltAufDieFaelligkeitUndStehtNurDortEinmal() {
        // Zweijaehrige Bundesanleihe, Ausgabe vor knapp zwei Jahren: der naechste Kupon ist die Rueckzahlung
        val b = bund(d(2024, 12, 20), 2)
        val t = TradeCalendar.anleihen(listOf(b), emptyList(), heute)
        assertEquals(listOf(AnleiheArt.FAELLIG), t.map { it.art })
        assertEquals(d(2026, 12, 20), t.single().datum)
        val ende = bund(d(2024, 12, 5), 2)
        val t2 = TradeCalendar.anleihen(listOf(ende), emptyList(), d(2026, 12, 1))
        assertEquals(listOf(AnleiheArt.FAELLIG), t2.map { it.art })
        assertEquals(d(2026, 12, 5), t2.single().datum)
    }

    @Test
    fun abgelaufeneAnleiheKeineAktieUndDoppelteEntfallen() {
        val alt = bund(d(2010, 1, 1), 5)
        val b = bund(d(2026, 2, 15))
        val t = TradeCalendar.anleihen(listOf(b, "AAPL"), listOf(alt, b, "SAP.DE"), heute)
        assertEquals(2, t.size)
        assertTrue(t.all { it.symbol == b && it.gehalten })
    }

    @Test
    fun termineErscheinenAlsMarkierungUndImTagesblatt() {
        val b = bund(d(2026, 2, 15))
        val anleihen = TradeCalendar.anleihen(listOf(b), emptyList(), heute)
        val tage = TradeCalendar.tage(emptyList(), emptyList(), ZoneId.of("Europe/Berlin"), zusatz = TradeCalendar.Zusatz(anleihen = anleihen))
        val tag = tage.getValue(d(2036, 2, 15))
        assertEquals(listOf(TradeCalendar.Art.ANLEIHE), tag.arten(false))
        assertEquals(listOf(TradeCalendar.Art.ANLEIHE), TradeCalendar.marken(tag, false, emptySet()))
        assertTrue(TradeCalendar.marken(tag, false, setOf(TradeCalendar.Art.ANLEIHE)).isEmpty())
        assertEquals(1, tag.zusatz.anleihen.size)
        assertEquals(TradeCalendar.Art.ANLEIHE, TradeCalendar.Art.ausSchluessel("anleihe"))
    }

    @Test
    fun texteInBeidenSprachen() {
        for (k in listOf("anleihe", "anleihe.faellig.depot", "anleihe.faellig.watch", "anleihe.kupon.depot", "anleihe.kupon.watch")) {
            assertTrue(k, KalenderTexte.text(true, k).isNotBlank())
            assertTrue(k, KalenderTexte.text(false, k).isNotBlank())
        }
        assertEquals(KalenderTexte.schluessel(true), KalenderTexte.schluessel(false))
    }
}
