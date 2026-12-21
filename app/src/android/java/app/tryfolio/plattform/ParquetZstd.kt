package app.tryfolio.plattform

import app.tryfolio.engine.ParquetKompression

// ZSTD for the Parquet import: zstd-jni (BSD 2-Clause) with the native parts for Android. If loading fails on a
// device, the import reports that the compression is missing, and the user exports as CSV or with Snappy.
object ParquetZstd {
    fun installieren() {
        ParquetKompression.zstd = { d, n ->
            try {
                com.github.luben.zstd.Zstd.decompress(d, n)
            } catch (t: Throwable) {
                // Only the type of error, never data
                android.util.Log.w("ParquetZstd", t.toString())
                throw t
            }
        }
    }
}
