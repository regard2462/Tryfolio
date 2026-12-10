package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Analystenbilanz.Urteil
import app.tryfolio.i18n.MarktDaten0812Texte
import app.tryfolio.market.IpoKalender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

// Handrechnungen zu den Daten und Werkzeugen (08.12.2026): Kursreaktion 7 und 30 Tage, Szenarien, Trendregime,
// Kursziel-Verlauf, relative Zeit, Listenauswahl. Die Erwartungswerte stehen in den Kommentaren Schritt fuer Schritt.
class MarktDatenTest {

    private val basis = 20_000L

    // Kerze am Tag basis+i um 15 Uhr UTC (gleiches Datum in New York)
    private fun kerze(i: Int, open: Double, close: Double) =
        Candle((basis + i) * 86_400_000L + 15 * 3_600_000L, open, maxOf(open, close), minOf(open, close), close, 1_000.0)

    // Tag 0: Schluss 100. Tag 1 (Reaktionstag): Eroeffnung 105, Schluss 110. Danach Schluss = 109 + Tag, also Tag 8 = 117, Tag 31 = 140.
    private fun reihe(ohne: Set<Int> = emptySet(), bis: Int = 40): List<Candle> = (0..bis).filter { it !in ohne }.map { i ->
        when (i) { 0 -> kerze(0, 100.0, 100.0); 1 -> kerze(1, 105.0, 110.0); else -> kerze(i, 109.0 + i, 109.0 + i) }
    }

    @Test
    fun kursreaktionSiebenUndDreissigTage() {
        // Luecke: 105 / 100 - 1 = 5 %. 7 Tage: Zieltag 8, Schluss 117, 117 / 100 - 1 = 17 %. 30 Tage: Zieltag 31, Schluss 140, 40 %.
        val f = KursNachZahlen.folge(reihe(), basis + 1, basis + 40)!!
        assertEquals(5.0, f.luecke!!, 1e-9)
        assertEquals(17.0, f.tag7!!, 1e-9)
        assertEquals(40.0, f.tag30!!, 1e-9)
    }

    @Test
    fun kursreaktionZieltagAmWochenendeNimmtLetztenSchluss() {
        // Tag 8 fehlt (kein Handel): es zaehlt Tag 7 mit Schluss 116, 116 / 100 - 1 = 16 %
        val f = KursNachZahlen.folge(reihe(ohne = setOf(8)), basis + 1, basis + 40)!!
        assertEquals(16.0, f.tag7!!, 1e-9)
    }

    @Test
    fun kursreaktionNochNichtVerstrichenUndZuKurzeReihe() {
        // Heute ist Tag 6: weder 7 noch 30 Tage sind um, nur die Luecke steht
        val frueh = KursNachZahlen.folge(reihe(), basis + 1, basis + 6)!!
        assertNull(frueh.tag7)
        assertNull(frueh.tag30)
        assertEquals(5.0, frueh.luecke!!, 1e-9)
        // Die Kerzen enden an Tag 20: 7 Tage stehen, fuer Tag 31 fehlt der Kurs (elf Tage Abstand)
        val kurz = KursNachZahlen.folge(reihe(bis = 20), basis + 1, basis + 40)!!
        assertEquals(17.0, kurz.tag7!!, 1e-9)
        assertNull(kurz.tag30)
    }

    @Test
    fun kursreaktionOhneEroeffnungHatKeineLuecke() {
        val ohne = reihe().map { if (it.t == reihe()[1].t) it.copy(open = 0.0) else it }
        assertNull(KursNachZahlen.folge(ohne, basis + 1, basis + 40)!!.luecke)
    }

    @Test
    fun szenarioKursfaktorUndRendite() {
        // Kurs-KGV 20, Ziel-KGV 15, 10 Jahre, 10 % Wachstum: 1,1^10 = 2,59374; mal 15 durch 20 = 1,94531; zehnte Wurzel = 1,06880
        val e = Szenario.rechnen(20.0, 15.0, 10, 10.0, 5.0, 8.0)!!
        assertEquals(1.94531, e.base.kursFaktor, 1e-4)
        assertEquals(6.88, e.base.rendite, 0.01)
        assertEquals(5.0, e.bear.wachstum, 1e-9)
        assertEquals(15.0, e.bull.wachstum, 1e-9)
        // Hoechstkurs fuer 8 %: 2,59374 mal 15 durch 1,08^10 (2,158925) = 18,0211; durch KGV 20 = 0,90105
        assertEquals(0.90105, e.hoechstFaktor, 0.001)
        assertTrue(e.bear.rendite < e.base.rendite && e.base.rendite < e.bull.rendite)
    }

