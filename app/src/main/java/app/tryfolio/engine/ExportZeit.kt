package app.tryfolio.engine

import java.time.Instant
import java.time.ZoneId

// [0.83] Zeitangaben des Exports: alle Zeitstempel einer Seite stehen in einer Zone, der des Handelsplatzes, dessen Kurs die Seite zeigt
// (Kryptowerte: UTC). Der Stand des Berichts nennt zusaetzlich die UTC-Zeit, wenn die Zone eine andere ist.
object ExportZeit {
    private fun hm(h: Int, m: Int) = h.toString().padStart(2, '0') + ":" + m.toString().padStart(2, '0')

    // "23.11.2026 02:40 (UTC-5)"
    fun uhr(ms: Long, zone: ZoneId, de: Boolean): String {
        val z = Instant.ofEpochMilli(ms).atZone(zone)
        return ExportFormat.tag(z.toLocalDate().toEpochDay(), de) + " " + hm(z.hour, z.minute) + " (" + ExportHilfen.zone(z.offset.totalSeconds) + ")"
    }

    // "23.11.2026 02:56 (UTC-5), 07:56 UTC"; liegt die UTC-Zeit an einem anderen Tag, steht ihr Datum davor; in UTC nur die erste Angabe
    fun stand(ms: Long, zone: ZoneId, de: Boolean): String {
        val z = Instant.ofEpochMilli(ms).atZone(zone)
        val basis = uhr(ms, zone, de)
        if (z.offset.totalSeconds == 0) return basis
        val u = Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC)
        val datum = if (u.toLocalDate() != z.toLocalDate()) ExportFormat.tag(u.toLocalDate().toEpochDay(), de) + " " else ""
        return "$basis, $datum${hm(u.hour, u.minute)} UTC"
    }
}
