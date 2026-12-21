package app.tryfolio.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

// Futures bar (0.88): futures contracts on S&P 500, Nasdaq 100, Russell 2000 and Dow. They trade almost around the clock
// and show before the US market opens where the market is heading. The bar stands out while the
// US exchange is not yet open but pre-market is running (trading day, 4:00 to 9:30 New York time). Pure
// calculation without network: the market status of the futures themselves is no use for this, it is almost always REGULAR.
object FuturesLeiste {
    class Wert(val symbol: String, val kurz: String)

    val WERTE: List<Wert> = listOf(
        Wert("ES=F", "S&P 500"),
        Wert("NQ=F", "Nasdaq 100"),
        Wert("RTY=F", "Russell 2000"),
        Wert("YM=F", "Dow"),
        // [0812] crude oil (WTI) and gold as further contracts
        Wert("CL=F", "WTI"),
        Wert("GC=F", "Gold"),
    )

    val SYMBOLE: List<String> get() = WERTE.map { it.symbol }

    private val NEW_YORK = ZoneId.of("America/New_York")
    val VORBOERSE_AB: LocalTime = LocalTime.of(4, 0)
    val OEFFNUNG: LocalTime = LocalTime.of(9, 30)

    // pre-market of US stocks: trading day (Monday to Friday, no exchange holiday), from 4:00 until before 9:30 New York time
    fun isPreMarket(jetzt: Instant): Boolean {
        val z = jetzt.atZone(NEW_YORK)
        val tag = z.toLocalDate()
        if (tag.dayOfWeek == DayOfWeek.SATURDAY || tag.dayOfWeek == DayOfWeek.SUNDAY || Boersenzeiten.isUsHoliday(tag)) return false
        val zeit = z.toLocalTime()
        return !zeit.isBefore(VORBOERSE_AB) && zeit.isBefore(OEFFNUNG)
    }

    fun isPreMarket(jetztMs: Long): Boolean = isPreMarket(Instant.ofEpochMilli(jetztMs))
}
