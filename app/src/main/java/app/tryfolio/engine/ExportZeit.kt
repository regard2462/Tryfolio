package app.tryfolio.engine

import java.time.Instant
import java.time.ZoneId

// [0.83] time statements of the export: all timestamps of a page are in one zone, that of the trading venue whose price the page shows
// (crypto: UTC). The data date of the report also gives the UTC time if the zone is a different one.
object ExportZeit {
    private fun hm(h: Int, m: Int) = h.toString().padStart(2, '0') + ":" + m.toString().padStart(2, '0')

    // "23.11.2026 02:40 (UTC-5)"
    fun clockText(ms: Long, zone: ZoneId, de: Boolean): String {
        val z = Instant.ofEpochMilli(ms).atZone(zone)
        return ExportFormat.dayOf(z.toLocalDate().toEpochDay(), de) + " " + hm(z.hour, z.minute) + " (" + ExportHilfen.zone(z.offset.totalSeconds) + ")"
    }

    // "23.11.2026 02:56 (UTC-5), 07:56 UTC"; if the UTC time is on another day, its date precedes it; in UTC only the first statement
    fun stateOf(ms: Long, zone: ZoneId, de: Boolean): String {
        val z = Instant.ofEpochMilli(ms).atZone(zone)
        val basis = clockText(ms, zone, de)
        if (z.offset.totalSeconds == 0) return basis
        val u = Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC)
        val datum = if (u.toLocalDate() != z.toLocalDate()) ExportFormat.dayOf(u.toLocalDate().toEpochDay(), de) + " " else ""
        return "$basis, $datum${hm(u.hour, u.minute)} UTC"
    }
}
