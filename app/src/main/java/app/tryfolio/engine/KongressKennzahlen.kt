package app.tryfolio.engine

// Metrics on the filings of representatives and senators (0.76): reporting delay per person and the distribution of
// trades by sector, chamber and family. Pure functions without network.
object KongressKennzahlen {

    private const val TAG = 86_400_000L

    // Under the STOCK Act a filing counts as late from 45 days after the trade.
    const val SPAET_TAGE = 45

    const val FENSTER_TAGE = 90

    // A trade with trading day, day the filing was published (both in ms) and estimated amount.
    data class Eintrag(val datum: Long, val gemeldet: Long, val betrag: Double)

    // median and spaet null without an evaluable trade; spaet is the share (0..1) of filings over 45 days.
    data class Verzug(val median: Int?, val spaet: Double?, val anzahl: Int, val geschaefte90: Int, val volumen90: Double)

    // Days from the trade to the filing; null if a value is missing, never negative.
    fun daysOf(datum: Long, gemeldet: Long): Int? =
        if (datum <= 0 || gemeldet <= 0) null else Math.floorDiv(gemeldet - datum, TAG).toInt().coerceAtLeast(0)

    // Middle of the sorted values; with an even number the mean of the two middle ones, rounded to whole days.
    fun median(werte: List<Int>): Int? {
        if (werte.isEmpty()) return null
        val s = werte.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else Math.round((s[n / 2 - 1] + s[n / 2]) / 2.0).toInt()
    }

    fun disclosureDelay(l: List<Eintrag>, jetzt: Long): Verzug {
        val t = l.mapNotNull { daysOf(it.datum, it.gemeldet) }
        val ab = jetzt - FENSTER_TAGE * TAG
        val neu = l.filter { it.datum >= ab && it.datum <= jetzt }
        return Verzug(
            median(t), if (t.isEmpty()) null else t.count { it > SPAET_TAGE }.toDouble() / t.size,
            t.size, neu.size, neu.sumOf { it.betrag },
        )
    }

    // ------------------------------------------------------------ Distribution

    // Buy and sell side of a group: number of trades and estimated total (midpoint of the ranges).
    data class Seite(val kaeufe: Int = 0, val verkaeufe: Int = 0, val kaufSumme: Double = 0.0, val verkaufSumme: Double = 0.0) {
        val summe: Double get() = kaufSumme + verkaufSumme
        val leer: Boolean get() = kaeufe + verkaeufe == 0

        fun plus(kauf: Boolean, betrag: Double) =
            if (kauf) copy(kaeufe = kaeufe + 1, kaufSumme = kaufSumme + betrag) else copy(verkaeufe = verkaeufe + 1, verkaufSumme = verkaufSumme + betrag)
    }

    data class Gruppe(val name: String, val seite: Seite)

    data class Fluss(
        // Sectors by total, descending
        val sektoren: List<Gruppe>,
        val haus: Seite,
        val senat: Seite,
        // Trades of the family (spouse, joint, children) and own ones
        val eigene: Seite,
        val familie: Seite,
        val ohneSektor: Int,
        val gesamt: Int,
    )

    // Family: SP spouse, JT joint, DC dependent child according to the filing; empty means self.
    fun indicatorFamily(inhaber: String): Boolean = inhaber.trim().uppercase() in setOf("SP", "JT", "DC")

    // Trades of the last tage days (by trading day). sektor delivers the name for a symbol or null.
    fun flowOf(handel: List<KongressAuswertung.Handel>, jetzt: Long, sektor: (String) -> String?, tage: Int = FENSTER_TAGE): Fluss {
        val ab = jetzt - tage * TAG
        val im = handel.filter { it.datum in ab..jetzt }
        val nach = LinkedHashMap<String, Seite>()
        var ohne = 0
        var haus = Seite()
        var senat = Seite()
        var eigene = Seite()
        var familie = Seite()
        for (h in im) {
            if (h.gruppe == 'S') senat = senat.plus(h.kauf, h.betrag) else haus = haus.plus(h.kauf, h.betrag)
            if (indicatorFamily(h.inhaber)) familie = familie.plus(h.kauf, h.betrag) else eigene = eigene.plus(h.kauf, h.betrag)
            val s = sektor(h.symbol)
            if (s == null) ohne++ else nach[s] = (nach[s] ?: Seite()).plus(h.kauf, h.betrag)
        }
        return Fluss(
            nach.map { Gruppe(it.key, it.value) }.sortedByDescending { it.seite.summe },
            haus, senat, eigene, familie, ohne, im.size,
        )
    }
}
