package app.tryfolio.engine

// Traded premium of the day by estimated side (0.81). Per contract: volume times last price times ratio.
// The side comes from Optionsanalyse.seite (last price at the ask means bought, at the bid sold, in between or without
// bid and ask unclear). Bought calls and bought puts carry a direction. Sold sides remain separate items:
// a sold call is often covered, part of a combination or closes a position, a sold put can likewise be
// a closing. There is therefore deliberately no net value over all four.
object PraemieNachSeite {

    // Shares per contract for stock options
    const val BEZUG = 100.0

    // Minimum amount for a statement: contracts as for the put/call share (Optionsanalyse.MIN_UMSATZ) and traded
    // premium from 10,000 dollars. Without the second threshold a hundred contracts at one cent suffice, which move hardly any money.
    const val MIN_PRAEMIE = 10_000.0

    // stand: time of the latest trade in ms, 0 if the source does not name it. kontrakte: number of contracts of the
    // chain with volume and price, umsatz: their volume (contracts on the day).
    data class Ergebnis(
        val callsGekauft: Double,
        val putsGekauft: Double,
        val callsVerkauft: Double,
        val putsVerkauft: Double,
        val unklar: Double,
        val kontrakte: Int,
        val umsatz: Long,
        val stand: Long,
    ) {
        val gesamt: Double get() = callsGekauft + putsGekauft + callsVerkauft + putsVerkauft + unklar
        val einordenbar: Double get() = callsGekauft + putsGekauft + callsVerkauft + putsVerkauft
        val gekauft: Double get() = callsGekauft + putsGekauft

        // Share of the premium whose side could be estimated; null without premium
        val anteilEinordenbar: Double? get() = if (gesamt > 0) einordenbar / gesamt else null

        // Share of the bought calls in the bought calls and puts (0 to 1); null if nothing was bought
        val anteilCalls: Double? get() = if (gekauft > 0) callsGekauft / gekauft else null

        val genug: Boolean get() = hasEnoughTrading(umsatz, gesamt)
    }

    fun hasEnoughTrading(umsatz: Long, praemie: Double): Boolean = Optionsanalyse.hasEnoughTrading(umsatz) && praemie >= MIN_PRAEMIE

    // Premium of a contract in dollars: volume of the day times last price times ratio. Without last price 0.
    fun premiumOf(k: Optionsanalyse.Kontrakt): Double = if (k.letzter > 0) k.umsatz * k.letzter * BEZUG else 0.0

    // Only contracts not yet expired from the day of the latest trade, the same selection as for the put/call share.
    fun calculate(kontrakte: List<Optionsanalyse.Kontrakt>, jetztS: Long = System.currentTimeMillis() / 1000): Ergebnis {
        val gueltig = kontrakte.filter { it.verfall > jetztS - TAG_S }
        val (heute, stand) = Optionsanalyse.onLatestDay(gueltig, { it.umsatz }, { it.handel * 1000L })
        val mitKurs = heute.filter { it.letzter > 0 }
        var cK = 0.0; var pK = 0.0; var cV = 0.0; var pV = 0.0; var unklar = 0.0
        for (k in mitKurs) {
            val p = premiumOf(k)
            when (Optionsanalyse.pageFor(k)) {
                Optionsanalyse.Seite.KAUF -> if (k.call) cK += p else pK += p
                Optionsanalyse.Seite.VERKAUF -> if (k.call) cV += p else pV += p
                Optionsanalyse.Seite.UNKLAR -> unklar += p
            }
        }
        return Ergebnis(cK, pK, cV, pV, unklar, mitKurs.size, mitKurs.sumOf { it.umsatz }, stand)
    }

    private const val TAG_S = 86_400L
}
