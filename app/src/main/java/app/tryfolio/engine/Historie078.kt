package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import kotlin.math.abs

// Calculation part (0.76): valuation against its own history (multiples per reference date as TTM, middle 80 %,
// median), curves from annual and quarterly figures, Nasdaq short sale series, SEC fails-to-deliver and
// Reg SHO list. All testable without network; days are days since 1970.
object Historie078 {

    data class Punkt(val tag: Long, val wert: Double)

    // The order stays: S.hqKind and the texts hq.unp.* count by position (only append new kinds at the end).
    enum class Art { KGV, KUV, KCV, EV_EBITDA, KBV }

    // ------------------------------------------------------------ Band

    // unten/oben: middle 80 percent of the reference dates (10th and 90th percentile); von/bis: days of the first and last series.
    class Spanne(
        val unten: Double, val oben: Double, val median: Double, val heute: Double, val n: Int, val von: Long, val bis: Long,
        val min: Double, val max: Double,
    ) {
        // Distance from today to the median in percent (positive: above the median)
        val abstand: Double get() = (heute / median - 1.0) * 100.0
    }

    const val MINDEST_PUNKTE = 6

    const val KBV_OBERGRENZE = 100.0

    // Plausibility limit per multiple (as in the valuation models): above it the denominator is tiny and the number says
    // nothing (EV/EBITDA 320 with almost vanished EBITDA).
    fun upperCap(art: Art): Double = when (art) {
        Art.KGV -> Bewertungsmodelle.KGV_OBERGRENZE
        Art.KUV -> Bewertungsmodelle.KUV_OBERGRENZE
        Art.KCV -> Bewertungsmodelle.KUV_OBERGRENZE
        Art.EV_EBITDA -> Bewertungsmodelle.EV_EBIT_OBERGRENZE
        Art.KBV -> KBV_OBERGRENZE
    }

    fun isMeaningfulRatio(art: Art, heute: Double): Boolean = heute.isFinite() && heute > 0 && heute <= upperCap(art)

    // Linearly interpolated percentiles of a sorted list (p from 0 to 1).
    fun percentileOf(sortiert: List<Double>, p: Double): Double {
        if (sortiert.size == 1) return sortiert[0]
        val pos = p.coerceIn(0.0, 1.0) * (sortiert.size - 1)
        val i = pos.toInt()
        val frac = pos - i
        return if (i + 1 < sortiert.size) sortiert[i] + (sortiert[i + 1] - sortiert[i]) * frac else sortiert[i]
    }

    // P/E for the band: the value of the metrics page, as long as it deviates at most 25 percent from the computed one.
    fun pagePe(gerechnet: Double?, seite: Double?): Double? =
        if (gerechnet != null && seite != null && seite.isFinite() && seite > 0 && gerechnet > 0 && kotlin.math.abs(seite / gerechnet - 1.0) <= 0.25) seite else gerechnet

    fun spreadOf(reihe: List<Punkt>, heute: Double?, mindest: Int = MINDEST_PUNKTE): Spanne? {
        if (heute == null || !heute.isFinite() || heute <= 0 || reihe.size < mindest) return null
        val werte = reihe.map { it.wert }.sorted()
        val median = percentileOf(werte, 0.5)
        if (median <= 0) return null
        return Spanne(
            percentileOf(werte, 0.1), percentileOf(werte, 0.9), median, heute, reihe.size, reihe.minOf { it.tag }, reihe.maxOf { it.tag },
            werte.first(), werte.last(),
        )
    }

    // Does our own calculation match the P/E of the metrics page? Price per depositary share (ADS) and figures per common share differ by the
    // ratio of the two (1:5 gives five times), then none of the multiples of this source is usable. Without both values
    // (loss, no page) there is nothing to check. Limits 0.6 and 1.67: deviations due to reference date and rounding stay below.
    fun isAdsConsistent(gerechnet: Double?, seite: Double?): Boolean {
        if (gerechnet == null || seite == null || !gerechnet.isFinite() || !seite.isFinite() || gerechnet <= 0 || seite <= 0) return true
        val v = gerechnet / seite
        return v in 0.6..1.67
    }

    // [0.90] Does the share count of the most recent basis agree with the share count of the page (0.8 to 1.25)? Then series and price have the
    // same unit; without one of the two numbers there is nothing to say (false).
    fun isShareCountConsistent(basen: List<Basis>, aktienSeite: Double?): Boolean {
        val seite = aktienSeite?.takeIf { it.isFinite() && it > 0.0 } ?: return false
        val a = basen.lastOrNull { (it.aktien ?: 0.0) > 0.0 }?.aktien ?: return false
        return (a / seite) in 0.8..1.25
    }

    // [0.90] Is the source good for the multiples? The source's P/E matches the page (isAdsConsistent), or it is an SEC series whose share count matches the page
    // (then the gap in the P/E is due to lagging earnings, not to a different unit of price and EPS).
    fun isSourceUsable(kgvGerechnet: Double?, kgvSeite: Double?, basen: List<Basis>, aktienSeite: Double?, sec: Boolean): Boolean =
        isAdsConsistent(kgvGerechnet, kgvSeite) || (sec && isShareCountConsistent(basen, aktienSeite))

    // Share of the reference dates on which the multiple was lower than today, in percent.
    fun shareBelow(reihe: List<Punkt>, heute: Double): Double =
        if (reihe.isEmpty()) 0.0 else reihe.count { it.wert < heute } * 100.0 / reihe.size

    // ------------------------------------------------------------ Reference dates from Yahoo

    // A reference date with the TTM values (EPS, revenue, operating cash flow, EBITDA) and the balances on the
    // reference date (share count, debt, cash), all in the reporting currency.
    // bekannt: day from which the figures were published (SEC: filing day); if not stated, tag plus reporting lag applies.
    // eigenkapital: shareholders' equity on the reference date (for the price-to-book ratio).
    class Basis(
        val tag: Long, val eps: Double?, val umsatz: Double?, val cashflow: Double?, val ebitda: Double?,
        val aktien: Double?, val schulden: Double?, val kasse: Double?, val bekannt: Long? = null, val eigenkapital: Double? = null,
        // [0.90] SEC series only: EBIT, free cash flow (operating cash flow minus capital expenditure on property, plant and equipment) and FFO
        // (earnings plus depreciation) of the twelve months; they carry the history models EV/EBIT, EV/FCF and P/FFO across the whole SEC history
        // (Yahoo only gives four years)
        val ebit: Double? = null, val fcf: Double? = null, val ffo: Double? = null,
        // [0.90] SEC series only: share-based compensation and interest expense of the twelve months, so that EV/FCF measures the same free cash flow as the Yahoo path (switch SBC, interest added back)
        val sbc: Double? = null, val zins: Double? = null,
        // [0.90] SEC series only: effective tax rate of the twelve months (tax expense divided by pre-tax income, 0 to 40 %), for the after-tax interest in free cash flow
        val steuersatz: Double? = null,
    )

    // Types of the Yahoo endpoint ws/fundamentals-timeseries from which the reference dates are built: TTM types (trailing) for the
    // quarters, annual values for the year ends before them.
    val YAHOO_TYPEN = listOf(
        "trailingDilutedEPS", "annualDilutedEPS", "trailingTotalRevenue", "annualTotalRevenue", "trailingOperatingRevenue", "annualOperatingRevenue",
        "trailingOperatingCashFlow", "annualOperatingCashFlow", "trailingEBITDA", "annualEBITDA",
        // [0.90] Replacement for EBITDA, which Yahoo has left empty since December 2026 (probe 15.12.2026: TotalRevenue and EBITDA 0 of 12, EBIT, D&A and
        // NormalizedEBITDA filled): EBIT plus depreciation, otherwise NormalizedEBITDA
        "trailingEBIT", "annualEBIT", "trailingDepreciationAndAmortization", "annualDepreciationAndAmortization", "annualReconciledDepreciation",
        "trailingNormalizedEBITDA", "annualNormalizedEBITDA",
        "quarterlyOrdinarySharesNumber", "annualOrdinarySharesNumber", "quarterlyTotalDebt", "annualTotalDebt",
        "quarterlyCashCashEquivalentsAndShortTermInvestments", "annualCashCashEquivalentsAndShortTermInvestments",
        "quarterlyStockholdersEquity", "annualStockholdersEquity",
        // [0.90] Since December 2026 Yahoo no longer carries EPS (DilutedEPS empty, probe 15.12.2026 for MSFT, SAP.DE, ASML.AS, 7203.T, XOM); the earnings of the
        // common shareholders are there: EPS equals earnings divided by the share count of the reference date (epsFromEarnings)
        "trailingNetIncomeCommonStockholders", "annualNetIncomeCommonStockholders", "trailingNetIncome", "annualNetIncome",
    )

