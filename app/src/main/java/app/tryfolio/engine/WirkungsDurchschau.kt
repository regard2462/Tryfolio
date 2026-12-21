package app.tryfolio.engine

import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Einflussverzeichnis.Wertbild

// [0.88 Welle 2] Portfolio look-through in the impact network: individual securities held via ETFs in the portfolio count with their weight
// towards the holdings of the network, so that it shows the real exposure. Pure computation.
//
// Error of the first version (0.73): a directly held stock with an exchange suffix (SAP.DE) and the same company in the ETF (SAP) were
// two positions in the holdings, the company counted twice. Now there is one key per company (ticker without exchange suffix and
// without secondary listing); the share via ETFs is added to the direct weight.
object WirkungsDurchschau {

    // A company's share of the whole portfolio held via ETFs (0.03 = 3 %)
    class EtfAnteil(val symbol: String, val name: String, val ueberEtf: Double)

    // direkt: directly held stocks (weight = direct share of the portfolio). schluessel: same company, same key.
    // wertbild: catalog data (industry, country) for companies that are in the portfolio only via ETFs.
    fun mergeEntries(
        direkt: List<Bestand>, durch: List<EtfAnteil>,
        schluessel: (String) -> String = Durchschau::isSameAs, wertbild: (String, String?) -> Wertbild,
    ): List<Bestand> {
        val aus = LinkedHashMap<String, Bestand>()
        // If the portfolio holds the same company in two listings, the larger position carries the ETF share
        val traeger = HashMap<String, String>()
        for (b in direkt) {
            val s = b.wert.symbol
            aus[s] = b
            val k = schluessel(s)
            val alt = traeger[k]?.let { aus[it] }
            if (alt == null || b.gewicht > alt.gewicht) traeger[k] = s
        }
        for (d in durch) {
            if (d.ueberEtf <= 0.0 || !d.ueberEtf.isFinite()) continue
            val k = schluessel(d.symbol)
            val s = traeger[k]
            if (s != null) {
                val b = aus.getValue(s)
                aus[s] = Bestand(b.wert, b.name, b.gewicht + d.ueberEtf, b.ueberEtf + d.ueberEtf)
            } else {
                // Only via ETFs in the portfolio: one entry per company, further ETF rows of the same company add up to it
                aus[d.symbol] = Bestand(wertbild(d.symbol, d.name), d.name, d.ueberEtf, d.ueberEtf)
                traeger[k] = d.symbol
            }
        }
        return aus.values.toList()
    }

    // Shares via ETFs from the look-through with the ten largest positions (Durchschau.wirkung)
    fun sharesFromLookThrough(w: List<Durchschau.Wirkung>): List<EtfAnteil> = w.filter { it.ueberEtfs > 0.0 }.map { EtfAnteil(it.symbol, it.name, it.ueberEtfs) }

    // Shares from the total look-through with full holding lists (DepotDurchschau085): only individual securities with a ticker
    fun sharesFromPortfolio(e: DepotDurchschau085.Ergebnis): List<EtfAnteil> =
        e.positionen.filter { it.art == DepotDurchschau085.Art.TITEL && !it.symbol.isNullOrBlank() && it.etfPct > 0.0 }
            .map { EtfAnteil(it.symbol!!, it.name, it.etfPct / 100.0) }

    // Share of the ETF look-through in the portfolio weight of all holdings (for the row of the overview)
    fun etfShare(b: List<Bestand>): Double = b.sumOf { it.ueberEtf }
}
