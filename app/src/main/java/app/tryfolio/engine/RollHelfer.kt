package app.tryfolio.engine

import app.tryfolio.engine.Optionsanalyse.Kontrakt
import kotlin.math.abs

// Rolling a sold put (0.78): if the put comes under pressure (price at most NAHE above the strike or
// below), it is bought back at the ask and a put with TAGE_MIN to TAGE_MAX days to expiry is sold anew at the bid,
// at the same or a lower strike. The net premium is the new premium minus the buyback,
// per share in the chain's currency: positive a credit, negative a cost.
object RollHelfer {

    const val NAHE = 0.03
    const val TAGE_MIN = 45
    const val TAGE_MAX = 90

    // Term of the covered call after an assignment.
    const val CALL_TAGE_MIN = 20
    const val CALL_TAGE_MAX = 60
    const val CALL_TAGE_ZIEL = 45

    private const val TAG_S = 86_400L

    enum class Druck { KEINER, NAHE, IM_GELD }

    fun assignmentPressure(kurs: Double, strike: Double): Druck = when {
        !(kurs > 0) || !(strike > 0) -> Druck.KEINER
        kurs < strike -> Druck.IM_GELD
        kurs <= strike * (1 + NAHE) -> Druck.NAHE
        else -> Druck.KEINER
    }

    // Expiry dates needed for the suggestions and missing from the loaded chain: the first and the
    // last date in the window of the new term after the previous expiry, plus the date for the covered call.
    // For securities with weekly and daily options the chain carries only the nearest dates. termine, vorhanden: seconds.
    fun missingExpiries(termine: List<Long>, vorhanden: Set<Long>, verfallTag: Long, jetztS: Long): List<Long> {
        fun daysOf(v: Long) = ((v - jetztS) / TAG_S).toInt()
        val neu = termine.filter { it / TAG_S > verfallTag && daysOf(it) in TAGE_MIN..TAGE_MAX }.sorted()
        val call = termine.filter { daysOf(it) in CALL_TAGE_MIN..CALL_TAGE_MAX }.minByOrNull { abs(daysOf(it) - CALL_TAGE_ZIEL) }
        return listOfNotNull(neu.firstOrNull(), neu.lastOrNull(), call).distinct().filter { it !in vorhanden }
    }

    // tiefer: strike below the previous one. praemie: bid of the new put.
    data class Vorschlag(val kontrakt: Kontrakt, val tage: Int, val praemie: Double, val netto: Double, val tiefer: Boolean)

    // call: covered call for the case of assignment (only if the put is in the money), strike at least that of the put.
    class Ergebnis(val druck: Druck, val rueckkauf: Double, val vorschlaege: List<Vorschlag>, val call: Kontrakt?)

    // strike and verfallTag (days since 1970) of the sold put. The buyback costs the ask of the same contract
    // in the chain; if it is missing there, rueckkaufErsatz applies. null without pressure or without a buyback price.
    fun calculateIt(kurs: Double, strike: Double, verfallTag: Long, kontrakte: List<Kontrakt>, jetztS: Long, rueckkaufErsatz: Double? = null): Ergebnis? {
        val d = assignmentPressure(kurs, strike)
        if (d == Druck.KEINER) return null
        fun isSameAs(a: Double, b: Double) = abs(a - b) < 0.005
        val rueckkauf = kontrakte.firstOrNull { !it.call && isSameAs(it.strike, strike) && it.verfall / TAG_S == verfallTag && it.brief > 0 }?.brief
            ?: rueckkaufErsatz?.takeIf { it.isFinite() && it > 0 } ?: return null
        fun daysOf(v: Long) = ((v - jetztS) / TAG_S).toInt()
        val puts = kontrakte.filter {
            !it.call && it.geld > 0 && it.verfall / TAG_S > verfallTag && daysOf(it.verfall) in TAGE_MIN..TAGE_MAX && it.strike <= strike + 0.005
        }
        val termine = puts.map { it.verfall }.distinct().sorted()
        val vorschlaege = listOfNotNull(termine.firstOrNull(), termine.lastOrNull()).distinct().flatMap { termin ->
            val am = puts.filter { it.verfall == termin }
            val selber = am.firstOrNull { isSameAs(it.strike, strike) }
            val darunter = am.filter { it.strike < strike - 0.005 }
            // The lowest strike that still brings a credit; if there is none, the next one below the previous
            val tiefer = darunter.filter { it.geld - rueckkauf >= 0 }.minByOrNull { it.strike } ?: darunter.maxByOrNull { it.strike }
            listOfNotNull(selber, tiefer).map { Vorschlag(it, daysOf(termin), it.geld, it.geld - rueckkauf, it.strike < strike - 0.005) }
        }
        val call = if (d != Druck.IM_GELD) null else kontrakte
            .filter { it.call && it.geld > 0 && it.strike >= strike - 0.005 && daysOf(it.verfall) in CALL_TAGE_MIN..CALL_TAGE_MAX }
            .minWithOrNull(compareBy<Kontrakt> { abs(daysOf(it.verfall) - CALL_TAGE_ZIEL) }.thenBy { it.strike })
        return Ergebnis(d, rueckkauf, vorschlaege, call)
    }
}
