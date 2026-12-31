package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.plattform.SichereDatei
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

// File cache of the daily price series that the calculators need (leverage, margin, backtest, crises): per series a small
// compressed file with fetch time. It keeps the last state across a restart too, so that on a network error "stale allowed"
// applies (Zeitgrenzen). Fixed slots by the hash of the key: the number of files is limited without reading the folder;
// a different key in the same slot replaces the old one.
class TagesreihenDatei(private val ordner: File, private val plaetze: Int = PLAETZE) {

    class Stand(val abgerufen: Long, val kerzen: List<Candle>)

    private fun fileOf(schluessel: String): File =
        File(ordner, "reihe" + ((schluessel.hashCode() and Int.MAX_VALUE) % plaetze) + ".bin")

    fun readFrom(schluessel: String): Stand? = runCatching {
        val bytes = SichereDatei(fileOf(schluessel)).readFrom()
        if (bytes.isEmpty()) return@runCatching null
        DataInputStream(GZIPInputStream(ByteArrayInputStream(bytes))).use { i ->
            if (i.readInt() != KENNUNG) return@runCatching null
            if (i.readUTF() != schluessel) return@runCatching null
            val am = i.readLong()
            val n = i.readInt()
            if (n !in 0..MAX_PUNKTE) return@runCatching null
            Stand(am, List(n) { Candle(i.readLong(), i.readDouble(), i.readDouble(), i.readDouble(), i.readDouble(), i.readDouble()) })
        }
    }.getOrNull()

    fun writeOut(schluessel: String, abgerufen: Long, kerzen: List<Candle>) {
        if (kerzen.size < 2 || kerzen.size > MAX_PUNKTE) return
        runCatching {
            ordner.mkdirs()
            val roh = ByteArrayOutputStream()
            GZIPOutputStream(roh).use { gz ->
                DataOutputStream(gz).use { o ->
                    o.writeInt(KENNUNG)
                    o.writeUTF(schluessel)
                    o.writeLong(abgerufen)
                    o.writeInt(kerzen.size)
                    for (k in kerzen) { o.writeLong(k.t); o.writeDouble(k.open); o.writeDouble(k.high); o.writeDouble(k.low); o.writeDouble(k.close); o.writeDouble(k.volume) }
                }
            }
            SichereDatei(fileOf(schluessel)).writeOut(roh.toByteArray())
        }
    }

    companion object {
        private const val KENNUNG = 0x54524431
        const val PLAETZE = 48
        // The whole listing history of a security since 1928 has a good 25,000 trading days
        const val MAX_PUNKTE = 30_000
    }
}
