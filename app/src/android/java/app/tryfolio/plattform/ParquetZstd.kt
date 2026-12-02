package app.tryfolio.plattform

import app.tryfolio.engine.ParquetKompression

// ZSTD fuer den Parquet-Import: zstd-jni (BSD 2-Clause) mit den nativen Teilen fuer Android. Scheitert das Laden auf einem
// Geraet, meldet der Import, dass die Kompression fehlt, und die Person exportiert als CSV oder mit Snappy.
object ParquetZstd {
    fun installieren() {
        ParquetKompression.zstd = { d, n ->
            try {
                com.github.luben.zstd.Zstd.decompress(d, n)
            } catch (t: Throwable) {
                // Nur die Art des Fehlers, nie Daten
                android.util.Log.w("ParquetZstd", t.toString())
                throw t
            }
        }
    }
}
