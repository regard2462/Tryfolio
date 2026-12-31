package app.tryfolio.engine

import app.tryfolio.data.WidgetDaten
import app.tryfolio.data.WidgetStimmung

// Pure logic of the widgets: default choice of the sentiment widget, rotation of the globe and tile count of the quick access.
object WidgetWahl {
    // A new sentiment widget shows the overall sentiment; a saved, known choice stays.
    fun moodOf(gespeichert: String?): String =
        gespeichert?.takeIf { it == WidgetDaten.STIMMUNG_ALLE || it in WidgetDaten.STIMMUNG_REIHE } ?: WidgetDaten.STIMMUNG_GESAMT

    // One-time correction on the first start of 0.77: version 0.76 fixed sentiment widgets without a saved choice to
    // US stocks. Returns the new choice to be saved, or null if everything stays.
    fun migration077(gespeichert: String?): String? =
        if (gespeichert == WidgetDaten.STIMMUNG_AKTIEN) WidgetDaten.STIMMUNG_GESAMT else null

    // Options in the widget settings: all barometers in the order of the app, "Alle" last.
    val STIMMUNG_WAHL: List<String> = WidgetDaten.STIMMUNG_REIHE + WidgetDaten.STIMMUNG_ALLE

    // The "Alle" view has at most this many rows.
    const val ALLE_MAX = 9

    // Rows of the "Alle" view at this height in dp: margin 28 dp, 28 dp per row, with subtitle 18 dp for the as-of state; at least one.
    fun visibleRowCount(hoeheDp: Int, mitStand: Boolean): Int = ((hoeheDp - 28 - if (mitStand) 18 else 0) / 28).coerceIn(1, ALLE_MAX)

    // The level is shown next to name and value only if the width in dp is sufficient; otherwise the name stays whole.
    fun showsLevelColumn(breiteDp: Int): Boolean = breiteDp >= 250

    // Rows of the "Alle" view: available barometers in the order of the app (overall sentiment first), a name only once,
    // as many as fit into the height.
    fun allMoodRows(daten: Map<String, WidgetStimmung>, hoeheDp: Int, mitStand: Boolean): List<WidgetStimmung> =
        WidgetDaten.STIMMUNG_REIHE.mapNotNull { daten[it] }.distinctBy { it.titel }.take(visibleRowCount(hoeheDp, mitStand))

    // Step of the globe rotation per tap in degrees.
    const val DREH_SCHRITT = 30

    // Saved rotation in degrees, brought to a multiple of the step between -150 and 180; 0 without a value.
    fun rotationFrom(gespeichert: String?): Int = normal((gespeichert?.toIntOrNull() ?: 0) / DREH_SCHRITT * DREH_SCHRITT)

    // After the tap: richtung -1 rotates west, +1 east.
    fun rotateFurther(aktuell: Int, richtung: Int): Int = normal(aktuell + richtung.coerceIn(-1, 1) * DREH_SCHRITT)

    // View longitude in degrees from the center of the choice and the rotation, between -180 and 180.
    fun patternLength(mitte: Double, dreh: Int): Double {
        var l = (mitte + dreh) % 360.0
        if (l > 180.0) l -= 360.0
        if (l <= -180.0) l += 360.0
        return l
    }

    private fun normal(grad: Int): Int {
        var g = grad % 360
        if (g > 180) g -= 360
        if (g <= -180) g += 360
        return g
    }

    // Tap grid of the globe widget: columns and rows between the edges (15 percent of the width each) that rotate the sphere.
    const val GLOBUS_SPALTEN = 6
    const val GLOBUS_ZEILEN = 8
    const val GLOBUS_RAND = 0.15

    // Center of the cell as a fraction of width and height of the whole widget (x, y).
    fun cellCenter(spalte: Int, zeile: Int): Pair<Double, Double> =
        (GLOBUS_RAND + (1 - 2 * GLOBUS_RAND) * (spalte + 0.5) / GLOBUS_SPALTEN) to ((zeile + 0.5) / GLOBUS_ZEILEN)

    // Tiles per row of the quick access by width in dp: at least 60 dp per tile, at most four.
    fun columnsOf(breiteDp: Int): Int = ((breiteDp - 8) / 60).coerceIn(1, 4)

    // Rows that fit at this height in dp (at least 44 dp per row), at most two; at least one.
    fun linesFor(hoeheDp: Int): Int = ((hoeheDp - 12) / 44).coerceIn(1, 2)

    // How many of the four tiles are visible.
    fun tilesOf(breiteDp: Int, hoeheDp: Int): Int = minOf(4, columnsOf(breiteDp) * linesFor(hoeheDp))
}
