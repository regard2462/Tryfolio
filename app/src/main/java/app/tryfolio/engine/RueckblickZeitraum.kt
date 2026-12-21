package app.tryfolio.engine

// Periods of the tool „Rueckblick und Vergleich“ (review and comparison): fixed lengths in days (0 = Max) or a custom period.
object RueckblickZeitraum {
    private const val TAG = Zeitraum.TAG

    // 1, 3, 6 months, 1, 3, 5, 10 years
    private val FEST = listOf(30, 91, 182, 365, 1096, 1826, 3650)

    // Offer matching the available history: only lengths shorter than the series, always followed by Max.
    fun offerOf(geschichteTage: Long): List<Int> = FEST.filter { it < geschichteTage - 5 } + 0

    // Start: custom start day (days since 1970) or now minus the length, never before the first price; 0 days = first price.
    // The fixed period starts at the beginning (UTC) of the day: exchanges that close before the current time of day (Tokyo) thus buy on the
    // same day as the others and not one trading day later.
    fun startOf(erster: Long, jetzt: Long, tage: Int, eigenVonTag: Long?): Long = when {
        eigenVonTag != null -> maxOf(erster, eigenVonTag * TAG)
        tage <= 0 -> erster
        else -> maxOf(erster, Math.floorDiv(jetzt - tage * TAG, TAG) * TAG)
    }

    // End: close of the chosen last day, at most now.
    fun endOf(jetzt: Long, eigenBisTag: Long?): Long = eigenBisTag?.let { minOf(jetzt, it * TAG + TAG - 1) } ?: jetzt
}
