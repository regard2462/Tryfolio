package app.tryfolio.engine

// Review of the put/call ratio of equity options [0.78]: Cboe archive file with one value per trading day
// (November 2006 to October 2019). The Cboe terms permit a copy for personal, non-commercial
// use, but neither redistribution nor storage in a data set: the app therefore downloads the file only
// on the device, keeps it only in working memory and ships none of it. Here are address, reader and calculation.
object PutCallRueckblick {

    const val ADRESSE = "https://cdn.cboe.com/resources/options/volume_and_call_put_ratios/equitypc.csv"
    const val SEITE = "https://www.cboe.com/us/options/market_statistics/historical_data/"

    // Width of a class of the distribution and its range (values below and above count into the first and last class)
    const val SCHRITT = 0.05
    const val UNTEN = 0.35
    const val OBEN = 1.10
    const val MINDEST_TAGE = 250

    // werte: sorted ascending; vonJahr and bisJahr: first and last year with a value
    class Archiv(val werte: List<Double>, val vonJahr: Int, val bisJahr: Int)

    // Lines "M/T/JJJJ,CALL,PUT,TOTAL,P/C Ratio"; everything before (note text, header) and unreadable lines are skipped.
    // null with fewer than MINDEST_TAGE days.
    fun readFrom(csv: String): Archiv? {
        val werte = ArrayList<Double>()
        var von = Int.MAX_VALUE
        var bis = Int.MIN_VALUE
        for (zeile in csv.lineSequence()) {
            val t = zeile.split(',')
            if (t.size < 5) continue
            val datum = t[0].trim().split('/')
            if (datum.size != 3) continue
            val monat = datum[0].toIntOrNull() ?: continue
            val tag = datum[1].toIntOrNull() ?: continue
            val jahr = datum[2].toIntOrNull() ?: continue
            if (monat !in 1..12 || tag !in 1..31 || jahr !in 1990..2100) continue
            val v = t[t.size - 1].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 && it < 10.0 } ?: continue
            werte += v
            if (jahr < von) von = jahr
            if (jahr > bis) bis = jahr
        }
        if (werte.size < MINDEST_TAGE) return null
        werte.sort()
        return Archiv(werte, von, bis)
    }

    // Share of the days in the archive with a smaller value, percent
    fun rankOf(a: Archiv, wert: Double): Double {
        var lo = 0
        var hi = a.werte.size
        while (lo < hi) {
            val mitte = (lo + hi) ushr 1
            if (a.werte[mitte] < wert) lo = mitte + 1 else hi = mitte
        }
        return lo * 100.0 / a.werte.size
    }

    fun median(a: Archiv): Double {
        val n = a.werte.size
        return if (n % 2 == 1) a.werte[n / 2] else (a.werte[n / 2 - 1] + a.werte[n / 2]) / 2.0
    }

    // Number of classes of the distribution
    val KLASSEN: Int = Math.round((OBEN - UNTEN) / SCHRITT).toInt()

    // Class of a value (0 to KLASSEN - 1)
    fun classFor(wert: Double): Int = Math.floor((wert - UNTEN) / SCHRITT + 1e-9).toInt().coerceIn(0, KLASSEN - 1)

    // Share of the days per class, percent
    fun distributionOf(a: Archiv): List<Double> {
        val n = IntArray(KLASSEN)
        for (v in a.werte) n[classFor(v)]++
        return n.map { it * 100.0 / a.werte.size }
    }
}
