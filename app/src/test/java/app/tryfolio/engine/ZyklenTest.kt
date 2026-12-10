package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Rechnung der Zyklen von Hand: Zickzack-Regel, Phasen des Fruehindikators, NBER-Datierung, Dauer, Schnitt, Einordnung.
class ZyklenTest {

    private fun reihe(vararg w: Double) = w.mapIndexed { i, v -> i to v }

    @Test
    fun zickzackAbsolutMitRandUndLaufenderPhase() {
        // 2 3 4 3,5 3 2,5 2 3 4 5, Schwelle 1: Tief bei 0 (Rand), Hoch bei 2 (4), Tief bei 6 (2), danach steigend
        val w = Zyklen.wende(reihe(2.0, 3.0, 4.0, 3.5, 3.0, 2.5, 2.0, 3.0, 4.0, 5.0), 1.0, false)
        assertEquals(listOf(0, 2, 6), w.map { it.monat })
        assertEquals(listOf(false, true, false), w.map { it.hoch })
        assertTrue(w[0].rand)
        assertFalse(w[1].rand)
        val l = Zyklen.laeufeAusWenden(w, "auf", "ab")
        assertEquals(listOf("auf", "ab", "auf"), l.map { it.art })
        assertEquals(listOf(2, 6, null), l.map { it.bis })
        val a = Zyklen.auswerten(l, 9)!!
        // laufend seit Monat 6, jetzt Monat 9: drei Monate. Die erste steigende Phase liegt am Rand und zaehlt nicht.
        assertEquals(3, a.dauer)
        assertEquals(0, a.n)
        assertNull(a.median)
        assertNull(a.mittel)
    }

    @Test
    fun zickzackDauerSchnittUndEinordnung() {
        // 0 1 2 3 4 3 2 1 2 3 4 5 4 3 2 3 4 5 6, Schwelle 1
        // Wendepunkte: Tief 0 (Rand), Hoch 4, Tief 7, Hoch 11, Tief 14. Steigend ab 14, jetzt Monat 18.
        val w = Zyklen.wende(reihe(0.0, 1.0, 2.0, 3.0, 4.0, 3.0, 2.0, 1.0, 2.0, 3.0, 4.0, 5.0, 4.0, 3.0, 2.0, 3.0, 4.0, 5.0, 6.0), 1.0, false)
        assertEquals(listOf(0, 4, 7, 11, 14), w.map { it.monat })
        val a = Zyklen.auswerten(Zyklen.laeufeAusWenden(w, "auf", "ab"), 18)!!
        assertEquals("auf", a.aktuell.art)
        assertEquals(4, a.dauer)
        // abgeschlossene steigende Phasen ohne die am Rand: 7 bis 11 = 4 Monate
        assertEquals(listOf(4), a.dauern)
        assertEquals(4.0, a.median!!, 1e-9)
        assertEquals(4.0, a.mittel!!, 1e-9)
        assertEquals(0, a.kuerzer)
        assertEquals(1, a.gleich)
        assertEquals(1, a.n)
        // Jahr der ersten und letzten gezaehlten Phase: Monat 7 und 11 liegen im Jahr 0
        assertEquals(0, a.von)
        assertEquals(0, a.bis)
    }

    @Test
    fun zickzackRelativ() {
        // 100 110 120 100 90 95 130 mit 25 %: Hoch 120 erst bestaetigt bei 90 (120 >= 112,5), Tief 90 bestaetigt bei 130
        val w = Zyklen.wende(reihe(100.0, 110.0, 120.0, 100.0, 90.0, 95.0, 130.0), 0.25, true)
        assertEquals(listOf(2, 4), w.map { it.monat })
        assertEquals(listOf(true, false), w.map { it.hoch })
        assertFalse(w[0].rand)
    }

