package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.IpoKalender
import app.tryfolio.market.IpoKalender.Status

// Calculations of the detail sheet of an IPO (0.78): large value in the header, distance to the date, size against the
// other offerings of the calendar, first trading day of the most recent IPOs and the prices since the first listing.
// All from the data that the list has already loaded.
object IpoBlatt {

    private const val TAG_MS = 86_400_000L

    // Comparison and distribution only from this many other offerings on.
    const val MIN_VERGLEICH = 5

    enum class WertArt { KURS, AUSGABE, MITTE, PREIS }

    // Large value in the header: price after the first listing (seit: percent against the issue price), otherwise issue price, middle
    // of the range or the one stated price.
    data class Kopfwert(val art: WertArt, val wert: Double, val seit: Double? = null)

    fun headlineValue(a: IpoKalender.Angebot, kurs: Double?): Kopfwert? {
        val preis = a.preisZahl?.takeIf { it.isFinite() && it > 0 }
        if (a.status == Status.PREIS) {
            if (kurs != null && kurs.isFinite() && kurs > 0) return Kopfwert(WertArt.KURS, kurs, IpoBewertung.changeSinceIssue(preis, kurs))
            return preis?.let { Kopfwert(WertArt.AUSGABE, it) }
        }
        if (preis == null) return null
        val spanne = IpoBewertung.spreadOf(a.preis)
        return if (spanne != null && spanne.first < spanne.second) Kopfwert(WertArt.MITTE, preis) else Kopfwert(WertArt.PREIS, preis)
    }

    // Days from today to the day of the offering: positive in the future, negative in the past.
    fun daysUntil(tag: Long?, heute: Long): Long? = tag?.let { it - heute }

    // Same type: shell companies only against shell companies, all others among each other.
    private fun isSameDealType(a: IpoKalender.Angebot, b: IpoKalender.Angebot) = a.spac == b.spac

    // Volume that is an offering volume (not a placeholder of the prospectus).
    private fun actualDealVolume(a: IpoKalender.Angebot): Double? =
        a.volumen?.takeIf { it.isFinite() && it > 0 && !IpoUebersicht.placeholderFiling(a) }

    // rang: place of this offering by volume among all compared ones (1 = largest), anzahl including this offering.
    const val AUSSER_SKALA_AB = 20.0

    data class Groesse(
        val volumen: Double, val median: Double, val groesstes: Double, val groesstesName: String, val rang: Int, val anzahl: Int,
    ) {
        // A giant offering among the others would squash this offering and the median onto one point: then
        // only these two are measured against each other, the largest is shown as a number without a bar.
        val ausserSkala get() = groesstes > AUSSER_SKALA_AB * maxOf(volumen, median)
        // Length of the bars from 0 to 1 against the largest of the shown values
        private val skala get() = if (ausserSkala) maxOf(volumen, median) else maxOf(volumen, groesstes)
        val anteil get() = volumen / skala
        val anteilMedian get() = median / skala
        val anteilGroesstes get() = (groesstes / skala).coerceAtMost(1.0)
    }

    // Volume of this offering against the other upcoming, filed and started ones of the same type. null without an
    // own volume or with fewer than MIN_VERGLEICH others.
    fun sizeFor(a: IpoKalender.Angebot, alle: List<IpoKalender.Angebot>): Groesse? {
        val eigen = actualDealVolume(a) ?: return null
        val andere = alle.filter { it.deal != a.deal && it.status != Status.ZURUECK && isSameDealType(a, it) }
            .mapNotNull { b -> actualDealVolume(b)?.let { b to it } }
        if (andere.size < MIN_VERGLEICH) return null
        val gross = andere.maxWith(compareBy<Pair<IpoKalender.Angebot, Double>> { it.second }.thenByDescending { it.first.name })
        return Groesse(
            volumen = eigen, median = median(andere.map { it.second }), groesstes = gross.second, groesstesName = gross.first.name,
            rang = 1 + andere.count { it.second > eigen }, anzahl = andere.size + 1,
        )
    }

    fun median(werte: List<Double>): Double {
        val s = werte.sorted()
        if (s.isEmpty()) return Double.NaN
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }

    // werte: result of the first trading day in percent, ascending; eigen: position of this offering in it or -1.
    data class ErsteTage(val werte: List<Double>, val eigen: Int, val imPlus: Int, val median: Double) {
        val schwaechster get() = werte.first()
        val staerkster get() = werte.last()
    }

