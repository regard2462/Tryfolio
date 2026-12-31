package app.tryfolio.plattform

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.tryfolio.HeatmapQuelle
import app.tryfolio.MainActivity
import app.tryfolio.R
import app.tryfolio.TryfolioApp
import app.tryfolio.data.WidgetDaten
import app.tryfolio.data.WidgetHeatmap
import app.tryfolio.data.WidgetKarte
import app.tryfolio.data.WidgetKarten
import app.tryfolio.data.WidgetKartenBau
import app.tryfolio.data.WidgetNachricht
import app.tryfolio.data.WidgetWert
import app.tryfolio.data.WidgetSpalten
import app.tryfolio.data.WidgetGrafik
import app.tryfolio.data.WidgetVorgabe
import app.tryfolio.data.WidgetZiel
import app.tryfolio.engine.GlobusAnsicht
import app.tryfolio.engine.GlobusFarbe
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.GlobusLesen
import app.tryfolio.engine.GlobusModus
import app.tryfolio.engine.Erscheinung
import app.tryfolio.engine.GlobusPalette
import app.tryfolio.engine.HeatmapBeschriftung
import app.tryfolio.engine.WidgetWahl
import app.tryfolio.engine.Treemap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.sin

// Widgets on the home screen. The app stores the fully formatted content, the widgets only display it
// and adapt to their size. WidgetPruefung fetches new prices about every 30 minutes as long as there are widgets.
// Since 5.4 every widget has its own settings (background, font, amount or percent, period, list), and the
// list widgets (securities, markets, news) can be scrolled.
object Widgets {
    val verfuegbar: Boolean = true

    // Extra in the intent to MainActivity: the page a tap should open (see WidgetZiel).
    const val ZIEL = "app.tryfolio.ZIEL"

    // Source of the „Werte“ widget: watchlist (default), portfolio or an own list.
    const val QUELLE_WATCHLIST = "watchlist"
    const val QUELLE_DEPOT = "depot"
    const val QUELLE_LISTE = "liste"

    const val ART_DEPOT = "depot"
    const val ART_WERTE = "werte"
    const val ART_EINZEL = "einzelwert"
    const val ART_MOVER = "mover"
    const val ART_DIVIDENDEN = "dividenden"
    const val ART_SCHNELL = "schnell"
    const val ART_MAERKTE = "maerkte"
    const val ART_STIMMUNG = "stimmung"
    const val ART_NEWS = "news"
    const val ART_HEATMAP = "heatmap"
    const val ART_GLOBUS = "globus"

    // Category widgets (0.73), names like WidgetKarten.
    const val ART_AUSBLICK = WidgetKarten.AUSBLICK
    const val ART_BEWEGUNGEN = WidgetKarten.BEWEGUNGEN
    const val ART_TRENDS = WidgetKarten.TRENDS
    const val ART_DURCHBRUECHE = WidgetKarten.DURCHBRUECHE
    const val ART_AKTIENFINDER = WidgetKarten.AKTIENFINDER
    const val ART_COPYTRADING = WidgetKarten.COPYTRADING
    const val ART_PROGNOSE = WidgetKarten.PROGNOSE
    const val ART_ORDERS = WidgetKarten.ORDERS
    const val ART_ANALYTICS = WidgetKarten.ANALYTICS
    const val ART_WISSEN = WidgetKarten.WISSEN

    // Since 0.77: situation, early warning signs, market phase, bubble risk, dates and the portfolio tools.
    const val ART_LAGE = WidgetKarten.LAGE
    const val ART_FRUEHWARNUNG = WidgetKarten.FRUEHWARNUNG
    const val ART_MARKTPHASE = WidgetKarten.MARKTPHASE
    const val ART_BLASEN = WidgetKarten.BLASEN
    const val ART_TERMINE = WidgetKarten.TERMINE
    const val ART_PERFORMANCE = WidgetKarten.PERFORMANCE
    const val ART_DEPOTCHECK = WidgetKarten.DEPOTCHECK
    const val ART_STREUUNG = WidgetKarten.STREUUNG
    const val ART_UMSCHICHTEN = WidgetKarten.UMSCHICHTEN
    const val ART_CRASHTEST = WidgetKarten.CRASHTEST

    // Since 0.78: theme baskets, contribution to the index, sectors, Congress flow, option writers, signals and volatility of a security.
    const val ART_THEMEN = WidgetKarten.THEMEN
    const val ART_INDEXBEWEGER = WidgetKarten.INDEXBEWEGER
    const val ART_SEKTOREN = WidgetKarten.SEKTOREN
    const val ART_KONGRESSFLOW = WidgetKarten.KONGRESSFLOW
    const val ART_STILLHALTER = WidgetKarten.STILLHALTER
    const val ART_SIGNALE = WidgetKarten.SIGNALE
    const val ART_VOLATILITAET = WidgetKarten.VOLATILITAET

    // Since 0.77: most bought from the overall 13F picture and the house ranking of analysts.
    const val ART_MEISTGEKAUFT = WidgetKarten.MEISTGEKAUFT
    const val ART_HAEUSER = WidgetKarten.HAEUSER

    // Since 0.77: convergence, rare insider purchases, insider simulator, suggested portfolio, sector, warning signs, presidential documents.
    const val ART_KONVERGENZ = WidgetKarten.KONVERGENZ
    const val ART_INSIDERSELTEN = WidgetKarten.INSIDERSELTEN
    const val ART_INSIDERSIM = WidgetKarten.INSIDERSIM
    const val ART_VORSCHLAG = WidgetKarten.VORSCHLAG
    const val ART_BRANCHE = WidgetKarten.BRANCHE
    const val ART_WARNZEICHEN = WidgetKarten.WARNZEICHEN
    const val ART_PRAESIDIAL = WidgetKarten.PRAESIDIAL

    // Background of the widget: opaque, translucent or none.
    const val GRUND_VOLL = "voll"
    const val GRUND_HALB = "halb"
    const val GRUND_LEER = "leer"

    // Action for “reload now” on a tap on the status line.
    const val NEU_LADEN = "app.tryfolio.WIDGETS_NEU_LADEN"

    // Action for the tap on title or value: toggle between amount and percent.
    const val UMSCHALTEN = "app.tryfolio.WIDGET_UMSCHALTEN"

    // Action for the tap on the left or right side of the globe: rotate by 30 degrees (EXTRA_RICHTUNG -1 west, +1 east).
    const val GLOBUS_DREHEN = "app.tryfolio.WIDGET_GLOBUS_DREHEN"
    const val EXTRA_RICHTUNG = "app.tryfolio.RICHTUNG"

    private const val ABLAGE = "widgets"
    private const val SCHLUESSEL = "daten"
    private val json = Json { ignoreUnknownKeys = true }

    private val HOCH = 0xFF02CA50.toInt()
    private val RUNTER = 0xFFFF3D47.toInt()

    private val KLASSEN: Map<Class<*>, String> = linkedMapOf(
        DepotWidget::class.java to ART_DEPOT, WerteWidget::class.java to ART_WERTE, EinzelwertWidget::class.java to ART_EINZEL,
        MoverWidget::class.java to ART_MOVER, DividendenWidget::class.java to ART_DIVIDENDEN, SchnellWidget::class.java to ART_SCHNELL,
        MaerkteWidget::class.java to ART_MAERKTE, StimmungWidget::class.java to ART_STIMMUNG, NewsWidget::class.java to ART_NEWS,
        HeatmapWidget::class.java to ART_HEATMAP, GlobusWidget::class.java to ART_GLOBUS,
        AusblickWidget::class.java to ART_AUSBLICK, BewegungenWidget::class.java to ART_BEWEGUNGEN, TrendsWidget::class.java to ART_TRENDS,
        DurchbruecheWidget::class.java to ART_DURCHBRUECHE, AktienfinderWidget::class.java to ART_AKTIENFINDER, CopytradingWidget::class.java to ART_COPYTRADING,
        PrognoseWidget::class.java to ART_PROGNOSE, OrdersWidget::class.java to ART_ORDERS, AnalyticsWidget::class.java to ART_ANALYTICS,
        WissenWidget::class.java to ART_WISSEN,
        LageWidget::class.java to ART_LAGE, FruehwarnungWidget::class.java to ART_FRUEHWARNUNG, MarktphaseWidget::class.java to ART_MARKTPHASE,
        BlasenWidget::class.java to ART_BLASEN, TermineWidget::class.java to ART_TERMINE, PerformanceWidget::class.java to ART_PERFORMANCE,
        DepotcheckWidget::class.java to ART_DEPOTCHECK, StreuungWidget::class.java to ART_STREUUNG, UmschichtenWidget::class.java to ART_UMSCHICHTEN,
        CrashtestWidget::class.java to ART_CRASHTEST,
        ThemenWidget::class.java to ART_THEMEN, IndexBewegerWidget::class.java to ART_INDEXBEWEGER, SektorenWidget::class.java to ART_SEKTOREN,
        KongressFlowWidget::class.java to ART_KONGRESSFLOW, StillhalterWidget::class.java to ART_STILLHALTER,
        SignaleWidget::class.java to ART_SIGNALE, VolatilitaetWidget::class.java to ART_VOLATILITAET,
        MeistgekauftWidget::class.java to ART_MEISTGEKAUFT, HaeuserWidget::class.java to ART_HAEUSER,
        KonvergenzWidget::class.java to ART_KONVERGENZ, InsiderSeltenWidget::class.java to ART_INSIDERSELTEN, InsiderSimulatorWidget::class.java to ART_INSIDERSIM,
        VorschlagsdepotWidget::class.java to ART_VORSCHLAG, BrancheWidget::class.java to ART_BRANCHE, WarnzeichenWidget::class.java to ART_WARNZEICHEN,
        PraesidialWidget::class.java to ART_PRAESIDIAL,
    )

    // Widgets with a scrollable list (ListView via WidgetListenDienst).
    private val LISTEN = setOf(ART_WERTE, ART_MAERKTE, ART_NEWS)

    private fun widgetPrefs(c: Context) = c.getSharedPreferences(ABLAGE, Context.MODE_PRIVATE)

    // Unchanged content redraws nothing.
    fun refreshIt(daten: WidgetDaten) {
        val c = Plattform.kontext
        if (!isAvailableNow(c)) return
        val text = json.encodeToString(WidgetDaten.serializer(), daten)
        if (widgetPrefs(c).getString(SCHLUESSEL, null) == text) return
        widgetPrefs(c).edit().putString(SCHLUESSEL, text).apply()
        drawAll(c)
    }

    fun loadFrom(c: Context): WidgetDaten? =
        widgetPrefs(c).getString(SCHLUESSEL, null)?.let { runCatching { json.decodeFromString(WidgetDaten.serializer(), it) }.getOrNull() }

