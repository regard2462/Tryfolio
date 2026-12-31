package app.tryfolio

import app.tryfolio.data.Lang
import app.tryfolio.engine.AbendBericht
import app.tryfolio.engine.FuturesLeiste
import app.tryfolio.engine.KalenderTermine
import app.tryfolio.engine.MorgenBericht
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Nachrichten0812Texte
import app.tryfolio.plattform.Notifier
import app.tryfolio.ui.Fmt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

// Morning report and week preview (0.88): check together with the review (every five minutes in the foreground, in the background with the
// news). Both are off by default, notify once per day or week and nothing without content. Without a response from the futures
// nothing is remembered, the next check tries again in the time window.
internal suspend fun AppState.checkReports(n: Notifier?) {
    n ?: return
    val s = runCatching { settings.flow.first() }.getOrDefault(settingsFlow.value)
    if ((!s.morgenBericht && !s.wochenVorschau) || !s.notifications || store.gesperrt.value) return
    val jetzt = ZonedDateTime.now()
    val z0 = MorgenBericht.zuletzt(s.berichtZuletzt)
    val morgen = s.morgenBericht && MorgenBericht.isMorningReportDue(jetzt, z0)
    val woche = s.wochenVorschau && MorgenBericht.isWeeklyReportDue(jetzt, z0)
    if (!morgen && !woche) return
    I18n.lang = s.sprache
    val tr = { k: String, w: List<String> -> Nachrichten0812Texte.t(k, *w.toTypedArray()) }
    val heute = jetzt.toLocalDate()
    val konto = account.value
    val depot = konto.positions.filter { !it.isDerivative && it.qty > 0 }.map { it.symbol }.toSet()
    val merkliste = konto.watchlist.toSet()
    val sprache = if (s.sprache == Lang.DE) Locale.GERMAN else Locale.ENGLISH
    var morgenTag = z0.morgen
    var wocheTag = z0.woche

    suspend fun earningsOn(tage: List<LocalDate>) = withTimeoutOrNull(20_000L) {
        val netz = runCatching { quarterlyDates(tage) }.getOrDefault(emptyMap())
        tage.associateWith { t ->
            val liste = netz[t].orEmpty()
            liste + runCatching { ownEarningsDates(listOf(t), liste.map { it.symbol }.toSet()) }.getOrDefault(emptyList())
        }
    }.orEmpty()

    if (morgen) {
        val kurse = runCatching { market.snapshot(FuturesLeiste.SYMBOLE, 60_000L) }.getOrDefault(emptyMap())
        val futures = FuturesLeiste.WERTE.mapNotNull { w ->
            kurse[w.symbol]?.takeIf { it.prevClose > 0 && it.price > 0 }?.let { MorgenBericht.Futures(w.kurz, it.changePct) }
        }
        if (futures.isNotEmpty()) {
            val zahlen = earningsOn(listOf(heute))[heute].orEmpty()
            val termine = AbendBericht.eventsOf(heute, KalenderTermine.MAKRO, zahlen, depot, merkliste)
            val zeilen = MorgenBericht.morningLines(futures, termine, pct = { Fmt.signedPct(it) }, tr = tr)
            if (zeilen.isNotEmpty()) {
                n.notify(Notifier.CHANNEL_RUECKBLICK, Nachrichten0812Texte.t("morgen.titel"), zeilen.joinToString("\n"), ziel = "rueckblick")
                morgenTag = heute.toEpochDay()
            }
        }
    }
    if (woche) {
        val tage = MorgenBericht.weekdaysFrom(heute)
        val zahlen = earningsOn(tage)
        val proTag = tage.map { t -> t to AbendBericht.eventsOf(t, KalenderTermine.MAKRO, zahlen[t].orEmpty(), depot, merkliste) }
        val zeilen = MorgenBericht.weekLines(proTag, { it.dayOfWeek.getDisplayName(TextStyle.SHORT, sprache) }, tr)
        // Without network the quarterly figures are missing: then only notify if at least fixed dates are there, and still once per week
        if (zeilen.isNotEmpty()) {
            n.notify(Notifier.CHANNEL_RUECKBLICK, Nachrichten0812Texte.t("woche.titel"), zeilen.joinToString("\n"), ziel = "rueckblick")
            wocheTag = heute.toEpochDay()
        }
    }
    val neu = MorgenBericht.Zuletzt(morgenTag, wocheTag).text()
    if (neu != s.berichtZuletzt) settings.update { it.copy(berichtZuletzt = neu) }
}
