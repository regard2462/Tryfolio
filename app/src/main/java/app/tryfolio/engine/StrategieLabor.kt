package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.MarketApi
import kotlin.math.E
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

// Strategy lab (since 5.91): simple signal rules on daily candles in review, with spread per side and
// order fee, compared with buy and hold. The signal arises at the day's close, trading happens at the
// open of the next trading day; so no rule knows the price at which it trades. The indicators
// run over the whole series so that they have already settled at the start of the period. No taxes.
object StrategieLabor {

    const val START = 10_000.0
    const val GEBUEHR = 1.0

    // Share of candles in the training period, the rest is the test period.
    const val LERNANTEIL = 0.7

    private const val JAHR_MS = 365.25 * 86_400_000.0

    enum class Art { HALTEN, SMA, KREUZ, RSI, MACD, DONCHIAN, BOLLINGER, RHYTHMUS, MOMENTUM, RSI_KURZ, MONATSWECHSEL, ZIELVOLA }

    // Parameters per type. SMA: length a. KREUZ: short average a, long b. RSI: length n, buy below a,
    // sell above b. DONCHIAN: buy above the high of the last a days, sell below the low of the last b days.
    // BOLLINGER: bands over a days with b standard deviations, buy below the lower band, sell above the middle.
    // RHYTHMUS: invested only in weeks 13 to 15 of the 16-week cycle (counting in Rhythmus16), no parameters.
    // MOMENTUM: invested on the last trading day of the month if the close is above that of a trading days ago.
    // RSI_KURZ: buy above the KURZ_TREND average with RSI(n) below a, sell on a close above average b
    // or after KURZ_TAGE trading days. MONATSWECHSEL: invested from the last trading day of the month to the a-th of the
    // following month. trend (RSI and BOLLINGER only): buy only on a close above the average of this length, 0 = none.
    // monatlich (SMA only): the position changes only on the last trading day of the month.
    // ZIELVOLA: always invested, share = target volatility a (percent per year) divided by the volatility of the last n
    // trading days, at most b percent; own calculation in Zielvolatilitaet.kt (rechnen selects it).
    data class Regel(val art: Art, val a: Int = 0, val b: Int = 0, val n: Int = 0, val trend: Int = 0, val monatlich: Boolean = false)

    const val KURZ_TREND = 200
    const val KURZ_TAGE = 10
    const val TRENDFILTER = 200

    // The lab's rules in fixed order, buy and hold first.
    val REGELN = listOf(
        Regel(Art.HALTEN),
        Regel(Art.SMA, 200),
        Regel(Art.KREUZ, 50, 200),
        Regel(Art.RSI, 30, 70, 14),
        Regel(Art.MACD),
        Regel(Art.DONCHIAN, 20, 10),
        Regel(Art.BOLLINGER, 20, 2),
        Regel(Art.RHYTHMUS),
        Regel(Art.MOMENTUM, 252),
        Regel(Art.RSI_KURZ, 10, 5, 2),
        Regel(Art.MONATSWECHSEL, 3),
        Regel(Art.DONCHIAN, 55, 20),
        Regel(Art.ZIELVOLA, 15, 100, 20),
    )

    // Rules whose line and row appear in the overview only after expanding.
    val ZUSATZ: Set<Regel> = REGELN.drop(8).toSet()

    // Exit in addition to the rule's sell signal. STOPP: wert percent below the entry. TRAILING: wert times
    // ATR(ATR_TAGE) below the highest close since entry, only rises. ZEIT: after wert trading days. ZIEL: profit
    // of wert times the distance to the stop, which is ZIEL_STOPP percent below the entry.
    enum class AusstiegArt { REGEL, STOPP, TRAILING, ZEIT, ZIEL }

    data class Ausstieg(val art: AusstiegArt = AusstiegArt.REGEL, val wert: Int = 0)

    const val ATR_TAGE = 20
    const val ZIEL_STOPP = 8

    val REGELAUSSTIEG = Ausstieg()

    val AUSSTIEGE = listOf(REGELAUSSTIEG) +
        listOf(5, 8, 10, 15).map { Ausstieg(AusstiegArt.STOPP, it) } +
        listOf(2, 3, 4).map { Ausstieg(AusstiegArt.TRAILING, it) } +
        listOf(5, 10, 20).map { Ausstieg(AusstiegArt.ZEIT, it) } +
        listOf(2, 3).map { Ausstieg(AusstiegArt.ZIEL, it) }

    // A buy with its sell: timestamps of the candles, result after costs as a share of the stake, holding period
    // in trading days. offen: still held at the end of the period, valued at the closing price.
    data class Geschaeft(val einstieg: Long, val ausstieg: Long, val ergebnis: Double, val tage: Int, val offen: Boolean = false)

    // Metrics per trade with the same terms as for one's own sales (Risiko.bilanz), results as
    // share of the stake. verhaeltnis: average gain divided by average loss. haltedauer: average in trading days.
    // verlustserie: most losing trades in a row.
    data class Kennzahlen(val bilanz: Risiko.Verkaeufe, val verhaeltnis: Double?, val haltedauer: Double, val verlustserie: Int)

    fun metricsFor(g: List<Geschaeft>): Kennzahlen? {
        val b = Risiko.balanceOf(g.map { it.ergebnis }, 0.0, 1) ?: return null
        val gewinn = b.mittelGewinn
        val verlust = b.mittelVerlust
        var serie = 0
        var laengste = 0
        for (x in g) {
            serie = if (x.ergebnis < 0) serie + 1 else 0
            laengste = max(laengste, serie)
        }
        return Kennzahlen(b, if (gewinn != null && verlust != null && verlust < 0) gewinn / -verlust else null, g.map { it.tage }.average(), laengste)
    }

    // spreadBps: full spread between bid and ask price in basis points, as in the settings.
    data class Kosten(val spreadBps: Double = 0.0, val gebuehr: Double = GEBUEHR)