    @Test
    fun zickzackGleicheWerteZaehlenImLetztenMonat() {
        // Hoch von 5 haelt drei Monate, dann Fall: der Wendepunkt ist der letzte Monat des Plateaus
        val w = Zyklen.wende(reihe(1.0, 3.0, 5.0, 5.0, 5.0, 3.0, 2.0), 2.0, false)
        assertEquals(listOf(0, 4), w.map { it.monat })
        assertTrue(w[0].rand)
        assertTrue(w[1].hoch)
    }

    @Test
    fun zuWenigPunkteKeineWendepunkte() {
        assertTrue(Zyklen.wende(reihe(1.0), 1.0, false).isEmpty())
        assertTrue(Zyklen.wende(reihe(1.0, 1.5, 1.2), 1.0, false).isEmpty())
    }

    @Test
    fun fruehindikatorPhasenUndLaeufe() {
        // 99 100,5 101 100,8 100,2 99,5 99,7 99,9 100,3 -> Aufschwung, Aufschwung, Abschwaechung x2, Abschwung, Erholung x2, Aufschwung
        val l = Zyklen.laeufeCli(reihe(99.0, 100.5, 101.0, 100.8, 100.2, 99.5, 99.7, 99.9, 100.3))
        assertEquals(listOf("AUFSCHWUNG", "ABSCHWAECHUNG", "ABSCHWUNG", "ERHOLUNG", "AUFSCHWUNG"), l.map { it.art })
        assertEquals(listOf(1, 3, 5, 6, 8), l.map { it.von })
        assertTrue(l.first().rand)
        val a = Zyklen.auswerten(l, 8)!!
        assertEquals(0, a.dauer)
        assertEquals(0, a.n)
        // Weiter: drei Monate danach, Aufschwung seit 8 hat die Dauer 3 gegen keine abgeschlossene gleiche Phase
        assertEquals(3, Zyklen.auswerten(l, 11)!!.dauer)
    }

    @Test
    fun nberDauernNachDemZweitenWeltkrieg() {
        val l = Zyklen.laeufeNber(Weisheiten.NBER)
        val a = Zyklen.auswerten(l, Zyklen.monat(2026, 12))!!
        assertEquals(Zyklen.EXPANSION, a.aktuell.art)
        // Tief im April 2020, jetzt Dezember 2026: 80 Monate
        assertEquals(80, a.dauer)
        // Expansionen vom Tief zum naechsten Hoch, von Hand: 37 45 39 24 106 36 58 12 92 120 73 128
        assertEquals(listOf(37, 45, 39, 24, 106, 36, 58, 12, 92, 120, 73, 128), a.dauern)
        assertEquals(12, a.n)
        // Summe 770, Mittel 64,17; sortiert 12 24 36 37 39 45 58 73 92 106 120 128, Median (45 + 58) / 2
        assertEquals(770.0 / 12.0, a.mittel!!, 1e-9)
        assertEquals(51.5, a.median!!, 1e-9)
        // kuerzer als 80: 12 24 36 37 39 45 58 73 = 8
        assertEquals(8, a.kuerzer)
        assertEquals(0, a.gleich)
        // Zeitraum der gezaehlten Expansionen: Beginn 1945, letztes Ende 2020
        assertEquals(1945, a.von)
        assertEquals(2020, a.bis)
    }

    @Test
    fun nberRezessionenDauern() {
        val l = Zyklen.laeufeNber(Weisheiten.NBER)
        val fertig = l.filter { it.art == Zyklen.REZESSION && it.bis != null }.map { it.bis!! - it.von }
        // 11 10 8 10 11 16 6 16 8 8 18 2 (Hoch bis Tief, ab 1948)
        assertEquals(listOf(11, 10, 8, 10, 11, 16, 6, 16, 8, 8, 18, 2), fertig)
    }

