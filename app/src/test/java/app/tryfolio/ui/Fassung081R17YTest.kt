package app.tryfolio.ui

import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.engine.BildExporte
import app.tryfolio.engine.BeschreibungMarktwert
import app.tryfolio.engine.ExportSeite
import app.tryfolio.engine.RollenTitel
import app.tryfolio.engine.SeitenLinie
import app.tryfolio.engine.SeitenText
import app.tryfolio.engine.Struktur
import app.tryfolio.engine.StrukturRegeln
import app.tryfolio.engine.WertNachrichten
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Bafin
import app.tryfolio.market.Praesidialdokumente
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Runde 17, Umsetzer Y: Schaubild-Exporte (Chart, Heatmap, Eigentuemer) und Befunde des Scroll-Durchgangs.
class Fassung081R17YTest {

    @Before
    fun deutsch() { I18n.lang = Lang.DE }

    private fun anteil(e: String, m: String, s: Double, d: String) = Bafin.Anteil(e = e, m = m, s = s, summe = s, d = d)

    // ---- Volkswagen: Zurechnungskette

    @Test
    fun bafinKetteWirdEinHalterUndKeinePrivatpersonVorne() {
        val vw = "VOLKSWAGEN AKTIENGESELLSCHAFT"
        val familie = listOf("Kiesling, Andreas Johann", "Kiesling, Hubertus Josef", "Porsche, Diana", "Porsche, Felix Alexander", "Porsche-Schröder, Stephanie")
        val liste = familie.map { anteil(vw, it, 53.35, "2025-04-07") } +
            anteil(vw, "Land Niedersachsen", 20.00159, "2025-03-28") +
            listOf("Qatar Holding Germany GmbH", "Qatar Holding LLC", "Qatar Investment Authority", "State of Qatar").map { anteil(vw, it, 17.0, "2009-12-18") } +
            anteil("TRATON SE", "Kiesling, Andreas Johann", 87.52, "2025-04-07")
        val aus = Bafin.anteileAn("Volkswagen AG", liste)
        // Eine Zeile je Kette: Familie, Land, Staat Katar
        assertEquals(3, aus.size)
        assertEquals(53.35, aus[0].gesamt, 0.001)
        assertTrue(aus[0].m, aus[0].m.startsWith("Familie Porsche"))
        assertTrue(aus[0].m, aus[0].m.contains("5 Meldende"))
        assertFalse(aus.any { it.m.startsWith("Kiesling") })
        // Die oberste Gesellschaft der Kette gibt den Namen: der Staat vor den Gesellschaften darunter
        assertTrue(aus.any { it.m.startsWith("State of Qatar") })
        // Anteile anderer Emittenten (Traton) gehoeren nicht dazu
        assertFalse(aus.any { it.gesamt > 60.0 })
    }

    @Test
    fun einzelneMeldungenBleibenUnveraendert() {
        val l = listOf(anteil("SAP SE", "BlackRock, Inc.", 5.1, "2025-01-01"), anteil("SAP SE", "Capital Group", 3.2, "2025-02-01"))
        val z = Bafin.zurechnungenZusammenfassen(l)
        assertEquals(l.map { it.m }, z.map { it.m })
    }

    // ---- Volkswagen: Eigentuemerbild

    private fun vw(): Pair<Struktur.Ergebnis, StrukturRegeln.Verteilung> {
        val e = Struktur.Ergebnis(
            firma = "Volkswagen AG",
            gattungen = listOf(
                Struktur.Gattung("ST", "Stammaktie", kuerzel = "VOW", stimmen = 1.0, aktien = 295.0),
                Struktur.Gattung("VZ", "Vorzugsaktie", kuerzel = "VOW3", art = Struktur.GArt.VORZUG, stimmen = 0.0, aktien = 206.0),
            ),
            halter = listOf(
                Struktur.Halter("Porsche Automobil Holding SE", Struktur.Art.HOLDING, kapital = 31.9, stimmen = 53.3, gattung = "ST"),
                Struktur.Halter("Land Niedersachsen", Struktur.Art.STAAT, stimmen = 20.0, gattung = "ST"),
                Struktur.Halter("Qatar Holding LLC", Struktur.Art.STAAT, stimmen = 17.0, gattung = "ST"),
                Struktur.Halter("", Struktur.Art.STREUBESITZ, stimmen = 9.7),
            ),
        )
        return e to StrukturRegeln.verteilung(e.gattungen)
    }

