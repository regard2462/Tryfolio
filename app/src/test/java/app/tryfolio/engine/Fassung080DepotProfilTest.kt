package app.tryfolio.engine

import app.tryfolio.engine.DepotProfil.Achse
import app.tryfolio.engine.DepotProfil.Eingabe
import app.tryfolio.engine.DepotProfil.Posten
import app.tryfolio.engine.DepotProfil.Pruefung
import app.tryfolio.i18n.DepotProfilTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Portfolio profile: individual checks at their limits, missing values, weighting by portfolio share, diversification from the
// portfolio check, key message, tiles and texts.
class Fassung080DepotProfilTest {

    private fun p(e: Eingabe) = DepotProfil.pruefungen(e)

    // ------------------------------------------------------------------------------------------ Structure of the 36

    @Test fun sechsAchsenMitJeSechsPruefungen() {
        assertEquals(36, Pruefung.entries.size)
        Achse.entries.forEach { a -> assertEquals(a.name, DepotProfil.PRUEFUNGEN_JE_ACHSE, Pruefung.entries.count { it.achse == a }) }
        assertEquals(36, DepotProfil.auswerten(emptyList()).moeglich)
    }

    // ------------------------------------------------------------------------------------------ Limits

    @Test fun kgvGrenze() {
        assertEquals(true, p(Eingabe(kgv = 16.0))[Pruefung.KGV])
        assertEquals(false, p(Eingabe(kgv = 16.01))[Pruefung.KGV])
        assertEquals(true, p(Eingabe(kgv = 8.0))[Pruefung.KGV])
        // Loss (P/E 0 or negative) does not pass
        assertEquals(false, p(Eingabe(kgv = -1.0))[Pruefung.KGV])
        assertEquals(false, p(Eingabe(kgv = 0.0))[Pruefung.KGV])
        assertFalse(p(Eingabe()).containsKey(Pruefung.KGV))
    }

    @Test fun bewertungAmpeln() {
        assertEquals(true, p(Eingabe(fairAbstand = 0.0))[Pruefung.FAIRES_KGV])
        assertEquals(true, p(Eingabe(fairAbstand = -12.0))[Pruefung.FAIRES_KGV])
        assertEquals(false, p(Eingabe(fairAbstand = 0.1))[Pruefung.FAIRES_KGV])
        assertEquals(true, p(Eingabe(eingepreist = Bewertungsblick.Ampel.GRUEN))[Pruefung.EINGEPREIST])
        assertEquals(false, p(Eingabe(eingepreist = Bewertungsblick.Ampel.GELB))[Pruefung.EINGEPREIST])
        assertEquals(false, p(Eingabe(eingepreist = Bewertungsblick.Ampel.ROT))[Pruefung.EINGEPREIST])
    }

    @Test fun pegUndOwnerRenditeUndKursziel() {
        assertEquals(true, p(Eingabe(peg = 1.0))[Pruefung.PEG])
        assertEquals(false, p(Eingabe(peg = 1.01))[Pruefung.PEG])
        // A meaningless PEG (zero or negative) is not checked
        assertFalse(p(Eingabe(peg = -0.5)).containsKey(Pruefung.PEG))
        assertFalse(p(Eingabe(peg = 0.0)).containsKey(Pruefung.PEG))
        assertEquals(true, p(Eingabe(ownerRendite = 5.0))[Pruefung.OWNER_RENDITE])
        assertEquals(false, p(Eingabe(ownerRendite = 4.99))[Pruefung.OWNER_RENDITE])
        assertEquals(true, p(Eingabe(kurszielPotenzial = 0.5))[Pruefung.KURSZIEL])
        assertEquals(false, p(Eingabe(kurszielPotenzial = 0.0))[Pruefung.KURSZIEL])
        assertEquals(false, p(Eingabe(kurszielPotenzial = -3.0))[Pruefung.KURSZIEL])
    }

