package java.lang

/* Substitute for the static helpers of java.lang.Long, java.lang.Double and java.lang.Float that the code calls by full name. */
// internal: otherwise Objective-C exports them as TryfolioKitLong/-Double/-Float, the names of the Kotlin number boxes (symbol multiply defined)

internal object Long {
    fun remainderUnsigned(dividend: kotlin.Long, divisor: kotlin.Long): kotlin.Long = (dividend.toULong() % divisor.toULong()).toLong()
    fun divideUnsigned(dividend: kotlin.Long, divisor: kotlin.Long): kotlin.Long = (dividend.toULong() / divisor.toULong()).toLong()
}

internal object Double {
    fun longBitsToDouble(bits: kotlin.Long): kotlin.Double = kotlin.Double.fromBits(bits)
    fun doubleToLongBits(value: kotlin.Double): kotlin.Long = if (value.isNaN()) 0x7ff8000000000000L else value.toRawBits()
    fun doubleToRawLongBits(value: kotlin.Double): kotlin.Long = value.toRawBits()
}

internal object Float {
    fun intBitsToFloat(bits: kotlin.Int): kotlin.Float = kotlin.Float.fromBits(bits)
    fun floatToIntBits(value: kotlin.Float): kotlin.Int = if (value.isNaN()) 0x7fc00000 else value.toRawBits()
    fun floatToRawIntBits(value: kotlin.Float): kotlin.Int = value.toRawBits()
}
