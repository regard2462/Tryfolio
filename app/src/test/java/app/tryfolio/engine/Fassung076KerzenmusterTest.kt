package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Settings
import app.tryfolio.engine.Indikatoren.Deutung
import app.tryfolio.ui.INDIKATOREN
import app.tryfolio.ui.IndikatorReihen
import app.tryfolio.ui.indikatorSchalten
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.76: candlestick patterns in the indicator view, overall direction, golden/death cross.
class Fassung076KerzenmusterTest {

    private val TAG0 = 20_000L

    private fun tage(n: Int) = List(n) { TAG0 + it }

    private fun kerzenAus(schluss: List<Double>, umsatz: Double = 0.0) = schluss.mapIndexed { i, c ->
        Candle((TAG0 + i) * 86_400_000L + 14 * 3_600_000L, c, c + 1, c - 1, c, umsatz)
    }

    // 300 days at 100, then 100 days with +2 per day: the 50-day line rises above the 200-day line on day 300.
    private fun flachDannSteigend(): List<Double> = List(300) { 100.0 } + List(100) { 100.0 + 2.0 * (it + 1) }

    // ---- Golden/death cross ----

    @Test fun genauEinGoldenCrossAmBekanntenTag() {
        val s = flachDannSteigend()
        val k = Indikatoren.alleKreuzungen(Indikatoren.sma(s, 50), Indikatoren.sma(s, 200))
        assertEquals(listOf(300 to true), k)
        val d = Indikatoren.kreuzDeutung(tage(s.size), Indikatoren.sma(s, 50), Indikatoren.sma(s, 200))!!
        assertEquals("kreuz", d.art)
        assertEquals("golden", d.lage)
        assertEquals(1, d.stufe)
        assertEquals(TAG0 + 300, d.kreuzTag)
        assertTrue(d.kreuzAuf)
        // Distance of the lines today: 50 above 200
        assertTrue(d.wert > 0)
        assertEquals(Indikatoren.Tendenz.POSITIV, Indikatoren.tendenz(d))
    }

    @Test fun deathCrossNachGoldenCrossZaehltAlsLetztes() {
        val s = flachDannSteigend() + List(150) { 300.0 - 3.0 * (it + 1) }
        val k = Indikatoren.alleKreuzungen(Indikatoren.sma(s, 50), Indikatoren.sma(s, 200))
        assertEquals(2, k.size)
        assertEquals(true, k[0].second)
        assertEquals(false, k[1].second)
        val d = Indikatoren.kreuzDeutung(tage(s.size), Indikatoren.sma(s, 50), Indikatoren.sma(s, 200))!!
        assertEquals("death", d.lage)
        assertEquals(-1, d.stufe)
        assertEquals(TAG0 + k[1].first, d.kreuzTag)
        assertTrue(d.wert < 0)
    }

    @Test fun keinSignalOhneKreuzung() {
        // Constant: both lines lie on top of each other, nothing crosses
        val flach = List(400) { 100.0 }
        assertTrue(Indikatoren.alleKreuzungen(Indikatoren.sma(flach, 50), Indikatoren.sma(flach, 200)).isEmpty())
        val d = Indikatoren.kreuzDeutung(tage(400), Indikatoren.sma(flach, 50), Indikatoren.sma(flach, 200))!!
        assertEquals("keins", d.lage)
        assertEquals(0, d.stufe)
        assertNull(d.kreuzTag)
        // Constantly rising: the 50 line lies above from the first day of the 200 line on, there was no crossing
        val steigend = List(400) { 100.0 + it }
        assertTrue(Indikatoren.alleKreuzungen(Indikatoren.sma(steigend, 50), Indikatoren.sma(steigend, 200)).isEmpty())
        val sig = IndikatorTreffer.signale("kreuz", flach, flach.map { it + 1 }, flach.map { it - 1 }, emptyList())
        assertTrue(sig.all { it == 0 })
    }