    private fun ids(c: Context, klasse: Class<*>): IntArray =
        if (vorschau) intArrayOf(previewId(klasse)) else runCatching { AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, klasse)) }.getOrNull() ?: IntArray(0)

    private fun ids(c: Context, art: String): List<Int> = KLASSEN.filterValues { it == art }.keys.flatMap { ids(c, it).toList() }

    fun isAvailableNow(c: Context): Boolean = KLASSEN.keys.any { ids(c, it).isNotEmpty() }

    fun isAvailableNow(): Boolean = isAvailableNow(Plattform.kontext)

    // Kinds on the home screen, so that the app loads only what is needed.
    fun kindsOf(): Set<String> {
        val c = Plattform.kontext
        return KLASSEN.filter { (klasse, _) -> ids(c, klasse).isNotEmpty() }.values.toSet()
    }

    // Kind of a widget from its id; null if the home screen does not know it.
    fun kindFor(c: Context, id: Int): String? {
        previewKind(id)?.let { return it }
        val name = runCatching { AppWidgetManager.getInstance(c).getAppWidgetInfo(id)?.provider?.className }.getOrNull() ?: return null
        return KLASSEN.entries.firstOrNull { it.key.name == name }?.value
    }

    private fun classFor(art: String): Class<*>? = KLASSEN.entries.firstOrNull { it.value == art }?.key

    // ------------------------------------------------------------ Settings per widget

    private val EINSTELLUNGEN = listOf("quelle", "einzel", "grund", "schrift", "zeitraum", "nurProzent", "betrag", "liste", "name", "sortiert", "barometer", "news", "schnell", "heatmapQuelle", "heatmapZeit", "globusModus", "globusMitte", "globusDreh", "untertitel", "variante")

    private fun readFrom(c: Context, id: Int, name: String): String? {
        if (previewKind(id) != null) return previewDefault(id, name)
        takeOver(c, id)
        return widgetPrefs(c).getString("${name}_$id", null)
    }

    private fun writeOut(c: Context, id: Int, name: String, wert: String?) {
        val e = widgetPrefs(c).edit()
        if (wert.isNullOrEmpty()) e.remove("${name}_$id") else e.putString("${name}_$id", wert)
        e.apply()
    }

    fun quelle(c: Context, id: Int): String = readFrom(c, id, "quelle") ?: QUELLE_WATCHLIST

    // Subtitle (footer with name and status) off by default since 0.76
    fun showsSubtitle(c: Context, id: Int): Boolean = readFrom(c, id, "untertitel") == "1"
    fun setSubtitle(c: Context, id: Int, an: Boolean) = writeOut(c, id, "untertitel", if (an) "1" else null)

    // Without a subtitle only the source remains whose terms require it (alternative.me for the crypto barometer)
    private fun requiredSource(c: Context, id: Int, art: String): String? {
        if (art != ART_STIMMUNG) return null
        val wahl = widgetBarometerKey(c, id)
        return if (wahl == WidgetDaten.STIMMUNG_KRYPTO || wahl == WidgetDaten.STIMMUNG_ALLE) app.tryfolio.i18n.S.sbProvider(WidgetDaten.STIMMUNG_KRYPTO) else null
    }
    fun setWidgetSource(c: Context, id: Int, quelle: String) = writeOut(c, id, "quelle", quelle)

    fun singleSymbol(c: Context, id: Int): String? = readFrom(c, id, "einzel")

    // Subpage of a widget (tab, market, type of date; WidgetVorgabe.VARIANTE), only if the kind knows it.
    fun widgetVariant(c: Context, id: Int): String? = WidgetVorgabe.validated(kindFor(c, id).orEmpty(), readFrom(c, id, "variante"))
    fun setVariant(c: Context, id: Int, variante: String?) = writeOut(c, id, "variante", variante)

    // Keys of the cards of all widgets on the home screen (kind, for a variant with it), so that the app only computes
    // what is needed.
    fun cardKeys(): Set<String> {
        val c = Plattform.kontext
        val aus = HashSet<String>()
        for ((klasse, art) in KLASSEN) if (art in WidgetKarten.ARTEN) for (id in ids(c, klasse)) aus += WidgetVorgabe.cardKeys(art, widgetVariant(c, id))
        return aus
    }

    // Create a widget from the app (long press on a security or a category): the home screen asks for confirmation, the
    // new widget takes over the settings on first access (uebernehmen). Only widgets that did not exist yet at the time of
    // the request take them over. Without support from the home screen, false.
    private fun pinWidget(klasse: Class<*>, einstellung: Map<String, String>): Boolean {
        val c = Plattform.kontext
        val m = AppWidgetManager.getInstance(c) ?: return false
        if (!m.isRequestPinAppWidgetSupported) return false
        widgetPrefs(c).edit()
            .putString("anheften_klasse", klasse.name)
            .putString("anheften_einst", einstellung.entries.joinToString("\n") { it.key + "=" + it.value })
            .putLong("anheften_zeit", System.currentTimeMillis())
            .putString("anheften_bekannt", ids(c, klasse).joinToString(","))
            .apply()
        val ok = runCatching { m.requestPinAppWidget(ComponentName(c, klasse), null, null) }.getOrDefault(false)
        if (!ok) widgetPrefs(c).edit().remove("anheften_klasse").remove("anheften_einst").apply()
        return ok
    }

    fun pinSingleStock(symbol: String): Boolean = pinWidget(EinzelwertWidget::class.java, mapOf("einzel" to symbol))

    // Create a widget for a category of the app (WidgetKarten.ANLEGBAR); existing widgets with the matching choice.
    // einstellung overrides the preset of the kind (keys as in EINSTELLUNGEN, e.g. the variant).
    fun pinWidget(art: String, einstellung: Map<String, String> = emptyMap()): Boolean {
        val vorgabe: Pair<Class<*>, Map<String, String>> = when (art) {
            WidgetKarten.WERTE -> WerteWidget::class.java to mapOf("quelle" to QUELLE_WATCHLIST)
            WidgetKarten.NEWS -> NewsWidget::class.java to mapOf("news" to WidgetDaten.NEWS_WICHTIG)
            WidgetKarten.MAERKTE -> MaerkteWidget::class.java to emptyMap()
            WidgetKarten.HEATMAP -> HeatmapWidget::class.java to mapOf("heatmapQuelle" to HeatmapQuelle.MARKT)
            WidgetKarten.GLOBUS -> GlobusWidget::class.java to emptyMap()
            WidgetKarten.STIMMUNG -> StimmungWidget::class.java to emptyMap()
            else -> (classFor(art) ?: return false) to emptyMap()
        }
        val erlaubt = einstellung.filter { (k, _) -> k in EINSTELLUNGEN }
        return pinWidget(vorgabe.first, vorgabe.second + erlaubt)
    }

    // Take over the settings of a just created widget from the app's request (at most three minutes after the request).
    private fun takeOver(c: Context, id: Int) {
        val a = widgetPrefs(c)
        val klasse = a.getString("anheften_klasse", null) ?: return
        if (System.currentTimeMillis() - a.getLong("anheften_zeit", 0L) > 180_000L) {
            a.edit().remove("anheften_klasse").remove("anheften_einst").apply()
            return
        }
        if (id.toString() in a.getString("anheften_bekannt", "").orEmpty().split(',')) return
        val name = runCatching { AppWidgetManager.getInstance(c).getAppWidgetInfo(id)?.provider?.className }.getOrNull() ?: return
        if (name != klasse) return
        val einst = a.getString("anheften_einst", "").orEmpty()
        a.edit().remove("anheften_klasse").remove("anheften_einst").apply()
        einst.lines().filter { '=' in it }.forEach { z -> writeOut(c, id, z.substringBefore('='), z.substringAfter('=')) }
        loadNow(c)
    }
    fun setSingleSymbol(c: Context, id: Int, symbol: String) = writeOut(c, id, "einzel", symbol)

    fun groundFor(c: Context, id: Int): String = readFrom(c, id, "grund") ?: GRUND_VOLL
    fun setWidgetBackground(c: Context, id: Int, grund: String) = writeOut(c, id, "grund", grund)

    // Dark font (on a light background) instead of light.
    fun usesDarkText(c: Context, id: Int): Boolean = readFrom(c, id, "schrift") == "dunkel"
    fun setDarkText(c: Context, id: Int, an: Boolean) = writeOut(c, id, "schrift", if (an) "dunkel" else null)

    // Period of the portfolio widget (WidgetDaten.ZEIT_*).
    fun periodFor(c: Context, id: Int): String = readFrom(c, id, "zeitraum") ?: WidgetDaten.ZEIT_HEUTE
    fun setWidgetPeriod(c: Context, id: Int, zeit: String) = writeOut(c, id, "zeitraum", zeit)

    // Portfolio and Top & Flop without amounts, only percent.
    fun showsPercentOnly(c: Context, id: Int): Boolean = readFrom(c, id, "nurProzent") == "1"
    fun setPercentOnly(c: Context, id: Int, an: Boolean) = writeOut(c, id, "nurProzent", if (an) "1" else null)

    // Lists and single security: daily change as amount instead of percent.
    fun amountFor(c: Context, id: Int): Boolean = readFrom(c, id, "betrag") == "1"
    fun setShowsAmount(c: Context, id: Int, an: Boolean) = writeOut(c, id, "betrag", if (an) "1" else null)

    // Since 0.88 (fine-tuning of the values widget): badge of the change (text, capsule, solid fill), metric of the row,
    // sparkline per row and marker of the session (pre-market, after-hours) behind the name.
    const val ABZEICHEN_KAPSEL = "kapsel"
    const val ABZEICHEN_VOLL = "voll"
    fun widgetBadge(c: Context, id: Int): String = readFrom(c, id, "abzeichen").orEmpty()
    fun setWidgetBadge(c: Context, id: Int, wahl: String) = writeOut(c, id, "abzeichen", wahl)

    const val KENNZAHL_PROZENT = "prozent"
    const val KENNZAHL_KURS = "kurs"
    const val KENNZAHL_BEIDE = "beide"
    const val KENNZAHL_WERT = "wert"
    fun metricOf(c: Context, id: Int): String = readFrom(c, id, "kennzahl").orEmpty()
    fun setWidgetMetric(c: Context, id: Int, wahl: String) = writeOut(c, id, "kennzahl", wahl)

    fun showsSparkline(c: Context, id: Int): Boolean = readFrom(c, id, "sparlinie") == "1"
    fun setSparkline(c: Context, id: Int, an: Boolean) = writeOut(c, id, "sparlinie", if (an) "1" else null)
    fun showsExtendedHours(c: Context, id: Int): Boolean = readFrom(c, id, "erweitert") == "1"
    fun setExtendedHours(c: Context, id: Int, an: Boolean) = writeOut(c, id, "erweitert", if (an) "1" else null)

    // Whether a values widget shows sparklines (then the app loads the intraday histories of the securities)
    fun isSparklineOn(): Boolean {
        val c = Plattform.kontext
        return ids(c, WerteWidget::class.java).any { showsSparkline(c, it) }
    }

    // Own list of the „Werte“ widget (symbols in order) and its name.
    fun listOfItems(c: Context, id: Int): List<String> = readFrom(c, id, "liste")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    fun setWidgetSymbolList(c: Context, id: Int, symbole: List<String>) = writeOut(c, id, "liste", symbole.distinct().joinToString(","))
    fun name(c: Context, id: Int): String = readFrom(c, id, "name").orEmpty()
    fun setWidgetName(c: Context, id: Int, name: String) = writeOut(c, id, "name", name.trim().take(40))

    // Order list by daily change.
    fun sortiert(c: Context, id: Int): Boolean = readFrom(c, id, "sortiert") == "1"
    fun setSorted(c: Context, id: Int, an: Boolean) = writeOut(c, id, "sortiert", if (an) "1" else null)

    // Sentiment barometer of the widget (WidgetDaten.STIMMUNG_*).
    // A new widget shows the overall sentiment (0.76).
    fun widgetBarometerKey(c: Context, id: Int): String = WidgetWahl.moodOf(readFrom(c, id, "barometer"))

    // Runs once at the first process start of the new version (TryfolioApp.onCreate), that is before a newly created
    // widget is drawn. 0.77 resets widgets that 0.76 hard-set to US stocks to the overall sentiment.
    fun migrateLegacyBarometer(c: Context) {
        val a = widgetPrefs(c)
        if (a.getBoolean("barometer077", false)) return
        val e = a.edit().putBoolean("barometer077", true).putBoolean("barometer076", true)
        for (id in ids(c, StimmungWidget::class.java)) WidgetWahl.migration077(a.getString("barometer_$id", null))?.let { e.putString("barometer_$id", it) }
        e.apply()
    }
    fun setBarometer(c: Context, id: Int, schluessel: String) = writeOut(c, id, "barometer", schluessel)

    // Coloring (GlobusModus.name) and view center (MITTEN) of the „Globus“ widget (0.69).
    fun globeMode(c: Context, id: Int): GlobusModus =
        readFrom(c, id, "globusModus")?.let { n -> GlobusModus.entries.firstOrNull { it.name == n } } ?: GlobusModus.BOERSE
    fun setGlobeMode(c: Context, id: Int, modus: GlobusModus) = writeOut(c, id, "globusModus", modus.name)
    val MITTEN = listOf("europa" to (12.0 to 42.0), "amerika" to (-80.0 to 15.0), "asien" to (95.0 to 30.0))
    fun globeCenter(c: Context, id: Int): String = readFrom(c, id, "globusMitte")?.takeIf { k -> MITTEN.any { it.first == k } } ?: "europa"
    fun setGlobeCenter(c: Context, id: Int, mitte: String) {
        writeOut(c, id, "globusMitte", mitte)
        writeOut(c, id, "globusDreh", null)
    }

    // Rotation of the globe in degrees after taps on the left and right side (0.76), added to the view center of the choice.
    fun globeRotation(c: Context, id: Int): Int = WidgetWahl.rotationFrom(readFrom(c, id, "globusDreh"))
    fun setGlobeRotation(c: Context, id: Int, grad: Int) = writeOut(c, id, "globusDreh", grad.takeIf { it != 0 }?.toString())
    fun rotateGlobe(c: Context, id: Int, richtung: Int) {
        if (kindFor(c, id) != ART_GLOBUS) return
        setGlobeRotation(c, id, WidgetWahl.rotateFurther(globeRotation(c, id), richtung))
        drawAll(c, id)
    }

    // Colorings of all globe widgets, so that the app only loads these values.
    fun globeModes(): Set<String> {
        val c = Plattform.kontext
        return ids(c, GlobusWidget::class.java).mapTo(HashSet()) { globeMode(c, it).name }
    }

    // Content of the news widget (WidgetDaten.NEWS_*), since 5.94.
    fun widgetNewsKind(c: Context, id: Int): String = readFrom(c, id, "news") ?: WidgetDaten.NEWS_DEPOT
    fun setWidgetNewsKind(c: Context, id: Int, art: String) = writeOut(c, id, "news", art)

    // Source and period of the heatmap widget (0.68): HeatmapQuelle or index key, period as index into HEATMAP_ZEITRAEUME.
    fun heatmapSource(c: Context, id: Int): String = readFrom(c, id, "heatmapQuelle") ?: HeatmapQuelle.MARKT
    fun setHeatmapSource(c: Context, id: Int, quelle: String) = writeOut(c, id, "heatmapQuelle", quelle)
    fun heatmapPeriod(c: Context, id: Int): Int = readFrom(c, id, "heatmapZeit")?.toIntOrNull()?.coerceIn(0, 5) ?: 0
    fun setHeatmapPeriod(c: Context, id: Int, zeitraum: Int) = writeOut(c, id, "heatmapZeit", zeitraum.coerceIn(0, 5).toString())

    // Source and period of all heatmap widgets, so that the app only loads these heatmaps.
    fun heatmapSelection(): List<Pair<String, Int>> {
        val c = Plattform.kontext
        return ids(c, HeatmapWidget::class.java).map { heatmapSource(c, it) to heatmapPeriod(c, it) }.distinct()
    }

    // Chosen contents of all news widgets; except for NEWS_DEPOT the app loads the feeds for them (0.68).
    fun newsKinds(): Set<String> {
        val c = Plattform.kontext
        return ids(c, NewsWidget::class.java).mapTo(HashSet()) { widgetNewsKind(c, it) }
    }

    // Title, note for an empty list and headlines of a news widget per content (0.68)
    private fun newsWidgetTitle(d: WidgetDaten?, art: String): String? = when (art) {
        WidgetDaten.NEWS_DEPOT -> d?.titelNews
        WidgetDaten.NEWS_WICHTIG -> d?.titelNewsWichtig
        else -> d?.newsListenTitel?.get(art)
    }?.ifBlank { null }

    private fun newsWidgetNote(d: WidgetDaten, art: String): String = when (art) {
        WidgetDaten.NEWS_DEPOT -> d.newsHinweis
        WidgetDaten.NEWS_WICHTIG -> d.newsWichtigHinweis
        else -> if (art in d.newsListen) d.newsListenKeine else d.newsListenLaedt
    }

    private fun newsWidgetItems(d: WidgetDaten, art: String): List<WidgetNachricht> = when (art) {
        WidgetDaten.NEWS_DEPOT -> d.news
        WidgetDaten.NEWS_WICHTIG -> d.newsWichtig
        else -> d.newsListen[art].orEmpty()
    }

    // Whether a sentiment widget shows this barometer (5.95).
    fun isBarometerChosen(schluessel: String): Boolean {
        val c = Plattform.kontext
        return ids(c, StimmungWidget::class.java).any { widgetBarometerKey(c, it).let { b -> b == schluessel || b == WidgetDaten.STIMMUNG_ALLE } }
    }

    // Four targets of the quick access (from WidgetDaten.SCHNELL_AUSWAHL); otherwise four fixed targets.
    fun quickTargets(c: Context, id: Int): List<String> {
        val l = readFrom(c, id, "schnell")?.split(',')?.map { it.trim() }?.filter { it in WidgetDaten.SCHNELL_AUSWAHL }?.distinct().orEmpty()
        return (l + WidgetDaten.SCHNELL_ZIELE.filter { it !in l }).take(4)
    }
    fun setQuickTargets(c: Context, id: Int, ziele: List<String>) = writeOut(c, id, "schnell", ziele.distinct().take(4).joinToString(","))

    // The symbols chosen in single-security widgets (for prices and intraday histories).
    fun singleWidgetSymbols(): List<String> {
        val c = Plattform.kontext
        return ids(c, EinzelwertWidget::class.java).toList().mapNotNull { singleSymbol(c, it) }.distinct()
    }

    // Symbols of all own lists (for prices).
    fun listWidgetSymbols(): List<String> {
        val c = Plattform.kontext
        return ids(c, WerteWidget::class.java).filter { quelle(c, it) == QUELLE_LISTE }.flatMap { listOfItems(c, it) }.distinct()
    }

    // Periods that portfolio widgets show (for histories).
    fun portfolioPeriods(): Set<String> {
        val c = Plattform.kontext
        return ids(c, DepotWidget::class.java).map { periodFor(c, it) }.toSet()
    }

    // Delete settings of removed widgets.
    fun forgetAll(c: Context, ids: IntArray) {
        val e = widgetPrefs(c).edit()
        ids.forEach { id -> EINSTELLUNGEN.forEach { e.remove("${it}_$id") } }
        e.apply()
    }

    // ------------------------------------------------------------ Preview images (test)

    // In preview mode every kind has exactly one imaginary widget (own id, defaults instead of settings), so that the app
    // loads all contents and every view arises without a home screen. Only for the test of the preview images.
    @Volatile private var vorschau = false
    private const val VORSCHAU_BASIS = -7000

    fun setPreviewMode(an: Boolean) { vorschau = an }

    // Width (dp) of the preview image currently being created; the rows of the lists align their columns to it.
    @Volatile private var vorschauBreite = 0

    private fun previewId(klasse: Class<*>): Int = VORSCHAU_BASIS - KLASSEN.keys.indexOf(klasse)

    private fun previewKind(id: Int): String? = if (vorschau && id <= VORSCHAU_BASIS) KLASSEN.values.elementAtOrNull(VORSCHAU_BASIS - id) else null

    // Defaults of the imaginary widget: news “important” as when creating from the app, for signals, volatility and warning signs one security.
    private fun previewDefault(id: Int, name: String): String? = when (name) {
        "variante" -> "AAPL".takeIf { previewKind(id) in setOf(ART_SIGNALE, ART_VOLATILITAET, ART_WARNZEICHEN) }
        "news" -> WidgetDaten.NEWS_WICHTIG
        else -> null
    }

    fun previewClasses(): List<Class<*>> = KLASSEN.keys.toList()

    // View of the kind at size breite x hoehe (dp) with the defaults; first setPreviewMode(true).
    fun previewView(c: Context, klasse: Class<*>, d: WidgetDaten?, breite: Int, hoehe: Int): RemoteViews? {
        val art = KLASSEN[klasse] ?: return null
        vorschauBreite = breite
        return viewFor(c, art, previewId(klasse), d, breite, hoehe)
    }

    // Rows of the scrollable lists (securities, markets, news) for the preview image.
    fun previewRows(c: Context, klasse: Class<*>, d: WidgetDaten?): List<RemoteViews> {
        val art = KLASSEN[klasse] ?: return emptyList()
        val id = previewId(klasse)
        return listContent(c, id, art, d).map { rowViews(c, id, it) }
    }

    // ------------------------------------------------------------ Background and font

    private class Stil(val grund: Int, val schrift: Int, val schrift2: Int, val schrift3: Int, val kurs: Int, val trenner: Int, val hoch: Int, val runter: Int)

    private fun widgetStyle(c: Context, id: Int): Stil {
        val dunkel = usesDarkText(c, id)
        val grund = when (groundFor(c, id)) {
            GRUND_LEER -> R.drawable.widget_grund_leer
            GRUND_HALB -> if (dunkel) R.drawable.widget_grund_hell_halb else R.drawable.widget_grund_dunkel_halb
            else -> if (dunkel) R.drawable.widget_grund_hell else R.drawable.widget_hintergrund
        }
        return if (dunkel) {
            Stil(grund, 0xFF141416.toInt(), 0xB3141416.toInt(), 0x8C141416.toInt(), 0xD9141416.toInt(), 0x33141416, 0xFF1B873F.toInt(), 0xFFD92633.toInt())
        } else {
            Stil(grund, 0xFFFFFFFF.toInt(), 0xB3FFFFFF.toInt(), 0x80FFFFFF.toInt(), 0xD9FFFFFF.toInt(), 0x33FFFFFF, HOCH, RUNTER)
        }
    }

    private fun setWidgetBackground(v: RemoteViews, s: Stil) = v.setInt(R.id.widget_wurzel, "setBackgroundResource", s.grund)

    private fun colorFor(v: RemoteViews, farbe: Int, vararg ids: Int) = ids.forEach { v.setTextColor(it, farbe) }

    // ------------------------------------------------------------ Drawing

    internal val hintergrund = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun drawAll(c: Context) {
        if (vorschau) return
        val m = AppWidgetManager.getInstance(c) ?: return
        val d = loadFrom(c)
        for ((klasse, art) in KLASSEN) for (id in ids(c, klasse)) {
            runCatching { m.updateAppWidget(id, viewFor(c, m, art, id, d)) }
            if (art in LISTEN) runCatching { refreshList(m, id) }
        }
    }

    // [0.84 B12 Nr. 7] Draw only the requested widgets of this class (for AppWidgetProvider.onUpdate).
    fun drawAll(c: Context, klasse: Class<*>, appWidgetIds: IntArray) {
        if (vorschau || appWidgetIds.isEmpty()) return
        val art = KLASSEN[klasse] ?: return
        val m = AppWidgetManager.getInstance(c) ?: return
        val d = loadFrom(c)
        for (id in appWidgetIds) {
            runCatching { m.updateAppWidget(id, viewFor(c, m, art, id, d)) }
            if (art in LISTEN) runCatching { refreshList(m, id) }
        }
    }

    // After a changed size or setting.
    fun drawAll(c: Context, id: Int) {
        if (vorschau) return
        val m = AppWidgetManager.getInstance(c) ?: return
        val art = kindFor(c, id) ?: return
        runCatching { m.updateAppWidget(id, viewFor(c, m, art, id, loadFrom(c))) }
        if (art in LISTEN) runCatching { refreshList(m, id) }
    }

    @Suppress("DEPRECATION")
    private fun refreshList(m: AppWidgetManager, id: Int) = m.notifyAppWidgetViewDataChanged(id, R.id.widget_liste)

    // Size in dp (portrait: smallest width, largest height); 0 if the home screen reports nothing.
    private fun sizeFor(m: AppWidgetManager, id: Int): Pair<Int, Int> {
        val o: Bundle = runCatching { m.getAppWidgetOptions(id) }.getOrNull() ?: return 0 to 0
        // From Android 12 the home screen reports the real sizes per orientation; otherwise fitXY distorts images like the globe
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            @Suppress("DEPRECATION")
            val liste = runCatching { o.getParcelableArrayList<android.util.SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES) }.getOrNull()
            if (!liste.isNullOrEmpty()) {
                val hoch = android.content.res.Resources.getSystem().configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
                val g = if (hoch) liste.maxByOrNull { it.height / it.width.coerceAtLeast(1f) } else liste.maxByOrNull { it.width / it.height.coerceAtLeast(1f) }
                if (g != null && g.width > 0f && g.height > 0f) return g.width.toInt() to g.height.toInt()
            }
        }
        return o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) to o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
    }

    private fun viewFor(c: Context, m: AppWidgetManager, art: String, id: Int, d: WidgetDaten?): RemoteViews {
        val (b, h) = sizeFor(m, id)
        return viewFor(c, art, id, d, if (b > 0) b else 180, if (h > 0) h else 110)
    }

    private fun viewFor(c: Context, art: String, id: Int, d: WidgetDaten?, breite: Int, hoehe: Int): RemoteViews {
        val s = widgetStyle(c, id)
        return when (art) {
            ART_DEPOT -> portfolioOf(c, d, id, s, breite, hoehe)
            ART_WERTE, ART_MAERKTE, ART_NEWS -> listOfItems(c, d, art, id, s)
            ART_EINZEL -> singleStockViews(c, d, id, s, breite, hoehe)
            ART_MOVER -> moverViews(c, d, id, s, breite, hoehe)
            ART_DIVIDENDEN -> dividendsOf(c, d, s, hoehe)
            ART_STIMMUNG -> moodOf(c, d, id, s, breite, hoehe)
            ART_HEATMAP -> heatmapFor(c, d, id, s, breite, hoehe)
            ART_GLOBUS -> globeViews(c, d, id, s, breite, hoehe)
            in WidgetKarten.ARTEN -> cardOf(c, d, art, id, s, breite, hoehe)
            else -> quickLinkViews(c, d, id, s, breite, hoehe)
        }.also { v ->
            if (art != ART_SCHNELL) runCatching { v.setOnClickPendingIntent(R.id.widget_stand, reloadIntent(c)) }
            if (art != ART_SCHNELL && !showsSubtitle(c, id)) {
                val pflicht = requiredSource(c, id, art)
                if (pflicht != null) v.setTextViewText(R.id.widget_stand, pflicht) else v.setViewVisibility(R.id.widget_stand, View.GONE)
            }
        }
    }

    // Tap on the status line: fetch prices immediately in the background without opening the app.
    private fun reloadIntent(c: Context): PendingIntent {
        val i = Intent(c, DepotWidget::class.java).setAction(NEU_LADEN)
        return PendingIntent.getBroadcast(c, 1, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    // Tap on title or value: swap amount and percent, only for this widget.
    private fun toggleIt(c: Context, art: String, id: Int): PendingIntent {
        val i = Intent(c, classFor(art) ?: DepotWidget::class.java).setAction(UMSCHALTEN)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .setData(Uri.parse("tryfolio-widget://umschalten/$id"))
        return PendingIntent.getBroadcast(c, id, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    // Tap on the left (-1, to the west) or right side (+1, to the east) of the globe: rotate this widget by 30 degrees.
    private fun globeRotateIntent(c: Context, id: Int, richtung: Int): PendingIntent {
        val i = Intent(c, GlobusWidget::class.java).setAction(GLOBUS_DREHEN)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(EXTRA_RICHTUNG, richtung)
            .setData(Uri.parse("tryfolio-widget://globus/$id/$richtung"))
        return PendingIntent.getBroadcast(c, id * 2 + (if (richtung < 0) 0 else 1), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    // Carry out the toggle and redraw the widget.
    fun toggleIt(c: Context, id: Int) {
        when (kindFor(c, id)) {
            ART_DEPOT, ART_MOVER -> setPercentOnly(c, id, !showsPercentOnly(c, id))
            ART_WERTE, ART_MAERKTE, ART_EINZEL -> setShowsAmount(c, id, !amountFor(c, id))
            else -> return
        }
        drawAll(c, id)
    }

    // One-off check immediately, in addition to the regular one.
    fun loadNow(c: Context) {
        if (!isAvailableNow(c)) return
        val auftrag = androidx.work.OneTimeWorkRequestBuilder<WidgetPruefung>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(c).enqueueUniqueWork("widgets-jetzt", androidx.work.ExistingWorkPolicy.REPLACE, auftrag)
    }

    // Opens the app, with ziel directly the matching page. Own address per target, so that Android keeps the intents apart.
    private fun openResource(c: Context, ziel: String?): PendingIntent {
        val i = Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (!ziel.isNullOrBlank()) {
            i.putExtra(ZIEL, ziel)
            i.data = Uri.parse("tryfolio-widget://ziel/" + Uri.encode(ziel))
        }
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    // Template for taps on list rows: the row adds target and address. Must be mutable, otherwise
    // Android does not take over the row's details; the target is fixed to the app.
    private fun listPendingTemplate(c: Context): PendingIntent {
        val i = Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val veraenderbar = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getActivity(c, 2, i, veraenderbar or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    // Details of a list row for the template.
    fun rowTargetIntent(ziel: String): Intent =
        Intent().putExtra(ZIEL, ziel).setData(Uri.parse("tryfolio-widget://ziel/" + Uri.encode(ziel)))

    private val ZEILEN = intArrayOf(R.id.zeile1, R.id.zeile2, R.id.zeile3, R.id.zeile4, R.id.zeile5, R.id.zeile6)
    private val NAMEN = intArrayOf(R.id.name1, R.id.name2, R.id.name3, R.id.name4, R.id.name5, R.id.name6)
    private val KURSE = intArrayOf(R.id.kurs1, R.id.kurs2, R.id.kurs3, R.id.kurs4, R.id.kurs5, R.id.kurs6)
    private val PROZENT = intArrayOf(R.id.proz1, R.id.proz2, R.id.proz3, R.id.proz4, R.id.proz5, R.id.proz6)

    // Fill rows from ab with liste, at most anzahl. The rest stays hidden.
    private fun linesFor(
        c: Context, v: RemoteViews, s: Stil, liste: List<WidgetWert>, ab: Int, bis: Int, anzahl: Int,
        mitProzent: Boolean = true, ohneKurs: Boolean = false,
    ) {
        for (i in ab until bis) {
            val w = liste.getOrNull(i - ab)?.takeIf { i - ab < anzahl }
            if (w == null) { v.setViewVisibility(ZEILEN[i], View.GONE); continue }
            v.setViewVisibility(ZEILEN[i], View.VISIBLE)
            v.setTextViewText(NAMEN[i], w.name)
            v.setTextViewText(KURSE[i], if (ohneKurs) "" else WidgetSpalten.asFixed(w.kurs))
            v.setTextColor(NAMEN[i], s.schrift)
            v.setTextColor(KURSE[i], s.kurs)
            if (mitProzent) {
                v.setTextViewText(PROZENT[i], WidgetSpalten.asFixed(w.aenderung))
                v.setTextColor(PROZENT[i], if (w.hoch) s.hoch else s.runter)
            }
            v.setOnClickPendingIntent(ZEILEN[i], openResource(c, w.ziel))
        }
    }

    private fun noteFor(v: RemoteViews, s: Stil, text: String) {
        v.setViewVisibility(R.id.widget_hinweis, if (text.isBlank()) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.widget_hinweis, text)
        v.setTextColor(R.id.widget_hinweis, s.schrift2)
    }

    // Rows that fit into hoehe dp: about 22 dp per row after title, status and margin (rest).
    private fun rowsFor(hoehe: Int, rest: Int, max: Int): Int = ((hoehe - rest) / 22).coerceIn(1, max)

    // At most about 500 x 160 pixels (around 300 KB), because Android passes the image through a connection of about 1 MB.
    // The widget stretches it to its size.
    private fun curveFor(c: Context, werte: List<Double>, farbe: Int, breiteDp: Int, hoeheDp: Int): Bitmap? {
        val v = werte.filter { it.isFinite() }
        if (v.size < 2) return null
        val dichte = c.resources.displayMetrics.density.coerceAtMost(2f)
        val b = (breiteDp * dichte).toInt().coerceIn(40, 500)
        val h = (hoeheDp * dichte).toInt().coerceIn(20, 160)
        val bild = Bitmap.createBitmap(b, h, Bitmap.Config.ARGB_8888)
        val leinwand = Canvas(bild)
        val min = v.min()
        val spanne = (v.max() - min).takeIf { it > 0 } ?: 1.0
        val rand = 2f * dichte
        val linie = Path()
        v.forEachIndexed { i, wert ->
            val x = i.toFloat() / (v.size - 1) * (b - 1)
            val y = rand + (1f - ((wert - min) / spanne).toFloat()) * (h - 2 * rand)
            if (i == 0) linie.moveTo(x, y) else linie.lineTo(x, y)
        }
        val flaeche = Path(linie).apply { lineTo((b - 1).toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close() }
        leinwand.drawPath(flaeche, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(), (farbe and 0x00FFFFFF) or 0x40000000, farbe and 0x00FFFFFF, Shader.TileMode.CLAMP)
        })
        leinwand.drawPath(linie, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.8f * dichte
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = farbe
        })
        return bild
    }

    // Show the price line if the widget is tall enough (from about two rows) and a history is there.
    private fun setSparklineImage(c: Context, v: RemoteViews, werte: List<Double>, farbe: Int, breite: Int, hoehe: Int) {
        val bild = if (hoehe >= 100) curveFor(c, werte, farbe, breite - 28, (hoehe - 96).coerceIn(24, 120)) else null
        if (bild == null) { v.setViewVisibility(R.id.widget_kurve, View.GONE); return }
        v.setImageViewBitmap(R.id.widget_kurve, bild)
        v.setViewVisibility(R.id.widget_kurve, View.VISIBLE)
    }

    // With app lock: lock and note instead of amounts (applies to all widgets with values).
    private fun isBlocked(d: WidgetDaten?): Boolean = d?.gesperrt == true

    private fun portfolioOf(c: Context, d: WidgetDaten?, id: Int, s: Stil, breite: Int, hoehe: Int): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_depot)
        setWidgetBackground(v, s)
        colorFor(v, s.schrift, R.id.widget_wert)
        colorFor(v, s.schrift3, R.id.widget_stand)
        v.setOnClickPendingIntent(R.id.widget_wurzel, openResource(c, null))
        v.setOnClickPendingIntent(R.id.widget_wert, toggleIt(c, ART_DEPOT, id))
        // If the chosen period is missing (history not yet loaded), the widget shows today's instead of only the value
        val gewaehlt = periodFor(c, id)
        val zeit = if (d?.depotZeitraeume?.containsKey(gewaehlt) == false && d.depotZeitraeume.containsKey(WidgetDaten.ZEIT_HEUTE)) WidgetDaten.ZEIT_HEUTE else gewaehlt
        val z = d?.depotZeitraeume?.get(zeit)
        val nurProzent = showsPercentOnly(c, id)
        val skala = c.resources.configuration.fontScale
        // The large amount always has a currency sign and never wraps; if it does not fit, it comes without decimals
        val betrag = if (d == null) "" else WidgetSpalten.chooseAmountLabel(listOf(d.depotWert, d.depotWertKurz), breite, 22f, skala)
        v.setViewVisibility(R.id.widget_aenderung2, View.GONE)
        when {
            d == null -> {
                v.setTextViewText(R.id.widget_wert, "–")
                v.setTextViewText(R.id.widget_aenderung, c.getString(R.string.widget_oeffnen))
                v.setTextColor(R.id.widget_aenderung, s.schrift2)
            }
            isBlocked(d) -> {
                v.setTextViewText(R.id.widget_wert, "🔒")
                v.setTextViewText(R.id.widget_aenderung, d.hinweis)
                v.setTextColor(R.id.widget_aenderung, s.schrift2)
            }
            z == null -> {
                v.setTextViewText(R.id.widget_wert, if (nurProzent) "–" else betrag)
                v.setTextViewText(R.id.widget_aenderung, "")
            }
            nurProzent -> {
                // Percent only: no amounts, the large number is the change
                v.setTextViewText(R.id.widget_wert, WidgetSpalten.asFixed(z.prozent))
                v.setTextColor(R.id.widget_wert, if (z.hoch) s.hoch else s.runter)
                v.setTextViewText(R.id.widget_aenderung, z.titel)
                v.setTextColor(R.id.widget_aenderung, s.schrift2)
            }
            else -> {
                v.setTextViewText(R.id.widget_wert, betrag)
                // Amount and percent with separator in one line if both fit, otherwise below each other; never a loose separator
                val a = WidgetSpalten.changeOf(z.betrag, z.prozent, breite, skala)
                val farbe = if (z.hoch) s.hoch else s.runter
                v.setTextViewText(R.id.widget_aenderung, a.erste)
                v.setTextColor(R.id.widget_aenderung, farbe)
                if (a.zweite.isNotEmpty()) {
                    v.setViewVisibility(R.id.widget_aenderung2, View.VISIBLE)
                    v.setTextViewText(R.id.widget_aenderung2, a.zweite)
                    v.setTextColor(R.id.widget_aenderung2, farbe)
                }
            }
        }
        val offen = d != null && !isBlocked(d) && z != null
        setSparklineImage(c, v, if (offen) z!!.kurve else emptyList(), if (z?.hoch != false) s.hoch else s.runter, breite, hoehe)
        // The period is in front of the status as long as it is not “today”
        v.setTextViewText(R.id.widget_stand, listOfNotNull(z?.titel?.takeIf { gewaehlt != WidgetDaten.ZEIT_HEUTE }, d?.stand?.ifBlank { null }).joinToString("  "))
        return v
    }

    // Securities, markets and news: title, scrollable list (WidgetListenDienst), note for an empty list, status.
    private fun listOfItems(c: Context, d: WidgetDaten?, art: String, id: Int, s: Stil): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_liste)
        setWidgetBackground(v, s)
        colorFor(v, s.schrift3, R.id.widget_stand)
        v.setOnClickPendingIntent(R.id.widget_wurzel, openResource(c, if (art == ART_NEWS) "news" else null))
        val titel = when (art) {
            ART_MAERKTE -> d?.titelMaerkte?.ifBlank { null } ?: c.getString(R.string.widget_maerkte_name)
            ART_NEWS -> newsWidgetTitle(d, widgetNewsKind(c, id)) ?: c.getString(R.string.widget_news_name)
            else -> when (quelle(c, id)) {
                QUELLE_LISTE -> name(c, id).ifBlank { null } ?: d?.titelWerte?.ifBlank { null } ?: c.getString(R.string.widget_werte_name)
                QUELLE_DEPOT -> d?.titelBestand?.ifBlank { null } ?: c.getString(R.string.widget_werte_name)
                else -> d?.titelWerte?.ifBlank { null } ?: c.getString(R.string.widget_werte_name)
            }
        }
        val dienst = Intent(c, WidgetListenDienst::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        dienst.data = Uri.parse(dienst.toUri(Intent.URI_INTENT_SCHEME))
        // Preview images fill the list themselves (previewRows); without a home screen there is no list service
        if (!vorschau) {
            @Suppress("DEPRECATION")
            v.setRemoteAdapter(R.id.widget_liste, dienst)
            v.setPendingIntentTemplate(R.id.widget_liste, listPendingTemplate(c))
        }
        v.setEmptyView(R.id.widget_liste, R.id.widget_hinweis)
        val leer = listContent(c, id, art, d).isEmpty()
        v.setTextViewText(R.id.widget_hinweis, when {
            d == null -> c.getString(R.string.widget_oeffnen)
            isBlocked(d) -> d.hinweis
            !leer -> ""
            art == ART_NEWS -> newsWidgetNote(d, widgetNewsKind(c, id))
            art == ART_MAERKTE -> c.getString(R.string.widget_oeffnen)
            quelle(c, id) == QUELLE_DEPOT -> d.bestandHinweis
            quelle(c, id) == QUELLE_LISTE && listOfItems(c, id).isEmpty() -> c.getString(R.string.widget_liste_leer)
            else -> d.hinweis
        })
        v.setTextColor(R.id.widget_hinweis, s.schrift2)
        // Without a title row: name of the own list and content of the news are in front of the status
        val kopf = when {
            art == ART_NEWS -> titel
            art != ART_MAERKTE && quelle(c, id) == QUELLE_LISTE -> name(c, id).ifBlank { null }
            else -> null
        }
        v.setTextViewText(R.id.widget_stand, if (d != null && !isBlocked(d) && !leer) listOfNotNull(kopf, d.stand.ifBlank { null }).joinToString("  ") else "")
        return v
    }

    // One row of the scrollable lists: a security or a headline.
    sealed interface Listenzeile {
        // mitKurs false: the width is not enough for price and whole names, the price column is dropped in the whole list
        // mitKurve false: the same for the sparkline (it would otherwise fall into a word of the name)
        data class Wert(val w: WidgetWert, val mitKurs: Boolean = true, val mitKurve: Boolean = true) : Listenzeile
        data class Nachricht(val n: WidgetNachricht) : Listenzeile
    }

    // Content of a widget's list, ordered as set.
    fun listContent(c: Context, id: Int, art: String?, d: WidgetDaten?): List<Listenzeile> {
        if (d == null || isBlocked(d)) return emptyList()
        if (art == ART_NEWS) {
            // Only items that fit completely into the height including their source line; a half one at the edge is left out
            val alle = newsWidgetItems(d, widgetNewsKind(c, id))
            val m = AppWidgetManager.getInstance(c)
            val (b, h) = if (m == null) 0 to 0 else sizeFor(m, id)
            val n = if (b > 0 && h > 0) WidgetKarten.newsRowCount(alle.map { it.titel }, b, h, c.resources.configuration.fontScale) else alle.size
            return alle.take(n).map { Listenzeile.Nachricht(it) }
        }
        val werte = when {
            art == ART_MAERKTE -> d.maerkte
            quelle(c, id) == QUELLE_DEPOT -> d.bestand
            quelle(c, id) == QUELLE_LISTE -> listOfItems(c, id).mapNotNull { d.listenWerte[it] }
            else -> d.werte
        }
        val geordnet = WidgetDaten.putInOrder(werte, art != ART_MAERKTE && sortiert(c, id))
        val breite = if (vorschau && id <= VORSCHAU_BASIS) vorschauBreite else AppWidgetManager.getInstance(c)?.let { sizeFor(it, id).first } ?: 0
        val betraege = amountFor(c, id)
        val namen = geordnet.map { it.name }
        // The column next to the change: the market cap for the metric „Boersenwert“, otherwise the price
        val kurse = geordnet.map { if (metricOf(c, id) == KENNZAHL_WERT) it.boersenwert.ifBlank { "–" } else it.kurs }
        val aenderungen = geordnet.map { if (betraege && it.betrag.isNotBlank()) it.betrag else it.aenderung }
        val skala = c.resources.configuration.fontScale
        val spar = showsSparkline(c, id)
        val mitKurs = WidgetSpalten.isPriceVisible(namen, kurse, aenderungen, breite, skala, if (spar) WidgetSpalten.KURVE else 0f)
        val mitKurve = !spar || WidgetSpalten.isCurveVisible(namen, kurse, aenderungen, breite, skala, mitKurs)
        return geordnet.map { Listenzeile.Wert(it, mitKurs, mitKurve) }
    }

    // One list row as a view (for WidgetListenDienst).
    fun rowViews(c: Context, id: Int, z: Listenzeile): RemoteViews {
        val s = widgetStyle(c, id)
        return when (z) {
            is Listenzeile.Wert -> RemoteViews(c.packageName, R.layout.widget_listenzeile).apply {
                val w = z.w
                val kz = metricOf(c, id)
                setTextViewText(R.id.zeile_name, if (showsExtendedHours(c, id) && w.marke.isNotBlank()) w.name + "  " + w.marke else w.name)
                // Metric of the row: without a choice as before (price, if it fits, and change)
                val kursSpalte = when (kz) {
                    KENNZAHL_PROZENT, KENNZAHL_KURS -> ""
                    // If no whole word fits next to the name, the column is dropped (mitKurs), the name never wraps in the middle of a word
                    KENNZAHL_BEIDE -> if (z.mitKurs) w.kurs else ""
                    KENNZAHL_WERT -> if (z.mitKurs) w.boersenwert.ifBlank { "–" } else ""
                    else -> if (z.mitKurs) w.kurs else ""
                }
                val nurKurs = kz == KENNZAHL_KURS
                val rechts = if (nurKurs) w.kurs else if (amountFor(c, id) && w.betrag.isNotBlank()) w.betrag else w.aenderung
                setTextViewText(R.id.zeile_kurs, WidgetSpalten.asFixed(kursSpalte))
                setViewVisibility(R.id.zeile_kurs, if (kursSpalte.isNotBlank()) View.VISIBLE else View.GONE)
                setTextViewText(R.id.zeile_proz, WidgetSpalten.asFixed(rechts))
                setTextColor(R.id.zeile_name, s.schrift)
                setTextColor(R.id.zeile_kurs, s.kurs)
                // Badge: change as text, tinted capsule or solid area (not for the pure price)
                val abz = if (nurKurs) "" else widgetBadge(c, id)
                val hell = usesDarkText(c, id)
                when {
                    nurKurs -> { setTextColor(R.id.zeile_proz, s.schrift); setInt(R.id.zeile_proz, "setBackgroundResource", 0) }
                    abz == ABZEICHEN_VOLL -> {
                        setTextColor(R.id.zeile_proz, if (hell) 0xFFFFFFFF.toInt() else 0xFF0B1F12.toInt())
                        setInt(R.id.zeile_proz, "setBackgroundResource", if (w.hoch) (if (hell) R.drawable.widget_abz_voll_hoch_hell else R.drawable.widget_abz_voll_hoch) else (if (hell) R.drawable.widget_abz_voll_runter_hell else R.drawable.widget_abz_voll_runter))
                    }
                    abz == ABZEICHEN_KAPSEL -> {
                        setTextColor(R.id.zeile_proz, if (w.hoch) s.hoch else s.runter)
                        setInt(R.id.zeile_proz, "setBackgroundResource", if (w.hoch) (if (hell) R.drawable.widget_abz_kapsel_hoch_hell else R.drawable.widget_abz_kapsel_hoch) else (if (hell) R.drawable.widget_abz_kapsel_runter_hell else R.drawable.widget_abz_kapsel_runter))
                    }
                    else -> { setTextColor(R.id.zeile_proz, if (w.hoch) s.hoch else s.runter); setInt(R.id.zeile_proz, "setBackgroundResource", 0) }
                }
                // Sparkline before the numbers, if the history of the day is there
                val bild = if (z.mitKurve && showsSparkline(c, id) && w.kurve.size >= 2) curveFor(c, w.kurve, if (w.hoch) s.hoch else s.runter, 132, 42) else null
                if (bild != null) { setImageViewBitmap(R.id.zeile_kurve, bild); setViewVisibility(R.id.zeile_kurve, View.VISIBLE) } else setViewVisibility(R.id.zeile_kurve, View.GONE)
                if (w.ziel.isNotBlank()) setOnClickFillInIntent(R.id.zeile, rowTargetIntent(w.ziel))
            }
            is Listenzeile.Nachricht -> RemoteViews(c.packageName, R.layout.widget_nachricht).apply {
                setTextViewText(R.id.nachricht_titel, z.n.titel)
                setTextViewText(R.id.nachricht_zeile, z.n.zeile)
                setTextColor(R.id.nachricht_titel, s.schrift)
                setTextColor(R.id.nachricht_zeile, s.schrift3)
                if (z.n.ziel.isNotBlank()) setOnClickFillInIntent(R.id.zeile, rowTargetIntent(z.n.ziel))
            }
        }
    }

    private fun singleStockViews(c: Context, d: WidgetDaten?, id: Int, s: Stil, breite: Int, hoehe: Int): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_einzel)
        setWidgetBackground(v, s)
        colorFor(v, s.schrift2, R.id.widget_titel)
        colorFor(v, s.schrift, R.id.widget_wert)
        colorFor(v, s.schrift3, R.id.widget_stand)
        val symbol = singleSymbol(c, id) ?: d?.einzelStandard.orEmpty()
        val w = d?.einzel?.get(symbol)?.takeIf { !isBlocked(d) }
        v.setOnClickPendingIntent(R.id.widget_wurzel, openResource(c, w?.ziel))
        v.setOnClickPendingIntent(R.id.widget_wert, toggleIt(c, ART_EINZEL, id))
        when {
            d == null || w == null -> {
                v.setTextViewText(R.id.widget_titel, c.getString(R.string.widget_einzel_name))
                v.setTextViewText(R.id.widget_wert, if (d != null && isBlocked(d)) "🔒" else "–")
                v.setTextViewText(R.id.widget_aenderung, if (d != null && isBlocked(d)) d.hinweis else c.getString(R.string.widget_oeffnen))
                v.setTextColor(R.id.widget_aenderung, s.schrift2)
            }
            else -> {
                v.setTextViewText(R.id.widget_titel, w.name)
                v.setTextViewText(R.id.widget_wert, w.kurs)
                v.setTextViewText(R.id.widget_aenderung, if (amountFor(c, id) && w.betrag.isNotBlank()) w.betrag else w.aenderung)
                v.setTextColor(R.id.widget_aenderung, if (w.hoch) s.hoch else s.runter)
            }
        }
        setSparklineImage(c, v, w?.kurve.orEmpty(), if (w?.hoch != false) s.hoch else s.runter, breite, hoehe)
        v.setTextViewText(R.id.widget_stand, if (w != null) d?.stand.orEmpty() else "")
        return v
    }

    private fun moverViews(c: Context, d: WidgetDaten?, id: Int, s: Stil, breite: Int, hoehe: Int): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_mover)
        setWidgetBackground(v, s)
        colorFor(v, s.schrift3, R.id.widget_stand)
        v.setInt(R.id.widget_trenner, "setBackgroundColor", s.trenner)
        v.setOnClickPendingIntent(R.id.widget_wurzel, openResource(c, null))
        val offen = d != null && !isBlocked(d)
        val gewinner = if (offen) d!!.gewinner else emptyList()
        val verlierer = if (offen) d!!.verlierer else emptyList()
        // per side as many rows as fit into the height (one to three)
        val jeSeite = (rowsFor(hoehe, 70, 6) / 2).coerceIn(1, 3)
        // If the width is not enough for price and whole names, the price column is dropped
        val sichtbar = (gewinner + verlierer).let { l ->
            WidgetSpalten.isPriceVisible(l.map { it.name }, l.map { it.kurs }, l.map { it.aenderung }, breite, c.resources.configuration.fontScale)
        }
        val ohneBetrag = showsPercentOnly(c, id) || !sichtbar
        linesFor(c, v, s, gewinner, 0, 3, jeSeite, ohneKurs = ohneBetrag)
        linesFor(c, v, s, verlierer, 3, 6, jeSeite, ohneKurs = ohneBetrag)
        v.setViewVisibility(R.id.widget_trenner, if (gewinner.isNotEmpty() && verlierer.isNotEmpty()) View.VISIBLE else View.GONE)
        noteFor(v, s, when {
            d == null -> c.getString(R.string.widget_oeffnen)
            isBlocked(d) -> d.hinweis
            else -> d.moverHinweis
        })
        v.setTextViewText(R.id.widget_stand, if (offen) d!!.stand else "")
        return v
    }

    private fun dividendsOf(c: Context, d: WidgetDaten?, s: Stil, hoehe: Int): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_dividenden)
        setWidgetBackground(v, s)
        colorFor(v, s.schrift2, R.id.widget_titel, R.id.div_erhalten_text, R.id.div_erwartet_text)
        v.setTextViewText(R.id.widget_titel, d?.titelDividenden?.ifBlank { null } ?: c.getString(R.string.widget_dividenden_name))
        colorFor(v, s.schrift, R.id.div_erhalten, R.id.div_erwartet)
        colorFor(v, s.schrift3, R.id.widget_stand)
        v.setInt(R.id.widget_trenner, "setBackgroundColor", s.trenner)
        v.setOnClickPendingIntent(R.id.widget_wurzel, openResource(c, null))
        val offen = d != null && !isBlocked(d)
        v.setTextViewText(R.id.div_erhalten_text, if (offen) d!!.divErhaltenText else "")
        v.setTextViewText(R.id.div_erhalten, if (offen) d!!.divErhalten else "🔒".takeIf { d != null } ?: "–")
        v.setTextViewText(R.id.div_erwartet_text, if (offen) d!!.divErwartetText else "")
        v.setTextViewText(R.id.div_erwartet, if (offen) d!!.divErwartet else "")
        // next payments, as many as fit below the two amounts
        val naechste = if (offen) d!!.divNaechste else emptyList()
        val platz = ((hoehe - 140) / 22).coerceIn(0, 4)
        linesFor(c, v, s, naechste, 0, 4, platz, mitProzent = false)
        v.setViewVisibility(R.id.widget_trenner, if (naechste.isNotEmpty() && platz > 0) View.VISIBLE else View.GONE)
        noteFor(v, s, when {
            d == null -> c.getString(R.string.widget_oeffnen)
            isBlocked(d) -> d.hinweis
            else -> d.divHinweis.takeIf { naechste.isEmpty() }.orEmpty()
        })
        v.setTextViewText(R.id.widget_stand, if (offen) d!!.stand else "")
        return v
    }

    // Sentiment: name of the barometer, gauge from extreme fear to extreme greed, below it value and level. With the choice
    // “Alle” (0.69) the available barometers are compactly below each other: name, level and value, colored by level;
    // as many rows as fit into the height (WidgetWahl.allMoodRows).
    private fun moodOf(c: Context, d: WidgetDaten?, id: Int, s: Stil, breite: Int, hoehe: Int): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_stimmung)
        setWidgetBackground(v, s)
        colorFor(v, s.schrift, R.id.widget_wert)
        colorFor(v, s.schrift2, R.id.widget_name)
        colorFor(v, s.schrift3, R.id.widget_stand)
        v.setOnClickPendingIntent(R.id.widget_wurzel, openResource(c, WidgetZiel.STIMMUNG))
        val wahl = widgetBarometerKey(c, id)
        val mitStand = showsSubtitle(c, id)
        val alle = if (wahl == WidgetDaten.STIMMUNG_ALLE) d?.stimmung?.let { WidgetWahl.allMoodRows(it, hoehe, mitStand) }.orEmpty() else emptyList()
        val b = if (wahl == WidgetDaten.STIMMUNG_ALLE) null else d?.stimmung?.get(wahl)
        v.setViewVisibility(R.id.widget_alle, if (alle.isNotEmpty()) View.VISIBLE else View.GONE)
        v.removeAllViews(R.id.widget_alle)
        if (alle.isNotEmpty()) {
            v.setViewVisibility(R.id.widget_name, View.GONE)
            v.setViewVisibility(R.id.widget_wert, View.GONE)
            v.setViewVisibility(R.id.widget_aenderung, View.GONE)
            v.setViewVisibility(R.id.widget_tacho, View.GONE)
            val mitStufe = WidgetWahl.showsLevelColumn(breite)
            for (e in alle) {
                val farbe = STUFEN[e.stufeNr.coerceIn(0, 4)]
                val z = RemoteViews(c.packageName, R.layout.widget_stimmung_zeile)
                z.setTextViewText(R.id.alle_name, e.titel)
                z.setTextViewText(R.id.alle_stufe, e.stufe)
                z.setViewVisibility(R.id.alle_stufe, if (mitStufe) View.VISIBLE else View.GONE)
                z.setTextViewText(R.id.alle_wert, e.wert.toString())
                z.setTextColor(R.id.alle_name, s.schrift)
                z.setTextColor(R.id.alle_stufe, farbe)
                z.setTextColor(R.id.alle_wert, farbe)
                v.addView(R.id.widget_alle, z)
            }
            v.setTextViewText(R.id.widget_stand, d?.stand.orEmpty())
            return v
        }
        // The name is always there, also without subtitle and without data
        v.setViewVisibility(R.id.widget_name, View.VISIBLE)
        v.setTextViewText(R.id.widget_name, b?.titel ?: app.tryfolio.i18n.S.sbTile(wahl).ifBlank { app.tryfolio.i18n.S.widgetStimmung })
        v.setViewVisibility(R.id.widget_wert, View.VISIBLE)
        v.setViewVisibility(R.id.widget_aenderung, View.VISIBLE)
        if (b == null) {
            v.setTextViewText(R.id.widget_wert, "–")
            v.setTextViewText(R.id.widget_aenderung, if (d == null) c.getString(R.string.widget_oeffnen) else "")
            v.setTextColor(R.id.widget_aenderung, s.schrift2)
            v.setViewVisibility(R.id.widget_tacho, View.GONE)
        } else {
            v.setTextViewText(R.id.widget_wert, b.wert.toString())
            v.setTextViewText(R.id.widget_aenderung, b.stufe)
            v.setTextColor(R.id.widget_aenderung, STUFEN[b.stufeNr.coerceIn(0, 4)])
            // A row for the name costs height: the gauge gets lower, the font stays
            gaugeBitmap(c, b.wert, s, breite - 28, (hoehe - 86).coerceIn(24, 120))?.let {
                v.setImageViewBitmap(R.id.widget_tacho, it)
                v.setViewVisibility(R.id.widget_tacho, View.VISIBLE)
            } ?: v.setViewVisibility(R.id.widget_tacho, View.GONE)
        }
        // Below the barometer source and status (only with subtitle); for the overall value the name already says everything
        v.setTextViewText(R.id.widget_stand, if (b != null) listOf(
            if (b.quelle == app.tryfolio.i18n.S.sgAnbieter) "" else b.quelle,
            d?.stand.orEmpty(),
        ).filter { it.isNotBlank() }.joinToString("\n") else "")
        return v
    }

    // Colors of the five levels from extreme fear to extreme greed.
    private val STUFEN = intArrayOf(0xFFFF3D47.toInt(), 0xFFF5A524.toInt(), 0xFF9BA1A6.toInt(), 0xFF7FD17A.toInt(), 0xFF30A46C.toInt())

    // Semicircle in five sections with a pointer at wert (0 to 100).
    private fun gaugeBitmap(c: Context, wert: Int, s: Stil, breiteDp: Int, hoeheDp: Int): Bitmap? {
        if (breiteDp <= 0 || hoeheDp <= 0) return null
        val dichte = c.resources.displayMetrics.density.coerceAtMost(2f)
        val hMax = (hoeheDp * dichte).toInt().coerceIn(30, 220)
        val b = (minOf(breiteDp * dichte, hMax * 2f)).toInt().coerceIn(60, 440)
        // Image only as tall as the arc, otherwise there is empty space above it
        val h = minOf(hMax, (b * 0.5225f).toInt() + 1)
        val bild = Bitmap.createBitmap(b, h, Bitmap.Config.ARGB_8888)
        bild.density = (dichte * 160).toInt()
        val leinwand = Canvas(bild)
        val dicke = b * 0.09f
        val r = minOf(b / 2f, h.toFloat()) - dicke / 2 - 2
        val mx = b / 2f
        val my = h - 2f - dicke / 4
        val bogen = RectF(mx - r, my - r, mx + r, my + r)
        val pinsel = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dicke; strokeCap = Paint.Cap.BUTT }
        // Sections like the levels: 0–25, 25–45, 45–55, 55–75, 75–100
        val grenzen = listOf(0, 25, 45, 55, 75, 100)
        for (i in 0 until 5) {
            pinsel.color = STUFEN[i]
            val start = 180f + grenzen[i] * 1.8f
            leinwand.drawArc(bogen, start + 0.8f, (grenzen[i + 1] - grenzen[i]) * 1.8f - 1.6f, false, pinsel)
        }
        val winkel = Math.toRadians(180.0 + wert.coerceIn(0, 100) * 1.8)
        val laenge = r - dicke * 0.9f
        val zeiger = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.schrift; strokeWidth = 2.4f * dichte; strokeCap = Paint.Cap.ROUND }
        leinwand.drawLine(mx, my, mx + (laenge * cos(winkel)).toFloat(), my + (laenge * sin(winkel)).toFloat(), zeiger)
        leinwand.drawCircle(mx, my, 4f * dichte, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.schrift })
        return bild
    }

    // Heatmap: title, tiles as an image, note without data, status. A tap opens the heatmap with the same selection.
    private fun heatmapFor(c: Context, d: WidgetDaten?, id: Int, s: Stil, breite: Int, hoehe: Int): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_heatmap)
        setWidgetBackground(v, s)
        colorFor(v, s.schrift3, R.id.widget_stand)
        val quelle = heatmapSource(c, id)
        val zeit = heatmapPeriod(c, id)
        v.setOnClickPendingIntent(R.id.widget_wurzel, openResource(c, WidgetZiel.heatmapFor(quelle, zeit)))
        val h = d?.heatmaps?.get(WidgetDaten.heatmapKey(quelle, zeit))?.takeIf { !isBlocked(d) }
        val bild = if (h != null && h.kacheln.isNotEmpty()) heatmapBitmap(c, h, id, breite - 28, hoehe - 56) else null
        if (bild != null) {
            v.setImageViewBitmap(R.id.widget_bild, bild)
            v.setViewVisibility(R.id.widget_bild, View.VISIBLE)
        } else {
            v.setViewVisibility(R.id.widget_bild, View.GONE)
        }
        noteFor(v, s, when {
            d == null -> c.getString(R.string.widget_oeffnen)
            isBlocked(d) -> d.hinweis
            h == null -> d.heatmapHinweis
            bild == null -> h.hinweis
            else -> ""
        })
        // Source and period are in front of the status
        v.setTextViewText(R.id.widget_stand, if (bild != null) listOfNotNull(h?.titel?.ifBlank { null }, d?.stand?.ifBlank { null }).joinToString("  ") else "")
        return v
    }

    // Colors of the heatmap as in the app: dark theme with light font, light theme with dark
    private val HEAT_HELL_HOCH = 0xFF02CA50.toInt()
    private val HEAT_HELL_RUNTER = 0xFFFF3D47.toInt()
    private val HEAT_HELL_NEUTRAL = 0xFF2E2F30.toInt()
    private val HEAT_DUNKEL_HOCH = Erscheinung.HELL_GRUEN
    private val HEAT_DUNKEL_RUNTER = Erscheinung.HELL_ROT
    private val HEAT_DUNKEL_NEUTRAL = 0xFFB5B7BA.toInt()

    // Heatmap as image (0.68): tiles as in the app (treemap over all tiles), color by change, inside them symbol and
    // percent according to HeatmapBeschriftung. Since 0.69 in full pixel size of the widget (size in dp times density); before that
    // at most 130,000 pixels, the widget stretched the image and it looked pixelated. Capped at the screen area
    // (RemoteViews accept at most one and a half times that); the font is set in sp.
    private fun heatmapBitmap(c: Context, h: WidgetHeatmap, id: Int, breiteDp: Int, hoeheDp: Int): Bitmap? {
        if (breiteDp < 40 || hoeheDp < 30) return null
        val dichte = imageDensity(c, breiteDp, hoeheDp)
        val b = (breiteDp * dichte).toInt()
        val hp = (hoeheDp * dichte).toInt()
        if (b < 10 || hp < 10) return null
        val sp = dichte * c.resources.configuration.fontScale
        val bild = Bitmap.createBitmap(b, hp, Bitmap.Config.ARGB_8888)
        val leinwand = Canvas(bild)
        val rechtecke = Treemap.arrange(h.kacheln.map { it.gewicht }, b.toFloat(), hp.toFloat())
        val luecke = 1f * dichte
        val radius = 3f * dichte
        val innen = 8f * dichte
        val dunkel = usesDarkText(c, id)
        val hoch = if (dunkel) HEAT_DUNKEL_HOCH else HEAT_HELL_HOCH
        val runter = if (dunkel) HEAT_DUNKEL_RUNTER else HEAT_HELL_RUNTER
        val neutral = if (dunkel) HEAT_DUNKEL_NEUTRAL else HEAT_HELL_NEUTRAL
        val gross = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f * sp; typeface = Typeface.DEFAULT_BOLD }
        val klein = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f * sp; typeface = Typeface.DEFAULT_BOLD }
        val proz = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f * sp }
        val fuellung = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        fun measureLabel(p: Paint, t: String) = HeatmapBeschriftung.Text(p.measureText(t), p.fontMetrics.let { it.descent - it.ascent })
        val bezugGross = gross.measureText(HeatmapBeschriftung.BEZUG_KUERZEL)
        val bezugKlein = klein.measureText(HeatmapBeschriftung.BEZUG_KUERZEL)
        val bezugProzent = proz.measureText(app.tryfolio.ui.Fmt.signedPct(1.0, 2))
        h.kacheln.forEachIndexed { i, k ->
            val r = rechtecke.getOrNull(i) ?: return@forEachIndexed
            if (r.w <= 2 * luecke || r.h <= 2 * luecke) return@forEachIndexed
            val farbe = HeatmapBeschriftung.colorFor(k.aenderung, h.voll, hoch, runter, neutral)
            fuellung.color = farbe
            leinwand.drawRoundRect(RectF(r.x + luecke, r.y + luecke, r.x + r.w - luecke, r.y + r.h - luecke), radius, radius, fuellung)
            // Without a label (number symbols without names) the tile stays empty
            if (k.kuerzel.isBlank()) return@forEachIndexed
            val prozente = listOf(k.prozent, k.prozentKurz).filter { it.isNotBlank() }
            val wahl = HeatmapBeschriftung.pickFrom(
                r.w, r.h, innen,
                HeatmapBeschriftung.Masse(
                    measureLabel(gross, k.kuerzel), measureLabel(klein, k.kuerzel), prozente.map { measureLabel(proz, it) },
                    bezugGross = bezugGross, bezugKlein = bezugKlein, bezugProzent = bezugProzent,
                ),
                gezoomt = false,
            )
            val schrift = if (HeatmapBeschriftung.usesDarkText(farbe)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            val schriftProzent = (schrift and 0x00FFFFFF) or 0xE6000000.toInt()
            when (wahl.stufe) {
                HeatmapBeschriftung.Stufe.KUERZEL_PROZENT -> {
                    val text = prozente.getOrNull(wahl.prozent) ?: return@forEachIndexed
                    val gh = gross.fontMetrics.let { it.descent - it.ascent }
                    val ph = proz.fontMetrics.let { it.descent - it.ascent }
                    val y0 = r.y + (r.h - (gh + ph)) / 2
                    gross.color = schrift
                    proz.color = schriftProzent
                    leinwand.drawText(k.kuerzel, r.x + (r.w - gross.measureText(k.kuerzel)) / 2, y0 - gross.fontMetrics.ascent, gross)
                    leinwand.drawText(text, r.x + (r.w - proz.measureText(text)) / 2, y0 + gh - proz.fontMetrics.ascent, proz)
                }
                HeatmapBeschriftung.Stufe.KUERZEL -> {
                    val kh = klein.fontMetrics.let { it.descent - it.ascent }
                    klein.color = schrift
                    leinwand.drawText(k.kuerzel, r.x + (r.w - klein.measureText(k.kuerzel)) / 2, r.y + (r.h - kh) / 2 - klein.fontMetrics.ascent, klein)
                }
                else -> {}
            }
        }
        return bild
    }

    @Volatile private var globusKarte: GlobusKarte? = null

    // Outlines from the app's asset, read once.
    private fun cardOf(): GlobusKarte? = globusKarte ?: runCatching {
        GlobusLesen.readFrom(Plattform.asset("globus/laender.json").decodeToString())
    }.getOrNull()?.also { globusKarte = it }

    private val GLOBUS_NEUTRAL = 0xFFB7791F.toInt()

    // Globe (0.69): sphere in full pixel size of the widget, black background (with a translucent or empty background
    // transparent), gray borders, countries according to the chosen coloring as in the Globus tab. A tap opens the tab.
    private fun globeViews(c: Context, d: WidgetDaten?, id: Int, s: Stil, breite: Int, hoehe: Int): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_globus)
        val voll = groundFor(c, id) == GRUND_VOLL
        // Light background (dark font): light ocean and background, dark labels; otherwise as before
        val pal = if (usesDarkText(c, id)) GlobusPalette.HELL else GlobusPalette.DUNKEL
        if (!voll) setWidgetBackground(v, s) else v.setInt(R.id.widget_wurzel, "setBackgroundColor", pal.hintergrund)
        colorFor(v, s.schrift2, R.id.widget_hinweis)
        colorFor(v, s.schrift2, R.id.widget_stand)
        v.setOnClickPendingIntent(R.id.widget_wurzel, openResource(c, WidgetZiel.GLOBUS))
        val modus = globeMode(c, id)
        val werte = d?.globus?.get(modus.name)?.takeIf { !isBlocked(d) }
        val karte = cardOf()
        val mitte = MITTEN.firstOrNull { it.first == globeCenter(c, id) }?.second ?: MITTEN.first().second
        val laenge = WidgetWahl.patternLength(mitte.first, globeRotation(c, id))
        v.setOnClickPendingIntent(R.id.globus_links, globeRotateIntent(c, id, -1))
        v.setOnClickPendingIntent(R.id.globus_rechts, globeRotateIntent(c, id, 1))
        val landFarbe = { l: GlobusLand -> GlobusFarbe.colorFor(modus, werte?.get(l.a3), s.hoch, s.runter, GLOBUS_NEUTRAL, pal) }
        // From Android 12 with a full background: swipeable stack instead of a fixed image
        val stapel = !vorschau && Build.VERSION.SDK_INT >= 31 && voll && karte != null && breite > 20 && hoehe > 20
        // The stack lies below the tap grid: in the stack the cells on the sphere stay free, so that swipes and taps
        // arrive there; the margins and the cells next to the sphere rotate in both cases
        globeCells(c, v, id, karte, laenge, mitte.second, breite, hoehe, nurDrehen = stapel)
        if (stapel) stackGlobeLayers(c, v, karte!!, laenge, mitte.second, breite, hoehe, landFarbe, pal)
        v.setViewVisibility(R.id.globus_stapel, if (stapel) View.VISIBLE else View.GONE)
        val dichte = imageDensity(c, breite.coerceAtLeast(1), hoehe.coerceAtLeast(1))
        val bild = if (!stapel && karte != null && breite > 20 && hoehe > 20) {
            GlobusBild.drawIt(
                karte, (breite * dichte).toInt(), (hoehe * dichte).toInt(), laenge, mitte.second,
                landFarbe,
                if (voll) pal.hintergrund else 0,
                palette = pal,
            )
        } else null
        if (bild != null) {
            v.setImageViewBitmap(R.id.widget_bild, bild)
            v.setViewVisibility(R.id.widget_bild, View.VISIBLE)
        } else v.setViewVisibility(R.id.widget_bild, View.GONE)
        val hinweis = when {
            d == null -> c.getString(R.string.widget_oeffnen)
            isBlocked(d) -> d.hinweis
            werte == null -> d.heatmapHinweis
            else -> ""
        }
        v.setViewVisibility(R.id.widget_hinweis, if (hinweis.isBlank()) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.widget_hinweis, hinweis)
        v.setTextViewText(R.id.widget_stand, if (d != null && werte != null) listOfNotNull(d.globusTitel[modus.name], d.stand.ifBlank { null }).joinToString("  ") else "")
        return v
    }

    private val GLOBUS_ZELLEN = arrayOf(intArrayOf(R.id.globus_z00, R.id.globus_z01, R.id.globus_z02, R.id.globus_z03, R.id.globus_z04, R.id.globus_z05), intArrayOf(R.id.globus_z10, R.id.globus_z11, R.id.globus_z12, R.id.globus_z13, R.id.globus_z14, R.id.globus_z15), intArrayOf(R.id.globus_z20, R.id.globus_z21, R.id.globus_z22, R.id.globus_z23, R.id.globus_z24, R.id.globus_z25), intArrayOf(R.id.globus_z30, R.id.globus_z31, R.id.globus_z32, R.id.globus_z33, R.id.globus_z34, R.id.globus_z35), intArrayOf(R.id.globus_z40, R.id.globus_z41, R.id.globus_z42, R.id.globus_z43, R.id.globus_z44, R.id.globus_z45), intArrayOf(R.id.globus_z50, R.id.globus_z51, R.id.globus_z52, R.id.globus_z53, R.id.globus_z54, R.id.globus_z55), intArrayOf(R.id.globus_z60, R.id.globus_z61, R.id.globus_z62, R.id.globus_z63, R.id.globus_z64, R.id.globus_z65), intArrayOf(R.id.globus_z70, R.id.globus_z71, R.id.globus_z72, R.id.globus_z73, R.id.globus_z74, R.id.globus_z75))

    // Views in the stack: once around the earth in steps of 30 degrees.
    private const val GLOBUS_ANSICHTEN = 12

    // Swipeable globe (0.77): the home screen passes swipes only to collection elements, and only vertically. The
    // stack therefore holds the sphere in twelve rotations; swiping up or down flips to the next one.
    // The stack shows its views behind each other offset by a tenth: it is one ninth larger than the
    // widget and pushed out to the top right, so the front view fills the widget and hides the others.
    @androidx.annotation.RequiresApi(31)
    private fun stackGlobeLayers(c: Context, v: RemoteViews, karte: GlobusKarte, laenge: Double, breiteGrad: Double, breite: Int, hoehe: Int, farbe: (GlobusLand) -> Int?, pal: GlobusPalette) {
        val m = c.resources.displayMetrics
        // Image memory: Android allows one and a half times the screen per widget (6 bytes per screen pixel); the
        // views share two thirds of it, with 2 bytes per pixel (RGB_565, the background is opaque)
        val wunsch = minOf(breite, hoehe) * m.density
        fun maxBitmapSide(n: Int) = kotlin.math.sqrt(m.widthPixels.toFloat() * m.heightPixels * 4f / n / 2f)
        // Large widgets: fewer views (45 or 60 degrees per step), but each in full resolution
        val ansichten = intArrayOf(GLOBUS_ANSICHTEN, 8, 6).firstOrNull { maxBitmapSide(it) >= wunsch } ?: 6
        val schritt = 360 / ansichten
        val seite = minOf(wunsch, maxBitmapSide(ansichten)).toInt().coerceAtLeast(64)
        val offen = rowTargetIntent(WidgetZiel.GLOBUS)
        val liste = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
        for (k in 0 until ansichten) {
            val lon = WidgetWahl.patternLength(laenge, k * schritt)
            val blatt = RemoteViews(c.packageName, R.layout.widget_globus_blatt)
            blatt.setInt(R.id.widget_wurzel, "setBackgroundColor", pal.hintergrund)
            val gross = GlobusBild.drawIt(karte, seite, seite, lon, breiteGrad, farbe, pal.hintergrund, palette = pal)
            val bild = gross.copy(Bitmap.Config.RGB_565, false) ?: gross
            if (bild !== gross) gross.recycle()
            blatt.setImageViewBitmap(R.id.widget_bild, bild)
            blatt.setOnClickFillInIntent(R.id.widget_wurzel, offen)
            blatt.setOnClickFillInIntent(R.id.globus_links, offen)
            blatt.setOnClickFillInIntent(R.id.globus_rechts, offen)
            globeCountries(karte, lon, breiteGrad, breite, hoehe) { zelle, a2, _, _ ->
                blatt.setOnClickFillInIntent(zelle, if (a2 != null) rowTargetIntent(WidgetZiel.countryOf(a2)) else offen)
            }
            liste.addItem(k.toLong(), blatt)
        }
        v.setRemoteAdapter(R.id.globus_stapel, liste.build())
        v.setPendingIntentTemplate(R.id.globus_stapel, listPendingTemplate(c))
        // Each view sits in a frame with 4 dp margin (StackView.FRAME_PADDING): that is also outside the widget
        val rand = 4f
        v.setViewLayoutMargin(R.id.globus_stapel, RemoteViews.MARGIN_LEFT, -rand, TypedValue.COMPLEX_UNIT_DIP)
        v.setViewLayoutMargin(R.id.globus_stapel, RemoteViews.MARGIN_BOTTOM, -rand, TypedValue.COMPLEX_UNIT_DIP)
        v.setViewLayoutMargin(R.id.globus_stapel, RemoteViews.MARGIN_TOP, -(hoehe / 9f + rand * 11f / 9f), TypedValue.COMPLEX_UNIT_DIP)
        v.setViewLayoutMargin(R.id.globus_stapel, RemoteViews.MARGIN_RIGHT, -(breite / 9f + rand * 11f / 9f), TypedValue.COMPLEX_UNIT_DIP)
    }

    // Country below the center of each cell of the tap grid: (cell, country code or null, on the sphere, x share).
    private fun globeCountries(karte: GlobusKarte?, laenge: Double, breiteGrad: Double, breite: Int, hoehe: Int, je: (Int, String?, Boolean, Double) -> Unit) {
        val b = breite.coerceAtLeast(1); val h = hoehe.coerceAtLeast(1)
        val a = GlobusAnsicht()
        a.setValueOf(laenge, breiteGrad, b / 2f, h / 2f, minOf(b, h) / 2f * 0.96f)
        val aus = DoubleArray(2)
        val tol = Math.toDegrees(10.0 / (minOf(b, h) / 2.0 * 0.96)).coerceAtMost(4.0)
        for (z in 0 until WidgetWahl.GLOBUS_ZEILEN) for (s in 0 until WidgetWahl.GLOBUS_SPALTEN) {
            val (fx, fy) = WidgetWahl.cellCenter(s, z)
            val aufKugel = a.unprojectFromScreen((fx * b).toFloat(), (fy * h).toFloat(), aus)
            val land = if (karte != null && aufKugel) karte.landAt(aus[0], aus[1], tol) else null
            je(GLOBUS_ZELLEN[z][s], land?.a2?.takeIf { it.length == 2 }, aufKugel, fx)
        }
    }

    // Tap grid over the sphere: every cell opens the country below its center (country view of the app), without a country the Globus tab.
    // The grid fills the middle between the margins that rotate the sphere. The sphere is in the same position as in the image.
    private fun globeCells(c: Context, v: RemoteViews, id: Int, karte: GlobusKarte?, laenge: Double, breiteGrad: Double, breite: Int, hoehe: Int, nurDrehen: Boolean = false) {
        val offen = openResource(c, WidgetZiel.GLOBUS)
        globeCountries(karte, laenge, breiteGrad, breite, hoehe) { zelle, a2, aufKugel, fx ->
            // Next to the sphere the tap rotates as at the margins (0.77, without arrows)
            if (nurDrehen && aufKugel) return@globeCountries
            v.setOnClickPendingIntent(zelle, when {
                a2 != null -> openResource(c, WidgetZiel.countryOf(a2))
                !aufKugel -> globeRotateIntent(c, id, if (fx < 0.5) -1 else 1)
                else -> offen
            })
        }
    }

    // Pixels per dp for an image in full resolution: the density of the device, reduced if it would have more pixels than the screen.
    private fun imageDensity(c: Context, breiteDp: Int, hoeheDp: Int): Float {
        val m = c.resources.displayMetrics
        val flaeche = maxOf(m.widthPixels.toFloat() * m.heightPixels, 1f)
        return minOf(m.density, kotlin.math.sqrt(flaeche / (breiteDp.toFloat() * hoeheDp).coerceAtLeast(1f)))
    }

    // ------------------------------------------------------------ Category widgets (0.73)

    private val KARTE_ZEILEN = intArrayOf(R.id.kz1, R.id.kz2, R.id.kz3, R.id.kz4, R.id.kz5, R.id.kz6, R.id.kz7, R.id.kz8)
    private val KARTE_TEXTE = intArrayOf(R.id.kt1, R.id.kt2, R.id.kt3, R.id.kt4, R.id.kt5, R.id.kt6, R.id.kt7, R.id.kt8)
    private val KARTE_WERTE = intArrayOf(R.id.kw1, R.id.kw2, R.id.kw3, R.id.kw4, R.id.kw5, R.id.kw6, R.id.kw7, R.id.kw8)
    private val KARTE_UNTER = intArrayOf(R.id.ku1, R.id.ku2, R.id.ku3, R.id.ku4, R.id.ku5, R.id.ku6, R.id.ku7, R.id.ku8)
    private val KARTE_BALKEN = intArrayOf(R.id.kb1, R.id.kb2, R.id.kb3, R.id.kb4, R.id.kb5, R.id.kb6, R.id.kb7, R.id.kb8)

    // Card of a category: title, as many rows as fit into the size (WidgetKarten.zuschneiden), note without data,
    // status. A tap on a row opens its page, otherwise the category.
    private fun cardOf(c: Context, d: WidgetDaten?, art: String, id: Int, s: Stil, breite: Int, hoehe: Int): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_karte)
        setWidgetBackground(v, s)
        colorFor(v, s.schrift2, R.id.karte_titel)
        colorFor(v, s.schrift3, R.id.widget_stand, R.id.karte_haupt_unter)
        val offen = d != null && !isBlocked(d)
        val schluessel = WidgetVorgabe.cardKeys(art, widgetVariant(c, id))
        val roh = if (!offen) null else if (art == ART_WISSEN) knowledgeCard(c) else d?.karten?.get(schluessel)
        // Cards without their own status (computed from the account) show the status of the widgets
        val karte = roh?.let { if (it.stand.isBlank()) it.copy(stand = d?.stand.orEmpty()) else it }
        val ziel = karte?.ziel?.ifBlank { null } ?: WidgetKarten.targetOf(art).ifBlank { null }
        v.setOnClickPendingIntent(R.id.widget_wurzel, openResource(c, ziel))
        val leer = when {
            d == null -> c.getString(R.string.widget_oeffnen)
            isBlocked(d) -> d.hinweis
            // Signals and volatility need a security; without a chosen and without a default security there is no card
            karte == null && (art == ART_SIGNALE || art == ART_VOLATILITAET || art == ART_WARNZEICHEN) && widgetVariant(c, id) == null -> app.tryfolio.i18n.S.widgetWertWaehlen
            else -> d.kartenHinweis
        }
        val z = WidgetKarten.trimCard(karte, breite, hoehe, c.resources.configuration.fontScale, leer)
        v.setViewVisibility(R.id.karte_titel, if (z.titel) View.VISIBLE else View.GONE)
        if (z.titel) v.setTextViewText(R.id.karte_titel, karte?.titel.orEmpty())
        // Main statement large, with a small line below
        v.setViewVisibility(R.id.karte_haupt, if (z.haupt) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.karte_haupt_unter, if (z.haupt && karte?.hauptUnter?.isNotBlank() == true) View.VISIBLE else View.GONE)
        if (z.haupt && karte != null) {
            v.setTextViewText(R.id.karte_haupt, karte.haupt)
            v.setTextColor(R.id.karte_haupt, toneColor(karte.hauptTon, s))
            v.setTextViewText(R.id.karte_haupt_unter, karte.hauptUnter)
        }
        val grafik = if (z.grafikHoehe > 0) karte?.grafik?.let { app.tryfolio.engine.Runde8bLogik.lightsForRows(it, karte.zeilen.size, z.zeilen.size) } else null
        val bild = grafik?.let { graphicBitmap(c, it, s, breite - 28, z.grafikHoehe) }
        if (bild != null) {
            v.setImageViewBitmap(R.id.karte_grafik, bild)
            v.setViewVisibility(R.id.karte_grafik, View.VISIBLE)
        } else v.setViewVisibility(R.id.karte_grafik, View.GONE)
        for (i in KARTE_ZEILEN.indices) {
            val e = z.zeilen.getOrNull(i)
            if (e == null) { v.setViewVisibility(KARTE_ZEILEN[i], View.GONE); continue }
            v.setViewVisibility(KARTE_ZEILEN[i], View.VISIBLE)
            v.setTextViewText(KARTE_TEXTE[i], e.text)
            v.setInt(KARTE_TEXTE[i], "setMaxLines", if (e.klemmen > 0) e.klemmen else if (e.einzeilig) 1 else 3)
            v.setTextColor(KARTE_TEXTE[i], s.schrift)
            v.setViewVisibility(KARTE_WERTE[i], if (e.wert.isBlank()) View.GONE else View.VISIBLE)
            v.setTextViewText(KARTE_WERTE[i], e.wert)
            v.setTextColor(KARTE_WERTE[i], if (e.gelb) TON_GELB else when (e.hoch) { true -> s.hoch; false -> s.runter; null -> s.schrift })
            val unter = (z.mitUnter || e.gestapelt) && e.unter.isNotBlank()
            v.setViewVisibility(KARTE_UNTER[i], if (unter) View.VISIBLE else View.GONE)
            if (unter) {
                v.setTextViewText(KARTE_UNTER[i], e.unter)
                v.setTextColor(KARTE_UNTER[i], when (e.unterHoch) { true -> s.hoch; false -> s.runter; null -> s.schrift3 })
            }
            val zeilenZiel = WidgetZiel.verify(e.ziel.ifBlank { null })
            v.setOnClickPendingIntent(KARTE_ZEILEN[i], openResource(c, zeilenZiel ?: ziel))
            // Bar below the row (0.78)
            val bar = if (e.balken.isEmpty()) null else barsBitmap(c, e.balken, e.hoch, s, breite - 28)
            if (bar != null) {
                v.setImageViewBitmap(KARTE_BALKEN[i], bar)
                v.setViewVisibility(KARTE_BALKEN[i], View.VISIBLE)
            } else v.setViewVisibility(KARTE_BALKEN[i], View.GONE)
        }
        noteFor(v, s, z.hinweis)
        v.setTextViewText(R.id.widget_stand, if (z.stand) karte?.stand.orEmpty() else "")
        return v
    }

    // Narrow bar below a row (5 dp high). One value: from the left, in the color of the value (hoch). Two values: from the
    // center, left red, right green. Behind it a pale track that shows the full length.
    private fun barsBitmap(c: Context, werte: List<Double>, hoch: Boolean?, s: Stil, breiteDp: Int): Bitmap? {
        if (breiteDp < 40 || werte.isEmpty()) return null
        val dichte = imageDensity(c, breiteDp, 5).coerceAtMost(2f)
        val b = (breiteDp * dichte).toInt().coerceIn(40, 500)
        val h = (5f * dichte).toInt().coerceAtLeast(4)
        val bild = Bitmap.createBitmap(b, h, Bitmap.Config.ARGB_8888)
        val leinwand = Canvas(bild)
        val pinsel = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val r = h / 2f
        pinsel.color = (s.schrift and 0x00FFFFFF) or 0x26000000
        leinwand.drawRoundRect(RectF(0f, 0f, b.toFloat(), h.toFloat()), r, r, pinsel)
        val mindest = 2f * dichte
        fun drawStripe(von: Float, bis: Float, farbe: Int) {
            if (bis - von <= 0f) return
            pinsel.color = farbe
            leinwand.drawRoundRect(RectF(von, 0f, maxOf(bis, von + mindest), h.toFloat()), r, r, pinsel)
        }
        if (werte.size == 1) {
            val farbe = when (hoch) { true -> s.hoch; false -> s.runter; null -> (s.schrift and 0x00FFFFFF) or 0xB3000000.toInt() }
            val w = (werte[0].coerceIn(0.0, 1.0) * b).toFloat()
            drawStripe(0f, if (werte[0] > 0.0) w else 0f, farbe)
        } else {
            val mitte = b / 2f
            val luecke = dichte
            val links = (werte[0].coerceIn(0.0, 1.0) * (mitte - luecke)).toFloat()
            val rechts = (werte[1].coerceIn(0.0, 1.0) * (mitte - luecke)).toFloat()
            if (werte[0] > 0.0) drawStripe(mitte - luecke - links, mitte - luecke, s.runter)
            if (werte[1] > 0.0) drawStripe(mitte + luecke, mitte + luecke + rechts, s.hoch)
            pinsel.color = (s.schrift and 0x00FFFFFF) or 0x80000000.toInt()
            leinwand.drawRect(mitte - dichte / 2, 0f, mitte + dichte / 2, h.toFloat(), pinsel)
        }
        return bild
    }

    private val TON_GELB = 0xFFF5A524.toInt()

    // Color of a tone of the graphic (WidgetGrafik): neutral in font color, green and red like profit and loss, yellow as warning,
    // the values from 4 as graded tones of the font color.
    private fun toneColor(ton: Int, s: Stil): Int = when (ton) {
        WidgetGrafik.GRUEN -> s.hoch
        WidgetGrafik.GELB -> TON_GELB
        WidgetGrafik.ROT -> s.runter
        WidgetGrafik.NEUTRAL -> s.schrift
        else -> {
            val stufen = intArrayOf(0xFF, 0xCC, 0x99, 0x73, 0x4D, 0x33)
            ((stufen[(ton - 4).coerceIn(0, stufen.size - 1)] shl 24) or (s.schrift and 0x00FFFFFF))
        }
    }

    // Graphic of the card (gauge, traffic-light row, bar, curve) in hoeheDp; in pixel size of the device, capped.
    private fun graphicBitmap(c: Context, g: WidgetGrafik, s: Stil, breiteDp: Int, hoeheDp: Int): Bitmap? {
        if (breiteDp < 40 || hoeheDp < 8) return null
        val dichte = imageDensity(c, breiteDp, hoeheDp).coerceAtMost(2f)
        val h = (hoeheDp * dichte).toInt().coerceAtLeast(8)
        return when (g.art) {
            WidgetGrafik.TACHO -> {
                val b = (breiteDp * dichte).toInt().coerceAtLeast(40)
                val bild = Bitmap.createBitmap(b, h, Bitmap.Config.ARGB_8888)
                val leinwand = Canvas(bild)
                val dicke = (h * 0.26f).coerceAtMost(14f * dichte)
                val r = minOf(b / 2f - dicke / 2 - 2, h - dicke / 2 - 2f)
                val mx = b / 2f
                val my = h - 2f - dicke / 4
                val bogen = RectF(mx - r, my - r, mx + r, my + r)
                val pinsel = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dicke; strokeCap = Paint.Cap.BUTT }
                val summe = g.werte.sum().takeIf { it > 0 } ?: 1.0
                var von = 0.0
                g.werte.forEachIndexed { i, w ->
                    pinsel.color = toneColor(g.ton.getOrElse(i) { WidgetGrafik.NEUTRAL }, s)
                    val start = 180f + (von / summe * 180).toFloat()
                    val breiteGrad = (w / summe * 180).toFloat()
                    leinwand.drawArc(bogen, start + 0.8f, breiteGrad - 1.6f, false, pinsel)
                    von += w
                }
                val winkel = Math.toRadians(180.0 + g.marke.coerceIn(0.0, 1.0) * 180.0)
                val laenge = r - dicke * 0.75f
                val zeiger = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.schrift; strokeWidth = 2.4f * dichte; strokeCap = Paint.Cap.ROUND }
                leinwand.drawLine(mx, my, mx + (laenge * cos(winkel)).toFloat(), my + (laenge * sin(winkel)).toFloat(), zeiger)
                leinwand.drawCircle(mx, my, 3.5f * dichte, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.schrift })
                bild
            }
            WidgetGrafik.AMPELN -> {
                val n = g.ton.size.coerceAtLeast(1)
                // Dots as large as the height, at most 14 dp, with spacing up to 10 dp
                val punkt = minOf(h.toFloat(), 14f * dichte)
                val abstand = minOf(10f * dichte, ((breiteDp * dichte) - n * punkt) / n).coerceAtLeast(2f)
                val breitePx = (n * punkt + (n - 1) * abstand).toInt().coerceAtLeast(1)
                val bild = Bitmap.createBitmap(breitePx, h, Bitmap.Config.ARGB_8888)
                val leinwand = Canvas(bild)
                val farbe = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
                g.ton.forEachIndexed { i, t ->
                    farbe.color = toneColor(t, s)
                    leinwand.drawCircle(i * (punkt + abstand) + punkt / 2, h / 2f, punkt / 2, farbe)
                }
                bild
            }
            WidgetGrafik.BALKEN -> {
                val b = (breiteDp * dichte).toInt().coerceAtLeast(40)
                val bild = Bitmap.createBitmap(b, h, Bitmap.Config.ARGB_8888)
                val leinwand = Canvas(bild)
                val summe = g.werte.sum().takeIf { it > 0 } ?: 1.0
                val farbe = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
                val luecke = 2f * dichte
                var x = 0f
                g.werte.forEachIndexed { i, w ->
                    val breite = (w / summe * b).toFloat()
                    farbe.color = toneColor(g.ton.getOrElse(i) { 4 + i }, s)
                    leinwand.drawRoundRect(RectF(x, 0f, (x + breite - luecke).coerceAtLeast(x + 1f), h.toFloat()), h / 2f, h / 2f, farbe)
                    x += breite
                }
                bild
            }
            else -> curveFor(c, g.werte, toneColor(g.ton.firstOrNull() ?: WidgetGrafik.NEUTRAL, s), breiteDp, hoeheDp)
        }
    }

    // Finance knowledge course per language, read once: modules with their lessons.
    @Volatile private var wissenKurs: Pair<String, List<WidgetKartenBau.WissenModul>>? = null

    private fun knowledgeModules(): List<WidgetKartenBau.WissenModul> {
        val sprache = app.tryfolio.i18n.I18n.lang.code
        wissenKurs?.takeIf { it.first == sprache }?.let { return it.second }
        val pfad = if (sprache == "de") "finanzwissen/data/kurs.json" else "finanzwissen/data/en/kurs.json"
        val module = runCatching {
            val wurzel = json.parseToJsonElement(Plattform.asset(pfad).decodeToString()).jsonObject
            wurzel["module"]!!.jsonArray.map { m ->
                val o = m.jsonObject
                WidgetKartenBau.WissenModul(
                    o["nr"]!!.jsonPrimitive.content.toInt(), o["titel"]!!.jsonPrimitive.content,
                    o["lektionen"]!!.jsonArray.map { l ->
                        val x = l.jsonObject
                        WidgetKartenBau.WissenLektion(x["id"]!!.jsonPrimitive.content, x["titel"]!!.jsonPrimitive.content, x["minuten"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0)
                    },
                )
            }
        }.getOrDefault(emptyList())
        if (module.isNotEmpty()) wissenKurs = sprache to module
        return module
    }

    // Card „Finanzwissen“ from the progress the learning page reports (recordKnowledgeProgress) and the course.
    private fun knowledgeCard(c: Context): WidgetKarte? {
        val module = knowledgeModules().takeIf { it.isNotEmpty() } ?: return null
        val a = widgetPrefs(c)
        val fertig = a.getString("wissen_fertig", "").orEmpty().split(',').filter { it.isNotBlank() }.toSet()
        return WidgetKartenBau.knowledgeProgressCard(module, fertig, a.getString("wissen_zuletzt", null)?.ifBlank { null }, 0L)
    }

    // The learning page reports progress: last completed lesson and all completed ones (separated by commas).
    fun recordKnowledgeProgress(c: Context, zuletzt: String, fertig: String) {
        val ok = Regex("[A-Za-z0-9,_-]{0,6000}")
        if (!ok.matches(zuletzt) || !ok.matches(fertig)) return
        widgetPrefs(c).edit().putString("wissen_zuletzt", zuletzt).putString("wissen_fertig", fertig).apply()
        if (ids(c, WissenWidget::class.java).isNotEmpty()) drawAll(c)
    }

    private val KACHELN = intArrayOf(R.id.schnell1, R.id.schnell2, R.id.schnell3, R.id.schnell4, R.id.schnell5, R.id.schnell6, R.id.schnell7, R.id.schnell8)
    private val KACHEL_BILDER = intArrayOf(R.id.schnell_bild1, R.id.schnell_bild2, R.id.schnell_bild3, R.id.schnell_bild4, R.id.schnell_bild5, R.id.schnell_bild6, R.id.schnell_bild7, R.id.schnell_bild8)
    private val KACHEL_TEXTE = intArrayOf(R.id.schnell_text1, R.id.schnell_text2, R.id.schnell_text3, R.id.schnell_text4, R.id.schnell_text5, R.id.schnell_text6, R.id.schnell_text7, R.id.schnell_text8)
    private val KACHEL_ZEILEN = intArrayOf(R.id.schnell_zeile1, R.id.schnell_zeile2)

    private val SCHNELL_SYMBOLE = mapOf(
        "search" to R.drawable.ic_widget_search, "orders" to R.drawable.ic_widget_orders, "maerkte" to R.drawable.ic_widget_maerkte,
        "news" to R.drawable.ic_widget_news, "heatmap" to R.drawable.ic_widget_heatmap, "activity" to R.drawable.ic_widget_activity,
        "plans" to R.drawable.ic_widget_plans, "rueckblick" to R.drawable.ic_widget_rueckblick, "depotverlauf" to R.drawable.ic_widget_depotverlauf,
    )

    // Quick access: the four chosen targets as tiles with a single-color symbol; one to four tiles per row depending on width,
    // with room in height two rows (WidgetWahl.kacheln). With app lock the page opens only after unlocking.
    private fun quickLinkViews(c: Context, d: WidgetDaten?, id: Int, s: Stil, breite: Int, hoehe: Int): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_schnell)
        setWidgetBackground(v, s)
        val texte = d?.schnell.orEmpty()
        val ziele = quickTargets(c, id)
        val spalten = WidgetWahl.columnsOf(breite)
        val anzahl = WidgetWahl.tilesOf(breite, hoehe)
        for (zeile in 0 until 2) {
            var belegt = false
            for (k in 0 until 4) {
                val platz = zeile * 4 + k
                val t = zeile * spalten + k
                if (k >= spalten) { v.setViewVisibility(KACHELN[platz], View.GONE); continue }
                if (t >= anzahl || t >= ziele.size) { v.setViewVisibility(KACHELN[platz], View.INVISIBLE); continue }
                belegt = true
                val ziel = ziele[t]
                v.setViewVisibility(KACHELN[platz], View.VISIBLE)
                v.setImageViewResource(KACHEL_BILDER[platz], SCHNELL_SYMBOLE[ziel] ?: R.drawable.ic_widget_search)
                v.setInt(KACHEL_BILDER[platz], "setColorFilter", s.schrift)
                v.setTextViewText(KACHEL_TEXTE[platz], d?.schnellNamen?.get(ziel) ?: texte.getOrNull(WidgetDaten.SCHNELL_ZIELE.indexOf(ziel)) ?: "")
                v.setTextColor(KACHEL_TEXTE[platz], s.schrift)
                v.setOnClickPendingIntent(KACHELN[platz], openResource(c, ziel))
            }
            v.setViewVisibility(KACHEL_ZEILEN[zeile], if (belegt) View.VISIBLE else View.GONE)
        }
        return v
    }

    // Schedule the background check as long as there are widgets; otherwise end it.
    fun scheduleRun(c: Context) {
        val wm = WorkManager.getInstance(c)
        if (!isAvailableNow(c)) { wm.cancelUniqueWork("widgets"); return }
        val auftrag = PeriodicWorkRequestBuilder<WidgetPruefung>(30, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork("widgets", ExistingPeriodicWorkPolicy.KEEP, auftrag)
    }
}