    fun dateOf(iso: String): Long? = runCatching { LocalDate.parse(iso.trim().take(10)).toEpochDay() }.getOrNull()

    fun dayToMillis(tag: Long): Long = tag * 86_400_000L

    // Reads the response of ws/fundamentals-timeseries: per type the points (asOfDate, reportedValue.raw), sorted by day.
    fun yahooSeries(text: String): Map<String, List<Punkt>> {
        val wurzel = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyMap()
        val ergebnis = ((wurzel["timeseries"] as? JsonObject)?.get("result") as? JsonArray).orEmpty()
        val aus = HashMap<String, List<Punkt>>()
        for (e in ergebnis) {
            val o = e as? JsonObject ?: continue
            val typ = ((o["meta"] as? JsonObject)?.get("type") as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.content } ?: continue
            val punkte = ArrayList<Punkt>()
            for (p in (o[typ] as? JsonArray).orEmpty()) {
                val po = p as? JsonObject ?: continue
                val tag = (po["asOfDate"] as? JsonPrimitive)?.content?.let { dateOf(it) } ?: continue
                val roh = ((po["reportedValue"] as? JsonObject)?.get("raw") as? JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                if (roh.isFinite()) punkte += Punkt(tag, roh)
            }
            if (punkte.isNotEmpty()) aus[typ] = punkte.sortedBy { it.tag }
        }
        return aus
    }

    // Last balance on the day or before, at most maxAlter days old.
    fun balanceOn(reihe: List<Punkt>, tag: Long, maxAlter: Long = 200L): Double? {
        var lo = 0
        var hi = reihe.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (reihe[mid].tag <= tag) lo = mid + 1 else hi = mid
        }
        val p = reihe.getOrNull(lo - 1) ?: return null
        return if (tag - p.tag <= maxAlter) p.wert else null
    }

    private fun blendColors(vararg reihen: List<Punkt>?): List<Punkt> {
        val m = HashMap<Long, Double>()
        // The first series has priority: write it last
        for (r in reihen.reversed()) r?.forEach { m[it.tag] = it.wert }
        return m.map { Punkt(it.key, it.value) }.sortedBy { it.tag }
    }

    // [0.90] Revenue per reference date: TotalRevenue, otherwise OperatingRevenue (per reference date, the trailing twelve months before the annual value)
    fun revenueChain(r: Map<String, List<Punkt>>): List<Punkt> =
        blendColors(r["trailingTotalRevenue"], r["trailingOperatingRevenue"], r["annualTotalRevenue"], r["annualOperatingRevenue"])

    // [0.90] EBITDA per reference date: EBITDA, otherwise EBIT plus depreciation (D&A, otherwise ReconciledDepreciation, on the same reference date), otherwise
    // NormalizedEBITDA. Without EBIT and depreciation no value is produced (banks do not report them), never a zero.
    fun ebitdaChain(r: Map<String, List<Punkt>>): List<Punkt> {
        fun absoluteDa(l: List<Punkt>?) = l?.map { Punkt(it.tag, abs(it.wert)) }
        fun ebitdaPerPeriod(vor: String): List<Punkt> {
            val ebit = r[vor + "EBIT"].orEmpty()
            val aus = blendColors(
                r[vor + "EBITDA"],
                totalOf(ebit, blendColors(absoluteDa(r[vor + "DepreciationAndAmortization"]), absoluteDa(r[vor + "ReconciledDepreciation"]))),
                r[vor + "NormalizedEBITDA"],
            )
            return aus
        }
        return blendColors(ebitdaPerPeriod("trailing"), ebitdaPerPeriod("annual"))
    }

    // Fields that stay empty from Yahoo even after all fallbacks despite available metrics (shown in the data status)
    fun dataGaps(r: Map<String, List<Punkt>>): List<String> {
        if (r.isEmpty()) return emptyList()
        val aus = ArrayList<String>()
        if (revenueChain(r).isEmpty()) aus += "Umsatz"
        val teilweise = listOf("trailingEBIT", "annualEBIT", "trailingDepreciationAndAmortization", "annualDepreciationAndAmortization", "annualNormalizedEBITDA", "trailingNormalizedEBITDA")
            .any { r[it].orEmpty().isNotEmpty() }
        if (teilweise && ebitdaChain(r).isEmpty()) aus += "EBITDA"
        return aus
    }

    // [0.90] EPS per reference date from the earnings of the common shareholders (TTM, otherwise year) divided by the share count of the same reference date, where Yahoo
    // delivers no EPS. This is an approximation (shares at period end instead of weighted diluted average, MSFT: 142.6 bn divided by 7.427 bn equals 19.20 against 19.15
    // of the SEC), but it is enough for the multiples of the bands. Without a share count or with a loss no point is produced.
    fun epsFromEarnings(r: Map<String, List<Punkt>>, aktien: List<Punkt>): List<Punkt> {
        val gewinn = blendColors(
            r["trailingNetIncomeCommonStockholders"], r["trailingNetIncome"], r["annualNetIncomeCommonStockholders"], r["annualNetIncome"],
        )
        return gewinn.mapNotNull { g ->
            val a = balanceOn(aktien, g.tag)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            (g.wert / a).takeIf { it.isFinite() }?.let { Punkt(g.tag, it) }
        }
    }

    fun yahooBases(r: Map<String, List<Punkt>>): List<Basis> {
        val aktienReihe = blendColors(r["quarterlyOrdinarySharesNumber"], r["annualOrdinarySharesNumber"])
        val epsYahoo = blendColors(r["trailingDilutedEPS"], r["annualDilutedEPS"])
        val eps = if (epsYahoo.isNotEmpty()) epsYahoo else epsFromEarnings(r, aktienReihe)
        val umsatz = revenueChain(r)
        val cash = blendColors(r["trailingOperatingCashFlow"], r["annualOperatingCashFlow"])
        val ebitda = ebitdaChain(r)
        val aktien = aktienReihe
        val schulden = blendColors(r["quarterlyTotalDebt"], r["annualTotalDebt"])
        val kasse = blendColors(r["quarterlyCashCashEquivalentsAndShortTermInvestments"], r["annualCashCashEquivalentsAndShortTermInvestments"])
        val eigenkapital = blendColors(r["quarterlyStockholdersEquity"], r["annualStockholdersEquity"])
        return valuationBases(eps, umsatz, cash, ebitda, aktien, schulden, kasse, eigenkapital = eigenkapital)
    }

    fun valuationBases(
        eps: List<Punkt>, umsatz: List<Punkt>, cash: List<Punkt>, ebitda: List<Punkt>,
        aktien: List<Punkt>, schulden: List<Punkt>, kasse: List<Punkt>, bekannt: Map<Long, Long> = emptyMap(),
        eigenkapital: List<Punkt> = emptyList(), ebit: List<Punkt> = emptyList(), fcf: List<Punkt> = emptyList(), ffo: List<Punkt> = emptyList(),
        sbc: List<Punkt> = emptyList(), zins: List<Punkt> = emptyList(), steuersatz: List<Punkt> = emptyList(),
    ): List<Basis> {
        fun cardOf(l: List<Punkt>) = l.associate { it.tag to it.wert }
        val e = cardOf(eps); val u = cardOf(umsatz); val c = cardOf(cash); val b = cardOf(ebitda)
        val eb = cardOf(ebit); val fc = cardOf(fcf); val ff = cardOf(ffo); val sb = cardOf(sbc); val zi = cardOf(zins); val st = cardOf(steuersatz)
        val tage = (e.keys + u.keys + c.keys + b.keys).toSortedSet()
        return tage.map { t ->
            Basis(t, e[t], u[t], c[t], b[t], balanceOn(aktien, t), balanceOn(schulden, t), balanceOn(kasse, t), bekannt[t], balanceOn(eigenkapital, t), eb[t], fc[t], ff[t], sb[t], zi[t], st[t])
        }
    }

    // Reference dates from the app's annual financial statements (reporting currency): one reference date per fiscal year, known MELDE_VERZUG_JAHR days
    // after the year end. EPS and share count are on today's shares (splits after the reference date factored in). Without
    // depreciation no EBITDA is produced (otherwise EV/EBIT would stand under the label EV/EBITDA).
    const val MELDE_VERZUG_JAHR = 60L

