package app.tryfolio.engine

import app.tryfolio.market.IpoKalender
import kotlin.math.abs

// Watchlist radar: the sigma alert for every security of the watchlist that does not have its own, once per security and trading day.
// First the percent threshold on the price (costs nothing), only for the hits does the app fetch the candles for the usual volatility.
object AlarmRadar {
    // At most this many securities per run fetch candles
    const val MAX_ABRUFE = 12

    class Kandidat(val symbol: String, val name: String, val aenderungPct: Double, val kurs: Double)

    class Treffer(val symbol: String, val name: String, val aenderungPct: Double, val vielfaches: Double, val kurs: Double)

    // Candidates that reach the percent threshold, the strongest first, at most MAX_ABRUFE
    fun prefilter(kandidaten: List<Kandidat>, stufe: SigmaAlarm.Stufe): List<Kandidat> =
        kandidaten.filter { abs(it.aenderungPct) >= stufe.prozent }.sortedByDescending { abs(it.aenderungPct) }.take(MAX_ABRUFE)

    // Hit if the multiple of the usual volatility is reached as well
    fun matchFor(k: Kandidat, streuung: Double?, stufe: SigmaAlarm.Stufe): Treffer? =
        if (SigmaAlarm.isSigmaTriggered(k.aenderungPct, streuung, stufe.prozent, stufe.sigma))
            Treffer(k.symbol, k.name, k.aenderungPct, SigmaAlarm.sigmaMultiple(k.aenderungPct, streuung!!), k.kurs)
        else null

    // Several hits in one run (for example shortly after the open) go out as one notification
    fun bundle(anzahl: Int, buendel: Boolean): Boolean = buendel && anzahl >= 2
}

// Reminders for IPOs and macro dates on the day, at the chosen time. Pure selection; the fetches are done by AppState.
object TerminErinnerungen {
    // IPOs only from this size (dollars), so that small offerings do not report every day
    const val IPO_MIN_VOLUMEN = 100_000_000.0

    class Ipo(val schluessel: String, val angebot: IpoKalender.Angebot)

    // Pricings of today: no shell company, with symbol and volume from IPO_MIN_VOLUMEN, not yet reported.
    fun upcomingIpos(angebote: List<IpoKalender.Angebot>, heute: Long, minute: Int, e: AlarmEinstellung): List<Ipo> {
        if (!e.ipoErinnerung || minute < e.erinnerungMin) return emptyList()
        return angebote.filter { a ->
            a.status == IpoKalender.Status.PREIS && a.tag == heute && !a.spac && a.symbol != null &&
                (a.volumen ?: ((a.aktien ?: 0L) * (a.preisZahl ?: 0.0))) >= IPO_MIN_VOLUMEN
        }.map { Ipo("ipo|${it.deal}|$heute", it) }.filter { it.schluessel !in e.erinnert }
    }

    class Makro(val schluessel: String, val art: TradeCalendar.MakroArt, val zeitpunkt: Long?)

    // Rate decisions and inflation figure of today, as long as the date is not over
    fun macroOf(termine: List<TradeCalendar.Makro>, heute: java.time.LocalDate, jetzt: Long, minute: Int, e: AlarmEinstellung): List<Makro> {
        if (!e.makroErinnerung || minute < e.erinnerungMin) return emptyList()
        return termine.filter { it.datum == heute }.map { Makro("makro|${it.art}|$heute", it.art, app.tryfolio.market.NasdaqKalender.instantOf(it.termin)) }
            .filter { it.schluessel !in e.erinnert && (it.zeitpunkt == null || it.zeitpunkt > jetzt) }
    }
}
