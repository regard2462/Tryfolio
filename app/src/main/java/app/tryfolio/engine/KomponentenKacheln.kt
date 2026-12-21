package app.tryfolio.engine

// Components of an index or ETF for list and heatmap (0.79). Pure calculation: which tiles the heatmap gets
// and how big the remainder tile is.
object Komponenten {
    // anteil: share of the index (sum 1) or of the fund; aenderung: daily change in percent, null without a price.
    data class Komponente(val symbol: String, val name: String, val anteil: Double, val aenderung: Double?, val isin: String = "")

    // One tile of the heatmap. rest: the grey collective tile of the remaining positions (no symbol, no change).
    data class Kachel(val symbol: String?, val name: String, val gewicht: Double, val aenderung: Double?, val rest: Boolean = false, val isin: String = "")

    // This many components get their own tile; smaller values go into the remainder tile
    const val KACHELN_HOECHSTENS = 60

    // There is a remainder tile from this share (0.5 %)
    const val REST_AB = 0.005

    // Identical names of different securities (share classes A and C of one company) get the symbol appended so they can be
    // told apart; unique names stay as they are.
    fun makeUnique(liste: List<Komponente>): List<Komponente> {
        val doppelt = liste.groupBy { it.name.trim().lowercase() }.filter { (n, l) -> n.isNotEmpty() && l.map { it.symbol.ifBlank { it.isin } }.distinct().size > 1 }.keys
        if (doppelt.isEmpty()) return liste
        return liste.map { k ->
            val kennung = k.symbol.ifBlank { k.isin }
            if (k.name.trim().lowercase() in doppelt && kennung.isNotBlank()) k.copy(name = k.name + " (" + kennung + ")") else k
        }
    }

    // Descending by weight, without stocks that have no weight
    fun sortiert(liste: List<Komponente>): List<Komponente> =
        liste.filter { it.anteil.isFinite() && it.anteil > 0 }.sortedByDescending { it.anteil }

    // Share of the fund missing from the listed positions: only known if the sum is a part of the whole
    // (not already full and not above 100 %, as with positions listed twice).
    fun remainingShare(summe: Double): Double =
        if (!summe.isFinite() || summe <= 0 || summe >= EtfStreuung.VOLLSTAENDIG_AB) 0.0 else 1.0 - summe

    // Tiles of the heatmap: the largest hoechstens stocks, plus for ETFs the unknown rest and for both the
    // cut-off small stocks as one remainder tile with their weight. The remainder tile is at the end.
    fun tilesOf(liste: List<Komponente>, etf: Boolean, uebrigeName: String, hoechstens: Int = KACHELN_HOECHSTENS): List<Kachel> {
        val alle = sortiert(liste)
        if (alle.isEmpty()) return emptyList()
        val gezeigt = alle.take(hoechstens)
        val abgeschnitten = alle.drop(hoechstens).sumOf { it.anteil }
        val unbekannt = if (etf) remainingShare(alle.sumOf { it.anteil }) else 0.0
        val rest = abgeschnitten + unbekannt
        val kacheln = gezeigt.map { Kachel(it.symbol, it.name, it.anteil, it.aenderung, false, it.isin) }
        return if (rest >= REST_AB) kacheln + Kachel(null, uebrigeName, rest, null, rest = true) else kacheln
    }
}
