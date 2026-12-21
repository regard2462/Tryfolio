package app.tryfolio.engine

import kotlin.math.max
import kotlin.math.min

// Combination of the model values into one fair value, a range and an uncertainty level.
//
// Why not a plain median of all models: many models are near copies of each other. P/E against its own history, forward P/E, industry P/E and
// Lynch all multiply the same earnings figure; five of them outvoted one cash flow model, although together they carry little more information
// than one. Therefore the models are grouped into families by the figure they rest on, and a model counts less the more relatives it has.
//
// Weight of a family with n models: 2n / (n + 1), each model 2 / (n + 1). This is the effective number of independent estimates if two models of a
// family correlate with 0.5: n / (1 + (n - 1) * 0.5). The 0.5 is the app's own choice, not a measured value. One model counts 1, two together
// 1.33, five together 1.67.
//
// Models whose value lies more than PLAUSIBEL_FAKTOR from the price (or below zero) used to vanish. That pulled the median towards the price: exactly
// the models that contradict the price most were not heard. If enough plausible models exist for a verdict, these models now vote at the edge of the
// plausible band (price divided by or times the factor): in a median only the side counts, not the distance.
object ValuationFamilies {

    enum class Family { EARNINGS, ENTERPRISE, CASH_FLOW, RETURNS, SALES, DIVIDEND }

    // Assumed correlation of two models of the same family (own choice, see above)
    const val FAMILY_CORRELATION = 0.5

    // Uncertainty level: families and models needed for "normal", ratio of upper to lower quartile (own choices)
    const val NORMAL_MODELS = 6
    const val NORMAL_FAMILIES = 4
    const val NORMAL_SPREAD = 1.6
    const val HIGH_FAMILIES = 2

    private val FAMILY_OF: Map<String, Family> = mapOf(
        "KGV_HISTORIE" to Family.EARNINGS, "KGV_BRANCHE" to Family.EARNINGS, "LYNCH" to Family.EARNINGS, "FORWARD_KGV" to Family.EARNINGS,
        "NORMALISIERTER_GEWINN" to Family.EARNINGS,
        "EV_EBIT_HISTORIE" to Family.ENTERPRISE, "EV_EBITDA_HISTORIE" to Family.ENTERPRISE, "EV_FCF_HISTORIE" to Family.ENTERPRISE,
        "DCF" to Family.CASH_FLOW, "FCF_YIELD" to Family.CASH_FLOW, "GROWTH_FADE" to Family.CASH_FLOW, "REIT_AFFO" to Family.CASH_FLOW,
        "REIT_P_FFO" to Family.CASH_FLOW,
        "RESIDUAL" to Family.RETURNS, "EXCESS_RETURN" to Family.RETURNS, "EVA" to Family.RETURNS, "EPV" to Family.RETURNS, "GRAHAM_ZAHL" to Family.RETURNS,
        "KUV_HISTORIE" to Family.SALES,
        "GORDON" to Family.DIVIDEND, "TOTAL_PAYOUT" to Family.DIVIDEND, "DIVIDEND_H_MODEL" to Family.DIVIDEND,
    )

    // The Graham number is a price ceiling for defensive investors, not an estimate of value: five times below the price it only says that the stock is not
    // meant for them. It counts while plausible but does not vote at the edge.
    private val NO_EDGE_VOTE = setOf("GRAHAM_ZAHL")

    // Family by the enum name of the model (both model sets); null for side values
    fun familyOf(model: String): Family? = FAMILY_OF[model]

    // A counting model: value per share (at the edge of the plausible band if capped) and its family
    class Vote(val model: String, val value: Double, val family: Family, val capped: Boolean)

    // One family: median of its votes, number of models and total weight
    class FamilyValue(val family: Family, val value: Double, val models: Int, val weight: Double)

    class Combined(
        val median: Double, val lower: Double, val upper: Double, val families: List<FamilyValue>,
        // Votes at the edge below and above the price
        val cappedLow: Int, val cappedHigh: Int,
        // All votes above the price, and number of votes (null without a price)
        val abovePrice: Int?, val votes: Int,
    ) {
        val spread: Double get() = upper / lower
    }

    enum class Uncertainty { NORMAL, ELEVATED, HIGH }