    // renditeJahr, maxRueckgang, treffer and imMarkt as a fraction (0.1 = 10 %). renditen: change of
    // the portfolio value per trading day. sharpe per trading day (mean divided by standard deviation, without interest).
    data class Ergebnis(
        val endwert: Double,
        val renditeJahr: Double?,
        val maxRueckgang: Double,
        val trades: Int,
        val treffer: Double?,
        val imMarkt: Double,
        val verlauf: List<Pair<Long, Double>>,
        val renditen: List<Double>,
        val sharpe: Double,
        val jahre: Double,
        // Trades in chronological order; empty in the light calculation
        val geschaefte: List<Geschaeft> = emptyList(),
    )

    // Prices with cached indicators so that many variants compute quickly.
    // signal: security on which the rules form their signal, if it is not the traded one. ausweich: security that is
    // held instead of cash on „Signal aus“ (signal off). Both lie on the same trading days as kerzen (engine/Taktik.kt).
    class Daten(val kerzen: List<Candle>, val signal: Daten? = null, val ausweich: Daten? = null) {
        init {
            require(signal == null || signal.kerzen.size == kerzen.size)
            require(ausweich == null || ausweich.kerzen.size == kerzen.size)
        }

        val schluss: List<Double> = kerzen.map { it.close }
        val hoch: List<Double> = kerzen.map { if (it.high.isFinite() && it.high > 0) it.high else it.close }
        val tief: List<Double> = kerzen.map { if (it.low.isFinite() && it.low > 0) it.low else it.close }
        private val smaSpeicher = HashMap<Int, List<Double?>>()
        private val rsiSpeicher = HashMap<Int, List<Double?>>()
        private val donchianSpeicher = HashMap<Int, Indikatoren.Baender>()
        private val bollingerSpeicher = HashMap<Pair<Int, Int>, Indikatoren.Baender>()
        private val atrSpeicher = HashMap<Int, List<Double?>>()
        val macd: Indikatoren.Macd by lazy { Indikatoren.macd(schluss) }

        // Month per trading day (year times 12 plus month), plus the next two weekdays after the last candle. The
        // trading calendar is fixed in advance; the month rules may know it, but not the prices of those days.
        private val monate: IntArray by lazy {
            val n = kerzen.size
            val m = IntArray(n + 2)
            fun operandNumber(tag: Long): Int = monthAndYear(tag * 86_400_000L).let { it.second * 12 + it.first }
            for (i in 0 until n) m[i] = operandNumber(kerzen[i].t.floorDiv(86_400_000L))
            var tag = if (n > 0) kerzen[n - 1].t.floorDiv(86_400_000L) else 0L
            for (j in 0 until 2) {
                tag++
                // Day 0 (1.1.1970) was a Thursday: 5 and 6 are Saturday and Sunday
                while ((tag + 3).mod(7L) >= 5) tag++
                m[n + j] = operandNumber(tag)
            }
            m
        }

        // Position of each trading day within its month (1 = first); 0 in the partial first month of the series.
        private val stellen: IntArray by lazy {
            val s = IntArray(monate.size)
            for (i in 1 until s.size) s[i] = if (monate[i] != monate[i - 1]) 1 else if (s[i - 1] > 0) s[i - 1] + 1 else 0
            s
        }

        // Day i (up to one position past the last candle) is the last trading day of its month.
        fun isMonthEnd(i: Int): Boolean = monate[i] != monate[i + 1]

        // Day i is among the first k trading days of its month.
        fun isMonthStart(i: Int, k: Int): Boolean = stellen[i] in 1..k

        fun atr(n: Int): List<Double?> = atrSpeicher.getOrPut(n) { Indikatoren.atr(hoch, tief, schluss, n) }

        fun sma(n: Int): List<Double?> = smaSpeicher.getOrPut(n) { Indikatoren.sma(schluss, n) }
        fun rsi(n: Int): List<Double?> = rsiSpeicher.getOrPut(n) { Indikatoren.rsi(schluss, n) }
        fun donchian(n: Int): Indikatoren.Baender = donchianSpeicher.getOrPut(n) { Indikatoren.donchian(hoch, tief, n) }
        fun bollinger(n: Int, k: Int): Indikatoren.Baender = bollingerSpeicher.getOrPut(n to k) { Indikatoren.bollinger(schluss, n, k.toDouble()) }

        // Execution price on day i: open, without it the close.
        fun openingPrice(i: Int): Double = kerzen[i].open.takeIf { it.isFinite() && it > 0 } ?: kerzen[i].close
    }