    @Test
    fun streubesitzMitStimmenGehoertZurEinzigenStimmberechtigtenKlasse() {
        val (e, v) = vw()
        val halter = halterListe(e, v)
        val m = strukturOrg(e, halter, v, true, emptySet())
        // Alle vier Stimmeneigner stehen unter der Stammaktie, es gibt keinen Kasten "Nach Eigentuemer" mit nur 9,70 %
        assertFalse(m.knoten.any { it.id == "z-eigner" })
        for (i in 0 until 4) assertEquals("h-$i", "g-ST", m.kanten.first { it.von == "h-$i" }.nach)
        val summen = strukturSummen(e, halter, v)
        assertEquals(null, summen.eignerStimmen)
    }

    @Test
    fun alphabetMitZweiStimmklassenBleibtGetrennt() {
        val e = Struktur.Ergebnis(
            firma = "Alphabet Inc.",
            gattungen = listOf(
                Struktur.Gattung("A", "Class A", stimmen = 1.0, aktien = 5800.0), Struktur.Gattung("B", "Class B", stimmen = 10.0, aktien = 880.0),
                Struktur.Gattung("C", "Class C", stimmen = 0.0, aktien = 5900.0),
            ),
            halter = listOf(Struktur.Halter("", Struktur.Art.STREUBESITZ, stimmen = 47.3)),
        )
        val v = StrukturRegeln.verteilung(e.gattungen)
        assertEquals(null, halterKlasse(e.halter[0], e.gattungen, v))
    }

    // ---- Chart: Farbschluessel, Krypto-Umsatz

    private fun kerzen() = (0 until 6).map { Candle(1_700_000_000_000L + it * 86_400_000L, 100.0 + it, 103.0 + it, 98.0 + it, 101.0 + it, 1000.0) }

    @Test
    fun chartLegendeHatFarbmusterJeLinie() {
        val bild = BildExporte.ChartBild(
            "Bitcoin", "BTC", "3 Monate · in USD", "19.11.2026, 01:41 (UTC)", "Yahoo Finance", kerzen(), false, emptyList(), emptyList(), emptyList(),
            legende = listOf("Kerzen", "Bollinger-Bänder: Mittelwert und Bänder"), letzterKurs = "Letzter Schlusskurs 62.837 USD vom 17.11.2026",
            legendeFarben = listOf(emptyList(), listOf(0x2F7DE1, 0x9F57E8, 0x0E8A8A)),
        )
        val s = BildExporte.chart(bild, true)
        val linien = s.befehle.filterIsInstance<SeitenLinie>().map { it.farbe }
        for (f in listOf(0x2F7DE1, 0x9F57E8, 0x0E8A8A)) assertTrue("Farbmuster $f fehlt", f in linien)
        // Der Text der Legende steht eingerueckt neben den Mustern
        val t = s.befehle.filterIsInstance<SeitenText>().first { it.text.startsWith("Bollinger") }
        assertTrue(t.x > 20f)
    }