    @Test
    fun nberLaufendeRezessionAusDerDatei() {
        // Eine Rezession, die in der Datei bis zum letzten Monat reicht, laeuft noch (nur das Hoch zaehlt). Die Datei nennt
        // Rezessionsmonate ab dem Monat nach dem Hoch: Monate 03/2027 bis 08/2027 gehoeren zu einem Hoch im 02/2027.
        val datei = RezessionNyFed.Reihe(
            von = RezessionNyFed.monat(1959, 1), p = listOf(1.0), nber = listOf(RezessionNyFed.monat(2027, 3) to RezessionNyFed.monat(2027, 8)),
            bisNber = RezessionNyFed.monat(2027, 8), stand = RezessionNyFed.monat(2027, 8),
        )
        val liste = ZyklenKatalog.nberListe(Weisheiten.NBER, datei)
        assertEquals(Weisheiten.NBER.size + 1, liste.size)
        assertEquals(2, liste.last().size)
        val a = Zyklen.auswerten(Zyklen.laeufeNber(liste), Zyklen.monat(2027, 8))!!
        assertEquals(Zyklen.REZESSION, a.aktuell.art)
        assertEquals(6, a.dauer)
        // Die Expansion davor lief vom Tief 04/2020 bis zum Hoch 02/2027: 82 Monate
        val e = Zyklen.laeufeNber(liste).first { it.art == Zyklen.EXPANSION && it.von == Zyklen.monat(2020, 4) }
        assertEquals(82, e.bis!! - e.von)
    }

    @Test
    fun nberDateiMitBekannterRezessionFuegtNichtsHinzu() {
        // Die Datei kennt die Monate 03/2020 bis 04/2020 (Hoch 02/2020, Tief 04/2020): schon in der Liste
        val datei = RezessionNyFed.Reihe(
            von = RezessionNyFed.monat(1959, 1), p = listOf(1.0), nber = listOf(RezessionNyFed.monat(2020, 3) to RezessionNyFed.monat(2020, 4)),
            bisNber = RezessionNyFed.monat(2026, 8), stand = RezessionNyFed.monat(2026, 8),
        )
        assertEquals(Weisheiten.NBER.size, ZyklenKatalog.nberListe(Weisheiten.NBER, datei).size)
    }

    @Test
    fun medianGeradeUndUngerade() {
        assertNull(Zyklen.median(emptyList()))
        assertEquals(5.0, Zyklen.median(listOf(5))!!, 1e-9)
        assertEquals(3.0, Zyklen.median(listOf(1, 3, 9))!!, 1e-9)
        assertEquals(4.0, Zyklen.median(listOf(9, 1, 3, 5))!!, 1e-9)
    }

    @Test
    fun aenderungenUndJahresrate() {
        val r = (0..24).map { it to 100.0 + it }
        assertEquals(6.0, Zyklen.aenderung(r, 6)!!, 1e-9)
        assertEquals((124.0 / 118.0 - 1.0) * 100.0, Zyklen.aenderungProzent(r, 6)!!, 1e-9)
        // Jahresrate am Monat 24: 124 gegen 112
        assertEquals((124.0 / 112.0 - 1.0) * 100.0, Zyklen.jahresrate(r, 24)!!, 1e-9)
        assertNull(Zyklen.jahresrate(r, 5))
        val y = Zyklen.jahresreihe(r)
        assertEquals(13, y.size)
        assertEquals(12 to (112.0 / 100.0 - 1.0) * 100.0, y.first())
        assertNull(Zyklen.aenderung(emptyList(), 3))
    }

    @Test
    fun monatlichNimmtDenLetztenWertDesMonats() {
        val tag = java.time.LocalDate.of(2026, 3, 1).toEpochDay()
        val r = Zyklen.monatlich(listOf(tag to 1.0, tag + 10 to 2.0, tag + 40 to 3.0))
        assertEquals(listOf(Zyklen.monat(2026, 3) to 2.0, Zyklen.monat(2026, 4) to 3.0), r)
    }

