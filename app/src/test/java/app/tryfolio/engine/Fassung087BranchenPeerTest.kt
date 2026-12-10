package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.BranchenPeer.Kennzahl
import app.tryfolio.engine.Historie078.Art
import app.tryfolio.engine.Historie078.Basis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 0.87: Branchenvergleich aus SEC frames. Median, Perzentile, Rang, frames-Parser, Kuerzelliste, Branche, Tabelle der Vergleichsfirmen und der
// Schalter fuer Ausreisser im eigenen Verlauf. Alle Zahlen und Firmen sind erfunden, kein Netz.
class Fassung087BranchenPeerTest {

    private fun tag(s: String) = LocalDate.parse(s).toEpochDay()

    // ------------------------------------------------------------ Median und Perzentile

    @Test fun medianUngeradeUndGeradeAnzahl() {
        assertEquals(3.0, BranchenPeer.median(listOf(5.0, 1.0, 3.0))!!, 1e-12)
        assertEquals(2.5, BranchenPeer.median(listOf(4.0, 1.0, 3.0, 2.0))!!, 1e-12)
        assertEquals(7.0, BranchenPeer.median(listOf(7.0))!!, 1e-12)
    }

    @Test fun medianLaesstFehlendeUndUnendlicheWerteWeg() {
        assertEquals(2.0, BranchenPeer.median(listOf(null, 1.0, Double.NaN, 3.0, Double.POSITIVE_INFINITY, 2.0))!!, 1e-12)
        assertNull(BranchenPeer.median(emptyList()))
        assertNull(BranchenPeer.median(listOf(null, null)))
    }

    @Test fun medianMitMindestzahl() {
        assertNull(BranchenPeer.median(listOf(1.0, 3.0), mindest = 3))
        assertEquals(2.0, BranchenPeer.median(listOf(1.0, 2.0, 9.0), mindest = 3)!!, 1e-12)
    }

    @Test fun perzentileSindLinearInterpoliert() {
        val l = (1..9).map { it.toDouble() }
        assertEquals(3.0, BranchenPeer.perzentil(l, 0.25)!!, 1e-12)
        assertEquals(5.0, BranchenPeer.perzentil(l, 0.5)!!, 1e-12)
        assertEquals(7.0, BranchenPeer.perzentil(l, 0.75)!!, 1e-12)
        // Zwischen zwei Werten: 25 Prozent von vier Werten liegt bei Position 0,75
        assertEquals(1.75, BranchenPeer.perzentil(listOf(1.0, 2.0, 3.0, 4.0), 0.25)!!, 1e-12)
        assertEquals(1.0, BranchenPeer.perzentil(l, -1.0)!!, 1e-12)
        assertEquals(9.0, BranchenPeer.perzentil(l, 2.0)!!, 1e-12)
        assertNull(BranchenPeer.perzentil(emptyList(), 0.5))
    }

    @Test fun verteilungBrauchtMindestensAchtWerte() {
        assertNull(BranchenPeer.verteilung((1..7).map { it.toDouble() }))
        val v = BranchenPeer.verteilung((1..9).map { it.toDouble() })!!
        assertEquals(9, v.n)
        assertEquals(3.0, v.p25, 1e-12)
        assertEquals(5.0, v.median, 1e-12)
        assertEquals(7.0, v.p75, 1e-12)
        assertEquals(1.0, v.min, 0.0)
        assertEquals(9.0, v.max, 0.0)
        assertNotNull(BranchenPeer.verteilung(listOf(1.0, 2.0, 3.0), mindest = 3))
    }

    // ------------------------------------------------------------ Rang

    @Test fun rangBeiNiedrigerIstBesser() {
        val peers = (1..10).map { it * 2.0 } // 2 bis 20
        val r = BranchenPeer.rang(peers, 5.0, hoeherBesser = false)!!
        // Zwei Firmen (2 und 4) sind niedriger, also Platz 3 von 11
        assertEquals(3, r.platz)
        assertEquals(11, r.von)
        assertEquals(1, BranchenPeer.rang(peers, 1.0, false)!!.platz)
        assertEquals(11, BranchenPeer.rang(peers, 99.0, false)!!.platz)
    }

