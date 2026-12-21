package app.tryfolio.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

// Content of the home screen widgets: fully formatted and in the language of the app, so that
// the widget only has to set texts. With app lock only hinweis is shown, no amounts.
@Serializable
data class WidgetDaten(
    @SerialName("stand") val stand: String = "",
    @SerialName("titelDepot") val titelDepot: String = "",
    @SerialName("titelWerte") val titelWerte: String = "",
    // Text that appears instead of the values.
    @SerialName("hinweis") val hinweis: String = "",
    // App lock switched on: all widgets show only a lock and hinweis.
    @SerialName("gesperrt") val gesperrt: Boolean = false,
    @SerialName("depotWert") val depotWert: String = "",
    // The same total without decimal places, for narrow widgets (the large amount is never shrunk)
    @SerialName("depotWertKurz") val depotWertKurz: String = "",
    @SerialName("depotAenderung") val depotAenderung: String = "",
    @SerialName("depotHoch") val depotHoch: Boolean = true,
    @SerialName("werte") val werte: List<WidgetWert> = emptyList(),
    // Intraday history of the portfolio for the price line (thinned out); empty while it is missing.
    @SerialName("depotKurve") val depotKurve: List<Double> = emptyList(),
    // Positions in the portfolio, largest first: source „Depot“ of the „Werte“ widget.
    @SerialName("titelBestand") val titelBestand: String = "",
    @SerialName("bestand") val bestand: List<WidgetWert> = emptyList(),
    @SerialName("bestandHinweis") val bestandHinweis: String = "",
    // Individual securities per symbol, with intraday history; einzelStandard applies to widgets without their own selection.
    @SerialName("einzel") val einzel: Map<String, WidgetWert> = emptyMap(),
    @SerialName("einzelStandard") val einzelStandard: String = "",
    // Winners and losers of the day among the positions.
    @SerialName("titelMover") val titelMover: String = "",
    @SerialName("gewinner") val gewinner: List<WidgetWert> = emptyList(),
    @SerialName("verlierer") val verlierer: List<WidgetWert> = emptyList(),
    @SerialName("moverHinweis") val moverHinweis: String = "",
    // Dividends: received in the current year, expected in twelve months, the next payments.
    @SerialName("titelDividenden") val titelDividenden: String = "",
    @SerialName("divErhaltenText") val divErhaltenText: String = "",
    @SerialName("divErhalten") val divErhalten: String = "",
    @SerialName("divErwartetText") val divErwartetText: String = "",
    @SerialName("divErwartet") val divErwartet: String = "",
    @SerialName("divNaechste") val divNaechste: List<WidgetWert> = emptyList(),
    @SerialName("divHinweis") val divHinweis: String = "",
    // Labels of the quick access in the order of SCHNELL_ZIELE.
    @SerialName("schnell") val schnell: List<String> = emptyList(),
    // Since 5.94: label per target from SCHNELL_AUSWAHL, the tiles are selectable per widget.
    @SerialName("schnellNamen") val schnellNamen: Map<String, String> = emptyMap(),
    // Important indices, gold and Bitcoin with daily change.
    @SerialName("titelMaerkte") val titelMaerkte: String = "",
    @SerialName("maerkte") val maerkte: List<WidgetWert> = emptyList(),
    // Since 5.4: portfolio per time span (ZEIT_HEUTE, ZEIT_JAHR, ZEIT_KAUF) for the portfolio widget.
    @SerialName("depotZeitraeume") val depotZeitraeume: Map<String, WidgetZeitraum> = emptyMap(),
    // Securities for widgets with their own list, per symbol.
    @SerialName("listenWerte") val listenWerte: Map<String, WidgetWert> = emptyMap(),
    // Sentiment barometer per key (STIMMUNG_AKTIEN, STIMMUNG_KRYPTO, since 5.95 STIMMUNG_GESAMT).
    @SerialName("titelStimmung") val titelStimmung: String = "",
    @SerialName("stimmung") val stimmung: Map<String, WidgetStimmung> = emptyMap(),
    // Headlines on the positions, newest first.
    @SerialName("titelNews") val titelNews: String = "",
    @SerialName("news") val news: List<WidgetNachricht> = emptyList(),
    @SerialName("newsHinweis") val newsHinweis: String = "",
    // Since 5.94: the most important headlines of all sources (like the tab „Wichtigste“), newest first.
    @SerialName("titelNewsWichtig") val titelNewsWichtig: String = "",
    @SerialName("newsWichtig") val newsWichtig: List<WidgetNachricht> = emptyList(),
    @SerialName("newsWichtigHinweis") val newsWichtigHinweis: String = "",
    // Since 0.68: all headlines (NEWS_ALLE) and per own feed (newsFeed(kennung)), newest first, with a title per
    // content; newsListenLaedt while a selected list is still missing, newsListenKeine for an empty list.
    @SerialName("newsListen") val newsListen: Map<String, List<WidgetNachricht>> = emptyMap(),
    @SerialName("newsListenTitel") val newsListenTitel: Map<String, String> = emptyMap(),
    @SerialName("newsListenLaedt") val newsListenLaedt: String = "",
    @SerialName("newsListenKeine") val newsListenKeine: String = "",
    // Since 0.68: heatmaps per selection (key heatmapSchluessel), tiles as in the app; heatmapHinweis while one is missing.
    @SerialName("heatmaps") val heatmaps: Map<String, WidgetHeatmap> = emptyMap(),
    @SerialName("heatmapHinweis") val heatmapHinweis: String = "",
    // Since 0.69: values for the „Globus“ widget per coloring (GlobusModus.name), within it per country (alpha-3) the value in percent.
    @SerialName("globus") val globus: Map<String, Map<String, Double>> = emptyMap(),
    @SerialName("globusTitel") val globusTitel: Map<String, String> = emptyMap(),
    // Since 0.73: cards of the category widgets per kind (WidgetKarten.ARTEN), fully formatted like everything else.
    @SerialName("karten") val karten: Map<String, WidgetKarte> = emptyMap(),
    @SerialName("kartenHinweis") val kartenHinweis: String = "",
) {
    companion object {
        // Targets of the buttons in the quick access (routes of the app).
        val SCHNELL_ZIELE = listOf("search", "orders", "maerkte", "news")

        // All targets from which the quick access can choose four (5.94).
        val SCHNELL_AUSWAHL = SCHNELL_ZIELE + listOf("heatmap", "activity", "plans", "rueckblick", "depotverlauf")

        // Content of the news widget: headlines on the positions or only the most important ones (5.94).
        const val NEWS_DEPOT = "depot"
        const val NEWS_WICHTIG = "wichtig"
        // Since 0.68: all headlines and an own feed (prefix plus identifier of the feed)
        const val NEWS_ALLE = "alle"
        const val NEWS_FEED = "feed:"
        fun newsFeed(kennung: String): String = NEWS_FEED + kennung
        // Since 0.77: saved headlines and a provider tab of the news page (name from Rss.Anbieter)
        const val NEWS_GEMERKT = "gemerkt"
        const val NEWS_ANBIETER = "anbieter:"
        fun newsAnbieter(name: String): String = NEWS_ANBIETER + name.uppercase()

        const val ZEIT_HEUTE = "heute"
        const val ZEIT_JAHR = "jahr"
        const val ZEIT_KAUF = "kauf"

        const val STIMMUNG_AKTIEN = "aktien"
        const val STIMMUNG_KRYPTO = "krypto"
        // Overall sentiment from all barometers (5.95)
        const val STIMMUNG_GESAMT = "gesamt"
        // All barometers below one another (0.69)
        const val STIMMUNG_ALLE = "alle"
        // Since 0.77 all barometers of the markets page, sentiment tab
        const val STIMMUNG_AAII = "aaii"
        const val STIMMUNG_WSB = "wsb"
        const val STIMMUNG_SORGEN = "sorgen"
        const val STIMMUNG_VIX = "vix"
        const val STIMMUNG_SICHER = "sicher"
        const val STIMMUNG_PUTCALL = "putcall"
        // Order as in the app: overall sentiment, US stocks, retail investors, crypto, WSB, worries, volatility, safe havens, put/call
        val STIMMUNG_REIHE = listOf(
            STIMMUNG_GESAMT, STIMMUNG_AKTIEN, STIMMUNG_AAII, STIMMUNG_KRYPTO, STIMMUNG_WSB,
            STIMMUNG_SORGEN, STIMMUNG_VIX, STIMMUNG_SICHER, STIMMUNG_PUTCALL,
        )

        // Order of a list: as selected or by daily change, strongest winner first.
        fun ordnen(werte: List<WidgetWert>, nachAenderung: Boolean): List<WidgetWert> =
            if (nachAenderung) werte.sortedByDescending { it.pct } else werte

        // Key of a heatmap in the widget: source (HeatmapQuelle or index) and time span (index in HEATMAP_ZEITRAEUME).
        fun heatmapSchluessel(quelle: String, zeitraum: Int): String = "$quelle|$zeitraum"
    }
}

