package app.tryfolio.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.tryfolio.MarketAround
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.engine.Bewertungsmodelle
import app.tryfolio.engine.Bewertungsmodelle085
import app.tryfolio.engine.BullBear
import app.tryfolio.engine.MarketEnvironment
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.ValuationBacktestStats
import app.tryfolio.i18n.FairValueTexts
import app.tryfolio.i18n.I18n
import app.tryfolio.market.MarketApi
import app.tryfolio.ui.BacktestSection
import app.tryfolio.ui.FairValueCard
import app.tryfolio.ui.ModellLage
import app.tryfolio.ui.ModellStand
import app.tryfolio.ui.OverviewCard
import app.tryfolio.ui.SeitenWaehrung
import app.tryfolio.ui.TryfolioTheme
import app.tryfolio.ui.impliedGrowthText
import app.tryfolio.ui.marketRows
import app.tryfolio.ui.requiredRows
import app.tryfolio.ui.uncertaintyText
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Draws the fair value card with a made-up company, without network. The images are in build/fairvalue for viewing.
class FairValueCardTest {

    private val years = (0 until 8).map { i ->
        val f = Math.pow(1.1, i.toDouble())
        Qualitaet.Jahr(
            "${2018 + i}-12-31", nettogewinn = 400.0 * f, umsatz = 2000.0 * f, ebit = 500.0 * f, freierCashflow = 380.0 * f, aktien = 100.0, gesamtschulden = 500.0,
            kasse = 900.0, steuersatz = 0.2, dividenden = 160.0 * f,
        )
    }
    private val prices = years.map { Candle(LocalDate.parse(it.ende).toEpochDay() * 86_400_000L, 0.0, 0.0, 0.0, 22.0 * it.nettogewinn!! / 100.0) }

