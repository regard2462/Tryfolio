package app.tryfolio.engine

import app.tryfolio.engine.NewsThemen.Thema
import app.tryfolio.engine.WichtigThemen.Kat
import app.tryfolio.market.Quartalszahlen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

// 08.12.2026: Futures-Leiste (Vorboerse), Themenfilter der Nachrichten, Kurse in der Leiste und Abendbericht.
class Fassung0812FunktionenTest {

    private fun utc(s: String) = Instant.parse(s)

    // ---- Vorboerse
    @Test fun vorboerseAmDienstagMorgen() {
        // Winter: 12:00 UTC sind 7:00 in New York
        assertTrue(FuturesLeiste.vorboerse(utc("2026-12-08T12:00:00Z")))
    }

    @Test fun vorboerseEndetMitDerEroeffnung() {
        assertTrue(FuturesLeiste.vorboerse(utc("2026-12-08T14:29:59Z")))
        assertFalse(FuturesLeiste.vorboerse(utc("2026-12-08T14:30:00Z")))
    }

    @Test fun vorboerseBeginntUmVierUhr() {
        assertFalse(FuturesLeiste.vorboerse(utc("2026-12-08T08:59:59Z")))
        assertTrue(FuturesLeiste.vorboerse(utc("2026-12-08T09:00:00Z")))
    }

    @Test fun vorboerseFolgtDerSommerzeit() {
        // Juli: 8:00 UTC sind 4:00 in New York, im Winter waeren es 3:00
        assertTrue(FuturesLeiste.vorboerse(utc("2026-07-08T08:00:00Z")))
        assertTrue(FuturesLeiste.vorboerse(utc("2026-07-08T13:29:59Z")))
        assertFalse(FuturesLeiste.vorboerse(utc("2026-07-08T13:30:00Z")))
        assertFalse(FuturesLeiste.vorboerse(utc("2026-12-08T08:00:00Z")))
    }

    @Test fun keineVorboerseAmWochenendeUndAnFeiertagen() {
        assertFalse(FuturesLeiste.vorboerse(utc("2026-12-05T12:00:00Z"))) // Samstag
        assertFalse(FuturesLeiste.vorboerse(utc("2026-12-06T12:00:00Z"))) // Sonntag
        assertFalse(FuturesLeiste.vorboerse(utc("2026-12-25T12:00:00Z"))) // Weihnachten (Freitag)
        assertFalse(FuturesLeiste.vorboerse(utc("2026-11-26T12:00:00Z"))) // Thanksgiving
    }

    @Test fun keineVorboerseNachmittagsUndNachts() {
        assertFalse(FuturesLeiste.vorboerse(utc("2026-12-08T18:00:00Z")))
        assertFalse(FuturesLeiste.vorboerse(utc("2026-12-08T23:00:00Z")))
    }

    @Test fun sechsFuturesMitYahooSymbolen() {
        // Vier Indizes, dazu Rohoel und Gold (08.12.2026)
        assertEquals(listOf("ES=F", "NQ=F", "RTY=F", "YM=F", "CL=F", "GC=F"), FuturesLeiste.SYMBOLE)
    }

    // ---- Themenfilter
    @Test fun themenPillenNachAnzahlUndGewaehltesBleibtSichtbar() {
        val z = mapOf(Thema.KRYPTO to 2, Thema.ZINSEN to 5, Thema.ROHSTOFFE to 5, Thema.UEBERNAHMEN to 0)
        assertEquals(listOf(Thema.ZINSEN, Thema.ROHSTOFFE, Thema.KRYPTO), NewsFilterPillen.themen(z, null))
        assertEquals(listOf(Thema.UEBERNAHMEN, Thema.ZINSEN, Thema.ROHSTOFFE, Thema.KRYPTO), NewsFilterPillen.themen(z, Thema.UEBERNAHMEN))
        assertEquals(listOf(Thema.ZINSEN, Thema.ROHSTOFFE, Thema.KRYPTO), NewsFilterPillen.themen(z, Thema.ROHSTOFFE))
        assertTrue(NewsFilterPillen.themen(emptyMap(), null).isEmpty())
    }

    @Test fun zaehlenAusEchtenSchlagzeilen() {
        val titel = listOf(
            "Apple beats earnings estimates as iPhone sales rise",
            "Fed holds interest rates steady, Powell signals patience",
            "Bitcoin jumps as crypto market rallies",
            "Microsoft to acquire cybersecurity startup in takeover deal",
        )
        val marken = titel.map { NewsThemen.themen(it) }
        val z = NewsFilterPillen.zaehlen(marken)
        assertEquals(1, z[Thema.QUARTALSZAHLEN])
        assertEquals(1, z[Thema.ZINSEN])
        assertEquals(1, z[Thema.KRYPTO])
        assertEquals(1, z[Thema.UEBERNAHMEN])
        // Filter: nur Meldungen mit dem Thema
        val krypto = titel.filter { Thema.KRYPTO in NewsThemen.themen(it) }
        assertEquals(listOf("Bitcoin jumps as crypto market rallies"), krypto)
    }

    @Test fun kategorienInDerReihenfolgeDerKategorien() {
        assertEquals(listOf(Kat.POLITIK, Kat.MAERKTE), NewsFilterPillen.kategorien(setOf(Kat.MAERKTE, Kat.POLITIK), null))
        assertEquals(listOf(Kat.KRYPTO, Kat.POLITIK), NewsFilterPillen.kategorien(setOf(Kat.POLITIK), Kat.KRYPTO))
        assertEquals(Kat.POLITIK, NewsFilterPillen.katVon("POLITIK"))
        assertNull(NewsFilterPillen.katVon("gibtsNicht"))
        assertNull(NewsFilterPillen.katVon(null))
    }

