package app.tryfolio

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ListView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.tryfolio.data.Lang
import app.tryfolio.data.WidgetKarten
import app.tryfolio.data.WidgetKartenBau
import app.tryfolio.data.OrderType
import app.tryfolio.data.PlanInterval
import app.tryfolio.data.Side
import app.tryfolio.data.WidgetVorgabe
import app.tryfolio.market.SecInsider
import app.tryfolio.i18n.I18n
import app.tryfolio.plattform.Widgets
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

// Preview images of the widget picker: every widget is created with the code of the real widgets (Widgets.vorschauAnsicht) and real
// data, inflated in the test process, measured in the default size of the widget and saved with rounded background as
// webp. Storage: files/vorschau/<sprache>/widget_bild_<name>.webp, log vorschau.txt next to it.
// Call: am instrument -w -e class app.tryfolio.WidgetVorschauBilder -e sprache de|en
@RunWith(AndroidJUnit4::class)
class WidgetVorschauBilder {

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as TryfolioApp
    private val sprache = InstrumentationRegistry.getArguments().getString("sprache") ?: "en"
    private val ordner = File(app.getExternalFilesDir(null), "vorschau/$sprache").apply { mkdirs() }

    // Cell size of the home screen (dp) and margin per widget, as with the Pixel launcher
    private val zelleB = 74
    private val zelleH = 94
    private val rand = 16
    // Radius of the widget background (widget_hintergrund)
    private val radiusDp = 20f

    private fun notiz(text: String) {
        println(text)
        runCatching { File(ordner, "vorschau.txt").appendText(text + "\n") }
    }