    private fun state(price: Double): ModellStand {
        val e = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = price, kgv = price / 7.8, verlust = false, jahre = years, aktien = 100.0, kasse = 900.0, schulden = 500.0,
            ekRendite = 25.0, buchwertJeAktie = 31.0, dividendenrendite = 3.1 / price * 100.0, ausschuettung = 40.0, dividendenrendite5J = 2.0, beta = 1.0, risikofrei = 4.0,
            anleihezins = 4.0, lynch = null, kursHistorie = prices, brancheKgv = 20.0, kgvErwartet = price / 8.6, dividendeJeAktie = 3.1,
        )
        val a = Bewertungsmodelle085.evaluate(e, null, false)
        return ModellStand(ModellLage(e, "USD"), a.basis, a.gesamt, null, years, a.erweitert)
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun draw(name: String, price: Double, dark: Boolean) {
        val profile = MarketApi.Profile(financialCurrency = "USD", targetPrice = price * 1.12, targetLow = price * 0.8, targetHigh = price * 1.5, analystCount = 23)
        val quote = Quote(symbol = "TEST", name = "Test Inc", price = price, nativePrice = price, currency = "USD", nativeCurrency = "USD")
        ImageComposeScene(780, 1500, Density(2f)) {
            TryfolioTheme(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column { FairValueCard(state(price), quote, profile, SeitenWaehrung("USD", emptyMap())) {} }
                }
            }
        }.use { scene ->
            val png = scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes
            File("build/fairvalue").apply { mkdirs() }.resolve("$name.png").writeBytes(png)
            assertTrue(png.size > 10_000)
        }
    }

    @Test fun drawsTheCard() {
        val before = I18n.lang
        try {
            I18n.lang = Lang.DE
            draw("de_dark", 180.0, true)
            I18n.lang = Lang.EN
            draw("en_light", 90.0, false)
        } finally { I18n.lang = before }
    }

    // The overall picture with a made-up market; the images are in build/fairvalue as well
    @OptIn(ExperimentalComposeUiApi::class)
    @Test fun drawsTheOverallPicture() {
        val before = I18n.lang
        val facts = BullBear.Fakten(
            umsatzWachstum = 0.24, gewinnWachstum = 0.3, gewinnMarge = 0.28, kasse = 900.0, schulden = 500.0, freierCashflow = 700.0, marktwert = 18_000.0, kgv = 48.0, kgvErwartet = 40.0,
            zumHoch = 0.6, eigenkapitalRendite = 0.3, beta = 1.8, insider = 60, insiderKauf = 3e6, leerverkauf = 14.0, leerUs = true, aktienPlus = 6.0, kapitalMeldungen = 1,
        )
        val scale = BullBear.balanceScale(BullBear.evaluate(facts, emptyList(), 0L))!!
        val market = MarketAround(MarketEnvironment.Market(8, 412e9, 0.12, 4, 7.0, 0.09), "USD", 9.4 to 6, false)
        val quote = Quote(symbol = "TEST", name = "Test Inc", price = 330.0, nativePrice = 330.0, currency = "USD", nativeCurrency = "USD")
        try {
            for ((name, lang, around) in listOf(Triple("full_de", Lang.DE, market), Triple("full_en", Lang.EN, market), Triple("none_de", Lang.DE, MarketAround(null, "", null, false)))) {
                I18n.lang = lang
                ImageComposeScene(780, 2500, Density(2f)) {
                    TryfolioTheme(lang == Lang.DE) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Column { OverviewCard(scale, around, state(330.0), quote, MarketApi.Profile(financialCurrency = "USD"), SeitenWaehrung("USD", emptyMap())) {} }
                        }
                    }
                }.use { scene ->
                    val png = scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes
                    File("build/fairvalue").apply { mkdirs() }.resolve("overview_$name.png").writeBytes(png)
                    assertTrue(png.size > 10_000)
                }
            }
        } finally { I18n.lang = before }
        val required = MarketEnvironment.required(0.12, 7.0, state(330.0).lage.eingabe)
        assertNotNull(required)
        assertEquals(3, requiredRows(required!!, 0.12).size)
        assertEquals(4, marketRows(market) { v, w -> "$v $w" }.size)
        // Without a market no rows, without past years only size and share
        assertTrue(marketRows(null) { v, w -> "$v $w" }.isEmpty())
        val young = MarketAround(MarketEnvironment.Market(5, 1e9, 0.2, null, null, null), "USD", null, false)
        assertEquals(listOf(true, false), marketRows(young) { v, w -> "$v $w" }.map { it.hint != null })
    }

    // The look back opens on a tap; the bundled result can be read and every verdict has its texts
    @OptIn(ExperimentalComposeUiApi::class)
    @Test fun drawsTheLookBack() {
        val before = I18n.lang
        val report = ValuationBacktestStats.read(File("../app/src/main/assets/" + ValuationBacktestStats.FILE).readText())
        assertNotNull(report)
        try {
            for ((lang, dark) in listOf(Lang.DE to true, Lang.EN to false)) {
                I18n.lang = lang
                ImageComposeScene(780, 1100, Density(2f)) {
                    TryfolioTheme(dark) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Column { BacktestSection(report!!) } }
                    }
                }.use { scene ->
                    val closed = scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes
                    scene.sendPointerEvent(PointerEventType.Press, Offset(200f, 40f))
                    scene.sendPointerEvent(PointerEventType.Release, Offset(200f, 40f))
                    var open = closed
                    for (i in 1..40) open = scene.render(i * 16_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
                    File("build/fairvalue").apply { mkdirs() }.resolve("backtest_${lang.name.lowercase()}.png").writeBytes(open)
                    assertTrue(open.size > closed.size * 2)
                }
            }
        } finally { I18n.lang = before }
        for (v in ValuationBacktestStats.Verdict.entries) for (de in listOf(true, false)) {
            assertTrue(FairValueTexts.text(de, "b." + v.name).length > 10)
            assertTrue(FairValueTexts.text(de, "b.sub." + v.name).length > 10)
        }
    }

    @Test fun textsMatchTheCalculation() {
        val s = state(180.0)
        val g = s.gesamt!!
        assertNotNull(g.combined)
        assertEquals(g.combined!!.spread, s.streuFaktor!!, 1e-9)
        assertNotNull(uncertaintyText(g))
        assertNotNull(impliedGrowthText(s.lage.eingabe))
    }
}
