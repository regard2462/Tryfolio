package java.nio

/* Substitute for java.nio.ByteBuffer and ByteOrder, as far as the code reads numbers from byte arrays (wrap, order, get methods). */

class ByteOrder private constructor(private val name: String) {
    override fun toString(): String = name

    companion object {
        val BIG_ENDIAN = ByteOrder("BIG_ENDIAN")
        val LITTLE_ENDIAN = ByteOrder("LITTLE_ENDIAN")
        fun nativeOrder(): ByteOrder = LITTLE_ENDIAN
    }
}

class BufferUnderflowException : RuntimeException()

class ByteBuffer private constructor(private val feld: ByteArray, private var grenze: Int, private var stelle: Int) {
    private var ordnung: ByteOrder = ByteOrder.BIG_ENDIAN

    fun order(): ByteOrder = ordnung
    fun order(bo: ByteOrder): ByteBuffer { ordnung = bo; return this }

    fun position(): Int = stelle
    fun position(newPosition: Int): ByteBuffer {
        if (newPosition < 0 || newPosition > grenze) throw IllegalArgumentException("newPosition > limit: ($newPosition > $grenze)")
        stelle = newPosition
        return this
    }
    fun fetchLimit(): Int = grenze
    fun remaining(): Int = grenze - stelle
    fun hasRemaining(): Boolean = stelle < grenze
    fun capacity(): Int = feld.size
    fun array(): ByteArray = feld

    private fun takeNext(n: Int): Int {
        if (grenze - stelle < n) throw BufferUnderflowException()
        val a = stelle
        stelle += n
        return a
    }

    private fun bytes(n: Int): Long {
        val a = takeNext(n)
        var r = 0L
        if (ordnung === ByteOrder.BIG_ENDIAN) for (i in 0 until n) r = (r shl 8) or (feld[a + i].toLong() and 0xFF)
        else for (i in n - 1 downTo 0) r = (r shl 8) or (feld[a + i].toLong() and 0xFF)
        return r
    }

    fun get(): Byte = feld[takeNext(1)]
    fun get(index: Int): Byte {
        if (index < 0 || index >= grenze) throw IndexOutOfBoundsException()
        return feld[index]
    }
    fun getShort(): Short = bytes(2).toShort()
    fun getInt(): Int = bytes(4).toInt()
    fun getLong(): Long = bytes(8)
    fun getFloat(): Float = Float.fromBits(getInt())
    fun getDouble(): Double = Double.fromBits(getLong())

    // Kotlin sees the Java getters as properties (buffer.long, buffer.int ...)
    val short: Short get() = getShort()
    val int: Int get() = getInt()
    val long: Long get() = getLong()
    val float: Float get() = getFloat()
    val double: Double get() = getDouble()

    companion object {
        fun wrap(array: ByteArray): ByteBuffer = ByteBuffer(array, array.size, 0)
        fun wrap(array: ByteArray, offset: Int, length: Int): ByteBuffer {
            if (offset < 0 || length < 0 || offset > array.size - length) throw IndexOutOfBoundsException()
            return ByteBuffer(array, offset + length, offset)
        }
    }
}
