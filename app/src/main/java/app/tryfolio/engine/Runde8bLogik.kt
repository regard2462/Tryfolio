package app.tryfolio.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

// Pure calculation of the corrections from round 8b (widgets, security page). Without network and without UI, so that the test can
// check them.
object Runde8bLogik {

    // Index level in points: the app keeps prices in euros, but an index is not an amount of money. wert is a quantity in euros
    // (the level or a change), preisEuro the level in euros, nativ the level in the index's home currency; the
    // quotient brings the value back to the points that the exchange reports (932).
    fun indexPoints(wert: Double, preisEuro: Double, nativ: Double): Double =
        if (nativ > 0 && preisEuro > 0 && nativ.isFinite() && preisEuro.isFinite()) wert * nativ / preisEuro else wert

    // Every item appears only once (938): same keys regardless of upper/lower case and spaces.
    fun <T> makeUnique(liste: List<T>, schluessel: (T) -> String): List<T> =
        liste.distinctBy { schluessel(it).trim().lowercase().replace(Regex("\\s+"), " ") }

    // Traffic light row and rows of a card show as many points as rows (933, 934): if only gezeigt of the alle rows
    // fit on the widget, the row is shortened to the shown ones.
    fun lightsForRows(g: app.tryfolio.data.WidgetGrafik, alle: Int, gezeigt: Int): app.tryfolio.data.WidgetGrafik =
        if (g.art == app.tryfolio.data.WidgetGrafik.AMPELN && g.ton.size == alle && gezeigt in 1 until alle) g.copy(ton = g.ton.take(gezeigt)) else g

    // Position of a time t on a time axis from von to bis that measures breite pixels (961). Outside it stays at the edge.
    fun timeToX(t: Long, von: Long, bis: Long, breite: Float): Float =
        if (bis <= von) 0f else ((t - von).toFloat() / (bis - von).toFloat()).coerceIn(0f, 1f) * breite

    // Do the two times lie on different calendar days of the zone?
    fun isDifferentDay(von: Long, bis: Long, zone: ZoneId): Boolean =
        Instant.ofEpochMilli(von).atZone(zone).toLocalDate() != Instant.ofEpochMilli(bis).atZone(zone).toLocalDate()

    // Calendar days between two times in the zone, never below 0: yesterday 17:15 is 1 day ago today, not 0 (962).
    fun calendarDaysUntil(von: Long, bis: Long, zone: ZoneId): Long =
        (Instant.ofEpochMilli(bis).atZone(zone).toLocalDate().toEpochDay() - Instant.ofEpochMilli(von).atZone(zone).toLocalDate().toEpochDay()).coerceAtLeast(0)

    // Investment thesis after cancelling a buy order (965): if the security was never bought and no other buy order is waiting, the thesis
    // that was created with the order is dropped, along with the reason for buying in the note. acc is the state after the cancellation, o the cancelled order.
    fun thesisAfterCancel(acc: app.tryfolio.data.Account, o: app.tryfolio.data.Order): app.tryfolio.data.Account {
        if (o.side != app.tryfolio.data.Side.BUY || o.derivative != null) return acc
        val sym = o.symbol
        val t = acc.thesen[sym] ?: return acc
        // The thesis was created with the order (not before)
        if (t.seit < o.createdAt - 60_000L) return acc
        if (acc.positions.any { it.symbol == sym && it.qty > 0 }) return acc
        if (acc.orders.any { it.id != o.id && it.symbol == sym && it.side == app.tryfolio.data.Side.BUY && it.status == app.tryfolio.data.OrderStatus.OPEN }) return acc
        var a = acc.copy(thesen = acc.thesen - sym)
        val g = t.grund.trim()
        if (g.isNotEmpty()) {
            val neu = a.notizen[sym].orEmpty().replace(g, "").trim()
            a = a.copy(notizen = if (neu.isEmpty()) a.notizen - sym else a.notizen + (sym to neu))
        }
        return a.copy(theseZaehler = a.theseZaehler.copy(mitThese = (a.theseZaehler.mitThese - 1).coerceAtLeast(0)))
    }

    // Place a daily series (day number to value) on the chart points, but only on days with their own value; unlike for the indicator
    // lines the last value is not carried forward into the gaps (969). faktor adjusts the currency.
    fun alignToChartDays(zeiten: List<Long>, tage: java.util.TreeMap<Long, Double>, faktor: Double = 1.0): List<Double?> =
        zeiten.map { t -> tage[Math.floorDiv(t, 86_400_000L)]?.times(faktor) }

