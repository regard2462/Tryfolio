package app.tryfolio.engine

import app.tryfolio.market.Catalog
import app.tryfolio.market.Gleichwerte
import app.tryfolio.market.Quartalsblick
import app.tryfolio.market.Quartalszahlen
import kotlin.math.abs

// Overview of the quarterly figures of a stock (5.97): expectations from the app's earnings calendar and from Yahoo,
// plus points that put the figures into context. Only describe, recommend nothing.
object Quartalsueberblick {

    // Origin of an estimate: KALENDER = earnings calendar of the app, YAHOO = Yahoo Finance
    enum class Quelle { KALENDER, YAHOO }

    // Expectation of a value (earnings per share or revenue) from a source; waehrung as ISO code ("USD").
    data class Erwartung(
        val quelle: Quelle,
        val mittel: Double?,
        val tief: Double?,
        val hoch: Double?,
        val analysten: Int?,
        val vorjahr: Double?,
        val waehrung: String,
    )

    // Change of the earnings estimate in the last 30 and 90 days (Yahoo epsTrend) and number of analysts who
    // raised or lowered in 30 days.
    data class Revision(val jetzt: Double, val vor30: Double?, val vor90: Double?, val hoch30: Int?, val runter30: Int?)

    enum class PunktArt {
        GEWINN_WACHSTUM,       // a = expected, b = prior year, p = change in percent
        GEWINN_RUECKGANG,      // a, b, p (p negative)
        GEWINN_AUS_VERLUST,    // Prior year loss (b < 0), expected profit (a > 0)
        VERLUST_ERWARTET,      // a < 0 (with or without prior year; b can be null)
        UMSATZ_VERAENDERUNG,   // a = expected revenue, b = prior year, p = change in percent
        SPANNE_WEIT,           // a = low, b = high, n = analysts; spread (high - low) / |mean| > SPANNE_WEIT_AB
        SPANNE_ENG,            // a, b, n; otherwise
        SCHAETZUNG_HOCH,       // a = now, b = 30 days ago, p = change in percent > +1, n = up30, m = down30
        SCHAETZUNG_RUNTER,     // p < -1
        SCHAETZUNG_GLEICH,     // otherwise
        TREFFER,               // n = quarters above expectation, m = quarters with comparison, p = mean deviation in percent
        GEMELDET_UEBER,        // a = reported, b = expected, p = deviation in percent (> +2)
        GEMELDET_UNTER,        // p < -2
        GEMELDET_WIE_ERWARTET, // otherwise
    }

    data class Punkt(val art: PunktArt, val a: Double? = null, val b: Double? = null, val p: Double? = null, val n: Int? = null, val m: Int? = null)

    data class Ueberblick(
        val gewinn: List<Erwartung>,      // Earnings per share, calendar first
        val umsatz: List<Erwartung>,      // Revenue of the quarter, calendar first
        val gemeldet: Double?,            // reported earnings per share (calendar), after the figures
        val abweichung: Double?,          // Deviation reported against expected in percent (calendar, otherwise calculated)
        val quartal: String?,             // Quarter according to the calendar (such as "Sep/2026"), otherwise quarter end from Yahoo
        val revision: Revision?,
        val verlauf: List<Quartalsblick.Quartal>, // at most the last VERLAUF quarters, oldest first
        val punkte: List<Punkt>,
        val gemeldetWaehrung: String = "USD", // Currency of the reported earnings (Yahoo history in the reporting currency, calendar in dollars)
    )

    const val SPANNE_WEIT_AB = 0.2
    const val VERLAUF = 4