    @Test
    fun heatmapTextHatMindestschriftUndNamenVorKuerzeln() {
        val kacheln = listOf(
            BildExporte.HeatKachel("MU", "Micron Technology, Inc.", 3000.0, 0.1, ""), BildExporte.HeatKachel("KO", "The Coca-Cola Company", 2000.0, -0.2, ""),
            BildExporte.HeatKachel("X", "Winzig AG", 0.001, 1.0, ""), BildExporte.HeatKachel("SMSN", "Samsung Electronics", 1500.0, null, ""),
        )
        val s = BildExporte.heatmap(BildExporte.HeatBild("Heatmap", "Heute", "19.11.2026, 01:16 (UTC)", kacheln, false, 3.0, gesamt = 4), true)
        val texte = s.befehle.filterIsInstance<SeitenText>()
        // Kein Kachelname unter 7,5 Punkt (die Zeile der Prozentwerte ist 85 Prozent davon)
        assertTrue(texte.filter { it.fett && it.text in setOf("Micron Technology", "Coca-Cola Company", "Coca-Cola", "Micron") }.all { it.groesse >= 7.5f })
        assertTrue(texte.any { it.text == "Micron Technology" || it.text == "Micron" || it.text == "MU" })
        // Die Zeitzone steht am Stand
        assertTrue(texte.any { it.text.contains("(UTC)") })
        // Fehlende Daten sind nicht null: eigene Farbe, Legende, Zaehlung nur mit Kurs (3 von 4)
        assertTrue(texte.any { it.text.contains("keine Veränderung bekannt") })
        assertTrue(texte.any { it.text == "3 von 4 mit Kurs" })
    }

    @Test
    fun heatmapZaehltUnveraenderteGesondert() {
        val kacheln = listOf(
            BildExporte.HeatKachel("AAA", "Alpha", 10.0, 1.0, ""), BildExporte.HeatKachel("BBB", "Beta", 10.0, -1.0, ""), BildExporte.HeatKachel("CCC", "Gamma", 10.0, 0.0, ""),
        )
        val t = BildExporte.heatmap(BildExporte.HeatBild("Heatmap", "Heute", "19.11.2026", kacheln, false, 3.0, gesamt = 3), true).befehle.filterIsInstance<SeitenText>().map { it.text }
        assertTrue(t.any { it == "1 unverändert" })
        assertFalse(t.any { it.contains("mit Kurs") })
    }

    @Test
    fun fondsOhneRestKachelNennenAnteileImFonds() {
        val kacheln = listOf(BildExporte.HeatKachel("AAPL", "Apple", 5.0, 1.0, ""), BildExporte.HeatKachel("NVDA", "NVIDIA", 4.0, -1.0, ""))
        val s = BildExporte.heatmap(BildExporte.HeatBild("Heatmap", "Heute", "19.11.2026", kacheln, false, 3.0, anteilAnzeigen = true, bezug = 100.0), true)
        val t = s.befehle.filterIsInstance<SeitenText>().map { it.text }
        // 5 von 100: "5 %", nicht 56 % der gezeichneten Flaeche
        assertTrue(t.toString(), t.any { it == "5,0 %" })
    }

    @Test
    fun nullProzentOhneHandelIstKeinKurs() {
        val jetzt = 1_800_000_000_000L
        // Kein Umsatz oder nur ein Preis (Hoch gleich Tief): Platzhalter, nicht null
        val ohne = app.tryfolio.data.Quote("005930.KS", price = 70000.0, prevClose = 70000.0, marketTime = jetzt - 60_000L, marketState = "REGULAR", volume = 0.0)
        assertEquals(null, app.tryfolio.engine.Runde10a.heatAenderung(ohne, jetzt))
        val einPreis = app.tryfolio.data.Quote("A", price = 10.0, prevClose = 10.0, marketTime = jetzt - 60_000L, volume = 5.0, dayHigh = 10.0, dayLow = 10.0)
        assertEquals(null, app.tryfolio.engine.Runde10a.heatAenderung(einPreis, jetzt))
        // Vor der Eroeffnung ohne Schluss davor
        val pre = app.tryfolio.data.Quote("B", price = 10.0, prevClose = 10.0, marketTime = jetzt - 60_000L, marketState = "PRE", volume = 5.0, dayHigh = 11.0, dayLow = 9.0)
        assertEquals(null, app.tryfolio.engine.Runde10a.heatAenderung(pre, jetzt))
        // Echte Bewegung und echter Handel bleiben
        val echt = app.tryfolio.data.Quote("C", price = 10.23, prevClose = 10.0, marketTime = jetzt - 60_000L, volume = 5.0, dayHigh = 10.3, dayLow = 9.9)
        assertEquals(2.3, app.tryfolio.engine.Runde10a.heatAenderung(echt, jetzt)!!, 1e-6)
    }