    @Test fun rangBeiHoeherIstBesser() {
        val peers = (1..10).map { it * 2.0 }
        assertEquals(1, BranchenPeer.rang(peers, 25.0, hoeherBesser = true)!!.platz)
        assertEquals(11, BranchenPeer.rang(peers, 1.0, hoeherBesser = true)!!.platz)
        assertEquals(4, BranchenPeer.rang(peers, 15.0, hoeherBesser = true)!!.platz)
    }

    @Test fun gleicheWerteTeilenSichDenBesserenPlatz() {
        val peers = listOf(10.0, 10.0, 10.0, 20.0, 20.0, 30.0, 30.0, 40.0)
        assertEquals(1, BranchenPeer.rang(peers, 10.0, false)!!.platz)
        assertEquals(4, BranchenPeer.rang(peers, 20.0, false)!!.platz)
    }

    @Test fun rangOhneGenugVergleichsfirmenOderOhneEigenenWert() {
        assertNull(BranchenPeer.rang(listOf(1.0, 2.0, 3.0), 2.0, false))
        assertNotNull(BranchenPeer.rang(listOf(1.0, 2.0, 3.0), 2.0, false, mindest = 3))
        assertNull(BranchenPeer.rang((1..10).map { it.toDouble() }, Double.NaN, false))
        // Fehlende Werte der Vergleichsfirmen zaehlen nicht mit
        val r = BranchenPeer.rang((1..10).map { it.toDouble() } + listOf(null, null), 5.5, false)!!
        assertEquals(6, r.platz)
        assertEquals(11, r.von)
    }

    @Test fun anteilDahinterRechnetMitDenVergleichsfirmen() {
        assertEquals(100.0, BranchenPeer.Rang(1, 11).anteilDahinter, 1e-9)
        assertEquals(0.0, BranchenPeer.Rang(11, 11).anteilDahinter, 1e-9)
        assertEquals(50.0, BranchenPeer.Rang(6, 11).anteilDahinter, 1e-9)
    }

    @Test fun gueltigePlausibilitaetsgrenzen() {
        assertTrue(BranchenPeer.gueltig(Kennzahl.KGV, 25.0))
        assertFalse(BranchenPeer.gueltig(Kennzahl.KGV, -3.0))
        assertFalse(BranchenPeer.gueltig(Kennzahl.KGV, Historie078.obergrenze(Art.KGV) + 1))
        assertFalse(BranchenPeer.gueltig(Kennzahl.KBV, 0.0))
        assertTrue(BranchenPeer.gueltig(Kennzahl.ROE, -40.0))
        assertFalse(BranchenPeer.gueltig(Kennzahl.WACHSTUM, 50_000.0))
        assertFalse(BranchenPeer.gueltig(Kennzahl.ROE, null))
    }

    // ------------------------------------------------------------ frames-Parser

    private val frames = """
        {"taxonomy":"us-gaap","tag":"Revenues","ccp":"CY2025","uom":"USD","label":"Revenues","pts":4,"data":[
          {"accn":"a1","cik":320193,"entityName":"ALPHA INC","loc":"US-CA","start":"2025-01-01","end":"2025-12-31","val":1000},
          {"accn":"a2","cik":789019,"entityName":"BETA CORP","loc":"US-WA","start":"2024-07-01","end":"2025-06-30","val":2500.5},
          {"accn":"a3","cik":320193,"entityName":"ALPHA INC","loc":"US-CA","start":"2025-01-01","end":"2026-01-31","val":1100},
          {"accn":"a4","cik":"x","entityName":"KAPUTT","val":5},
          {"accn":"a5","cik":42,"entityName":"OHNE WERT","end":"2025-12-31"}
        ]}
    """.trimIndent()