    fun basesFromYears(jahre: List<Qualitaet.Jahr>, splits: List<Splits.Split> = emptyList(), aktienHeute: Double? = null): List<Basis> {
        if (jahre.isEmpty()) return emptyList()
        val bereinigt = Qualitaet.unitCorrected(jahre)
        val heute = aktienHeute?.takeIf { it.isFinite() && it > 0.0 }
        val bezug = heute ?: bereinigt.sortedBy { it.ende }.lastOrNull { ((it.aktien ?: it.aktienAusgegeben) ?: 0.0) > 0.0 }?.let { it.aktien ?: it.aktienAusgegeben }
        return bereinigt.mapNotNull { j ->
            val tag = dateOf(j.ende) ?: return@mapNotNull null
            val f = GewinnSchnitt.cumulativeSplitFactor(j, splits, bezug)
            val aktien = j.aktien?.takeIf { it.isFinite() && it > 0.0 }?.let { it * f }
                ?: j.aktienAusgegeben?.takeIf { it.isFinite() && it > 0.0 }?.let { it * f }
                ?: heute
            val gewinn = j.nettogewinn?.takeIf { it.isFinite() }
            val eps = GewinnSchnitt.splitAdjustedEps(j, f)?.takeIf { it.isFinite() && it > 0.0 }
                ?: if (gewinn != null && gewinn > 0.0 && aktien != null) gewinn / aktien else null
            val ebitda = j.ebit?.takeIf { it.isFinite() }?.let { ebit ->
                val da = j.abschreibungen?.takeIf { it.isFinite() }?.let { abs(it) } ?: return@let null
                (ebit + da).takeIf { it.isFinite() && it > 0.0 }
            }
            val schulden = j.gesamtschulden?.takeIf { it.isFinite() && it >= 0.0 }
                ?: ((j.langfristSchulden?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0) +
                    (j.kurzfristFinanzschulden?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0))
            val kasse = j.kasse?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val eigenkapital = j.bilanzsumme?.let { b -> j.verbindlichkeiten?.let { v -> (b - v).takeIf { it.isFinite() && it > 0.0 } } }
            Basis(
                tag, eps, j.umsatz?.takeIf { it.isFinite() && it > 0.0 }, j.cashflow?.takeIf { it.isFinite() && it > 0.0 }, ebitda,
                aktien, schulden, kasse, tag + MELDE_VERZUG_JAHR, eigenkapital,
            )
        }.sortedBy { it.tag }
    }

    // Day per period end from which all reports involved had been filed: the latest filing day of the series
    fun knownDatePerDay(vararg reihen: List<TtmPunkt>): Map<Long, Long> {
        val aus = HashMap<Long, Long>()
        for (r in reihen) for (p in r) aus[p.tag] = maxOf(aus[p.tag] ?: Long.MIN_VALUE, p.fakt.erst)
        return aus
    }

    // ------------------------------------------------------------ Multiples

    // Multiple on a reference date at the price (in the reporting currency). Only positive, meaningful values.
    fun valuationMultiple(art: Art, b: Basis, kurs: Double): Double? {
        if (!kurs.isFinite() || kurs <= 0) return null
        val wert = b.aktien?.takeIf { it > 0 }?.let { kurs * it }
        val v = when (art) {
            Art.KGV -> b.eps?.takeIf { it > 0 }?.let { kurs / it }
            Art.KUV -> wert?.let { w -> b.umsatz?.takeIf { it > 0 }?.let { w / it } }
            Art.KCV -> wert?.let { w -> b.cashflow?.takeIf { it > 0 }?.let { w / it } }
            Art.EV_EBITDA -> wert?.let { w -> b.ebitda?.takeIf { it > 0 }?.let { (w + (b.schulden ?: 0.0) - (b.kasse ?: 0.0)) / it } }
            Art.KBV -> wert?.let { w -> b.eigenkapital?.takeIf { it > 0 }?.let { w / it } }
        }
        return v?.takeIf { it.isFinite() && it > 0 && it < 1000 }
    }

    // Series per reference date; kurse in trading currency, faktor converts the price into the reporting currency.
    fun seriesOf(art: Art, basen: List<Basis>, kurse: List<Candle>, faktor: Double): List<Punkt> =
        basen.mapNotNull { b ->
            val k = FinderRueckblick.priceOn(kurse, b.tag)?.times(faktor) ?: return@mapNotNull null
            valuationMultiple(art, b, k)?.let { Punkt(b.tag, it) }
        }

    // Factor from the price in the trading currency to the reporting currency if both mean the same currency (pence, agorot,
    // cents as subunit); otherwise null (then no band, an exchange rate would distort the reference dates).
    fun currencyFactor(handel: String, bericht: String): Double? {
        if (handel.isBlank() || bericht.isBlank() || handel == bericht) return 1.0
        return when {
            (handel == "GBp" || handel == "GBX") && bericht == "GBP" -> 0.01
            handel == "ILA" && bericht == "ILS" -> 0.01
            handel == "ZAc" && bericht == "ZAR" -> 0.01
            else -> null
        }
    }

    // Exchange rate pair from the trading to the reporting currency (Yahoo pair, e.g. USDEUR = euros per dollar). Subunits count as their
    // main currency times malKurs. The pair in the opposite direction (invers) is the fallback if Yahoo does not carry the direct one.
    class FxPaar(val symbol: String, val invers: Boolean, val malKurs: Double)

    private fun mainCurrency(w: String): Pair<String, Double> = when (w) {
        "GBp", "GBX" -> "GBP" to 0.01
        "ILA" -> "ILS" to 0.01
        "ZAc" -> "ZAR" to 0.01
        else -> w.trim().uppercase() to 1.0
    }

    // Empty if both currencies mean the same main currency or one is missing (then waehrungsFaktor applies).
    fun fxPairs(handel: String, bericht: String): List<FxPaar> {
        val (h, m) = mainCurrency(handel)
        val b = bericht.trim().uppercase()
        if (h.isBlank() || b.isBlank() || h == b) return emptyList()
        return listOf(FxPaar(h + b + "=X", false, m), FxPaar(b + h + "=X", true, m))
    }

    private fun fxFactor(r: Double, p: FxPaar): Double = (if (p.invers) 1.0 / r else r) * p.malKurs

    // Prices in the reporting currency: per candle the exchange rate of the same day (the most recent before it, at most a few days old). Candles without
    // an exchange rate drop out. Empty without exchange rates.
    fun inReportingCurrency(kurse: List<Candle>, fx: List<Candle>, p: FxPaar): List<Candle> {
        if (fx.isEmpty()) return emptyList()
        // [0.90] Exchange rate candles by trading day (summer 23:00 UTC of the previous day), as for the purchase value in KaufTagKurs
        val fxTag = KaufTagKurs.tradingDayCandles(fx)
        return kurse.mapNotNull { c ->
            val r = FinderRueckblick.priceOn(fxTag, FinderRueckblick.dayOf(c.t)) ?: return@mapNotNull null
            val f = fxFactor(r, p)
            Candle(c.t, c.open * f, c.high * f, c.low * f, c.close * f, c.volume)
        }
    }

    // Factor from today's price in the trading currency to the reporting currency: the most recent exchange rate
    fun currentFx(fx: List<Candle>, p: FxPaar): Double? =
        fx.lastOrNull { it.close > 0 && it.close.isFinite() }?.let { fxFactor(it.close, p) }

    // Market value per reference date (price times share count) in the trading currency; kurse in trading currency. The share count in
    // reporting currency is a unit count and needs no conversion.
    fun marketValues(basen: List<Basis>, kurse: List<Candle>): List<Punkt> =
        basen.mapNotNull { b ->
            val a = b.aktien?.takeIf { it > 0 } ?: return@mapNotNull null
            val k = FinderRueckblick.priceOn(kurse, b.tag) ?: return@mapNotNull null
            Punkt(b.tag, k * a)
        }.distinctBy { it.tag }

    // ------------------------------------------------------------ SEC XBRL (companyconcept)

    // periodenwert: start null for balance sheet items; eingereicht: day of the report the value comes from; form, fp and accn
    // (accession number) identify the filing.
    // [0.90] erst: day of the first filing of this period (the value has been known since it was first reported); eingereicht is the day of the
    // report the valid (most recent) value comes from. With the most recent day as the day of becoming known, the period dropped out of the weekly series
    // (Apple: fiscal year 2009 only applies from the 2011 report on, the weeks before had no multiple).
    class Fakt(
        val start: Long?, val ende: Long, val wert: Double, val eingereicht: Long,
        val form: String = "", val fp: String = "", val accn: String = "",
        val erst: Long = eingereicht,
    ) {
        val quelle: FaktQuelle get() = FaktQuelle(form, start, ende, eingereicht, accn)
    }

    fun conceptUrl(cik: String, namensraum: String, begriff: String) =
        "https://data.sec.gov/api/xbrl/companyconcept/CIK" + cik.trimStart('0').padStart(10, '0') + "/$namensraum/$begriff.json"

    // Version of the series: per period the most recently reported, adjusted value (valuation history, time series). The review of the
    // stock finder, in contrast, takes the first reported one (FinderRueckblick, XbrlFassung).
    val FASSUNG = XbrlFassung.Regel.ZULETZT

