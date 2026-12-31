package app.tryfolio.engine

// Thresholds for the short statement in the outlook tab (5.93), testable as pure functions.
object Ausblickdeutung {
    // Direction of Fed rates in twelve months: -1 cut, 0 hardly any change, 1 hike, null without data.
    fun rateDirection(schritte: Double?): Int? = when {
        schritte == null -> null
        schritte <= -0.75 -> -1
        schritte >= 0.75 -> 1
        else -> 0
    }
    // Level of the recession probability: 0 below 25 %, 1 from 25 to below 50 %, 2 from 50 %, null without a value.
    fun recessionLevel(chance: Double?): Int? = when {
        chance == null || !chance.isFinite() -> null
        chance < 0.25 -> 0
        chance < 0.5 -> 1
        else -> 2
    }
}
