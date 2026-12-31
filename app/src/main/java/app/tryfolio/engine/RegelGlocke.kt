package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.PriceAlert

// Bell on a rule of the strategy test (0.78): notifies when the rule switches at the last daily close from „not
// invested“ to „invested“ (buy signal) or the other way round (sell signal). The state comes from
// StrategieLabor.ziel, nothing is recalculated here. The type of such an alert carries the rule within itself
// (REGEL:Art:a:b:n); so new rules of the test come along without further changes.
object RegelGlocke {
    const val VORSATZ = "REGEL:"
    const val TAG_KAUF = "ALERT_RULE_BUY"
    const val TAG_VERKAUF = "ALERT_RULE_SELL"

    // As in the strategy test: below this the series counts as too short.
    const val MIN_KERZEN = 300

    private const val TAG_MS = 86_400_000L

    fun isKindAlert(art: String): Boolean = art.startsWith(VORSATZ)

    fun kindFor(r: StrategieLabor.Regel): String = VORSATZ + r.art.name + ":" + r.a + ":" + r.b + ":" + r.n

    // Components of a type for displaying the rule name; null if it is not a rule bell.
    data class Teile(val art: String, val a: Int, val b: Int, val n: Int)

    fun partsOf(art: String): Teile? {
        if (!isKindAlert(art)) return null
        val t = art.removePrefix(VORSATZ).split(':')
        if (t.size != 4 || t[0].isEmpty()) return null
        return Teile(t[0], t[1].toIntOrNull() ?: return null, t[2].toIntOrNull() ?: return null, t[3].toIntOrNull() ?: return null)
    }

    // The test's rule for a type; null if it does not exist (any more).
    fun ruleOf(art: String, regeln: List<StrategieLabor.Regel> = StrategieLabor.REGELN): StrategieLabor.Regel? =
        if (isKindAlert(art)) regeln.firstOrNull { kindFor(it) == art } else null

    // Whether a bell can be set on the rule: buy and hold and target volatility never change state.
    fun isRulePossible(r: StrategieLabor.Regel): Boolean = !StrategieLabor.hasNoSignal(r)

    // State of the rule after the last close of the series. tag: day of this close (days since 1970).
    data class Lage(val investiert: Boolean, val tag: Long)

    // kerzen: completed daily candles, ascending. null if the series is too short.
    fun situationOf(kerzen: List<Candle>, r: StrategieLabor.Regel): Lage? {
        if (kerzen.size < MIN_KERZEN) return null
        val z = StrategieLabor.targetOf(StrategieLabor.Daten(kerzen), r)
        if (z.isEmpty()) return null
        return Lage(z.last(), Math.floorDiv(kerzen.last().t, TAG_MS))
    }

    // zustand: 1 invested, -1 not, 0 not yet determined (the first check only records the state). merk: day of the
    // last evaluated close, so that the same close does not notify twice. gemeldetAm: trading day of the last
    // check; the caller loads the candles only once per trading day.
    fun verify(a: PriceAlert, lage: Lage?, heute: Long): Alarmarten.Ergebnis {
        if (lage == null) return Alarmarten.Ergebnis(a, false)
        val seite = if (lage.investiert) 1 else -1
        val bisher = a.merk.toLongOrNull() ?: Long.MIN_VALUE
        val geprueft = a.copy(gemeldetAm = heute)
        if (a.zustand != 0 && lage.tag <= bisher) return Alarmarten.Ergebnis(geprueft, false)
        val neu = geprueft.copy(zustand = seite, merk = lage.tag.toString())
        if (a.zustand == 0 || a.zustand == seite) return Alarmarten.Ergebnis(neu, false)
        return Alarmarten.Ergebnis(neu, true, 0.0, if (seite > 0) TAG_KAUF else TAG_VERKAUF, a.art)
    }
}
