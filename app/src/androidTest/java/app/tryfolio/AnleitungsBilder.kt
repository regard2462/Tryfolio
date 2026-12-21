package app.tryfolio

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.tryfolio.data.Bildschirmfotos
import app.tryfolio.data.Lang
import app.tryfolio.data.Range
import app.tryfolio.data.WidgetZiel
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.ui.Vorfuehrung
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

// Screenshots for the quick guide: starts the app in the emulator with a sample portfolio and photographs the pages.
// Runs in the GitHub workflow „Anleitungsbilder“ with argument sprache=de or en. Storage: files/anleitung/<sprache>.
// A failed step is skipped.
@RunWith(AndroidJUnit4::class)
class AnleitungsBilder {

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val geraet = UiDevice.getInstance(inst)
    private val app = inst.targetContext.applicationContext as TryfolioApp
    private val sprache = InstrumentationRegistry.getArguments().getString("sprache") ?: "de"
    // Only these steps (separated by commas), e.g. nur=aktie to retake individual photos; without argument all.
    private val nur = InstrumentationRegistry.getArguments().getString("nur")?.split(',')?.map { it.trim() }?.toSet()
    private val ordner = File(app.getExternalFilesDir(null), "anleitung/$sprache").apply { mkdirs() }

    private fun sleepMillis(ms: Long) = Thread.sleep(ms)

    // Run note, ends up next to the photos.
    private fun noteOf(text: String) {
        println(text)
        runCatching { File(ordner, "ablauf.txt").appendText(text + "\n") }
    }

    // System dialogs of the emulator cover the app and catch taps.
    private fun dismissBlockers() {
        repeat(3) {
            val knopf = listOf("Wait", "Warten", "Close app", "App schließen").firstNotNullOfOrNull { geraet.findObject(By.text(it)) }
                ?: return
            noteOf("Systemdialog weggeklickt: ${knopf.text}")
            knopf.click()
            sleepMillis(1500)
        }
    }

    private fun da(text: String, ms: Long = 20_000): Boolean = geraet.wait(Until.hasObject(By.text(text)), ms) == true

    private fun tapText(text: String, ms: Long = 20_000): Boolean {
        dismissBlockers()
        if (!da(text, ms)) { noteOf("nicht gefunden: $text"); return false }
        geraet.findObject(By.text(text))?.click() ?: return false
        noteOf("tippe $text")
        sleepMillis(1500)
        return true
    }

    private fun takeShot(name: String) {
        sleepMillis(2500)
        dismissBlockers()
        geraet.takeScreenshot(File(ordner, "$name.png"))
        noteOf("Foto $name")
    }

    private fun stepThrough(name: String, block: () -> Unit) {
        if (nur != null && name !in nur) return
        dismissBlockers()
        runCatching(block).onFailure { noteOf("Schritt $name gescheitert: $it") }
    }

    private fun navigateBack(mal: Int = 1) = repeat(mal) { geraet.pressBack(); sleepMillis(1200) }

    private fun scrollToTop(mal: Int = 1) = repeat(mal) {
        geraet.swipe(geraet.displayWidth / 2, geraet.displayHeight * 3 / 4, geraet.displayWidth / 2, geraet.displayHeight / 4, 30)
        sleepMillis(800)
    }

    // Tiles of the start page are below the list: scroll up until the tile is above the bar „Handeln“.
    private fun tileFor(text: String): Boolean {
        var n = 0
        while (n < 6 && geraet.findObject(By.text(text)).let { it == null || it.visibleBounds.bottom > geraet.displayHeight * 4 / 5 }) { scrollToTop(); n++ }
        return tapText(text)
    }

    // Waits at most ms milliseconds.
    private fun waitUntilGone(text: String, ms: Long = 60_000) {
        geraet.wait(Until.gone(By.text(text)), ms)
    }

    private fun isProfileOpen(): Boolean = geraet.hasObject(By.text("Alex")) || (tapText("A") && da("Alex", 10_000))

    private fun startUp() {
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        da(S.investments, 60_000)
    }

    @Test
    fun capturePhotos() {
        // Instrumentation and app share the process: record without third-party logos, photos of persons and market images
        Vorfuehrung.aktiv = true
        try { capture() } finally { Vorfuehrung.aktiv = false }
    }