    private val MONATE = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
        "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
    )

    private fun isQuarterMatch(quartal: String?, quartalsende: String?): Boolean {
        if (quartal.isNullOrBlank() || quartalsende.isNullOrBlank()) return true
        val m = Regex("^([A-Za-z]{3})/(\\d{4})$").matchEntire(quartal.trim()) ?: return true
        val monat = MONATE[m.groupValues[1].lowercase()] ?: return true
        val jahr = m.groupValues[2].toIntOrNull() ?: return true
        val ende = runCatching { java.time.LocalDate.parse(quartalsende.trim()) }.getOrNull() ?: return true
        return abs((jahr * 12 + monat) - (ende.year * 12 + ende.monthValue)) <= 1
    }

    // Do the expectations from Yahoo belong to this date? Yahoo keeps them for the next date; after the figures
    // they already apply to the following quarter. Matching: not yet reported, quarter agrees, Yahoo date at most
    // TOLERANZ_TAGE from the calendar day, without a Yahoo date a quarter end up to 120 days before the calendar day.
    fun fitsTo(t: Quartalszahlen.Termin, y: Quartalsblick.Daten): Boolean {
        if (t.eps != null) return false
        if (!isQuarterMatch(t.quartal, y.quartalsende)) return false
        y.termin?.let { return abs(Math.floorDiv(it, 86_400_000L) - t.tag) <= TOLERANZ_TAGE }
        val ende = y.quartalsende?.let { runCatching { java.time.LocalDate.parse(it).toEpochDay() }.getOrNull() } ?: return false
        return t.tag - ende in 0..120
    }

    const val TOLERANZ_TAGE = 7

    fun buildOverview(t: Quartalszahlen.Termin, yAlle: Quartalsblick.Daten?): Ueberblick {
        // Expectations from Yahoo only if they belong to this date; the history always applies
        val y = yAlle?.takeIf { fitsTo(t, it) }
        // Calendar first, Yahoo behind it; if the Yahoo range is missing, the values from calendarEvents as a substitute
        val gewinn = ArrayList<Erwartung>()
        if (t.epsErwartet != null || t.epsVorjahr != null) {
            gewinn += Erwartung(Quelle.KALENDER, t.epsErwartet, null, null, t.schaetzungen, t.epsVorjahr, "USD")
        }
        val yGewinn = y?.let { it.gewinn ?: it.gewinnMittel?.let { m -> Quartalsblick.Spanne(m, it.gewinnTief, it.gewinnHoch, null, null, null) } }
        if (yGewinn != null && yGewinn.mittel != null) {
            gewinn += Erwartung(Quelle.YAHOO, yGewinn.mittel, yGewinn.tief, yGewinn.hoch, yGewinn.analysten, yGewinn.vorjahr, y?.gewinnWaehrung ?: "USD")
        }
        val umsatz = ArrayList<Erwartung>()
        if (t.umsatz != null) {
            umsatz += Erwartung(Quelle.KALENDER, t.umsatz, null, null, null, null, "USD")
        }
        val yUmsatz = y?.let { it.umsatz ?: it.umsatzMittel?.let { m -> Quartalsblick.Spanne(m, it.umsatzTief, it.umsatzHoch, null, null, null) } }
        if (yUmsatz != null && yUmsatz.mittel != null) {
            umsatz += Erwartung(Quelle.YAHOO, yUmsatz.mittel, yUmsatz.tief, yUmsatz.hoch, yUmsatz.analysten, yUmsatz.vorjahr, y?.umsatzWaehrung ?: y?.gewinnWaehrung ?: "USD")
        }
        val verlauf = yAlle?.verlauf.orEmpty().takeLast(VERLAUF)
        // Reported quarter according to the Yahoo history, if it belongs to this date: the security page shows the same row,
        // so reported earnings, expectation and deviation come from the same row here (not from two sources)
        val zeile = verlauf.lastOrNull { it.ist != null && it.erwartet != null && it.erwartet != 0.0 }
            ?.takeIf { t.eps != null && isQuarterMatch(t.quartal, it.ende) }
        val gemeldet = zeile?.ist ?: t.eps
        val abweichung = if (zeile != null) Gewinnueberraschung.deviationFromEstimate(zeile.ist, zeile.erwartet) ?: zeile.abweichung
        else Gewinnueberraschung.deviationFromEstimate(gemeldet, t.epsErwartet) ?: t.abweichung
        val revision = y?.let { d -> d.gewinnJetzt?.let { Revision(it, d.gewinnVor30, d.gewinnVor90, d.hoch30, d.runter30) } }
        val punkte = ArrayList<Punkt>()

        // 1. reported number against the expectation (calendar, otherwise Yahoo in dollars like the reported number)
        val erwartet = zeile?.erwartet ?: gewinn.firstOrNull { it.quelle == Quelle.KALENDER && it.mittel != null }?.mittel
            ?: gewinn.firstOrNull { it.quelle == Quelle.YAHOO && it.mittel != null && it.waehrung == "USD" }?.mittel
        if (gemeldet != null && erwartet != null) {
            val p = Gewinnueberraschung.deviationFromEstimate(gemeldet, erwartet) ?: t.abweichung ?: 0.0
            punkte += Punkt(
                when (Gewinnueberraschung.verdictOf(p)) {
                    Gewinnueberraschung.Urteil.UEBERTROFFEN -> PunktArt.GEMELDET_UEBER
                    Gewinnueberraschung.Urteil.VERFEHLT -> PunktArt.GEMELDET_UNTER
                    Gewinnueberraschung.Urteil.WIE_ERWARTET -> PunktArt.GEMELDET_WIE_ERWARTET
                },
                a = gemeldet,
                b = erwartet,
                p = p,
            )
        }

        // 2. expected earnings against the prior year
        val mitVorjahr = gewinn.firstOrNull { it.mittel != null && it.vorjahr != null }
        if (mitVorjahr != null) {
            val a = mitVorjahr.mittel!!
            val b = mitVorjahr.vorjahr!!
            when {
                a < 0 -> punkte += Punkt(PunktArt.VERLUST_ERWARTET, a = a, b = b)
                b < 0 -> punkte += Punkt(PunktArt.GEWINN_AUS_VERLUST, a = a, b = b)
                abs(b) >= 0.01 -> {
                    val p = (a - b) / abs(b) * 100.0
                    punkte += Punkt(if (p >= 0.0) PunktArt.GEWINN_WACHSTUM else PunktArt.GEWINN_RUECKGANG, a = a, b = b, p = p)
                }
            }
        } else {
            val a = gewinn.firstNotNullOfOrNull { it.mittel }
            if (a != null && a < 0) punkte += Punkt(PunktArt.VERLUST_ERWARTET, a = a, b = null)
        }

        // 3. expected revenue against the prior year
        umsatz.firstOrNull { it.mittel != null && it.vorjahr != null && it.vorjahr > 0 }?.let {
            val a = it.mittel!!
            val b = it.vorjahr!!
            punkte += Punkt(PunktArt.UMSATZ_VERAENDERUNG, a = a, b = b, p = (a - b) / b * 100.0)
        }

        // 4. breadth of the estimate (Yahoo), analyst count null counts as sufficient
        gewinn.firstOrNull { it.quelle == Quelle.YAHOO }?.let { e ->
            val tief = e.tief
            val hoch = e.hoch
            val mittel = e.mittel
            if (tief != null && hoch != null && mittel != null && abs(mittel) >= 0.01 && tief < hoch &&
                (e.analysten == null || e.analysten >= 2)
            ) {
                val art = if ((hoch - tief) / abs(mittel) > SPANNE_WEIT_AB) PunktArt.SPANNE_WEIT else PunktArt.SPANNE_ENG
                punkte += Punkt(art, a = tief, b = hoch, n = e.analysten)
            }
        }

        // 5. movement of the earnings estimate against 30 days ago
        val vor30 = revision?.vor30
        if (revision != null && vor30 != null && abs(vor30) >= 0.01) {
            val p = (revision.jetzt - vor30) / abs(vor30) * 100.0
            punkte += Punkt(
                when {
                    p > 1.0 -> PunktArt.SCHAETZUNG_HOCH
                    p < -1.0 -> PunktArt.SCHAETZUNG_RUNTER
                    else -> PunktArt.SCHAETZUNG_GLEICH
                },
                a = revision.jetzt,
                b = vor30,
                p = p,
                n = revision.hoch30,
                m = revision.runter30,
            )
        }

        // 6. reported quarters against the respective expectation
        val verglichen = verlauf.filter { it.ist != null && it.erwartet != null }
        val werteDa = verglichen.any { it.abweichung != null || it.erwartet != 0.0 }
        if (verglichen.size >= 2 && werteDa) {
            val werte = verglichen.mapNotNull { q ->
                q.abweichung ?: q.erwartet!!.takeIf { it != 0.0 }?.let { (q.ist!! - it) / abs(it) * 100.0 }
            }
            punkte += Punkt(
                PunktArt.TREFFER,
                n = verglichen.count { it.ist!! > it.erwartet!! },
                m = verglichen.size,
                p = werte.takeIf { it.isNotEmpty() }?.average(),
            )
        }

        val gemeldetWaehrung = if (zeile != null) yAlle?.gewinnWaehrung ?: "USD" else "USD"
        return Ueberblick(gewinn, umsatz, gemeldet, abweichung, t.quartal ?: y?.quartalsende, revision, verlauf, punkte, gemeldetWaehrung)
    }

    // Listing opened on tapping "Zur Aktie". symbol: ticker in the calendar (US listing, for
    // foreign securities often a depositary receipt), name: company name according to the calendar, eigene: symbols from portfolio and
    // watchlist, familie: known other listings of the same stock, katalog: stocks from the app's directory.
    fun listing(symbol: String, name: String, eigene: Set<String>, familie: Set<String>, katalog: List<Catalog.Stock>): String {
        if (symbol in eigene) return symbol
        val verwandte = familie.filter { it != symbol }
        verwandte.filter { it in eigene }.minWithOrNull(VERWANDT)?.let { return it }
        if (katalog.any { it.s == symbol }) return symbol
        verwandte.filter { k -> katalog.any { it.s == k } }.minWithOrNull(VERWANDT)?.let { return it }
        // foreign common stock of the same name, if there is exactly one in the directory
        val treffer = katalog.filter { it.c.isNotEmpty() && it.c != "US" && it.s.contains('.') && isSameName(name, it.n) }
        if (treffer.size == 1) return treffer[0].s
        return symbol
    }

    // Firms that rated the stock in the last tage days, newest first and each only once
    fun firmsCard(urteile: List<Analystenbilanz.Urteil>, jetzt: Long, tage: Int = 90, hoechstens: Int = 8): List<String> =
        urteile.filter { it.zeit in (jetzt - tage * 86_400_000L)..jetzt }.sortedByDescending { it.zeit }
            .map { it.haus.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.take(hoechstens)

    // Tickers with a period first, then alphabetical
    private val VERWANDT = compareBy<String> { !it.contains('.') }.thenBy { it }

    // Same company name; namesMatch needs enough letters, so for short names like SAP
    // identical stem words count too.
    private fun isSameName(name: String, katalogName: String): Boolean =
        Gleichwerte.namesMatch(name, katalogName) ||
            (Gleichwerte.stemOf(name) == Gleichwerte.stemOf(katalogName) && Gleichwerte.stemOf(name).isNotEmpty() && !Gleichwerte.incConflict(name, katalogName))
}