// Portfolio over a time span: change as amount (empty when amounts are hidden) and in percent, plus the history.
@Serializable
data class WidgetZeitraum(
    @SerialName("titel") val titel: String,
    @SerialName("betrag") val betrag: String,
    @SerialName("prozent") val prozent: String,
    @SerialName("hoch") val hoch: Boolean,
    @SerialName("kurve") val kurve: List<Double> = emptyList(),
)

// Sentiment barometer: value 0 to 100, level as text and as number 0 (extreme fear) to 4 (extreme greed).
@Serializable
data class WidgetStimmung(@SerialName("titel") val titel: String, @SerialName("wert") val wert: Int, @SerialName("stufe") val stufe: String, @SerialName("stufeNr") val stufeNr: Int, @SerialName("quelle") val quelle: String = "")

// Headline in the news widget; zeile names security and age, ziel opens the security.
@Serializable
data class WidgetNachricht(@SerialName("titel") val titel: String, @SerialName("zeile") val zeile: String, @SerialName("ziel") val ziel: String)

// Heatmap in the widget (0.68): title, tiles in the order of the app, voll = change for full color, ziel opens
// the heatmap with the same selection; hinweis is shown when there is no tile.
@Serializable
data class WidgetHeatmap(@SerialName("titel") val titel: String, @SerialName("kacheln") val kacheln: List<WidgetKachel>, @SerialName("voll") val voll: Double, @SerialName("ziel") val ziel: String = "", @SerialName("hinweis") val hinweis: String = "")

