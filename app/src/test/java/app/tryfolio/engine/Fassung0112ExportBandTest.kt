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
import app.tryfolio.ui.bandDaten
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.sin

// 0.86: Der Bericht zeigt dieselben Zahlen wie die Karte "Bewertung gegen die eigene Geschichte" (Median, Spanne, Rang, Zeitraum,
// Berichte, KBV). Erfundene Reihe, ohne Netz.
class Fassung0112ExportBandTest {

    @After fun zurueck() { I18n.lang = Lang.DE }

    private fun tag(s: String) = LocalDate.parse(s).toEpochDay()

    // Wochenkurse von 2014 bis Ende 2024 mit langsamer Welle um 100
    private val kurse: List<Candle> by lazy {
        val start = tag("2014-01-06")
        (0 until 570).map { i ->
            val v = 100.0 + 25.0 * sin(i / 40.0) + i * 0.08
            Candle((start + i * 7L) * 86_400_000L, v, v, v, v)
        }
    }

    // Vierteljahre 2013 bis 2024, Gewinn, Umsatz und Eigenkapital wachsen langsam; mit Verlust in den letzten drei Vierteljahren, wenn verlust
    private fun basen(verlust: Boolean = false): List<Basis> {
        val tage = (2013..2024).flatMap { j -> listOf("03-31", "06-30", "09-30", "12-31").map { tag("$j-$it") } }
        return tage.mapIndexed { i, t ->
            val eps = if (verlust && i >= tage.size - 3) -0.5 else 4.0 + i * 0.05
            Basis(t, eps, 90_000.0 + i * 800.0, 20_000.0 + i * 100.0, 25_000.0 + i * 150.0, 1000.0, 9_000.0, 6_000.0, t + 30, 60_000.0 + i * 700.0)
        }
    }

    private fun quelle(art: Art, basen: List<Basis> = basen()): SpannenQuelle {
        val letzteKurs = kurse.last().close
        val letzte = basen.lastOrNull { Historie078.vielfach(art, it, letzteKurs) != null }!!
        val heute = Historie078.vielfach(art, letzte, letzteKurs)
        val s = Historie078.verlauf(art, basen, kurse, 1.0, letzteKurs, heute)!!.spanne!!
        return SpannenQuelle(art, s, basen, kurse, 1.0, letzteKurs, heute ?: s.heute, null, false, Herkunft.YAHOO, null)
    }

    private fun texte(d: ExportDaten, de: Boolean = true) = ExportBericht.bericht(d, de).flatMap { s -> s.befehle.filterIsInstance<SeitenText>().map { it.text } }

    private fun nk(art: Art) = if (art == Art.KGV) 2 else 1

    @Test fun exportUndKarteLiefernDieselbenZahlen() {
        I18n.lang = Lang.DE
        for (art in Art.entries) {
            val q = quelle(art)
            // Die Karte beim Oeffnen: ganze Reihe, nichts ausgeblendet
            val karte = Historie078.verlauf(art, q.basen, q.kurse, q.faktor, q.kurs, q.heute)!!
            val ks = karte.spanne!!
            val h = bandDaten(q, null)!!
            assertEquals(art.name, h.art)
            assertEquals(ks.median, h.median!!, 0.0)
            assertEquals(ks.unten, h.unten!!, 0.0)
            assertEquals(ks.oben, h.oben!!, 0.0)
            assertEquals(ks.heute, h.heute!!, 0.0)
            assertEquals(karte.rang!!, h.rang!!, 0.0)
            assertEquals(ks.n, h.berichte)
            assertEquals(karte.raster.map { it.wert }, h.werte)
            // Zeitraeume: genau die, die die Karte anbietet, mit deren Median, Spanne und Rang
            val angebot = Historie078.fensterAngebot(karte.raster.last().tag - karte.raster.first().tag)
            assertEquals(angebot, h.zeitraeume.map { it.jahre })
            for (z in h.zeitraeume) {
                val v = Historie078.verlauf(art, q.basen, q.kurse, q.faktor, q.kurs, q.heute, emptySet(), z.jahre)!!
                assertEquals(v.spanne!!.median, z.median, 0.0)
                assertEquals(v.spanne!!.unten, z.unten, 0.0)
                assertEquals(v.spanne!!.oben, z.oben, 0.0)
                assertEquals(v.rang!!, z.rang!!, 0.0)
            }
        }
    }

