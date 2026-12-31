package app.tryfolio.engine

import app.tryfolio.data.AssetType
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

// Trading hours, Monday to Friday. In Germany (Berlin time): stocks and ETFs 7:30 to 23:00 via LS Exchange,
// leveraged products 8:00 to 22:00, cryptocurrencies around the clock. Otherwise, depending on the setting, the main session of the home exchange
// of another country in its local time, own times or around the clock on all days.
object MarketHours {

    data class Window(val open: LocalTime, val close: LocalTime, val label: String)

    // Trading hours of a country or a setting; aktien null = around the clock.
    data class Zeiten(
        val zone: ZoneId,
        val aktien: Window?,
        val derivate: Window?,
        // Window of the portfolio curve.
        val depot: Window,
        // Also open on Saturday and Sunday.
        val wochenende: Boolean = false,
        // Exchange holidays in local time (since 5.94 for LS Exchange and the US exchanges).
        val feiertag: (java.time.LocalDate) -> Boolean = { false },
        // Early close on a shortened trading day in local time, else null (since 0.78 for the US exchanges).
        val schluss: (java.time.LocalDate) -> LocalTime? = { null },
        // Country (alpha-2) of the times if they are the main session of that country; null for Germany (LS Exchange), own times
        // and around the clock (round 8b: stocks of other exchanges then show their own times).
        val land: String? = null,
    )

    private fun windowOf(von: LocalTime, bis: LocalTime) = Window(von, bis, "${von.hour}:${"%02d".format(von.minute)} bis ${bis.hour}:${"%02d".format(bis.minute)}")

    val DEUTSCHLAND = Zeiten(
        ZoneId.of("Europe/Berlin"),
        windowOf(LocalTime.of(7, 30), LocalTime.of(23, 0)),
        windowOf(LocalTime.of(8, 0), LocalTime.of(22, 0)),
        // Window of the portfolio curve: weekdays 8 to 22 o'clock. The pre- and after-market trading of the US venues
        // (10 to 15:30 and 22 to 2 o'clock) and the weekends of the cryptocurrencies are left out; the curve starts
        // every day at 8 o'clock with the German quotes.
        windowOf(LocalTime.of(8, 0), LocalTime.of(22, 0)),
        feiertag = ::isLsHoliday,
    )

    // No trading at LS Exchange: New Year, Good Friday, Easter Monday, 1 May, 24 to 26 and 31 December
    // (ls-x.de, trading hours). The shortened trading on the last trading day of the year is not modelled.
    fun isLsHoliday(d: java.time.LocalDate): Boolean {
        val ostern = WeitereQuellen.easterSunday(d.year)
        return (d.monthValue == 1 && d.dayOfMonth == 1) || d == ostern.minusDays(2) || d == ostern.plusDays(1) ||
            (d.monthValue == 5 && d.dayOfMonth == 1) || (d.monthValue == 12 && d.dayOfMonth in setOf(24, 25, 26, 31))
    }

    @Volatile var zeiten: Zeiten = DEUTSCHLAND

    // Types of trading hours in the settings.
    const val LAND = "land"
    const val EIGENE = "eigene"
    const val IMMER = "immer"

    // Set the trading hours for land: modus LAND (times of the home exchange), EIGENE (weekdays vonMin to
    // bisMin minutes after midnight local time) or IMMER (around the clock, also on weekends).
    fun einstellen(land: String, modus: String, vonMin: Int, bisMin: Int) {
        zeiten = tradingTimesFor(land, modus, vonMin, bisMin)
    }

    fun tradingTimesFor(land: String, modus: String, vonMin: Int, bisMin: Int): Zeiten {
        val l = Regionen.countryOf(land)
        val zone = l.zoneId
        return when (modus) {
            IMMER -> Zeiten(zone, null, null, windowOf(LocalTime.MIN, LocalTime.MAX).copy(label = "0:00 bis 24:00"), wochenende = true)
            EIGENE -> {
                val von = LocalTime.of((vonMin / 60).coerceIn(0, 23), (vonMin % 60).coerceIn(0, 59))
                val bis = if (bisMin >= 24 * 60) LocalTime.MAX else LocalTime.of((bisMin / 60).coerceIn(0, 23), (bisMin % 60).coerceIn(0, 59))
                val w = if (bis.isAfter(von)) windowOf(von, bis) else windowOf(von, LocalTime.MAX)
                Zeiten(zone, w, w, w)
            }
            else -> if (l.code == Regionen.DE.code) DEUTSCHLAND
            else Regionen.sessionOf(l).let { (von, bis) -> windowOf(von, bis) }.let { w ->
                if (l.code == "US") Zeiten(zone, w, w, w, feiertag = WeitereQuellen::usHoliday, schluss = { if (Boersenzeiten.isUsHalfDay(it)) Boersenzeiten.US_KURZ_SCHLUSS else null }, land = l.code)
                else Zeiten(zone, w, w, w, land = l.code)
            }
        }
    }

