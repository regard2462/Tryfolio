package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

// Track record of the analyst houses for a stock (5.92). The basis is the upgrades and downgrades from Yahoo
// (upgradeDowngradeHistory) and the daily prices of the stock and its comparison index. It measures how the stock
// performed against the index 3, 6 and 12 months after a rating: an upgrade is a hit if the stock did better than
// the index, a downgrade if it did worse. This way the market phase does not count.
//
// Precautions against chance hits:
// - Small samples: the hit rate of a house is pulled towards the middle (50 %), the more strongly the fewer
//   ratings there are; an own rate only appears from MIN_URTEILE.
// - Time decay: older ratings count less in the track record (half-life three years), considerably less in the current
//   assessment (half-life six months); ratings more than one year old no longer apply.
// - Herd behavior: if several houses re-rate in the same direction within a few days, the single rating counts
//   less, because it usually follows the same news.
// - Weights are limited (0.5 to 1.5), so that no single house determines the adjusted assessment.
// Conflicts of interest (such as banking business with the company) cannot be recognized from the data.
object Analystenbilanz {

    // Trading days until measurement: about 3, 6 and 12 months.
    val HORIZONTE = listOf(63, 126, 252)

    // From this many evaluated ratings a house shows an own hit rate.
    const val MIN_URTEILE = 3

    // Strength of the shrinkage: how many imagined ratings with 50 % hits every house brings along.
    const val SCHRUMPFUNG = 4.0

    private const val TAG = 86_400_000L
    private const val JAHR = 365.25 * TAG

    // A rating as at Yahoo: house, time (ms), grade after and before, kind (up, down, init, main, reit),
    // price target after and before (0 = none).
    data class Urteil(
        val haus: String, val zeit: Long, val nach: String, val von: String, val aktion: String,
        val ziel: Double = 0.0, val zielVorher: Double = 0.0,
    )

    // Distribution of the recommendations in a month (periode „0m“ = current month, „-3m“ = three months ago).
    data class Verteilung(val periode: String, val starkKaufen: Int, val kaufen: Int, val halten: Int, val verkaufen: Int, val starkVerkaufen: Int) {
        val summe: Int get() = starkKaufen + kaufen + halten + verkaufen + starkVerkaufen

        // Average on the scale -2 (strong sell) to +2 (strong buy); null without votes.
        val mittel: Double? get() = if (summe == 0) null
            else (2.0 * starkKaufen + kaufen - verkaufen - 2.0 * starkVerkaufen) / summe
    }

    // Grade as a number from -2 (strong sell) to +2 (strong buy); null if unknown.
    fun levelOf(einstufung: String): Int? {
        val e = einstufung.trim().lowercase().replace('_', ' ').replace('-', ' ')
        if (e.isBlank()) return null
        return when {
            e in setOf("strong buy", "top pick", "conviction buy", "strong outperform") -> 2
            e in setOf("strong sell") -> -2
            // Sell counts single like Buy (houses with three levels), only Strong Sell double
            e in setOf("sell") || e.contains("underperform") || e.contains("underweight") || e in setOf("reduce", "moderate sell", "negative", "cautious", "trim") -> -1
            e.contains("outperform") || e.contains("overweight") || e.contains("buy") ||
                e in setOf("accumulate", "add", "positive", "long term buy", "speculative buy") -> 1
            e.contains("perform") || e.contains("weight") || e.contains("neutral") || e.contains("hold") ||
                e in setOf("in line", "inline", "mixed", "fair value", "market", "sector") -> 0
            else -> null
        }
    }

    // Average (-2 to +2) rounded to a level.
    fun levelFrom(mittel: Double): Int = mittel.roundToInt().coerceIn(-2, 2)

    // Direction of a rating: +1 for an upgrade or an initiation with buy, -1 for a downgrade or
    // an initiation with sell, null for reaffirmations and neutral initiations.
    fun directionOf(u: Urteil): Int? {
        val nach = levelOf(u.nach)
        val von = levelOf(u.von)
        return when (u.aktion.lowercase()) {
            "up" -> if (nach != null && von != null && nach < von) null else 1
            "down" -> if (nach != null && von != null && nach > von) null else -1
            "init" -> nach?.takeIf { it != 0 }?.let { if (it > 0) 1 else -1 }
            else -> null
        }
    }

    private fun dayOf(t: Long): Long = Math.floorDiv(t, TAG)

