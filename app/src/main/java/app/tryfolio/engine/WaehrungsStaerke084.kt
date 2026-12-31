package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.abs

// Currency strength of the 8 major currencies (majors: USD, EUR, JPY, GBP, CHF, CAD, AUD, NZD) from daily Yahoo FX rates
// and 2-year rate differential from existing government bond yield curves against the 3M FX movement (0.84).
object WaehrungsStaerke084 {

    private const val TAG_MS = 86_400_000L

    enum class Zeitraum(val tage: Int) {
        WOCHE_1(7),
        MONAT_1(30),
        MONAT_3(90),
        JAHR_1(365),
    }

    // Definition of a USD-based FX pair. usdJeEinheit=true means rate = USD per 1 unit of the currency (e.g. EURUSD=X).
    data class FxPaar(
        val symbol: String,
        val waehrung: String,
        val usdJeEinheit: Boolean,
        val basis: String,
        val gegen: String,
    )

    val MAJORS = listOf("USD", "EUR", "JPY", "GBP", "CHF", "CAD", "AUD", "NZD")

    val PAARE = listOf(
        FxPaar("EURUSD=X", "EUR", usdJeEinheit = true, basis = "EUR", gegen = "USD"),
        FxPaar("USDJPY=X", "JPY", usdJeEinheit = false, basis = "USD", gegen = "JPY"),
        FxPaar("GBPUSD=X", "GBP", usdJeEinheit = true, basis = "GBP", gegen = "USD"),
        FxPaar("USDCHF=X", "CHF", usdJeEinheit = false, basis = "USD", gegen = "CHF"),
        FxPaar("USDCAD=X", "CAD", usdJeEinheit = false, basis = "USD", gegen = "CAD"),
        FxPaar("AUDUSD=X", "AUD", usdJeEinheit = true, basis = "AUD", gegen = "USD"),
        FxPaar("NZDUSD=X", "NZD", usdJeEinheit = true, basis = "NZD", gegen = "USD"),
    )

    val SYMBOLE: List<String> = PAARE.map { it.symbol }

    data class Staerke(
        val waehrung: String,
        val prozent: Double,
    )

    data class ZinsDifferenz(
        val paarLabel: String,
        val symbol: String,
        val basis: String,
        val gegen: String,
        val zinsBasis: Double,
        val zinsGegen: Double,
        val differenzPp: Double,
        val fx3mPct: Double?,
        val laufzeitJahre: Int,
        val gleichlauf: Boolean?,
    )

    // Equally weighted relative strength of each of the 8 major currencies over the chosen period (in percent), sorted descending.
    // For each currency c first its change against USD is determined (r_c), then against every other currency o as
    // (1 + r_c) / (1 + r_o) - 1 and averaged over the other 7 currencies.
    fun computeStrength(reihen: Map<String, List<Candle>>, zeitraum: Zeitraum): List<Staerke> {
        val gegenUsd = LinkedHashMap<String, Double>()
        gegenUsd["USD"] = 0.0
        for (p in PAARE) {
            val kerzen = reihen[p.symbol].orEmpty().filter { it.close.isFinite() && it.close > 0.0 }.sortedBy { it.t }
            val aenderung = changeOverDays(kerzen, zeitraum.tage) ?: continue
            // For EURUSD=X the rate is already USD per EUR; for USDJPY=X 1/rate is USD per JPY.
            val faktorUsd = if (p.usdJeEinheit) 1.0 + aenderung else 1.0 / (1.0 + aenderung)
            if (faktorUsd.isFinite() && faktorUsd > 0.0) {
                gegenUsd[p.waehrung] = faktorUsd - 1.0
            }
        }
        if (gegenUsd.size < 2) return emptyList()

        val aktiv = MAJORS.filter { it in gegenUsd }
        return aktiv.map { w ->
            val fW = 1.0 + gegenUsd.getValue(w)
            var summe = 0.0
            var anzahl = 0
            for (andere in aktiv) {
                if (andere == w) continue
                val fA = 1.0 + gegenUsd.getValue(andere)
                if (fA > 0.0) {
                    summe += (fW / fA) - 1.0
                    anzahl++
                }
            }
            val pct = if (anzahl > 0) (summe / anzahl) * 100.0 else 0.0
            Staerke(w, pct)
        }.sortedByDescending { it.prozent }
    }