// Tile of the heatmap: symbol, share of the area, change in percent (null without a price), fully formatted with two
// and with one decimal place.
@Serializable
data class WidgetKachel(@SerialName("kuerzel") val kuerzel: String, @SerialName("gewicht") val gewicht: Double, @SerialName("aenderung") val aenderung: Double? = null, @SerialName("prozent") val prozent: String = "", @SerialName("prozentKurz") val prozentKurz: String = "")

// Card of a category widget (0.73): title, rows in the order of their importance, note for an empty card,
// status of the data (time of calculation) and the page a tap opens. Which rows appear at which size
// is decided by WidgetKarten.zuschneiden.
@Serializable
data class WidgetKarte(
    @SerialName("titel") val titel: String,
    @SerialName("zeilen") val zeilen: List<WidgetZeile> = emptyList(),
    @SerialName("hinweis") val hinweis: String = "",
    @SerialName("stand") val stand: String = "",
    @SerialName("ziel") val ziel: String = "",
    // Time of the calculation in ms; 0 if the card has never been calculated.
    @SerialName("am") val am: Long = 0L,
    // Since 0.77: the main statement large below the title (number or level), with color (tone) and a small line below it, plus
    // a small graphic (gauge, row of traffic lights, bar, curve) between main statement and rows.
    @SerialName("haupt") val haupt: String = "",
    @SerialName("hauptTon") val hauptTon: Int = WidgetGrafik.NEUTRAL,
    @SerialName("hauptUnter") val hauptUnter: String = "",
    @SerialName("grafik") val grafik: WidgetGrafik? = null,
    // Since 0.78: the rows are sorted and the card shows, as far as space allows, half from the start and half from the end.
    @SerialName("ausgewogen") val ausgewogen: Boolean = false,
    // Language in which the card was calculated (Lang.name); after a language change it is recalculated.
    @SerialName("sprache") val sprache: String = "",
)

// Small graphic of a widget. Tone per segment or dot: NEUTRAL, GRUEN, GELB, ROT or a gray tone of the series 4 to 9.
// TACHO: semicircle of segments (werte = width per segment, ton = color), marke = pointer from 0 to 1.
// AMPELN: a row of dots (ton per dot). BALKEN: a horizontal bar (werte = shares, ton = color per segment).
// KURVE: line over werte, ton gives the color.
@Serializable
data class WidgetGrafik(
    @SerialName("art") val art: String,
    @SerialName("werte") val werte: List<Double> = emptyList(),
    @SerialName("ton") val ton: List<Int> = emptyList(),
    @SerialName("marke") val marke: Double = 0.0,
) {
    companion object {
        const val TACHO = "tacho"
        const val AMPELN = "ampeln"
        const val BALKEN = "balken"
        const val KURVE = "kurve"
        const val NEUTRAL = 0
        const val GRUEN = 1
        const val GELB = 2
        const val ROT = 3
    }
}