    @Test fun framesParserLiestJeFirmaDenJuengstenEintrag() {
        val l = BranchenPeer.framesLesen(frames)
        assertEquals(2, l.size)
        val alpha = l.first { it.cik == 320193L }
        assertEquals(1100.0, alpha.wert, 0.0)
        assertEquals(tag("2026-01-31"), alpha.ende)
        assertEquals(2500.5, BranchenPeer.karte(l)[789019L]!!, 0.0)
    }

    @Test fun framesParserBeiMuellOderLeerheit() {
        assertTrue(BranchenPeer.framesLesen("").isEmpty())
        assertTrue(BranchenPeer.framesLesen("<html>403</html>").isEmpty())
        assertTrue(BranchenPeer.framesLesen("""{"data":[]}""").isEmpty())
        assertTrue(BranchenPeer.framesLesen("""{"pts":0}""").isEmpty())
    }

    @Test fun framesAdressenUndPerioden() {
        assertEquals(
            "https://data.sec.gov/api/xbrl/frames/us-gaap/EarningsPerShareDiluted/USD-per-shares/CY2025.json",
            BranchenPeer.framesAdresse("us-gaap", "EarningsPerShareDiluted", "USD-per-shares", BranchenPeer.periodeJahr(2025)),
        )
        assertEquals("CY2025Q4I", BranchenPeer.periodeBestand(2025))
        assertEquals(2025, BranchenPeer.frameJahr(LocalDate.of(2026, 12, 7)))
        assertEquals(2024, BranchenPeer.frameJahr(LocalDate.of(2025, 1, 2)))
    }

    // ------------------------------------------------------------ Kuerzel, Branche, Branchenliste

    private val kuerzel = """{"0":{"cik_str":1045810,"ticker":"NVDA","title":"NVIDIA CORP"},"1":{"cik_str":320193,"ticker":"AAPL","title":"Apple Inc."},""" +
        """"2":{"cik_str":1067983,"ticker":"BRK-B","title":"BERKSHIRE"},"3":{"cik_str":1067983,"ticker":"BRK-A","title":"BERKSHIRE"}}"""

    @Test fun kuerzelListeBleibtInReihenfolgeUndNimmtJeFirmaDasErste() {
        val l = BranchenPeer.kuerzelListe(kuerzel)
        assertEquals(listOf(1045810L to "NVDA", 320193L to "AAPL", 1067983L to "BRK-B"), l)
        val alle = BranchenPeer.kuerzelListe(kuerzel, nurStamm = false)
        assertEquals(4, alle.size)
        assertEquals(320193L, BranchenPeer.cikZuKuerzel(alle, "aapl"))
        assertEquals(1067983L, BranchenPeer.cikZuKuerzel(alle, "BRK.B"))
        assertEquals(1067983L, BranchenPeer.cikZuKuerzel(alle, "BRK-A"))
        assertNull(BranchenPeer.cikZuKuerzel(alle, "SAP.DE"))
    }

    @Test fun vorzugsaktienUndOptionsscheineSindKeinStammkuerzel() {
        for (k in listOf("SMCIP", "AIMDW", "HPE-PC", "PBI-PB", "XYZ-WS", "ABCDU", "ABC-RT")) assertTrue(k, BranchenPeer.nebenKuerzel(k))
        for (k in listOf("AAPL", "BRK-B", "BF-B", "SMCI", "CREAY", "TSM", "PAR", "NATL", "P")) assertFalse(k, BranchenPeer.nebenKuerzel(k))
        val text = """{"0":{"cik_str":1,"ticker":"SMCIP","title":"x"},"1":{"cik_str":1,"ticker":"SMCI","title":"x"},"2":{"cik_str":2,"ticker":"HPE-PC","title":"y"}}"""
        // Je Firma das Stammkuerzel, Firmen nur mit Nebenkuerzel fehlen
        assertEquals(listOf(1L to "SMCI"), BranchenPeer.kuerzelListe(text))
        assertEquals(3, BranchenPeer.kuerzelListe(text, nurStamm = false).size)
    }

