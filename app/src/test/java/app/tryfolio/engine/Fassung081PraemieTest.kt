package app.tryfolio.engine

import app.tryfolio.engine.Optionsanalyse.Kontrakt
import app.tryfolio.i18n.Praemie081Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Praemie nach Seite: Einteilung am Brief, am Geld, in der Mitte und ohne Spanne, Summen, Mindestmenge, Stand, Texte.
class Fassung081PraemieTest {

    private val jetzt = 1_000_000L
    private val tag = 86_400L

    // Geld 1,00, Brief 1,10; letzter Kurs nach Wahl
    private fun k(
        call: Boolean, letzter: Double, umsatz: Long, geld: Double = 1.0, brief: Double = 1.1,
        handel: Long = jetzt - 3_600, verfall: Long = jetzt + 10 * tag,
    ) = Kontrakt(call, 100.0, verfall, letzter, geld, brief, umsatz, 50, 0.4, handel)

    @Test fun amBriefIstGekauft() {
        val e = PraemieNachSeite.berechnen(listOf(k(true, 1.1, 200), k(false, 1.1, 100)), jetzt)
        assertEquals(200 * 1.1 * 100, e.callsGekauft, 1e-6)
        assertEquals(100 * 1.1 * 100, e.putsGekauft, 1e-6)
        assertEquals(0.0, e.callsVerkauft + e.putsVerkauft + e.unklar, 1e-9)
    }

    @Test fun amGeldIstVerkauft() {
        val e = PraemieNachSeite.berechnen(listOf(k(true, 1.0, 200), k(false, 1.0, 100)), jetzt)
        assertEquals(200 * 1.0 * 100, e.callsVerkauft, 1e-6)
        assertEquals(100 * 1.0 * 100, e.putsVerkauft, 1e-6)
        assertEquals(0.0, e.callsGekauft + e.putsGekauft + e.unklar, 1e-9)
    }

    @Test fun inDerMitteIstUnklar() {
        val e = PraemieNachSeite.berechnen(listOf(k(true, 1.05, 300)), jetzt)
        assertEquals(300 * 1.05 * 100, e.unklar, 1e-6)
        assertEquals(0.0, e.einordenbar, 1e-9)
        assertEquals(0.0, e.anteilEinordenbar!!, 1e-9)
    }

    @Test fun ohneGeldUndBriefIstUnklar() {
        val e = PraemieNachSeite.berechnen(listOf(k(true, 2.0, 100, geld = 0.0, brief = 0.0), k(false, 2.0, 100, geld = 1.0, brief = 0.0)), jetzt)
        assertEquals(2 * 100 * 2.0 * 100, e.unklar, 1e-6)
        assertEquals(0.0, e.einordenbar, 1e-9)
    }

    @Test fun ohneLetztenKursKeinePraemie() {
        val e = PraemieNachSeite.berechnen(listOf(k(true, 0.0, 500), k(true, 1.1, 100)), jetzt)
        assertEquals(1, e.kontrakte)
        assertEquals(100L, e.umsatz)
        assertEquals(100 * 1.1 * 100, e.gesamt, 1e-6)
    }

    @Test fun summenAnteilUndKeinNetto() {
        val liste = listOf(
            k(true, 1.1, 100), k(true, 1.1, 50), k(false, 1.1, 40),
            k(true, 1.0, 30), k(false, 1.0, 20), k(false, 1.05, 10),
        )
        val e = PraemieNachSeite.berechnen(liste, jetzt)
        assertEquals(150 * 1.1 * 100, e.callsGekauft, 1e-6)
        assertEquals(40 * 1.1 * 100, e.putsGekauft, 1e-6)
        assertEquals(30 * 1.0 * 100, e.callsVerkauft, 1e-6)
        assertEquals(20 * 1.0 * 100, e.putsVerkauft, 1e-6)
        assertEquals(10 * 1.05 * 100, e.unklar, 1e-6)
        assertEquals(6, e.kontrakte)
        assertEquals(250L, e.umsatz)
        val einordenbar = 150 * 1.1 * 100 + 40 * 1.1 * 100 + 30 * 100.0 + 20 * 100.0
        assertEquals(einordenbar, e.einordenbar, 1e-6)
        assertEquals(einordenbar / (einordenbar + 10 * 1.05 * 100), e.anteilEinordenbar!!, 1e-9)
        // Anteil der Calls nur an den gekauften Posten, Verkaeufe zaehlen nicht mit
        assertEquals(150.0 / 190.0, e.anteilCalls!!, 1e-9)
    }

    @Test fun nichtsGekauftGibtKeinenAnteil() {
        val e = PraemieNachSeite.berechnen(listOf(k(true, 1.0, 100)), jetzt)
        assertNull(e.anteilCalls)
        assertNotNull(e.anteilEinordenbar)
    }

    @Test fun leereKetteOhnePraemie() {
        val e = PraemieNachSeite.berechnen(emptyList(), jetzt)
        assertEquals(0.0, e.gesamt, 1e-9)
        assertNull(e.anteilEinordenbar)
        assertFalse(e.genug)
    }

