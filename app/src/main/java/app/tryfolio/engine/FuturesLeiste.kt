package app.tryfolio.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

// Futures-Leiste (0.88): Terminkontrakte auf S&P 500, Nasdaq 100, Russell 2000 und Dow. Sie handeln fast rund um die Uhr
// und zeigen vor der Eroeffnung der US-Boerse, wohin der Markt laeuft. Die Leiste hebt sich hervor, solange die
// US-Boerse noch nicht offen ist, aber die Vorboerse laeuft (Handelstag, 4:00 bis 9:30 Uhr New Yorker Zeit). Reine
// Rechnung ohne Netz: der Marktstatus der Futures selbst taugt dafuer nicht, er steht fast immer auf REGULAR.
object FuturesLeiste {
    class Wert(val symbol: String, val kurz: String)

    val WERTE: List<Wert> = listOf(
        Wert("ES=F", "S&P 500"),
        Wert("NQ=F", "Nasdaq 100"),
        Wert("RTY=F", "Russell 2000"),
        Wert("YM=F", "Dow"),
        // [0812] Rohoel (WTI) und Gold als weitere Kontrakte
        Wert("CL=F", "WTI"),
        Wert("GC=F", "Gold"),
    )

    val SYMBOLE: List<String> get() = WERTE.map { it.symbol }

    private val NEW_YORK = ZoneId.of("America/New_York")
    val VORBOERSE_AB: LocalTime = LocalTime.of(4, 0)
    val OEFFNUNG: LocalTime = LocalTime.of(9, 30)

    // Vorboerse der US-Aktien: Handelstag (Montag bis Freitag, kein Boersenfeiertag), ab 4:00 bis vor 9:30 New Yorker Zeit
    fun vorboerse(jetzt: Instant): Boolean {
        val z = jetzt.atZone(NEW_YORK)
        val tag = z.toLocalDate()
        if (tag.dayOfWeek == DayOfWeek.SATURDAY || tag.dayOfWeek == DayOfWeek.SUNDAY || Boersenzeiten.feiertagUs(tag)) return false
        val zeit = z.toLocalTime()
        return !zeit.isBefore(VORBOERSE_AB) && zeit.isBefore(OEFFNUNG)
    }

    fun vorboerse(jetztMs: Long): Boolean = vorboerse(Instant.ofEpochMilli(jetztMs))
}
