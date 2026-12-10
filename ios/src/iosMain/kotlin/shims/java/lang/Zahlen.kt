package java.lang

/* Ersatz fuer die statischen Hilfen von java.lang.Long, java.lang.Double und java.lang.Float, die der Code mit vollem Namen aufruft. */
// internal: sonst exportiert Objective-C sie als TryfolioKitLong/-Double/-Float, die Namen der Kotlin-Zahlenboxen (symbol multiply defined)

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