    @Test fun wachstumGrenzen() {
        assertEquals(false, p(Eingabe(umsatzWachstum = 3.0))[Pruefung.UMSATZ])
        assertEquals(true, p(Eingabe(umsatzWachstum = 3.01))[Pruefung.UMSATZ])
        assertEquals(false, p(Eingabe(gewinnWachstum = 0.0))[Pruefung.GEWINN])
        assertEquals(true, p(Eingabe(gewinnWachstum = 0.01))[Pruefung.GEWINN])
        assertEquals(false, p(Eingabe(gewinnErwartet = 5.0))[Pruefung.GEWINN_ERWARTET])
        assertEquals(true, p(Eingabe(gewinnErwartet = 5.01))[Pruefung.GEWINN_ERWARTET])
        assertEquals(true, p(Eingabe(umsatzErwartet = 3.5))[Pruefung.UMSATZ_ERWARTET])
        assertEquals(true, p(Eingabe(revision = -5.0))[Pruefung.REVISION])
        assertEquals(false, p(Eingabe(revision = -5.01))[Pruefung.REVISION])
        assertEquals(true, p(Eingabe(gewinnJeJahr = 5.0))[Pruefung.GEWINN_JAHRE])
        assertEquals(false, p(Eingabe(gewinnJeJahr = 4.99))[Pruefung.GEWINN_JAHRE])
    }

    @Test fun entwicklungGrenzen() {
        assertEquals(true, p(Eingabe(rendite1 = 0.001))[Pruefung.RENDITE_1J])
        assertEquals(false, p(Eingabe(rendite1 = 0.0))[Pruefung.RENDITE_1J])
        assertEquals(true, p(Eingabe(rendite5 = 0.08))[Pruefung.RENDITE_5J])
        assertEquals(false, p(Eingabe(rendite5 = 0.0799))[Pruefung.RENDITE_5J])
        assertEquals(true, p(Eingabe(rendite10 = 0.12))[Pruefung.RENDITE_10J])
        assertEquals(true, p(Eingabe(maxRueckgang = -0.49))[Pruefung.RUECKGANG])
        assertEquals(false, p(Eingabe(maxRueckgang = -0.5))[Pruefung.RUECKGANG])
        assertEquals(true, p(Eingabe(unterHochTage = 3 * 365L))[Pruefung.UNTER_HOCH])
        assertEquals(false, p(Eingabe(unterHochTage = 3 * 365L + 1))[Pruefung.UNTER_HOCH])
        assertEquals(true, p(Eingabe(unterHochTage = 0L))[Pruefung.UNTER_HOCH])
        assertEquals(true, p(Eingabe(ergebnisSeitKauf = 0.5))[Pruefung.ERGEBNIS_KAUF])
        assertEquals(false, p(Eingabe(ergebnisSeitKauf = 0.0))[Pruefung.ERGEBNIS_KAUF])
        assertEquals(false, p(Eingabe(ergebnisSeitKauf = -60.0))[Pruefung.ERGEBNIS_KAUF])
    }

    @Test fun gesundheitGrenzen() {
        assertEquals(true, p(Eingabe(piotroski = Qualitaet.Stufe.STARK))[Pruefung.BILANZ])
        assertEquals(false, p(Eingabe(piotroski = Qualitaet.Stufe.MITTEL))[Pruefung.BILANZ])
        assertEquals(false, p(Eingabe(piotroski = Qualitaet.Stufe.SCHWACH))[Pruefung.BILANZ])
        // Banks: only the bank verdict counts, the Piotroski value is not used
        assertEquals(true, p(Eingabe(bank = true, bankBilanz = Bewertungsblick.Ampel.GRUEN, piotroski = Qualitaet.Stufe.SCHWACH))[Pruefung.BILANZ])
        assertEquals(false, p(Eingabe(bank = true, bankBilanz = Bewertungsblick.Ampel.GELB))[Pruefung.BILANZ])
        assertFalse(p(Eingabe(bank = true, piotroski = Qualitaet.Stufe.STARK)).containsKey(Pruefung.BILANZ))
        assertEquals(true, p(Eingabe(altman = Qualitaet.Zone.SICHER))[Pruefung.ALTMAN])
        assertEquals(false, p(Eingabe(altman = Qualitaet.Zone.GRAU))[Pruefung.ALTMAN])
        assertEquals(false, p(Eingabe(altman = Qualitaet.Zone.GEFAEHRDET))[Pruefung.ALTMAN])
        assertEquals(true, p(Eingabe(zinsdeckung = 5.0))[Pruefung.ZINSDECKUNG])
        assertEquals(false, p(Eingabe(zinsdeckung = 4.9))[Pruefung.ZINSDECKUNG])
        assertEquals(true, p(Eingabe(roic = 8.0))[Pruefung.ROIC])
        assertEquals(false, p(Eingabe(roic = 7.99))[Pruefung.ROIC])
        assertEquals(true, p(Eingabe(ownerEarnings = 1.0))[Pruefung.CASHFLOW])
        assertEquals(false, p(Eingabe(ownerEarnings = 0.0))[Pruefung.CASHFLOW])
        assertEquals(false, p(Eingabe(ownerEarnings = -5.0))[Pruefung.CASHFLOW])
    }

