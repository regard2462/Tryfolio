package app.tryfolio.engine

import app.tryfolio.i18n.FinderScoreTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Weitere Scores im Aktienfinder: Warnzeichen mit Abzug, Sortierwerte, Filter und die Suche nach einer einzelnen Aktie.
class FinderScoresTest {

    private fun daten(
        symbol: String, kgv: Double = 15.0, fScore: Double? = 7.0, zone: Qualitaet.Zone? = Qualitaet.Zone.SICHER,
        beneish: Double? = -3.0, branche: String = "COMPUTER", sektor: String = "", industrie: String = "", altmanZ: Double? = 4.0,
    ) = Aktienfinder.Daten(
        symbol = symbol, name = symbol, branche = branche, kgv = kgv, kgvErwartet = kgv, kbv = 3.0, note = 2.0,
        fScore = fScore, zone = zone, sektor = sektor, industrie = industrie,
        scores = FinderScores.Scores(altmanZ = altmanZ, beneish = beneish),
    )

    @Test
    fun beneishUeberDerSchwelleZiehtAbUndDieSchwelleSelbstNicht() {
        val auf = Aktienfinder.bewerten(listOf(daten("A", beneish = Beneish.SCHWELLE + 0.01))).single()
        assertEquals(listOf(FinderScores.Warnung.BENEISH), auf.warnungen)
        assertEquals(15.0, auf.abzug, 1e-9)
        assertEquals(auf.roh - 15.0, auf.gesamt, 1e-9)
        val genau = Aktienfinder.bewerten(listOf(daten("B", beneish = Beneish.SCHWELLE))).single()
        assertTrue(genau.warnungen.isEmpty())
        assertEquals(0.0, genau.abzug, 1e-9)
    }

    @Test
    fun altmanKriseUndPiotroskiSchwellen() {
        val krise = Aktienfinder.bewerten(listOf(daten("A", zone = Qualitaet.Zone.GEFAEHRDET))).single()
        assertEquals(listOf(FinderScores.Warnung.ALTMAN), krise.warnungen)
        val drei = Aktienfinder.bewerten(listOf(daten("B", fScore = 3.0))).single()
        assertEquals(listOf(FinderScores.Warnung.PIOTROSKI), drei.warnungen)
        assertEquals(10.0, drei.abzug, 1e-9)
        val vier = Aktienfinder.bewerten(listOf(daten("C", fScore = 4.0))).single()
        assertTrue(vier.warnungen.isEmpty())
    }

    @Test
    fun abzugIstAufDreissigBegrenzt() {
        val alle = Aktienfinder.bewerten(listOf(daten("A", fScore = 1.0, zone = Qualitaet.Zone.GEFAEHRDET, beneish = 0.0))).single()
        assertEquals(3, alle.warnungen.size)
        assertEquals(FinderScores.ABZUG_MAX, alle.abzug, 1e-9)
        assertEquals(alle.roh - 30.0, alle.gesamt, 1e-9)
    }

    @Test
    fun gewarnterWertMitHoechsterRohpunktzahlStehtNichtMehrOben() {
        // Gleiche Bilanzzahlen, Y ist billiger und hat die hoehere Rohpunktzahl, aber Beneish warnt
        val x = daten("X", kgv = 15.0, beneish = -3.0)
        val y = daten("Y", kgv = 12.0, beneish = 0.5)
        // Branchenmedian braucht mindestens fuenf Werte
        val fueller = (1..5).map { daten("F$it", kgv = 15.0) }
        val erg = Aktienfinder.bewerten(listOf(x, y) + fueller)
        val ex = erg.first { it.symbol == "X" }
        val ey = erg.first { it.symbol == "Y" }
        assertTrue("Y hat die hoehere Rohpunktzahl", ey.roh > ex.roh)
        val reihe = Aktienfinder.auswahl(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Gesamt).map { it.symbol }
        assertTrue("X vor Y", reihe.indexOf("X") < reihe.indexOf("Y"))
        assertTrue("Y steht nicht an der Spitze", reihe.first() != "Y")
    }

