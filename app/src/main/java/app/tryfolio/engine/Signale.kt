package app.tryfolio.engine

import app.tryfolio.data.Quote
import app.tryfolio.market.Handelnde
import app.tryfolio.market.SecInsider

// Signals box on the security page and metrics of the insider list (0.76). Pure functions without network:
// the UI delivers the loaded data and only shows what is there.
object Signale {

    private const val TAG = 86_400_000L

    const val KONGRESS_TAGE = 90
    const val STUFUNG_TAGE = 30

    const val INSIDER_TAGE = 90

    // Last day covered by the insider data (JJJJ-MM-TT): its state, otherwise the latest filing, at most today.
    fun dataEndDate(stand: String, juengste: String?, heute: String): String = minOf(heute, stand.ifBlank { juengste ?: heute })

    // Days the state of the data may lie behind today (weekend, filing delay) before the line names it.
    const val STAND_TOLERANZ_TAGE = 4L

    // State of the data (JJJJ-MM-TT) if it lies more than STAND_TOLERANZ_TAGE days before today; otherwise null. The window of
    // the lines always reaches up to today, the state says how far the data within it actually reaches.
    fun outdatedAsOf(stand: String?, heute: java.time.LocalDate): String? {
        val tag = stand?.let { runCatching { java.time.LocalDate.parse(it.trim().take(10)) }.getOrNull() } ?: return null
        return tag.toString().takeIf { tag.isBefore(heute.minusDays(STAND_TOLERANZ_TAGE)) }
    }

    // Window of the lines Insider and Kongress (Congress): 90 days up to ende, the security pages calculate with ende = null, i.e.
    // up to today. Without an end (null or unreadable) or with an end after today it ends today.
    fun windowOf(ende: String?, heute: java.time.LocalDate): Konvergenz.Fenster {
        val tag = ende?.let { runCatching { java.time.LocalDate.parse(it.trim().take(10)) }.getOrNull() }?.takeIf { !it.isAfter(heute) } ?: heute
        return Konvergenz.windowOf(tag)
    }

    // First day of the window of the insider line (JJJJ-MM-TT, trade date): 90 days before secEnde, without an end (null) 90 days
    // before today. The security pages always take today, so that no filing older than 90 days counts.
    fun insiderStartDate(secEnde: String?, heute: java.time.LocalDate): String =
        if (secEnde != null) windowOf(secEnde, heute).ab else heute.minusDays(INSIDER_TAGE.toLong()).toString()

    // Insider trend of the line: US filings first, then BaFin, then the registers of further countries; per source only if
    // it carries transactions of the security and a purchase or sale lies in the window. Box, scale, widget and the
    // sheets behind them calculate with this function.
    fun insider(
        sec: List<SecInsider.Geschaeft>?, bafin: List<app.tryfolio.market.Bafin.Geschaeft>?,
        welt: List<app.tryfolio.market.EuInsider.Geschaeft>?, secEnde: String?, heute: java.time.LocalDate,
    ): InsiderTrend.Ergebnis? =
        sec?.takeIf { it.isNotEmpty() }?.let { SecInsider.trend(it, insiderStartDate(secEnde, heute)) }
            ?: bafin?.takeIf { it.isNotEmpty() }?.let { app.tryfolio.market.Bafin.trend(it, insiderStartDate(null, heute)) }
            ?: welt?.takeIf { it.isNotEmpty() }?.let { app.tryfolio.market.EuInsider.trend(it, insiderStartDate(null, heute)) }

    data class Kongress(val kaeufe: Int, val verkaeufe: Int)

    // Transactions of representatives and senators that became public in the window (day of the filing, as for
    // convergence: a transaction only becomes known with the filing); null without a transaction.
    fun congressOf(eintraege: List<Handelnde.Eintrag>, f: Konvergenz.Fenster): Kongress? {
        val g = congressTrades(eintraege, f)
        val k = g.count { it.kauf }
        val v = g.count { it.verkauf }
        return if (k + v == 0) null else Kongress(k, v)
    }

    // The transactions behind the Congress line, newest filing first.
    fun congressTrades(eintraege: List<Handelnde.Eintrag>, f: Konvergenz.Fenster): List<app.tryfolio.market.Kongress.Geschaeft> =
        eintraege.filter { it.gruppe == Handelnde.Gruppe.HAUS || it.gruppe == Handelnde.Gruppe.SENAT }
            .flatMap { it.geschaefte }.filter { (it.kauf || it.verkauf) && it.oeffentlich in f.abMs..f.bisMs }.sortedByDescending { it.oeffentlich }

    data class Stufen(val hoch: Int, val ab: Int)

    // Upgrades and downgrades of the last tage days; reaffirmations and neutral initial ratings do not count.
    fun recentRatingChanges(urteile: List<Analystenbilanz.Urteil>, jetzt: Long, tage: Int = STUFUNG_TAGE): Stufen? {
        val ab = jetzt - tage * TAG
        val r = urteile.filter { it.zeit in ab..jetzt }.mapNotNull { Analystenbilanz.directionOf(it) }
        val hoch = r.count { it > 0 }
        val runter = r.count { it < 0 }
        return if (hoch + runter == 0) null else Stufen(hoch, runter)
    }

    // Unusual options, bought only: count, split into calls and puts, sum of the premiums (dollars). Sold and
    // unclear contracts show no direction and do not count here (the card Optionen lists them separately).
    data class Optionen(val anzahl: Int, val calls: Int, val puts: Int, val praemie: Double)

    fun optionsOf(e: Optionsanalyse.Ergebnis): Optionen? {
        val gekauft = e.auffaellig.filter { it.seite == Optionsanalyse.Seite.KAUF }
        if (gekauft.isEmpty()) return null
        val c = gekauft.count { it.kontrakt.call }
        return Optionen(gekauft.size, c, gekauft.size - c, gekauft.sumOf { it.praemie })
    }

    // ------------------------------------------------------------ Insider list

    // Price and market value in US dollars from a price response in euros (nativePrice to price is the exchange rate);
    // null if the security is not quoted in dollars.
    data class Dollar(val kurs: Double, val marktwert: Double)

    fun dollar(q: Quote?): Dollar? {
        if (q == null || q.nativeCurrency != "USD" || q.price <= 0 || q.nativePrice <= 0) return null
        return Dollar(q.nativePrice, q.marketCap * q.nativePrice / q.price)
    }

    // Price change since the transaction (0,1 = +10 %); null without a price.
    fun changeSincePurchase(preis: Double, kurs: Double): Double? = if (preis > 0 && kurs > 0) kurs / preis - 1 else null

    // Value of the transaction relative to the company's market value (0,001 = 0,1 %); null without market value.
    fun shareOfMarketValue(wert: Double, marktwert: Double): Double? = if (wert > 0 && marktwert > 0) wert / marktwert else null

    // Share of sales from pre-arranged plans (Rule 10b5-1) in the sales sum; null without sales.
    fun plannedShare(l: List<SecInsider.Geschaeft>): Double? {
        val v = l.filter { !it.kauf && it.wert > 0 && !it.unplausibel }
        val summe = v.sumOf { it.wert }
        return if (summe <= 0) null else v.filter { it.plan }.sumOf { it.wert } / summe
    }
}
