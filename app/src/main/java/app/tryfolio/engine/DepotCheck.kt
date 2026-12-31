package app.tryfolio.engine

// Rules with a traffic light, as many guides state them for a portfolio. The thresholds are rules of thumb, not advice.
// Broadly diversified ETFs count as diversified: concentrations only count for single securities, derivatives and crypto.
object DepotCheck {

    enum class Art { AKTIE, ETF, KRYPTO, DERIVAT, SONST }

    enum class Stufe { GUT, ACHTUNG, KRITISCH, HINWEIS }

    enum class Regel { GROESSTE, ANZAHL, BRANCHE, WAEHRUNG, HEBEL, KRYPTO, KOSTEN, FONDSKOSTEN, TER_GESTIEGEN, RESERVE, SPARPLAN, VERLUSTE, LAND }

    // Limits of the rules that the display shows next to the measured value (shares as a fraction 0 to 1, costs as a fraction or percent).
    const val BRANCHE_ACHTUNG = 0.25
    const val BRANCHE_KRITISCH = 0.40
    const val HEBEL_ACHTUNG = 0.10
    const val HEBEL_KRITISCH = 0.25
    const val KRYPTO_ACHTUNG = 0.10
    const val KRYPTO_KRITISCH = 0.20
    const val KOSTEN_ACHTUNG = 0.005
    const val KOSTEN_KRITISCH = 0.01
    const val TER_ACHTUNG = 0.3                  // Percent per year
    const val TER_KRITISCH = 0.6
    const val RESERVE_MIN = 0.02
    const val RESERVE_MAX = 0.5
    const val VERLUST_TIEF = 50.0                // Percent in the red
    const val LAENDER_ACHTUNG = 2.0              // effective number of countries, below it a warning
    const val LAENDER_KRITISCH = 1.3

    // Country allocation: effective number of countries (reciprocal of the sum of squared shares, as on the diversification page).
    // The world index is at around 2.2 and stays green.
    fun countryLevel(effektiv: Double): Stufe = when {
        effektiv < LAENDER_KRITISCH -> Stufe.KRITISCH
        effektiv < LAENDER_ACHTUNG -> Stufe.ACHTUNG
        else -> Stufe.GUT
    }

    // Thresholds of a single position as a share of the portfolio: hint, significant, critical.
    const val POSITION_HINWEIS = 0.05
    const val POSITION_DEUTLICH = 0.10
    const val POSITION_KRITISCH = 0.20

    // Thresholds of the number of single stocks: below them critical, significant, hint. From ETF_GESTREUT in ETFs the portfolio
    // counts as diversified.
    const val ANZAHL_KRITISCH = 8
    const val ANZAHL_DEUTLICH = 15
    const val ANZAHL_HINWEIS = 20
    const val ETF_GESTREUT = 0.5

    fun positionLevel(anteil: Double): Stufe = when {
        anteil > POSITION_KRITISCH -> Stufe.KRITISCH
        anteil > POSITION_DEUTLICH -> Stufe.ACHTUNG
        anteil > POSITION_HINWEIS -> Stufe.HINWEIS
        else -> Stufe.GUT
    }

    fun countLevel(anzahl: Int, etfAnteil: Double): Stufe = when {
        etfAnteil >= ETF_GESTREUT -> Stufe.GUT
        anzahl < ANZAHL_KRITISCH -> Stufe.KRITISCH
        anzahl < ANZAHL_DEUTLICH -> Stufe.ACHTUNG
        anzahl < ANZAHL_HINWEIS -> Stufe.HINWEIS
        else -> Stufe.GUT
    }

    // ter: ongoing costs of a fund in percent per year (5.94), null if not stated. terVorher: the TER before an
    // increase in the last year, otherwise null.
    // symbol: for the look-through of the funds for foreign currency (0.78), empty without.
    data class Wert(
        val name: String, val wert: Double, val art: Art, val waehrung: String, val branche: String?, val ergebnisProzent: Double,
        val ter: Double? = null, val terVorher: Double? = null, val symbol: String = "",
        // Sold option: a liability, not counted in the denominator for foreign currency
        val verkauft: Boolean = false,
    )

    // Foreign currency (0.78): share above which the portfolio counts as one-sided. With the look-through of the funds a
    // world ETF is at around 0.9; the threshold is above it, so that it alone does not trigger.
    const val FREMD_ACHTUNG = 0.95