    @Test
    fun betroffenZuerstEigeneDannBeispiele() {
        val k = listOf(
            Zyklen.Wert("NVDA", "NVIDIA", "US", "HALBLEITER"), Zyklen.Wert("MU", "Micron", "US", "HALBLEITER"),
            Zyklen.Wert("AMD", "AMD", "US", "HALBLEITER"), Zyklen.Wert("SAP.DE", "SAP", "DE", "SOFTWARE"),
            Zyklen.Wert("INTC", "Intel", "US", "HALBLEITER"),
        )
        val b = Zyklen.betroffen(k, setOf("MU", "SAP.DE"), setOf("HALBLEITER"), listOf("NVDA", "MU", "AMD", "XXXX"))
        assertEquals(listOf("MU"), b.eigene.map { it.symbol })
        // Beispiele in der Reihenfolge der Liste, ohne eigene und ohne Werte, die der Katalog nicht kennt
        assertEquals(listOf("NVDA", "AMD"), b.beispiele.map { it.symbol })
        // Ohne Beispielliste alle Werte der Branche
        val c = Zyklen.betroffen(k, emptySet(), setOf("HALBLEITER"), emptyList(), max = 2)
        assertEquals(listOf("NVDA", "MU"), c.beispiele.map { it.symbol })
        // Land
        val d = Zyklen.betroffen(k, emptySet(), setOf("SOFTWARE", "HALBLEITER"), emptyList(), land = "DE")
        assertEquals(listOf("SAP.DE"), d.beispiele.map { it.symbol })
    }

    @Test
    fun anzeichenNachRegelUndPhase() {
        val d = ZyklenKatalog.def("zins")!!
        // Kerninflation: Jahresrate heute (Monat 30 gegen 18) 3 %, vor sechs Monaten (24 gegen 12) 4 %: Aenderung -1 unter 0,
        // in der Phase der Erhoehung ein Zeichen fuer Wechsel
        val a = d.anzeichen.first { it.id == "kerninflation" }
        val an = ZyklenKatalog.anzeichen(a, ZyklenKatalog.Daten(mapOf("PCEPILFE" to listOf(12 to 100.0, 18 to 100.0, 24 to 104.0, 30 to 103.0)), emptyMap()), steigend = true)
        assertEquals(3.0, an.wert!!, 1e-6)
        assertEquals(true, an.deutet)
        // Gleiche Rate wie vor sechs Monaten: Aenderung 0, weder unter noch ueber null
        val gleich = ZyklenKatalog.anzeichen(a, ZyklenKatalog.Daten(mapOf("PCEPILFE" to listOf(12 to 100.0, 18 to 100.0, 24 to 104.0, 30 to 104.0)), emptyMap()), steigend = true)
        assertEquals(false, gleich.deutet)
        // In der Phase der Senkung deutet nur eine steigende Rate auf Wechsel
        assertEquals(false, ZyklenKatalog.anzeichen(a, ZyklenKatalog.Daten(mapOf("PCEPILFE" to listOf(12 to 100.0, 18 to 100.0, 24 to 104.0, 30 to 103.0)), emptyMap()), steigend = false).deutet)
        // Zinskurve unter null in der steigenden Phase
        val z = d.anzeichen.first { it.id == "zinskurve" }
        assertEquals(true, ZyklenKatalog.anzeichen(z, ZyklenKatalog.Daten(emptyMap(), mapOf("ZINSKURVE" to -0.2)), true).deutet)
        assertEquals(false, ZyklenKatalog.anzeichen(z, ZyklenKatalog.Daten(emptyMap(), mapOf("ZINSKURVE" to 0.4)), true).deutet)
        // In der fallenden Phase gibt es fuer die Zinskurve keine Regel
        assertNull(ZyklenKatalog.anzeichen(z, ZyklenKatalog.Daten(emptyMap(), mapOf("ZINSKURVE" to -0.2)), false).deutet)
        // Ohne Daten kein Wert
        assertNull(ZyklenKatalog.anzeichen(a, ZyklenKatalog.Daten(emptyMap(), emptyMap()), true).wert)
        // Sahm genau 0,5 trifft die Regel
        val s = d.anzeichen.first { it.id == "sahm" }
        assertEquals(true, ZyklenKatalog.anzeichen(s, ZyklenKatalog.Daten(emptyMap(), mapOf("SAHM" to 0.5)), true).deutet)
        assertEquals(false, ZyklenKatalog.anzeichen(s, ZyklenKatalog.Daten(emptyMap(), mapOf("SAHM" to 0.4)), true).deutet)
    }