    @Test
    fun szenarioBeimEingepreistenWachstumLiegtDerHoechstkursBeimKurs() {
        val g = ReverseDcf.wachstum(20.0, 8.0, 15.0)!!.wachstum
        val e = Szenario.rechnen(20.0, 15.0, 10, g, 3.0, 8.0)!!
        assertEquals(1.0, e.hoechstFaktor, 1e-6)
        // Ohne Dividenden ist die Kursrendite dann genau die Wunschrendite
        assertEquals(8.0, e.base.rendite, 1e-6)
    }

    @Test
    fun szenarioSpanneAusStreuungDerWachstumsraten() {
        // Gewinne 100, 110, 99, 118,8: Raten +10, -10, +20; Mittel 6,6667; Abweichungen 3,3333 / -16,6667 / 13,3333;
        // Quadrate 11,111 + 277,778 + 177,778 = 466,667; durch 2 = 233,333; Wurzel = 15,2753
        assertEquals(15.2753, Szenario.spanneAusStreuung(listOf(100.0, 110.0, 99.0, 118.8))!!, 1e-3)
        // Nur zwei Raten oder ein Verlustjahr: keine Spanne, keine feste Ersatzzahl
        assertNull(Szenario.spanneAusStreuung(listOf(100.0, 110.0, 99.0)))
        assertNull(Szenario.spanneAusStreuung(listOf(100.0, -5.0, 99.0, 118.8)))
    }

    @Test
    fun trendregimeAlleSiebenStufen() {
        // regime(kurs, 20-Tage, 50-Tage, 200-Tage)
        assertEquals(Trendregime.Regime.STARK_AUF, Trendregime.regime(110.0, 105.0, 100.0, 90.0))
        assertEquals(Trendregime.Regime.AUF, Trendregime.regime(101.0, 110.0, 100.0, 90.0))
        assertEquals(Trendregime.Regime.RUECKSETZER, Trendregime.regime(95.0, 98.0, 100.0, 90.0))
        assertEquals(Trendregime.Regime.SEITWAERTS, Trendregime.regime(80.0, 85.0, 100.0, 90.0))
        assertEquals(Trendregime.Regime.SEITWAERTS, Trendregime.regime(100.0, 100.0, 90.0, 95.0))
        assertEquals(Trendregime.Regime.GEGENBEWEGUNG, Trendregime.regime(90.0, 85.0, 80.0, 100.0))
        assertEquals(Trendregime.Regime.AB, Trendregime.regime(70.0, 60.0, 80.0, 100.0))
        assertEquals(Trendregime.Regime.STARK_AB, Trendregime.regime(50.0, 60.0, 80.0, 100.0))
    }

    @Test
    fun trendregimeAusSchlusskursen() {
        // Linear steigend 1 bis 250: Kurs 250, 20er 240,5, 50er 225,5, 200er 150,5: starker Aufwaertstrend
        assertEquals(Trendregime.Regime.STARK_AUF, Trendregime.aus((1..250).map { it.toDouble() }))
        assertEquals(Trendregime.Regime.STARK_AB, Trendregime.aus((250 downTo 1).map { it.toDouble() }))
        // 1 bis 230, dann 20 Tage 150: 50er = (30 Tage mit Mittel 215,5 plus 20 mal 150) / 50 = 189,3; 200er = 141,45; Kurs 150
        // liegt ueber dem 200er, unter dem 50er, der 50er ueber dem 200er: Ruecksetzer
        assertEquals(Trendregime.Regime.RUECKSETZER, Trendregime.aus((1..230).map { it.toDouble() } + List(20) { 150.0 }))
        assertNull(Trendregime.aus((1..199).map { it.toDouble() }))
    }

    private fun ms(j: Int, m: Int, t: Int) = LocalDate.of(j, m, t).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    @Test
    fun kurszielVerlaufMittelJeStichtag() {
        val u = listOf(
            Urteil("Zeta", ms(2026, 11, 20), "Buy", "Hold", "up", 100.0),
            Urteil("Zeta", ms(2026, 5, 10), "Hold", "Hold", "main", 80.0),
            Urteil("Omega", ms(2026, 10, 5), "Buy", "Buy", "main", 120.0),
            Urteil("Morgan Stanley", ms(2026, 12, 1), "Buy", "Buy", "main", 150.0),
            Urteil("morgan stanley", ms(2026, 6, 1), "Buy", "Buy", "main", 90.0),
        )
        val s = KurszielVerlauf.staende(u, LocalDate.of(2026, 12, 8))
        // Heute: A 100 (20.11.), B 120, Morgan Stanley 150 (beide Schreibweisen ein Haus, juengstes zaehlt): (100 + 120 + 150) / 3
        val heute = s.first { it.monateZurueck == 0 }
        assertEquals(123.3333, heute.mittel, 1e-3)
        assertEquals(3, heute.anzahl)
        // Ende Juni: A 80 (10.5.), Morgan Stanley 90 (1.6.), B noch ohne Ziel: (80 + 90) / 2 = 85
        val juni = s.first { it.monateZurueck == 6 }
        assertEquals(85.0, juni.mittel, 1e-9)
        assertEquals(2, juni.anzahl)
        // Ende Dezember 2025: kein Haus mit Ziel, kein Stand
        assertTrue(s.none { it.monateZurueck == 12 })
    }

