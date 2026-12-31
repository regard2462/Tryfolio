package app.tryfolio.engine

// Round 17, implementer X: checks and rules for the exports (short overview, report) and the model inputs. Pure calculation,
// testable without network.
object Runde17x {

    // ------------------------------------------------------------ Plausibility of the model inputs

    // A sector P/E outside these limits (average of a sector with loss-making firms and special effects) is no good as a comparison value
    const val BRANCHE_KGV_MIN = 3.0
    const val BRANCHE_KGV_MAX = 60.0

    fun validSectorPe(v: Double?): Double? = v?.takeIf { it.isFinite() && it in BRANCHE_KGV_MIN..BRANCHE_KGV_MAX }

    // Book value per share times share count must fit equity (factor 2 as in Runde16); without data it counts as usable
    fun isBookValuePlausible(buchwertJeAktie: Double, aktien: Double?, eigenkapital: Double?): Boolean {
        if (!(buchwertJeAktie > 0.0) || aktien == null || !(aktien > 0.0) || eigenkapital == null || !(eigenkapital > 0.0)) return true
        val q = buchwertJeAktie * aktien / eigenkapital
        return q in (1.0 / Runde16.FAKTOR)..Runde16.FAKTOR
    }

    // Equity of the latest balance sheet as total assets minus liabilities; null if one item is missing
    fun equityOf(jahre: List<Qualitaet.Jahr>): Double? {
        val j = jahre.maxByOrNull { it.ende } ?: return null
        val summe = j.bilanzsumme ?: return null
        val schulden = j.verbindlichkeiten ?: return null
        return (summe - schulden).takeIf { it > 0.0 }
    }

    // ------------------------------------------------------------ Verdict

    // Spread of the model values: highest divided by lowest; from this factor on the models disagree
    const val STREUUNG_WARNUNG = 3.0

    fun dispersionOf(werte: List<Double>): Double? {
        val w = werte.filter { it > 0.0 && it.isFinite() }
        if (w.size < 2) return null
        return w.max() / w.min()
    }

    // [0.90] Measure for "Uneinheitlich" (inconsistent): from QUARTIL_AB values on the ratio of upper to lower quarter (Q3/Q1, linearly interpolated),
    // so that a single outlier does not tip the verdict; with two or three values it remains highest divided by lowest.
    const val QUARTIL_AB = 4
    const val QUARTIL_UNEINHEITLICH = 3.0
    const val MAXMIN_UNEINHEITLICH = 5.0

    fun dispersionMeasure(werte: List<Double>): Double? {
        val w = werte.filter { it > 0.0 && it.isFinite() }.sorted()
        if (w.size < 2) return null
        if (w.size < QUARTIL_AB) return w.last() / w.first()
        fun q(p: Double): Double {
            val pos = (w.size - 1) * p
            val u = pos.toInt()
            val o = minOf(u + 1, w.size - 1)
            return w[u] + (w[o] - w[u]) * (pos - u)
        }
        return q(0.75) / q(0.25)
    }

    // Limit for dispersionMeasure with this many values: Q3/Q1 above 3, otherwise max/min above 5
    fun inconsistencyThreshold(anzahl: Int): Double = if (anzahl >= QUARTIL_AB) QUARTIL_UNEINHEITLICH else MAXMIN_UNEINHEITLICH

    // Position of the price against all model values: -1 below all, +1 above all, 0 in between (null without price or values)
    fun situationOf(kurs: Double?, werte: List<Double>): Int? {
        val k = kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val w = werte.filter { it > 0.0 && it.isFinite() }
        if (w.isEmpty()) return null
        return if (k > w.max()) 1 else if (k < w.min()) -1 else 0
    }

    fun isVerdictViable(anzahlModelle: Int): Boolean = anzahlModelle >= Widerspruch.MIN_MODELLE_URTEIL

    // ------------------------------------------------------------ Scale

    // Scale from the weights: (for minus against) divided by the sum, in percent, rounded like BullBear.waage
    fun scaleValue(dafuer: Double, dagegen: Double): Int? =
        if (dafuer + dagegen <= 0.0) null else Math.round((dafuer - dagegen) / (dafuer + dagegen) * 100).toInt()

    // ------------------------------------------------------------ News

    private val INSIDER_NEWS = listOf(
        "insider kauft", "insider kaufen", "insider-kauf", "insiderkauf", "insider verkauft", "insider verkaufen", "insiderverkauf", "insider-verkauf",
        "insider buy", "insider purchase", "insider sell", "insider sold", "insider bought", "insider trading", "director buys", "director bought",
        "director sells", "director sold", "ceo buys", "ceo bought", "ceo sells", "ceo sold", "cfo buys", "cfo sells", "bought shares", "buys shares",
        "sells shares", "directors' dealings", "eigengeschäft", "eigengeschaeft",
    )

    // Title of a filing that names an insider transaction
    fun mentionsInsiderTrade(titel: String): Boolean {
        val t = titel.lowercase()
        return INSIDER_NEWS.any { t.contains(it) }
    }

    // ------------------------------------------------------------ Names of an ETF's positions

    private val KLASSE = Regex("(?i)\\s+(class|series|klasse)\\s+[a-z0-9]{1,2}\\.?$")
    private val RECHTSFORM = Regex("(?i)\\s+(inc\\.?|corp\\.?|corporation|co\\.?|company|ltd\\.?|limited|plc|ag|se|sa|nv|n\\.v\\.|oyj|ab|asa|holdings?)$")

    // "Alphabet Inc Class A" gives "Alphabet", "Eli Lilly and Co" gives "Eli Lilly"
    fun companyShortName(name: String): String {
        var s = name.trim()
        s = KLASSE.replace(s, "")
        s = RECHTSFORM.replace(s, "")
        s = s.removeSuffix(" and").removeSuffix(" &").trim()
        s = RECHTSFORM.replace(s, "").trim()
        return s.ifBlank { name.trim() }
    }

    // Merge positions with the same short name (share classes of the same company), ordered by share
    fun mergePositions(liste: List<Pair<String, Double>>): List<Pair<String, Double>> {
        val summen = LinkedHashMap<String, Double>()
        for ((n, a) in liste) summen.merge(companyShortName(n), a) { x, y -> x + y }
        return summen.entries.map { it.key to it.value }.sortedByDescending { it.second }
    }

    // ------------------------------------------------------------ Holders with the same share (attribution)

    // Holders with the same share (difference under 0.05 percentage points) are attributions of one group, not several major shareholders
    class HalterGruppe(val erster: String, val anzahl: Int, val anteil: Double, val datum: String, val stellen: List<Int>)

    fun holderGroups(namen: List<Triple<String, Double, String>>): List<HalterGruppe> {
        val aus = ArrayList<HalterGruppe>()
        val benutzt = BooleanArray(namen.size)
        for (i in namen.indices) {
            if (benutzt[i]) continue
            val gleich = namen.indices.filter { !benutzt[it] && kotlin.math.abs(namen[it].second - namen[i].second) < 0.05 }
            gleich.forEach { benutzt[it] = true }
            aus += HalterGruppe(namen[i].first, gleich.size, namen[i].second, namen[i].third, gleich)
        }
        return aus
    }
}
