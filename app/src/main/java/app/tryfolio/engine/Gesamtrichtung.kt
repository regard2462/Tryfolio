package app.tryfolio.engine

import app.tryfolio.engine.Indikatoren.Deutung
import app.tryfolio.engine.Indikatoren.Tendenz

// Overall direction (0.76): where do the indicators point together? Signals are counted according to the usual reading
// of each indicator (Indikatoren.tendenz), so it is a count and not a prediction.
//
// Related indicators measure the same thing in a slightly different way (e.g. price above the 50 and the 200-day average
// or RSI and stochastic). They form a family and count together as one signal: the family rises or
// falls if more than half of its members point that way; otherwise it counts as neutral or mixed. This way
// a group of five averages does not get five times the weight of a single indicator.
object Gesamtrichtung {

    // family per indicator; what is missing here stands on its own (ichimoku, sar, atr, kerzen, squeeze).
    private val FAMILIEN = mapOf(
        "sma20" to "durchschnitt", "sma50" to "durchschnitt", "sma200" to "durchschnitt",
        "ema20" to "durchschnitt", "ema50" to "durchschnitt", "kreuz" to "durchschnitt",
        "bb" to "baender", "keltner" to "baender", "donchian" to "baender",
        "rsi" to "zone", "stoch" to "zone", "cci" to "zone", "williams" to "zone", "mfi" to "zone",
        "obv" to "umsatz", "cmf" to "umsatz",
        "macd" to "schwung", "roc" to "schwung",
        "adx" to "trendstaerke", "aroon" to "trendstaerke",
    )

    // indicators that only the advanced chart knows and that are interpreted here from the daily candles. VWAP (restarts
    // every trading day) and volume (no direction) are missing because they say nothing meaningful from daily candles.
    val ZUSATZ = listOf("sma20", "ema20", "ema50", "keltner", "donchian", "cci", "williams", "mfi", "adx", "roc", "aroon", "cmf", "squeeze")

    fun indicatorFamily(art: String): String = FAMILIEN[art] ?: art

    // trend from highs and lows (market technique) as its own signal of the count.
    const val TREND = "markttechnik"

    // an uptrend counts as rising, a downtrend as falling, a broken trend has no direction.
    // null with too few daily candles and when no trend can be determined.
    fun trend(hoch: List<Double>, tief: List<Double>, werte: List<Double>): Deutung? {
        val n = werte.size
        if (n < 30 || hoch.size != n || tief.size != n) return null
        val zustand = Markttechnik.situationOf(hoch, tief, werte).zustand
        if (zustand == Markttechnik.Zustand.KEINER) return null
        val stufe = when (zustand) {
            Markttechnik.Zustand.AUF -> 1
            Markttechnik.Zustand.AB -> -1
            else -> 0
        }
        return Deutung(TREND, stufe, zustand.name, 0.0)
    }

    enum class Wort { STEIGEND, EHER_STEIGEND, OFFEN, EHER_FALLEND, FALLEND }

    // a signal of the count: a family or a single indicator.
    class Einheit(val schluessel: String, val mitglieder: List<Deutung>, val tendenz: Tendenz)

    class Ergebnis(val einheiten: List<Einheit>, val steigend: Int, val fallend: Int, val neutral: Int, val wort: Wort)

    private fun unitLabel(schluessel: String, m: List<Deutung>): Einheit {
        val t = m.map { Indikatoren.tendencyOf(it) }
        val n = t.size
        val tendenz = when {
            t.count { it == Tendenz.POSITIV } * 2 > n -> Tendenz.POSITIV
            t.count { it == Tendenz.NEGATIV } * 2 > n -> Tendenz.NEGATIV
            t.count { it == Tendenz.GEMISCHT } * 2 > n -> Tendenz.GEMISCHT
            else -> Tendenz.NEUTRAL
        }
        return Einheit(schluessel, m, tendenz)
    }

    // share of the balance (rising minus falling) of all signals from which the word flips.
    private const val STARK = 0.5
    private const val LEICHT = 0.2

    fun calculate(deutungen: List<Deutung>): Ergebnis? {
        val d = deutungen.distinctBy { it.art }
        if (d.isEmpty()) return null
        // the order of first mention is kept so that the breakdown stays stable
        val gruppen = LinkedHashMap<String, MutableList<Deutung>>()
        d.forEach { gruppen.getOrPut(indicatorFamily(it.art)) { ArrayList() } += it }
        val einheiten = gruppen.map { (k, m) -> unitLabel(k, m) }
        val s = einheiten.count { it.tendenz == Tendenz.POSITIV }
        val f = einheiten.count { it.tendenz == Tendenz.NEGATIV }
        val n = einheiten.size - s - f
        val saldo = (s - f).toDouble() / einheiten.size
        val wort = when {
            s + f == 0 -> Wort.OFFEN
            saldo >= STARK -> Wort.STEIGEND
            saldo >= LEICHT -> Wort.EHER_STEIGEND
            saldo > -LEICHT -> Wort.OFFEN
            saldo > -STARK -> Wort.EHER_FALLEND
            else -> Wort.FALLEND
        }
        return Ergebnis(einheiten, s, f, n, wort)
    }