    @Test
    fun vorschauBilder() {
        ordner.listFiles()?.forEach { it.delete() }
        val lang = if (sprache == "en") Lang.EN else Lang.DE
        I18n.lang = lang
        val state = app.container.state
        // Follow a bundled fund (13F filer), so that Copytrading shows trades instead of the ranking
        val folgt = listOf("soros", "dalio", "buffett").firstNotNullOfOrNull { k -> state.investoren.firstOrNull { it.id == k && it.aktuell != null } }
            ?: state.investoren.firstOrNull { it.aktuell != null }
        runBlocking {
            app.container.settings.update {
                it.copy(
                    onboarded = true, guidePending = false, ownerName = "Alex", language = lang, languageAuto = false,
                    copyGefolgt = folgt?.let { f -> "i:" + f.id }.orEmpty(),
                    // Normal setup of the app: one random address under example.org per installation (not a real address)
                    secKontakt = it.secKontakt.ifBlank { SecInsider.zufallsKontakt() }, secKontaktErzeugt = true,
                )
            }
        }
        // Test portfolio as in WidgetBilder
        state.reset(10_000.0, announce = false)
        val vorEinemJahr = System.currentTimeMillis() - 365L * 86_400_000
        state.importPosition("SAP.DE", "SAP", 12.0, 180.0, vorEinemJahr)
        state.importPosition("AAPL", "Apple", 8.0, 160.0, vorEinemJahr)
        state.importPosition("NVDA", "NVIDIA", 20.0, 95.0, vorEinemJahr)
        state.importPosition("EUNL.DE", "iShares Core MSCI World", 40.0, 85.0, vorEinemJahr)
        state.importPosition("BTC-EUR", "Bitcoin", 0.05, 45_000.0, vorEinemJahr)
        for (s in listOf("MSFT", "TSLA", "AMZN", "^GDAXI")) state.toggleWatch(s)
        // One open limit order (buy well below the price, stays open) and two savings plans, invented values
        state.placeOrder("MSFT", "Microsoft", "MSFT", Side.BUY, OrderType.LIMIT, 5.0, 250.0)
        state.addPlan("EUNL.DE", "iShares Core MSCI World", 200.0, 15, PlanInterval.MONTHLY)
        state.addPlan("AAPL", "Apple", 50.0, 1, PlanInterval.MONTHLY)

        // Treat all widgets as existing, so that the app loads all contents
        Widgets.vorschauModus(true)
        try {
            val sprachKontext = app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(Locale(sprache)) })
            var daten = state.widgetDaten()
            for (runde in 1..4) {
                val ok = runBlocking { withTimeoutOrNull(240_000L) { state.widgetsAuffrischen() } }
                if (ok == null) notiz("Laden Runde $runde: Zeitgrenze erreicht")
                daten = state.widgetDaten()
                val fehlt = fehlendeKarten(daten)
                notiz("Laden Runde $runde: Daten ${if (daten != null) "da" else "fehlen"}, Karten ohne Inhalt: $fehlt")
                if (daten != null && fehlt.isEmpty()) break
                // A failed card counts in the app until the next deadline; fetch again for the test
                if (runde < 4) runCatching { state.widgetKartenVergessen() }
                Thread.sleep(10_000)
            }
            // Selling options is only computed by the tool; the preview gets three invented example values so that the card does not stay
            // empty (round 8b, 931)
            val jetzt = System.currentTimeMillis()
            val beispiel = listOf(
                WidgetKartenBau.Stillhalt("NVIDIA", "NVDA", false, 120.0, 3.4, jetzt + 30L * 86_400_000L, 0.34),
                WidgetKartenBau.Stillhalt("Apple", "AAPL", true, 240.0, 4.1, jetzt + 30L * 86_400_000L, 0.21),
                WidgetKartenBau.Stillhalt("Microsoft", "MSFT", false, 420.0, 6.2, jetzt + 30L * 86_400_000L, 0.17),
            )
            runBlocking { state.widgetKarteAblegen(WidgetKarten.STILLHALTER, WidgetKartenBau.stillhalter(beispiel, "", jetzt)) }
            daten = state.widgetDaten()
            val fehler = ArrayList<String>()
            val m = AppWidgetManager.getInstance(app)
            val infos = m.getInstalledProvidersForPackage(app.packageName, null).associateBy { it.provider.className }
            val dichte = sprachKontext.resources.displayMetrics.density
            var anzahl = 0
            for (klasse in Widgets.vorschauKlassen()) {
                val name = klasse.simpleName
                try {
                    val info = infos[klasse.name]
                    if (info == null) { fehler += "$name: kein Provider"; continue }
                    if (info.previewImage == 0) { fehler += "$name: kein previewImage"; continue }
                    val datei = sprachKontext.resources.getResourceEntryName(info.previewImage) + ".webp"
                    val (b, h) = groesse(info, dichte)
                    val bild = zeichne(sprachKontext, klasse, daten, b, h, dichte)
                    File(ordner, datei).outputStream().use { o ->
                        bild.compress(webp(), 90, o)
                    }
                    anzahl++
                    notiz("$datei ${b}x$h dp (${bild.width}x${bild.height} px)")
                } catch (e: Throwable) {
                    fehler += "$name: $e"
                }
            }
            notiz("Bilder: $anzahl von ${Widgets.vorschauKlassen().size}")
            fehler.forEach { notiz("FEHLER $it") }
            assertTrue("Vorschaubilder fehlgeschlagen: $fehler", fehler.isEmpty())
        } finally {
            Widgets.vorschauModus(false)
        }
    }

    @Suppress("DEPRECATION")
    private fun webp(): Bitmap.CompressFormat = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    // Cards of the category widgets without content (after loading); the selection knows the same keys as the widget.
    // Wissen is not in the cards of the data: the widget builds it when drawing from the saved learning state.
    private fun fehlendeKarten(d: app.tryfolio.data.WidgetDaten?): List<String> {
        if (d == null) return listOf("alle")
        val mitWert = setOf(WidgetKarten.SIGNALE, WidgetKarten.VOLATILITAET, WidgetKarten.WARNZEICHEN)
        return WidgetKarten.ARTEN.filter { it != WidgetKarten.WISSEN }.filter { art ->
            val k = d.karten[WidgetVorgabe.kartenSchluessel(art, "AAPL".takeIf { art in mitWert })]
            k == null || (k.zeilen.isEmpty() && k.haupt.isBlank())
        }
    }

    // Default size in dp: cells of the home screen, at least the minimum size of the info file.
    private fun groesse(info: AppWidgetProviderInfo, dichte: Float): Pair<Int, Int> {
        val minB = (info.minWidth / dichte).roundToInt()
        val minH = (info.minHeight / dichte).roundToInt()
        val zb = if (Build.VERSION.SDK_INT >= 31 && info.targetCellWidth > 0) info.targetCellWidth * zelleB - rand else 0
        val zh = if (Build.VERSION.SDK_INT >= 31 && info.targetCellHeight > 0) info.targetCellHeight * zelleH - rand else 0
        return max(zb, minB) to max(zh, minH)
    }

    // Inflate the real view, bring it to size and draw it with rounded corners into a bitmap.
    private fun zeichne(
        ctx: android.content.Context, klasse: Class<*>, daten: app.tryfolio.data.WidgetDaten?, bDp: Int, hDp: Int, dichte: Float,
    ): Bitmap {
        var ergebnis: Bitmap? = null
        var fehler: Throwable? = null
        inst.runOnMainSync {
            try {
                val bPx = (bDp * dichte).roundToInt()
                val hPx = (hDp * dichte).roundToInt()
                val rv = Widgets.vorschauAnsicht(ctx, klasse, daten, bDp, hDp) ?: error("keine Ansicht")
                val wurzel = FrameLayout(ctx)
                val v = rv.apply(ctx, wurzel)
                val liste = v.findViewById<ListView>(R.id.widget_liste)
                if (liste != null) {
                    val zeilen = Widgets.vorschauZeilen(ctx, klasse, daten)
                    liste.adapter = object : BaseAdapter() {
                        override fun getCount() = zeilen.size
                        override fun getItem(position: Int) = zeilen[position]
                        override fun getItemId(position: Int) = position.toLong()
                        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View = zeilen[position].apply(ctx, parent)
                    }
                }
                v.measure(View.MeasureSpec.makeMeasureSpec(bPx, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY))
                v.layout(0, 0, bPx, hPx)
                val roh = Bitmap.createBitmap(bPx, hPx, Bitmap.Config.ARGB_8888)
                v.draw(Canvas(roh))
                // Round the corners smoothly (a clip on the canvas has no antialiasing)
                val aus = Bitmap.createBitmap(bPx, hPx, Bitmap.Config.ARGB_8888)
                val farbe = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(roh, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
                val r = radiusDp * dichte
                Canvas(aus).drawRoundRect(RectF(0f, 0f, bPx.toFloat(), hPx.toFloat()), r, r, farbe)
                roh.recycle()
                ergebnis = aus
            } catch (e: Throwable) {
                fehler = e
            }
        }
        fehler?.let { throw it }
        return ergebnis!!
    }
}