    @Test fun eigenkapitalquoteHatFuerBankenEineEigeneGrenze() {
        assertEquals(false, p(Eingabe(ekQuote = 25.0))[Pruefung.EK_QUOTE])
        assertEquals(true, p(Eingabe(ekQuote = 25.1))[Pruefung.EK_QUOTE])
        assertEquals(false, p(Eingabe(bank = true, ekQuote = 10.0))[Pruefung.EK_QUOTE])
        assertEquals(true, p(Eingabe(bank = true, ekQuote = 10.1))[Pruefung.EK_QUOTE])
        // A ratio of 12 percent is enough for a bank, not for a manufacturer
        assertEquals(true, p(Eingabe(bank = true, ekQuote = 12.0))[Pruefung.EK_QUOTE])
        assertEquals(false, p(Eingabe(bank = false, ekQuote = 12.0))[Pruefung.EK_QUOTE])
    }

    @Test fun dividendeVonZahlernUndNichtzahlern() {
        val zahler = p(Eingabe(zahlt = true, dividendeRendite = 2.0, ausschuettung = 70.0, jahreErhoeht = 3, wachstum5 = 0.1, nichtGekuerzt = true))
        assertTrue(zahler.values.all { it })
        assertEquals(6, zahler.size)
        val knapp = p(Eingabe(zahlt = true, dividendeRendite = 1.99, ausschuettung = 70.1, jahreErhoeht = 2, wachstum5 = 0.0, nichtGekuerzt = false))
        assertEquals(true, knapp[Pruefung.ZAHLT])
        assertEquals(false, knapp[Pruefung.DIV_RENDITE])
        assertEquals(false, knapp[Pruefung.AUSSCHUETTUNG])
        assertEquals(false, knapp[Pruefung.ERHOEHT])
        assertEquals(false, knapp[Pruefung.WACHSTUM5])
        assertEquals(false, knapp[Pruefung.NICHT_GEKUERZT])
        // A company that pays nothing does not meet yield, increase and growth; payout ratio and cut cannot be checked
        val keiner = p(Eingabe(zahlt = false, dividendeRendite = 5.0, ausschuettung = 50.0, nichtGekuerzt = true))
        assertEquals(false, keiner[Pruefung.ZAHLT])
        assertEquals(false, keiner[Pruefung.DIV_RENDITE])
        assertEquals(false, keiner[Pruefung.ERHOEHT])
        assertEquals(false, keiner[Pruefung.WACHSTUM5])
        assertFalse(keiner.containsKey(Pruefung.AUSSCHUETTUNG))
        assertFalse(keiner.containsKey(Pruefung.NICHT_GEKUERZT))
        // Unknown whether it pays: nothing is checked
        assertFalse(p(Eingabe(zahlt = null)).containsKey(Pruefung.ZAHLT))
        assertFalse(p(Eingabe(zahlt = null)).containsKey(Pruefung.ERHOEHT))
        // Ratio 0 means not stated
        assertFalse(p(Eingabe(zahlt = true, ausschuettung = 0.0)).containsKey(Pruefung.AUSSCHUETTUNG))
    }

    // ------------------------------------------------------------------------------------------ missing values

    @Test fun ohneAngabenIstNichtsGeprueft() {
        assertTrue(p(Eingabe()).isEmpty())
        // Crypto: only price data, no metrics on valuation, growth, balance sheet or dividend
        val krypto = p(Eingabe(rendite1 = 0.4, maxRueckgang = -0.7, unterHochTage = 900L, ergebnisSeitKauf = 12.0))
        assertEquals(setOf(Pruefung.RENDITE_1J, Pruefung.RUECKGANG, Pruefung.UNTER_HOCH, Pruefung.ERGEBNIS_KAUF), krypto.keys)
        // Infinite and not recorded numbers count as missing
        assertTrue(p(Eingabe(kgv = Double.NaN, roic = Double.POSITIVE_INFINITY, rendite1 = Double.NaN)).isEmpty())
    }

    // ------------------------------------------------------------------------------------------ Weighting

    private fun posten(key: String, gewicht: Double, vararg e: Pair<Pruefung, Boolean>) =
        Posten(key, key, key, gewicht, mapOf(*e))

    private fun ergebnis(profil: DepotProfil.Profil, pr: Pruefung) = profil.achse(pr.achse).pruefungen.first { it.pruefung == pr }

