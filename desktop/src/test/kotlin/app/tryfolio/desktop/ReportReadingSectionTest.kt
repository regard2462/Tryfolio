package app.tryfolio.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.tryfolio.ReportAnswer
import app.tryfolio.ReportState
import app.tryfolio.data.Lang
import app.tryfolio.engine.ReportReading
import app.tryfolio.i18n.I18n
import app.tryfolio.market.AchtK
import app.tryfolio.market.Auftragsbestand
import app.tryfolio.market.BerichtText
import app.tryfolio.market.Jahresbericht
import app.tryfolio.market.RisikoVergleich
import app.tryfolio.market.SecBericht
import app.tryfolio.market.Verguetung
import app.tryfolio.ui.ReportReadingContent
import app.tryfolio.ui.TryfolioTheme
import app.tryfolio.ui.alertText
import app.tryfolio.ui.factRow
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Draws the section on product, management, contracts and risks with a made-up company, without network. The images are in build/reportreading for viewing.
class ReportReadingSectionTest {
    private val today = LocalDate.parse("2026-12-22")
    private val sources = ReportReading.Sources(
        text = BerichtText.Firmentext(
            "10-K", "2026-02-20", geschaeft = listOf("We design and sell measuring instruments for laboratories and factories.", "Customers pay for the device once and for service every year."),
            risiken = listOf("Our results depend on a few large customers."), wettbewerber = listOf("Alpha Instruments", "Beta Corp"),
        ),
        report = SecBericht.Auswertung(segmente = listOf(SecBericht.Posten("Instruments", 0.71), SecBericht.Posten("Service", 0.29)), kunden = listOf(SecBericht.Posten("Customer A", 0.31, k = 1))),
        pay = Verguetung.Ergebnis(listOf(Verguetung.Jahr(2024, 10.1e6, null, null, 4.0), Verguetung.Jahr(2025, 13.4e6, null, null, -22.0))),
        backlog = Auftragsbestand.Punkt("", "2026-09-30", 2.4e9, "10-Q", "").let { Auftragsbestand.Ergebnis(it, emptyList(), it.copy(wert = 2.0e9), null, null) },
        findings = Jahresbericht.Befund(schwaeche = true, verfahren = listOf(Jahresbericht.Verfahren("Alpha Instruments v. Test Inc"))),
        risks = RisikoVergleich.Ergebnis(RisikoVergleich.Status.OK.ordinal, neu = listOf("New tariffs could raise the cost of our components.", "We rely on one supplier for optical sensors.")),
        filings = listOf(AchtK.Warnzeichen(AchtK.Art.FUEHRUNG, "2026-09-14", AchtK.Rolle.CFO, "", "")),
    )

    private val profile = ReportReading.Profile("Test Instruments AG makes measuring instruments for laboratories and factories.", false, "Kim Doe", 3.4)

    @Test fun drawsTheTopics() {
        val before = I18n.lang
        val full = ReportAnswer(ReportState.DONE, sources, "2026-02-20")
        try {
            for ((name, lang, answer) in listOf(
                Triple("full_de", Lang.DE, full), Triple("full_en", Lang.EN, full), Triple("contact_de", Lang.DE, ReportAnswer(ReportState.NO_CONTACT)), Triple("foreign_de", Lang.DE, ReportAnswer(ReportState.NO_REPORT)),
            )) {
                I18n.lang = lang
                ReportReading.sections(sources, profile, today).flatMap { it.facts }.forEach { f -> (if (f.alert) alertText(f).toList() else factRow(f).let { listOf(it.title, it.value.ifBlank { it.hint }) }).forEach { assertTrue(f.key, it.isNotBlank()); assertFalse(it, it.contains('{')) } }
                ImageComposeScene(780, 2200, Density(2f)) {
                    TryfolioTheme(lang == Lang.DE) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Column { ReportReadingContent(answer, profile, today, "https://example.org", { it }, {}) {} }
                        }
                    }
                }.use { scene ->
                    val png = scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes
                    File("build/reportreading").apply { mkdirs() }.resolve("$name.png").writeBytes(png)
                    assertTrue(png.size > 10_000)
                }
            }
        } finally { I18n.lang = before }
    }
}
