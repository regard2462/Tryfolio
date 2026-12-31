package app.tryfolio

import app.tryfolio.engine.AbendBericht
import app.tryfolio.engine.KalenderTermine
import app.tryfolio.engine.Tagesrueckblick
import app.tryfolio.i18n.Funktionen0812Texte
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.abbreviatedName
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

// Evening report (0.88): lines for the notification of the daily review. Winners and losers are in the review, the dates
// come from the fixed dates and the calendar of quarterly figures (existing fetches, at most 20 seconds).
internal suspend fun AppState.eveningExtras(r: Tagesrueckblick.Rueckblick): List<String> {
    val heute = LocalDate.ofEpochDay(r.tag)
    val tag = AbendBericht.nextWorkday(heute)
    val konto = account.value
    val depot = konto.positions.filter { !it.isDerivative && it.qty > 0 }.map { it.symbol }.toSet()
    val zahlen = withTimeoutOrNull(20_000L) {
        val netz = runCatching { quarterlyDates(listOf(tag))[tag].orEmpty() }.getOrDefault(emptyList())
        val eigene = runCatching { ownEarningsDates(listOf(tag), netz.map { it.symbol }.toSet()) }.getOrDefault(emptyList())
        netz + eigene
    }.orEmpty()
    val termine = AbendBericht.eventsOf(tag, KalenderTermine.MAKRO, zahlen, depot, konto.watchlist.toSet())
    return AbendBericht.linesFor(
        AbendBericht.winnersAndLosers(r.bewegungen), termine, tag == heute.plusDays(1),
        name = { abbreviatedName(it.symbol, it.name) }, pct = { Fmt.signedPct(it) },
        tr = { k, w -> Funktionen0812Texte.t(k, *w.toTypedArray()) },
    )
}
