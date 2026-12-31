package app.tryfolio.engine

// Time limits per kind of data in one place (08.12.2026): how long a response is valid without a new fetch. The values are those that before
// stood as numbers next to the respective cache; here they have a name. A price series of the past hardly changes,
// an exchange rate or an analyst figure faster. If the fetch failed, an expired state may still serve
// ("stale allowed"): calculators and reviews then show the last state instead of nothing.
object Zeitgrenzen {

    private const val MIN = 60_000L
    private const val STUNDE = 3_600_000L

    // Daily candles of the last ten years and exchange rate series: the current day counts little, the past stays
    const val TAGESKERZEN_MS = 6 * STUNDE

    // Series over the whole listing period (indices since 1928 included) and their conversion into euros
    const val GESAMTREIHE_MS = 24 * STUNDE

    // Total return series of the calculators (leverage, margin, backtest)
    const val GESAMTRENDITE_MS = 12 * STUNDE

    // Series for a freely chosen period
    const val ZEITRAUM_MS = 15 * MIN

    // A failure of the exchange rate series is not retried for this long
    const val FEHLER_PAUSE_MS = 10 * MIN

    // File of the calculator series: a state is kept as a fallback for this long
    const val DATEI_MAX_ALTER_MS = 30 * 24 * STUNDE

    // Fresh means within the limit; a clock set back (age below zero) never.
    fun freshOne(abgerufen: Long, grenzeMs: Long, jetzt: Long): Boolean = jetzt - abgerufen in 0 until grenzeMs

    // Whether a state is used: fresh always, expired only if stale is allowed (network error) and it is not too old.
    fun appliesTo(abgerufen: Long, grenzeMs: Long, jetzt: Long, veraltetErlaubt: Boolean): Boolean =
        freshOne(abgerufen, grenzeMs, jetzt) || (veraltetErlaubt && jetzt - abgerufen in 0..DATEI_MAX_ALTER_MS)
}
