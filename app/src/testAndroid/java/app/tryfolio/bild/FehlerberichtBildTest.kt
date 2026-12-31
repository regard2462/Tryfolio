package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Fehlerbericht
import app.tryfolio.engine.Fehlerprotokoll
import app.tryfolio.ui.ErrorReportScreen
import org.junit.Test

/*
 * Error report page (profile, about, at the very bottom) with a fixed, made-up report text: reference image in German light and
 * dark at font scale 1.0, accessibility and rendering in the other variants (English light, font scale 1.3 and 2.0).
 * The text is created with the real construction (Fehlerbericht.bauen) from made-up sources and entries, without network and without a clock.
 */
class FehlerberichtBildTest : BildTestBasis() {

    private val bericht: String by lazy {
        Fehlerbericht.buildFrom(
            Fehlerbericht.Eingabe(
                1_764_504_000_000L,
                listOf(
                    "App" to "Tryfolio", "Version" to "0.85 (built 2026-11-24)", "Version code" to "43", "Build type" to "release",
                    "OS" to "Android 14 (API 34)", "Device" to "Example Phone 5", "Language" to "de (system)",
                    "Display" to "360 x 800 dp, density 2.0, font scale 1.0", "Appearance" to "dark", "Data manifest" to "version 12, created 2026-11-24",
                ),
                listOf(
                    Fehlerbericht.Quellenzeile("Yahoo Finance", "on", 1_764_503_000_000L, 1_764_500_000_000L, "server", 503),
                    Fehlerbericht.Quellenzeile("SEC EDGAR", "on", 1_764_503_500_000L, 0L, "", 0),
                    Fehlerbericht.Quellenzeile("FRED", "off (no key)", 0L, 0L, "", 0),
                ),
                listOf(
                    Fehlerprotokoll.Eintrag(1_764_490_000_000L, 1_764_500_000_000L, "fetch", "yahoo SERVER 503", 4),
                    Fehlerprotokoll.Eintrag(1_764_501_000_000L, 1_764_501_000_000L, "import", "backup NOT_READABLE", 1),
                    Fehlerprotokoll.Eintrag(
                        1_764_502_000_000L, 1_764_502_000_000L, "crash",
                        "thread main\nIllegalStateException: boom\n  ui.FehlerberichtScreenKt.FehlerberichtScreen(FehlerberichtScreen.kt:120)\n  market.Quellen.zaehlen(Quellen.kt:150)", 1,
                    ),
                ),
            ),
        )
    }

    private fun pageFor(szene: String, hoeheDp: Int, inhalt: @Composable (TestApp) -> Unit) {
        val app = AppSzenen.createExport()
        try {
            val befunde = ArrayList<String>()
            capture(
                szene, Varianten.seiten, befunde = befunde, bild = true, bildFuer = { it in Varianten.seitenMitBild },
                toleranz = 0.003f, stabil = true, stabilMs = 4_000,
            ) { Box(Modifier.height(hoeheDp.dp)) { inhalt(app) } }
            finishAccessibilityRun("Seite_$szene", listOf(szene), befunde, true)
        } finally {
            app.closeIt()
        }
    }

    @Test
    fun errorReportScene() = pageFor("seite_fehlerbericht", 1300) { ErrorReportScreen(it.state, {}, bericht = bericht) }
}