    private fun capture() {
        val lang = if (sprache == "en") Lang.EN else Lang.DE
        I18n.lang = lang
        val state = app.container.state
        runBlocking {
            app.container.settings.update {
                // The page „Zugaenge“ blocks screenshots as long as they are not explicitly allowed
                it.copy(onboarded = true, guidePending = false, ownerName = "Alex", language = lang, languageAuto = false,
                    screenshots = Bildschirmfotos.ERLAUBT)
            }
        }
        state.reset(10_000.0, announce = false)
        val vorEinemJahr = System.currentTimeMillis() - 365L * 86_400_000
        state.importPosition("SAP.DE", "SAP", 12.0, 180.0, vorEinemJahr)
        state.importPosition("AAPL", "Apple", 8.0, 160.0, vorEinemJahr)
        state.importPosition("NVDA", "NVIDIA", 20.0, 95.0, vorEinemJahr)
        state.importPosition("EUNL.DE", "iShares Core MSCI World", 40.0, 85.0, vorEinemJahr)
        state.importPosition("BTC-EUR", "Bitcoin", 0.05, 45_000.0, vorEinemJahr)
        state.addPlan("EUNL.DE", "iShares Core MSCI World", 100.0, 1)

        startUp()
        da(S.groupStocksEtfs, 60_000)
        sleepMillis(8000)

        stepThrough("start") {
            // One year shows more of the history than the first trading day in the morning.
            tapText(S.rangeLabel(Range.Y1)); sleepMillis(4000)
            takeShot("start_raster")
        }
        // Savings plans are a tab of the Orders page (5.93)
        stepThrough("sparplaene") {
            if (tileFor(S.orders)) {
                sleepMillis(2000)
                if (tapText(S.savingsPlans)) { sleepMillis(2000); takeShot("sparplaene") }
                navigateBack()
            }
        }
        // Transfer is on Cash
        stepThrough("ueberweisung") {
            if (tapText(S.cash) && tapText(S.transfer)) { takeShot("ueberweisung"); navigateBack() }
            tapText(S.portfolio)
        }
        stepThrough("suche") {
            if (tapText(S.handeln)) {
                sleepMillis(4000)
                takeShot("entdecken")
                val feld = geraet.findObject(By.clazz("android.widget.EditText"))
                feld?.click(); sleepMillis(500)
                feld?.text = "Apple"
                sleepMillis(6000)
                // Close the keyboard so that the hits are visible.
                geraet.pressBack(); sleepMillis(1500)
                takeShot("suche")
                navigateBack()
            }
        }
        stepThrough("aktie") {
            state.jumpTo(WidgetZiel.instrumentLink("AAPL"))
            da(S.buy, 30_000); sleepMillis(3000)
            tapText(S.rangeLabel(Range.Y1)); sleepMillis(5000)
            takeShot("aktie")
            if (tapText(S.buy)) {
                listOf("5", "0", "0").forEach { tapText(it) }
                takeShot("kaufen"); navigateBack()
            }
            if (tapText(S.indButton)) {
                sleepMillis(6000)
                geraet.swipe(geraet.displayWidth / 2, geraet.displayHeight * 5 / 8, geraet.displayWidth / 2, geraet.displayHeight * 7 / 16, 120)
                takeShot("indikatoren")
            }
            scrollToTop(2); takeShot("aktie_kennzahlen")
            // Financials (0.68): row „Finanzen“ of the valuation opens the sheet with revenue, earnings and tables
            var f = 0
            while (f < 8 && !geraet.hasObject(By.text(S.bkWachstum))) { scrollToTop(); f++ }
            if (tapText(S.bkWachstum)) {
                sleepMillis(8000); takeShot("finanzen")
                geraet.swipe(geraet.displayWidth / 2, geraet.displayHeight * 3 / 4, geraet.displayWidth / 2, geraet.displayHeight / 4, 200)
                sleepMillis(2000); takeShot("finanzen_tabelle")
                navigateBack()
            }
            var n = 0
            while (n < 12 && !geraet.hasObject(By.text(S.toolsTitle))) { scrollToTop(); n++ }
            scrollToTop(); takeShot("aktie_werkzeuge")
            // Politics and authorities is in the collapsed section Hintergrund below the tools (5.91)
            var m = 0
            while (m < 6 && !geraet.hasObject(By.text(S.bwHintergrund))) { scrollToTop(); m++ }
            if (tapText(S.bwHintergrund)) sleepMillis(8000)
            m = 0
            // Before the authorities there are further cards (holders, figures); scroll slowly so that nothing is skipped
            while (m < 40 && !geraet.hasObject(By.text(S.bhLobbying))) {
                geraet.swipe(geraet.displayWidth / 2, geraet.displayHeight * 2 / 3, geraet.displayWidth / 2, geraet.displayHeight / 3, 120)
                sleepMillis(1200); m++
            }
            // If the card only loads when the end is already reached, the lobbying is further up: slowly back
            m = 0
            while (m < 30 && !geraet.hasObject(By.text(S.bhLobbying))) {
                sleepMillis(1500)
                geraet.swipe(geraet.displayWidth / 2, geraet.displayHeight / 3, geraet.displayWidth / 2, geraet.displayHeight * 2 / 3, 120)
                m++
            }
            // Bring the section to the top, otherwise it is at the bottom edge
            geraet.findObject(By.text(S.bhTitel))?.let { t ->
                val y = t.visibleBounds.centerY()
                if (y > geraet.displayHeight / 5) geraet.swipe(geraet.displayWidth / 2, y, geraet.displayWidth / 2, geraet.displayHeight / 8, 150)
                sleepMillis(1500)
            }
            if (tapText(S.bhLobbying)) takeShot("behoerden")
            navigateBack()
        }
        // Trends and heatmap are on the page „Maerkte“
        stepThrough("trends") {
            if (tileFor(S.maerkteTitel)) {
                sleepMillis(2000)
                // The heatmap is the first tab: record before the trends, otherwise the tab bar moves on
                if (tapText(S.heatmap)) { sleepMillis(20_000); takeShot("heatmap") }
                if (tapText(S.trendsTitel)) { sleepMillis(10_000); takeShot("trends") }
                // The outlook is the last tab; the tab bar moves along when tapping
                if (tapText(S.maerkteBewegungen)) { sleepMillis(8000); takeShot("bewegungen") }
                if (tapText(S.widgetStimmung)) { sleepMillis(12_000); takeShot("stimmung") }
                if (tapText(S.maerkteAusblick)) { sleepMillis(12_000); takeShot("ausblick") }
                navigateBack()
            }
        }
        stepThrough("analytics") { if (tileFor(S.analytics)) { sleepMillis(6000); takeShot("analytics"); navigateBack() } }
        // Since 5.93 the stock finder has its own tile; ranking loads the data of the whole market
        stepThrough("aktienfinder") {
            if (tileFor(S.afTitel)) {
                sleepMillis(3000)
                if (tapText(S.afStart)) { sleepMillis(5000); waitUntilGone(S.afLaedt, 300_000); sleepMillis(4000) }
                takeShot("aktienfinder"); navigateBack()
            }
        }
        stepThrough("wissen") { if (tileFor(S.knowledge)) { sleepMillis(6000); takeShot("wissen"); navigateBack() } }
        stepThrough("copytrading") {
            if (tileFor(S.copyTitle)) {
                // Since 5.94 the app asks once before the US filings for the confirmation regarding 5 U.S.C. 13107
                if (tapText(S.b13107Ok, 8000)) sleepMillis(2000)
                sleepMillis(12_000); takeShot("copytrading")
                // The ranking loads the prices of all bought stocks; that takes a while
                // The row for the ranking is at the very bottom below the list of representatives: jump there directly
                state.jumpTo(WidgetZiel.RANGLISTE)
                if (da(S.rgTitel, 20_000)) { sleepMillis(10_000); waitUntilGone(S.kaLaedt, 240_000); sleepMillis(3000); takeShot("rangliste"); navigateBack() } else noteOf("nicht gefunden: ${S.rgTitel}")
                navigateBack()
            }
        }
        stepThrough("prognose") {
            if (tileFor(S.pmTitle)) {
                sleepMillis(12_000); takeShot("prognose")
                if (tapText(S.pmGross)) { sleepMillis(8000); takeShot("grosse_wetten") }
                navigateBack()
            }
        }
        // No photo of the news page: it shows real headlines of third-party publishers
        stepThrough("rueckblick") {
            state.jumpTo("rueckblick"); sleepMillis(5000)
            // Without a saved review, first summarize today (0.68), otherwise the photo only shows the empty note
            if (tapText(S.rbJetzt, 8000)) { sleepMillis(5000); waitUntilGone(S.rbJetztLaeuft, 180_000); sleepMillis(4000) }
            takeShot("rueckblick"); navigateBack()
        }
        stepThrough("profil") {
            startUp(); sleepMillis(3000)
            if (isProfileOpen()) {
                sleepMillis(2000); takeShot("profil")
            }
        }
        // Scroll slowly, fast swiping shoots past the row.
        for ((titel, name) in listOf(S.sperreTitel to "sicherheit", S.zgTitle to "zugaenge")) stepThrough(name) {
            startUp(); sleepMillis(3000)
            if (isProfileOpen()) {
                var n = 0
                while (n < 30 && !geraet.hasObject(By.text(titel))) {
                    geraet.swipe(geraet.displayWidth / 2, geraet.displayHeight * 2 / 3, geraet.displayWidth / 2, geraet.displayHeight / 3, 120)
                    sleepMillis(900); n++
                }
                if (tapText(titel)) { sleepMillis(4000); takeShot(name); navigateBack() }
            }
        }
    }
}