// One row of the card: text on the left (may wrap), wert on the right (never wraps), unter a small line below.
// hoch colors the value like gain and loss; null leaves it in the text color.
@Serializable
data class WidgetZeile(
    @SerialName("text") val text: String,
    @SerialName("wert") val wert: String = "",
    @SerialName("hoch") val hoch: Boolean? = null,
    @SerialName("unter") val unter: String = "",
    @SerialName("ziel") val ziel: String = "",
    // Colors the small line below (for example the change of a probability).
    @SerialName("unterHoch") val unterHoch: Boolean? = null,
    // Set by the cropping: the value is in the small line because it does not fit next to the text.
    @SerialName("gestapelt") val gestapelt: Boolean = false,
    // Since 0.78: a narrow bar below the row. One value (0 to 1): bar from the left, colored like the value (hoch).
    // Two values (0 to 1 each): from the center outwards, left red (the first), right green (the second).
    @SerialName("balken") val balken: List<Double> = emptyList(),
    // Since 0.77: the text is on one line; if it does not fit, the row is dropped instead of wrapping.
    @SerialName("einzeilig") val einzeilig: Boolean = false,
    // Since 0.77: shorter text (for example the symbol) if text does not fit on one line; without it the row is dropped.
    @SerialName("ersatz") val ersatz: String = "",
    // Since 0.77: the text shows at most this many lines and is cut off at the end if it is longer; the row is not dropped
    // because of that and the value on the right stays (0: number of lines according to einzeilig).
    @SerialName("klemmen") val klemmen: Int = 0,
    // Since 0.81: the value is shown in yellow (warning level), where hoch only knows green and red.
    @SerialName("gelb") val gelb: Boolean = false,
)

// A row or a single value. ziel is the page on tapping (WidgetZiel), kurve the intraday history (only for
// single values).
@Serializable
data class WidgetWert(
    @SerialName("name") val name: String,
    @SerialName("kurs") val kurs: String,
    @SerialName("aenderung") val aenderung: String,
    @SerialName("hoch") val hoch: Boolean,
    @SerialName("ziel") val ziel: String = "",
    @SerialName("kurve") val kurve: List<Double> = emptyList(),
    // Since 5.4: daily change as amount (for „Betrag statt Prozent“) and as number (for sorting).
    @SerialName("betrag") val betrag: String = "",
    @SerialName("pct") val pct: Double = 0.0,
    // Since 0.88: market capitalization in short form and session marker (pre-market, after-hours, overnight price) for the securities widgets.
    @SerialName("boersenwert") val boersenwert: String = "",
    @SerialName("marke") val marke: String = "",
)

// Where a tap on a widget leads: the app accepts only these targets from outside.
object WidgetZiel {
    private val SYMBOL = Regex("[A-Za-z0-9.^=:_-]{1,40}")

    // Pages that a notification may open.
    val MITTEILUNG_ZIELE = setOf("rueckblick", "aktienfinder", "alerts")

    // Targets of older widgets, which only get the new ones at the next refresh.
    val ALTE_ZIELE = setOf("heatmap")

    // Pages of the widgets „Stimmung“ (sentiment tab of the markets) and „Globus“ (globe tab of the markets), since 0.69.
    const val STIMMUNG = "marktphase"
    const val GLOBUS = "globus"