    @Test
    fun anzeichenFruehindikator() {
        // 100,0 100,2 100,4 100,3: Abstand 0,3 unter 0,5, Monatsaenderung -0,1, drei Monate +0,3: Richtung widerspricht
        val a = ZyklenKatalog.anzeichenCli(reihe(100.0, 100.2, 100.4, 100.3))
        assertEquals(3, a.size)
        assertEquals(0.3, a[0].wert!!, 1e-9)
        assertEquals(true, a[0].deutet)
        assertEquals(-0.1, a[1].wert!!, 1e-9)
        assertEquals(false, a[1].deutet)
        assertEquals(0.3, a[2].wert!!, 1e-9)
        assertEquals(true, a[2].deutet)
    }

    @Test
    fun zyklusFuerEineAktie() {
        assertEquals("ruestung", ZyklenKatalog.zyklusFuer("RHM.DE", "LUFTFAHRT", "Aerospace & Defense").id)
        assertEquals("halbleiter", ZyklenKatalog.zyklusFuer("NVDA", "HALBLEITER", "Semiconductors").id)
        assertEquals("rohstoffe", ZyklenKatalog.zyklusFuer("XOM", "OEL_GAS", "Oil & Gas Integrated").id)
        assertEquals("halbleiter", ZyklenKatalog.zyklusFuer("XYZ", null, "Semiconductor Equipment & Materials").id)
        assertEquals("konjunktur", ZyklenKatalog.zyklusFuer("XYZ", null, "Airlines").id)
    }

    @Test
    fun katalogIstStimmig() {
        val ids = ZyklenKatalog.ALLE.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        for (d in ZyklenKatalog.ALLE) {
            // Jeder genannte Zyklus hat Ereignisse, die es gibt
            for (e in d.ereignisse) assertNotNull("${d.id}: $e", ZyklenEreignisse.ereignis(e))
            // Beispiele ohne Doppel
            assertEquals(d.beispiele.size, d.beispiele.toSet().size)
        }
        // Ereignisse: eindeutige Kennungen, gueltige Daten
        val ev = ZyklenEreignisse.ALLE
        assertEquals(ev.size, ev.map { it.id }.toSet().size)
        for (e in ev) java.time.LocalDate.of(e.jahr, e.monat, e.tag)
        // Das juengste zuerst
        val fuer = ZyklenEreignisse.fuer(listOf("lehman", "ukraine", "volcker"))
        assertEquals(listOf("ukraine", "lehman", "volcker"), fuer.map { it.id })
    }

    @Test
    fun phaseZumEreignis() {
        val l = listOf(Zyklen.Lauf("a", 10, 20, rand = true), Zyklen.Lauf("b", 20, 30), Zyklen.Lauf("a", 30, null))
        assertNull(ZyklenEreignisse.phaseZu(l, 5))
        assertEquals("a", ZyklenEreignisse.phaseZu(l, 10)!!.art)
        assertEquals("b", ZyklenEreignisse.phaseZu(l, 20)!!.art)
        assertEquals("b", ZyklenEreignisse.phaseZu(l, 29)!!.art)
        assertEquals("a", ZyklenEreignisse.phaseZu(l, 30)!!.art)
        assertEquals("a", ZyklenEreignisse.phaseZu(l, 99)!!.art)
    }

    @Test
    fun jahreswerteMitSchwelle() {
        // Jahreswerte: 2,0 1,8 2,2 2,5 mit Schwelle 0,3: Tief 1,8 (Jahr 2021), bestaetigt bei 2,2
        val r = listOf(Zyklen.monat(2020, 1) to 2.0, Zyklen.monat(2021, 1) to 1.8, Zyklen.monat(2022, 1) to 2.2, Zyklen.monat(2023, 1) to 2.5)
        val w = Zyklen.wende(r, 0.3, false)
        assertEquals(1, w.size)
        assertEquals(Zyklen.monat(2021, 1), w[0].monat)
    }
}
