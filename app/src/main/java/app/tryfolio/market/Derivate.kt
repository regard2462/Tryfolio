package app.tryfolio.market

import java.time.LocalDate
import java.time.ZoneOffset
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// Derivatives in the reports of members of Congress, Senate and government: options and structured products.
// Senate: details in the name („Option Type: Call Strike price: $75.00 Expires: 2026-08-21“).
// House of Representatives: in the description („20 call options with a strike price of $150“).
// Paper reports and OGE: in the name („CALL/JNJ FLEX EURO PM @ 202.5 EXP 02/06/2026“).
// In the portfolio history an option with strike and expiry counts with its value according to Black-Scholes: price of the
// underlying on the day, volatility of the last 60 trading days, interest rate 4 percent, without dividends; from expiry on the
// intrinsic value. Without these details it counts as the underlying.
object Derivate {

    enum class Art { CALL, PUT, STRUKTUR, SONST }

    data class Derivat(val art: Art, val basis: String?, val strike: Double?, val verfall: Long?, val kontrakte: Int? = null) {
        // Can be valued from the price of the underlying.
        val bewertbar: Boolean get() = (art == Art.CALL || art == Art.PUT) && !basis.isNullOrBlank() && strike != null && strike > 0 && verfall != null && verfall > 0
        // Same option, same key (buy and later sale meet).
        val schluessel: String get() = "$basis|${art.name.first()}|$strike|$verfall"
    }

    const val ZINS = 0.04
    private const val TAG = 86_400_000L