    // Desired position after the close of each day: true = invested.
    fun targetOf(d: Daten, r: Regel): BooleanArray {
        d.signal?.let { return targetOf(it, r) }
        val n = d.schluss.size
        val z = BooleanArray(n)
        var drin = false
        var seit = 0
        for (i in 0 until n) {
            val c = d.schluss[i]
            // Buy only above the long average if the rule carries the trend filter
            val imTrend = r.trend <= 0 || d.sma(r.trend)[i]?.let { c > it } == true
            drin = when (r.art) {
                Art.HALTEN -> true
                Art.SMA -> if (r.monatlich && !d.isMonthEnd(i)) drin else d.sma(r.a)[i]?.let { c > it } ?: false
                Art.KREUZ -> {
                    val k = d.sma(r.a)[i]
                    val l = d.sma(r.b)[i]
                    k != null && l != null && k > l
                }
                Art.RSI -> {
                    val x = d.rsi(r.n)[i]
                    when {
                        x == null -> drin
                        !drin && x < r.a && imTrend -> true
                        drin && x > r.b -> false
                        else -> drin
                    }
                }
                Art.MACD -> {
                    val m = d.macd.linie[i]
                    val s = d.macd.signal[i]
                    m != null && s != null && m > s
                }
                Art.DONCHIAN -> {
                    // High and low of the days before, without today's
                    val o = if (i > 0) d.donchian(r.a).oben[i - 1] else null
                    val u = if (i > 0) d.donchian(r.b).unten[i - 1] else null
                    when {
                        !drin && o != null && c > o -> true
                        drin && u != null && c < u -> false
                        else -> drin
                    }
                }
                Art.BOLLINGER -> {
                    val b = d.bollinger(r.a, r.b)
                    val u = b.unten[i]
                    val m = b.mitte[i]
                    when {
                        !drin && u != null && c < u && imTrend -> true
                        drin && m != null && c > m -> false
                        else -> drin
                    }
                }
                Art.RHYTHMUS -> {
                    // Invested if the next trading day falls in weeks 13 to 15. The calendar is
                    // fixed in advance; after the last candle the next weekday applies.
                    var naechster = Math.floorDiv(d.kerzen[i].t, 86_400_000L) + 1
                    if (i + 1 < n) naechster = Math.floorDiv(d.kerzen[i + 1].t, 86_400_000L)
                    else while (Math.floorMod(naechster - Rhythmus16.ANKER, 7L) >= 5) naechster++
                    Rhythmus16.weekOf(naechster) in Rhythmus16.INVESTIERT
                }
                Art.MOMENTUM -> if (!d.isMonthEnd(i)) drin else i >= r.a && c > d.schluss[i - r.a]
                Art.RSI_KURZ -> {
                    val x = d.rsi(r.n)[i]
                    val lang = d.sma(KURZ_TREND)[i]
                    val kurz = d.sma(r.b)[i]
                    when {
                        !drin && x != null && lang != null && c > lang && x < r.a -> { seit = i; true }
                        // Bought on the day after the signal: KURZ_TAGE closes later, that many trading days have been held
                        drin && ((kurz != null && c > kurz) || i - seit >= KURZ_TAGE) -> false
                        else -> drin
                    }
                }
                // The next trading day is the last of its month or one of the first a of the following month
                Art.MONATSWECHSEL -> d.isMonthEnd(i + 1) || d.isMonthStart(i + 1, r.a)
                // Always invested; the position size is calculated by Zielvolatilitaet.simulieren
                Art.ZIELVOLA -> true
            }
            z[i] = drin
        }
        return z
    }

    // Plays the rule through in the range from von (inclusive) to bis (exclusive) with fresh starting capital.
    // On day i the position from the previous day's close applies; if it is already „investiert“ (invested) at the start,
    // it buys at the first open. A position open at the end counts at the closing price and as a trade. With leicht=true,
    // verlauf and renditen stay empty so that many variants at once do not fill the memory; drawdown and
    // Sharpe ratio then run along without intermediate lists.
    // ausstieg is added to the rule's sell signal. Stop and target apply from the day of purchase: if
    // the day's low goes below the stop, it sells at the stop, on an open below it at the open; if the day's high reaches the
    // target, at the target, on an open above it at the open. If both happen on the same day, the stop counts. The
    // trailing stop of a day comes from the close and ATR of the days before. The time stop sells at the open.
    // After such an exit, it only buys again once the rule has been out in between and newly switches to
    // invested.
    // With d.ausweich, free money sits in the fallback security: bought at the open of the day on which the traded security
    // is sold (after an intraday stop on the next day), sold at the open of the buy day, each
    // with spread and order fee. Trades, hit rate and time in market count only the traded security.
    fun simulate(
        d: Daten, ziel: BooleanArray, von: Int, bis: Int, kosten: Kosten, start: Double = START, leicht: Boolean = false,
        ausstieg: Ausstieg = REGELAUSSTIEG,
    ): Ergebnis? {
        if (von < 0 || bis > d.schluss.size || bis - von < 2) return null
        val mit = ausstieg.art != AusstiegArt.REGEL
        val atr = if (ausstieg.art == AusstiegArt.TRAILING) d.atr(ATR_TAGE) else null
        val geschaefte = if (leicht) null else ArrayList<Geschaeft>()
        var kaufTag = 0
        var stopp = 0.0
        var zielKurs = 0.0
        var hoechster = 0.0
        var gesperrt = false
        val aus = d.ausweich
        var park = 0.0
        var bar = start
        var stueck = 0.0
        var einsatz = 0.0
        var trades = 0
        var gewinner = 0
        var tageDrin = 0
        val werte = if (leicht) null else DoubleArray(bis - von)
        val renditen = if (leicht) null else ArrayList<Double>(bis - von)
        var wert = start
        var hoechst = start
        var rueckgang = 0.0
        var vorher = start
        var anzahl = 0
        var mittel = 0.0
        var summeQuadrate = 0.0
        for (i in von until bis) {
            val soll = if (i == 0) ziel[0] else ziel[i - 1]
            val p = d.openingPrice(i)
            if (!soll) gesperrt = false
            if (soll && stueck == 0.0) {
                val frei = if (aus != null && park > 0.0) park * Pricing.bid(aus.openingPrice(i), kosten.spreadBps) - kosten.gebuehr else bar
                val geld = frei - kosten.gebuehr
                val kurs = Pricing.ask(p, kosten.spreadBps)
                if (geld > 0 && kurs > 0 && !gesperrt) {
                    stueck = geld / kurs
                    einsatz = frei
                    bar = 0.0
                    park = 0.0
                    trades++
                    kaufTag = i
                    if (mit) {
                        stopp = 0.0
                        zielKurs = 0.0
                        hoechster = p
                        when (ausstieg.art) {
                            AusstiegArt.STOPP -> stopp = p * (1.0 - ausstieg.wert / 100.0)
                            AusstiegArt.TRAILING -> if (i > 0) atr?.get(i - 1)?.let { stopp = p - ausstieg.wert * it }
                            AusstiegArt.ZIEL -> {
                                stopp = p * (1.0 - ZIEL_STOPP / 100.0)
                                zielKurs = p * (1.0 + ausstieg.wert * ZIEL_STOPP / 100.0)
                            }
                            else -> Unit
                        }
                    }
                }
            } else if (stueck > 0 && (!soll || (ausstieg.art == AusstiegArt.ZEIT && i - kaufTag >= ausstieg.wert))) {
                bar = stueck * Pricing.bid(p, kosten.spreadBps) - kosten.gebuehr
                if (bar > einsatz) gewinner++
                geschaefte?.add(Geschaeft(d.kerzen[kaufTag].t, d.kerzen[i].t, bar / einsatz - 1.0, i - kaufTag))
                stueck = 0.0
                gesperrt = soll
            }
            if (aus != null && stueck == 0.0 && bar > kosten.gebuehr) {
                val kurs = Pricing.ask(aus.openingPrice(i), kosten.spreadBps)
                if (kurs > 0) {
                    park += (bar - kosten.gebuehr) / kurs
                    bar = 0.0
                }
            }
            if (mit && stueck > 0) {
                val raus = when {
                    stopp > 0 && d.tief[i] <= stopp -> minOf(stopp, p)
                    zielKurs > 0 && d.hoch[i] >= zielKurs -> max(zielKurs, p)
                    else -> 0.0
                }
                if (raus > 0) {
                    bar = stueck * Pricing.bid(raus, kosten.spreadBps) - kosten.gebuehr
                    if (bar > einsatz) gewinner++
                    geschaefte?.add(Geschaeft(d.kerzen[kaufTag].t, d.kerzen[i].t, bar / einsatz - 1.0, i - kaufTag))
                    stueck = 0.0
                    gesperrt = true
                } else if (atr != null) {
                    hoechster = max(hoechster, d.schluss[i])
                    atr[i]?.let { stopp = max(stopp, hoechster - ausstieg.wert * it) }
                }
            }
            if (stueck > 0) tageDrin++
            wert = bar + stueck * d.schluss[i] + (if (aus != null && park > 0.0) park * aus.schluss[i] else 0.0)
            werte?.set(i - von, wert)
            hoechst = max(hoechst, wert)
            if (hoechst > 0) rueckgang = max(rueckgang, 1.0 - wert / hoechst)
            val r = if (vorher > 0) wert / vorher - 1.0 else 0.0
            renditen?.add(r)
            vorher = wert
            anzahl++
            val abstand = r - mittel
            mittel += abstand / anzahl
            summeQuadrate += abstand * (r - mittel)
        }
        if (stueck > 0) {
            val erloes = stueck * Pricing.bid(d.schluss[bis - 1], kosten.spreadBps) - kosten.gebuehr
            if (erloes > einsatz) gewinner++
            geschaefte?.add(Geschaeft(d.kerzen[kaufTag].t, d.kerzen[bis - 1].t, erloes / einsatz - 1.0, bis - 1 - kaufTag, offen = true))
        }
        val endwert = wert
        val jahre = (d.kerzen[bis - 1].t - d.kerzen[von].t) / JAHR_MS
        val renditeJahr = if (jahre < 0.25) null else if (endwert <= 0) -1.0 else (endwert / start).pow(1.0 / jahre) - 1.0
        val abweichung = if (anzahl > 1) sqrt(summeQuadrate / (anzahl - 1)) else 0.0
        return Ergebnis(
            endwert = endwert,
            renditeJahr = renditeJahr,
            maxRueckgang = rueckgang,
            trades = trades,
            treffer = if (trades > 0) gewinner.toDouble() / trades else null,
            imMarkt = tageDrin.toDouble() / (bis - von),
            verlauf = if (werte == null) emptyList() else (von until bis).map { d.kerzen[it].t to werte[it - von] },
            renditen = renditen ?: emptyList(),
            sharpe = if (anzahl < 2 || abweichung < 1e-12) 0.0 else mittel / abweichung,
            jahre = jahre,
            geschaefte = geschaefte ?: emptyList(),
        )
    }

