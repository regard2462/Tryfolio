package app.tryfolio.engine

import app.tryfolio.data.Candle

// Rechenteile des Exports einer Aktie aus Tageskursen: Rueckgang in frueheren Krisen, Rendite, Abstand zum 200-Tage-Schnitt,
// Verlauf auf 100 bezogen. Beschreibt vergangene Kurse, keine Vorhersage.
object ExportRechnung {
    private const val TAG_MS = 86_400_000L

    // Zeitraeume der Krisen (JJJJ-MM-TT, Hoch bis Tief des S&P 500); key verweist auf den Text "krise.<key>"
    class Fenster(val key: String, val von: String, val bis: String)

    val KRISEN: List<Fenster> = listOf(
        Fenster("dot", "2000-03-24", "2002-10-09"),
        Fenster("fin", "2007-10-09", "2009-03-09"),
        Fenster("euro", "2011-04-29", "2011-10-03"),
        Fenster("corona", "2020-02-19", "2020-03-23"),
        Fenster("zins", "2022-01-03", "2022-10-12"),
    )

    // Tag seit 1970 aus JJJJ-MM-TT; null bei unlesbarem Text
    fun tage(iso: String): Long? {
        if (iso.length < 10 || iso[4] != '-' || iso[7] != '-') return null
        val y = iso.substring(0, 4).toIntOrNull() ?: return null
        val m = iso.substring(5, 7).toIntOrNull() ?: return null
        val d = iso.substring(8, 10).toIntOrNull() ?: return null
        if (m !in 1..12 || d !in 1..31) return null
        val yy = if (m <= 2) y - 1 else y
        val era = yy.floorDiv(400)
        val yoe = yy - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468L
    }

    // Rueckgang vom ersten Kurs des Zeitraums bis zum Tiefstand darin als Anteil (negativ, 0 ohne Rueckgang). null, wenn die
    // Reihe den Zeitraum nicht von Anfang an abdeckt.
    fun rueckgang(kerzen: List<Candle>, von: String, bis: String): Double? {
        val v = tage(von) ?: return null
        val b = tage(bis) ?: return null
        val drin = kerzen.filter { val d = it.t.floorDiv(TAG_MS); d in v..b && it.close > 0.0 }
        if (drin.size < 20) return null
        if (drin.first().t.floorDiv(TAG_MS) - v > 7L) return null
        val start = drin.first().close
        val tief = drin.minOf { it.close }
        return (tief / start - 1.0).coerceAtMost(0.0)
    }

    // Rendite der letzten tage Kalendertage bis zur letzten Kerze; null ohne genug Reihe
    fun rendite(kerzen: List<Candle>, tage: Int): Double? {
        if (kerzen.size < 2) return null
        val letzte = kerzen.last()
        val ziel = letzte.t - tage * TAG_MS
        val start = kerzen.firstOrNull { it.t >= ziel } ?: return null
        if (start.t - ziel > 10 * TAG_MS || start.close <= 0.0 || letzte.close <= 0.0 || start === letzte) return null
        return letzte.close / start.close - 1.0
    }

    // Schwankung in Prozent je Jahr: Standardabweichung der einfachen Tagesrenditen, hochgerechnet mit den Handelstagen der Anlageart
    // (Kryptowerte 365, sonst 252, wie Kursspanne.tageProJahr); null mit weniger als 30 Renditen
    fun schwankungProzent(kerzen: List<Candle>, krypto: Boolean): Double? {
        val tages = kerzen.zipWithNext().mapNotNull { (a, b) -> if (a.close > 0.0 && b.close > 0.0) b.close / a.close - 1.0 else null }
        if (tages.size < 30) return null
        val m = tages.average()
        val sd = kotlin.math.sqrt(tages.sumOf { (it - m) * (it - m) } / (tages.size - 1))
        return sd * kotlin.math.sqrt(Kursspanne.tageProJahr(krypto)) * 100.0
    }

    // Rendite vom ersten bis zum letzten Kurs der Reihe, dieselbe Reihe wie die Grafik "Start = 100"; null ohne brauchbare Enden
    fun renditeReihe(kerzen: List<Candle>): Double? {
        if (kerzen.size < 2) return null
        val a = kerzen.first().close
        val z = kerzen.last().close
        return if (a > 0.0 && z > 0.0 && a.isFinite() && z.isFinite()) z / a - 1.0 else null
    }

    // Abstand des letzten Kurses zum Schnitt der letzten 200 Schlusskurse als Anteil; null mit weniger als 200 Kursen
    fun abstand200(kerzen: List<Candle>): Double? {
        if (kerzen.size < 200) return null
        val schnitt = kerzen.takeLast(200).map { it.close }.average()
        return if (schnitt > 0.0) kerzen.last().close / schnitt - 1.0 else null
    }

    // Auf n Punkte verdichtet und auf 100 bezogen
    fun indexiert(werte: List<Double>, n: Int): List<Double> {
        if (werte.size < 2 || werte.first() <= 0.0 || n < 2) return emptyList()
        return List(n) { i -> werte[(i.toLong() * (werte.size - 1) / (n - 1)).toInt()] / werte.first() * 100.0 }
    }
}