    @Test
    fun ohneBrancheOderBeiFinanzwertenKeinWarnzeichen() {
        assertTrue(Aktienfinder.bewerten(listOf(daten("A", branche = "", beneish = 1.0, zone = Qualitaet.Zone.GEFAEHRDET, fScore = 0.0))).single().warnungen.isEmpty())
        assertTrue(Aktienfinder.bewerten(listOf(daten("B", branche = "BANKEN", beneish = 1.0, zone = Qualitaet.Zone.GEFAEHRDET, fScore = 0.0))).single().warnungen.isEmpty())
        // Branche unbekannt, aber der Sektor der Quelle sagt Finanzwert
        assertTrue(Aktienfinder.bewerten(listOf(daten("C", branche = "", sektor = "Financial Services", industrie = "Banks - Regional", beneish = 1.0))).single().warnungen.isEmpty())
        // Branche unbekannt, Sektor bekannt und kein Finanzwert: Warnzeichen gelten
        assertEquals(1, Aktienfinder.bewerten(listOf(daten("D", branche = "", sektor = "Technology", industrie = "Software", beneish = 1.0))).single().warnungen.size)
    }

    @Test
    fun filterBlendetWarnzeichenAus() {
        val erg = Aktienfinder.bewerten(listOf(daten("A"), daten("B", beneish = 1.0), daten("C", zone = Qualitaet.Zone.GEFAEHRDET)))
        val alle = Aktienfinder.auswahl(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Gesamt).map { it.symbol }
        assertEquals(setOf("A", "B", "C"), alle.toSet())
        val ohne = Aktienfinder.auswahl(erg, Aktienfinder.Filter(ohneWarnung = true), Aktienfinder.Sortierung.Gesamt).map { it.symbol }
        assertEquals(listOf("A"), ohne)
    }

    @Test
    fun sortierungNachScoresMitFehlendenAmEnde() {
        val erg = Aktienfinder.bewerten(listOf(
            daten("NIEDRIG", beneish = -3.5), daten("HOCH", beneish = -1.0), daten("FEHLT", beneish = null),
        ))
        fun reihe(art: FinderScores.Art) = Aktienfinder.auswahl(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Score(art)).map { it.symbol }
        // Beneish: je kleiner, desto besser; ohne Wert am Ende
        assertEquals(listOf("NIEDRIG", "HOCH", "FEHLT"), reihe(FinderScores.Art.BENEISH).let { r -> r.filter { it != "FEHLT" } + r.filter { it == "FEHLT" } })
        assertEquals("FEHLT", reihe(FinderScores.Art.BENEISH).last())
        // Levermann und Modelle: ohne Wert alle gleich, stehen nach der Punktzahl
        assertEquals(3, reihe(FinderScores.Art.LEVERMANN).size)
    }

    @Test
    fun altmanSortiertErstNachZoneDannNachWert() {
        val erg = Aktienfinder.bewerten(listOf(
            daten("GRAU_HOCH", zone = Qualitaet.Zone.GRAU, altmanZ = 50.0),
            daten("SICHER_NIEDRIG", zone = Qualitaet.Zone.SICHER, altmanZ = 1.0),
            daten("KRISE", zone = Qualitaet.Zone.GEFAEHRDET, altmanZ = 1.0),
        ))
        val reihe = Aktienfinder.auswahl(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Score(FinderScores.Art.ALTMAN)).map { it.symbol }
        assertEquals(listOf("SICHER_NIEDRIG", "GRAU_HOCH", "KRISE"), reihe)
    }

    @Test
    fun piotroskiUndLevermannSortierenAbsteigend() {
        val a = daten("A", fScore = 9.0).copy(scores = FinderScores.Scores(bewertung = FinderScores.Bewertung(6, 12, 13, 10.0, 5)))
        val b = daten("B", fScore = 5.0).copy(scores = FinderScores.Scores(bewertung = FinderScores.Bewertung(2, 12, 13, 40.0, 5)))
        val erg = Aktienfinder.bewerten(listOf(b, a))
        fun reihe(art: FinderScores.Art) = Aktienfinder.auswahl(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Score(art)).map { it.symbol }
        assertEquals(listOf("A", "B"), reihe(FinderScores.Art.PIOTROSKI))
        assertEquals(listOf("A", "B"), reihe(FinderScores.Art.LEVERMANN))
        assertEquals(listOf("B", "A"), reihe(FinderScores.Art.MODELLE))
    }