    @Test fun gewichtungNachDepotanteil() {
        val gross = DepotProfil.auswerten(listOf(posten("A", 0.7, Pruefung.KGV to true), posten("B", 0.3, Pruefung.KGV to false)))
        val r = ergebnis(gross, Pruefung.KGV)
        assertEquals(true, r.bestanden)
        assertEquals(0.7, r.erfuellt, 1e-9)
        assertEquals(1.0, r.geprueft, 1e-9)
        assertEquals(0.7, r.quote!!, 1e-9)
        // The same securities with swapped shares: the majority does not pass
        val klein = DepotProfil.auswerten(listOf(posten("A", 0.3, Pruefung.KGV to true), posten("B", 0.7, Pruefung.KGV to false)))
        assertEquals(false, ergebnis(klein, Pruefung.KGV).bestanden)
        // Exactly half is enough
        val halb = DepotProfil.auswerten(listOf(posten("A", 0.5, Pruefung.KGV to true), posten("B", 0.5, Pruefung.KGV to false)))
        assertEquals(true, ergebnis(halb, Pruefung.KGV).bestanden)
        // The shares need not add up to 1
        val sieben = DepotProfil.auswerten(listOf(posten("A", 7.0, Pruefung.KGV to true), posten("B", 3.0, Pruefung.KGV to false)))
        assertEquals(0.7, ergebnis(sieben, Pruefung.KGV).erfuellt, 1e-9)
    }

    @Test fun nichtGepruefteTeileZaehlenNichtAlsNichtErfuellt() {
        // B has no value: A alone (50 percent of the portfolio) decides, the check is met nevertheless
        val d = DepotProfil.auswerten(listOf(posten("A", 0.5, Pruefung.KGV to true), posten("B", 0.5)))
        val r = ergebnis(d, Pruefung.KGV)
        assertEquals(0.5, r.geprueft, 1e-9)
        assertEquals(0.5, r.erfuellt, 1e-9)
        assertEquals(1.0, r.quote!!, 1e-9)
        assertEquals(true, r.bestanden)
        assertTrue(r.schwach.isEmpty())
    }

    @Test fun zuWenigGeprueftIstNichtGeprueft() {
        // Only a fifth of the portfolio has a value: below a quarter the check is dropped
        val d = DepotProfil.auswerten(listOf(posten("A", 0.2, Pruefung.KGV to true), posten("B", 0.8)))
        val r = ergebnis(d, Pruefung.KGV)
        assertNull(r.bestanden)
        assertEquals(0.2, r.geprueft, 1e-9)
        // Exactly a quarter counts
        val v = DepotProfil.auswerten(listOf(posten("A", 0.25, Pruefung.KGV to false), posten("B", 0.75)))
        assertEquals(false, ergebnis(v, Pruefung.KGV).bestanden)
        // With no value at all
        val leer = ergebnis(DepotProfil.auswerten(listOf(posten("A", 1.0))), Pruefung.KGV)
        assertNull(leer.bestanden)
        assertNull(leer.quote)
        assertEquals(0.0, leer.geprueft, 1e-9)
    }

    @Test fun schwachePositionenNachAnteilGeordnet() {
        val d = DepotProfil.auswerten(
            listOf(
                posten("A", 0.1, Pruefung.ROIC to false), posten("B", 0.5, Pruefung.ROIC to true),
                posten("C", 0.3, Pruefung.ROIC to false), posten("D", 0.1),
            ),
        )
        val r = ergebnis(d, Pruefung.ROIC)
        assertEquals(listOf("C", "A"), r.schwach.map { it.name })
        assertEquals(0.3, r.schwach[0].gewicht, 1e-9)
        // A position with share 0 counts neither as checked nor as weak
        val null_ = DepotProfil.auswerten(listOf(posten("A", 0.0, Pruefung.ROIC to false), posten("B", 1.0, Pruefung.ROIC to true)))
        assertTrue(ergebnis(null_, Pruefung.ROIC).schwach.isEmpty())
    }

