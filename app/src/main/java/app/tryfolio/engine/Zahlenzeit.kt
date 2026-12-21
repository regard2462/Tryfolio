package app.tryfolio.engine

import app.tryfolio.market.Quartalszahlen

// Time of day of a quarterly results date (5.97): from the position relative to the main session at the home venue a point in time
// or time window results, plus the time of day in the user's local time.
object Zahlenzeit {

    enum class Art { GENAU, VOR, HANDEL, NACH, OFFEN }

    // von, bis: points in time in ms since 1970 (UTC); null = unknown
    data class Uhrzeit(val art: Art, val von: Long? = null, val bis: Long? = null)

    // Time of day of a date: an exact point in time beats everything, OFFEN stays without a time, without a venue only the type.
    // Open and close apply at the home venue on exactly this day, daylight saving time is thus taken into account.
    fun calculate(tag: java.time.LocalDate, zeit: Quartalszahlen.Zeit, genau: Long?, platz: Quartalszahlen.Platz?): Uhrzeit {
        if (genau != null) return Uhrzeit(Art.GENAU, von = genau)
        if (zeit == Quartalszahlen.Zeit.OFFEN) return Uhrzeit(Art.OFFEN)
        if (platz == null) {
            val art = when (zeit) {
                Quartalszahlen.Zeit.VOR -> Art.VOR
                Quartalszahlen.Zeit.HANDEL -> Art.HANDEL
                Quartalszahlen.Zeit.NACH -> Art.NACH
                Quartalszahlen.Zeit.OFFEN -> Art.OFFEN
            }
            return Uhrzeit(art)
        }
        val beginn = java.time.ZonedDateTime.of(tag, platz.oeffnet, platz.zone).toInstant().toEpochMilli()
        val schluss = java.time.ZonedDateTime.of(tag, platz.schliesst, platz.zone).toInstant().toEpochMilli()
        return when (zeit) {
            Quartalszahlen.Zeit.VOR -> Uhrzeit(Art.VOR, bis = beginn)
            Quartalszahlen.Zeit.HANDEL -> Uhrzeit(Art.HANDEL, von = beginn, bis = schluss)
            Quartalszahlen.Zeit.NACH -> Uhrzeit(Art.NACH, von = schluss)
            Quartalszahlen.Zeit.OFFEN -> Uhrzeit(Art.OFFEN)
        }
    }

    // Local time at the user's location: hour, minute and day offset from tag (-1 previous day, 0 same day, +1 following day)
    data class Ort(val stunde: Int, val minute: Int, val tagVersatz: Int)

    fun placeOffset(ms: Long, tag: java.time.LocalDate, zone: java.time.ZoneId): Ort {
        val z = java.time.Instant.ofEpochMilli(ms).atZone(zone)
        return Ort(z.hour, z.minute, (z.toLocalDate().toEpochDay() - tag.toEpochDay()).toInt())
    }

    // "HH:mm" two-digit
    fun hhmm(o: Ort): String = o.stunde.toString().padStart(2, '0') + ":" + o.minute.toString().padStart(2, '0')

    // Common time of day of all entries if they are equal; otherwise null
    fun sharedPart(liste: List<Uhrzeit>): Uhrzeit? = liste.firstOrNull()?.takeIf { e -> liste.all { it == e } }

    // Is there a known time of day or a time window (that is, not „Uhrzeit noch nicht bekannt“)?
    fun knownFor(u: Uhrzeit): Boolean = u.art != Art.OFFEN && (u.art != Art.GENAU || u.von != null)

    // For quarters already reported, show no line „Uhrzeit noch nicht bekannt“.
    fun showsTimeRow(gemeldetSchon: Boolean, u: Uhrzeit): Boolean = !gemeldetSchon || knownFor(u)
}
