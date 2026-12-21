package app.tryfolio.market

import app.tryfolio.engine.XlsTabelle

// One file picker for both metal exchanges: recognized by content, not by name. The LME's Excel file is a
// ZIP archive (xlsx), the COMEX one an OLE2 compound file (xls).
object LagerDatei {

    enum class Art { LME, COMEX, KEINE }

    class Ergebnis(val art: Art, val anzahl: Int)

    private fun isZipFile(b: ByteArray) = b.size > 4 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte()

    fun readIn(bytes: ByteArray, lme: LmeLagerAbruf, comex: ComexLagerAbruf): Ergebnis {
        if (XlsTabelle.isCompoundFile(bytes)) {
            val n = comex.readIn(bytes)
            return if (n > 0) Ergebnis(Art.COMEX, n) else Ergebnis(Art.KEINE, 0)
        }
        if (isZipFile(bytes)) {
            val n = lme.readIn(bytes)
            return if (n > 0) Ergebnis(Art.LME, n) else Ergebnis(Art.KEINE, 0)
        }
        return Ergebnis(Art.KEINE, 0)
    }
}