    // Rules without a sell signal (buy and hold, target volatility): no additional exit, no signal change.
    fun hasNoSignal(r: Regel): Boolean = r.art == Art.HALTEN || r.art == Art.ZIELVOLA

    // Calculation of the rule in the range: target volatility with changing position size, all others via their position z.
    fun calculateIt(d: Daten, r: Regel, z: BooleanArray, von: Int, bis: Int, kosten: Kosten, ausstieg: Ausstieg = REGELAUSSTIEG, leicht: Boolean = false): Ergebnis? =
        if (r.art == Art.ZIELVOLA) Zielvolatilitaet.simulate(d, r, von, bis, kosten, leicht = leicht)
        else simulate(d, z, von, bis, kosten, leicht = leicht, ausstieg = ausstieg)

    // Mean divided by standard deviation per time step; 0 without volatility.
    fun sharpe(r: List<Double>): Double {
        if (r.size < 2) return 0.0
        val m = r.average()
        val sd = sqrt(r.sumOf { (it - m) * (it - m) } / (r.size - 1))
        return if (sd < 1e-12) 0.0 else m / sd
    }

    // Boundary between training and test period in the range from ab to the end.
    fun trainingSplitIndex(ab: Int, n: Int): Int = ab + ((n - ab) * LERNANTEIL).toInt()

    // Significance of a result by number of trades and length of the period. The limits are rules of thumb.
    enum class Aussage { ZU_WENIG, BEGRENZT, BRAUCHBAR }

    const val MIN_GESCHAEFTE = 30
    const val MIN_JAHRE = 5.0
    private const val SEHR_WENIG_GESCHAEFTE = 10
    private const val SEHR_WENIG_JAHRE = 2.0

    fun statementOf(trades: Int, jahre: Double): Aussage = when {
        trades < SEHR_WENIG_GESCHAEFTE || jahre < SEHR_WENIG_JAHRE -> Aussage.ZU_WENIG
        trades < MIN_GESCHAEFTE || jahre < MIN_JAHRE -> Aussage.BEGRENZT
        else -> Aussage.BRAUCHBAR
    }

    fun statementOf(e: Ergebnis): Aussage = statementOf(e.trades, e.jahre)