    fun modelWeight(modelsInFamily: Int): Double = 1.0 / (1.0 + (modelsInFamily - 1) * FAMILY_CORRELATION)

    // Weighted quantile. The values sit at the middle of their weight on a scale of the summed weights; p runs from half an average weight to the sum minus half
    // an average weight. With equal weights this is the usual linear quantile (position (n - 1) * p), and p = 0.5 always halves the weight.
    // Hand calculation: values 10, 20, 30 with weights 1, 1, 2: middles 0.5, 1.5, 3.0; p = 0.5 is at 2.0, so 20 + 10 * (0.5 / 1.5) = 23.33.
    fun weightedQuantile(values: List<Pair<Double, Double>>, p: Double): Double? {
        val v = values.filter { it.first.isFinite() && it.second > 0.0 }.sortedBy { it.first }
        if (v.isEmpty()) return null
        val sum = v.sumOf { it.second }
        val mean = sum / v.size
        val target = mean / 2.0 + p * (sum - mean)
        var before = 0.0
        val middles = v.map { (_, w) -> (before + w / 2.0).also { before += w } }
        if (target <= middles.first()) return v.first().first
        if (target >= middles.last()) return v.last().first
        val i = middles.indexOfFirst { it >= target }
        val share = (target - middles[i - 1]) / (middles[i] - middles[i - 1])
        return v[i - 1].first + (v[i].first - v[i - 1].first) * share
    }

    // The votes of all counting models. edgeVotes: models whose value was dropped (raw value outside the plausible band or not positive); they only take part
    // if there are enough plausible models for a verdict and a price is known.
    fun votes(plausible: List<Pair<String, Double>>, edgeVotes: List<Pair<String, Double>>, price: Double?): List<Vote> {
        val sure = plausible.mapNotNull { (m, v) -> familyOf(m)?.takeIf { v > 0.0 && v.isFinite() }?.let { Vote(m, v, it, false) } }
        if (sure.size < Bewertungsmodelle.SPANNE_MIN_MODELLE || price == null || !(price > 0.0) || !price.isFinite()) return sure
        val low = price / Bewertungsmodelle.PLAUSIBEL_FAKTOR
        val high = price * Bewertungsmodelle.PLAUSIBEL_FAKTOR
        return sure + edgeVotes.mapNotNull { (m, v) ->
            if (m in NO_EDGE_VOTE || v.isNaN()) return@mapNotNull null
            familyOf(m)?.let { Vote(m, min(max(v, low), high), it, true) }
        }
    }

    // null with fewer than SPANNE_MIN_MODELLE plausible models
    fun combine(votes: List<Vote>, price: Double?): Combined? {
        if (votes.count { !it.capped } < Bewertungsmodelle.SPANNE_MIN_MODELLE) return null
        val groups = votes.groupBy { it.family }
        val weighted = votes.map { it.value to modelWeight(groups.getValue(it.family).size) }
        val families = groups.map { (f, l) ->
            FamilyValue(f, weightedQuantile(l.map { it.value to 1.0 }, 0.5)!!, l.size, l.size * modelWeight(l.size))
        }.sortedBy { it.family }
        val p = price?.takeIf { it > 0.0 && it.isFinite() }
        return Combined(
            weightedQuantile(weighted, 0.5)!!, weightedQuantile(weighted, 0.25)!!, weightedQuantile(weighted, 0.75)!!, families,
            votes.count { it.capped && p != null && it.value < p }, votes.count { it.capped && p != null && it.value > p },
            p?.let { k -> votes.count { it.value > k } }, votes.size,
        )
    }

    // How far the result carries: many models of one family do not make it more certain. HIGH with at most two families or a spread at which the verdict is
    // "Uneinheitlich"; NORMAL needs six models from four families with a small spread. null without a verdict.
    fun uncertainty(models: Int, families: Int, spread: Double): Uncertainty? = when {
        models < Bewertungsmodelle.SPANNE_MIN_MODELLE -> null
        families <= HIGH_FAMILIES || spread > Runde17x.QUARTIL_UNEINHEITLICH -> Uncertainty.HIGH
        models >= NORMAL_MODELS && families >= NORMAL_FAMILIES && spread <= NORMAL_SPREAD -> Uncertainty.NORMAL
        else -> Uncertainty.ELEVATED
    }
}
