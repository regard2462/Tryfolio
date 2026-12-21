package app.tryfolio.engine

// Round 11: recovery after a network outage, switched-off sources visible, entry prices after splits. Pure calculation, testable without network.
object Runde11 {

    // ------------------------------------------------------------ Exchange rates (2548, 2549)

    // Minimum interval between two fetches of the exchange rates as long as the rate of a needed currency is missing (continuous operation
    // stays at one fetch per hour once all are there).
    const val FX_LUECKE_MS = 60_000L
    const val FX_FEHLT_MS = 600_000L
    const val FX_FRISCH_MS = 3_600_000L

    // Does the exchange rate have to be fetched again? The dollar always belongs to it (gold, currency pairs, US stocks calculate with it); plus
    // every currency that a price in the app just found missing (fehlt). Before, every table with more than one entry counted
    // as complete: if the dollar was missing, all prices in dollars stayed without conversion for an hour and thus were gone.
    fun shouldRefetchFx(fx: Map<String, Double>, fehlt: Set<String>, letzterErfolg: Long, letzterVersuch: Long, jetzt: Long): Boolean {
        // If the dollar is missing, it retries after one minute; if only a rare currency is missing, after ten minutes
        if ("USD" !in fx) return jetzt - letzterVersuch >= FX_LUECKE_MS || jetzt < letzterVersuch
        if (fehlt.any { it != "EUR" && it !in fx }) return jetzt - letzterVersuch >= FX_FEHLT_MS || jetzt < letzterVersuch
        return fx.size <= 1 || jetzt - letzterErfolg >= FX_FRISCH_MS || jetzt < letzterErfolg
    }

    // Is the table considered complete enough to remember the time of success?
    fun isFxComplete(fx: Map<String, Double>): Boolean = "USD" in fx && fx.size > 1

    // ------------------------------------------------------------ Network return (2548)

    // Decides whether a "network is there" report should trigger a fetch: only after an outage (reported lost, watchdog
    // or error state) and at most every three seconds, so that a flickering network does not cause a wave of fetches.
    class Rueckkehr(private val abstandMs: Long = 3_000L) {
        @Volatile private var ausfall = false
        @Volatile private var zuletzt = 0L

        fun markLost() { ausfall = true }

        val imAusfall: Boolean get() = ausfall

        // true: act now (renew connections, reset error states, trigger fetch)
        @Synchronized fun reportIt(jetzt: Long, fehlerstand: Boolean): Boolean {
            if (!ausfall && !fehlerstand) return false
            if (jetzt - zuletzt in 0 until abstandMs) return false
            zuletzt = jetzt
            ausfall = false
            return true
        }
    }

    // ------------------------------------------------------------ Data sources (2550, part 3)

    // Which switched-off sources affect a security's page? typ: name of the AssetType.
    // gemerkt: the page's price comes from storage, not from this session.
    fun affectedSources(typ: String, gemerkt: Boolean, erlaubt: (String) -> Boolean): List<String> {
        val aus = ArrayList<String>()
        if (typ == "CRYPTO" && !erlaubt(Quellenrang.Q.KRAKEN)) aus += Quellenrang.Q.KRAKEN
        if (typ == "CURRENCY" && !erlaubt(Quellenrang.Q.EZB)) aus += Quellenrang.Q.EZB
        if (gemerkt && !erlaubt(Quellenrang.Q.YAHOO)) aus += Quellenrang.Q.YAHOO
        return aus
    }

    // First level of the ranking that is queried, and the number of further levels queried. Switched-off sources do not count.
    fun mainAndRest(stufen: List<String>, erlaubt: (String) -> Boolean): Pair<String?, Int> {
        val an = stufen.filter(erlaubt)
        return an.firstOrNull() to maxOf(0, an.size - 1)
    }

    // ------------------------------------------------------------ Entry prices (2518)

    // A distance of more than 95 percent below the entry for securities that insiders bought is almost always a split that the
    // prices do not reflect. Such rows are not in the ranking but marked below it.
    const val NICHT_VERGLEICHBAR = -0.95

    fun isNotComparable(abstand: Double): Boolean = !abstand.isFinite() || abstand <= NICHT_VERGLEICHBAR

    // Is a stock split documented for the ticker? Only then may the row say „Aktiensplit“; otherwise it stays neutral.
    fun isSplitDocumented(symbol: String): Boolean = SplitFaktoren.knownFor(symbol) && SplitFaktoren.factorBetween(symbol, 0L) != 1.0

    class Aufteilung(val rangliste: List<CopyUebersicht.Abschlag>, val nichtVergleichbar: List<CopyUebersicht.Abschlag>)

    fun splitByActivity(l: List<CopyUebersicht.Abschlag>): Aufteilung {
        val (aus, ein) = l.partition { isNotComparable(it.abstand) || it.ungeprueft }
        return Aufteilung(ein, aus)
    }
}
