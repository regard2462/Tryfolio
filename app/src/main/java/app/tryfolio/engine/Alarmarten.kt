package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.PriceAlert
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Wichtig
import java.time.DayOfWeek
import java.time.LocalDate

// Further alert kinds besides price mark and daily movement (0.76): crossing the 50-day average, double normal volume,
// reminder before the ex-date of the dividend, insider purchase. All remain after the notification.
object Alarmarten {
    const val SCHNITT = "SMA50"
    const val VOLUMEN = "VOL2"
    const val EXDIV = "EXDIV"
    const val INSIDER = "INSIDER"
    // Since 0.77 (bell per security): insider sale, 52-week high or low, important news, analyst rating,
    // quarterly results, 8-K warning signs.
    const val INSIDER_VK = "INSIDERV"
    const val WOCHEN52 = "W52"
    const val NEWS = "NEWS"
    const val ANALYST = "ANALYST"
    const val QUARTAL = "QUARTAL"
    const val ACHTK = "ACHTK"
    // Since 0.88: unusual daily movement (SigmaAlarm)
    const val SIGMA = "SIGMA"
    val ALLE = listOf(SCHNITT, VOLUMEN, EXDIV, INSIDER, INSIDER_VK, WOCHEN52, NEWS, ANALYST, QUARTAL, ACHTK, SIGMA)

    // Notifications whose text comes from the source (headline, house and rating): it is in the subtitle of the booking.
    // Separator between time and title in the memory of the notifications
    private val TRENNER = 9.toChar()
    val TEXT_TAGS = setOf("ALERT_NEWS", "ALERT_ANALYST_UP", "ALERT_ANALYST_DOWN", RegelGlocke.TAG_KAUF, RegelGlocke.TAG_VERKAUF)

    // Days for the average of the closing prices; the normal volume takes the ten days from RelativesVolumen
    const val SCHNITT_TAGE = 50
    const val VOLUMEN_FAKTOR = 2.0

    fun istArt(a: PriceAlert): Boolean = a.art.isNotEmpty()

    // Average of the last n closing prices; null if there are fewer.
    fun schnitt(schluesse: List<Double>, n: Int = SCHNITT_TAGE): Double? =
        if (schluesse.size < n) null else schluesse.takeLast(n).average()

    // Normal daily volume: average of the last ten completed days with trading volume.
    fun normalVolumen(kerzen: List<Candle>): Double? = RelativesVolumen.schnitt(kerzen.map { it.volume })

    // Last day to buy before the ex-date: the trading day before it, without weekend and exchange holidays of the country.
    fun letzterKauftag(exTag: Long, land: String): Long {
        var d = LocalDate.ofEpochDay(exTag - 1)
        while (d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY || Boersenzeiten.feiertag(land, d)) d = d.minusDays(1)
        return d.toEpochDay()
    }

    // Reminder for dates (earnings reports, ex-date): time on the day of the reminder, local time.
    const val ERINNERUNG_STUNDE = 9

    // Point in time (ms) from which the reminder for a date (day since 1970) with lead time in days triggers.
    // minute: time in minutes since midnight (setting of the reminders, default 9:00)
    fun erinnerungsZeit(
        termin: Long, vorlaufTage: Int, zone: java.time.ZoneId = java.time.ZoneId.systemDefault(), minute: Int = ERINNERUNG_STUNDE * 60,
    ): Long =
        LocalDate.ofEpochDay(termin - vorlaufTage.coerceAtLeast(0)).atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli()

    // Whether the reminder for the date is to be triggered now: the date is not behind us and the reminder time has come.
    // Without a point in time (jetzt < 0) only the day counts. Whoever sets the reminder only after the reminder time gets it immediately.
    fun erinnerungFaellig(
        termin: Long, vorlaufTage: Int, heute: Long, jetzt: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
        minute: Int = ERINNERUNG_STUNDE * 60,
    ): Boolean {
        if (jetzt < 0) return heute >= termin - vorlaufTage.coerceAtLeast(0) && heute <= termin
        val lokal = java.time.Instant.ofEpochMilli(jetzt).atZone(zone).toLocalDate().toEpochDay()
        return lokal <= termin && jetzt >= erinnerungsZeit(termin, vorlaufTage, zone, minute)
    }

    // Exchange country for the holidays from the suffix of the symbol; without suffix USA, unknown empty.
    fun land(symbol: String): String {
        if ('.' !in symbol) return "US"
        return when (symbol.substringAfterLast('.').uppercase()) {
            "DE", "F", "SG", "BE", "DU", "MU", "HM", "HA" -> "DE"
            "L", "IL" -> "GB"
            "PA" -> "FR"
            "AS" -> "NL"
            "BR" -> "BE"
            "LS" -> "PT"
            "T" -> "JP"
            else -> ""
        }
    }

