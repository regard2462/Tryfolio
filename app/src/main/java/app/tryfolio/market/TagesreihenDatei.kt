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

// Datei-Zwischenspeicher der Tageskursreihen, die die Rechner brauchen (Hebel, Margin, Backtest, Krisen): je Reihe eine kleine
// gepackte Datei mit Abrufzeit. Er haelt den letzten Stand auch ueber einen Neustart, damit bei einem Netzfehler "veraltet erlaubt"
// gilt (Zeitgrenzen). Feste Plaetze nach dem Hash des Schluessels: die Zahl der Dateien ist begrenzt, ohne den Ordner zu lesen;
// ein anderer Schluessel auf demselben Platz ersetzt den alten.
class TagesreihenDatei(private val ordner: File, private val plaetze: Int = PLAETZE) {

    class Stand(val abgerufen: Long, val kerzen: List<Candle>)

    private fun datei(schluessel: String): File =
        File(ordner, "reihe" + ((schluessel.hashCode() and Int.MAX_VALUE) % plaetze) + ".bin")

    fun lesen(schluessel: String): Stand? = runCatching {
        val bytes = SichereDatei(datei(schluessel)).lesen()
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

    fun schreiben(schluessel: String, abgerufen: Long, kerzen: List<Candle>) {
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
            SichereDatei(datei(schluessel)).schreiben(roh.toByteArray())
        }
    }

    companion object {
        private const val KENNUNG = 0x54524431
        const val PLAETZE = 48
        // Die ganze Notierungszeit eines Werts seit 1928 hat gut 25.000 Handelstage
        const val MAX_PUNKTE = 30_000
    }
}
