package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.i18n.ExportTexte
import app.tryfolio.i18n.Finanz084Texte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.engine.Historie078.Art
import app.tryfolio.engine.Historie078.Basis
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.Herkunft
import app.tryfolio.ui.SpannenQuelle
import app.tryfolio.ui.bandExportData
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.sin

// 0.86: the report shows the same figures as the card "Bewertung gegen die eigene Geschichte" (median, range, rank, period,
// reports, P/B). Invented series, without network.
class Fassung0112ExportBandTest {

    @After fun navigateBack() { I18n.lang = Lang.DE }

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()

    // Weekly prices from 2014 to the end of 2024 with a slow wave around 100
    private val kurse: List<Candle> by lazy {
        val start = dayOf("2014-01-06")
        (0 until 570).map { i ->
            val v = 100.0 + 25.0 * sin(i / 40.0) + i * 0.08
            Candle((start + i * 7L) * 86_400_000L, v, v, v, v)
        }
    }

    // Quarters 2013 to 2024, earnings, revenue and equity grow slowly; with a loss in the last three quarters if verlust
    private fun valuationBases(verlust: Boolean = false): List<Basis> {
        val tage = (2013..2024).flatMap { j -> listOf("03-31", "06-30", "09-30", "12-31").map { dayOf("$j-$it") } }
        return tage.mapIndexed { i, t ->
            val eps = if (verlust && i >= tage.size - 3) -0.5 else 4.0 + i * 0.05
            Basis(t, eps, 90_000.0 + i * 800.0, 20_000.0 + i * 100.0, 25_000.0 + i * 150.0, 1000.0, 9_000.0, 6_000.0, t + 30, 60_000.0 + i * 700.0)
        }
    }

    private fun quelle(art: Art, basen: List<Basis> = valuationBases()): SpannenQuelle {
        val letzteKurs = kurse.last().close
        val letzte = basen.lastOrNull { Historie078.valuationMultiple(art, it, letzteKurs) != null }!!
        val heute = Historie078.valuationMultiple(art, letzte, letzteKurs)
        val s = Historie078.historyOf(art, basen, kurse, 1.0, letzteKurs, heute)!!.spanne!!
        return SpannenQuelle(art, s, basen, kurse, 1.0, letzteKurs, heute ?: s.heute, null, false, Herkunft.YAHOO, null)
    }

    private fun textsOf(d: ExportDaten, de: Boolean = true) = ExportBericht.reportOf(d, de).flatMap { s -> s.befehle.filterIsInstance<SeitenText>().map { it.text } }

    private fun nk(art: Art) = if (art == Art.KGV) 2 else 1

    @Test fun exportAndCardGiveSameNumbers() {
        I18n.lang = Lang.DE
        for (art in Art.entries) {
            val q = quelle(art)
            // The card on opening: whole series, nothing hidden
            val karte = Historie078.historyOf(art, q.basen, q.kurse, q.faktor, q.kurs, q.heute)!!
            val ks = karte.spanne!!
            val h = bandExportData(q, null)!!
            assertEquals(art.name, h.art)
            assertEquals(ks.median, h.median!!, 0.0)
            assertEquals(ks.unten, h.unten!!, 0.0)
            assertEquals(ks.oben, h.oben!!, 0.0)
            assertEquals(ks.heute, h.heute!!, 0.0)
            assertEquals(karte.rang!!, h.rang!!, 0.0)
            assertEquals(ks.n, h.berichte)
            assertEquals(karte.raster.map { it.wert }, h.werte)
            // Periods: exactly those the card offers, with its median, range and rank
            val angebot = Historie078.availableWindows(karte.raster.last().tag - karte.raster.first().tag)
            assertEquals(angebot, h.zeitraeume.map { it.jahre })
            for (z in h.zeitraeume) {
                val v = Historie078.historyOf(art, q.basen, q.kurse, q.faktor, q.kurs, q.heute, emptySet(), z.jahre)!!
                assertEquals(v.spanne!!.median, z.median, 0.0)
                assertEquals(v.spanne!!.unten, z.unten, 0.0)
                assertEquals(v.spanne!!.oben, z.oben, 0.0)
                assertEquals(v.rang!!, z.rang!!, 0.0)
            }
        }
    }

