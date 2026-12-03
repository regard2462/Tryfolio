package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Backup
import app.tryfolio.data.Settings
import app.tryfolio.data.Watchliste
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Watchlist mit optionalen Gewichten (Prozent je Symbol), Import aus Portfolios, Betrag je Wert in der Analyse.
class Fassung082WatchlistGewichtTest {

    @Test fun positionenWerdenAufHundertNormiertUndOhneKuerzelFallenWeg() {
        val l = Watchlisten.ausPositionen(listOf("AAPL" to 50.0, null to 30.0, "" to 10.0, "MSFT" to 30.0, "NVDA" to 20.0, "XYZ" to 0.0, "NAN" to Double.NaN))
        assertEquals(listOf("AAPL", "MSFT", "NVDA"), l.map { it.first })
        assertEquals(100.0, l.sumOf { it.second }, 1e-9)
        assertEquals(50.0, l[0].second, 1e-9)
        assertEquals(30.0, l[1].second, 1e-9)
        assertEquals(20.0, l[2].second, 1e-9)
    }

    @Test fun rangUndGrenzeUndDoppelteSymbole() {
        val l = Watchlisten.ausPositionen(listOf<Pair<String?, Double>>("A" to 1.0, "B" to 5.0, "A" to 2.0, "C" to 3.0), hoechstens = 2)
        // A zaehlt 3, B 5, C 3: B und A (Reihenfolge der ersten Nennung bei Gleichstand) bleiben
        assertEquals(listOf("B", "A"), l.map { it.first })
        assertEquals(100.0, l.sumOf { it.second }, 1e-9)
        assertEquals(5.0 / 8.0 * 100, l[0].second, 1e-9)
        assertTrue(Watchlisten.ausPositionen(listOf(null to 3.0, "X" to -1.0)).isEmpty())
    }

    @Test fun normiereNimmtNurSymboleDerListe() {
        val n = Watchlisten.normiere(listOf("A", "B"), mapOf("A" to 30.0, "B" to 10.0, "Z" to 60.0))
        assertEquals(setOf("A", "B"), n.keys)
        assertEquals(75.0, n.getValue("A"), 1e-9)
        assertEquals(25.0, n.getValue("B"), 1e-9)
        assertTrue(Watchlisten.normiere(listOf("A"), emptyMap()).isEmpty())
        assertTrue(Watchlisten.normiere(listOf("A"), mapOf("A" to 0.0)).isEmpty())
    }

    @Test fun betraegeNachGewichtMitGesamtsummeNMalTausend() {
        val b = Watchlisten.betraege(listOf("A", "B", "C", "D"), mapOf("A" to 40.0, "B" to 30.0, "C" to 20.0, "D" to 10.0))
        assertEquals(4000.0, b.values.sum(), 1e-6)
        assertEquals(1600.0, b.getValue("A"), 1e-6)
        assertEquals(400.0, b.getValue("D"), 1e-6)
    }

    @Test fun betraegeOhneGewichteGleich() {
        val b = Watchlisten.betraege(listOf("A", "B", "B", "C"), emptyMap())
        assertEquals(mapOf("A" to 1000.0, "B" to 1000.0, "C" to 1000.0), b)
        assertTrue(Watchlisten.betraege(emptyList(), mapOf("A" to 1.0)).isEmpty())
    }

    @Test fun spaeterDazugekommenerWertZaehltMitDemMittel() {
        // A 60, B 40, C ohne Gewicht: C bekommt das Mittel 50, Summe 150
        val a = Watchlisten.anteile(listOf("A", "B", "C"), mapOf("A" to 60.0, "B" to 40.0))
        assertEquals(1.0, a.values.sum(), 1e-9)
        assertEquals(60.0 / 150.0, a.getValue("A"), 1e-9)
        assertEquals(50.0 / 150.0, a.getValue("C"), 1e-9)
    }

    @Test fun entfernterWertLaesstDieRestlichenNeuNormieren() {
        val a = Watchlisten.anteile(listOf("A", "B"), mapOf("A" to 50.0, "B" to 25.0, "GELOESCHT" to 25.0))
        assertEquals(2.0 / 3.0, a.getValue("A"), 1e-9)
        assertEquals(1.0 / 3.0, a.getValue("B"), 1e-9)
    }

    @Test fun gewichteLiegenJeListeUndUeberlebenLoeschenUndVereinigen() {
        var a = Account(ersteListe = listOf("X", "Y"))
        a = Watchlisten.setzeGewichte(a, 0, mapOf("X" to 70.0, "Y" to 30.0))
        a = Watchlisten.neu(a, "Fonds")
        a = Watchlisten.setze(a, 1, listOf("A", "B"))
        a = Watchlisten.setzeGewichte(a, 1, mapOf("A" to 60.0, "B" to 40.0))
        assertEquals(mapOf("X" to 70.0, "Y" to 30.0), a.watchlisten[0].gewichte)
        assertEquals(mapOf("A" to 60.0, "B" to 40.0), a.watchlisten[1].gewichte)
        // Erste Liste loeschen: die zweite rueckt samt Gewichten an ihren Platz
        val g = Watchlisten.loeschen(a, 0)
        assertEquals(listOf("A", "B"), g.ersteListe)
        assertEquals(mapOf("A" to 60.0, "B" to 40.0), g.ersteListeGewichte)
        // Vereinigen: vorhandene Gewichte bleiben, neue kommen dazu
        val v = Watchlisten.vereinigen(a, Account(ersteListe = listOf("X", "Z"), ersteListeGewichte = mapOf("X" to 1.0, "Z" to 9.0)))
        assertEquals(70.0, v.ersteListeGewichte.getValue("X"), 0.0)
        assertEquals(9.0, v.ersteListeGewichte.getValue("Z"), 0.0)
    }

    @Test fun alteSerialisierungOhneGewichteLaedt() {
        // Stand aus 0.81: Listen ohne Gewichte
        val json = """{"app":"troetenrepublik","format":2,"account":{"cash":10.0,"watchlist":["SAP.DE","AAPL"],"weitereListen":[{"name":"Tech","symbole":["NVDA"]}]}}"""
        val a = (Backup.parse(json) as Backup.Outcome.Ok).payload.account
        assertEquals(listOf("SAP.DE", "AAPL"), a.watchlisten[0].symbole)
        assertTrue(a.watchlisten[0].gewichte.isEmpty())
        assertEquals(Watchliste("Tech", listOf("NVDA")), a.watchlisten[1])
        assertTrue(a.ersteListeGewichte.isEmpty())
    }

    @Test fun gewichteSurvivenSicherungUndWiederherstellung() {
        var a = Account(ersteListe = listOf("X", "Y"), ersteListeGewichte = mapOf("X" to 70.0, "Y" to 30.0))
        a = Watchlisten.neu(a, "Fonds")
        a = Watchlisten.setze(a, 1, listOf("A"))
        a = Watchlisten.setzeGewichte(a, 1, mapOf("A" to 100.0))
        val b = (Backup.parse(Backup.export(a, Settings())) as Backup.Outcome.Ok).payload.account
        assertEquals(a.watchlisten, b.watchlisten)
        assertEquals(mapOf("X" to 70.0, "Y" to 30.0), b.watchlisten[0].gewichte)
        assertEquals(mapOf("A" to 100.0), b.watchlisten[1].gewichte)
    }
}
