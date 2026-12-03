package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.data.Range
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.NetzTexte
import app.tryfolio.i18n.S
import app.tryfolio.engine.Signale
import app.tryfolio.market.CopyRepository
import app.tryfolio.market.Handelnde
import app.tryfolio.market.Kongress
import app.tryfolio.market.MarketApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86: Zahlen der Kopfzeilen stehen erst nach dem Laden, Abstand zu Terminen wird auf Monate gerundet, Max zeigt die ganze Geschichte.
class Fassung0112NachladenZahlenTest {

    @After
    fun zurueck() { I18n.lang = Lang.DE }

    @Test fun terminAbstandRundetAufDenNaechstenMonat() {
        I18n.lang = Lang.DE
        assertEquals("heute", Fmt.untilDays(0))
        assertEquals("morgen", Fmt.untilDays(1))
        assertEquals("in 14 Tagen", Fmt.untilDays(14))
        assertEquals("in 45 Tagen", Fmt.untilDays(45))
        assertEquals("in 2 Monaten", Fmt.untilDays(46))
        assertEquals("in 2 Monaten", Fmt.untilDays(58))
        assertEquals("in 2 Monaten", Fmt.untilDays(71))
        assertEquals("in 3 Monaten", Fmt.untilDays(90))
        assertEquals("in 12 Monaten", Fmt.untilDays(365))
    }

    @Test fun terminAbstandEnglisch() {
        I18n.lang = Lang.EN
        assertEquals("in 2 months", Fmt.untilDays(58))
        assertEquals("in 45 days", Fmt.untilDays(45))
    }

    @Test fun nieEinMonatBeiMehrAlsFuenfundvierzigTagen() {
        I18n.lang = Lang.DE
        for (d in 46L..400L) assertTrue("$d", Fmt.untilDays(d).let { it.startsWith("in ") && !it.startsWith("in 1 Monat") })
    }

    @Test fun abhaengigkeitenKopfNenntErstOhneZahlenNurDieThemen() {
        I18n.lang = Lang.DE
        assertEquals("Land · Kursempfindlichkeit · Rohstoffe · Einflüsse · Politik", S.abhZusammen(true, 8, 4, true, true, false))
        assertEquals("Land · Kursempfindlichkeit · 8 Rohstoffe · 4 Einflüsse · Politik", S.abhZusammen(true, 8, 4, true, true, true))
        assertEquals("Land · Kursempfindlichkeit", S.abhZusammen(true, 0, 0, false, true, true))
        assertEquals("Land · Kursempfindlichkeit", S.abhZusammen(true, 0, 0, false, true, false))
        assertEquals("Land · Kursempfindlichkeit · 1 Rohstoff · 1 Einfluss", S.abhZusammen(true, 1, 1, false, true))
    }

    @Test fun abhaengigkeitenKopfEnglisch() {
        I18n.lang = Lang.EN
        assertEquals("Country · Price sensitivity · 2 raw materials · 1 influence", S.abhZusammen(true, 2, 1, false, true, true))
        assertEquals("Country · Price sensitivity · Raw materials · Influences", S.abhZusammen(true, 2, 1, false, true, false))
    }

    @Test fun verflechtungenHabenVorabNamenInBeidenSprachen() {
        for (k in listOf("vorab.zulieferer", "vorab.abnehmer", "vorab.bet", "vorab.wett")) {
            assertTrue(k, NetzTexte.t(k).isNotBlank())
            assertTrue(k, k in NetzTexte.schluessel(true) && k in NetzTexte.schluessel(false))
        }
    }

    @Test fun maxLaedtDieGanzeGeschichte() {
        assertEquals("max", Range.MAX.yahooRange)
        assertEquals("1wk", Range.MAX.yahooInterval)
    }

    private fun g(kauf: Boolean, meldung: Long) = Kongress.Geschaeft(
        inhaber = "", wert = "", kuerzel = "AAA", typ = "ST", art = if (kauf) Kongress.Art.KAUF else Kongress.Art.VERKAUF,
        datum = meldung, gemeldet = meldung, von = 1_000, bis = 15_000,
    )

    // Zeile, Waage und Liste zaehlen aus denselben Geschaeften: neu gelesene Meldungen erhoehen beide Seiten gleich
    @Test fun kongressZeileZaehltDieselbenGeschaefteWieDieListe() {
        val tag = 86_400_000L
        val f = Signale.fenster("2026-11-06", java.time.LocalDate.of(2026, 11, 12))
        val mitte = f.abMs + 10 * tag
        val vorher = Handelnde.Eintrag(Handelnde.Gruppe.HAUS, "h", "n", geschaefte = listOf(g(true, mitte), g(false, mitte), g(false, mitte)))
        val nachher = vorher.copy(geschaefte = vorher.geschaefte + listOf(g(true, mitte), g(true, mitte), g(false, mitte)))
        for (e in listOf(vorher, nachher)) {
            val liste = Signale.kongressGeschaefte(listOf(e), f)
            assertEquals(Signale.Kongress(liste.count { it.kauf }, liste.count { it.verkauf }), Signale.kongress(listOf(e), f))
        }
        assertEquals(Signale.Kongress(1, 2), Signale.kongress(listOf(vorher), f))
        assertEquals(Signale.Kongress(3, 3), Signale.kongress(listOf(nachher), f))
    }

    @Test fun neuGeleseneMeldungenSindEinZaehler() {
        val dir = kotlin.io.path.createTempDirectory("kongress").toFile()
        val repo = CopyRepository(MarketApi(), dir)
        assertEquals(0, repo.gelesen.value)
        dir.deleteRecursively()
    }
}