    // 2-year rate differential (base minus counter currency in percentage points) against the 3-month movement of the FX pair
    // for major pairs with available government bond yields (USA, euro area, UK, Canada, Japan).
    fun computeRateDifferentials(
        zinskurven: Marktkurven.Zinskurven?,
        reihen: Map<String, List<Candle>>,
    ): List<ZinsDifferenz> {
        if (zinskurven == null) return emptyList()
        val zinsUsa = yieldNear2Years(zinskurven.usa?.heute)
        val zinsEur = yieldNear2Years(zinskurven.euro?.heute) ?: yieldNear2Years(zinskurven.deutschland?.heute)
        val zinsGbp = yieldNear2Years(zinskurven.laender["GB"]?.heute)
        val zinsCad = yieldNear2Years(zinskurven.laender["CA"]?.heute)
        val zinsJpy = yieldNear2Years(zinskurven.laender["JP"]?.heute)

        val renditen = mapOf(
            "USD" to zinsUsa,
            "EUR" to zinsEur,
            "GBP" to zinsGbp,
            "CAD" to zinsCad,
            "JPY" to zinsJpy,
        )

        val zielPaare = listOf("EURUSD=X", "USDJPY=X", "GBPUSD=X", "USDCAD=X")
        return zielPaare.mapNotNull { sym ->
            val p = PAARE.firstOrNull { it.symbol == sym } ?: return@mapNotNull null
            val b = renditen[p.basis] ?: return@mapNotNull null
            val g = renditen[p.gegen] ?: return@mapNotNull null
            val diff = b.first - g.first
            val kerzen = reihen[sym].orEmpty().filter { it.close.isFinite() && it.close > 0.0 }.sortedBy { it.t }
            val fx3m = changeOverDays(kerzen, Zeitraum.MONAT_3.tage)?.times(100.0)
            val laufzeit = maxOf(b.second, g.second)
            val gleich = if (fx3m != null && abs(diff) >= 0.05 && abs(fx3m) >= 0.1) (diff > 0.0) == (fx3m > 0.0) else null
            ZinsDifferenz(
                paarLabel = "${p.basis}/${p.gegen}",
                symbol = sym,
                basis = p.basis,
                gegen = p.gegen,
                zinsBasis = b.first,
                zinsGegen = g.first,
                differenzPp = diff,
                fx3mPct = fx3m,
                laufzeitJahre = laufzeit,
                gleichlauf = gleich,
            )
        }
    }

    // Looks for the 2Y yield (730 days); if a central bank (e.g. BoE) only reports from 5Y, the shortest point up to 5Y is used
    // and the actual term in years is returned.
    private fun yieldNear2Years(kurve: Marktkurven.Kurve?): Pair<Double, Int>? {
        if (kurve == null || kurve.punkte.isEmpty()) return null
        val zweiJ = Marktkurven.yearsOf(2)
        kurve.valueFor(zweiJ)?.takeIf { it.isFinite() }?.let { return it to 2 }
        val nahe = kurve.punkte
            .filter { it.wert.isFinite() && it.tage in 365..Marktkurven.yearsOf(5) }
            .minByOrNull { abs(it.tage - zweiJ) } ?: return null
        val jahre = (nahe.tage / 365.0).toInt().coerceAtLeast(1)
        return nahe.wert to jahre
    }

    // Percentage change as a decimal value (0.02 = +2 %) between the latest close and the last close on or before
    // `tage` calendar days before (tolerance for weekends/holidays: 14 days).
    internal fun changeOverDays(sortiert: List<Candle>, tage: Int): Double? {
        if (sortiert.size < 2) return null
        val aktuell = sortiert.last()
        val zielZeit = aktuell.t - tage * TAG_MS
        val basis = sortiert.lastOrNull { it.t <= zielZeit }
            ?.takeIf { zielZeit - it.t <= 14L * TAG_MS }
            ?: sortiert.firstOrNull { it.t >= zielZeit - 5L * TAG_MS && it.t < aktuell.t }
            ?: return null
        if (basis.close <= 0.0) return null
        return (aktuell.close / basis.close) - 1.0
    }
}
