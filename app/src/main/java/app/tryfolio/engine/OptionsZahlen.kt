package app.tryfolio.engine

// Calls and puts of an underlying from the daily report of a derivatives exchange [0.76]: volume of the day and open interest.
// Volume is shown; if it is too small, open interest as a substitute (then labeled as such).
data class OptionsZahlen(val callUmsatz: Long, val putUmsatz: Long, val callOffen: Long, val putOffen: Long) {

    // Chosen numbers as (calls, puts) and whether they are open interest; null if both are too small.
    fun choiceOf(mindestUmsatz: Long = MINDEST_UMSATZ, mindestOffen: Long = MINDEST_OFFEN): Pair<Pair<Long, Long>, Boolean>? = when {
        callUmsatz + putUmsatz >= mindestUmsatz -> (callUmsatz to putUmsatz) to false
        callOffen + putOffen >= mindestOffen -> (callOffen to putOffen) to true
        else -> null
    }

    companion object {
        const val MINDEST_UMSATZ = 10L
        const val MINDEST_OFFEN = 100L
    }
}