    @Test fun brancheAusDerListeDerMeldungen() {
        val b = BranchenPeer.brancheLesen("""{"cik":"0000320193","sic":"3571","sicDescription":"Electronic Computers","name":"Apple Inc."}""")!!
        assertEquals("3571", b.sic)
        assertEquals("Electronic Computers", b.beschreibung)
        assertNull(BranchenPeer.brancheLesen("""{"sic":"","sicDescription":""}"""))
        assertNull(BranchenPeer.brancheLesen("""{"name":"x"}"""))
        assertNull(BranchenPeer.brancheLesen("keine Antwort"))
    }

    @Test fun branchenSeiteLiestDieKennungen() {
        val atom = """<feed><entry><content><company-info><cik>0000861289</cik><name>A</name><sic>3571</sic></company-info></content></entry>
            <entry><content><company-info><cik>0000352869</cik><name>B</name><sic>3571</sic></company-info></content></entry></feed>"""
        assertEquals(listOf(861289L, 352869L), BranchenPeer.branchenSeiteLesen(atom))
        assertTrue(BranchenPeer.branchenSeiteLesen("").isEmpty())
        assertTrue(BranchenPeer.branchenListeAdresse("3571", 100).contains("SIC=3571") && BranchenPeer.branchenListeAdresse("3571", 100).contains("start=100"))
    }

    @Test fun jahrKandidatenUndDeckung() {
        assertEquals(listOf(2025, 2024), BranchenPeer.jahrKandidaten(LocalDate.of(2026, 12, 7)))
        // Im Januar ist das Vorjahr noch kaum berichtet: erst ab der Haelfte der Vergleichsfirmen (und acht Werten) gilt das Jahr
        assertFalse(BranchenPeer.deckungGenuegt(12, 100))
        assertFalse(BranchenPeer.deckungGenuegt(7, 10))
        assertTrue(BranchenPeer.deckungGenuegt(50, 100))
        assertTrue(BranchenPeer.deckungGenuegt(9, 12))
        assertFalse(BranchenPeer.deckungGenuegt(0, 0))
    }

    @Test fun sicCodesStufenUndAnzeige() {
        assertEquals(listOf("3571"), BranchenPeer.sicCodes("3571"))
        assertEquals((3570..3579).map { it.toString() }, BranchenPeer.sicCodes("357"))
        assertEquals(100, BranchenPeer.sicCodes("35").size)
        assertEquals("3500", BranchenPeer.sicCodes("35").first())
        assertEquals("3599", BranchenPeer.sicCodes("35").last())
        assertEquals("0100", BranchenPeer.sicCodes("01").first())
        assertTrue(BranchenPeer.sicCodes("").isEmpty())
        assertTrue(BranchenPeer.sicCodes("12345").isEmpty())
        assertTrue(BranchenPeer.sicCodes("35a").isEmpty())
        assertEquals(listOf("3571", "357", "35"), BranchenPeer.sicStufen("3571"))
        assertEquals("357x", BranchenPeer.sicAnzeige("357"))
        assertEquals("3571", BranchenPeer.sicAnzeige("3571"))
        assertEquals("35xx", BranchenPeer.sicAnzeige("35"))
    }

    @Test fun peerListeHatDieFirmaZuerstUndHoechstensDieObergrenze() {
        val alle = (1L..2000L).map { it to "T$it" }
        val l = BranchenPeer.peerListe((1L..2000L).toList(), alle, 250L)
        assertEquals(250L, l.first().first)
        assertEquals(BranchenPeer.MAX_PEERS + 1, l.size)
        assertEquals(1L, l[1].first)
        // Firmen der Branche ohne heutiges Kuerzel fallen weg
        val klein = BranchenPeer.peerListe(listOf(1L, 2L, 5000L), alle, 1L)
        assertEquals(listOf(1L, 2L), klein.map { it.first })
    }

    // ------------------------------------------------------------ Tabelle