    // Candles with reinvested distributions (total return). Distributions that make up more than half of the
    // price count as data errors (e.g. pence versus pounds) and do not count. A rule that is not in the market on the
    // ex-date does not get the distribution this way: the factor is in the price, not in the holding.
    fun totalReturnCandles(kerzen: List<Candle>, ausschuettungen: List<MarketApi.DividendEvent>): List<Candle> {
        if (kerzen.isEmpty() || ausschuettungen.isEmpty()) return kerzen
        val brauchbar = ausschuettungen.filter { e ->
            val kurs = Analysis.closeFrom(kerzen, e.exDate)?.close
            kurs != null && e.amount.isFinite() && e.amount > 0 && e.amount < 0.5 * kurs
        }
        return Analysis.accumulating(kerzen, brauchbar)
    }

    data class Bericht(val regel: Regel, val gesamt: Ergebnis, val lern: Ergebnis, val pruef: Ergebnis)

    // All rules from candle ab: whole period, training period (first 70 %) and test period (last 30 %),
    // each part with fresh starting capital. ausstieg applies to all rules except buy and hold.
    fun verify(kerzen: List<Candle>, ab: Int, kosten: Kosten, regeln: List<Regel> = REGELN, ausstieg: Ausstieg = REGELAUSSTIEG): List<Bericht> =
        verify(Daten(kerzen), ab, kosten, regeln, ausstieg)

    fun verify(d: Daten, ab: Int, kosten: Kosten, regeln: List<Regel> = REGELN, ausstieg: Ausstieg = REGELAUSSTIEG): List<Bericht> {
        val n = d.kerzen.size
        if (ab < 0 || n - ab < 20) return emptyList()
        val s = trainingSplitIndex(ab, n)
        return regeln.mapNotNull { r ->
            val z = targetOf(d, r)
            val a = if (hasNoSignal(r)) REGELAUSSTIEG else ausstieg
            val g = calculateIt(d, r, z, ab, n, kosten, a) ?: return@mapNotNull null
            val l = calculateIt(d, r, z, ab, s, kosten, a) ?: return@mapNotNull null
            val p = calculateIt(d, r, z, s, n, kosten, a) ?: return@mapNotNull null
            Bericht(r, g, l, p)
        }
    }

    // Backtest lottery

    enum class Familie { DURCHSCHNITT, KREUZ, RSI, ALLE }

    // Variants of a family: averages 5 to 250 days in steps of five, crosses of a short (5 to 100) and
    // a long average (20 to 250, at least 10 days longer), RSI with 7, 14, 21 days and thresholds 10 to 40
    // resp. 60 to 90.
    fun ruleVariants(f: Familie): List<Regel> = when (f) {
        Familie.DURCHSCHNITT -> (5..250 step 5).map { Regel(Art.SMA, it) }
        Familie.KREUZ -> (5..100 step 5).flatMap { k -> (20..250 step 10).filter { it >= k + 10 }.map { l -> Regel(Art.KREUZ, k, l) } }
        Familie.RSI -> listOf(7, 14, 21).flatMap { n -> (10..40 step 5).flatMap { a -> (60..90 step 5).map { b -> Regel(Art.RSI, a, b, n) } } }
        Familie.ALLE -> ruleVariants(Familie.DURCHSCHNITT) + ruleVariants(Familie.KREUZ) + ruleVariants(Familie.RSI)
    }

    // anzahl: variants tested. dsr: Deflated Sharpe Ratio of the best variant (0 to 1), sr0: expected maximum
    // of the Sharpe ratios from pure chance, both per trading day.
    data class Lotterie(
        val anzahl: Int,
        val beste: Regel,
        val besteLern: Ergebnis,
        val bestePruef: Ergebnis,
        val haltenLern: Ergebnis,
        val haltenPruef: Ergebnis,
        val dsr: Double,
        val sr0: Double,
        // Return per year of each tested variant in the training and in the test period (parameter landscape)
        val zellen: List<Zelle> = emptyList(),
    )

    // Return per year of a variant in the training and in the test period; null if under a quarter of a year.
    data class Zelle(val regel: Regel, val lernJahr: Double?, val pruefJahr: Double?)

    // Neighbours of a variant on the grid of its family: average a +- 5, cross (a +- 5, b +- 10), RSI with
    // equal length n and a +- 5, b +- 5. Only variants that exist in zellen.
    fun neighborsOf(zellen: List<Zelle>, r: Regel): List<Zelle> {
        val kandidaten: List<Regel> = when (r.art) {
            Art.SMA -> listOf(-5, 5).map { r.copy(a = r.a + it) }
            Art.KREUZ -> (-1..1).flatMap { i -> (-1..1).map { j -> r.copy(a = r.a + 5 * i, b = r.b + 10 * j) } }.filter { it != r }
            Art.RSI -> (-1..1).flatMap { i -> (-1..1).map { j -> r.copy(a = r.a + 5 * i, b = r.b + 5 * j) } }.filter { it != r }
            else -> emptyList()
        }
        val nach = zellen.associateBy { it.regel }
        return kandidaten.mapNotNull { nach[it] }
    }

    // Mean lead of the neighbours of the chosen variant over buy and hold (return per year), in the training and
    // in the test period; null without neighbours with a value.
    fun neighborLead(l: Lotterie): Pair<Double?, Double?> {
        val n = neighborsOf(l.zellen, l.beste)
        val lern = n.mapNotNull { z -> z.lernJahr?.let { a -> l.haltenLern.renditeJahr?.let { h -> a - h } } }
        val pruef = n.mapNotNull { z -> z.pruefJahr?.let { a -> l.haltenPruef.renditeJahr?.let { h -> a - h } } }
        return (if (lern.isEmpty()) null else lern.average()) to (if (pruef.isEmpty()) null else pruef.average())
    }

    // Tests all variants in the training period, picks the one with the highest Sharpe ratio and recalculates it in the
    // test period. The variants are computed light (without verlauf and renditen), abbruch is called per variant
    // and can abort the run; only the best variant is computed in full.
    fun runLottery(kerzen: List<Candle>, ab: Int, kosten: Kosten, familie: Familie, abbruch: () -> Unit = {}): Lotterie? =
        runLottery(Daten(kerzen), ab, kosten, familie, abbruch)

