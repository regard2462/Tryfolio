package app.tryfolio.plattform

import app.tryfolio.data.WidgetDaten

// Home screen widgets exist only on Android; no effect here.
object Widgets {
    val verfuegbar: Boolean = false

    fun refreshIt(daten: WidgetDaten) {}

    fun isAvailableNow(): Boolean = false

    fun singleWidgetSymbols(): List<String> = emptyList()

    fun pinSingleStock(symbol: String): Boolean = false

    // Create a widget for a category of the app; never without widgets.
    fun pinWidget(art: String, einstellung: Map<String, String> = emptyMap()): Boolean = false

    fun cardKeys(): Set<String> = emptySet()

    const val ART_DEPOT = "depot"
    const val ART_WERTE = "werte"
    const val ART_EINZEL = "einzelwert"
    const val ART_DIVIDENDEN = "dividenden"
    const val ART_MAERKTE = "maerkte"
    const val ART_STIMMUNG = "stimmung"
    const val ART_NEWS = "news"
    const val ART_HEATMAP = "heatmap"
    const val ART_GLOBUS = "globus"

    fun kindsOf(): Set<String> = emptySet()

    fun listWidgetSymbols(): List<String> = emptyList()

    // Sparklines of the securities widgets exist only on Android.
    fun isSparklineOn(): Boolean = false

    fun newsKinds(): Set<String> = emptySet()

    fun isBarometerChosen(schluessel: String): Boolean = false

    fun portfolioPeriods(): Set<String> = emptySet()

    fun heatmapSelection(): List<Pair<String, Int>> = emptyList()

    fun globeModes(): Set<String> = emptySet()
}
