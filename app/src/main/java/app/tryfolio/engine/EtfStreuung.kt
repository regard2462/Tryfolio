package app.tryfolio.engine

// [0.78] Diversification of a fund from the look-through: share of the largest positions, assessment by fixed thresholds,
// country shares, share in countries with high country risk and currencies. The source names at most the ten
// largest positions; what is only correct with all weights (number of positions, effective number) exists only if
// the named positions make up almost the whole fund.
object EtfStreuung {
    // Share of the named largest positions from which a fund counts as concentrated and as strongly concentrated
    const val KONZENTRIERT_AB = 0.30
    const val STARK_AB = 0.50

    // From this sum the named positions count as the whole fund
    const val VOLLSTAENDIG_AB = 0.995

    // Sums above this value are not shares of a whole (leveraged funds, faulty data)
    const val SUMME_HOECHSTENS = 1.005

    // Country risk points (LandRisiko.punkte) below this value are the level "hoch" (Kernaussagen.stufe)
    const val RISIKO_UNTER = 50.0

    // Lists up to this length are shown in full, longer ones first show LISTE_ZUERST rows
    const val LISTE_GANZ_BIS = 6
    const val LISTE_ZUERST = 5

    enum class Stufe { BREIT, KONZENTRIERT, STARK }

    // top: sum of the named positions; rest: what the fund holds beyond that (0 for a complete list);
    // anzahl and wirksam only for a complete list.
    data class Kennzahlen(
        val genannt: Int, val top: Double, val rest: Double, val groesste: Durchschau.Position,
        val anzahl: Int?, val wirksam: Double?, val stufe: Stufe,
    )

    fun levelOf(top: Double): Stufe = when {
        top >= STARK_AB -> Stufe.STARK
        top >= KONZENTRIERT_AB -> Stufe.KONZENTRIERT
        else -> Stufe.BREIT
    }

    // Effective number of positions: 1 divided by the sum of the squared weights (brought to sum 1)
    fun effectiveNumber(gewichte: List<Double>): Double? {
        val g = gewichte.filter { it.isFinite() && it > 0 }
        val s = g.sum()
        if (g.isEmpty() || s <= 0) return null
        return 1.0 / g.sumOf { (it / s) * (it / s) }
    }

    // null without positions and for sums that are not a share of a whole
    fun metricsFor(positionen: List<Durchschau.Position>): Kennzahlen? {
        val p = positionen.filter { it.anteil.isFinite() && it.anteil > 0 }.sortedByDescending { it.anteil }
        if (p.isEmpty()) return null
        val top = p.sumOf { it.anteil }
        if (top > SUMME_HOECHSTENS) return null
        val voll = top >= VOLLSTAENDIG_AB
        return Kennzahlen(
            genannt = p.size, top = top.coerceAtMost(1.0), rest = if (voll) 0.0 else 1.0 - top, groesste = p.first(),
            anzahl = if (voll) p.size else null, wirksam = if (voll) effectiveNumber(p.map { it.anteil }) else null, stufe = levelOf(top),
        )
    }

    // Rest in percent, computed with one decimal place so that the shown sum of the named positions and the rest gives 100.0
    fun remainderPercent(k: Kennzahlen): Double {
        val top = Math.round(k.top * 1000.0) / 10.0
        val rest = Math.round((100.0 - top) * 10.0) / 10.0
        return if (k.rest > 0.0005 && k.top + k.rest <= 1.0001) rest.coerceAtLeast(0.0) else k.rest * 100.0
    }

    // Sections of a stacked bar: per position its share, largest first, the rest at the end. Sum 1.
    fun concentrationBar(k: Kennzahlen, positionen: List<Durchschau.Position>): List<Double> {
        val p = positionen.map { it.anteil }.filter { it.isFinite() && it > 0 }.sortedDescending()
        val summe = p.sum() + k.rest
        if (summe <= 0) return emptyList()
        return (p + listOfNotNull(k.rest.takeIf { it > 0 })).map { it / summe }
    }

    // How many rows of a list are visible first
    fun initialCount(n: Int): Int = if (n <= LISTE_GANZ_BIS) n else LISTE_ZUERST

    // ------------------------------------------------------------ Countries

    data class Land(val a2: String, val anteil: Double)

    // ausIndex: distribution of the replicated index (sum 1). Otherwise from the headquarters of the named positions, as a share
    // of the fund; abgedeckt is then the share of the fund that was assigned a country.
    data class Laender(val liste: List<Land>, val ausIndex: Boolean, val abgedeckt: Double)

    fun countriesFromIndex(verteilung: Map<String, Double>?): Laender? {
        val l = verteilung.orEmpty().filter { it.value.isFinite() && it.value > 0 }
        val s = l.values.sum()
        if (l.isEmpty() || s <= 0) return null
        return Laender(l.map { Land(it.key, it.value / s) }.sortedWith(compareByDescending<Land> { it.anteil }.thenBy { it.a2 }), true, 1.0)
    }

    // Headquarters of a position: country from the catalog, otherwise the country of the exchange if the ticker carries an exchange suffix.
    // Tickers without suffix outside the catalog stay without a country (foreign companies are also on US exchanges).
    fun domicile(symbol: String, katalogLand: String?): String? =
        katalogLand?.takeIf { it.isNotBlank() } ?: if (symbol.contains('.')) Taetigkeit.exchangeOf(symbol) else null

    fun countriesFromPositions(positionen: List<Durchschau.Position>, land: (String) -> String?): Laender? {
        val je = HashMap<String, Double>()
        for (p in positionen) {
            if (!p.anteil.isFinite() || p.anteil <= 0) continue
            val a2 = land(p.symbol) ?: continue
            je[a2] = (je[a2] ?: 0.0) + p.anteil
        }
        if (je.isEmpty()) return null
        val liste = je.map { Land(it.key, it.value) }.sortedWith(compareByDescending<Land> { it.anteil }.thenBy { it.a2 })
        return Laender(liste, false, liste.sumOf { it.anteil })
    }

    // ------------------------------------------------------------ Country risk

    // anteil: sum of the countries with high country risk; bewertet: share of the countries for which points exist.
    data class Risiko(val anteil: Double, val laender: List<Land>, val bewertet: Double)

    // punkte: country risk points per country (0 to 100, more is better); null without points for any country
    fun riskOf(laender: Laender, punkte: (String) -> Double?): Risiko? {
        var bewertet = 0.0
        val hoch = ArrayList<Land>()
        for (l in laender.liste) {
            val p = punkte(l.a2) ?: continue
            bewertet += l.anteil
            if (p < RISIKO_UNTER) hoch += l
        }
        if (bewertet <= 0) return null
        return Risiko(hoch.sumOf { it.anteil }, hoch, bewertet)
    }

    // ------------------------------------------------------------ Currencies

    // Shares per currency from the countries (country to currency code), largest first; countries without mapping are missing
    fun currencyShares(laender: Laender, waehrung: (String) -> String?): List<Pair<String, Double>> {
        val je = HashMap<String, Double>()
        for (l in laender.liste) {
            val w = waehrung(l.a2) ?: continue
            je[w] = (je[w] ?: 0.0) + l.anteil
        }
        return je.toList().sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })
    }
}