    // Index of the first candle on the day of t or after; -1 if none follows.
    private fun fromDay(kurse: List<Candle>, t: Long): Int {
        val d = dayOf(t)
        var lo = 0
        var hi = kurse.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (dayOf(kurse[mid].t) < d) lo = mid + 1 else hi = mid
        }
        return if (lo < kurse.size) lo else -1
    }

    // Index of the last candle on the day of t or before; -1 if none precedes.
    private fun untilDayOf(kurse: List<Candle>, t: Long): Int {
        val d = dayOf(t)
        var lo = 0
        var hi = kurse.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (dayOf(kurse[mid].t) <= d) lo = mid + 1 else hi = mid
        }
        return lo - 1
    }

    // Return of the stock against the index (share, 0.05 = 5 % better) from the close on the rating day to tage trading days
    // later. The closing price of the rating day contains the first reaction, so that does not count as a hit.
    // Without an index the plain return. null if the time has not yet passed.
    fun excessReturnOver(kurse: List<Candle>, index: List<Candle>?, zeit: Long, tage: Int): Double? {
        val i = fromDay(kurse, zeit)
        if (i < 0) return null
        val j = i + tage
        if (j >= kurse.size) return null
        val a = kurse[i].close
        val b = kurse[j].close
        if (!(a > 0) || !(b > 0)) return null
        val r = b / a
        if (index.isNullOrEmpty()) return r - 1.0
        val ia = untilDayOf(index, kurse[i].t)
        val ib = untilDayOf(index, kurse[j].t)
        if (ia < 0 || ib < 0 || ib <= ia) return null
        val x = index[ia].close
        val y = index[ib].close
        if (!(x > 0) || !(y > 0)) return null
        return r / (y / x) - 1.0
    }

    // An evaluated rating: direction, return against the index per horizon (null = still open) and whether it arose
    // in a herd.
    data class Bewertet(val urteil: Urteil, val richtung: Int, val mehr: List<Double?>, val herde: Boolean) {
        // Hit per horizon: true, false or null (open).
        val treffer: List<Boolean?> get() = mehr.map { m -> m?.let { it * richtung > 0 } }

        // Share of hits over the elapsed horizons; null if none has elapsed.
        val anteil: Double? get() = treffer.filterNotNull().takeIf { it.isNotEmpty() }?.let { l -> l.count { it }.toDouble() / l.size }
    }

    // Herd: within HERDE_TAGE at least two other houses re-rated in the same direction.
    const val HERDE_TAGE = 3

    fun isHerding(u: Urteil, richtung: Int, alle: List<Pair<Urteil, Int>>): Boolean =
        alle.count { (v, r) -> v.haus != u.haus && r == richtung && abs(dayOf(v.zeit) - dayOf(u.zeit)) <= HERDE_TAGE } >= 2

    fun assess(urteile: List<Urteil>, kurse: List<Candle>, index: List<Candle>?): List<Bewertet> {
        val mitRichtung = urteile.mapNotNull { u -> directionOf(u)?.let { u to it } }
        return mitRichtung.map { (u, r) ->
            Bewertet(u, r, HORIZONTE.map { excessReturnOver(kurse, index, u.zeit, it) }, isHerding(u, r, mitRichtung))
        }
    }

    // Track record and current stance of a house.
    data class Haus(
        val name: String,
        // Most recent rating of the house
        val letztes: Urteil,
        // Current level (-2 to +2), null if the last rating is older than one year or unknown
        val stufe: Int?,
        // Price target from the last year, 0 = none
        val ziel: Double,
        val zielZeit: Long,
        // Hits and evaluated ratings per horizon
        val treffer: List<Pair<Int, Int>>,
        // Number of evaluated ratings (at least one horizon elapsed)
        val bewertet: Int,
        // Raw hit rate (share of hits over all elapsed horizons), null below MIN_URTEILE
        val quote: Double?,
        // Hit rate pulled towards the middle
        val geschrumpft: Double,
        // Weight in the adjusted assessment (0.5 to 1.5)
        val gewicht: Double,
        // Grade and price target do not fit together (buy with a target below the price or the other way round)
        val widerspruch: Boolean,
    )

    data class Ergebnis(
        // Houses with a current stance first (by weight), then the rest
        val haeuser: List<Haus>,
        // Average of the current stances (-2 to +2), unweighted and weighted by hit rate and age
        val roh: Double?,
        val bereinigt: Double?,
        // Average price target unweighted and weighted
        val zielRoh: Double?,
        val zielBereinigt: Double?,
        // Hits and evaluated ratings of all houses per horizon
        val gesamt: List<Pair<Int, Int>>,
        // Houses with a current stance
        val aktive: Int,
        // Share of the evaluated ratings that arose in a herd
        val herdenAnteil: Double,
        // Measured against an index (otherwise plain return)
        val mitIndex: Boolean,
        // Houses with a price target from which zielRoh and zielBereinigt are formed
        val zielZahl: Int = 0,
    ) {
        // Longest horizon with evaluated ratings (index in HORIZONTE), -1 without.
        val horizont: Int get() = gesamt.indices.lastOrNull { gesamt[it].second > 0 } ?: -1

        // The track record hardly holds: too few ratings or hit rate close to chance (longest horizon).
        val wenigAussagekraft: Boolean get() {
            val (t, n) = gesamt.getOrNull(horizont) ?: return true
            if (n < 10) return true
            val q = t.toDouble() / n
            return q in 0.45..0.55
        }
    }

    // Evaluates all ratings. kurs: current price in the currency of the price targets (for contradictions), jetzt in ms.
    fun evaluate(urteile: List<Urteil>, kurse: List<Candle>, index: List<Candle>?, kurs: Double, jetzt: Long): Ergebnis {
        val bewertet = assess(urteile, kurse, index)
        val nachHaus = urteile.groupBy { it.haus.trim() }
        val haeuser = nachHaus.map { (name, liste) ->
            val sortiert = liste.sortedByDescending { it.zeit }
            val letztes = sortiert.first()
            val aktuell = (jetzt - letztes.zeit) <= JAHR
            val stufe = if (aktuell) levelOf(letztes.nach) else null
            val zielUrteil = sortiert.firstOrNull { it.ziel > 0 && jetzt - it.zeit <= JAHR }
            val eigene = bewertet.filter { it.urteil.haus.trim() == name }
            val treffer = HORIZONTE.indices.map { h ->
                val l = eigene.mapNotNull { it.treffer[h] }
                l.count { it } to l.size
            }
            // Weighted track record: older ratings and herd ratings count less
            var summe = 0.0
            var gewichte = 0.0
            var anzahl = 0
            for (b in eigene) {
                val a = b.anteil ?: continue
                val w = 0.5.pow((jetzt - b.urteil.zeit) / (3 * JAHR)) * (if (b.herde) 0.5 else 1.0)
                summe += a * w
                gewichte += w
                anzahl++
            }
            val alleTreffer = treffer.sumOf { it.first }
            val alleBewertet = treffer.sumOf { it.second }
            val roh = if (anzahl >= MIN_URTEILE && alleBewertet > 0) alleTreffer.toDouble() / alleBewertet else null
            val geschrumpft = (summe + SCHRUMPFUNG * 0.5) / (gewichte + SCHRUMPFUNG)
            val gewicht = (geschrumpft / 0.5).coerceIn(0.5, 1.5)
            val widerspruch = zielUrteil != null && stufe != null && kurs > 0 && zielUrteil === letztes &&
                ((stufe > 0 && letztes.ziel < kurs * 0.97) || (stufe < 0 && letztes.ziel > kurs * 1.03))
            Haus(
                name, letztes, stufe, zielUrteil?.ziel ?: 0.0, zielUrteil?.zeit ?: 0L, treffer, anzahl, roh, geschrumpft, gewicht, widerspruch,
            )
        }
        // Current stance: weighted by hit rate, age and herd
        val herdenHaeuser = bewertet.filter { it.herde }.map { it.urteil }.toSet()
        var rohSumme = 0.0
        var rohZahl = 0
        var gSumme = 0.0
        var gGewicht = 0.0
        var zielSumme = 0.0
        var zielZahl = 0
        var zielGSumme = 0.0
        var zielGewicht = 0.0
        for (h in haeuser) {
            val alter = 0.5.pow((jetzt - h.letztes.zeit).coerceAtLeast(0L) / (JAHR / 2))
            val herde = if (h.letztes in herdenHaeuser) 0.8 else 1.0
            val w = h.gewicht * alter * herde
            h.stufe?.let { s ->
                rohSumme += s; rohZahl++
                gSumme += s * w; gGewicht += w
            }
            if (h.ziel > 0) {
                val wz = h.gewicht * 0.5.pow((jetzt - h.zielZeit).coerceAtLeast(0L) / (JAHR / 2))
                zielSumme += h.ziel; zielZahl++
                zielGSumme += h.ziel * wz; zielGewicht += wz
            }
        }
        val gesamt = HORIZONTE.indices.map { h ->
            val l = bewertet.mapNotNull { it.treffer[h] }
            l.count { it } to l.size
        }
        val mitAnteil = bewertet.filter { it.anteil != null }
        return Ergebnis(
            haeuser = haeuser.sortedWith(compareByDescending<Haus> { it.stufe != null }.thenByDescending { it.gewicht }.thenByDescending { it.letztes.zeit }),
            roh = if (rohZahl > 0) rohSumme / rohZahl else null,
            bereinigt = if (gGewicht > 0) gSumme / gGewicht else null,
            zielRoh = if (zielZahl > 0) zielSumme / zielZahl else null,
            zielBereinigt = if (zielGewicht > 0) zielGSumme / zielGewicht else null,
            gesamt = gesamt,
            aktive = rohZahl,
            herdenAnteil = if (mitAnteil.isEmpty()) 0.0 else mitAnteil.count { it.herde }.toDouble() / mitAnteil.size,
            mitIndex = !index.isNullOrEmpty(),
            zielZahl = zielZahl,
        )
    }
}