    @Test fun punkteUndNetzJeAchse() {
        // Growth: three of four checked checks met, two checks without a value
        val d = DepotProfil.auswerten(
            listOf(
                posten(
                    "A", 1.0, Pruefung.UMSATZ to true, Pruefung.GEWINN to true, Pruefung.GEWINN_ERWARTET to true, Pruefung.UMSATZ_ERWARTET to false,
                ),
            ),
        )
        val a = d.achse(Achse.WACHSTUM)
        assertEquals(3, a.punkte)
        assertEquals(4, a.geprueftZahl)
        // 3 of 4 scaled up to six
        assertEquals(4.5, a.netz, 1e-9)
        // Medium share checked: four of six checks fully, two not at all
        assertEquals(4.0 / 6.0, a.anteilGeprueft, 1e-9)
        assertEquals(0.75, a.anteilErfuellt!!, 1e-9)
        assertEquals(3, d.punkte)
        assertEquals(4, d.geprueftZahl)
        // An axis without any check has net 0 and no share
        val b = d.achse(Achse.BEWERTUNG)
        assertEquals(0, b.geprueftZahl)
        assertEquals(0.0, b.netz, 1e-9)
        assertNull(b.anteilErfuellt)
    }

    @Test fun sechsVonSechsGibtNetzSechs() {
        val alle = Pruefung.entries.filter { it.achse == Achse.ENTWICKLUNG }.associateWith { true }
        val d = DepotProfil.auswerten(listOf(Posten("A", "A", "A", 1.0, alle)))
        assertEquals(6, d.achse(Achse.ENTWICKLUNG).punkte)
        assertEquals(6.0, d.achse(Achse.ENTWICKLUNG).netz, 1e-9)
    }

    @Test fun streuungKommtNurAusDemDepot() {
        // An entry at the positions for diversification is ignored, only the result of the whole portfolio counts
        val d = DepotProfil.auswerten(listOf(posten("A", 1.0, Pruefung.GROESSTE to true)))
        assertNull(ergebnis(d, Pruefung.GROESSTE).bestanden)
        val dw = mapOf(Pruefung.GROESSTE to DepotProfil.Depotweit(false, 0.4, 0.6, name = "A"))
        val e = ergebnis(DepotProfil.auswerten(listOf(posten("A", 1.0)), dw), Pruefung.GROESSTE)
        assertEquals(false, e.bestanden)
        assertEquals(1.0, e.geprueft, 1e-9)
        assertEquals(0.4, e.erfuellt, 1e-9)
    }

    // ------------------------------------------------------------------------------------------ Diversification from the portfolio check

    private fun aktie(name: String, wert: Double, branche: String = "X", waehrung: String = "EUR") =
        DepotCheck.Wert(name, wert, DepotCheck.Art.AKTIE, waehrung, branche, 0.0, symbol = name)

    private fun streu(werte: List<DepotCheck.Wert>, effektiv: Double? = null): Map<Pruefung, DepotProfil.Depotweit> =
        DepotProfil.streuung(werte, DepotCheck.pruefen(werte, 0.0, 0.0, 0.0, 0, 0, mitKonto = false), effektiv)

    @Test fun eineEinzelneAktieIstKonzentriert() {
        val s = streu(listOf(aktie("A", 100.0)))
        assertEquals(false, s.getValue(Pruefung.GROESSTE).bestanden)
        assertEquals(0.0, s.getValue(Pruefung.GROESSTE).erfuellt, 1e-9)
        assertEquals(listOf("A"), s.getValue(Pruefung.GROESSTE).schwach.map { it.name })
        assertEquals(false, s.getValue(Pruefung.ANZAHL).bestanden)
        assertEquals(false, s.getValue(Pruefung.BRANCHE).bestanden)
        assertEquals(listOf("A"), s.getValue(Pruefung.BRANCHE).schwach.map { it.name })
        assertEquals(true, s.getValue(Pruefung.WAEHRUNG).bestanden)
        assertEquals(true, s.getValue(Pruefung.RISIKOANTEIL).bestanden)
        // Without country data the country check is not there
        assertFalse(s.containsKey(Pruefung.LAENDER))
    }

    @Test fun einGestreutesDepotBesteht() {
        val werte = (0 until 25).map { aktie("A$it", 4.0, branche = "B${it % 5}") }
        val s = streu(werte, 3.1)
        Pruefung.entries.filter { it.achse == Achse.STREUUNG }.forEach { assertEquals(it.name, true, s.getValue(it).bestanden) }
        assertEquals(1.0, s.getValue(Pruefung.GROESSTE).erfuellt, 1e-9)
    }

    @Test fun nurEtfsGeltenAlsGestreut() {
        val werte = listOf(DepotCheck.Wert("W", 100.0, DepotCheck.Art.ETF, "EUR", null, 0.0, symbol = "W"))
        val s = streu(werte)
        assertEquals(true, s.getValue(Pruefung.GROESSTE).bestanden)
        assertEquals(true, s.getValue(Pruefung.ANZAHL).bestanden)
        // No stock with an industry: not checked
        assertFalse(s.containsKey(Pruefung.BRANCHE))
    }