    @Test
    fun kurszielVerlaufNachHausFasstSchreibweisenZusammen() {
        val u = listOf(
            Urteil("Morgan Stanley", ms(2026, 12, 1), "Buy", "Buy", "main", 150.0),
            Urteil("morgan stanley", ms(2026, 6, 1), "Buy", "Buy", "main", 90.0),
            Urteil("Omega", ms(2026, 10, 5), "Buy", "Buy", "main", 120.0),
        )
        val g = KurszielVerlauf.nachHaus(u)
        assertEquals(2, g.size)
        assertEquals("Morgan Stanley", g[0].first)
        assertEquals(listOf(150.0, 90.0), g[0].second.map { it.ziel })
    }

    @Test
    fun relativeZeitGrenzen() {
        fun r(ms: Long) = AnzeigeZustand.relativ(ms)
        assertEquals(AnzeigeZustand.Alter.GERADE, r(59_999).alter)
        assertEquals(AnzeigeZustand.Relativ(AnzeigeZustand.Alter.MINUTEN, 1), r(60_000))
        assertEquals(AnzeigeZustand.Relativ(AnzeigeZustand.Alter.MINUTEN, 59), r(3_599_000))
        assertEquals(AnzeigeZustand.Relativ(AnzeigeZustand.Alter.STUNDEN, 1), r(3_600_000))
        assertEquals(AnzeigeZustand.Alter.GESTERN, r(86_400_000).alter)
        assertEquals(AnzeigeZustand.Relativ(AnzeigeZustand.Alter.TAGE, 2), r(172_800_000))
        assertEquals(AnzeigeZustand.Alter.GERADE, r(-5_000).alter)
    }

    @Test
    fun verzoegerteFehleranzeige() {
        val v = AnzeigeZustand.Verzoegerung(180_000L, start = 0L)
        assertTrue(!v.sichtbar(179_999L))
        assertTrue(v.sichtbar(180_000L))
        v.erfolg(200_000L)
        assertTrue(!v.sichtbar(300_000L))
        assertTrue(v.sichtbar(380_000L))
        assertEquals(AnzeigeZustand.Fehlerart.PAUSIERT, AnzeigeZustand.fehlerart(false, false, true))
        assertEquals(AnzeigeZustand.Fehlerart.KEIN_NETZ, AnzeigeZustand.fehlerart(true, true, true))
    }

    private fun ipo(deal: String, name: String, volumen: Double?, preis: String?, status: IpoKalender.Status) =
        IpoKalender.Angebot(deal, deal, name, "NASDAQ", preis, null, volumen, null, status)

    @Test
    fun ipoFilterNachGroesseUndTyp() {
        val a1 = ipo("A1", "Orion Acquisition Corp", 300e6, "10.00", IpoKalender.Status.ANGEKUENDIGT)
        val a2 = ipo("A2", "Neptun AG", 600e6, "20.00", IpoKalender.Status.ANGEKUENDIGT)
        val a3 = ipo("A3", "Mars Inc", 900e6, null, IpoKalender.Status.EINGEREICHT)
        val a4 = ipo("A4", "Venus Inc", 50e6, "8.00", IpoKalender.Status.ANGEKUENDIGT)
        val alle = listOf(a1, a2, a3, a4)
        // A3 ist eingereicht ohne Preis: der Betrag ist ein Platzhalter und zaehlt nicht als Dealgroesse
        assertEquals(listOf(a2), ListenAuswahl.ipos(alle, ListenAuswahl.Groesse.AB_500, ListenAuswahl.Typ.ALLE))
        assertEquals(listOf(a2, a3, a4), ListenAuswahl.ipos(alle, ListenAuswahl.Groesse.ALLE, ListenAuswahl.Typ.OHNE_SPAC))
        assertEquals(listOf(a1), ListenAuswahl.ipos(alle, ListenAuswahl.Groesse.ALLE, ListenAuswahl.Typ.NUR_SPAC))
        assertEquals(listOf(a2), ListenAuswahl.ipos(alle, ListenAuswahl.Groesse.AB_100, ListenAuswahl.Typ.OHNE_SPAC))
        assertEquals(alle, ListenAuswahl.ipos(alle, ListenAuswahl.Groesse.ALLE, ListenAuswahl.Typ.ALLE))
    }