    @Test fun zuKurzeReiheGibtKeineDeutung() {
        val s = List(150) { 100.0 + it % 7 }
        assertNull(Indikatoren.kreuzDeutung(tage(s.size), Indikatoren.sma(s, 50), Indikatoren.sma(s, 200)))
        assertTrue(Indikatoren.alleKreuzungen(Indikatoren.sma(s, 50), Indikatoren.sma(s, 200)).isEmpty())
        assertTrue(Indikatoren.deuten(tage(s.size), s).none { it.art == "kreuz" })
    }

    @Test fun trefferSignalLiegtAmKreuzungstag() {
        val s = flachDannSteigend()
        val sig = IndikatorTreffer.signale("kreuz", s, s.map { it + 1 }, s.map { it - 1 }, emptyList())
        assertEquals(1, sig[300])
        assertEquals(1, sig.count { it != 0 })
        // The page's interpretations contain the cross from 200 days on
        assertTrue(Indikatoren.deuten(tage(s.size), s).any { it.art == "kreuz" && it.lage == "golden" })
    }

    // ---- Overall direction ----

    private fun d(art: String, stufe: Int) = Deutung(art, stufe, "x", 0.0)

    @Test fun leereListeHatKeineGesamtrichtung() {
        assertNull(Gesamtrichtung.berechnen(emptyList()))
    }

    @Test fun gleichgerichteteDoppelungenZaehlenAlsEinSignal() {
        // Three average signals and one Ichimoku, all rising: two signals, not four
        val r = Gesamtrichtung.berechnen(listOf(d("sma50", 1), d("sma200", 1), d("kreuz", 1), d("ichimoku", 1)))!!
        assertEquals(2, r.steigend)
        assertEquals(0, r.fallend)
        assertEquals(0, r.neutral)
        assertEquals(2, r.einheiten.size)
        assertEquals(3, r.einheiten.first { it.schluessel == "durchschnitt" }.mitglieder.size)
        // Five indicators of the same kind weigh no more than one
        val viele = Gesamtrichtung.berechnen(listOf(d("sma20", 1), d("sma50", 1), d("sma200", 1), d("ema20", 1), d("ema50", 1), d("sar", -1)))!!
        assertEquals(1, viele.steigend)
        assertEquals(1, viele.fallend)
        assertEquals(Gesamtrichtung.Wort.OFFEN, viele.wort)
    }

    @Test fun gegenlaeufigeDurchschnitteHeben_sichAuf() {
        // Rising short term, falling long term: the family has no majority and counts as neutral
        val r = Gesamtrichtung.berechnen(listOf(d("sma50", 1), d("sma200", -1)))!!
        assertEquals(0, r.steigend)
        assertEquals(0, r.fallend)
        assertEquals(1, r.neutral)
        // Two of three in the same direction are enough
        val m = Gesamtrichtung.berechnen(listOf(d("sma50", 1), d("sma200", 1), d("kreuz", -1)))!!
        assertEquals(1, m.steigend)
    }

    @Test fun wortAusDemSaldo() {
        fun wort(vararg l: Deutung) = Gesamtrichtung.berechnen(l.toList())!!.wort
        // Different families, one signal each
        assertEquals(Gesamtrichtung.Wort.STEIGEND, wort(d("macd", 1), d("sar", 1), d("ichimoku", 1), d("rsi", 0)))
        assertEquals(Gesamtrichtung.Wort.EHER_STEIGEND, wort(d("macd", 1), d("sar", 1), d("ichimoku", 0), d("kerzen", 0), d("atr", 0)))
        assertEquals(Gesamtrichtung.Wort.OFFEN, wort(d("macd", 1), d("sar", -1), d("ichimoku", 0)))
        assertEquals(Gesamtrichtung.Wort.OFFEN, wort(d("atr", 0), d("rsi", 0)))
        assertEquals(Gesamtrichtung.Wort.EHER_FALLEND, wort(d("macd", -1), d("sar", -1), d("ichimoku", 0), d("kerzen", 0), d("atr", 0)))
        assertEquals(Gesamtrichtung.Wort.FALLEND, wort(d("macd", -1), d("sar", -1), d("ichimoku", -1), d("kerzen", 0)))
    }

