package app.tryfolio

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.plattform.DepotWidget
import app.tryfolio.plattform.GlobusWidget
import app.tryfolio.plattform.HeatmapWidget
import app.tryfolio.plattform.MoverWidget
import app.tryfolio.plattform.NewsWidget
import app.tryfolio.plattform.StimmungWidget
import app.tryfolio.plattform.Widgets
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.regex.Pattern

// Photo of the home screen with real widgets (0.68): the app asks the launcher to create portfolio, heatmap, Top & Flop and
// sentiment, the test confirms the dialog, loads the widget data and photographs the home screen.
// Storage: files/anleitung/<sprache>/widgets.png. The launcher must be active.
@RunWith(AndroidJUnit4::class)
class WidgetBilder {

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val geraet = UiDevice.getInstance(inst)
    private val app = inst.targetContext.applicationContext as TryfolioApp
    private val sprache = InstrumentationRegistry.getArguments().getString("sprache") ?: "en"
    // With -e news <Inhalt> only one news widget with this content (WidgetDaten.NEWS_*), photo news-<Inhalt>.png
    private val news = InstrumentationRegistry.getArguments().getString("news")
    // With -e neu 1 only the Globus widget, photo neu.png
    private val neu = InstrumentationRegistry.getArguments().getString("neu") == "1"
    private val ordner = File(app.getExternalFilesDir(null), "anleitung/$sprache").apply { mkdirs() }

    private fun sleepMillis(ms: Long) = Thread.sleep(ms)

    private fun noteOf(text: String) {
        println(text)
        runCatching { File(ordner, "widgets.txt").appendText(text + "\n") }
    }

    @Test
    fun widgets() {
        val lang = if (sprache == "en") Lang.EN else Lang.DE
        I18n.lang = lang
        val state = app.container.state
        runBlocking {
            app.container.settings.update {
                it.copy(onboarded = true, guidePending = false, ownerName = "Alex", language = lang, languageAuto = false)
            }
        }
        state.reset(10_000.0, announce = false)
        val vorEinemJahr = System.currentTimeMillis() - 365L * 86_400_000
        state.importPosition("SAP.DE", "SAP", 12.0, 180.0, vorEinemJahr)
        state.importPosition("AAPL", "Apple", 8.0, 160.0, vorEinemJahr)
        state.importPosition("NVDA", "NVIDIA", 20.0, 95.0, vorEinemJahr)
        state.importPosition("EUNL.DE", "iShares Core MSCI World", 40.0, 85.0, vorEinemJahr)
        state.importPosition("BTC-EUR", "Bitcoin", 0.05, 45_000.0, vorEinemJahr)

        // Start the app once, so that prices and portfolio value are there
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        sleepMillis(20_000)

        val m = AppWidgetManager.getInstance(app)
        noteOf("Anheften moeglich: ${m.isRequestPinAppWidgetSupported}")
        val knopf = Pattern.compile("(?i)(add( to home screen)?|hinzuf.*|zum startbildschirm.*)")
        val klassen = if (neu) listOf(GlobusWidget::class.java) else if (news != null) listOf(NewsWidget::class.java) else listOf(DepotWidget::class.java, MoverWidget::class.java, HeatmapWidget::class.java, StimmungWidget::class.java)
        for (klasse in klassen) {
            geraet.pressHome(); sleepMillis(3000)
            val ok = m.requestPinAppWidget(ComponentName(app, klasse), null, null)
            noteOf("Anheften ${klasse.simpleName}: $ok")
            if (geraet.wait(Until.hasObject(By.text(knopf)), 15_000) == true) {
                geraet.findObject(By.text(knopf))?.click()
                noteOf("bestaetigt ${klasse.simpleName}")
            } else noteOf("kein Dialog fuer ${klasse.simpleName}")
            sleepMillis(4000)
        }

        if (news != null) for (wid in m.getAppWidgetIds(ComponentName(app, NewsWidget::class.java))) Widgets.setWidgetNewsKind(app, wid, news)
        // Load and draw data for the now existing widgets; the heatmap needs the batch fetch
        repeat(3) {
            runCatching { runBlocking { state.refreshWidgets() } }.onFailure { noteOf("Auffrischen: $it") }
            Widgets.drawAll(app)
            sleepMillis(15_000)
        }
        noteOf("Widgetarten: ${Widgets.kindsOf()}")
        geraet.pressHome(); sleepMillis(5000)
        geraet.takeScreenshot(File(ordner, if (neu) "neu.png" else if (news != null) "news-$news.png" else "widgets.png"))
        noteOf("Foto widgets")
    }
}
