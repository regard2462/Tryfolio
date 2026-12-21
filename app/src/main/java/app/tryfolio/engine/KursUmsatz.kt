package app.tryfolio.engine

import app.tryfolio.data.Candle

// [0.78] Price and volume after Kostolany: direction of an index over three months against the direction of the trading volume.
//   falls on high volume                   buying zone (hasty selling, the shares move into firm hands)
//   rises on low volume                    early upswing
//   rises for a long time, high volume     selling zone (broad participation after a long rise)
//   falls on low volume                    early downswing
// Price: change over KURZ trading days, from SCHWELLE_KURS percent a direction counts; "for a long time" additionally means
// in the plus over LANG trading days. Volume: mean of the last KURZ trading days against the mean of the LANG days before, from
// SCHWELLE_UMSATZ percent distance high or low. Everything else yields no zone.
object KursUmsatz {
    enum class Zone { KAUFZONE, FRUEHER_AUFSCHWUNG, VERKAUFSZONE, FRUEHER_ABSCHWUNG, KEINE }

    // kurs and kursLang: change in percent; umsatz: distance to the mean of the year before in percent; tag: last trading day (ms).
    data class Ergebnis(val zone: Zone, val kurs: Double, val kursLang: Double, val umsatz: Double, val tag: Long)

    const val KURZ = 63
    const val LANG = 252
    const val SCHWELLE_KURS = 2.0
    const val SCHWELLE_UMSATZ = 10.0

    fun zone(kurs: Double, kursLang: Double, umsatz: Double): Zone {
        val steigt = kurs >= SCHWELLE_KURS
        val faellt = kurs <= -SCHWELLE_KURS
        val hoch = umsatz >= SCHWELLE_UMSATZ
        val niedrig = umsatz <= -SCHWELLE_UMSATZ
        return when {
            faellt && hoch -> Zone.KAUFZONE
            steigt && niedrig -> Zone.FRUEHER_AUFSCHWUNG
            steigt && hoch && kursLang > 0 -> Zone.VERKAUFSZONE
            faellt && niedrig -> Zone.FRUEHER_ABSCHWUNG
            else -> Zone.KEINE
        }
    }

    // kerzen: daily candles with volume, ascending. heute (day since 1970): the current day does not count, its volume
    // is still incomplete. null without enough days with volume.
    fun auswerten(kerzen: List<Candle>, heute: Long): Ergebnis? {
        val k = kerzen.filter { it.close > 0 && it.close.isFinite() && it.volume > 0 && Math.floorDiv(it.t, 86_400_000L) < heute }
        if (k.size < KURZ + LANG + 1) return null
        val n = k.size
        val kurs = (k[n - 1].close / k[n - 1 - KURZ].close - 1) * 100
        val kursLang = (k[n - 1].close / k[n - 1 - LANG].close - 1) * 100
        val jetzt = k.subList(n - KURZ, n).map { it.volume }.average()
        val davor = k.subList(n - KURZ - LANG, n - KURZ).map { it.volume }.average()
        if (!(davor > 0)) return null
        val umsatz = (jetzt / davor - 1) * 100
        return Ergebnis(zone(kurs, kursLang, umsatz), kurs, kursLang, umsatz, k[n - 1].t)
    }
}