    // Share of the portfolio outside the home currency, without leveraged products. Funds with a country allocation (etf) count by
    // the currency of their countries, like the currencies on the diversification page (DepotStreuung.waehrungen); everything else
    // counts in its trading currency.
    fun foreignCurrencyShare(werte: List<Wert>, heim: String, etf: (String) -> Map<String, Double>? = { null }): Double {
        // Sold options (liability) do not count in the denominator, as in the currency shock of the crash test
        val depot = werte.filter { it.wert > 0 && !it.verkauft }
        val summe = depot.sumOf { it.wert }
        if (summe <= 0) return 0.0
        val h = Waehrungsschock.code(heim)
        val nach = DepotStreuung.currencyShares(
            depot.filter { it.art != Art.DERIVAT }.map { Triple(it.symbol, it.wert, DepotStreuung.itemCurrency(it.symbol, Waehrungsschock.code(it.waehrung), h)) },
        ) { s -> if (s.isEmpty()) null else etf(s) }
        return nach.filterKeys { it != h }.values.sum() / summe
    }

    // Ongoing costs of the funds (0.78), one calculation for the rule of thumb and the row on the diversification page:
    // ter in percent per year weighted by value, kosten in euros per year. posten: value and TER in percent.
    data class Fondskosten(val ter: Double, val kosten: Double)

    fun fundCosts(posten: List<Pair<Double, Double>>): Fondskosten? {
        val p = posten.filter { it.first > 0 }
        val w = p.sumOf { it.first }
        if (w <= 0) return null
        val kosten = p.sumOf { it.first * it.second / 100 }
        return Fondskosten(kosten / w * 100, kosten)
    }

    // State of a fund's ongoing costs (5.94): last seen TER in percent, since when it applies and the previous one,
    // if it has changed. Changes below 0.005 percentage points do not count (rounding of the data source).
    @kotlinx.serialization.Serializable
    data class TerStand(val ter: Double, val seit: Long, val vorher: Double? = null)

    fun syncTer(alt: TerStand?, neu: Double, jetzt: Long): TerStand = when {
        alt == null -> TerStand(neu, jetzt)
        kotlin.math.abs(neu - alt.ter) < 0.005 -> alt
        else -> TerStand(neu, jetzt, alt.ter)
    }

    // Previous TER if the ongoing costs have risen in the last twelve months; otherwise null.
    fun risenTerFrom(s: TerStand?, jetzt: Long): Double? =
        s?.vorher?.takeIf { s.ter > it && jetzt - s.seit < 365 * 86_400_000L }

    // Count of the header line: gut and bewertet count the items with a traffic light, hints (gray) are listed separately, so that the
    // number of rows equals the sum of rated items and hints.
    // [7b] The header line also names achtung and kritisch: gut + achtung + kritisch = bewertet, plus the hints = all rows
    data class Zaehlung(val gut: Int, val bewertet: Int, val hinweise: Int, val achtung: Int = 0, val kritisch: Int = 0)

    fun tallyOf(befunde: List<Befund>): Zaehlung =
        Zaehlung(
            befunde.count { it.stufe == Stufe.GUT }, befunde.count { it.stufe != Stufe.HINWEIS }, befunde.count { it.stufe == Stufe.HINWEIS },
            befunde.count { it.stufe == Stufe.ACHTUNG }, befunde.count { it.stufe == Stufe.KRITISCH },
        )

    // Result of a rule: anteil the checked metric as a fraction (0 to 1) or a number, name e.g. the largest
    // position or industry.
    data class Befund(val regel: Regel, val stufe: Stufe, val anteil: Double = 0.0, val name: String = "", val anzahl: Int = 0, val namenListe: List<String> = emptyList())

