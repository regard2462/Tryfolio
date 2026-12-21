package app.tryfolio.market

import app.tryfolio.engine.Quellenbuendel

// Notice when rows from SEC data are missing because the app is currently not querying the SEC (pause after 429 or a block page). Two pauses
// count: the one in memory (SecTakt, ten minutes) and that of the source on the device (AbrufAblage, staggered, also survives a restart).
// An address without a file (403 with error page of the file storage, Quellen.isMissingSecFile) does not pause the source and never appears here.
object SecHinweis {
    // Time until which the app makes no SEC fetches; 0 without pause
    fun pausedUntil(jetzt: Long): Long {
        val speicher = SecTakt.takt.currentPauseEnd()
        val geraet = AbrufAblage.blockedUntil(Quellenbuendel.blockKey("sec", "www.sec.gov"))
        return maxOf(speicher, geraet).takeIf { it > jetzt } ?: 0L
    }

    // Stocks with reports at the SEC: US symbol without exchange suffix. For all others the rows never come from the SEC.
    fun isRulePossible(symbol: String): Boolean = symbol.isNotBlank() && '.' !in symbol && '=' !in symbol && '^' !in symbol && !symbol.startsWith("BOND:")
}