    // Does the series with income (total return) contain more than the pure price? Then the value today does not stand for shares times price (971).
    fun hasDividendEffect(kurs: Double?, gesamt: Double?): Boolean =
        kurs != null && gesamt != null && kurs > 0 && gesamt > 0 && kotlin.math.abs(gesamt / kurs - 1) > 0.001

    // Free cash flow never above operating (974): otherwise 0.0, the app then does not show it. If the operating one is missing, the free one stays.
    fun unleveredCashFlow(operativ: Double, frei: Double): Double =
        if (operativ > 0 && frei > operativ * 1.0001) 0.0 else frei

    // Steady grower despite earnings growth from 20 % (978): revenue grows under 10 %, hence not fast. Returns earnings and
    // revenue growth so that the line names the reason instead of only the high earnings growth.
    fun lynchRevenueBrake(e: LynchTyp.Ergebnis): Pair<Double, Double>? {
        val g = e.wachstum ?: return null
        val u = e.umsatzwachstum ?: return null
        return if (e.typ == LynchTyp.Typ.STETIG && e.grund == LynchTyp.Grund.GEWINNWACHSTUM && g >= LynchTyp.SCHNELL_AB && u < LynchTyp.UMSATZ_MIN) g to u else null
    }

    // Name in capitals ("TAN LIP BU") as name with initial capitals ("Tan Lip Bu"); names with lowercase letters and
    // single words stay as they are (985). The order of the name parts does not change.
    fun personName(name: String): String {
        val t = name.trim()
        if (!t.contains(' ') || t.none { it.isLetter() } || t.any { it.isLowerCase() }) return name
        val sb = StringBuilder(t.length)
        var anfang = true
        for (c in t) {
            sb.append(if (anfang && c.isLetter()) c.uppercaseChar() else c.lowercaseChar())
            anfang = !c.isLetter()
        }
        return sb.toString()
    }

    // Trading status of a security's home exchange (960): whoever keeps their portfolio by the hours of one country sees, for a
    // security of another exchange, that exchange's hours, not those of the portfolio country. null if the portfolio country's hours apply.
    class Heimat(val name: String, val offen: Boolean, val heute: Boolean, val wochentag: DayOfWeek, val uhr: LocalTime, val zone: ZoneId, val wechsel: java.time.ZonedDateTime? = null) {
        // Start of the next session (or end of the current one) in the device's time: day, weekday and clock according to the user's clock
        fun inDeviceZone(jetzt: Instant, geraet: ZoneId): Heimat = wechsel?.withZoneSameInstant(geraet)?.let { g ->
            Heimat(name, offen, g.toLocalDate() == jetzt.atZone(geraet).toLocalDate(), g.dayOfWeek, g.toLocalTime(), geraet, wechsel)
        } ?: this
    }

    // Indices have no suffix: their home exchange by ticker (the DAX opens in Frankfurt, not in New York)
    private val INDEX_LAND = mapOf(
        "^GDAXI" to "DE", "^MDAXI" to "DE", "^SDAXI" to "DE", "^TECDAX" to "DE", "^STOXX50E" to "DE", "^STOXX" to "DE",
        "^FTSE" to "GB", "^FCHI" to "FR", "^AEX" to "NL", "^BFX" to "BE", "^IBEX" to "ES", "^SSMI" to "CH", "^ATX" to "AT",
        "^N225" to "JP", "^HSI" to "HK", "^KS11" to "KR", "^AXJO" to "AU",
    )

    // Portfolio with the home country's hours (LS Exchange, 7:30 to 23:00): for a security of an exchange other than the US venues the line shows
    // the security's main exchange (SAP: Xetra, Toyota: Tokyo), not the hours of the app's trading venue. US securities keep the portfolio's hours.
    fun homeStatusLs(symbol: String, jetzt: Instant): Heimat? {
        val land = Taetigkeit.exchangeOf(symbol) ?: INDEX_LAND[symbol.uppercase()] ?: return null
        if (land == "US") return null
        return homeMarketStatus(symbol, "LS", jetzt)
    }

    fun homeMarketStatus(symbol: String, depotLand: String?, jetzt: Instant): Heimat? {
        if (depotLand == null) return null
        val land = Taetigkeit.exchangeOf(symbol) ?: INDEX_LAND[symbol.uppercase()] ?: return null
        if (land == depotLand) return null
        val b = Boersenzeiten.NACH_LAND[land] ?: return null
        val st = Boersenzeiten.status(land, jetzt) ?: return null
        val heute = jetzt.atZone(b.zone).toLocalDate()
        return Heimat(b.name, st.offen, st.wechsel.toLocalDate() == heute, st.wechsel.dayOfWeek, st.wechsel.toLocalTime(), b.zone, st.wechsel)
    }
}