    // ---- Kurse in der Leiste
    @Test fun auswahlHoechstensDreiWerte() {
        assertEquals(listOf("A", "B", "C"), KursLeiste.lesen("A, B,C,D,A"))
        assertEquals("A,B,C", KursLeiste.schreiben(listOf("A", "B", "C", "D")))
        assertEquals(listOf("A", "B"), KursLeiste.umschalten(listOf("A", "B", "C"), "C"))
        assertEquals(listOf("B", "C", "D"), KursLeiste.umschalten(listOf("A", "B", "C"), "D"))
        assertEquals(listOf("A", "B"), KursLeiste.umschalten(listOf("A"), "B"))
        assertTrue(KursLeiste.lesen("").isEmpty())
    }

    @Test fun leistenzeilen() {
        val z = listOf(KursLeiste.Zeile("SAP", "180,50 €", "+1,20 %", true), KursLeiste.Zeile("DAX", "24.100,00", "-0,40 %", false))
        assertEquals(listOf("SAP 180,50 € +1,20 %", "DAX 24.100,00 -0,40 %"), KursLeiste.zeilen(z))
        assertEquals("SAP 180,50 € +1,20 % | DAX 24.100,00 -0,40 %", KursLeiste.kurz(z))
    }

    // ---- Abendbericht
    private fun bew(s: String, p: Double) = Tagesrueckblick.Bewegung(s, s, p, p * 10)

    @Test fun groessterGewinnerUndVerlierer() {
        val p = AbendBericht.gewinnerVerlierer(listOf(bew("A", 1.5), bew("B", 4.2), bew("C", -0.8), bew("D", -3.1)))
        assertEquals("B", p.gewinner?.symbol)
        assertEquals("D", p.verlierer?.symbol)
    }

    @Test fun nurGewinnerOderNurVerlierer() {
        val nur = AbendBericht.gewinnerVerlierer(listOf(bew("A", 1.0), bew("B", 2.0)))
        assertEquals("B", nur.gewinner?.symbol)
        assertNull(nur.verlierer)
        val leer = AbendBericht.gewinnerVerlierer(emptyList())
        assertNull(leer.gewinner)
        assertNull(leer.verlierer)
    }

    @Test fun naechsterHandelstag() {
        assertEquals(LocalDate.parse("2026-12-09"), AbendBericht.naechsterTag(LocalDate.parse("2026-12-08")))
        assertEquals(LocalDate.parse("2026-12-14"), AbendBericht.naechsterTag(LocalDate.parse("2026-12-11")))
        assertEquals(LocalDate.parse("2026-12-14"), AbendBericht.naechsterTag(LocalDate.parse("2026-12-12")))
    }

    private fun zahl(sym: String, tag: LocalDate) = Quartalszahlen.Termin(sym, sym + " Inc", tag.toEpochDay(), Quartalszahlen.Zeit.OFFEN)

    @Test fun termineMakroZuerstDannDepotDannMerkliste() {
        val tag = LocalDate.parse("2026-12-09") // Fed-Zinsentscheid
        val zahlen = listOf(zahl("MSFT", tag), zahl("AAPL", tag), zahl("NVDA", tag), zahl("TSLA", tag), zahl("XYZ", tag.plusDays(1)))
        val t = AbendBericht.termine(tag, KalenderTermine.MAKRO, zahlen, depot = setOf("AAPL", "NVDA"), merkliste = setOf("MSFT", "XYZ"))
        assertEquals(3, t.size)
        assertEquals(TradeCalendar.MakroArt.FED, (t[0] as AbendBericht.Termin.Makro).art)
        assertEquals(listOf("AAPL", "NVDA"), t.drop(1).map { (it as AbendBericht.Termin.Zahlen).symbol })
    }

    @Test fun termineOhneBezugZumDepotEntfallen() {
        val tag = LocalDate.parse("2026-12-08")
        val t = AbendBericht.termine(tag, KalenderTermine.MAKRO, listOf(zahl("TSLA", tag)), depot = setOf("AAPL"), merkliste = emptySet())
        assertTrue(t.isEmpty())
    }

    private val tr: (String, List<String>) -> String = { k, w -> k + w.joinToString(prefix = "(", postfix = ")", separator = "|") }

    @Test fun berichtszeilen() {
        val p = AbendBericht.gewinnerVerlierer(listOf(bew("A", 2.0), bew("B", -1.0)))
        val tag = LocalDate.parse("2026-12-09")
        val t = AbendBericht.termine(tag, KalenderTermine.MAKRO, listOf(zahl("AAPL", tag)), setOf("AAPL"), emptySet())
        val z = AbendBericht.zeilen(p, t, true, name = { it.symbol }, pct = { "x" }, tr = tr)
        assertEquals(
            listOf("bericht.gewinner(A|x)", "bericht.verlierer(B|x)", "bericht.morgen(bericht.fed(), bericht.zahlen(AAPL Inc))"),
            z,
        )
        val freitag = AbendBericht.zeilen(p, t, false, name = { it.symbol }, pct = { "x" }, tr = tr)
        assertTrue(freitag.last().startsWith("bericht.montag("))
        assertTrue(AbendBericht.zeilen(AbendBericht.Paar(null, null), emptyList(), true, { it.symbol }, { "x" }, tr).isEmpty())
    }
}