    @Test
    fun zuletztGenutzteWerkzeuge() {
        assertEquals("c,a,b", ListenAuswahl.merken("a,b,c", "c"))
        assertEquals("e,d,c,b", ListenAuswahl.merken("d,c,b,a", "e"))
        assertEquals(listOf("z", "x", "y"), ListenAuswahl.ordnen(listOf("x", "y", "z"), listOf("z", "q")))
        assertEquals(listOf("x", "y"), ListenAuswahl.ordnen(listOf("x", "y"), emptyList()))
    }

    @Test
    fun textSchluesselInBeidenSprachenGleich() {
        assertEquals(MarktDaten0812Texte.schluessel(true), MarktDaten0812Texte.schluessel(false))
        assertNotNull(MarktDaten0812Texte.text(true, "tr.STARK_AUF"))
        Trendregime.Regime.entries.forEach { assertTrue(MarktDaten0812Texte.text(true, "tr." + it.name).isNotBlank()) }
    }

    @Test
    fun sektorWochenAenderung() {
        // Tage 0 bis 10 mit Schluss 100 + Tag; letzter Tag 10 (110), sieben Tage davor Tag 3 (103): 110 / 103 - 1 = 6,7961 %
        val k = (0..10).map { Candle((basis + it) * 86_400_000L + 15 * 3_600_000L, 0.0, 0.0, 0.0, 100.0 + it, 1.0) }
        assertEquals(6.7961, SektorUebersicht.wochenAenderung(k)!!, 1e-3)
        // Nur fuenf Tage Verlauf: kein Vergleichstag
        assertNull(SektorUebersicht.wochenAenderung(k.takeLast(5)))
        assertEquals(11, SektorUebersicht.SEKTOREN.map { it.symbol }.distinct().size)
    }

    @Test
    fun heatmapSortierungImSektor() {
        val w = listOf(
            HeatmapSortierung.Wert("A", "A", 60.0, 1.0),
            HeatmapSortierung.Wert("B", "B", 30.0, -4.0),
            HeatmapSortierung.Wert("C", "C", 10.0, 5.0),
            HeatmapSortierung.Wert("D", "D", 5.0, null),
        )
        // Summe 105; Beitrag A 60 / 105 * 1 = 0,571; B 30 / 105 * -4 = -1,143; C 10 / 105 * 5 = 0,476
        assertEquals(listOf("A", "B", "C", "D"), HeatmapSortierung.sortieren(w, HeatmapSortierung.Art.BOERSENWERT).map { it.symbol })
        assertEquals(listOf("C", "A"), HeatmapSortierung.sortieren(w, HeatmapSortierung.Art.GEWINNER).map { it.symbol })
        assertEquals(listOf("B"), HeatmapSortierung.sortieren(w, HeatmapSortierung.Art.VERLIERER).map { it.symbol })
        assertEquals(listOf("B", "A", "C"), HeatmapSortierung.sortieren(w, HeatmapSortierung.Art.BEITRAG).map { it.symbol })
        assertEquals(-1.1429, HeatmapSortierung.beitrag(w[1], 105.0), 1e-3)
    }

    private fun assetText(name: String): String {
        val f = listOf("src/main/assets/$name", "app/src/main/assets/$name").map { java.io.File(it) }.first { it.exists() }
        return f.readText()
    }

    @Test
    fun quartalAuswahlLiestEchteIndexlisten() {
        val sp = QuartalAuswahl.heutige(assetText("indizes/sp500_mitglieder.json"))
        val nd = QuartalAuswahl.heutige(assetText("indizes/ndx100_mitglieder.json"))
        assertTrue("S&P 500 hat ${sp.size} heutige Mitglieder", sp.size in 450..520)
        assertTrue("Nasdaq-100 hat ${nd.size} heutige Mitglieder", nd.size in 90..110)
        assertTrue("AAPL" in sp && "AAPL" in nd)
        assertEquals("BRK-B", QuartalAuswahl.norm("brk.b"))
    }

    @Test
    fun entdeckenGruppenStehenImKatalog() {
        val katalog = assetText("katalog.json")
        EntdeckenGruppen.GRUPPEN.forEach { g ->
            assertTrue(g.schluessel, g.symbole.size >= 4 && g.symbole.distinct().size == g.symbole.size)
            g.symbole.forEach { assertTrue("$it fehlt im Katalog", katalog.contains("\"s\":\"$it\"") || katalog.contains("\"s\": \"$it\"")) }
            assertTrue(MarktDaten0812Texte.text(true, "ent." + g.schluessel).isNotBlank())
        }
    }
}
