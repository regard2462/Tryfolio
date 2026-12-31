package app.tryfolio.engine

import app.tryfolio.data.DepotRegeln
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import java.time.Instant
import java.time.ZoneId
import kotlin.math.floor

// Own risk rules for the practice portfolio (0.78): maximum loss per trade and per day, number of new trades per day,
// minimum ratio of reward to risk. They warn on purchase and forbid nothing; sales and stops are checked
// by nobody. Plus the position size from several limits and the target as a multiple of the risk.
object Risikoregeln {

    enum class Regel { VERLUST_GESCHAEFT, VERLUST_TAG, GESCHAEFTE_TAG, CHANCE_RISIKO }

    // ist and grenze in the unit of the rule: percent of the portfolio, count or ratio.
    data class Befund(val regel: Regel, val ist: Double, val grenze: Double)

    // Reward to risk of a purchase: distance to the target divided by distance to the stop; null if stop or target are missing or
    // lie on the wrong side of the price.
    fun rewardRiskRatio(kurs: Double, stopp: Double, ziel: Double): Double? {
        if (!(kurs > 0) || !(stopp > 0) || !(stopp < kurs) || !(ziel > kurs) || !ziel.isFinite()) return null
        return (ziel - kurs) / (kurs - stopp)
    }

    // Share of winners from which gains and losses balance out (without costs): 1 / (1 + ratio).
    fun breakEvenHitRate(verhaeltnis: Double): Double? =
        if (verhaeltnis.isFinite() && verhaeltnis > 0) 1.0 / (1.0 + verhaeltnis) else null

    // Target price as a multiple of the risk above the price.
    fun targetOf(kurs: Double, stopp: Double, vielfaches: Double): Double? =
        if (kurs > 0 && stopp > 0 && stopp < kurs && vielfaches > 0) kurs + (kurs - stopp) * vielfaches else null

    // Today from the bookings: realized loss in euros (0 if the day is positive) and new trades.
    data class Tag(val verlust: Double = 0.0, val geschaefte: Int = 0)

    // New trades are purchases by hand or by order and opened writer positions; savings plans, transferred
    // positions and buybacks of sold options do not count. The loss is the realized result of the day
    // before taxes, as far as it is negative; open positions are not included.
    fun todaysTradeStats(buchungen: List<Transaction>, jetzt: Long, zone: ZoneId = ZoneId.systemDefault()): Tag {
        val heute = Instant.ofEpochMilli(jetzt).atZone(zone).toLocalDate()
        val anfang = heute.atStartOfDay(zone).toInstant().toEpochMilli()
        val ende = heute.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        var ergebnis = 0.0
        var geschaefte = 0
        for (t in buchungen) {
            if (t.ts < anfang || t.ts >= ende) continue
            // Result as displayed: in a foreign currency at the rates of the days (VerkaufTagKurs), otherwise booked in euros
            VerkaufTagKurs.realizedVolatility(t).takeIf { it.isFinite() }?.let { ergebnis += it }
            val kauf = t.type == TxType.BUY && t.tag != "BUY_CLOSE" && t.via != "PLAN" && !t.via.startsWith("IMPORT")
            if (kauf || t.tag == "SELL_OPEN") geschaefte++
        }
        return Tag(verlust = if (ergebnis < 0) -ergebnis else 0.0, geschaefte = geschaefte)
    }

    // Warnings for a purchase. depot: securities plus cash balance; stopp and ziel 0 = not set. The loss per
    // trade is shares times distance to the stop, without fees and without price gaps. The daily rules apply to
    // every purchase, the other two only with a stop or with stop and target respectively.
    fun checkPurchase(regeln: DepotRegeln, depot: Double, kurs: Double, stueck: Double, stopp: Double, ziel: Double, tag: Tag): List<Befund> {
        if (!regeln.risikoAktiv || !(depot > 0) || !(kurs > 0) || !(stueck > 0)) return emptyList()
        val aus = ArrayList<Befund>()
        val mitStopp = stopp > 0 && stopp < kurs
        if (regeln.maxVerlustGeschaeft > 0 && mitStopp) {
            val anteil = stueck * (kurs - stopp) / depot * 100.0
            if (anteil > regeln.maxVerlustGeschaeft + 1e-9) aus += Befund(Regel.VERLUST_GESCHAEFT, anteil, regeln.maxVerlustGeschaeft)
        }
        if (regeln.maxVerlustTag > 0) {
            val anteil = tag.verlust / depot * 100.0
            if (anteil >= regeln.maxVerlustTag - 1e-9) aus += Befund(Regel.VERLUST_TAG, anteil, regeln.maxVerlustTag)
        }
        if (regeln.maxGeschaefteTag > 0 && tag.geschaefte >= regeln.maxGeschaefteTag) {
            aus += Befund(Regel.GESCHAEFTE_TAG, (tag.geschaefte + 1).toDouble(), regeln.maxGeschaefteTag.toDouble())
        }
        if (regeln.minChanceRisiko > 0) {
            val v = rewardRiskRatio(kurs, stopp, ziel)
            if (v != null && v < regeln.minChanceRisiko - 1e-9) aus += Befund(Regel.CHANCE_RISIKO, v, regeln.minChanceRisiko)
        }
        return aus
    }

    // What limits the share count.
    enum class Grenze { RISIKO, ANTEIL, BARGELD }

    data class Groesse(
        val stueck: Double,
        // The limit with the smallest share count; on a tie the first in the order risk, share, cash balance
        val grenze: Grenze,
        // Share count per limit before rounding; if a limit is missing, the entry is missing
        val jeGrenze: Map<Grenze, Double>,
        val stoppKurs: Double,
        val verlustJeStueck: Double,
        val hoechstverlust: Double,
        val kapital: Double,
        // Share of the capital invested in the portfolio in percent
        val anteil: Double,
    ) {
        // Even one share exceeds the tightest limit
        val einStueckZuViel: Boolean get() = stueck <= 0.0
    }

    // Share count as the smallest value from three limits: maximum loss divided by risk per share, maximum share of the
    // position in the portfolio (maxAnteil in percent, 0 = none; position: previous value of the position) and cash balance after buffer
    // (puffer in percent of the portfolio, plus the order fee). ganze rounds down to whole shares, otherwise to four decimals.
    fun sizeFor(
        depot: Double, kurs: Double, risiko: Double, stoppAbstand: Double, maxAnteil: Double, position: Double,
        bargeld: Double, puffer: Double, ganze: Boolean, gebuehr: Double = 1.0,
    ): Groesse? {
        if (depot <= 0 || kurs <= 0 || risiko <= 0 || stoppAbstand <= 0 || stoppAbstand >= 100) return null
        val stopp = kurs * (1.0 - stoppAbstand / 100.0)
        val jeStueck = kurs - stopp
        val hoechst = depot * risiko / 100.0
        val je = LinkedHashMap<Grenze, Double>()
        je[Grenze.RISIKO] = hoechst / jeStueck
        if (maxAnteil > 0) je[Grenze.ANTEIL] = (depot * maxAnteil / 100.0 - position.coerceAtLeast(0.0)).coerceAtLeast(0.0) / kurs
        je[Grenze.BARGELD] = (bargeld - depot * puffer.coerceAtLeast(0.0) / 100.0 - gebuehr).coerceAtLeast(0.0) / kurs
        val engste = je.entries.minBy { it.value }
        val roh = engste.value
        val stueck = if (ganze) floor(roh) else floor(roh * 10_000.0) / 10_000.0
        val kapital = stueck * kurs
        return Groesse(stueck, engste.key, je, stopp, jeStueck, hoechst, kapital, kapital / depot * 100.0)
    }
}