    fun runLottery(d: Daten, ab: Int, kosten: Kosten, familie: Familie, abbruch: () -> Unit = {}): Lotterie? {
        val n = d.kerzen.size
        if (ab < 0 || n - ab < 60) return null
        val s = trainingSplitIndex(ab, n)
        val alle = ruleVariants(familie).mapNotNull { r ->
            abbruch()
            val z = targetOf(d, r)
            val l = simulate(d, z, ab, s, kosten, leicht = true) ?: return@mapNotNull null
            Kandidat(r, z, l, simulate(d, z, s, n, kosten, leicht = true)?.renditeJahr)
        }
        if (alle.isEmpty()) return null
        val gewaehlt = alle.maxBy { it.lern.sharpe }
        val beste = gewaehlt.regel
        val z = gewaehlt.ziel
        val lern = simulate(d, z, ab, s, kosten) ?: return null
        val pruef = simulate(d, z, s, n, kosten) ?: return null
        val halten = targetOf(d, Regel(Art.HALTEN))
        val hl = simulate(d, halten, ab, s, kosten) ?: return null
        val hp = simulate(d, halten, s, n, kosten) ?: return null
        val srs = alle.map { it.lern.sharpe }
        val varianz = portfolioVariance(srs)
        val sr0 = expectedMaximum(srs.size, varianz)
        val dsr = deflatedSharpe(lern.sharpe, sr0, lern.renditen.size, skewness(lern.renditen), kurtosis(lern.renditen))
        val zellen = alle.map { Zelle(it.regel, it.lern.renditeJahr, it.pruefJahr) }
        return Lotterie(srs.size, beste, lern, pruef, hl, hp, dsr, sr0, zellen)
    }

    private class Kandidat(val regel: Regel, val ziel: BooleanArray, val lern: Ergebnis, val pruefJahr: Double?)

    // Random comparison: the same rule, shifted cyclically by a random number of days. The pattern of positions
    // keeps time in market and (except at the edge) the number of trades, and loses the link to the prices.
    // verteilung: return per year of the shifted variants, ascending. anteilBesser: share of the shifted
    // variants with at least the return of the rule.
    class Zufallsvergleich(
        val regelJahr: Double,
        val haltenJahr: Double?,
        val verteilung: DoubleArray,
        val anteilBesser: Double,
        val imMarkt: Double,
        val trades: Int,
        val laeufe: Int,
    )

    // Writes the positions of the range start to bis (exclusive), shifted by v days, into puffer. On day i the
    // position ziel[i - 1] applies; the positions of days start to bis - 1 rotate in a circle. start must be at least 1.
    internal fun shiftSignals(ziel: BooleanArray, puffer: BooleanArray, start: Int, bis: Int, v: Int) {
        val m = bis - start
        for (i in start until bis) puffer[i - 1] = ziel[start - 1 + (i - start + v) % m]
    }

    // Shifts by at least one tenth and at most nine tenths of the period, so that no variant equals the
    // rule itself. Null with fewer than 500 days or without a return per year. Repeatable with a fixed
    // seed; abbruch is called per run.
    fun randomComparison(
        d: Daten, ziel: BooleanArray, von: Int, bis: Int, kosten: Kosten,
        laeufe: Int = 1000, seed: Long = 11L, abbruch: () -> Unit = {},
    ): Zufallsvergleich? {
        val start = max(von, 1)
        if (bis > d.schluss.size || ziel.size < d.schluss.size) return null
        val m = bis - start
        if (m < 500) return null
        val regel = simulate(d, ziel, start, bis, kosten, leicht = true) ?: return null
        val regelJahr = regel.renditeJahr ?: return null
        val halten = simulate(d, BooleanArray(d.schluss.size) { true }, start, bis, kosten, leicht = true)?.renditeJahr
        val rng = PortfolioTools.Rng(seed)
        val puffer = BooleanArray(d.schluss.size)
        val unter = m / 10
        val spanne = m - 2 * unter
        val werte = DoubleArray(laeufe)
        var n = 0
        repeat(laeufe) {
            abbruch()
            val v = unter + (rng.nextDouble() * spanne).toInt().coerceIn(0, spanne - 1)
            shiftSignals(ziel, puffer, start, bis, v)
            simulate(d, puffer, start, bis, kosten, leicht = true)?.renditeJahr?.let { werte[n++] = it }
        }
        if (n == 0) return null
        val sortiert = werte.copyOf(n).also { it.sort() }
        val besser = sortiert.count { it >= regelJahr - 1e-12 }
        return Zufallsvergleich(regelJahr, halten, sortiert, besser.toDouble() / n, regel.imMarkt, regel.trades, n)
    }

    // Walk-forward: from a training window the variant with the highest Sharpe ratio is chosen, it trades
    // the following test year, then the window moves forward. The signal from the close of the last training day leads to
    // the trade on the first day of the test year; so the choice knows nothing from the test period.
    // lern: chosen variant in the training window, pruef and halten: in the test year, each with fresh capital.
    class Fenster(
        val lernVon: Int, val pruefVon: Int, val pruefBis: Int,
        val regel: Regel, val lern: Ergebnis, val pruef: Ergebnis, val halten: Ergebnis,
    )

    // zusammen: all test years joined into one continuous calculation with real switches and costs
    // (the capital carries on from year to year), halten in the same period. besserJahre: windows in which the
    // chosen rule had a higher final value than holding.
    class WalkForward(
        val fenster: List<Fenster>,
        val zusammen: Ergebnis,
        val halten: Ergebnis,
        val varianten: Int,
        val besserJahre: Int,
    ) {
        // Mean Sharpe ratio of the test years relative to the mean in training; null if training is not positive.
        val pruefZuLern: Double?
            get() {
                val l = fenster.map { it.lern.sharpe }.average()
                val p = fenster.map { it.pruef.sharpe }.average()
                return if (l > 1e-9) p / l else null
            }
    }

    // Trading days in which the indicators (longest average 250 days) settle before the first training window
    const val EINSCHWINGEN = 250