    // gebuehren and volumen: sum of order fees and order volume of the last twelve months.
    // heim: currency that does not count as foreign currency. Without mitKonto the rules on cash, costs and
    // savings plans are missing, e.g. for the portfolio of a person in copy trading.
    // etf: country allocation of a fund for foreign currency, null without look-through.
    fun verify(
        werte: List<Wert>, cash: Double, gebuehren: Double, volumen: Double, orders: Int, sparplaene: Int, heim: String = "EUR", mitKonto: Boolean = true,
        etf: (String) -> Map<String, Double>? = { null },
        // Country allocation of the portfolio (DepotStreuung.bilanz); without it there is no rule on countries.
        laender: DepotStreuung.Bilanz? = null,
    ): List<Befund> {
        val depot = werte.filter { it.wert > 0 }
        val summe = depot.sumOf { it.wert }
        if (summe <= 0) return emptyList()
        val aus = ArrayList<Befund>()
        val einzeln = depot.filter { it.art != Art.ETF }

        // Largest single position; anzahl: single positions above the hint threshold
        einzeln.maxByOrNull { it.wert }?.let { g ->
            val a = g.wert / summe
            aus += Befund(Regel.GROESSTE, positionLevel(a), a, g.name, einzeln.count { it.wert / summe > POSITION_HINWEIS })
        }

        // Number of single stocks (crypto and leveraged products do not diversify); with at least half in ETFs the
        // portfolio is already diversified. Thresholds per the text: from about 15 to 20 securities the single-stock risk drops markedly.
        val etfAnteil = depot.filter { it.art == Art.ETF }.sumOf { it.wert } / summe
        val anzahl = depot.count { it.art == Art.AKTIE }
        aus += Befund(
            Regel.ANZAHL,
            countLevel(anzahl, etfAnteil),
            etfAnteil, anzahl = anzahl,
        )

        // Largest industry among the stocks, measured against the whole portfolio
        depot.filter { it.art == Art.AKTIE && it.branche != null }.groupBy { it.branche!! }.map { (k, l) -> k to l.sumOf { it.wert } / summe }
            .maxByOrNull { it.second }?.let { (b, a) ->
                aus += Befund(Regel.BRANCHE, if (a > BRANCHE_KRITISCH) Stufe.KRITISCH else if (a > BRANCHE_ACHTUNG) Stufe.ACHTUNG else Stufe.GUT, a, b)
            }

        // Foreign currency: exchange rate fluctuations come on top of the price
        val fremd = foreignCurrencyShare(depot, heim, etf)
        aus += Befund(Regel.WAEHRUNG, if (fremd > FREMD_ACHTUNG) Stufe.ACHTUNG else Stufe.GUT, fremd)

        // Countries: largest share, rated by the effective number of countries
        laender?.takeIf { it.effektiv.isFinite() && it.effektiv > 0 }?.let { l ->
            aus += Befund(Regel.LAND, countryLevel(l.effektiv), l.groesstes.second, l.groesstes.first)
        }

        // Leveraged products and crypto
        val hebel = depot.filter { it.art == Art.DERIVAT }.sumOf { it.wert } / summe
        aus += Befund(Regel.HEBEL, if (hebel > HEBEL_KRITISCH) Stufe.KRITISCH else if (hebel > HEBEL_ACHTUNG) Stufe.ACHTUNG else Stufe.GUT, hebel)
        val krypto = depot.filter { it.art == Art.KRYPTO }.sumOf { it.wert } / summe
        if (krypto > 0) aus += Befund(Regel.KRYPTO, if (krypto > KRYPTO_KRITISCH) Stufe.KRITISCH else if (krypto > KRYPTO_ACHTUNG) Stufe.ACHTUNG else Stufe.GUT, krypto)

        // Costs of the orders in the last year relative to the traded amount
        if (mitKonto && orders > 0 && volumen > 0) {
            val q = gebuehren / volumen
            aus += Befund(Regel.KOSTEN, if (q > KOSTEN_KRITISCH) Stufe.KRITISCH else if (q > KOSTEN_ACHTUNG) Stufe.ACHTUNG else Stufe.GUT, q, anzahl = orders)
        }

        // Ongoing fund costs (5.94): TER of the ETFs weighted by their value; anzahl is the costs per year in euros,
        // name the most expensive fund. Up to 0.3 % good, up to 0.6 % medium, above that expensive.
        val mitTer = depot.filter { it.art == Art.ETF && it.ter != null }
        fundCosts(mitTer.map { it.wert to it.ter!! })?.let { f ->
            aus += Befund(
                Regel.FONDSKOSTEN, if (f.ter > TER_KRITISCH) Stufe.KRITISCH else if (f.ter > TER_ACHTUNG) Stufe.ACHTUNG else Stufe.GUT,
                f.ter / 100, mitTer.maxBy { it.ter!! }.name, Math.round(f.kosten).toInt(),
            )
        }

        // Risen fund costs (5.94): anteil is the largest increase, name the affected funds
        val teurer = depot.filter { it.art == Art.ETF && it.ter != null && it.terVorher != null && it.ter > it.terVorher }
        if (teurer.isNotEmpty()) aus += Befund(
            Regel.TER_GESTIEGEN, Stufe.ACHTUNG, teurer.maxOf { it.ter!! - it.terVorher!! } / 100,
            teurer.joinToString(", ") { it.name }, teurer.size, teurer.map { it.name },
        )

        // Cash: some reserve for additional purchases, but not most of it unused
        if (mitKonto) {
            val reserve = cash / (summe + cash)
            aus += Befund(Regel.RESERVE, if (reserve < RESERVE_MIN) Stufe.ACHTUNG else if (reserve > RESERVE_MAX) Stufe.HINWEIS else Stufe.GUT, reserve)
            aus += Befund(Regel.SPARPLAN, if (sparplaene > 0) Stufe.GUT else Stufe.HINWEIS, anzahl = sparplaene)
        }

        // Deep losses: positions more than 50 percent in the red
        val tief = depot.filter { it.ergebnisProzent < -VERLUST_TIEF }
        if (tief.isNotEmpty()) aus += Befund(Regel.VERLUSTE, Stufe.HINWEIS, name = tief.sortedBy { it.ergebnisProzent }.joinToString(", ") { it.name }, anzahl = tief.size, namenListe = tief.sortedBy { it.ergebnisProzent }.map { it.name })
        return aus
    }
}
