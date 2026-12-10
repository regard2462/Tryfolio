package app.tryfolio.engine

// Quelle mit wahlfreiem Lesen fuer Dateien, die nicht in den Speicher passen (Parquet-Dateien von mehreren Gigabyte). Die Plattformen
// liefern sie fuer eine gewaehlte Datei (Desktop: RandomAccessFile, Android: Dateikanal des Dokuments). pos ist ein Byte-Versatz als Long,
// denn die Datei kann ueber 2 GB gross sein. lesen liefert genau n Bytes oder wirft eine Ausnahme.
interface ParquetQuelle {
    val name: String
    val laenge: Long
    fun lesen(pos: Long, n: Int): ByteArray
    fun schliessen()
}

// Quelle ueber ein Byte-Feld (kleine Dateien, Tests, iOS)
class ByteQuelle(override val name: String, private val daten: ByteArray) : ParquetQuelle {
    override val laenge: Long get() = daten.size.toLong()
    override fun lesen(pos: Long, n: Int): ByteArray {
        require(pos >= 0 && n >= 0 && pos + n <= daten.size) { "ausserhalb der Datei" }
        return daten.copyOfRange(pos.toInt(), pos.toInt() + n)
    }
    override fun schliessen() {}
}