    // First trading day of the started offerings of the same type. ersterTag: result per offering (key deal), as
    // the list has already computed it. null with fewer than MIN_VERGLEICH values.
    fun firstDayStats(a: IpoKalender.Angebot, alle: List<IpoKalender.Angebot>, ersterTag: Map<String, Double>): ErsteTage? {
        val paare = alle.filter { it.status == Status.PREIS && isSameDealType(a, it) }.distinctBy { it.deal }
            .mapNotNull { b -> ersterTag[b.deal]?.takeIf { it.isFinite() }?.let { b.deal to it } }
            .sortedWith(compareBy<Pair<String, Double>> { it.second }.thenBy { it.first })
        if (paare.size < MIN_VERGLEICH) return null
        val werte = paare.map { it.second }
        return ErsteTage(werte, paare.indexOfFirst { it.first == a.deal }, werte.count { it > 0 }, median(werte))
    }

    // ------------------------------------------------------------ Price after the start

    // Distances from the start in days: one month, half a year, one year.
    val FRISTEN = listOf(30, 182, 365)

    // A period only appears from this many IPOs with a price on.
    const val MIN_VERLAUF = 10

    // The look back reaches this many months; a distance of one year thus exists for the IPOs of one year.
    const val RUECKBLICK_MONATE = 24

    // A started IPO: day of the pricing (days since 1970), issue price and its daily prices.
    class Gestartet(val tag: Long, val preis: Double, val kerzen: List<Candle>)

    // Price against the issue price in percent, tage after the start. null if the period is not yet over, the first
    // trading day is missing from the prices (a different security under the symbol) or the first price does not match the issue price
    // (the price series has been adjusted after a reverse stock split, the issue price has not).
    fun returnAfterListing(g: Gestartet, tage: Int, heute: Long): Double? {
        if (!g.preis.isFinite() || g.preis <= 0 || heute < g.tag + tage) return null
        val kerzen = g.kerzen.filter { it.close.isFinite() && it.close > 0 }.sortedBy { it.t }
        val erste = kerzen.firstOrNull { it.t >= g.tag * TAG_MS } ?: return null
        if (erste.t >= (g.tag + 4) * TAG_MS) return null
        val start = erste.close / g.preis
        if (start <= 0.25 || start >= 4.0) return null
        val ziel = kerzen.firstOrNull { it.t >= (g.tag + tage) * TAG_MS } ?: return null
        if (ziel.t >= (g.tag + tage + 7) * TAG_MS) return null
        return (ziel.close / g.preis - 1.0) * 100.0
    }

    // unter: number below the issue price, median: median performance in percent.
    data class Frist(val tage: Int, val anzahl: Int, val unter: Int, val median: Double) {
        val anteilUnter get() = unter.toDouble() / anzahl
    }

    // Per period the IPOs whose price is known there; periods with too few are missing.
    fun historyOf(liste: List<Gestartet>, heute: Long): List<Frist> = FRISTEN.mapNotNull { f ->
        val w = liste.mapNotNull { returnAfterListing(it, f, heute) }
        if (w.size < MIN_VERLAUF) null else Frist(f, w.size, w.count { it < 0 }, median(w))
    }

    // Daily prices from the day of the first listing (days since 1970), sorted by time.
    fun candlesFrom(kerzen: List<Candle>, abTag: Long?): List<Candle> {
        if (abTag == null) return emptyList()
        return kerzen.filter { it.close.isFinite() && it.close > 0 && it.t / TAG_MS >= abTag }.sortedBy { it.t }
    }
}

// Long-term figures from research, hard-coded: Jay R. Ritter (University of Florida), „Initial Public
// Offerings: Updated Long-run Statistics“, version of 5 October 2026. US IPOs without shell companies,
// without issue prices under 5 dollars, ADRs, funds and banks. Check against the new version once a year.
object IpoForschung {
    const val STAND = "2026-10-05"
    const val LINK = "https://site.warrington.ufl.edu/ritter/files/IPOs-long-run-returns-on-IPOs.pdf"

    // Table 16e, part A: return over three years from the issue price including dividends, IPOs 1975 to 2021.
    // Down to minus 50 percent: 3215, above that up to zero: 1939.
    const val DREI_VON = 1975
    const val DREI_BIS = 2021
    const val DREI_ANZAHL = 9195
    const val DREI_UNTER = 3215 + 1939
    const val DREI_MEDIAN = -16.6

    // Table 20-1: first year from the first closing price, IPOs 1980 to 2024, against companies of the same size.
    const val JAHR_VON = 1980
    const val JAHR_BIS = 2024
    const val JAHR_ANZAHL = 9254
    const val JAHR_IPO = 5.6
    const val JAHR_VERGLEICH = 11.4

    val dreiJahre get() = IpoBlatt.Frist(3 * 365, DREI_ANZAHL, DREI_UNTER, DREI_MEDIAN)
}