    private fun keyOf(f: Fakt): Pair<Long?, Long> = f.start to f.ende

    // Reads the response of companyconcept; the named unit applies, otherwise the one with the most entries. Per period
    // the most recent report counts according to FASSUNG.
    fun parseFacts(text: String, einheit: String? = null): List<Fakt> {
        val wurzel = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyList()
        val einheiten = wurzel["units"] as? JsonObject ?: return emptyList()
        val liste = (if (einheit != null) einheiten[einheit] as? JsonArray else einheiten.values.mapNotNull { it as? JsonArray }.maxByOrNull { it.size })
            ?: return emptyList()
        val alle = ArrayList<Fakt>()
        for (e in liste) {
            val o = e as? JsonObject ?: continue
            val ende = (o["end"] as? JsonPrimitive)?.content?.let { dateOf(it) } ?: continue
            val start = (o["start"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.let { dateOf(it) }
            val wert = (o["val"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            val filed = (o["filed"] as? JsonPrimitive)?.content?.let { dateOf(it) } ?: ende
            fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
            alle += Fakt(start, ende, wert, filed, s("form"), s("fp"), s("accn"))
        }
        val ersterTag = HashMap<Pair<Long?, Long>, Long>()
        for (f in alle) ersterTag[keyOf(f)] = minOf(ersterTag[keyOf(f)] ?: Long.MAX_VALUE, f.eingereicht)
        return XbrlFassung.je(alle, FASSUNG, ::keyOf) { it.eingereicht }.values
            .map { f -> Fakt(f.start, f.ende, f.wert, f.eingereicht, f.form, f.fp, f.accn, minOf(f.eingereicht, ersterTag[keyOf(f)] ?: f.eingereicht)) }
            .sortedBy { it.ende }
    }

    // Facts of several concepts for the same quantity into one list: the first concept has priority per period, the following ones only
    // fill gaps. This belongs BEFORE the TTM calculation: if the concept changes (revenue 2018 from SalesRevenueNet to
    // RevenueFromContractWithCustomerExcludingAssessedTax), the quarter and the comparison quarter of the previous year are under different
    // concepts, and the TTM of each single concept has a gap there.
    fun mergeFacts(vararg listen: List<Fakt>): List<Fakt> =
        XbrlFassung.mergeByPriority(*listen.map { l -> l.associateBy { keyOf(it) } }.toTypedArray()).values.sortedBy { it.ende }

    // [0.90] Facts of the same concept from several CIKs (holding and predecessor): per period the first list applies, the others fill the older periods
    fun factsFromCiks(listen: List<List<Fakt>>): List<Fakt> = if (listen.size == 1) listen[0] else mergeFacts(*listen.toTypedArray())

    // Per-share values adjusted to today's share basis for splits after the report day: EPS divided by the factor,
    // share count times factor.
    fun splitAdjustedFacts(f: List<Fakt>, splits: List<Splits.Split>, jeAktie: Boolean): List<Fakt> =
        if (splits.isEmpty()) f else f.map {
            val faktor = FinderRueckblick.cumulativeSplitFactor(splits, it.eingereicht)
            if (faktor == 1.0) it else Fakt(it.start, it.ende, if (jeAktie) it.wert / faktor else it.wert * faktor, it.eingereicht, it.form, it.fp, it.accn, it.erst)
        }

    private fun daysOf(f: Fakt): Long = f.ende - (f.start ?: f.ende)

    // A TTM value together with the filing it comes from (the year itself or the current period since the start of the year).
    class TtmPunkt(val tag: Long, val wert: Double, val fakt: Fakt)

    // TTM per period end: a fiscal year is its own TTM value; a period since the start of the year (three, six, nine
    // months) results as the year before plus period minus the same period of the previous year. If a part is missing, the end is dropped.
    // The value is known as soon as the most recent of the reports involved has been filed (bekannt in Basis).
    fun ttmWithSource(fakten: List<Fakt>): List<TtmPunkt> {
        val dauer = fakten.filter { it.start != null }
        val jahre = dauer.filter { daysOf(it) in 350..380 }
        val aus = HashMap<Long, TtmPunkt>()
        for (f in dauer) {
            val d = daysOf(f)
            if (d !in 80..290) continue
            val s = f.start ?: continue
            val vorjahr = jahre.firstOrNull { abs(it.ende - (s - 1)) <= 12 } ?: continue
            val gleich = dauer.firstOrNull { abs((it.start ?: -1000) - (s - 365)) <= 12 && abs(it.ende - (f.ende - 365)) <= 12 && abs(daysOf(it) - d) <= 12 } ?: continue
            aus[f.ende] = TtmPunkt(f.ende, vorjahr.wert + f.wert - gleich.wert, f)
        }
        for (j in jahre) aus[j.ende] = TtmPunkt(j.ende, j.wert, j)
        return aus.values.sortedBy { it.tag }
    }

    fun ttm(fakten: List<Fakt>): List<Punkt> = ttmWithSource(fakten).map { Punkt(it.tag, it.wert) }

    fun holdingsByPerson(fakten: List<Fakt>): List<Punkt> =
        fakten.filter { it.start == null }.map { Punkt(it.ende, it.wert) }.sortedBy { it.tag }

    // Sum of two TTM series on the common days (EBIT plus depreciation).
    fun totalOf(a: List<Punkt>, b: List<Punkt>): List<Punkt> {
        val m = b.associate { it.tag to it.wert }
        return a.mapNotNull { p -> m[p.tag]?.let { Punkt(p.tag, p.wert + it) } }
    }

    // [0.90] Income (before tax, or revenue minus costs) plus interest expense per common reference date as EBIT series; empty without interest expense
    internal fun ebitFromIncome(ergebnis: List<TtmPunkt>, zins: List<TtmPunkt>): List<TtmPunkt> {
        val z = zins.associate { it.tag to it.wert }
        return ergebnis.mapNotNull { p -> z[p.tag]?.let { TtmPunkt(p.tag, p.wert + abs(it), p.fakt) } }
    }

    // [0.90] Effective tax rate per common reference date (Bewertungsmodelle085.effectiveTaxRate: 0 to 40 %); no point without positive pre-tax income
    internal fun taxRates(steuer: List<Punkt>, vorSteuern: List<Punkt>): List<Punkt> {
        val v = vorSteuern.associate { it.tag to it.wert }
        return steuer.mapNotNull { p -> v[p.tag]?.takeIf { it > 0.0 }?.let { Punkt(p.tag, Bewertungsmodelle085.effectiveTaxRate(p.wert, it)) } }
    }

    internal fun benchmarkDifference(a: List<TtmPunkt>, b: List<TtmPunkt>): List<TtmPunkt> {
        val m = b.associate { it.tag to it.wert }
        return a.mapNotNull { p -> m[p.tag]?.let { TtmPunkt(p.tag, p.wert - it, p.fakt) } }
    }

    fun joinTogether(vararg reihen: List<Punkt>?): List<Punkt> = blendColors(*reihen)

    // ------------------------------------------------------------ SEC: concepts per accounting standard

    // Concepts of an accounting standard for the core fields. Per quantity first the concept with priority, then the fallback concepts. Revenue
    // combines all concepts (change of concept over the years), all other quantities take the first one with data.
    class Begriffe(
        val standard: Rechnungslegung.Standard, val namensraum: String,
        val eps: List<String>, val umsatz: List<String>, val cashflow: List<String>, val ebit: List<String>,
        val abschreibung: List<String>, val aktienLaufend: List<String>, val schulden: List<String>, val kasse: List<String>,
        val eigenkapital: List<String>,
        // [0.90] Capital expenditure on property, plant and equipment (for free cash flow) and earnings (for FFO)
        val investition: List<String> = emptyList(), val gewinn: List<String> = emptyList(),
        // [0.90] Share-based compensation (cash flow statement) and interest expense; replacement for a missing EBIT: pre-tax income, or revenue minus total costs, each plus interest expense
        val aktienVerguetung: List<String> = emptyList(), val zinsaufwand: List<String> = emptyList(),
        val vorSteuern: List<String> = emptyList(), val gesamtkosten: List<String> = emptyList(),
        // [0.90] Tax expense (with pre-tax income the effective tax rate)
        val steuer: List<String> = emptyList(),
    )

    val BEGRIFFE_US = Begriffe(
        Rechnungslegung.Standard.US_GAAP, Rechnungslegung.NAMENSRAUM_US,
        eps = listOf("EarningsPerShareDiluted", "EarningsPerShareBasicAndDiluted"),
        umsatz = listOf(
            "RevenueFromContractWithCustomerExcludingAssessedTax", "Revenues", "SalesRevenueNet", "RevenueFromContractWithCustomerIncludingAssessedTax",
        ),
        cashflow = listOf("NetCashProvidedByUsedInOperatingActivities"),
        ebit = listOf("OperatingIncomeLoss"),
        abschreibung = listOf(
            "DepreciationDepletionAndAmortization", "DepreciationAndAmortization", "DepreciationAmortizationAndAccretionNet",
            // [0.90] Microsoft reports depreciation in the cash flow statement as DepreciationAmortizationAndOther
            "DepreciationAmortizationAndOther",
        ),
        aktienLaufend = listOf("WeightedAverageNumberOfDilutedSharesOutstanding"),
        schulden = listOf("LongTermDebt", "LongTermDebtNoncurrent"),
        kasse = listOf("CashAndCashEquivalentsAtCarryingValue"),
        eigenkapital = listOf("StockholdersEquity", "StockholdersEquityIncludingPortionAttributableToNoncontrollingInterest"),
        investition = listOf("PaymentsToAcquirePropertyPlantAndEquipment", "PaymentsToAcquireProductiveAssets"),
        gewinn = listOf("NetIncomeLoss", "ProfitLoss"),
        aktienVerguetung = listOf("ShareBasedCompensation", "AllocatedShareBasedCompensationExpense"),
        zinsaufwand = listOf("InterestExpense", "InterestExpenseNonoperating", "InterestExpenseDebt"),
        vorSteuern = listOf(
            "IncomeLossFromContinuingOperationsBeforeIncomeTaxesExtraordinaryItemsNoncontrollingInterest",
            "IncomeLossFromContinuingOperationsBeforeIncomeTaxesMinorityInterestAndIncomeLossFromEquityMethodInvestments",
        ),
        gesamtkosten = listOf("CostsAndExpenses"),
        steuer = listOf("IncomeTaxExpenseBenefit"),
    )

    // IFRS (ifrs-full): concepts of the taxonomy, kept as candidates; if a company lacks one, the next one applies. Checked against the
    // companyfacts of SAP, Novartis and Novo Nordisk (December 2026): Novartis reports revenue as RevenueFromSaleOfGoods, SAP
    // depreciation in the cash flow statement as AdjustmentsForDepreciationAndAmortisationExpense, Novo Nordisk under the long concept with
    // impairments (DepreciationAndAmortisationExpense only appears there since 2022).
    val BEGRIFFE_IFRS = Begriffe(
        Rechnungslegung.Standard.IFRS, Rechnungslegung.NAMENSRAUM_IFRS,
        eps = listOf("DilutedEarningsLossPerShare", "BasicAndDilutedEarningsLossPerShare", "DilutedEarningsLossPerShareFromContinuingOperations"),
        umsatz = listOf("Revenue", "RevenueFromContractsWithCustomers", "RevenueFromSaleOfGoods"),
        cashflow = listOf("CashFlowsFromUsedInOperatingActivities", "CashFlowsFromUsedInOperatingActivitiesContinuingOperations"),
        ebit = listOf("ProfitLossFromOperatingActivities"),
        abschreibung = listOf(
            "DepreciationAndAmortisationExpense", "AdjustmentsForDepreciationAndAmortisationExpense",
            "DepreciationAmortisationAndImpairmentLossReversalOfImpairmentLossRecognisedInProfitOrLoss",
        ),
        aktienLaufend = listOf("AdjustedWeightedAverageShares", "WeightedAverageShares"),
        schulden = listOf("Borrowings", "LongtermBorrowings"),
        kasse = listOf("CashAndCashEquivalents"),
        eigenkapital = listOf("EquityAttributableToOwnersOfParent", "Equity"),
        investition = listOf("PurchaseOfPropertyPlantAndEquipmentClassifiedAsInvestingActivities", "PurchaseOfPropertyPlantAndEquipment"),
        gewinn = listOf("ProfitLossAttributableToOwnersOfParent", "ProfitLoss"),
        aktienVerguetung = listOf("AdjustmentsForSharebasedPayments"),
        zinsaufwand = listOf("InterestExpense"),
        vorSteuern = listOf("ProfitLossBeforeTax"),
        steuer = listOf("IncomeTaxExpenseContinuingOperations"),
    )

    // The facts of several concepts of a quantity into one series: the concept with the most recent period end first (priority for the same period)
    fun depreciationChain(listen: List<List<Fakt>>): List<Fakt> =
        mergeFacts(*listen.filter { it.isNotEmpty() }.sortedByDescending { l -> l.maxOf { it.ende } }.toTypedArray())

    // Result of a company's SEC series: reference dates, revenue series, accounting standard and per quantity the filing of the most recent value.
    class SecErgebnis(
        val basen: List<Basis>, val umsatz: List<Punkt>, val standard: Rechnungslegung.Standard,
        val quellen: Map<String, FaktQuelle>,
    )

    // lesen(namensraum, begriff, einheit) returns the facts of a concept (empty if the company does not have it). First US GAAP,
    // without EPS there the IFRS concepts. waehrung: reporting currency of the figures (the series only apply in it).
    suspend fun buildSecHistory(
        lesen: suspend (String, String, String?) -> List<Fakt>, splits: List<Splits.Split>, waehrung: String = "USD",
    ): SecErgebnis? {
        for (b in listOf(BEGRIFFE_US, BEGRIFFE_IFRS)) buildIndex(b, lesen, splits, waehrung)?.let { return it }
        return null
    }

    private suspend fun buildIndex(
        b: Begriffe, lesen: suspend (String, String, String?) -> List<Fakt>, splits: List<Splits.Split>, waehrung: String,
    ): SecErgebnis? {
        val geld = waehrung
        val jeAktie = "$waehrung/shares"
        suspend fun firstOne(namen: List<String>, einheit: String): List<Fakt> {
            for (n in namen) lesen(b.namensraum, n, einheit).takeIf { it.isNotEmpty() }?.let { return it }
            return emptyList()
        }
        suspend fun allOf(namen: List<String>, einheit: String): List<Fakt> =
            mergeFacts(*namen.map { lesen(b.namensraum, it, einheit) }.toTypedArray())

        val eps = ttmWithSource(splitAdjustedFacts(firstOne(b.eps, jeAktie), splits, true))
        if (eps.isEmpty()) return null
        val umsatz = ttmWithSource(allOf(b.umsatz, geld))
        val cash = ttmWithSource(firstOne(b.cashflow, geld))
        val zinsTtm = if (b.zinsaufwand.isEmpty()) emptyList() else ttmWithSource(firstOne(b.zinsaufwand, geld))
        // [0.90] If OperatingIncomeLoss is missing (Exxon does not carry it), pre-tax income plus interest expense applies, otherwise revenue minus
        // total costs plus interest expense; without the source's interest expense it stays empty (then Yahoo applies), instead of delivering a
        // quantity with different content
        val vorTtm = if (b.vorSteuern.isEmpty()) emptyList() else ttmWithSource(firstOne(b.vorSteuern, geld))
        val ebit = ttmWithSource(firstOne(b.ebit, geld)).ifEmpty {
            ebitFromIncome(vorTtm, zinsTtm).ifEmpty {
                if (b.gesamtkosten.isEmpty()) emptyList() else ebitFromIncome(benchmarkDifference(ttmWithSource(allOf(b.umsatz, geld)), ttmWithSource(firstOne(b.gesamtkosten, geld))), zinsTtm)
            }
        }
        // Depreciation: the concept with the most entries (Novo Nordisk only states DepreciationAndAmortisationExpense since 2022)
        // [0.90] If the company changes the concept (Apple, NVIDIA, Salesforce), all concepts apply together: the one with the most recent period end has priority,
        // the others fill the older periods. Previously the concept with the most entries won, and from its end on every EBITDA was missing.
        val abschreibung = ttm(depreciationChain(b.abschreibung.map { lesen(b.namensraum, it, geld) }))
        val ebitda = totalOf(ebit.map { Punkt(it.tag, it.wert) }, abschreibung)
        var aktien = holdingsByPerson(splitAdjustedFacts(lesen("dei", "EntityCommonStockSharesOutstanding", "shares"), splits, false))
        if (aktien.isEmpty()) {
            aktien = splitAdjustedFacts(firstOne(b.aktienLaufend, "shares"), splits, false).map { Punkt(it.ende, it.wert) }.sortedBy { it.tag }
        }
        val schulden = joinTogether(*b.schulden.map { holdingsByPerson(lesen(b.namensraum, it, geld)) }.toTypedArray())
        val kasse = holdingsByPerson(firstOne(b.kasse, geld))
        // Equity: the first concept, the others only if it is missing or lags behind the most recent EPS by more than 100 days
        var ekFakten = lesen(b.namensraum, b.eigenkapital.first(), geld)
        if (ekFakten.isEmpty() || ekFakten.last().ende < eps.last().tag - 100) {
            for (n in b.eigenkapital.drop(1)) ekFakten = mergeFacts(ekFakten, lesen(b.namensraum, n, geld))
        }
        val eigenkapital = holdingsByPerson(ekFakten)
        val umsatzReihe = umsatz.map { Punkt(it.tag, it.wert) }
        // [0.90] Free cash flow and FFO per reference date, so that EV/FCF and P/FFO use the whole SEC history like P/E and EV/EBITDA
        val invest = if (b.investition.isEmpty()) emptyList() else ttm(firstOne(b.investition, geld))
        val gewinn = if (b.gewinn.isEmpty()) emptyList() else ttm(firstOne(b.gewinn, geld))
        val fcf = cash.mapNotNull { c -> invest.firstOrNull { it.tag == c.tag }?.let { Punkt(c.tag, c.wert - abs(it.wert)) } }
        val sbcTtm = if (b.aktienVerguetung.isEmpty()) emptyList() else ttm(firstOne(b.aktienVerguetung, geld))
        val steuerTtm = if (b.steuer.isEmpty() || vorTtm.isEmpty()) emptyList() else ttm(firstOne(b.steuer, geld))
        val satzJeTag = taxRates(steuerTtm, vorTtm.map { Punkt(it.tag, it.wert) })
        val ffo = totalOf(gewinn, abschreibung.map { Punkt(it.tag, abs(it.wert)) })
        val basen = valuationBases(
            eps.map { Punkt(it.tag, it.wert) }, umsatzReihe, cash.map { Punkt(it.tag, it.wert) }, ebitda, aktien, schulden, kasse,
            knownDatePerDay(eps, umsatz, cash, ebit), eigenkapital, ebit.map { Punkt(it.tag, it.wert) }, fcf, ffo,
            sbcTtm.map { Punkt(it.tag, abs(it.wert)) }, zinsTtm.map { Punkt(it.tag, abs(it.wert)) }, satzJeTag,
        )
        val quellen = LinkedHashMap<String, FaktQuelle>()
        eps.lastOrNull()?.let { quellen["eps"] = it.fakt.quelle }
        umsatz.lastOrNull()?.let { quellen["umsatz"] = it.fakt.quelle }
        cash.lastOrNull()?.let { quellen["cashflow"] = it.fakt.quelle }
        ebit.lastOrNull()?.let { quellen["ebit"] = it.fakt.quelle }
        ekFakten.lastOrNull { it.start == null }?.let { quellen["eigenkapital"] = it.quelle }
        return SecErgebnis(basen, umsatzReihe, b.standard, quellen)
    }

    // ------------------------------------------------------------ History on a trading day grid

    // Reporting lag if a basis carries no filing date (Yahoo): the figures only apply 45 days after the period end.
    const val MELDE_VERZUG_TAGE = 45L

    // Spacing of the grid points in days (weekly) and window of the rolling average in grid points (half a year).
    const val RASTER_TAGE = 7L
    const val ROLLEND_PUNKTE = 26

    // A basis applies on a day at most this long after its period end (after that the company no longer reports).
    const val MAX_ALTER_TAGE = 400L

    // A grid point: day, multiple and reference date (period end) of the basis it comes from.
    class RasterPunkt(val tag: Long, val wert: Double, val stichtag: Long)

    fun validFrom(b: Basis, verzug: Long = MELDE_VERZUG_TAGE): Long = b.bekannt ?: (b.tag + verzug)

    // The basis that applies on a day: the most recent reference date whose figures had already been published on that day. On the last
    // day of the series the most recent existing reference date counts, since the data are available.
    fun basisOn(basen: List<Basis>, tag: Long, letzter: Boolean = false, verzug: Long = MELDE_VERZUG_TAGE): Basis? {
        var gefunden: Basis? = null
        for (b in basen) {
            val ab = if (letzter) b.tag else validFrom(b, verzug)
            if (ab <= tag && tag - b.tag <= MAX_ALTER_TAGE && (gefunden == null || b.tag > gefunden.tag)) gefunden = b
        }
        return gefunden
    }

    // Multiple per week: closing price of the week (converted into the reporting currency) against the TTM values of the basis that
    // applied on the day. Excluded reference dates get no point (the line runs across, the spot is marked).
    fun returnGrid(
        art: Art, basen: List<Basis>, kurse: List<Candle>, faktor: Double,
        ausgeschlossen: Set<Long> = emptySet(), verzug: Long = MELDE_VERZUG_TAGE,
    ): List<RasterPunkt> {
        if (basen.isEmpty() || kurse.isEmpty()) return emptyList()
        val start = basen.minOf { it.tag } + verzug
        val ende = FinderRueckblick.dayOf(kurse.last().t)
        val tage = ArrayList<Long>()
        var d = ende
        while (d >= start) { tage += d; d -= RASTER_TAGE }
        tage.reverse()
        val aus = ArrayList<RasterPunkt>()
        for (t in tage) {
            val b = basisOn(basen, t, letzter = t == ende, verzug = verzug) ?: continue
            if (b.tag in ausgeschlossen) continue
            val k = FinderRueckblick.priceOn(kurse, t)?.times(faktor) ?: continue
            val v = valuationMultiple(art, b, k) ?: continue
            aus += RasterPunkt(t, v, b.tag)
        }
        return aus
    }

    // Rolling average of the grid points (the last ROLLEND_PUNKTE, at least half of them). The reference date remains that of the point.
    fun rollingLoadings(r: List<RasterPunkt>, fenster: Int = ROLLEND_PUNKTE): List<RasterPunkt> {
        val mind = (fenster / 2).coerceAtLeast(1)
        return r.indices.mapNotNull { i ->
            val von = (i - fenster + 1).coerceAtLeast(0)
            val n = i - von + 1
            if (n < mind) null else RasterPunkt(r[i].tag, (von..i).sumOf { r[it].wert } / n, r[i].stichtag)
        }
    }

    // Conspicuous reference dates: the multiple is more than faktor times above or below the median of the reference dates (special write-down,
    // earnings just above zero). The strongest first, at most maxAnzahl. None without enough reference dates.
    fun outliers(reihe: List<Punkt>, faktor: Double = 2.5, maxAnzahl: Int = 4): List<Punkt> {
        if (reihe.size < MINDEST_PUNKTE) return emptyList()
        val median = percentileOf(reihe.map { it.wert }.sorted(), 0.5)
        if (median <= 0) return emptyList()
        return reihe.filter { it.wert > median * faktor || it.wert < median / faktor }
            .sortedByDescending { abs(kotlin.math.ln(it.wert / median)) }.take(maxAnzahl).sortedBy { it.tag }
    }

    // Switch "Ausreisser ausblenden" (hide outliers, 0.87): take all conspicuous reference dates of the series out of the own history at once or
    // show them again; individually hidden reference dates are not affected.
    fun areOutliersHidden(auffaellig: List<Punkt>, ausgeblendet: Set<Long>): Boolean = auffaellig.isNotEmpty() && auffaellig.all { it.tag in ausgeblendet }

    fun toggleOutliers(auffaellig: List<Punkt>, ausgeblendet: Set<Long>, an: Boolean): Set<Long> {
        val tage = auffaellig.map { it.tag }.toSet()
        return if (an) ausgeblendet + tage else ausgeblendet - tage
    }

    // Band from the grid points (weighted equally by time); n counts the reference dates they come from.
    fun gridRange(r: List<RasterPunkt>, heute: Double?, mindest: Int = MINDEST_PUNKTE * 2): Spanne? {
        if (heute == null || !heute.isFinite() || heute <= 0 || r.size < mindest) return null
        val werte = r.map { it.wert }.sorted()
        val median = percentileOf(werte, 0.5)
        if (median <= 0) return null
        val stichtage = r.map { it.stichtag }.distinct().size
        return Spanne(percentileOf(werte, 0.1), percentileOf(werte, 0.9), median, heute, stichtage, r.first().tag, r.last().tag, werte.first(), werte.last())
    }

    // Everything the view needs per multiple: weekly series (reported), rolling series, band, conspicuous reference dates and the
    // reference dates that are currently hidden.
    // veraltet: on the last price day there is no multiple (loss or value above the limit), the last grid point is before it. Then
    // today's value counts as not assessable. rang: share of the weeks with an equally high or lower multiple than today, in percent.
    class Verlauf(
        val art: Art, val raster: List<RasterPunkt>, val rollend: List<RasterPunkt>, val spanne: Spanne?,
        val auffaellig: List<Punkt>, val ausgeblendet: List<Long>, val veraltet: Boolean = false, val rang: Double? = null,
        // [0.90] Percentile of today among the reference dates of the period, null below PERZENTIL_MIN_STICHTAGE reference dates
        val perzentil: Perzentil? = null,
    )

    // [0.90] Percentile of today among the reference dates (Lixinger, https://www.lixinger.com/wiki/value-position): (rank minus 1) divided by
    // (count minus 1), where today counts as one more value alongside the n reference dates, so rank equals 1 plus the number of reference
    // dates with a lower multiple and count equals n plus 1. This gives the share of the reference dates below today: 0 % is the low of the
    // history, 100 % the high. Only from PERZENTIL_MIN_STICHTAGE reference dates on (SEC series, Yahoo gives four). The app does not adopt the
    // zones and thresholds of other providers (fact check 15.12.2026: not confirmed). Worked example: ten reference dates, three of them below
    // today: rank 4 of 11, (4 minus 1) divided by (11 minus 1) equals 30 %.
    const val PERZENTIL_MIN_STICHTAGE = 8

    class Perzentil(val wert: Double, val n: Int)

    fun percentileToday(stichtage: List<Double>, heute: Double): Perzentil? {
        val w = stichtage.filter { it.isFinite() }
        if (w.size < PERZENTIL_MIN_STICHTAGE || !heute.isFinite()) return null
        val rang = 1 + w.count { it < heute }
        return Perzentil((rang - 1).toDouble() / (w.size + 1 - 1) * 100.0, w.size)
    }

    // Share of the grid points with a multiple up to today's, in percent; null without points.
    fun rankOf(r: List<RasterPunkt>, heute: Double): Double? =
        if (r.isEmpty() || !heute.isFinite()) null else r.count { it.wert <= heute } * 100.0 / r.size

    // Periods of the view in years; only what is shorter than the whole series is offered (the whole series is called "alle", i.e. all).
    val FENSTER_JAHRE = listOf(3, 5, 10)

    fun availableWindows(spanneTage: Long): List<Int> = FENSTER_JAHRE.filter { spanneTage > it * 365L + 90L }

    // kurs: today's price in the reporting currency; heute: today's multiple as the view states it (otherwise from kurs and the
    // last valid basis). If the user hides the most recent reference date, heute is computed with the one before. jahre: only the last n
    // years of the weekly series (null: everything).
    fun historyOf(
        art: Art, basen: List<Basis>, kurse: List<Candle>, faktor: Double, kurs: Double, heute: Double?, ausgeblendet: Set<Long> = emptySet(),
        jahre: Int? = null,
    ): Verlauf? {
        val jeStichtag = seriesOf(art, basen, kurse, faktor)
        val voll = returnGrid(art, basen, kurse, faktor)
        if (voll.isEmpty()) return null
        val veraltet = voll.last().tag < FinderRueckblick.dayOf(kurse.last().t)
        var r = if (ausgeblendet.isEmpty()) voll else returnGrid(art, basen, kurse, faktor, ausgeblendet)
        var fensterAb: Long? = null
        if (jahre != null && r.isNotEmpty()) {
            val ab = r.last().tag - jahre * 365L
            fensterAb = ab
            r = r.filter { it.tag >= ab }
        }
        val letzteAlle = basen.lastOrNull { valuationMultiple(art, it, kurs) != null }
        val letzteGueltig = basen.lastOrNull { it.tag !in ausgeblendet && valuationMultiple(art, it, kurs) != null }
        val h = if (letzteGueltig == null) null else if (letzteGueltig === letzteAlle && heute != null) heute else valuationMultiple(art, letzteGueltig, kurs)
        val spanne = gridRange(r, h)
        val perz = spanne?.let { sp -> percentileToday(jeStichtag.filter { it.tag !in ausgeblendet && (fensterAb == null || it.tag >= fensterAb) }.map { it.wert }, sp.heute) }
        return Verlauf(
            art, r, rollingLoadings(r), spanne, outliers(jeStichtag), ausgeblendet.filter { s -> basen.any { it.tag == s } }.sorted(),
            veraltet, spanne?.let { rankOf(r, it.heute) }, perz,
        )
    }

    // The view of a multiple in a period, as card and report show it: voll = whole series, angebot = the shorter periods
    // (3, 5, 10 years) that exist for the series, jahre = the shown period (0 = all). Without a weekly series the band from the
    // reference dates (fallback) applies, then there is no rank and no curve.
    class BandAnsicht(
        val art: Art, val voll: Verlauf?, val angebot: List<Int>, val jahre: Int, val verlauf: Verlauf?, val spanne: Spanne,
    ) {
        // Today without a value (loss or above the limit), the band belongs to the past
        val veraltet: Boolean get() = verlauf?.veraltet == true
        val rang: Double? get() = if (veraltet) null else verlauf?.rang
        val perzentil: Perzentil? get() = if (veraltet) null else verlauf?.perzentil
        // Above the plausibility limit: no value, no comparison
        val plausibel: Boolean get() = veraltet || isMeaningfulRatio(art, spanne.heute)
    }

    fun bandView(
        art: Art, basen: List<Basis>, kurse: List<Candle>, faktor: Double, kurs: Double, heute: Double?, fallback: Spanne,
        ausgeblendet: Set<Long> = emptySet(), wunschJahre: Int = 0,
    ): BandAnsicht {
        val voll = historyOf(art, basen, kurse, faktor, kurs, heute, ausgeblendet)
        val angebot = voll?.raster?.takeIf { it.size >= 2 }?.let { availableWindows(it.last().tag - it.first().tag) }.orEmpty()
        val wahl = if (wunschJahre in angebot) wunschJahre else 0
        val v = if (wahl == 0) voll else historyOf(art, basen, kurse, faktor, kurs, heute, ausgeblendet, wahl)
        return BandAnsicht(art, voll, angebot, wahl, v, v?.spanne ?: fallback)
    }

    // Statement about the rank: share of the weeks in which the multiple was equally high or lower than today (rang). From half on it says
    // "teurer als in x % der Wochen" (more expensive than in x % of the weeks), below that "guenstiger als in x % der Wochen" (cheaper than)
    // with the share of the weeks in which it was more expensive.
    class RangAussage(val teurer: Boolean, val anteil: Double)

    fun rankStatement(rang: Double): RangAussage = if (rang >= 50.0) RangAussage(true, rang) else RangAussage(false, 100.0 - rang)

    // ------------------------------------------------------------ Short sales (Nasdaq)

    // aktien: open short positions on the reference date; volumen: average daily volume; deckung: days to cover.
    class Leer(val tag: Long, val aktien: Double, val volumen: Double, val deckung: Double?)

    fun shortInterestUrl(symbol: String) = "https://api.nasdaq.com/api/quote/" + symbol.trim().uppercase() + "/short-interest?assetClass=stocks"

    private fun numberFrom(s: String?): Double? = s?.replace(",", "")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }

    // Reference date as MM/TT/JJJJ
    fun parseUsDate(s: String): Long? {
        val t = s.trim().split('/')
        if (t.size != 3) return null
        return runCatching { LocalDate.of(t[2].toInt(), t[0].toInt(), t[1].toInt()).toEpochDay() }.getOrNull()
    }

    // Reads short-interest of the Nasdaq; null for unreadable text or error rCode. Only securities listed on the Nasdaq have
    // data: otherwise data is null (response 200), which gives an empty list. Oldest first.
    fun readShortInterest(text: String): List<Leer>? {
        val wurzel = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val rc = ((wurzel["status"] as? JsonObject)?.get("rCode") as? JsonPrimitive)?.content?.toIntOrNull()
        if (rc != null && rc !in 200..299) return null
        val daten = wurzel["data"] as? JsonObject ?: return if (wurzel.containsKey("data")) emptyList() else null
        val zeilen = ((daten["shortInterestTable"] as? JsonObject)?.get("rows") as? JsonArray).orEmpty()
        return zeilen.mapNotNull { z ->
            val o = z as? JsonObject ?: return@mapNotNull null
            val tag = (o["settlementDate"] as? JsonPrimitive)?.content?.let { parseUsDate(it) } ?: return@mapNotNull null
            val a = numberFrom((o["interest"] as? JsonPrimitive)?.content) ?: return@mapNotNull null
            val v = numberFrom((o["avgDailyShareVolume"] as? JsonPrimitive)?.content) ?: 0.0
            val d = numberFrom((o["daysToCover"] as? JsonPrimitive)?.content)
            Leer(tag, a, v, d)
        }.sortedBy { it.tag }
    }

    // Free float from Yahoo: open short positions divided by the share of the float (in percent) of the same state.
    fun freeFloatShares(leerAktien: Double, leerQuotePct: Double): Double? =
        if (leerAktien > 0 && leerQuotePct > 0) leerAktien / (leerQuotePct / 100.0) else null

    // Nasdaq identifiers at Yahoo (NMS, NGM, NCM, as well as NasdaqGS and similar)
    fun isNasdaqExchange(kuerzel: String): Boolean {
        val k = kuerzel.trim().uppercase()
        return k == "NMS" || k == "NGM" || k == "NCM" || k.startsWith("NASDAQ")
    }

    // ------------------------------------------------------------ Fail-to-Deliver (SEC)

    class Ftd(val tag: Long, val menge: Double)

    const val FTD_BASIS = "https://www.sec.gov/files/data/fails-deliver-data/"

    // File names of the last half months, newest first. The SEC posts a file about two weeks after the end of its
    // period; first half „a“ (1st to 15th), second „b“.
    fun ftdUrls(heute: LocalDate, anzahl: Int): List<String> {
        var d = heute.minusDays(14)
        var jahr = d.year
        var monat = d.monthValue
        var haelfte = if (d.dayOfMonth <= 15) 0 else 1
        val aus = ArrayList<String>()
        repeat(anzahl) {
            aus += FTD_BASIS + "cnsfails" + jahr + monat.toString().padStart(2, '0') + (if (haelfte == 0) "a" else "b") + ".zip"
            if (haelfte == 1) haelfte = 0 else {
                haelfte = 1
                monat -= 1
                if (monat == 0) { monat = 12; jahr -= 1 }
            }
        }
        return aus
    }

    // Lines in the format TAG|CUSIP|KUERZEL|MENGE|BESCHREIBUNG|KURS with the day as JJJJMMTT; only the sought symbol is kept.
    // text: the whole content of the file, read line by line.
    fun parseFtd(text: String, kuerzel: Set<String>): List<Ftd> {
        val aus = ArrayList<Ftd>()
        var i = 0
        val n = text.length
        while (i < n) {
            var j = text.indexOf('\n', i)
            if (j < 0) j = n
            // Line i to j, split into fields only if the symbol (third column) occurs
            val z = text.substring(i, j).trimEnd('\r')
            i = j + 1
            val f = z.split('|')
            if (f.size < 4 || f[2].trim().uppercase() !in kuerzel) continue
            val t = f[0].trim()
            if (t.length != 8) continue
            val tag = runCatching { LocalDate.of(t.substring(0, 4).toInt(), t.substring(4, 6).toInt(), t.substring(6, 8).toInt()).toEpochDay() }.getOrNull() ?: continue
            val m = f[3].trim().toDoubleOrNull() ?: continue
            aus += Ftd(tag, m)
        }
        return aus
    }

    // Symbol in the SEC's spellings (dot or hyphen as class separator, or none)
    fun ftdTickers(symbol: String): Set<String> {
        val s = symbol.trim().uppercase()
        return setOf(s, s.replace('-', '.'), s.replace('.', '-'), s.replace("-", "").replace(".", ""))
    }

    // ------------------------------------------------------------ Reg SHO threshold list (Nasdaq Trader)

    fun regShoUrl(tag: LocalDate): String =
        "https://www.nasdaqtrader.com/dynamic/symdir/regsho/nasdaqth" + tag.year + tag.monthValue.toString().padStart(2, '0') + tag.dayOfMonth.toString().padStart(2, '0') + ".txt"

    // Last trading days before today (without weekends), newest first; the list of a day appears in the evening.
    fun regShoDays(heute: LocalDate, anzahl: Int): List<LocalDate> {
        val aus = ArrayList<LocalDate>()
        var d = heute
        while (aus.size < anzahl) {
            val w = d.dayOfWeek.value
            if (w < 6) aus += d
            d = d.minusDays(1)
        }
        return aus
    }

    // Symbols of the list (column Symbol, flag Y); null if the text has no header line of the list.
    fun parseRegSho(text: String): Set<String>? {
        val zeilen = text.lines()
        if (zeilen.firstOrNull()?.startsWith("Symbol|") != true) return null
        return zeilen.drop(1).mapNotNull { z ->
            val f = z.split('|')
            if (f.size >= 4 && f[3].trim() == "Y") f[0].trim().uppercase() else null
        }.toSet()
    }

    // ------------------------------------------------------------ Export as CSV

    private fun fieldOf(s: String, trenner: Char) =
        if (s.any { it == trenner || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    private fun csvNumber(v: Double, deutsch: Boolean): String {
        if (!v.isFinite()) return ""
        val s = java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()
        return if (deutsch) s.replace('.', ',') else s
    }

    // Prices as OHLCV, one day per line: date, open, high, low, close, volume. bom: UTF-8 BOM (default in German for Excel).
    fun ohlcvCsv(kerzen: List<Candle>, deutsch: Boolean, bom: Boolean = deutsch): String {
        val t = if (deutsch) ';' else ','
        val sb = StringBuilder()
        if (bom) sb.append('\uFEFF')
        sb.append(if (deutsch) "Datum;Eröffnung;Hoch;Tief;Schluss;Volumen" else "Date,Open,High,Low,Close,Volume").append("\r\n")
        for (c in kerzen) {
            val tag = Math.floorDiv(c.t, 86_400_000L)
            sb.append(listOf(LocalDate.ofEpochDay(tag).toString(), csvNumber(c.open, deutsch), csvNumber(c.high, deutsch), csvNumber(c.low, deutsch), csvNumber(c.close, deutsch), csvNumber(c.volume, deutsch))
                .joinToString(t.toString()) { fieldOf(it, t) }).append("\r\n")
        }
        return sb.toString()
    }

    // Financials as CSV: one reporting period per line with income statement, balance sheet and cash flow. What the source does not state
    // stays empty (no 0). waehrung only if it differs from the reporting currency of the call.
    class FinZeile(
        val art: String, val ende: String, val umsatz: Double?, val brutto: Double?, val betrieb: Double?, val gewinn: Double?,
        val bilanzsumme: Double? = null, val verbindlichkeiten: Double? = null, val eigenkapital: Double? = null,
        val langfristSchulden: Double? = null, val cashflow: Double? = null, val investitionen: Double? = null,
        val freierCashflow: Double? = null, val waehrung: String? = null,
    )

    // Annual rows from the complete financial statements (balance sheet and cash flow included); if they are missing, the years of the profile.
    // Quarters come from the profile.
    fun financialRows(jahre: List<Qualitaet.Jahr>, profilJahre: List<FinZeile>, profilQuartale: List<FinZeile>): List<FinZeile> {
        val ausAbschluss = jahre.filter { it.umsatz != null || it.nettogewinn != null || it.bilanzsumme != null }.map { j ->
            FinZeile(
                "Y", j.ende, j.umsatz, j.bruttogewinn, j.ebit, j.nettogewinn,
                bilanzsumme = j.bilanzsumme, verbindlichkeiten = j.verbindlichkeiten,
                eigenkapital = j.bilanzsumme?.let { b -> j.verbindlichkeiten?.let { b - it } },
                langfristSchulden = j.langfristSchulden, cashflow = j.cashflow, investitionen = j.capex,
                freierCashflow = j.freierCashflow ?: j.cashflow?.let { c -> j.capex?.let { k -> c - kotlin.math.abs(k) } },
                waehrung = j.waehrung.ifBlank { null },
            )
        }
        return ausAbschluss.ifEmpty { profilJahre } + profilQuartale
    }

    fun financialsCsv(zeilen: List<FinZeile>, waehrung: String, deutsch: Boolean, bom: Boolean = deutsch): String {
        val t = if (deutsch) ';' else ','
        val sb = StringBuilder()
        if (bom) sb.append('\uFEFF')
        sb.append(
            if (deutsch) "Art;Periode;Währung;Umsatz;Bruttogewinn;Betriebsergebnis;Gewinn;Bilanzsumme;Verbindlichkeiten;Eigenkapital;Langfristige Schulden;Operativer Cashflow;Investitionen;Freier Cashflow"
            else "Type,Period,Currency,Revenue,Gross profit,Operating income,Net income,Total assets,Total liabilities,Equity,Long-term debt,Operating cash flow,Capital expenditure,Free cash flow",
        ).append("\r\n")
        fun z(v: Double?) = v?.let { csvNumber(it, deutsch) }.orEmpty()
        for (e in zeilen) {
            sb.append(
                listOf(
                    e.art, e.ende, e.waehrung ?: waehrung, z(e.umsatz), z(e.brutto), z(e.betrieb), z(e.gewinn), z(e.bilanzsumme), z(e.verbindlichkeiten),
                    z(e.eigenkapital), z(e.langfristSchulden), z(e.cashflow), z(e.investitionen), z(e.freierCashflow),
                ).joinToString(t.toString()) { fieldOf(it, t) },
            ).append("\r\n")
        }
        return sb.toString()
    }
}
