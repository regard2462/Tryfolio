package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.AchtK088Texte
import app.tryfolio.i18n.BullBear0912Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0912 Agent F] Punkte 23 bis 27 der Waage (BullBearLuecken). Grenzfaelle: Umicore (alle fuenf Punkte), Einzelhaendler (duenne Marge ohne
// Gewinnschwund), Bank, Chiphersteller (hohe Schwankung, Beta schon da), Verlustfirma.
class Fassung0912FBullBearTest {
    private fun kerzen(rendite: List<Double>, start: Double = 100.0): List<Candle> {
        var k = start
        return listOf(Candle(0L, k, k, k, k)) + rendite.mapIndexed { i, r -> k *= (1.0 + r); Candle((i + 1) * 86_400_000L, k, k, k, k) }
    }

    private fun punkte(f: BullBear.Fakten) = BullBear.auswerten(f, emptyList(), 0L)

    private fun kz(p: List<BullBear.Punkt>, k: BullBear.Kennzahl) = p.firstOrNull { it.kennzahl == k }

    private val umicore = BullBearLuecken.Eingabe(
        vola = 46.0,
        bewertung = BullBearLuecken.Bewertung(3.0, false, -12.3, true),
        bilanz = BullBearLuecken.Bilanz(false, BullBearLuecken.G_PIOTROSKI_MITTEL or BullBearLuecken.G_ALTMAN_GRAU),
        trend = BullBearLuecken.Trend(18.0, true),
        marge = BullBearLuecken.Marge(2.0, -12.3, 3, 3),
    )

    // ------------------------------------------------------------ Eingaben

    @Test
    fun volatilitaetAusTageskursen() {
        // Abwechselnd +3 % und -3 %: Standardabweichung etwa 3 % am Tag, hochgerechnet etwa 48 % im Jahr
        val r = List(260) { if (it % 2 == 0) 0.03 else -0.03 }
        val v = BullBearLuecken.vola(kerzen(r))!!
        assertTrue("v=$v", v in 45.0..51.0)
        // ruhiger Kurs: unter der Schwelle
        val ruhig = BullBearLuecken.vola(kerzen(List(260) { if (it % 2 == 0) 0.005 else -0.005 }))!!
        assertTrue(ruhig < BullBearLuecken.VOLA_AB)
        // zu kurze Reihe: keine Zahl
        assertNull(BullBearLuecken.vola(kerzen(List(10) { 0.01 })))
    }

    @Test
    fun volatilitaetNutztNurDasLetzteJahr() {
        val wild = List(300) { if (it % 2 == 0) 0.06 else -0.06 }
        val still = List(260) { if (it % 2 == 0) 0.002 else -0.002 }
        assertTrue(BullBearLuecken.vola(kerzen(wild + still))!! < 10.0)
    }

    @Test
    fun trendBrauchtKursUnterLinieUndFallendeIndikatoren() {
        assertEquals(BullBearLuecken.Trend(8.0, true), BullBearLuecken.trend(-8.0, Gesamtrichtung.Wort.EHER_FALLEND))
        assertEquals(BullBearLuecken.Trend(8.0, true), BullBearLuecken.trend(-8.0, Gesamtrichtung.Wort.FALLEND))
        assertFalse(BullBearLuecken.trend(-8.0, Gesamtrichtung.Wort.OFFEN)!!.fallend)
        assertFalse(BullBearLuecken.trend(-8.0, Gesamtrichtung.Wort.EHER_STEIGEND)!!.fallend)
        // ueber der Linie oder ohne Linie oder ohne Richtung: nichts
        assertNull(BullBearLuecken.trend(4.0, Gesamtrichtung.Wort.FALLEND))
        assertNull(BullBearLuecken.trend(null, Gesamtrichtung.Wort.FALLEND))
        assertNull(BullBearLuecken.trend(-8.0, null))
    }

    @Test
    fun margeUndGewinnschwundAusDenJahren() {
        // Umicore-artig: Gewinn 2022 bis 2025 von 800 auf 120 bei Umsatz 6000
        val m = BullBearLuecken.marge(listOf(8_000.0 to 800.0, 7_000.0 to 500.0, 6_500.0 to 300.0, 6_000.0 to 120.0))!!
        assertEquals(2.0, m.marge, 1e-9)
        assertTrue(m.gewinnProJahr < -30.0)
        assertEquals(3, m.schritte)
        assertEquals(3, m.spanne)
        // zwei Jahre reichen nicht, ein Verlust am Anfang oder Ende gibt keine Wachstumszahl
        assertNull(BullBearLuecken.marge(listOf(100.0 to 5.0, 100.0 to 4.0)))
        assertNull(BullBearLuecken.marge(listOf(100.0 to -5.0, 100.0 to 4.0, 100.0 to 3.0)))
        assertNull(BullBearLuecken.marge(listOf(100.0 to 5.0, 100.0 to 4.0, 0.0 to 3.0)))
    }

    // ------------------------------------------------------------ Punkte in der Waage

    @Test
    fun umicoreBekommtFuenfBearPunkte() {
        val p = punkte(BullBear.Fakten(luecken = umicore, branche = "Basic Materials", industrie = "Specialty Chemicals"))
        for (k in listOf(BullBear.Kennzahl.SCHWANKUNG_EIGEN, BullBear.Kennzahl.BEWERTUNG_ROT, BullBear.Kennzahl.BILANZ_AMPEL,
            BullBear.Kennzahl.TREND_ABWAERTS, BullBear.Kennzahl.MARGE_SCHRUMPFT)) {
            val pt = kz(p, k)
            assertNotNull(k.name, pt)
            assertEquals(BullBear.Seite.BEAR, pt!!.seite)
        }
        // Gelb zaehlt halb
        assertEquals(0.5, kz(p, BullBear.Kennzahl.BILANZ_AMPEL)!!.gewicht, 1e-9)
        val w = BullBear.waage(p)!!
        assertTrue(w.wert < 0)
    }

    @Test
    fun ohneEingabeKeinPunkt() {
        val p = punkte(BullBear.Fakten())
        assertTrue(p.none { it.kennzahl in setOf(BullBear.Kennzahl.SCHWANKUNG_EIGEN, BullBear.Kennzahl.BEWERTUNG_ROT, BullBear.Kennzahl.BILANZ_AMPEL, BullBear.Kennzahl.TREND_ABWAERTS, BullBear.Kennzahl.MARGE_SCHRUMPFT) })
        val leer = punkte(BullBear.Fakten(luecken = BullBearLuecken.Eingabe()))
        assertTrue(leer.isEmpty())
    }

    @Test
    fun schwankungErstAbVierzigProzentUndNurOhneBeta() {
        assertNull(kz(punkte(BullBear.Fakten(luecken = BullBearLuecken.Eingabe(vola = 39.9))), BullBear.Kennzahl.SCHWANKUNG_EIGEN))
        assertNotNull(kz(punkte(BullBear.Fakten(luecken = BullBearLuecken.Eingabe(vola = 40.0))), BullBear.Kennzahl.SCHWANKUNG_EIGEN))
        // Chiphersteller mit Beta 1,8: der Beta-Punkt gilt, kein zweiter
        val chip = punkte(BullBear.Fakten(beta = 1.8, luecken = BullBearLuecken.Eingabe(vola = 55.0), branche = "Technology", industrie = "Semiconductors"))
        assertNotNull(kz(chip, BullBear.Kennzahl.SCHWANKUNG))
        assertNull(kz(chip, BullBear.Kennzahl.SCHWANKUNG_EIGEN))
        // Beta unter 1,5 und trotzdem 55 % Schwankung: der eigene Punkt
        assertNotNull(kz(punkte(BullBear.Fakten(beta = 1.2, luecken = BullBearLuecken.Eingabe(vola = 55.0))), BullBear.Kennzahl.SCHWANKUNG_EIGEN))
    }

    @Test
    fun bewertungRotNichtNebenHohemKgvUndHalbNebenNiedrigem() {
        val b = BullBearLuecken.Bewertung(12.0, false, 4.0, true)
        val e = BullBearLuecken.Eingabe(bewertung = b)
        assertEquals(1.0, kz(punkte(BullBear.Fakten(luecken = e)), BullBear.Kennzahl.BEWERTUNG_ROT)!!.gewicht, 1e-9)
        // KGV ab 50 meldet dieselbe Teuerung schon
        val hoch = punkte(BullBear.Fakten(kgv = 60.0, luecken = e))
        assertNotNull(kz(hoch, BullBear.Kennzahl.BEWERTUNG_HOCH))
        assertNull(kz(hoch, BullBear.Kennzahl.BEWERTUNG_ROT))
        // niedriges erwartetes KGV (Pluspunkt) neben roter Ampel: der Bear-Punkt zaehlt halb
        val niedrig = punkte(BullBear.Fakten(kgv = 12.0, kgvErwartet = 11.0, gewinnMarge = 0.1, luecken = e))
        assertEquals(0.5, kz(niedrig, BullBear.Kennzahl.BEWERTUNG_ROT)!!.gewicht, 1e-9)
        // Banken: keine Bewertungsampel nach Reverse DCF
        assertNull(kz(punkte(BullBear.Fakten(luecken = e, branche = "Financial Services", industrie = "Banks - Regional")), BullBear.Kennzahl.BEWERTUNG_ROT))
    }

    @Test
    fun bilanzAmpelRotZaehltVollGelbHalbUndNurOhneEinzelpunkt() {
        val gelb = BullBearLuecken.Eingabe(bilanz = BullBearLuecken.Bilanz(false, BullBearLuecken.G_ALTMAN_GRAU))
        val rot = BullBearLuecken.Eingabe(bilanz = BullBearLuecken.Bilanz(true, BullBearLuecken.G_SCHULDEN))
        assertEquals(0.5, kz(punkte(BullBear.Fakten(luecken = gelb)), BullBear.Kennzahl.BILANZ_AMPEL)!!.gewicht, 1e-9)
        assertEquals(1.0, kz(punkte(BullBear.Fakten(luecken = rot)), BullBear.Kennzahl.BILANZ_AMPEL)!!.gewicht, 1e-9)
        // Piotroski 2 von 9: der einzelne Punkt steht schon da, die Ampel wird nicht noch einmal gezaehlt
        val mitPiotroski = punkte(BullBear.Fakten(piotroski = 2, luecken = rot))
        assertNotNull(kz(mitPiotroski, BullBear.Kennzahl.PIOTROSKI_SCHWACH))
        assertNull(kz(mitPiotroski, BullBear.Kennzahl.BILANZ_AMPEL))
        // Bank mit gelber Bilanz (Kapitalrendite) bekommt den Punkt, obwohl Altman und Piotroski dort nie gelten
        val bank = punkte(BullBear.Fakten(luecken = BullBearLuecken.Eingabe(bilanz = BullBearLuecken.Bilanz(false, BullBearLuecken.G_BANK)), branche = "Financial Services", industrie = "Banks - Regional"))
        assertNotNull(kz(bank, BullBear.Kennzahl.BILANZ_AMPEL))
    }

    @Test
    fun bilanzClusterDecktAb() {
        // Schulden 1,5 plus Bilanzampel rot 1,0 gaebe 2,5; der Cluster begrenzt auf 2,5, mit Altman (1,5) auf 2,5
        val f = BullBear.Fakten(altman = null, schulden = 900.0, marktwert = 1000.0, luecken = BullBearLuecken.Eingabe(bilanz = BullBearLuecken.Bilanz(true, BullBearLuecken.G_SCHULDEN)))
        val p = BullBear.gedeckelt(punkte(f))
        assertTrue(p.filter { it.kennzahl in setOf(BullBear.Kennzahl.SCHULDEN, BullBear.Kennzahl.BILANZ_AMPEL) }.sumOf { it.gewicht } <= BullBear.CLUSTER_BILANZ_MAX + 1e-9)
    }

    @Test
    fun trendPunktZaehltMitAbstandZumHochHoechstensEineinhalbfach() {
        val f = BullBear.Fakten(zumHoch = 0.5, luecken = BullBearLuecken.Eingabe(trend = BullBearLuecken.Trend(25.0, true)))
        val p = BullBear.gedeckelt(punkte(f))
        assertNotNull(kz(p, BullBear.Kennzahl.WEIT_UNTER_HOCH))
        assertNotNull(kz(p, BullBear.Kennzahl.TREND_ABWAERTS))
        assertEquals(BullBear.CLUSTER_TREND_MAX, p.filter { it.kennzahl == BullBear.Kennzahl.WEIT_UNTER_HOCH || it.kennzahl == BullBear.Kennzahl.TREND_ABWAERTS }.sumOf { it.gewicht }, 1e-9)
        // Kurs unter der Linie, Indikatoren aber nicht fallend: kein Punkt
        assertNull(kz(punkte(BullBear.Fakten(luecken = BullBearLuecken.Eingabe(trend = BullBearLuecken.Trend(25.0, false)))), BullBear.Kennzahl.TREND_ABWAERTS))
    }

    @Test
    fun margePunktGrenzfaelle() {
        fun m(marge: Double, wachstum: Double, schritte: Int = 3) = BullBear.Fakten(luecken = BullBearLuecken.Eingabe(marge = BullBearLuecken.Marge(marge, wachstum, schritte, 3)))
        assertNotNull(kz(punkte(m(2.0, -12.3)), BullBear.Kennzahl.MARGE_SCHRUMPFT))
        // Einzelhaendler: duenne Marge, Gewinn waechst: kein Punkt
        assertNull(kz(punkte(m(2.4, 6.0)), BullBear.Kennzahl.MARGE_SCHRUMPFT))
        // Gewinn faellt nur leicht (unter 5 % im Jahr): kein Punkt
        assertNull(kz(punkte(m(2.0, -4.0)), BullBear.Kennzahl.MARGE_SCHRUMPFT))
        // hohe Marge: kein Punkt
        assertNull(kz(punkte(m(15.0, -12.3)), BullBear.Kennzahl.MARGE_SCHRUMPFT))
        // nur ein Rueckgangsjahr: kein Punkt
        assertNull(kz(punkte(m(2.0, -12.3, schritte = 1)), BullBear.Kennzahl.MARGE_SCHRUMPFT))
        // Verlustfirma: der Punkt Verlust gilt, kein zweiter
        val verlust = punkte(BullBear.Fakten(gewinnMarge = -0.1, luecken = BullBearLuecken.Eingabe(marge = BullBearLuecken.Marge(2.0, -12.3, 3, 3))))
        assertNotNull(kz(verlust, BullBear.Kennzahl.VERLUST))
        assertNull(kz(verlust, BullBear.Kennzahl.MARGE_SCHRUMPFT))
        // Bank: keine Nettomarge
        assertNull(kz(punkte(BullBear.Fakten(luecken = BullBearLuecken.Eingabe(marge = BullBearLuecken.Marge(2.0, -12.3, 3, 3)), branche = "Financial Services", industrie = "Banks - Regional")), BullBear.Kennzahl.MARGE_SCHRUMPFT))
    }

    @Test
    fun bestehendeWaageBleibtOhneNeueEingabe() {
        // Fakten ohne luecken rechnen wie zuvor (Finder-Waage ohne Kurshistorie)
        val f = BullBear.Fakten(umsatzWachstum = 0.2, gewinnMarge = 0.25, kgv = 20.0, kgvErwartet = 18.0)
        val a = punkte(f)
        val b = punkte(f.copy(luecken = null))
        assertEquals(a.map { it.schluessel }, b.map { it.schluessel })
    }

    // ------------------------------------------------------------ Texte

    @Test
    fun textHatBeideSprachenUndErklaerungen() {
        assertEquals(BullBear0912Texte.schluessel(true), BullBear0912Texte.schluessel(false))
        for (k in listOf("SCHWANKUNG_EIGEN", "BEWERTUNG_ROT", "BILANZ_AMPEL", "TREND_ABWAERTS", "MARGE_SCHRUMPFT")) {
            assertTrue(k, !AchtK088Texte.warum(true, k).isNullOrBlank())
            assertTrue(k, !AchtK088Texte.warum(false, k).isNullOrBlank())
        }
        assertTrue(AchtK088Texte.kennzahl(true, "SCHWANKUNG_EIGEN", listOf("46 %"))!!.contains("46 %"))
        assertTrue(AchtK088Texte.kennzahl(false, "BEWERTUNG_ROT", listOf("12,0 %", "−12,3 %", "1"))!!.contains("so far"))
        assertTrue(AchtK088Texte.kennzahl(true, "BEWERTUNG_ROT", listOf("12,0 %", "5,0 %", "2"))!!.contains("Analysten erwarten"))
        assertTrue(!AchtK088Texte.kennzahl(true, "BEWERTUNG_ROT", listOf("12,0 %", "", "0"))!!.contains("bisher"))
        assertEquals("Bilanzampel gelb: Piotroski mittel, Altman im Grenzbereich", AchtK088Texte.kennzahl(true, "BILANZ_AMPEL", listOf("0", "3")))
        assertTrue(AchtK088Texte.kennzahl(false, "BILANZ_AMPEL", listOf("1", "32"))!!.contains("distressed"))
        assertTrue(AchtK088Texte.kennzahl(true, "MARGE_SCHRUMPFT", listOf("2,0 %", "12,3 %", "3"))!!.contains("3 Jahren"))
        assertTrue(AchtK088Texte.kennzahl(true, "TREND_ABWAERTS", listOf("18,0 %"))!!.contains("200-Tage-Linie"))
    }
}