    private val OPTION_TYPE = Regex("""Option Type:\s*(Call|Put)\b.*?Strike price:\s*\$?\s*([\d,]+(?:\.\d+)?).*?Expires:\s*(\d{4}-\d{2}-\d{2}|\d{1,2}/\d{1,2}/\d{2,4})""", RegexOption.IGNORE_CASE)
    private val SCHRAEG = Regex("""\b(CALL|PUT)S?\s*/\s*([A-Z][A-Z.\-]{0,6})\b""")
    private val AT_STRIKE = Regex("""@\s*\$?\s*([\d,]+(?:\.\d+)?)""")
    private val EXP = Regex("""\bEXP(?:IRES|IRY|IRATION)?\.?:?\s*(\d{1,2}/\d{1,2}/\d{2,4}|\d{4}-\d{2}-\d{2})""", RegexOption.IGNORE_CASE)
    private val WORT = Regex("""\b(call|put)s?\b""", RegexOption.IGNORE_CASE)
    // The same details in text without spaces
    private val DICHT_ART = Regex("""(call|put)s?(?:option|contract)""", RegexOption.IGNORE_CASE)
    private val DICHT_STRIKE = Regex("""strike(?:price)?(?:of)?:?\$?([\d,]+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
    private val DICHT_VERFALL = Regex("""expir[a-z]*?(?:date)?(?:of|on)?:?(\d{1,2}/\d{1,2}/\d{2,4}|\d{4}-\d{2}-\d{2})""", RegexOption.IGNORE_CASE)
    private val DICHT_KONTRAKTE = Regex("""(\d[\d,]*)(?:call|put)s?(?:option|contract)""", RegexOption.IGNORE_CASE)
    private val STRUKTUR = Regex("""LINKED TO|MARKET[- ]LINKED|STRUCTURED|AUTOCALL|BUFFERED|CONTINGENT COUPON|REVERSE CONVERTIBLE""", RegexOption.IGNORE_CASE)

    // Null for stocks, funds and bonds, also for callable bonds with „CALL@“.
    fun aus(g: Kongress.Geschaeft): Derivat? {
        val text = (g.wert + " " + g.beschreibung).trim()
        OPTION_TYPE.find(text)?.let { m ->
            return Derivat(kindFor(m.groupValues[1]), g.kuerzel, numberFrom(m.groupValues[2]), dateOf(m.groupValues[3]))
        }
        SCHRAEG.find(text)?.let { m ->
            val basis = g.kuerzel ?: m.groupValues[2].trimEnd('.', '-')
            return Derivat(kindFor(m.groupValues[1]), basis, AT_STRIKE.find(text)?.let { numberFrom(it.groupValues[1]) }, EXP.find(text)?.let { dateOf(it.groupValues[1]) })
        }
        if (g.typ == "OP") {
            // The House of Representatives sometimes delivers the description without spaces.
            val dicht = text.replace(Regex("\\s+"), "")
            val a = DICHT_ART.find(dicht)?.let { kindFor(it.groupValues[1]) } ?: WORT.find(g.wert)?.let { kindFor(it.groupValues[1]) } ?: Art.SONST
            return Derivat(
                a, g.kuerzel,
                DICHT_STRIKE.find(dicht)?.let { numberFrom(it.groupValues[1]) },
                DICHT_VERFALL.find(dicht)?.let { dateOf(it.groupValues[1]) },
                DICHT_KONTRAKTE.find(dicht)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull(),
            )
        }
        if (STRUKTUR.containsMatchIn(text)) return Derivat(Art.STRUKTUR, null, null, null)
        return null
    }

    // Option exercised in a stock purchase, recognized by „Exercised“ at the start of the description.
    // The option ends on that day.
    fun exerciseProbability(g: Kongress.Geschaeft): Derivat? {
        if (g.typ == "OP") return null
        val dicht = g.beschreibung.replace(Regex("\\s+"), "")
        if (!dicht.startsWith("Exercised", ignoreCase = true)) return null
        val a = DICHT_ART.find(dicht) ?: return null
        return Derivat(kindFor(a.groupValues[1]), g.kuerzel, DICHT_STRIKE.find(dicht)?.let { numberFrom(it.groupValues[1]) }, DICHT_VERFALL.find(dicht)?.let { dateOf(it.groupValues[1]) })
            .takeIf { it.bewertbar }
    }

    private fun kindFor(s: String) = if (s.equals("put", true)) Art.PUT else Art.CALL

    private fun numberFrom(s: String): Double? = s.replace(",", "").toDoubleOrNull()?.takeIf { it > 0 }

    // M/D/YY, M/D/YYYY or YYYY-MM-DD as midnight UTC.
    fun dateOf(s: String): Long? = runCatching {
        val d = if (s.contains('-')) LocalDate.parse(s) else {
            val (m, t, j) = s.split('/').map { it.toInt() }
            LocalDate.of(if (j < 100) 2000 + j else j, m, t)
        }
        d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }.getOrNull()

    // Valuation

    // Standard normal distribution (Abramowitz/Stegun 26.2.17, error below 1e-7).
    fun normal(x: Double): Double {
        val t = 1.0 / (1.0 + 0.2316419 * abs(x))
        val p = t * (0.319381530 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))))
        val n = 1.0 - exp(-x * x / 2) / sqrt(2 * Math.PI) * p
        return if (x >= 0) n else 1.0 - n
    }

    // Price of a European option according to Black-Scholes; jahre remaining term, from 0 on the intrinsic value.
    fun priceFor(call: Boolean, kurs: Double, strike: Double, jahre: Double, vola: Double, zins: Double = ZINS): Double {
        if (jahre <= 0 || vola <= 0) return max(0.0, if (call) kurs - strike else strike - kurs)
        val w = vola * sqrt(jahre)
        val d1 = (ln(kurs / strike) + (zins + vola * vola / 2) * jahre) / w
        val d2 = d1 - w
        return if (call) kurs * normal(d1) - strike * exp(-zins * jahre) * normal(d2)
        else strike * exp(-zins * jahre) * normal(-d2) - kurs * normal(-d1)
    }

    // Daily values of an option from the closing prices of the underlying (days as in Portfolioverlauf.tag): until
    // expiry according to Black-Scholes, afterwards the intrinsic value at expiry. At least 1 cent, so that a buy far out of
    // the money yields a finite number of units.
    fun seriesOf(d: Derivat, basis: TreeMap<Long, Double>): TreeMap<Long, Double> {
        val aus = TreeMap<Long, Double>()
        if (!d.bewertbar || basis.isEmpty()) return aus
        val call = d.art == Art.CALL
        val verfallTag = Portfolioverlauf.dayOf(d.verfall!!)
        val tage = basis.keys.toList()
        val werte = basis.values.toList()
        val renditen = DoubleArray(werte.size) { i -> if (i == 0 || werte[i - 1] <= 0) 0.0 else ln(werte[i] / werte[i - 1]) }
        val gesamt = volaPercent(renditen, 1, renditen.size)
        var amVerfall: Double? = null
        for (i in tage.indices) {
            val tag = tage[i]
            if (tag > verfallTag) {
                if (amVerfall == null) amVerfall = max(0.01, priceFor(call, werte[i - 1].takeIf { i > 0 } ?: werte[i], d.strike!!, 0.0, 0.0))
                aus[tage[i]] = amVerfall
                continue
            }
            val v = if (i >= 20) volaPercent(renditen, max(1, i - 59), i + 1) else gesamt
            val jahre = (verfallTag - tag) / 365.25
            aus[tage[i]] = max(0.01, priceFor(call, werte[i], d.strike!!, jahre, v))
        }
        return aus
    }

    // Volatility per year from daily returns from von to before bis, limited to 12 to 150 percent.
    private fun volaPercent(r: DoubleArray, von: Int, bis: Int): Double {
        val n = bis - von
        if (n < 5) return 0.3
        var s = 0.0
        for (i in von until bis) s += r[i]
        val m = s / n
        var q = 0.0
        for (i in von until bis) q += (r[i] - m) * (r[i] - m)
        return min(1.5, max(0.12, sqrt(q / (n - 1)) * sqrt(252.0)))
    }
}