    @Test
    fun sucheMitAktieAusDerListeZeigtDasErgebnisDerListe() {
        val liste = listOf(daten("A", kgv = 10.0), daten("B", kgv = 20.0), daten("C", kgv = 30.0))
        val ausListe = Aktienfinder.bewerten(liste).first { it.symbol == "B" }
        val gesucht = FinderScores.einzeln(liste, liste[1])
        assertNotNull(gesucht)
        assertEquals(ausListe.gesamt, gesucht!!.gesamt, 1e-9)
        assertEquals(ausListe.warnungen, gesucht.warnungen)
    }

    @Test
    fun sucheMitAktieAusserhalbDerListeMisstSieAnDerListe() {
        val liste = listOf(daten("A", kgv = 10.0), daten("B", kgv = 20.0), daten("C", kgv = 30.0))
        val neu = daten("NEU", kgv = 9.0, beneish = 1.0)
        val e = FinderScores.einzeln(liste, neu)
        assertNotNull(e)
        assertEquals("NEU", e!!.symbol)
        assertEquals(listOf(FinderScores.Warnung.BENEISH), e.warnungen)
        // Die Liste selbst bleibt unveraendert
        assertEquals(3, liste.size)
        // Mit den neuen Daten der Aktie aus der Liste ersetzt sie ihren Eintrag, die Zahl der Werte bleibt gleich
        val ersetzt = FinderScores.einzeln(liste, liste[0].copy(scores = FinderScores.Scores(beneish = 1.0)))
        assertEquals(listOf(FinderScores.Warnung.BENEISH), ersetzt!!.warnungen)
    }

    @Test
    fun textenHabenBeideSprachenGleicheSchluessel() {
        assertEquals(FinderScoreTexte.schluessel(true), FinderScoreTexte.schluessel(false))
        FinderScores.Art.entries.forEach { assertTrue(FinderScoreTexte.text(true, "sort." + it.name).isNotBlank()) }
        FinderScores.Warnung.entries.forEach {
            assertTrue(FinderScoreTexte.text(true, "warn." + it.name + ".text", "1", "2").isNotBlank())
            assertTrue(FinderScoreTexte.text(false, "warn." + it.name + ".text", "1", "2").isNotBlank())
        }
    }

    // Erfundene Werte: Waage aus den Finder-Daten (mit Profil), Sortierung mehr Positives oben, ohne Profil am Ende
    private fun mitProfil(symbol: String, marge: Double, wachstum: Double, kasse: Double, schulden: Double) = daten(symbol).copy(
        mitDetails = true, marge = marge, kasse = kasse, schulden = schulden, boersenwert = 1_000.0, kursziel = 20.0, analysten = 10,
        werte = mapOf(FinderVorlagen.Feld.UMSATZ_QUARTAL to wachstum),
    )

    @Test
    fun waageSortiertMehrPositivesObenUndOhneProfilAmEnde() {
        val gut = mitProfil("GUT", marge = 25.0, wachstum = 20.0, kasse = 500.0, schulden = 100.0)
        val schlecht = mitProfil("SCHLECHT", marge = -10.0, wachstum = -20.0, kasse = 10.0, schulden = 900.0)
        val ohne = daten("OHNE")
        val erg = Aktienfinder.bewerten(listOf(schlecht, ohne, gut))
        val wg = FinderScores.sortWert(gut, FinderScores.Art.WAAGE)
        val ws = FinderScores.sortWert(schlecht, FinderScores.Art.WAAGE)
        assertNotNull(wg)
        assertNotNull(ws)
        assertTrue("GUT hat den hoeheren Saldo", wg!! > ws!!)
        assertEquals(null, FinderScores.sortWert(ohne, FinderScores.Art.WAAGE))
        val reihe = Aktienfinder.auswahl(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Score(FinderScores.Art.WAAGE)).map { it.symbol }
        assertEquals(listOf("GUT", "SCHLECHT", "OHNE"), reihe)
        // Derselbe Wert wie das Feld Waage und die Waage aus BullBear
        assertEquals(wg, FinderVorlagen.wert(gut, FinderVorlagen.Feld.WAAGE))
        assertEquals(BullBear.ausFinderDaten(gut, System.currentTimeMillis())!!.wert.toDouble(), wg, 1e-9)
    }

    @Test
    fun waageTextenInBeidenSprachen() {
        assertTrue(FinderScoreTexte.text(true, "wert.WAAGE", "Etwas mehr Positives").contains("Etwas mehr Positives"))
        assertTrue(FinderScoreTexte.text(false, "wert.WAAGE", "Somewhat more positive").contains("Somewhat more positive"))
    }
}
