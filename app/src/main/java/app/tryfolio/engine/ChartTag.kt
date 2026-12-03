package app.tryfolio.engine

import app.tryfolio.data.Series
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

// [0.83] Tageschart (1T): ein gespeicherter oder frisch abgerufener Tag darf nicht als neuester Stand stehen, wenn ein neuerer
// Handelstag schon begonnen haben kann (Montag Vormittag mit dem Freitag von gestern Nacht).
object ChartTag {
    // Handelszeit der Deutschen Plaetze beginnt vor dem Fenster von New York: etwas Vorlauf, damit der neue Tag nicht zu spaet gilt
    private const val VORLAUF_MS = 2 * 3_600_000L
    private const val RUND_UM_DIE_UHR_MS = 23 * 3_600_000L

    // Kann nach dem Tag dieser Reihe schon ein neuer Handelstag begonnen haben? Ohne Handelsfenster der Reihe gilt der Tag der letzten
    // Kerze. Am Wochenende beginnt bei Werten mit Handelspausen kein neuer Tag (Freitag bleibt der Stand), Werte rund um die Uhr
    // (Krypto) beginnen jeden Tag neu. Feiertage sind nicht bekannt: dort gilt der Tag als moeglich, der Abruf bringt dann dieselben Kurse.
    fun neuerTagMoeglich(serie: Series, jetzt: Long, zone: ZoneId): Boolean {
        val kerzen = serie.candles
        if (kerzen.isEmpty()) return false
        val hatFenster = serie.dayStart > 0L && serie.dayEnd > serie.dayStart
        val start = if (hatFenster) serie.dayStart else kerzen.first().t
        val ende = if (hatFenster) serie.dayEnd else kerzen.last().t
        if (jetzt <= ende) return false
        val rundUmDieUhr = hatFenster && ende - start >= RUND_UM_DIE_UHR_MS
        var tag = Instant.ofEpochMilli(start).atZone(zone).toLocalDate().plusDays(1)
        if (!rundUmDieUhr) while (tag.dayOfWeek == DayOfWeek.SATURDAY || tag.dayOfWeek == DayOfWeek.SUNDAY) tag = tag.plusDays(1)
        val naechsterStart = Instant.ofEpochMilli(start).atZone(zone).toLocalTime().atDate(tag).atZone(zone).toInstant().toEpochMilli()
        return jetzt >= naechsterStart - VORLAUF_MS
    }

    // Laeuft das Handelsfenster der Reihe gerade (Vorboerse bis Nachboerse)? Dann laedt der Chart weiter nach.
    fun fensterLaeuft(serie: Series, jetzt: Long): Boolean =
        serie.dayStart > 0L && serie.dayEnd > serie.dayStart && jetzt in serie.dayStart..serie.dayEnd
}
