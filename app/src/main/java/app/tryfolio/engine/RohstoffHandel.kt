package app.tryfolio.engine

// Options and futures curve for commodities (0.78). The app's option source does not provide options on the commodity itself (options
// on futures contracts); it does, however, carry the options on the large commodity ETFs of the US exchanges. Every
// commodity therefore gets the ETF that tracks its price. Commodities without such an ETF have no section.
object RohstoffHandel {

    // ETF with options on the US exchanges per commodity; art: what the ETF holds (PHYSISCH: bars in a vault, TERMIN:
    // futures contracts, with roll costs)
    enum class Art { PHYSISCH, TERMIN }

    class Etf(val kuerzel: String, val art: Art)

    private val ETF = mapOf(
        "GOLD" to Etf("GLD", Art.PHYSISCH), "SILBER" to Etf("SLV", Art.PHYSISCH),
        "PLATIN" to Etf("PPLT", Art.PHYSISCH), "PALLADIUM" to Etf("PALL", Art.PHYSISCH),
        "OEL" to Etf("USO", Art.TERMIN), "GAS" to Etf("UNG", Art.TERMIN), "KUPFER" to Etf("CPER", Art.TERMIN),
        "WEIZEN" to Etf("WEAT", Art.TERMIN), "MAIS" to Etf("CORN", Art.TERMIN), "ZUCKER" to Etf("CANE", Art.TERMIN),
        "KORB" to Etf("DBC", Art.TERMIN),
    )

    // Brent has its own ETF
    private val ETF_SYMBOL = mapOf("BZ=F" to Etf("BNO", Art.TERMIN))

    // ETF for the security: first by ticker (Brent), otherwise by commodity; null without an ETF with options (coffee, cocoa,
    // funds of mining stocks).
    fun etf(symbol: String): Etf? = ETF_SYMBOL[symbol.uppercase()] ?: Rohstoffe.keyOf(symbol)?.let { ETF[it] }

    // Root and exchange of the futures contracts at the price source, e.g. GC and CMX for GCZ26.CMX
    class Termin(val wurzel: String, val boerse: String)

    private val TERMIN = mapOf(
        "GC=F" to Termin("GC", "CMX"), "SI=F" to Termin("SI", "CMX"), "HG=F" to Termin("HG", "CMX"),
        "PL=F" to Termin("PL", "NYM"), "PA=F" to Termin("PA", "NYM"),
        "CL=F" to Termin("CL", "NYM"), "BZ=F" to Termin("BZ", "NYM"), "NG=F" to Termin("NG", "NYM"),
        "ZW=F" to Termin("ZW", "CBT"), "ZC=F" to Termin("ZC", "CBT"),
        "KC=F" to Termin("KC", "NYB"), "CC=F" to Termin("CC", "NYB"), "SB=F" to Termin("SB", "NYB"),
    )

    // Futures contracts only for securities whose price is itself a futures contract
    fun dateOfEvent(symbol: String): Termin? = TERMIN[symbol.uppercase()]

    // Contract of the commodity whose curve also applies to ETCs and ETFs on it (scale)
    fun futureFor(schluessel: String): Termin? = when (schluessel) {
        "OEL" -> TERMIN["CL=F"]; "GAS" -> TERMIN["NG=F"]; "KUPFER" -> TERMIN["HG=F"]
        else -> null
    }

    // Not every month is traded (grain, coffee, precious metals): candidates over enough months that at least
    // four traded contracts are among them.
    const val KANDIDATEN = 16

    // A row of the futures curve: contract, price, distance to the page's price in percent and annualized
    // (Eingepreist.spanne with reversed sign: positive means later delivery is more expensive).
    class Zeile(val jahr: Int, val monat: Int, val preis: Double, val abstand: Double, val aufsJahr: Double?)

    // kurve: traded contracts with closing price, nearest first; kurs: price of the page (front-month contract).
    // The first contract is usually the page's price itself; it is in the list as reference.
    fun linesFor(kurve: List<Pair<Eingepreist.Kontrakt, Double>>, kurs: Double): List<Zeile> {
        if (kurs <= 0 || kurve.isEmpty()) return emptyList()
        val erster = kurve.first().first.nummer
        return kurve.map { (k, p) ->
            val monate = k.nummer - erster
            Zeile(k.jahr, k.monat, p, (p / kurs - 1) * 100, if (monate > 0) Eingepreist.spreadOf(kurs, p, monate)?.let { -it } else null)
        }
    }

    // Spread of the curve for the scale: first against last of up to four contracts (positive: backwardation); null with
    // fewer than two contracts.
    fun spreadOf(kurve: List<Pair<Eingepreist.Kontrakt, Double>>): Double? {
        if (kurve.size < 2) return null
        val a = kurve.first()
        val b = kurve.last()
        return Eingepreist.spreadOf(a.second, b.second, b.first.nummer - a.first.nummer)
    }
}