    @Test fun fremdwaehrungHebelUndKrypto() {
        assertEquals(false, streu(listOf(aktie("A", 100.0, waehrung = "USD"))).getValue(Pruefung.WAEHRUNG).bestanden)
        fun mit(hebel: Double, krypto: Double): DepotProfil.Depotweit {
            val rest = 100.0 - hebel - krypto
            val werte = listOf(
                DepotCheck.Wert("E", rest, DepotCheck.Art.ETF, "EUR", null, 0.0, symbol = "E"),
                DepotCheck.Wert("H", hebel, DepotCheck.Art.DERIVAT, "EUR", null, 0.0),
                DepotCheck.Wert("K", krypto, DepotCheck.Art.KRYPTO, "EUR", null, 0.0, symbol = "K"),
            ).filter { it.wert > 0 }
            return streu(werte).getValue(Pruefung.RISIKOANTEIL)
        }
        assertEquals(true, mit(10.0, 10.0).bestanden)
        assertEquals(false, mit(11.0, 0.0).bestanden)
        assertEquals(false, mit(0.0, 11.0).bestanden)
        assertEquals(listOf("K"), mit(0.0, 11.0).schwach.map { it.name })
        assertEquals(0.89, mit(0.0, 11.0).erfuellt, 1e-9)
    }

    @Test fun laenderGrenze() {
        val werte = listOf(aktie("A", 100.0))
        assertEquals(false, streu(werte, 1.99).getValue(Pruefung.LAENDER).bestanden)
        assertEquals(true, streu(werte, 2.0).getValue(Pruefung.LAENDER).bestanden)
        assertFalse(streu(werte, Double.NaN).containsKey(Pruefung.LAENDER))
        assertFalse(streu(werte, 0.0).containsKey(Pruefung.LAENDER))
    }

    @Test fun leeresDepotHatKeineStreuung() {
        assertTrue(DepotProfil.streuung(emptyList(), emptyList(), 3.0).isEmpty())
    }

    // ------------------------------------------------------------------------------------------ Key message

    @Test fun kernaussageAusStaerkenUndSchwaechen() {
        fun achse(a: Achse, ja: Int, nein: Int): List<Pair<Pruefung, Boolean>> {
            val l = Pruefung.entries.filter { it.achse == a }
            return l.take(ja).map { it to true } + l.drop(ja).take(nein).map { it to false }
        }
        val alle = achse(Achse.BEWERTUNG, 5, 1) + achse(Achse.WACHSTUM, 4, 2) + achse(Achse.ENTWICKLUNG, 3, 3) +
            achse(Achse.GESUNDHEIT, 1, 5) + achse(Achse.EINKOMMEN, 0, 6) + achse(Achse.STREUUNG, 0, 0)
        val d = DepotProfil.auswerten(listOf(Posten("A", "A", "A", 1.0, alle.toMap())))
        val k = DepotProfil.kern(d)
        // Valuation 5/6 before growth 4/6; performance 3/6 is neither; dividend 0/6 before balance sheet 1/6
        assertEquals(listOf(Achse.BEWERTUNG, Achse.WACHSTUM), k.stark)
        assertEquals(listOf(Achse.EINKOMMEN, Achse.GESUNDHEIT), k.schwach)
        // Axes with fewer than three checked points are left out
        val duenn = DepotProfil.auswerten(listOf(Posten("A", "A", "A", 1.0, mapOf(Pruefung.KGV to true, Pruefung.PEG to true))))
        assertTrue(DepotProfil.kern(duenn).stark.isEmpty())
        // Exactly two thirds is strong, exactly one third weak
        val grenze = DepotProfil.auswerten(listOf(Posten("A", "A", "A", 1.0, (achse(Achse.WACHSTUM, 4, 2) + achse(Achse.BEWERTUNG, 2, 4)).toMap())))
        assertEquals(listOf(Achse.WACHSTUM), DepotProfil.kern(grenze).stark)
        assertEquals(listOf(Achse.BEWERTUNG), DepotProfil.kern(grenze).schwach)
    }

    // ------------------------------------------------------------------------------------------ Tiles