    @Test fun ueberkauftUndATRZaehlenNeutral() {
        val r = Gesamtrichtung.berechnen(listOf(d("rsi", 2), d("stoch", 2), d("atr", 2)))!!
        assertEquals(0, r.steigend)
        assertEquals(0, r.fallend)
        assertEquals(2, r.neutral)
        assertEquals(Indikatoren.Tendenz.GEMISCHT, r.einheiten.first { it.schluessel == "zone" }.tendenz)
    }

    @Test fun zusatzIndikatorenAusTageskerzen() {
        val s = List(300) { 100.0 + it }
        val z = Gesamtrichtung.zusatz(s, s.map { it + 1 }, s.map { it - 1 }, List(300) { 1000.0 })
        val arten = z.map { it.art }.toSet()
        // The squeeze only counts after a breakout (0.78)
        assertEquals(Gesamtrichtung.ZUSATZ.toSet() - "squeeze", arten)
        // Steady rise: averages, momentum, trend strength and money flow point up
        for (a in listOf("sma20", "ema20", "ema50", "roc", "adx", "aroon")) assertEquals(a, 1, z.first { it.art == a }.stufe)
        // Close exactly in the middle of the day's range: the money flow is balanced
        assertEquals(0, z.first { it.art == "cmf" }.stufe)
        // Without volumes the volume indicators are missing
        val ohne = Gesamtrichtung.zusatz(s, s.map { it + 1 }, s.map { it - 1 }, List(300) { 0.0 }).map { it.art }
        assertTrue("mfi" !in ohne && "cmf" !in ohne)
        // Too short
        assertTrue(Gesamtrichtung.zusatz(s.take(20), s.take(20), s.take(20), List(20) { 0.0 }).isEmpty())
    }

    @Test fun gesamtrichtungAusDenReihenDerSeite() {
        val r = IndikatorReihen.aus(kerzenAus(List(300) { 100.0 + it }, 1000.0))
        val g = r.gesamt!!
        assertEquals(Gesamtrichtung.Wort.STEIGEND, g.wort)
        assertEquals(0, g.fallend)
        // Averages, bands, zones, volume, momentum, trend strength, Ichimoku, SAR, ATR, candles: one signal each
        val schluessel = g.einheiten.map { it.schluessel }
        assertTrue("durchschnitt" in schluessel && "trendstaerke" in schluessel)
        assertEquals(1, schluessel.count { it == "durchschnitt" })
        // The cross is in the family of averages when there is an interpretation
        assertTrue(r.deutungen.any { it.art == "kreuz" })
    }

    // ---- Candlestick patterns: tapping and jumping to the extended chart ----

    private fun flags(s: Settings) = listOf(
        s.indSma50, s.indSma200, s.indKreuz, s.indBollinger, s.indRsi, s.indStoch, s.indAtr, s.indObv, s.indIchimoku, s.indSar, s.indKerzen, s.indMacd,
    )

    @Test fun jederIndikatorHatSeinenEigenenSchalter() {
        val aus = Settings()
        val geaendert = HashSet<Int>()
        for (k in INDIKATOREN) {
            val an = indikatorSchalten(aus, k)
            val diff = flags(an).indices.filter { flags(an)[it] != flags(aus)[it] }
            assertEquals("Schluessel $k", 1, diff.size)
            assertTrue("Schluessel $k doppelt belegt", geaendert.add(diff.single()))
            // Tapping twice restores the initial state
            assertEquals(flags(aus), flags(indikatorSchalten(an, k)))
        }
        // Candlestick patterns no longer switch the MACD
        val k = indikatorSchalten(aus, "kerzen")
        assertTrue(k.indKerzen)
        assertTrue(!k.indMacd)
        assertEquals(aus, indikatorSchalten(aus, "gibtsnicht"))
    }