    // Data with which an alert is checked. If something is missing, the kind does not report.
    data class Daten(
        val kurs: Double,
        val volumen: Double,
        val schnitt50: Double?,
        val normalVolumen: Double?,
        val exTag: Long?,
        val insider: List<SecInsider.Geschaeft>,
        val heute: Long,
        val land: String,
        // The price is from today's trading day.
        val aktuell: Boolean,
        // 52-week range and range of the day (all in the same currency as the price); 0 = unknown.
        val hoch52: Double = 0.0,
        val tief52: Double = 0.0,
        val tagesHoch: Double = 0.0,
        val tagesTief: Double = 0.0,
        // Day of the next quarterly results (days since 1970).
        val quartalTag: Long? = null,
        // Ratings of the analysts; null = not fetched.
        val analyst: List<app.tryfolio.engine.Analystenbilanz.Urteil>? = null,
        // Keys (filing and identifier) of the counting 8-K warning signs; null = not fetched.
        val achtK: List<String>? = null,
        // Important headlines on this security, already reported or not.
        val news: List<NewsTreffer> = emptyList(),
        // State of a rule of the strategy test after the last close; null = not loaded.
        val regelLage: RegelGlocke.Lage? = null,
        // Hit of the SEC full-text search for a keyword alert (full-text alarm); null = not queried today.
        val volltext: List<app.tryfolio.market.Volltextwecker.Treffer>? = null,
        // Time of the check (ms); negative = not given, then only the day counts.
        val jetzt: Long = -1L,
        // Usual daily volatility (share) and change today (percent) for the kind SIGMA; null = not calculable.
        val streuung: Double? = null,
        val aenderungPct: Double = 0.0,
        // Time of the reminders in minutes since midnight
        val erinnerungMin: Int = ERINNERUNG_STUNDE * 60,
    )

    data class NewsTreffer(val zeit: Long, val titel: String)

    // neu: the alert after the check (state and day of the notification), gemeldet: whether a notification is due now,
    // extra: the value for the notification (average, factor, last day to buy as day since 1970, value in dollars).
    data class Ergebnis(val neu: PriceAlert, val gemeldet: Boolean, val extra: Double = 0.0, val tag: String = "", val text: String = "")

