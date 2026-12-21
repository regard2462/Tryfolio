package app.tryfolio.engine

// Source with random access reading for files that do not fit into memory (Parquet files of several gigabytes). The platforms
// provide it for a selected file (desktop: RandomAccessFile, Android: file channel of the document). pos is a byte offset as Long,
// because the file can be larger than 2 GB. lesen returns exactly n bytes or throws an exception.
interface ParquetQuelle {
    val name: String
    val laenge: Long
    fun readFrom(pos: Long, n: Int): ByteArray
    fun closeIt()
}

// Source over a byte array (small files, tests, iOS)
class ByteQuelle(override val name: String, private val daten: ByteArray) : ParquetQuelle {
    override val laenge: Long get() = daten.size.toLong()
    override fun readFrom(pos: Long, n: Int): ByteArray {
        require(pos >= 0 && n >= 0 && pos + n <= daten.size) { "ausserhalb der Datei" }
        return daten.copyOfRange(pos.toInt(), pos.toInt() + n)
    }
    override fun closeIt() {}
}