    // Shortest test year at the end of the series that still counts
    private const val MIN_PRUEFTAGE = 126

    // Minimum number of candles in the training window
    private const val MIN_LERNTAGE = 120

    // Rolling (lernJahre training, pruefJahre testing, step pruefJahre) or anchored (training window grows from
    // the first one). The windows follow calendar time, not the number of candles, so gaps in the prices
    // do not shift them. Null if not even one window fits. fortschritt reports 0 to 1,
    // abbruch is called per variant.
    fun walkForward(
        kerzen: List<Candle>, ab: Int, kosten: Kosten, familie: Familie,
        lernJahre: Int = 5, pruefJahre: Int = 1, verankert: Boolean = false,
        fortschritt: (Float) -> Unit = {}, abbruch: () -> Unit = {},
    ): WalkForward? = walkForward(Daten(kerzen), ab, kosten, familie, lernJahre, pruefJahre, verankert, fortschritt, abbruch)

    fun walkForward(
        d: Daten, ab: Int, kosten: Kosten, familie: Familie,
        lernJahre: Int = 5, pruefJahre: Int = 1, verankert: Boolean = false,
        fortschritt: (Float) -> Unit = {}, abbruch: () -> Unit = {},
    ): WalkForward? {
        val kerzen = d.kerzen
        val n = kerzen.size
        val start0 = ab + EINSCHWINGEN
        if (ab < 0 || start0 >= n) return null
        val lernMs = (lernJahre * JAHR_MS).toLong()
        val pruefMs = (pruefJahre * JAHR_MS).toLong()
        val t0 = kerzen[start0].t
        // Boundaries of the test years as candle indices: [von, bis)
        val grenzen = ArrayList<Triple<Int, Int, Int>>()
        var k = 0
        while (true) {
            val von = indexFrom(kerzen, t0 + lernMs + k * pruefMs)
            if (von >= n) break
            val bis = minOf(n, indexFrom(kerzen, t0 + lernMs + (k + 1) * pruefMs))
            if (bis - von < MIN_PRUEFTAGE) break
            val lernVon = if (verankert) start0 else indexFrom(kerzen, t0 + k * pruefMs)
            if (von - lernVon >= MIN_LERNTAGE) grenzen += Triple(lernVon, von, bis)
            if (bis >= n) break
            k++
        }
        if (grenzen.isEmpty()) return null
        val regeln = ruleVariants(familie)
        val ziele = regeln.map { abbruch(); targetOf(d, it) }
        val haltenZiel = targetOf(d, Regel(Art.HALTEN))
        val verbunden = BooleanArray(n)
        val schritte = grenzen.size * regeln.size
        var erledigt = 0
        val fenster = ArrayList<Fenster>()
        for ((lernVon, von, bis) in grenzen) {
            var besteIndex = -1
            var besteSharpe = Double.NEGATIVE_INFINITY
            for (i in regeln.indices) {
                abbruch()
                val e = simulate(d, ziele[i], lernVon, von, kosten, leicht = true)
                if (e != null && e.sharpe > besteSharpe) { besteSharpe = e.sharpe; besteIndex = i }
                erledigt++
                if (erledigt % 16 == 0) fortschritt(erledigt.toFloat() / schritte)
            }
            if (besteIndex < 0) continue
            val z = ziele[besteIndex]
            val lern = simulate(d, z, lernVon, von, kosten, leicht = true) ?: continue
            val pruef = simulate(d, z, von, bis, kosten, leicht = true) ?: continue
            val halten = simulate(d, haltenZiel, von, bis, kosten, leicht = true) ?: continue
            // On day i the position from the previous day's close applies
            for (i in (von - 1) until (bis - 1)) verbunden[i] = z[i]
            fenster += Fenster(lernVon, von, bis, regeln[besteIndex], lern, pruef, halten)
        }
        fortschritt(1f)
        if (fenster.isEmpty()) return null
        val erster = fenster.first().pruefVon
        val letzter = fenster.last().pruefBis
        // Windows that were skipped make the calculation interrupted; it then only runs over the block
        // of adjacent windows from the first one
        var ende = erster
        for (f in fenster) { if (f.pruefVon == ende) ende = f.pruefBis else break }
        val zusammen = simulate(d, verbunden, erster, minOf(ende, letzter), kosten) ?: return null
        val halten = simulate(d, haltenZiel, erster, minOf(ende, letzter), kosten) ?: return null
        val besser = fenster.count { it.pruef.endwert > it.halten.endwert }
        return WalkForward(fenster, zusammen, halten, regeln.size, besser)
    }

    // Month (1 to 12) and year of a timestamp in milliseconds since 1970, UTC.
    fun monthAndYear(ms: Long): Pair<Int, Int> {
        val tage = ms.floorDiv(86_400_000L) + 719_468L
        val era = tage.floorDiv(146_097L)
        val tagImEra = tage - era * 146_097L
        val jahrImEra = (tagImEra - tagImEra / 1_460 + tagImEra / 36_524 - tagImEra / 146_096) / 365
        val jahr = jahrImEra + era * 400
        val tagImJahr = tagImEra - (365 * jahrImEra + jahrImEra / 4 - jahrImEra / 100)
        val mp = (5 * tagImJahr + 2) / 153
        val monat = (if (mp < 10) mp + 3 else mp - 9).toInt()
        return monat to (if (monat <= 2) jahr + 1 else jahr).toInt()
    }

    // Deflated Sharpe Ratio

    private const val EULER_MASCHERONI = 0.5772156649015329

    // Expected maximum of n Sharpe ratios if no variant really has any skill (Bailey and Lopez de Prado
    // 2014): square root of the variance of the ratios times ((1 - g) x quantile(1 - 1/n) + g x quantile(1 - 1/(n e))), g the
    // Euler-Mascheroni constant.
    fun expectedMaximum(n: Int, varianz: Double): Double {
        if (n < 2 || varianz <= 0) return 0.0
        val g = EULER_MASCHERONI
        return sqrt(varianz) * ((1 - g) * normInv(1.0 - 1.0 / n) + g * normInv(1.0 - 1.0 / (n * E)))
    }