    @Test fun streuKachelAusDenAnteilenDerEinzelpositionen() {
        val eine = DepotProfil.streuKachel(listOf(aktie("A", 100.0)))!!
        assertEquals(0, eine.punkte)
        assertEquals(DepotProfil.StreuStufe.SEHR_KONZENTRIERT, eine.stufe)
        assertEquals(1, eine.auffaellig)
        val etf = DepotProfil.streuKachel(listOf(DepotCheck.Wert("W", 100.0, DepotCheck.Art.ETF, "EUR", null, 0.0)))!!
        assertEquals(100, etf.punkte)
        assertEquals(DepotProfil.StreuStufe.BREIT, etf.stufe)
        assertEquals(0, etf.auffaellig)
        val zehn = DepotProfil.streuKachel((0 until 10).map { aktie("A$it", 10.0) })!!
        assertEquals(90, zehn.punkte)
        assertEquals(DepotProfil.StreuStufe.BREIT, zehn.stufe)
        // Exactly 10 percent is not yet conspicuous
        assertEquals(0, zehn.auffaellig)
        val vier = DepotProfil.streuKachel((0 until 4).map { aktie("A$it", 25.0) })!!
        assertEquals(75, vier.punkte)
        assertEquals(DepotProfil.StreuStufe.AUSGEWOGEN, vier.stufe)
        assertEquals(4, vier.auffaellig)
        // Half ETF, half one stock: the stock alone forms the cluster
        val gemischt = DepotProfil.streuKachel(listOf(DepotCheck.Wert("W", 50.0, DepotCheck.Art.ETF, "EUR", null, 0.0), aktie("A", 50.0)))!!
        assertEquals(75, gemischt.punkte)
        assertEquals(1, gemischt.auffaellig)
        // Leveraged products and crypto count as clusters, sold options and empty positions do not
        assertNull(DepotProfil.streuKachel(emptyList()))
        assertNull(DepotProfil.streuKachel(listOf(aktie("A", 0.0))))
    }

    @Test fun streuStufenGrenzen() {
        assertEquals(DepotProfil.StreuStufe.BREIT, DepotProfil.streuStufe(85))
        assertEquals(DepotProfil.StreuStufe.AUSGEWOGEN, DepotProfil.streuStufe(84))
        assertEquals(DepotProfil.StreuStufe.AUSGEWOGEN, DepotProfil.streuStufe(75))
        assertEquals(DepotProfil.StreuStufe.KONZENTRIERT, DepotProfil.streuStufe(74))
        assertEquals(DepotProfil.StreuStufe.KONZENTRIERT, DepotProfil.streuStufe(50))
        assertEquals(DepotProfil.StreuStufe.SEHR_KONZENTRIERT, DepotProfil.streuStufe(49))
    }

    @Test fun risikoStufenGrenzen() {
        assertEquals(DepotProfil.RisikoStufe.NIEDRIG, DepotProfil.risikoStufe(9.99))
        assertEquals(DepotProfil.RisikoStufe.MITTEL, DepotProfil.risikoStufe(10.0))
        assertEquals(DepotProfil.RisikoStufe.MITTEL, DepotProfil.risikoStufe(19.99))
        assertEquals(DepotProfil.RisikoStufe.HOCH, DepotProfil.risikoStufe(20.0))
        assertEquals(DepotProfil.RisikoStufe.HOCH, DepotProfil.risikoStufe(29.99))
        assertEquals(DepotProfil.RisikoStufe.SEHR_HOCH, DepotProfil.risikoStufe(30.0))
    }

    private val TAG = 86_400_000L

    // Every day alternately plus and minus one percent: daily volatility 1 percent
    private fun wechselReihe(tage: Int): List<Pair<Long, Double>> {
        val aus = ArrayList<Pair<Long, Double>>()
        var v = 100.0
        for (i in 0 until tage) {
            aus += (1_700_000_000_000L + i * TAG) to v
            v *= if (i % 2 == 0) 1.01 else 0.99
        }
        return aus
    }

    @Test fun risikoKachelAusDerDepotkurve() {
        val k = DepotProfil.risikoKachel(wechselReihe(120))!!
        // One percent a day, annualised about 19 percent
        assertTrue(k.schwankung.toString(), k.schwankung in 17.0..21.0)
        assertEquals(DepotProfil.RisikoStufe.MITTEL, k.stufe)
        assertTrue(k.abstandHoch <= 0.0 && k.abstandHoch > -2.0)
        // Too few points
        assertNull(DepotProfil.risikoKachel(wechselReihe(10)))
        assertNull(DepotProfil.risikoKachel(emptyList()))
    }