    // interpretations of the indicators that only the advanced chart knows, from the adjusted daily candles (ascending).
    // Volume indicators (MFI, CMF) only if volume is available on most of the last 60 days.
    fun extrasOf(werte: List<Double>, hoch: List<Double>, tief: List<Double>, umsatz: List<Double>): List<Deutung> {
        val n = werte.size
        if (n < 30 || hoch.size != n || tief.size != n) return emptyList()
        val kurs = werte.last()
        val aus = ArrayList<Deutung>()
        fun movingAverageVote(art: String, m: Double?) {
            if (m == null || m <= 0) return
            val ab = (kurs / m - 1) * 100
            aus += Deutung(art, if (ab >= 0) 1 else -1, if (ab >= 0) "ueber" else "unter", ab)
        }
        movingAverageVote("sma20", Indikatoren.sma(werte, 20).last())
        movingAverageVote("ema20", Indikatoren.ema(werte, 20).last())
        movingAverageVote("ema50", Indikatoren.ema(werte, 50).last())
        // position in the channel as with Bollinger Bands: top and bottom direction, outside far run
        fun bandVote(art: String, b: Indikatoren.Baender) {
            val o = b.oben.last(); val u = b.unten.last()
            if (o == null || u == null || o <= u) return
            val lage = (kurs - u) / (o - u)
            val stufe = when { lage > 1.0 || lage < 0.0 -> 2; lage >= 0.8 -> 1; lage <= 0.2 -> -1; else -> 0 }
            aus += Deutung(art, stufe, "kanal", lage)
        }
        bandVote("keltner", Indikatoren.keltner(hoch, tief, werte))
        bandVote("donchian", Indikatoren.donchian(hoch, tief))
        // zones: far run means mixed, otherwise no direction
        fun zone(art: String, v: Double?, oben: Double, unten: Double) {
            if (v == null) return
            aus += if (v >= oben || v <= unten) Deutung(art, 2, if (v >= oben) "ueberkauft" else "ueberverkauft", v) else Deutung(art, 0, "neutral", v)
        }
        zone("cci", Indikatoren.cci(hoch, tief, werte).last(), 100.0, -100.0)
        zone("williams", Indikatoren.williamsR(hoch, tief, werte).last(), -20.0, -80.0)
        val mitUmsatz = umsatz.size == n && umsatz.takeLast(60).count { it > 0 } >= 40
        if (mitUmsatz) zone("mfi", Indikatoren.mfi(hoch, tief, werte, umsatz).last(), 80.0, 20.0)
        // trend strength: only from ADX 25 with the direction of the stronger line
        val a = Indikatoren.adx(hoch, tief, werte)
        val ax = a.adx.last(); val p = a.plus.last(); val q = a.minus.last()
        if (ax != null && p != null && q != null) {
            aus += if (ax >= 25 && p > q) Deutung("adx", 1, "auf", ax) else if (ax >= 25 && q > p) Deutung("adx", -1, "ab", ax) else Deutung("adx", 0, "schwach", ax)
        }
        Indikatoren.roc(werte).last()?.let { r ->
            aus += Deutung("roc", if (r > 0) 1 else if (r < 0) -1 else 0, if (r > 0) "auf" else if (r < 0) "ab" else "flach", r)
        }
        val ar = Indikatoren.aroon(hoch, tief)
        val au = ar.auf.last(); val ab = ar.ab.last()
        if (au != null && ab != null) {
            aus += when {
                au >= 70 && ab <= 30 -> Deutung("aroon", 1, "auf", au)
                ab >= 70 && au <= 30 -> Deutung("aroon", -1, "ab", ab)
                else -> Deutung("aroon", 0, "offen", au - ab)
            }
        }
        if (mitUmsatz) Indikatoren.cmf(hoch, tief, werte, umsatz).last()?.let { c ->
            aus += Deutung("cmf", if (c > 0.05) 1 else if (c < -0.05) -1 else 0, if (c > 0.05) "kauf" else if (c < -0.05) "verkauf" else "ausgeglichen", c)
        }
        // squeeze: only the exit from the tight phase gives a direction; without an exit it does not count
        Squeeze.patternReading(Squeeze.calculateIt(hoch, tief, werte))?.takeIf { it.stufe != 0 }?.let { aus += it }
        return aus
    }
}