    private fun eingabe() = BranchenPeer.Eingabe(
        gewinn = mapOf(1L to 100.0, 2L to -10.0, 3L to 30.0),
        cashflow = mapOf(1L to 200.0, 2L to 50.0, 3L to -5.0),
        eigenkapital = mapOf(1L to 500.0, 2L to 100.0, 3L to 0.0),
        umsatz = mapOf(1L to 1100.0, 2L to 400.0, 3L to 300.0),
        umsatzVorjahr = mapOf(1L to 1000.0, 2L to 500.0),
        marktwert = mapOf(1L to 2000.0, 2L to 800.0, 3L to 300.0),
    )

    @Test fun zeilenRechnenVielfacheRenditeUndWachstum() {
        val z = BranchenPeer.zeilen(eingabe(), listOf(1L, 2L, 3L, 4L))
        assertEquals(4, z.size)
        val a = z[0]
        assertEquals(20.0, a.wert(Kennzahl.KGV)!!, 1e-9)
        assertEquals(2000.0 / 1100.0, a.wert(Kennzahl.KUV)!!, 1e-9)
        assertEquals(10.0, a.wert(Kennzahl.KCV)!!, 1e-9)
        assertEquals(4.0, a.wert(Kennzahl.KBV)!!, 1e-9)
        assertEquals(20.0, a.wert(Kennzahl.ROE)!!, 1e-9)
        assertEquals(10.0, a.wert(Kennzahl.WACHSTUM)!!, 1e-9)
    }

    @Test fun kgvIstMarktwertDurchReingewinnUndBraucheKeinenKurs() {
        // Firma 3: 300 durch 30. Gewinn je Aktie aus frames waere bei einer Aktienteilung nach dem Jahr zu hoch, der Marktwert ist es nicht
        val z = BranchenPeer.zeilen(eingabe(), listOf(3L))
        assertEquals(10.0, z[0].wert(Kennzahl.KGV)!!, 1e-9)
        // Ohne Marktwert gibt es keine Vielfachen, Rendite und Wachstum bleiben
        val ohne = BranchenPeer.zeilen(BranchenPeer.Eingabe(mapOf(1L to 100.0), emptyMap(), mapOf(1L to 500.0), mapOf(1L to 1100.0), mapOf(1L to 1000.0), emptyMap()), listOf(1L))[0]
        assertNull(ohne.wert(Kennzahl.KGV))
        assertNull(ohne.wert(Kennzahl.KBV))
        assertEquals(20.0, ohne.wert(Kennzahl.ROE)!!, 1e-9)
        assertEquals(10.0, ohne.wert(Kennzahl.WACHSTUM)!!, 1e-9)
    }

    @Test fun verlustUndNegativeNennerGebenKeinVielfaches() {
        val z = BranchenPeer.zeilen(eingabe(), listOf(2L, 3L, 4L))
        // Firma 2: Verlust, kein KGV, aber KUV, KCV, KBV und eine negative Eigenkapitalrendite
        assertNull(z[0].wert(Kennzahl.KGV))
        assertNotNull(z[0].wert(Kennzahl.KUV))
        assertEquals(-10.0, z[0].wert(Kennzahl.ROE)!!, 1e-9)
        assertEquals(-20.0, z[0].wert(Kennzahl.WACHSTUM)!!, 1e-9)
        // Firma 3: negativer Cashflow und Eigenkapital null, Vorjahresumsatz fehlt
        assertNull(z[1].wert(Kennzahl.KCV))
        assertNull(z[1].wert(Kennzahl.KBV))
        assertNull(z[1].wert(Kennzahl.ROE))
        assertNull(z[1].wert(Kennzahl.WACHSTUM))
        // Firma 4: gar keine Daten
        assertTrue(z[2].werte.all { it == null })
        assertEquals(Kennzahl.entries.size, z[2].werte.size)
    }

    @Test fun tabelleUeberlebtDenSpeicherText() {
        val t = BranchenPeer.Tabelle("3571", "Electronic Computers | Test; mehr", 2025, BranchenPeer.zeilen(eingabe(), listOf(1L, 2L, 3L)))
        val text = BranchenPeer.tabelleText(t)
        assertFalse(text.contains('\n'))
        val l = BranchenPeer.tabelleLesen(text)!!
        assertEquals("3571", l.sic)
        assertEquals(2025, l.jahr)
        assertEquals(3, l.zeilen.size)
        assertEquals(20.0, l.zeilen[0].wert(Kennzahl.KGV)!!, 1e-3)
        assertNull(l.zeilen[1].wert(Kennzahl.KGV))
        assertNull(BranchenPeer.tabelleLesen("v2|3571|2025|x|"))
        assertNull(BranchenPeer.tabelleLesen("Muell"))
    }