    val zone: ZoneId get() = zeiten.zone

    // Stocks and ETFs; around the clock a window over the whole day.
    val STOCKS: Window get() = zeiten.aktien ?: zeiten.depot
    val DERIVATIVES: Window get() = zeiten.derivate ?: zeiten.depot
    val XETRA = Window(LocalTime.of(9, 0), LocalTime.of(17, 30), "9:00 bis 17:30")

    val DEPOT: Window get() = zeiten.depot

    fun isInPortfolioWindow(ts: Long): Boolean = isOpen(DEPOT, ts)

    // Start and end of the portfolio window on the calendar day (local time) into which ts falls.
    fun portfolioWindow(ts: Long): Pair<Long, Long> {
        val tag = java.time.Instant.ofEpochMilli(ts).atZone(zone).toLocalDate()
        return tag.atTime(DEPOT.open).atZone(zone).toInstant().toEpochMilli() to tag.atTime(closingTimeOn(DEPOT, tag)).atZone(zone).toInstant().toEpochMilli()
    }

    // Close of the window on this day: on a shortened trading day the early one, otherwise the usual one.
    fun closingTimeOn(w: Window, tag: java.time.LocalDate): LocalTime =
        zeiten.schluss(tag)?.takeIf { it.isBefore(w.close) && it.isAfter(w.open) } ?: w.close

    fun windowFor(type: AssetType?, derivative: Boolean): Window? = when {
        derivative -> zeiten.derivate
        type == AssetType.CRYPTO || type == AssetType.BOND -> null
        else -> zeiten.aktien
    }

    fun isOpen(type: AssetType?, derivative: Boolean, now: Long = System.currentTimeMillis()): Boolean {
        // Currencies trade from Sunday evening to Friday evening (0.80)
        if (!derivative && type == AssetType.CURRENCY) return Devisen.openOnes(now)
        val w = windowFor(type, derivative) ?: return true
        return isOpen(w, now)
    }

    fun isOpen(w: Window, now: Long): Boolean {
        val t = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone)
        if (!zeiten.wochenende && (t.dayOfWeek == DayOfWeek.SATURDAY || t.dayOfWeek == DayOfWeek.SUNDAY)) return false
        if (zeiten.feiertag(t.toLocalDate())) return false
        val lt = t.toLocalTime()
        return !lt.isBefore(w.open) && lt.isBefore(closingTimeOn(w, t.toLocalDate()))
    }

    fun nextOpen(w: Window, now: Long): Long {
        var t = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone)
        repeat(12) {
            val candidate = t.with(w.open)
            val weekday = (zeiten.wochenende || (t.dayOfWeek != DayOfWeek.SATURDAY && t.dayOfWeek != DayOfWeek.SUNDAY)) && !zeiten.feiertag(t.toLocalDate())
            if (weekday && candidate.toInstant().toEpochMilli() > now) return candidate.toInstant().toEpochMilli()
            t = t.plusDays(1).with(w.open)
        }
        return now
    }

    // End of the current trading day for day orders.
    fun endOfTradingDay(w: Window, now: Long): Long {
        val t = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone)
        return t.with(closingTimeOn(w, t.toLocalDate())).toInstant().toEpochMilli()
    }

    // Close of the trading day on which a day order placed at ts applies: the current one, with the exchange closed
    // the next trading day (before the opening still today's).
    fun tradingDayClose(w: Window, ts: Long): Long =
        if (isOpen(w, ts)) endOfTradingDay(w, ts) else endOfTradingDay(w, nextOpen(w, ts))

    // Trading status for the UI; the label is generated there in the chosen language.
    data class Status(
        // null = around the clock.
        val window: Window?,
        val open: Boolean,
        // Next start of trading, if closed.
        val nextOpen: Long,
        // true if the next start of trading is still today.
        val opensToday: Boolean,
        val nextOpenWeekday: DayOfWeek?,
        // Early close today (shortened trading day), only set while the exchange is open.
        val kurzSchluss: LocalTime? = null,
    )

    fun status(type: AssetType?, derivative: Boolean, now: Long = System.currentTimeMillis()): Status {
        val w = windowFor(type, derivative) ?: return Status(null, true, 0L, false, null)
        if (isOpen(w, now)) {
            val tag = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone).toLocalDate()
            return Status(w, true, 0L, false, null, closingTimeOn(w, tag).takeIf { it != w.close })
        }
        val next = nextOpen(w, now)
        val nextZ = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(next), zone)
        val today = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone).toLocalDate()
        return Status(w, false, next, nextZ.toLocalDate() == today, nextZ.dayOfWeek)
    }

    // Start of the calendar day in the time zone of the trading hours.
    fun dayStart(ts: Long): Long =
        java.time.Instant.ofEpochMilli(ts).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
}
