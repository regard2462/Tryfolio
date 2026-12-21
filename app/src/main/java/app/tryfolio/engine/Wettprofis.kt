package app.tryfolio.engine

import app.tryfolio.market.Prognose
import kotlin.math.ln
import kotlin.math.max

// Notable bets of successful Polymarket traders (since 5.92). Success counts only in politics, economy and
// finance (the exchange's leaderboards by profit, all time and in the last month); sport is left out of the success
// measurement, but a trader may trade sport on the side. A new bet by such a trader outside
// sport is notable if it is large, goes on an unlikely outcome or is unusually large for that trader.
// This is a hint of conviction or knowledge, not proof; the app shows the name from the leaderboard, no wallets.
object Wettprofis {

    // Categories of the Polymarket leaderboards in which success counts.
    val KATEGORIEN = listOf("POLITICS", "ECONOMICS", "FINANCE")

    // Periods of the leaderboards.
    val ZEITEN = listOf("ALL", "MONTH")

    // Minimum profit in dollars for a place on the leaderboard to count (small leaderboards have places with little profit).
    const val MINDEST_GEWINN = 25_000.0

    // A place on a leaderboard.
    // name: display name or pseudonym of the trader on the leaderboard, empty without one.
    data class Platz(val wallet: String, val kategorie: String, val zeit: String, val rang: Int, val gewinn: Double, val umsatz: Double, val name: String = "")

    // Best place of a trader across all categories and periods.
    data class Profi(val wallet: String, val kategorie: String, val zeit: String, val rang: Int, val gewinn: Double, val name: String = "") {
        // 1 for place 1, falls with the rank down to 0.3
        val gewicht: Double get() = (1.0 - (rang - 1) * 0.015).coerceIn(0.3, 1.0)
    }

    enum class Grund { AUSSENSEITER, GROSS, UNGEWOEHNLICH }

    // Above this price a bet does not count as notable.
    const val HOECHSTPREIS = 0.85

    data class Auffaellig(val wette: Prognose.GrosseWette, val profi: Profi, val gruende: List<Grund>, val punkte: Double)

    // Per wallet the best place (smallest rank, on a tie more profit); places below the minimum profit are dropped.
    fun proTraders(plaetze: List<Platz>, mindestGewinn: Double = MINDEST_GEWINN): Map<String, Profi> =
        plaetze.filter { it.gewinn >= mindestGewinn && it.wallet.isNotBlank() && it.kategorie in KATEGORIEN }
            .groupBy { it.wallet.lowercase() }
            .mapValues { (w, l) ->
                val b = l.sortedWith(compareBy<Platz> { it.rang }.thenByDescending { it.gewinn }).first()
                Profi(w, b.kategorie, b.zeit, b.rang, l.maxOf { it.gewinn }, b.name.ifBlank { l.firstOrNull { it.name.isNotBlank() }?.name.orEmpty() })
            }

    // Notable bets: only purchases from mindestens dollars since ab (ms), not in sport (thema), by pros, not above
    // HOECHSTPREIS and not by traders who buy both sides of the same market. Reasons:
    // long shot (price at most 35 %), large (from 50,000 $), unusual (at least three times as large as the
    // median of this trader's purchases in the list, with at least three purchases). Without a reason not notable.
    // Points: stake (logarithmic) times chance of surprise times weight of the pro, plus a surcharge per reason.
    fun isNotable(
        wetten: List<Prognose.GrosseWette>,
        profis: Map<String, Profi>,
        ab: Long,
        mindestens: Double = 5_000.0,
    ): List<Auffaellig> {
        // Combine the same bet in several parts: stake added, price weighted, time of the last part
        val kaeufe = wetten.filter { it.kauf && it.wallet.isNotBlank() && it.zeit >= ab && it.thema != "sports" }
            .groupBy { it.wallet.lowercase() + "|" + it.titel + "|" + it.ausgang }
            .map { (_, l) ->
                val summe = l.sumOf { it.betrag }
                l.maxBy { it.zeit }.copy(betrag = summe, preis = if (summe > 0) l.sumOf { it.preis * it.betrag } / summe else l.first().preis)
            }
            .filter { it.betrag >= mindestens }
        // Whoever buys both sides of the same market in the period is hedging or making a market: no conviction
        val beideSeiten = kaeufe.groupBy { it.wallet.lowercase() + "|" + it.titel }.filterValues { l -> l.map { it.ausgang }.distinct().size > 1 }.keys
        val median = kaeufe.groupBy { it.wallet.lowercase() }.mapValues { (_, l) ->
            if (l.size < 3) null else l.map { it.betrag }.sorted().let { s -> s[s.size / 2] }
        }
        return kaeufe.mapNotNull { w ->
            val p = profis[w.wallet.lowercase()] ?: return@mapNotNull null
            // Near-certain outcomes (above 85 %) yield little and reveal no knowledge
            if (w.wallet.lowercase() + "|" + w.titel in beideSeiten || w.preis > HOECHSTPREIS) return@mapNotNull null
            val gruende = buildList {
                if (w.preis in 0.01..0.35) add(Grund.AUSSENSEITER)
                if (w.betrag >= 50_000.0) add(Grund.GROSS)
                median[w.wallet.lowercase()]?.let { m -> if (w.betrag >= 3 * m) add(Grund.UNGEWOEHNLICH) }
            }
            if (gruende.isEmpty()) return@mapNotNull null
            val punkte = ln(max(w.betrag, 1.0)) * (1.0 - w.preis.coerceIn(0.0, 0.99)) * p.gewicht * (1.0 + 0.25 * gruende.size)
            Auffaellig(w, p, gruende, punkte)
        }.sortedByDescending { it.punkte }
    }
}