    fun pruefen(a: PriceAlert, d: Daten): Ergebnis {
        if (RegelGlocke.istArt(a.art)) return RegelGlocke.pruefen(a, d.regelLage, d.heute)
        if (app.tryfolio.market.Volltextwecker.istArt(a.art)) return app.tryfolio.market.Volltextwecker.pruefen(a, d.volltext, d.heute)
        when (a.art) {
            SCHNITT -> {
                val s = d.schnitt50
                if (s == null || d.kurs <= 0 || !d.aktuell) return Ergebnis(a, false)
                val seite = if (d.kurs >= s) 1 else -1
                if (a.zustand == 0) return Ergebnis(a.copy(zustand = seite), false)
                if (seite == a.zustand) return Ergebnis(a, false)
                val melden = a.gemeldetAm != d.heute
                return Ergebnis(
                    a.copy(zustand = seite, gemeldetAm = if (melden) d.heute else a.gemeldetAm), melden, s,
                    if (seite > 0) "ALERT_SMA_UP" else "ALERT_SMA_DOWN",
                )
            }
            VOLUMEN -> {
                val n = d.normalVolumen
                val r = n?.let { RelativesVolumen.wert(d.volumen, it) }
                if (r == null || !d.aktuell || r < VOLUMEN_FAKTOR || a.gemeldetAm == d.heute) return Ergebnis(a, false)
                return Ergebnis(a.copy(gemeldetAm = d.heute), true, d.volumen / n, "ALERT_VOLUME")
            }
            EXDIV -> {
                val ex = d.exTag ?: return Ergebnis(a, false)
                // The ex-date itself still reports (lead time 0); not after it
                if (ex < d.heute || a.merk == ex.toString()) return Ergebnis(a, false)
                val kauftag = letzterKauftag(ex, d.land)
                if (!erinnerungFaellig(ex, a.vorlaufTage, d.heute, d.jetzt, minute = d.erinnerungMin)) return Ergebnis(a, false)
                return Ergebnis(a.copy(merk = ex.toString()), true, kauftag.toDouble(), "ALERT_EXDIV")
            }
            INSIDER, INSIDER_VK -> {
                val kauf = a.art == INSIDER
                val seit = LocalDate.ofEpochDay(a.createdAt / 86_400_000L).toString()
                fun schluessel(g: SecInsider.Geschaeft) = g.f.ifEmpty { g.d } + "|" + g.a
                val neuer = d.insider.filter { it.kauf == kauf && it.k.equals(a.symbol, true) && it.f.ifEmpty { it.d } >= seit && schluessel(it) > a.merk }
                    .maxByOrNull { schluessel(it) } ?: return Ergebnis(a, false)
                return Ergebnis(a.copy(merk = schluessel(neuer)), true, neuer.wert, if (kauf) "ALERT_INSIDER" else "ALERT_INSIDER_SELL")
            }
            WOCHEN52 -> {
                if (d.kurs <= 0 || !d.aktuell) return Ergebnis(a, false)
                val hoch = d.hoch52 > 0 && maxOf(d.kurs, d.tagesHoch) >= d.hoch52 * (1 - 1e-6)
                val tief = d.tief52 > 0 && minOf(d.kurs, if (d.tagesTief > 0) d.tagesTief else d.kurs) <= d.tief52 * (1 + 1e-6)
                // One notification per direction and trading day
                val (marke, tag, wert) = when {
                    hoch -> Triple("H" + d.heute, "ALERT_HIGH52", d.hoch52)
                    tief -> Triple("T" + d.heute, "ALERT_LOW52", d.tief52)
                    else -> return Ergebnis(a, false)
                }
                if (a.merk == marke) return Ergebnis(a, false)
                return Ergebnis(a.copy(merk = marke), true, wert, tag)
            }
            NEWS -> {
                val letzte = a.merk.substringBefore(TRENNER).toLongOrNull() ?: 0L
                val vorherTitel = a.merk.substringAfter(TRENNER, "")
                val neuer = d.news.filter { it.zeit > maxOf(a.createdAt, letzte) }.maxByOrNull { it.zeit } ?: return Ergebnis(a, false)
                val merk = neuer.zeit.toString() + TRENNER + neuer.titel.replace(TRENNER, ' ').replace(10.toChar(), ' ')
                // The same story in different wording does not report again
                if (vorherTitel.isNotEmpty() && Wichtig.gleicheGeschichte(vorherTitel, neuer.titel)) return Ergebnis(a.copy(merk = merk), false)
                return Ergebnis(a.copy(merk = merk), true, 0.0, "ALERT_NEWS", neuer.titel)
            }
            ANALYST -> {
                val urteile = d.analyst ?: return Ergebnis(a, false)
                val letzte = a.merk.toLongOrNull() ?: 0L
                val neuer = urteile.filter { it.zeit > maxOf(a.createdAt, letzte) && Analystenbilanz.richtung(it) != null }.maxByOrNull { it.zeit }
                    ?: return Ergebnis(a.copy(gemeldetAm = d.heute), false)
                val hoch = Analystenbilanz.richtung(neuer)!! > 0
                return Ergebnis(a.copy(merk = neuer.zeit.toString(), gemeldetAm = d.heute), true, 0.0, if (hoch) "ALERT_ANALYST_UP" else "ALERT_ANALYST_DOWN", neuer.haus + "  " + neuer.nach)
            }
            QUARTAL -> {
                val tag = d.quartalTag ?: return Ergebnis(a, false)
                if (tag < d.heute || a.merk == tag.toString()) return Ergebnis(a, false)
                if (!erinnerungFaellig(tag, a.vorlaufTage, d.heute, d.jetzt, minute = d.erinnerungMin)) return Ergebnis(a, false)
                return Ergebnis(a.copy(merk = tag.toString()), true, tag.toDouble(), "ALERT_EARNINGS")
            }
            SIGMA -> {
                val streuung = d.streuung
                if (!d.aktuell || streuung == null || !SigmaAlarm.ausgeloest(d.aenderungPct, streuung, a.tagesProzent, a.sigma)) return Ergebnis(a, false)
                val jetzt = maxOf(d.jetzt, 0L)
                if (!SigmaAlarm.wiederholungFaellig(
                        a.abkuehlMin, a.letzteMeldung, a.gemeldetAm, d.heute, jetzt, a.merk.toDoubleOrNull(), d.aenderungPct, a.tagesProzent,
                    )
                ) return Ergebnis(a, false)
                return Ergebnis(
                    a.copy(gemeldetAm = d.heute, letzteMeldung = jetzt, merk = d.aenderungPct.toString()), true, d.aenderungPct, "ALERT_SIGMA",
                    String.format(java.util.Locale.ROOT, "%.1f", SigmaAlarm.vielfaches(d.aenderungPct, streuung)),
                )
            }
            ACHTK -> {
                val schluessel = d.achtK ?: return Ergebnis(a, false)
                val seit = LocalDate.ofEpochDay(a.createdAt / 86_400_000L).toString()
                val neue = schluessel.filter { it.substringBefore('|') >= seit && it > a.merk }
                val geprueft = a.copy(gemeldetAm = d.heute)
                if (neue.isEmpty()) return Ergebnis(geprueft, false)
                return Ergebnis(geprueft.copy(merk = neue.max()), true, neue.size.toDouble(), "ALERT_8K")
            }
        }
        return Ergebnis(a, false)
    }
}
