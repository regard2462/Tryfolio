package app.tryfolio.engine

import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.engine.FinderVorlagen.Pruefung
import app.tryfolio.market.AchtK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Signal clustering as a cross filter in the stock finder (templates 44 and 45) and the sources buyback, new shares and NT 10-K of the flag.
class Fassung088W2FinderSignaleTest {
    private val jetzt = 1_800_000_000_000L

    private fun daten(
        insider: Int?, note: Double?, leer: Double? = null, leerTrend: Double? = null, rueckkauf: Double? = null, boersenwert: Double = 2e9,
    ) = Aktienfinder.Daten(
        "A", "A", boersenwert = boersenwert, insider = insider, note = note, leer = leer, mitDetails = true,
        werte = listOfNotNull(leerTrend?.let { Feld.LEER_TREND to it }, rueckkauf?.let { Feld.RUECKKAUF_BETRAG to it }).toMap(),
    )

    private fun pruefung(vorlage: String, d: Aktienfinder.Daten): Pruefung {
        val v = FinderVorlagen.vorlage(vorlage)!!
        return FinderRaster.pruefen(listOf(d), v.grenzen, v, jetzt).getValue(d.symbol)
    }

    @Test fun vorlagenSindDaMitFortlaufenderNummer() {
        assertEquals(44, FinderVorlagen.vorlage("SIGNALE_DAFUER")!!.nummer)
        assertEquals(45, FinderVorlagen.vorlage("SIGNALE_DAGEGEN")!!.nummer)
        assertEquals(FinderVorlagen.VORLAGEN.size, FinderVorlagen.VORLAGEN.map { it.nummer }.distinct().size)
    }

    @Test fun dafuerBrauchtDreiVonVierQuellen() {
        // Four of four: insider buying, falling short sales, buyback 1.5 % of market value, analysts say buy
        assertEquals(Pruefung.JA, pruefung("SIGNALE_DAFUER", daten(40, 1.8, leerTrend = -10.0, rueckkauf = 3e7)))
        // Three of four are enough
        assertEquals(Pruefung.JA, pruefung("SIGNALE_DAFUER", daten(40, 1.8, leerTrend = -10.0, rueckkauf = 1e6)))
        // Two of four are not
        assertEquals(Pruefung.NEIN, pruefung("SIGNALE_DAFUER", daten(40, 3.5, leerTrend = -10.0, rueckkauf = 1e6)))
    }

    @Test fun dafuerPrueftSchwellenAnDerGrenze() {
        // Buyback exactly 1 % of market value, insiders exactly 30, rating exactly 2.0
        assertEquals(Pruefung.JA, pruefung("SIGNALE_DAFUER", daten(30, 2.0, rueckkauf = 2e7)))
        assertEquals(Pruefung.NEIN, pruefung("SIGNALE_DAFUER", daten(29, 2.1, rueckkauf = 2e7)))
    }

    @Test fun dafuerMitBoersenwertUnterGrenzeFaelltRaus() {
        assertEquals(Pruefung.NEIN, pruefung("SIGNALE_DAFUER", daten(40, 1.8, leerTrend = -10.0, rueckkauf = 3e6, boersenwert = 1e8)))
    }

    @Test fun dagegenBrauchtAlleDreiQuellen() {
        assertEquals(Pruefung.JA, pruefung("SIGNALE_DAGEGEN", daten(-40, 3.2, leer = 12.0)))
        assertEquals(Pruefung.NEIN, pruefung("SIGNALE_DAGEGEN", daten(-40, 3.2, leer = 5.0)))
        assertEquals(Pruefung.NEIN, pruefung("SIGNALE_DAGEGEN", daten(-20, 3.2, leer = 12.0)))
        assertEquals(Pruefung.NEIN, pruefung("SIGNALE_DAGEGEN", daten(-40, 2.5, leer = 12.0)))
    }

    @Test fun nurUsUndUnvollstaendigGekennzeichnet() {
        for (id in listOf("SIGNALE_DAFUER", "SIGNALE_DAGEGEN")) {
            val v = FinderVorlagen.vorlage(id)!!
            assertTrue(v.nurUs)
            assertTrue(v.unvollstaendig)
        }
    }

    @Test fun leerTrendIstEinzelabrufFeld() {
        assertEquals(FinderVorlagen.Stufe.EINZEL, Feld.LEER_TREND.stufe)
        assertEquals(-10.0, FinderVorlagen.wert(daten(1, 1.0, leerTrend = -10.0), Feld.LEER_TREND)!!, 1e-9)
        assertNull(FinderVorlagen.wert(daten(1, 1.0), Feld.LEER_TREND))
    }

    // ---- sources of the flag

    private val heute = LocalDate.of(2026, 12, 8).toEpochDay()

    private fun w(art: AchtK.Art, tag: String, detail: AchtK.Detail? = null) = AchtK.Warnzeichen(art, tag, AchtK.Rolle.KEINE, "0001-$tag", "a.htm", detail)

    @Test fun achtkSignaleTeilenInWarnzeichenUndKapital() {
        val l = SignalHaeufung.achtkSignale(
            listOf(
                w(AchtK.Art.INSOLVENZ, "2026-11-20"),
                w(AchtK.Art.VERSPAETET, "2026-11-25"),
                w(AchtK.Art.AKTIENANGEBOT, "2026-11-28"),
                w(AchtK.Art.SHELF, "2026-11-29"),
                w(AchtK.Art.PRUEFER, "2026-11-30"),
                w(AchtK.Art.MITARBEITERAKTIEN, "2026-11-30"),
                w(AchtK.Art.INSOLVENZ, "kaputt"),
            ),
        )
        assertEquals(2, l.count { it.gruppe == SignalHaeufung.Gruppe.WARNZEICHEN })
        assertEquals(2, l.count { it.gruppe == SignalHaeufung.Gruppe.KAPITAL })
        assertTrue(l.all { it.richtung == -1 })
        assertEquals(4, l.size)
    }

    @Test fun rueckkaufUndSinkendeLeerverkaeufeZaehlenDafuer() {
        assertNotNull(SignalHaeufung.rueckkaufSignal(0.01, heute))
        assertNull(SignalHaeufung.rueckkaufSignal(0.0099, heute))
        assertNull(SignalHaeufung.rueckkaufSignal(Double.NaN, heute))
        val l = listOfNotNull(
            SignalHaeufung.rueckkaufSignal(0.02, heute), SignalHaeufung.leerSignal(1, true, heute),
            SignalHaeufung.stufenSignal(2, 0, heute),
        )
        val h = SignalHaeufung.rechnen(l, heute)!!
        assertEquals(1, h.richtung)
        assertEquals(3, h.quellen)
        assertTrue(h.teile.all { it.aktuell })
    }

    @Test fun dagegenMitNtMeldungNeuenAktienUndInsidern() {
        val achtk = SignalHaeufung.achtkSignale(
            listOf(w(AchtK.Art.VERSPAETET, "2026-12-01"), w(AchtK.Art.AKTIENANGEBOT, "2026-11-30")),
        )
        val ins = SignalHaeufung.Signal(SignalHaeufung.Gruppe.INSIDER, -1, heute - 3)
        val h = SignalHaeufung.rechnen(achtk + ins, heute)!!
        assertEquals(-1, h.richtung)
        assertEquals(setOf(SignalHaeufung.Gruppe.WARNZEICHEN, SignalHaeufung.Gruppe.KAPITAL, SignalHaeufung.Gruppe.INSIDER), h.teile.map { it.gruppe }.toSet())
    }
}
