package app.tryfolio.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

// Cache of the daily closing prices for the overview in copy trading: per stock the prices, the time of the
// fetch and how many days back they reach. An empty series means: Yahoo does not know the stock (not asked again until it
// expires). Binary format, gzip-packed, so that a thousand stocks need little space on the device.
object KurseSpeicher {

    private const val KENNUNG = 0x4B533031
    private const val MAX_EINTRAEGE = 20_000
    private const val MAX_PUNKTE = 5_000

    class Eintrag(val symbol: String, val am: Long, val tage: Int, val kurse: KongressAuswertung.Kurse)

    fun writeOut(eintraege: Collection<Eintrag>): ByteArray {
        val roh = ByteArrayOutputStream()
        GZIPOutputStream(roh).use { gz ->
            DataOutputStream(gz).use { o ->
                o.writeInt(KENNUNG)
                o.writeInt(eintraege.size)
                for (e in eintraege) {
                    o.writeUTF(e.symbol)
                    o.writeLong(e.am)
                    o.writeInt(e.tage)
                    val n = e.kurse.anzahl
                    o.writeInt(n)
                    for (i in 0 until n) o.writeInt(e.kurse.dayAt(i))
                    for (i in 0 until n) o.writeFloat(e.kurse.valueAt(i))
                }
            }
        }
        return roh.toByteArray()
    }

    // null for a foreign format or a damaged file.
    fun readFrom(bytes: ByteArray): List<Eintrag>? = runCatching {
        DataInputStream(GZIPInputStream(ByteArrayInputStream(bytes))).use { i ->
            if (i.readInt() != KENNUNG) return@runCatching null
            val anzahl = i.readInt()
            if (anzahl !in 0..MAX_EINTRAEGE) return@runCatching null
            val aus = ArrayList<Eintrag>(anzahl)
            repeat(anzahl) {
                val symbol = i.readUTF()
                val am = i.readLong()
                val tage = i.readInt()
                val n = i.readInt()
                if (n !in 0..MAX_PUNKTE) return@runCatching null
                val t = IntArray(n) { i.readInt() }
                val w = FloatArray(n) { i.readFloat() }
                aus += Eintrag(symbol, am, tage, KongressAuswertung.Kurse(t, w))
            }
            aus
        }
    }.getOrNull()

    // Fetch range (Yahoo range) for this many days back, together with the days it covers.
    fun rangeOf(tageZurueck: Long): Pair<String, Int> = when {
        tageZurueck <= 150 -> "6mo" to 180
        tageZurueck <= 335 -> "1y" to 365
        tageZurueck <= 700 -> "2y" to 730
        else -> "5y" to 1825
    }

    // Fresh enough: not older than stunden and reaching far enough back.
    fun freshOne(e: Eintrag?, jetzt: Long, noetigeTage: Int, stunden: Int = 6): Boolean =
        e != null && jetzt - e.am in 0..(stunden * 3_600_000L) && e.tage >= noetigeTage
}