    @Test fun diePdfZeilenSindDieTexteDerKarte() {
        I18n.lang = Lang.DE
        for (art in listOf(Art.KGV, Art.KBV, Art.EV_EBITDA)) {
            val q = quelle(art)
            val h = bandDaten(q, null)!!
            val s = q.spanne.let { Historie078.verlauf(art, q.basen, q.kurse, q.faktor, q.kurs, q.heute)!!.spanne!! }
            fun mal(v: Double) = Fmt.num(v, nk(art)) + "×"
            val t = texte(ExportDaten("TST", "T", historie = listOf(h)))
            // Median und Meist-zwischen-Zeile: das Wort der Karte
            assertTrue(t.contains("Median " + mal(s.median)))
            assertTrue(t.contains(S.hqBand(mal(s.unten), mal(s.oben))))
            assertTrue(t.contains("heute " + mal(s.heute)))
            // Seit und Zahl der Berichte
            assertTrue(t.contains(S.hqBereich(LocalDate.ofEpochDay(s.von).year.toString(), s.n)))
            // Rang: Bezeichnung und Wert der Zeile auf der Karte, zusammen ein Satz
            val a = Historie078.rangAussage(Historie078.verlauf(art, q.basen, q.kurse, q.faktor, q.kurs, q.heute)!!.rang!!)
            val karteSatz = (Finanz084Texte.t(if (a.teurer) "band.rang.teurer" else "band.rang.guenstiger") + " " + Finanz084Texte.t("band.rang.wert", Fmt.pct(a.anteil, 0))).replace('\u00a0', ' ')
            assertTrue(karteSatz, t.contains(karteSatz))
        }
    }

    @Test fun rangSatzUndZeitraeumeStehenAuchEnglisch() {
        I18n.lang = Lang.EN
        val q = quelle(Art.KGV)
        val h = bandDaten(q, null)!!
        val t = texte(ExportDaten("TST", "T", historie = listOf(h)), false)
        val a = Historie078.rangAussage(h.rang!!)
        val satz = (Finanz084Texte.t(if (a.teurer) "band.rang.teurer" else "band.rang.guenstiger") + " " + Finanz084Texte.t("band.rang.wert", Fmt.pct(a.anteil, 0))).replace('\u00a0', ' ')
        assertTrue(satz, t.contains(satz))
        assertTrue(t.contains(ExportTexte.text(false, "hist.titel")))
        // Zeitraumzeilen mit Median und Spanne desselben Zeitraums
        val z = h.zeitraeume.first()
        val erwartet = ExportTexte.text(false, "hist.jahre", listOf(z.jahre.toString())) + ": median " + Fmt.num(z.median, 2) + "×"
        assertTrue(erwartet, t.any { it.startsWith(erwartet) })
    }

    @Test fun niedrigerRangHeisstGuenstigerAls() {
        assertEquals(92.0, Historie078.rangAussage(8.0).anteil, 1e-9)
        assertFalse(Historie078.rangAussage(8.0).teurer)
        // Die Reihe fuer den niedrigen Rang: der Kurs von heute liegt unter fast allen frueheren Wochen
        val q = quelle(Art.KGV)
        val niedrig = Historie078.verlauf(Art.KGV, q.basen, q.kurse, q.faktor, q.kurs, 2.0)!!
        assertTrue(niedrig.rang!! < 50.0)
        val h = bandDaten(SpannenQuelle(Art.KGV, niedrig.spanne!!, q.basen, q.kurse, q.faktor, q.kurs, 2.0, null, false, Herkunft.YAHOO, null), null)!!
        val t = texte(ExportDaten("TST", "T", historie = listOf(h)))
        assertTrue(t.any { it.startsWith("Heute günstiger als in ") && it.endsWith(" der Wochen") })
    }

    @Test fun ohneHeutigenWertStehtDerGrundUndKeinRang() {
        // Verlust in den letzten Vierteljahren: das KGV ist heute nicht bewertbar, die Spanne der Vergangenheit bleibt
        val b = basen(verlust = true)
        val q0 = quelle(Art.KGV, basen())
        val s = Historie078.verlauf(Art.KGV, b, kurse, 1.0, kurse.last().close, null)!!
        assertTrue(s.veraltet)
        val q = SpannenQuelle(Art.KGV, s.spanne!!, b, kurse, 1.0, kurse.last().close, q0.heute, null, false, Herkunft.YAHOO, null)
        val h = bandDaten(q, null)!!
        assertNull(h.heute)
        assertNull(h.rang)
        val t = texte(ExportDaten("TST", "T", historie = listOf(h)))
        assertTrue(t.contains(ExportTexte.text(true, "hist.keine")))
        assertTrue(t.none { it.startsWith("Heute teurer") || it.startsWith("Heute günstiger") })
    }

    @Test fun kapitelWertErscheintNurBeiAbweichung() {
        val q = quelle(Art.KGV)
        val heute = q.heute
        assertNull(bandDaten(q, heute * 1.1)!!.kapitelWert)
        assertNotNull(bandDaten(q, heute * 2.0)!!.kapitelWert)
        val t = texte(ExportDaten("TST", "T", historie = listOf(bandDaten(q, heute * 2.0)!!)))
        assertTrue(t.any { it.startsWith("KGV: Das Kapitel Bewertung nennt ") })
    }

    @Test fun allesFuenfVielfachenHabenEinenNamenBeiderSprachen() {
        for (art in Art.entries) for (de in listOf(true, false)) assertTrue(ExportTexte.text(de, "hist." + art.name).isNotBlank())
    }
}
