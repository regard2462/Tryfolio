package app.tryfolio.engine

// Quiet time of alerts: notifications during quiet time (except from securities with „zeitkritisch“, time-critical) arrive silently (quiet time channel).
// AlarmEinstellung.aufgeschoben remembers the IDs of their bookings; after the end of quiet time a combined notification summarizes them.
object RuheBuendel {
    // The combined notification shows this many lines, the rest is given as a number
    const val MAX_ZEILEN = 8

    // Whether a notification now arrives silently and is noted for the combined notification
    fun isMuted(e: AlarmEinstellung, minute: Int, zeitkritisch: Boolean): Boolean = !zeitkritisch && e.isInQuietHours(minute)

    // Whether the combined notification is due now: something is waiting and quiet time is over (also if it was switched off)
    fun dueOnes(e: AlarmEinstellung, minute: Int): Boolean = e.aufgeschoben.isNotEmpty() && !e.isInQuietHours(minute)

    // One line per notification: name and first line of the text; if the name is already in the text, only the text
    fun zeile(name: String, text: String): String {
        val erste = text.lineSequence().map { it.trim().removePrefix("•").trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        return when {
            erste.isEmpty() -> name
            name.isBlank() || erste.contains(name, ignoreCase = true) -> erste
            else -> "$name: $erste"
        }
    }

    // Text of the combined notification: the first lines, if more the number of the others (mehr gives „und {n} weitere“)
    fun text(zeilen: List<String>, mehr: (Int) -> String): String {
        if (zeilen.size <= MAX_ZEILEN) return zeilen.joinToString("\n")
        return (zeilen.take(MAX_ZEILEN - 1) + mehr(zeilen.size - (MAX_ZEILEN - 1))).joinToString("\n")
    }
}