    @Test fun mindestmengeKontrakteUndPraemie() {
        // 99 Kontrakte zu 1,10 Dollar: Praemie 10.890, aber unter MIN_UMSATZ
        assertFalse(PraemieNachSeite.berechnen(listOf(k(true, 1.1, 99)), jetzt).genug)
        // 100 Kontrakte zu 0,05 Dollar: Menge reicht, Praemie nur 500
        val billig = PraemieNachSeite.berechnen(listOf(k(true, 0.05, 100, geld = 0.04, brief = 0.05)), jetzt)
        assertEquals(500.0, billig.gesamt, 1e-6)
        assertFalse(billig.genug)
        // 100 Kontrakte zu 1,10 Dollar: beides erfuellt
        assertTrue(PraemieNachSeite.berechnen(listOf(k(true, 1.1, 100)), jetzt).genug)
        // Grenzwerte der Funktion
        assertTrue(PraemieNachSeite.genugHandel(Optionsanalyse.MIN_UMSATZ, PraemieNachSeite.MIN_PRAEMIE))
        assertFalse(PraemieNachSeite.genugHandel(Optionsanalyse.MIN_UMSATZ - 1, PraemieNachSeite.MIN_PRAEMIE))
        assertFalse(PraemieNachSeite.genugHandel(Optionsanalyse.MIN_UMSATZ, PraemieNachSeite.MIN_PRAEMIE - 1))
    }

    @Test fun standIstDerJuengsteHandelUndAeltereTageZaehlenNicht() {
        val neu = jetzt - 600
        val e = PraemieNachSeite.berechnen(
            listOf(
                k(true, 1.1, 100, handel = neu),
                k(true, 1.1, 100, handel = neu - 2 * tag),
                k(false, 1.1, 100, handel = neu - 3_600),
            ),
            jetzt,
        )
        assertEquals(neu * 1000L, e.stand)
        assertEquals(2, e.kontrakte)
        assertEquals(200L, e.umsatz)
    }

    @Test fun verfalleneKontrakteZaehlenNicht() {
        val e = PraemieNachSeite.berechnen(listOf(k(true, 1.1, 100, verfall = jetzt - 2 * tag), k(false, 1.1, 100)), jetzt)
        assertEquals(0.0, e.callsGekauft, 1e-9)
        assertEquals(100 * 1.1 * 100, e.putsGekauft, 1e-6)
    }

    @Test fun ohneZeitpunktZaehlenAlle() {
        val e = PraemieNachSeite.berechnen(listOf(k(true, 1.1, 100, handel = 0), k(false, 1.1, 100, handel = 0)), jetzt)
        assertEquals(0L, e.stand)
        assertEquals(2, e.kontrakte)
    }

    @Test fun dieselbeAuswahlWieDerPutCallUmsatz() {
        val liste = listOf(k(true, 1.1, 100), k(false, 1.0, 80, handel = jetzt - 5 * tag), k(false, 1.05, 40))
        val u = Optionsanalyse.umsatz(liste, jetzt)
        val e = PraemieNachSeite.berechnen(liste, jetzt)
        assertEquals(u.gesamt, e.umsatz)
        assertEquals(u.tag, e.stand)
    }

    @Test fun signaleZaehlenNurGekaufteKontrakte() {
        fun a(call: Boolean, seite: Optionsanalyse.Seite, p: Double) = Optionsanalyse.Auffaellig(k(call, 1.1, 1_000), p, 5.0, seite, 3.0)
        val e = Optionsanalyse.Ergebnis(
            null, null, null, null, null, null, null,
            listOf(
                a(true, Optionsanalyse.Seite.KAUF, 100_000.0), a(false, Optionsanalyse.Seite.KAUF, 60_000.0),
                a(true, Optionsanalyse.Seite.VERKAUF, 500_000.0), a(false, Optionsanalyse.Seite.UNKLAR, 70_000.0),
            ),
        )
        assertEquals(Signale.Optionen(2, 1, 1, 160_000.0), Signale.optionen(e))
        assertNull(Signale.optionen(e.copy(auffaellig = e.auffaellig.filter { it.seite != Optionsanalyse.Seite.KAUF })))
    }

    @Test fun textschluesselGleichUndOhneGedankenstriche() {
        assertEquals(Praemie081Texte.schluessel(true), Praemie081Texte.schluessel(false))
        assertTrue(Praemie081Texte.schluessel(true).isNotEmpty())
        listOf(true, false).forEach { de ->
            Praemie081Texte.schluessel(de).forEach { key ->
                val t = Praemie081Texte.text(de, key, "x")
                assertTrue("$key leer", t.isNotBlank())
                assertFalse("$key mit Gedankenstrich", t.contains('—') || t.contains('–'))
            }
        }
        assertEquals("Gekauft oder verkauft: Geld in Optionen", Praemie081Texte.text(true, "titel"))
    }
}