    // ------------------------------------------------------------ Auswertung

    private fun tabelle(): BranchenPeer.Tabelle {
        // Zehn Vergleichsfirmen mit KGV 10 bis 19, ROE 5 bis 14, KBV 1 bis 10, Wachstum 0 bis 9, dazu die Firma 99 selbst
        val peers = (0 until 10).map { i ->
            BranchenPeer.Zeile(
                100L + i,
                listOf(10.0 + i, 1.0, 5.0, 1.0 + i, 5.0 + i, i.toDouble()),
            )
        }
        val eigen = BranchenPeer.Zeile(99L, listOf(12.5, 2.0, 5.0, 3.5, 12.0, 4.5))
        return BranchenPeer.Tabelle("3571", "Electronic Computers", 2025, listOf(eigen) + peers)
    }

    @Test fun auswertungNimmtDieFirmaAusDerVerteilungHeraus() {
        val e = BranchenPeer.auswerten(tabelle(), 99L)!!
        assertEquals(10, e.anzahl)
        val kgv = e.verteilungen[Kennzahl.KGV]!!
        assertEquals(10, kgv.n)
        assertEquals(14.5, kgv.median, 1e-9)
        assertEquals(12.25, kgv.p25, 1e-9)
        assertEquals(16.75, kgv.p75, 1e-9)
        assertEquals(12.5, e.eigene[Kennzahl.KGV]!!, 0.0)
    }

    @Test fun auswertungGibtRaengeNurBeiKernkennzahlen() {
        val e = BranchenPeer.auswerten(tabelle(), 99L)!!
        // KGV 12,5: zwei Firmen (10, 11, 12) sind niedriger, drei Firmen: 10, 11, 12 also Platz 4 von 11
        assertEquals(4, e.raenge[Kennzahl.KGV]!!.platz)
        assertEquals(11, e.raenge[Kennzahl.KGV]!!.von)
        // ROE 12: hoeher ist besser, besser sind 13 und 14, also Platz 3
        assertEquals(3, e.raenge[Kennzahl.ROE]!!.platz)
        // KBV 3,5 niedriger ist besser: niedriger sind 1, 2, 3, also Platz 4
        assertEquals(4, e.raenge[Kennzahl.KBV]!!.platz)
        // Wachstum 4,5: besser sind 5 bis 9, also Platz 6
        assertEquals(6, e.raenge[Kennzahl.WACHSTUM]!!.platz)
        assertFalse(e.raenge.containsKey(Kennzahl.KUV))
        assertFalse(e.raenge.containsKey(Kennzahl.KCV))
    }

    @Test fun auswertungOhneEigeneZeileHatKeineRaenge() {
        val e = BranchenPeer.auswerten(tabelle(), 12345L)!!
        assertTrue(e.raenge.isEmpty())
        assertTrue(e.eigene.isEmpty())
        assertEquals(11, e.anzahl)
    }

    @Test fun auswertungOhneGenugVergleichsfirmenGibtNichts() {
        val klein = BranchenPeer.Tabelle("3571", "x", 2025, tabelle().zeilen.take(5))
        assertNull(BranchenPeer.auswerten(klein, 99L))
        // Bei fehlendem Wert einer Kennzahl in den meisten Firmen fehlt nur diese Kennzahl
        val luecke = BranchenPeer.Tabelle("3571", "x", 2025, tabelle().zeilen.mapIndexed { i, z -> if (i > 3) BranchenPeer.Zeile(z.cik, z.werte.mapIndexed { j, w -> if (j == Kennzahl.ROE.ordinal) null else w }) else z })
        val e = BranchenPeer.auswerten(luecke, 99L)!!
        assertFalse(e.verteilungen.containsKey(Kennzahl.ROE))
        assertTrue(e.verteilungen.containsKey(Kennzahl.KGV))
    }

