package app.tryfolio.engine

// Bear markets: all drawdowns of an index from 20 % below the high with start, depth, duration to the low and to the recovery.
// The drawdowns themselves are calculated by the warning sign review (WarnRueckblick.ereignisse, there from 10 %) from the daily series;
// here they are only selected and averaged.
object Baerenmaerkte {

    // Drawdown from 20 % below the high: day of the high (days since 1970), depth in percent, days to the low and until the price
    // reached the old high again (null: not yet)
    data class Baer(val hoch: Int, val tiefe: Double, val bisTief: Int, val bisErholt: Int?)

    data class Bild(val liste: List<Baer>, val vonJahr: Int, val mittelTiefe: Double, val mittelBisTief: Int, val mittelBisErholt: Int?)

    const val AB = 20.0

    // All drawdowns from 20 % of an index from the warning sign review (calculated there already from 10 %), oldest first
    fun aus(d: WarnRueckblick.Datei?, id: String): Bild? {
        val x = d?.indizes?.firstOrNull { it.id == id } ?: return null
        val liste = x.ereignisse.filter { it.tiefe >= AB }.sortedBy { it.hoch }
            .map { Baer(it.hoch, it.tiefe, it.tief - it.hoch, it.erholt?.let { e -> e - it.hoch }) }
        if (liste.isEmpty()) return null
        val erholt = liste.mapNotNull { it.bisErholt }
        return Bild(
            liste, java.time.LocalDate.ofEpochDay(x.von.toLong()).plusDays(7).year, liste.map { it.tiefe }.average(),
            Math.round(liste.map { it.bisTief }.average()).toInt(), if (erholt.isEmpty()) null else Math.round(erholt.average()).toInt(),
        )
    }

    // Days as full months (commercially rounded, at least 1)
    fun monthsOf(tage: Int): Int = Math.round(tage / 30.4375).toInt().coerceAtLeast(1)
}