    // 30 calm days, six days of decline, then a hammer
    private fun hammerReihe(): List<Candle> {
        val l = ArrayList<DoubleArray>()
        repeat(30) { l += if (it % 2 == 0) doubleArrayOf(100.0, 101.5, 98.5, 101.0) else doubleArrayOf(101.0, 101.5, 98.5, 100.0) }
        var p = 100.0
        repeat(6) { val q = p - 1; l += doubleArrayOf(p, p + 0.3, q - 0.3, q); p = q }
        l += doubleArrayOf(94.0, 94.5, 91.0, 94.5)
        return l.mapIndexed { i, k -> Candle((TAG0 + i) * 86_400_000L + 14 * 3_600_000L, k[0], k[1], k[2], k[3], 0.0) }
    }

    @Test fun kerzenmusterHatEigeneDeutungUndMarke() {
        val r = IndikatorReihen.aus(hammerReihe())
        val dk = r.deutungen.first { it.art == "kerzen" }
        assertEquals("hammer", dk.lage)
        assertEquals(1, dk.stufe)
        val m = r.kerzenMarke!!
        assertEquals("hammer", m.muster)
        assertEquals(1, m.richtung)
        // A hammer is a single candle: first and last day coincide, it is the last trading day
        assertEquals(TAG0 + 36, m.vonTag)
        assertEquals(TAG0 + 36, m.bisTag)
        assertEquals(TAG0 + 36, dk.kreuzTag)
    }

    @Test fun mehrtaegigesMusterMarkiertAlleTage() {
        assertEquals(3, Kerzenmuster.laenge("morgenstern"))
        assertEquals(2, Kerzenmuster.laenge("verschlingen_ab"))
        assertEquals(1, Kerzenmuster.laenge("doji"))
        // Bullish engulfing at the end of the series: two days
        val l = hammerReihe().dropLast(1)
        val ende = Candle((TAG0 + 36) * 86_400_000L + 14 * 3_600_000L, 93.8, 95.7, 93.6, 95.5, 0.0)
        val reihe = l + ende
        val r = IndikatorReihen.aus(reihe)
        val m = r.kerzenMarke!!
        assertEquals("verschlingen_auf", m.muster)
        assertEquals(TAG0 + 35, m.vonTag)
        assertEquals(TAG0 + 36, m.bisTag)
    }

    @Test fun keinMusterKeineMarke() {
        // Calm days with small bodies, no pattern at the end
        val r = IndikatorReihen.aus(hammerReihe().take(30))
        assertNull(r.kerzenMarke)
        assertEquals("keins", r.deutungen.first { it.art == "kerzen" }.lage)
    }

    @Test fun sprungRouteUndZurueck() {
        val m = Kerzenmuster.Marke("morgenstern", 1, 20_100, 20_102)
        val route = ChartSprung.route("BRK-B", m)
        val (kuerzel, muster) = ChartSprung.lesen(route)
        assertEquals("BRK-B", kuerzel)
        assertEquals("morgenstern", muster!!.name)
        assertEquals(20_100L, muster.vonTag)
        assertEquals(20_102L, muster.bisTag)
        // The period is long enough for daily candles and includes the pattern
        val (von, bis) = ChartSprung.zeitraum(muster)
        assertTrue(bis - von > 100)
        assertTrue(von < muster.vonTag && bis > muster.bisTag)
    }

    @Test fun sprungMitSchlechtenAngabenOeffnetNurDenChart() {
        assertEquals("AAPL" to null, ChartSprung.lesen("chart/AAPL").let { it.first to it.second?.name })
        assertNull(ChartSprung.lesen("chart/AAPL?muster=quatsch&von=1&bis=2").second)
        assertNull(ChartSprung.lesen("chart/AAPL?muster=hammer&von=x&bis=2").second)
        assertNull(ChartSprung.lesen("chart/AAPL?muster=hammer&von=5&bis=2").second)
        assertEquals("AAPL", ChartSprung.lesen("chart/AAPL?muster=quatsch").first)
        assertNotNull(ChartSprung.lesen("AAPL?muster=hammer&von=1&bis=2").second)
    }
}