    @Test
    fun dax_oeffnetInFrankfurtBeiUsDepot() {
        val h = app.tryfolio.engine.Runde8bLogik.heimatStatus("^GDAXI", "US", java.time.Instant.parse("2026-11-19T22:00:00Z"))
        assertTrue(h != null)
        assertEquals("Europe/Berlin", h!!.zone.id)
    }

    // ---- Rohstoffe: Nachrichten

    @Test
    fun goldNachrichtenNurZumMarkt() {
        val b = WertNachrichten.rohstoffBegriffe("GC=F", "Gold")
        assertFalse(WertNachrichten.rohstoffBezogen("Wird Leon Gold „Winzer des Jahres“? Falstaff nominiert den Gundelsbacher", "", b))
        assertFalse(WertNachrichten.rohstoffBezogen("Cabral Gold: Brazil's Newest Gold Mine Is Pouring Gold", "", b))
        assertTrue(WertNachrichten.rohstoffBezogen("Goldpreis steigt auf Rekordhoch", "", b))
        assertTrue(WertNachrichten.rohstoffBezogen("Gold price jumps as dollar slips", "", b))
        // Englische Meldungen zu einem Rohstoff mit deutschem Namen
        assertTrue(WertNachrichten.rohstoffBezogen("Crude oil falls as stockpiles rise", "", WertNachrichten.rohstoffBegriffe("CL=F", "Rohöl (WTI)")))
    }

    // ---- Organigramm: Funktionsbezeichnungen

    @Test
    fun rollenAufDeutschWoEsEineFesteEntsprechungGibt() {
        assertEquals("Vorstandsvorsitzender", RollenTitel.deutsch("Chief Executive Officer"))
        assertEquals("Finanzvorstand", RollenTitel.deutsch("Chief Financial Officer"))
        assertEquals("Vorsitzender", RollenTitel.deutsch("Chairman"))
        assertEquals("Mitglied des Verwaltungsrats", RollenTitel.deutsch("Director"))
        assertEquals("Vice President, Leiter Rechnungswesen", RollenTitel.deutsch("VP, Chief Accounting Officer"))
        assertEquals("Präsident, Global Affairs, Chefjurist", RollenTitel.deutsch("President, Global Affairs, CLO"))
        assertEquals("Senior Vice President", RollenTitel.deutsch("Senior Vice President"))
        assertEquals("Vorsitzender und Vorstandsvorsitzender", RollenTitel.deutsch("Chairman and CEO"))
        assertEquals("Vorsitzender mit operativer Rolle", RollenTitel.deutsch("Executive Chairman"))
    }

    // ---- Beschreibung ohne fremden Marktwert

    @Test
    fun beschreibungOhneMarktwertSatz() {
        val t = "SAP ist ein Softwarekonzern aus Walldorf. Mit einer Marktkapitalisierung von rund 350 Milliarden Dollar ist SAP das wertvollste Unternehmen Europas. Es beschäftigt 100.000 Menschen."
        val r = BeschreibungMarktwert.ohneMarktwert(t)
        assertFalse(r, r.contains("Marktkapitalisierung"))
        assertTrue(r, r.contains("Walldorf") && r.contains("100.000"))
        assertEquals("Ohne Zahl.", BeschreibungMarktwert.ohneMarktwert("Ohne Zahl."))
    }

    // ---- Praesidialdokumente: Anfragevarianten

    @Test
    fun praesidialAbrufNimmtJeVersuchEineAndereForm() {
        val a = Praesidialdokumente.adresse("2025-11-19", 0)
        val b = Praesidialdokumente.adresse("2025-11-19", 1)
        val c = Praesidialdokumente.adresse("2025-11-19", 2)
        assertEquals(3, setOf(a, b, c).size)
        assertTrue(a.contains("[type][]=PRESDOCU"))
        assertFalse(b.contains("["))
        assertTrue(b.contains("%5Btype%5D"))
        assertFalse(c.contains("presidential_document_type"))
    }


    // ---- Bilder zur Sichtkontrolle (build/test-svg)

    private fun pdf(name: String, seite: ExportSeite) {
        runCatching { java.io.File("build/test-svg").apply { mkdirs() }.resolve("$name.pdf").writeBytes(app.tryfolio.engine.ExportPdf.schreiben(listOf(seite), name)) }
    }