    @Test fun risikoKachelNimmtDenHoechststandAusDerGanzenKurve() {
        val jahr = wechselReihe(120)
        // The whole curve started much higher: today's value is far below the high
        val gesamt = listOf((jahr.first().first - 400 * TAG) to 1000.0) + jahr
        val k = DepotProfil.risikoKachel(jahr, gesamt)!!
        assertTrue(k.abstandHoch < -80.0)
    }

    private fun div(key: String, betrag: Double) = PortfolioTools.ExpectedDividend(key, key, 1L, betrag)

    @Test fun dividendenKachel() {
        val k = DepotProfil.divKachel(listOf(div("A", 60.0), div("A", 20.0), div("B", 40.0)), 100.0)!!
        assertEquals(120.0, k.naechste, 1e-9)
        assertEquals(100.0, k.letzte!!, 1e-9)
        assertEquals(20.0, k.aenderung!!, 1e-9)
        assertEquals(listOf("A", "B"), k.segmente.map { it.key })
        assertEquals(80.0, k.segmente[0].betrag, 1e-9)
        // Without received dividends no comparison
        assertNull(DepotProfil.divKachel(listOf(div("A", 60.0)), null)!!.aenderung)
        assertNull(DepotProfil.divKachel(listOf(div("A", 60.0)), 0.0)!!.letzte)
        // Nothing expected
        assertNull(DepotProfil.divKachel(emptyList(), 50.0))
        assertNull(DepotProfil.divKachel(listOf(div("A", 0.001)), 50.0))
    }

    @Test fun dividendenRingFasstDenRestZusammen() {
        val l = (1..8).map { div("P$it", it * 10.0) }
        val k = DepotProfil.divKachel(l, null, maxSegmente = 4)!!
        assertEquals(4, k.segmente.size)
        assertEquals(listOf("P8", "P7", "P6", ""), k.segmente.map { it.key })
        // The rest is the sum of the five smallest: 10 to 50
        assertEquals(150.0, k.segmente.last().betrag, 1e-9)
        assertEquals(360.0, k.segmente.sumOf { it.betrag }, 1e-9)
    }

    // ------------------------------------------------------------------------------------------ Texts

    @Test fun textePassenZusammen() {
        assertEquals(DepotProfilTexte.schluessel(true), DepotProfilTexte.schluessel(false))
        val k = DepotProfilTexte.schluessel(true)
        Pruefung.entries.forEach { assertTrue(it.name, "c.${it.name}.t" in k && "c.${it.name}.i" in k) }
        Achse.entries.forEach {
            listOf("ach.", "kurz.", "kern.stark.", "kern.schwach.").forEach { pre -> assertTrue(pre + it.name, pre + it.name in k) }
        }
        DepotProfil.StreuStufe.entries.forEach { assertTrue(it.name, "streu.${it.name}" in k) }
        DepotProfil.RisikoStufe.entries.forEach { assertTrue(it.name, "risiko.${it.name}" in k) }
        listOf("GROESSTE", "ANZAHL", "BRANCHE", "LAENDER", "WAEHRUNG", "RISIKOANTEIL").forEach { assertTrue(it, "w.$it" in k) }
        listOf("ENTWICKLUNG", "EINKOMMEN", "STREUUNG").forEach { assertTrue(it, "nav.$it" in k) }
        listOf(true, false).forEach { de ->
            k.forEach { key ->
                val t = DepotProfilTexte.text(de, key)
                assertTrue(key, t.isNotEmpty())
                assertFalse(key, t.contains("—") || t.contains(" – ") || t.contains(";") || t.contains("?"))
            }
        }
        assertEquals("Depot-Profil", DepotProfilTexte.text(true, "titel"))
        assertEquals("Portfolio profile", DepotProfilTexte.text(false, "titel"))
        assertEquals("12 von 36 Prüfungen erfüllt", DepotProfilTexte.text(true, "zaehlt", listOf("12", "36")))
        assertEquals("12 of 36 checks passed", DepotProfilTexte.text(false, "zaehlt", listOf("12", "36")))
        assertNotNull(DepotProfilTexte.text(true, "kern.mitte"))
    }

    @Test fun einheitenEinerZeileEnthaltenKeineLeerenTeile() {
        listOf(true, false).forEach { de ->
            DepotProfilTexte.schluessel(de).filter { '|' in DepotProfilTexte.text(de, it) }.forEach { key ->
                DepotProfilTexte.text(de, key).split('|').forEach { assertTrue(key, it.isNotBlank()) }
            }
        }
    }
}
