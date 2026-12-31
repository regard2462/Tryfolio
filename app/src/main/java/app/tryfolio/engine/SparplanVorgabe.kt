package app.tryfolio.engine

import app.tryfolio.data.PlanInterval

// Defaults of the savings plan assistant: day and time are prefilled and can be changed in the overview.
object SparplanVorgabe {
    // Execution on the 2nd of the month, without a fixed time (as soon as a price is there)
    const val TAG = 2
    const val UHRZEIT = -1

    // Selectable execution days per interval; weekly and biweekly have no selectable day.
    fun daysOf(interval: PlanInterval): List<Int> = when (interval) {
        PlanInterval.MONTHLY -> listOf(2, 9, 16, 23)
        PlanInterval.QUARTERLY -> listOf(2, 16)
        PlanInterval.WEEKLY, PlanInterval.BIWEEKLY -> emptyList()
    }

    // Day after a change of interval: stays if it is selectable there, otherwise the default.
    fun validDayFor(interval: PlanInterval, tag: Int): Int = if (tag in daysOf(interval)) tag else TAG
}
