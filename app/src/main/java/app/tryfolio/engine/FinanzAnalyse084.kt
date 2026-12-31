package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import kotlin.math.abs

// [0.84] Financial analysis extensions: DuPont decomposition of return on equity (ROE),
// common-size and year-over-year calculation for statements.
// Pure calculations without network fetch and without Android dependencies.
object FinanzAnalyse084 {

    // ------------------------------------------------------------ 1. DuPont decomposition (ROE)

    data class DupontJahr(
        val jahr: String,
        val ende: String,
        val nettomargePct: Double,
        val kapitalumschlag: Double,
        val finanzhebel: Double,
        val roePct: Double,
    )

    // Decomposes return on equity per fiscal year (up to maxJahre, oldest first):
    // net margin = profit / revenue (in %)
    // asset turnover = revenue / total assets
    // financial leverage = total assets / equity
    // ROE = net margin * asset turnover * financial leverage (in %)
    // Years with missing values, revenue <= 0, total assets <= 0 or equity <= 0 are skipped.
    fun dupontYears(jahre: List<Qualitaet.Jahr>, maxJahre: Int = 5): List<DupontJahr> {
        if (jahre.isEmpty() || maxJahre <= 0) return emptyList()
        // balance sheet items in the unit of revenue (as with Piotroski and Altman), also for remembered years
        return Qualitaet.unitCorrected(jahre)
            .sortedBy { it.ende }
            .mapNotNull { j ->
                val umsatz = j.umsatz?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
                val bilanzsumme = j.bilanzsumme?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
                val verbindlichkeiten = j.verbindlichkeiten?.takeIf { it.isFinite() } ?: return@mapNotNull null
                val eigenkapital = bilanzsumme - verbindlichkeiten
                if (!eigenkapital.isFinite() || eigenkapital <= 0.0) return@mapNotNull null
                val gewinn = j.nettogewinn?.takeIf { it.isFinite() } ?: return@mapNotNull null
                val marge = gewinn / umsatz * 100.0
                val umschlag = umsatz / bilanzsumme
                val hebel = bilanzsumme / eigenkapital
                val roe = marge * umschlag * hebel
                if (!marge.isFinite() || !umschlag.isFinite() || !hebel.isFinite() || !roe.isFinite()) return@mapNotNull null
                val jahrText = j.ende.trim().take(4).ifBlank { j.ende }
                DupontJahr(jahrText, j.ende, marge, umschlag, hebel, roe)
            }
            .takeLast(maxJahre)
    }

    // fallback from the company profile when no annual financial statements are loaded.
    fun dupontFromProfile(p: MarketApi.Profile): List<DupontJahr> {
        val letzte = p.yearly.lastOrNull() ?: return emptyList()
        val umsatz = letzte.revenue.takeIf { it.isFinite() && it > 0.0 } ?: return emptyList()
        val gewinn = letzte.earnings.takeIf { it.isFinite() } ?: return emptyList()
        val bilanzsumme = p.totalAssets.takeIf { it.isFinite() && it > 0.0 } ?: return emptyList()
        val eigenkapital = p.equity.takeIf { it.isFinite() && it > 0.0 }
            ?: (bilanzsumme - p.totalLiabilities).takeIf { p.totalLiabilities.isFinite() && it.isFinite() && it > 0.0 }
            ?: return emptyList()
        val marge = gewinn / umsatz * 100.0
        val umschlag = umsatz / bilanzsumme
        val hebel = bilanzsumme / eigenkapital
        val roe = RoeEinheitlich.roeFromStatement(gewinn, eigenkapital) ?: (marge * umschlag * hebel)
        if (!marge.isFinite() || !umschlag.isFinite() || !hebel.isFinite() || !roe.isFinite()) return emptyList()
        val jahrText = letzte.label.trim().take(4).ifBlank { letzte.label }
        return listOf(DupontJahr(jahrText, letzte.label, marge, umschlag, hebel, roe))
    }

    // ------------------------------------------------------------ 2. Common-size and YoY

    enum class AnsichtModus { ABSOLUT, COMMON_SIZE, YOY }

    // share of the reference value in percent (e.g. % of revenue or % of total assets).
    // null if the reference value is missing or not positive.
    fun commonSizePercent(wert: Double?, bezug: Double?): Double? {
        if (wert == null || bezug == null || !wert.isFinite() || !bezug.isFinite() || bezug <= 0.0) return null
        val erg = wert / bezug * 100.0
        return erg.takeIf { it.isFinite() }
    }

    // change from the previous year in percent. null for a non-positive previous-year value, since no meaningful sign arises otherwise.
    fun yoyPercent(aktuell: Double?, vorher: Double?): Double? {
        if (aktuell == null || vorher == null || !aktuell.isFinite() || !vorher.isFinite() || vorher <= 0.0) return null
        val erg = (aktuell - vorher) / vorher * 100.0
        return erg.takeIf { it.isFinite() }
    }

    // comparison period for YoY: for years the previous year, for quarters if possible the same quarter of the previous year.
    fun previousYearPeriod(periods: List<MarketApi.FinPeriod>, quarterly: Boolean): MarketApi.FinPeriod? {
        if (periods.size < 2) return null
        if (!quarterly) return periods[periods.lastIndex - 1]
        val latest = periods.last()
        val m = Regex("(\\d)Q(\\d{4})").matchEntire(latest.label.trim())
        if (m != null) {
            val ziel = "${m.groupValues[1]}Q${m.groupValues[2].toInt() - 1}"
            periods.firstOrNull { it.label.trim() == ziel }?.let { return it }
        }
        // label is a date (quarters from the income statement): quarter with end about one year before the last one
        if (latest.endDate > 0L) {
            val tagMs = 86_400_000L
            val soll = latest.endDate - 365L * tagMs
            periods.filter { it !== latest && it.endDate > 0L && abs(it.endDate - soll) <= 20L * tagMs }
                .minByOrNull { abs(it.endDate - soll) }?.let { return it }
        }
        // no prior-year quarter in the list: show nothing, the previous quarter would be a wrong year-over-year change
        return null
    }
}