    // Probability that the true Sharpe ratio is above sr0, with t returns, their skewness and kurtosis
    // (normal distribution: 0 and 3).
    fun deflatedSharpe(sr: Double, sr0: Double, t: Int, schiefe: Double, woelbung: Double): Double {
        if (t < 2) return 0.0
        val nenner = 1.0 - schiefe * sr + (woelbung - 1.0) / 4.0 * sr * sr
        if (nenner <= 1e-12) return if (sr > sr0) 1.0 else 0.0
        return Pricing.normCdf((sr - sr0) * sqrt((t - 1).toDouble()) / sqrt(nenner))
    }

    fun portfolioVariance(x: List<Double>): Double {
        if (x.size < 2) return 0.0
        val m = x.average()
        return x.sumOf { (it - m) * (it - m) } / (x.size - 1)
    }

    fun skewness(x: List<Double>): Double {
        if (x.size < 3) return 0.0
        val m = x.average()
        val s2 = x.sumOf { (it - m) * (it - m) } / x.size
        if (s2 < 1e-24) return 0.0
        return x.sumOf { (it - m).pow(3) } / x.size / s2.pow(1.5)
    }

    // Kurtosis, not excess kurtosis: normal distribution = 3.
    fun kurtosis(x: List<Double>): Double {
        if (x.size < 4) return 3.0
        val m = x.average()
        val s2 = x.sumOf { (it - m) * (it - m) } / x.size
        if (s2 < 1e-24) return 3.0
        return x.sumOf { (it - m).pow(4) } / x.size / (s2 * s2)
    }

    // Quantile of the standard normal distribution after Acklam (error below 1.2e-9).
    fun normInv(p: Double): Double {
        if (p <= 0.0) return Double.NEGATIVE_INFINITY
        if (p >= 1.0) return Double.POSITIVE_INFINITY
        val a = doubleArrayOf(-3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02, 1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00)
        val b = doubleArrayOf(-5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02, 6.680131188771972e+01, -1.328068155288572e+01)
        val c = doubleArrayOf(-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00, -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00)
        val e = doubleArrayOf(7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00, 3.754408661907416e+00)
        val unten = 0.02425
        return when {
            p < unten -> {
                val q = sqrt(-2 * ln(p))
                (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) / ((((e[0] * q + e[1]) * q + e[2]) * q + e[3]) * q + 1)
            }
            p <= 1 - unten -> {
                val q = p - 0.5
                val r = q * q
                (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q /
                    (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1)
            }
            else -> {
                val q = sqrt(-2 * ln(1 - p))
                -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) / ((((e[0] * q + e[1]) * q + e[2]) * q + e[3]) * q + 1)
            }
        }
    }

    // First candle from the timestamp von; 0 if the series starts later.
    fun indexFrom(kerzen: List<Candle>, von: Long): Int {
        val i = kerzen.indexOfFirst { it.t >= von }
        return if (i < 0) kerzen.size else i
    }

    // Candles up to the end bisMs and index of the first candle from vonMs (for a custom period). Null without candles in the period.
    fun candleWindow(kerzen: List<Candle>, vonMs: Long, bisMs: Long): Pair<List<Candle>, Int>? {
        val ende = kerzen.indexOfLast { it.t <= bisMs } + 1
        if (ende <= 0) return null
        val teil = kerzen.subList(0, ende)
        val ab = indexFrom(teil, vonMs)
        return if (ab >= teil.size) null else teil to ab
    }

    // Variant of the rule for the single view: trend filter only for RSI and Bollinger, month end only for the average.
    fun widgetVariant(r: Regel, trendfilter: Boolean, monatsende: Boolean): Regel = when (r.art) {
        Art.RSI, Art.BOLLINGER -> r.copy(trend = if (trendfilter) TRENDFILTER else 0)
        Art.SMA -> r.copy(monatlich = monatsende)
        else -> r
    }

    // Lead of the rule over buy and hold in return per year on another price series in the same period
    // (vonMs to bisMs); null with fewer than 300 candles or without a return per year.
    fun leadSeries(kerzen: List<Candle>, vonMs: Long, bisMs: Long, regel: Regel, ausstieg: Ausstieg, kosten: Kosten): Double? {
        if (kerzen.size < 300) return null
        val (teil, ab) = candleWindow(kerzen, vonMs, bisMs) ?: return null
        val b = verify(teil, ab, kosten, listOf(Regel(Art.HALTEN), regel), ausstieg)
        if (b.size < 2) return null
        val halten = b[0].gesamt.renditeJahr ?: return null
        return b[1].gesamt.renditeJahr?.let { it - halten }
    }

    // The other securities for the same test: first portfolio, then watchlist, without duplicates and without the shown security.
    fun otherSymbols(depot: List<String>, watchlist: List<String>, ohne: String, hoechstens: Int = 20): List<String> =
        (depot + watchlist).distinct().filter { it != ohne }.take(hoechstens)

    // How many of the leads are above zero.
    fun beatsHoldingCount(vorspruenge: List<Double>): Int = vorspruenge.count { it > 0 }

    // Lines in the overview chart (5.96): r toggles between visible and hidden.
    fun toggleIt(aus: Set<Regel>, r: Regel): Set<Regel> = if (r in aus) aus - r else aus + r

    // The visible reports in the order of the list.
    fun visibleReports(liste: List<Bericht>, aus: Set<Regel>): List<Bericht> = liste.filter { it.regel !in aus }

    // Thins a history for the chart to at most max points; the last one stays.
    fun thinOut(werte: List<Double>, max: Int = 240): List<Double> {
        if (werte.size <= max) return werte
        val schritt = (werte.size - 1).toDouble() / (max - 1)
        return (0 until max).map { werte[(it * schritt).toInt().coerceAtMost(werte.size - 1)] }.dropLast(1) + werte.last()
    }
}
