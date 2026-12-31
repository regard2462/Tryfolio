package app.tryfolio.engine

import kotlin.math.abs

// Before-after preview in the order sheet (09.12.2026): weight of the position, dividend yield of the portfolio, industry and country
// with ETF look-through. Pure calculation without UI; the rows are in the overview step below "Guthaben danach".
object OrderVorschau0912 {

    // From this share of the portfolio a position counts as a cluster (as in the look-through)
    const val KLUMPEN_PCT = 15.0

    // Increase of a cluster in percentage points from which it is named again
    const val KLUMPEN_ZUWACHS_PP = 1.0

    data class VorNach(val vorher: Double, val nachher: Double) {
        val aenderung: Double get() = nachher - vorher
    }

    // Share of the position in the portfolio (securities plus cash). The fee leaves the portfolio, the equivalent only moves
    // between cash and position. On a sale the tax only arises at execution and is not shown here.
    fun weightOf(depot: Double, position: Double, betrag: Double, kauf: Boolean, gebuehr: Double = 1.0): VorNach? {
        if (!depot.isFinite() || depot <= 0.0 || !betrag.isFinite() || betrag <= 0.0) return null
        val pos = position.coerceAtLeast(0.0)
        val nachDepot = depot - gebuehr
        if (nachDepot <= 0.0) return null
        val nachPos = if (kauf) pos + betrag else (pos - betrag).coerceAtLeast(0.0)
        return VorNach(pos / depot * 100.0, nachPos / nachDepot * 100.0)
    }

    // rendite in percent; null = unknown (counts neither in numerator nor denominator)
    data class Posten(val key: String, val wert: Double, val rendite: Double?)

    // Dividend yield of the securities, weighted by value. renditeWert: yield of the traded security in percent. There is only
    // a result if the security pays a dividend; without a known yield of other positions only the known ones count.
    fun portfolioReturn(posten: List<Posten>, key: String, renditeWert: Double, betrag: Double, kauf: Boolean): VorNach? {
        if (!renditeWert.isFinite() || renditeWert <= 0.0 || !betrag.isFinite() || betrag <= 0.0) return null
        val bekannt = posten.filter { it.rendite != null && it.wert > 0.0 && it.wert.isFinite() && it.key != key }
        val eigen = posten.filter { it.key == key && it.wert > 0.0 }.sumOf { it.wert }
        val restWert = bekannt.sumOf { it.wert }
        val restErtrag = bekannt.sumOf { it.wert * (it.rendite ?: 0.0) }
        fun yieldOf(positionWert: Double): Double? {
            val nenner = restWert + positionWert
            return if (nenner <= 0.0) null else (restErtrag + positionWert * renditeWert) / nenner
        }
        val vorher = yieldOf(eigen) ?: 0.0
        val nach = yieldOf(if (kauf) eigen + betrag else (eigen - betrag).coerceAtLeast(0.0)) ?: 0.0
        return VorNach(vorher, nach)
    }

    data class Gruppe(val name: String, val vorher: Double, val nachher: Double)

    // Cluster (position with ETF shares) after the order: name and share of the securities in percent
    data class Klumpen(val name: String, val pct: Double)

    // eigene: group of the traded security (the one with the largest change), groesste: largest group after the order, if it is
    // another one and it changes. Shares of the whole portfolio (securities plus cash), like "Anteil am Depot".
    data class Aufteilung(val eigene: Gruppe?, val groesste: Gruppe?)

    data class Durchschau(
        val branche: Aufteilung,
        val land: Aufteilung,
        val klumpen: Klumpen?,
        // true = at least one ETF in the portfolio without a loaded holdings list: only direct positions and known holdings counted
        val ohneEtfBestand: Boolean,
    )

    // Equal to one decimal place: the row would stay unchanged and is omitted
    fun isSameAs(a: Double, b: Double, stellen: Int = 1): Boolean {
        val f = Math.pow(10.0, stellen.toDouble())
        return Math.round(a * f) == Math.round(b * f)
    }

    // Convert shares of a group list (in percent of the securities of the look-through) to the basis of the whole portfolio
    private fun fxConverted(liste: List<DepotDurchschau085.GruppeAnteil>, wertpapiere: Double, basis: Double): List<DepotDurchschau085.GruppeAnteil> =
        if (basis <= 0.0) emptyList() else liste.map { it.copy(anteilPct = it.anteilPct / 100.0 * wertpapiere / basis * 100.0) }

    fun groupAllocation(vorher: List<DepotDurchschau085.GruppeAnteil>, nachher: List<DepotDurchschau085.GruppeAnteil>): Aufteilung {
        val v = vorher.filter { !it.istSonstige && it.name.isNotBlank() }.associate { it.name to it.anteilPct }
        val n = nachher.filter { !it.istSonstige && it.name.isNotBlank() }
        val nMap = n.associate { it.name to it.anteilPct }
        val namen = (v.keys + nMap.keys).toList()
        fun groupFor(name: String) = Gruppe(name, v[name] ?: 0.0, nMap[name] ?: 0.0)
        val eigeneName = namen.maxByOrNull { abs((nMap[it] ?: 0.0) - (v[it] ?: 0.0)) }
        val eigene = eigeneName?.let { groupFor(it) }?.takeIf { !isSameAs(it.vorher, it.nachher) }
        val groessteName = n.maxByOrNull { it.anteilPct }?.name
        val groesste = groessteName?.takeIf { it != eigene?.name }?.let { groupFor(it) }?.takeIf { !isSameAs(it.vorher, it.nachher) }
        return Aufteilung(eigene, groesste)
    }

    // depotVorher, depotNachher: securities plus cash before and after the order (after the fee)
    fun lookThroughLines(vorher: DepotDurchschau085.Ergebnis, nachher: DepotDurchschau085.Ergebnis, depotVorher: Double, depotNachher: Double): Durchschau {
        val k = nachher.klumpenWarnung
        val vk = vorher.klumpenWarnung
        val neu = k != null && (vk == null || vk.schluessel != k.schluessel || k.gesamtPct - vk.gesamtPct >= KLUMPEN_ZUWACHS_PP)
        fun auf(f: (DepotDurchschau085.Ergebnis) -> List<DepotDurchschau085.GruppeAnteil>) =
            groupAllocation(fxConverted(f(vorher), vorher.wertGesamtEur, depotVorher), fxConverted(f(nachher), nachher.wertGesamtEur, depotNachher))
        return Durchschau(
            branche = auf { it.branchen },
            land = auf { it.laender },
            klumpen = if (neu) Klumpen(k!!.name, k.gesamtPct) else null,
            ohneEtfBestand = nachher.etfGesamt > nachher.etfAufgeloest,
        )
    }
}