abstract class TryfolioWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Widgets.NEU_LADEN -> { Widgets.loadNow(context); return }
            Widgets.GLOBUS_DREHEN -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) Widgets.rotateGlobe(context, id, intent.getIntExtra(Widgets.EXTRA_RICHTUNG, 0))
                return
            }
            Widgets.UMSCHALTEN -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) Widgets.toggleIt(context, id)
                return
            }
        }
        super.onReceive(context, intent)
    }

    // [0.84 B12 Nr. 7] Move widget rendering from the main thread of the BroadcastReceiver to Dispatchers.Default.
    private fun inBackground(block: () -> Unit) {
        val pending = goAsync()
        if (pending == null) {
            runCatching(block)
            return
        }
        Widgets.hintergrund.launch {
            try {
                runCatching(block)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val appContext = context.applicationContext ?: context
        val klasse = this::class.java
        val ids = appWidgetIds.copyOf()
        // Reload the current status from the app, otherwise the last stored one remains.
        runCatching { (appContext as? TryfolioApp)?.container?.state?.reloadWidgets() }
        inBackground {
            Widgets.drawAll(appContext, klasse, ids)
            Widgets.scheduleRun(appContext)
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        val appContext = context.applicationContext ?: context
        inBackground {
            Widgets.drawAll(appContext, appWidgetId)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) = Widgets.forgetAll(context, appWidgetIds)

    override fun onDisabled(context: Context) = Widgets.scheduleRun(context)
}

// Widget „Depot“: value of the securities, change in the chosen period and (from two rows of height) the history.
class DepotWidget : TryfolioWidget()

// Widget „Werte“: watchlist, portfolio positions or an own list, scrollable.
class WerteWidget : TryfolioWidget()

// Widget „Einzelwert“: one security large with price, daily change and intraday history.
class EinzelwertWidget : TryfolioWidget()

// Widget „Top & Flop“: the best and worst positions of the day.
class MoverWidget : TryfolioWidget()

// Widget „Dividenden“: received in the year, expected in twelve months, the next payments.
class DividendenWidget : TryfolioWidget()

// Widget „Schnellzugriff“: search, orders, heatmap and news.
class SchnellWidget : TryfolioWidget()

// Widget „Märkte“: DAX, S&P 500, Nasdaq 100, Euro Stoxx 50, gold and Bitcoin.
class MaerkteWidget : TryfolioWidget()

// Widget „Stimmung“: fear and greed barometer for stocks or crypto as a gauge.
class StimmungWidget : TryfolioWidget()

// Widget „News“: headlines on the own positions, scrollable.
class NewsWidget : TryfolioWidget()

// Widget „Heatmap“ (0.68): a market, the portfolio or the watchlist as tiles with symbol and change.
class HeatmapWidget : TryfolioWidget()

// Widget „Globus“ (0.69): countries colored by stock market today, growth, outlook or inflation.
class GlobusWidget : TryfolioWidget()

// Category widgets (0.73): one card per category of the app with a few large details.
// Widget „Ausblick“: direction for stocks over weeks and months with the weightiest reasons.
class AusblickWidget : TryfolioWidget()

// Widget „Bewegungen“: largest gainers and losers of the day.
class BewegungenWidget : TryfolioWidget()

// Widget „Trends“: most discussed securities with direction.
class TrendsWidget : TryfolioWidget()

// Widget „Durchbrueche“: latest breakthroughs with topic, otherwise the next expected milestone.
class DurchbruecheWidget : TryfolioWidget()

// Widget „Aktienfinder“: best-rated securities of the chosen market.
class AktienfinderWidget : TryfolioWidget()

// Widget „Copytrading“: latest trades of the followed persons, otherwise the ranking.
class CopytradingWidget : TryfolioWidget()

// Widget „Prognosemaerkte“: most important bets with probability and change.
class PrognoseWidget : TryfolioWidget()

// Widget „Orders“: open orders and savings plans with next date.
class OrdersWidget : TryfolioWidget()

// Widget „Analytics“: return, largest drawdown and largest position.
class AnalyticsWidget : TryfolioWidget()

// Widget „Finanzwissen“: next lesson of the started module.
class WissenWidget : TryfolioWidget()

// Since 0.77: widgets for subpages and tools.
// Widget „Lage“: the three most important events of the world situation.
class LageWidget : TryfolioWidget()

// Widget „Frühwarnzeichen“: traffic-light row with the number of red and yellow signs.
class FruehwarnungWidget : TryfolioWidget()

// Widget „Marktphase“: bull or bear market with distance to the high.
class MarktphaseWidget : TryfolioWidget()

// Widget „Blasen-Gefahr“: level as gauge, red indicators and the strongest with value.
class BlasenWidget : TryfolioWidget()

// Widget „Termine“: the next dividends, economic dates, quarterly figures or IPOs.
class TermineWidget : TryfolioWidget()

// Widget „Performance“: return since the start of the year with curve, internal rate of return and largest drawdown.
class PerformanceWidget : TryfolioWidget()

// Widget „Depot-Check“: rules in the green range as a traffic-light row, the worst findings.
class DepotcheckWidget : TryfolioWidget()

// Widget „Streuung“: largest position and asset classes as bars.
class StreuungWidget : TryfolioWidget()

// Widget „Umschichten“: deviation from the target weights per category.
class UmschichtenWidget : TryfolioWidget()

// Widget „Crash-Test“: the worst case of the portfolio in the crises.
class CrashtestWidget : TryfolioWidget()

// Since 0.78
class ThemenWidget : TryfolioWidget()
class IndexBewegerWidget : TryfolioWidget()
class SektorenWidget : TryfolioWidget()
class KongressFlowWidget : TryfolioWidget()
class StillhalterWidget : TryfolioWidget()
class SignaleWidget : TryfolioWidget()
class VolatilitaetWidget : TryfolioWidget()

// Since 0.77
class MeistgekauftWidget : TryfolioWidget()
class HaeuserWidget : TryfolioWidget()

// Since 0.77 (sections)
class KonvergenzWidget : TryfolioWidget()
class InsiderSeltenWidget : TryfolioWidget()
class InsiderSimulatorWidget : TryfolioWidget()
class VorschlagsdepotWidget : TryfolioWidget()
class BrancheWidget : TryfolioWidget()
class WarnzeichenWidget : TryfolioWidget()
class PraesidialWidget : TryfolioWidget()

// Rows of the scrollable lists. Reads the stored content and the settings of the widget.
class WidgetListenDienst : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        return Fabrik(applicationContext, id)
    }

    private class Fabrik(private val c: Context, private val id: Int) : RemoteViewsFactory {
        private var zeilen: List<Widgets.Listenzeile> = emptyList()

        override fun onCreate() {}

        override fun onDataSetChanged() {
            zeilen = runCatching { Widgets.listContent(c, id, Widgets.kindFor(c, id), Widgets.loadFrom(c)) }.getOrDefault(emptyList())
        }

        override fun onDestroy() { zeilen = emptyList() }

        override fun getCount(): Int = zeilen.size

        override fun getViewAt(position: Int): RemoteViews =
            zeilen.getOrNull(position)?.let { Widgets.rowViews(c, id, it) } ?: RemoteViews(c.packageName, R.layout.widget_listenzeile)

        override fun getLoadingView(): RemoteViews? = null

        override fun getViewTypeCount(): Int = 2

        override fun getItemId(position: Int): Long = position.toLong()

        override fun hasStableIds(): Boolean = false
    }
}

// After an update of the app: redraw widgets immediately and fetch fresh prices, otherwise they stay empty or old
// until the next check.
class WidgetsNachUpdate : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Widgets.drawAll(context)
        Widgets.scheduleRun(context)
        Widgets.loadNow(context)
    }
}

// New prices for the widgets with the app closed (about every 30 minutes, only with network).
class WidgetPruefung(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? TryfolioApp ?: return Result.success()
        if (!Widgets.isAvailableNow(app)) return Result.success()
        runCatching { app.container.state.refreshWidgets() }
        return Result.success()
    }
}
