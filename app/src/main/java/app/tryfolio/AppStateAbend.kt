package app.tryfolio

import app.tryfolio.engine.AbendBericht
import app.tryfolio.engine.KalenderTermine
import app.tryfolio.engine.Tagesrueckblick
import app.tryfolio.i18n.Funktionen0812Texte
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.kurzName
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

// Abendbericht (0.88): Zeilen fuer die Mitteilung zum Tagesrueckblick. Gewinner und Verlierer stehen im Rueckblick, die Termine
// kommen aus den festen Terminen und dem Kalender der Quartalszahlen (vorhandene Abrufe, hoechstens 20 Sekunden).
internal suspend fun AppState.abendZusatz(r: Tagesrueckblick.Rueckblick): List<String> {
    val heute = LocalDate.ofEpochDay(r.tag)
    val tag = AbendBericht.naechsterTag(heute)
    val konto = account.value
    val depot = konto.positions.filter { !it.isDerivative && it.qty > 0 }.map { it.symbol }.toSet()
    val zahlen = withTimeoutOrNull(20_000L) {
        val netz = runCatching { quartalszahlen(listOf(tag))[tag].orEmpty() }.getOrDefault(emptyList())
        val eigene = runCatching { eigeneZahlentermine(listOf(tag), netz.map { it.symbol }.toSet()) }.getOrDefault(emptyList())
        netz + eigene
    }.orEmpty()
    val termine = AbendBericht.termine(tag, KalenderTermine.MAKRO, zahlen, depot, konto.watchlist.toSet())
    return AbendBericht.zeilen(
        AbendBericht.gewinnerVerlierer(r.bewegungen), termine, tag == heute.plusDays(1),
        name = { kurzName(it.symbol, it.name) }, pct = { Fmt.signedPct(it) },
        tr = { k, w -> Funktionen0812Texte.t(k, *w.toTypedArray()) },
    )
}
