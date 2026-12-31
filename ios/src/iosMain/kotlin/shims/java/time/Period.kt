package java.time

/** Substitute for java.time.Period (years, months, days), between() computes like LocalDate.until in the JDK. */
class Period private constructor(val years: Int, val months: Int, val days: Int) {

    fun isZero(): Boolean = this === ZERO || (years == 0 && months == 0 && days == 0)
    fun isNegative(): Boolean = years < 0 || months < 0 || days < 0
    fun toTotalMonths(): Long = years * 12L + months

    fun getYears(): Int = years
    fun getMonths(): Int = months
    fun getDays(): Int = days

    override fun equals(other: Any?): Boolean = other is Period && other.years == years && other.months == months && other.days == days
    override fun hashCode(): Int = years + months.rotateLeft(8) + days.rotateLeft(16)

    override fun toString(): String {
        if (isZero()) return "P0D"
        val sb = StringBuilder("P")
        if (years != 0) sb.append(years).append('Y')
        if (months != 0) sb.append(months).append('M')
        if (days != 0) sb.append(days).append('D')
        return sb.toString()
    }

    companion object {
        val ZERO = Period(0, 0, 0)

        fun of(years: Int, months: Int, days: Int): Period = create(years, months, days)
        fun ofYears(years: Int): Period = create(years, 0, 0)
        fun ofMonths(months: Int): Period = create(0, months, 0)
        fun ofDays(days: Int): Period = create(0, 0, days)

        private fun create(years: Int, months: Int, days: Int): Period =
            if (years or months or days == 0) ZERO else Period(years, months, days)

        fun between(startDateInclusive: LocalDate, endDateExclusive: LocalDate): Period {
            var totalMonths = (endDateExclusive.year * 12L + endDateExclusive.monthValue - 1) -
                (startDateInclusive.year * 12L + startDateInclusive.monthValue - 1)
            var days = endDateExclusive.dayOfMonth - startDateInclusive.dayOfMonth
            if (totalMonths > 0 && days < 0) {
                totalMonths--
                val berechnet = startDateInclusive.plusMonths(totalMonths)
                days = (endDateExclusive.toEpochDay() - berechnet.toEpochDay()).toInt()
            } else if (totalMonths < 0 && days > 0) {
                totalMonths++
                days -= endDateExclusive.lengthOfMonth()
            }
            val jahre = (totalMonths / 12).toInt()
            val monate = (totalMonths % 12).toInt()
            return create(jahre, monate, days)
        }
    }
}