    @Test
    fun bilderZurSichtkontrolleR17() {
        val k = (0 until 60).map { i -> Candle(1_700_000_000_000L + i * 86_400_000L, 60000.0 + i * 50, 61000.0 + i * 60, 59000.0 + i * 40, 60500.0 + (i % 7) * 120 + i * 50, 6.0e10 + i * 1e8) }
        val mitte = k.map { it.close }
        fun lin(abstand: Double) = app.tryfolio.engine.ChartIndikatoren.Linie(mitte.map { it + abstand }, 1)
        val rsi = app.tryfolio.engine.ChartIndikatoren.Ergebnis(
            listOf(app.tryfolio.engine.ChartIndikatoren.Linie(k.indices.map { 50.0 + 45.0 * kotlin.math.sin(it / 6.0) }, 2)), stufen = listOf(30.0, 70.0), min = 0.0, max = 100.0,
        )
        val vol = app.tryfolio.engine.ChartIndikatoren.Ergebnis(listOf(app.tryfolio.engine.ChartIndikatoren.Linie(k.map { it.volume }, app.tryfolio.engine.ChartIndikatoren.FARBE_RICHTUNG, app.tryfolio.engine.ChartIndikatoren.Art.BALKEN)), min = 0.0)
        val bild = BildExporte.ChartBild(
            "Bitcoin", "BTC", "3 Monate · in USD", "19.11.2026, 01:41 (UTC)", "Quelle: Yahoo Finance", k, false,
            listOf(lin(0.0), lin(2500.0), lin(-2500.0)), listOf(BildExporte.ChartFeld("Volumen (Umsatz in EUR)", vol), BildExporte.ChartFeld("RSI", rsi)), emptyList(),
            listOf("17.11.", "03.12.", "19.12."),
            legende = listOf("Kerzen: grün = Schlusskurs über der Eröffnung, rot = darunter", "Bollinger-Bänder: Mittelwert (mittlere Linie) und zwei Bänder im Abstand von zwei Standardabweichungen",
                "Volumen: Balken: Handelsumsatz je Kerze, grün bei steigendem, rot bei fallendem Kurs", "RSI: Stärke der letzten Kursbewegung von 0 bis 100"),
            letzterKurs = "Letzter Schlusskurs 62.837 USD vom 17.11.2026",
            legendeFarben = listOf(emptyList(), listOf(0xB7791F, 0xB7791F, 0xB7791F), listOf(0x1E9E5A, 0xD64545), listOf(0x9F57E8)),
        )
        pdf("chart-btc", BildExporte.chart(bild, true))
        val namen = listOf("Micron Technology" to "MU", "Coca-Cola" to "KO", "Samsung Electronics" to "005930", "Procter & Gamble" to "PG", "General Electric" to "GE", "Texas Instruments" to "TXN", "Visa" to "V", "Sony" to "6758")
        val kacheln = (0 until 120).map { i ->
            val (n, sy) = namen[i % namen.size]
            BildExporte.HeatKachel(sy + (if (i >= namen.size) "$i" else ""), if (i >= namen.size) "$n $i" else n, 2000.0 / (1 + i * 0.7), if (i % 11 == 0) null else ((i * 37) % 90 - 45) / 10.0, "")
        }
        pdf("heatmap-markt", BildExporte.heatmap(BildExporte.HeatBild("Heatmap · Aktienmarkt · die 500 größten Aktien", "Heute", "19.11.2026, 01:07 (UTC)", kacheln, false, 3.0, flaeche = "Fläche: Börsenwert", gesamt = 125), true))
        assertTrue(java.io.File("build/test-svg/chart-btc.pdf").exists())
    }

    // ---- Seite als Ganzes

    @Test
    fun chartSeiteLiefertEineSeite() {
        val s: ExportSeite = BildExporte.chart(BildExporte.ChartBild("A", "A", "3 Monate", "x", "q", kerzen(), true, emptyList(), emptyList(), emptyList()), true)
        assertTrue(s.hoehe > 100f)
    }
}