    // Pages of the category widgets (0.73): Analytics (sheet), copytrading, prediction markets, financial knowledge and the tabs
    // of the markets that have their own widget.
    const val ANALYTICS = "analytics"
    // Congress flow page in copytrading (CopyRouten.KONGRESS_FLOW), since 0.78.
    const val KONGRESS_FLOW = "copy-flow"
    // Derivatives list of the search with the option tools (writer, unusual contracts, option calculator)
    const val DERIVATE = "discover/filter/DERIVATIVES"
    // House ranking tool in Analytics (Analytics sheet with the tool opened), since 0.77
    const val HAEUSER = "analytics/HAEUSER"
    // Portfolio Performance tool in Analytics, target of the row „Groesster Rueckgang“ (0.78)
    const val PERFORMANCE = "analytics/PERFORMANCE"
    // Convergence (insiders, Congress, funds) and the learning page Wirkt das? with the insider simulator, since 0.77
    const val KONVERGENZ = "copy-kv"
    const val WIRKT_DAS = "copy-wd"
    // Ranking of the members of Congress (CopyRouten.RANGLISTE), jump target for the guide photos
    const val RANGLISTE = "copy-rang"
    // Copytrading with selected tab: executives (insider transactions) and politics, government section, since 0.77
    const val COPY_INSIDER = "copytrading/VORSTAENDE"
    const val COPY_REGIERUNG = "copytrading/POLITIK/REGIERUNG"
    val KATEGORIE_ZIELE = setOf(
        ANALYTICS, "copytrading", "pm", "knowledge", "maerkte/trends", "maerkte/bewegungen", "maerkte/ausblick",
        // Since 0.77: situation, bubble signs in the outlook, calendar, portfolio history, orders, savings plans
        "lagebild", "maerkte/ausblick/blasen", "discover/dividends", "discover/economy", "discover/earnings", "discover/ipos",
        "depotverlauf", "orders", "plans", KONGRESS_FLOW, DERIVATE, HAEUSER, PERFORMANCE, KONVERGENZ, WIRKT_DAS, COPY_INSIDER, COPY_REGIERUNG, RANGLISTE,
    )

    fun instrument(symbol: String) = "instrument/$symbol"

    // Heatmap with source and time span (0.68), target of the heatmap widget.
    fun heatmap(quelle: String, zeitraum: Int) = "heatmap/$quelle/$zeitraum"
    private val HEATMAP = Regex("[A-Z0-9]{1,12}/[0-5]")

    // Country view of the globe (markets, globe tab) for a country, target of a tap on a country in the globe widget (0.76).
    private val LAND = Regex("[A-Z]{2}")
    fun land(a2: String) = "land/$a2"

    // Event of the prediction markets (PmRouten.ereignis): exchange and re-encoded identifier
    private val PM_EREIGNIS = Regex("(POLYMARKET|KALSHI|MANIFOLD|METACULUS)/[A-Za-z0-9._%~-]{1,120}")

    // A headline of the news page (5.94): identifier from the link, so that the target stays short and harmless.
    fun nachrichtKennung(id: String): String =
        id.fold(1125899906842597L) { h, c -> 31 * h + c.code }.toULong().toString(36)
    fun nachricht(id: String) = "nachricht/" + nachrichtKennung(id)
    // Older collective notifications (up to 0.83): identifiers of the headlines in the target, at most 20; new ones carry a marker (sammel)
    fun nachrichten(ids: List<String>) = "nachricht/" + ids.take(20).joinToString(",") { nachrichtKennung(it) }
    // Collective notification: marker under which the app has stored all headlines of the notification (engine/SammelMitteilung)
    fun sammel(marke: String) = "nachrichten/$marke"
    private val SAMMEL_MARKE = Regex("s[0-9a-z]{1,13}")
    private val KENNUNG = Regex("[0-9a-z]{1,14}(,[0-9a-z]{1,14}){0,19}")
    fun derivat(id: String) = "derivative/$id"

    // Returns ziel only if it is a known page.
    fun pruefen(ziel: String?): String? {
        if (ziel == null) return null
        if (ziel in WidgetDaten.SCHNELL_AUSWAHL || ziel in MITTEILUNG_ZIELE || ziel in ALTE_ZIELE || ziel == "news" || ziel == STIMMUNG || ziel == GLOBUS || ziel in KATEGORIE_ZIELE) return ziel
        val teil = ziel.substringAfter('/', "")
        return when {
            ziel.startsWith("instrument/") && SYMBOL.matches(teil) -> ziel
            ziel.startsWith("derivative/") && SYMBOL.matches(teil) -> ziel
            ziel.startsWith("nachricht/") && KENNUNG.matches(teil) -> ziel
            ziel.startsWith("nachrichten/") && SAMMEL_MARKE.matches(teil) -> ziel
            ziel.startsWith("heatmap/") && HEATMAP.matches(teil) -> ziel
            ziel.startsWith("land/") && LAND.matches(teil) -> ziel
            ziel.startsWith("pm-e/") && PM_EREIGNIS.matches(teil) -> ziel
            else -> null
        }
    }

    // At most max points, selected evenly; the last one stays.
    fun ausduennen(werte: List<Double>, max: Int = 80): List<Double> {
        val v = werte.filter { it.isFinite() }
        if (v.size <= max) return v
        val schritt = (v.size - 1).toDouble() / (max - 1)
        return List(max) { i -> v[(i * schritt).roundToInt().coerceAtMost(v.size - 1)] }
    }
}