    // ------------------------------------------------------------ Ausreisser im eigenen Verlauf

    private fun kurse(von: String, bis: String, wert: Double = 100.0): List<Candle> {
        var t = tag(von)
        val ende = tag(bis)
        val aus = ArrayList<Candle>()
        while (t <= ende) { aus += Candle(t * 86_400_000L, wert, wert, wert, wert); t++ }
        return aus
    }

    // Quartale mit Gewinn 5 je Aktie (KGV 20), das Quartal im Maerz 2022 mit 1 (KGV 100)
    private fun basenMitAusreisser(): List<Basis> =
        (2018..2023).flatMap { j -> listOf("03-31", "06-30", "09-30", "12-31").map { md ->
            val t = tag("$j-$md")
            Basis(t, if (j == 2022 && md == "03-31") 1.0 else 5.0, null, null, null, null, null, null, t + 30)
        } }

    @Test fun ausreisserSchalterNimmtAlleAuffaelligenBerichteHeraus() {
        val b = basenMitAusreisser()
        val k = kurse("2018-01-01", "2023-12-31")
        val v = Historie078.verlauf(Art.KGV, b, k, 1.0, 100.0, 20.0)!!
        assertEquals(1, v.auffaellig.size)
        assertEquals(tag("2022-03-31"), v.auffaellig[0].tag)
        assertFalse(Historie078.ausreisserAus(v.auffaellig, emptySet()))
        val aus = Historie078.ausreisserSchalten(v.auffaellig, emptySet(), an = true)
        assertEquals(setOf(tag("2022-03-31")), aus)
        assertTrue(Historie078.ausreisserAus(v.auffaellig, aus))
        // Ohne den Ausreisser gibt es weniger Rasterpunkte, und das Maximum ist nicht mehr das KGV 100
        val ohne = Historie078.verlauf(Art.KGV, b, k, 1.0, 100.0, 20.0, aus)!!
        assertTrue(ohne.raster.size < v.raster.size)
        assertEquals(100.0, v.spanne!!.max, 1e-9)
        assertEquals(20.0, ohne.spanne!!.max, 1e-9)
        assertEquals(listOf(tag("2022-03-31")), ohne.ausgeblendet)
    }

    @Test fun ausreisserSchalterLaesstEinzelneGewaehlteStehenUndSchaltetZurueck() {
        val auff = listOf(Historie078.Punkt(10L, 90.0), Historie078.Punkt(20L, 80.0))
        // Ein Bericht war schon einzeln ausgeblendet, dazu ein fremder Tag
        val schon = setOf(10L, 777L)
        val an = Historie078.ausreisserSchalten(auff, schon, true)
        assertEquals(setOf(10L, 20L, 777L), an)
        assertTrue(Historie078.ausreisserAus(auff, an))
        val aus = Historie078.ausreisserSchalten(auff, an, false)
        assertEquals(setOf(777L), aus)
        assertFalse(Historie078.ausreisserAus(auff, aus))
        // Ohne auffaellige Berichte gibt es nichts umzuschalten
        assertFalse(Historie078.ausreisserAus(emptyList(), setOf(1L)))
        assertEquals(setOf(1L), Historie078.ausreisserSchalten(emptyList(), setOf(1L), true))
    }

    @Test fun medianDerSpanneBleibtOhneAusreisserBeiDerMitte() {
        val b = basenMitAusreisser()
        val k = kurse("2018-01-01", "2023-12-31")
        val ohne = Historie078.verlauf(Art.KGV, b, k, 1.0, 100.0, 20.0, setOf(tag("2022-03-31")))!!
        assertEquals(20.0, ohne.spanne!!.median, 1e-9)
        assertEquals(20.0, ohne.spanne!!.unten, 1e-9)
        assertEquals(20.0, ohne.spanne!!.oben, 1e-9)
    }
}