    @Test fun pdfRowsAreCardTexts() {
        I18n.lang = Lang.DE
        for (art in listOf(Art.KGV, Art.KBV, Art.EV_EBITDA)) {
            val q = quelle(art)
            val h = bandExportData(q, null)!!
            val s = q.spanne.let { Historie078.historyOf(art, q.basen, q.kurse, q.faktor, q.kurs, q.heute)!!.spanne!! }
            fun multiplyBy(v: Double) = Fmt.num(v, nk(art)) + "×"
            val t = textsOf(ExportDaten("TST", "T", historie = listOf(h)))
            // Median and mostly-between line: the card's wording
            assertTrue(t.contains("Median " + multiplyBy(s.median)))
            assertTrue(t.contains(S.hqBand(multiplyBy(s.unten), multiplyBy(s.oben))))
            assertTrue(t.contains("heute " + multiplyBy(s.heute)))
            // Since and number of reports
            assertTrue(t.contains(S.hqArea(LocalDate.ofEpochDay(s.von).year.toString(), s.n)))
            // Rank: label and value of the line on the card, together one sentence
            val a = Historie078.rankStatement(Historie078.historyOf(art, q.basen, q.kurse, q.faktor, q.kurs, q.heute)!!.rang!!)
            val karteSatz = (Finanz084Texte.t(if (a.teurer) "band.rang.teurer" else "band.rang.guenstiger") + " " + Finanz084Texte.t("band.rang.wert", Fmt.pct(a.anteil, 0))).replace('\u00a0', ' ')
            assertTrue(karteSatz, t.contains(karteSatz))
        }
    }

    @Test fun rankSentenceAndPeriodsAlsoInEnglish() {
        I18n.lang = Lang.EN
        val q = quelle(Art.KGV)
        val h = bandExportData(q, null)!!
        val t = textsOf(ExportDaten("TST", "T", historie = listOf(h)), false)
        val a = Historie078.rankStatement(h.rang!!)
        val satz = (Finanz084Texte.t(if (a.teurer) "band.rang.teurer" else "band.rang.guenstiger") + " " + Finanz084Texte.t("band.rang.wert", Fmt.pct(a.anteil, 0))).replace('\u00a0', ' ')
        assertTrue(satz, t.contains(satz))
        assertTrue(t.contains(ExportTexte.text(false, "hist.titel")))
        // Period lines with median and range of the same period
        val z = h.zeitraeume.first()
        val erwartet = ExportTexte.text(false, "hist.jahre", listOf(z.jahre.toString())) + ": median " + Fmt.num(z.median, 2) + "×"
        assertTrue(erwartet, t.any { it.startsWith(erwartet) })
    }

    @Test fun lowRankMeansCheaperThan() {
        assertEquals(92.0, Historie078.rankStatement(8.0).anteil, 1e-9)
        assertFalse(Historie078.rankStatement(8.0).teurer)
        // The series for the low rank: today's price is below almost all earlier weeks
        val q = quelle(Art.KGV)
        val niedrig = Historie078.historyOf(Art.KGV, q.basen, q.kurse, q.faktor, q.kurs, 2.0)!!
        assertTrue(niedrig.rang!! < 50.0)
        val h = bandExportData(SpannenQuelle(Art.KGV, niedrig.spanne!!, q.basen, q.kurse, q.faktor, q.kurs, 2.0, null, false, Herkunft.YAHOO, null), null)!!
        val t = textsOf(ExportDaten("TST", "T", historie = listOf(h)))
        assertTrue(t.any { it.startsWith("Heute günstiger als in ") && it.endsWith(" der Wochen") })
    }

    @Test fun withoutTodayValueReasonIsShownAndNoRank() {
        // Loss in the last quarters: the P/E cannot be assessed today, the past range remains
        val b = valuationBases(verlust = true)
        val q0 = quelle(Art.KGV, valuationBases())
        val s = Historie078.historyOf(Art.KGV, b, kurse, 1.0, kurse.last().close, null)!!
        assertTrue(s.veraltet)
        val q = SpannenQuelle(Art.KGV, s.spanne!!, b, kurse, 1.0, kurse.last().close, q0.heute, null, false, Herkunft.YAHOO, null)
        val h = bandExportData(q, null)!!
        assertNull(h.heute)
        assertNull(h.rang)
        val t = textsOf(ExportDaten("TST", "T", historie = listOf(h)))
        assertTrue(t.contains(ExportTexte.text(true, "hist.keine")))
        assertTrue(t.none { it.startsWith("Heute teurer") || it.startsWith("Heute günstiger") })
    }

    @Test fun chapterValueAppearsOnlyOnDeviation() {
        val q = quelle(Art.KGV)
        val heute = q.heute
        assertNull(bandExportData(q, heute * 1.1)!!.kapitelWert)
        assertNotNull(bandExportData(q, heute * 2.0)!!.kapitelWert)
        val t = textsOf(ExportDaten("TST", "T", historie = listOf(bandExportData(q, heute * 2.0)!!)))
        assertTrue(t.any { it.startsWith("KGV: Das Kapitel Bewertung nennt ") })
    }

    @Test fun allFiveMultiplesHaveNameInBothLanguages() {
        for (art in Art.entries) for (de in listOf(true, false)) assertTrue(ExportTexte.text(de, "hist." + art.name).isNotBlank())
    }
}
